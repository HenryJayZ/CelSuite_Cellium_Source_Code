"""Rootless (userspace) Tailscale helpers for the PC side.

Tailscale runs without root or ``/dev/net/tun`` when ``tailscaled`` is started
with ``--tun=userspace-networking``. The SSH config then reaches the Kaggle box
through ``tailscale nc``, which pipes stdin/stdout over the tailnet directly.

Binaries come from Tailscale's official static tarballs under
``~/.local/share/kcolab/tailscale`` the first time Tailscale is used. The
download is resumable and verified before anything is unpacked, because the
tarball is about 42 MB and a slow/metered link can drop mid-transfer.
"""

from __future__ import annotations

import gzip
import hashlib
import http.client
import json
import os
import platform
import re
import shlex
import shutil
import socket
import subprocess
import tarfile
import tempfile
import time
import urllib.error
import urllib.request
import zlib
from datetime import datetime, timezone
from pathlib import Path
from typing import Callable

from . import paths
from .errors import KcolabError

INDEX_URL = "https://pkgs.tailscale.com/stable/?mode=json"
STABLE_URL = "https://pkgs.tailscale.com/stable"
KEYS_URL = "https://console.tailscale.com/admin/settings/keys"
LOGIN_URL_RE = re.compile(r"https://login\.tailscale\.com/[^\s\"'<>]+")
USER_AGENT = "CelStudio-KColab/1.0"
DOWNLOAD_ATTEMPTS = 8
DOWNLOAD_READ_TIMEOUT = 60.0
DOWNLOAD_CHUNK = 262144
_ARCHES = {
    "x86_64": "amd64",
    "amd64": "amd64",
    "aarch64": "arm64",
    "arm64": "arm64",
    "armv7l": "arm",
    "armv6l": "arm",
}


class _ArchiveError(Exception):
    """The downloaded tarball was incomplete, corrupt or unusable."""


def install_dir() -> Path:
    return paths.SHARE_DIR / "tailscale"


def managed_tailscale() -> Path:
    return install_dir() / "tailscale"


def managed_tailscaled() -> Path:
    return install_dir() / "tailscaled"


def socket_path() -> Path:
    return install_dir() / "tailscaled.sock"


def state_path() -> Path:
    return install_dir() / "tailscaled.state"


def pid_path() -> Path:
    return install_dir() / "tailscaled.pid"


def daemon_log_path() -> Path:
    return install_dir() / "tailscaled.log"


def login_log_path() -> Path:
    return install_dir() / "login.log"


def auth_key_path() -> Path:
    return paths.CONFIG_DIR / "tailscale_authkey"


def load_auth_key() -> str:
    """Return the saved Tailscale auth key (never printed or logged)."""
    for env_name in ("TS_AUTHKEY", "TAILSCALE_AUTHKEY"):
        value = os.environ.get(env_name, "").strip()
        if value:
            return value
    try:
        return auth_key_path().read_text(encoding="utf-8").strip()
    except OSError:
        return ""


def has_auth_key() -> bool:
    return bool(load_auth_key())


def save_auth_key(value: str) -> Path:
    """Store a reusable Tailscale auth key locally with mode 0600."""
    cleaned = str(value or "").strip()
    if not cleaned:
        raise KcolabError("Tailscale auth key was empty.")
    if not cleaned.startswith("tskey-"):
        raise KcolabError(
            "That does not look like a Tailscale auth key.",
            "Copy a Reusable + Ephemeral key starting with tskey- from "
            f"{KEYS_URL}.",
        )
    paths.ensure_dirs()
    target = auth_key_path()
    tmp = target.with_name(target.name + ".tmp")
    tmp.write_text(cleaned + "\n", encoding="utf-8")
    os.chmod(tmp, 0o600)
    os.replace(tmp, target)
    os.chmod(target, 0o600)
    return target


def clear_auth_key() -> None:
    try:
        auth_key_path().unlink(missing_ok=True)
    except OSError:
        pass


