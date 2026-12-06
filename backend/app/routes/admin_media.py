"""Admin: file picker, manual versions, version details, reference tracks and listening previews."""

from __future__ import annotations

import json

from fastapi import APIRouter, Depends, HTTPException, Query
from pydantic import BaseModel, Field

from .. import db, songs, versions
from .. import dropbox as dbx_mod
from ..auth import now_iso
from ..config import Settings
from .auth import get_settings, require_admin

browse_router = APIRouter()
song_media = APIRouter()
versions_media = APIRouter()
references_router = APIRouter()


def _dropbox_error(exc: Exception):
    if isinstance(exc, dbx_mod.NotConnected):
        return HTTPException(409, str(exc))
    if isinstance(exc, dbx_mod.PathNotFound):
        return HTTPException(404, "Not found in Dropbox.")
    return HTTPException(502, str(exc))


@browse_router.get("/browse")
def browse(path: str = Query("", max_length=1024), admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    """Folders plus audio files at a path, for choosing a mix or reference from anywhere in your Dropbox."""
    if path and not path.startswith("/"):
        raise HTTPException(422, "Path must start with a slash.")
    with db.open_db(settings.db_path) as conn:
        try:
            entries = dbx_mod.Dropbox(conn, settings).list_audio(path)
        except dbx_mod.DropboxError as exc:
            raise _dropbox_error(exc) from None
    return {
        "path": path,
        "entries": [e for e in entries if e["kind"] == "folder" or songs.ext_of(e["path"]) in songs.AUDIO_EXT],
    }


def _verified_audio(conn, settings: Settings, path: str) -> dict:
    if not path.startswith("/") or ".." in path.split("/"):
        raise HTTPException(422, "Invalid Dropbox path.")
    try:
        meta = dbx_mod.Dropbox(conn, settings).call("files/get_metadata", {"path": path})
    except dbx_mod.DropboxError as exc:
        raise _dropbox_error(exc) from None
    if meta.get(".tag") != "file" or songs.ext_of(meta["path_lower"]) not in songs.AUDIO_EXT:
        raise HTTPException(422, "That is not an audio file.")
    return meta


class AttachBody(BaseModel):
    dropbox_path: str = Field(min_length=2, max_length=1024)
    label: str = Field("", max_length=80)
    version_no: int | None = Field(None, ge=1, le=999)


@song_media.post("/{song_id}/versions", status_code=201)
def attach_version(song_id: int, body: AttachBody, admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    with db.open_db(settings.db_path) as conn:
        if not conn.execute("SELECT 1 FROM song WHERE id = ?", (song_id,)).fetchone():
            raise HTTPException(404, "Song not found.")
        meta = _verified_audio(conn, settings, body.dropbox_path)
        number = body.version_no or (conn.execute("SELECT COALESCE(MAX(version_no), 0) FROM mix_version WHERE song_id = ?", (song_id,)).fetchone()[0] + 1)
        try:
            cur = conn.execute(
                "INSERT INTO mix_version(song_id, path_lower, path_display, version_no, size, rev, source, label) VALUES (?,?,?,?,?,?,'manual',?)",
                (song_id, meta["path_lower"], meta["path_display"], number, meta.get("size"), meta.get("rev"), body.label.strip()),
            )
        except Exception:  # noqa: BLE001 - UNIQUE (song_id, path_lower)
            raise HTTPException(409, "This file is already a version of this song.") from None
    versions.wake.set()
    return {"id": cur.lastrowid}


class VersionPatch(BaseModel):
    label: str | None = Field(None, max_length=80)
    note: str | None = Field(None, max_length=2000)
    version_no: int | None = Field(None, ge=1, le=999)


@versions_media.patch("/{version_id}")
def patch_version(version_id: int, body: VersionPatch, admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    with db.open_db(settings.db_path) as conn:
        if not conn.execute("SELECT 1 FROM mix_version WHERE id = ?", (version_id,)).fetchone():
            raise HTTPException(404, "Version not found.")
        if body.label is not None:
            conn.execute("UPDATE mix_version SET label = ? WHERE id = ?", (body.label.strip(), version_id))
        if body.note is not None:
            conn.execute("UPDATE mix_version SET note = ? WHERE id = ?", (body.note.strip(), version_id))
        if body.version_no is not None:
            conn.execute("UPDATE mix_version SET version_no = ? WHERE id = ?", (body.version_no, version_id))
    return {"ok": True}


@versions_media.delete("/{version_id}")
def delete_version(version_id: int, admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    """Removes a hand-attached version and its comments. Detected versions are hidden by unpublishing instead."""
    with db.open_db(settings.db_path) as conn:
        row = conn.execute("SELECT source FROM mix_version WHERE id = ?", (version_id,)).fetchone()
        if not row:
            raise HTTPException(404, "Version not found.")
        if row["source"] != "manual":
            raise HTTPException(409, "Detected versions cannot be deleted; unpublish them or remove the file in Dropbox.")
        conn.execute("DELETE FROM mix_version WHERE id = ?", (version_id,))
    return {"ok": True}


@versions_media.get("/{version_id}/stream")
def preview_stream(version_id: int, admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    with db.open_db(settings.db_path) as conn:
        row = conn.execute("SELECT path_lower, lufs FROM mix_version WHERE id = ?", (version_id,)).fetchone()
        if not row:
            raise HTTPException(404, "Version not found.")
        try:
            return {"url": dbx_mod.Dropbox(conn, settings).get_temporary_link(row["path_lower"]), "lufs": row["lufs"]}
        except dbx_mod.DropboxError as exc:
            raise _dropbox_error(exc) from None


@versions_media.get("/{version_id}/peaks")
def preview_peaks(version_id: int, admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    with db.open_db(settings.db_path) as conn:
        row = conn.execute("SELECT peaks_json, duration_seconds FROM mix_version WHERE id = ?", (version_id,)).fetchone()
    if not row:
        raise HTTPException(404, "Version not found.")
    if not row["peaks_json"]:
        return {"ready": False}
    return {"ready": True, "duration": row["duration_seconds"], "peaks": json.loads(row["peaks_json"])}


@versions_media.get("/song/{song_id}/compare")
def compare_sources(song_id: int, admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    """Everything the admin player can play for a song (versions, published or not, and references)."""
    with db.open_db(settings.db_path) as conn:
        vs = conn.execute(
            "SELECT id, version_no, label, path_display, duration_seconds FROM mix_version WHERE song_id = ? AND available = 1 ORDER BY version_no, id",
            (song_id,),
        ).fetchall()
        refs = conn.execute("SELECT id, label FROM reference_track WHERE song_id = ? ORDER BY id", (song_id,)).fetchall()
    return {
        "versions": [{"id": v["id"], "version_no": v["version_no"], "label": v["label"], "file": v["path_display"].rsplit("/", 1)[-1], "duration": v["duration_seconds"]} for v in vs],
        "references": [dict(r) for r in refs],
    }


# ---- reference tracks ------------------------------------------------------------------------------------------


class RefBody(BaseModel):
    dropbox_path: str = Field(min_length=2, max_length=1024)
    label: str = Field(min_length=1, max_length=80)


@song_media.get("/{song_id}/references")
def list_references(song_id: int, admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    with db.open_db(settings.db_path) as conn:
        rows = conn.execute("SELECT * FROM reference_track WHERE song_id = ? ORDER BY id", (song_id,)).fetchall()
    return [
        {
            "id": r["id"], "label": r["label"], "file": r["path_display"].rsplit("/", 1)[-1], "size": r["size"],
            "published": bool(r["published"]), "duration": r["duration_seconds"], "analyzed": r["lufs"] is not None,
        }
        for r in rows
    ]


@song_media.post("/{song_id}/references", status_code=201)
def add_reference(song_id: int, body: RefBody, admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    with db.open_db(settings.db_path) as conn:
        if not conn.execute("SELECT 1 FROM song WHERE id = ?", (song_id,)).fetchone():
            raise HTTPException(404, "Song not found.")
        meta = _verified_audio(conn, settings, body.dropbox_path)
        try:
            cur = conn.execute(
                "INSERT INTO reference_track(song_id, label, path_lower, path_display, size) VALUES (?,?,?,?,?)",
                (song_id, body.label.strip(), meta["path_lower"], meta["path_display"], meta.get("size")),
            )
        except Exception:  # noqa: BLE001
            raise HTTPException(409, "This file is already a reference for this song.") from None
    versions.wake.set()
    return {"id": cur.lastrowid}


class RefPublish(BaseModel):
    published: bool


@references_router.post("/{ref_id}/publish")
def publish_reference(ref_id: int, body: RefPublish, admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    with db.open_db(settings.db_path) as conn:
        cur = conn.execute("UPDATE reference_track SET published = ? WHERE id = ?", (int(body.published), ref_id))
        if cur.rowcount:
            conn.execute("INSERT INTO audit_log(actor, action, detail) VALUES ('admin', ?, ?)", ("reference.shared" if body.published else "reference.unshared", str(ref_id)))
    if not cur.rowcount:
        raise HTTPException(404, "Reference not found.")
    return {"ok": True}


@references_router.delete("/{ref_id}")
def delete_reference(ref_id: int, admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    with db.open_db(settings.db_path) as conn:
        conn.execute("DELETE FROM reference_track WHERE id = ?", (ref_id,))
    return {"ok": True}


@references_router.get("/{ref_id}/stream")
def reference_preview_stream(ref_id: int, admin: dict = Depends(require_admin), settings: Settings = Depends(get_settings)):
    with db.open_db(settings.db_path) as conn:
        row = conn.execute("SELECT path_lower, lufs FROM reference_track WHERE id = ?", (ref_id,)).fetchone()
        if not row:
            raise HTTPException(404, "Reference not found.")
        try:
            return {"url": dbx_mod.Dropbox(conn, settings).get_temporary_link(row["path_lower"]), "lufs": row["lufs"]}
        except dbx_mod.DropboxError as exc:
            raise _dropbox_error(exc) from None
