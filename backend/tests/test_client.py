import array
import json
import os
import time
from datetime import timedelta

import pyotp
import pytest
from fastapi.testclient import TestClient
from test_sync import FakeDropbox, deleted, entry

from app import auth, db, sync, versions
from app import dropbox as dbx_mod
from app.auth import now_iso
from app.config import Settings
from app.main import create_app

PASSWORD = "correct horse battery staple"
BASE = "https://mixledger.test"

FILES = [
    entry("/Client/Song One/kick.wav"),
    entry("/Client/Song One/Mixes/Song One_v1.wav", rev="a1"),
    entry("/Client/Song One/Mixes/Song One_v2.wav", rev="a2"),
    entry("/Client/Song Two/vox.wav"),
    entry("/Client/Mixes/Song Two v1.wav", rev="b1"),  # root-level Mixes folder, matched by song name
    entry("/Client/Mixes/Unrelated_v1.wav", rev="c1"),  # matches no song: ignored
]


@pytest.fixture()
def env(tmp_path, monkeypatch):
    monkeypatch.setattr(dbx_mod.Dropbox, "get_temporary_link", lambda self, path: "https://dl.dropboxusercontent.com/t/abc")
    settings = Settings(data_dir=tmp_path, base_url=BASE, cookie_secure=True, master_key=os.urandom(32))
    app = create_app(settings)
    with db.open_db(settings.db_path) as conn:
        secret, _ = auth.create_admin(conn, settings, "david", PASSWORD)
        conn.execute("INSERT INTO project(name, dropbox_path) VALUES ('Client', '/Client')")
        conn.execute("INSERT INTO project(name, dropbox_path) VALUES ('Other', '/Other')")
        conn.execute("INSERT INTO dropbox_connection(id, account_id, display_name, refresh_token_enc) VALUES (1,'a','n',x'00')")
    admin = TestClient(app, base_url=BASE)
    res = admin.post("/api/auth/login", json={"username": "david", "password": PASSWORD, "code": pyotp.TOTP(secret).at(int(time.time()))})
    admin.headers["X-CSRF-Token"] = res.json()["csrf"]
    return app, settings, admin


def sync_project(settings, name, files, deltas=()):
    fake = FakeDropbox(files, list(deltas))
    with db.open_db(settings.db_path) as conn:
        project = conn.execute("SELECT * FROM project WHERE name = ?", (name,)).fetchone()
        sync.sync_project(conn, fake, project)
    return fake


def new_client(app, admin, project_name="Client", label="Alex", expires_days=None):
    with db.open_db(app.state.settings.db_path) as conn:
        pid = conn.execute("SELECT id FROM project WHERE name = ?", (project_name,)).fetchone()[0]
    r = admin.post(f"/api/projects/{pid}/links", json={"label": label, "expires_days": expires_days})
    assert r.status_code == 201
    token = r.json()["url"].rsplit("/", 1)[-1]
    client = TestClient(app, base_url=BASE)
    opened = client.get(f"/p/{token}", follow_redirects=False)
    assert opened.status_code == 303 and opened.headers["location"] == "/c/"
    client.headers["X-CSRF-Token"] = client.get("/api/client/me").json()["csrf"]
    return client, r.json()["id"], token


def song_id(settings, name):
    with db.open_db(settings.db_path) as conn:
        return conn.execute("SELECT id FROM song WHERE name = ?", (name,)).fetchone()[0]


def version_ids(settings, name):
    with db.open_db(settings.db_path) as conn:
        return [r[0] for r in conn.execute("SELECT v.id FROM mix_version v JOIN song s ON s.id=v.song_id WHERE s.name=? ORDER BY version_no", (name,))]


@pytest.fixture()
def ready(env):
    app, settings, admin = env
    sync_project(settings, "Client", FILES)
    sync_project(settings, "Other", [entry("/Other/Hidden Song/a.wav"), entry("/Other/Hidden Song/Mixes/Hidden Song_v1.wav")])
    for name in ("Song One", "Song Two", "Hidden Song"):
        for vid in version_ids(settings, name):
            assert admin.post(f"/api/versions/{vid}/publish", json={"published": True}).status_code == 200
    client, link_id, token = new_client(app, admin)
    client.post("/api/client/identify", json={"name": "Alex"})
    return app, settings, admin, client


# ---- detection and waveform ------------------------------------------------------------------------------------


