"""Durable /kaggle/working snapshots through a private GitHub release.

Kaggle's "Variables and Files" persistence carries a working directory across
interactive sessions, but it is not a backup: switching versions or losing a
session can start the box empty. This module tars the small, real data
(project files, uploads, OpenCode chats) and uploads it *from the box*, so a
checkpoint never touches the user's metered connection.

The same box-side loop is embedded in the generated bootstrap cell so backups
keep running while CelStudio is asleep/closed. ``install_watch`` deploys the
standalone loop onto an already-running box without restarting it.
"""

from __future__ import annotations

import json
import re
import shlex
import subprocess
from typing import Callable

from .errors import KcolabError

REPO = "HenryJayZ/kcolab-chats-backup"
TAG = "kcolab-checkpoints"
#: v2 keeps the repaired format isolated from older running CelStudio instances.
ASSET = "kcolab-checkpoint-v2.tar.gz"
ARCHIVE = f"/tmp/{ASSET}"
TOKEN = "/root/.config/kcolab/github_token"
WORK_DIR = "/kaggle/working"
MIRROR_DB = f"{WORK_DIR}/.kcolab/opencode-data/share/opencode.db"
LOCK_PATH = "/tmp/kcolab-checkpoint.lock"
MAX_INTERVAL_MINUTES = 10
WATCH_SCRIPT_PATH = "/root/.kcolab-checkpoint-loop.py"
WATCH_LOG = "/root/.kcolab-checkpoint.log"

#: Regenerable and huge; a checkpoint is for user data, not caches.
EXCLUDES = (
    ".kcolab/pw-browsers",
    ".kcolab/cache",
    ".kcolab/apt",
    ".kcolab/opencode-ready",
    ".virtual_documents",
)


def effective_interval(minutes: int | str | None) -> int:
    """Checkpoint cadence in minutes; enabled checkpoints land at least every 10 min."""
    try:
        value = int(minutes or 0)
    except (TypeError, ValueError):
        return 0
    if value <= 0:
        return 0
    return min(value, MAX_INTERVAL_MINUTES)


def _ssh(
    alias: str,
    command: str,
    timeout: int = 300,
    *,
    data: bytes | None = None,
) -> str:
    try:
        proc = subprocess.run(
            ["ssh", "-o", "BatchMode=yes", "-o", "ConnectTimeout=15", alias, command],
            input=data,
            capture_output=True,
            timeout=timeout,
        )
    except (OSError, subprocess.SubprocessError) as error:
        raise KcolabError(f"Checkpoint connection failed: {error}") from error
    output = (proc.stdout or b"").decode("utf-8", "replace")
    if proc.returncode != 0:
        detail = (proc.stderr or b"").decode("utf-8", "replace").strip()[-300:]
        raise KcolabError("Checkpoint command failed.", detail or output[-300:])
    return output


def _exclude_args() -> str:
    return " ".join(f"--exclude={shlex.quote(item)}" for item in EXCLUDES)


def _chat_count_command(path: str | None = None) -> str:
    """Small remote Python snippet that prints the OpenCode session count."""
    target = MIRROR_DB if path is None else path
    return f"""python3 - <<'PY'
import sqlite3
path = {json.dumps(target)}
count = 0
try:
    con = sqlite3.connect("file:%s?mode=ro" % path, uri=True, timeout=8)
    try:
        for table in ("session_v2", "session"):
            try:
                row = con.execute("select count(*) from " + table).fetchone()
                count = int(row[0]) if row else 0
                break
            except sqlite3.Error:
                continue
    finally:
        con.close()
except Exception:
    count = 0
print(count)
PY"""


