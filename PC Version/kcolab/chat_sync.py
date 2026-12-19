"""Move one OpenCode chat between this PC and the Kaggle box, cheaply.

OpenCode ships native ``session export`` / ``session import``; importing a
JSON export rebuilds the chat inside OpenCode with zero model calls (no
tokens, no API traffic). The default PC→box push exports locally, trims huge
tool blobs and inline images with :func:`compact_export` while keeping full
thinking, then streams the slim JSON xz/LZMA-compressed over SSH (a 44 MB chat
becomes ~2 MB on the wire with all thinking intact). Pull to PC never replaces
anything: it imports the box transcript as a new indexed fork with fresh
session/message ids and native ``info.fork`` metadata, leaving both the box
chat and any existing PC copy intact. Pulls/full pushes use xz too, with
legacy gzip still accepted on the box side.

The box's importer needs the box's existing ``projectID`` and rejects a
``parentID`` key, so pushes rewrite both on the box side before importing.
"""

from __future__ import annotations

import base64
import copy
import gzip
import json
import lzma
import os
import re
import shlex
import secrets
import shutil
import sqlite3
import string
import subprocess
import sys
import tempfile
import time
from pathlib import Path
from typing import Callable

from .errors import KcolabError
from .opencode_sync import LOCAL_DB

#: Measured on real full exports: 731,522 B JSON -> 212,403 B gzip (0.29x).
#: The default compact push trims blobs first and xz-compresses, so it is far
#: smaller; this estimate remains the baseline for "full export" comparisons.
GZIP_ESTIMATE = 0.29
#: XZ/LZMA presets. Compact chats are small enough for max-effort compression;
#: full exports use preset 6 so pulling one does not hog the box CPU.
COMPACT_XZ_PRESET = 9 | lzma.PRESET_EXTREME
FULL_XZ_PRESET = 6
#: Caps for the compact transcript-preserving export (see ``compact_export``):
#: every turn and the complete reasoning/thinking text stay; only giant tool
#: payloads, long visible text and image blobs shrink.
COMPACT_TEXT_LIMIT = 4000
COMPACT_TOOL_INPUT_LIMIT = 300
COMPACT_TOOL_OUTPUT_LIMIT = 500
BOX_OPENCODE = "/root/.opencode/bin/opencode"
BOX_DB = "/root/.local/share/opencode/opencode.db"
BOX_DIR = "/kaggle/working"
_SID_RE = re.compile(r"^[A-Za-z0-9_-]{4,120}$")


def estimated_wire_bytes(raw_bytes: int) -> int:
    """Estimated gzip transfer size for an export of ``raw_bytes``."""
    try:
        return int(max(0, int(raw_bytes)) * GZIP_ESTIMATE)
    except (TypeError, ValueError):
        return 0


def local_cli() -> str:
    override = os.environ.get("KCOLAB_OPENCODE_BIN", "").strip()
    if override and Path(override).exists():
        return override
    found = shutil.which("opencode")
    if found:
        return found
    for candidate in (
        Path.home() / ".opencode" / "bin" / "opencode",
        Path("/usr/local/bin/opencode"),
    ):
        if candidate.exists():
            return str(candidate)
    raise KcolabError(
        "OpenCode CLI was not found on this PC.",
        "Install OpenCode or set KCOLAB_OPENCODE_BIN to its binary.",
    )


def _check_sid(session_id: str) -> str:
    sid = str(session_id or "").strip()
    if not _SID_RE.match(sid):
        raise KcolabError("That chat id is not valid.", sid[:80])
    return sid


_SID_ALPHABET = string.ascii_letters + string.digits


def _new_opencode_id(prefix: str) -> str:
    """Return an OpenCode-shaped id (time-hex + random suffix)."""
    stamp = int(time.time() * 1000) & 0xFFFFFFFFFFFF
    return f"{prefix}{stamp:012x}" + "".join(
        secrets.choice(_SID_ALPHABET) for _ in range(14)
    )


