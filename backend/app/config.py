"""Runtime configuration, read from MIXLEDGER_* environment variables."""

from __future__ import annotations

import base64
import os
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
    session_hours: int = 12
    login_ip_limit: int = 10  # failed attempts per IP per window
    login_user_limit: int = 5  # failed attempts per username per window
    login_window_minutes: int = 15

    @property
    def db_path(self) -> Path:
        return self.data_dir / "mixledger.db"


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
        base_url=os.environ.get("MIXLEDGER_BASE_URL", "https://mixledger.example.com").rstrip("/"),
        cookie_secure=os.environ.get("MIXLEDGER_COOKIE_SECURE", "true").lower() != "false",
        master_key=master_key,
        dropbox_app_key=os.environ.get("MIXLEDGER_DROPBOX_APP_KEY", ""),
        dropbox_app_secret=os.environ.get("MIXLEDGER_DROPBOX_APP_SECRET", ""),
    )