def find_binaries() -> tuple[Path, Path] | None:
    """Return (tailscale, tailscaled), preferring the managed pair."""
    managed = (managed_tailscale(), managed_tailscaled())
    if all(path.is_file() and path.stat().st_size > 0 for path in managed):
        return managed
    tailscale = shutil.which("tailscale")
    tailscaled = shutil.which("tailscaled")
    if tailscale and tailscaled:
        return Path(tailscale), Path(tailscaled)
    return None


def is_installed() -> bool:
    return find_binaries() is not None


def version(path: Path | None = None) -> str:
    chosen = path or (find_binaries()[0] if find_binaries() else None)
    if chosen is None:
        return "unknown"
    try:
        proc = subprocess.run(
            [str(chosen), "--version"], capture_output=True, text=True, timeout=15
        )
        lines = (proc.stdout or proc.stderr).strip().splitlines()
        return lines[0] if lines else "unknown"
    except (OSError, subprocess.SubprocessError, IndexError):
        return "unknown"


def _arch_key() -> str:
    if platform.system() != "Linux":
        raise KcolabError(
            f"Automatic Tailscale download is only wired for Linux (this is {platform.system()}).",
            "Install Tailscale on PATH, or use the Cloudflare tunnel.",
        )
    key = platform.machine().lower()
    if key not in _ARCHES:
        raise KcolabError(
            f"No Tailscale static build for Linux/{platform.machine()}.",
            "Install tailscale + tailscaled on PATH and retry.",
        )
    return _ARCHES[key]


def _read_meta(path: Path) -> dict:
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return {}
    return data if isinstance(data, dict) else {}


def _write_meta(path: Path, payload: dict) -> None:
    try:
        tmp = path.with_name(path.name + ".tmp")
        tmp.write_text(json.dumps(payload), encoding="utf-8")
        os.replace(tmp, path)
    except OSError:
        pass


def _discard(part: Path, meta: Path) -> None:
    for path in (part, meta):
        try:
            path.unlink(missing_ok=True)
        except OSError:
            pass


def partial_download_info() -> dict | None:
    """Return saved progress for an interrupted download, if any."""
    folder = install_dir()
    if not folder.is_dir():
        return None
    best: dict | None = None
    for part in folder.glob("tailscale_*.tgz.part"):
        try:
            size = part.stat().st_size
        except OSError:
            continue
        if size <= 0:
            continue
        meta = _read_meta(part.with_name(part.name + ".json"))
        try:
            total = int(meta.get("total") or 0)
        except (TypeError, ValueError):
            total = 0
        candidate = {"path": part, "bytes": size, "total": total}
        if best is None or size > int(best["bytes"]):
            best = candidate
    return best


def _sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(1 << 20), b""):
            digest.update(chunk)
    return digest.hexdigest()


def _safe_progress(
    callback: Callable[[int, int], None] | None, done: int, total: int
) -> None:
    if callback is None:
        return
    try:
        callback(done, total)
    except Exception:  # noqa: BLE001 - progress display must not kill a download
        pass


def _sleep_with_cancel(seconds: float, cancel) -> None:
    deadline = time.monotonic() + max(0.0, seconds)
    while time.monotonic() < deadline:
        if cancel is not None and cancel.is_set():
            raise KcolabError("Tailscale download cancelled.")
        time.sleep(min(0.5, max(0.0, deadline - time.monotonic())))
    if cancel is not None and cancel.is_set():
        raise KcolabError("Tailscale download cancelled.")


def _parse_content_range(value: str) -> tuple[int, int, int] | None:
    match = re.match(r"bytes\s+(\d+)-(\d+)/(\d+|\*)", value or "")
    if not match:
        return None
    total = int(match.group(3)) if match.group(3).isdigit() else 0
    return int(match.group(1)), int(match.group(2)), total


