import os
from datetime import datetime, timedelta, timezone

import pytest

from app import db, retention
from app.config import Settings
from test_client import BASE, FILES, env, new_client, ready, song_id, sync_project, version_ids  # noqa: F401


def archive_at(settings, name, days_ago):
    when = (datetime.now(timezone.utc) - timedelta(days=days_ago)).strftime("%Y-%m-%dT%H:%M:%SZ")
    with db.open_db(settings.db_path) as conn:
        conn.execute("UPDATE project SET archived_at = ? WHERE name = ?", (when, name))


def counts(settings):
    with db.open_db(settings.db_path) as conn:
        return {t: conn.execute(f"SELECT COUNT(*) FROM {t}").fetchone()[0] for t in ("visitor", "comment", "approval", "client_link", "client_session", "song")}


@pytest.fixture()
def active(ready):
    app, settings, admin, client = ready
    vid = version_ids(settings, "Song One")[1]
    client.post(f"/api/client/versions/{vid}/comments", json={"at": 3, "body": "secret feedback"})
    admin.post("/api/comments", json={"version_id": vid, "body": "engineer note"})
    client.post(f"/api/client/songs/{song_id(settings, 'Song One')}/approve", json={"version_id": vid})
    return app, settings, admin, client


def test_archiving_blocks_clients_and_restoring_unblocks(active):
    _, settings, admin, client = active
    with db.open_db(settings.db_path) as conn:
        pid = conn.execute("SELECT id FROM project WHERE name='Client'").fetchone()[0]
    assert client.get("/api/client/me").status_code == 200
    assert admin.post(f"/api/projects/{pid}/archive", json={"archived": True}).status_code == 200
    assert client.get("/api/client/me").status_code == 401
    assert [p["name"] for p in admin.get("/api/projects/archived").json()] == ["Client"]
    assert "Client" not in [p["name"] for p in admin.get("/api/projects").json()]
    assert admin.post(f"/api/projects/{pid}/archive", json={"archived": False}).status_code == 200
    assert client.get("/api/client/me").status_code == 401  # session was dropped; the link itself works again
    assert admin.get("/api/projects/archived").json() == []


def test_new_sessions_cannot_open_archived_project_links(active):
    app, settings, admin, _ = active
    c, link_id, token = new_client(app, admin, label="Another")
    with db.open_db(settings.db_path) as conn:
        pid = conn.execute("SELECT id FROM project WHERE name='Client'").fetchone()[0]
    admin.post(f"/api/projects/{pid}/archive", json={"archived": True})
    from fastapi.testclient import TestClient
    assert TestClient(app, base_url=BASE).get(f"/p/{token}", follow_redirects=False).status_code == 404


def test_warning_then_purge_after_twelve_months(active):
    _, settings, admin, _ = active
    before = counts(settings)
    assert before["visitor"] >= 1 and before["comment"] >= 2 and before["approval"] == 1
    archive_at(settings, "Client", 340)  # inside the 30-day warning window
    with db.open_db(settings.db_path) as conn:
        assert retention.run(conn) == {"warned": 1, "purged": 0}
        assert retention.run(conn) == {"warned": 0, "purged": 0}  # warns once
    assert counts(settings)["visitor"] == before["visitor"]
    titles = [n["title"] for n in admin.get("/api/notifications").json()["items"]]
    assert any(t.startswith("Client data for Client will be deleted on") for t in titles)

    archive_at(settings, "Client", 366)  # now past due, and the warning is older than 7 days
    with db.open_db(settings.db_path) as conn:
        conn.execute("UPDATE project SET purge_warned_at = '2000-01-01T00:00:00Z' WHERE name='Client'")
        assert retention.run(conn) == {"warned": 0, "purged": 1}
    after = counts(settings)
    assert (after["visitor"], after["comment"], after["approval"], after["client_link"], after["client_session"]) == (0, 0, 0, 0, 0)
    assert after["song"] == before["song"]  # the engineer's own records stay
    other_project_visitors = 0  # the second project never had any
    with db.open_db(settings.db_path) as conn:
        assert conn.execute("SELECT client_data_purged_at FROM project WHERE name='Client'").fetchone()[0] is not None
        assert conn.execute("SELECT COUNT(*) FROM mix_version WHERE published = 1 AND song_id IN (SELECT id FROM song WHERE project_id = (SELECT id FROM project WHERE name='Client'))").fetchone()[0] == 0
        log = conn.execute("SELECT detail FROM audit_log WHERE action = 'retention.purged'").fetchone()[0]
    assert "secret feedback" not in log and "visitors=" in log


def test_hold_prevents_purge_and_releasing_it_cannot_purge_without_notice(active):
    _, settings, admin, _ = active
    with db.open_db(settings.db_path) as conn:
        pid = conn.execute("SELECT id FROM project WHERE name='Client'").fetchone()[0]
    archive_at(settings, "Client", 500)
    admin.post(f"/api/projects/{pid}/retention-hold", json={"hold": True})
    with db.open_db(settings.db_path) as conn:
        assert retention.run(conn) == {"warned": 0, "purged": 0}
    assert counts(settings)["visitor"] >= 1
    admin.post(f"/api/projects/{pid}/retention-hold", json={"hold": False})
    with db.open_db(settings.db_path) as conn:
        assert retention.run(conn) == {"warned": 1, "purged": 0}  # warned first, not deleted
        assert conn.execute("SELECT COUNT(*) FROM visitor").fetchone()[0] >= 1
    info = admin.get("/api/projects/archived").json()[0]
    assert info["purge_on"] is not None and not info["hold"]


def test_active_and_recently_archived_projects_are_never_purged(active):
    _, settings, _, _ = active
    before = counts(settings)
    with db.open_db(settings.db_path) as conn:
        assert retention.run(conn) == {"warned": 0, "purged": 0}
    archive_at(settings, "Client", 100)
    with db.open_db(settings.db_path) as conn:
        assert retention.run(conn) == {"warned": 0, "purged": 0}
    assert counts(settings) == before


def test_audit_log_is_trimmed(active):
    _, settings, _, _ = active
    with db.open_db(settings.db_path) as conn:
        conn.execute("INSERT INTO audit_log(at, actor, action) VALUES ('2000-01-01T00:00:00Z','x','old')")
        retention.run(conn)
        assert conn.execute("SELECT COUNT(*) FROM audit_log WHERE action='old'").fetchone()[0] == 0
