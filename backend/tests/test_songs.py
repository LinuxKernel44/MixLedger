import os
import time

import pyotp
import pytest
from fastapi.testclient import TestClient
from test_sync import FakeDropbox, entry

from app import auth, db, songs, sync
from app.config import Settings
from app.main import create_app

PASSWORD = "correct horse battery staple"


@pytest.fixture()
def env(tmp_path):
    settings = Settings(data_dir=tmp_path, base_url="https://mixledger.test", cookie_secure=True, master_key=os.urandom(32))
    app = create_app(settings)
    with db.open_db(settings.db_path) as conn:
        secret, _ = auth.create_admin(conn, settings, "david", PASSWORD)
        conn.execute("INSERT INTO project(name, dropbox_path) VALUES ('Client', '/Client')")
    client = TestClient(app, base_url="https://mixledger.test")
    res = client.post(
        "/api/auth/login", json={"username": "david", "password": PASSWORD, "code": pyotp.TOTP(secret).at(int(time.time()))}
    )
    client.headers["X-CSRF-Token"] = res.json()["csrf"]
    return client, settings


def run_sync(settings, fake):
    with db.open_db(settings.db_path) as conn:
        sync.sync_project(conn, fake, conn.execute("SELECT * FROM project").fetchone())


FULL = [
    entry("/Client/Song One/kick.wav"),
    entry("/Client/Song One/snare.wav"),
    entry("/Client/Song One/session.ptx"),
    entry("/Client/Song Two/vox.wav"),
    entry("/Client/Lyrics/lyrics.txt"),  # no audio: not a song
    entry("/Client/demo.wav"),  # loose file in the root: not a song folder
]


def test_detection_creates_songs_with_checklist_and_no_notifications_on_first_sync(env):
    _, settings = env
    run_sync(settings, FakeDropbox(FULL, []))
    with db.open_db(settings.db_path) as conn:
        names = [r["name"] for r in conn.execute("SELECT name FROM song ORDER BY name")]
        assert names == ["Song One", "Song Two"]
        assert conn.execute("SELECT COUNT(*) FROM checklist_item").fetchone()[0] == 2 * len(songs.DEFAULT_CHECKLIST)
        assert conn.execute("SELECT COUNT(*) FROM notification").fetchone()[0] == 0


def test_new_song_and_file_activity_notify_and_coalesce(env):
    _, settings = env
    fake = FakeDropbox(FULL, [[entry("/Client/Song Three/a.wav")], [entry("/Client/Song Three/b.wav")]])
    run_sync(settings, fake)
    run_sync(settings, fake)
    run_sync(settings, fake)
    with db.open_db(settings.db_path) as conn:
        kinds = [(r["kind"], r["count"]) for r in conn.execute("SELECT kind, count FROM notification ORDER BY id")]
        assert ("song", 1) in kinds
        assert ("files", 2) in kinds  # two syncs merged into one unread notification


def test_ignored_song_is_not_recreated(env):
    client, settings = env
    run_sync(settings, FakeDropbox(FULL, [[entry("/Client/Song One/new.wav")]]))
    with db.open_db(settings.db_path) as conn:
        sid = conn.execute("SELECT id FROM song WHERE name='Song One'").fetchone()[0]
    assert client.patch(f"/api/songs/{sid}", json={"ignored": True}).status_code == 200
    run_sync(settings, FakeDropbox(FULL, [[]]))
    with db.open_db(settings.db_path) as conn:
        assert conn.execute("SELECT COUNT(*) FROM song WHERE name='Song One'").fetchone()[0] == 1


def test_sync_error_notifies_once(env):
    _, settings = env

    class Broken(FakeDropbox):
        def list_pages(self, path, cursor):
            from app.dropbox import DropboxError

            raise DropboxError("boom")
            yield

    run_sync(settings, Broken([], []))
    run_sync(settings, Broken([], []))
    with db.open_db(settings.db_path) as conn:
        assert conn.execute("SELECT COUNT(*) FROM notification WHERE kind='sync_error'").fetchone()[0] == 1


def test_status_checklist_and_notes_api(env):
    client, settings = env
    run_sync(settings, FakeDropbox(FULL, []))
    pid = client.get("/api/projects").json()[0]["id"]
    detail = client.get(f"/api/projects/{pid}").json()
    song = next(s for s in detail["songs"] if s["name"] == "Song One")
    assert song["audio_files"] == 2 and song["files"] == 3 and song["checklist_total"] == 6

    assert client.patch(f"/api/songs/{song['id']}", json={"status": "mixing", "notes": "Use the tape plugin"}).status_code == 200
    assert client.patch(f"/api/songs/{song['id']}", json={"status": "bogus"}).status_code == 422
    full = client.get(f"/api/songs/{song['id']}").json()
    assert full["status"] == "mixing" and full["notes"] == "Use the tape plugin"
    assert {f["group"] for f in full["files"]} == {"audio", "session"}
    assert full["files"][0]["path"] == "kick.wav"

    item = full["checklist"][0]["id"]
    client.patch(f"/api/checklist/{item}", json={"done": True})
    assert client.get(f"/api/projects/{pid}").json()["songs"][0]["checklist_done"] in (0, 1)
    new_item = client.post(f"/api/songs/{song['id']}/checklist", json={"label": "Check phase"}).json()["id"]
    assert client.delete(f"/api/checklist/{new_item}").status_code == 200


