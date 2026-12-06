"""Watched projects (Dropbox folders) and the change activity feed."""

from __future__ import annotations

import posixpath

from fastapi import APIRouter, Depends, HTTPException, Query, Request
from pydantic import BaseModel, Field

from .. import db
from .. import dropbox as dbx_mod
from ..auth import now_iso
from ..config import Settings
from .auth import get_settings, require_admin

router = APIRouter()


class ProjectBody(BaseModel):
    dropbox_path: str = Field(min_length=2, max_length=1024)
    name: str | None = Field(None, max_length=120)


@router.get("")
def list_projects(admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    with db.open_db(settings.db_path) as conn:
        rows = conn.execute(
            """SELECT p.id, p.name, p.dropbox_path, p.last_synced_at, p.last_error, p.cursor IS NOT NULL AS baselined,
                      (SELECT COUNT(*) FROM file f WHERE f.project_id = p.id AND f.deleted = 0) AS file_count,
                      (SELECT COUNT(*) FROM change_event e WHERE e.project_id = p.id AND e.seen_at IS NULL) AS unseen
               FROM project p WHERE p.archived_at IS NULL ORDER BY p.name COLLATE NOCASE"""
        ).fetchall()
    return [dict(r) for r in rows]


@router.post("", status_code=201)
def add_project(
    body: ProjectBody,
    request: Request,
    admin: dict = Depends(require_admin),
    settings: Settings = Depends(get_settings),
):
    path = body.dropbox_path.rstrip("/")
    if not path.startswith("/") or ".." in path.split("/"):
        raise HTTPException(422, "Invalid Dropbox path.")
    name = (body.name or posixpath.basename(path)).strip()
    if not name:
        raise HTTPException(422, "A project name is required.")
    with db.open_db(settings.db_path) as conn:
        try:
            meta = dbx_mod.Dropbox(conn, settings).call("files/get_metadata", {"path": path})
        except dbx_mod.NotConnected as exc:
            raise HTTPException(409, str(exc)) from None
        except dbx_mod.PathNotFound:
            raise HTTPException(404, "Folder not found in Dropbox.") from None
        except dbx_mod.DropboxError as exc:
            raise HTTPException(502, str(exc)) from None
        if meta.get(".tag") != "folder":
            raise HTTPException(422, "That path is not a folder.")
        canonical = meta["path_display"]
        if conn.execute("SELECT 1 FROM project WHERE dropbox_path = ? COLLATE NOCASE", (canonical,)).fetchone():
            raise HTTPException(409, "This folder is already being watched.")
        cur = conn.execute("INSERT INTO project(name, dropbox_path) VALUES (?,?)", (name, canonical))
        conn.execute("INSERT INTO audit_log(actor, action, detail) VALUES ('admin','project.added',?)", (name,))
    request.app.state.sync_trigger()
    return {"id": cur.lastrowid, "name": name, "dropbox_path": canonical}


@router.delete("/{project_id}")
def remove_project(project_id: int, admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    with db.open_db(settings.db_path) as conn:
        # Stops watching and deletes MixLedger's index of this folder. Nothing is touched in Dropbox.
        cur = conn.execute("DELETE FROM project WHERE id = ?", (project_id,))
        if cur.rowcount:
            conn.execute("INSERT INTO audit_log(actor, action, detail) VALUES ('admin','project.removed',?)", (str(project_id),))
    if not cur.rowcount:
        raise HTTPException(404, "Project not found.")
    return {"ok": True}


@router.post("/{project_id}/sync")
def sync_now(project_id: int, request: Request, admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    with db.open_db(settings.db_path) as conn:
        if not conn.execute("SELECT 1 FROM project WHERE id = ?", (project_id,)).fetchone():
            raise HTTPException(404, "Project not found.")
    request.app.state.sync_trigger()
    return {"queued": True}


activity_router = APIRouter()


@activity_router.get("")
def activity(
    project_id: int | None = None,
    limit: int = Query(100, ge=1, le=500),
    admin: dict = Depends(require_admin),
    settings: Settings = Depends(get_settings),
):
    sql = """SELECT e.id, e.project_id, p.name AS project, e.path_display, e.kind, e.size, e.at, e.seen_at IS NULL AS unseen
             FROM change_event e JOIN project p ON p.id = e.project_id"""
    args: list = []
    if project_id is not None:
        sql, args = sql + " WHERE e.project_id = ?", [project_id]
    with db.open_db(settings.db_path) as conn:
        rows = conn.execute(sql + " ORDER BY e.at DESC, e.id DESC LIMIT ?", (*args, limit)).fetchall()
    return [dict(r) for r in rows]


@activity_router.post("/seen")
def mark_seen(admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    with db.open_db(settings.db_path) as conn:
        conn.execute("UPDATE change_event SET seen_at = ? WHERE seen_at IS NULL", (now_iso(),))
    return {"ok": True}
