"""Custom prompt templates / slash commands for Cellium PC.

Ported from Android's ``PromptTemplateEntity`` + ``ProviderPresets.defaultPromptTemplates``.
Pure data + JSON storage (Qt-free). Stored in ``cerebrium_templates.json``.
"""

from __future__ import annotations

import time
import uuid
from pathlib import Path


DEFAULT_TEMPLATES = [
    {
        "id": "tpl_compact_builtin",
        "slash": "/compact",
        "title": "Compact Conversation Context",
        "prompt": (
            "Create a dense, accurate continuity summary of our entire conversation so far. "
            "Preserve all key decisions, user preferences, names, code snippets/paths, facts, "
            "and open tasks in clean bullet points so we can seamlessly continue from this "
            "checkpoint without losing context."
        ),
        "builtin": True,
    },
    {
        "id": "tpl_summarize",
        "slash": "/summarize",
        "title": "Summarize",
        "prompt": "Summarize the following text into crisp, high-signal bullet points with key takeaways:\n\n",
        "builtin": True,
    },
    {
        "id": "tpl_code_review",
        "slash": "/review",
        "title": "Code Review",
        "prompt": "Review this code for bugs, performance bottlenecks, edge cases, and clean refactors:\n\n",
        "builtin": True,
    },
    {
        "id": "tpl_explain",
        "slash": "/explain",
        "title": "Explain Simply",
        "prompt": "Explain this concept clearly from first principles with a concrete example:\n\n",
        "builtin": True,
    },
    {
        "id": "tpl_rewrite",
        "slash": "/polish",
        "title": "Polish Writing",
        "prompt": "Rewrite the following text so it is sharper, clearer, and natural while keeping my intent:\n\n",
        "builtin": True,
    },
    {
        "id": "tpl_brainstorm",
        "slash": "/ideas",
        "title": "Brainstorm 10 Ideas",
        "prompt": "Generate 10 creative, practical, non-obvious ideas for:\n\n",
        "builtin": True,
    },
]


def _storage_path() -> Path:
    # Lazy import keeps core modules independent at import time.
    from cellium.core import utils
    return Path(getattr(utils, "F_TEMPLATES", Path(utils._DATA_ROOT) / "cerebrium_templates.json"))


def normalize_slash(value: str) -> str:
    clean = str(value or "").strip()
    if not clean:
        raise ValueError("Template slash trigger cannot be empty.")
    if not clean.startswith("/"):
        clean = "/" + clean
    clean = "/" + re_strip(clean[1:])
    if clean == "/":
        raise ValueError("Template slash trigger needs a name after '/'.")
    return clean.lower()


def re_strip(text: str) -> str:
    return "".join(ch for ch in str(text) if not ch.isspace()).strip("/")


def _clean_entry(raw: dict) -> dict | None:
    if not isinstance(raw, dict):
        return None
    try:
        slash = normalize_slash(raw.get("slash") or raw.get("slashKey") or raw.get("trigger") or "")
    except ValueError:
        return None
    title = str(raw.get("title") or slash).strip() or slash
    prompt = str(raw.get("prompt") if "prompt" in raw else (raw.get("promptBody") or raw.get("body") or ""))
    return {
        "id": str(raw.get("id") or f"tpl_{uuid.uuid4().hex[:10]}"),
        "slash": slash,
        "title": title,
        "prompt": prompt,
        "builtin": bool(raw.get("builtin", False)),
    }


def _load_json() -> list[dict]:
    path = _storage_path()
    if not path.is_file():
        return []
    import json
    try:
        raw = json.loads(path.read_text(encoding="utf-8"))
    except Exception:
        return []
    if isinstance(raw, dict):
        raw = raw.get("templates") or []
    if not isinstance(raw, list):
        return []
    out = []
    for item in raw:
        entry = _clean_entry(item)
        if entry:
            out.append(entry)
    return out


def _save_json(entries: list[dict]) -> None:
    import json
    path = _storage_path()
    path.parent.mkdir(parents=True, exist_ok=True)
    tmp = path.with_suffix(path.suffix + ".tmp")
    tmp.write_text(json.dumps({"version": 1, "templates": entries}, ensure_ascii=False, indent=2), encoding="utf-8")
    tmp.replace(path)


