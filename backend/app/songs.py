"""Songs: detection from Dropbox folders, checklist templates, notifications."""

from __future__ import annotations

import json
import sqlite3

AUDIO_EXT = {"wav", "wave", "aif", "aiff", "flac", "mp3", "m4a", "aac", "ogg", "opus", "wv", "caf"}
SESSION_EXT = {"ptx", "ptf", "logicx", "rpp", "als", "flp", "cpr", "song", "reapeaks", "npr", "bwf"}
STATUSES = ("to_mix", "mixing", "in_review", "revision", "approved")
RESERVED_FOLDER = "mixes"
DEFAULT_CHECKLIST = ["Editing", "Balance", "FX", "Automation", "Bounce", "Master check"]


def ext_of(path: str) -> str:
    name = path.rsplit("/", 1)[-1]
    return name.rsplit(".", 1)[-1].lower() if "." in name else ""


def like_escape(value: str) -> str:
    return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")


def checklist_template(conn: sqlite3.Connection) -> list[str]:
    row = conn.execute("SELECT value FROM app_setting WHERE key = 'checklist_template'").fetchone()
    if row:
        try:
            items = json.loads(row["value"])
            if isinstance(items, list) and all(isinstance(i, str) for i in items):
                return items
        except ValueError:
            pass
    return list(DEFAULT_CHECKLIST)


def _new_song(conn: sqlite3.Connection, project_id: int, name: str, folder_lower: str | None) -> int:
    cur = conn.execute(
        "INSERT INTO song(project_id, name, folder_path_lower) VALUES (?,?,?)", (project_id, name, folder_lower)
    )
    conn.executemany(
        "INSERT INTO checklist_item(song_id, label, position) VALUES (?,?,?)",
        [(cur.lastrowid, label, i) for i, label in enumerate(checklist_template(conn))],
    )
    return cur.lastrowid


def create_manual_song(conn: sqlite3.Connection, project_id: int, name: str) -> int:
    return _new_song(conn, project_id, name, None)


def detect_songs(conn: sqlite3.Connection, project: sqlite3.Row) -> list[tuple[int, str]]:
    """A song is a first-level subfolder of the project folder that contains audio files.

    Returns [(song_id, name)] for songs created now. Folders the admin ignored or renamed are
    never recreated, because the folder path stays on the existing row.
    """
    root_parts = project["dropbox_path"].lower().split("/")
    depth = len(root_parts)  # segments up to and including the project folder
    folders: dict[str, tuple[str, str]] = {}
    for row in conn.execute(
        "SELECT path_lower, path_display FROM file WHERE project_id = ? AND deleted = 0", (project["id"],)
    ):
        if ext_of(row["path_lower"]) not in AUDIO_EXT:
            continue
        lower, display = row["path_lower"].split("/"), row["path_display"].split("/")
        if len(lower) <= depth + 1:  # file sits directly in the project root, not in a song folder
            continue
        if lower[depth] == RESERVED_FOLDER:
            continue  # the project-level Mixes folder holds deliveries, not a song
        folders.setdefault("/".join(lower[: depth + 1]), display[depth])
    known = {r[0] for r in conn.execute("SELECT folder_path_lower FROM song WHERE project_id = ?", (project["id"],))}
    created = []
    for folder_lower, name in sorted(folders.items(), key=lambda kv: kv[1].lower()):
        if folder_lower not in known:
            created.append((_new_song(conn, project["id"], name, folder_lower), name))
    return created


def notify(
    conn: sqlite3.Connection,
    kind: str,
    title: str,
    body: str = "",
    project_id: int | None = None,
    song_id: int | None = None,
    coalesce: bool = False,
    add: int = 1,
) -> None:
    """Creates an in-app notification. With coalesce, bumps an unread one of the same kind/project instead."""
    if coalesce:
        row = conn.execute(
            "SELECT id FROM notification WHERE read_at IS NULL AND kind = ? AND project_id IS ?", (kind, project_id)
        ).fetchone()
        if row:
            conn.execute(
                "UPDATE notification SET count = count + ?, title = ?, body = ?, created_at = strftime('%Y-%m-%dT%H:%M:%SZ','now') WHERE id = ?",
                (add, title, body, row["id"]),
            )
            return
    conn.execute(
        "INSERT INTO notification(kind, title, body, project_id, song_id, count) VALUES (?,?,?,?,?,?)",
        (kind, title, body, project_id, song_id, add),
    )