_FORK_SUFFIX_RE = re.compile(r" \(fork #\d+\)$")


def _next_fork_title(session_id: str, title: str) -> str:
    """Pick the next ``Title (fork #N)`` index already used on this PC."""
    base = _FORK_SUFFIX_RE.sub("", str(title or "").strip()).strip() or session_id
    highest = 0
    if LOCAL_DB.exists():
        try:
            con = sqlite3.connect(f"file:{LOCAL_DB}?mode=ro", uri=True, timeout=10)
            try:
                rows = con.execute(
                    "select title from session_v2 where fork_session_id=? or title like ?",
                    (session_id, base + " (fork #%"),
                ).fetchall()
            finally:
                con.close()
            pattern = re.compile(r" \(fork #(\d+)\)$")
            for (existing,) in rows:
                match = pattern.search(str(existing or ""))
                if match:
                    highest = max(highest, int(match.group(1)))
        except sqlite3.Error:
            highest = 0
    return f"{base} (fork #{highest + 1})"


def _ssh_opts() -> list[str]:
    return ["ssh", "-o", "BatchMode=yes", "-o", "ConnectTimeout=15",
            "-o", "ServerAliveInterval=20"]


def _cli(cli: str, args: list[str], *, timeout: int = 300):
    try:
        return subprocess.run([cli, *args], capture_output=True, timeout=timeout)
    except (OSError, subprocess.SubprocessError) as error:
        raise KcolabError(f"OpenCode CLI failed: {error}") from error


def _export_local(session_id: str, dest: Path) -> int:
    cli = local_cli()
    try:
        with dest.open("wb") as out:
            proc = subprocess.run(
                [cli, "session", "export", session_id],
                stdout=out, stderr=subprocess.PIPE, timeout=600,
            )
    except (OSError, subprocess.SubprocessError) as error:
        raise KcolabError(f"Could not export the local chat: {error}") from error
    if proc.returncode != 0 or not dest.exists() or dest.stat().st_size == 0:
        detail = (proc.stderr or b"").decode("utf-8", "replace").strip()[-300:]
        raise KcolabError("OpenCode could not export that PC chat.",
                          detail or f"exit {proc.returncode}")
    return dest.stat().st_size


def _xz_file(src: Path, dest_xz: Path, preset: int = COMPACT_XZ_PRESET) -> int:
    """Stream ``src`` into an .xz file and return the compressed byte count."""
    try:
        with src.open("rb") as reader, lzma.open(
            dest_xz, "wb", preset=preset
        ) as writer:
            while True:
                chunk = reader.read(1 << 20)
                if not chunk:
                    break
                writer.write(chunk)
    except (OSError, lzma.LZMAError) as error:
        raise KcolabError(
            "Could not compress the chat export.", str(error)[:200]
        ) from error
    return dest_xz.stat().st_size


def _decompress(src: Path, dest: Path) -> int:
    """Unpack an xz transfer (or a legacy gzip/plain export) onto disk."""
    total = 0
    try:
        with src.open("rb") as probe:
            head = probe.read(6)
        if head.startswith(b"\xfd7zXZ\x00"):
            reader = lzma.open(src, "rb")
        elif head.startswith(b"\x1f\x8b"):
            reader = gzip.open(src, "rb")
        else:
            reader = src.open("rb")
        with reader as unpacked, dest.open("wb") as writer:
            while True:
                chunk = unpacked.read(1 << 20)
                if not chunk:
                    break
                writer.write(chunk)
                total += len(chunk)
    except (OSError, EOFError, lzma.LZMAError) as error:
        raise KcolabError(
            "Could not unpack the chat transfer.", str(error)[:200]
        ) from error
    return total