def snapshot(alias: str, on_log: Callable[[str], None] | None = None) -> dict:
    """Tar the working directory on the box and upload it to GitHub.

    Empty boxes never overwrite an existing good backup. The upload runs on
    the box's own connection (zero metered PC traffic) and shares a lock with
    the autonomous box-side loop.
    """
    say = on_log or (lambda _message: None)
    token = shlex.quote(TOKEN)
    archive = shlex.quote(ARCHIVE)
    work = shlex.quote(WORK_DIR)
    lock = shlex.quote(LOCK_PATH)
    count_cmd = _chat_count_command()
    command = f"""
set -e
if [ ! -s {token} ]; then echo KCOLAB_BACKUP_NO_TOKEN; exit 0; fi
export GH_TOKEN=$(cat {token})
exec 9>{lock}
if command -v flock >/dev/null 2>&1; then
  if ! flock -w 120 9; then echo KCOLAB_BACKUP_BUSY; exit 0; fi
fi
chats=$({count_cmd})
if [ "$chats" -le 0 ]; then
  if gh release view {TAG} -R {REPO} --json assets --jq '.assets[] | select(.name == "{ASSET}") | .name' 2>/dev/null | grep -q .; then
    echo KCOLAB_BACKUP_EMPTY_SKIPPED
    exit 0
  fi
fi
cd {work}
tar czf {archive} {_exclude_args()} . 2>/dev/null || true
test -s {archive}
if ! gh release view {TAG} -R {REPO} >/dev/null 2>&1; then
  gh release create {TAG} -R {REPO} --title "KColab checkpoints" \
    --notes "Automatic /kaggle/working snapshots" >/dev/null
fi
gh release upload {TAG} {archive} -R {REPO} --clobber >/dev/null
bytes=$(wc -c < {archive})
echo "KCOLAB_BACKUP_OK $bytes"
"""
    output = _ssh(alias, command, timeout=300)
    if "KCOLAB_BACKUP_NO_TOKEN" in output:
        raise KcolabError("The box has no GitHub token, so the checkpoint was skipped.")
    if "KCOLAB_BACKUP_EMPTY_SKIPPED" in output:
        reason = "no OpenCode chats on the box yet"
        say("Checkpoint skipped: no OpenCode chats yet (existing backup kept).")
        return {"ok": True, "skipped": True, "bytes": 0, "reason": reason}
    if "KCOLAB_BACKUP_BUSY" in output:
        reason = "another checkpoint upload is still running"
        say("Checkpoint skipped: another box-side upload is still running.")
        return {"ok": True, "skipped": True, "bytes": 0, "reason": reason}
    match = re.search(r"KCOLAB_BACKUP_OK (\d+)", output)
    if not match:
        raise KcolabError("The checkpoint upload did not finish.", output[-300:])
    size = int(match.group(1))
    say(
        f"Checkpoint uploaded from the box ({size / 1_000_000:.1f} MB) "
        "— zero metered traffic."
    )
    return {"ok": True, "bytes": size}


