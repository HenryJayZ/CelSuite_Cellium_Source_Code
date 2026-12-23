"""Remote file management for the Kaggle box.

Every operation is one ``ssh`` call running a tiny payload script on the box,
with the request/response travelling as JSON on stdin/stdout. Nothing is
shell-quoted into a command line, so filenames with spaces, quotes or newlines
are safe.

The module deliberately has no GUI imports: ``celstudio/files_page.py`` drives
it from worker threads.
"""

from __future__ import annotations

import base64
import json
import posixpath
import shlex
import subprocess
from pathlib import Path
from typing import Callable, Iterable, Sequence

from . import uploads
from .errors import KcolabError

#: Where deletions go first, so "delete" is never a data-loss button.
TRASH_DIR = "/kaggle/working/.kcolab/trash"

#: Directories the UI must never let the user trash wholesale.
_GUARDED = {
    "/",
    "/kaggle",
    "/kaggle/working",
    "/kaggle/input",
    "/root",
    "/tmp",
    "/usr",
}

#: Text preview / editor cap: 2 MiB is plenty and keeps mobile tethering sane.
READ_LIMIT = 2 << 20

_SCRIPT = r'''
import base64, json, os, shutil, stat, sys, time

TRASH = os.environ.get("KCOLAB_TRASH") or "/kaggle/working/.kcolab/trash"
req = json.loads(sys.stdin.read() or "{}")
cmd = str(req.get("cmd") or "list")
out = {"ok": True, "cmd": cmd}


def tell(payload):
    print(json.dumps(payload))
    sys.exit(0)


def fail(message, hint=""):
    tell({"ok": False, "cmd": cmd, "error": str(message), "hint": str(hint)})


def clean(path):
    path = os.path.expanduser(str(path or "/"))
    if not path.startswith("/"):
        fail("Relative paths are not allowed.", path)
    path = os.path.normpath(path)
    # POSIX normpath deliberately preserves a leading double slash. Remote
    # breadcrumbs used to produce //kaggle/working/... and then fail os.path.isdir.
    while path.startswith("//"):
        path = path[1:]
    return path or "/"


def dir_size(path, timeout=6.0):
    total = 0
    started = time.time()
    stack = [path]
    while stack:
        if time.time() - started > timeout:
            break
        current = stack.pop()
        try:
            with os.scandir(current) as it:
                for entry in it:
                    try:
                        if entry.is_symlink():
                            continue
                        if entry.is_dir(follow_symlinks=False):
                            stack.append(entry.path)
                        elif entry.is_file(follow_symlinks=False):
                            total += entry.stat(follow_symlinks=False).st_size
                    except OSError:
                        continue
        except OSError:
            continue
    return total


def info(path):
    st = os.lstat(path)
    try:
        target = os.readlink(path)
    except OSError:
        target = ""
    return {
        "name": os.path.basename(path.rstrip("/")) or "/",
        "path": path,
        "dir": os.path.isdir(path),
        "link": os.path.islink(path),
        "target": target,
        "size": st.st_size,
        "mtime": st.st_mtime,
        "mode": "%04o" % (st.st_mode & 0o7777),
    }


if cmd == "list":
    path = clean(req.get("path") or "/")
    if not os.path.isdir(path):
        fail("Not a folder: %s" % path)
    try:
        scanned = list(os.scandir(path))
    except PermissionError:
        fail("Permission denied.", "The box user cannot read this folder.")
    except OSError as error:
        fail(str(error))
    rows = []
    for entry in scanned:
        try:
            row = info(entry.path)
            # Folder sizes are computed on the cloud box in one pass so the
            # phone/PC never has to download or stat every child file.
            if row.get("dir") and not row.get("link"):
                row["size"] = dir_size(entry.path)
            rows.append(row)
        except OSError:
            pass
    rows.sort(key=lambda row: (not row["dir"], row["name"].lower()))
    total = 0
    folders = 0
    for row in rows:
        if row["dir"]:
            folders += 1
        else:
            total += row["size"]
    out.update(
        {
            "path": path,
            "parent": os.path.dirname(path.rstrip("/")) or "/",
            "entries": rows,
            "folders": folders,
            "size": total,
            "roots": [
                candidate
                for candidate in (
                    "/kaggle/working",
                    "/kaggle/input",
                    "/root",
                    "/tmp",
                    "/",
                )
                if os.path.isdir(candidate)
            ],
        }
    )
    try:
        usage = shutil.disk_usage(path)
        out["free"] = usage.free
        out["total_disk"] = usage.total
    except OSError:
        out["free"] = 0
        out["total_disk"] = 0
    tell(out)

if cmd == "stat":
    path = clean(req.get("path"))
    if not os.path.lexists(path):
        fail("No such file: %s" % path)
    payload = info(path)
    payload["ok"] = True
    payload["cmd"] = cmd
    payload["readable"] = os.access(path, os.R_OK)
    payload["writable"] = os.access(path, os.W_OK)
    payload["executable"] = os.access(path, os.X_OK)
    if payload["dir"] and not payload.get("link"):
        payload["size"] = dir_size(path)
        try:
            payload["children"] = sum(1 for _ in os.scandir(path))
        except OSError:
            payload["children"] = 0
    tell(payload)

if cmd == "read":
    path = clean(req.get("path"))
    limit = int(req.get("limit") or 2097152)
    if not os.path.isfile(path):
        fail("Not a regular file: %s" % path)
    payload = info(path)
    payload["ok"] = True
    payload["cmd"] = cmd
    with open(path, "rb") as handle:
        data = handle.read(limit + 1)
    payload["truncated"] = len(data) > limit
    data = data[:limit]
    payload["binary"] = b"\x00" in data[:8192]
    payload["data"] = base64.b64encode(data).decode()
    tell(payload)

if cmd == "write":
    path = clean(req.get("path"))
    data = base64.b64decode(req.get("data") or "")
    directory = os.path.dirname(path) or "/"
    try:
        os.makedirs(directory, exist_ok=True)
    except OSError as error:
        fail(str(error))
    tmp = os.path.join(directory, ".kcolab-write-%d-%d" % (os.getpid(), int(time.time() * 1000)))
    try:
        with open(tmp, "wb") as handle:
            handle.write(data)
            handle.flush()
            os.fsync(handle.fileno())
        try:
            os.chmod(tmp, os.lstat(path).st_mode & 0o7777)
        except OSError:
            os.chmod(tmp, 0o644)
        os.replace(tmp, path)
    except OSError as error:
        try:
            os.unlink(tmp)
        except OSError:
            pass
        fail(str(error))
    tell({"ok": True, "cmd": cmd, "path": path, "size": len(data)})

if cmd == "mkdir":
    path = clean(req.get("path"))
    try:
        os.makedirs(path, exist_ok=False)
    except FileExistsError:
        fail("That folder already exists.", path)
    except OSError as error:
        fail(str(error))
    tell({"ok": True, "cmd": cmd, "path": path})

if cmd == "rename":
    src = clean(req.get("path"))
    dst = clean(req.get("to"))
    if not os.path.lexists(src):
        fail("No such file: %s" % src)
    if os.path.isdir(dst):
        dst = os.path.join(dst, os.path.basename(src.rstrip("/")))
    if os.path.lexists(dst):
        fail("Destination already exists.", dst)
    try:
        os.makedirs(os.path.dirname(dst) or "/", exist_ok=True)
        shutil.move(src, dst)
    except OSError as error:
        fail(str(error))
    tell({"ok": True, "cmd": cmd, "path": dst, "from": src})

if cmd == "copy":
    src = clean(req.get("path"))
    dst = clean(req.get("to"))
    if not os.path.lexists(src):
        fail("No such file: %s" % src)
    if os.path.isdir(dst):
        dst = os.path.join(dst, os.path.basename(src.rstrip("/")))
    if os.path.lexists(dst):
        fail("Destination already exists.", dst)
    try:
        os.makedirs(os.path.dirname(dst) or "/", exist_ok=True)
        if os.path.isdir(src) and not os.path.islink(src):
            shutil.copytree(src, dst, symlinks=True)
        else:
            shutil.copy2(src, dst, follow_symlinks=False)
    except OSError as error:
        fail(str(error))
    tell({"ok": True, "cmd": cmd, "path": dst, "from": src})

if cmd == "delete":
    targets = req.get("paths") or []
    guarded = {
        "/",
        "/kaggle",
        "/kaggle/working",
        "/kaggle/input",
        "/root",
        "/tmp",
        "/usr",
    }
    stamp = time.strftime("%Y%m%d-%H%M%S")
    trashed = []
    for raw in targets:
        path = clean(raw)
        if path.rstrip("/") in guarded:
            fail("Refusing to delete a root folder.", path)
        if not os.path.lexists(path):
            continue
        target = os.path.join(TRASH, stamp, path.lstrip("/"))
        try:
            os.makedirs(os.path.dirname(target), exist_ok=True)
            shutil.move(path, target)
            trashed.append(path)
        except OSError as error:
            fail(str(error), path)
    tell({"ok": True, "cmd": cmd, "trashed": trashed, "trash": os.path.join(TRASH, stamp)})

if cmd == "search":
    root = clean(req.get("root") or "/kaggle/working")
    needle = str(req.get("query") or "").lower()
    depth_limit = int(req.get("depth") or 6)
    limit = int(req.get("limit") or 400)
    started = time.time()
    rows = []
    if needle:
        root_depth = root.rstrip("/").count("/")
        for current, dirs, names in os.walk(root, followlinks=False):
            if time.time() - started > 12:
                break
            depth = current.rstrip("/").count("/") - root_depth
            if depth >= depth_limit:
                dirs[:] = []
            dirs[:] = [d for d in dirs if d not in {".git", "node_modules", "__pycache__"}]
            for name in dirs + names:
                if needle in name.lower():
                    try:
                        rows.append(info(os.path.join(current, name)))
                    except OSError:
                        pass
                    if len(rows) >= limit:
                        break
            if len(rows) >= limit:
                break
    rows.sort(key=lambda row: (not row["dir"], row["name"].lower()))
    tell({"ok": True, "cmd": cmd, "root": root, "query": needle, "entries": rows})

fail("Unknown command: %s" % cmd, cmd)
'''

