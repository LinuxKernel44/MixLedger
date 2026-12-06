import base64
import os

import pytest

from app import db, sync
from app.config import Settings
from app.dropbox import CursorReset


def entry(path, rev="r1", size=10, tag="file"):
    name = path.rsplit("/", 1)[-1]
    return {
        ".tag": tag,
        "name": name,
        "path_lower": path.lower(),
        "path_display": path,
        "rev": rev,
        "size": size,
        "server_modified": "2026-12-01T10:00:00Z",
    }


def deleted(path):
    return {".tag": "deleted", "name": path.rsplit("/", 1)[-1], "path_lower": path.lower(), "path_display": path}


class FakeDropbox:
    """Serves scripted listings: full listing when cursor is None, otherwise the next scripted delta."""

    def __init__(self, full, deltas):
        self.full, self.deltas = full, list(deltas)

    def list_pages(self, path, cursor):
        if cursor is None:
            yield {"entries": self.full, "cursor": "c0", "has_more": False}
            return
        step = self.deltas.pop(0)
        if step == "reset":
            raise CursorReset
        yield {"entries": step, "cursor": f"c{len(self.deltas)}", "has_more": False}


@pytest.fixture()
def conn(tmp_path):
    settings = Settings(data_dir=tmp_path, base_url="https://x", cookie_secure=True, master_key=os.urandom(32))
    c = db.connect(settings.db_path)
    db.migrate(c)
    c.execute("INSERT INTO project(name, dropbox_path) VALUES ('Client', '/Client')")
    return c


def run(conn, fake):
    sync.sync_project(conn, fake, conn.execute("SELECT * FROM project").fetchone())


def events(conn):
    return [(r["kind"], r["path_display"]) for r in conn.execute("SELECT * FROM change_event ORDER BY id")]


def test_baseline_creates_no_events_and_ignores_noise(conn):
    fake = FakeDropbox([entry("/Client/a.wav"), entry("/Client/.DS_Store"), entry("/Client/s", tag="folder")], [])
    run(conn, fake)
    assert events(conn) == []
    assert conn.execute("SELECT COUNT(*) FROM file").fetchone()[0] == 1
    assert conn.execute("SELECT cursor FROM project").fetchone()[0] == "c0"


def test_delta_added_modified_deleted(conn):
    fake = FakeDropbox(
        [entry("/Client/a.wav"), entry("/Client/b.wav")],
        [[entry("/Client/c.wav"), entry("/Client/a.wav", rev="r2"), deleted("/Client/b.wav")]],
    )
    run(conn, fake)
    run(conn, fake)
    assert sorted(events(conn)) == [
        ("added", "/Client/c.wav"),
        ("deleted", "/Client/b.wav"),
        ("modified", "/Client/a.wav"),
    ]


def test_unchanged_rev_emits_nothing(conn):
    fake = FakeDropbox([entry("/Client/a.wav")], [[entry("/Client/a.wav")]])
    run(conn, fake)
    run(conn, fake)
    assert events(conn) == []


def test_deleting_a_folder_deletes_its_files(conn):
    fake = FakeDropbox(
        [entry("/Client/Song1/kick.wav"), entry("/Client/Song1/snare.wav"), entry("/Client/Song10/x.wav")],
        [[deleted("/Client/Song1")]],
    )
    run(conn, fake)
    run(conn, fake)
    assert sorted(events(conn)) == [("deleted", "/Client/Song1/kick.wav"), ("deleted", "/Client/Song1/snare.wav")]
    # Song10 shares a prefix with Song1 but is a different folder and must survive.
    assert conn.execute("SELECT deleted FROM file WHERE path_lower = '/client/song10/x.wav'").fetchone()[0] == 0


def test_readded_file_is_reported_as_added(conn):
    fake = FakeDropbox([entry("/Client/a.wav")], [[deleted("/Client/a.wav")], [entry("/Client/a.wav", rev="r9")]])
    run(conn, fake)
    run(conn, fake)
    run(conn, fake)
    assert [k for k, _ in events(conn)] == ["deleted", "added"]


def test_cursor_reset_relists_and_diffs(conn):
    fake = FakeDropbox([entry("/Client/a.wav"), entry("/Client/b.wav")], ["reset"])
    run(conn, fake)
    # After the reset, the world now has a changed a.wav, no b.wav and a new c.wav.
    fake.full = [entry("/Client/a.wav", rev="r2"), entry("/Client/c.wav")]
    run(conn, fake)
    assert sorted(events(conn)) == [
        ("added", "/Client/c.wav"),
        ("deleted", "/Client/b.wav"),
        ("modified", "/Client/a.wav"),
    ]


def test_like_wildcards_in_folder_names_are_escaped(conn):
    fake = FakeDropbox(
        [entry("/Client/50%_off/a.wav"), entry("/Client/50xyoff/b.wav")],
        [[deleted("/Client/50%_off")]],
    )
    run(conn, fake)
    run(conn, fake)
    assert events(conn) == [("deleted", "/Client/50%_off/a.wav")]
