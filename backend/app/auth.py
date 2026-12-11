"""Admin authentication: Argon2id passwords, TOTP, recovery codes, server-side sessions."""

from __future__ import annotations

import hashlib
import secrets
import sqlite3
import time
from datetime import UTC, datetime, timedelta

import pyotp
from argon2 import PasswordHasher
from argon2.exceptions import InvalidHashError, VerifyMismatchError

from . import crypto
from .config import Settings

_hasher = PasswordHasher()  # Argon2id with library defaults
# Verified against when the username is unknown, so response time does not reveal valid usernames.
_DUMMY_HASH = _hasher.hash("mixledger-dummy-password")

TOTP_CONTEXT = "admin.totp"
SESSION_COOKIE = "__Host-mixledger_session"
MIN_PASSWORD_LENGTH = 12


def now_iso(offset: timedelta | None = None) -> str:
    moment = datetime.now(UTC) + (offset or timedelta())
    return moment.strftime("%Y-%m-%dT%H:%M:%SZ")


def sha256(value: str) -> str:
    return hashlib.sha256(value.encode()).hexdigest()


def hash_password(password: str) -> str:
    if len(password) < MIN_PASSWORD_LENGTH:
        raise ValueError(f"Password must be at least {MIN_PASSWORD_LENGTH} characters long.")
    return _hasher.hash(password)


def new_recovery_codes(count: int = 8) -> list[str]:
    return [f"{secrets.token_hex(3)}-{secrets.token_hex(3)}-{secrets.token_hex(3)}" for _ in range(count)]


def create_admin(conn: sqlite3.Connection, settings: Settings, username: str, password: str) -> tuple[str, list[str]]:
    """Creates the single admin. Returns (totp_secret, recovery_codes); both are shown exactly once."""
    if conn.execute("SELECT 1 FROM admin LIMIT 1").fetchone():
        raise RuntimeError("An admin account already exists.")
    totp_secret = pyotp.random_base32()
    codes = new_recovery_codes()
    conn.execute("BEGIN")
    try:
        cur = conn.execute(
            "INSERT INTO admin(username, password_hash, totp_secret_enc) VALUES (?,?,?)",
            (username, hash_password(password), crypto.encrypt(settings.master_key, totp_secret, TOTP_CONTEXT)),
        )
        conn.executemany(
            "INSERT INTO recovery_code(admin_id, code_hash) VALUES (?,?)",
            [(cur.lastrowid, sha256(c)) for c in codes],
        )
        conn.execute("INSERT INTO audit_log(actor, action) VALUES ('cli', 'admin.created')")
        conn.execute("COMMIT")
    except Exception:
        conn.execute("ROLLBACK")
        raise
    return totp_secret, codes


def provisioning_uri(totp_secret: str, username: str) -> str:
    return pyotp.TOTP(totp_secret).provisioning_uri(name=username, issuer_name="MixLedger")


class LoginError(Exception):
    """Raised with a deliberately generic message; callers must not distinguish causes."""


class RateLimited(Exception):
    pass


def _check_rate_limit(conn: sqlite3.Connection, settings: Settings, ip: str, username: str) -> None:
    since = now_iso(-timedelta(minutes=settings.login_window_minutes))
    by_ip = conn.execute("SELECT COUNT(*) FROM login_attempt WHERE at >= ? AND ip = ?", (since, ip)).fetchone()[0]
    by_user = conn.execute(
        "SELECT COUNT(*) FROM login_attempt WHERE at >= ? AND username = ?", (since, username)
    ).fetchone()[0]
    if by_ip >= settings.login_ip_limit or by_user >= settings.login_user_limit:
        raise RateLimited


