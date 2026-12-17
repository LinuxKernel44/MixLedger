"""Songs, checklists, notes, notifications, settings and the dashboard."""

from __future__ import annotations

import json
from datetime import timedelta
from typing import Literal

from fastapi import APIRouter, Depends, HTTPException, Query
from pydantic import BaseModel, Field

from .. import db, songs
from ..auth import now_iso
from ..config import Settings
from .auth import get_settings, require_admin

songs_router = APIRouter()
project_extra = APIRouter()
checklist_router = APIRouter()
notifications_router = APIRouter()
settings_router = APIRouter()
dashboard_router = APIRouter()

Status = Literal["to_mix", "mixing", "in_review", "revision", "approved"]


def _song_or_404(conn, song_id: int):
    row = conn.execute(
        "SELECT s.*, p.name AS project_name, p.dropbox_path FROM song s JOIN project p ON p.id = s.project_id WHERE s.id = ?",
        (song_id,),
    ).fetchone()
    if not row:
        raise HTTPException(404, "Song not found.")
    return row


def _song_files(conn, song) -> list:
    if song["folder_path_lower"] is None:
        return []
    prefix = songs.like_escape(song["folder_path_lower"]) + "/%"
    return conn.execute(
        """SELECT path_display, path_lower, size, server_modified FROM file
           WHERE project_id = ? AND deleted = 0 AND path_lower LIKE ? ESCAPE '\\' ORDER BY path_lower""",
        (song["project_id"], prefix),
    ).fetchall()


def _file_group(path: str) -> str:
    ext = songs.ext_of(path)
    return "audio" if ext in songs.AUDIO_EXT else "session" if ext in songs.SESSION_EXT else "other"


# ---- project detail --------------------------------------------------------------------------------------------


@project_extra.get("/{project_id}")
def project_detail(project_id: int, admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    with db.open_db(settings.db_path) as conn:
        project = conn.execute(
            "SELECT id, name, dropbox_path, notes, last_synced_at, last_error FROM project WHERE id = ?", (project_id,)
        ).fetchone()
        if not project:
            raise HTTPException(404, "Project not found.")
        unseen = conn.execute(
            "SELECT path_lower FROM change_event WHERE project_id = ? AND seen_at IS NULL AND path_lower IS NOT NULL",
            (project_id,),
        ).fetchall()
        out = []
        for s in conn.execute("SELECT * FROM song WHERE project_id = ? ORDER BY name COLLATE NOCASE", (project_id,)):
            files = _song_files(conn, s)
            prefix = (s["folder_path_lower"] or "\0") + "/"
            checks = conn.execute(
                "SELECT COUNT(*) AS total, COALESCE(SUM(done),0) AS done FROM checklist_item WHERE song_id = ?", (s["id"],)
            ).fetchone()
            out.append(
                {
                    "id": s["id"],
                    "name": s["name"],
                    "status": s["status"],
                    "ignored": bool(s["ignored"]),
                    "audio_files": sum(1 for f in files if _file_group(f["path_lower"]) == "audio"),
                    "files": len(files),
                    "last_modified": max((f["server_modified"] for f in files), default=None),
                    "unseen_changes": sum(1 for e in unseen if e["path_lower"].startswith(prefix)),
                    "checklist_done": checks["done"],
                    "checklist_total": checks["total"],
                }
            )
    return {**dict(project), "songs": out}


class ProjectPatch(BaseModel):
    name: str | None = Field(None, min_length=1, max_length=120)
    notes: str | None = Field(None, max_length=20000)


@project_extra.patch("/{project_id}")
def patch_project(
    project_id: int, body: ProjectPatch, admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)
):
    with db.open_db(settings.db_path) as conn:
        if not conn.execute("SELECT 1 FROM project WHERE id = ?", (project_id,)).fetchone():
            raise HTTPException(404, "Project not found.")
        if body.name is not None:
            conn.execute("UPDATE project SET name = ? WHERE id = ?", (body.name.strip(), project_id))
        if body.notes is not None:
            conn.execute("UPDATE project SET notes = ? WHERE id = ?", (body.notes, project_id))
    return {"ok": True}


class NewSong(BaseModel):
    name: str = Field(min_length=1, max_length=120)


@project_extra.post("/{project_id}/songs", status_code=201)
def add_song(
    project_id: int, body: NewSong, admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)
):
    with db.open_db(settings.db_path) as conn:
        if not conn.execute("SELECT 1 FROM project WHERE id = ?", (project_id,)).fetchone():
            raise HTTPException(404, "Project not found.")
        return {"id": songs.create_manual_song(conn, project_id, body.name.strip())}


# ---- songs -----------------------------------------------------------------------------------------------------