_REMOTE_EXPORT = r'''
import lzma, subprocess, sys
sid = sys.argv[1]
proc = subprocess.run(
    ["/root/.opencode/bin/opencode", "session", "export", sid],
    capture_output=True, timeout=900, cwd="/kaggle/working",
)
if proc.returncode != 0 or not proc.stdout:
    detail = (proc.stderr or proc.stdout or b"").decode("utf-8", "replace").strip()[-300:]
    sys.stderr.write(detail or "box export failed")
    sys.exit(1)
comp = lzma.LZMACompressor(format=lzma.FORMAT_XZ, preset=6)
out = sys.stdout.buffer
for start in range(0, len(proc.stdout), 1 << 20):
    out.write(comp.compress(proc.stdout[start:start + (1 << 20)]))
out.write(comp.flush())
'''

_REMOTE_IMPORT = r'''
import gzip, json, lzma, os, sqlite3, subprocess, sys, tempfile
OPENCODE = "/root/.opencode/bin/opencode"
DB = "/root/.local/share/opencode/opencode.db"
WORK = "/kaggle/working"


def emit(obj):
    print(json.dumps(obj, ensure_ascii=False))
    sys.exit(0 if obj.get("ok") else 1)


try:
    blob = sys.stdin.buffer.read()
    if blob.startswith(b"\xfd7zXZ\x00"):
        raw = lzma.decompress(blob)
    elif blob.startswith(b"\x1f\x8b"):
        raw = gzip.decompress(blob)
    else:
        raw = blob
    doc = json.loads(raw.decode("utf-8"))
except Exception as error:
    emit({"ok": False, "error": "Could not read the chat upload: %s" % error})

info = doc.get("info") if isinstance(doc, dict) else None
if not isinstance(info, dict):
    emit({"ok": False, "error": "The chat export is missing its info block."})
sid = str(info.get("id") or "")
messages = doc.get("messages") or []
title = str(info.get("title") or "(untitled)")
project_id = ""
exists = False
try:
    con = sqlite3.connect("file:%s?mode=ro" % DB, uri=True, timeout=10)
    try:
        row = con.execute(
            "select id from project where worktree=? order by time_updated desc limit 1",
            (WORK,),
        ).fetchone()
        if not row:
            row = con.execute("select id from project order by time_updated desc limit 1").fetchone()
        if row:
            project_id = str(row[0])
        exists = bool(sid and con.execute("select 1 from session_v2 where id=?", (sid,)).fetchone())
    finally:
        con.close()
except sqlite3.Error as error:
    emit({"ok": False, "error": "Could not read the box chat database: %s" % error})
if not project_id:
    emit({"ok": False, "error": "The box has no OpenCode project for /kaggle/working yet."})
if exists and os.environ.get("KCOLAB_NO_REPLACE") == "1":
    emit({"ok": False, "exists": True,
          "error": "That chat already exists on the box."})

info["projectID"] = project_id
info.pop("parentID", None)
info["location"] = {"directory": WORK}
tmp_path = ""
old_path = ""
try:
    if exists:
        old = subprocess.run([OPENCODE, "session", "export", sid],
                             capture_output=True, timeout=600, cwd=WORK)
        if old.returncode != 0 or not old.stdout:
            emit({"ok": False, "error": "Could not back up the box copy before replacing it."})
        fd, old_path = tempfile.mkstemp(prefix="kcolab-old-", suffix=".json", dir="/tmp")
        with os.fdopen(fd, "wb") as handle:
            handle.write(old.stdout)
        dele = subprocess.run([OPENCODE, "session", "delete", sid],
                              capture_output=True, timeout=120, cwd=WORK)
        if dele.returncode != 0:
            detail = (dele.stderr or dele.stdout or b"").decode("utf-8", "replace").strip()[-240:]
            emit({"ok": False, "error": "Could not replace the box copy: %s" % (detail or "delete failed")})
    fd, tmp_path = tempfile.mkstemp(prefix="kcolab-push-", suffix=".json", dir="/tmp")
    with os.fdopen(fd, "w", encoding="utf-8") as handle:
        json.dump(doc, handle, ensure_ascii=False)
    proc = subprocess.run(
        [OPENCODE, "session", "import", tmp_path, "--directory", WORK],
        capture_output=True, timeout=900, cwd=WORK,
    )
    out = (proc.stdout or b"").decode("utf-8", "replace")
    err = (proc.stderr or b"").decode("utf-8", "replace")
    bad = (proc.returncode != 0 or "Imported session" not in out
           or "Failed to import" in out or "Session already exists" in out)
    if bad:
        detail = (err or out or "import failed").strip()[-300:]
        if old_path:
            subprocess.run([OPENCODE, "session", "import", old_path, "--directory", WORK],
                           capture_output=True, timeout=600, cwd=WORK)
        emit({"ok": False, "error": "Box import failed: %s" % detail})
    emit({"ok": True, "id": sid, "title": title, "messages": len(messages),
          "project_id": project_id})
finally:
    for path in (tmp_path, old_path):
        if path:
            try:
                os.unlink(path)
            except OSError:
                pass
'''

