"""FastAPI application factory."""

from __future__ import annotations

import logging
import threading
from contextlib import asynccontextmanager
from pathlib import Path

from fastapi import FastAPI, Request
from fastapi.responses import FileResponse, JSONResponse
from fastapi.staticfiles import StaticFiles

from . import __version__, auth, client, db, health, retention, sync, versions
from .config import Settings, load_settings
from .routes import admin_client as admin_client_routes
from .routes import admin_media as admin_media_routes
from .routes import auth as auth_routes
from .routes import client as client_routes
from .routes import delivery as delivery_routes
from .routes import dropbox as dropbox_routes
from .routes import journal as journal_routes
from .routes import projects as project_routes
from .routes import songs as song_routes

ANDROID_PACKAGE = "io.github.linuxkernel44.mixledger"
STATIC_DIR = Path(__file__).parent / "static"
FRONTEND_DIST = Path(__file__).resolve().parents[2] / "frontend" / "dist"

SECURITY_HEADERS = {
    "Content-Security-Policy": (
        "default-src 'self'; img-src 'self' data:; style-src 'self'; script-src 'self'; "
        "media-src 'self' https://*.dropboxusercontent.com; "
        "frame-ancestors 'none'; base-uri 'none'; form-action 'self'"
    ),
    "Referrer-Policy": "no-referrer",
    "X-Content-Type-Options": "nosniff",
    "X-Frame-Options": "DENY",
    "Permissions-Policy": "camera=(), microphone=(), geolocation=()",
    "Cross-Origin-Opener-Policy": "same-origin",
    "Cross-Origin-Resource-Policy": "same-origin",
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
                    health.raise_alerts(conn, health.collect(conn, settings.data_dir))
                    today = auth.now_iso()[:10]
                    last = conn.execute("SELECT value FROM app_setting WHERE key = 'retention_last_run'").fetchone()
                    if not last or last["value"] != today:
                        outcome = retention.run(conn)
                        conn.execute(
                            "INSERT INTO app_setting(key, value) VALUES ('retention_last_run', ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value",
                            (today,),
                        )
                        if outcome["purged"] or outcome["warned"]:
                            log.info("Retention run: %s", outcome)
            except Exception:  # noqa: BLE001
                log.exception("Scheduled sync failed")

    def peaks_worker() -> None:
        """Computes waveforms in its own thread so large downloads never delay change detection."""
        log = logging.getLogger("mixledger.peaks")
        while not stop.is_set():
            versions.wake.wait(600)
            versions.wake.clear()
            if stop.is_set():
                break
            try:
                versions.process_pending(settings)
                with db.open_db(settings.db_path) as conn:
                    client.purge_expired(conn)
            except Exception:  # noqa: BLE001
                log.exception("Waveform run failed")

    @asynccontextmanager
    async def lifespan(_: FastAPI):
        for target, name in ((scheduler, "mixledger-sync"), (peaks_worker, "mixledger-peaks")):
            threading.Thread(target=target, name=name, daemon=True).start()
        wake.set()  # initial sync shortly after start-up
        versions.wake.set()
        yield
        stop.set()
        wake.set()
        versions.wake.set()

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
        if request.url.path.startswith(("/api/", "/p/", "/d/")):  # API data and the pages that swap a secret link for a cookie
            response.headers["Cache-Control"] = "no-store"
        return response

    @app.api_route("/api/health", methods=["GET", "HEAD"])
    def liveness() -> JSONResponse:  # not "health": that would shadow the health module used by the scheduler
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
    app.include_router(admin_client_routes.project_links, prefix="/api/projects")
    app.include_router(admin_client_routes.links_router, prefix="/api/links")
    app.include_router(admin_client_routes.visitors_router, prefix="/api/visitors")
    app.include_router(admin_client_routes.versions_router, prefix="/api/versions")
    app.include_router(admin_client_routes.comments_router, prefix="/api/comments")
    app.include_router(admin_client_routes.privacy_router, prefix="/api/settings/privacy")
    app.include_router(admin_media_routes.browse_router, prefix="/api/dropbox")
    app.include_router(admin_media_routes.song_media, prefix="/api/songs")
    app.include_router(admin_media_routes.versions_media, prefix="/api/versions")
    app.include_router(admin_media_routes.references_router, prefix="/api/references")
    app.include_router(delivery_routes.admin_router, prefix="/api/projects")
    app.include_router(delivery_routes.manage_router, prefix="/api/deliveries")
    app.include_router(delivery_routes.pages)
    app.include_router(delivery_routes.public, prefix="/api/delivery")
    app.include_router(journal_routes.journal_router, prefix="/api/journal")
    app.include_router(journal_routes.search_router, prefix="/api/search")
    app.include_router(client_routes.api, prefix="/api/client")
    app.include_router(client_routes.pages)
    app.include_router(project_routes.activity_router, prefix="/api/activity")

    @app.api_route("/.well-known/assetlinks.json", methods=["GET", "HEAD"], include_in_schema=False)
    def asset_links() -> JSONResponse:
        """Lets Android open this server's /p/ and /d/ links in the MixLedger app, once the signing key is configured."""
        if not settings.android_cert_sha256:
            return JSONResponse({"detail": "Not found."}, status_code=404)
        return JSONResponse(
            [{
                "relation": ["delegate_permission/common.handle_all_urls"],
                "target": {
                    "namespace": "android_app",
                    "package_name": ANDROID_PACKAGE,
                    "sha256_cert_fingerprints": list(settings.android_cert_sha256),
                },
            }],
            headers={"Cache-Control": "public, max-age=3600"},
        )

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