def test_version_detection(env):
    _, settings, _ = env
    sync_project(settings, "Client", FILES)
    with db.open_db(settings.db_path) as conn:
        rows = conn.execute("SELECT s.name, v.version_no, v.published FROM mix_version v JOIN song s ON s.id=v.song_id ORDER BY s.name, v.version_no").fetchall()
    assert [(r[0], r[1], r[2]) for r in rows] == [("Song One", 1, 0), ("Song One", 2, 0), ("Song Two", 1, 0)]


def test_removed_file_becomes_unavailable_and_replaced_audio_resets_waveform(env):
    _, settings, _ = env
    fake = sync_project(settings, "Client", FILES, deltas=[[deleted("/Client/Song One/Mixes/Song One_v1.wav"), entry("/Client/Song One/Mixes/Song One_v2.wav", rev="NEW")]])
    with db.open_db(settings.db_path) as conn:
        conn.execute("UPDATE mix_version SET peaks_json='[0.1]', duration_seconds=3")
        sync.sync_project(conn, fake, conn.execute("SELECT * FROM project WHERE name='Client'").fetchone())
        rows = {r["version_no"]: r for r in conn.execute("SELECT v.* FROM mix_version v JOIN song s ON s.id=v.song_id WHERE s.name='Song One'")}
    assert rows[1]["available"] == 0
    assert rows[2]["available"] == 1 and rows[2]["peaks_json"] is None


def test_compute_peaks_and_worker(env):
    samples = array.array("h", [0, 16384, -32768, 100] * 500)
    peaks = versions.compute_peaks(samples, buckets=4)
    assert len(peaks) == 4 and max(peaks) == 1.0
    _, settings, _ = env
    sync_project(settings, "Client", FILES)
    done = versions.process_pending(settings, decode=lambda url: (samples, -14.0))
    assert done == 3
    with db.open_db(settings.db_path) as conn:
        row = conn.execute("SELECT peaks_json, duration_seconds FROM mix_version LIMIT 1").fetchone()
    assert len(json.loads(row["peaks_json"])) == 1000 and row["duration_seconds"] == 0.25


def test_failed_waveform_is_retried_a_limited_number_of_times(env):
    _, settings, _ = env
    sync_project(settings, "Client", FILES)

    def boom(url):
        raise RuntimeError("bad file")

    for _ in range(5):
        versions.process_pending(settings, decode=boom)
    with db.open_db(settings.db_path) as conn:
        assert conn.execute("SELECT MAX(peaks_attempts) FROM mix_version").fetchone()[0] == versions.MAX_ATTEMPTS


# ---- links and sessions ----------------------------------------------------------------------------------------


def test_link_token_is_not_stored_in_clear(env):
    app, settings, admin = env
    _, _, token = new_client(app, admin)
    with db.open_db(settings.db_path) as conn:
        row = conn.execute("SELECT token_hash, token_enc FROM client_link").fetchone()
    assert token != row["token_hash"] and token.encode() not in row["token_enc"]
    raw = settings.data_dir.joinpath("mixledger.db").read_bytes()
    assert token.encode() not in raw


def test_invalid_link_and_unauthenticated_access(env):
    app, _, _ = env
    anon = TestClient(app, base_url=BASE)
    assert anon.get("/p/not-a-real-token", follow_redirects=False).status_code == 404
    for path in ("/api/client/me", "/api/client/songs", "/api/client/songs/1", "/api/client/versions/1/stream"):
        assert anon.get(path).status_code == 401


def test_revoked_and_expired_links_stop_working_immediately(env):
    app, settings, admin = env
    client, link_id, token = new_client(app, admin)
    assert client.get("/api/client/me").status_code == 200
    admin.post(f"/api/links/{link_id}/revoke")
    assert client.get("/api/client/me").status_code == 401
    assert TestClient(app, base_url=BASE).get(f"/p/{token}", follow_redirects=False).status_code == 404

    client2, link2, _ = new_client(app, admin, label="Short")
    with db.open_db(settings.db_path) as conn:
        conn.execute("UPDATE client_link SET expires_at = '2000-01-01T00:00:00Z' WHERE id = ?", (link2,))
    assert client2.get("/api/client/me").status_code == 401


