"""Read OpenCode V2's chat history from the Kaggle box.

V2 keeps everything in SQLite (``~/.local/share/opencode/opencode.db``):
``session_v2`` holds the conversations, ``session_message`` the turns and
``session_part`` the streamed parts (text, reasoning, tool calls).

The box runs a small read-only query script; only the rows the UI needs cross
the SSH stream. Markdown export is rendered locally.
"""

from __future__ import annotations

import base64
import json
import os
import shlex
import subprocess
import sys
import time
from typing import Callable

from .errors import KcolabError
from .opencode_sync import LOCAL_DB

#: Cap what one transcript may pull, so a 40k-message session cannot stall the UI.
MESSAGE_LIMIT = 400
TEXT_LIMIT = 4000
TOOL_INPUT_LIMIT = 400
TOOL_OUTPUT_LIMIT = 800

_SCRIPT = r'''
import json, os, pathlib, sqlite3, sys

DB = os.environ.get("KCOLAB_CHATS_DB") or os.path.expanduser(
    "~/.local/share/opencode/opencode.db"
)
req = json.loads(sys.stdin.read() or "{}")
cmd = str(req.get("cmd") or "list")


def tell(payload):
    print(json.dumps(payload))
    sys.exit(0)


def fail(message, hint=""):
    tell({"ok": False, "error": str(message), "hint": str(hint)})


def connect():
    path = pathlib.Path(DB)
    if not path.exists():
        fail("OpenCode has not written a database on this box yet.", str(path))
    uri = "file:%s?mode=ro" % path
    try:
        con = sqlite3.connect(uri, uri=True, timeout=15)
    except sqlite3.Error as error:
        fail(str(error), str(path))
    con.execute("PRAGMA query_only=1")
    return con


def model_of(value):
    if isinstance(value, str):
        try:
            value = json.loads(value or "{}")
        except ValueError:
            value = {}
    if not isinstance(value, dict):
        value = {}
    ident = str(value.get("id") or "")
    provider = str(value.get("providerID") or "")
    variant = str(value.get("variant") or "")
    label = ("%s/%s" % (provider, ident)).strip("/") if provider else ident
    return {"id": ident, "provider": provider, "variant": variant, "label": label}


def table_exists(con, name):
    row = con.execute(
        "select name from sqlite_master where type='table' and name=?", (name,)
    ).fetchone()
    return bool(row)


def session_rows(con, needle, limit):
    table = "session_v2" if table_exists(con, "session_v2") else "session"
    size_parts = []
    if table_exists(con, "session_message"):
        size_parts.append(
            "coalesce((select sum(length(cast(data as blob))) from session_message"
            " where session_id=s.id),0)"
        )
    if table_exists(con, "session_part"):
        size_parts.append(
            "coalesce((select sum(length(cast(data as blob))) from session_part"
            " where session_id=s.id),0)"
        )
    size_expr = " + ".join(size_parts) if size_parts else "0"
    pattern = "%" + needle.lower() + "%"
    sql = """
        select s.id, s.title, s.directory, s.model, s.agent, s.cost,
               s.tokens_input, s.tokens_output, s.tokens_reasoning, s.tokens_cache_read,
               s.time_created, s.time_updated, s.parent_id, %s as bytes
        from %s s
        where ? = ''
           or lower(coalesce(s.title, '')) like ?
           or lower(coalesce(s.directory, '')) like ?
        order by s.time_updated desc
        limit ?
    """ % (size_expr, table)
    rows = []
    for row in con.execute(sql, (needle, pattern, pattern, limit)):
        rows.append(
            {
                "id": row[0],
                "title": row[1] or "(untitled)",
                "directory": row[2] or "",
                "model": model_of(row[3]),
                "agent": row[4] or "",
                "cost": float(row[5] or 0),
                "tokens_input": int(row[6] or 0),
                "tokens_output": int(row[7] or 0),
                "tokens_reasoning": int(row[8] or 0),
                "tokens_cache_read": int(row[9] or 0),
                "created": int(row[10] or 0) / 1000.0,
                "updated": int(row[11] or 0) / 1000.0,
                "parent": row[12] or "",
                "bytes": int(row[13] or 0),
            }
        )
    return rows


if cmd == "list":
    con = connect()
    needle = str(req.get("query") or "").strip()
    limit = max(1, min(int(req.get("limit") or 200), 1000))
    rows = session_rows(con, needle, limit)
    total = con.execute("select count(*) from " + ("session_v2" if table_exists(con, "session_v2") else "session")).fetchone()[0]
    messages = 0
    try:
        messages = con.execute("select count(*) from session_message").fetchone()[0]
    except sqlite3.Error:
        pass
    size = 0
    try:
        size = os.path.getsize(DB)
    except OSError:
        pass
    tell(
        {
            "ok": True,
            "cmd": cmd,
            "sessions": rows,
            "total": int(total),
            "messages": int(messages),
            "bytes": size,
            "db": DB,
        }
    )

if cmd == "transcript":
    con = connect()
    sid = str(req.get("id") or "")
    if not sid:
        fail("No session id given.")
    table = "session_v2" if table_exists(con, "session_v2") else "session"
    row = con.execute(
        "select id, title, directory, model, agent, cost, tokens_input, tokens_output, "
        "tokens_reasoning, time_created, time_updated from %s where id = ?" % table,
        (sid,),
    ).fetchone()
    if not row:
        fail("That session is not on this box.", sid)
    session = {
        "id": row[0],
        "title": row[1] or "(untitled)",
        "directory": row[2] or "",
        "model": model_of(row[3]),
        "agent": row[4] or "",
        "cost": float(row[5] or 0),
        "tokens_input": int(row[6] or 0),
        "tokens_output": int(row[7] or 0),
        "tokens_reasoning": int(row[8] or 0),
        "created": int(row[9] or 0) / 1000.0,
        "updated": int(row[10] or 0) / 1000.0,
    }

    limit = max(1, min(int(req.get("limit") or 400), 2000))
    rows = con.execute(
        "select id, type, seq, time_created, data from session_message "
        "where session_id = ? and type in ('user','assistant','system','compaction','model-switched','shell') "
        "order by seq limit ?",
        (sid, limit),
    ).fetchall()
    total = con.execute(
        "select count(*) from session_message where session_id = ?", (sid,)
    ).fetchone()[0]

    ids = [r[0] for r in rows]
    parts = {}
    if ids:
        marks = ",".join("?" * len(ids))
        q = (
            "select message_id, ordinal, type, data from session_part "
            "where message_id in (%s) order by message_id, ordinal" % marks
        )
        for prow in con.execute(q, ids):
            parts.setdefault(prow[0], []).append(
                {"ordinal": prow[1], "type": prow[2], "data": prow[3]}
            )

    def brief(value, limit):
        text = value if isinstance(value, str) else json.dumps(value, ensure_ascii=False)
        text = text.replace("\r\n", "\n")
        return text if len(text) <= limit else text[:limit] + " …"

    messages = []
    for mid, mtype, seq, created, data in rows:
        try:
            payload = json.loads(data or "{}")
        except ValueError:
            payload = {}
        item = {
            "id": mid,
            "role": mtype,
            "seq": int(seq or 0),
            "time": int(created or 0) / 1000.0,
            "text": "",
            "parts": [],
        }
        if mtype == "user":
            item["text"] = brief(payload.get("text") or "", 4000)
            item["files"] = [
                str((entry or {}).get("filename") or (entry or {}).get("path") or "")
                for entry in (payload.get("files") or [])
            ]
        elif mtype == "assistant":
            item["model"] = model_of(payload.get("model") or {})
            item["tokens"] = payload.get("tokens") or {}
            item["cost"] = payload.get("cost") or 0
            item["finish"] = payload.get("finish") or ""
            for part in parts.get(mid, []):
                try:
                    body = json.loads(part["data"] or "{}")
                except ValueError:
                    body = {}
                kind = part["type"]
                if kind == "text":
                    item["parts"].append(
                        {"kind": "text", "text": brief(body.get("text") or "", 4000)}
                    )
                elif kind == "reasoning":
                    item["parts"].append(
                        {"kind": "reasoning", "text": brief(body.get("text") or "", 2000)}
                    )
                elif kind == "tool":
                    state = body.get("state") or {}
                    content = state.get("content") or []
                    output = ""
                    if isinstance(content, list):
                        for chunk in content:
                            if isinstance(chunk, dict) and chunk.get("type") == "text":
                                output += str(chunk.get("text") or "")
                    item["parts"].append(
                        {
                            "kind": "tool",
                            "name": str(body.get("name") or "tool"),
                            "status": str(state.get("status") or ""),
                            "input": brief(state.get("input") or {}, 400),
                            "output": brief(output, 800),
                        }
                    )
                else:
                    item["parts"].append({"kind": kind, "text": brief(body.get("text") or "", 800)})
        elif mtype == "model-switched":
            item["text"] = "model → " + model_of(payload.get("model") or {}).get("label", "?")
        elif mtype == "compaction":
            item["text"] = "context compacted"
        elif mtype == "shell":
            item["text"] = brief(payload.get("text") or payload.get("command") or "", 1200)
        else:
            item["text"] = brief(payload.get("text") or payload.get("message") or "", 1200)
        if item["text"] or item["parts"] or mtype == "user":
            messages.append(item)

    tell(
        {
            "ok": True,
            "cmd": cmd,
            "session": session,
            "messages": messages,
            "total": int(total),
            "shown": len(messages),
            "truncated": int(total) > len(messages),
        }
    )

fail("Unknown command: %s" % cmd)
'''

