import array
import json

import pytest
from fastapi.testclient import TestClient

from app import db
from app import dropbox as dbx_mod
from app import versions
from test_client import (BASE, FILES, deleted, entry, env, new_client, ready, song_id,  # noqa: F401
                         sync_project, version_ids)

LOUDNESS_LOG = """
  Integrated loudness:
    I:         -13.8 LUFS
    Threshold: -24.0 LUFS

  Loudness range:
    LRA:         5.1 LU
"""


def test_parse_lufs():
    assert versions.parse_lufs(LOUDNESS_LOG) == -13.8
    assert versions.parse_lufs("nothing here") is None
    assert versions.parse_lufs("  Integrated loudness:\n    I:         -inf LUFS\n") is None


def fake_metadata(monkeypatch, files):
    def call(self, endpoint, payload):
        if endpoint == "files/get_metadata":
            meta = files.get(payload["path"].lower())
            if meta is None:
                raise dbx_mod.PathNotFound
            return meta
        raise AssertionError(endpoint)

    monkeypatch.setattr(dbx_mod.Dropbox, "call", call)


def audio(path, size=1000, tag="file"):
    return {".tag": tag, "path_lower": path.lower(), "path_display": path, "size": size, "rev": "r1"}


def test_manual_version_survives_folder_scanning(ready, monkeypatch):
    _, settings, admin, _ = ready
    fake_metadata(monkeypatch, {"/my own/radio edit.wav": audio("/My Own/Radio Edit.wav")})
    sid = song_id(settings, "Song Two")
    r = admin.post(f"/api/songs/{sid}/versions", json={"dropbox_path": "/My Own/Radio Edit.wav", "label": "Radio edit"})
    assert r.status_code == 201
    sync_project(settings, "Client", FILES, deltas=["reset"])  # a full rescan must not mark the manual version unavailable
    with db.open_db(settings.db_path) as conn:
        row = conn.execute("SELECT source, available, version_no, label FROM mix_version WHERE id = ?", (r.json()["id"],)).fetchone()
    assert (row["source"], row["available"], row["version_no"], row["label"]) == ("manual", 1, 2, "Radio edit")
    assert admin.post(f"/api/songs/{sid}/versions", json={"dropbox_path": "/My Own/Radio Edit.wav"}).status_code == 409


def test_manual_attach_validates_input(ready, monkeypatch):
    _, settings, admin, _ = ready
    fake_metadata(monkeypatch, {"/notes.txt": audio("/notes.txt"), "/folder": audio("/Folder", tag="folder")})
    sid = song_id(settings, "Song Two")
    assert admin.post(f"/api/songs/{sid}/versions", json={"dropbox_path": "/notes.txt"}).status_code == 422
    assert admin.post(f"/api/songs/{sid}/versions", json={"dropbox_path": "/Folder"}).status_code == 422
    assert admin.post(f"/api/songs/{sid}/versions", json={"dropbox_path": "/missing.wav"}).status_code == 404
    assert admin.post(f"/api/songs/{sid}/versions", json={"dropbox_path": "relative.wav"}).status_code == 422
    assert admin.post(f"/api/songs/{sid}/versions", json={"dropbox_path": "/a/../b.wav"}).status_code == 422


def test_label_and_note_reach_the_client_and_delete_rules(ready):
    _, settings, admin, client = ready
    v1, v2 = version_ids(settings, "Song One")
    admin.patch(f"/api/versions/{v2}", json={"label": "Brighter", "note": "Lifted the vocal 1 dB"})
    sid = song_id(settings, "Song One")
    shown = {v["id"]: v for v in client.get(f"/api/client/songs/{sid}").json()["versions"]}
    assert shown[v2]["label"] == "Brighter" and shown[v2]["note"] == "Lifted the vocal 1 dB"
    assert admin.delete(f"/api/versions/{v1}").status_code == 409  # detected, not manual


