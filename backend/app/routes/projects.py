"""Watched projects (Dropbox folders) and the change activity feed."""

from __future__ import annotations

import posixpath

from fastapi import APIRouter, Depends, HTTPException, Query, Request
from pydantic import BaseModel, Field

from .. import db, retention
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


@router.get("/archived")
def list_archived(admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    with db.open_db(settings.db_path) as conn:
        rows = conn.execute(
            """SELECT id, name, archived_at, retention_hold, client_data_purged_at, purge_warned_at,
                      (SELECT COUNT(*) FROM visitor v JOIN client_link l ON l.id = v.link_id WHERE (l.all_projects = 1 OR EXISTS (SELECT 1 FROM client_link_project cp WHERE cp.link_id = l.id AND cp.project_id = p.id))) AS visitors
               FROM project p WHERE archived_at IS NOT NULL ORDER BY archived_at DESC"""
        ).fetchall()
    return [
        {
            "id": r["id"], "name": r["name"], "archived_at": r["archived_at"], "hold": bool(r["retention_hold"]),
            "purged_at": r["client_data_purged_at"], "visitors": r["visitors"],
            "purge_on": None if (r["retention_hold"] or r["client_data_purged_at"]) else retention.effective_purge_date(r["archived_at"], r["purge_warned_at"]),
        }
        for r in rows
    ]


class ArchiveBody(BaseModel):
    archived: bool


@router.post("/{project_id}/archive")
def archive(project_id: int, body: ArchiveBody, admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    """Archiving ends the project: syncing stops and client links stop working (restoring brings them back)."""
    with db.open_db(settings.db_path) as conn:
        if not conn.execute("SELECT 1 FROM project WHERE id = ?", (project_id,)).fetchone():
            raise HTTPException(404, "Project not found.")
        if body.archived:
            conn.execute("UPDATE project SET archived_at = COALESCE(archived_at, ?), purge_warned_at = NULL WHERE id = ?", (now_iso(), project_id))
            # Links that open only this project stop here; links with other projects keep working for those.
            conn.execute(
                """DELETE FROM client_session WHERE link_id IN (
                       SELECT l.id FROM client_link l JOIN client_link_project cp ON cp.link_id = l.id
                       WHERE l.all_projects = 0 AND cp.project_id = ?
                       AND NOT EXISTS (SELECT 1 FROM client_link_project o JOIN project op ON op.id = o.project_id
                                       WHERE o.link_id = l.id AND o.project_id != ? AND op.archived_at IS NULL))""",
                (project_id, project_id),
            )
        else:
            conn.execute("UPDATE project SET archived_at = NULL, purge_warned_at = NULL WHERE id = ?", (project_id,))
        conn.execute("INSERT INTO audit_log(actor, action, detail) VALUES ('admin', ?, ?)", ("project.archived" if body.archived else "project.restored", str(project_id)))
    return {"ok": True}


class HoldBody(BaseModel):
    hold: bool


@router.post("/{project_id}/retention-hold")
def retention_hold(project_id: int, body: HoldBody, admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    with db.open_db(settings.db_path) as conn:
        cur = conn.execute("UPDATE project SET retention_hold = ?, purge_warned_at = NULL WHERE id = ?", (int(body.hold), project_id))
        if cur.rowcount:
            conn.execute("INSERT INTO audit_log(actor, action, detail) VALUES ('admin', ?, ?)", ("retention.hold_on" if body.hold else "retention.hold_off", str(project_id)))
    if not cur.rowcount:
        raise HTTPException(404, "Project not found.")
    return {"ok": True}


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