_REMOTE_EXPORT_B64 = base64.b64encode(_REMOTE_EXPORT.encode()).decode()
_REMOTE_IMPORT_B64 = base64.b64encode(_REMOTE_IMPORT.encode()).decode()


def _remote_code(blob: str) -> str:
    return "import base64;exec(base64.b64decode('%s'))" % blob


def _local_existing(session_id: str) -> tuple[bool, str]:
    if not LOCAL_DB.exists():
        return False, ""
    try:
        con = sqlite3.connect(f"file:{LOCAL_DB}?mode=ro", uri=True, timeout=10)
        try:
            row = con.execute("select directory from session_v2 where id=?", (session_id,)).fetchone()
            return (True, str(row[0] or "")) if row else (False, "")
        finally:
            con.close()
    except sqlite3.Error:
        return False, ""


def _import_local(raw_path: Path, sid: str, title: str, say: Callable[[str], None]) -> None:
    """Import a fresh fork export; never delete or overwrite a PC chat."""
    cli = local_cli()
    directory = str(Path.home())
    exists, old_dir = _local_existing(sid)
    if exists:
        raise KcolabError(
            "A PC chat with that new fork id already exists; refusing to overwrite it.",
            f"{sid} ({old_dir})",
        )
    proc = _cli(cli, ["session", "import", str(raw_path), "--directory", directory], timeout=600)
    out = (proc.stdout or b"").decode("utf-8", "replace")
    err = (proc.stderr or b"").decode("utf-8", "replace")
    bad = (proc.returncode != 0 or "Imported session" not in out
           or "Failed to import" in out or "Session already exists" in out)
    if bad:
        detail = (err or out or "import failed").strip()[-300:]
        raise KcolabError("OpenCode could not import that fork on this PC.", detail)


