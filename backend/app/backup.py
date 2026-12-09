"""Encrypted off-site backups.

A backup is one file: AES-256-GCM over a tar holding a consistent SQLite snapshot, the server secrets file
(needed to decrypt stored Dropbox tokens) and a manifest. It is streamed over SSH to a receiver on the backup
host that can only create new files. The encryption key is separate from every other secret and must also be
kept off this server, otherwise the backups cannot be read after losing it.
"""

from __future__ import annotations

import argparse
import base64
import getpass
import hashlib
import io
import json
import os
import sqlite3
import subprocess
import sys
import tarfile
import tempfile
from datetime import UTC, datetime
from pathlib import Path

from cryptography.hazmat.primitives.ciphers.aead import AESGCM

from . import __version__

MAGIC = b"MLB1"
STATUS_FILE = "backup_status.json"
DEFAULT_ENV_FILE = "/etc/mixledger/mixledger.env"


class BackupError(Exception):
    pass


def _now() -> str:
    return datetime.now(UTC).strftime("%Y-%m-%dT%H:%M:%SZ")


def load_key(raw: str) -> bytes:
    try:
        key = base64.urlsafe_b64decode(raw.strip().encode())
    except Exception as exc:  # noqa: BLE001
        raise BackupError("The backup key is not valid base64.") from exc
    if len(key) != 32:
        raise BackupError("The backup key must decode to exactly 32 bytes.")
    return key


def encrypt(key: bytes, data: bytes) -> bytes:
    nonce = os.urandom(12)
    return MAGIC + nonce + AESGCM(key).encrypt(nonce, data, MAGIC)


def decrypt(key: bytes, blob: bytes) -> bytes:
    if blob[:4] != MAGIC:
        raise BackupError("Not a MixLedger backup (bad header).")
    try:
        return AESGCM(key).decrypt(blob[4:16], blob[16:], MAGIC)
    except Exception as exc:  # noqa: BLE001
        raise BackupError("Wrong key, or the backup is corrupted or was tampered with.") from exc


def snapshot_db(db_path: Path, out_path: Path) -> dict:
    """Consistent copy of the live database (safe while the app writes), verified before use."""
    src = sqlite3.connect(f"file:{db_path}?mode=ro", uri=True, timeout=30)
    try:
        src.execute("VACUUM INTO ?", (str(out_path),))
    finally:
        src.close()
    snap = sqlite3.connect(out_path)
    try:
        if snap.execute("PRAGMA integrity_check").fetchone()[0] != "ok":
            raise BackupError("The database snapshot failed its integrity check.")
        version = snap.execute("SELECT MAX(version) FROM schema_version").fetchone()[0]
        counts = {t: snap.execute(f"SELECT COUNT(*) FROM {t}").fetchone()[0] for t in ("project", "song", "mix_version", "visitor", "comment")}  # nosec B608: table names come from this fixed tuple
    finally:
        snap.close()
    return {"schema_version": version, "counts": counts}


def build_archive(snapshot: Path, env_file: Path, manifest: dict) -> bytes:
    buf = io.BytesIO()
    with tarfile.open(fileobj=buf, mode="w:gz") as tar:
        tar.add(snapshot, arcname="mixledger.db")
        if env_file.exists():
            tar.add(env_file, arcname="mixledger.env")
        raw = json.dumps(manifest, indent=2).encode()
        info = tarfile.TarInfo("manifest.json")
        info.size = len(raw)
        tar.addfile(info, io.BytesIO(raw))
    return buf.getvalue()


