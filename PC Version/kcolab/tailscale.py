"""Rootless (userspace) Tailscale helpers for the PC side.

Tailscale runs without root or ``/dev/net/tun`` when ``tailscaled`` is started
with ``--tun=userspace-networking``. The SSH config then reaches the Kaggle box
through ``tailscale nc``, which pipes stdin/stdout over the tailnet directly.

Binaries come from Tailscale's official static tarballs under
``~/.local/share/kcolab/tailscale`` the first time Tailscale is used.
"""

from __future__ import annotations

import json
import os
import platform
import re
import shlex
import shutil
import socket
import stat
import subprocess
import tarfile
import tempfile
import time
import urllib.request
from pathlib import Path
from typing import Callable

from . import paths
from .errors import KcolabError

INDEX_URL = "https://pkgs.tailscale.com/stable/?mode=json"
STABLE_URL = "https://pkgs.tailscale.com/stable"
LOGIN_URL_RE = re.compile(r"https://login\.tailscale\.com/a/[A-Za-z0-9_-]+")
_ARCHES = {
    "x86_64": "amd64",
    "amd64": "amd64",
    "aarch64": "arm64",
    "arm64": "arm64",
    "armv7l": "arm",
    "armv6l": "arm",
}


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


def find_binaries() -> tuple[Path, Path] | None:
    """Return (tailscale, tailscaled), preferring the managed pair."""
    managed = (managed_tailscale(), managed_tailscaled())
    if all(path.exists() for path in managed):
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


def install(progress: Callable[[int, int], None] | None = None) -> tuple[Path, Path]:
    """Download and unpack the official static ``tailscale`` + ``tailscaled``."""
    paths.ensure_dirs()
    folder = install_dir()
    folder.mkdir(parents=True, exist_ok=True)
    arch = _arch_key()
    try:
        with urllib.request.urlopen(INDEX_URL, timeout=45) as response:
            index = json.loads(response.read().decode("utf-8"))
    except Exception as error:  # noqa: BLE001
        raise KcolabError(f"Could not reach Tailscale's download index: {error}") from error
    tarballs = index.get("Tarballs") or index.get("tarballs") or {}
    asset = tarballs.get(arch) if isinstance(tarballs, dict) else None
    if not asset:
        raise KcolabError(
            f"Tailscale's index has no static build for {arch}.",
            "Install tailscale + tailscaled on PATH, or use the Cloudflare tunnel.",
        )
    url = f"{STABLE_URL}/{asset}"
    wanted = {"tailscale", "tailscaled"}

    with tempfile.TemporaryDirectory() as tmp:
        archive = Path(tmp) / asset
        try:
            with urllib.request.urlopen(url, timeout=180) as response:
                total = int(response.headers.get("Content-Length") or 0)
                done = 0
                with archive.open("wb") as handle:
                    while chunk := response.read(262144):
                        handle.write(chunk)
                        done += len(chunk)
                        if progress:
                            progress(done, total)
        except Exception as error:  # noqa: BLE001
            raise KcolabError(f"Could not download Tailscale from {url}: {error}") from error

        found: dict[str, Path] = {}
        try:
            with tarfile.open(archive, "r:gz") as bundle:
                for member in bundle.getmembers():
                    base = Path(member.name).name
                    if not member.isfile() or base not in wanted or base in found:
                        continue
                    stream = bundle.extractfile(member)
                    if stream is None:
                        continue
                    destination = folder / base
                    with stream, destination.open("wb") as out:
                        shutil.copyfileobj(stream, out)
                    destination.chmod(0o755)
                    found[base] = destination
        except (tarfile.TarError, OSError) as error:
            raise KcolabError(f"Could not unpack {asset}: {error}") from error

    if len(found) != 2:
        for path in found.values():
            path.unlink(missing_ok=True)
        raise KcolabError(f"{asset} did not contain tailscale and tailscaled.")
    if version(found["tailscale"]) == "unknown":
        for path in found.values():
            path.unlink(missing_ok=True)
        raise KcolabError(f"Downloaded Tailscale from {url} but it would not run.")
    return found["tailscale"], found["tailscaled"]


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