def push_to_box(alias: str, session_id: str, on_log: Callable[[str], None] | None = None) -> dict:
    """Copy the complete native PC chat into the box (heavy full sync).

    The Chats page now defaults to :func:`push_compact_to_box`; this heavier
    function stays available for callers that need the untrimmed export. It
    also xz-compresses over SSH and replaces any box copy with the same id.
    """
    say = on_log or (lambda _line: None)
    if not alias:
        raise KcolabError("No box is attached.", "Launch a Kaggle box first.")
    sid = _check_sid(session_id)
    with tempfile.TemporaryDirectory(prefix="kcolab-sync-") as temp:
        tmp = Path(temp)
        raw_path = tmp / "chat.json"
        xz_path = tmp / "chat.json.xz"
        raw_bytes = _export_local(sid, raw_path)
        title = sid
        try:
            doc = json.loads(raw_path.read_text(encoding="utf-8"))
            title = str((doc.get("info") or {}).get("title") or sid)
        except (OSError, ValueError):
            pass
        say(f"Pushing “{title}” to the box ({raw_bytes / 1_000_000:.2f} MB raw)…")
        wire_bytes = _xz_file(raw_path, xz_path, FULL_XZ_PRESET)
        timeout = max(240, min(1800, int(raw_bytes / 100_000) + 180))
        cmd = _ssh_opts() + [alias, "python3 -c " + shlex.quote(_remote_code(_REMOTE_IMPORT_B64))]
        try:
            with xz_path.open("rb") as stdin:
                proc = subprocess.run(cmd, stdin=stdin, capture_output=True, timeout=timeout)
        except (OSError, subprocess.SubprocessError) as error:
            raise KcolabError("Lost the connection while pushing the chat.", str(error)[:200]) from error
        payload = {}
        for line in reversed((proc.stdout or b"").decode("utf-8", "replace").splitlines()):
            try:
                payload = json.loads(line)
                break
            except ValueError:
                continue
        if proc.returncode != 0 or not payload.get("ok"):
            detail = payload.get("error") or (
                (proc.stderr or b"").decode("utf-8", "replace").strip()[-300:]
            ) or f"exit {proc.returncode}"
            raise KcolabError("Could not push that chat to the box.", detail)
        title = str(payload.get("title") or title)
        say(f"Pushed “{title}” → box: {raw_bytes / 1_000_000:.2f} MB raw, "
            f"{wire_bytes / 1_000_000:.2f} MB xz-compressed over SSH.")
        return {
            "direction": "push", "session_id": sid, "title": title,
            "raw_bytes": raw_bytes, "wire_bytes": wire_bytes,
            "messages": int(payload.get("messages") or 0),
        }


def _clip_text(value, limit: int) -> str:
    text = str(value or "")
    if len(text) <= limit:
        return text
    return text[:limit] + " …"


def _compact_tool_input(value) -> dict:
    try:
        raw = json.dumps(value, ensure_ascii=False)
    except (TypeError, ValueError):
        raw = str(value)
    if isinstance(value, dict) and len(raw) <= COMPACT_TOOL_INPUT_LIMIT:
        return value
    return {"truncated": raw[:COMPACT_TOOL_INPUT_LIMIT] + " …"}


def _compact_tool_state(part: dict) -> dict:
    state_in = part.get("state") if isinstance(part.get("state"), dict) else {}
    status = str(state_in.get("status") or "completed")
    state = {
        "status": status,
        "input": _compact_tool_input(
            state_in.get("input") if isinstance(state_in.get("input"), dict) else {}
        ),
    }
    if "error" in state_in:
        error = state_in.get("error")
        if isinstance(error, dict):
            state["error"] = {
                "type": str(error.get("type") or "error"),
                "message": _clip_text(error.get("message") or "", 300),
            }
        else:
            state["error"] = _clip_text(error, 300)
    if "content" in state_in or status != "error":
        pieces = [
            str(chunk.get("text") or "")
            for chunk in (state_in.get("content") or [])
            if isinstance(chunk, dict) and chunk.get("type") == "text"
        ]
        # Keep one text chunk even when empty: the importer expects ``content[0]``.
        state["content"] = [
            {
                "type": "text",
                "text": _clip_text("\n".join(pieces), COMPACT_TOOL_OUTPUT_LIMIT),
            }
        ]
    if isinstance(state_in.get("time"), dict):
        state["time"] = copy.deepcopy(state_in["time"])
    return state