def test_links_can_be_renamed_extended_turned_off_and_back_on(env):
    app, settings, admin = env
    client, link_id, token = new_client(app, admin, label="Nora", expires_days=7)
    assert admin.patch(f"/api/links/{link_id}", json={"label": "  Nora M.  ", "expires_days": 30}).json()["label"] == "Nora M."
    with db.open_db(settings.db_path) as conn:
        first = conn.execute("SELECT expires_at FROM client_link WHERE id = ?", (link_id,)).fetchone()[0]
    assert first > now_iso(timedelta(days=29))
    assert admin.patch(f"/api/links/{link_id}", json={"never_expires": True}).json()["expires_at"] is None
    assert admin.patch(f"/api/links/{link_id}", json={"expires_days": 3, "never_expires": True}).status_code == 422
    assert admin.patch(f"/api/links/{link_id}", json={"label": "   "}).status_code == 422
    assert admin.patch("/api/links/9999", json={"label": "x"}).status_code == 404

    admin.post(f"/api/links/{link_id}/revoke")
    assert client.get("/api/client/me").status_code == 401
    assert admin.post(f"/api/links/{link_id}/restore").status_code == 200
    again = TestClient(app, base_url=BASE)
    assert again.get(f"/p/{token}", follow_redirects=False).status_code == 303  # the same URL works again
    assert admin.post("/api/links/9999/restore").status_code == 404


def test_an_expired_link_needs_a_new_expiry_before_it_can_be_turned_on(env):
    app, settings, admin = env
    _, link_id, token = new_client(app, admin, label="Short")
    admin.post(f"/api/links/{link_id}/revoke")
    with db.open_db(settings.db_path) as conn:
        conn.execute("UPDATE client_link SET expires_at = '2000-01-01T00:00:00Z' WHERE id = ?", (link_id,))
    assert admin.post(f"/api/links/{link_id}/restore").status_code == 409
    assert admin.patch(f"/api/links/{link_id}", json={"expires_days": 14}).json()["expired"] is False
    assert admin.post(f"/api/links/{link_id}/restore").status_code == 200
    assert TestClient(app, base_url=BASE).get(f"/p/{token}", follow_redirects=False).status_code == 303


def test_all_links_are_listed_with_their_project(env):
    app, settings, admin = env
    new_client(app, admin, label="Alex")
    _, second, _ = new_client(app, admin, label="Nora")
    admin.post(f"/api/links/{second}/revoke")
    rows = admin.get("/api/links").json()
    assert [r["label"] for r in rows] == ["Nora", "Alex"] and rows[0]["revoked"] is True
    assert rows[0]["project"] == "Client" and rows[0]["project_id"] and "/p/" in rows[0]["url"]
    assert TestClient(app, base_url=BASE).get("/api/links").status_code == 401


# ---- links that open several projects or all of them ----------------------------------------------------------------


def project_ids(settings):
    with db.open_db(settings.db_path) as conn:
        return {r["name"]: r["id"] for r in conn.execute("SELECT id, name FROM project")}


def open_link(app, token):
    client = TestClient(app, base_url=BASE)
    assert client.get(f"/p/{token}", follow_redirects=False).status_code == 303
    client.headers["X-CSRF-Token"] = client.get("/api/client/me").json()["csrf"]
    return client


def scoped_link(admin, **body):
    r = admin.post("/api/links", json={"label": "Jeremie", **body})
    assert r.status_code == 201, r.text
    return r.json()["id"], r.json()["url"].rsplit("/", 1)[-1]


def test_a_link_for_several_projects_opens_each_of_them(ready):
    app, settings, admin, single = ready
    ids = project_ids(settings)
    assert {s["name"] for s in single.get("/api/client/songs").json()} == {"Song One", "Song Two"}  # one project: as before

    _, token = scoped_link(admin, project_ids=[ids["Client"], ids["Other"]])
    client = open_link(app, token)
    songs = {s["name"]: s["project"] for s in client.get("/api/client/songs").json()}
    assert songs == {"Hidden Song": "Other", "Song One": "Client", "Song Two": "Client"}
    me = client.get("/api/client/me").json()
    assert me["project"] == "Client and Other" and me["projects"] == ["Client", "Other"]
    hidden = song_id(settings, "Hidden Song")
    version = client.get(f"/api/client/songs/{hidden}").json()["latest_version_id"]
    assert client.get(f"/api/client/versions/{version}/stream").status_code == 200
    assert single.get(f"/api/client/songs/{hidden}").status_code == 404  # the one-project link still cannot see it