_SCRIPT_B64 = base64.b64encode(_SCRIPT.encode("utf-8")).decode("ascii")


def _payload_from(raw: str, stderr: str, label: str) -> dict:
    if not raw:
        raise KcolabError(label, stderr.strip()[-240:])
    try:
        payload = json.loads(raw.splitlines()[-1])
    except ValueError as error:
        raise KcolabError("Could not read chat data from " + label.lower() + ".", raw[-200:]) from error
    if not payload.get("ok"):
        raise KcolabError(
            payload.get("error") or "The chat query failed.",
            payload.get("hint") or "",
        )
    return payload


def _call(alias: str, request: dict, timeout: int = 120) -> dict:
    if not alias:
        raise KcolabError("No box is attached.", "Launch a Kaggle box first.")
    code = "import base64;exec(base64.b64decode('%s'))" % _SCRIPT_B64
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
                "python3 -c " + shlex.quote(code),
            ],
            input=json.dumps(request).encode("utf-8"),
            capture_output=True,
            timeout=timeout,
        )
    except (OSError, subprocess.SubprocessError) as error:
        raise KcolabError(f"Lost the connection to the box: {error}") from error
    raw = (proc.stdout or b"").decode("utf-8", "replace").strip()
    stderr = (proc.stderr or b"").decode("utf-8", "replace")
    return _payload_from(raw, stderr, "the box")


