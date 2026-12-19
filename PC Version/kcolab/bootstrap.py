"""Generate the Python script Kaggle runs as the box's top cell.

The notebook is a *script* kernel: it only needs to boot SSH + a tunnel and
block. The mechanics mirror MIT-licensed kdev, with KColab markers and tmux
helpers added so OpenCode survives disconnects.

Kaggle has no API for notebook Secrets, so this script deliberately contains
no secrets: only an SSH public key and timing. Credentials are injected later
over the encrypted SSH connection.
"""

from __future__ import annotations

import ast
import json

from . import checkpoint as _checkpoint

PLACEHOLDER = "# KColab workspace notebook - the session source is generated each launch.\n"

#: Bump when the generated cell changes; the CPU lane then refreshes it.
BOOTSTRAP_VERSION = 5

REMOTE = r'''# KColab bootstrap - generated, do not edit.
import json, os, pathlib, platform, re, shlex, shutil, signal, sqlite3, subprocess, sys, threading, time

CFG = json.loads(r"""__CONFIG_JSON__""")
READY = "KCOLAB_READY"
STAGE = "KCOLAB_STAGE"
ALIVE = "KCOLAB_ALIVE"
DONE = "KCOLAB_DONE"
SESSION = "KCOLAB_SESSION"
TAILSCALE_AUTH = "KCOLAB_TAILSCALE_AUTH"


def stage(name):
    print(f"{STAGE} {name}", flush=True)


def sh(cmd, check=True, timeout=None):
    print(f"$ {cmd}", flush=True)
    return subprocess.run(cmd, shell=True, check=check, timeout=timeout)


def session_id():
    name = os.environ.get("KAGGLE_CONTAINER_NAME", "")
    parts = name.rsplit("-", 2)
    return parts[1] if len(parts) == 3 and parts[1].isdigit() else ""


def sshd_port():
    """Kaggle's image ships sshd on 127.0.0.1:2222, not :22."""
    out = subprocess.run(
        "sshd -T 2>/dev/null | awk '/^port /{print $2; exit}'",
        shell=True, capture_output=True, text=True,
    )
    return out.stdout.strip() or "22"


def write_opencode_config():
    """Seed OpenCode with *every* provider and key the user has.

    The config carries all providers (and any inline API keys); ``auth.json``
    carries the OAuth/API credentials for the official integrations. Both are
    needed for ``/model`` in the TUI to list everything.
    """
    raw = str(CFG.get("opencode_config") or "")
    if raw:
        target = pathlib.Path("/root/.config/opencode/opencode.json")
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(raw)
        target.chmod(0o600)

    auth = str(CFG.get("opencode_auth") or "")
    if auth:
        seeded = pathlib.Path("/root/.local/share/opencode/auth.json")
        seeded.parent.mkdir(parents=True, exist_ok=True)
        seeded.write_text(auth)
        seeded.chmod(0o600)
        print("kcolab: provider credentials seeded (auth.json)", flush=True)

    cli = str(CFG.get("opencode_cli") or "")
    if cli:
        settings = pathlib.Path("/root/.config/opencode/cli.json")
        settings.parent.mkdir(parents=True, exist_ok=True)
        settings.write_text(cli)
        settings.chmod(0o600)


def last_session_id():
    """Most recently touched OpenCode session in the box's database."""
    try:
        db = pathlib.Path("/root/.local/share/opencode/opencode.db")
        if not db.exists():
            return ""
        con = sqlite3.connect("file:%s?mode=ro" % db, uri=True, timeout=8)
        con.execute("PRAGMA query_only=1")
        row = con.execute(
            "select id from session_v2 order by time_updated desc limit 1"
        ).fetchone()
        return row[0] if row else ""
    except Exception:
        return ""


def _db_session_count(path):
    try:
        if not pathlib.Path(path).exists():
            return 0
        con = sqlite3.connect(str(path), timeout=8)
        try:
            con.execute("PRAGMA query_only=1")
            for table in ("session_v2", "session"):
                try:
                    return int(con.execute("select count(*) from %s" % table).fetchone()[0])
                except sqlite3.Error:
                    continue
            return 0
        finally:
            con.close()
    except (sqlite3.Error, OSError):
        return 0


def seed_opencode_mirror():
    """Restore persisted chats into /root before OpenCode is autostarted."""
    share_src = pathlib.Path("/kaggle/working/.kcolab/opencode-data/share")
    state_src = pathlib.Path("/kaggle/working/.kcolab/opencode-data/state")
    share_dst = pathlib.Path("/root/.local/share/opencode")
    state_dst = pathlib.Path("/root/.local/state/opencode")
    if not share_src.exists() and not state_src.exists():
        return False
    share_dst.mkdir(parents=True, exist_ok=True)
    state_dst.mkdir(parents=True, exist_ok=True)
    seeded = False
    src_db = share_src / "opencode.db"
    dst_db = share_dst / "opencode.db"
    if src_db.exists() and _db_session_count(src_db) > 0 and _db_session_count(dst_db) == 0:
        tmp = share_dst / ".opencode.db.seed"
        try:
            src = sqlite3.connect(str(src_db), timeout=10)
            try:
                dst = sqlite3.connect(str(tmp), timeout=10)
                try:
                    src.backup(dst)
                    dst.execute("PRAGMA journal_mode=WAL")
                finally:
                    dst.close()
            finally:
                src.close()
            for suffix in ("-wal", "-shm"):
                try:
                    pathlib.Path(str(dst_db) + suffix).unlink()
                except FileNotFoundError:
                    pass
            os.replace(tmp, dst_db)
            seeded = True
        except (sqlite3.Error, OSError) as error:
            print("kcolab: mirror DB seed failed: %s" % error, flush=True)
            try:
                tmp.unlink()
            except OSError:
                pass
    if share_src.exists():
        subprocess.run(
            ["rsync", "-a", "--exclude=auth.json", "--exclude=opencode.db",
             "--exclude=opencode.db-wal", "--exclude=opencode.db-shm",
             share_src.as_posix() + "/", share_dst.as_posix() + "/"],
            check=False,
        )
    if state_src.exists():
        subprocess.run(
            ["rsync", "-a", state_src.as_posix() + "/", state_dst.as_posix() + "/"],
            check=False,
        )
    return seeded


def autostart_opencode():
    """Start `oc` in tmux as soon as the restore lands, even if nobody attaches."""
    if not CFG.get("autostart_opencode", True):
        return
    ready = pathlib.Path("/kaggle/working/.kcolab/opencode-ready")
    deadline = time.time() + 900
    while time.time() < deadline and not ready.exists():
        time.sleep(3)
    sid = last_session_id()
    exe = "/root/.opencode/bin/opencode"
    if not pathlib.Path(exe).exists():
        print("kcolab: opencode binary is missing; tmux session not started", flush=True)
        return
    inner = "cd /kaggle/working && TERM=xterm-256color COLORTERM=truecolor %s" % exe
    if sid:
        inner += " --session " + shlex.quote(sid)
    exists = subprocess.run(
        ["tmux", "has-session", "-t", "oc"],
        stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
    ).returncode == 0
    if exists:
        print("kcolab: tmux `oc` is already running", flush=True)
        return
    subprocess.run(["tmux", "new-session", "-d", "-s", "oc", inner], check=False)
    print(
        "kcolab: opencode autostarted in tmux" + (" (resumed %s)" % sid if sid else ""),
        flush=True,
    )


def write_github_setup():
    """Attach the PAT to git + gh inside the box (private notebook source)."""
    token = str(CFG.get("github_token") or "").strip()
    if not token:
        return
    token_path = pathlib.Path("/root/.config/kcolab/github_token")
    token_path.parent.mkdir(parents=True, exist_ok=True)
    token_path.write_text(token + "\n")
    token_path.chmod(0o600)
    creds = pathlib.Path("/root/.git-credentials")
    creds.write_text(f"https://x-access-token:{token}@github.com\n")
    creds.chmod(0o600)
    sh("git config --global credential.helper 'store --file=/root/.git-credentials'", check=False)
    bashrc = pathlib.Path("/root/.bashrc")
    hook = (
        "\n# kcolab_github_env\n"
        "export GH_TOKEN=$(cat /root/.config/kcolab/github_token)\n"
        "export GITHUB_TOKEN=$(cat /root/.config/kcolab/github_token)\n"
    )
    if "kcolab_github_env" not in (bashrc.read_text() if bashrc.exists() else ""):
        with bashrc.open("a") as handle:
            handle.write(hook)
    print("kcolab: GitHub token attached (git + gh)", flush=True)


def install_sshd():
    missing = [tool for tool in ("tmux", "curl", "rsync") if not shutil.which(tool)]
    if missing:
        sh("apt-get -qq update", check=False)
        sh(
            "DEBIAN_FRONTEND=noninteractive apt-get -qq install -y " + " ".join(missing),
            check=False,
        )
    has_sshd = shutil.which("sshd") or pathlib.Path("/usr/sbin/sshd").exists()
    if not has_sshd:
        sh("apt-get -qq update", check=False)
        sh("DEBIAN_FRONTEND=noninteractive apt-get -qq install -y openssh-server openssh-client tmux curl rsync git", check=False)
    if not (shutil.which("sshd") or pathlib.Path("/usr/sbin/sshd").exists()):
        raise SystemExit("kcolab: could not install openssh-server")

    pathlib.Path("/var/run/sshd").mkdir(parents=True, exist_ok=True)
    ssh_dir = pathlib.Path("/root/.ssh")
    ssh_dir.mkdir(mode=0o700, parents=True, exist_ok=True)
    keys = ssh_dir / "authorized_keys"
    existing = keys.read_text() if keys.exists() else ""
    pub = str(CFG.get("ssh_public_key") or "").strip()
    if pub:
        line = pub + "\n"
        if line not in existing:
            if existing and not existing.endswith("\n"):
                existing += "\n"
            keys.write_text(existing + line)
    keys.chmod(0o600)

    conf_dir = pathlib.Path("/etc/ssh/sshd_config.d")
    conf_dir.mkdir(parents=True, exist_ok=True)
    (conf_dir / "kcolab.conf").write_text(
        "PermitRootLogin prohibit-password\n"
        "PermitUserEnvironment yes\n"
        "PasswordAuthentication no\n"
        "PubkeyAuthentication yes\n"
        "ClientAliveInterval 30\n"
        "ClientAliveCountMax 240\n"
        "AcceptEnv *\n"
    )
    sh("ssh-keygen -A", check=False)
    sh("service ssh restart || /usr/sbin/sshd", check=False)


def export_env():
    skip = {"LS_COLORS", "_", "PWD", "OLDPWD", "SHLVL", "TERM",
            "SSH_CLIENT", "SSH_CONNECTION", "SSH_TTY"}
    env = {k: v for k, v in sorted(os.environ.items()) if k not in skip and "\n" not in v}
    ssh_env = pathlib.Path("/root/.ssh/environment")
    ssh_env.write_text("".join(f"{k}={v}\n" for k, v in env.items()))
    ssh_env.chmod(0o600)

    path = env.get("PATH", "")
    if path and '"' not in path:
        etc = pathlib.Path("/etc/environment")
        lines = etc.read_text().splitlines() if etc.exists() else []
        lines = [line for line in lines if not line.startswith("PATH=")]
        etc.write_text("\n".join(lines + [f'PATH="{path}"']) + "\n")

    env_file = pathlib.Path("/root/.kcolab_env.sh")
    env_file.write_text("".join(f"export {k}={json.dumps(v)}\n" for k, v in env.items()))
    bashrc = pathlib.Path("/root/.bashrc")
    hook = (
        "\n[ -f /root/.kcolab_env.sh ] && . /root/.kcolab_env.sh\n"
        "export PATH=/root/.opencode/bin:$PATH\n"
        "export TERM=xterm-256color\n"
        "export COLORTERM=truecolor\n"
        "cd /kaggle/working\n"
    )
    if "kcolab_env" not in (bashrc.read_text() if bashrc.exists() else ""):
        with bashrc.open("a") as handle:
            handle.write(hook)

    tmux = pathlib.Path("/root/.tmux.conf")
    tmux.write_text(
        'set -g default-terminal "tmux-256color"\n'
        'set -ga terminal-overrides ",*:Tc"\n'
        'set -g history-limit 50000\n'
        'set -g mouse on\n'
        'set -g set-clipboard external\n'
        'set -g allow-passthrough on\n'
        'set -ga update-environment "COLORTERM TERM"\n'
        'set -g status-style "bg=#0b1020,fg=#8fa3c8"\n'
        'set -g status-left "#[fg=#59e1ff,bold] KCOLAB "\n'
        'set -g status-right "#[fg=#8fa3c8]%H:%M"\n'
    )


def write_helpers():
    oc = pathlib.Path("/usr/local/bin/oc")
    oc.write_text(
        "#!/bin/bash\n"
        "cd /kaggle/working\n"
        'export PATH="/root/.opencode/bin:$PATH"\n'
        "export TERM=xterm-256color\n"
        "export COLORTERM=truecolor\n"
        "tmux set -ga terminal-overrides ',*:Tc' 2>/dev/null || true\n"
        "tmux set -g default-terminal 'tmux-256color' 2>/dev/null || true\n"
        "tmux set -g mouse on 2>/dev/null || true\n"
        'exec tmux new-session -A -s oc opencode "$@"\n'
    )
    oc.chmod(0o755)

    oct_ = pathlib.Path("/usr/local/bin/oct")
    oct_.write_text(
        "#!/bin/bash\n"
        "cd /kaggle/working\n"
        'export PATH="/root/.opencode/bin:$PATH"\n'
        "mkdir -p .kcolab/tasks\n"
        'if [ "$1" = "__worker" ]; then\n'
        '  log="$2"; taskfile="$3"\n'
        '  opencode run "$(cat "$taskfile")" 2>&1 | tee "$log"\n'
        '  echo "[kcolab] task finished $(date -Is)" >> "$log"\n'
        '  exit ${PIPESTATUS[0]}\n'
        "fi\n"
        'stamp=$(date +%Y%m%d-%H%M%S)\n'
        'taskfile="/kaggle/working/.kcolab/tasks/$stamp.task"\n'
        'log="/kaggle/working/.kcolab/tasks/$stamp.log"\n'
        'printf "%s" "$*" > "$taskfile"\n'
        'tmux new-session -d -s "task-$stamp" "bash /usr/local/bin/oct __worker $log $taskfile"\n'
        'echo "$log"\n'
    )
    oct_.chmod(0o755)


def install_tools():
    if CFG.get("install_opencode", True):
        sh("curl -fsSL https://opencode.ai/v2/install | bash", check=False)
        target = pathlib.Path("/usr/local/bin/opencode")
        source = pathlib.Path("/root/.opencode/bin/opencode")
        if not source.exists():
            print(
                "kcolab: opencode install failed - run this inside the box: "
                "curl -fsSL https://opencode.ai/install | bash",
                flush=True,
            )
        if source.exists():
            try:
                if target.exists() or target.is_symlink():
                    target.unlink(missing_ok=True)
                target.symlink_to(source)
            except OSError:
                pass
    if not pathlib.Path("/usr/local/bin/cloudflared").exists():
        sh("curl -fsSL https://github.com/cloudflare/cloudflared/releases/latest/download/cloudflared-linux-amd64 -o /usr/local/bin/cloudflared", check=False)
        try:
            pathlib.Path("/usr/local/bin/cloudflared").chmod(0o755)
        except OSError:
            pass
    write_opencode_config()
    write_github_setup()
    write_helpers()


def _tail(path, lines=20):
    try:
        return "\n".join(path.read_text(errors="replace").splitlines()[-lines:])
    except OSError:
        return ""


def _wait_for_match(log_path, proc, pattern, timeout):
    deadline = time.time() + timeout
    while time.time() < deadline:
        if proc.poll() is not None:
            return None
        try:
            text = log_path.read_text(errors="replace")
        except OSError:
            text = ""
        found = re.search(pattern, text)
        if found:
            return found
        time.sleep(2)
    return None


def _wait_for(log_path, proc, pattern, timeout):
    found = _wait_for_match(log_path, proc, pattern, timeout)
    return found.group(1) if found else ""


def probe_cloudflare(host, timeout=40):
    """Read SSH's banner through a local cloudflared access listener.

    Quick tunnels can print a hostname that never actually carries SSH. Only
    announce Cloudflare as ready once its edge really reaches our local sshd.
    """
    import socket
    cloudflared = "/usr/local/bin/cloudflared"
    work = pathlib.Path("/kaggle/working/.kcolab")
    work.mkdir(parents=True, exist_ok=True)
    sock = socket.socket()
    try:
        sock.bind(("127.0.0.1", 0))
        probe_port = sock.getsockname()[1]
    finally:
        sock.close()
    log_path = work / "cloudflare-probe.log"
    log = open(log_path, "w")
    try:
        proc = subprocess.Popen(
            [cloudflared, "--no-autoupdate", "access", "tcp", "--hostname", host,
             "--url", "127.0.0.1:%d" % probe_port],
            stdin=subprocess.DEVNULL, stdout=log, stderr=subprocess.STDOUT,
        )
    except OSError as error:
        print("kcolab: cloudflare probe could not start (%s)" % error, flush=True)
        log.close()
        return False
    ok = False
    try:
        deadline = time.time() + timeout
        while time.time() < deadline:
            if proc.poll() is not None:
                break
            try:
                with socket.create_connection(("127.0.0.1", probe_port), timeout=3) as conn:
                    conn.settimeout(5)
                    banner = conn.recv(64)
                    if banner.startswith(b"SSH-"):
                        ok = True
                        break
            except OSError:
                time.sleep(1)
    finally:
        try:
            proc.terminate()
            proc.wait(timeout=5)
        except Exception:
            try:
                proc.kill()
            except Exception:
                pass
        log.close()
    return ok


def start_cloudflare(ssh_port, attempts=2):
    """Account-less quick tunnel; Cloudflare rate-limits these aggressively."""
    work = pathlib.Path("/kaggle/working/.kcolab")
    work.mkdir(parents=True, exist_ok=True)
    log_path = work / "cloudflared.log"
    for attempt in range(1, attempts + 1):
        log = open(log_path, "w")
        try:
            proc = subprocess.Popen(
                ["/usr/local/bin/cloudflared", "--no-autoupdate", "tunnel", "--url", f"ssh://127.0.0.1:{ssh_port}"],
                stdout=log, stderr=subprocess.STDOUT,
            )
        except OSError as error:
            print(f"kcolab: cloudflared could not start ({error})", flush=True)
            log.close()
            break
        host = _wait_for(
            log_path, proc, r"https://([A-Za-z0-9.-]+\.trycloudflare\.com)", 45
        )
        if host:
            if probe_cloudflare(host):
                log.close()
                return proc, host
            print(f"kcolab: Cloudflare tunnel {host} did not answer SSH", flush=True)
            try:
                proc.terminate()
                proc.wait(timeout=5)
            except Exception:
                pass
            tail = _tail(log_path)
            if tail:
                print(tail, flush=True)
            log.close()
            if attempt < attempts:
                time.sleep(3)
                continue
            break
        try:
            proc.terminate()
        except Exception:
            pass
        print(f"kcolab: cloudflared attempt {attempt} failed", flush=True)
        tail = _tail(log_path)
        if tail:
            print(tail, flush=True)
        log.close()
        if "429" not in tail:
            break
        time.sleep(min(15 * attempt, 45))
    return None


def start_pinggy(ssh_port):
    """Free Pinggy TCP tunnel over SSH/443; 60-minute free lifetime."""
    work = pathlib.Path("/kaggle/working/.kcolab")
    work.mkdir(parents=True, exist_ok=True)
    log_path = work / "pinggy.log"
    log = open(log_path, "w")
    command = [
        "ssh", "-p", "443",
        "-o", "StrictHostKeyChecking=no",
        "-o", "UserKnownHostsFile=/dev/null",
        "-o", "ConnectTimeout=15",
        "-o", "ServerAliveInterval=30",
        "-o", "ExitOnForwardFailure=yes",
        "-T", f"-R0:127.0.0.1:{ssh_port}", "tcp@free.pinggy.io",
    ]
    try:
        proc = subprocess.Popen(
            command, stdin=subprocess.PIPE, stdout=log, stderr=subprocess.STDOUT
        )
        try:
            proc.stdin.write(b"\n")
            proc.stdin.flush()
        except Exception:
            pass
    except OSError as error:
        print(f"kcolab: pinggy unavailable ({error})", flush=True)
        return None
    found = _wait_for_match(log_path, proc, r"tcp://([A-Za-z0-9.-]+):(\d+)", 60)
    if found:
        return proc, found.group(1), int(found.group(2))
    print("kcolab: pinggy attempt failed", flush=True)
    tail = _tail(log_path)
    if tail:
        print(tail, flush=True)
    return None


def start_sshx():
    """Long-lived browser terminal over 443; survives the 60-minute Pinggy cap."""
    work = pathlib.Path("/kaggle/working/.kcolab")
    work.mkdir(parents=True, exist_ok=True)
    binary = pathlib.Path("/usr/local/bin/sshx")
    if not binary.exists():
        sh("curl -sSf https://sshx.io/get | sh", check=False)
    if not binary.exists():
        print("kcolab: sshx install failed", flush=True)
        return None
    log_path = work / "sshx.log"
    log = open(log_path, "w")
    try:
        proc = subprocess.Popen(
            [str(binary), "--quiet", "--name", "KCOLAB"],
            cwd="/kaggle/working",
            stdout=log,
            stderr=subprocess.STDOUT,
        )
    except OSError as error:
        print(f"kcolab: sshx unavailable ({error})", flush=True)
        return None
    found = _wait_for_match(
        log_path, proc, r"https://sshx\.io/s/[A-Za-z0-9]+(?:#[A-Za-z0-9]+)?", 60
    )
    if found:
        return proc, found.group(0)
    print("kcolab: sshx attempt failed", flush=True)
    tail = _tail(log_path)
    if tail:
        print(tail, flush=True)
    return None


def _tailscale_fields(status):
    data = status if isinstance(status, dict) else {}
    backend = str(data.get("BackendState") or "")
    self_info = data.get("Self") if isinstance(data.get("Self"), dict) else {}
    ips = self_info.get("TailscaleIPs") if isinstance(self_info, dict) else []
    ipv4 = ""
    for item in (ips or []):
        if ":" not in str(item):
            ipv4 = str(item)
            break
    auth_url = str(data.get("AuthURL") or "").strip()
    return backend, ipv4, auth_url


def start_tailscale(ssh_port, auth_timeout=300):
    """Rootless userspace Tailscale on the box; tailnet :22 -> local sshd."""
    work = pathlib.Path("/kaggle/working/.kcolab")
    work.mkdir(parents=True, exist_ok=True)
    root = pathlib.Path("/tmp/kcolab-tailscale")
    root.mkdir(parents=True, exist_ok=True)
    ts = root / "tailscale"
    td = root / "tailscaled"
    if not ts.exists() or not td.exists():
        print("kcolab: downloading Tailscale static binaries for the box…", flush=True)
        try:
            import tarfile, urllib.request
            arch_map = {
                "x86_64": "amd64", "amd64": "amd64",
                "aarch64": "arm64", "arm64": "arm64", "armv7l": "arm",
            }
            arch = arch_map.get(platform.machine().lower())
            if not arch:
                raise RuntimeError("unsupported architecture %s" % platform.machine())
            with urllib.request.urlopen("https://pkgs.tailscale.com/stable/?mode=json", timeout=45) as response:
                index = json.loads(response.read().decode("utf-8"))
            asset = (index.get("Tarballs") or {}).get(arch)
            if not asset:
                raise RuntimeError("no static build for %s" % arch)
            archive = root / asset
            with urllib.request.urlopen("https://pkgs.tailscale.com/stable/" + asset, timeout=180) as response, open(archive, "wb") as out:
                shutil.copyfileobj(response, out)
            found = {}
            with tarfile.open(archive, "r:gz") as bundle:
                for member in bundle.getmembers():
                    base = pathlib.Path(member.name).name
                    if member.isfile() and base in ("tailscale", "tailscaled") and base not in found:
                        stream = bundle.extractfile(member)
                        if stream is None:
                            continue
                        destination = root / base
                        with stream, open(destination, "wb") as out:
                            shutil.copyfileobj(stream, out)
                        destination.chmod(0o755)
                        found[base] = destination
            if len(found) != 2:
                raise RuntimeError("tarball did not contain both binaries")
            try:
                archive.unlink()
            except OSError:
                pass
        except Exception as error:
            print("kcolab: Tailscale download failed (%s)" % error, flush=True)
            return None
    sock = root / "tailscaled.sock"
    state = root / "tailscaled.state"
    try:
        sock.unlink()
    except OSError:
        pass
    daemon_log = open(work / "tailscaled.log", "wb")
    try:
        daemon = subprocess.Popen(
            [str(td), "--tun=userspace-networking", "--state=" + str(state),
             "--socket=" + str(sock)],
            stdin=subprocess.DEVNULL, stdout=daemon_log, stderr=subprocess.STDOUT,
        )
    except OSError as error:
        print("kcolab: Tailscale daemon failed to start (%s)" % error, flush=True)
        daemon_log.close()
        return None

    def cli(*args, timeout=15):
        return subprocess.run(
            [str(ts), "--socket=" + str(sock)] + list(args),
            capture_output=True, text=True, timeout=timeout,
        )

    def status():
        try:
            proc = cli("status", "--json", timeout=10)
            if proc.returncode != 0:
                return {}
            data = json.loads(proc.stdout or "{}")
            return data if isinstance(data, dict) else {}
        except Exception:
            return {}

    ready = False
    deadline = time.time() + 20
    while time.time() < deadline:
        if daemon.poll() is not None:
            break
        try:
            if cli("status", "--json", timeout=5).returncode == 0:
                ready = True
                break
        except Exception:
            pass
        time.sleep(1)
    if not ready:
        print("kcolab: Tailscale daemon did not become ready", flush=True)
        tail = _tail(work / "tailscaled.log", 8)
        if tail:
            print(tail, flush=True)
        try:
            if daemon.poll() is None:
                daemon.terminate()
        except Exception:
            pass
        daemon_log.close()
        return None

    up_log = work / "tailscale-up.log"
    up_handle = open(up_log, "w")
    try:
        up_proc = subprocess.Popen(
            [str(ts), "--socket=" + str(sock), "up",
             "--hostname=kcolab-box", "--accept-dns=false"],
            stdin=subprocess.DEVNULL, stdout=up_handle, stderr=subprocess.STDOUT,
        )
    except OSError as error:
        print("kcolab: Tailscale up failed (%s)" % error, flush=True)
        up_handle.close()
        try:
            daemon.terminate()
        except Exception:
            pass
        daemon_log.close()
        return None

    ip = ""
    opened = ""
    deadline = time.time() + auth_timeout
    while time.time() < deadline:
        if daemon.poll() is not None:
            break
        data = status()
        backend, ip, auth_url = _tailscale_fields(data)
        if backend == "Running" and ip:
            break
        try:
            text = up_log.read_text(errors="replace")
        except OSError:
            text = ""
        match = re.search(r"https://login\.tailscale\.com/a/[A-Za-z0-9_-]+", text)
        if not match:
            match = re.search(r"https://login\.tailscale\.com/a/[A-Za-z0-9_-]+", auth_url)
        url = match.group(0) if match else ""
        if url and url != opened:
            opened = url
            print("kcolab: Tailscale sign-in needed - opening the browser prompt…", flush=True)
            print(f"{TAILSCALE_AUTH} url={url}", flush=True)
        if up_proc.poll() is not None:
            # `tailscale up` can race the backend flipping to Running; re-check
            # once, otherwise an early exit (error or lost login) is final.
            data = status()
            backend2, ip_now, _auth2 = _tailscale_fields(data)
            if backend2 == "Running" and ip_now:
                ip = ip_now
            break
        time.sleep(2)
    try:
        up_handle.close()
        if up_proc.poll() is None:
            up_proc.terminate()
            try:
                up_proc.wait(timeout=4)
            except Exception:
                pass
    except Exception:
        pass
    backend, ip_now, _auth = _tailscale_fields(status())
    if ip_now:
        ip = ip_now
    if not ip or backend != "Running":
        print("kcolab: Tailscale did not finish signing in", flush=True)
        tail = _tail(up_log, 8)
        if tail:
            print(tail, flush=True)
        try:
            if daemon.poll() is None:
                daemon.terminate()
        except Exception:
            pass
        daemon_log.close()
        return None

    served = False
    for serve_args in (
        ("serve", "--bg", "--tcp", "22", "tcp://127.0.0.1:" + str(ssh_port)),
        ("serve", "--bg", "--tcp=22", "tcp://127.0.0.1:" + str(ssh_port)),
        ("serve", "--bg", "--tcp", "22", "127.0.0.1:" + str(ssh_port)),
    ):
        try:
            proc = cli(*serve_args, timeout=30)
        except Exception as error:
            print("kcolab: tailscale serve failed (%s)" % error, flush=True)
            continue
        if proc.returncode == 0:
            served = True
            break
        detail = (proc.stderr or proc.stdout or "").strip()[:240]
        if detail:
            print("kcolab: tailscale serve: %s" % detail, flush=True)
    if not served:
        print("kcolab: Tailscale could not expose sshd on the tailnet", flush=True)
        try:
            if daemon.poll() is None:
                daemon.terminate()
        except Exception:
            pass
        daemon_log.close()
        return None
    print("kcolab: Tailscale up at %s (tailnet :22 -> 127.0.0.1:%s)" % (ip, ssh_port), flush=True)
    return daemon, ip, 22, "tailscale", ""


def start_tunnel(ssh_port, long_session=False, preferred="cloudflare"):
    attempts = 6 if long_session else 2
    preferred = "tailscale" if str(preferred or "").strip().lower() == "tailscale" else "cloudflare"
    order = ["tailscale", "cloudflare"] if preferred == "tailscale" else ["cloudflare", "tailscale"]
    if long_session:
        order.append("sshx")
    order.append("pinggy")
    for index, provider in enumerate(order):
        if provider == "cloudflare":
            cloudflare = start_cloudflare(ssh_port, attempts)
            if cloudflare:
                return cloudflare[0], cloudflare[1], 22, "cloudflare", ""
        elif provider == "tailscale":
            print("kcolab: starting Tailscale tunnel (userspace)…", flush=True)
            tailscale = start_tailscale(ssh_port)
            if tailscale:
                return tailscale
        elif provider == "sshx":
            print("kcolab: starting sshx browser terminal fallback…", flush=True)
            sshx = start_sshx()
            if sshx:
                return sshx[0], "", 0, "sshx", sshx[1]
        elif provider == "pinggy":
            print("kcolab: falling back to Pinggy TCP (60-minute free tunnel)…", flush=True)
            pinggy = start_pinggy(ssh_port)
            if pinggy:
                return pinggy[0], pinggy[1], pinggy[2], "pinggy", ""
        if index + 1 < len(order):
            print("kcolab: %s unavailable; trying %s…" % (provider, order[index + 1]), flush=True)
    return None


def persist_opencode():
    """Mirror OpenCode's data into /kaggle/working so Kaggle saves it."""
    share = pathlib.Path("/root/.local/share/opencode")
    state = pathlib.Path("/root/.local/state/opencode")
    base = pathlib.Path("/kaggle/working/.kcolab/opencode-data")
    if share.exists():
        target = base / "share"
        target.mkdir(parents=True, exist_ok=True)
        src_db = share / "opencode.db"
        dst_db = target / "opencode.db"
        if src_db.exists():
            tmp_db = target / ".opencode.db.tmp"
            backed = False
            try:
                src = sqlite3.connect(str(src_db), timeout=15)
                try:
                    src.execute("PRAGMA query_only=1")
                    dst = sqlite3.connect(str(tmp_db), timeout=15)
                    try:
                        src.backup(dst)
                        dst.execute("PRAGMA journal_mode=DELETE")
                    finally:
                        dst.close()
                finally:
                    src.close()
                backed = True
            except (sqlite3.Error, OSError) as error:
                print("kcolab: SQLite chat backup failed: %s" % error, flush=True)
                try:
                    tmp_db.unlink()
                except OSError:
                    pass
            if backed:
                live_count = _db_session_count(tmp_db)
                mirror_count = _db_session_count(dst_db) if dst_db.exists() else 0
                if live_count == 0 and mirror_count > 0:
                    print("kcolab: live chat DB is empty but mirror has chats - keeping mirror", flush=True)
                    try:
                        tmp_db.unlink()
                    except OSError:
                        pass
                else:
                    os.replace(tmp_db, dst_db)
                    for suffix in ("-wal", "-shm"):
                        try:
                            pathlib.Path(str(dst_db) + suffix).unlink()
                        except FileNotFoundError:
                            pass
        subprocess.run(
            ["rsync", "-a", "--delete", "--exclude=auth.json",
             "--exclude=opencode.db", "--exclude=opencode.db-wal",
             "--exclude=opencode.db-shm",
             share.as_posix() + "/", target.as_posix() + "/"],
            check=False,
        )
    if state.exists():
        target_state = base / "state"
        target_state.mkdir(parents=True, exist_ok=True)
        subprocess.run(
            ["rsync", "-a", "--delete", state.as_posix() + "/", target_state.as_posix() + "/"],
            check=False,
        )
    print("KCOLAB_PERSIST", flush=True)


def checkpoint_snapshot():
    """Upload /kaggle/working to the private GitHub release from the box."""
    token_path = pathlib.Path(CFG.get("checkpoint_token") or "/root/.config/kcolab/github_token")
    try:
        token = token_path.read_text(encoding="utf-8").strip()
    except OSError:
        token = ""
    if not token:
        print("kcolab: checkpoint skipped (no GitHub token)", flush=True)
        return False
    repo = str(CFG.get("checkpoint_repo") or "HenryJayZ/kcolab-chats-backup")
    tag = str(CFG.get("checkpoint_tag") or "kcolab-checkpoints")
    asset = str(CFG.get("checkpoint_asset") or "kcolab-checkpoint.tar.gz")
    archive = pathlib.Path("/tmp") / asset
    try:
        persist_opencode()
    except Exception as error:
        print("kcolab: pre-checkpoint persist failed: %s" % error, flush=True)
    mirror_db = pathlib.Path("/kaggle/working/.kcolab/opencode-data/share/opencode.db")
    chats = _db_session_count(mirror_db)
    if chats <= 0:
        print("kcolab: checkpoint skipped (no chats on box yet)", flush=True)
        return False
    import fcntl
    lock_path = "/tmp/kcolab-checkpoint.lock"
    with open(lock_path, "a") as lock_handle:
        try:
            fcntl.flock(lock_handle, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except OSError:
            print("kcolab: checkpoint skipped (another upload running)", flush=True)
            return False
        try:
            args = ["tar", "czf", str(archive)]
            for item in (CFG.get("checkpoint_excludes") or []):
                args.append("--exclude=" + str(item))
            args += ["-C", "/kaggle/working", "."]
            subprocess.run(
                args, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, check=False
            )
            if not archive.exists() or archive.stat().st_size <= 0:
                print("kcolab: checkpoint failed (empty archive)", flush=True)
                return False
            env = os.environ.copy()
            env["GH_TOKEN"] = token
            env["GITHUB_TOKEN"] = token

            def gh(*gh_args):
                return subprocess.run(
                    ["gh"] + list(gh_args),
                    env=env,
                    capture_output=True,
                    text=True,
                    timeout=300,
                )

            view = gh("release", "view", tag, "-R", repo)
            if view.returncode != 0:
                made = gh(
                    "release", "create", tag, "-R", repo,
                    "--title", "KColab checkpoints",
                    "--notes", "Automatic /kaggle/working snapshots",
                )
                if made.returncode != 0:
                    detail = (made.stderr or made.stdout).strip()[:200]
                    print("kcolab: checkpoint failed (release create): %s" % detail, flush=True)
                    return False
            up = gh("release", "upload", tag, str(archive), "-R", repo, "--clobber")
            if up.returncode != 0:
                detail = (up.stderr or up.stdout).strip()[:200]
                print("kcolab: checkpoint failed (upload): %s" % detail, flush=True)
                return False
            size = archive.stat().st_size
            print("kcolab: checkpoint uploaded %d bytes chats=%d" % (size, chats), flush=True)
            return True
        finally:
            try:
                fcntl.flock(lock_handle, fcntl.LOCK_UN)
            except OSError:
                pass


def install_browser_tools():
    """Playwright + Chromium + Xvfb + X automation, in the background."""
    if not CFG.get("browser_tools", True):
        return
    marker = pathlib.Path("/root/.kcolab/browser-ready")
    marker.parent.mkdir(parents=True, exist_ok=True)
    cache = pathlib.Path("/kaggle/working/.kcolab/cache")
    apt_cache = cache / "apt"
    pip_cache = cache / "pip"
    browsers = pathlib.Path("/kaggle/working/.kcolab/pw-browsers")
    for path in (cache, apt_cache, pip_cache, browsers):
        path.mkdir(parents=True, exist_ok=True)
    os.environ["PLAYWRIGHT_BROWSERS_PATH"] = str(browsers)
    print("kcolab: installing browser/GUI tools (background, cached)...", flush=True)
    # 1. apt: reuse .debs saved in /kaggle/working, fall back to the network.
    os.makedirs("/var/cache/apt/archives", exist_ok=True)
    sh("cp -n %s/*.deb /var/cache/apt/archives/ 2>/dev/null || true" % apt_cache, check=False)
    packages = "xvfb x11-utils imagemagick xdotool wmctrl ffmpeg fonts-dejavu-core"
    installed = sh(
        "export DEBIAN_FRONTEND=noninteractive; "
        "apt-get install -y -qq --no-download %s >/dev/null 2>&1" % packages,
        check=False,
    )
    if installed != 0:
        sh(
            "export DEBIAN_FRONTEND=noninteractive; "
            "apt-get update -qq && apt-get install -y -qq %s" % packages,
            check=False,
        )
    sh("cp -n /var/cache/apt/archives/*.deb %s/ 2>/dev/null || true" % apt_cache, check=False)
    # 2. pip: wheel cache + persistent install target.
    sh(
        "PIP_CACHE_DIR=%s python3 -m pip install -q --upgrade playwright" % pip_cache,
        check=False,
    )
    # 3. Chromium: PLAYWRIGHT_BROWSERS_PATH keeps it in /kaggle/working.
    sh(
        "PLAYWRIGHT_BROWSERS_PATH=%s python3 -m playwright install --with-deps chromium"
        % browsers,
        check=False,
    )
    helper = "\n".join(
        [
            "#!/usr/bin/env python3",
            "import os",
            "os.environ.setdefault('PLAYWRIGHT_BROWSERS_PATH', '/kaggle/working/.kcolab/pw-browsers')",
            "import sys",
            "from playwright.sync_api import sync_playwright",
            "args = sys.argv[1:]",
            "if len(args) < 2:",
            "    print('usage: kbrowser <shot|text> URL [OUT.png]')",
            "    sys.exit(2)",
            "cmd, url = args[0], args[1]",
            "out = args[2] if len(args) > 2 else 'shot.png'",
            "with sync_playwright() as pw:",
            "    browser = pw.chromium.launch(headless=True, args=['--no-sandbox'])",
            "    page = browser.new_page(viewport={'width': 1600, 'height': 900})",
            "    page.goto(url, wait_until='domcontentloaded', timeout=45000)",
            "    if cmd == 'shot':",
            "        page.screenshot(path=out, full_page=True)",
            "    else:",
            "        print(page.inner_text('body')[:20000])",
            "    browser.close()",
            "",
        ]
    )
    target = pathlib.Path("/usr/local/bin/kbrowser")
    target.write_text(helper)
    target.chmod(0o755)
    doc = "\n".join(
        [
            "# Browser / GUI tools on this box",
            "",
            "Wait for /root/.kcolab/browser-ready before the first screenshot.",
            "",
            "## Headless browser (no display)",
            "  kbrowser text https://example.com",
            "  kbrowser shot https://example.com /kaggle/working/shot.png",
            "",
            "## Real GUI apps in a virtual display",
            "  xvfb-run -a -s '-screen 0 1600x900x24' bash -c 'myapp & sleep 3; import -window root /kaggle/working/gui.png'",
            "  xdotool search --name myapp; xdotool mousemove 200 300 click 1; xdotool type 'hi'",
            "",
            "## Record the virtual screen",
            "  xvfb-run -a -s '-screen 0 1600x900x24' bash -c 'ffmpeg -y -f x11grab -video_size 1600x900 -i $DISPLAY -t 10 /kaggle/working/demo.mp4'",
            "",
            "Xvfb uses software GL (llvmpipe): 2D fine, 3D slow. Save outputs under /kaggle/working.",
            "",
        ]
    )
    pathlib.Path("/root/BROWSER_TOOLS.md").write_text(doc)
    ok = shutil.which("xvfb-run") is not None and shutil.which("import") is not None
    marker.write_text("ok" if ok else "partial")
    print("kcolab: browser tools ready (%s)" % ("ok" if ok else "partial"), flush=True)


def main():
    ready_flag = pathlib.Path("/kaggle/working/.kcolab/opencode-ready")
    try:
        ready_flag.unlink()
    except OSError:
        pass
    seeded = False
    try:
        seeded = seed_opencode_mirror()
    except Exception as error:
        print("kcolab: mirror seed skipped: %s" % error, flush=True)
    if seeded:
        ready_flag.parent.mkdir(parents=True, exist_ok=True)
        ready_flag.touch()
        print("kcolab: chats seeded from /kaggle/working mirror", flush=True)
    stage("sshd")
    install_sshd()
    stage("env")
    export_env()
    stage("tools")
    install_tools()
    threading.Thread(target=autostart_opencode, daemon=True).start()
    threading.Thread(target=install_browser_tools, daemon=True).start()
    ssh_port = sshd_port()
    print(f"kcolab: sshd is on 127.0.0.1:{ssh_port}", flush=True)
    stage("tunnel")
    tunnel = start_tunnel(ssh_port, bool(CFG.get("long_session")), str(CFG.get("tunnel") or "cloudflare"))
    if not tunnel:
        print("kcolab: no tunnel could be established (cloudflared + tailscale + sshx + pinggy failed)", flush=True)
        print(DONE, flush=True)
        os._exit(1)

    proc, host, port, provider, url = tunnel
    print(f"{SESSION} id={session_id()} by={CFG.get('run_by', '')}", flush=True)
    if provider == "sshx":
        print(f"{READY} url={url} tunnel=sshx user=root", flush=True)
        print(f"{READY} open {url} in a browser", flush=True)
    else:
        print(f"{READY} host={host} port={port} tunnel={provider} user=root", flush=True)
        if provider == "cloudflare":
            print(f"{READY} ssh -o ProxyCommand='cloudflared access ssh --hostname {host}' root@{host}", flush=True)
        elif provider == "tailscale":
            print(f"{READY} ssh -o ProxyCommand='tailscale nc {host} 22' root@{host}", flush=True)
        else:
            print(f"{READY} ssh -p {port} root@{host}", flush=True)

    deadline = time.time() + CFG["hold_seconds"]
    stop = {"now": False}
    signal.signal(signal.SIGTERM, lambda *_: stop.__setitem__("now", True))
    stop_file = pathlib.Path("/kaggle/working/.kcolab-stop")
    checkpoint_minutes = int(CFG.get("checkpoint_minutes") or 0)
    next_checkpoint = (
        time.time() + checkpoint_minutes * 60 if checkpoint_minutes > 0 else 0.0
    )
    next_persist = 0.0
    while time.time() < deadline and not stop["now"]:
        if stop_file.exists():
            stop_file.unlink(missing_ok=True)
            break
        if proc.poll() is not None:
            print("kcolab: tunnel exited", flush=True)
            break
        if time.time() >= next_persist:
            persist_opencode()
            next_persist = time.time() + 120
        if checkpoint_minutes > 0 and time.time() >= next_checkpoint:
            try:
                checkpoint_snapshot()
            except Exception as error:
                print("kcolab: checkpoint error: %s" % error, flush=True)
            next_checkpoint = time.time() + checkpoint_minutes * 60
        print(f"{ALIVE} seconds_left={int(deadline - time.time())}", flush=True)
        for _ in range(6):
            if stop["now"] or stop_file.exists():
                break
            time.sleep(5)

    try:
        persist_opencode()
    except Exception as error:
        print("kcolab: final persist failed: %s" % error, flush=True)
    if checkpoint_minutes > 0:
        try:
            checkpoint_snapshot()
        except Exception as error:
            print("kcolab: final checkpoint failed: %s" % error, flush=True)
    try:
        proc.terminate()
    except Exception:
        pass
    print(DONE, flush=True)
    sys.stdout.flush()
    os._exit(0)


try:
    main()
except Exception:
    import traceback
    traceback.print_exc()
    print(DONE, flush=True)
    os._exit(1)
'''