def compact_export(doc: dict) -> dict:
    """Return a slim copy of a native OpenCode session export.

    Every turn and message id is kept so the box receives a real, resumable
    OpenCode session. Full reasoning/thinking parts are kept intact (text,
    native metadata and timestamps). What shrinks: tool outputs/inputs, long
    visible text and inline base64 images (``user.files``), which are the bulk
    of a 44 MB export while adding almost nothing useful for continuing the
    chat. Shape follows OpenCode 2.6's import schema (error chunks, tool
    ``state.content[0]``, part ``time`` fields).
    """
    info = doc.get("info") if isinstance(doc, dict) else None
    messages = doc.get("messages") if isinstance(doc, dict) else None
    if not isinstance(info, dict) or not isinstance(messages, list):
        raise KcolabError("The exported chat is missing its session info.")
    if not messages:
        raise KcolabError("That chat has no messages to send.")
    slim_info = copy.deepcopy(info)
    slim_messages: list[dict] = []
    for message in messages:
        if not isinstance(message, dict):
            continue
        role = message.get("type")
        if role == "user":
            slim = {
                key: copy.deepcopy(value)
                for key, value in message.items()
                if key not in ("text", "files")
            }
            slim["text"] = _clip_text(message.get("text") or "", COMPACT_TEXT_LIMIT)
            slim["files"] = []
            slim_messages.append(slim)
        elif role == "assistant":
            slim = {
                key: copy.deepcopy(value)
                for key, value in message.items()
                if key != "content"
            }
            content: list[dict] = []
            for part in message.get("content") or []:
                if not isinstance(part, dict):
                    continue
                kind = part.get("type")
                if kind == "text":
                    content.append(
                        {
                            "type": "text",
                            "text": _clip_text(
                                part.get("text") or "", COMPACT_TEXT_LIMIT
                            ),
                        }
                    )
                elif kind == "reasoning":
                    # Thinking is valuable: keep the complete part untouched.
                    content.append(copy.deepcopy(part))
                elif kind == "tool":
                    item = {
                        "type": "tool",
                        "id": str(part.get("id") or ""),
                        "name": str(part.get("name") or "tool"),
                        "executed": bool(part.get("executed")),
                        "state": _compact_tool_state(part),
                    }
                    if isinstance(part.get("time"), dict):
                        item["time"] = copy.deepcopy(part["time"])
                    content.append(item)
            slim["content"] = content
            slim_messages.append(slim)
        else:
            slim_messages.append(copy.deepcopy(message))
    return {"info": slim_info, "messages": slim_messages}