_SCRIPT_B64 = base64.b64encode(_SCRIPT.encode("utf-8")).decode("ascii")

ProgressFn = Callable[[str, int, int], None]


def _call(alias: str, request: dict, timeout: int = 180) -> dict:
    """Run one payload call on the box and return its JSON reply."""
    if not alias:
        raise KcolabError(
            "No box is attached.",
            "Launch a Kaggle box first.",
        )
    code = "import base64;exec(base64.b64decode('%s'))" % _SCRIPT_B64
    command = "python3 -c " + shlex.quote(code)
    try:
        proc = subprocess.run(
            [
                "ssh",
                "-o",
                "BatchMode=yes",
                "-o",
                "ConnectTimeout=15",
                "-o",
                "ServerAliveInterval=15",
                alias,
                command,
            ],
            input=json.dumps(request).encode("utf-8"),
            capture_output=True,
            timeout=timeout,
        )
    except (OSError, subprocess.SubprocessError) as error:
        raise KcolabError(f"Lost the connection to the box: {error}") from error

    raw = (proc.stdout or b"").decode("utf-8", "replace").strip()
    if not raw:
        detail = (proc.stderr or b"").decode("utf-8", "replace").strip()[-240:]
        raise KcolabError("The box did not answer the file request.", detail)
    try:
        payload = json.loads(raw.splitlines()[-1])
    except ValueError as error:
        raise KcolabError(
            "The box sent an unreadable file listing.",
            raw[-200:],
        ) from error
    if not payload.get("ok"):
        raise KcolabError(
            payload.get("error") or "The file operation failed.",
            payload.get("hint") or "",
        )
    return payload


