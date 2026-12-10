"""Client access: private project links, client sessions, visitors."""

from __future__ import annotations

import re
import secrets
import sqlite3
from datetime import timedelta

from . import crypto
from .auth import now_iso, sha256
from .config import Settings

LINK_CTX = "client.link"
CLIENT_COOKIE = "__Host-mixledger_client"
SESSION_DAYS = 30
NAME_RE = re.compile(r"[\x00-\x1f\x7f]")

STATUS_LABELS = {
    "to_mix": "In progress",
    "mixing": "In progress",
    "in_review": "Ready for your review",
    "revision": "Changes requested, in progress",
    "approved": "Approved",
}


def clean_name(raw: str) -> str:
    return NAME_RE.sub("", raw).strip()[:40]


def create_link(
    conn: sqlite3.Connection,
    settings: Settings,
    project_ids: list[int],
    label: str,
    expires_days: int | None,
    all_projects: bool = False,
) -> tuple[int, str]:
    """Creates a link covering [project_ids], or every non-archived project when [all_projects] (the ids then only anchor it)."""
    token = secrets.token_urlsafe(32)  # 256 bits
    cur = conn.execute(
        "INSERT INTO client_link(project_id, label, token_hash, token_enc, expires_at, all_projects) VALUES (?,?,?,?,?,?)",
        (
            project_ids[0],
            label,
            sha256(token),
            crypto.encrypt(settings.master_key, token, LINK_CTX),
            now_iso(timedelta(days=expires_days)) if expires_days else None,
            int(all_projects),
        ),
    )
    conn.executemany("INSERT OR IGNORE INTO client_link_project(link_id, project_id) VALUES (?,?)", [(cur.lastrowid, pid) for pid in project_ids])
    conn.execute("INSERT INTO audit_log(actor, action, detail) VALUES ('admin','link.created',?)", (str(cur.lastrowid),))
    return cur.lastrowid, token


# SQL fragment: link `l` covers project `p` (every project for an all-projects link).
LINK_COVERS_PROJECT = "(l.all_projects = 1 OR EXISTS (SELECT 1 FROM client_link_project cp WHERE cp.link_id = l.id AND cp.project_id = p.id))"


def accessible_projects(conn: sqlite3.Connection, link_id: int) -> list[sqlite3.Row]:
    """The projects a link opens right now: the ones it covers that are not archived, by name."""
    return conn.execute(
        f"""SELECT p.id, p.name FROM client_link l JOIN project p ON p.archived_at IS NULL
            WHERE l.id = ? AND {LINK_COVERS_PROJECT} ORDER BY p.name COLLATE NOCASE""",  # nosec B608: constant fragment
        (link_id,),
    ).fetchall()


def scope_label(names: list[str], all_projects: bool) -> str:
    """What the client sees as the project: its name, or a summary when the link covers several."""
    if all_projects:
        return "All projects"
    if len(names) <= 1:
        return names[0] if names else ""
    return f"{names[0]} and {len(names) - 1} more" if len(names) > 2 else f"{names[0]} and {names[1]}"


def link_url(settings: Settings, token_enc: bytes) -> str:
    return f"{settings.base_url}/p/{crypto.decrypt(settings.master_key, token_enc, LINK_CTX)}"


def _link_is_live(row: sqlite3.Row | None) -> bool:
    return bool(row) and row["revoked_at"] is None and (row["expires_at"] is None or row["expires_at"] > now_iso())