def _download_archive(
    url: str,
    part: Path,
    meta: Path,
    *,
    progress: Callable[[int, int], None] | None = None,
    log: Callable[[str], None] | None = None,
    cancel=None,
    attempts: int = DOWNLOAD_ATTEMPTS,
) -> Path:
    """Download *url* into *part*, resuming with HTTP Range across retries."""
    say = log or (lambda _message: None)
    meta_data = _read_meta(meta)
    if meta_data.get("url") and meta_data.get("url") != url:
        _discard(part, meta)
        meta_data = {}
    etag_saved = str(meta_data.get("etag") or "")
    try:
        total_expected = int(meta_data.get("total") or 0)
    except (TypeError, ValueError):
        total_expected = 0
    last_error: Exception | None = None
    completed = False

    for attempt in range(1, max(1, attempts) + 1):
        if cancel is not None and cancel.is_set():
            raise KcolabError("Tailscale download cancelled.")
        current = part.stat().st_size if part.is_file() else 0
        if total_expected and current > total_expected:
            _discard(part, meta)
            current = 0
            total_expected = 0
            etag_saved = ""
        headers = {"User-Agent": USER_AGENT, "Accept-Encoding": "identity"}
        if current > 0:
            headers["Range"] = f"bytes={current}-"
            if etag_saved:
                headers["If-Range"] = etag_saved
        request = urllib.request.Request(url, headers=headers)
        try:
            with urllib.request.urlopen(request, timeout=DOWNLOAD_READ_TIMEOUT) as response:
                status = int(getattr(response, "status", None) or response.getcode() or 200)
                response_headers = response.headers
                if status == 416:
                    if total_expected and current >= total_expected:
                        completed = True
                        break
                    _discard(part, meta)
                    current = 0
                    total_expected = 0
                    etag_saved = ""
                    raise EOFError("server rejected the resume range")
                if status == 206 and current > 0:
                    parsed = _parse_content_range(
                        str(response_headers.get("Content-Range") or "")
                    )
                    if parsed is None or parsed[0] != current:
                        _discard(part, meta)
                        current = 0
                        total_expected = 0
                        etag_saved = ""
                        raise EOFError("server returned an unexpected byte range")
                    total = parsed[2]
                    mode = "ab"
                elif status in (200, 206):
                    if current > 0:
                        current = 0
                    mode = "wb"
                    length = str(response_headers.get("Content-Length") or "")
                    total = int(length) if length.isdigit() else 0
                else:
                    raise EOFError(f"unexpected HTTP status {status}")
                etag = str(response_headers.get("ETag") or "").strip()
                if etag.startswith("W/"):
                    etag = etag[2:].strip()
                etag = etag.strip('"')
                if mode == "ab" and etag_saved and etag and etag != etag_saved:
                    _discard(part, meta)
                    total_expected = 0
                    etag_saved = ""
                    raise EOFError("remote file changed during resume")
                if etag:
                    etag_saved = etag
                if total:
                    total_expected = total
                _write_meta(
                    meta,
                    {"url": url, "etag": etag_saved, "total": total_expected},
                )
                done = current
                _safe_progress(progress, done, total_expected)
                with part.open(mode) as handle:
                    while True:
                        if cancel is not None and cancel.is_set():
                            raise KcolabError("Tailscale download cancelled.")
                        chunk = response.read(DOWNLOAD_CHUNK)
                        if not chunk:
                            break
                        handle.write(chunk)
                        done += len(chunk)
                        _safe_progress(progress, done, total_expected)
                    handle.flush()
                if total_expected and done < total_expected:
                    raise EOFError(
                        f"connection ended at {done} of {total_expected} bytes"
                    )
                if total_expected and done > total_expected:
                    _discard(part, meta)
                    total_expected = 0
                    etag_saved = ""
                    raise EOFError("download exceeded the expected size")
                if re.fullmatch(r"[0-9a-fA-F]{64}", etag_saved or ""):
                    actual = _sha256_file(part)
                    if actual.lower() != etag_saved.lower():
                        _discard(part, meta)
                        total_expected = 0
                        etag_saved = ""
                        raise EOFError("SHA-256 checksum mismatch")
                completed = True
                break
        except urllib.error.HTTPError as error:
            if (
                error.code == 416
                and current > 0
                and (not total_expected or current >= total_expected)
            ):
                completed = True
                break
            last_error = error
            if error.code not in {408, 425, 429, 500, 502, 503, 504}:
                raise KcolabError(
                    f"Could not download Tailscale from {url}: HTTP {error.code}"
                ) from error
        except KcolabError:
            raise
        except (
            OSError,
            EOFError,
            ValueError,
            http.client.HTTPException,
            urllib.error.URLError,
            zlib.error,
        ) as error:
            last_error = error
        if attempt < attempts:
            remaining = part.stat().st_size if part.is_file() else 0
            delay = min(15, 2 * attempt)
            say(
                f"Tailscale download interrupted ({last_error}); "
                f"resuming from {remaining / 1_000_000:.1f} MB in {delay}s…"
            )
            _sleep_with_cancel(delay, cancel)
    if not completed:
        size = part.stat().st_size if part.is_file() else 0
        raise KcolabError(
            f"Could not finish downloading Tailscale after {attempts} attempts: {last_error}",
            f"{size / 1_000_000:.1f} MB is saved in {part}; "
            "click Sign in to Tailscale again to resume.",
        )
    return part


