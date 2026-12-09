import base64
import io
import json
import os
import sqlite3
import tarfile

import pytest
from test_client import FILES, env, sync_project  # noqa: F401

from app import backup


def key():
    return backup.load_key(base64.urlsafe_b64encode(os.urandom(32)).decode())


def test_encrypt_roundtrip_and_tamper_detection():
    k = key()
    blob = backup.encrypt(k, b"hello")
    assert b"hello" not in blob and backup.decrypt(k, blob) == b"hello"
    with pytest.raises(backup.BackupError):
        backup.decrypt(key(), blob)  # wrong key
    tampered = bytearray(blob)
    tampered[-1] ^= 1
    with pytest.raises(backup.BackupError):
        backup.decrypt(k, bytes(tampered))
    with pytest.raises(backup.BackupError):
        backup.decrypt(k, b"NOPE" + blob[4:])


def test_key_validation():
    with pytest.raises(backup.BackupError):
        backup.load_key("not base64 !!")
    with pytest.raises(backup.BackupError):
        backup.load_key(base64.urlsafe_b64encode(b"short").decode())


def test_full_backup_and_restore_drill(env, tmp_path):
    app, settings, admin = env
    sync_project(settings, "Client", FILES)
    secrets_file = tmp_path / "mixledger.env"
    secrets_file.write_text("MIXLEDGER_MASTER_KEY=abc\n")
    snap = tmp_path / "snap.db"
    info = backup.snapshot_db(settings.db_path, snap)
    assert info["counts"]["song"] == 2
    k = key()
    blob = backup.encrypt(k, backup.build_archive(snap, secrets_file, {"created_at": "now", **info}))
    report = backup.verify(blob, k, tmp_path / "restored")
    assert report["integrity"] == "ok" and report["admins"] == 1 and report["has_secrets_file"]
    assert report["counts"]["song"] == 2 and report["manifest"]["schema_version"] == info["schema_version"]
    assert oct((tmp_path / "restored" / "mixledger.env").stat().st_mode & 0o777) == "0o600"
    restored = sqlite3.connect(tmp_path / "restored" / "mixledger.db")
    assert restored.execute("SELECT COUNT(*) FROM song").fetchone()[0] == 2


def test_extraction_rejects_unexpected_paths(tmp_path):
    buf = io.BytesIO()
    with tarfile.open(fileobj=buf, mode="w:gz") as tar:
        data = b"x"
        info = tarfile.TarInfo("../evil")
        info.size = 1
        tar.addfile(info, io.BytesIO(data))
    with pytest.raises(backup.BackupError):
        backup.extract_archive(buf.getvalue(), tmp_path / "out")


def test_run_backup_sends_and_records_status(env, tmp_path, monkeypatch):
    app, settings, admin = env
    k = base64.urlsafe_b64encode(os.urandom(32)).decode()
    sent = {}

    def fake_send(blob, target, port, ssh_key, known_hosts):
        import hashlib
        sent.update(blob=blob, target=target, port=port)
        return hashlib.sha256(blob).hexdigest()

    monkeypatch.setattr(backup, "send", fake_send)
    creds = tmp_path / "creds"
    creds.mkdir()
    cfg = {"MIXLEDGER_DATA_DIR": str(settings.data_dir), "MIXLEDGER_BACKUP_KEY": k, "MIXLEDGER_BACKUP_TARGET": "u@h",
           "CREDENTIALS_DIRECTORY": str(creds), "MIXLEDGER_ENV_FILE": str(tmp_path / "none.env")}
    result = backup.run_backup(cfg)
    status = json.loads((settings.data_dir / backup.STATUS_FILE).read_text())
    assert status["last_error"] is None and status["last_success_at"] == result["last_success_at"]
    assert backup.verify(sent["blob"], backup.load_key(k))["integrity"] == "ok"
    assert sent["target"] == "u@h" and sent["port"] == "22"


def test_failed_backup_records_error_and_keeps_last_success(env, tmp_path, monkeypatch):
    app, settings, admin = env
    k = base64.urlsafe_b64encode(os.urandom(32)).decode()
    creds = tmp_path / "creds"
    creds.mkdir()
    cfg = {"MIXLEDGER_DATA_DIR": str(settings.data_dir), "MIXLEDGER_BACKUP_KEY": k, "MIXLEDGER_BACKUP_TARGET": "u@h",
           "CREDENTIALS_DIRECTORY": str(creds), "MIXLEDGER_ENV_FILE": str(tmp_path / "none.env")}
    monkeypatch.setattr(backup, "send", lambda *a, **kw: "x")  # checksum mismatch path is in send; here simulate success first
    import hashlib
    monkeypatch.setattr(backup, "send", lambda blob, *a: hashlib.sha256(blob).hexdigest())
    backup.run_backup(cfg)
    first = json.loads((settings.data_dir / backup.STATUS_FILE).read_text())["last_success_at"]

    def boom(*a):
        raise backup.BackupError("Upload failed (ssh exit 255): no route")

    monkeypatch.setattr(backup, "send", boom)
    with pytest.raises(backup.BackupError):
        backup.run_backup(cfg)
    status = json.loads((settings.data_dir / backup.STATUS_FILE).read_text())
    assert status["last_success_at"] == first and "no route" in status["last_error"]


def test_missing_configuration_is_reported_not_crashed(env, tmp_path):
    _, settings, _ = env
    with pytest.raises(backup.BackupError):
        backup.run_backup({"MIXLEDGER_DATA_DIR": str(settings.data_dir)})