def test_dashboard_sections(env):
    client, settings = env
    run_sync(settings, FakeDropbox(FULL, [[entry("/Client/Song One/extra.wav")]]))
    run_sync(settings, FakeDropbox(FULL, [[entry("/Client/Song One/extra.wav")]]))
    pid = client.get("/api/projects").json()[0]["id"]
    songs_ = {s["name"]: s["id"] for s in client.get(f"/api/projects/{pid}").json()["songs"]}
    client.patch(f"/api/songs/{songs_['Song One']}", json={"status": "revision"})
    client.patch(f"/api/songs/{songs_['Song Two']}", json={"status": "in_review"})
    d = client.get("/api/dashboard").json()
    assert [s["name"] for s in d["next_up"]] == ["Song One"]
    assert [s["name"] for s in d["awaiting_client"]] == ["Song Two"]
    assert d["progress"][0]["songs"] == 2 and d["progress"][0]["revision"] == 1 and d["progress"][0]["in_review"] == 1


def test_detected_song_cannot_be_deleted_but_manual_can(env):
    client, settings = env
    run_sync(settings, FakeDropbox(FULL, []))
    pid = client.get("/api/projects").json()[0]["id"]
    detected = client.get(f"/api/projects/{pid}").json()["songs"][0]["id"]
    assert client.delete(f"/api/songs/{detected}").status_code == 409
    manual = client.post(f"/api/projects/{pid}/songs", json={"name": "Manual"}).json()["id"]
    assert client.delete(f"/api/songs/{manual}").status_code == 200


def test_unread_notifications_flow_and_template(env):
    client, settings = env
    run_sync(settings, FakeDropbox(FULL, [[entry("/Client/Song Two/more.wav")]]))
    run_sync(settings, FakeDropbox(FULL, [[entry("/Client/Song Two/more.wav")]]))
    assert client.get("/api/notifications").json()["unread"] >= 1
    client.post("/api/notifications/read")
    assert client.get("/api/notifications").json()["unread"] == 0
    assert client.put("/api/settings/checklist-template", json={"items": ["A", " ", "B"]}).json()["items"] == ["A", "B"]


def test_a_notification_can_be_read_on_its_own(env):
    client, settings = env
    run_sync(settings, FakeDropbox(FULL, [[entry("/Client/Song Two/more.wav")]]))
    run_sync(settings, FakeDropbox(FULL, [[entry("/Client/Song Two/more.wav")]]))
    with db.open_db(settings.db_path) as conn:
        conn.execute("INSERT INTO notification(kind, title, body) VALUES ('comment', 'Nora left a comment', '')")
    items = client.get("/api/notifications").json()["items"]
    assert len(items) >= 2 and all(i["unread"] for i in items)
    first, second = items[0]["id"], items[1]["id"]
    assert client.post(f"/api/notifications/{first}/read").status_code == 200
    after = {i["id"]: i["unread"] for i in client.get("/api/notifications").json()["items"]}
    assert after[first] == 0 and after[second] == 1  # only that one
    assert client.post(f"/api/notifications/{first}/read").status_code == 200  # reading twice is fine
    assert client.post("/api/notifications/99999/read").status_code == 404
    anon = TestClient(create_app(settings), base_url="https://mixledger.test")
    assert anon.post(f"/api/notifications/{second}/read").status_code == 401


def test_phase2_requires_admin(env):
    _, settings = env
    anon = TestClient(create_app(settings), base_url="https://mixledger.test")
    for path in ("/api/dashboard", "/api/notifications", "/api/songs/1", "/api/projects/1", "/api/settings/checklist-template"):
        assert anon.get(path).status_code == 401, path


def test_project_level_mixes_folder_is_not_a_song(env):
    _, settings = env
    full = FULL + [entry("/Client/Mixes/Song One_v1.wav"), entry("/Client/mixes/Song Two_v1.wav")]
    run_sync(settings, FakeDropbox(full, []))
    with db.open_db(settings.db_path) as conn:
        assert [r["name"] for r in conn.execute("SELECT name FROM song ORDER BY name")] == ["Song One", "Song Two"]
