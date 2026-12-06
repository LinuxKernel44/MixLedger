"""Minimal Dropbox API client: OAuth (PKCE, offline), token refresh, folder listing."""

from __future__ import annotations

import base64
import hashlib
import secrets
import sqlite3
from datetime import datetime, timedelta, timezone
from urllib.parse import urlencode

import httpx

from . import crypto
from .auth import now_iso, sha256
from .config import Settings

AUTH_URL = "https://www.dropbox.com/oauth2/authorize"
TOKEN_URL = "https://api.dropboxapi.com/oauth2/token"
API = "https://api.dropboxapi.com/2"

REFRESH_CTX = "dropbox.refresh"
ACCESS_CTX = "dropbox.access"
VERIFIER_CTX = "dropbox.oauth_verifier"


class DropboxError(Exception):
    pass


class NotConnected(DropboxError):
    pass


class CursorReset(DropboxError):
    pass


class PathNotFound(DropboxError):
    pass


def redirect_uri(settings: Settings) -> str:
    return f"{settings.base_url}/api/dropbox/callback"


def begin_oauth(conn: sqlite3.Connection, settings: Settings) -> str:
    """Creates a one-time state + PKCE verifier and returns the Dropbox authorization URL."""
    state = secrets.token_urlsafe(32)
    verifier = secrets.token_urlsafe(64)
    challenge = base64.urlsafe_b64encode(hashlib.sha256(verifier.encode()).digest()).rstrip(b"=").decode()
    conn.execute("DELETE FROM oauth_state WHERE created_at < ?", (now_iso(-timedelta(minutes=15)),))
    conn.execute(
        "INSERT INTO oauth_state(state_hash, verifier_enc, created_at) VALUES (?,?,?)",
        (sha256(state), crypto.encrypt(settings.master_key, verifier, VERIFIER_CTX), now_iso()),
    )
    query = urlencode(
        {
            "client_id": settings.dropbox_app_key,
            "response_type": "code",
            "code_challenge": challenge,
            "code_challenge_method": "S256",
            "token_access_type": "offline",
            "redirect_uri": redirect_uri(settings),
            "state": state,
        }
    )
    return f"{AUTH_URL}?{query}"


def finish_oauth(
    conn: sqlite3.Connection, settings: Settings, state: str, code: str, http: httpx.Client | None = None
) -> None:
    row = conn.execute(
        "SELECT verifier_enc FROM oauth_state WHERE state_hash = ? AND created_at >= ?",
        (sha256(state), now_iso(-timedelta(minutes=15))),
    ).fetchone()
    conn.execute("DELETE FROM oauth_state WHERE state_hash = ?", (sha256(state),))  # single use
    if not row:
        raise DropboxError("Invalid or expired authorization state.")
    verifier = crypto.decrypt(settings.master_key, row["verifier_enc"], VERIFIER_CTX)
    client = http or httpx.Client(timeout=20)
    resp = client.post(
        TOKEN_URL,
        data={
            "grant_type": "authorization_code",
            "code": code,
            "redirect_uri": redirect_uri(settings),
            "code_verifier": verifier,
            "client_id": settings.dropbox_app_key,
            "client_secret": settings.dropbox_app_secret,
        },
    )
    if resp.status_code != 200:
        raise DropboxError("Dropbox rejected the authorization code.")
    token = resp.json()
    if not token.get("refresh_token"):
        raise DropboxError("Dropbox did not return a refresh token.")
    acct = client.post(f"{API}/users/get_current_account", headers={"Authorization": f"Bearer {token['access_token']}"})
    if acct.status_code != 200:
        raise DropboxError("Could not read the Dropbox account.")
    info = acct.json()
    # Data minimization: only the account id and display name are kept (no email, no avatar).
    conn.execute("DELETE FROM dropbox_connection")
    conn.execute(
        """INSERT INTO dropbox_connection(id, account_id, display_name, refresh_token_enc, access_token_enc, access_expires_at)
           VALUES (1,?,?,?,?,?)""",
        (
            info["account_id"],
            info.get("name", {}).get("display_name", "Dropbox account"),
            crypto.encrypt(settings.master_key, token["refresh_token"], REFRESH_CTX),
            crypto.encrypt(settings.master_key, token["access_token"], ACCESS_CTX),
            _expiry(token),
        ),
    )
    conn.execute("INSERT INTO audit_log(actor, action) VALUES ('admin', 'dropbox.connected')")


def _expiry(token: dict) -> str:
    seconds = int(token.get("expires_in", 14400)) - 120  # refresh two minutes early
    return (datetime.now(timezone.utc) + timedelta(seconds=seconds)).strftime("%Y-%m-%dT%H:%M:%SZ")