def push_compact_to_box(
    alias: str,
    session_id: str,
    on_log: Callable[[str], None] | None = None,
    replace: bool = True,
) -> dict:
    """Import a compact but real copy of one PC chat into the box.

    This is the default chat push: exports locally, trims giant tool
    payloads and long text with :func:`compact_export` while keeping every
    reasoning/thinking part complete, then ships the slim JSON
    xz/LZMA-compressed over SSH (max preset). The box still receives a normal
    OpenCode session with the same id that it can list and resume. An existing
    box copy with the same id is replaced (the box backs it up first and rolls
    back if the import fails) unless ``replace`` is false.
    """
    say = on_log or (lambda _line: None)
    if not alias:
        raise KcolabError("No box is attached.", "Launch a Kaggle box first.")
    sid = _check_sid(session_id)
    with tempfile.TemporaryDirectory(prefix="kcolab-compact-") as temp:
        tmp = Path(temp)
        full_path = tmp / "full.json"
        compact_path = tmp / "compact.json"
        xz_path = tmp / "compact.json.xz"
        say(f"Packing compact copy of chat {sid} locally (no full sync)…")
        full_bytes = _export_local(sid, full_path)
        try:
            doc = json.loads(full_path.read_text(encoding="utf-8"))
        except (OSError, ValueError) as error:
            raise KcolabError(
                "Could not read the chat export to compact it.", str(error)[:200]
            ) from error
        title = sid
        if isinstance(doc, dict) and isinstance(doc.get("info"), dict):
            title = str(doc["info"].get("title") or sid)
        slim = compact_export(doc)
        # The chat id is the identity every list/resume path keys on.
        slim["info"]["id"] = sid
        try:
            with compact_path.open("w", encoding="utf-8") as handle:
                json.dump(slim, handle, ensure_ascii=False)
            compact_bytes = compact_path.stat().st_size
        except OSError as error:
            raise KcolabError(
                "Could not write the compact chat copy.", str(error)[:200]
            ) from error
        messages = len(slim.get("messages") or [])
        wire_bytes = _xz_file(compact_path, xz_path, COMPACT_XZ_PRESET)
        say(
            f"Compact “{title}”: {compact_bytes / 1_000_000:.2f} MB raw, "
            f"{wire_bytes / 1_000_000:.2f} MB xz-compressed over SSH "
            f"(full export was {full_bytes / 1_000_000:.2f} MB)…"
        )
        prefix = "" if replace else "KCOLAB_NO_REPLACE=1 "
        cmd = _ssh_opts() + [
            alias,
            prefix + "python3 -c " + shlex.quote(_remote_code(_REMOTE_IMPORT_B64)),
        ]
        timeout = max(240, min(1800, int(compact_bytes / 100_000) + 180))
        try:
            with xz_path.open("rb") as stdin:
                proc = subprocess.run(
                    cmd, stdin=stdin, capture_output=True, timeout=timeout
                )
        except (OSError, subprocess.SubprocessError) as error:
            raise KcolabError(
                "Lost the connection while pushing the compact chat.",
                str(error)[:200],
            ) from error
        payload = {}
        for line in reversed((proc.stdout or b"").decode("utf-8", "replace").splitlines()):
            try:
                payload = json.loads(line)
                break
            except ValueError:
                continue
        if proc.returncode != 0 or not payload.get("ok"):
            if payload.get("exists") and not replace:
                raise KcolabError(
                    f"“{title}” is already on the box.",
                    "Enable replace to overwrite it, or Resume the box copy from Kaggle box.",
                )
            detail = (
                payload.get("error")
                or (proc.stderr or b"").decode("utf-8", "replace").strip()[-300:]
                or f"exit {proc.returncode}"
            )
            raise KcolabError("Could not push the compact chat to the box.", detail)
        title = str(payload.get("title") or title)
        say(
            f"Imported compact “{title}” on the box as a real chat: "
            f"{messages} messages, {wire_bytes / 1_000_000:.2f} MB xz over SSH "
            f"(instead of {estimated_wire_bytes(full_bytes) / 1_000_000:.2f} MB full)."
        )
        return {
            "direction": "compact",
            "session_id": sid,
            "title": title,
            "messages": messages,
            "full_bytes": full_bytes,
            "compact_bytes": compact_bytes,
            "wire_bytes": wire_bytes,
        }


def fork_export(
    doc: dict,
    source_session_id: str,
    new_session_id: str,
    fork_title: str,
) -> dict:
    """Copy a native export into a fresh fork with new session/message ids.

    OpenCode stores native forks in ``session_v2.fork_session_id`` /
    ``fork_boundary`` (exported as ``info.fork``) and keeps message ids unique
    across the whole database, so every message id is regenerated while the
    boundary still points at the source chat's first message.
    """
    info = doc.get("info") if isinstance(doc, dict) else None
    messages = doc.get("messages") if isinstance(doc, dict) else None
    if not isinstance(info, dict) or not isinstance(messages, list):
        raise KcolabError("The exported chat is missing its session info.")
    forked = copy.deepcopy(doc)
    forked_info = forked["info"]
    forked_info["id"] = new_session_id
    forked_info["title"] = fork_title
    forked_info.pop("parentID", None)
    old_ids = [
        str(message.get("id") or "")
        for message in forked.get("messages") or []
        if isinstance(message, dict)
    ]
    mapping: dict[str, str] = {}
    for old in old_ids:
        if old and old not in mapping:
            mapping[old] = _new_opencode_id("msg_")
    for message in forked.get("messages") or []:
        if not isinstance(message, dict):
            continue
        old = str(message.get("id") or "")
        if old in mapping:
            message["id"] = mapping[old]
        metadata = message.get("metadata")
        if isinstance(metadata, dict) and isinstance(metadata.get("keepID"), str):
            kept = metadata["keepID"]
            if kept in mapping:
                metadata["keepID"] = mapping[kept]
    first_id = old_ids[0] if old_ids else ""
    if first_id:
        forked_info["fork"] = {
            "sessionID": source_session_id,
            "boundary": {"type": "before", "messageID": first_id},
        }
    else:
        forked_info.pop("fork", None)
    return forked


