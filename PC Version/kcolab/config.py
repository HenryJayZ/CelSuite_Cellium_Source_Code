"""Local settings stored at ~/.config/kcolab/config.json (mode 0600)."""

from __future__ import annotations

import json
import os
import re
import shutil
import subprocess
from dataclasses import asdict, dataclass, field
from pathlib import Path

from . import paths

#: (Kaggle machine_shape, UI label, one-line description).
ACCELERATORS: tuple[tuple[str, str, str], ...] = (
    ("NvidiaTeslaT4", "T4 ×2", "Dual T4 · 15 GB each · the default free GPU"),
    ("NvidiaTeslaP100", "P100", "Single P100 · 16 GB · classic Kaggle GPU"),
    ("", "CPU only", "No accelerator · leaves your GPU quota untouched"),
    ("Tpu1VmV38", "TPU v3-8", "TPU · 9 h session cap instead of 12 h"),
)

DEFAULT_WALLPAPERS = (
    "CelWeave Dark Purple.png",
    "CelWeave Cyan Sage.png",
    "CelWeave Teal.png",
    "CelWeave Pink.png",
)

NOTEBOOK_RE = re.compile(r"^[A-Za-z0-9_.-]+/[a-z0-9][a-z0-9-]*$")
ALIAS_RE = re.compile(r"^[A-Za-z0-9][A-Za-z0-9._-]{0,40}$")


@dataclass
class Profile:
    """One Kaggle account. Its OAuth token lives in creds/<name>.json."""

    username: str = ""


@dataclass
class Config:
    schema: int = 1
    active: str = "main"
    profiles: dict[str, Profile] = field(default_factory=dict)
    #: owner/slug of the private notebook KColab uses as its box.
    notebook: str = ""
    notebook_id: int = 0
    default_accelerator: str = "NvidiaTeslaT4"
    default_hours: float = 9.0
    ssh_alias: str = "kaggle-box"
    ssh_key: str = ""
    wallpaper: str = ""
    overlay: float = 0.74
    glass: float = 0.55
    install_opencode: bool = True
    #: provider/model id pushed as the default for new OpenCode sessions.
    model: str = ""
    #: keep the personal OpenCode Zen key off boxes (free account instead).
    skip_opencode_zen: bool = True
    #: optional daily auto-launch while CelStudio is open.
    auto_launch: bool = False
    auto_launch_at: str = "09:00"
    #: unlimited mode: stop early, save, and chain a fresh CPU session.
    unlimited: bool = False
    unlimited_lead: int = 60
    #: start `oc` in tmux as soon as a box finishes restoring.
    autostart_opencode: bool = True
    #: experimental: keep a box alive without the app (Kaggle CLI on the box).
    cloud_chain: bool = False
    cloud_chain_max: int = 3
    chain_state: str = "dataset"
    #: install Playwright + Xvfb + X automation on the box (background).
    browser_tools: bool = True
    #: fast lane: drive the Kaggle editor for a CPU interactive session.
    cpu_lane: bool = True
    #: Box-side snapshot cadence in minutes (capped to 10 min); 0 turns checkpoints off.
    checkpoint_minutes: int = 30
    #: Private GitHub repo for checkpoints (owner/repo). Empty = auto-detect
    #: from the signed-in GitHub account (your login + "/kcolab-chats-backup").
    checkpoint_repo: str = ""
    #: Preferred tunnel: "cloudflare" (Quick Tunnel + Tailscale fallback) or "tailscale".
    tunnel: str = "cloudflare"
    #: Terminal stream frames per second (1 = maximum data saving on metered links).
    terminal_fps: int = 12

    def profile(self, name: str = "") -> Profile:
        name = name or self.active or "main"
        self.active = self.active or name
        if name not in self.profiles:
            self.profiles[name] = Profile()
        return self.profiles[name]

    @property
    def username(self) -> str:
        return self.profile().username


def default_wallpaper() -> str:
    for name in DEFAULT_WALLPAPERS:
        candidate = paths.WALLPAPER_DIR / name
        if candidate.exists():
            return str(candidate)
    for candidate in sorted(paths.WALLPAPER_DIR.glob("CelWeave*.png")):
        return str(candidate)
    return ""


def accelerator_label(shape: str) -> str:
    for key, label, _desc in ACCELERATORS:
        if key == shape:
            return label
    return shape or "CPU only"


def auto_launch_due(at: str, when) -> bool:
    """True when ``when`` (datetime) matches an ``HH:MM`` schedule string."""
    try:
        hour, minute = (int(part) for part in str(at).split(":", 1))
    except (TypeError, ValueError):
        return False
    return when.hour == hour and when.minute == minute


def _github_token_for_repo() -> str:
    for name in ("GITHUB_TOKEN_ADMIN", "GITHUB_ADMIN", "GH_TOKEN", "GITHUB_TOKEN"):
        value = os.environ.get(name)
        if value:
            return value.strip()
    for path in (
        paths.CONFIG_DIR / "github_token",
        Path.home() / ".config" / "kcolab" / "github_token",
        Path.home() / ".config" / "github_token",
        Path.home() / ".config" / "henny_github_token",
    ):
        try:
            value = path.read_text().strip()
        except OSError:
            continue
        if value:
            return value
    return ""