def _extract_binaries(archive: Path, folder: Path, asset: str) -> tuple[Path, Path]:
    wanted = {"tailscale", "tailscaled"}
    staging = Path(tempfile.mkdtemp(prefix=".staging-", dir=str(folder)))
    found: dict[str, Path] = {}
    try:
        # Read the complete gzip stream so a truncated trailer/CRC cannot hide
        # behind tarfile's header seeking.
        with gzip.open(archive, "rb") as stream:
            while stream.read(1 << 20):
                pass
        with tarfile.open(archive, "r:gz") as bundle:
            for member in bundle.getmembers():
                base = Path(member.name).name
                if not member.isfile() or base not in wanted or base in found:
                    continue
                source = bundle.extractfile(member)
                if source is None:
                    continue
                destination = staging / base
                with source, destination.open("wb") as out:
                    shutil.copyfileobj(source, out)
                destination.chmod(0o755)
                found[base] = destination
        if len(found) != 2:
            raise _ArchiveError(f"{asset} did not contain tailscale and tailscaled.")
        for name in ("tailscale", "tailscaled"):
            try:
                proc = subprocess.run(
                    [str(found[name]), "--version"],
                    capture_output=True,
                    text=True,
                    timeout=20,
                )
            except (OSError, subprocess.SubprocessError) as error:
                raise _ArchiveError(
                    f"Downloaded {name} from {asset} would not run: {error}"
                ) from error
            if proc.returncode != 0 or not (proc.stdout or proc.stderr).strip():
                raise _ArchiveError(f"Downloaded {name} from {asset} would not run.")
        for name in ("tailscale", "tailscaled"):
            os.replace(found[name], folder / name)
        return folder / "tailscale", folder / "tailscaled"
    except _ArchiveError:
        raise
    except (
        tarfile.TarError,
        gzip.BadGzipFile,
        EOFError,
        zlib.error,
        OSError,
    ) as error:
        raise _ArchiveError(f"Could not unpack {asset}: {error}") from error
    finally:
        shutil.rmtree(staging, ignore_errors=True)


def install(
    progress: Callable[[int, int], None] | None = None,
    log: Callable[[str], None] | None = None,
    cancel=None,
) -> tuple[Path, Path]:
    """Download and unpack the official static ``tailscale`` + ``tailscaled``."""
    say = log or (lambda _message: None)
    paths.ensure_dirs()
    folder = install_dir()
    folder.mkdir(parents=True, exist_ok=True)
    existing = find_binaries()
    if existing and version(existing[0]) != "unknown":
        return existing
    arch = _arch_key()
    last_index_error: Exception | None = None
    index: dict = {}
    for attempt in range(3):
        try:
            with urllib.request.urlopen(INDEX_URL, timeout=45) as response:
                index = json.loads(response.read().decode("utf-8"))
            break
        except Exception as error:  # noqa: BLE001
            last_index_error = error
            if attempt < 2:
                _sleep_with_cancel(2 + attempt, cancel)
    if not index:
        raise KcolabError(
            f"Could not reach Tailscale's download index: {last_index_error}"
        ) from last_index_error
    tarballs = index.get("Tarballs") or index.get("tarballs") or {}
    asset_raw = tarballs.get(arch) if isinstance(tarballs, dict) else None
    if not asset_raw:
        raise KcolabError(
            f"Tailscale's index has no static build for {arch}.",
            "Install tailscale + tailscaled on PATH, or use the Cloudflare tunnel.",
        )
    asset = Path(str(asset_raw)).name
    url = f"{STABLE_URL}/{asset}"
    part = folder / f"{asset}.part"
    meta = folder / f"{asset}.part.json"

    for validation_try in range(2):
        archive = _download_archive(
            url,
            part,
            meta,
            progress=progress,
            log=log,
            cancel=cancel,
        )
        try:
            found = _extract_binaries(archive, folder, asset)
        except _ArchiveError as error:
            _discard(part, meta)
            if validation_try == 0:
                say(
                    f"Tailscale archive was incomplete or corrupt ({error}); "
                    "downloading a fresh copy…"
                )
                continue
            raise KcolabError(f"Could not unpack {asset}: {error}") from error
        _discard(part, meta)
        return found
    raise KcolabError(f"Could not install Tailscale from {url}.")


