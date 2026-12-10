"""Session journal (a merged timeline of everything that happened) and global search."""
from __future__ import annotations

from fastapi import APIRouter, Depends, Query

from .. import db
from ..config import Settings
from .auth import get_settings, require_admin

journal_router = APIRouter()
search_router = APIRouter()

KINDS = {"comment", "decision", "published", "files"}


def timeline(conn, limit: int = 100, kind: str | None = None, q: str = "", since: str | None = None) -> list[dict]:
    """Events newest first. Every event: kind, at, who, text, project, project_id, song, song_id, detail."""
    out: list[dict] = []
    like = q.strip().lower() or None
    live = "p.archived_at IS NULL"
    time_clause = "AND {col} >= ?" if since else ""
    args = (since,) if since else ()

    def add(rows, builder):
        for r in rows:
            e = builder(r)
            if like and like not in " ".join(str(e.get(k) or "") for k in ("who", "text", "project", "song", "detail")).lower():
                continue
            out.append(e)

    if kind in (None, "comment"):
        rows = conn.execute(
            f"""SELECT c.created_at AS at, c.author_name, c.is_engineer, c.at_seconds, c.body, c.parent_id, c.approval_id,
                       s.id AS song_id, s.name AS song, p.id AS project_id, p.name AS project
                FROM comment c JOIN mix_version v ON v.id = c.version_id JOIN song s ON s.id = v.song_id
                JOIN project p ON p.id = s.project_id WHERE {live} {time_clause.format(col='c.created_at')}
                ORDER BY c.created_at DESC LIMIT 400""", args).fetchall()  # nosec B608: only constant fragments are interpolated, values are bound parameters
        add(rows, lambda r: {
            "kind": "comment", "at": r["at"], "who": "You" if r["is_engineer"] else r["author_name"],
            "text": ("replied on " if r["is_engineer"] else "commented on ") + r["song"] + ("" if r["parent_id"] or r["approval_id"] else f" at {int(r['at_seconds'] // 60)}:{int(r['at_seconds'] % 60):02d}"),
            "detail": r["body"], "song": r["song"], "song_id": r["song_id"], "project": r["project"], "project_id": r["project_id"]})
    if kind in (None, "decision"):
        rows = conn.execute(
            f"""SELECT a.at, a.kind, a.note, vis.display_name AS who, v.version_no, s.id AS song_id, s.name AS song, p.id AS project_id, p.name AS project
                FROM approval a JOIN visitor vis ON vis.id = a.visitor_id JOIN mix_version v ON v.id = a.version_id
                JOIN song s ON s.id = a.song_id JOIN project p ON p.id = s.project_id
                WHERE {live} {time_clause.format(col='a.at')} ORDER BY a.at DESC LIMIT 200""", args).fetchall()  # nosec B608: only constant fragments are interpolated, values are bound parameters
        add(rows, lambda r: {
            "kind": "decision", "tone": "good" if r["kind"] == "approved" else "accent", "at": r["at"], "who": r["who"],
            "text": ("approved " if r["kind"] == "approved" else "requested changes on ") + f"{r['song']} v{r['version_no']}",
            "detail": r["note"], "song": r["song"], "song_id": r["song_id"], "project": r["project"], "project_id": r["project_id"]})
    if kind in (None, "published"):
        rows = conn.execute(
            f"""SELECT v.published_at AS at, v.version_no, v.label, s.id AS song_id, s.name AS song, p.id AS project_id, p.name AS project
                FROM mix_version v JOIN song s ON s.id = v.song_id JOIN project p ON p.id = s.project_id
                WHERE v.published = 1 AND v.published_at IS NOT NULL AND {live} {time_clause.format(col='v.published_at')}
                ORDER BY v.published_at DESC LIMIT 200""", args).fetchall()  # nosec B608: only constant fragments are interpolated, values are bound parameters
        add(rows, lambda r: {
            "kind": "published", "at": r["at"], "who": "You", "text": f"published {r['song']} v{r['version_no']}",
            "detail": r["label"], "song": r["song"], "song_id": r["song_id"], "project": r["project"], "project_id": r["project_id"]})
    if kind in (None, "files"):
        rows = conn.execute(
            f"""SELECT substr(e.at, 1, 13) AS hour, MAX(e.at) AS at, e.kind, COUNT(*) AS n, p.id AS project_id, p.name AS project
                FROM change_event e JOIN project p ON p.id = e.project_id
                WHERE {live} {time_clause.format(col='e.at')} GROUP BY p.id, hour, e.kind ORDER BY at DESC LIMIT 200""", args).fetchall()  # nosec B608: only constant fragments are interpolated, values are bound parameters
        verb = {"added": "added", "modified": "modified", "deleted": "removed"}
        add(rows, lambda r: {
            "kind": "files", "at": r["at"], "who": "Dropbox", "text": f"{verb[r['kind']]} {r['n']} file{'' if r['n'] == 1 else 's'} in {r['project']}",
            "detail": "", "song": None, "song_id": None, "project": r["project"], "project_id": r["project_id"]})
    out.sort(key=lambda e: e["at"] or "", reverse=True)
    return out[:limit]


@journal_router.get("")
def journal(kind: str | None = Query(None), q: str = Query("", max_length=100), limit: int = Query(100, ge=1, le=300),
            admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    with db.open_db(settings.db_path) as conn:
        return timeline(conn, limit, kind if kind in KINDS else None, q)


@search_router.get("")
def search(q: str = Query("", max_length=100), admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    term = q.strip()
    if len(term) < 2:
        return []
    like = "%" + term.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
    out: list[dict] = []
    with db.open_db(settings.db_path) as conn:
        for r in conn.execute("SELECT id, name, dropbox_path FROM project WHERE archived_at IS NULL AND (name LIKE ? ESCAPE '\\' OR dropbox_path LIKE ? ESCAPE '\\') LIMIT 6", (like, like)):
            out.append({"type": "Project", "title": r["name"], "sub": r["dropbox_path"], "href": f"#/project/{r['id']}"})
        for r in conn.execute(
            """SELECT s.id, s.name, s.status, p.name AS project FROM song s JOIN project p ON p.id = s.project_id
               WHERE p.archived_at IS NULL AND s.ignored = 0 AND s.name LIKE ? ESCAPE '\\' ORDER BY s.name COLLATE NOCASE LIMIT 8""", (like,)):
            out.append({"type": "Song", "title": r["name"], "sub": f"{r['project']} · {r['status'].replace('_', ' ')}", "href": f"#/song/{r['id']}"})
        for r in conn.execute(
            """SELECT c.body, c.author_name, s.id AS song_id, s.name AS song FROM comment c JOIN mix_version v ON v.id = c.version_id
               JOIN song s ON s.id = v.song_id JOIN project p ON p.id = s.project_id
               WHERE p.archived_at IS NULL AND c.body LIKE ? ESCAPE '\\' ORDER BY c.created_at DESC LIMIT 6""", (like,)):
            out.append({"type": "Comment", "title": r["body"][:120], "sub": f"{r['author_name']} on {r['song']}", "href": f"#/song/{r['song_id']}"})
    return out