def signed_in(status: dict | None = None) -> bool:
    data = status if status is not None else status_json(timeout=3.0)
    backend, ipv4, _auth, _host = _fields(data)
    return backend == "Running" and bool(ipv4)


def status_info() -> dict:
    """Cheap, non-blocking-ish snapshot for the Settings card."""
    bins = find_binaries()
    if bins is None:
        return {
            "installed": False,
            "daemon": False,
            "signed_in": False,
            "backend_state": "",
            "ip": "",
            "hostname": "",
            "auth_url": "",
            "summary": "Tailscale: not installed yet (downloads on first use)",
        }
    status = status_json(timeout=2.0)
    backend, ipv4, auth_url, hostname = _fields(status)
    if status is None:
        summary = "Tailscale: installed - sign in to start the private tunnel"
    elif backend == "Running" and ipv4:
        summary = f"Tailscale: signed in · {hostname or 'this PC'} · {ipv4}"
    elif backend == "NeedsLogin":
        summary = "Tailscale: sign-in needed"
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
        "summary": summary,
    }


def _notify_login(
    url: str,
    on_log: Callable[[str], None],
    on_login_url: Callable[[str], None] | None,
) -> None:
    on_log(
        "Tailscale sign-in needed - opening a browser tab. "
        "Approve Tailscale there and CelStudio will continue automatically."
    )
    try:
        if on_login_url is not None:
            opened = on_login_url(url)
        else:
            from . import browser_lane

            opened = browser_lane.open_new_tab(url)
        if opened is False:
            on_log(f"If the browser did not open, visit this Tailscale sign-in URL: {url}")
    except Exception as error:  # noqa: BLE001 - keep the URL in the log as fallback
        on_log(f"Could not open the browser automatically ({error}). Open this URL: {url}")


def _tailscale_hostname() -> str:
    raw = socket.gethostname() or "pc"
    cleaned = re.sub(r"[^a-z0-9-]+", "-", raw.lower()).strip("-")
    return f"kcolab-{cleaned or 'pc'}"[:63]


def _ensure_daemon(
    on_log: Callable[[str], None],
    *,
    timeout: float = 20.0,
) -> tuple[Path, Path]:
    bins = find_binaries()
    if bins is None:
        on_log("Downloading Tailscale static binaries (one-time, about 30 MB)…")
        bins = install()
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
    timeout: float = 180.0,
    cancel=None,
) -> str:
    """Start userspace Tailscale, sign in via browser if needed, return PC IP."""
    log = on_log or (lambda _line: None)
    tailscale_bin, _tailscaled_bin = _ensure_daemon(log)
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
    deadline = time.monotonic() + timeout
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
            found = LOGIN_URL_RE.search(text)
            url = (found.group(0) if found else "") or auth_url
            if url and url != opened_url:
                opened_url = url
                _notify_login(url, log, on_login_url)
            if up_proc.poll() is not None:
                code = up_proc.returncode
                # A benign exit can race the backend becoming Running.
                status = status_json(timeout=3.0)
                backend, ipv4, _auth, _host = _fields(status)
                if backend == "Running" and ipv4:
                    return ipv4
                if not url:
                    detail = ""
                    try:
                        detail = " | ".join(
                            text.splitlines()[-3:]
                        )
                    except Exception:  # noqa: BLE001
                        detail = ""
                    raise KcolabError(
                        f"Tailscale sign-in exited with code {code}.",
                        detail[:240] or "Try Sign in to Tailscale again from Settings.",
                    )
            time.sleep(1.2)
        raise KcolabError(
            "Tailscale sign-in timed out.",
            "Finish the browser sign-in, then press Sign in to Tailscale again.",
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
