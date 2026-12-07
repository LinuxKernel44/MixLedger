"""Final delivery: one private link per client listing the approved mixes plus extra Dropbox files chosen case by case."""
from __future__ import annotations

import secrets
from datetime import timedelta
from pathlib import Path

from fastapi import APIRouter, Cookie, Depends, HTTPException
from fastapi.responses import FileResponse, RedirectResponse
from pydantic import BaseModel, Field

from .. import crypto, db, songs
from .. import dropbox as dbx_mod
from ..auth import now_iso, sha256
from ..config import Settings
from .auth import get_settings, require_admin

STATIC = Path(__file__).resolve().parent.parent / "static"
CTX = "delivery.link"
COOKIE = "__Host-mixledger_delivery"
DAYS_DEFAULT = 30

admin_router = APIRouter()  # /api/projects
manage_router = APIRouter()  # /api/deliveries
pages = APIRouter()
public = APIRouter()  # /api/delivery


class Item(BaseModel):
    version_id: int | None = None
    file_id: int | None = None


class NewDelivery(BaseModel):
    label: str = Field(min_length=1, max_length=80)
    message: str = Field("", max_length=1000)
    expires_days: int | None = Field(DAYS_DEFAULT, ge=1, le=365)
    items: list[Item] = Field(min_length=1, max_length=60)


def _project(conn, pid: int):
    row = conn.execute("SELECT * FROM project WHERE id = ?", (pid,)).fetchone()
    if not row:
        raise HTTPException(404, "Project not found.")
    return row


def _name(path_display: str) -> str:
    return path_display.rsplit("/", 1)[-1]


