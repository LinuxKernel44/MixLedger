"""Dropbox change detection: indexes watched folders and records added/modified/deleted files."""

from __future__ import annotations

import logging
import sqlite3
import threading

from . import db, songs, versions
from .auth import now_iso
from .config import Settings
from .dropbox import CursorReset, Dropbox, DropboxError, NotConnected, PathNotFound

log = logging.getLogger("mixledger.sync")
_lock = threading.Lock()  # one sync at a time; SQLite and Dropbox cursors are not meant for parallel runs

IGNORED_NAMES = {".ds_store", "desktop.ini", "thumbs.db", ".dropbox", ".dropbox.attr", ".dropbox.cache"}


def _ignored(name: str) -> bool:
    lower = name.lower()
    return lower in IGNORED_NAMES or lower.startswith("~$") or lower.startswith(".~") or lower.endswith(".tmp")


def _event(conn: sqlite3.Connection, pid: int, path: str, kind: str, size: int | None, lower: str) -> None:
    conn.execute(
        "INSERT INTO change_event(project_id, path_display, path_lower, kind, size) VALUES (?,?,?,?,?)",
        (pid, path, lower, kind, size),
    )


def _mark_deleted(conn: sqlite3.Connection, pid: int, path_lower: str, emit: bool) -> None:
    rows = conn.execute(
        """SELECT id, path_lower, path_display, size FROM file
           WHERE project_id = ? AND deleted = 0 AND (path_lower = ? OR path_lower LIKE ? ESCAPE '\\')""",
        (pid, path_lower, path_lower.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "/%"),
    ).fetchall()
    for row in rows:
        conn.execute("UPDATE file SET deleted = 1 WHERE id = ?", (row["id"],))
        if emit:
            _event(conn, pid, row["path_display"], "deleted", row["size"], row["path_lower"])


def apply_entries(conn: sqlite3.Connection, pid: int, entries: list[dict], emit: bool, seen: set[str] | None) -> None:
    for entry in entries:
        tag = entry[".tag"]
        path_lower = entry["path_lower"]
        if tag == "deleted":
            _mark_deleted(conn, pid, path_lower, emit)
            continue
        if tag != "file" or _ignored(entry["name"]):
            continue
        if seen is not None:
            seen.add(path_lower)
        existing = conn.execute(
            "SELECT id, rev, deleted FROM file WHERE project_id = ? AND path_lower = ?", (pid, path_lower)
        ).fetchone()
        if existing is None:
            conn.execute(
                "INSERT INTO file(project_id, path_lower, path_display, size, rev, server_modified) VALUES (?,?,?,?,?,?)",
                (pid, path_lower, entry["path_display"], entry["size"], entry["rev"], entry["server_modified"]),
            )
            if emit:
                _event(conn, pid, entry["path_display"], "added", entry["size"], path_lower)
        elif existing["deleted"] or existing["rev"] != entry["rev"]:
            conn.execute(
                "UPDATE file SET path_display=?, size=?, rev=?, server_modified=?, deleted=0 WHERE id=?",
                (entry["path_display"], entry["size"], entry["rev"], entry["server_modified"], existing["id"]),
            )
            if emit:
                _event(conn, pid, entry["path_display"], "added" if existing["deleted"] else "modified", entry["size"], path_lower)


def _relist(conn: sqlite3.Connection, dbx: Dropbox, project: sqlite3.Row, emit: bool) -> None:
    """Full listing. With emit=True (cursor reset) the result is diffed against the index."""
    pid, seen, cursor = project["id"], set(), None
    for page in dbx.list_pages(project["dropbox_path"], None):
        conn.execute("BEGIN")
        apply_entries(conn, pid, page["entries"], emit, seen)
        conn.execute("COMMIT")
        cursor = page["cursor"]
    conn.execute("BEGIN")
    for row in conn.execute("SELECT path_lower FROM file WHERE project_id = ? AND deleted = 0", (pid,)).fetchall():
        if row["path_lower"] not in seen:
            _mark_deleted(conn, pid, row["path_lower"], emit)
    conn.execute("UPDATE project SET cursor = ? WHERE id = ?", (cursor, pid))
    conn.execute("COMMIT")