def login(
    conn: sqlite3.Connection, settings: Settings, ip: str, username: str, password: str, code: str
) -> tuple[str, str]:
    """Returns (session_token, csrf_token) or raises LoginError / RateLimited."""
    username = username.strip().lower()[:64]
    _check_rate_limit(conn, settings, ip, username)

    admin = conn.execute("SELECT * FROM admin WHERE username = ?", (username,)).fetchone()
    password_ok = False
    try:
        _hasher.verify(admin["password_hash"] if admin else _DUMMY_HASH, password)
        password_ok = admin is not None
    except (VerifyMismatchError, InvalidHashError):
        pass

    second_factor_ok = False
    if password_ok:
        second_factor_ok = _verify_second_factor(conn, settings, admin, code.strip())

    if not (password_ok and second_factor_ok):
        conn.execute("INSERT INTO login_attempt(ip, username) VALUES (?,?)", (ip, username))
        conn.execute("INSERT INTO audit_log(actor, action) VALUES (?, 'login.failed')", (username,))
        raise LoginError("Invalid credentials.")

    conn.execute("DELETE FROM login_attempt WHERE username = ?", (username,))
    token, csrf = secrets.token_urlsafe(32), secrets.token_urlsafe(32)
    conn.execute(
        "INSERT INTO session(token_hash, admin_id, csrf_token, created_at, expires_at) VALUES (?,?,?,?,?)",
        (sha256(token), admin["id"], csrf, now_iso(), now_iso(_idle(settings))),
    )
    conn.execute("INSERT INTO audit_log(actor, action) VALUES (?, 'login.ok')", (username,))
    return token, csrf


def _verify_second_factor(conn: sqlite3.Connection, settings: Settings, admin: sqlite3.Row, code: str) -> bool:
    compact = code.replace(" ", "")
    if compact.isdigit() and len(compact) == 6:
        secret = crypto.decrypt(settings.master_key, admin["totp_secret_enc"], TOTP_CONTEXT)
        totp = pyotp.TOTP(secret)
        step = int(time.time()) // totp.interval
        for candidate in (step - 1, step, step + 1):
            # Each time step may be used only once (blocks replay of an observed code).
            if candidate > admin["totp_last_step"] and secrets.compare_digest(
                totp.at(candidate * totp.interval), compact
            ):
                conn.execute("UPDATE admin SET totp_last_step = ? WHERE id = ?", (candidate, admin["id"]))
                return True
        return False
    # Recovery code: single use.
    cur = conn.execute(
        "UPDATE recovery_code SET used_at = ? WHERE admin_id = ? AND code_hash = ? AND used_at IS NULL",
        (now_iso(), admin["id"], sha256(code.strip().lower())),
    )
    if cur.rowcount == 1:
        conn.execute("INSERT INTO audit_log(actor, action) VALUES (?, 'recovery_code.used')", (admin["username"],))
        return True
    return False


def _idle(settings: Settings) -> timedelta:
    return timedelta(days=min(settings.session_idle_days, settings.session_max_days))


def cookie_max_age(settings: Settings) -> int:
    """The browser (and the Android app) keeps the cookie as long as a session can live; the server decides when it ends."""
    return settings.session_max_days * 86400


def get_session(conn: sqlite3.Connection, token: str | None) -> sqlite3.Row | None:
    if not token:
        return None
    return conn.execute(
        """SELECT s.token_hash, s.csrf_token, s.created_at, s.expires_at, a.id AS admin_id, a.username
           FROM session s JOIN admin a ON a.id = s.admin_id
           WHERE s.token_hash = ? AND s.expires_at > ?""",
        (sha256(token), now_iso()),
    ).fetchone()


def slide_session(conn: sqlite3.Connection, settings: Settings, session: sqlite3.Row) -> None:
    """Stay signed in while you keep using it: each use pushes the end back, never past the maximum age.

    Written at most about twice a day (only when the end moves by 12 h or more), not on every request.
    """
    created = datetime.strptime(session["created_at"], "%Y-%m-%dT%H:%M:%SZ")
    limit = (created + timedelta(days=settings.session_max_days)).strftime("%Y-%m-%dT%H:%M:%SZ")
    target = min(now_iso(_idle(settings)), limit)
    gain = datetime.strptime(target, "%Y-%m-%dT%H:%M:%SZ") - datetime.strptime(session["expires_at"], "%Y-%m-%dT%H:%M:%SZ")
    if gain >= timedelta(hours=12):
        conn.execute("UPDATE session SET expires_at = ? WHERE token_hash = ?", (target, session["token_hash"]))


def logout(conn: sqlite3.Connection, token: str | None) -> None:
    if token:
        conn.execute("DELETE FROM session WHERE token_hash = ?", (sha256(token),))


def purge_expired(conn: sqlite3.Connection) -> None:
    conn.execute("DELETE FROM session WHERE expires_at <= ?", (now_iso(),))
    conn.execute("DELETE FROM login_attempt WHERE at < ?", (now_iso(-timedelta(days=14)),))