def listing(alias: str, path: str = "/kaggle/working") -> dict:
    return _call(alias, {"cmd": "list", "path": path})


def stat(alias: str, path: str) -> dict:
    return _call(alias, {"cmd": "stat", "path": path}, timeout=60)


def read(alias: str, path: str, limit: int = READ_LIMIT) -> dict:
    payload = _call(alias, {"cmd": "read", "path": path, "limit": limit}, timeout=180)
    payload["bytes"] = base64.b64decode(payload.get("data") or "")
    return payload


def write(alias: str, path: str, data: bytes) -> dict:
    return _call(
        alias,
        {
            "cmd": "write",
            "path": path,
            "data": base64.b64encode(data).decode("ascii"),
        },
        timeout=180,
    )


def mkdir(alias: str, path: str) -> dict:
    return _call(alias, {"cmd": "mkdir", "path": path}, timeout=60)


def rename(alias: str, path: str, to: str) -> dict:
    return _call(alias, {"cmd": "rename", "path": path, "to": to}, timeout=600)


def copy(alias: str, path: str, to: str) -> dict:
    return _call(alias, {"cmd": "copy", "path": path, "to": to}, timeout=900)


def delete(alias: str, paths: Sequence[str]) -> dict:
    return _call(alias, {"cmd": "delete", "paths": list(paths)}, timeout=600)


