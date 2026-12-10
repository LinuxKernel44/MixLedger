"""SQLite access and schema migrations (plain SQL, no ORM)."""

from __future__ import annotations

import sqlite3
from collections.abc import Iterator
from contextlib import contextmanager
from pathlib import Path

# Append-only. Never edit a migration that has shipped; add a new one.
MIGRATIONS: list[str] = [
    # 1: admin authentication
    """
    CREATE TABLE admin (
        id INTEGER PRIMARY KEY,
        username TEXT NOT NULL UNIQUE,
        password_hash TEXT NOT NULL,
        totp_secret_enc BLOB NOT NULL,
        totp_last_step INTEGER NOT NULL DEFAULT 0,
        created_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%SZ','now'))
    );
    CREATE TABLE recovery_code (
        id INTEGER PRIMARY KEY,
        admin_id INTEGER NOT NULL REFERENCES admin(id) ON DELETE CASCADE,
        code_hash TEXT NOT NULL UNIQUE,
        used_at TEXT
    );
    CREATE TABLE session (
        token_hash TEXT PRIMARY KEY,
        admin_id INTEGER NOT NULL REFERENCES admin(id) ON DELETE CASCADE,
        csrf_token TEXT NOT NULL,
        created_at TEXT NOT NULL,
        expires_at TEXT NOT NULL
    );
    CREATE TABLE login_attempt (
        id INTEGER PRIMARY KEY,
        at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%SZ','now')),
        ip TEXT NOT NULL,
        username TEXT NOT NULL
    );
    CREATE INDEX idx_login_attempt_at ON login_attempt(at);
    CREATE TABLE audit_log (
        id INTEGER PRIMARY KEY,
        at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%SZ','now')),
        actor TEXT NOT NULL,
        action TEXT NOT NULL,
        detail TEXT
    );
    """,
    # 2: Dropbox connection, watched projects, file index, change events
    """
    CREATE TABLE dropbox_connection (
        id INTEGER PRIMARY KEY CHECK (id = 1),
        account_id TEXT NOT NULL,
        display_name TEXT NOT NULL,
        refresh_token_enc BLOB NOT NULL,
        access_token_enc BLOB,
        access_expires_at TEXT,
        connected_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%SZ','now')),
        needs_reauth INTEGER NOT NULL DEFAULT 0
    );
    CREATE TABLE oauth_state (
        state_hash TEXT PRIMARY KEY,
        verifier_enc BLOB NOT NULL,
        created_at TEXT NOT NULL
    );
    CREATE TABLE project (
        id INTEGER PRIMARY KEY,
        name TEXT NOT NULL,
        dropbox_path TEXT NOT NULL UNIQUE,
        cursor TEXT,
        last_synced_at TEXT,
        last_error TEXT,
        archived_at TEXT,
        created_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%SZ','now'))
    );
    CREATE TABLE file (
        id INTEGER PRIMARY KEY,
        project_id INTEGER NOT NULL REFERENCES project(id) ON DELETE CASCADE,
        path_lower TEXT NOT NULL,
        path_display TEXT NOT NULL,
        size INTEGER NOT NULL,
        rev TEXT NOT NULL,
        server_modified TEXT NOT NULL,
        deleted INTEGER NOT NULL DEFAULT 0,
        first_seen_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%SZ','now')),
        UNIQUE (project_id, path_lower)
    );
    CREATE TABLE change_event (
        id INTEGER PRIMARY KEY,
        project_id INTEGER NOT NULL REFERENCES project(id) ON DELETE CASCADE,
        path_display TEXT NOT NULL,
        kind TEXT NOT NULL CHECK (kind IN ('added','modified','deleted')),
        size INTEGER,
        at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%SZ','now')),
        seen_at TEXT
    );
    CREATE INDEX idx_change_event_project ON change_event(project_id, at);
    """,
    # 3: songs, checklists, notes, notifications, settings
    """
    ALTER TABLE project ADD COLUMN notes TEXT NOT NULL DEFAULT '';
    ALTER TABLE change_event ADD COLUMN path_lower TEXT;
    CREATE TABLE song (
        id INTEGER PRIMARY KEY,
        project_id INTEGER NOT NULL REFERENCES project(id) ON DELETE CASCADE,
        name TEXT NOT NULL,
        folder_path_lower TEXT,
        status TEXT NOT NULL DEFAULT 'to_mix'
            CHECK (status IN ('to_mix','mixing','in_review','revision','approved')),
        status_changed_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%SZ','now')),
        notes TEXT NOT NULL DEFAULT '',
        ignored INTEGER NOT NULL DEFAULT 0,
        created_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%SZ','now')),
        UNIQUE (project_id, folder_path_lower)
    );
    CREATE INDEX idx_song_project ON song(project_id);
    CREATE TABLE checklist_item (
        id INTEGER PRIMARY KEY,
        song_id INTEGER NOT NULL REFERENCES song(id) ON DELETE CASCADE,
        label TEXT NOT NULL,
        done INTEGER NOT NULL DEFAULT 0,
        position INTEGER NOT NULL DEFAULT 0
    );
    CREATE INDEX idx_checklist_song ON checklist_item(song_id);
    CREATE TABLE notification (
        id INTEGER PRIMARY KEY,
        kind TEXT NOT NULL,
        title TEXT NOT NULL,
        body TEXT NOT NULL DEFAULT '',
        project_id INTEGER REFERENCES project(id) ON DELETE CASCADE,
        song_id INTEGER REFERENCES song(id) ON DELETE CASCADE,
        count INTEGER NOT NULL DEFAULT 1,
        created_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%SZ','now')),
        read_at TEXT
    );
    CREATE INDEX idx_notification_unread ON notification(read_at, created_at);
    CREATE TABLE app_setting (
        key TEXT PRIMARY KEY,
        value TEXT NOT NULL
    );
    """,
    # 4: client links, visitors, mix versions, comments, approvals
    """
    CREATE TABLE client_link (
        id INTEGER PRIMARY KEY,
        project_id INTEGER NOT NULL REFERENCES project(id) ON DELETE CASCADE,
        label TEXT NOT NULL,
        token_hash TEXT NOT NULL UNIQUE,
        token_enc BLOB NOT NULL,
        created_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%SZ','now')),
        expires_at TEXT,
        revoked_at TEXT,
        last_used_at TEXT
    );
    CREATE INDEX idx_client_link_project ON client_link(project_id);
    CREATE TABLE visitor (
        id INTEGER PRIMARY KEY,
        link_id INTEGER NOT NULL REFERENCES client_link(id) ON DELETE CASCADE,
        display_name TEXT NOT NULL,
        created_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%SZ','now')),
        last_seen_at TEXT
    );
    CREATE TABLE client_session (
        token_hash TEXT PRIMARY KEY,
        link_id INTEGER NOT NULL REFERENCES client_link(id) ON DELETE CASCADE,
        visitor_id INTEGER REFERENCES visitor(id) ON DELETE SET NULL,
        csrf_token TEXT NOT NULL,
        created_at TEXT NOT NULL,
        expires_at TEXT NOT NULL
    );
    CREATE TABLE mix_version (
        id INTEGER PRIMARY KEY,
        song_id INTEGER NOT NULL REFERENCES song(id) ON DELETE CASCADE,
        path_lower TEXT NOT NULL,
        path_display TEXT NOT NULL,
        version_no INTEGER NOT NULL,
        size INTEGER,
        rev TEXT,
        available INTEGER NOT NULL DEFAULT 1,
        published INTEGER NOT NULL DEFAULT 0,
        published_at TEXT,
        duration_seconds REAL,
        peaks_json TEXT,
        peaks_attempts INTEGER NOT NULL DEFAULT 0,
        peaks_error TEXT,
        created_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%SZ','now')),
        UNIQUE (song_id, path_lower)
    );
    CREATE TABLE comment (
        id INTEGER PRIMARY KEY,
        version_id INTEGER NOT NULL REFERENCES mix_version(id) ON DELETE CASCADE,
        visitor_id INTEGER REFERENCES visitor(id) ON DELETE CASCADE,
        author_name TEXT NOT NULL,
        is_engineer INTEGER NOT NULL DEFAULT 0,
        parent_id INTEGER REFERENCES comment(id) ON DELETE CASCADE,
        at_seconds REAL NOT NULL DEFAULT 0,
        body TEXT NOT NULL,
        created_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%SZ','now')),
        resolved_at TEXT
    );
    CREATE INDEX idx_comment_version ON comment(version_id);
    CREATE TABLE approval (
        id INTEGER PRIMARY KEY,
        song_id INTEGER NOT NULL REFERENCES song(id) ON DELETE CASCADE,
        version_id INTEGER NOT NULL REFERENCES mix_version(id) ON DELETE CASCADE,
        visitor_id INTEGER NOT NULL REFERENCES visitor(id) ON DELETE CASCADE,
        kind TEXT NOT NULL CHECK (kind IN ('approved','changes_requested')),
        note TEXT NOT NULL DEFAULT '',
        at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%SZ','now'))
    );
    """,
    # 5: version labels/notes/loudness, manual versions, reference tracks
    """
    ALTER TABLE mix_version ADD COLUMN source TEXT NOT NULL DEFAULT 'auto';
    ALTER TABLE mix_version ADD COLUMN label TEXT NOT NULL DEFAULT '';
    ALTER TABLE mix_version ADD COLUMN note TEXT NOT NULL DEFAULT '';
    ALTER TABLE mix_version ADD COLUMN lufs REAL;
    CREATE TABLE reference_track (
        id INTEGER PRIMARY KEY,
        song_id INTEGER NOT NULL REFERENCES song(id) ON DELETE CASCADE,
        label TEXT NOT NULL,
        path_lower TEXT NOT NULL,
        path_display TEXT NOT NULL,
        size INTEGER,
        published INTEGER NOT NULL DEFAULT 0,
        duration_seconds REAL,
        lufs REAL,
        attempts INTEGER NOT NULL DEFAULT 0,
        error TEXT,
        created_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%SZ','now')),
        UNIQUE (song_id, path_lower)
    );
    """,
    # 6: retention (archiving, legal hold, purge bookkeeping)
    """
    ALTER TABLE project ADD COLUMN retention_hold INTEGER NOT NULL DEFAULT 0;
    ALTER TABLE project ADD COLUMN purge_warned_at TEXT;
    ALTER TABLE project ADD COLUMN client_data_purged_at TEXT;
    """,
    # 7: final delivery (one private link per client, listing the approved mixes and extra Dropbox files)
    """
    CREATE TABLE delivery (
        id INTEGER PRIMARY KEY,
        project_id INTEGER NOT NULL REFERENCES project(id) ON DELETE CASCADE,
        label TEXT NOT NULL,
        message TEXT NOT NULL DEFAULT '',
        token_hash TEXT NOT NULL UNIQUE,
        token_enc BLOB NOT NULL,
        created_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%SZ','now')),
        expires_at TEXT,
        revoked_at TEXT,
        first_opened_at TEXT,
        last_opened_at TEXT,
        download_count INTEGER NOT NULL DEFAULT 0
    );
    CREATE INDEX idx_delivery_project ON delivery(project_id);
    CREATE TABLE delivery_item (
        id INTEGER PRIMARY KEY,
        delivery_id INTEGER NOT NULL REFERENCES delivery(id) ON DELETE CASCADE,
        kind TEXT NOT NULL CHECK (kind IN ('approved','extra')),
        song_id INTEGER REFERENCES song(id) ON DELETE SET NULL,
        version_id INTEGER REFERENCES mix_version(id) ON DELETE SET NULL,
        title TEXT NOT NULL,
        path_lower TEXT NOT NULL,
        size INTEGER
    );
    CREATE INDEX idx_delivery_item ON delivery_item(delivery_id);
    """,
    # 8: a client link can cover several projects, or all of them (client_link.project_id stays as the first project)
    """
    ALTER TABLE client_link ADD COLUMN all_projects INTEGER NOT NULL DEFAULT 0;
    CREATE TABLE client_link_project (
        link_id INTEGER NOT NULL REFERENCES client_link(id) ON DELETE CASCADE,
        project_id INTEGER NOT NULL REFERENCES project(id) ON DELETE CASCADE,
        PRIMARY KEY (link_id, project_id)
    );
    CREATE INDEX idx_client_link_project_project ON client_link_project(project_id);
    INSERT INTO client_link_project(link_id, project_id) SELECT id, project_id FROM client_link;
    """,
    # 9: the engineer can answer a client's decision (approval note); the answer is a comment tied to that approval
    """
    ALTER TABLE comment ADD COLUMN approval_id INTEGER REFERENCES approval(id) ON DELETE CASCADE;
    CREATE INDEX idx_comment_approval ON comment(approval_id);
    """,
]


