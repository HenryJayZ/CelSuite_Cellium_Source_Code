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
BOOTSTRAP_VERSION = 13

REMOTE = r'''# KColab bootstrap - generated, do not edit.
import json, os, pathlib, platform, re, secrets, shlex, shutil, signal, sqlite3, subprocess, sys, threading, time, urllib.error, urllib.request

CFG = json.loads(r"""__CONFIG_JSON__""")
READY = "KCOLAB_READY"
STAGE = "KCOLAB_STAGE"
ALIVE = "KCOLAB_ALIVE"
DONE = "KCOLAB_DONE"
SESSION = "KCOLAB_SESSION"
TAILSCALE_AUTH = "KCOLAB_TAILSCALE_AUTH"
FILTER_CODE = '#!/usr/bin/env python3\n"""Low-bandwidth terminal frame filter.\n\nSits between a terminal (ttyd / ssh PTY) and tmux/OpenCode. It parses the\nfull-screen ANSI stream with pyte and forwards only *cell diffs* to the client,\nthrottled to ~10 fps. A spinner repainting a whole TUI frame becomes a handful\nof changed cells instead of tens of KB per tick.\n"""\nimport fcntl\nimport os\nimport pty\nimport re\nimport select\nimport signal\nimport struct\nimport sys\nimport termios\nimport time\nimport tty\n\ntry:\n    import pyte\nexcept Exception:\n    pyte = None\n\nCMD = sys.argv[1:] or ["tmux", "attach", "-t", "oc"]\n\n# Optional: --fps=N (1..30) caps how many screen frames per second cross the\n# metered link. 1 fps is deliberately allowed for very slow connections.\nFPS = 12.0\n_kept = []\nfor _arg in CMD:\n    if _arg.startswith("--fps="):\n        try:\n            FPS = max(0.5, min(60.0, float(_arg.split("=", 1)[1])))\n        except ValueError:\n            pass\n    else:\n        _kept.append(_arg)\nCMD = _kept or ["tmux", "attach", "-t", "oc"]\n\nif pyte is None:\n    try:\n        os.execvp(CMD[0], CMD)\n    except Exception:\n        sys.exit(1)\n\nFRAME_DT = 1.0 / FPS      # user-configurable cap (default 12 fps)\nFULL_REDRAW_MIN = 0.9    # seconds between forced repairs\nBASE_FG = {"black": 30, "red": 31, "green": 32, "brown": 33, "yellow": 33,\n           "blue": 34, "magenta": 35, "cyan": 36, "white": 37}\nBASE_BG = {k: v + 10 for k, v in BASE_FG.items()}\n\n\ndef term_size():\n    try:\n        s = os.get_terminal_size(0)\n        return max(20, s.columns), max(5, s.lines)\n    except Exception:\n        return 100, 40\n\n\ndef set_winsize(fd, rows, cols):\n    try:\n        fcntl.ioctl(fd, termios.TIOCSWINSZ, struct.pack("HHHH", rows, cols, 0, 0))\n    except Exception:\n        pass\n\n\ndef color_sgr(value, bg=False):\n    value = str(value or "default")\n    table = BASE_BG if bg else BASE_FG\n    if value.startswith("#") and len(value) == 7:\n        try:\n            r, g, b = int(value[1:3], 16), int(value[3:5], 16), int(value[5:7], 16)\n            return f"{48 if bg else 38};2;{r};{g};{b}"\n        except Exception:\n            return ""\n    bright = value.startswith("bright") and value[6:] in table\n    name = value[6:] if bright else value\n    if name in table:\n        code = table[name] + (60 if bright and not bg else 0)\n        if bg and bright:\n            code = table[name] + 60\n        return str(code)\n    return ""\n\n\ndef style_seq(cell):\n    parts = ["0"]\n    if cell.bold:\n        parts.append("1")\n    if cell.italics:\n        parts.append("3")\n    if cell.underscore:\n        parts.append("4")\n    if cell.reverse:\n        parts.append("7")\n    fg = color_sgr(cell.fg, False)\n    bg = color_sgr(cell.bg, True)\n    if fg:\n        parts.append(fg)\n    if bg:\n        parts.append(bg)\n    return "\\x1b[" + ";".join(parts) + "m"\n\n\ndef cell_key(cell):\n    return (cell.data, cell.fg, cell.bg, bool(cell.bold), bool(cell.reverse),\n            bool(cell.underscore), bool(cell.italics))\n\n\nclass Filter:\n    def __init__(self, cols, rows):\n        self.cols, self.rows = cols, rows\n        self.screen = pyte.Screen(cols, rows)\n        self.stream = pyte.ByteStream(self.screen)\n        self.prev = [[None] * cols for _ in range(rows)]\n        self.last_cursor = None\n        self.last_hidden = None\n        self.mode_tail = b""\n        self.modes = {}\n        self.sent_modes = {}\n        self.last_flush = 0.0\n        self.dirty = True\n        self.last_full = 0.0\n        # Adaptive idle throttle: OpenCode keeps animating spinners/loading bars\n        # even when nobody is looking. Tiny repeated diffs are slowed to 2 fps\n        # until the user touches the keyboard, then full speed returns.\n        self.small_streak = 0\n        self.throttled = False\n        self.last_input = 0.0\n\n    def feed(self, data):\n        try:\n            self.stream.feed(data)\n            self.dirty = True\n        except Exception:\n            pass\n        tail = self.mode_tail + data[-512:]\n        for m in re.finditer(rb"\\x1b\\[\\?(\\d+)([hl])", tail):\n            mode = int(m.group(1))\n            if mode in (1000, 1002, 1003, 1006, 2004, 25):\n                self.modes[mode] = (m.group(2) == b"h")\n        self.mode_tail = tail[-1024:]\n\n    def resize(self, cols, rows):\n        self.cols, self.rows = cols, rows\n        try:\n            self.screen.resize(rows, cols)\n        except Exception:\n            pass\n        self.prev = [[None] * cols for _ in range(rows)]\n        self.dirty = True\n\n    def _cell(self, y, x):\n        line = self.screen.buffer[y]\n        if x in line:\n            return line[x]\n        return self.screen.default_char\n\n    def note_input(self):\n        self.last_input = time.monotonic()\n        self.small_streak = 0\n        self.throttled = False\n\n    def flush(self, out, force=False):\n        now = time.monotonic()\n        if now - self.last_input < 5.0:\n            self.small_streak = 0\n            self.throttled = False\n        frame_dt = max(FRAME_DT, 0.5) if self.throttled else FRAME_DT\n        if not force and (not self.dirty or now - self.last_flush < frame_dt):\n            return\n        full = force or (self.rows, self.cols) != (len(self.prev), len(self.prev[0]) if self.prev else 0)\n        chunks = []\n        # Forward mouse/paste/cursor modes once when they change (repeating\n        # them every frame confused xterm.js selection and wasted bandwidth).\n        for mode, on in self.modes.items():\n            if self.sent_modes.get(mode) != on:\n                chunks.append(f"\\x1b[?{mode}{\'h\' if on else \'l\'}")\n                self.sent_modes[mode] = on\n        if full:\n            chunks.append("\\x1b[2J\\x1b[H")\n            # The clear already painted blank cells: seed prev with the default\n            # cell so only real content is sent (the first frame used to be a\n            # 9 KB wall of styled spaces).\n            try:\n                blank_key = cell_key(self.screen.default_char)\n            except Exception:\n                blank_key = None\n            self.prev = [[blank_key] * self.cols for _ in range(self.rows)]\n        style_cache = {}\n        changed = 0\n        for y in range(self.rows):\n            x = 0\n            while x < self.cols:\n                cell = self._cell(y, x)\n                key = cell_key(cell)\n                if key == self.prev[y][x]:\n                    x += 1\n                    continue\n                start = x\n                run = []\n                while x < self.cols:\n                    cell = self._cell(y, x)\n                    key = cell_key(cell)\n                    if key == self.prev[y][x]:\n                        break\n                    run.append((cell, key))\n                    x += 1\n                chunks.append(f"\\x1b[{y + 1};{start + 1}H")\n                last_style = None\n                text = []\n                for cell, key in run:\n                    seq = style_cache.get(key)\n                    if seq is None:\n                        seq = style_seq(cell)\n                        style_cache[key] = seq\n                    if seq != last_style:\n                        if text:\n                            chunks.append("".join(text))\n                            text = []\n                        chunks.append(seq)\n                        last_style = seq\n                    data = cell.data\n                    if data == "":\n                        data = " "  # wide-char stub\n                    text.append(data or " ")\n                if text:\n                    chunks.append("".join(text))\n                # update prev for the run\n                for off, (_cell, key) in enumerate(run):\n                    self.prev[y][start + off] = key\n                changed += len(run)\n                if changed > 20000:\n                    break\n            if changed > 20000:\n                break\n        cursor = self.screen.cursor\n        pos = (cursor.y, cursor.x)\n        hidden = bool(cursor.hidden)\n        if pos != self.last_cursor and 0 <= cursor.y < self.rows and 0 <= cursor.x < self.cols:\n            chunks.append(f"\\x1b[{cursor.y + 1};{cursor.x + 1}H")\n            self.last_cursor = pos\n        if hidden != self.last_hidden:\n            chunks.append("\\x1b[?25l" if hidden else "\\x1b[?25h")\n            self.last_hidden = hidden\n        if len(chunks) > 0:\n            try:\n                out.write("".join(chunks).encode("utf-8", "replace"))\n                out.flush()\n            except Exception:\n                pass\n        # Classify this frame: a handful of changing cells is just an idle\n        # animation (spinner, blinking cursor, loading bar).\n        if changed <= 48:\n            self.small_streak += 1\n        else:\n            self.small_streak = 0\n        self.throttled = self.small_streak >= 8\n        self.dirty = False\n        self.last_flush = now\n\n\ndef main():\n    # The wrapper sits between ttyd/ssh and tmux. Without putting its own\n    # stdin pty into raw mode, the outer line discipline canonical-buffers\n    # keystrokes and the TUI appears to ignore input until Enter/restart.\n    saved_termios = None\n    if os.isatty(0):\n        try:\n            saved_termios = termios.tcgetattr(0)\n            tty.setraw(0)\n        except Exception:\n            saved_termios = None\n    cols, rows = term_size()\n    pid, master = pty.fork()\n    if pid == 0:\n        try:\n            os.execvp(CMD[0], CMD)\n        except Exception:\n            os._exit(127)\n    set_winsize(master, rows, cols)\n    os.set_blocking(master, False)\n    flt = Filter(cols, rows)\n    stdin_fd = 0\n    stdin_open = True\n    pending_in = bytearray()\n    winch = {"dirty": False}\n\n    def on_winch(_sig, _frm):\n        winch["dirty"] = True\n    try:\n        signal.signal(signal.SIGWINCH, on_winch)\n    except Exception:\n        pass\n\n    out = sys.stdout.buffer\n    last_repair = time.monotonic()\n    while True:\n        if winch["dirty"]:\n            winch["dirty"] = False\n            cols, rows = term_size()\n            set_winsize(master, rows, cols)\n            flt.resize(cols, rows)\n            try:\n                os.kill(pid, signal.SIGWINCH)\n            except Exception:\n                pass\n        try:\n            rlist = [master] + ([stdin_fd] if stdin_open else [])\n            ready, _, _ = select.select(rlist, [], [], FRAME_DT)\n        except (InterruptedError, OSError):\n            ready = []\n        if master in ready:\n            try:\n                data = os.read(master, 65536)\n            except (BlockingIOError, InterruptedError):\n                data = b""\n            except OSError:\n                data = b""\n                pending_in.clear()\n            if data:\n                flt.feed(data)\n            elif data == b"" and master in ready:\n                # EOF on child pty: check child status\n                try:\n                    info = os.waitpid(pid, os.WNOHANG)\n                    if info[0] == pid:\n                        break\n                except Exception:\n                    break\n        if stdin_fd in ready:\n            try:\n                chunk = os.read(stdin_fd, 65536)\n            except (BlockingIOError, InterruptedError):\n                chunk = None\n            except OSError:\n                chunk = b""\n                stdin_open = False\n            if chunk:\n                flt.note_input()\n                pending_in.extend(chunk)\n            elif chunk == b"":\n                stdin_open = False\n        # Burst coalescing: if the child already produced more output, consume\n        # it all before painting. The client then jumps straight to the newest\n        # frame instead of replaying every intermediate frame (the "terminal\n        # speeds up to catch up" symptom).\n        drained = 0\n        while drained < 12:\n            try:\n                more_ready, _, _ = select.select([master], [], [], 0)\n            except (InterruptedError, OSError):\n                break\n            if not more_ready:\n                break\n            try:\n                more = os.read(master, 65536)\n            except (BlockingIOError, InterruptedError):\n                break\n            except OSError:\n                break\n            if not more:\n                break\n            flt.feed(more)\n            drained += 1\n        if pending_in:\n            try:\n                wrote = os.write(master, bytes(pending_in[:65536]))\n                del pending_in[:wrote]\n            except (BlockingIOError, InterruptedError):\n                pass\n            except OSError:\n                pending_in.clear()\n        force = time.monotonic() - last_repair > 12.0\n        if force:\n            last_repair = time.monotonic()\n        flt.flush(out, force=force)\n        if not stdin_open and b"" == pending_in:\n            try:\n                info = os.waitpid(pid, os.WNOHANG)\n                if info[0] == pid:\n                    break\n            except Exception:\n                break\n\n    try:\n        flt.flush(out, force=True)\n    except Exception:\n        pass\n    try:\n        os.close(master)\n    except Exception:\n        pass\n\n\nif __name__ == "__main__":\n    main()\n'

KEEPALIVE_CODE = __KEEPALIVE_CODE__

def stage(name):
    print(f"{STAGE} {name}", flush=True)


def sh(cmd, check=True, timeout=None):
    print(f"$ {cmd}", flush=True)
    return subprocess.run(cmd, shell=True, check=check, timeout=timeout)


def ts_health():
    ts = pathlib.Path("/tmp/kcolab-tunnel/kcolabctl")
    sock = pathlib.Path("/tmp/kcolab-tunnel/kcolab.ipc")
    if not ts.exists():
        return "tailscale=missing"
    try:
        proc = subprocess.run(
            [str(ts), "--socket=" + str(sock), "status", "--json"],
            capture_output=True, text=True, timeout=8,
        )
        if proc.returncode != 0:
            return "tailscale=cli_rc_%s" % proc.returncode
        data = json.loads(proc.stdout or "{}")
        self_info = data.get("Self") if isinstance(data.get("Self"), dict) else {}
        ips = self_info.get("TailscaleIPs") if isinstance(self_info, dict) else []
        ip = ""
        for item in (ips or []):
            if ":" not in str(item):
                ip = str(item)
                break
        health = data.get("Health") or []
        note = str(health[0])[:120] if health else ""
        return "tailscale=%s ip=%s%s" % (
            data.get("BackendState") or "?", ip or "-",
            (" health=" + note) if note else "",
        )
    except Exception as error:
        return "tailscale=err_%s" % type(error).__name__


def ts_log_tail(lines=12):
    try:
        path = pathlib.Path("/kaggle/working/.kcolab/kcolabd.log")
        return "\n".join(path.read_text(errors="replace").splitlines()[-lines:])
    except OSError:
        return ""


def prev_forensics():
    """Persisted logs from the previous box, read before this boot truncates them."""
    work = pathlib.Path("/kaggle/working/.kcolab")
    for name in ("diag.log", "kcolabd.log", "ctl-up.log"):
        path = work / name
        try:
            lines = path.read_text(errors="replace").splitlines()[-25:]
        except OSError:
            continue
        if not lines:
            continue
        text = re.sub(r"tskey-[A-Za-z0-9_-]+", "tskey-[REDACTED]", "\n".join(lines))
        print("KCOLAB_PREV %s (%d lines):\n%s" % (name, len(lines), text[-2500:]), flush=True)


def ts_diag_probe():
    """Verify the exact tailnet path from inside the box + summarize serve."""
    ts = pathlib.Path("/tmp/kcolab-tunnel/kcolabctl")
    sock = pathlib.Path("/tmp/kcolab-tunnel/kcolab.ipc")
    parts = []
    ip = ""
    try:
        proc = subprocess.run(
            [str(ts), "--socket=" + str(sock), "status", "--json"],
            capture_output=True, text=True, timeout=8,
        )
        data = json.loads(proc.stdout or "{}") if proc.returncode == 0 else {}
        self_info = data.get("Self") if isinstance(data.get("Self"), dict) else {}
        for item in (self_info.get("TailscaleIPs") or []):
            if ":" not in str(item):
                ip = str(item)
                break
        peers = data.get("Peer") or {}
        online = 0
        for peer in peers.values():
            if isinstance(peer, dict) and peer.get("Online"):
                online += 1
        parts.append("ip=%s peers_online=%d/%d" % (ip or "-", online, len(peers)))
        health = data.get("Health") or []
        parts.append("health=%s" % (str(health[0])[:100] if health else "-"))
    except Exception as error:
        parts.append("status_err=%s" % type(error).__name__)
    try:
        proc = subprocess.run(
            [str(ts), "--socket=" + str(sock), "serve", "status"],
            capture_output=True, text=True, timeout=8,
        )
        blob = " | ".join(x.strip() for x in ((proc.stdout or proc.stderr or "").splitlines()) if x.strip())
        parts.append("serve_rc=%s[%s]" % (proc.returncode, blob[:180] or "-"))
    except Exception as error:
        parts.append("serve_err=%s" % type(error).__name__)
    if ip:
        try:
            proc = subprocess.run(
                [str(ts), "--socket=" + str(sock), "nc", ip, "22"],
                input=b"SSH-2.0-kcolabprobe\r\n",
                capture_output=True, timeout=6,
            )
            blob = (proc.stdout or b"")[:300]
            if b"SSH-" in blob:
                line = blob.split(b"\n")[0].decode("utf-8", "replace").strip()[:60]
                parts.append("self_tailnet_ssh=ok(%s)" % line)
            else:
                err = (proc.stderr or b"")[-120:].decode("utf-8", "replace").replace("\n", " ")
                parts.append("self_tailnet_ssh=no_banner(rc=%s %s)" % (proc.returncode, err))
        except Exception as error:
            parts.append("self_tailnet_ssh=err_%s" % type(error).__name__)
    return " ".join(parts)


def box_stats():
    parts = []
    try:
        mem = pathlib.Path("/proc/meminfo").read_text()
        avail = re.search(r"MemAvailable:\s+(\d+)", mem)
        total = re.search(r"MemTotal:\s+(\d+)", mem)
        if avail and total:
            parts.append("mem=%dM/%dM" % (int(avail.group(1)) // 1024, int(total.group(1)) // 1024))
    except Exception:
        pass
    try:
        parts.append("load=%s" % ",".join(pathlib.Path("/proc/loadavg").read_text().split()[:3]))
    except Exception:
        pass
    try:
        cur = pathlib.Path("/sys/fs/cgroup/memory.current").read_text().strip()
        parts.append("cg_mem=%dM" % (int(cur) // 1048576))
    except Exception:
        pass
    try:
        ev = " ".join(pathlib.Path("/sys/fs/cgroup/memory.events").read_text().split())
        parts.append("cg_ev[%s]" % ev[:120])
    except Exception:
        pass
    try:
        parts.append("procs=%d" % len([p for p in pathlib.Path("/proc").iterdir() if p.name.isdigit()]))
    except Exception:
        pass
    return " ".join(parts)


def diag_append(line):
    """Persisted black box: /kaggle/working survives the box for forensics."""
    try:
        path = pathlib.Path("/kaggle/working/.kcolab/diag.log")
        path.parent.mkdir(parents=True, exist_ok=True)
        with open(path, "a") as handle:
            handle.write("%s %s\n" % (time.strftime("%H:%M:%S", time.gmtime()), line))
    except Exception:
        pass


def start_ts_watchdog(stop_event):
    last = None
    tick = 0
    while not stop_event.is_set():
        state = ts_health()
        stats = box_stats()
        probe = ts_diag_probe() if (tick == 0 or tick % 3 == 0) else ""
        line = "utc=%s %s %s%s" % (
            time.strftime("%H:%M:%S", time.gmtime()), state, stats,
            (" " + probe) if probe else "",
        )
        print("KCOLAB_TSWATCH " + line, flush=True)
        diag_append("TSWATCH " + line)
        if last == "Running" and "tailscale=Running" not in state:
            tail = ts_log_tail(8)
            if tail:
                print("kcolab: tailscaled went down:\n" + tail, flush=True)
                diag_append("tailscaled down tail: " + tail.replace("\n", " | ")[:500])
        last = "Running" if "tailscale=Running" in state else "other"
        tick += 1
        stop_event.wait(10)


def log_storage(tag):
    try:
        for path in ("/", "/kaggle/working", "/tmp"):
            usage = shutil.disk_usage(path)
            print(
                "kcolab: disk[%s] %s free=%.1fGB total=%.1fGB"
                % (tag, path, usage.free / 1e9, usage.total / 1e9),
                flush=True,
            )
    except OSError as error:
        print("kcolab: disk[%s] check failed: %s" % (tag, error), flush=True)
    work = pathlib.Path("/kaggle/working")
    targets = [
        work / item
        for item in (
            ".kcolab", ".kcolab/cache", ".kcolab/pw-browsers",
            ".kcolab/opencode-data", ".kcolab/tunnel", ".kcolab/tailscale",
        )
        if (work / item).exists()
    ]
    if targets:
        try:
            proc = subprocess.run(
                ["du", "-sh"] + [str(item) for item in targets],
                capture_output=True, text=True, timeout=45,
            )
            for line in (proc.stdout or "").splitlines():
                print("kcolab: du[%s] %s" % (tag, line.strip()), flush=True)
        except Exception as error:
            print("kcolab: du[%s] failed: %s" % (tag, error), flush=True)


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


def install_terminal_filter():
    path = pathlib.Path("/kaggle/working/.kcolab/term_filter.py")
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(FILTER_CODE)
    path.chmod(0o755)
    try:
        import pyte  # noqa: F401
    except Exception:
        try:
            subprocess.run([sys.executable, "-m", "pip", "install", "-q", "pyte"],
                           stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=90)
        except Exception:
            pass
    return path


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
    relay = str(self_info.get("Relay") or "") if isinstance(self_info, dict) else ""
    auth_url = str(data.get("AuthURL") or "").strip()
    return backend, ipv4, auth_url, relay


def start_tailscale(ssh_port, auth_timeout=300):
    """Rootless userspace Tailscale on the box; tailnet :22 -> local sshd."""
    work = pathlib.Path("/kaggle/working/.kcolab")
    work.mkdir(parents=True, exist_ok=True)
    state_dir = work / "tunnel"
    state_dir.mkdir(mode=0o700, parents=True, exist_ok=True)
    root = pathlib.Path("/tmp/kcolab-tunnel")
    root.mkdir(parents=True, exist_ok=True)
    ts = root / "kcolabctl"
    td = root / "kcolabd"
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
                        destination = td if base == "tailscaled" else ts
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
    sock = root / "kcolab.ipc"
    state = state_dir / "kcolab.state"
    if state.exists():
        print("kcolab: reusing persisted Tailscale node state", flush=True)
    try:
        sock.unlink()
    except OSError:
        pass
    daemon_log = open(work / "kcolabd.log", "wb")
    try:
        daemon = subprocess.Popen(
            [str(td), "--tun=userspace-networking", "--state=" + str(state),
             "--socket=" + str(sock)],
            stdin=subprocess.DEVNULL, stdout=daemon_log, stderr=subprocess.STDOUT,
            start_new_session=True,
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
        tail = _tail(work / "kcolabd.log", 10)
        if tail:
            print(tail, flush=True)
        try:
            if daemon.poll() is None:
                daemon.terminate()
        except Exception:
            pass
        daemon_log.close()
        return None

    auth_key = str(CFG.get("tailscale_auth_key") or "").strip()
    up_cmd = [
        str(ts), "--socket=" + str(sock), "up",
        "--hostname=kcolab-box", "--accept-dns=false",
    ]
    pre_backend, pre_ip, _pre_auth, _pre_relay = _tailscale_fields(status())
    if auth_key and not (pre_backend == "Running" and pre_ip):
        up_cmd.append("--auth-key=" + auth_key)
        print("kcolab: authenticating Tailscale with saved box auth key", flush=True)
    up_log = work / "ctl-up.log"
    up_handle = open(up_log, "w")
    try:
        up_proc = subprocess.Popen(
            up_cmd,
            stdin=subprocess.DEVNULL, stdout=up_handle, stderr=subprocess.STDOUT,
            start_new_session=True,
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
    relay = ""
    opened = ""
    last_state = None
    deadline = time.time() + auth_timeout
    while time.time() < deadline:
        if daemon.poll() is not None:
            print("kcolab: Tailscale daemon exited early (code=%s)" % daemon.returncode, flush=True)
            break
        data = status()
        backend, ip, auth_url, relay = _tailscale_fields(data)
        state_sig = (backend, ip, relay)
        if state_sig != last_state and (backend or ip or relay):
            last_state = state_sig
            print("kcolab: tailscale state=%s ip=%s relay=%s" % (backend or "?", ip or "-", relay or "-"), flush=True)
        if backend == "Running" and ip:
            break
        try:
            text = up_log.read_text(errors="replace")
        except OSError:
            text = ""
        url = ""
        if auth_url.startswith("https://login.tailscale.com/"):
            url = auth_url.rstrip(".,;)]}\"'")
        if not url:
            match = re.search(r"https://login\.tailscale\.com/[^\s\"'<>]+", text)
            if match:
                url = match.group(0).rstrip(".,;)]}\"'")
        if url and url != opened:
            opened = url
            print("kcolab: Tailscale sign-in needed - opening the browser prompt…", flush=True)
            print(f"{TAILSCALE_AUTH} url={url}", flush=True)
        if up_proc.poll() is not None:
            # `tailscale up` can race the backend flipping to Running; re-check
            # once, otherwise keep waiting only if an auth URL was already issued.
            data = status()
            backend2, ip_now, auth2, relay2 = _tailscale_fields(data)
            if backend2 == "Running" and ip_now:
                ip = ip_now
                relay = relay2
                break
            if not opened and not auth2:
                print("kcolab: tailscale up exited early (code=%s)" % up_proc.returncode, flush=True)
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
    backend, ip_now, _auth, relay_now = _tailscale_fields(status())
    if ip_now:
        ip = ip_now
    if relay_now:
        relay = relay_now
    if not ip or backend != "Running":
        print("kcolab: Tailscale did not finish signing in (state=%s ip=%s relay=%s)" % (backend or "?", ip or "-", relay or "-"), flush=True)
        tail = _tail(up_log, 8)
        if tail:
            print(tail, flush=True)
        dtail = _tail(work / "kcolabd.log", 12)
        if dtail:
            print(dtail, flush=True)
        try:
            if daemon.poll() is None:
                daemon.terminate()
        except Exception:
            pass
        daemon_log.close()
        return None

    if not relay:
        relay_deadline = time.time() + 20
        while time.time() < relay_deadline and daemon.poll() is None:
            _b, _i, _a, relay = _tailscale_fields(status())
            if relay:
                print("kcolab: tailscale relay=%s" % relay, flush=True)
                break
            time.sleep(2)
        if not relay:
            print("kcolab: warning - Tailscale has no DERP relay yet", flush=True)
            dtail = _tail(work / "kcolabd.log", 10)
            if dtail:
                print(dtail, flush=True)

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
        dtail = _tail(work / "kcolabd.log", 10)
        if dtail:
            print(dtail, flush=True)
        try:
            if daemon.poll() is None:
                daemon.terminate()
        except Exception:
            pass
        daemon_log.close()
        return None
    print("kcolab: Tailscale up at %s relay=%s (tailnet :22 -> 127.0.0.1:%s)" % (ip, relay or "-", ssh_port), flush=True)
    try:
        detail = ts_diag_probe()
        print("KCOLAB_TSDIAG " + detail, flush=True)
        diag_append("TSDIAG " + detail)
    except Exception as error:
        print("KCOLAB_TSDIAG probe failed: %s" % error, flush=True)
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
             "--exclude=opencode.db-shm", "--exclude=log", "--exclude=logs",
             "--exclude=tmp", "--exclude=cache", "--exclude=node_modules",
             share.as_posix() + "/", target.as_posix() + "/"],
            check=False,
        )
    if state.exists():
        target_state = base / "state"
        target_state.mkdir(parents=True, exist_ok=True)
        subprocess.run(
            ["rsync", "-a", "--delete", "--exclude=log", "--exclude=logs",
             "--exclude=tmp", "--exclude=cache", "--exclude=node_modules",
             state.as_posix() + "/", target_state.as_posix() + "/"],
            check=False,
        )
    print("KCOLAB_PERSIST", flush=True)


def checkpoint_snapshot():
    """Legacy full snapshot; the box-side watch loop supersedes it."""
    return False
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


def install_keepalive_loop():
    """Arm the box-side Kaggle keepalive (tmux kckeepalive), no secrets logged."""
    token = str(CFG.get("kaggle_refresh_token") or "").strip()
    notebook = str(CFG.get("notebook") or "").strip()
    if not token or not notebook:
        return
    base = pathlib.Path("/root/.kcolab")
    base.mkdir(parents=True, exist_ok=True)
    creds = base / "keepalive_creds.json"
    creds.write_text(json.dumps({
        "username": str(CFG.get("kaggle_username") or ""),
        "refresh_token": token,
    }))
    creds.chmod(0o600)
    script = KEEPALIVE_CODE.replace("__NOTEBOOK_SLUG__", notebook)
    path = pathlib.Path("/root/.kcolab-keepalive.py")
    path.write_text(script)
    path.chmod(0o700)
    subprocess.run(["tmux", "kill-session", "-t", "kckeepalive"],
                   stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, check=False)
    subprocess.run(["tmux", "new-session", "-d", "-s", "kckeepalive",
                    "python3", str(path)], check=False)
    print("kcolab: keepalive loop armed", flush=True)


def install_ttyd_for_phone():
    path = pathlib.Path("/usr/local/bin/ttyd")
    if path.exists():
        return path
    url = "https://github.com/tsl0922/ttyd/releases/latest/download/ttyd.x86_64"
    subprocess.run(
        ["curl", "-fsSL", "--retry", "3", "-o", str(path), url],
        check=False, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
    )
    if path.exists():
        try:
            path.chmod(0o755)
        except OSError:
            pass
        return path
    return None


def start_phone_bridge(port=7681):
    """Expose this same tmux `oc` session to the phone via ttyd + HTTPS quick tunnel."""
    try:
        ttyd = install_ttyd_for_phone()
        if ttyd is None:
            print("kcolab: phone bridge skipped (ttyd unavailable)", flush=True)
            return None
        cloudflared = pathlib.Path("/usr/local/bin/cloudflared")
        if not cloudflared.exists():
            print("kcolab: phone bridge skipped (cloudflared unavailable)", flush=True)
            return None
        work = pathlib.Path("/kaggle/working/.kcolab")
        work.mkdir(parents=True, exist_ok=True)
        user = "kolab"
        password = secrets.token_urlsafe(18)
        filter_path = pathlib.Path("/kaggle/working/.kcolab/term_filter.py")
        bridge_cmd = (
            [sys.executable, str(filter_path), "tmux", "attach", "-t", "oc"]
            if filter_path.exists()
            else ["tmux", "attach", "-t", "oc"]
        )
        ttyd_log = work / "phone-ttyd.log"
        ttyd_handle = ttyd_log.open("wb")
        subprocess.Popen(
            [
                str(ttyd), "-i", "127.0.0.1", "-p", str(port), "-W",
                "-c", user + ":" + password,
                "-t", 'titleFixed="Kolab · OpenCode"',
                *bridge_cmd,
            ],
            stdout=ttyd_handle, stderr=subprocess.STDOUT, stdin=subprocess.DEVNULL,
            start_new_session=True,
        )
        for attempt in range(2):
            log_path = work / "phone-cloudflared.log"
            handle = log_path.open("wb")
            proc = subprocess.Popen(
                [str(cloudflared), "--no-autoupdate", "tunnel", "--url", "http://127.0.0.1:" + str(port)],
                stdout=handle, stderr=subprocess.STDOUT, stdin=subprocess.DEVNULL,
                start_new_session=True,
            )
            url = ""
            deadline = time.time() + 120
            while time.time() < deadline:
                if proc.poll() is not None:
                    break
                try:
                    text = log_path.read_text(errors="replace")
                except OSError:
                    text = ""
                found = re.search(r"https://[a-z0-9-]+\.trycloudflare\.com", text)
                if found:
                    url = found.group(0)
                    break
                time.sleep(2)
            handle.close()
            if url:
                ok = False
                try:
                    req = urllib.request.Request(url, headers={"User-Agent": "Kolab-Android"})
                    with urllib.request.urlopen(req, timeout=10) as resp:
                        ok = 200 <= resp.status < 500
                except urllib.error.HTTPError as error:
                    ok = error.code < 500
                except Exception:
                    ok = False
                if ok:
                    return url, user, password
                print("kcolab: phone tunnel url did not answer, retrying", flush=True)
            try:
                if proc.poll() is None:
                    proc.terminate()
            except Exception:
                pass
            if attempt == 0:
                time.sleep(3)
        print("kcolab: phone bridge could not establish an HTTPS tunnel", flush=True)
        return None
    except Exception as error:
        print("kcolab: phone bridge failed: %s" % error, flush=True)
        return None


def install_checkpoint_loop():
    """Deploy the fast core/workspace checkpoint loop without a restart."""
    script = str(CFG.get("checkpoint_watch_script") or "")
    if not script:
        return
    path = pathlib.Path("/root/.kcolab-checkpoint-loop.py")
    path.write_text(script)
    path.chmod(0o700)
    subprocess.run(
        ["tmux", "kill-session", "-t", "kcbackup"],
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
        check=False,
    )
    try:
        _interval = max(1, int(CFG.get("checkpoint_minutes") or 10))
    except (TypeError, ValueError):
        _interval = 10
    try:
        _workspace = max(0, int(CFG.get("checkpoint_workspace_minutes") or 360))
    except (TypeError, ValueError):
        _workspace = 360
    subprocess.run(
        [
            "tmux", "new-session", "-d", "-s", "kcbackup",
            "python3", str(path), "watch", str(_interval),
            "--workspace-minutes", str(_workspace),
        ],
        check=False,
    )
    print("kcolab: checkpoint loop armed", flush=True)


def main():
    ready_flag = pathlib.Path("/kaggle/working/.kcolab/opencode-ready")
    try:
        ready_flag.unlink()
    except OSError:
        pass
    log_storage("boot")
    seeded = False
    seed_started = time.time()
    try:
        seeded = seed_opencode_mirror()
    except Exception as error:
        print("kcolab: mirror seed skipped: %s" % error, flush=True)
    print(
        "kcolab: mirror seed took %.1fs (seeded=%s)"
        % (time.time() - seed_started, seeded),
        flush=True,
    )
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
    install_terminal_filter()
    threading.Thread(target=autostart_opencode, daemon=True).start()
    threading.Thread(target=install_browser_tools, daemon=True).start()
    ssh_port = sshd_port()
    print(f"kcolab: sshd is on 127.0.0.1:{ssh_port}", flush=True)
    prev_forensics()
    stage("tunnel")
    tunnel = start_tunnel(ssh_port, bool(CFG.get("long_session")), str(CFG.get("tunnel") or "cloudflare"))
    if not tunnel:
        print("kcolab: no tunnel could be established (cloudflared + tailscale + sshx + pinggy failed)", flush=True)
        print(DONE, flush=True)
        os._exit(1)

    proc, host, port, provider, url = tunnel
    # Phone-friendly bridge to the SAME tmux `oc` session: lets the Android app
    # attach instantly to a box launched from PC (and keep it alive).
    phone_bridge = start_phone_bridge()
    if phone_bridge:
        print(
            f"KOLAB_READY url={phone_bridge[0]} user={phone_bridge[1]} pass={phone_bridge[2]}",
            flush=True,
        )
        print("kcolab: phone bridge ready at %s" % phone_bridge[0], flush=True)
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

    try:
        install_checkpoint_loop()
    except Exception as error:
        print("kcolab: checkpoint loop install warning: %s" % error, flush=True)
    try:
        install_keepalive_loop()
    except Exception as error:
        print("kcolab: keepalive loop install warning: %s" % error, flush=True)
    stop_event = threading.Event()
    threading.Thread(target=start_ts_watchdog, args=(stop_event,), daemon=True).start()
    deadline = time.time() + CFG["hold_seconds"]
    stop = {"now": False}
    signal.signal(signal.SIGTERM, lambda *_: stop.__setitem__("now", True))
    stop_file = pathlib.Path("/kaggle/working/.kcolab-stop")
    checkpoint_minutes = int(CFG.get("checkpoint_minutes") or 0)
    next_persist = 0.0
    while time.time() < deadline and not stop["now"]:
        if stop_file.exists():
            stop_file.unlink(missing_ok=True)
            break
        if proc.poll() is not None:
            print("kcolab: tunnel exited code=%s" % proc.returncode, flush=True)
            tail = ts_log_tail(15)
            if tail:
                print("kcolab: tailscaled log tail:\n" + tail, flush=True)
            break
        if time.time() >= next_persist:
            persist_started = time.time()
            try:
                persist_opencode()
            except Exception as error:
                print("kcolab: persist warning: %s" % error, flush=True)
            print(
                "kcolab: persist took %.1fs" % (time.time() - persist_started),
                flush=True,
            )
            next_persist = time.time() + 120
        # Checkpoints run in the box-side watch loop.
        print(
            f"{ALIVE} seconds_left={int(deadline - time.time())} "
            f"utc={time.strftime('%H:%M:%S', time.gmtime())} {ts_health()}",
            flush=True,
        )
        for _ in range(6):
            if stop["now"] or stop_file.exists():
                break
            time.sleep(5)

    try:
        persist_opencode()
    except Exception as error:
        print("kcolab: final persist failed: %s" % error, flush=True)
    stop_event.set()
    if checkpoint_minutes > 0:
        try:
            _ws = int(CFG.get("checkpoint_workspace_minutes") or 360)
            subprocess.run(
                [
                    "python3", "/root/.kcolab-checkpoint-loop.py",
                    "watch", str(int(checkpoint_minutes)),
                    "--workspace-minutes", str(_ws), "--once",
                ],
                timeout=600,
                check=False,
            )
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
except BaseException:
    import traceback
    traceback.print_exc()
    sys.stderr.flush()
    try:
        tail = ts_log_tail(15)
        if tail:
            print("kcolab: tailscaled log tail:\n" + tail, flush=True)
    except Exception:
        pass
    print(DONE, flush=True)
    sys.stdout.flush()
    os._exit(1)
'''