def pull_to_pc(alias: str, session_id: str, on_log: Callable[[str], None] | None = None) -> dict:
    """Pull one box chat to this PC as a brand-new indexed fork.

    The box chat is only exported (never edited), and no existing PC chat is
    deleted or replaced: the pulled transcript is imported under a fresh
    session id with a ``Title (fork #N)`` title and native ``info.fork``
    metadata, so OpenCode lists it as a real fork next to the original.
    """
    say = on_log or (lambda _line: None)
    if not alias:
        raise KcolabError("No box is attached.", "Launch a Kaggle box first.")
    sid = _check_sid(session_id)
    with tempfile.TemporaryDirectory(prefix="kcolab-sync-") as temp:
        tmp = Path(temp)
        xz_path = tmp / "chat.json.xz"
        raw_path = tmp / "chat.json"
        say(f"Pulling chat {sid} from the box (xz over SSH)…")
        code = _remote_code(_REMOTE_EXPORT_B64)
        cmd = _ssh_opts() + [
            alias, "python3 -c " + shlex.quote(code) + " " + shlex.quote(sid)
        ]
        try:
            with xz_path.open("wb") as out:
                proc = subprocess.run(cmd, stdout=out, stderr=subprocess.PIPE, timeout=1200)
        except (OSError, subprocess.SubprocessError) as error:
            raise KcolabError("Lost the connection while pulling the chat.", str(error)[:200]) from error
        if proc.returncode != 0 or not xz_path.exists() or xz_path.stat().st_size == 0:
            detail = (proc.stderr or b"").decode("utf-8", "replace").strip()[-300:]
            raise KcolabError("Could not pull that chat from the box.", detail or f"exit {proc.returncode}")
        wire_bytes = xz_path.stat().st_size
        raw_bytes = _decompress(xz_path, raw_path)
        try:
            doc = json.loads(raw_path.read_text(encoding="utf-8"))
        except (OSError, ValueError) as error:
            raise KcolabError("Could not read the pulled chat export.", str(error)[:200]) from error
        title = sid
        if isinstance(doc, dict) and isinstance(doc.get("info"), dict):
            title = str(doc["info"].get("title") or sid)
        new_sid = _new_opencode_id("ses_")
        while _local_existing(new_sid)[0]:
            new_sid = _new_opencode_id("ses_")
        fork_title = _next_fork_title(sid, title)
        forked = fork_export(doc, sid, new_sid, fork_title)
        try:
            raw_path.write_text(json.dumps(forked, ensure_ascii=False), encoding="utf-8")
        except OSError as error:
            raise KcolabError("Could not write the fork export.", str(error)[:200]) from error
        say(f"Importing “{fork_title}” on this PC as a new fork (box chat {sid} stays intact)…")
        _import_local(raw_path, new_sid, fork_title, say)
        say(f"Pulled “{title}” → new PC fork “{fork_title}” ({new_sid}): "
            f"{raw_bytes / 1_000_000:.2f} MB raw, "
            f"{wire_bytes / 1_000_000:.2f} MB xz-compressed over SSH.")
        return {
            "direction": "pull",
            "fork": True,
            "session_id": new_sid,
            "source_session_id": sid,
            "title": fork_title,
            "source_title": title,
            "raw_bytes": raw_bytes,
            "wire_bytes": wire_bytes,
        }
