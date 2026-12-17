"""Client-facing pages and API (reached through a private project link)."""

from __future__ import annotations

import json
import secrets
from datetime import timedelta
from pathlib import Path

from fastapi import APIRouter, Depends, HTTPException, Request, Response
from fastapi.responses import FileResponse, RedirectResponse
from pydantic import BaseModel, Field

from .. import client as client_mod
from .. import db, songs
from .. import dropbox as dbx_mod
from ..auth import now_iso
from ..config import Settings
from .auth import check_origin, get_settings

STATIC = Path(__file__).resolve().parent.parent / "static"

pages = APIRouter()
api = APIRouter()

SAFE = {"GET", "HEAD", "OPTIONS"}
COMMENTS_PER_HOUR = 40


# ---- pages ----------------------------------------------------------------------------------------------------


@pages.get("/p/{token}", include_in_schema=False)
def open_link(token: str, settings: Settings = Depends(get_settings)):
    """Swaps the secret token in the URL for a cookie, then redirects to a clean URL."""
    with db.open_db(settings.db_path) as conn:
        opened = client_mod.open_session(conn, token[:128])
    if not opened:
        return FileResponse(STATIC / "invalid-link.html", status_code=404)
    cookie, _ = opened
    response = RedirectResponse("/c/", status_code=303)
    response.set_cookie(
        client_mod.CLIENT_COOKIE, cookie, max_age=client_mod.SESSION_DAYS * 86400,
        httponly=True, secure=settings.cookie_secure, samesite="lax", path="/",
    )
    return response


@pages.get("/c/", include_in_schema=False)
def client_page():
    return FileResponse(STATIC / "client.html")


@pages.get("/privacy", include_in_schema=False)
def privacy_page():
    return FileResponse(STATIC / "privacy.html")


# ---- auth dependency -------------------------------------------------------------------------------------------


def require_client(request: Request, settings: Settings = Depends(get_settings)) -> dict:
    with db.open_db(settings.db_path) as conn:
        ctx = client_mod.get_context(conn, request.cookies.get(client_mod.CLIENT_COOKIE))
        if ctx and ctx["visitor_id"]:
            conn.execute("UPDATE visitor SET last_seen_at = strftime('%Y-%m-%dT%H:%M:%SZ','now') WHERE id = ?", (ctx["visitor_id"],))
    if not ctx:
        raise HTTPException(401, "This link is no longer valid.")
    if request.method not in SAFE:
        check_origin(request, settings)
        if not secrets.compare_digest(request.headers.get("x-csrf-token", ""), ctx["csrf_token"]):
            raise HTTPException(403, "Invalid CSRF token.")
    return ctx


def need_visitor(ctx: dict) -> int:
    if not ctx["visitor_id"]:
        raise HTTPException(409, "Please enter your name first.")
    return ctx["visitor_id"]


def _in(ids: list[int]) -> str:
    """"?,?,?" for a list of project ids (always at least one: a client context has at least one project)."""
    return ",".join("?" * len(ids))


def _visible_song(conn, ctx: dict, song_id: int):
    """A song is visible only inside the link's projects, and only if it has a published, available version."""
    row = conn.execute(
        f"""SELECT s.* FROM song s WHERE s.id = ? AND s.project_id IN ({_in(ctx['project_ids'])}) AND s.ignored = 0
           AND EXISTS (SELECT 1 FROM mix_version v WHERE v.song_id = s.id AND v.published = 1 AND v.available = 1)""",  # nosec B608: only placeholders are interpolated
        (song_id, *ctx["project_ids"]),
    ).fetchone()
    if not row:
        raise HTTPException(404, "Song not found.")
    return row


def _visible_version(conn, ctx: dict, version_id: int):
    row = conn.execute(
        f"""SELECT v.* FROM mix_version v JOIN song s ON s.id = v.song_id
           WHERE v.id = ? AND v.published = 1 AND v.available = 1 AND s.project_id IN ({_in(ctx['project_ids'])}) AND s.ignored = 0""",  # nosec B608: only placeholders are interpolated
        (version_id, *ctx["project_ids"]),
    ).fetchone()
    if not row:
        raise HTTPException(404, "Version not found.")
    return row


