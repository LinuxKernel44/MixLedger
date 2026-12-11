"""Admin login, logout and session endpoints."""

from __future__ import annotations

import secrets
from urllib.parse import urlsplit

from fastapi import APIRouter, Depends, HTTPException, Request, Response
from pydantic import BaseModel, Field

from .. import auth, db
from ..config import Settings

router = APIRouter()

SAFE_METHODS = {"GET", "HEAD", "OPTIONS"}


def get_settings(request: Request) -> Settings:
    return request.app.state.settings


def client_ip(request: Request) -> str:
    peer = request.client.host if request.client else "unknown"
    # Trust the proxy header only when the request really came from the local nginx.
    if peer in ("127.0.0.1", "::1"):
        return request.headers.get("x-real-ip", peer)[:64]
    return peer


def check_origin(request: Request, settings: Settings) -> None:
    """Rejects cross-site state-changing requests (defense in depth next to SameSite + CSRF token)."""
    origin = request.headers.get("origin")
    if origin is None:
        return
    expected = urlsplit(settings.base_url)
    given = urlsplit(origin)
    if (given.scheme, given.netloc) != (expected.scheme, expected.netloc):
        raise HTTPException(403, "Cross-origin request rejected.")


def require_admin(request: Request, settings: Settings = Depends(get_settings)) -> dict:
    token = request.cookies.get(auth.SESSION_COOKIE)
    with db.open_db(settings.db_path) as conn:
        session = auth.get_session(conn, token)
        if session:
            auth.slide_session(conn, settings, session)
    if not session:
        raise HTTPException(401, "Not signed in.")
    if request.method not in SAFE_METHODS:
        check_origin(request, settings)
        header = request.headers.get("x-csrf-token", "")
        if not secrets.compare_digest(header, session["csrf_token"]):
            raise HTTPException(403, "Invalid CSRF token.")
    return {"admin_id": session["admin_id"], "username": session["username"], "csrf": session["csrf_token"]}


class LoginBody(BaseModel):
    username: str = Field(max_length=64)
    password: str = Field(max_length=256)
    code: str = Field(max_length=32, description="6-digit authenticator code or a recovery code")


@router.post("/login")
def login(body: LoginBody, request: Request, response: Response, settings: Settings = Depends(get_settings)):
    check_origin(request, settings)
    with db.open_db(settings.db_path) as conn:
        try:
            token, csrf = auth.login(conn, settings, client_ip(request), body.username, body.password, body.code)
        except auth.RateLimited:
            raise HTTPException(429, "Too many attempts. Try again later.") from None
        except auth.LoginError:
            raise HTTPException(401, "Invalid credentials.") from None
    response.set_cookie(
        auth.SESSION_COOKIE,
        token,
        max_age=auth.cookie_max_age(settings),
        httponly=True,
        secure=settings.cookie_secure,
        samesite="lax",
        path="/",
    )
    return {"username": body.username.strip().lower(), "csrf": csrf}


@router.post("/logout")
def logout(request: Request, response: Response, admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    with db.open_db(settings.db_path) as conn:
        auth.logout(conn, request.cookies.get(auth.SESSION_COOKIE))
    response.delete_cookie(auth.SESSION_COOKIE, path="/")
    return {"ok": True}


@router.get("/me")
def me(admin: dict = Depends(require_admin)):
    return {"username": admin["username"], "csrf": admin["csrf"]}
