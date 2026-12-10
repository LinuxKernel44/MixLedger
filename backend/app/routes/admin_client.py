"""Admin endpoints for client links, visitors, mix versions and comments."""

from __future__ import annotations

from datetime import timedelta

from fastapi import APIRouter, Depends, HTTPException
from pydantic import BaseModel, Field

from .. import client as client_mod
from .. import db, versions
from ..auth import now_iso
from ..config import Settings
from .auth import get_settings, require_admin

links_router = APIRouter()  # mounted under /api/projects (list/create) and /api/links
project_links = APIRouter()
visitors_router = APIRouter()
versions_router = APIRouter()
comments_router = APIRouter()
privacy_router = APIRouter()


def _project_or_404(conn, project_id: int):
    if not conn.execute("SELECT 1 FROM project WHERE id = ?", (project_id,)).fetchone():
        raise HTTPException(404, "Project not found.")


# ---- links -----------------------------------------------------------------------------------------------------


_LINK_SELECT = """SELECT l.*, (SELECT COUNT(*) FROM visitor v WHERE v.link_id = l.id) AS visitors FROM client_link l"""


def _link_dict(conn, r, settings: Settings, now: str) -> dict:
    scope = conn.execute(
        """SELECT p.id, p.name, p.archived_at FROM client_link_project cp JOIN project p ON p.id = cp.project_id
           WHERE cp.link_id = ? ORDER BY p.name COLLATE NOCASE""",
        (r["id"],),
    ).fetchall()
    every = bool(r["all_projects"])
    open_now = client_mod.accessible_projects(conn, r["id"])
    names = [p["name"] for p in (open_now if every else scope)]
    return {
        "id": r["id"],
        "all_projects": every,
        "projects": [{"id": p["id"], "name": p["name"], "archived": p["archived_at"] is not None} for p in scope],
        # What the older single-project fields said: the first project (or "All projects") and whether nothing is open any more.
        "project_id": scope[0]["id"] if scope else r["project_id"],
        "project": client_mod.scope_label(names, every),
        "project_archived": not open_now,
        "label": r["label"],
        "url": client_mod.link_url(settings, r["token_enc"]),
        "created_at": r["created_at"],
        "expires_at": r["expires_at"],
        "revoked": r["revoked_at"] is not None,
        "expired": r["expires_at"] is not None and r["expires_at"] <= now,
        "last_used_at": r["last_used_at"],
        "visitors": r["visitors"],
    }