def load_templates() -> list[dict]:
    """Return defaults + saved overrides, de-duplicated by slash trigger."""
    stored = _load_json()
    by_id = {str(item.get("id")): dict(item) for item in DEFAULT_TEMPLATES if isinstance(item, dict)}
    by_slash = {item["slash"]: item for item in by_id.values()}
    # Saved entries override defaults with the same id or slash.
    for item in stored:
        old = by_id.get(item["id"]) or by_slash.get(item["slash"])
        if old is not None:
            by_slash.pop(old["slash"], None)
        cleaned = dict(item)
        cleaned["builtin"] = bool(cleaned.get("builtin") or (old and old.get("builtin")))
        by_id[item["id"]] = cleaned
        by_slash[cleaned["slash"]] = cleaned
    ordered: list[dict] = []
    seen: set[str] = set()
    for default in DEFAULT_TEMPLATES:
        item = by_id.get(default["id"])
        if item and item["slash"] not in seen:
            ordered.append(item)
            seen.add(item["slash"])
    for item in stored:
        cur = by_id.get(item["id"])
        if cur and cur["slash"] not in seen:
            ordered.append(cur)
            seen.add(cur["slash"])
    return ordered


def save_templates(entries: list[dict]) -> list[dict]:
    cleaned: list[dict] = []
    seen_slashes: set[str] = set()
    for raw in entries:
        item = _clean_entry(raw)
        if not item or item["slash"] in seen_slashes:
            continue
        seen_slashes.add(item["slash"])
        cleaned.append(item)
    _save_json(cleaned)
    return cleaned


def reset_default_templates() -> list[dict]:
    entries = [dict(item) for item in DEFAULT_TEMPLATES]
    save_templates(entries)
    return entries


def find_template(command: str) -> dict | None:
    """Find a template by exact slash trigger (with or without trailing args)."""
    text = str(command or "").strip()
    if not text:
        return None
    head = text.split(None, 1)[0].lower()
    if not head.startswith("/"):
        head = "/" + head
    for item in load_templates():
        if item["slash"].lower() == head:
            return item
    return None


def expand_template_text(text: str) -> str | None:
    """If ``text`` starts with a template trigger, expand its prompt body.

    Bare ``/summarize`` becomes the prompt body. ``/summarize hello`` becomes
    the prompt body followed by the trailing user text.
    """
    raw = str(text or "").strip()
    if not raw.startswith("/"):
        return None
    template = find_template(raw)
    if template is None:
        return None
    parts = raw.split(None, 1)
    tail = parts[1].strip() if len(parts) > 1 else ""
    body = str(template.get("prompt") or "")
    if tail:
        return f"{body}{tail}" if body.endswith(("\n", " ")) else f"{body}\n{tail}"
    return body


def upsert_template(slash: str, title: str, prompt: str, template_id: str | None = None) -> dict:
    entries = load_templates()
    new_slash = normalize_slash(slash)
    target_id = template_id or f"tpl_{uuid.uuid4().hex[:10]}"
    for existing in entries:
        if existing["slash"] == new_slash and existing["id"] != target_id:
            raise ValueError(f"Template {new_slash} already exists.")
    entry = {
        "id": target_id,
        "slash": new_slash,
        "title": str(title or new_slash).strip() or new_slash,
        "prompt": str(prompt or ""),
        "builtin": False,
    }
    replaced = False
    for index, existing in enumerate(entries):
        if existing["id"] == target_id:
            entry["builtin"] = bool(existing.get("builtin", False))
            entries[index] = entry
            replaced = True
            break
    if not replaced:
        entries.append(entry)
    save_templates(entries)
    return entry


def delete_template(template_id: str) -> bool:
    entries = load_templates()
    kept = [item for item in entries if item["id"] != template_id]
    if len(kept) == len(entries):
        return False
    save_templates(kept)
    return True


def slug_for_title(title: str) -> str:
    base = re_strip(str(title or "template").lower())
    if not base:
        base = "template"
    return base if base.startswith("/") else "/" + base


def new_template_id() -> str:
    return f"tpl_{int(time.time() * 1000)}_{uuid.uuid4().hex[:6]}"