def test_an_all_projects_link_follows_new_projects_and_skips_archived_ones(ready):
    app, settings, admin, _ = ready
    ids = project_ids(settings)
    link_id, token = scoped_link(admin, all_projects=True)
    client = open_link(app, token)
    assert client.get("/api/client/me").json()["project"] == "All projects"
    assert {s["name"] for s in client.get("/api/client/songs").json()} == {"Song One", "Song Two", "Hidden Song"}

    admin.post(f"/api/projects/{ids['Other']}/archive", json={"archived": True})
    assert {s["name"] for s in client.get("/api/client/songs").json()} == {"Song One", "Song Two"}  # same session still works

    with db.open_db(settings.db_path) as conn:
        conn.execute("INSERT INTO project(name, dropbox_path) VALUES ('Late', '/Late')")
    sync_project(settings, "Late", [entry("/Late/New Song/a.wav"), entry("/Late/New Song/Mixes/New Song_v1.wav", rev="n1")])
    for vid in version_ids(settings, "New Song"):
        admin.post(f"/api/versions/{vid}/publish", json={"published": True})
    assert "New Song" in {s["name"] for s in client.get("/api/client/songs").json()}
    row = next(r for r in admin.get("/api/links").json() if r["id"] == link_id)
    assert row["all_projects"] is True and row["project"] == "All projects"


def test_the_projects_of_a_link_can_change_without_changing_its_url(ready):
    app, settings, admin, _ = ready
    ids = project_ids(settings)
    link_id, token = scoped_link(admin, project_ids=[ids["Client"]])
    client = open_link(app, token)
    assert "Hidden Song" not in {s["name"] for s in client.get("/api/client/songs").json()}

    patched = admin.patch(f"/api/links/{link_id}", json={"project_ids": [ids["Client"], ids["Other"]]}).json()
    assert [p["name"] for p in patched["projects"]] == ["Client", "Other"] and patched["all_projects"] is False
    assert "Hidden Song" in {s["name"] for s in client.get("/api/client/songs").json()}  # live for the open session
    assert open_link(app, token).get("/api/client/me").status_code == 200  # the same URL

    assert admin.patch(f"/api/links/{link_id}", json={"all_projects": True}).json()["all_projects"] is True
    back = admin.patch(f"/api/links/{link_id}", json={"project_ids": [ids["Other"]]}).json()
    assert back["all_projects"] is False and back["project"] == "Other"
    assert "Song One" not in {s["name"] for s in client.get("/api/client/songs").json()}
    assert admin.patch(f"/api/links/{link_id}", json={"all_projects": True, "project_ids": [ids["Client"]]}).status_code == 422
    assert admin.patch(f"/api/links/{link_id}", json={"project_ids": [9999]}).status_code == 404
    assert admin.patch(f"/api/links/{link_id}", json={"project_ids": []}).status_code == 404
    assert admin.post("/api/links", json={"label": "x", "project_ids": []}).status_code == 404


def test_the_per_project_list_shows_the_links_that_open_that_project(ready):
    _, settings, admin, _ = ready
    ids = project_ids(settings)
    scoped_link(admin, project_ids=[ids["Client"], ids["Other"]])
    scoped_link(admin, all_projects=True)
    assert len(admin.get(f"/api/projects/{ids['Other']}/links").json()) == 2  # the two multi links, not the single one
    assert len(admin.get(f"/api/projects/{ids['Client']}/links").json()) == 3


def test_archiving_a_project_only_stops_the_links_that_open_nothing_else(ready):
    app, settings, admin, single = ready
    ids = project_ids(settings)
    _, token = scoped_link(admin, project_ids=[ids["Client"], ids["Other"]])
    both = open_link(app, token)
    admin.post(f"/api/projects/{ids['Client']}/archive", json={"archived": True})
    assert single.get("/api/client/me").status_code == 401
    assert {s["name"] for s in both.get("/api/client/songs").json()} == {"Hidden Song"}
    admin.post(f"/api/projects/{ids['Other']}/archive", json={"archived": True})
    assert both.get("/api/client/me").status_code == 401  # nothing left to open


def test_purging_a_project_keeps_links_that_open_other_projects(ready):
    from app import retention

    app, settings, admin, single = ready
    ids = project_ids(settings)
    multi_id, token = scoped_link(admin, project_ids=[ids["Client"], ids["Other"]])
    both = open_link(app, token)
    both.post("/api/client/identify", json={"name": "Jeremie"})
    with db.open_db(settings.db_path) as conn:
        counts = retention.purge_client_data(conn, ids["Client"])
        left = {r["id"] for r in conn.execute("SELECT id FROM client_link")}
        scope = [r["project_id"] for r in conn.execute("SELECT project_id FROM client_link_project WHERE link_id = ?", (multi_id,))]
        visitors = conn.execute("SELECT COUNT(*) FROM visitor WHERE link_id = ?", (multi_id,)).fetchone()[0]
    assert counts["links"] == 1  # only the link that opened nothing but this project
    assert left == {multi_id} and scope == [ids["Other"]] and visitors == 1