@project_links.get("/{project_id}/links")
def list_links(project_id: int, admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    """The links that open this project: the ones listing it and the all-projects ones."""
    with db.open_db(settings.db_path) as conn:
        _project_or_404(conn, project_id)
        rows = conn.execute(
            f"""{_LINK_SELECT} WHERE l.all_projects = 1
                OR EXISTS (SELECT 1 FROM client_link_project cp WHERE cp.link_id = l.id AND cp.project_id = ?)
                ORDER BY l.created_at DESC, l.id DESC""",  # nosec B608: constant SQL, bound parameters
            (project_id,),
        ).fetchall()
        now = now_iso()
        return [_link_dict(conn, r, settings, now) for r in rows]


@links_router.get("")
def list_all_links(admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    """Every client link, newest first (the app's "Links" screen)."""
    with db.open_db(settings.db_path) as conn:
        rows = conn.execute(f"{_LINK_SELECT} ORDER BY l.created_at DESC, l.id DESC").fetchall()  # nosec B608: constant SQL
        now = now_iso()
        return [_link_dict(conn, r, settings, now) for r in rows]


def _existing_projects(conn, ids: list[int]) -> list[int]:
    """The ids in order without duplicates; 404 if one is not a project."""
    unique = list(dict.fromkeys(ids))
    found = {r["id"] for r in conn.execute(f"SELECT id FROM project WHERE id IN ({','.join('?' * len(unique))})", unique)} if unique else set()  # nosec B608: only placeholders are interpolated
    if not unique or found != set(unique):
        raise HTTPException(404, "Project not found.")
    return unique


class NewLink(BaseModel):
    label: str = Field(min_length=1, max_length=80)
    expires_days: int | None = Field(None, ge=1, le=365)


@project_links.post("/{project_id}/links", status_code=201)
def create_link(
    project_id: int, body: NewLink, admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)
):
    with db.open_db(settings.db_path) as conn:
        _project_or_404(conn, project_id)
        link_id, token = client_mod.create_link(conn, settings, [project_id], body.label.strip(), body.expires_days)
    return {"id": link_id, "url": f"{settings.base_url}/p/{token}"}


class NewScopedLink(BaseModel):
    label: str = Field(min_length=1, max_length=80)
    expires_days: int | None = Field(None, ge=1, le=365)
    project_ids: list[int] = Field(default_factory=list, max_length=500)
    all_projects: bool = False


@links_router.post("", status_code=201)
def create_scoped_link(body: NewScopedLink, admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    """A link for several projects, or for all of them (including the ones added later)."""
    with db.open_db(settings.db_path) as conn:
        if body.all_projects:
            anchor = conn.execute("SELECT id FROM project ORDER BY archived_at IS NOT NULL, id LIMIT 1").fetchone()
            if not anchor:
                raise HTTPException(404, "There is no project yet.")
            ids = [anchor["id"]]
        else:
            ids = _existing_projects(conn, body.project_ids)
        link_id, token = client_mod.create_link(conn, settings, ids, body.label.strip(), body.expires_days, body.all_projects)
    return {"id": link_id, "url": f"{settings.base_url}/p/{token}"}


class UpdateLink(BaseModel):
    label: str | None = Field(None, min_length=1, max_length=80)
    expires_days: int | None = Field(None, ge=1, le=365)  # counted from now
    never_expires: bool = False
    # The projects it opens: a list replaces them, `all_projects` true opens every project (also future ones).
    project_ids: list[int] | None = Field(None, max_length=500)
    all_projects: bool | None = None


@links_router.patch("/{link_id}")
def update_link(link_id: int, body: UpdateLink, admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    """Renames a link, moves its expiry and/or changes the projects it opens. A new expiry brings an expired link back to
    life; it does not turn on a link that was turned off (see /restore). The URL never changes."""
    if body.never_expires and body.expires_days is not None:
        raise HTTPException(422, "Choose an expiry or never, not both.")
    with db.open_db(settings.db_path) as conn:
        if not conn.execute("SELECT 1 FROM client_link WHERE id = ?", (link_id,)).fetchone():
            raise HTTPException(404, "Link not found.")
        if body.label is not None and not body.label.strip():
            raise HTTPException(422, "The name cannot be empty.")
        if body.all_projects and body.project_ids:
            raise HTTPException(422, "Choose projects or all projects, not both.")
        ids = _existing_projects(conn, body.project_ids) if body.project_ids is not None else None
        conn.execute("BEGIN")
        if body.label is not None:
            conn.execute("UPDATE client_link SET label = ? WHERE id = ?", (body.label.strip(), link_id))
        if body.all_projects:
            conn.execute("UPDATE client_link SET all_projects = 1 WHERE id = ?", (link_id,))
        elif ids is not None:
            conn.execute("UPDATE client_link SET all_projects = 0, project_id = ? WHERE id = ?", (ids[0], link_id))
            conn.execute("DELETE FROM client_link_project WHERE link_id = ?", (link_id,))
            conn.executemany("INSERT INTO client_link_project(link_id, project_id) VALUES (?,?)", [(link_id, i) for i in ids])
        elif body.all_projects is False:
            conn.execute("UPDATE client_link SET all_projects = 0 WHERE id = ?", (link_id,))
        if body.never_expires:
            conn.execute("UPDATE client_link SET expires_at = NULL WHERE id = ?", (link_id,))
        elif body.expires_days is not None:
            conn.execute("UPDATE client_link SET expires_at = ? WHERE id = ?", (now_iso(timedelta(days=body.expires_days)), link_id))
        conn.execute("INSERT INTO audit_log(actor, action, detail) VALUES ('admin','link.updated',?)", (str(link_id),))
        conn.execute("COMMIT")
        row = conn.execute(f"{_LINK_SELECT} WHERE l.id = ?", (link_id,)).fetchone()  # nosec B608: constant SQL
        return _link_dict(conn, row, settings, now_iso())


@links_router.post("/{link_id}/restore")
def restore_link(link_id: int, admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    """Turns a link back on. The same URL works again; visitors open it afresh (their sessions were closed when it was turned off)."""
    with db.open_db(settings.db_path) as conn:
        row = conn.execute("SELECT revoked_at, expires_at FROM client_link WHERE id = ?", (link_id,)).fetchone()
        if not row:
            raise HTTPException(404, "Link not found.")
        if row["expires_at"] is not None and row["expires_at"] <= now_iso():
            raise HTTPException(409, "This link has expired. Give it a new expiry first.")
        if row["revoked_at"] is not None:
            conn.execute("UPDATE client_link SET revoked_at = NULL WHERE id = ?", (link_id,))
            conn.execute("INSERT INTO audit_log(actor, action, detail) VALUES ('admin','link.restored',?)", (str(link_id),))
    return {"ok": True}


@links_router.post("/{link_id}/revoke")
def revoke_link(link_id: int, admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    with db.open_db(settings.db_path) as conn:
        cur = conn.execute("UPDATE client_link SET revoked_at = ? WHERE id = ? AND revoked_at IS NULL", (now_iso(), link_id))
        conn.execute("DELETE FROM client_session WHERE link_id = ?", (link_id,))
        if cur.rowcount:
            conn.execute("INSERT INTO audit_log(actor, action, detail) VALUES ('admin','link.revoked',?)", (str(link_id),))
    return {"ok": True}


@links_router.delete("/{link_id}")
def delete_link(link_id: int, admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    """Deletes the link AND its visitors' data (names, comments, approvals)."""
    with db.open_db(settings.db_path) as conn:
        cur = conn.execute("DELETE FROM client_link WHERE id = ?", (link_id,))
        if cur.rowcount:
            conn.execute("INSERT INTO audit_log(actor, action, detail) VALUES ('admin','link.deleted',?)", (str(link_id),))
    if not cur.rowcount:
        raise HTTPException(404, "Link not found.")
    return {"ok": True}


# ---- visitors (GDPR access and erasure) ------------------------------------------------------------------------


@project_links.get("/{project_id}/visitors")
def list_visitors(project_id: int, admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    with db.open_db(settings.db_path) as conn:
        _project_or_404(conn, project_id)
        rows = conn.execute(
            f"""SELECT v.id, v.display_name, v.created_at, v.last_seen_at, l.label AS link,
                      (SELECT COUNT(*) FROM comment c WHERE c.visitor_id = v.id) AS comments
               FROM visitor v JOIN client_link l ON l.id = v.link_id JOIN project p ON p.id = ?
               WHERE {client_mod.LINK_COVERS_PROJECT} ORDER BY v.created_at""",  # nosec B608: constant fragment
            (project_id,),
        ).fetchall()
    return [dict(r) for r in rows]


@visitors_router.get("/{visitor_id}/export")
def export_visitor(visitor_id: int, admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    with db.open_db(settings.db_path) as conn:
        if not conn.execute("SELECT 1 FROM visitor WHERE id = ?", (visitor_id,)).fetchone():
            raise HTTPException(404, "Visitor not found.")
        return client_mod.export_visitor(conn, visitor_id)


@visitors_router.delete("/{visitor_id}")
def delete_visitor(visitor_id: int, admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    with db.open_db(settings.db_path) as conn:
        if not conn.execute("SELECT 1 FROM visitor WHERE id = ?", (visitor_id,)).fetchone():
            raise HTTPException(404, "Visitor not found.")
        client_mod.forget_visitor(conn, visitor_id)
        conn.execute("INSERT INTO audit_log(actor, action) VALUES ('admin','visitor.erased')")
    return {"ok": True}


# ---- versions --------------------------------------------------------------------------------------------------


@versions_router.get("/song/{song_id}")
def song_versions(song_id: int, admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    with db.open_db(settings.db_path) as conn:
        if not conn.execute("SELECT 1 FROM song WHERE id = ?", (song_id,)).fetchone():
            raise HTTPException(404, "Song not found.")
        out = []
        for v in conn.execute("SELECT * FROM mix_version WHERE song_id = ? ORDER BY version_no, id", (song_id,)):
            comments = conn.execute("SELECT * FROM comment WHERE version_id = ? ORDER BY at_seconds, id", (v["id"],)).fetchall()
            approvals = conn.execute(
                """SELECT a.id, a.kind, a.note, a.at, vis.display_name FROM approval a
                   JOIN visitor vis ON vis.id = a.visitor_id WHERE a.version_id = ? ORDER BY a.at""",
                (v["id"],),
            ).fetchall()
            out.append(
                {
                    "id": v["id"],
                    "version_no": v["version_no"],
                    "file": v["path_display"].rsplit("/", 1)[-1],
                    "size": v["size"],
                    "label": v["label"],
                    "note": v["note"],
                    "source": v["source"],
                    "lufs": v["lufs"],
                    "available": bool(v["available"]),
                    "published": bool(v["published"]),
                    "published_at": v["published_at"],
                    "duration": v["duration_seconds"],
                    "waveform": "ready" if v["peaks_json"] else ("failed" if v["peaks_attempts"] >= versions.MAX_ATTEMPTS else "pending"),
                    "comments": [
                        {
                            "id": c["id"], "author": c["author_name"], "engineer": bool(c["is_engineer"]), "parent_id": c["parent_id"], "approval_id": c["approval_id"],
                            "at": c["at_seconds"], "body": c["body"], "created_at": c["created_at"], "resolved": c["resolved_at"] is not None,
                        }
                        for c in comments
                    ],
                    "approvals": [dict(a) for a in approvals],
                }
            )
    return out


class PublishBody(BaseModel):
    published: bool


@versions_router.post("/{version_id}/publish")
def publish(version_id: int, body: PublishBody, admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    with db.open_db(settings.db_path) as conn:
        v = conn.execute("SELECT * FROM mix_version WHERE id = ?", (version_id,)).fetchone()
        if not v:
            raise HTTPException(404, "Version not found.")
        if body.published and not v["available"]:
            raise HTTPException(409, "This file is no longer in Dropbox.")
        conn.execute("BEGIN")
        conn.execute(
            "UPDATE mix_version SET published = ?, published_at = ? WHERE id = ?",
            (int(body.published), now_iso() if body.published else None, version_id),
        )
        if body.published:
            # Sending a new mix to the client puts the song back in review.
            conn.execute(
                "UPDATE song SET status = 'in_review', status_changed_at = ? WHERE id = ? AND status != 'in_review'",
                (now_iso(), v["song_id"]),
            )
        conn.execute("COMMIT")
    if body.published:
        versions.wake.set()
    return {"ok": True}


# ---- comments --------------------------------------------------------------------------------------------------


class Reply(BaseModel):
    version_id: int
    parent_id: int | None = None
    approval_id: int | None = None  # answers a client's decision (approval or change request) instead of a timed comment
    at: float = Field(0, ge=0, le=86400)
    body: str = Field(min_length=1, max_length=2000)


@comments_router.post("", status_code=201)
def engineer_comment(body: Reply, admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    with db.open_db(settings.db_path) as conn:
        if not conn.execute("SELECT 1 FROM mix_version WHERE id = ?", (body.version_id,)).fetchone():
            raise HTTPException(404, "Version not found.")
        at = body.at
        if body.parent_id is not None:
            parent = conn.execute("SELECT version_id, at_seconds FROM comment WHERE id = ?", (body.parent_id,)).fetchone()
            if not parent or parent["version_id"] != body.version_id:
                raise HTTPException(404, "Comment not found.")
            at = parent["at_seconds"]
        if body.approval_id is not None:
            if body.parent_id is not None:
                raise HTTPException(422, "Answer either a comment or a decision, not both.")
            if not conn.execute(
                "SELECT 1 FROM approval WHERE id = ? AND version_id = ?", (body.approval_id, body.version_id)
            ).fetchone():
                raise HTTPException(404, "Decision not found.")
            at = 0
        cur = conn.execute(
            "INSERT INTO comment(version_id, visitor_id, author_name, is_engineer, parent_id, approval_id, at_seconds, body) VALUES (?,?,?,?,?,?,?,?)",
            (body.version_id, None, "Engineer", 1, body.parent_id, body.approval_id, at, body.body.strip()),
        )
    return {"id": cur.lastrowid}


class ResolveBody(BaseModel):
    resolved: bool


@comments_router.patch("/{comment_id}")
def resolve_comment(comment_id: int, body: ResolveBody, admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    with db.open_db(settings.db_path) as conn:
        cur = conn.execute("UPDATE comment SET resolved_at = ? WHERE id = ?", (now_iso() if body.resolved else None, comment_id))
    if not cur.rowcount:
        raise HTTPException(404, "Comment not found.")
    return {"ok": True}


@comments_router.delete("/{comment_id}")
def delete_comment(comment_id: int, admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    with db.open_db(settings.db_path) as conn:
        conn.execute("DELETE FROM comment WHERE id = ?", (comment_id,))
    return {"ok": True}


# ---- privacy contact -------------------------------------------------------------------------------------------


class PrivacyBody(BaseModel):
    contact: str = Field(max_length=200)


@privacy_router.get("")
def get_privacy(admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    with db.open_db(settings.db_path) as conn:
        row = conn.execute("SELECT value FROM app_setting WHERE key = 'privacy_contact'").fetchone()
    return {"contact": row["value"] if row else ""}


@privacy_router.put("")
def put_privacy(body: PrivacyBody, admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    with db.open_db(settings.db_path) as conn:
        conn.execute(
            "INSERT INTO app_setting(key, value) VALUES ('privacy_contact', ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value",
            (body.contact.strip(),),
        )
    return {"contact": body.contact.strip()}