def _versions(conn, song_id: int) -> list[dict]:
    rows = conn.execute(
        """SELECT id, version_no, path_display, published_at, duration_seconds, label, note, lufs FROM mix_version
           WHERE song_id = ? AND published = 1 AND available = 1 ORDER BY version_no, id""",
        (song_id,),
    ).fetchall()
    return [
        {
            "id": r["id"],
            "version_no": r["version_no"],
            "file": r["path_display"].rsplit("/", 1)[-1],
            "published_at": r["published_at"],
            "duration": r["duration_seconds"],
            "label": r["label"],
            "note": r["note"],
            "lufs": r["lufs"],
        }
        for r in rows
    ]


# ---- session ---------------------------------------------------------------------------------------------------


@api.get("/me")
def me(ctx: dict = Depends(require_client)):
    return {
        "project": ctx["project_name"],
        "projects": list(ctx["project_names"].values()),
        "name": ctx["display_name"],
        "csrf": ctx["csrf_token"],
    }


class NameBody(BaseModel):
    name: str = Field(min_length=1, max_length=80)


@api.post("/identify")
def identify(body: NameBody, ctx: dict = Depends(require_client), settings: Settings = Depends(get_settings)):
    name = client_mod.clean_name(body.name)
    if not name:
        raise HTTPException(422, "Please enter a name.")
    with db.open_db(settings.db_path) as conn:
        if ctx["visitor_id"]:
            conn.execute("UPDATE visitor SET display_name = ? WHERE id = ?", (name, ctx["visitor_id"]))
            # Names on past comments follow the visitor's current name.
            conn.execute("UPDATE comment SET author_name = ? WHERE visitor_id = ?", (name, ctx["visitor_id"]))
        else:
            client_mod.identify(conn, ctx, name)
    return {"name": name}


@api.post("/forget")
def forget(response: Response, ctx: dict = Depends(require_client), settings: Settings = Depends(get_settings)):
    """Self-service erasure: removes the visitor's name, comments and approvals and ends the session."""
    with db.open_db(settings.db_path) as conn:
        if ctx["visitor_id"]:
            client_mod.forget_visitor(conn, ctx["visitor_id"])
        conn.execute("DELETE FROM client_session WHERE token_hash = ?", (ctx["token_hash"],))
    response.delete_cookie(client_mod.CLIENT_COOKIE, path="/")
    return {"ok": True}


# ---- songs and versions ----------------------------------------------------------------------------------------


@api.get("/songs")
def list_songs(ctx: dict = Depends(require_client), settings: Settings = Depends(get_settings)):
    with db.open_db(settings.db_path) as conn:
        out = []
        for s in conn.execute(
            f"""SELECT s.id, s.name, s.status, s.project_id,
                      (SELECT v.version_no FROM mix_version v WHERE v.song_id = s.id AND v.published = 1 AND v.available = 1 ORDER BY v.version_no DESC LIMIT 1) AS version_no,
                      (SELECT v.label FROM mix_version v WHERE v.song_id = s.id AND v.published = 1 AND v.available = 1 ORDER BY v.version_no DESC LIMIT 1) AS version_label,
                      (SELECT v.published_at FROM mix_version v WHERE v.song_id = s.id AND v.published = 1 AND v.available = 1 ORDER BY v.version_no DESC LIMIT 1) AS sent_at
               FROM song s
               WHERE s.project_id IN ({_in(ctx['project_ids'])}) AND s.ignored = 0
               AND EXISTS (SELECT 1 FROM mix_version v WHERE v.song_id = s.id AND v.published = 1 AND v.available = 1)
               ORDER BY s.name COLLATE NOCASE""",  # nosec B608: only placeholders are interpolated
            ctx["project_ids"],
        ):
            out.append({
                "id": s["id"], "name": s["name"], "status": client_mod.STATUS_LABELS[s["status"]], "state": s["status"],
                "version_no": s["version_no"], "version_label": s["version_label"] or "", "sent_at": s["sent_at"],
                "project": ctx["project_names"][s["project_id"]],
            })
    return out


@api.get("/songs/{song_id}")
def song(song_id: int, ctx: dict = Depends(require_client), settings: Settings = Depends(get_settings)):
    with db.open_db(settings.db_path) as conn:
        s = _visible_song(conn, ctx, song_id)
        versions = _versions(conn, song_id)
        refs = conn.execute(
            "SELECT id, label, lufs FROM reference_track WHERE song_id = ? AND published = 1 ORDER BY id", (song_id,)
        ).fetchall()
    return {
        "references": [{"id": r["id"], "label": r["label"], "lufs": r["lufs"]} for r in refs],
        "id": s["id"],
        "name": s["name"],
        "project": ctx["project_names"][s["project_id"]],
        "status": client_mod.STATUS_LABELS[s["status"]],
        "state": s["status"],
        "versions": versions,
        "latest_version_id": versions[-1]["id"] if versions else None,
    }