@songs_router.get("/{song_id}")
def song_detail(song_id: int, admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    with db.open_db(settings.db_path) as conn:
        s = _song_or_404(conn, song_id)
        files = _song_files(conn, s)
        root_len = len(s["folder_path_lower"]) + 1 if s["folder_path_lower"] else 0
        checklist = conn.execute(
            "SELECT id, label, done FROM checklist_item WHERE song_id = ? ORDER BY position, id", (song_id,)
        ).fetchall()
        events = []
        if s["folder_path_lower"]:
            events = conn.execute(
                """SELECT path_display, kind, size, at, seen_at IS NULL AS unseen FROM change_event
                   WHERE project_id = ? AND path_lower LIKE ? ESCAPE '\\' ORDER BY at DESC, id DESC LIMIT 30""",
                (s["project_id"], songs.like_escape(s["folder_path_lower"]) + "/%"),
            ).fetchall()
    return {
        "id": s["id"],
        "name": s["name"],
        "status": s["status"],
        "status_changed_at": s["status_changed_at"],
        "notes": s["notes"],
        "ignored": bool(s["ignored"]),
        "project": {"id": s["project_id"], "name": s["project_name"]},
        "files": [
            {
                "path": f["path_display"][root_len:] if root_len else f["path_display"],
                "size": f["size"],
                "modified": f["server_modified"],
                "group": _file_group(f["path_lower"]),
            }
            for f in files
        ],
        "checklist": [dict(c) for c in checklist],
        "events": [dict(e) for e in events],
    }


class SongPatch(BaseModel):
    name: str | None = Field(None, min_length=1, max_length=120)
    status: Status | None = None
    notes: str | None = Field(None, max_length=20000)
    ignored: bool | None = None


@songs_router.patch("/{song_id}")
def patch_song(
    song_id: int, body: SongPatch, admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)
):
    with db.open_db(settings.db_path) as conn:
        current = _song_or_404(conn, song_id)
        if body.name is not None:
            conn.execute("UPDATE song SET name = ? WHERE id = ?", (body.name.strip(), song_id))
        if body.notes is not None:
            conn.execute("UPDATE song SET notes = ? WHERE id = ?", (body.notes, song_id))
        if body.ignored is not None:
            conn.execute("UPDATE song SET ignored = ? WHERE id = ?", (int(body.ignored), song_id))
        if body.status is not None and body.status != current["status"]:
            conn.execute(
                "UPDATE song SET status = ?, status_changed_at = ? WHERE id = ?", (body.status, now_iso(), song_id)
            )
    return {"ok": True}