def connect(path: Path) -> sqlite3.Connection:
    conn = sqlite3.connect(path, timeout=10, isolation_level=None)  # autocommit; explicit BEGIN where needed
    conn.row_factory = sqlite3.Row
    conn.execute("PRAGMA journal_mode=WAL")
    conn.execute("PRAGMA foreign_keys=ON")
    conn.execute("PRAGMA busy_timeout=10000")
    return conn


def migrate(conn: sqlite3.Connection) -> None:
    conn.execute("CREATE TABLE IF NOT EXISTS schema_version (version INTEGER NOT NULL)")
    row = conn.execute("SELECT MAX(version) AS v FROM schema_version").fetchone()
    current = row["v"] or 0
    for version, script in enumerate(MIGRATIONS, start=1):
        if version <= current:
            continue
        conn.execute("BEGIN")
        try:
            for statement in _split(script):
                conn.execute(statement)
            conn.execute("INSERT INTO schema_version(version) VALUES (?)", (version,))
            conn.execute("COMMIT")
        except Exception:
            conn.execute("ROLLBACK")
            raise


def _split(script: str) -> list[str]:
    return [s.strip() for s in script.split(";") if s.strip()]


@contextmanager
def open_db(path: Path) -> Iterator[sqlite3.Connection]:
    conn = connect(path)
    try:
        yield conn
    finally:
        conn.close()
