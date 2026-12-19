"""Full portable JSON backup / restore for Cellium PC.

Pure data layer (Qt-free). Mirrors Android ``AppBackupManager`` and covers
settings, API keys (opt-in), chats, Arena sessions, personas, memory presets,
custom slash templates, analytics, and Illume artwork metadata.
"""

from __future__ import annotations

import copy
import json
import time
from pathlib import Path

BACKUP_FORMAT_VERSION = 2
SECRET_SETTING_KEYS = {
    "user_custom_keys",
    "kaggle_api_key",
    "kaggle_hf_token",
    "kaggle_civitai_token",
    "huggingface_token",
}


def _utils():
    from cellium.core import utils
    return utils


def _config():
    from cellium.core import config
    return config


def _read_json(path: Path, default):
    try:
        if Path(path).is_file():
            return json.loads(Path(path).read_text(encoding="utf-8"))
    except Exception:
        pass
    return copy.deepcopy(default)


def _write_json(path: Path, data) -> None:
    path = Path(path)
    path.parent.mkdir(parents=True, exist_ok=True)
    tmp = path.with_name(path.name + f".{int(time.time() * 1000)}.tmp")
    tmp.write_text(json.dumps(data, ensure_ascii=False, indent=2), encoding="utf-8")
    tmp.replace(path)


def _is_secret_setting(key: str) -> bool:
    low = str(key or "").lower()
    return key in SECRET_SETTING_KEYS or low.endswith("_api_key") or low.endswith("_token")


def strip_secret_settings(settings: dict) -> dict:
    out = {}
    for key, value in (settings or {}).items():
        if _is_secret_setting(key):
            continue
        out[key] = copy.deepcopy(value)
    return out


def _secret_view(settings: dict) -> dict:
    return {key: copy.deepcopy(value) for key, value in (settings or {}).items() if _is_secret_setting(key)}


def export_backup(
    settings: dict,
    sessions: dict | None = None,
    arena_sessions: dict | None = None,
    include_api_keys: bool = False,
    illume_artworks: list | None = None,
) -> dict:
    utils = _utils()
    config = _config()
    sessions = sessions if isinstance(sessions, dict) else _read_json(utils.F_SESSIONS, {})
    arena_sessions = arena_sessions if isinstance(arena_sessions, dict) else _read_json(getattr(utils, "F_ARENA", utils._DATA_ROOT / "cerebrium_arena.json"), {})
    presets = _read_json(utils.F_PRESETS, {})
    memory_presets = _read_json(utils.F_MEMPRESETS, {})
    analytics = _read_json(utils.F_ANALYTICS, {})
    templates_file = _read_json(getattr(utils, "F_TEMPLATES", utils._DATA_ROOT / "cerebrium_templates.json"), {})
    if isinstance(templates_file, dict):
        templates = templates_file.get("templates") or []
    elif isinstance(templates_file, list):
        templates = templates_file
    else:
        templates = []
    if not templates:
        try:
            from cellium.core import templates as templates_mod
            templates = templates_mod.load_templates()
        except Exception:
            templates = []
    if illume_artworks is None:
        illume_file = _read_json(getattr(utils, "F_ILLUME", utils._DATA_ROOT / "cerebrium_illume.json"), {})
        illume_artworks = illume_file.get("artworks", []) if isinstance(illume_file, dict) else (illume_file or [])
    exported_settings = copy.deepcopy(settings or {})
    if not include_api_keys:
        exported_settings = strip_secret_settings(exported_settings)
    return {
        "app": "Cel.Cellium",
        "platform": "pc",
        "formatVersion": BACKUP_FORMAT_VERSION,
        "appVersion": str(getattr(config, "APP_VERSION", "v2612.19.0")),
        "exportedAtMs": int(time.time() * 1000),
        "includesApiKeys": bool(include_api_keys),
        "settings": exported_settings,
        "sessions": sessions,
        "arenaSessions": arena_sessions,
        "personas": presets,
        "memories": memory_presets,
        "templates": templates,
        "analytics": analytics,
        "illumeArtworks": illume_artworks,
    }


