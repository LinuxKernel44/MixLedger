"""FastAPI application factory."""

from __future__ import annotations

import logging
import threading
from contextlib import asynccontextmanager
from pathlib import Path

from fastapi import FastAPI, Request
from fastapi.responses import FileResponse, JSONResponse
from fastapi.staticfiles import StaticFiles

from . import __version__, auth, db, sync
from .config import Settings, load_settings
from .routes import auth as auth_routes
from .routes import dropbox as dropbox_routes
from .routes import projects as project_routes
from .routes import songs as song_routes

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

    wake = threading.Event()
    stop = threading.Event()

    def scheduler() -> None:
        """Syncs on every wake-up (webhook, new project, manual) and at least every sync_interval_seconds."""
        log = logging.getLogger("mixledger.scheduler")
        while not stop.is_set():
            wake.wait(settings.sync_interval_seconds)
            wake.clear()
            if stop.is_set():
                break
            try:
                sync.sync_all(settings)
                with db.open_db(settings.db_path) as conn:
                    auth.purge_expired(conn)
            except Exception:  # noqa: BLE001
                log.exception("Scheduled sync failed")

    @asynccontextmanager
    async def lifespan(_: FastAPI):
        thread = threading.Thread(target=scheduler, name="mixledger-sync", daemon=True)
        thread.start()
        wake.set()  # initial sync shortly after start-up
        yield
        stop.set()
        wake.set()

    # No interactive docs or schema in production: smaller attack surface.
    app = FastAPI(
        title="MixLedger", version=__version__, docs_url=None, redoc_url=None, openapi_url=None, lifespan=lifespan
    )
    app.state.settings = settings
    app.state.sync_trigger = wake.set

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
    app.include_router(dropbox_routes.router, prefix="/api/dropbox")
    app.include_router(project_routes.router, prefix="/api/projects")
    app.include_router(song_routes.project_extra, prefix="/api/projects")
    app.include_router(song_routes.songs_router, prefix="/api/songs")
    app.include_router(song_routes.checklist_router, prefix="/api/checklist")
    app.include_router(song_routes.notifications_router, prefix="/api/notifications")
    app.include_router(song_routes.settings_router, prefix="/api/settings")
    app.include_router(song_routes.dashboard_router, prefix="/api/dashboard")
    app.include_router(project_routes.activity_router, prefix="/api/activity")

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