def _run_cli(
    *args: str, timeout: float = 20.0, cli: Path | None = None
) -> tuple[int, str, str]:
    chosen = cli
    if chosen is None:
        found = find_binaries()
        chosen = found[0] if found else None
    if chosen is None:
        return 127, "", "tailscale is not installed"
    command = [str(chosen), f"--socket={socket_path()}", *map(str, args)]
    try:
        proc = subprocess.run(
            command, capture_output=True, text=True, timeout=timeout
        )
        return proc.returncode, proc.stdout or "", proc.stderr or ""
    except subprocess.TimeoutExpired:
        return 124, "", f"tailscale {' '.join(args)} timed out"
    except OSError as error:
        return 127, "", str(error)


def status_json(timeout: float = 5.0) -> dict | None:
    if not socket_path().exists():
        return None
    code, out, _err = _run_cli("status", "--json", timeout=timeout)
    if code != 0:
        return None
    try:
        data = json.loads(out or "{}")
    except ValueError:
        return None
    return data if isinstance(data, dict) else None


def peer_info(host: str, timeout: float = 5.0) -> dict | None:
    """Find one peer in ``tailscale status --json`` by IP or hostname."""
    target = str(host or "").strip()
    if not target:
        return None
    status = status_json(timeout=timeout)
    if not status:
        return None
    peers = status.get("Peer")
    if not isinstance(peers, dict):
        return None
    for peer in peers.values():
        if not isinstance(peer, dict):
            continue
        raw_ips = peer.get("TailscaleIPs")
        ips = [str(item) for item in raw_ips] if isinstance(raw_ips, list) else []
        names = {
            str(peer.get("HostName") or ""),
            str(peer.get("DNSName") or "").rstrip("."),
            str(peer.get("ID") or ""),
        }
        if target in ips or target in names:
            return peer
    return None


def peer_online(host: str, timeout: float = 5.0) -> bool:
    peer = peer_info(host, timeout=timeout)
    return bool(peer and peer.get("Online"))


