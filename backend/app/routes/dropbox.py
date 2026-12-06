"""Dropbox connection, folder browsing and the webhook endpoint."""

from __future__ import annotations

import hashlib
import hmac
import logging

from fastapi import APIRouter, Depends, HTTPException, Query, Request
from fastapi.responses import PlainTextResponse, RedirectResponse

from .. import db
from .. import dropbox as dbx_mod
from ..config import Settings
from .auth import get_settings, require_admin

router = APIRouter()
log = logging.getLogger("mixledger.dropbox")


def _require_configured(settings: Settings) -> None:
    if not settings.dropbox_app_key or not settings.dropbox_app_secret:
        raise HTTPException(503, "Dropbox app credentials are not configured on the server.")


@router.get("/status")
def status(admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    with db.open_db(settings.db_path) as conn:
        row = conn.execute("SELECT display_name, connected_at, needs_reauth FROM dropbox_connection").fetchone()
    return {
        "configured": bool(settings.dropbox_app_key and settings.dropbox_app_secret),
        "connected": row is not None and not row["needs_reauth"],
        "needs_reauth": bool(row and row["needs_reauth"]),
        "account": row["display_name"] if row else None,
        "connected_at": row["connected_at"] if row else None,
    }


@router.post("/connect")
def connect(admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    _require_configured(settings)
    with db.open_db(settings.db_path) as conn:
        return {"url": dbx_mod.begin_oauth(conn, settings)}


@router.get("/callback")
def callback(
    request: Request,
    admin: dict = Depends(require_admin),
    settings: Settings = Depends(get_settings),
    code: str | None = Query(None, max_length=512),
    state: str | None = Query(None, max_length=256),
    error: str | None = None,
):
    if error or not code or not state:
        return RedirectResponse("/?dropbox=denied", status_code=303)
    _require_configured(settings)
    with db.open_db(settings.db_path) as conn:
        try:
            dbx_mod.finish_oauth(conn, settings, state, code)
        except dbx_mod.DropboxError as exc:
            log.warning("Dropbox OAuth failed: %s", exc)
            return RedirectResponse("/?dropbox=error", status_code=303)
    request.app.state.sync_trigger()
    return RedirectResponse("/?dropbox=connected", status_code=303)


@router.post("/disconnect")
def disconnect(admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    with db.open_db(settings.db_path) as conn:
        if conn.execute("SELECT 1 FROM dropbox_connection").fetchone():
            try:
                dbx_mod.Dropbox(conn, settings).revoke()
            except dbx_mod.DropboxError:
                pass
        conn.execute("DELETE FROM dropbox_connection")
        conn.execute("INSERT INTO audit_log(actor, action) VALUES ('admin', 'dropbox.disconnected')")
    return {"ok": True}


@router.get("/folders")
def folders(
    path: str = Query("", max_length=1024),
    admin: dict = Depends(require_admin),
    settings: Settings = Depends(get_settings),
):
    if path and not path.startswith("/"):
        raise HTTPException(422, "Path must start with a slash.")
    with db.open_db(settings.db_path) as conn:
        try:
            return {"path": path, "folders": dbx_mod.Dropbox(conn, settings).list_subfolders(path)}
        except dbx_mod.NotConnected as exc:
            raise HTTPException(409, str(exc)) from None
        except dbx_mod.PathNotFound:
            raise HTTPException(404, "Folder not found.") from None
        except dbx_mod.DropboxError as exc:
            raise HTTPException(502, str(exc)) from None


@router.get("/webhook", include_in_schema=False)
def webhook_challenge(challenge: str = Query("", max_length=256)):
    # Dropbox verifies the endpoint by expecting the challenge echoed back as plain text.
    return PlainTextResponse(challenge, headers={"X-Content-Type-Options": "nosniff"})


@router.post("/webhook", include_in_schema=False)
async def webhook(request: Request, settings: Settings = Depends(get_settings)):
    body = await request.body()
    expected = hmac.new(settings.dropbox_app_secret.encode(), body, hashlib.sha256).hexdigest()
    given = request.headers.get("x-dropbox-signature", "")
    if not settings.dropbox_app_secret or not hmac.compare_digest(expected, given):
        raise HTTPException(403, "Invalid signature.")
    request.app.state.sync_trigger()  # sync runs in the background; answer Dropbox immediately
    return PlainTextResponse("")