def resolve_checkpoint_repo(cfg: "Config") -> str:
    """The checkpoint repo for this user: explicit setting, else GitHub login."""
    explicit = (getattr(cfg, "checkpoint_repo", "") or os.environ.get("KCOLAB_CHECKPOINT_REPO", "")).strip()
    if explicit:
        return explicit if "/" in explicit else ""
    cache = paths.CONFIG_DIR / "github_login.txt"
    login = ""
    try:
        login = cache.read_text().strip()
    except OSError:
        pass
    if not login:
        token = _github_token_for_repo()
        if token and shutil.which("gh"):
            try:
                env = os.environ.copy()
                env["GH_TOKEN"] = token
                env["GITHUB_TOKEN"] = token
                proc = subprocess.run(
                    ["gh", "api", "user", "--jq", ".login"],
                    capture_output=True, text=True, timeout=12, env=env,
                )
                if proc.returncode == 0 and proc.stdout.strip():
                    login = proc.stdout.strip().splitlines()[-1].strip()
                    if login:
                        try:
                            paths.ensure_dirs()
                            cache.write_text(login)
                        except OSError:
                            pass
            except (OSError, subprocess.SubprocessError):
                pass
        if not login:
            try:
                proc = subprocess.run(
                    ["git", "config", "--global", "github.user"],
                    capture_output=True, text=True, timeout=5,
                )
                if proc.returncode == 0 and proc.stdout.strip():
                    login = proc.stdout.strip()
            except (OSError, subprocess.SubprocessError):
                pass
    return f"{login}/kcolab-chats-backup" if login else ""


def slugify(value: str) -> str:
    return re.sub(r"[^a-z0-9]+", "-", value.lower()).strip("-")


def normalize_tunnel(value: object) -> str:
    """Only Cloudflare and Tailscale are valid tunnel choices."""
    return "tailscale" if str(value or "").strip().lower() == "tailscale" else "cloudflare"


def load() -> Config:
    paths.ensure_dirs()
    cfg = Config()
    if paths.CONFIG_PATH.exists():
        raw = json.loads(paths.CONFIG_PATH.read_text(encoding="utf-8"))
        if not isinstance(raw, dict):
            raise ValueError(f"{paths.CONFIG_PATH} is not a KColab config")
        profiles = {
            str(name): Profile(username=str((data or {}).get("username") or ""))
            for name, data in (raw.get("profiles") or {}).items()
        }
        cfg = Config(**{k: v for k, v in raw.items() if k in Config.__dataclass_fields__})
        cfg.profiles = profiles
    if not cfg.active:
        cfg.active = "main"
    cfg.profile(cfg.active)
    if not cfg.wallpaper:
        cfg.wallpaper = default_wallpaper()
    cfg.tunnel = normalize_tunnel(cfg.tunnel)
    return cfg


def save(cfg: Config) -> None:
    paths.ensure_dirs()
    tmp = paths.CONFIG_PATH.with_name(paths.CONFIG_PATH.name + ".tmp")
    fd = os.open(tmp, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
    with os.fdopen(fd, "w", encoding="utf-8") as handle:
        json.dump(asdict(cfg), handle, indent=2)
    os.chmod(tmp, 0o600)
    tmp.replace(paths.CONFIG_PATH)


def load_settings() -> dict:
    """Read the explicit UI settings file (``settings.json``)."""
    paths.ensure_dirs()
    if not paths.SETTINGS_PATH.exists():
        return {}
    try:
        raw = json.loads(paths.SETTINGS_PATH.read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return {}
    return raw if isinstance(raw, dict) else {}


def save_settings(data: dict) -> None:
    """Write ``settings.json`` atomically, mode 0600."""
    paths.ensure_dirs()
    tmp = paths.SETTINGS_PATH.with_name(paths.SETTINGS_PATH.name + ".tmp")
    fd = os.open(tmp, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
    with os.fdopen(fd, "w", encoding="utf-8") as handle:
        json.dump(data, handle, indent=2, sort_keys=True)
    os.chmod(tmp, 0o600)
    tmp.replace(paths.SETTINGS_PATH)


def apply_settings(cfg: Config, data: dict) -> None:
    """Overlay ``settings.json`` onto ``cfg``; explicit settings win."""
    if not isinstance(data, dict):
        return
    skip = {"schema", "active", "profiles", "notebook_id"}
    for name in Config.__dataclass_fields__:
        if name in skip or name not in data:
            continue
        value = data[name]
        current = getattr(cfg, name)
        try:
            if isinstance(current, bool):
                if not isinstance(value, bool):
                    continue
            elif isinstance(current, int):
                value = int(value)
            elif isinstance(current, float):
                value = float(value)
            elif isinstance(current, str):
                value = "" if value is None else str(value)
        except (TypeError, ValueError):
            continue
        setattr(cfg, name, value)
    cfg.default_hours = max(1.0, min(12.0, float(cfg.default_hours or 9.0)))
    cfg.overlay = max(0.2, min(0.95, float(cfg.overlay or 0.74)))
    cfg.glass = max(0.2, min(0.92, float(cfg.glass or 0.55)))
    cfg.checkpoint_minutes = max(0, min(180, int(cfg.checkpoint_minutes or 0)))
    cfg.terminal_fps = max(1, min(30, int(cfg.terminal_fps or 12)))
    cfg.tunnel = normalize_tunnel(cfg.tunnel)
    if cfg.notebook and not NOTEBOOK_RE.match(cfg.notebook):
        cfg.notebook = ""
    if not ALIAS_RE.match(cfg.ssh_alias or ""):
        cfg.ssh_alias = "kaggle-box"


def ensure_key_file(cfg: Config) -> Path | None:
    path = Path(cfg.ssh_key).expanduser() if cfg.ssh_key else paths.HOME / ".ssh" / "id_ed25519"
    return path if path.exists() else None
