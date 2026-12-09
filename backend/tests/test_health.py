import json
from datetime import UTC, datetime, timedelta

from test_client import FILES, env, sync_project  # noqa: F401

from app import backup, db, health


def stamp(h):
    return (datetime.now(UTC) - timedelta(hours=h)).strftime("%Y-%m-%dT%H:%M:%SZ")


def report(settings):
    with db.open_db(settings.db_path) as conn:
        return health.collect(conn, settings.data_dir), conn


def test_backup_check_states(env):
    _, settings, admin = env
    r, _ = report(settings)
    assert not next(c for c in r["checks"] if c["key"] == "backup")["ok"]  # never ran
    path = settings.data_dir / backup.STATUS_FILE
    path.write_text(json.dumps({"last_success_at": stamp(2), "last_error": None, "last_size": 2048}))
    assert next(c for c in report(settings)[0]["checks"] if c["key"] == "backup")["ok"]
    path.write_text(json.dumps({"last_success_at": stamp(40), "last_error": None}))
    assert not next(c for c in report(settings)[0]["checks"] if c["key"] == "backup")["ok"]  # overdue
    path.write_text(json.dumps({"last_success_at": stamp(2), "last_error": "Upload failed"}))
    assert "Upload failed" in next(c for c in report(settings)[0]["checks"] if c["key"] == "backup")["detail"]


def test_alerts_are_not_duplicated_while_unread(env):
    _, settings, admin = env
    with db.open_db(settings.db_path) as conn:
        rep = health.collect(conn, settings.data_dir)
        first = health.raise_alerts(conn, rep)
        assert first >= 1 and health.raise_alerts(conn, rep) == 0
        conn.execute("UPDATE notification SET read_at = '2026-01-01T00:00:00Z'")
        assert health.raise_alerts(conn, rep) == first  # raised again once acknowledged and still failing


def test_system_endpoint_requires_admin_and_works(env):
    app, settings, admin = env
    from fastapi.testclient import TestClient
    assert TestClient(app, base_url="https://mixledger.test").get("/api/settings/system").status_code == 401
    assert "checks" in admin.get("/api/settings/system").json()


def test_scheduler_completes_a_full_cycle(tmp_path):
    """Regression: a route function named `health` once shadowed the health module, so every scheduler
    cycle died after the Dropbox sync and the health alerts and the retention purge never ran."""
    import os
    import time

    from fastapi.testclient import TestClient

    from app.config import Settings
    from app.main import create_app

    settings = Settings(data_dir=tmp_path, base_url="https://mixledger.test", cookie_secure=True, master_key=os.urandom(32))
    with TestClient(create_app(settings)):  # entering the context starts the lifespan, which wakes the scheduler
        deadline = time.time() + 10
        done = None
        while time.time() < deadline and not done:
            with db.open_db(settings.db_path) as conn:
                done = conn.execute("SELECT value FROM app_setting WHERE key = 'retention_last_run'").fetchone()
            time.sleep(0.2)
    assert done, "the scheduler never reached the retention step"