@api.get("/versions/{version_id}/stream")
def stream(version_id: int, ctx: dict = Depends(require_client), settings: Settings = Depends(get_settings)):
    """Returns a short-lived Dropbox link; the browser streams the audio straight from Dropbox."""
    with db.open_db(settings.db_path) as conn:
        v = _visible_version(conn, ctx, version_id)
        try:
            url = dbx_mod.Dropbox(conn, settings).get_temporary_link(v["path_lower"])
        except dbx_mod.DropboxError:
            raise HTTPException(502, "The audio is temporarily unavailable.") from None
    return {"url": url, "lufs": v["lufs"]}


@api.get("/references/{ref_id}/stream")
def reference_stream(ref_id: int, ctx: dict = Depends(require_client), settings: Settings = Depends(get_settings)):
    """A reference track the engineer chose to share, only for songs visible to this link."""
    with db.open_db(settings.db_path) as conn:
        row = conn.execute(
            f"""SELECT r.path_lower, r.lufs FROM reference_track r JOIN song s ON s.id = r.song_id
               WHERE r.id = ? AND r.published = 1 AND s.project_id IN ({_in(ctx['project_ids'])}) AND s.ignored = 0
               AND EXISTS (SELECT 1 FROM mix_version v WHERE v.song_id = s.id AND v.published = 1 AND v.available = 1)""",  # nosec B608: only placeholders are interpolated
            (ref_id, *ctx["project_ids"]),
        ).fetchone()
        if not row:
            raise HTTPException(404, "Reference not found.")
        try:
            url = dbx_mod.Dropbox(conn, settings).get_temporary_link(row["path_lower"])
        except dbx_mod.DropboxError:
            raise HTTPException(502, "The audio is temporarily unavailable.") from None
    return {"url": url, "lufs": row["lufs"]}


@api.get("/versions/{version_id}/peaks")
def peaks(version_id: int, ctx: dict = Depends(require_client), settings: Settings = Depends(get_settings)):
    with db.open_db(settings.db_path) as conn:
        v = _visible_version(conn, ctx, version_id)
    if not v["peaks_json"]:
        return {"ready": False}
    return {"ready": True, "duration": v["duration_seconds"], "peaks": json.loads(v["peaks_json"])}


# ---- comments --------------------------------------------------------------------------------------------------


def _comment_dict(r, mine: int | None) -> dict:
    return {
        "id": r["id"],
        "author": r["author_name"],
        "engineer": bool(r["is_engineer"]),
        "mine": r["visitor_id"] is not None and r["visitor_id"] == mine,
        "parent_id": r["parent_id"],
        "at": r["at_seconds"],
        "body": r["body"],
        "created_at": r["created_at"],
        "resolved": r["resolved_at"] is not None,
    }


@api.get("/versions/{version_id}/comments")
def list_comments(version_id: int, ctx: dict = Depends(require_client), settings: Settings = Depends(get_settings)):
    with db.open_db(settings.db_path) as conn:
        _visible_version(conn, ctx, version_id)
        rows = conn.execute("SELECT * FROM comment WHERE version_id = ? ORDER BY at_seconds, id", (version_id,)).fetchall()
    return [_comment_dict(r, ctx["visitor_id"]) for r in rows]


class CommentBody(BaseModel):
    at: float = Field(ge=0, le=86400)
    body: str = Field(min_length=1, max_length=2000)


