"""Data retention: archived projects lose their client personal data 12 months after archiving.

What is deleted: client links, visitors (names), comments (including the engineer's replies to them),
approvals and client sessions. What is kept: the project, songs, statuses, checklists, notes and file
index (the engineer's own working records). A per-project hold ("keep") exempts a project.
"""

from __future__ import annotations

import sqlite3
from datetime import UTC, datetime, timedelta

from . import songs
from .auth import now_iso

RETENTION_DAYS = 365
WARNING_DAYS = 30
AUDIT_RETENTION_DAYS = 365


def _iso(moment: datetime) -> str:
    return moment.strftime("%Y-%m-%dT%H:%M:%SZ")


def purge_date(archived_at: str) -> str:
    """Date (YYYY-MM-DD) on which a project archived at `archived_at` loses its client data."""
    return (datetime.strptime(archived_at, "%Y-%m-%dT%H:%M:%SZ") + timedelta(days=RETENTION_DAYS)).strftime("%Y-%m-%d")


def effective_purge_date(archived_at: str, warned_at: str | None, now: datetime | None = None) -> str:
    """The earliest date deletion can happen: 12 months after archiving, but never before 7 days after a warning."""
    now = now or datetime.now(UTC)
    due = datetime.strptime(archived_at, "%Y-%m-%dT%H:%M:%SZ") + timedelta(days=RETENTION_DAYS)
    base = datetime.strptime(warned_at, "%Y-%m-%dT%H:%M:%SZ") if warned_at else now.replace(tzinfo=None)
    return max(due, base + timedelta(days=MIN_NOTICE_DAYS)).strftime("%Y-%m-%d")


# Ids of the links that open nothing but this project (one "?" for the explicit list, one for the exclusion): they are
# deleted with it. Links that also open other projects, and all-projects links, only lose this project.
_ONLY_THIS = """SELECT l.id FROM client_link l JOIN client_link_project cp ON cp.link_id = l.id
                WHERE l.all_projects = 0 AND cp.project_id = ?
                AND NOT EXISTS (SELECT 1 FROM client_link_project o WHERE o.link_id = l.id AND o.project_id != ?)"""


def purge_client_data(conn: sqlite3.Connection, project_id: int) -> dict:
    """Erases every client-supplied record of one project. Returns counts (never personal content)."""
    counts = {
        "visitors": conn.execute(
            f"SELECT COUNT(*) FROM visitor v WHERE v.link_id IN ({_ONLY_THIS})", (project_id, project_id)  # nosec B608: constant fragment
        ).fetchone()[0],
        "comments": conn.execute(
            """SELECT COUNT(*) FROM comment c JOIN mix_version v ON v.id = c.version_id
               JOIN song s ON s.id = v.song_id WHERE s.project_id = ?""",
            (project_id,),
        ).fetchone()[0],
        "links": conn.execute(f"SELECT COUNT(*) FROM client_link WHERE id IN ({_ONLY_THIS})", (project_id, project_id)).fetchone()[0],  # nosec B608: constant fragment
    }
    conn.execute("BEGIN")
    # Engineer replies have no visitor, so they would survive the cascade; they answer deleted comments.
    conn.execute(
        """DELETE FROM comment WHERE version_id IN
           (SELECT v.id FROM mix_version v JOIN song s ON s.id = v.song_id WHERE s.project_id = ?)""",
        (project_id,),
    )
    conn.execute("DELETE FROM delivery WHERE project_id = ?", (project_id,))  # delivery links carry the client's name as a label
    # Approvals have no cascade from the versions here, and a link that also opens other projects keeps its visitors.
    conn.execute("DELETE FROM approval WHERE song_id IN (SELECT id FROM song WHERE project_id = ?)", (project_id,))
    conn.execute(f"DELETE FROM client_link WHERE id IN ({_ONLY_THIS})", (project_id, project_id))  # nosec B608: constant fragment; cascades visitors, sessions
    conn.execute("DELETE FROM client_link_project WHERE project_id = ?", (project_id,))  # links with other projects lose this one
    conn.execute("UPDATE mix_version SET published = 0, published_at = NULL WHERE song_id IN (SELECT id FROM song WHERE project_id = ?)", (project_id,))
    conn.execute("UPDATE project SET client_data_purged_at = ? WHERE id = ?", (now_iso(), project_id))
    conn.execute(
        "INSERT INTO audit_log(actor, action, detail) VALUES ('system', 'retention.purged', ?)",
        (f"project={project_id} visitors={counts['visitors']} comments={counts['comments']} links={counts['links']}",),
    )
    conn.execute("COMMIT")
    return counts


MIN_NOTICE_DAYS = 7


def run(conn: sqlite3.Connection, now: datetime | None = None) -> dict:
    """Warns about upcoming deletions, purges due projects, trims the audit log. Safe to run repeatedly.

    A project is purged only when it is past its date AND the admin was warned at least 7 days earlier,
    so releasing a "keep" hold on an old project can never delete data without notice.
    """
    now = now or datetime.now(UTC)
    result = {"warned": 0, "purged": 0}
    for p in conn.execute(
        """SELECT id, name, archived_at, purge_warned_at FROM project
           WHERE archived_at IS NOT NULL AND retention_hold = 0 AND client_data_purged_at IS NULL"""
    ).fetchall():
        archived = datetime.strptime(p["archived_at"], "%Y-%m-%dT%H:%M:%SZ").replace(tzinfo=UTC)
        due = archived + timedelta(days=RETENTION_DAYS)
        warned = (
            datetime.strptime(p["purge_warned_at"], "%Y-%m-%dT%H:%M:%SZ").replace(tzinfo=UTC) if p["purge_warned_at"] else None
        )
        if now >= due and warned and now >= warned + timedelta(days=MIN_NOTICE_DAYS):
            purge_client_data(conn, p["id"])
            result["purged"] += 1
        elif now >= due - timedelta(days=WARNING_DAYS) and not warned:
            effective = max(due, now + timedelta(days=MIN_NOTICE_DAYS))
            songs.notify(
                conn, "retention", f"Client data for {p['name']} will be deleted on {effective.strftime('%Y-%m-%d')}",
                "Names, comments and approvals are removed 12 months after archiving. Open Projects, Archived to keep them.",
                p["id"],
            )
            conn.execute("UPDATE project SET purge_warned_at = ? WHERE id = ?", (_iso(now), p["id"]))
            result["warned"] += 1
    conn.execute("DELETE FROM audit_log WHERE at < ?", (_iso(now - timedelta(days=AUDIT_RETENTION_DAYS)),))
    return result
