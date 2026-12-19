"""Locate, or fetch, the local ``cloudflared`` binary.

Quick tunnels need no Cloudflare account. The same binary doubles as the SSH
ProxyCommand (``cloudflared access ssh``), so one download covers both sides.

Asset selection/architecture logic is adapted from MIT-licensed kdev.
"""

from __future__ import annotations

import platform
import shutil
import stat
import subprocess
import tarfile
import tempfile
import urllib.request
from pathlib import Path
from typing import Callable

from . import paths
from .errors import KcolabError

RELEASE = "https://github.com/cloudflare/cloudflared/releases/latest/download"
_ASSETS = {
    ("Darwin", "arm64"): "cloudflared-darwin-arm64.tgz",
    ("Darwin", "x86_64"): "cloudflared-darwin-amd64.tgz",
    ("Linux", "x86_64"): "cloudflared-linux-amd64",
    ("Linux", "aarch64"): "cloudflared-linux-arm64",
    ("Linux", "arm64"): "cloudflared-linux-arm64",
    ("Linux", "armv7l"): "cloudflared-linux-arm",
    ("Windows", "AMD64"): "cloudflared-windows-amd64.exe",
    ("Windows", "x86_64"): "cloudflared-windows-amd64.exe",
}


def managed_path() -> Path:
    name = "cloudflared.exe" if platform.system() == "Windows" else "cloudflared"
    return paths.BIN_DIR / name


def find() -> Path | None:
    system = shutil.which("cloudflared")
    if system:
        return Path(system)
    managed = managed_path()
    return managed if managed.exists() else None


def version(path: Path) -> str:
    try:
        proc = subprocess.run(
            [str(path), "--version"], capture_output=True, text=True, timeout=20
        )
        return (proc.stdout or proc.stderr).strip().splitlines()[0]
    except (OSError, subprocess.SubprocessError, IndexError):
        return "unknown"


def asset_name() -> str:
    key = (platform.system(), platform.machine())
    if key not in _ASSETS:
        raise KcolabError(
            f"No cloudflared build for {key[0]}/{key[1]}.",
            "Install it from https://pkg.cloudflare.com and put it on PATH.",
        )
    return _ASSETS[key]


def install(progress: Callable[[int, int], None] | None = None) -> Path:
    paths.ensure_dirs()
    asset = asset_name()
    url = f"{RELEASE}/{asset}"
    destination = managed_path()

    with tempfile.TemporaryDirectory() as tmp:
        archive = Path(tmp) / asset
        with urllib.request.urlopen(url, timeout=120) as response:
            total = int(response.headers.get("Content-Length") or 0)
            done = 0
            with archive.open("wb") as handle:
                while chunk := response.read(262144):
                    handle.write(chunk)
                    done += len(chunk)
                    if progress:
                        progress(done, total)

        if asset.endswith(".tgz"):
            with tarfile.open(archive) as bundle:
                member = next(
                    (
                        item
                        for item in bundle.getmembers()
                        if item.isfile() and Path(item.name).name.startswith("cloudflared")
                    ),
                    None,
                )
                if member is None:
                    raise KcolabError(f"No cloudflared binary inside {asset}")
                stream = bundle.extractfile(member)
                if stream is None:
                    raise KcolabError(f"Could not read cloudflared out of {asset}")
                extracted = Path(tmp) / "cloudflared"
                with stream, extracted.open("wb") as out:
                    shutil.copyfileobj(stream, out)
            shutil.move(str(extracted), destination)
        else:
            shutil.move(str(archive), destination)

    destination.chmod(destination.stat().st_mode | stat.S_IXUSR | stat.S_IXGRP | stat.S_IXOTH)
    if version(destination) == "unknown":
        destination.unlink(missing_ok=True)
        raise KcolabError(f"Downloaded cloudflared from {url} but it would not run.")
    return destination


def ensure() -> Path:
    found = find()
    if found:
        return found
    return install()


def proxy_command(path: Path | None = None) -> str:
    """The ProxyCommand written into ~/.ssh/config."""
    chosen = path or find()
    if chosen is None:
        return "cloudflared access ssh --hostname %h"
    text = str(chosen)
    if any(char in text for char in ' \t"\'\\$`'):
        escaped = text.replace("\\", "\\\\").replace('"', '\\"').replace("$", "\\$").replace("`", "\\`")
        text = f'"{escaped}"'
    return f"{text} access ssh --hostname %h"