def extract_archive(data: bytes, dest: Path) -> dict:
    """Safe extraction: only the three expected names, never any path from inside the archive."""
    dest.mkdir(parents=True, exist_ok=True, mode=0o700)
    wanted = {"mixledger.db", "mixledger.env", "manifest.json"}
    manifest = {}
    with tarfile.open(fileobj=io.BytesIO(data), mode="r:gz") as tar:
        for member in tar.getmembers():
            if member.name not in wanted or not member.isfile():
                raise BackupError(f"Unexpected entry in backup: {member.name!r}")
            content = tar.extractfile(member).read()
            target = dest / member.name
            fd = os.open(target, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
            with os.fdopen(fd, "wb") as fh:
                fh.write(content)
            if member.name == "manifest.json":
                manifest = json.loads(content)
    return manifest


def send(blob: bytes, target: str, port: str, ssh_key: str, known_hosts: str) -> str:
    """Streams the encrypted blob to the receiver; returns the SHA-256 the receiver computed."""
    cmd = [
        "ssh", "-F", "/dev/null", "-i", ssh_key, "-p", port,
        "-o", "BatchMode=yes", "-o", "IdentitiesOnly=yes", "-o", "StrictHostKeyChecking=yes",
        "-o", f"UserKnownHostsFile={known_hosts}", "-o", "ConnectTimeout=20", "-o", "ServerAliveInterval=15",
        target, "mixledger-receive",
    ]
    result = subprocess.run(cmd, input=blob, capture_output=True, timeout=600, check=False)
    if result.returncode != 0:
        raise BackupError(f"Upload failed (ssh exit {result.returncode}): {result.stderr.decode(errors='replace').strip()[:200]}")
    remote_sha = result.stdout.decode().strip().split()[-1] if result.stdout.strip() else ""
    if remote_sha != hashlib.sha256(blob).hexdigest():
        raise BackupError("The backup host reported a different checksum; the upload may be corrupted.")
    return remote_sha


def _write_status(data_dir: Path, update: dict) -> None:
    path = data_dir / STATUS_FILE
    try:
        current = json.loads(path.read_text())
    except (OSError, ValueError):
        current = {}
    current.update(update)
    tmp = path.with_suffix(".tmp")
    tmp.write_text(json.dumps(current))
    os.replace(tmp, path)


def run_backup(env: dict[str, str] | None = None) -> dict:
    env = env or os.environ
    data_dir = Path(env.get("MIXLEDGER_DATA_DIR", "/srv/mixledger"))
    try:
        key = load_key(env["MIXLEDGER_BACKUP_KEY"])
        target, port = env["MIXLEDGER_BACKUP_TARGET"], env.get("MIXLEDGER_BACKUP_PORT", "22")
        creds = Path(env["CREDENTIALS_DIRECTORY"])
        with tempfile.TemporaryDirectory() as tmp:
            snap = Path(tmp) / "snapshot.db"
            info = snapshot_db(data_dir / "mixledger.db", snap)
            manifest = {"created_at": _now(), "app_version": __version__, **info}
            blob = encrypt(key, build_archive(snap, Path(env.get("MIXLEDGER_ENV_FILE", DEFAULT_ENV_FILE)), manifest))
            digest = send(blob, target, port, str(creds / "ssh_key"), str(creds / "known_hosts"))
        result = {"last_success_at": _now(), "last_size": len(blob), "last_sha256": digest, "last_error": None}
    except (BackupError, KeyError, subprocess.TimeoutExpired, OSError, sqlite3.Error) as exc:
        message = f"Missing setting {exc}" if isinstance(exc, KeyError) else str(exc)[:300]
        _write_status(data_dir, {"last_attempt_at": _now(), "last_error": message})
        raise BackupError(message) from None
    _write_status(data_dir, {"last_attempt_at": _now(), **result})
    return result


def verify(blob: bytes, key: bytes, extract_to: Path | None = None) -> dict:
    """Restore drill: decrypt, unpack, integrity-check, and report what the backup contains."""
    with tempfile.TemporaryDirectory() as tmp:
        dest = extract_to or Path(tmp) / "restore"
        manifest = extract_archive(decrypt(key, blob), dest)
        conn = sqlite3.connect(f"file:{dest / 'mixledger.db'}?mode=ro", uri=True)
        try:
            integrity = conn.execute("PRAGMA integrity_check").fetchone()[0]
            admins = conn.execute("SELECT COUNT(*) FROM admin").fetchone()[0]
            counts = {t: conn.execute(f"SELECT COUNT(*) FROM {t}").fetchone()[0] for t in ("project", "song", "mix_version", "visitor", "comment")}  # nosec B608: table names come from this fixed tuple
        finally:
            conn.close()
        return {
            "manifest": manifest, "integrity": integrity, "admins": admins, "counts": counts,
            "has_secrets_file": (dest / "mixledger.env").exists(),
        }


def main() -> int:
    parser = argparse.ArgumentParser(prog="mixledger-backup")
    sub = parser.add_subparsers(dest="command", required=True)
    sub.add_parser("run")
    sub.add_parser("show-key")
    v = sub.add_parser("verify")
    v.add_argument("file")
    v.add_argument("--extract", help="also write the restored files into this (new) directory")
    args = parser.parse_args()
    try:
        if args.command == "run":
            print(json.dumps(run_backup()))
        elif args.command == "show-key":
            print(os.environ["MIXLEDGER_BACKUP_KEY"])
        else:
            raw = os.environ.get("MIXLEDGER_BACKUP_KEY") or getpass.getpass("Backup key: ")
            report = verify(Path(args.file).read_bytes(), load_key(raw), Path(args.extract) if args.extract else None)
            print(json.dumps(report, indent=2))
            return 0 if report["integrity"] == "ok" else 1
    except (BackupError, KeyError) as exc:
        print(f"error: {exc}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