def backup_to_json(payload: dict) -> str:
    return json.dumps(payload, ensure_ascii=False, indent=2)


def import_backup(payload: dict, write_to_disk: bool = True) -> dict:
    """Import a backup dict, merge with current state, optionally persist.

    Returns the merged live state plus a summary::

        {"summary": {...}, "settings": ..., "sessions": ..., ...}
    """
    if not isinstance(payload, dict):
        raise ValueError("Backup must be a JSON object.")
    version = int(payload.get("formatVersion") or 0)
    if version <= 0 or version > BACKUP_FORMAT_VERSION:
        raise ValueError(f"Unsupported backup formatVersion: {payload.get('formatVersion')!r}")
    utils = _utils()
    templates_mod = None
    try:
        from cellium.core import templates as templates_mod
    except Exception:
        templates_mod = None

    # ---- settings + secrets ----
    current_settings = _read_json(utils.F_SETTINGS, {})
    incoming_settings = payload.get("settings")
    if not isinstance(incoming_settings, dict):
        incoming_settings = {}
    if not payload.get("includesApiKeys"):
        incoming_settings = strip_secret_settings(incoming_settings)
    merged_settings = copy.deepcopy(current_settings)
    merged_settings.update(copy.deepcopy(incoming_settings))
    # Never wipe existing keys just because a keyless backup omitted them.
    existing_secrets = _secret_view(current_settings)
    if existing_secrets:
        merged_secrets = _secret_view(merged_settings)
        for key, value in existing_secrets.items():
            if not merged_secrets.get(key):
                merged_settings[key] = value

    # ---- sessions / arena ----
    current_sessions = _read_json(utils.F_SESSIONS, {})
    incoming_sessions = payload.get("sessions")
    merged_sessions = copy.deepcopy(current_sessions) if isinstance(current_sessions, dict) else {}
    sessions_restored = 0
    if isinstance(incoming_sessions, dict):
        for sid, session in incoming_sessions.items():
            if isinstance(session, dict):
                merged_sessions[str(sid)] = copy.deepcopy(session)
                sessions_restored += 1
    elif isinstance(incoming_sessions, list):
        # Also understand Android AppBackupManager's list shape.
        for index, session in enumerate(incoming_sessions):
            if isinstance(session, dict) and session.get("id"):
                sid = str(session["id"])
                merged_sessions[sid] = {
                    "title": session.get("title") or "Imported Chat",
                    "created": str(session.get("createdAtMs") or ""),
                    "last_active": str(session.get("updatedAtMs") or ""),
                    "pinned": bool(session.get("pinned", False)),
                    "imported_from": "android",
                    "memory": [],
                }
                sessions_restored += 1

    arena_path = getattr(utils, "F_ARENA", utils._DATA_ROOT / "cerebrium_arena.json")
    current_arena = _read_json(arena_path, {})
    merged_arena = copy.deepcopy(current_arena) if isinstance(current_arena, dict) else {}
    incoming_arena = payload.get("arenaSessions")
    arena_restored = 0
    if isinstance(incoming_arena, dict):
        for sid, arena in incoming_arena.items():
            if isinstance(arena, dict):
                merged_arena[str(sid)] = copy.deepcopy(arena)
                arena_restored += 1
    elif isinstance(incoming_arena, list):
        for arena in incoming_arena:
            if isinstance(arena, dict):
                sid = str(arena.get("id") or f"arena_{arena_restored}")
                merged_arena[sid] = copy.deepcopy(arena)
                arena_restored += 1

    # ---- presets / memory presets ----
    current_presets = _read_json(utils.F_PRESETS, {})
    merged_presets = copy.deepcopy(current_presets) if isinstance(current_presets, dict) else {}
    personas_restored = 0
    incoming_presets = payload.get("personas")
    if isinstance(incoming_presets, dict):
        for key, value in incoming_presets.items():
            merged_presets[str(key)] = copy.deepcopy(value)
            personas_restored += 1

    current_mem = _read_json(utils.F_MEMPRESETS, {})
    merged_mem = copy.deepcopy(current_mem) if isinstance(current_mem, dict) else {}
    memories_restored = 0
    incoming_mem = payload.get("memories")
    if isinstance(incoming_mem, dict):
        for key, value in incoming_mem.items():
            merged_mem[str(key)] = copy.deepcopy(value)
            memories_restored += 1

    # ---- templates ----
    incoming_templates = payload.get("templates")
    merged_templates = None
    templates_restored = 0
    if isinstance(incoming_templates, list) and templates_mod is not None:
        existing_tpls = templates_mod.load_templates()
        by_slash = {t["slash"]: dict(t) for t in existing_tpls}
        for raw in incoming_templates:
            if not isinstance(raw, dict):
                continue
            try:
                slash = templates_mod.normalize_slash(raw.get("slash") or raw.get("slashKey") or raw.get("trigger") or "")
            except ValueError:
                continue
            body = raw.get("prompt")
            if body is None:
                body = raw.get("promptBody") or raw.get("body") or ""
            by_slash[slash] = {
                "id": str(raw.get("id") or templates_mod.new_template_id()),
                "slash": slash,
                "title": str(raw.get("title") or slash).strip() or slash,
                "prompt": str(body or ""),
                "builtin": bool(raw.get("builtin", False)),
            }
            templates_restored += 1
        merged_templates = templates_mod.save_templates(list(by_slash.values()))

    # ---- analytics / illume ----
    incoming_analytics = payload.get("analytics")
    merged_analytics = copy.deepcopy(incoming_analytics) if isinstance(incoming_analytics, dict) else None

    existing_illume_path = getattr(utils, "F_ILLUME", utils._DATA_ROOT / "cerebrium_illume.json")
    existing_illume = _read_json(existing_illume_path, {"artworks": []})
    existing_artworks = existing_illume.get("artworks", []) if isinstance(existing_illume, dict) else (existing_illume or [])
    by_art_id = {str(a.get("id") or a.get("path") or i): dict(a) for i, a in enumerate(existing_artworks) if isinstance(a, dict)}
    incoming_art = payload.get("illumeArtworks")
    artworks_restored = 0
    if isinstance(incoming_art, list):
        for i, art in enumerate(incoming_art):
            if isinstance(art, dict):
                key = str(art.get("id") or art.get("path") or f"imported_{i}")
                by_art_id[key] = dict(art)
                artworks_restored += 1
    merged_artworks = list(by_art_id.values())

    if write_to_disk:
        _write_json(utils.F_SETTINGS, merged_settings)
        _write_json(utils.F_SESSIONS, merged_sessions)
        _write_json(arena_path, merged_arena)
        _write_json(utils.F_PRESETS, merged_presets)
        _write_json(utils.F_MEMPRESETS, merged_mem)
        if merged_analytics is not None:
            _write_json(utils.F_ANALYTICS, merged_analytics)
        _write_json(existing_illume_path, {"version": 1, "artworks": merged_artworks})

    return {
        "summary": {
            "sessionsRestored": sessions_restored,
            "arenaSessionsRestored": arena_restored,
            "personasRestored": personas_restored,
            "memoriesRestored": memories_restored,
            "templatesRestored": templates_restored,
            "artworksRestored": artworks_restored,
        },
        "settings": merged_settings,
        "sessions": merged_sessions,
        "arenaSessions": merged_arena,
        "personas": merged_presets,
        "memories": merged_mem,
        "templates": merged_templates,
        "analytics": merged_analytics if merged_analytics is not None else _read_json(utils.F_ANALYTICS, {}),
        "illumeArtworks": merged_artworks,
    }


def load_backup_file(path: str | Path) -> dict:
    return json.loads(Path(path).read_text(encoding="utf-8"))


def save_backup_file(path: str | Path, payload: dict) -> Path:
    target = Path(path)
    _write_json(target, payload)
    return target