def render(
    *,
    ssh_public_key: str,
    hold_seconds: int,
    run_by: str = "",
    notebook: str = "",
    install_opencode: bool = True,
    opencode_config: str = "",
    opencode_auth: str = "",
    opencode_cli: str = "",
    github_token: str = "",
    long_session: bool = False,
    autostart_opencode: bool = True,
    browser_tools: bool = True,
    checkpoint_minutes: int = 30,
    tunnel: str = "cloudflare",
) -> str:
    cfg = {
        "bootstrap_version": BOOTSTRAP_VERSION,
        "tunnel": "tailscale" if str(tunnel or "").strip().lower() == "tailscale" else "cloudflare",
        "checkpoint_minutes": _checkpoint.effective_interval(checkpoint_minutes),
        "checkpoint_repo": _checkpoint.REPO,
        "checkpoint_tag": _checkpoint.TAG,
        "checkpoint_asset": _checkpoint.ASSET,
        "checkpoint_token": _checkpoint.TOKEN,
        "checkpoint_excludes": list(_checkpoint.EXCLUDES),
        "ssh_public_key": ssh_public_key,
        "hold_seconds": int(hold_seconds),
        "run_by": run_by,
        "notebook": notebook,
        "install_opencode": bool(install_opencode),
        "opencode_config": opencode_config,
        "opencode_auth": opencode_auth,
        "opencode_cli": opencode_cli,
        "github_token": github_token,
        "long_session": bool(long_session),
        "autostart_opencode": bool(autostart_opencode),
        "browser_tools": bool(browser_tools),
    }
    blob = json.dumps(cfg)
    source = REMOTE.replace("__CONFIG_JSON__", blob)
    ast.parse(source)  # a broken render must fail here, not on Kaggle
    return source
