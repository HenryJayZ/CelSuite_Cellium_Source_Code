"""SSH keys, the managed ~/.ssh/config block, and reachability checks."""

from __future__ import annotations

import os
import shlex
import subprocess
from pathlib import Path

from . import cloudflared, paths
from .errors import KcolabError

BEGIN = "# >>> kcolab managed block - do not edit between these lines"
END = "# <<< kcolab managed block"


def key_path(preferred: str = "") -> Path:
    if preferred:
        return Path(preferred).expanduser()
    return paths.HOME / ".ssh" / "id_ed25519"


def ensure_key(preferred: str = "") -> Path:
    path = key_path(preferred)
    if path.exists():
        return path
    path.parent.mkdir(mode=0o700, parents=True, exist_ok=True)
    try:
        subprocess.run(
            ["ssh-keygen", "-t", "ed25519", "-N", "", "-C", "kcolab", "-f", str(path)],
            check=True,
            capture_output=True,
            text=True,
        )
    except (OSError, subprocess.SubprocessError) as error:
        raise KcolabError(f"Could not create an SSH key at {path}: {error}") from error
    return path


def public_key_text(preferred: str = "") -> str:
    path = ensure_key(preferred)
    pub = path.with_name(path.name + ".pub")
    if pub.exists():
        return pub.read_text().strip()
    try:
        proc = subprocess.run(
            ["ssh-keygen", "-y", "-f", str(path)], capture_output=True, text=True, check=True
        )
    except (OSError, subprocess.SubprocessError) as error:
        raise KcolabError(f"Could not read the SSH public key: {error}") from error
    return proc.stdout.strip()


def _is_begin(line: str) -> bool:
    # Older builds wrote the notice with an em dash (and sometimes no END).
    return line.strip().startswith("# >>> kcolab managed block")


def _is_end(line: str) -> bool:
    return line.strip().startswith("# <<< kcolab managed block")


def _strip_block(text: str) -> str:
    """Remove every managed block, including legacy unterminated variants.

    The previous release's marker used an em dash, so exact-string matching
    left the old Host block in place and a new one was appended after it.
    OpenSSH uses the first matching Host, which kept pointing at a dead
    tunnel.  This parser accepts any marker variant and also recognises a
    legacy block that ended at EOF (or before a top-level user entry).
    """
    kept: list[str] = []
    inside = False
    seen_host = False
    for line in text.splitlines():
        stripped = line.strip()
        if _is_begin(line):
            inside = True
            seen_host = False
            continue
        if inside:
            if _is_end(line):
                inside = False
                continue
            if not stripped:
                inside = False
                kept.append(line)
                continue
            if not line[:1].isspace():
                if stripped.lower().startswith("host ") and not seen_host:
                    seen_host = True
                    continue
                # A top-level user entry after a legacy block with no END.
                inside = False
                kept.append(line)
                continue
            # Indented option inside the managed Host block.
            continue
        kept.append(line)
    return "\n".join(kept).rstrip() + ("\n" if kept else "")


def _write_managed(alias: str, host: str, extra: list[str]) -> None:
    config = paths.HOME / ".ssh" / "config"
    config.parent.mkdir(mode=0o700, parents=True, exist_ok=True)
    existing = config.read_text() if config.exists() else ""
    lines = [
        f"Host {alias}",
        f"    HostName {host}",
        *extra,
        "    User root",
        "    ServerAliveInterval 30",
        "    ServerAliveCountMax 240",
        "    TCPKeepAlive yes",
        "    StrictHostKeyChecking no",
        "    UserKnownHostsFile /dev/null",
        "    LogLevel ERROR",
    ]
    block = f"{BEGIN}\n" + "\n".join(lines) + f"\n{END}\n"
    config.write_text(_strip_block(existing) + block)
    os.chmod(config, 0o600)


def write_proxy(alias: str, host: str, proxy_command: str) -> None:
    """Managed SSH alias whose connection uses an explicit ProxyCommand."""
    _write_managed(alias, host, [f"    ProxyCommand {proxy_command}"])


def write_block(alias: str, host: str, cloudflared_path: Path | None = None) -> None:
    proxy = cloudflared.proxy_command(cloudflared_path)
    write_proxy(alias, host, proxy)


def write_tailscale(alias: str, host: str) -> None:
    """Managed SSH alias routed through rootless userspace Tailscale."""
    from . import tailscale

    write_proxy(alias, host, tailscale.proxy_command())


def write_direct(alias: str, host: str, port: int) -> None:
    """A plain TCP tunnel (e.g. bore.pub) needs no local proxy binary."""
    _write_managed(alias, host, [f"    Port {int(port)}"])


def clear_block() -> None:
    config = paths.HOME / ".ssh" / "config"
    if not config.exists():
        return
    text = _strip_block(config.read_text())
    if text.strip():
        config.write_text(text)
    else:
        config.unlink(missing_ok=True)


def reachable(alias: str, timeout: int = 8) -> bool:
    if not alias:
        return False
    try:
        proc = subprocess.run(
            [
                "ssh",
                "-T",
                "-o",
                "BatchMode=yes",
                "-o",
                f"ConnectTimeout={timeout}",
                alias,
                "true",
            ],
            capture_output=True,
            timeout=timeout + 15,
        )
    except (OSError, subprocess.SubprocessError):
        return False
    return proc.returncode == 0


def ssh_command(alias: str) -> str:
    return f"ssh {shlex.quote(alias)}"