def _local_call(request: dict, timeout: int = 120) -> dict:
    env = os.environ.copy()
    env["KCOLAB_CHATS_DB"] = str(LOCAL_DB)
    try:
        proc = subprocess.run(
            [sys.executable, "-c", _SCRIPT],
            input=json.dumps(request).encode("utf-8"),
            capture_output=True,
            timeout=timeout,
            env=env,
        )
    except (OSError, subprocess.SubprocessError) as error:
        raise KcolabError(f"Could not read this PC's chats: {error}") from error
    raw = (proc.stdout or b"").decode("utf-8", "replace").strip()
    stderr = (proc.stderr or b"").decode("utf-8", "replace")
    return _payload_from(raw, stderr, "this PC")


def list_chats(alias: str, query: str = "", limit: int = 200) -> dict:
    return _call(alias, {"cmd": "list", "query": query, "limit": limit}, timeout=90)


def transcript(alias: str, session_id: str, limit: int = MESSAGE_LIMIT) -> dict:
    return _call(
        alias,
        {"cmd": "transcript", "id": session_id, "limit": limit},
        timeout=150,
    )


def list_local(query: str = "", limit: int = 200) -> dict:
    return _local_call({"cmd": "list", "query": query, "limit": limit}, timeout=90)


def transcript_local(session_id: str, limit: int = MESSAGE_LIMIT) -> dict:
    return _local_call(
        {"cmd": "transcript", "id": session_id, "limit": limit},
        timeout=90,
    )