def peer_detail(host: str, timeout: float = 5.0) -> str:
    """Empty when the peer is online, otherwise a short human-readable reason."""
    peer = peer_info(host, timeout=timeout)
    if peer is None:
        return "it is not in this PC's tailnet status yet"
    if peer.get("Online"):
        return ""
    seen = str(peer.get("LastSeen") or "").strip()
    if seen and seen != "0001-01-01T00:00:00Z":
        try:
            stamp = datetime.fromisoformat(seen.replace("Z", "+00:00"))
            minutes = max(
                0, int((datetime.now(timezone.utc) - stamp).total_seconds() // 60)
            )
            if minutes >= 1:
                return f"the box node is offline (last seen {minutes} min ago)"
        except ValueError:
            pass
    return "the box node is offline"


def _fields(status: dict | None) -> tuple[str, str, str, str]:
    """(backend_state, ipv4, auth_url, hostname) from ``status --json``."""
    if not isinstance(status, dict):
        return "", "", "", ""
    backend = str(status.get("BackendState") or "")
    self_info = status.get("Self") if isinstance(status.get("Self"), dict) else {}
    raw_ips = self_info.get("TailscaleIPs") if isinstance(self_info, dict) else []
    ips = [str(item) for item in raw_ips] if isinstance(raw_ips, list) else []
    ipv4 = next((item for item in ips if ":" not in item), "")
    auth_url = str(status.get("AuthURL") or "").strip()
    hostname = str(self_info.get("DNSName") or self_info.get("HostName") or "").rstrip(".")
    return backend, ipv4, auth_url, hostname


def find_login_url(text: str = "", auth_url: str = "") -> str:
    """Extract the browser sign-in URL from CLI output or status JSON."""
    candidate = str(auth_url or "").strip()
    if candidate.startswith("https://login.tailscale.com/"):
        return candidate.rstrip(".,;)]}\"'")
    match = LOGIN_URL_RE.search(text or "")
    if not match:
        return ""
    return match.group(0).rstrip(".,;)]}\"'")


def signed_in(status: dict | None = None) -> bool:
    data = status if status is not None else status_json(timeout=3.0)
    backend, ipv4, _auth, _host = _fields(data)
    return backend == "Running" and bool(ipv4)


def status_info(timeout: float = 2.0) -> dict:
    """Cheap, non-blocking-ish snapshot for the Settings card."""
    bins = find_binaries()
    key_saved = has_auth_key()
    if bins is None:
        partial = partial_download_info()
        if partial:
            size = int(partial["bytes"])
            total = int(partial.get("total") or 0)
            if total:
                summary = (
                    f"Tailscale: download paused at {size / 1_000_000:.1f} / "
                    f"{total / 1_000_000:.1f} MB - click Resume Tailscale download"
                )
            else:
                summary = (
                    f"Tailscale: partial download ({size / 1_000_000:.1f} MB) - "
                    "click Resume Tailscale download"
                )
            return {
                "installed": False,
                "daemon": False,
                "signed_in": False,
                "backend_state": "",
                "ip": "",
                "hostname": "",
                "auth_url": "",
                "has_auth_key": key_saved,
                "partial_bytes": size,
                "partial_total": total,
                "summary": summary,
            }
        return {
            "installed": False,
            "daemon": False,
            "signed_in": False,
            "backend_state": "",
            "ip": "",
            "hostname": "",
            "auth_url": "",
            "has_auth_key": key_saved,
            "partial_bytes": 0,
            "partial_total": 0,
            "summary": "Tailscale: not installed yet (downloads on first use)",
        }
    status = status_json(timeout=timeout)
    backend, ipv4, auth_url, hostname = _fields(status)
    if status is None:
        summary = "Tailscale: installed - click Sign in to Tailscale to connect this PC"
    elif backend == "Running" and ipv4:
        summary = f"Tailscale: signed in · {hostname or 'this PC'} · {ipv4}"
    elif backend == "NeedsLogin":
        if auth_url:
            summary = "Tailscale: waiting for sign-in - finish in the browser tab"
        else:
            summary = "Tailscale: sign-in needed - click Sign in to Tailscale"
    elif backend == "Stopped":
        summary = "Tailscale: stopped - click Sign in to Tailscale to connect"
    else:
        summary = f"Tailscale: {backend or 'not connected'}"
    return {
        "installed": True,
        "daemon": status is not None,
        "signed_in": backend == "Running" and bool(ipv4),
        "backend_state": backend,
        "ip": ipv4,
        "hostname": hostname,
        "auth_url": auth_url,
        "has_auth_key": key_saved,
        "partial_bytes": 0,
        "partial_total": 0,
        "summary": summary,
    }


def _notify_login(
    url: str,
    on_log: Callable[[str], None],
    on_login_url: Callable[[str], None] | None,
) -> None:
    on_log(
        "Tailscale sign-in needed - opening a new browser tab. Approve this PC "
        "in that tab (the admin Machines page alone does not authorize it); "
        "CelStudio keeps checking and continues automatically."
    )
    try:
        if on_login_url is not None:
            opened = on_login_url(url)
        else:
            opened = open_url(url)
        if opened is False:
            on_log(f"If the browser did not open, visit this Tailscale sign-in URL: {url}")
    except Exception as error:  # noqa: BLE001 - keep the URL in the log as fallback
        on_log(f"Could not open the browser automatically ({error}). Open this URL: {url}")


def _tailscale_hostname() -> str:
    raw = socket.gethostname() or "pc"
    cleaned = re.sub(r"[^a-z0-9-]+", "-", raw.lower()).strip("-")
    return f"kcolab-{cleaned or 'pc'}"[:63]


def _progress_logger(on_log: Callable[[str], None]) -> Callable[[int, int], None]:
    state = {"pct": -1, "at": 0.0}

    def report(done: int, total: int) -> None:
        now = time.monotonic()
        if total > 0:
            pct = int(done * 100 / total)
            if pct >= state["pct"] + 10 or done >= total or now - state["at"] >= 20:
                if pct != state["pct"] or done >= total:
                    on_log(
                        f"Tailscale download: {done / 1_000_000:.1f} / "
                        f"{total / 1_000_000:.1f} MB ({pct}%)"
                    )
                    state["pct"] = pct
                    state["at"] = now
        elif now - state["at"] >= 20:
            on_log(f"Tailscale download: {done / 1_000_000:.1f} MB")
            state["at"] = now

    return report


def _ensure_daemon(
    on_log: Callable[[str], None],
    *,
    timeout: float = 20.0,
    cancel=None,
) -> tuple[Path, Path]:
    bins = find_binaries()
    if bins is None:
        partial = partial_download_info()
        if partial:
            on_log(
                f"Resuming Tailscale download from {int(partial['bytes']) / 1_000_000:.1f} MB…"
            )
        else:
            on_log(
                "Downloading Tailscale static binaries "
                "(one-time, about 42 MB, resumable)…"
            )
        bins = install(
            progress=_progress_logger(on_log),
            log=on_log,
            cancel=cancel,
        )
    tailscale_bin, tailscaled_bin = bins
    folder = install_dir()
    folder.mkdir(parents=True, exist_ok=True)
    if status_json(timeout=2.0) is not None:
        return bins
    sock = socket_path()
    if sock.exists():
        # A stale socket from a dead daemon would make tailscaled fail to bind.
        try:
            sock.unlink()
        except OSError:
            pass
    log = daemon_log_path()
    try:
        handle = log.open("ab", buffering=0)
    except OSError as error:
        raise KcolabError(f"Could not open Tailscale's log at {log}: {error}") from error
    command = [
        str(tailscaled_bin),
        "--tun=userspace-networking",
        f"--state={state_path()}",
        f"--socket={socket_path()}",
    ]
    try:
        proc = subprocess.Popen(
            command,
            stdin=subprocess.DEVNULL,
            stdout=handle,
            stderr=subprocess.STDOUT,
            start_new_session=True,
        )
    except OSError as error:
        handle.close()
        raise KcolabError(f"Could not start Tailscale daemon: {error}") from error
    try:
        pid_path().write_text(str(proc.pid), encoding="utf-8")
    except OSError:
        pass
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        if status_json(timeout=2.0) is not None:
            handle.close()
            return bins
        if proc.poll() is not None:
            break
        time.sleep(0.4)
    handle.close()
    detail = ""
    try:
        detail = " | ".join(log.read_text(errors="replace").splitlines()[-4:])
    except OSError:
        pass
    raise KcolabError(
        "Tailscale's userspace daemon did not start.",
        detail[:240] or "Try the Cloudflare tunnel, then retry Tailscale.",
    )


def ensure_ready(
    *,
    on_log: Callable[[str], None] | None = None,
    on_login_url: Callable[[str], None] | None = None,
    timeout: float = 600.0,
    cancel=None,
) -> str:
    """Start userspace Tailscale, sign in via browser if needed, return PC IP."""
    log = on_log or (lambda _line: None)
    tailscale_bin, _tailscaled_bin = _ensure_daemon(log, cancel=cancel)
    status = status_json(timeout=4.0)
    if signed_in(status):
        backend, ipv4, _auth, _host = _fields(status)
        if backend == "Running" and ipv4:
            return ipv4

    if status is None:
        raise KcolabError(
            "Tailscale's daemon is running but did not answer.",
            "Try Sign in to Tailscale again from Settings.",
        )

    login_log = login_log_path()
    try:
        handle = login_log.open("w", encoding="utf-8")
    except OSError as error:
        raise KcolabError(f"Could not write {login_log}: {error}") from error
    command = [
        str(tailscale_bin),
        f"--socket={socket_path()}",
        "up",
        f"--hostname={_tailscale_hostname()}",
        "--accept-dns=false",
    ]
    try:
        up_proc = subprocess.Popen(
            command,
            stdin=subprocess.DEVNULL,
            stdout=handle,
            stderr=subprocess.STDOUT,
            text=True,
            start_new_session=True,
        )
    except OSError as error:
        handle.close()
        raise KcolabError(f"Could not start Tailscale sign-in: {error}") from error

    opened_url = ""
    deadline = time.monotonic() + max(30.0, float(timeout))
    last_wait_log = time.monotonic()
    up_exit_logged = False
    try:
        while time.monotonic() < deadline:
            if cancel is not None and cancel.is_set():
                raise KcolabError("Tailscale sign-in cancelled.")
            status = status_json(timeout=3.0)
            backend, ipv4, auth_url, _host = _fields(status)
            if backend == "Running" and ipv4:
                return ipv4
            try:
                text = login_log.read_text(errors="replace")
            except OSError:
                text = ""
            url = find_login_url(text, auth_url)
            if url and url != opened_url:
                opened_url = url
                _notify_login(url, log, on_login_url)
            if up_proc.poll() is not None and not up_exit_logged:
                up_exit_logged = True
                code = up_proc.returncode
                # A benign exit can race the backend becoming Running, or the
                # CLI may print the auth URL and exit while the daemon waits.
                status = status_json(timeout=3.0)
                backend, ipv4, auth_url, _host = _fields(status)
                if backend == "Running" and ipv4:
                    return ipv4
                if not url and not auth_url:
                    detail = ""
                    try:
                        detail = " | ".join(text.splitlines()[-3:])
                    except Exception:  # noqa: BLE001
                        detail = ""
                    raise KcolabError(
                        f"Tailscale sign-in exited with code {code}.",
                        detail[:240] or "Try Sign in to Tailscale again from Settings.",
                    )
                log(
                    "Tailscale is waiting for browser approval - "
                    "CelStudio keeps checking automatically."
                )
            if opened_url and time.monotonic() - last_wait_log >= 30:
                last_wait_log = time.monotonic()
                log("Still waiting for Tailscale sign-in in the browser tab…")
            time.sleep(1.2)
        status = status_json(timeout=3.0)
        backend, ipv4, _auth, _host = _fields(status)
        if backend == "Running" and ipv4:
            return ipv4
        raise KcolabError(
            "Tailscale sign-in timed out.",
            "Finish the sign-in in the browser tab; CelStudio checks Tailscale in "
            "the background and will show this PC as signed in automatically.",
        )
    finally:
        handle.close()
        if up_proc.poll() is None:
            try:
                up_proc.terminate()
                up_proc.wait(timeout=4)
            except Exception:  # noqa: BLE001
                try:
                    up_proc.kill()
                except Exception:  # noqa: BLE001
                    pass


def proxy_command() -> str:
    """SSH ProxyCommand that routes ``%h %p`` through the tailnet."""
    bins = find_binaries()
    cli = str(bins[0]) if bins else "tailscale"
    return (
        f"{shlex.quote(cli)} --socket={shlex.quote(str(socket_path()))} "
        "nc %h %p"
    )


def open_url(url: str) -> bool:
    """Best-effort browser open, preferring the signed-in Edge CDP tab."""
    opened = False
    try:
        from . import browser_lane

        opened = bool(browser_lane.open_new_tab(url))
    except Exception:  # noqa: BLE001 - fall back to the desktop browser
        opened = False
    if opened:
        return True
    try:
        import webbrowser

        return bool(webbrowser.open_new_tab(url))
    except Exception:
        return False