def test_migration_gives_every_existing_link_its_project(tmp_path):
    import sqlite3

    path = tmp_path / "old.db"
    conn = db.connect(path)
    conn.execute("CREATE TABLE schema_version (version INTEGER NOT NULL)")
    for version, script in enumerate(db.MIGRATIONS[:7], start=1):
        for statement in db._split(script):
            conn.execute(statement)
        conn.execute("INSERT INTO schema_version(version) VALUES (?)", (version,))
    conn.execute("INSERT INTO project(name, dropbox_path) VALUES ('Old', '/Old')")
    conn.execute("INSERT INTO client_link(project_id, label, token_hash, token_enc) VALUES (1, 'Jeremie', 'h', x'00')")
    db.migrate(conn)
    row = conn.execute("SELECT all_projects FROM client_link").fetchone()
    scope = conn.execute("SELECT link_id, project_id FROM client_link_project").fetchall()
    conn.close()
    assert isinstance(row, sqlite3.Row) and row["all_projects"] == 0 and [(r[0], r[1]) for r in scope] == [(1, 1)]


def test_client_cookie_does_not_open_admin_api(ready):
    _, _, _, client = ready
    for path in ("/api/projects", "/api/dashboard", "/api/songs/1", "/api/versions/song/1", "/api/dropbox/status"):
        assert client.get(path).status_code == 401, path


# ---- visibility ------------------------------------------------------------------------------------------------


def test_unpublished_versions_and_songs_are_hidden(env):
    app, settings, admin = env
    sync_project(settings, "Client", FILES)
    client, _, _ = new_client(app, admin)
    assert client.get("/api/client/songs").json() == []
    sid = song_id(settings, "Song One")
    assert client.get(f"/api/client/songs/{sid}").status_code == 404
    vid = version_ids(settings, "Song One")[0]
    assert client.get(f"/api/client/versions/{vid}/stream").status_code == 404
    admin.post(f"/api/versions/{vid}/publish", json={"published": True})
    assert [s["name"] for s in client.get("/api/client/songs").json()] == ["Song One"]
    versions_ = client.get(f"/api/client/songs/{sid}").json()["versions"]
    assert [v["version_no"] for v in versions_] == [1]  # v2 still hidden


def test_clients_cannot_cross_projects(ready):
    _, settings, _, client = ready
    hidden_song = song_id(settings, "Hidden Song")
    hidden_version = version_ids(settings, "Hidden Song")[0]
    assert client.get(f"/api/client/songs/{hidden_song}").status_code == 404
    assert client.get(f"/api/client/versions/{hidden_version}/stream").status_code == 404
    assert client.get(f"/api/client/versions/{hidden_version}/comments").status_code == 404
    assert client.post(f"/api/client/versions/{hidden_version}/comments", json={"at": 1, "body": "x"}).status_code == 404
    assert "Hidden Song" not in json.dumps(client.get("/api/client/songs").json())


def test_client_payloads_do_not_leak_internal_data(ready):
    _, settings, admin, client = ready
    sid = song_id(settings, "Song One")
    admin.patch(f"/api/songs/{sid}", json={"notes": "SECRET-PRIVATE-NOTE"})
    text = json.dumps([client.get("/api/client/songs").json(), client.get(f"/api/client/songs/{sid}").json(), client.get("/api/client/me").json()])
    for forbidden in ("SECRET-PRIVATE-NOTE", "/Client/", "dropbox_path", "checklist", "kick.wav", "path_lower"):
        assert forbidden not in text


def test_stream_returns_dropbox_link(ready):
    _, settings, _, client = ready
    vid = version_ids(settings, "Song One")[0]
    assert client.get(f"/api/client/versions/{vid}/stream").json()["url"].startswith("https://dl.dropboxusercontent.com/")


# ---- comments and decisions ------------------------------------------------------------------------------------


def test_comments_need_a_name_csrf_and_same_origin(env):
    app, settings, admin = env
    sync_project(settings, "Client", FILES)
    vid = version_ids(settings, "Song One")[0]
    admin.post(f"/api/versions/{vid}/publish", json={"published": True})
    client, _, _ = new_client(app, admin)
    assert client.post(f"/api/client/versions/{vid}/comments", json={"at": 5, "body": "hi"}).status_code == 409
    client.post("/api/client/identify", json={"name": "Alex"})
    assert client.post(f"/api/client/versions/{vid}/comments", json={"at": 5, "body": "hi"}).status_code == 201
    no_csrf = TestClient(app, base_url=BASE)
    no_csrf.cookies.update(client.cookies)
    assert no_csrf.post(f"/api/client/versions/{vid}/comments", json={"at": 5, "body": "hi"}).status_code == 403
    assert client.post(f"/api/client/versions/{vid}/comments", json={"at": 5, "body": "hi"}, headers={"Origin": "https://evil.example"}).status_code == 403