@songs_router.delete("/{song_id}")
def delete_song(song_id: int, admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    """Only for manual songs; detected songs are hidden with `ignored` so they are not recreated."""
    with db.open_db(settings.db_path) as conn:
        s = _song_or_404(conn, song_id)
        if s["folder_path_lower"] is not None:
            raise HTTPException(409, "Detected songs cannot be deleted; ignore them instead.")
        conn.execute("DELETE FROM song WHERE id = ?", (song_id,))
    return {"ok": True}


class NewItem(BaseModel):
    label: str = Field(min_length=1, max_length=120)


@songs_router.post("/{song_id}/checklist", status_code=201)
def add_item(song_id: int, body: NewItem, admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    with db.open_db(settings.db_path) as conn:
        _song_or_404(conn, song_id)
        pos = conn.execute("SELECT COALESCE(MAX(position), -1) + 1 FROM checklist_item WHERE song_id = ?", (song_id,)).fetchone()[0]
        cur = conn.execute(
            "INSERT INTO checklist_item(song_id, label, position) VALUES (?,?,?)", (song_id, body.label.strip(), pos)
        )
    return {"id": cur.lastrowid}


class ItemPatch(BaseModel):
    done: bool | None = None
    label: str | None = Field(None, min_length=1, max_length=120)


@checklist_router.patch("/{item_id}")
def patch_item(item_id: int, body: ItemPatch, admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    with db.open_db(settings.db_path) as conn:
        if not conn.execute("SELECT 1 FROM checklist_item WHERE id = ?", (item_id,)).fetchone():
            raise HTTPException(404, "Item not found.")
        if body.done is not None:
            conn.execute("UPDATE checklist_item SET done = ? WHERE id = ?", (int(body.done), item_id))
        if body.label is not None:
            conn.execute("UPDATE checklist_item SET label = ? WHERE id = ?", (body.label.strip(), item_id))
    return {"ok": True}


@checklist_router.delete("/{item_id}")
def delete_item(item_id: int, admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    with db.open_db(settings.db_path) as conn:
        conn.execute("DELETE FROM checklist_item WHERE id = ?", (item_id,))
    return {"ok": True}


# ---- notifications ---------------------------------------------------------------------------------------------


@notifications_router.get("")
def list_notifications(
    limit: int = Query(50, ge=1, le=200), admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)
):
    with db.open_db(settings.db_path) as conn:
        rows = conn.execute(
            """SELECT id, kind, title, body, project_id, song_id, count, created_at, read_at IS NULL AS unread
               FROM notification ORDER BY created_at DESC, id DESC LIMIT ?""",
            (limit,),
        ).fetchall()
        unread = conn.execute("SELECT COUNT(*) FROM notification WHERE read_at IS NULL").fetchone()[0]
    return {"unread": unread, "items": [dict(r) for r in rows]}


@notifications_router.post("/{notification_id}/read")
def read_notification(notification_id: int, admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    """Marks one notification as read (opening it from the list does this)."""
    with db.open_db(settings.db_path) as conn:
        cur = conn.execute("UPDATE notification SET read_at = COALESCE(read_at, ?) WHERE id = ?", (now_iso(), notification_id))
    if not cur.rowcount:
        raise HTTPException(404, "Notification not found.")
    return {"ok": True}


@notifications_router.post("/read")
def read_notifications(admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    with db.open_db(settings.db_path) as conn:
        conn.execute("UPDATE notification SET read_at = ? WHERE read_at IS NULL", (now_iso(),))
        # Keep the table small: read notifications older than 30 days are not useful.
        conn.execute("DELETE FROM notification WHERE read_at IS NOT NULL AND created_at < ?", (now_iso(-timedelta(days=30)),))
    return {"ok": True}


# ---- settings --------------------------------------------------------------------------------------------------


class ChecklistTemplate(BaseModel):
    items: list[str] = Field(max_length=30)


@settings_router.get("/checklist-template")
def get_template(admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    with db.open_db(settings.db_path) as conn:
        return {"items": songs.checklist_template(conn)}


@settings_router.put("/checklist-template")
def put_template(body: ChecklistTemplate, admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    items = [i.strip()[:120] for i in body.items if i.strip()]
    with db.open_db(settings.db_path) as conn:
        conn.execute(
            "INSERT INTO app_setting(key, value) VALUES ('checklist_template', ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value",
            (json.dumps(items),),
        )
    return {"items": items}


# ---- dashboard -------------------------------------------------------------------------------------------------


@dashboard_router.get("")
def dashboard(admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    with db.open_db(settings.db_path) as conn:
        base = """FROM song s JOIN project p ON p.id = s.project_id
                  WHERE s.ignored = 0 AND p.archived_at IS NULL"""
        changes = conn.execute(
            """SELECT p.id AS project_id, p.name AS project, COUNT(*) AS total,
                      SUM(e.kind = 'added') AS added, SUM(e.kind = 'modified') AS modified,
                      SUM(e.kind = 'deleted') AS deleted, MAX(e.at) AS latest
               FROM change_event e JOIN project p ON p.id = e.project_id
               WHERE e.seen_at IS NULL AND p.archived_at IS NULL GROUP BY p.id ORDER BY latest DESC"""
        ).fetchall()
        next_up = conn.execute(
            f"""SELECT s.id, s.name, s.status, s.status_changed_at, p.name AS project {base}
                AND s.status IN ('revision','mixing','to_mix')
                ORDER BY CASE s.status WHEN 'revision' THEN 0 WHEN 'mixing' THEN 1 ELSE 2 END, s.status_changed_at
                LIMIT 8"""
        ).fetchall()
        awaiting = conn.execute(
            f"""SELECT s.id, s.name, s.status_changed_at, p.name AS project {base}
                AND s.status = 'in_review' ORDER BY s.status_changed_at LIMIT 20"""
        ).fetchall()
        progress = conn.execute(
            """SELECT p.id, p.name, COUNT(s.id) AS songs,
                      SUM(s.status = 'approved') AS approved, SUM(s.status = 'in_review') AS in_review,
                      SUM(s.status = 'revision') AS revision, SUM(s.status = 'mixing') AS mixing,
                      SUM(s.status = 'to_mix') AS to_mix
               FROM project p LEFT JOIN song s ON s.project_id = p.id AND s.ignored = 0
               WHERE p.archived_at IS NULL GROUP BY p.id ORDER BY p.name COLLATE NOCASE"""
        ).fetchall()
        unread = conn.execute("SELECT COUNT(*) FROM notification WHERE read_at IS NULL").fetchone()[0]
    return {
        "unread_notifications": unread,
        "changes": [dict(r) for r in changes],
        "next_up": [dict(r) for r in next_up],
        "awaiting_client": [dict(r) for r in awaiting],
        "progress": [{k: (v or 0) if k not in ("id", "name") else v for k, v in dict(r).items()} for r in progress],
    }


@settings_router.get("/system")
def system_status(admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    from .. import health

    with db.open_db(settings.db_path) as conn:
        return health.collect(conn, settings.data_dir)