def open_session(conn: sqlite3.Connection, token: str) -> tuple[str, str] | None:
    """Exchanges a link token for a client session. Returns (cookie_value, csrf) or None if the link is invalid."""
    link = conn.execute("SELECT * FROM client_link WHERE token_hash = ?", (sha256(token),)).fetchone()
    if not _link_is_live(link) or not accessible_projects(conn, link["id"]):
        return None
    session_token, csrf = secrets.token_urlsafe(32), secrets.token_urlsafe(32)
    expires = now_iso(timedelta(days=SESSION_DAYS))
    if link["expires_at"] and link["expires_at"] < expires:
        expires = link["expires_at"]
    conn.execute(
        "INSERT INTO client_session(token_hash, link_id, csrf_token, created_at, expires_at) VALUES (?,?,?,?,?)",
        (sha256(session_token), link["id"], csrf, now_iso(), expires),
    )
    conn.execute("UPDATE client_link SET last_used_at = ? WHERE id = ?", (now_iso(), link["id"]))
    return session_token, csrf


def get_context(conn: sqlite3.Connection, cookie: str | None) -> dict | None:
    """Resolves a client session cookie; every request re-checks that the link is still live."""
    if not cookie:
        return None
    row = conn.execute(
        """SELECT cs.token_hash, cs.csrf_token, cs.visitor_id, cs.expires_at AS session_expires,
                  l.id AS link_id, l.label, l.revoked_at, l.expires_at, l.all_projects, v.display_name
           FROM client_session cs
           JOIN client_link l ON l.id = cs.link_id
           LEFT JOIN visitor v ON v.id = cs.visitor_id
           WHERE cs.token_hash = ?""",
        (sha256(cookie),),
    ).fetchone()
    if not row or row["session_expires"] <= now_iso() or not _link_is_live(row):
        return None
    projects = accessible_projects(conn, row["link_id"])
    if not projects:  # every project of the link is archived
        return None
    ctx = dict(row)
    ctx["project_ids"] = [p["id"] for p in projects]
    ctx["project_names"] = {p["id"]: p["name"] for p in projects}
    ctx["project_name"] = scope_label([p["name"] for p in projects], bool(row["all_projects"]))
    return ctx


def identify(conn: sqlite3.Connection, ctx: dict, name: str) -> int:
    cur = conn.execute("INSERT INTO visitor(link_id, display_name, last_seen_at) VALUES (?,?,?)", (ctx["link_id"], name, now_iso()))
    conn.execute("UPDATE client_session SET visitor_id = ? WHERE token_hash = ?", (cur.lastrowid, ctx["token_hash"]))
    return cur.lastrowid


def forget_visitor(conn: sqlite3.Connection, visitor_id: int) -> None:
    """Erases a visitor and everything tied to them (comments, approvals; sessions are detached)."""
    conn.execute("DELETE FROM client_session WHERE visitor_id = ?", (visitor_id,))
    conn.execute("DELETE FROM visitor WHERE id = ?", (visitor_id,))  # cascades to comments and approvals


def export_visitor(conn: sqlite3.Connection, visitor_id: int) -> dict:
    v = conn.execute(
        "SELECT v.id, v.display_name, v.created_at, v.last_seen_at, l.label AS link FROM visitor v JOIN client_link l ON l.id = v.link_id WHERE v.id = ?",
        (visitor_id,),
    ).fetchone()
    comments = conn.execute(
        """SELECT c.at_seconds, c.body, c.created_at, s.name AS song, mv.version_no
           FROM comment c JOIN mix_version mv ON mv.id = c.version_id JOIN song s ON s.id = mv.song_id
           WHERE c.visitor_id = ? ORDER BY c.created_at""",
        (visitor_id,),
    ).fetchall()
    approvals = conn.execute(
        """SELECT a.kind, a.note, a.at, s.name AS song, mv.version_no
           FROM approval a JOIN mix_version mv ON mv.id = a.version_id JOIN song s ON s.id = a.song_id
           WHERE a.visitor_id = ? ORDER BY a.at""",
        (visitor_id,),
    ).fetchall()
    return {"visitor": dict(v), "comments": [dict(c) for c in comments], "approvals": [dict(a) for a in approvals]}


def purge_expired(conn: sqlite3.Connection) -> None:
    conn.execute("DELETE FROM client_session WHERE expires_at <= ?", (now_iso(),))
