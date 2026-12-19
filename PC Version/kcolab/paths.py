"""Every path KColab touches, in one place."""

from __future__ import annotations

import os
from pathlib import Path

HOME = Path.home()

#: Settings, credentials and state. Override for tests / portable installs.
CONFIG_DIR = Path(os.environ.get("KCOLAB_CONFIG_DIR", HOME / ".config" / "kcolab"))
CREDS_DIR = CONFIG_DIR / "creds"
CONFIG_PATH = CONFIG_DIR / "config.json"
SETTINGS_PATH = CONFIG_DIR / "settings.json"
STATE_PATH = CONFIG_DIR / "state.json"
PENDING_PATH = CONFIG_DIR / "pending.json"

#: Managed binaries (cloudflared) live here, not in PATH.
SHARE_DIR = Path(os.environ.get("KCOLAB_DATA", HOME / ".local" / "share" / "kcolab"))
BIN_DIR = SHARE_DIR / "bin"

#: Henny's official CelStudio wallpaper folder.
WALLPAPER_DIR = Path(
    os.environ.get("KCOLAB_WALLPAPERS", HOME / "Documents" / "Projects" / "Python" / ".png")
)


def ensure_dirs() -> None:
    for directory in (CONFIG_DIR, CREDS_DIR, SHARE_DIR, BIN_DIR):
        directory.mkdir(parents=True, exist_ok=True)