def _after_sync(conn: sqlite3.Connection, project: sqlite3.Row, first_sync: bool, last_event_id: int) -> None:
    pid, name = project["id"], project["name"]
    conn.execute("BEGIN")
    created = songs.detect_songs(conn, project)
    conn.execute("COMMIT")
    versions.detect_versions(conn, project)  # manages its own transaction
    conn.execute("BEGIN")
    if not first_sync:
        for song_id, song_name in created:
            songs.notify(conn, "song", f"New song in {name}", song_name, pid, song_id)
        new = conn.execute(
            "SELECT COUNT(*) FROM change_event WHERE project_id = ? AND id > ?", (pid, last_event_id)
        ).fetchone()[0]
        if new:
            songs.notify(conn, "files", f"{name}: new activity in Dropbox", "", pid, coalesce=True, add=new)
            conn.execute(
                "UPDATE notification SET body = count || ' file change(s) detected' WHERE read_at IS NULL AND kind = 'files' AND project_id = ?",
                (pid,),
            )
    conn.execute("COMMIT")


def _record_error(conn: sqlite3.Connection, project: sqlite3.Row, message: str, kind: str = "sync_error") -> None:
    """Stores the error and raises one notification when a project goes from healthy to failing."""
    conn.execute("UPDATE project SET last_error = ? WHERE id = ?", (message, project["id"]))
    if not project["last_error"]:
        songs.notify(conn, kind, f"Sync problem: {project['name']}", message, project["id"], coalesce=True)


def sync_project(conn: sqlite3.Connection, dbx: Dropbox, project: sqlite3.Row) -> None:
    pid = project["id"]
    first_sync = project["cursor"] is None
    last_event_id = conn.execute("SELECT COALESCE(MAX(id), 0) FROM change_event").fetchone()[0]
    try:
        if project["cursor"] is None:
            _relist(conn, dbx, project, emit=False)  # baseline: existing files are not "new"
        else:
            try:
                for page in dbx.list_pages(project["dropbox_path"], project["cursor"]):
                    conn.execute("BEGIN")
                    apply_entries(conn, pid, page["entries"], True, None)
                    conn.execute("UPDATE project SET cursor = ? WHERE id = ?", (page["cursor"], pid))
                    conn.execute("COMMIT")
            except CursorReset:
                _relist(conn, dbx, project, emit=True)
        conn.execute("UPDATE project SET last_synced_at = ?, last_error = NULL WHERE id = ?", (now_iso(), pid))
        _after_sync(conn, project, first_sync, last_event_id)
    except PathNotFound:
        _record_error(conn, project, "Folder not found in Dropbox.")
    except NotConnected as exc:
        _record_error(conn, project, str(exc), kind="reauth")
        raise
    except DropboxError as exc:
        _record_error(conn, project, str(exc))


def sync_all(settings: Settings, only_project: int | None = None, dbx_factory=Dropbox) -> None:
    if not _lock.acquire(blocking=False):
        return
    try:
        with db.open_db(settings.db_path) as conn:
            if not conn.execute("SELECT 1 FROM dropbox_connection").fetchone():
                return
            dbx = dbx_factory(conn, settings)
            query = "SELECT * FROM project WHERE archived_at IS NULL"
            args: tuple = ()
            if only_project is not None:
                query, args = query + " AND id = ?", (only_project,)
            for project in conn.execute(query, args).fetchall():
                try:
                    sync_project(conn, dbx, project)
                except NotConnected:
                    break
                except Exception:  # noqa: BLE001 - one broken project must not stop the others
                    log.exception("Unexpected sync failure for project %s", project["id"])
                    conn.execute("UPDATE project SET last_error = 'Unexpected error; see server log.' WHERE id = ?", (project["id"],))
    finally:
        _lock.release()