def test_references_are_hidden_until_shared_and_scoped_to_the_link(ready, monkeypatch):
    _, settings, admin, client = ready
    fake_metadata(monkeypatch, {"/refs/hit.wav": audio("/Refs/Hit.wav")})
    sid = song_id(settings, "Song One")
    rid = admin.post(f"/api/songs/{sid}/references", json={"dropbox_path": "/Refs/Hit.wav", "label": "Reference hit"}).json()["id"]
    assert client.get(f"/api/client/songs/{sid}").json()["references"] == []
    assert client.get(f"/api/client/references/{rid}/stream").status_code == 404
    admin.post(f"/api/references/{rid}/publish", json={"published": True})
    refs = client.get(f"/api/client/songs/{sid}").json()["references"]
    assert [r["label"] for r in refs] == ["Reference hit"] and "path" not in json.dumps(refs)
    assert client.get(f"/api/client/references/{rid}/stream").json()["url"].startswith("https://")
    # A client of another project cannot reach it.
    other, _, _ = new_client(client.app, admin, project_name="Other", label="Sam")
    assert other.get(f"/api/client/references/{rid}/stream").status_code == 404
    admin.post(f"/api/references/{rid}/publish", json={"published": False})
    assert client.get(f"/api/client/references/{rid}/stream").status_code == 404


def test_reference_on_unpublished_song_is_not_reachable(env, monkeypatch):
    app, settings, admin = env
    sync_project(settings, "Client", FILES)
    fake_metadata(monkeypatch, {"/refs/hit.wav": audio("/Refs/Hit.wav")})
    sid = song_id(settings, "Song One")
    rid = admin.post(f"/api/songs/{sid}/references", json={"dropbox_path": "/Refs/Hit.wav", "label": "R"}).json()["id"]
    admin.post(f"/api/references/{rid}/publish", json={"published": True})
    client, _, _ = new_client(app, admin)
    assert client.get(f"/api/client/references/{rid}/stream").status_code == 404  # song has no published mix


def test_loudness_is_measured_for_versions_and_references(ready, monkeypatch):
    _, settings, admin, client = ready
    fake_metadata(monkeypatch, {"/refs/hit.wav": audio("/Refs/Hit.wav")})
    sid = song_id(settings, "Song One")
    rid = admin.post(f"/api/songs/{sid}/references", json={"dropbox_path": "/Refs/Hit.wav", "label": "R"}).json()["id"]
    samples = array.array("h", [1000, -1000] * 400)
    versions.process_pending(settings, decode=lambda url: (samples, -9.5))
    with db.open_db(settings.db_path) as conn:
        assert conn.execute("SELECT lufs FROM reference_track WHERE id = ?", (rid,)).fetchone()[0] == -9.5
        assert conn.execute("SELECT COUNT(*) FROM mix_version WHERE lufs = -9.5").fetchone()[0] >= 3
    vid = version_ids(settings, "Song One")[0]
    assert client.get(f"/api/client/versions/{vid}/stream").json()["lufs"] == -9.5


def test_admin_preview_endpoints(ready):
    _, settings, admin, client = ready
    sid = song_id(settings, "Song One")
    vid = version_ids(settings, "Song One")[0]
    compare = admin.get(f"/api/versions/song/{sid}/compare").json()
    assert [v["version_no"] for v in compare["versions"]] == [1, 2]
    assert admin.get(f"/api/versions/{vid}/stream").json()["url"].startswith("https://")
    assert admin.get(f"/api/versions/{vid}/peaks").json() == {"ready": False}
    # Clients must not reach the admin preview or browser endpoints.
    for path in (f"/api/versions/{vid}/stream", f"/api/versions/song/{sid}/compare", "/api/dropbox/browse", f"/api/songs/{sid}/references"):
        assert client.get(path).status_code == 401, path
    anon = TestClient(client.app, base_url=BASE)
    assert anon.get(f"/api/versions/{vid}/stream").status_code == 401