class Dropbox:
    """Authenticated API access for the single connected account."""

    def __init__(self, conn: sqlite3.Connection, settings: Settings, http: httpx.Client | None = None):
        self.conn, self.settings = conn, settings
        self.http = http or httpx.Client(timeout=30)

    def _access_token(self) -> str:
        row = self.conn.execute("SELECT * FROM dropbox_connection WHERE id = 1").fetchone()
        if not row:
            raise NotConnected("Dropbox is not connected.")
        if row["needs_reauth"]:
            raise NotConnected("Dropbox authorization expired; reconnect required.")
        if row["access_token_enc"] and row["access_expires_at"] and row["access_expires_at"] > now_iso():
            return crypto.decrypt(self.settings.master_key, row["access_token_enc"], ACCESS_CTX)
        refresh = crypto.decrypt(self.settings.master_key, row["refresh_token_enc"], REFRESH_CTX)
        resp = self.http.post(
            TOKEN_URL,
            data={
                "grant_type": "refresh_token",
                "refresh_token": refresh,
                "client_id": self.settings.dropbox_app_key,
                "client_secret": self.settings.dropbox_app_secret,
            },
        )
        if resp.status_code == 400 and "invalid_grant" in resp.text:
            self.conn.execute("UPDATE dropbox_connection SET needs_reauth = 1")
            raise NotConnected("Dropbox authorization was revoked; reconnect required.")
        if resp.status_code != 200:
            raise DropboxError(f"Token refresh failed ({resp.status_code}).")
        token = resp.json()
        self.conn.execute(
            "UPDATE dropbox_connection SET access_token_enc = ?, access_expires_at = ?",
            (crypto.encrypt(self.settings.master_key, token["access_token"], ACCESS_CTX), _expiry(token)),
        )
        return token["access_token"]

    def call(self, endpoint: str, payload: dict | None) -> dict:
        resp = self.http.post(
            f"{API}/{endpoint}",
            headers={"Authorization": f"Bearer {self._access_token()}"},
            json=payload,
        )
        if resp.status_code == 409:
            text = resp.text
            if "reset" in text:
                raise CursorReset
            if "not_found" in text:
                raise PathNotFound
            raise DropboxError(f"Dropbox conflict on {endpoint}.")
        if resp.status_code == 429:
            raise DropboxError("Dropbox rate limit reached; will retry later.")
        if resp.status_code != 200:
            raise DropboxError(f"Dropbox error {resp.status_code} on {endpoint}.")
        return resp.json()

    def list_subfolders(self, path: str) -> list[dict]:
        out, result = [], self.call("files/list_folder", {"path": path, "recursive": False, "limit": 500})
        while True:
            out += [
                {"name": e["name"], "path": e["path_display"]} for e in result["entries"] if e[".tag"] == "folder"
            ]
            if not result["has_more"]:
                return sorted(out, key=lambda f: f["name"].lower())
            result = self.call("files/list_folder/continue", {"cursor": result["cursor"]})

    def list_audio(self, path: str) -> list[dict]:
        """Folders and files directly inside a folder (for the file picker)."""
        out, result = [], self.call("files/list_folder", {"path": path, "recursive": False, "limit": 500})
        while True:
            for e in result["entries"]:
                if e[".tag"] in ("folder", "file"):
                    out.append(
                        {"kind": e[".tag"], "name": e["name"], "path": e["path_display"], "path_lower": e["path_lower"], "size": e.get("size")}
                    )
            if not result["has_more"]:
                return sorted(out, key=lambda x: (x["kind"] != "folder", x["name"].lower()))
            result = self.call("files/list_folder/continue", {"cursor": result["cursor"]})

    def list_pages(self, path: str, cursor: str | None):
        """Yields API result pages for a recursive listing (fresh, or continuing from a cursor)."""
        if cursor:
            result = self.call("files/list_folder/continue", {"cursor": cursor})
        else:
            result = self.call(
                "files/list_folder",
                {"path": path, "recursive": True, "include_deleted": True, "limit": 2000},
            )
        while True:
            yield result
            if not result["has_more"]:
                return
            result = self.call("files/list_folder/continue", {"cursor": result["cursor"]})

    def get_temporary_link(self, path: str) -> str:
        """A direct, signed download URL valid for about 4 hours (the client's browser streams from it)."""
        return self.call("files/get_temporary_link", {"path": path})["link"]

    def revoke(self) -> None:
        try:
            self.call("auth/token/revoke", None)
        except DropboxError:
            pass  # best effort; the local tokens are deleted regardless
