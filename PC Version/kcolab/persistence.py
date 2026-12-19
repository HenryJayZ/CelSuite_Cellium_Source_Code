"""Restore the previous notebook output and persist OpenCode chats.

Kaggle saves ``/kaggle/working`` as the notebook version output when a run
ends (20 GB max). This module downloads that output, straight from the signed
URLs, into the new box before OpenCode starts. OpenCode's data directory is
mirrored into ``/kaggle/working/.kcolab/opencode-data`` (``auth.json`` excluded)
so chats survive across sessions too.
"""

from __future__ import annotations

import json
import shlex
import subprocess
from pathlib import PurePosixPath
from typing import Callable

from . import api
from .errors import KcolabError

#: Files that belong to the *current* session and must never be overwritten.
SKIP_RESTORE = {
    ".kcolab/opencode-ready",
    ".kcolab/cloudflared.log",
    ".kcolab/pinggy.log",
    ".kcolab/sshx.log",
}
#: Regenerable directories that made previous-version restore slow and huge.
SKIP_PREFIXES = (
    ".kcolab/pw-browsers/",
    ".kcolab/cache/",
    ".kcolab/apt/",
    ".virtual_documents/",
)
SKIP_PARTS = {"__pycache__", ".pytest_cache", ".mypy_cache", ".ipynb_checkpoints"}

RESTORE_SCRIPT = r'''import concurrent.futures, json, pathlib, urllib.request

plan = json.load(open("/tmp/kcolab_restore.json"))
root = pathlib.Path("/kaggle/working")


def fetch_one(item):
    name = str(item.get("name") or "")
    url = str(item.get("url") or "")
    if not name or not url:
        return (name, "bad item")
    parts = pathlib.PurePosixPath(name).parts
    if name.startswith("/") or ".." in parts:
        return (name, "unsafe path")
    target = root / name
    target.parent.mkdir(parents=True, exist_ok=True)
    last_error = ""
    for attempt in range(2):
        try:
            with urllib.request.urlopen(url, timeout=90) as src, target.open("wb") as dst:
                while True:
                    chunk = src.read(1 << 20)
                    if not chunk:
                        break
                    dst.write(chunk)
            return (name, "")
        except Exception as error:
            last_error = str(error)
    return (name, last_error)


workers = min(8, max(1, len(plan)))
done = 0
failed = 0
with concurrent.futures.ThreadPoolExecutor(max_workers=workers) as pool:
    for name, error in pool.map(fetch_one, plan):
        if error:
            failed += 1
            print("RESTORE_FAIL", name, error, flush=True)
        else:
            done += 1
print("KCOLAB_RESTORE_OK", done, failed, flush=True)
'''

SEED_SCRIPT = r'''import os, pathlib, shlex, shutil, sqlite3, subprocess, time

share_src = pathlib.Path("/kaggle/working/.kcolab/opencode-data/share")
state_src = pathlib.Path("/kaggle/working/.kcolab/opencode-data/state")
share_dst = pathlib.Path("/root/.local/share/opencode")
state_dst = pathlib.Path("/root/.local/state/opencode")
share_dst.mkdir(parents=True, exist_ok=True)
state_dst.mkdir(parents=True, exist_ok=True)
ready = pathlib.Path("/kaggle/working/.kcolab/opencode-ready")


def session_count(path):
    if not path.exists():
        return 0
    try:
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


def last_session_id():
    path = share_dst / "opencode.db"
    if not path.exists():
        return ""
    try:
        con = sqlite3.connect("file:%s?mode=ro" % path, uri=True, timeout=8)
        try:
            row = con.execute("select id from session_v2 order by time_updated desc limit 1").fetchone()
            return row[0] if row else ""
        finally:
            con.close()
    except (sqlite3.Error, OSError):
        return ""


had_oc = subprocess.run(["tmux", "has-session", "-t", "oc"],
                        stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL).returncode == 0
subprocess.run(["tmux", "kill-session", "-t", "oc"],
               stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
for signal_name in ("-TERM", "-KILL"):
    subprocess.run(["pkill", signal_name, "-f", "/root/.opencode/bin/opencode"],
                   stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    time.sleep(0.5)
    alive = subprocess.run(["pgrep", "-f", "/root/.opencode/bin/opencode"],
                           stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL).returncode == 0
    if not alive:
        break
time.sleep(0.3)

dst_db = share_dst / "opencode.db"
src_db = share_src / "opencode.db"
if dst_db.exists():
    try:
        con = sqlite3.connect(str(dst_db), timeout=8)
        try:
            con.execute("PRAGMA wal_checkpoint(TRUNCATE)")
        finally:
            con.close()
    except sqlite3.Error:
        pass

mirror_db_ok = src_db.exists() and session_count(src_db) > 0
if mirror_db_ok and session_count(dst_db) == 0:
    tmp_db = share_dst / ".opencode.db.seed"
    try:
        src = sqlite3.connect(str(src_db), timeout=10)
        try:
            dst = sqlite3.connect(str(tmp_db), timeout=10)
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
        os.replace(tmp_db, dst_db)
        print("KCOLAB_SEED_DB replaced", flush=True)
    except (sqlite3.Error, OSError) as error:
        print("KCOLAB_SEED_DB failed:", error, flush=True)
        try:
            tmp_db.unlink()
        except OSError:
            pass
else:
    print("KCOLAB_SEED_DB kept-root mirror_sessions=%d" % session_count(src_db), flush=True)

if share_src.exists():
    subprocess.run(
        ["rsync", "-a", "--exclude=auth.json", "--exclude=opencode.db",
         "--exclude=opencode.db-wal", "--exclude=opencode.db-shm",
         str(share_src) + "/", str(share_dst) + "/"],
        check=False,
    )
if state_src.exists():
    subprocess.run(["rsync", "-a", str(state_src) + "/", str(state_dst) + "/"], check=False)

ready.touch()
if had_oc and pathlib.Path("/root/.opencode/bin/opencode").exists():
    inner = ("cd /kaggle/working && TERM=xterm-256color COLORTERM=truecolor "
             "/root/.opencode/bin/opencode")
    sid = last_session_id()
    if sid:
        inner += " --session " + shlex.quote(sid)
    subprocess.run(["tmux", "new-session", "-d", "-s", "oc", inner], check=False)
print("KCOLAB_SEED_OK", flush=True)
'''