# ------------------------------------------------------------------ rendering


def _stamp(value: float) -> str:
    try:
        return time.strftime("%Y-%m-%d %H:%M", time.localtime(float(value)))
    except (TypeError, ValueError, OSError):
        return "-"


def tokens_total(session: dict) -> int:
    return int(session.get("tokens_input") or 0) + int(session.get("tokens_output") or 0)


def summary_line(session: dict) -> str:
    bits = [_stamp(session.get("updated") or 0)]
    if session.get("directory"):
        bits.append(str(session["directory"]))
    model = (session.get("model") or {}).get("label") or ""
    if model:
        bits.append(model)
    return " · ".join(bits)


def to_markdown(session: dict, messages: list[dict]) -> str:
    lines: list[str] = []
    title = session.get("title") or "(untitled)"
    lines.append(f"# {title}")
    lines.append("")
    meta = []
    if session.get("directory"):
        meta.append(f"`{session['directory']}`")
    model = (session.get("model") or {}).get("label")
    if model:
        meta.append(model)
    meta.append(_stamp(session.get("created") or 0))
    if session.get("cost"):
        meta.append(f"${float(session['cost']):.4f}")
    lines.append(" · ".join(meta))
    lines.append("")
    lines.append(f"Session `{session.get('id')}`")
    lines.append("")
    for message in messages:
        role = message.get("role")
        when = _stamp(message.get("time") or 0)
        if role == "user":
            lines.append(f"### You · {when}")
            lines.append("")
            lines.append(message.get("text") or "")
            for name in message.get("files") or []:
                lines.append(f"- file: `{name}`")
            lines.append("")
        elif role == "assistant":
            model_label = (message.get("model") or {}).get("label") or ""
            lines.append(f"### Assistant{' · ' + model_label if model_label else ''} · {when}")
            lines.append("")
            for part in message.get("parts") or []:
                kind = part.get("kind")
                if kind == "text":
                    lines.append(part.get("text") or "")
                elif kind == "reasoning":
                    lines.append("<details><summary>reasoning</summary>")
                    lines.append("")
                    lines.append(part.get("text") or "")
                    lines.append("")
                    lines.append("</details>")
                elif kind == "tool":
                    name = part.get("name") or "tool"
                    status = part.get("status") or ""
                    lines.append(f"- **{name}** ({status})")
                    if part.get("input"):
                        lines.append("")
                        lines.append("```json")
                        lines.append(str(part.get("input")))
                        lines.append("```")
                    if part.get("output"):
                        lines.append("")
                        lines.append("<details><summary>output</summary>")
                        lines.append("")
                        lines.append("```")
                        lines.append(str(part.get("output")))
                        lines.append("```")
                        lines.append("")
                        lines.append("</details>")
                lines.append("")
        else:
            note = message.get("text") or role
            lines.append(f"*{role}: {note}*")
            lines.append("")
    return "\n".join(lines).rstrip() + "\n"