def test_comment_flow_ownership_and_engineer_reply(ready):
    app, settings, admin, client = ready
    vid = version_ids(settings, "Song One")[0]
    cid = client.post(f"/api/client/versions/{vid}/comments", json={"at": 12.5, "body": "More snare <b>please</b>"}).json()["id"]
    other, _, _ = new_client(app, admin, label="Sam")
    other.post("/api/client/identify", json={"name": "Sam"})
    assert other.delete(f"/api/client/comments/{cid}").status_code == 404  # not Sam's comment
    admin.post("/api/comments", json={"version_id": vid, "parent_id": cid, "body": "Done in v2"})
    listed = client.get(f"/api/client/versions/{vid}/comments").json()
    assert [(c["author"], c["engineer"], c["mine"]) for c in listed] == [("Alex", False, True), ("Engineer", True, False)]
    assert listed[0]["body"] == "More snare <b>please</b>"  # stored verbatim; the UI renders text only
    assert client.delete(f"/api/client/comments/{cid}").status_code == 200


def test_engineer_answers_a_decision(ready):
    app, settings, admin, client = ready
    vid = version_ids(settings, "Song One")[0]
    with db.open_db(settings.db_path) as conn:
        song_id = conn.execute("SELECT song_id FROM mix_version WHERE id = ?", (vid,)).fetchone()["song_id"]
        latest = conn.execute("SELECT id FROM mix_version WHERE song_id = ? ORDER BY version_no DESC", (song_id,)).fetchone()["id"]
    assert client.post(f"/api/client/songs/{song_id}/request-changes", json={"version_id": latest, "note": "Rounder please"}).status_code == 200
    versions = admin.get(f"/api/versions/song/{song_id}").json()
    approval = next(a for v in versions for a in v["approvals"])
    assert approval["note"] == "Rounder please"
    version_id = next(v["id"] for v in versions if v["approvals"])
    r = admin.post("/api/comments", json={"version_id": version_id, "approval_id": approval["id"], "body": "On it, v2 tomorrow"})
    assert r.status_code == 201
    # the client reads it as an Engineer comment in the player, the admin list ties it to the decision
    listed = client.get(f"/api/client/versions/{version_id}/comments").json()
    assert [(c["author"], c["engineer"], c["body"]) for c in listed] == [("Engineer", True, "On it, v2 tomorrow")]
    versions = admin.get(f"/api/versions/song/{song_id}").json()
    assert [c["approval_id"] for v in versions for c in v["comments"]] == [approval["id"]]
    # wrong decision, or both targets at once, are refused
    assert admin.post("/api/comments", json={"version_id": version_id, "approval_id": 9999, "body": "x"}).status_code == 404
    other = next(v["id"] for v in versions if v["id"] != version_id) if len(versions) > 1 else None
    if other:
        assert admin.post("/api/comments", json={"version_id": other, "approval_id": approval["id"], "body": "x"}).status_code == 404
    assert admin.post("/api/comments", json={"version_id": version_id, "approval_id": approval["id"], "parent_id": 1, "body": "x"}).status_code in (404, 422)
    # the answer goes with the decision it belongs to
    with db.open_db(settings.db_path) as conn:
        conn.execute("DELETE FROM approval WHERE id = ?", (approval["id"],))
        assert conn.execute("SELECT COUNT(*) FROM comment WHERE approval_id IS NOT NULL").fetchone()[0] == 0


def test_comment_rate_limit(ready):
    _, settings, _, client = ready
    vid = version_ids(settings, "Song One")[0]
    codes = [client.post(f"/api/client/versions/{vid}/comments", json={"at": 1, "body": f"c{i}"}).status_code for i in range(42)]
    assert codes.count(201) == 40 and codes[-1] == 429