def search(alias: str, root: str, query: str, depth: int = 6) -> dict:
    return _call(
        alias,
        {"cmd": "search", "root": root, "query": query, "depth": depth},
        timeout=60,
    )


def upload(
    alias: str,
    paths: Sequence[str | Path],
    dest: str,
    *,
    on_progress: ProgressFn | None = None,
    on_log: Callable[[str], None] | None = None,
    cancel=None,
) -> dict:
    """Upload local paths into ``dest`` on the box (tar stream, no scp)."""
    return uploads.push(
        alias,
        paths,
        dest=dest,
        on_progress=on_progress,
        on_log=on_log,
        cancel=cancel,
    )


def download(
    alias: str,
    remote_path: str,
    local_dir: str | Path,
    *,
    total: int = 0,
    on_progress: ProgressFn | None = None,
    cancel=None,
) -> Path:
    """Copy one remote file or folder into ``local_dir``.

    A tar stream runs the other way this time: ``ssh tar -c`` into a local
    ``tar -x``. It keeps permissions and handles folders in one pass.
    """
    if not alias:
        raise KcolabError("No box is attached.", "Launch a Kaggle box first.")
    remote = posixpath.normpath(str(remote_path))
    if remote in {"/", "."}:
        raise KcolabError(
            "Pick a file or folder inside the box.",
            "Downloading the whole box root is not supported.",
        )
    parent = posixpath.dirname(remote) or "/"
    name = posixpath.basename(remote.rstrip("/"))
    target_dir = Path(local_dir).expanduser()
    try:
        target_dir.mkdir(parents=True, exist_ok=True)
    except OSError as error:
        raise KcolabError(f"Could not create {target_dir}: {error}") from error

    remote_cmd = (
        "tar -cf - -C " + shlex.quote(parent) + " -- " + shlex.quote(name)
    )
    try:
        source = subprocess.Popen(
            [
                "ssh",
                "-o",
                "BatchMode=yes",
                "-o",
                "ConnectTimeout=15",
                "-o",
                "ServerAliveInterval=15",
                alias,
                remote_cmd,
            ],
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
        )
        sink = subprocess.Popen(
            ["tar", "-xf", "-", "-C", str(target_dir)],
            stdin=subprocess.PIPE,
            stdout=subprocess.DEVNULL,
            stderr=subprocess.PIPE,
        )
    except (OSError, subprocess.SubprocessError) as error:
        raise KcolabError(f"Could not start the download: {error}") from error

    moved = 0
    buffer = bytearray(1 << 20)
    view = memoryview(buffer)
    try:
        while True:
            if cancel is not None and cancel.is_set():
                raise uploads.UploadCancelled()
            read = source.stdout.readinto(buffer)
            if not read:
                break
            sink.stdin.write(view[:read])
            sink.stdin.flush()
            moved += read
            if on_progress is not None:
                on_progress(name, moved, total)
        sink.stdin.close()
        sink_code = sink.wait(timeout=600)
        source_code = source.wait(timeout=60)
    except (BrokenPipeError, ValueError) as error:
        raise KcolabError("The download was interrupted.", str(error)) from error
    finally:
        for proc in (sink, source):
            if proc.poll() is None:
                proc.kill()
            for stream in (proc.stdin, proc.stdout, proc.stderr):
                if stream is not None and not stream.closed:
                    try:
                        stream.close()
                    except OSError:
                        pass

    if source_code != 0 or sink_code != 0:
        detail = (source.stderr or b"").decode("utf-8", "replace").strip()[-240:]
        raise KcolabError("The box could not send that item.", detail)

    local = target_dir / name
    if on_progress is not None:
        on_progress(name, moved, moved or total)
    return local


def size_of(alias: str, path: str) -> int:
    """Best-effort byte size of a file, for download progress totals."""
    try:
        payload = stat(alias, path)
    except KcolabError:
        return 0
    return int(payload.get("size") or 0)


def human(count: float) -> str:
    return uploads.human_bytes(count)