@admin_router.get("/{project_id}/deliverables")
def deliverables(project_id: int, admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    """What can go into a delivery: each approved song's approved file, and every other synced file of the project."""
    with db.open_db(settings.db_path) as conn:
        _project(conn, project_id)
        approved = conn.execute(
            """SELECT v.id AS version_id, v.version_no, v.label, v.size, s.id AS song_id, s.name AS song, v.path_display
               FROM song s JOIN mix_version v ON v.id = (SELECT a.version_id FROM approval a WHERE a.song_id = s.id AND a.kind = 'approved' ORDER BY a.at DESC LIMIT 1)
               WHERE s.project_id = ? AND s.ignored = 0 AND s.status = 'approved' AND v.available = 1 ORDER BY s.name COLLATE NOCASE""",
            (project_id,),
        ).fetchall()
        files = conn.execute(
            "SELECT id, path_display, size FROM file WHERE project_id = ? AND deleted = 0 ORDER BY path_lower LIMIT 500", (project_id,)
        ).fetchall()
    return {
        "approved": [{"version_id": r["version_id"], "song_id": r["song_id"], "song": r["song"], "version_no": r["version_no"],
                      "label": r["label"], "file": _name(r["path_display"]), "size": r["size"]} for r in approved],
        "files": [{"id": r["id"], "path": r["path_display"], "size": r["size"]} for r in files],
    }


@admin_router.post("/{project_id}/deliveries", status_code=201)
def create_delivery(project_id: int, body: NewDelivery, admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    with db.open_db(settings.db_path) as conn:
        _project(conn, project_id)
        rows: list[tuple] = []
        for it in body.items:
            if bool(it.version_id) == bool(it.file_id):
                raise HTTPException(422, "Each item is either an approved version or a project file.")
            if it.version_id:
                v = conn.execute(
                    """SELECT v.id, v.size, v.path_lower, v.path_display, s.id AS song_id, s.name AS song, s.status FROM mix_version v
                       JOIN song s ON s.id = v.song_id WHERE v.id = ? AND s.project_id = ? AND v.available = 1""", (it.version_id, project_id)).fetchone()
                if not v:
                    raise HTTPException(404, "Version not found in this project.")
                rows.append(("approved", v["song_id"], v["id"], f"{v['song']} (approved mix)", v["path_lower"], v["size"]))
            else:
                f = conn.execute("SELECT * FROM file WHERE id = ? AND project_id = ? AND deleted = 0", (it.file_id, project_id)).fetchone()
                if not f:
                    raise HTTPException(404, "File not found in this project.")
                rows.append(("extra", None, None, _name(f["path_display"]), f["path_lower"], f["size"]))
        token = secrets.token_urlsafe(32)
        cur = conn.execute(
            "INSERT INTO delivery(project_id, label, message, token_hash, token_enc, expires_at) VALUES (?,?,?,?,?,?)",
            (project_id, body.label.strip(), body.message.strip(), sha256(token), crypto.encrypt(settings.master_key, token, CTX),
             now_iso(timedelta(days=body.expires_days)) if body.expires_days else None))
        did = cur.lastrowid
        conn.executemany("INSERT INTO delivery_item(delivery_id, kind, song_id, version_id, title, path_lower, size) VALUES (?,?,?,?,?,?,?)",
                         [(did, *r) for r in rows])
        conn.execute("INSERT INTO audit_log(actor, action, detail) VALUES ('admin','delivery.created',?)", (str(did),))
    return {"id": did, "url": f"{settings.base_url}/d/{token}"}


def _status(row) -> str:
    if row["revoked_at"]:
        return "revoked"
    if row["expires_at"] and row["expires_at"] <= now_iso():
        return "expired"
    return "opened" if row["first_opened_at"] else "waiting"


@admin_router.get("/{project_id}/deliveries")
def list_deliveries(project_id: int, admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    with db.open_db(settings.db_path) as conn:
        _project(conn, project_id)
        out = []
        for r in conn.execute("SELECT * FROM delivery WHERE project_id = ? ORDER BY id DESC", (project_id,)):
            items = conn.execute("SELECT title, size FROM delivery_item WHERE delivery_id = ? ORDER BY id", (r["id"],)).fetchall()
            out.append({
                "id": r["id"], "label": r["label"], "message": r["message"], "status": _status(r), "created_at": r["created_at"],
                "expires_at": r["expires_at"], "first_opened_at": r["first_opened_at"], "last_opened_at": r["last_opened_at"],
                "downloads": r["download_count"], "items": [dict(i) for i in items],
                "url": f"{settings.base_url}/d/{crypto.decrypt(settings.master_key, r['token_enc'], CTX)}" if _status(r) in ("waiting", "opened") else None,
            })
    return out


@manage_router.post("/{delivery_id}/revoke")
def revoke(delivery_id: int, admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    with db.open_db(settings.db_path) as conn:
        cur = conn.execute("UPDATE delivery SET revoked_at = ? WHERE id = ? AND revoked_at IS NULL", (now_iso(), delivery_id))
        if cur.rowcount:
            conn.execute("INSERT INTO audit_log(actor, action, detail) VALUES ('admin','delivery.revoked',?)", (str(delivery_id),))
    return {"ok": True}


@manage_router.delete("/{delivery_id}")
def delete(delivery_id: int, admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    with db.open_db(settings.db_path) as conn:
        cur = conn.execute("DELETE FROM delivery WHERE id = ?", (delivery_id,))
    if not cur.rowcount:
        raise HTTPException(404, "Delivery not found.")
    return {"ok": True}


# ---- client side -------------------------------------------------------------------------------------------------


def _live(conn, token: str | None):
    if not token:
        return None
    row = conn.execute(
        """SELECT d.*, p.name AS project FROM delivery d JOIN project p ON p.id = d.project_id
           WHERE d.token_hash = ? AND p.archived_at IS NULL""", (sha256(token[:128]),)).fetchone()
    if not row or row["revoked_at"] or (row["expires_at"] and row["expires_at"] <= now_iso()):
        return None
    return row


@pages.get("/d/{token}", include_in_schema=False)
def open_delivery(token: str, settings: Settings = Depends(get_settings)):
    with db.open_db(settings.db_path) as conn:
        d = _live(conn, token)
        if d:
            conn.execute("UPDATE delivery SET last_opened_at = ?, first_opened_at = COALESCE(first_opened_at, ?) WHERE id = ?", (now_iso(), now_iso(), d["id"]))
            if not d["first_opened_at"]:
                songs.notify(conn, "delivery", f"{d['label']} opened the delivery", d["project"], project_id=d["project_id"])
    if not d:
        return FileResponse(STATIC / "invalid-link.html", status_code=404)
    response = RedirectResponse("/d/", status_code=303)
    response.set_cookie(COOKIE, token[:128], max_age=14 * 86400, httponly=True, secure=settings.cookie_secure, samesite="lax", path="/")
    return response


@pages.get("/d/", include_in_schema=False)
def delivery_page():
    return FileResponse(STATIC / "delivery.html")


@public.get("")
def delivery_info(cookie: str | None = Cookie(None, alias=COOKIE), settings: Settings = Depends(get_settings)):
    with db.open_db(settings.db_path) as conn:
        d = _live(conn, cookie)
        if not d:
            raise HTTPException(401, "This delivery link is not valid.")
        items = conn.execute("SELECT id, kind, title, size FROM delivery_item WHERE delivery_id = ? ORDER BY id", (d["id"],)).fetchall()
    return {"project": d["project"], "label": d["label"], "message": d["message"], "expires_at": d["expires_at"], "items": [dict(i) for i in items]}


@public.get("/items/{item_id}/download")
def download(item_id: int, cookie: str | None = Cookie(None, alias=COOKIE), settings: Settings = Depends(get_settings)):
    with db.open_db(settings.db_path) as conn:
        d = _live(conn, cookie)
        if not d:
            raise HTTPException(401, "This delivery link is not valid.")
        it = conn.execute("SELECT * FROM delivery_item WHERE id = ? AND delivery_id = ?", (item_id, d["id"])).fetchone()
        if not it:
            raise HTTPException(404, "File not found.")
        try:
            url = dbx_mod.Dropbox(conn, settings).get_temporary_link(it["path_lower"])
        except dbx_mod.DropboxError:
            raise HTTPException(502, "This file is temporarily unavailable. Please try again in a few minutes.") from None
        conn.execute("UPDATE delivery SET download_count = download_count + 1 WHERE id = ?", (d["id"],))
        songs.notify(conn, "delivery", f"{d['label']} downloaded from the delivery", d["project"], project_id=d["project_id"], coalesce=True)
    return RedirectResponse(url, status_code=302)