def _ssh(
    alias: str,
    command: str,
    *,
    data: bytes | None = None,
    timeout: int = 900,
) -> str:
    try:
        proc = subprocess.run(
            [
                "ssh",
                "-o",
                "BatchMode=yes",
                "-o",
                "ConnectTimeout=15",
                alias,
                command,
            ],
            input=data,
            capture_output=True,
            timeout=timeout,
        )
    except (OSError, subprocess.SubprocessError) as error:
        raise KcolabError(f"Remote restore connection failed: {error}") from error
    if proc.returncode != 0:
        detail = (proc.stderr or b"").decode("utf-8", "replace").strip()[-240:]
        raise KcolabError(f"Remote restore failed: {detail or 'no output'}")
    return (proc.stdout or b"").decode("utf-8", "replace")


def _write(alias: str, path: str, data: bytes) -> None:
    _ssh(alias, f"cat > {shlex.quote(path)}", data=data, timeout=60)


def _restorable(files: list[dict]) -> list[dict]:
    items: list[dict] = []
    for item in files:
        name = item["name"]
        if name in SKIP_RESTORE:
            continue
        if name.endswith("/auth.json") and ".kcolab/opencode-data" in name:
            continue
        if any(name == prefix.rstrip("/") or name.startswith(prefix) for prefix in SKIP_PREFIXES):
            continue
        parts = PurePosixPath(name).parts
        if not parts or name.startswith("/") or ".." in parts:
            continue
        if any(part in SKIP_PARTS for part in parts):
            continue
        items.append(item)
    return items


def find_previous(
    creds: api.Creds,
    slug: str,
    before: int,
    *,
    max_versions: int = 5,
) -> tuple[str, list[dict]]:
    """Newest version below ``before`` that actually saved restorable files."""
    if before <= 0:
        return "", []
    for number in range(before, max(0, before - max_versions), -1):
        label = f"v{number}"
        try:
            files = api.session_output(creds, slug, label)
        except api.KaggleError as error:
            if error.status in {403, 404}:
                continue
            raise
        items = _restorable(files)
        if items:
            return label, items
    return "", []


def restore_previous(
    creds: api.Creds,
    slug: str,
    before: int,
    alias: str,
    on_log: Callable[[str], None],
) -> int:
    label, files = find_previous(creds, slug, before)
    if not label:
        on_log("No previous Kaggle version output to restore.")
        return 0

    items: list[dict] = []
    for item in _restorable(files):
        name = item["name"]
        items.append({"name": name, "url": item["url"]})

    if not items:
        on_log(f"{label} has no restorable files.")
        return 0

    on_log(f"Restoring {len(items)} files from {label} into /kaggle/working…")
    _write(alias, "/tmp/kcolab_restore.py", RESTORE_SCRIPT.encode("utf-8"))
    _write(alias, "/tmp/kcolab_restore.json", json.dumps(items).encode("utf-8"))
    output = _ssh(alias, "python3 /tmp/kcolab_restore.py", timeout=900)
    if "KCOLAB_RESTORE_OK" not in output:
        raise KcolabError("Previous session restore did not finish.", output[-240:])
    on_log(f"Restored {label}: {len(items)} files (plus OpenCode chats).")
    return len(items)


def seed_opencode(alias: str, on_log: Callable[[str], None]) -> None:
    """Copy persisted OpenCode data into /root and arm background backups."""
    _write(alias, "/tmp/kcolab_seed.py", SEED_SCRIPT.encode("utf-8"))
    output = _ssh(alias, "python3 /tmp/kcolab_seed.py", timeout=120)
    if "KCOLAB_SEED_OK" not in output:
        raise KcolabError("Could not seed OpenCode data.", output[-240:])
    on_log("OpenCode chats/state seeded; persistence armed.")