def test_approval_applies_to_latest_version_only_and_updates_status(ready):
    _, settings, admin, client = ready
    sid = song_id(settings, "Song One")
    v1, v2 = version_ids(settings, "Song One")
    assert client.post(f"/api/client/songs/{sid}/approve", json={"version_id": v1}).status_code == 409
    r = client.post(f"/api/client/songs/{sid}/request-changes", json={"version_id": v2, "note": "Vocals too quiet"})
    assert r.status_code == 200 and r.json()["state"] == "revision"
    assert admin.get(f"/api/songs/{sid}").json()["status"] == "revision"
    assert client.post(f"/api/client/songs/{sid}/approve", json={"version_id": v2}).json()["state"] == "approved"
    assert admin.get(f"/api/songs/{sid}").json()["status"] == "approved"
    titles = [n["title"] for n in admin.get("/api/notifications").json()["items"]]
    assert any("approved Song One" in t for t in titles) and any("requested changes on Song One" in t for t in titles)
    # Approving settles the song: its earlier change request is read, the approval itself is still news.
    unread = {n["title"]: n["unread"] for n in admin.get("/api/notifications").json()["items"]}
    assert not unread[next(t for t in titles if "requested changes on Song One" in t)]
    assert unread[next(t for t in titles if "approved Song One" in t)]
    # Publishing again sends the song back to review.
    admin.post(f"/api/versions/{v2}/publish", json={"published": True})
    assert admin.get(f"/api/songs/{sid}").json()["status"] == "in_review"


# ---- privacy ---------------------------------------------------------------------------------------------------


def test_self_service_erasure(ready):
    app, settings, admin, client = ready
    vid = version_ids(settings, "Song One")[0]
    client.post(f"/api/client/versions/{vid}/comments", json={"at": 1, "body": "mine"})
    assert client.post("/api/client/forget").status_code == 200
    assert client.get("/api/client/me").status_code == 401
    with db.open_db(settings.db_path) as conn:
        assert conn.execute("SELECT COUNT(*) FROM visitor").fetchone()[0] == 0
        assert conn.execute("SELECT COUNT(*) FROM comment").fetchone()[0] == 0


def test_admin_export_and_erase_visitor(ready):
    _, settings, admin, client = ready
    vid = version_ids(settings, "Song One")[0]
    client.post(f"/api/client/versions/{vid}/comments", json={"at": 61, "body": "Nice"})
    with db.open_db(settings.db_path) as conn:
        pid = conn.execute("SELECT id FROM project WHERE name='Client'").fetchone()[0]
    visitors = admin.get(f"/api/projects/{pid}/visitors").json()
    assert visitors[0]["display_name"] == "Alex" and visitors[0]["comments"] == 1
    exported = admin.get(f"/api/visitors/{visitors[0]['id']}/export").json()
    assert exported["comments"][0]["body"] == "Nice" and exported["comments"][0]["song"] == "Song One"
    assert admin.delete(f"/api/visitors/{visitors[0]['id']}").status_code == 200
    assert admin.get(f"/api/projects/{pid}/visitors").json() == []


def test_privacy_contact_is_public_and_pages_are_served(env):
    app, _, admin = env
    admin.put("/api/settings/privacy", json={"contact": "privacy@example.org"})
    anon = TestClient(app, base_url=BASE)
    assert anon.get("/api/client/privacy-contact").json()["contact"] == "privacy@example.org"
    assert "privacy notice" in anon.get("/privacy").text.lower()
    assert anon.get("/c/").status_code == 200


def test_admin_client_management_requires_admin(env):
    app, _, _ = env
    anon = TestClient(app, base_url=BASE)
    for path in ("/api/projects/1/links", "/api/projects/1/visitors", "/api/versions/song/1", "/api/settings/privacy"):
        assert anon.get(path).status_code == 401, path
    assert anon.post("/api/versions/1/publish", json={"published": True}).status_code == 401


def test_comment_rate_limit_uses_a_rolling_hour(ready):
    _, settings, _, client = ready
    vid = version_ids(settings, "Song One")[0]
    with db.open_db(settings.db_path) as conn:
        vis = conn.execute("SELECT id FROM visitor").fetchone()[0]
        for _ in range(45):  # 45 comments written 2 hours ago must not count
            conn.execute("INSERT INTO comment(version_id, visitor_id, author_name, body, created_at) VALUES (?,?,?,?,?)",
                         (vid, vis, "Alex", "old", auth.now_iso(-__import__("datetime").timedelta(hours=2))))
    assert client.post(f"/api/client/versions/{vid}/comments", json={"at": 1, "body": "fresh"}).status_code == 201


def test_song_list_reports_latest_published_version(ready):
    _, settings, admin, client = ready
    song = client.get("/api/client/songs").json()[0]
    assert song["version_no"] == 2 and song["sent_at"] and song["state"] in {"in_review", "to_mix", "mixing", "revision", "approved"}