def restore(
    alias: str,
    on_log: Callable[[str], None] | None = None,
    target: str = WORK_DIR,
) -> int:
    """Download and extract the newest checkpoint if it has real chats.

    Returns 1 only when the extracted archive contains at least one OpenCode
    session; an empty/stale archive never counts as a successful restore.
    """
    say = on_log or (lambda _message: None)
    quoted = shlex.quote(target)
    token = shlex.quote(TOKEN)
    archive = shlex.quote(ARCHIVE)
    archive_dir = shlex.quote(ARCHIVE.rsplit("/", 1)[0] or "/tmp")
    lock = shlex.quote(LOCK_PATH)
    target_db = f"{target.rstrip('/')}/.kcolab/opencode-data/share/opencode.db"
    sessions_cmd = _chat_count_command(target_db)
    command = f"""
set -e
if [ ! -s {token} ]; then echo KCOLAB_BACKUP_NO_TOKEN; exit 0; fi
export GH_TOKEN=$(cat {token})
if ! gh release view {TAG} -R {REPO} >/dev/null 2>&1; then
  echo KCOLAB_BACKUP_NONE; exit 0
fi
exec 9>{lock}
if command -v flock >/dev/null 2>&1; then
  if ! flock -w 120 9; then echo KCOLAB_BACKUP_BUSY; exit 0; fi
fi
if ! gh release download {TAG} -R {REPO} -p {ASSET} -D {archive_dir} --clobber >/dev/null 2>&1; then
  echo KCOLAB_BACKUP_NONE; exit 0
fi
mkdir -p {quoted}
tar xzf {archive} -C {quoted}
rm -f {quoted}/.kcolab/opencode-ready
sessions=$({sessions_cmd})
if [ "$sessions" -gt 0 ]; then
  echo "KCOLAB_BACKUP_RESTORED $sessions"
else
  echo KCOLAB_BACKUP_EMPTY
fi
"""
    output = _ssh(alias, command, timeout=300)
    if "KCOLAB_BACKUP_NO_TOKEN" in output:
        raise KcolabError("The box has no GitHub token, so the checkpoint was skipped.")
    if "KCOLAB_BACKUP_NONE" in output:
        say("No GitHub checkpoint exists yet.")
        return 0
    if "KCOLAB_BACKUP_BUSY" in output:
        say("Checkpoint restore skipped: a box-side upload is busy.")
        return 0
    match = re.search(r"KCOLAB_BACKUP_RESTORED\s+(\d+)", output)
    if not match:
        if "KCOLAB_BACKUP_EMPTY" in output:
            say("The GitHub checkpoint downloaded but contained no OpenCode chats.")
        else:
            say("The GitHub checkpoint downloaded but contained no OpenCode data.")
        return 0
    sessions = int(match.group(1))
    say(
        f"Restored the newest GitHub checkpoint into {target} "
        f"({sessions} chat{'s' if sessions != 1 else ''})."
    )
    return 1


WATCH_SCRIPT = r'''#!/usr/bin/env python3
# KColab box-side zero-metered checkpoint loop — generated, do not edit.
import fcntl, os, pathlib, sqlite3, subprocess, time, traceback

MINUTES = __MINUTES__
REPO = __REPO__
TAG = __TAG__
ASSET = __ASSET__
TOKEN = pathlib.Path(__TOKEN__)
WORK = pathlib.Path(__WORK__)
EXCLUDES = __EXCLUDES__
ARCHIVE = pathlib.Path("/tmp") / ASSET
LOCK = pathlib.Path("/tmp/kcolab-checkpoint.lock")
WATCH_LOCK = pathlib.Path("/tmp/kcolab-checkpoint-watch.lock")
LOG = pathlib.Path("/root/.kcolab-checkpoint.log")


def log(message):
    line = time.strftime("%Y-%m-%d %H:%M:%S UTC", time.gmtime()) + " " + message
    try:
        with LOG.open("a", encoding="utf-8") as handle:
            handle.write(line + "\n")
    except OSError:
        pass
    print(line, flush=True)


def session_count(path):
    try:
        if not path.exists():
            return 0
        con = sqlite3.connect("file:%s?mode=ro" % path, uri=True, timeout=8)
        try:
            for table in ("session_v2", "session"):
                try:
                    row = con.execute("select count(*) from " + table).fetchone()
                    return int(row[0]) if row else 0
                except sqlite3.Error:
                    continue
            return 0
        finally:
            con.close()
    except (sqlite3.Error, OSError):
        return 0


def token_text():
    try:
        return TOKEN.read_text(encoding="utf-8").strip()
    except OSError:
        return ""


def gh(args, env):
    return subprocess.run(
        ["gh"] + args, env=env, capture_output=True, text=True, timeout=300
    )


def snapshot():
    token = token_text()
    if not token:
        log("skip: no GitHub token on box")
        return False
    mirror = WORK / ".kcolab/opencode-data/share/opencode.db"
    chats = session_count(mirror)
    if chats <= 0:
        log("skip: no chats in working mirror yet")
        return False
    lock_handle = LOCK.open("a")
    try:
        try:
            fcntl.flock(lock_handle, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError:
            log("skip: another checkpoint is uploading")
            return False
        cmd = ["tar", "czf", str(ARCHIVE)]
        for item in EXCLUDES:
            cmd.append("--exclude=" + item)
        cmd += ["-C", str(WORK), "."]
        subprocess.run(
            cmd, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, check=False
        )
        if not ARCHIVE.exists() or ARCHIVE.stat().st_size <= 0:
            log("failed: archive is empty")
            return False
        env = os.environ.copy()
        env["GH_TOKEN"] = token
        env["GITHUB_TOKEN"] = token
        if gh(["release", "view", TAG, "-R", REPO], env).returncode != 0:
            made = gh(
                [
                    "release", "create", TAG, "-R", REPO,
                    "--title", "KColab checkpoints",
                    "--notes", "Automatic /kaggle/working snapshots",
                ],
                env,
            )
            if made.returncode != 0:
                log("failed: release create: " + (made.stderr or made.stdout).strip()[:200])
                return False
        up = gh(["release", "upload", TAG, str(ARCHIVE), "-R", REPO, "--clobber"], env)
        if up.returncode != 0:
            log("failed: release upload: " + (up.stderr or up.stdout).strip()[:200])
            return False
        size = ARCHIVE.stat().st_size
        log("uploaded checkpoint %d bytes chats=%d" % (size, chats))
        return True
    finally:
        try:
            fcntl.flock(lock_handle, fcntl.LOCK_UN)
        except OSError:
            pass
        lock_handle.close()


def main():
    watch_handle = WATCH_LOCK.open("a")
    try:
        fcntl.flock(watch_handle, fcntl.LOCK_EX | fcntl.LOCK_NB)
    except BlockingIOError:
        log("already running; exiting")
        return
    log("watch started interval=%d min" % MINUTES)
    while True:
        try:
            snapshot()
        except Exception:
            log("snapshot error:\n" + traceback.format_exc()[-800:])
        time.sleep(max(1, MINUTES) * 60)


if __name__ == "__main__":
    main()
'''