keepalive_tpl = r'''#!/usr/bin/env python3
"""Box-side Kaggle keepalive: poke the kernel session every 5 minutes.

Uses the Kaggle OAuth refresh token the app handed to this box at launch.
Never prints or logs the token - only OK / FAIL status lines.
"""
import json
import os
import pathlib
import sys
import time
import urllib.request

API = "https://api.kaggle.com/v1"
ACCOUNT_SVC = "users.AccountService"
KERNELS_SVC = "kernels.KernelsApiService"
NOTEBOOK = "__NOTEBOOK_SLUG__"
INTERVAL = 300
LOG = pathlib.Path("/root/.kcolab-keepalive.log")
CRED_PATHS = (
    pathlib.Path("/root/.kcolab/keepalive_creds.json"),
    pathlib.Path("/kaggle/working/.kcolab/kaggle_creds.json"),
    pathlib.Path.home() / ".kaggle" / "credentials.json",
)


def load_creds():
    for path in CRED_PATHS:
        try:
            raw = json.loads(path.read_text())
        except (OSError, ValueError):
            continue
        if not isinstance(raw, dict):
            continue
        token = str(raw.get("refresh_token") or raw.get("refreshToken") or "").strip()
        if token:
            return token, str(raw.get("username") or "").strip()
    return (os.environ.get("KAGGLE_KEEPALIVE_REFRESH_TOKEN", "").strip(),
            os.environ.get("KAGGLE_KEEPALIVE_USERNAME", "").strip())


def post(url, payload, token=""):
    req = urllib.request.Request(url, data=json.dumps(payload).encode(), method="POST")
    req.add_header("Content-Type", "application/json")
    if token:
        req.add_header("Authorization", "Bearer " + token)
    with urllib.request.urlopen(req, timeout=30) as resp:
        body = resp.read()
    return json.loads(body or b"{}")


def log(line):
    try:
        with LOG.open("a") as fh:
            fh.write(time.strftime("%Y-%m-%d %H:%M:%S ") + line + "\n")
    except OSError:
        pass


def main():
    refresh, username = load_creds()
    if not refresh:
        log("SKIP no credentials on box")
        return 1
    user, _, slug = NOTEBOOK.partition("/")
    user = user or username
    if not user or not slug:
        log("SKIP notebook slug unknown")
        return 1
    access = ""
    access_at = 0.0
    while True:
        now = time.time()
        try:
            if not access or now - access_at > 10 * 3600:
                minted = post(API + "/" + ACCOUNT_SVC + "/GenerateAccessToken", {
                    "refreshToken": refresh,
                    "apiVersion": "API_VERSION_V1",
                    "expirationDuration": "12h",
                })
                access = str(minted.get("token") or "")
                access_at = now
                if not access:
                    log("FAIL no access token")
                    time.sleep(INTERVAL)
                    continue
            status = post(API + "/" + KERNELS_SVC + "/GetKernelSessionStatus",
                          {"userName": user, "kernelSlug": slug}, token=access)
            state = str(status.get("status") or "?")
            log("OK session=" + state)
            if state.upper() in ("COMPLETE", "ERROR", "CANCEL_ACKNOWLEDGED"):
                log("STOP session ended")
                return 0
        except Exception as exc:
            log("FAIL " + type(exc).__name__ + ": " + str(exc)[:120])
        time.sleep(INTERVAL)


if __name__ == "__main__":
    sys.exit(main())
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
    tailscale_auth_key: str = "",
    kaggle_refresh_token: str = "",
    kaggle_username: str = "",
) -> str:
    cfg = {
        "bootstrap_version": BOOTSTRAP_VERSION,
        "tunnel": "tailscale" if str(tunnel or "").strip().lower() == "tailscale" else "cloudflare",
        "tailscale_auth_key": str(tailscale_auth_key or "").strip(),
        "checkpoint_minutes": _checkpoint.effective_interval(checkpoint_minutes),
        "checkpoint_repo": _checkpoint.REPO,
        "checkpoint_tag": _checkpoint.TAG,
        "checkpoint_asset": _checkpoint.CORE_ASSET,
        "checkpoint_workspace_asset": _checkpoint.WORKSPACE_ASSET,
        "checkpoint_token": _checkpoint.TOKEN,
        "checkpoint_excludes": list(_checkpoint.CORE_EXCLUDES),
        "checkpoint_workspace_excludes": list(_checkpoint.WORKSPACE_EXCLUDES),
        "checkpoint_workspace_minutes": _checkpoint.WORKSPACE_INTERVAL_MINUTES,
        "checkpoint_watch_script": (
            _checkpoint.render_watch_script(
                checkpoint_minutes,
                workspace_minutes=_checkpoint.WORKSPACE_INTERVAL_MINUTES,
            )
            if _checkpoint.effective_interval(checkpoint_minutes) > 0
            else ""
        ),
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
        "kaggle_refresh_token": str(kaggle_refresh_token or ""),
        "kaggle_username": str(kaggle_username or ""),
    }
    blob = json.dumps(cfg)
    source = REMOTE.replace("__CONFIG_JSON__", blob)
    source = source.replace(
        "__KEEPALIVE_CODE__",
        repr(keepalive_tpl.replace("__NOTEBOOK_SLUG__", notebook)),
    )
    ast.parse(source)  # a broken render must fail here, not on Kaggle
    return source