@api.post("/versions/{version_id}/comments", status_code=201)
def add_comment(
    version_id: int, body: CommentBody, ctx: dict = Depends(require_client), settings: Settings = Depends(get_settings)
):
    visitor = need_visitor(ctx)
    text = body.body.strip()
    if not text:
        raise HTTPException(422, "Comment is empty.")
    with db.open_db(settings.db_path) as conn:
        v = _visible_version(conn, ctx, version_id)
        recent = conn.execute(
            "SELECT COUNT(*) FROM comment WHERE visitor_id = ? AND created_at > ?",
            (visitor, now_iso(-timedelta(hours=1))),
        ).fetchone()[0]
        if recent >= COMMENTS_PER_HOUR:
            raise HTTPException(429, "Too many comments in a short time. Please try again later.")
        cur = conn.execute(
            "INSERT INTO comment(version_id, visitor_id, author_name, at_seconds, body) VALUES (?,?,?,?,?)",
            (version_id, visitor, ctx["display_name"], round(body.at, 2), text),
        )
        s = conn.execute("SELECT s.id, s.name, s.project_id FROM song s WHERE s.id = ?", (v["song_id"],)).fetchone()
        songs.notify(
            conn, "comment", f"New feedback on {s['name']}", f"{ctx['display_name']} left a comment on v{v['version_no']}",
            s["project_id"], s["id"], coalesce=True,
        )
    return {"id": cur.lastrowid}


@api.delete("/comments/{comment_id}")
def delete_comment(comment_id: int, ctx: dict = Depends(require_client), settings: Settings = Depends(get_settings)):
    visitor = need_visitor(ctx)
    with db.open_db(settings.db_path) as conn:
        cur = conn.execute(
            f"""DELETE FROM comment WHERE id = ? AND visitor_id = ?
               AND version_id IN (SELECT v.id FROM mix_version v JOIN song s ON s.id = v.song_id WHERE s.project_id IN ({_in(ctx['project_ids'])}))""",  # nosec B608: only placeholders are interpolated
            (comment_id, visitor, *ctx["project_ids"]),
        )
    if not cur.rowcount:
        raise HTTPException(404, "Comment not found.")
    return {"ok": True}


# ---- approval --------------------------------------------------------------------------------------------------


class DecisionBody(BaseModel):
    version_id: int
    note: str = Field("", max_length=1000)


def _decide(song_id: int, body: DecisionBody, ctx: dict, settings: Settings, kind: str) -> dict:
    visitor = need_visitor(ctx)
    with db.open_db(settings.db_path) as conn:
        s = _visible_song(conn, ctx, song_id)
        v = _visible_version(conn, ctx, body.version_id)
        latest = _versions(conn, song_id)[-1]["id"]
        if v["song_id"] != song_id or v["id"] != latest:
            raise HTTPException(409, "Only the latest version can be approved or sent back.")
        new_status = "approved" if kind == "approved" else "revision"
        conn.execute("BEGIN")
        conn.execute(
            "INSERT INTO approval(song_id, version_id, visitor_id, kind, note) VALUES (?,?,?,?,?)",
            (song_id, v["id"], visitor, kind, body.note.strip()),
        )
        conn.execute(
            "UPDATE song SET status = ?, status_changed_at = strftime('%Y-%m-%dT%H:%M:%SZ','now') WHERE id = ?",
            (new_status, song_id),
        )
        if kind == "approved":
            # The song is settled: what was waiting on it (earlier change requests, a lone comment) is no longer news.
            conn.execute(
                """UPDATE notification SET read_at = strftime('%Y-%m-%dT%H:%M:%SZ','now')
                   WHERE read_at IS NULL AND song_id = ? AND (kind IN ('approved','changes_requested') OR (kind = 'comment' AND count = 1))""",
                (song_id,),
            )
        verb = "approved" if kind == "approved" else "requested changes on"
        songs.notify(
            conn, kind, f"{ctx['display_name']} {verb} {s['name']}", f"Version {v['version_no']}" + (f": {body.note.strip()}" if body.note.strip() else ""),
            s["project_id"], song_id,
        )
        conn.execute("COMMIT")
    return {"status": client_mod.STATUS_LABELS[new_status], "state": new_status}


@api.post("/songs/{song_id}/approve")
def approve(song_id: int, body: DecisionBody, ctx: dict = Depends(require_client), settings: Settings = Depends(get_settings)):
    return _decide(song_id, body, ctx, settings, "approved")


@api.post("/songs/{song_id}/request-changes")
def request_changes(song_id: int, body: DecisionBody, ctx: dict = Depends(require_client), settings: Settings = Depends(get_settings)):
    return _decide(song_id, body, ctx, settings, "changes_requested")


@api.get("/privacy-contact")
def privacy_contact(settings: Settings = Depends(get_settings)):
    """Public (no session needed): the contact shown on the privacy page."""
    with db.open_db(settings.db_path) as conn:
        row = conn.execute("SELECT value FROM app_setting WHERE key = 'privacy_contact'").fetchone()
    return {"contact": row["value"] if row else ""}