def render_watch_script(minutes: int = 30) -> str:
    """Render the standalone box-side checkpoint loop Python script."""
    interval = effective_interval(minutes)
    if interval <= 0:
        raise KcolabError("Checkpoints are turned off (set a positive interval first).")
    script = WATCH_SCRIPT
    replacements = {
        "__MINUTES__": str(interval),
        "__REPO__": json.dumps(REPO),
        "__TAG__": json.dumps(TAG),
        "__ASSET__": json.dumps(ASSET),
        "__TOKEN__": json.dumps(TOKEN),
        "__WORK__": json.dumps(WORK_DIR),
        "__EXCLUDES__": json.dumps(list(EXCLUDES)),
    }
    for key, value in replacements.items():
        script = script.replace(key, value)
    compile(script, "<kcolab-watch>", "exec")
    return script


def install_watch(
    alias: str,
    minutes: int = 30,
    on_log: Callable[[str], None] | None = None,
) -> dict:
    """Deploy/restart the standalone box-side checkpoint loop without restarting the box."""
    interval = effective_interval(minutes)
    if interval <= 0:
        raise KcolabError("Checkpoints are turned off (checkpoint_minutes is 0).")
    script = render_watch_script(interval)
    path = shlex.quote(WATCH_SCRIPT_PATH)
    _ssh(
        alias,
        f"cat > {path} && chmod 700 {path}",
        timeout=60,
        data=script.encode("utf-8"),
    )
    output = _ssh(
        alias,
        "set -e\n"
        "if tmux has-session -t kcbackup 2>/dev/null; then\n"
        "  tmux kill-session -t kcbackup\n"
        "  sleep 0.2\n"
        "fi\n"
        f"tmux new-session -d -s kcbackup \"python3 {WATCH_SCRIPT_PATH}\"\n"
        "echo KCOLAB_WATCH_STARTED\n",
        timeout=60,
    )
    if "KCOLAB_WATCH_STARTED" not in output:
        raise KcolabError("Could not start the box-side checkpoint loop.", output[-240:])
    say = on_log or (lambda _message: None)
    say(f"Box-side checkpoint loop armed every {interval} min (zero metered traffic).")
    return {"ok": True, "interval": interval, "script": WATCH_SCRIPT_PATH}
