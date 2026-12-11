"""Runtime configuration, read from MIXLEDGER_* environment variables."""

from __future__ import annotations

import base64
import os
import re
from dataclasses import dataclass
from pathlib import Path


@dataclass(frozen=True)
class Settings:
    data_dir: Path
    base_url: str
    cookie_secure: bool
    master_key: bytes  # 32 bytes, encrypts secrets stored in the database
    dropbox_app_key: str = ""
    dropbox_app_secret: str = ""
    sync_interval_seconds: int = 300
    # Admin sign-in is remembered: a session ends after this many idle days, or this many days after sign-in at the latest.
    session_idle_days: int = 30
    session_max_days: int = 90
    login_ip_limit: int = 10  # failed attempts per IP per window
    login_user_limit: int = 5  # failed attempts per username per window
    login_window_minutes: int = 15
    # SHA-256 fingerprints of the Android app's signing certificates ("AA:BB:..."), for verified App Links.
    android_cert_sha256: tuple[str, ...] = ()

    @property
    def db_path(self) -> Path:
        return self.data_dir / "mixledger.db"


_FINGERPRINT = re.compile(r"^[0-9A-F]{2}(:[0-9A-F]{2}){31}$")


def parse_fingerprints(raw: str) -> tuple[str, ...]:
    """Comma-separated SHA-256 certificate fingerprints, normalized to upper case with colons. Bad values are an error."""
    out = []
    for part in raw.split(","):
        value = part.strip().upper()
        if not value:
            continue
        if ":" not in value and len(value) == 64:
            value = ":".join(value[i : i + 2] for i in range(0, 64, 2))
        if not _FINGERPRINT.match(value):
            raise RuntimeError("MIXLEDGER_ANDROID_CERT_SHA256 must be comma-separated SHA-256 fingerprints (AA:BB:...)")
        out.append(value)
    return tuple(out)


def _days(name: str, default: int) -> int:
    raw = os.environ.get(name, "").strip()
    if not raw:
        return default
    if not raw.isdigit() or not 1 <= int(raw) <= 365:
        raise RuntimeError(f"{name} must be a number of days between 1 and 365")
    return int(raw)


def load_settings() -> Settings:
    raw_key = os.environ.get("MIXLEDGER_MASTER_KEY", "")
    try:
        master_key = base64.urlsafe_b64decode(raw_key.encode())
    except Exception as exc:  # noqa: BLE001
        raise RuntimeError("MIXLEDGER_MASTER_KEY is not valid base64") from exc
    if len(master_key) != 32:
        raise RuntimeError("MIXLEDGER_MASTER_KEY must decode to exactly 32 bytes")
    return Settings(
        data_dir=Path(os.environ.get("MIXLEDGER_DATA_DIR", "/srv/mixledger")),
        base_url=os.environ.get("MIXLEDGER_BASE_URL", "http://localhost:8000").rstrip("/"),
        cookie_secure=os.environ.get("MIXLEDGER_COOKIE_SECURE", "true").lower() != "false",
        master_key=master_key,
        dropbox_app_key=os.environ.get("MIXLEDGER_DROPBOX_APP_KEY", ""),
        dropbox_app_secret=os.environ.get("MIXLEDGER_DROPBOX_APP_SECRET", ""),
        android_cert_sha256=parse_fingerprints(os.environ.get("MIXLEDGER_ANDROID_CERT_SHA256", "")),
        session_idle_days=_days("MIXLEDGER_SESSION_IDLE_DAYS", 30),
        session_max_days=_days("MIXLEDGER_SESSION_MAX_DAYS", 90),
    )