def test_journal_and_search(ready):
    _, settings, admin, client = ready
    sid = client.get("/api/client/songs").json()[0]["id"]
    vid = client.get(f"/api/client/songs/{sid}").json()["latest_version_id"]
    assert client.post(f"/api/client/versions/{vid}/comments", json={"at": 65, "body": "Vocal too dry here"}).status_code in (200, 201)
    assert client.post(f"/api/client/songs/{sid}/approve", json={"version_id": vid, "note": "Love it"}).status_code == 200

    events = admin.get("/api/journal").json()
    kinds = {e["kind"] for e in events}
    assert {"comment", "decision", "published"} <= kinds
    comment = next(e for e in events if e["kind"] == "comment")
    assert comment["who"] == "Alex" and "1:05" in comment["text"] and comment["detail"] == "Vocal too dry here"
    assert next(e for e in events if e["kind"] == "decision")["text"].startswith("approved ")
    assert all(e["kind"] == "comment" for e in admin.get("/api/journal?kind=comment").json())
    assert [e["kind"] for e in admin.get("/api/journal?q=dry").json()] == ["comment"]

    hits = admin.get("/api/search?q=song").json()
    assert {"Song", "Comment"} - {h["type"] for h in hits} == {"Comment"} and all(h["href"].startswith("#/") for h in hits)
    assert any(h["type"] == "Comment" for h in admin.get("/api/search?q=too dry").json())
    assert admin.get("/api/search?q=x").json() == []  # too short
    assert admin.get("/api/search?q=%25").json() == []  # LIKE wildcards are escaped
    assert TestClient(admin.app, base_url=BASE).get("/api/journal").status_code == 401


def test_delivery_link_per_client(ready):
    _, settings, admin, client = ready
    with db.open_db(settings.db_path) as conn:
        pid = conn.execute("SELECT id FROM project WHERE name = 'Client'").fetchone()[0]
    sid = client.get("/api/client/songs").json()[0]["id"]
    vid = client.get(f"/api/client/songs/{sid}").json()["latest_version_id"]
    assert admin.get(f"/api/projects/{pid}/deliverables").json()["approved"] == []  # nothing approved yet
    assert client.post(f"/api/client/songs/{sid}/approve", json={"version_id": vid, "note": ""}).status_code == 200
    cand = admin.get(f"/api/projects/{pid}/deliverables").json()
    assert [a["version_id"] for a in cand["approved"]] == [vid] and cand["files"]

    # a file from another project cannot be added
    with db.open_db(settings.db_path) as conn:
        other = conn.execute("SELECT f.id FROM file f JOIN project p ON p.id = f.project_id WHERE p.name = 'Other' LIMIT 1").fetchone()[0]
    assert admin.post(f"/api/projects/{pid}/deliveries", json={"label": "Alex", "items": [{"file_id": other}]}).status_code == 404
    assert admin.post(f"/api/projects/{pid}/deliveries", json={"label": "Alex", "items": [{}]}).status_code == 422

    res = admin.post(f"/api/projects/{pid}/deliveries", json={"label": "Alex", "message": "Thanks!", "items": [{"version_id": vid}, {"file_id": cand["files"][0]["id"]}]})
    assert res.status_code == 201
    url = res.json()["url"]
    token = url.rsplit("/", 1)[1]

    visitor = TestClient(admin.app, base_url=BASE)
    assert visitor.get("/api/delivery").status_code == 401  # no cookie, no access
    assert visitor.get("/d/wrong-token").status_code == 404
    opened = visitor.get(f"/d/{token}", follow_redirects=False)
    assert opened.status_code == 303 and "HttpOnly" in opened.headers["set-cookie"]
    visitor.cookies.set("__Host-mixledger_delivery", token)
    info = visitor.get("/api/delivery").json()
    assert info["label"] == "Alex" and len(info["items"]) == 2 and info["message"] == "Thanks!"
    dl = visitor.get(f"/api/delivery/items/{info['items'][0]['id']}/download", follow_redirects=False)
    assert dl.status_code == 302 and dl.headers["location"].startswith("https://dl.dropboxusercontent.com/")
    assert visitor.get("/api/delivery/items/99999/download").status_code == 404

    listed = admin.get(f"/api/projects/{pid}/deliveries").json()[0]
    assert listed["status"] == "opened" and listed["downloads"] == 1 and listed["url"] == url

    assert admin.post(f"/api/deliveries/{listed['id']}/revoke").status_code == 200
    assert visitor.get("/api/delivery").status_code == 401
    assert admin.get(f"/api/projects/{pid}/deliveries").json()[0]["status"] == "revoked"
