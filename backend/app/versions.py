"""Mix versions: detection from `Mixes` folders and waveform peak generation."""

from __future__ import annotations

import array
import json
import logging
import re
import sqlite3
import subprocess
import threading

from . import db, songs
from .config import Settings
from .dropbox import Dropbox, DropboxError, NotConnected

log = logging.getLogger("mixledger.versions")

wake = threading.Event()  # set when new versions need their waveform computed
_peaks_lock = threading.Lock()

VERSION_RE = re.compile(r"(?:^|[\s_.\-])v(\d{1,3})$", re.IGNORECASE)
PEAK_BUCKETS = 1000
SAMPLE_RATE = 8000
MAX_ATTEMPTS = 3


def _stem(filename: str) -> str:
    return filename.rsplit(".", 1)[0] if "." in filename else filename


def parse_version_no(filename: str) -> int | None:
    m = VERSION_RE.search(_stem(filename).strip())
    return int(m.group(1)) if m else None


def _normalize(text: str) -> str:
    return re.sub(r"[^0-9a-z]+", "", text.lower())


def _base_name(filename: str) -> str:
    stem = _stem(filename)
    return VERSION_RE.sub("", stem).strip()


def detect_versions(conn: sqlite3.Connection, project: sqlite3.Row) -> int:
    """Finds mix files and records them as versions. Returns the number of new versions.

    Convention: `<project>/<song folder>/Mixes/<file>`, or `<project>/Mixes/<file>` whose name (minus a
    `_vN` suffix) matches a song name. Versions stay hidden from clients until published.
    """
    pid = project["id"]
    depth = len(project["dropbox_path"].lower().split("/"))
    song_rows = conn.execute("SELECT id, name, folder_path_lower FROM song WHERE project_id = ?", (pid,)).fetchall()
    by_folder = {s["folder_path_lower"]: s["id"] for s in song_rows if s["folder_path_lower"]}
    by_name = {_normalize(s["name"]): s["id"] for s in song_rows}

    found: dict[tuple[int, str], sqlite3.Row] = {}
    for f in conn.execute(
        "SELECT path_lower, path_display, size, rev FROM file WHERE project_id = ? AND deleted = 0", (pid,)
    ):
        if songs.ext_of(f["path_lower"]) not in songs.AUDIO_EXT:
            continue
        parts = f["path_lower"].split("/")
        rel = parts[depth:]
        filename = f["path_display"].rsplit("/", 1)[-1]
        song_id = None
        if len(rel) >= 3 and rel[1] == "mixes":
            song_id = by_folder.get("/".join(parts[: depth + 1]))
        elif len(rel) >= 2 and rel[0] == "mixes":
            song_id = by_name.get(_normalize(_base_name(filename)))
        if song_id is not None:
            found[(song_id, f["path_lower"])] = f

    created = 0
    conn.execute("BEGIN")
    existing = {
        (r["song_id"], r["path_lower"]): r
        for r in conn.execute(
            "SELECT v.* FROM mix_version v JOIN song s ON s.id = v.song_id WHERE s.project_id = ?", (pid,)
        )
    }
    for key, f in found.items():
        song_id, path_lower = key
        row = existing.get(key)
        if row is None:
            filename = f["path_display"].rsplit("/", 1)[-1]
            number = parse_version_no(filename)
            if number is None:
                number = (conn.execute("SELECT COALESCE(MAX(version_no), 0) FROM mix_version WHERE song_id = ?", (song_id,)).fetchone()[0]) + 1
            conn.execute(
                "INSERT INTO mix_version(song_id, path_lower, path_display, version_no, size, rev) VALUES (?,?,?,?,?,?)",
                (song_id, path_lower, f["path_display"], number, f["size"], f["rev"]),
            )
            created += 1
        elif row["rev"] != f["rev"] or not row["available"]:
            # Same file name, new audio: the old waveform no longer applies.
            conn.execute(
                """UPDATE mix_version SET path_display=?, size=?, rev=?, available=1, duration_seconds=NULL,
                   peaks_json=NULL, peaks_attempts=0, peaks_error=NULL WHERE id=?""",
                (f["path_display"], f["size"], f["rev"], row["id"]),
            )
    for key, row in existing.items():
        if key not in found and row["available"]:
            conn.execute("UPDATE mix_version SET available = 0 WHERE id = ?", (row["id"],))
    conn.execute("COMMIT")
    if created or conn.execute("SELECT 1 FROM mix_version WHERE peaks_json IS NULL AND available = 1 LIMIT 1").fetchone():
        wake.set()
    return created


# ---- waveform --------------------------------------------------------------------------------------------------


def compute_peaks(samples: array.array, buckets: int = PEAK_BUCKETS) -> list[float]:
    """Max absolute amplitude per bucket, normalized to 0..1."""
    n = len(samples)
    if n == 0:
        return []
    out = []
    for i in range(buckets):
        lo, hi = n * i // buckets, max(n * (i + 1) // buckets, n * i // buckets + 1)
        chunk = samples[lo:hi]
        if not chunk:
            break
        out.append(round(max(max(chunk), -min(chunk)) / 32768, 3))
    return out


def ffmpeg_decode(url: str) -> array.array:
    """Decodes remote audio to 8 kHz mono signed 16-bit samples. Arguments are a list (no shell)."""
    result = subprocess.run(
        [
            "ffmpeg", "-nostdin", "-v", "error", "-protocol_whitelist", "https,tls,tcp,crypto",
            "-t", "7200", "-i", url, "-f", "s16le", "-ac", "1", "-ar", str(SAMPLE_RATE), "-",
        ],
        capture_output=True,
        timeout=900,
        check=False,
    )
    if result.returncode != 0 or not result.stdout:
        raise RuntimeError("ffmpeg could not decode the file")
    samples = array.array("h")
    samples.frombytes(result.stdout[: len(result.stdout) // 2 * 2])
    return samples


def process_pending(settings: Settings, dbx_factory=Dropbox, decode=ffmpeg_decode) -> int:
    """Computes waveforms for versions that lack one. One run at a time."""
    if not _peaks_lock.acquire(blocking=False):
        return 0
    done = 0
    try:
        with db.open_db(settings.db_path) as conn:
            if not conn.execute("SELECT 1 FROM dropbox_connection").fetchone():
                return 0
            dbx = dbx_factory(conn, settings)
            pending = conn.execute(
                """SELECT id, path_lower FROM mix_version
                   WHERE peaks_json IS NULL AND available = 1 AND peaks_attempts < ?
                   ORDER BY published DESC, id LIMIT 10""",
                (MAX_ATTEMPTS,),
            ).fetchall()
            for v in pending:
                try:
                    url = dbx.get_temporary_link(v["path_lower"])
                    samples = decode(url)
                    peaks = compute_peaks(samples)
                    conn.execute(
                        "UPDATE mix_version SET peaks_json = ?, duration_seconds = ?, peaks_error = NULL WHERE id = ?",
                        (json.dumps(peaks), round(len(samples) / SAMPLE_RATE, 2), v["id"]),
                    )
                    done += 1
                except NotConnected:
                    break
                except (DropboxError, RuntimeError, subprocess.TimeoutExpired, OSError) as exc:
                    log.warning("Waveform failed for version %s: %s", v["id"], type(exc).__name__)
                    conn.execute(
                        "UPDATE mix_version SET peaks_attempts = peaks_attempts + 1, peaks_error = ? WHERE id = ?",
                        (str(exc)[:200], v["id"]),
                    )
    finally:
        _peaks_lock.release()
    return done
