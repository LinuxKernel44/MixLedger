"""FastAPI application factory."""

from __future__ import annotations

from pathlib import Path

from fastapi import FastAPI, Request
from fastapi.responses import FileResponse, JSONResponse
from fastapi.staticfiles import StaticFiles

from . import __version__, auth, db
from .config import Settings, load_settings
from .routes import auth as auth_routes

STATIC_DIR = Path(__file__).parent / "static"
FRONTEND_DIST = Path(__file__).resolve().parents[2] / "frontend" / "dist"

SECURITY_HEADERS = {
    "Content-Security-Policy": (
        "default-src 'self'; img-src 'self' data:; style-src 'self'; script-src 'self'; "
        "frame-ancestors 'none'; base-uri 'none'; form-action 'self'"
    ),
    "Referrer-Policy": "no-referrer",
    "X-Content-Type-Options": "nosniff",
    "X-Frame-Options": "DENY",
    "Permissions-Policy": "camera=(), microphone=(), geolocation=()",
    "Cross-Origin-Opener-Policy": "same-origin",
}


def create_app(settings: Settings | None = None) -> FastAPI:
    settings = settings or load_settings()
    settings.data_dir.mkdir(parents=True, exist_ok=True)
    with db.open_db(settings.db_path) as conn:
        db.migrate(conn)
        auth.purge_expired(conn)

    # No interactive docs or schema in production: smaller attack surface.
    app = FastAPI(title="MixLedger", version=__version__, docs_url=None, redoc_url=None, openapi_url=None)
    app.state.settings = settings

    @app.middleware("http")
    async def security_headers(request: Request, call_next):
        response = await call_next(request)
        for name, value in SECURITY_HEADERS.items():
            response.headers.setdefault(name, value)
        if request.url.path.startswith("/api/"):
            response.headers["Cache-Control"] = "no-store"
        return response

    @app.api_route("/api/health", methods=["GET", "HEAD"])
    def health() -> JSONResponse:
        try:
            with db.open_db(settings.db_path) as conn:
                conn.execute("SELECT 1").fetchone()
        except Exception:  # noqa: BLE001
            return JSONResponse({"status": "error"}, status_code=503)
        return JSONResponse({"status": "ok", "version": __version__})

    app.include_router(auth_routes.router, prefix="/api/auth")

    static_root = FRONTEND_DIST if (FRONTEND_DIST / "index.html").exists() else STATIC_DIR
    app.mount("/assets", StaticFiles(directory=static_root / "assets", check_dir=False), name="assets")

    @app.api_route("/{path:path}", methods=["GET", "HEAD"], include_in_schema=False)
    def spa(path: str):
        if path.startswith("api/"):
            return JSONResponse({"detail": "Not found."}, status_code=404)
        candidate = (static_root / path).resolve()
        if path and candidate.is_file() and static_root.resolve() in candidate.parents:
            return FileResponse(candidate)
        return FileResponse(static_root / "index.html")

    return app
