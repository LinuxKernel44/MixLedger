"""Self-monitoring: backup freshness, disk space, Dropbox link, sync freshness. Raises in-app alerts (deduplicated)."""

from __future__ import annotations

import json
import shutil
import sqlite3
from datetime import datetime, timedelta, timezone
from pathlib import Path

from . import songs
from .backup import STATUS_FILE

BACKUP_MAX_AGE_H = 36
DISK_MIN_FREE_GB = 2.0
DISK_MIN_FREE_PCT = 5.0
SYNC_MAX_AGE_H = 3


def _parse(ts: str | None) -> datetime | None:
    try:
        return datetime.strptime(ts, "%Y-%m-%dT%H:%M:%SZ").replace(tzinfo=timezone.utc) if ts else None
    except ValueError:
        return None


def collect(conn: sqlite3.Connection, data_dir: Path, now: datetime | None = None) -> dict:
    now = now or datetime.now(timezone.utc)
    checks: list[dict] = []

    def add(key: str, ok: bool, label: str, detail: str) -> None:
        checks.append({"key": key, "ok": ok, "label": label, "detail": detail})

    # backup
    try:
        st = json.loads((data_dir / STATUS_FILE).read_text())
    except (OSError, ValueError):
        st = None
    if st is None:
        add("backup", False, "Backups", "No backup has run yet.")
    else:
        ok_at = _parse(st.get("last_success_at"))
        stale = ok_at is None or now - ok_at > timedelta(hours=BACKUP_MAX_AGE_H)
        if st.get("last_error") or stale:
            add("backup", False, "Backups", f"Last success: {st.get('last_success_at') or 'never'}." + (f" Last error: {st['last_error']}" if st.get("last_error") else " It is overdue."))
        else:
            add("backup", True, "Backups", f"Last success {st['last_success_at']} ({st.get('last_size', 0) // 1024} KB, stored on the backup host).")
    # disk
    usage = shutil.disk_usage(data_dir)
    free_gb, free_pct = usage.free / 1e9, usage.free * 100 / usage.total
    add("disk", free_gb >= DISK_MIN_FREE_GB and free_pct >= DISK_MIN_FREE_PCT, "Disk space", f"{free_gb:.1f} GB free ({free_pct:.0f}%).")
    # dropbox
    dbx = conn.execute("SELECT needs_reauth FROM dropbox_connection LIMIT 1").fetchone()
    if not dbx:
        add("dropbox", False, "Dropbox", "Not connected.")
    elif dbx["needs_reauth"]:
        add("dropbox", False, "Dropbox", "Access expired or revoked: reconnect it from Projects.")
    else:
        add("dropbox", True, "Dropbox", "Connected.")
        stale = []
        for p in conn.execute("SELECT name, last_synced_at, last_error FROM project WHERE archived_at IS NULL"):
            at = _parse(p["last_synced_at"])
            if p["last_error"] or (at and now - at > timedelta(hours=SYNC_MAX_AGE_H)):
                stale.append(p["name"])
        add("sync", not stale, "Sync", "All projects are up to date." if not stale else f"Problem or stale sync: {', '.join(stale)}.")
    return {"checked_at": now.strftime("%Y-%m-%dT%H:%M:%SZ"), "ok": all(c["ok"] for c in checks), "checks": checks}


def raise_alerts(conn: sqlite3.Connection, report: dict) -> int:
    """One unread alert per failing check; nothing new while it stays unread."""
    created = 0
    for c in report["checks"]:
        if c["ok"] or c["key"] == "dropbox" and c["detail"] == "Not connected.":
            continue
        title = f"Attention: {c['label']}"
        if conn.execute("SELECT 1 FROM notification WHERE kind = 'health' AND title = ? AND read_at IS NULL", (title,)).fetchone():
            continue
        songs.notify(conn, "health", title, c["detail"])
        created += 1
    return created
