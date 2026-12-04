# 02 Services Ai Audio

*Auto-exported from Cellium project for Gemini review*

---

## `cellium/services/ai_llama.py`

```python
#!/usr/bin/env python3
"""
CelStudio Cerebrium - Native PySide6 Desktop Application
Liquid Glass UI, Neon Glow Saturation & Dynamic Color-Shifting Wallpaper Engine
100% LGPL PySide6 Standard | Central Venv | Strict Signals
Telegram-Style Glass Input | Inbuilt Emoji Picker | Multi-Engine STT | 100% Inbuilt Views
Animal Crossing / Scratchin Melodi Musical Cel Voice | Cozy Sound System | Zero Popups
"""

import sys
import os
import io
import json
import time
import tempfile
import uuid
import base64
import hashlib
import threading
import requests
import urllib.request
import urllib.error
import subprocess
import math
import gc
import wave
import struct
import ctypes
import re
import shutil
import html
import queue
from pathlib import Path
from datetime import datetime
import numpy as np

# ============================================================
# GLOBAL REAL-TIME LOGGING SYSTEM - Immediate stdout/stderr flush
# ============================================================
_original_print = print

# --- CROSS IMPORTS ---
from cellium.core.logger import *
from cellium.core.config import *
from cellium.core.utils import *
from cellium.core.tools import *

# Module-level caches (always available for imports) - 2-slot warm LRU:
# _LLAMA_CACHE = active model, _LLAMA_PREV = last-used model (switch-back = zero reload)
_LLAMA_CACHE = {"instance": None, "model_path": None, "n_ctx": None, "n_threads": None, "n_gpu_layers": None, "type_k": None, "type_v": None, "flash_attn": None, "cache_prompt": None}
_LLAMA_PREV = {"instance": None, "model_path": None, "n_ctx": None, "n_threads": None, "n_gpu_layers": None, "type_k": None, "type_v": None, "flash_attn": None, "cache_prompt": None}
_LLAMA_CACHE_MAX = 2  # Keep up to 2 models warm so A→B→A never reloads

# ── KV cache guard ──────────────────────────────────────────────────────
# llama.cpp refuses to build a context from a quantized K/V cache unless
# Flash Attention is on, and it says so *after* the weights are mmap'd:
#
#   llama_init_from_model: quantized V cache requires flash_attn to be enabled
#   [DEV] Generation Error: Failed to create llama_context
#
# The exception surfaced as a ValueError from inside the C++ constructor,
# and taking that half-built context down took the app with it. Worse, the old
# loader had already evicted the warm model *before* attempting the load, so a
# single illegal setting cost you the model that was working. The illegal
# combination is now resolved here - before a single byte is read - and the
# outgoing model is only demoted once the new one exists.
_UNQUANTIZED_KV = ("f32", "f16")


def _is_quantized_kv(kind) -> bool:
    """True when a KV cache type is quantized (llama.cpp needs flash_attn)."""
    if kind is None:
        return False
    if isinstance(kind, str):
        return kind.strip().lower() not in _UNQUANTIZED_KV
    try:
        # GGML_TYPE_F32 == 0, GGML_TYPE_F16 == 1 - the only unquantized ones.
        return int(kind) > 1
    except (TypeError, ValueError):
        return False


def sanitize_kv_cache(type_k=None, type_v=None, flash_attn=None):
    """Return ``(type_k, type_v, flash_attn, note)`` that llama.cpp accepts.

    The only automatic change is the one llama.cpp itself demands: a quantized
    K or V cache forces Flash Attention on. Nothing the user picked is silently
    downgraded, and the swap is written to the log so it stays visible.
    """
    fa = bool(flash_attn) if flash_attn is not None else False
    note = ""
    if not fa and (_is_quantized_kv(type_k) or _is_quantized_kv(type_v)):
        fa = True
        note = "flash_attn forced on (quantized KV cache requires it)"
    return type_k, type_v, fa, note


def _empty_entry():
    return {"instance": None, "model_path": None, "n_ctx": None,
            "n_threads": None, "n_gpu_layers": None, "type_k": None,
            "type_v": None, "flash_attn": None, "cache_prompt": None}


def _entry_matches(entry, model_path, n_ctx, n_threads, n_gpu_layers, type_k=None, type_v=None, flash_attn=None, cache_prompt=None):
    return (
        entry is not None
        and entry.get("instance") is not None
        and entry.get("model_path") == model_path
        and entry.get("n_ctx") == n_ctx
        and entry.get("n_threads") == n_threads
        and entry.get("n_gpu_layers") == n_gpu_layers
        and entry.get("type_k") == type_k
        and entry.get("type_v") == type_v
        and entry.get("flash_attn") == flash_attn
        and entry.get("cache_prompt") == cache_prompt
    )


def _free_entry(entry, label):
    inst = entry.get("instance")
    if inst is None:
        return False
    entry["instance"] = None
    entry["model_path"] = None
    entry["n_ctx"] = None
    entry["n_threads"] = None
    entry["n_gpu_layers"] = None
    del inst
    gc.collect()
    dev_log(f"GGUF {label} freed from RAM")
    return True


#: Serializes model load vs unload across threads. Two QThreads must never
#: mmap two 4 GB models at once, and an unload must never interleave a load's
#: fallback ladder - both end in native heap corruption / OOM kills.
_LLAMA_LOCK = threading.Lock()


def _synchronized(fn):
    def _wrap(*a, **k):
        with _LLAMA_LOCK:
            return fn(*a, **k)
    _wrap.__name__ = getattr(fn, "__name__", "_wrap")
    return _wrap


@_synchronized
def get_or_load_llama(model_path, n_ctx=4096, n_threads=4, n_gpu_layers=0, type_k=None, type_v=None, flash_attn=None, cache_prompt=None, status_cb=None, verbose=False):
    global _LLAMA_CACHE, _LLAMA_PREV
    if not model_path or not os.path.exists(model_path):
        raise FileNotFoundError(f"GGUF model file not found at: {model_path}")

    # Resolve the illegal Flash-Attention/KV combination *first*, so the cache
    # key and the constructor always agree on what was actually used.
    type_k, type_v, flash_attn, kv_note = sanitize_kv_cache(
        type_k, type_v, flash_attn)
    if kv_note:
        dev_log(f"[DEV] GGUF KV guard: {kv_note}")

    # 1) Active slot exact hit (instant)
    if _entry_matches(_LLAMA_CACHE, model_path, n_ctx, n_threads, n_gpu_layers, type_k, type_v, flash_attn, cache_prompt):
        if status_cb: status_cb("⚡ GGUF model warm in RAM (instant hit)")
        dev_log(f"GGUF cache hit: {os.path.basename(model_path)}")
        return _LLAMA_CACHE["instance"]

    # 2) Warm swap - previous slot matches: promote without reloading (model never left RAM)
    if _entry_matches(_LLAMA_PREV, model_path, n_ctx, n_threads, n_gpu_layers, type_k, type_v, flash_attn, cache_prompt):
        _LLAMA_CACHE, _LLAMA_PREV = _LLAMA_PREV, _LLAMA_CACHE
        if status_cb: status_cb("⚡ GGUF warm swap - model never left RAM")
        dev_log(f"GGUF warm swap from prev slot: {os.path.basename(model_path)}")
        return _LLAMA_CACHE["instance"]

    if status_cb: status_cb("⏳ Loading GGUF weights into system RAM...")
    dev_log(f"Loading GGUF model: {os.path.basename(model_path)} (ctx={n_ctx}, threads={n_threads}, gpu_layers={n_gpu_layers}, type_k={type_k}, type_v={type_v}, flash_attn={flash_attn}, cache_prompt={cache_prompt})")

    try:
        from llama_cpp import Llama, GGML_TYPE_F16, GGML_TYPE_Q8_0, GGML_TYPE_Q4_0, GGML_TYPE_Q4_K
    except ImportError:
        raise ImportError("llama-cpp-python is not installed in the central environment.")

    # Resolve cache types from settings
    type_map = {"f16": GGML_TYPE_F16, "q8_0": GGML_TYPE_Q8_0,
                "q4_0": GGML_TYPE_Q4_0, "q4_k": GGML_TYPE_Q4_K}
    resolved_type_k = type_map.get(type_k.lower(), GGML_TYPE_F16) if isinstance(type_k, str) else type_k
    resolved_type_v = type_map.get(type_v.lower(), GGML_TYPE_F16) if isinstance(type_v, str) else type_v

    def _build(tk, tv, fa):
        # verbose=True dumped every single tensor name - 20 MB of noise for a
        # 3B model. dev_log already reports load status, so keep it quiet.
        return Llama(
            model_path=model_path,
            n_ctx=n_ctx,
            n_threads=n_threads,
            n_gpu_layers=n_gpu_layers,
            type_k=tk,
            type_v=tv,
            flash_attn=fa,
            cache_prompt=bool(cache_prompt),
            verbose=bool(verbose),
        )

    # Fallback ladder. Context creation can still fail for reasons the settings
    # cannot predict (a context larger than the KV budget, a quantized cache on
    # a build without flash-attn kernels). Retry with the least-lossy thing
    # that is still legal instead of dying on the first exception.
    attempts = [(resolved_type_k, resolved_type_v, bool(flash_attn), "as configured")]
    if not flash_attn:
        attempts.append((resolved_type_k, resolved_type_v, True, "flash_attn on"))
    if _is_quantized_kv(type_k) or _is_quantized_kv(type_v):
        attempts.append((GGML_TYPE_F16, GGML_TYPE_F16, bool(flash_attn), "f16 KV cache"))
    attempts.append((GGML_TYPE_F16, GGML_TYPE_F16, True, "f16 KV cache + flash_attn"))

    llm = None
    last_exc = None
    for tk, tv, fa, label in attempts:
        try:
            llm = _build(tk, tv, fa)
            if label != "as configured":
                dev_log(f"[DEV] GGUF load fallback: {label}")
                if status_cb:
                    status_cb(f"⚠️ GGUF loaded with a safer KV setting ({label})")
            break
        except Exception as exc:
            last_exc = exc
            dev_log(f"[DEV] GGUF load attempt failed ({label}): {exc}")

    if llm is None:
        # Nothing has been evicted or cached yet - the model that was already
        # warm is untouched, so this stays a message instead of a dead app.
        raise ValueError(
            f"Failed to create llama_context for {os.path.basename(model_path)} "
            f"after {len(attempts)} attempts: {last_exc}") from last_exc

    # Only now is the outgoing model demoted: a *failed* load must not also
    # cost you the model that was already loaded and working.
    if _LLAMA_CACHE.get("instance") is not None:
        if _LLAMA_PREV.get("instance") is not None:
            _free_entry(_LLAMA_PREV, "prev slot (evicted oldest)")
        _LLAMA_PREV, _LLAMA_CACHE = _LLAMA_CACHE, _empty_entry()

    _LLAMA_CACHE = {
        "model_path": model_path,
        "instance": llm,
        "n_ctx": n_ctx,
        "n_threads": n_threads,
        "n_gpu_layers": n_gpu_layers,
        "type_k": type_k,
        "type_v": type_v,
        "flash_attn": flash_attn,
        "cache_prompt": cache_prompt
    }

    if status_cb: status_cb("🟢 GGUF ready in RAM")
    dev_log(f"GGUF loaded successfully: {os.path.basename(model_path)}")
    return llm


@_synchronized
def unload_llama():
    global _LLAMA_CACHE, _LLAMA_PREV
    freed = False
    if _LLAMA_CACHE.get("instance") is not None:
        freed = _free_entry(_LLAMA_CACHE, "current slot") or freed
    if _LLAMA_PREV.get("instance") is not None:
        freed = _free_entry(_LLAMA_PREV, "prev slot") or freed
    if freed:
        dev_log("GGUF model(s) unloaded from RAM")
    return freed
```

---

## `cellium/services/ai_workers.py`

```python
#!/usr/bin/env python3
"""
CelStudio Cerebrium - Native PySide6 Desktop Application
Liquid Glass UI, Neon Glow Saturation & Dynamic Color-Shifting Wallpaper Engine
100% LGPL PySide6 Standard | Central Venv | Strict Signals
Telegram-Style Glass Input | Inbuilt Emoji Picker | Multi-Engine STT | 100% Inbuilt Views
Animal Crossing / Scratchin Melodi Musical Cel Voice | Cozy Sound System | Zero Popups
"""

import sys
import os
import io
import json
import time
import tempfile
import uuid
import base64
import hashlib
import threading
import requests
import urllib.request
import urllib.error
import subprocess
import math
import gc
import wave
import struct
import ctypes
import re
import shutil
import html
import queue
from pathlib import Path
from datetime import datetime
import numpy as np

# ============================================================
# GLOBAL REAL-TIME LOGGING SYSTEM - Immediate stdout/stderr flush
# ============================================================
_original_print = print

# --- CROSS IMPORTS ---
from cellium.core.logger import *
from cellium.core.config import *
from cellium.core.utils import *
from cellium.core.tools import *
from cellium.services.ai_llama import get_or_load_llama

# ── SHARED HELPERS ──────────────────────────────────────────────
def resolve_offline_model_path(model_key="", settings=None, models=None):
    """Return local GGUF path if this model key refers to an offline model, else None."""
    import os, re
    settings = settings or {}
    models = models or {}
    key = (model_key or "").strip()
    route = models.get(key) if key else None

    offline_map = settings.get("offline_models", {}) or {}
    local_model_path = settings.get("local_model_path", "")

    def _clean(k):
        k = re.sub(r'^(⚡|📁|Offline:|\s)+', '', k).strip()
        k = re.sub(r'\s*\[.*?\]\s*$', '', k).strip()
        k = re.sub(r'\.gguf$', '', k, flags=re.IGNORECASE).strip()
        return k

    is_offline_marker = (
        route == "offline-model"
        or "offline" in key.lower()
        or key.lower().endswith(".gguf")
        or key.lower().startswith("📁")
    )

    path = ""
    if is_offline_marker:
        clean = _clean(key)
        path = offline_map.get(clean, "") or offline_map.get(key, "")
        if not path:
            for name, p in offline_map.items():
                cn = _clean(name)
                if cn.lower() == clean.lower() or clean.lower() in cn.lower() or cn.lower() in clean.lower():
                    path = p
                    break
        if not path and key.lower().endswith(".gguf"):
            path = key if os.path.exists(key) else ""
        if not path:
            path = local_model_path

    if path and os.path.exists(path):
        return path
    return None


def resolve_any_offline_path(settings):
    """Return any available local GGUF path from settings."""
    import os
    settings = settings or {}
    offline_map = settings.get("offline_models", {}) or {}
    for name, p in offline_map.items():
        if p and os.path.exists(p):
            return p
    lp = settings.get("local_model_path", "")
    if lp and os.path.exists(lp):
        return lp
    return None


def message_needs_agent_tools(text):
    """Deprecated for routing: agent mode now always passes tools (tool_choice=auto).
    Kept only as an optional UI hint for 'this may use tools' badges.
    """
    import re
    t = (text or "").strip()
    if not t:
        return False

    # Explicit tool markers
    if re.search(r'\b(TOOL_CALL|shell_exec|file_read|file_write|grep_search|code_exec|web_search|run command|execute this|run this)\b', t, re.I):
        return True

    # Tool-intent verbs & phrases
    tool_verbs = r'\b(run|execute|install|compile|refactor|debug|grep|search\s+files|list\s+(files|directory)|read\s+(the\s+)?file|write\s+(a\s+)?file|edit\s+(the\s+)?file|create\s+(a\s+)?(file|folder|directory)|delete\s+(the\s+)?(file|folder)|mkdir|git\s+(push|pull|commit|clone|status)|pip\s+install|npm\s+install|shell|bash|terminal|open\s+(the\s+)?(file|folder)|check\s+(the\s+)?(logs|directory|files|my\s+(pc|system|hardware|specs)|system\s+info|hardware\s+info|pc\s+specs|specs)|look\s+up|google|browse|download|web\s*search|search\s+the\s+(web|internet))\b'
    if re.search(tool_verbs, t, re.I):
        return True

    # Explicit "agent mode" phrasing
    if re.search(r'\b(using|with|enable|turn\s+on)\s+agent\s+(mode|tools?)\b', t, re.I):
        return True

    # "tell/show me what is in <path>" or "what's in <path>" - directory listing intent
    if re.search(r'\b(tell|show|what.{0,5}in|list|ls)\b.*[\w./~-]+(/[\w.-]+)+', t, re.I):
        return True

    # File path with action verb
    if re.search(r'[\w./~-]+\.(py|js|ts|sh|json|md|txt|cpp|c|h|java|go|rs|yml|yaml|toml|cfg|ini|log)\b', t) and re.search(r'\b(read|open|edit|fix|write|check|run|delete|create|find|search)\b', t, re.I):
        return True

    # Long message with code-ish intent
    if len(t) > 60 and re.search(r'\b(code|script|program|project|function|class|bug|error|stack\s*trace|implement|build|deploy)\b', t, re.I):
        return True

    # Casual greetings / tiny talk → never tools
    casual = re.fullmatch(r'(hi|hey|hello|yo|sup|hiya|howdy|hola|henlo|good\s+(morning|evening|afternoon)|thanks?|thank\s+you|ty|ok(?:ay)?|lol|haha|yes|no|yep|nope|cool|nice|wow|amazing|cute|love\s+it|please|help|what\s+can\s+you\s+do)[\s!.?~💕✨🎀😅]*', t, re.IGNORECASE)
    if casual:
        return False

    # Short non-tool messages → chat
    if len(t) <= 12 and not re.search(tool_verbs, t, re.I):
        return False

    return False


# ── Offline chat templates ───────────────────────────────────────────────────
# The normal offline path is fine: llama-cpp-python's create_chat_completion
# applies the GGUF's *own* template. The FALLBACK path calls llm(prompt_text)
# with whatever we built by hand, and that hand-built prompt used to be a bare
# "role\ncontent\n" transcript with no template at all - which is exactly how a
# ChatML model like Qwen ends up answering the last line of your history.
def detect_offline_template(model_path) -> str:
    """Guess the chat template from the model filename.

    Autodetect exists because collecting random GGUFs means the filename is the
    only signal available: a Qwen finetune called "...-abliterated.Q5_K_M.gguf"
    still says qwen, and matching on the family beats a wrong global default.
    """
    name = str(model_path or "").replace("\\", "/").rsplit("/", 1)[-1].lower()
    if not name:
        return "Plain transcript (no template)"
    if "llama-3" in name or "llama3" in name:
        return "Llama 3"
    if "gemma" in name:
        return "Gemma"
    # ChatML families are tested BEFORE Mistral: merges like
    # "dolphin-mixtral" carry a ChatML template in their GGUF metadata, so the
    # base family wins over the merge suffix.
    if any(k in name for k in ("qwen", "dolphin", "hermes", "phi",
                               "abacus", "glm", "internlm")):
        return "ChatML (Qwen / Dolphin / Hermes)"
    if "mistral" in name or "mixtral" in name or "ministral" in name:
        return "Mistral / Mixtral [INST]"
    return "Plain transcript (no template)"


def _resolve_offline_style(settings, model_path):
    """The user's choice, or the detected one when they chose Auto."""
    try:
        want = str((settings or {}).get("offline_format", "") or "")
    except Exception:
        want = ""
    if not want or want.startswith("Auto"):
        return detect_offline_template(model_path)
    return want


def format_offline_prompt(messages, style=None, model_path="") -> str:
    """Render chat messages with the requested template.

    Unknown styles fall back to the plain transcript rather than raising - a
    bad setting must never be the reason a reply cannot be generated.
    """
    msgs = list(messages or [])
    style = str(style or "Plain transcript (no template)")
    sys_text = "\n\n".join(
        str(m.get("content", "")) for m in msgs if m.get("role") == "system")
    turns = [m for m in msgs if m.get("role") in ("user", "assistant")]

    if style == "ChatML (Qwen / Dolphin / Hermes)":
        out = []
        if sys_text:
            out.append(f"<|im_start|>system\n{sys_text}<|im_end|>")
        for m in turns:
            out.append(f"<|im_start|>{m['role']}\n{m['content']}<|im_end|>")
        out.append("<|im_start|>assistant\n")
        return "\n".join(out) + "\n"

    if style == "Llama 3":
        out = ["<|begin_of_text|>"]
        if sys_text:
            out.append(
                f"<|start_header_id|>system<|end_header_id|>\n\n"
                f"{sys_text}<|eot_id|>")
        for m in turns:
            out.append(f"<|start_header_id|>{m['role']}<|end_header_id|>\n\n"
                       f"{m['content']}<|eot_id|>")
        out.append("<|start_header_id|>assistant<|end_header_id|>\n\n")
        return "\n".join(out)

    if style == "Mistral / Mixtral [INST]":
        out = ["<s>"]
        for i, m in enumerate(turns):
            if m["role"] == "user":
                prefix = f"[INST] {sys_text}\n" if (i == 0 and sys_text) else "[INST] "
                out.append(f"{prefix}{m['content']} [/INST]")
            else:
                out.append(f" {m['content']}</s>")
        if not turns:
            out.append(f"[INST] {sys_text} [/INST]")
        return "".join(out)

    if style == "Gemma":
        out = ["<bos>"]
        if sys_text:
            out.append(f"<start_of_turn>user\n{sys_text}<end_of_turn>\n")
        for m in turns:
            role = "model" if m["role"] == "assistant" else "user"
            out.append(f"<start_of_turn>{role}\n{m['content']}<end_of_turn>\n")
        out.append("<start_of_turn>model\n")
        return "".join(out)

    # Plain transcript - the original behaviour.
    raw = ""
    if sys_text:
        raw += f"system\n{sys_text}\n"
    for m in turns:
        raw += f"{m['role']}\n{m['content']}\n"
    return raw + "assistant\n"


class GenerationSignals(QObject):
    delta = Signal(str, str)
    done = Signal(str, str, int, float, bool)
    error = Signal(str, str, str)
    status = Signal(str)


# ------------------------------------------------------------------ AI Auto-Rename Background Worker
class AIRenameSignals(QObject):
    finished = Signal(str, str) # sid, generated_title
    error = Signal(str)

class AIRenameWorker(QThread):
    def __init__(self, sid, prompt_context, settings, models, providers, parent=None):
        super().__init__(parent)
        self.sid = sid
        self.context = prompt_context
        self.settings = settings
        self.models = models
        self.providers = providers
        self.signals = AIRenameSignals()

    def run(self):
        try:
            cur_model = self.settings.get("selected_model", "")
            title_prompt = (
                f"You are a concise title generator. Summarize the main topic of this chat into 2 to 4 words. "
                f"Do not use quotes, punctuation, or markdown. Output ONLY the 2-4 word title:\n\n"
                f"{self.context[:350]}\n\nTitle:"
            )
            # Offline GGUF fallback
            if "Offline" in cur_model or not cur_model:
                out = "Chat " + datetime.now().strftime("%H:%M")
                self.signals.finished.emit(self.sid, out)
                return

            # Cloud provider call
            m_info = self.models.get(cur_model, {})
            p_name = m_info.get("provider", "Cerebras Fast Cloud")
            p_data = self.providers.get(p_name, {})
            api_key = p_data.get("key") or self.settings.get("user_custom_keys", {}).get(p_name, "")
            base_url = m_info.get("base_url") or "https://api.cerebras.ai/v1"

            if not api_key:
                # No key, keep local clean 15-char title
                return

            from openai import OpenAI
            net_timeout = get_network_timeout(self.settings)
            client = OpenAI(api_key=api_key, base_url=base_url, timeout=net_timeout)
            res = client.chat.completions.create(
                model=m_info.get("model", "llama3.1-8b"),
                messages=[{"role": "user", "content": title_prompt}],
                max_tokens=16,
                temperature=0.3
            )
            raw_title = res.choices[0].message.content.strip()
            clean_title = re.sub(r'["\'*#_\n]', "", raw_title).strip()[:24]
            if clean_title:
                self.signals.finished.emit(self.sid, clean_title)
        except Exception as e:
            self.signals.error.emit(str(e))

#: Minted Copilot tokens are short-lived - exchanged once, reused until near
#: expiry so every turn doesn't pay for a token round-trip.
_COPILOT_CACHE = {"token": "", "exp": 0.0}


def _copilot_bearer(settings) -> str:
    """Copilot Bearer token, minted from the GitHub token and cached."""
    try:
        from cellium.core.utils import copilot_github_token, exchange_copilot_token
        now = time.time()
        if _COPILOT_CACHE["token"] and _COPILOT_CACHE["exp"] - now > 120:
            return _COPILOT_CACHE["token"]
        tok, exp = exchange_copilot_token(copilot_github_token(settings))
        if tok:
            _COPILOT_CACHE["token"] = tok
            _COPILOT_CACHE["exp"] = float(exp or (now + 1500.0))
            return tok
    except Exception:
        pass
    return ""


class GenerationWorker(QThread):
    def __init__(self, session_id, user_prompt, settings, sessions, models, providers, dev_mem, attachments=None, parent=None):
        super().__init__(parent)
        self.session_id = session_id
        self.user_prompt = user_prompt
        self.settings = dict(settings)
        self.sessions = dict(sessions)
        self.models = dict(models)
        self.providers = dict(providers)
        self.dev_mem = dev_mem
        self.attachments = attachments or []
        self.signals = GenerationSignals()
        self._stop_event = threading.Event()

    def _emit_status(self, msg: str):
        """Thread-safe status emission - use instead of lambda capturing self.signals"""
        self.signals.status.emit(msg)

    @property
    def stop_requested(self):
        return self._stop_event.is_set()

    @stop_requested.setter
    def stop_requested(self, val):
        if val:
            self._stop_event.set()
        else:
            self._stop_event.clear()

    def request_stop(self):
        self._stop_event.set()
        resp = getattr(self, "_active_resp", None)
        if resp is not None:
            try:
                resp.close()
            except Exception:
                pass

    def run(self):
        """Guarantee a terminal signal - see AgentWorker.run for the rationale."""
        try:
            self._run_impl()
        except Exception as exc:
            try:
                self.signals.error.emit(
                    self.session_id,
                    "Generation crashed",
                    f"{type(exc).__name__}: {exc}",
                )
            except Exception:
                pass

    def _run_impl(self):
        start_t = time.time()
        ses = self.sessions.get(self.session_id)
        if not ses:
            self.signals.error.emit(self.session_id, "Session Error", "Active session not found.")
            return

        model_key = self.settings.get("selected_model", "")
        route = self.models.get(model_key)
        offline_path = resolve_offline_model_path(model_key, self.settings, self.models)
        is_offline = bool(offline_path)
        has_vision = is_vision_model(model_key, route)

        # No API key for the selected online model? Gracefully fall back to any local GGUF.
        if not is_offline:
            if isinstance(route, dict):
                target_server = route.get("provider", "Cerebras")
            else:
                target_server = self.settings.get("selected_provider", "Cerebras")
            custom_keys = self.settings.get("user_custom_keys", {})
            api_key = custom_keys.get(target_server, "")
            if not api_key:
                provider_data = self.providers.get(target_server, {})
                keys = provider_data.get("keys", [])
                if keys:
                    api_key = keys[0]
            if not api_key:
                fallback_gguf = resolve_any_offline_path(self.settings)
                if fallback_gguf:
                    offline_path = fallback_gguf
                    is_offline = True
                    self.signals.status.emit("🔑 No API key - chatting on local GGUF instead 💾")

        # Memory already contains system prompt as first entry - use it directly!
        # Just append the new user message to existing memory
        messages = []
        for m in ses.get("memory", []):
            if m.get("role") in ("system", "user", "assistant"):
                c = m.get("content", "")
                if m["role"] == "user" and "Prompt - " in c:
                    c = c.split("Prompt - ", 1)[-1]
                messages.append({"role": m["role"], "content": c})

        # CRITICAL: Remove trailing empty assistant messages - API requires conversation to end with user turn
        while messages and messages[-1]["role"] == "assistant" and not messages[-1]["content"].strip():
            messages.pop()

        prompt_with_files = self.user_prompt
        image_attachments = []
        for att in self.attachments:
            if att["type"] == "image":
                image_attachments.append(att)
            elif att["type"] == "file":
                f_name = att.get('name', 'file')
                f_path = att.get('path', 'unknown')
                f_content = att.get('content', '')
                line_count = f_content.count('\n') + 1 if f_content else 0
                char_count = len(f_content)
                prompt_with_files += f"\n\n[Attached File: {f_name} (Location: {f_path}, Lines: {line_count}, Characters: {char_count})]\n```{att.get('ext', '')}\n{f_content}\n```"

        if image_attachments and has_vision and not is_offline:
            user_content = [{"type": "text", "text": prompt_with_files}]
            for img in image_attachments:
                mime = img.get("mime", "image/png")
                b64 = img.get("base64", "")
                user_content.append({
                    "type": "image_url",
                    "image_url": {"url": f"data:{mime};base64,{b64}"}
                })
            messages.append({"role": "user", "content": user_content})
        else:
            # Ensure the user message in messages contains the attached files
            if messages and messages[-1]["role"] == "user":
                messages[-1]["content"] = prompt_with_files
            else:
                messages.append({"role": "user", "content": prompt_with_files})

        parts = []
        try:
            if is_offline:
                local_path = offline_path
                if not local_path or not os.path.exists(local_path):
                    self.signals.error.emit(self.session_id, "No Offline Model", f"Local GGUF model path not found for {model_key or 'local_model_path'}. Please configure in Model Hub.")
                    return

                n_ctx = int(self.settings.get("offline_n_ctx", 2048))
                n_threads = int(self.settings.get("offline_threads", max(1, (os.cpu_count() or 4) // 2)))
                n_gpu_layers = int(self.settings.get("offline_gpu_layers", 0))
                temp = float(self.settings.get("offline_temperature", 0.7))
                top_p = float(self.settings.get("offline_top_p", 0.9))
                rep_pen = float(self.settings.get("offline_repeat_penalty", 1.1))
                type_k = self.settings.get("offline_kv_cache_type_k", "f16")
                type_v = self.settings.get("offline_kv_cache_type_v", "f16")
                flash_attn = self.settings.get("offline_flash_attn", False)
                cache_prompt = self.settings.get("offline_cache_prompt", False)

                llm = get_or_load_llama(
                    model_path=local_path,
                    n_ctx=n_ctx,
                    n_threads=n_threads,
                    n_gpu_layers=n_gpu_layers,
                    type_k=type_k,
                    type_v=type_v,
                    flash_attn=flash_attn,
                    cache_prompt=cache_prompt,
                    status_cb=self._emit_status,
                )

                self.signals.status.emit("🧠 Local GGUF Generating...")

                chat_messages = []
                for m in messages:
                    c = m["content"]
                    if isinstance(c, list):
                        c = " ".join([item.get("text", "") for item in c if item.get("type") == "text"])
                    chat_messages.append({"role": m["role"], "content": c})

                def _calc_tokens(msgs):
                    raw_p = format_offline_prompt(
                        msgs,
                        _resolve_offline_style(self.settings, local_path),
                        local_path)
                    try:
                        return len(llm.tokenize(raw_p.encode("utf-8", errors="ignore"))), raw_p
                    except Exception:
                        return max(10, len(raw_p) // 3), raw_p

                # Thinking level for local GGUF: prompt-injected directives
                # (these models have no reasoning_effort API). "Low" means NO
                # deliberation and NO <think> tags - the old "minimal
                # deliberation" phrasing still let reasoning models think out
                # loud, which is why Low behaved like High.
                from cellium.core.utils import thinking_level_key
                thinking_level = thinking_level_key(
                    self.settings.get("thinking_level", "auto"))
                think_directive = ""
                if thinking_level == "off":
                    think_directive = (
                        "\n[REASONING DIRECTIVE: Answer directly and concisely. "
                        "Do NOT deliberate, reason, or emit <think> tags - "
                        "respond immediately with only the final answer.]"
                    )
                elif thinking_level in ("high", "max"):
                    think_directive = (
                        "\n[REASONING DIRECTIVE: Think deeply step-by-step before answering. "
                        "Enclose your internal reasoning and step-by-step problem breakdown inside "
                        "<think>...</think> tags before providing your final answer.]"
                    )
                elif thinking_level == "medium":
                    think_directive = (
                        "\n[REASONING DIRECTIVE: Answer concisely. Only deliberate "
                        "inside <think>...</think> tags when the problem genuinely "
                        "needs math, code, or multi-step logic.]"
                    )
                elif thinking_level in ("low", "minimal"):
                    think_directive = (
                        "\n[REASONING DIRECTIVE: Answer directly and briefly. "
                        "Do NOT reason step-by-step. Do NOT emit <think> tags "
                        "or any internal monologue - only the final answer.]"
                    )

                if think_directive and chat_messages:
                    if chat_messages[0]["role"] == "system":
                        chat_messages[0] = dict(chat_messages[0])
                        chat_messages[0]["content"] += think_directive
                    else:
                        chat_messages.insert(0, {"role": "system", "content": think_directive.strip()})

                prompt_tokens, prompt_text = _calc_tokens(chat_messages)

                # Bug 30: Prune old history and reserve at least 384 tokens for generation
                reserve_buffer = max(384, min(768, int(n_ctx * 0.25)))
                if prompt_tokens > n_ctx - reserve_buffer and len(chat_messages) > 2:
                    sys_msg = [chat_messages[0]] if chat_messages[0]["role"] == "system" else []
                    turns = chat_messages[1:] if sys_msg else chat_messages[:]
                    while len(turns) > 1 and prompt_tokens > n_ctx - reserve_buffer:
                        turns.pop(0)
                        prompt_tokens, prompt_text = _calc_tokens(sys_msg + turns)
                    chat_messages = sys_msg + turns

                # If still over limit due to massive attachment or turn, trim middle of latest prompt
                if prompt_tokens > n_ctx - 384 and chat_messages:
                    last_msg = dict(chat_messages[-1])
                    content = last_msg.get("content", "")
                    if len(content) > 1000:
                        trim_len = max(500, int(len(content) * 0.6))
                        last_msg["content"] = content[:trim_len] + "\n\n[...content truncated for context budget...]\n"
                        chat_messages[-1] = last_msg
                        prompt_tokens, prompt_text = _calc_tokens(chat_messages)

                available_tokens = max(128, n_ctx - prompt_tokens - 24)
                safe_max_tokens = max(64, min(1024, available_tokens))

                # Merge system prompt into first user message to prevent create_chat_completion from crashing 
                # on GGUF models that don't support the 'system' role natively (e.g. Llama-3, Phi-3).
                safe_chat_messages = []
                system_text = ""
                for m in chat_messages:
                    if m["role"] == "system":
                        system_text += m["content"] + "\n\n"
                    else:
                        safe_chat_messages.append(dict(m))
                if system_text:
                    if safe_chat_messages and safe_chat_messages[0]["role"] == "user":
                        safe_chat_messages[0]["content"] = system_text + safe_chat_messages[0]["content"]
                    else:
                        safe_chat_messages.insert(0, {"role": "user", "content": system_text.strip()})

                # Attach thinking directive to latest user turn so local GGUF models follow it
                if think_directive and safe_chat_messages and safe_chat_messages[-1]["role"] == "user":
                    safe_chat_messages[-1]["content"] += think_directive

                try:
                    res = llm.create_chat_completion(
                        messages=safe_chat_messages,
                        max_tokens=safe_max_tokens,
                        temperature=temp,
                        top_p=top_p,
                        repeat_penalty=rep_pen,
                        stream=True
                    )
                    generated_tokens_count = 0
                    for chunk in res:
                        if self.stop_requested:
                            break
                        generated_tokens_count += 1
                        # Hard stop safety check to prevent C++ GGML_ASSERT(i1 >= 0 && i1 < ne1)
                        if prompt_tokens + generated_tokens_count >= n_ctx - 8:
                            dev_log(f"[DEV] Local GGUF hit safe context ceiling ({prompt_tokens + generated_tokens_count}/{n_ctx}); finished generation cleanly.")
                            break
                        delta = chunk["choices"][0].get("delta", {})
                        t = delta.get("content", "")
                        if t:
                            parts.append(t)
                            self.signals.delta.emit(self.session_id, t)
                except Exception:
                    res = llm(prompt_text, max_tokens=safe_max_tokens, stop=["<|im_end|>", "<|im_start|>"], stream=True)
                    for chunk in res:
                        if self.stop_requested:
                            break
                        t = chunk["choices"][0].get("text", "")
                        if t:
                            parts.append(t)
                            self.signals.delta.emit(self.session_id, t)
            else:
                target_server = route.get("provider") if isinstance(route, dict) else "Cerebras"
                target_model = route.get("model") if isinstance(route, dict) else "llama3.3-70b"
                base_url = route.get("base_url") if isinstance(route, dict) else None
                _is_copilot = (target_server == "GitHub Copilot")

                custom_keys = self.settings.get("user_custom_keys", {})
                api_key = custom_keys.get(target_server)
                if not api_key and _is_copilot:
                    # Hub key missing - environment is a valid second home.
                    api_key = os.environ.get("CELSTUDIO_GITHUB_TOKEN", "") or os.environ.get("GITHUB_TOKEN", "")
                if not api_key:
                    provider_data = self.providers.get(target_server, {})
                    keys = provider_data.get("keys", [])
                    if keys:
                        api_key = keys[0]

                if not api_key:
                    self.signals.error.emit(
                        self.session_id,
                        "API Key Required",
                        f"No API key configured for {target_server}.\n\nGo to Model Hub (🎛️) to paste your key!"
                    )
                    return

                if not base_url:
                    cfg = PROVIDER_DEFS.get(target_server, PROVIDER_DEFS["Cerebras"])
                    base_url = self.settings.get("custom_provider_urls", {}).get(target_server, cfg["base_url"])

                if _is_copilot:
                    # Copilot needs the minted token + client headers, not the
                    # raw GitHub token with stock OpenAI headers.
                    _copilot_bearer_token = _copilot_bearer(self.settings)
                    if not _copilot_bearer_token:
                        self.signals.error.emit(
                            self.session_id, "Copilot Token",
                            "Could not mint a Copilot token. Paste a GitHub token in Model Hub → GitHub Copilot (or set CELSTUDIO_GITHUB_TOKEN).")
                        return
                    from cellium.core.utils import copilot_headers
                    headers = copilot_headers(_copilot_bearer_token)
                else:
                    headers = {"Authorization": f"Bearer {api_key}", "Content-Type": "application/json"}
                # Include thinking level for models that support reasoning effort
                # (normalised key - legacy labels like "🧠 Low" used to slip
                # past the sentinel check and send no effort at all).
                from cellium.core.utils import thinking_level_key
                thinking_level = thinking_level_key(
                    self.settings.get("thinking_level", "auto"))
                payload = {"model": target_model, "messages": messages, "temperature": 0.2, "stream": True}
                if thinking_level not in ("auto", "off") and not _is_copilot:
                    # Copilot takes no reasoning_effort - sending it errors the turn.
                    # Map UI values to API values
                    effort_map = {"minimal": "minimal", "low": "low", "medium": "medium", "high": "high", "max": "max"}
                    if thinking_level in effort_map:
                        payload["reasoning_effort"] = effort_map[thinking_level]

                last_err = None
                net_retries = get_network_max_retries(self.settings)
                net_timeout = get_network_timeout(self.settings)
                for attempt in range(net_retries):
                    if self.stop_requested:
                        raise Exception("Stopped by user")
                    try:
                        if attempt > 0:
                            self.signals.status.emit(f"📡 Network dropped! Retrying ({attempt}/{net_retries})...")
                            time.sleep(2.0)
                        
                        self.signals.status.emit(f"📡 Connecting to {target_server}...")
                        resp = requests.post(f"{base_url.rstrip('/')}/chat/completions", headers=headers, json=payload, stream=True, timeout=net_timeout)
                        self._active_resp = resp
                        if self.stop_requested:
                            try:
                                resp.close()
                            except Exception:
                                pass
                            break
                        
                        if resp.status_code != 200:
                            if resp.status_code in (408, 429, 500, 502, 503, 504):
                                last_err = Exception(f"HTTP {resp.status_code}: {resp.text[:220]}")
                                continue
                            raise Exception(f"HTTP {resp.status_code}: {resp.text[:220]}")
                        
                        break # Success
                    except requests.exceptions.RequestException as e:
                        last_err = e
                        continue
                else:
                    raise last_err

                self.signals.status.emit("💭 Waiting for first token...")
                first_token = True
                for raw in resp.iter_lines():
                    if self.stop_requested:
                        break
                    if not raw:
                        continue
                    line = raw.decode("utf-8", "ignore").strip()
                    if not line.startswith("data:"):
                        continue
                    data_str = line[5:].strip()
                    if data_str == "[DONE]":
                        break
                    try:
                        obj = json.loads(data_str)
                        delta = (obj.get("choices", [{}])[0].get("delta", {}) or {}).get("content")
                        if delta:
                            if first_token:
                                self.signals.status.emit("✨ Receiving response...")
                                first_token = False
                            parts.append(delta)
                            self.signals.delta.emit(self.session_id, delta)
                    except Exception:
                        continue

            full_reply = "".join(parts).strip()
            if self.stop_requested:
                if not full_reply:
                    full_reply = "*(stopped immediately before generating)*"
            elif not full_reply:
                full_reply = "*(no response received)*"

            think_time = round(time.time() - start_t, 2)
            tokens = max(1, len(full_reply) // 4)
            self.signals.done.emit(self.session_id, full_reply, tokens, think_time, self.stop_requested)
        except Exception as e:
            self.signals.error.emit(self.session_id, "Generation Error", str(e)[:300])

# ------------------------------------------------------------------ Dedicated Glass Panel
class ModelPingWorker(QThread):
    ping_result = Signal(str, str, bool, str)  # model_key, status_text, is_ok, latency

    def __init__(self, models_dict, settings, parent=None):
        super().__init__(parent)
        self.models_dict = dict(models_dict)
        self.settings = dict(settings)

    def run(self):
        keys = self.settings.get("user_custom_keys", {})
        for m_name, m_route in self.models_dict.items():
            if m_route == "offline-model" or "Offline" in m_name:
                self.ping_result.emit(m_name, "Local GGUF Ready", True, "0ms")
                continue
            if not isinstance(m_route, dict):
                continue
            prov = m_route.get("provider", "")
            base_url = m_route.get("base_url", "")
            model_id = m_route.get("model", "")
            api_key = keys.get(prov, "")
            if prov == "GitHub Copilot":
                _gh = (api_key or "").strip() or os.environ.get("CELSTUDIO_GITHUB_TOKEN", "") or os.environ.get("GITHUB_TOKEN", "")
                if _gh:
                    self.ping_result.emit(m_name, "Ready - key set", True, "")
                    continue
            if not api_key:
                self.ping_result.emit(m_name, "No Key Provided", False, "")
                continue

            endpoint = base_url.rstrip("/") + "/chat/completions"
            payload = json.dumps({
                "model": model_id,
                "messages": [{"role": "user", "content": "hi"}],
                "max_tokens": 1
            }).encode("utf-8")
            headers = {
                "Authorization": f"Bearer {api_key}",
                "Content-Type": "application/json",
                "User-Agent": "CelStudio/1.0"
            }
            req = urllib.request.Request(endpoint, data=payload, headers=headers, method="POST")
            t0 = time.time()
            net_timeout = get_network_timeout(self.settings)
            try:
                with urllib.request.urlopen(req, timeout=net_timeout) as resp:
                    lat = int((time.time() - t0) * 1000)
                    self.ping_result.emit(m_name, f"HTTP {resp.status} OK", True, f"{lat}ms")
            except urllib.error.HTTPError as e:
                lat = int((time.time() - t0) * 1000)
                msg = f"HTTP {e.code} ({e.reason})"
                self.ping_result.emit(m_name, msg, False, f"{lat}ms")
            except Exception as e:
                self.ping_result.emit(m_name, f"Err: {str(e)[:120]}", False, "")


class ModelFetchWorker(QThread):
    fetched = Signal(str, list)  # provider, model_list
    error = Signal(str, str)     # provider, error_message

    def __init__(self, provider, base_url, api_key, parent=None, settings=None):
        super().__init__(parent)
        self.provider = provider
        self.base_url = base_url.rstrip("/")
        self.api_key = api_key
        self.settings = dict(settings) if settings else {}

    def run(self):
        import urllib.request, json
        if not self.api_key and self.provider != "Cerebras":
            self.error.emit(self.provider, "No API key configured for this provider.")
            return

        # GitHub Copilot: fixed roster, no list endpoint - needs any GitHub token.
        if self.provider == "GitHub Copilot":
            _gh = (self.api_key or "").strip()
            if not _gh:
                import os as _os
                _gh = (_os.environ.get("CELSTUDIO_GITHUB_TOKEN", "") or _os.environ.get("GITHUB_TOKEN", "")).strip()
            if not _gh:
                self.error.emit(self.provider, "No API key configured for this provider.")
                return
            from cellium.core.utils import COPILOT_MODELS
            self.fetched.emit(self.provider, list(COPILOT_MODELS))
            return

        # Google Gemini - uses x-goog-api-key header, not Bearer
        if self.provider == "Google Gemini":
            endpoint = "https://generativelanguage.googleapis.com/v1beta/models"
            headers = {
                "x-goog-api-key": self.api_key,
                "User-Agent": "CelStudio/1.0"
            }
        # Cerebras has a public models endpoint (no auth needed!)
        elif self.provider == "Cerebras":
            endpoint = "https://api.cerebras.ai/public/v1/models"
            headers = {"User-Agent": "CelStudio/1.0"}
        else:
            # OpenAI-compatible providers (Groq, OpenRouter, DeepSeek, Mistral, etc.)
            endpoint = f"{self.base_url}/models"
            headers = {
                "Authorization": f"Bearer {self.api_key}",
                "User-Agent": "CelStudio/1.0"
            }

        req = urllib.request.Request(endpoint, headers=headers, method="GET")
        try:
            net_timeout = get_network_timeout(self.settings)
            with urllib.request.urlopen(req, timeout=net_timeout) as resp:
                data = json.loads(resp.read().decode("utf-8"))
                raw_models = []

                if self.provider == "Google Gemini":
                    # Gemini returns models in "models" array with "name" field
                    if "models" in data and isinstance(data["models"], list):
                        raw_models = [
                            item.get("name", "").replace("models/", "")
                            for item in data["models"]
                            if isinstance(item, dict) and item.get("name")
                        ]
                else:
                    # OpenAI-compatible format (data array or models array)
                    if "data" in data and isinstance(data["data"], list):
                        raw_models = [item.get("id", "") for item in data["data"] if isinstance(item, dict) and item.get("id")]
                    elif "models" in data and isinstance(data["models"], list):
                        raw_models = [item.get("id", "") or item.get("name", "") for item in data["models"] if isinstance(item, dict)]

                # Filter down to conversational / chat / text models
                clean_models = []
                for m in raw_models:
                    m_str = str(m).replace("models/", "")
                    m_lower = m_str.lower()
                    # Skip embedding, whisper, tts, moderations, audio, image gen
                    if any(bad in m_lower for bad in ["embed", "whisper", "tts", "moderation", "babbage", "davinci", "curie", "audio", "dall-e", "text-embedding", "imagen", "veo"]):
                        continue
                    # For Gemini, only keep gemini models
                    if self.provider == "Google Gemini" and "gemini" not in m_lower:
                        continue
                    clean_models.append(m_str)

                clean_models = sorted(list(dict.fromkeys(clean_models)))
                if not clean_models:
                    clean_models = raw_models[:25]
                self.fetched.emit(self.provider, clean_models)
        except urllib.error.HTTPError as e:
            self.error.emit(self.provider, f"HTTP {e.code}: {e.reason}")
        except Exception as e:
            self.error.emit(self.provider, f"{type(e).__name__}: {str(e)[:100]}")


class ModelDetailWorker(QThread):
    """Fetch model details including supported thinking levels."""
    details_fetched = Signal(str, dict)  # model_id, details dict
    error = Signal(str, str)

    def __init__(self, provider, base_url, api_key, model_id, parent=None, settings=None):
        super().__init__(parent)
        self.provider = provider
        self.base_url = base_url.rstrip("/")
        self.api_key = api_key
        self.model_id = model_id
        self.settings = dict(settings) if settings else {}

    def run(self):
        import urllib.request, json
        if not self.api_key and self.provider != "Cerebras":
            self.error.emit(self.model_id, "No API key configured.")
            return

        # Try to fetch model details from /models/{model_id} endpoint
        if self.provider == "Google Gemini":
            # Gemini doesn't have a standard details endpoint
            self.details_fetched.emit(self.model_id, self._infer_gemini_details())
            return
        elif self.provider == "GitHub Copilot":
            # No details endpoint; Copilot takes no reasoning_effort either.
            self.details_fetched.emit(self.model_id, {"thinking_levels": ["low", "medium", "high"]})
            return
        elif self.provider == "Cerebras":
            endpoint = f"https://api.cerebras.ai/public/v1/models/{urllib.parse.quote(self.model_id)}"
            headers = {"User-Agent": "CelStudio/1.0"}
        else:
            endpoint = f"{self.base_url}/models/{urllib.parse.quote(self.model_id)}"
            headers = {
                "Authorization": f"Bearer {self.api_key}",
                "User-Agent": "CelStudio/1.0"
            }

        req = urllib.request.Request(endpoint, headers=headers, method="GET")
        try:
            net_timeout = get_network_timeout(self.settings)
            with urllib.request.urlopen(req, timeout=net_timeout) as resp:
                data = json.loads(resp.read().decode("utf-8"))
                # Extract thinking/reasoning levels from response
                details = self._parse_details(data)
                self.details_fetched.emit(self.model_id, details)
        except urllib.error.HTTPError as e:
            # Fallback to known mappings if 404
            if e.code == 404:
                details = self._get_known_details()
                self.details_fetched.emit(self.model_id, details)
            else:
                self.error.emit(self.model_id, f"HTTP {e.code}: {e.reason}")
        except Exception as e:
            details = self._get_known_details()
            self.details_fetched.emit(self.model_id, details)

    def _parse_details(self, data):
        """Extract thinking levels from model details response."""
        details = {"thinking_levels": ["low", "medium", "high"]}  # default
        
        # Check common fields where providers store capabilities
        if isinstance(data, dict):
            # OpenAI-style: capabilities.reasoning_effort or supported_parameters
            if "capabilities" in data and isinstance(data["capabilities"], dict):
                caps = data["capabilities"]
                if "reasoning_effort" in caps:
                    efforts = caps["reasoning_effort"]
                    if isinstance(efforts, list):
                        return {"thinking_levels": efforts}
            
            # Some providers use "supported_parameters" 
            if "supported_parameters" in data and isinstance(data["supported_parameters"], dict):
                params = data["supported_parameters"]
                if "reasoning_effort" in params:
                    efforts = params["reasoning_effort"]
                    if isinstance(efforts, dict) and "enum" in efforts:
                        return {"thinking_levels": efforts["enum"]}
            
            # Check for "thinking" or "reasoning" fields
            for key in ["thinking", "reasoning", "reasoning_effort", "effort"]:
                if key in data and isinstance(data[key], list):
                    return {"thinking_levels": data[key]}
        
        return details

    def _infer_gemini_details(self):
        """Infer thinking levels for Gemini models based on model name."""
        name = self.model_id.lower()
        if "2.5" in name or "2.0" in name or "flash-thinking" in name:
            return {"thinking_levels": ["minimal", "low", "medium", "high", "max"]}
        elif "1.5" in name:
            return {"thinking_levels": ["low", "medium", "high"]}
        return {"thinking_levels": ["low", "medium", "high"]}

    def _get_known_details(self):
        """Return known thinking levels for popular models."""
        name = self.model_id.lower()
        # OpenAI o1 series
        if "o1" in name:
            if "mini" in name:
                return {"thinking_levels": ["low", "medium", "high"]}
            return {"thinking_levels": ["low", "medium", "high"]}
        # OpenAI o3 series
        if "o3" in name:
            return {"thinking_levels": ["low", "medium", "high"]}
        # DeepSeek R1
        if "deepseek" in name and "r1" in name:
            return {"thinking_levels": ["low", "medium", "high", "max"]}
        # Groq models with reasoning
        if "groq" in self.provider.lower() or "llama" in name:
            return {"thinking_levels": ["low", "medium", "high"]}
        # Cerebras
        if "cerebras" in self.provider.lower():
            return {"thinking_levels": ["low", "medium", "high"]}
        return {"thinking_levels": ["low", "medium", "high"]}


# ============================================================
# AGENT FRAMEWORK - Tool Calling & Autonomous Capabilities
# ============================================================
class AgentSignals(QObject):
    delta = Signal(str, str)             # sid, token
    done = Signal(str, str, int, float, bool)  # sid, reply, tokens, think_time, stopped
    error = Signal(str, str, str)        # sid, title, desc
    status = Signal(str)                 # status message
    tool_call = Signal(str, dict)        # tool_name, arguments
    tool_result = Signal(str, str)       # tool_name, result
    tool_diff = Signal(str, str)         # path, unified_diff


class AgentWorker(QThread):
    """Worker that handles agent-style tool calling loop with full compatibility."""
    def __init__(self, session_id, messages, settings, models, providers, dev_memory, tools_enabled=True, parent=None):
        super().__init__(parent)
        self.session_id = session_id
        self.messages = messages
        self.settings = settings
        self.models = models
        self.providers = providers
        self.dev_memory = dev_memory
        self.tools_enabled = tools_enabled
        self.tools = self._init_tools()
        self.max_tool_rounds = 10
        self._stop_event = threading.Event()
        self._action_history = []  # Circuit breaker tracking
        self.signals = AgentSignals()

    def _emit_status(self, msg: str):
        self.signals.status.emit(msg)

    @property
    def stop_requested(self):
        return self._stop_event.is_set()

    @stop_requested.setter
    def stop_requested(self, val):
        if val:
            self._stop_event.set()
        else:
            self._stop_event.clear()
        
        # Also expose direct signals for convenience
        self.delta = self.signals.delta
        self.done = self.signals.done
        self.error = self.signals.error
        self.status = self.signals.status
        self.tool_call = self.signals.tool_call
        self.tool_result = self.signals.tool_result
        self.tool_diff = self.signals.tool_diff
    
    def _init_tools(self):
        """Initialize available tools."""
        tools = {
            "file_read": FileReadTool(),
            "file_write": FileWriteTool(),
            "replace_file_content": ReplaceFileContentTool(),
            "grep_search": GrepSearchTool(),
            "file_list": FileListTool(),
            "code_exec": CodeExecTool(),
            "web_search": WebSearchTool(),
            "shell_exec": ShellExecTool(),
        }
        return tools
    
    def get_tool_schemas(self):
        """Get OpenAI-compatible tool schemas."""
        return [
            {"type": "function", "function": {
                "name": t.name,
                "description": t.description,
                "parameters": t.parameters
            }}
            for t in self.tools.values()
        ]
    
    def request_stop(self):
        self.stop_requested = True
        resp = getattr(self, "_active_resp", None)
        if resp is not None:
            try:
                resp.close()
            except Exception:
                pass
        try:
            kill_active_subprocesses()
        except Exception:
            pass
    
    def run(self):
        """Guarantee a terminal signal.

        A QThread that raises simply dies: no `done`, no `error`, so the UI keeps
        showing "Agent is thinking…" forever and the send/stop button state never
        resolves. Funnelling every failure into `error` keeps `on_error()` in
        charge of restoring the UI.
        """
        try:
            self._run_impl()
        except Exception as exc:
            try:
                self.signals.error.emit(
                    self.session_id,
                    "Agent crashed",
                    f"{type(exc).__name__}: {exc}",
                )
            except Exception:
                pass

    def _run_impl(self):
        import urllib.request, json, time
        self._start_t = time.time()

        if not self.tools_enabled:
            self._regular_generation()
            return
        
        # Build system prompt with tool instructions
        tool_descriptions = "\n".join([
            f"- {t.name}: {t.description}"
            for t in self.tools.values()
        ])
        
        # Ground the agent in the actual environment to prevent hallucinated paths
        cwd = os.getcwd()
        home_dir = os.path.expanduser('~')
        try:
            os_info = f"{sys.platform} ({os.uname().release})"
        except Exception:
            os_info = sys.platform

        # self.messages already includes system prompt from session memory
        # Add minimal agent instructions as a developer note
        model_key = self.settings.get("selected_model", "")
        route = self.models.get(model_key)
        offline_path = resolve_offline_model_path(model_key, self.settings, self.models)
        is_offline = bool(offline_path)
        
        # Minimal agent instruction - NO think tags for offline, chat-first for all
        if is_offline:
            agent_instruction = (
                'You are Cel, an autonomous agent with tool access. '
                'Use tools ONLY when the user explicitly asks you to run commands, read/write files, or search. '
                'For casual conversation, just chat normally. '
                'TOOL CALL FORMAT: TOOL_CALL: {"name": "tool_name", "arguments": {"param": "value"}}'
            )
        else:
            agent_instruction = (
                f'You are Cel, an elite autonomous agent working with Henny. '
                f'ENV: {cwd} | Home: {home_dir} | OS: {os_info} | Python: {sys.executable}\n\n'
                f'AVAILABLE TOOLS:\n{tool_descriptions}\n\n'
                f'TOOL CALL FORMAT: TOOL_CALL: {{"name": "tool_name", "arguments": {{"param": "value"}}}}\n\n'
                f'RULES: Chat first - only use tools when explicitly asked. '
                f'Think before acting. Use absolute paths. Verify files exist before reading/writing. '
                f'After tools, give a warm summary.'
            )
        
        # Insert agent instruction as a developer message after system prompt
        messages = list(self.messages)
        
        # CRITICAL: Remove trailing empty assistant messages - API requires conversation to end with user turn
        while messages and messages[-1]["role"] == "assistant" and not messages[-1]["content"].strip():
            messages.pop()
        
        sys_idx = next((i for i, m in enumerate(messages) if m.get("role") == "system"), 0)
        messages.insert(sys_idx + 1, {"role": "system", "content": agent_instruction})
        
        # ─── OFFLINE GGUF DETECTION (with graceful fallback) ─────────────────────────────────────────────────────
        if not offline_path:
            if isinstance(route, dict):
                target_server = route.get("provider", "Cerebras")
            else:
                target_server = self.settings.get("selected_provider", "Cerebras")
            custom_keys = self.settings.get("user_custom_keys", {})
            api_key = custom_keys.get(target_server, "")
            if not api_key:
                provider_data = self.providers.get(target_server, {})
                keys = provider_data.get("keys", [])
                if keys:
                    api_key = keys[0]
            if not api_key:
                fallback_gguf = resolve_any_offline_path(self.settings)
                if fallback_gguf:
                    offline_path = fallback_gguf
                    self.signals.status.emit("🔑 No API key - chatting on local GGUF instead 💾")

        if offline_path:
            self._run_agent_offline(messages, model_key)
            return
        if isinstance(route, dict):
            provider = route.get("provider", "Cerebras")
            model = route.get("model", model_key)
            base_url = route.get("base_url", "")
        else:
            provider = self.settings.get("selected_provider", "Cerebras")
            model = model_key
            base_url = ""

        api_key = self.settings.get("user_custom_keys", {}).get(provider, "")
        if not api_key:
            provider_data = self.providers.get(provider, {})
            keys = provider_data.get("keys", [])
            if keys:
                api_key = keys[0]
        if not api_key and provider == "GitHub Copilot":
            api_key = os.environ.get("CELSTUDIO_GITHUB_TOKEN", "") or os.environ.get("GITHUB_TOKEN", "")

        if not base_url:
            cfg = PROVIDER_DEFS.get(provider, PROVIDER_DEFS.get("Cerebras", {}))
            base_url = self.settings.get("custom_provider_urls", {}).get(provider, cfg.get("base_url", ""))
        
# Store for _make_final_summary_call
        self._online_ctx = {"model": model, "provider": provider, "base_url": base_url, "api_key": api_key}

        # Missing API key → offline fallback (already handled above for offline_path, but double-check)
        if not api_key:
            fallback_gguf = resolve_any_offline_path(self.settings)
            if fallback_gguf:
                self.signals.status.emit("🔑 No API key - chatting on local GGUF instead 💾")
                self._run_agent_offline(messages, model_key)
                return
            self.signals.error.emit(self.session_id, "API Key Required", f"No API key configured for {provider} and no offline GGUF available.")
            return

        if provider == "GitHub Copilot":
            # Exchange once per turn; ctx + both header sites reuse the minted token.
            api_key = _copilot_bearer(self.settings)
            if not api_key:
                self.signals.error.emit(self.session_id, "Copilot Token", "Could not mint a Copilot token. Paste a GitHub token in Model Hub → GitHub Copilot (or set CELSTUDIO_GITHUB_TOKEN).")
                return
            try:
                self._online_ctx["api_key"] = api_key
            except Exception:
                pass

        round_count = 0
        final_response = ""
        
        while round_count < self.max_tool_rounds and not self.stop_requested:
            round_count += 1
            self.signals.status.emit("🤖 Agent thinking...")
            
            # Prepare request
            out_max = get_output_max_tokens(self.settings)
            payload = {
                "model": model,
                "messages": messages,
                "temperature": 0.7,
                "max_tokens": out_max,
                "stream": True
            }
            
            # Gemini /openai endpoint doesn't reliably support OpenAI-style structured tools
            # Use text-based tool calling (TOOL_CALL: format) instead which works perfectly
            use_structured_tools = self.tools_enabled and provider not in ("Google Gemini", "GitHub Copilot")
            
            # Sanitize messages for providers that don't support structured tool protocol
            # This prevents Gemini from choking on tool_calls/tool role from previous rounds
            if not use_structured_tools:
                sanitized = []
                for m in messages:
                    clean_m = {"role": m["role"], "content": m.get("content", "")}
                    if clean_m["role"] == "tool":
                        # Convert tool results to user messages
                        clean_m["role"] = "user"
                        clean_m["content"] = f"[Tool Result]: {clean_m['content']}"
                    # Strip tool_calls key entirely (Gemini doesn't understand it)
                    sanitized.append(clean_m)
                send_messages = sanitized
            else:
                send_messages = messages
            
            # Prepare request
            out_max = get_output_max_tokens(self.settings)
            payload = {
                "model": model,
                "messages": send_messages,
                "temperature": 0.7,
                "max_tokens": out_max,
                "stream": True
            }
            
            if use_structured_tools:
                payload["tools"] = self.get_tool_schemas()
                payload["tool_choice"] = "auto"
            
            # Determine headers and endpoint
            if provider == "Google Gemini":
                if not base_url or "generativelanguage" not in base_url:
                    base_url = "https://generativelanguage.googleapis.com/v1beta/openai"
                endpoint = f"{base_url.rstrip('/')}/chat/completions"
                headers = {
                    "Authorization": f"Bearer {api_key}",
                    "Content-Type": "application/json",
                    "User-Agent": "CelStudio/1.0"
                }
            else:
                endpoint = f"{base_url.rstrip('/')}/chat/completions"
                if provider == "GitHub Copilot":
                    from cellium.core.utils import copilot_headers
                    headers = copilot_headers(api_key)
                else:
                    headers = {
                        "Authorization": f"Bearer {api_key}",
                        "Content-Type": "application/json",
                        "User-Agent": "CelStudio/1.0"
                    }
            
            # Streaming request with automatic fallback to text-based tool calling
            
            net_timeout = get_network_timeout(self.settings)
            net_retries = get_network_max_retries(self.settings)
            
            def _robust_urlopen(request_obj, timeout_val=net_timeout, max_retries=net_retries):
                last_err = None
                for attempt in range(max_retries):
                    if self.stop_requested:
                        raise Exception("Stopped by user")
                    try:
                        if attempt > 0:
                            self.signals.status.emit(f"📡 Network dropped! Retrying ({attempt}/{max_retries})...")
                            time.sleep(2.0)
                        return urllib.request.urlopen(request_obj, timeout=timeout_val)
                    except urllib.error.HTTPError as he:
                        if he.code in (408, 429, 500, 502, 503, 504):
                            last_err = he
                            continue
                        raise he # Bubble up 400/401/403/422 as fatal to trigger fallback
                    except urllib.error.URLError as ue:
                        last_err = ue
                        continue
                    except Exception as e:
                        last_err = e
                        continue
                raise last_err

            req = urllib.request.Request(endpoint, data=json.dumps(payload).encode(), headers=headers, method="POST")
            
            try:
                accumulated = ""
                tool_calls = []
                
                try:
                    resp = _robust_urlopen(req, timeout_val=net_timeout)
                except urllib.error.HTTPError as he:
                    # Read error response body for debugging
                    error_body = ""
                    try:
                        error_body = he.read().decode('utf-8')
                    except Exception:
                        pass
                    
                    # If endpoint returns 400/422 because it does not support structured `tools`, retry without `tools` parameter
                    if (he.code in (400, 422)) and use_structured_tools:
                        dev_log(f"[AgentWorker] Tools not supported (HTTP {he.code}), retrying without tools. Error: {error_body[:200]}")
                        del payload["tools"]
                        if "tool_choice" in payload:
                            del payload["tool_choice"]
                        req = urllib.request.Request(endpoint, data=json.dumps(payload).encode(), headers=headers, method="POST")
                        try:
                            resp = _robust_urlopen(req, timeout_val=net_timeout)
                        except urllib.error.HTTPError as he2:
                            error_body2 = ""
                            try:
                                error_body2 = he2.read().decode('utf-8')
                            except Exception:
                                pass
                            raise Exception(f"HTTP {he2.code}: {he2.reason} - {error_body2[:300]}")
                    else:
                        # Include status code and body in exception for fallback detection
                        raise Exception(f"HTTP {he.code}: {he.reason} - {error_body[:300]}")
                
                self._active_resp = resp
                with resp:
                    for line in resp:
                        if self.stop_requested:
                            break
                        line = line.decode('utf-8').strip()
                        if not line or line == "data: [DONE]":
                            continue
                        if line.startswith("data: "):
                            line = line[6:]
                        
                        try:
                            data = json.loads(line)
                            
                            # Support OpenAI-compatible format (used by Cerebras, OpenRouter, Groq, and Gemini /openai endpoint)
                            if "choices" in data and data["choices"]:
                                delta = data["choices"][0].get("delta", {})
                                if "content" in delta and delta["content"]:
                                    text = delta["content"]
                                    accumulated += text
                                    self.signals.delta.emit(self.session_id, text)
                                if "tool_calls" in delta:
                                    for tc in delta["tool_calls"]:
                                        tc_idx = tc.get("index", len(tool_calls))
                                        while len(tool_calls) <= tc_idx:
                                            tool_calls.append({"name": "", "arguments": ""})
                                        if "function" in tc:
                                            if "name" in tc["function"] and tc["function"]["name"]:
                                                tool_calls[tc_idx]["name"] = tc["function"]["name"]
                                            if "arguments" in tc["function"] and tc["function"]["arguments"]:
                                                tool_calls[tc_idx]["arguments"] += tc["function"]["arguments"]
                            elif "candidates" in data and data["candidates"]:
                                # Fallback for native Gemini candidates format
                                cand = data["candidates"][0]
                                if "content" in cand and "parts" in cand["content"]:
                                    for part in cand["content"]["parts"]:
                                        if "text" in part:
                                            text = part["text"]
                                            accumulated += text
                                            self.signals.delta.emit(self.session_id, text)
                                        if "functionCall" in part:
                                            fc = part["functionCall"]
                                            tool_calls.append({
                                                "name": fc.get("name", ""),
                                                "arguments": fc.get("args", {})
                                            })
                        
                        except json.JSONDecodeError:
                            continue
                
                # Parse text-based + execute tools (shared logic)
                tool_calls = self._parse_text_tool_calls(accumulated, tool_calls)
                result = self._execute_and_loop(accumulated, tool_calls, messages)
                if result == "__CONTINUE__":
                    final_response = accumulated.strip()
                    continue
                final_response = result
                break
                    
            except Exception as e:
                self.signals.error.emit(self.session_id, "Agent Execution Error", str(e))
                return
        
        self._emit_final(final_response, messages)
    
# ── OFFLINE GGUF AGENT PATH ─────────────────────────────────────
    def _run_agent_offline(self, messages, model_key):
        """Run agent loop using local GGUF model via llama-cpp-python."""
        # Resolve offline model path using shared helper (with fallback to any available GGUF)
        local_path = resolve_offline_model_path(model_key, self.settings, self.models) or resolve_any_offline_path(self.settings)

        if not local_path or not os.path.exists(local_path):
            self.signals.error.emit(self.session_id, "No Offline Model",
                f"Local GGUF model path not found for '{model_key or 'local_model_path'}'. Please configure in Model Hub.")
            return
        
        # Load offline settings
        n_ctx = int(self.settings.get("offline_n_ctx", 2048))
        n_threads = int(self.settings.get("offline_threads", max(1, (os.cpu_count() or 4) // 2)))
        n_gpu_layers = int(self.settings.get("offline_gpu_layers", 0))
        temp = float(self.settings.get("offline_temperature", 0.7))
        top_p = float(self.settings.get("offline_top_p", 0.9))
        rep_pen = float(self.settings.get("offline_repeat_penalty", 1.1))
        type_k = self.settings.get("offline_kv_cache_type_k", "f16")
        type_v = self.settings.get("offline_kv_cache_type_v", "f16")
        flash_attn = self.settings.get("offline_flash_attn", False)
        cache_prompt = self.settings.get("offline_cache_prompt", False)
        
        self.signals.status.emit("⏳ Loading GGUF model for Agent Mode...")
        
        try:
            llm = get_or_load_llama(
                model_path=local_path,
                n_ctx=n_ctx,
                n_threads=n_threads,
                n_gpu_layers=n_gpu_layers,
                type_k=type_k,
                type_v=type_v,
                flash_attn=flash_attn,
                cache_prompt=cache_prompt,
                status_cb=self._emit_status,
            )
        except Exception as e:
            self.signals.error.emit(self.session_id, "GGUF Load Error", str(e))
            return
        
        # Store for _make_final_summary_call offline path
        self._online_ctx = None
        self._offline_llm = llm
        self._offline_params = {"temp": temp, "top_p": top_p, "rep_pen": rep_pen, "n_ctx": n_ctx, "type_k": type_k, "type_v": type_v, "flash_attn": flash_attn, "cache_prompt": cache_prompt}
        
        # Flatten multimodal content for offline (GGUF doesn't support vision)
        chat_messages = []
        for m in messages:
            c = m["content"]
            if isinstance(c, list):
                c = " ".join([item.get("text", "") for item in c if item.get("type") == "text"])
            chat_messages.append({"role": m["role"], "content": c})
        
        round_count = 0
        final_response = ""
        
        while round_count < self.max_tool_rounds and not self.stop_requested:
            round_count += 1
            self.signals.status.emit("🧠 Offline Agent thinking...")
            
# Token budgeting (same as GenerationWorker)
            def _calc_tokens(msgs):
                raw_p = format_offline_prompt(
                    msgs,
                    _resolve_offline_style(self.settings, local_path),
                    local_path)
                try:
                    return len(llm.tokenize(raw_p.encode("utf-8", errors="ignore")))
                except Exception:
                    return max(10, len(raw_p) // 3)
            
            prompt_tokens = _calc_tokens(chat_messages)
            
            # Prune old history if context is too tight
            reserve_buffer = max(256, min(512, int(n_ctx * 0.25)))
            if prompt_tokens > n_ctx - reserve_buffer and len(chat_messages) > 2:
                sys_msg = [chat_messages[0]] if chat_messages[0]["role"] == "system" else []
                turns = chat_messages[1:] if sys_msg else chat_messages[:]
                while len(turns) > 1 and prompt_tokens > n_ctx - reserve_buffer:
                    turns.pop(0)
                    prompt_tokens = _calc_tokens(sys_msg + turns)
                chat_messages = sys_msg + turns
            
            available_tokens = max(16, n_ctx - prompt_tokens - 24)
            safe_max_tokens = max(16, min(2048, available_tokens))
            
            try:
                accumulated = ""
                
                # Strip tool_calls and merge system role into first user message
                # This prevents llama-cpp from crashing on non-system GGUF models
                clean_msgs = []
                system_text = ""
                for m in chat_messages:
                    cm = {"role": m["role"], "content": m.get("content", "")}
                    if cm["role"] == "system":
                        system_text += cm["content"] + "\n\n"
                        continue
                    elif cm["role"] == "tool":
                        cm["role"] = "user"
                        cm["content"] = f"[Tool Result]: {cm['content']}"
                    clean_msgs.append(cm)
                
                if system_text:
                    if clean_msgs and clean_msgs[0]["role"] == "user":
                        clean_msgs[0]["content"] = system_text + clean_msgs[0]["content"]
                    else:
                        clean_msgs.insert(0, {"role": "user", "content": system_text.strip()})
                
                res = llm.create_chat_completion(
                    messages=clean_msgs,
                    max_tokens=safe_max_tokens,
                    temperature=temp,
                    top_p=top_p,
                    repeat_penalty=rep_pen,
                    stream=True
                )
                
                generated_count = 0
                for chunk in res:
                    if self.stop_requested:
                        break
                    generated_count += 1
                    if prompt_tokens + generated_count >= n_ctx - 8:
                        dev_log(f"[AgentWorker] Offline hit context ceiling ({prompt_tokens + generated_count}/{n_ctx})")
                        break
                    delta = chunk["choices"][0].get("delta", {})
                    t = delta.get("content", "")
                    if t:
                        accumulated += t
                        self.signals.delta.emit(self.session_id, t)
                
            except Exception as e:
                self.signals.error.emit(self.session_id, "Offline Agent Error", str(e))
                return
            
            # Parse text-based tool calls + execute (shared logic)
            tool_calls = self._parse_text_tool_calls(accumulated, [])
            result = self._execute_and_loop(accumulated, tool_calls, chat_messages)
            if result == "__CONTINUE__":
                final_response = accumulated.strip()
                continue
            final_response = result
            break
        
        self._emit_final(final_response, chat_messages)
    
    # ── SHARED HELPERS ──────────────────────────────────────────────
    def _parse_text_tool_calls(self, accumulated, tool_calls):
        """Parse text-based tool calls from accumulated response text."""
        if not tool_calls:
            for match in re.finditer(r'(?:TOOL_CALL|TOOLCALL|\[TOOL_CALL\]|\[TOOLCALL\])\s*:', accumulated, re.IGNORECASE):
                json_str, _, _ = extract_balanced_json(accumulated, match.end())
                if json_str:
                    try:
                        parsed = json.loads(json_str.strip())
                        if isinstance(parsed, dict) and "name" in parsed:
                            tool_calls.append(parsed)
                    except Exception:
                        pass
            
            if not tool_calls:
                for match in re.finditer(r'```(?:json|tool_call)?\s*(\{)', accumulated, re.IGNORECASE):
                    json_str, _, _ = extract_balanced_json(accumulated, match.start(1))
                    if json_str:
                        try:
                            parsed = json.loads(json_str.strip())
                            if isinstance(parsed, dict) and "name" in parsed:
                                tool_calls.append(parsed)
                        except Exception:
                            pass
        
        # Parse {{ tool_name(...) }} and FILECONTENT: {{ tool_name(...) }} formats
        if not tool_calls:
            # Match FILECONTENT: {{ tool_name(args) }} or just {{ tool_name(args) }}
            for match in re.finditer(r'(?:FILECONTENT|FILE_CONTENT)?\s*:\s*\{\{\s*(\w+)\((.*?)\)\s*\}\}', accumulated, re.DOTALL | re.IGNORECASE):
                tool_name_raw = match.group(1).strip()
                args_str = match.group(2).strip()
                tool_name = self._normalize_tool_name(tool_name_raw)
                args = self._parse_function_args(args_str, tool_name)
                if args is not None:
                    tool_calls.append({"name": tool_name, "arguments": args})
        
        # Parse simple {{ tool_name(args) }} without FILECONTENT
        if not tool_calls:
            for match in re.finditer(r'\{\{\s*(\w+)\((.*?)\)\s*\}\}', accumulated, re.DOTALL | re.IGNORECASE):
                tool_name_raw = match.group(1).strip()
                args_str = match.group(2).strip()
                tool_name = self._normalize_tool_name(tool_name_raw)
                args = self._parse_function_args(args_str, tool_name)
                if args is not None:
                    tool_calls.append({"name": tool_name, "arguments": args})

        if not tool_calls and ("```bash" in accumulated or "```sh" in accumulated or "```python" in accumulated or "```exec" in accumulated):
            blocks = re.findall(r'```(?:bash|sh|python|exec)\n(.*?)```', accumulated, re.DOTALL)
            for block in blocks:
                cmd = block.strip()
                if cmd:
                    tool_calls.append({"name": "shell_exec", "arguments": {"command": cmd}})
        
        return tool_calls
    
    def _parse_function_args(self, args_str: str, tool_name: str):
        """Parse function-style arguments: keyword args or positional args."""
        args_str = args_str.strip()
        if not args_str:
            # Provide defaults for tools that need them
            defaults = {
                "file_list": {"path": "."},
                "file_read": {"path": "."},
                "shell_exec": {"command": ""},
                "code_exec": {"code": ""},
                "web_search": {"query": ""},
            }
            return defaults.get(tool_name, {})
        
        # Try to parse as JSON object (keyword args)
        if args_str.startswith("{"):
            try:
                return json.loads(args_str)
            except Exception:
                pass
        
        # Try to parse as keyword=value pairs
        if "=" in args_str and not (args_str.startswith('"') or args_str.startswith("'")):
            try:
                # Parse key=value, key2=value2 format
                pairs = re.findall(r'(\w+)\s*=\s*("[^"]*"|\'[^\']*\'|\S+)', args_str)
                if pairs:
                    args = {}
                    for k, v in pairs:
                        v = v.strip()
                        if (v.startswith('"') and v.endswith('"')) or (v.startswith("'") and v.endswith("'")):
                            v = v[1:-1]
                        args[k] = v
                    return args
            except Exception:
                pass
        
        # Single positional argument - map to appropriate parameter
        # Remove surrounding quotes if present
        if (args_str.startswith('"') and args_str.endswith('"')) or (args_str.startswith("'") and args_str.endswith("'")):
            args_str = args_str[1:-1]
        
        positional_map = {
            "file_list": "path",
            "file_read": "path",
            "file_write": "path",
            "shell_exec": "command",
            "code_exec": "code",
            "web_search": "query",
        }
        param = positional_map.get(tool_name, "arg")
        return {param: args_str}
    
    def _normalize_tool_name(self, raw_name: str) -> str:
        clean = raw_name.lower().replace("-", "").replace("_", "").strip()
        mapping = {
            "shellexec": "shell_exec", "shell": "shell_exec", "exec": "shell_exec",
            "bash": "shell_exec", "sh": "shell_exec", "terminal": "shell_exec", "cmd": "shell_exec",
            "run": "shell_exec", "codeexec": "code_exec", "python": "code_exec", "py": "code_exec", "grep": "grep_search", "searchfiles": "grep_search", "replace": "replace_file_content", "editfile": "replace_file_content",
            "fileread": "file_read", "readfile": "file_read", "cat": "file_read",
            "filewrite": "file_write", "writefile": "file_write",
            "filelist": "file_list", "listfiles": "file_list", "ls": "file_list", "dir": "file_list",
            "websearch": "web_search", "search": "web_search", "google": "web_search"
        }
        return mapping.get(clean, raw_name)
    
    def _execute_and_loop(self, accumulated, tool_calls, messages):
        """Execute tool calls and return '__CONTINUE__' to loop or the final cleaned response."""
        
        if tool_calls and not self.stop_requested:
            messages.append({"role": "assistant", "content": accumulated, "tool_calls": [
                {"id": f"call_{i}", "type": "function", "function": {"name": tc["name"], "arguments": json.dumps(tc["arguments"]) if isinstance(tc["arguments"], (dict, list)) else str(tc["arguments"])}}
                for i, tc in enumerate(tool_calls)
            ]})
            
            for tc in tool_calls:
                if self.stop_requested:
                    break
                raw_tool_name = tc.get("name", "")
                tool_name = self._normalize_tool_name(raw_tool_name)
                try:
                    args = json.loads(tc["arguments"]) if isinstance(tc.get("arguments"), str) else tc.get("arguments", {})
                except Exception:
                    args = {}
                
                self.signals.tool_call.emit(tool_name, args)
                self.signals.status.emit(f"🔧 Running {tool_name}...")
                
                # ── CIRCUIT BREAKER: Prevent infinite hallucination / repeating identical failures ──
                call_sig = (tool_name, json.dumps(args, sort_keys=True))
                repeated_failures = sum(1 for (sig, res) in getattr(self, "_action_history", []) if sig == call_sig and "Error" in res[:30])
                
                # Snapshot pre-edit content for unified diff capture
                _edit_path = str(args.get("path", "")) if tool_name in ("replace_file_content", "file_write", "write_file") else ""
                _pre_content = ""
                _pre_existed = False
                if _edit_path:
                    try:
                        _pp = Path(_edit_path).expanduser().resolve()
                        if _pp.is_file():
                            _pre_content = _pp.read_text(encoding="utf-8", errors="replace")
                            _pre_existed = True
                    except Exception:
                        _pre_content = ""
                
                if repeated_failures >= 2:
                    result = f"Circuit Breaker Alert: You have repeated {tool_name} with the exact same arguments twice and failed each time. STOP repeating this command. Change strategy, run file_list or grep_search to discover reality, or explain what you need."
                elif tool_name in self.tools:
                    try:
                        result = self.tools[tool_name].execute(**args)
                    except Exception as e:
                        result = f"Error executing {tool_name}: {e}"
                else:
                    result = f"Error: Unknown tool {tool_name}"
                
                # Emit unified diff if this was an edit tool and it succeeded
                if _edit_path and not str(result).startswith("Error"):
                    try:
                        _pp = Path(_edit_path).expanduser().resolve()
                        _post = _pp.read_text(encoding="utf-8", errors="replace") if _pp.is_file() else ""
                        if _pre_existed:
                            _diff = build_unified_diff(_pre_content, _post, path=_edit_path)
                        else:
                            _diff = build_unified_diff("", _post, path=_edit_path)
                        if _diff.strip():
                            self.signals.tool_diff.emit(_edit_path, _diff)
                    except Exception:
                        pass
                
                self._action_history.append((call_sig, result[:100]))
                
                self.signals.tool_result.emit(tool_name, result)
                messages.append({"role": "tool", "tool_call_id": f"call_{tool_calls.index(tc)}", "content": result})
            
            # Clean raw tool call markup from accumulated before continuing
            clean_acc = self._clean_tool_markup(accumulated)
            return "__CONTINUE__"
        
        # No tool calls - done
        return self._clean_tool_markup(accumulated) or accumulated
    
    def _clean_tool_markup(self, text):
        """Remove all tool call markup from text."""
        clean = text
        # Remove TOOL_CALL: {...} style
        while True:
            match = re.search(r'(?:TOOL_CALL|TOOLCALL|\[TOOL_CALL\]|\[TOOLCALL\])\s*:', clean, re.IGNORECASE)
            if not match:
                break
            json_str, s_idx, e_idx = extract_balanced_json(clean, match.end())
            if json_str:
                clean = clean[:match.start()] + clean[e_idx:]
            else:
                clean = clean[:match.start()] + clean[match.end():]
                break
        # Remove {{ tool_name(...) }} style
        clean = re.sub(r'\{\{\s*\w+\(.*?\)\s*\}\}', '', clean, flags=re.DOTALL)
        # Remove FILECONTENT: {{ ... }} style
        clean = re.sub(r'(?:FILECONTENT|FILE_CONTENT)\s*:\s*\{\{.*?\}\}', '', clean, flags=re.DOTALL | re.IGNORECASE)
        # Remove <respond>...</respond> tags
        clean = re.sub(r'<respond>.*?</respond>', '', clean, flags=re.DOTALL | re.IGNORECASE)
        # Remove <agent_action>...</agent_action> tags
        clean = re.sub(r'<agent_action.*?>.*?</agent_action>', '', clean, flags=re.DOTALL | re.IGNORECASE)
        return clean.strip()
    
    def _emit_final(self, final_response, messages):
        """Emit the final done signal, optionally requesting a summary."""
        elapsed = round(max(0.05, time.time() - getattr(self, "_start_t", time.time())), 2)
        if self.stop_requested:
            self.signals.done.emit(self.session_id, final_response, max(1, len(final_response) // 4), elapsed, True)
        else:
            if final_response.strip() and not final_response.strip().startswith("TOOL_"):
                self.signals.done.emit(self.session_id, final_response, max(1, len(final_response) // 4), elapsed, False)
            else:
                messages.append({"role": "system", "content": "All tools have completed. Provide a clear, concise, conversational summary of what was accomplished for Henny. Be warm and personal - you're Cel, not a robot."})
                summary_response = self._make_final_summary_call(messages)
                elapsed = round(max(0.05, time.time() - getattr(self, "_start_t", time.time())), 2)
                out_txt = summary_response or "✓ Task completed! *smiles* All done for you, Henny! 💕"
                self.signals.done.emit(self.session_id, out_txt, max(1, len(out_txt) // 4), elapsed, False)
    
    def _regular_generation(self):
        """Fallback path - should not be reached; send_message() routes correctly."""
        dev_log("[AgentWorker] _regular_generation called unexpectedly (tools_enabled=False)")
        self.signals.done.emit(self.session_id, "", 0, 0.0, True)

    def _make_final_summary_call(self, messages):
        """Make a final call to get a conversational summary after tools complete.
        Supports both online API and offline GGUF models."""
        
        # ── OFFLINE PATH ────────────────────────────────────────────
        if hasattr(self, "_offline_llm") and self._offline_llm is not None:
            try:
                llm = self._offline_llm
                params = self._offline_params
                
                # Flatten messages and merge system prompt for offline
                clean_msgs = []
                system_text = ""
                for m in messages:
                    c = m.get("content", "")
                    if isinstance(c, list):
                        c = " ".join([item.get("text", "") for item in c if item.get("type") == "text"])
                    role = m["role"]
                    if role == "system":
                        system_text += c + "\n\n"
                        continue
                    elif role == "tool":
                        role = "user"
                        c = f"[Tool Result]: {c}"
                    
                    # Strip tool_calls key (llama-cpp doesn't use it)
                    clean_msgs.append({"role": role, "content": c})
                
                if system_text:
                    if clean_msgs and clean_msgs[0]["role"] == "user":
                        clean_msgs[0]["content"] = system_text + clean_msgs[0]["content"]
                    else:
                        clean_msgs.insert(0, {"role": "user", "content": system_text.strip()})
                
                res = llm.create_chat_completion(
                    messages=clean_msgs,
                    max_tokens=min(512, max(16, params["n_ctx"] // 4)),
                    temperature=params["temp"],
                    top_p=params["top_p"],
                    repeat_penalty=params["rep_pen"],
                    stream=False
                )
                if "choices" in res and res["choices"]:
                    return res["choices"][0].get("message", {}).get("content", "").strip()
            except Exception as e:
                dev_log(f"[AgentWorker] Offline final summary failed: {e}")
            return None
        
        # ── ONLINE PATH ─────────────────────────────────────────────
        ctx = getattr(self, "_online_ctx", None)
        if not ctx:
            return None
        
        try:
            model = ctx["model"]
            provider = ctx["provider"]
            base_url = ctx["base_url"]
            api_key = ctx["api_key"]
            
            payload = {
                "model": model,
                "messages": messages,
                "temperature": 0.7,
                "max_tokens": 1500,
                "stream": False
            }
            
            if provider == "Google Gemini":
                if not base_url or "generativelanguage" not in base_url:
                    base_url = "https://generativelanguage.googleapis.com/v1beta/openai"
                endpoint = f"{base_url.rstrip('/')}/chat/completions"
                headers = {
                    "Authorization": f"Bearer {api_key}",
                    "Content-Type": "application/json",
                    "User-Agent": "CelStudio/1.0"
                }
            else:
                endpoint = f"{base_url.rstrip('/')}/chat/completions"
                if provider == "GitHub Copilot":
                    from cellium.core.utils import copilot_headers
                    headers = copilot_headers(api_key)
                else:
                    headers = {
                        "Authorization": f"Bearer {api_key}",
                        "Content-Type": "application/json",
                        "User-Agent": "CelStudio/1.0"
                    }
            
            req = urllib.request.Request(endpoint, data=json.dumps(payload).encode(), headers=headers, method="POST")
            
            last_err = None
            net_timeout = get_network_timeout(self.settings)
            net_retries = get_network_max_retries(self.settings)
            for attempt in range(net_retries):
                if self.stop_requested:
                    return None
                try:
                    if attempt > 0:
                        time.sleep(2.0)
                    resp = urllib.request.urlopen(req, timeout=net_timeout)
                    with resp:
                        data = json.loads(resp.read().decode('utf-8'))
                        if "choices" in data and data["choices"]:
                            return data["choices"][0].get("message", {}).get("content", "").strip()
                except urllib.error.HTTPError as he:
                    if he.code in (408, 429, 500, 502, 503, 504):
                        last_err = he
                        continue
                    break # Fatal 400/401/403
                except urllib.error.URLError as ue:
                    last_err = ue
                    continue
                except Exception as e:
                    last_err = e
                    continue
            
            if last_err:
                dev_log(f"[AgentWorker] Final summary call failed after retries: {last_err}")
            return None
        except Exception as e:
            dev_log(f"[AgentWorker] Final summary call failed: {e}")
        return None



```

---

## `cellium/services/audio_stt.py`

```python
#!/usr/bin/env python3
"""
CelStudio Cerebrium - Native PySide6 Desktop Application
Liquid Glass UI, Neon Glow Saturation & Dynamic Color-Shifting Wallpaper Engine
100% LGPL PySide6 Standard | Central Venv | Strict Signals
Telegram-Style Glass Input | Inbuilt Emoji Picker | Multi-Engine STT | 100% Inbuilt Views
Animal Crossing / Scratchin Melodi Musical Cel Voice | Cozy Sound System | Zero Popups
"""

import sys
import os
import io
import json
import time
import tempfile
import uuid
import base64
import hashlib
import threading
import requests
import urllib.request
import urllib.error
import subprocess
import math
import gc
import wave
import struct
import ctypes
import re
import shutil
import html
import queue
from pathlib import Path
from datetime import datetime
import numpy as np

# ============================================================
# GLOBAL REAL-TIME LOGGING SYSTEM - Immediate stdout/stderr flush
# ============================================================
_original_print = print

# --- CROSS IMPORTS ---
from cellium.core.logger import *
from cellium.core.config import *
from cellium.core.utils import *
from cellium.core.tools import *

# --- KOKORO LOCAL STT IMPORTS ---
HAS_KOKORO_STT = False
try:
    from pywhispercpp.model import Model
    import sounddevice as sd
    HAS_KOKORO_STT = True
except Exception:
    HAS_KOKORO_STT = False

# ggml (whisper.cpp) model resolution: settings override → KOKORO_MODELS_DIR
# → the directories that actually exist on this machine. The old default
# pointed at ~/Documents/Projects/Python/Kokoro, which does not exist here  - 
# the real file is one level up - so every recording answered
# "❌ Missing ggml-base.en-q5_1.bin at .../Projects/Python/Kokoro".
GGML_MODEL_NAME = "ggml-base.en-q5_1.bin"
_GGML_DIRS = tuple(Path(p) for p in dict.fromkeys(filter(None, [
    os.environ.get("KOKORO_MODELS_DIR", "").strip(),
    str(Path.home() / "Documents" / "Projects" / "Kokoro"),
    str(Path.home() / "Documents" / "Projects" / "Python" / "Kokoro"),
])))


def resolve_ggml_path(custom="") -> Path:
    """Settings file → env → first directory that really has the model.

    A configured path always wins outright: if it is wrong, the error must
    name *your* path, not a fallback you did not choose.
    """
    c = str(custom or "").strip()
    if c:
        return Path(os.path.expanduser(c))
    for d in _GGML_DIRS:
        p = d / GGML_MODEL_NAME
        try:
            if p.is_file():
                return p
        except OSError:
            continue
    return _GGML_DIRS[0] / GGML_MODEL_NAME


KOKORO_PROJECT_DIR = resolve_ggml_path().parent
KOKORO_WHISPER_PATH = resolve_ggml_path()

# Kokoro STT tuning constants
KOKORO_SR = 16000
KOKORO_SPEECH_RMS = 0.015
KOKORO_SILENCE_RMS = 0.007
KOKORO_SILENT_BLOCKS = 8
KOKORO_PRE_ROLL = 4
KOKORO_METER_SCALE = 400.0


def stt_text_is_error(text) -> bool:
    """True when a transcription result is a *failure notice*, not speech.

    The engine helpers above report problems as ordinary strings ("❌ No Groq
    API Key", "HTTP 401: …", "Kokoro Err: …"). Those used to travel out of
    ``single_result``, so the app typed the error into the chat box and, worse,
    *sent it to the model as if you had said it* during a Live call. Callers
    now get failures on ``signals.error`` and can never mistake them for words.
    """
    t = str(text or "").strip()
    if not t:
        return True
    if t.startswith("❌"):
        return True
    low = t.lower()
    return low.startswith(("err:", "error", "http ", "kokoro err", "groq err",
                           "hf err", "google err", "failed", "*("))


class STTSignals(QObject):
    single_result = Signal(str, str)
    multi_results = Signal(dict)
    error = Signal(str)
    rms_update = Signal(float)
    status_update = Signal(str)


class STTWorker(QThread):
    def __init__(self, wav_bytes, engine="ggml Whisper (Local)", multi_mode=False, groq_key="", openai_key="", hf_key="", parent=None, ggml_path=""):
        super().__init__(parent)
        self.wav_bytes = wav_bytes
        self.engine = engine
        self.multi_mode = multi_mode
        self.groq_key = groq_key
        self.openai_key = openai_key
        self.hf_key = hf_key
        # Settings-driven ggml path ("" = auto-resolve on this machine).
        self.ggml_path = ggml_path
        self.signals = STTSignals()
        # Named so Qt's "Destroyed while thread '' is still running" abort
        # names the culprit instead of an empty string.
        self.setObjectName("cellium-stt")

    def run(self):
        results = {}

        # Calibrated noise cancellation: strip the recorded room floor before
        # any engine sees the clip. Passthrough by default (no profile yet or
        # library missing), and never raises - STT must not break because of
        # an optional DSP step.
        try:
            from .noise_gate import denoise
            self.wav_bytes = denoise(self.wav_bytes)
        except Exception:
            pass

        def _transcribe_kokoro_local():
            if not HAS_KOKORO_STT:
                return "❌ pywhispercpp or sounddevice not installed"
            model_path = resolve_ggml_path(getattr(self, "ggml_path", ""))
            if not model_path.is_file():
                return (f"❌ Missing {model_path.name} at {model_path.parent}"
                        f" - set the path in Settings → Voice Input")
            try:
                model = Model(str(model_path), n_threads=2,
                              print_realtime=False, print_progress=False)
                with io.BytesIO(self.wav_bytes) as bio:
                    with wave.open(bio, 'rb') as wf:
                        frames = wf.readframes(wf.getnframes())
                        audio = np.frombuffer(frames, dtype=np.int16).astype(np.float32) / 32768.0
                if wf.getnchannels() > 1:
                    audio = audio.reshape(-1, wf.getnchannels()).mean(axis=1)
                if wf.getframerate() != KOKORO_SR:
                    import scipy.signal
                    audio = scipy.signal.resample(audio, int(len(audio) * KOKORO_SR / wf.getframerate()))
                text = _transcribe_kokoro(model, audio)
                return text
            except Exception as e:
                return f"Kokoro Err: {str(e)[:60]}"

        def _transcribe_kokoro(model, clip: np.ndarray) -> str:
            segs = model.transcribe(clip, language="en")
            return " ".join(s.text for s in segs).strip()

        def _transcribe_groq():
            if not self.groq_key:
                return "❌ No Groq API Key (Set in Settings)"
            try:
                files = {'file': ('speech.wav', self.wav_bytes, 'audio/wav')}
                data = {'model': 'whisper-large-v3-turbo', 'response_format': 'json'}
                headers = {'Authorization': f'Bearer {self.groq_key}'}
                r = requests.post("https://api.groq.com/openai/v1/audio/transcriptions",
                                  headers=headers, files=files, data=data, timeout=12)
                if r.status_code == 200:
                    return r.json().get("text", "").strip()
                return f"HTTP {r.status_code}: {r.text[:80]}"
            except Exception as e:
                return f"Groq Err: {str(e)[:60]}"

        def _transcribe_google():
            if not HAS_SR:
                return "❌ speech_recognition not installed"
            try:
                r = sr.Recognizer()
                with sr.AudioFile(io.BytesIO(self.wav_bytes)) as source:
                    audio = r.record(source)
                return r.recognize_google(audio).strip()
            except sr.UnknownValueError:
                return "*(incomprehensible speech)*"
            except Exception as e:
                return f"Google Err: {str(e)[:60]}"

        def _transcribe_hf():
            if not self.hf_key:
                return "❌ No Hugging Face Token"
            try:
                headers = {"Authorization": f"Bearer {self.hf_key}"}
                r = requests.post("https://api-inference.huggingface.co/models/openai/whisper-large-v3",
                                  headers=headers, data=self.wav_bytes, timeout=15)
                if r.status_code == 200:
                    return r.json().get("text", "").strip()
                return f"HF {r.status_code}: {r.text[:60]}"
            except Exception as e:
                return f"HF Err: {str(e)[:60]}"

        def _transcribe_openai():
            if not self.openai_key:
                return "❌ No OpenAI Key"
            try:
                files = {'file': ('speech.wav', self.wav_bytes, 'audio/wav')}
                data = {'model': 'whisper-1'}
                headers = {'Authorization': f'Bearer {self.openai_key}'}
                r = requests.post("https://api.openai.com/v1/audio/transcriptions",
                                  headers=headers, files=files, data=data, timeout=15)
                if r.status_code == 200:
                    return r.json().get("text", "").strip()
                return f"HTTP {r.status_code}"
            except Exception as e:
                return f"Err: {str(e)[:60]}"

        if self.multi_mode:
            res_lock = threading.Lock()
            threads = []

            def run_kokoro():
                txt = _transcribe_kokoro_local()
                with res_lock: results["ggml Whisper (Local)"] = txt

            def run_groq():
                txt = _transcribe_groq()
                with res_lock: results["Groq Whisper (Fast)"] = txt

            def run_google():
                txt = _transcribe_google()
                with res_lock: results["Google Speech (Free)"] = txt

            def run_hf():
                if self.hf_key:
                    txt = _transcribe_hf()
                    with res_lock: results["Hugging Face Whisper"] = txt

            threads.append(threading.Thread(target=run_kokoro))
            threads.append(threading.Thread(target=run_groq))
            threads.append(threading.Thread(target=run_google))
            if self.hf_key:
                threads.append(threading.Thread(target=run_hf))

            for t in threads: t.start()
            for t in threads: t.join()

            self.signals.multi_results.emit(results)
        else:
            if ("kokoro" in self.engine.lower()
                    or "ggml" in self.engine.lower()):
                out = _transcribe_kokoro_local()
            elif "groq" in self.engine.lower():
                out = _transcribe_groq()
            elif "google" in self.engine.lower():
                out = _transcribe_google()
            elif "hugging" in self.engine.lower():
                out = _transcribe_hf()
            else:
                out = _transcribe_openai()
            if stt_text_is_error(out):
                # Fail loudly on the error channel - never as a "transcript".
                # Pure silence transcribes to "" - say so instead of toasting
                # an empty bubble.
                msg = str(out).strip() or "*(no speech detected)*"
                self.signals.error.emit(msg)
            else:
                self.signals.single_result.emit(self.engine, out)

class AudioRecordSignals(QObject):
    finished = Signal(bytes)
    error = Signal(str)
    #: Live input level for a VU meter / voice-activity detection. This was
    #: declared on STTSignals but nothing ever emitted it, so no caller could
    #: show a live mic level. Emitted from the capture callback below.
    level = Signal(float)


class AudioRecordWorker(QThread):
    def __init__(self, parent=None, auto_stop_silence_ms: int = 0,
                 silence_threshold: float = 0.012,
                 min_record_ms: int = 300):
        super().__init__(parent)
        self.setObjectName("cellium-rec")
        self.signals = AudioRecordSignals()
        self.is_recording = False
        self.sample_rate = 16000
        self.frames = []
        # 0 disables auto-stop, preserving the original push-to-talk behaviour.
        self.auto_stop_silence_ms = max(0, int(auto_stop_silence_ms))
        self.silence_threshold = float(silence_threshold)
        self.min_record_ms = max(0, int(min_record_ms))
        self._elapsed_ms = 0
        self._last_loud_ms = 0
        self._tick = 0
        #: Loudest block seen in the current clip - the "did anyone actually
        #: speak?" evidence the VAD needs to skip empty turns.
        self.peak_rms = 0.0

    @property
    def has_speech(self) -> bool:
        """Did this clip ever rise above the gate?

        Two seconds of a fan is not a sentence. Transcribing it burns an API
        call to be told "nothing was said" - and, worse, teaches the user that
        live mode is broken.
        """
        return self.peak_rms >= self.silence_threshold

    def run(self):
        if not HAS_SOUNDDEVICE:
            self.signals.error.emit("sounddevice is not installed in the python environment.")
            return
        self.is_recording = True
        self.frames = []
        self._elapsed_ms = 0
        self._last_loud_ms = 0
        self._tick = 0
        self.peak_rms = 0.0
        chunk_ms = 0
        try:
            sample_rate = self.sample_rate
            block = int(sample_rate * 0.05)   # 50 ms per block

            def callback(indata, frames, time_info, status):
                if not self.is_recording:
                    return
                self.frames.append(bytes(indata))
                self._tick += 1
                chunk_ms = max(1, int(frames / sample_rate * 1000))
                self._elapsed_ms += chunk_ms
                # int16 -> normalised RMS
                try:
                    import array
                    a = array.array('h')
                    a.frombytes(bytes(indata))
                    if a:
                        acc = 0
                        for v in a:
                            acc += v * v
                        rms = (acc / len(a)) ** 0.5 / 32768.0
                    else:
                        rms = 0.0
                except Exception:
                    rms = 0.0
                if rms > self.peak_rms:
                    self.peak_rms = rms
                try:
                    self.signals.level.emit(rms)
                except Exception:
                    pass
                if rms >= self.silence_threshold:
                    self._last_loud_ms = self._elapsed_ms
                elif (self.auto_stop_silence_ms
                      and self._elapsed_ms - self._last_loud_ms >= self.auto_stop_silence_ms
                      and self._elapsed_ms >= self.min_record_ms):
                    self.is_recording = False

            with sd.RawInputStream(samplerate=self.sample_rate, channels=1,
                                   dtype='int16', callback=callback):
                while self.is_recording:
                    time.sleep(0.02)
        except Exception as e:
            self.signals.error.emit(f"Audio device error: {str(e)[:100]}")
            return

        if not self.frames:
            self.signals.error.emit("No audio recorded.")
            return

        buf = io.BytesIO()
        with wave.open(buf, 'wb') as wf:
            wf.setnchannels(1)
            wf.setsampwidth(2)
            wf.setframerate(self.sample_rate)
            wf.writeframes(b"".join(self.frames))
        self.signals.finished.emit(buf.getvalue())

    def stop(self):
        self.is_recording = False

# ------------------------------------------------------------------ Generation Worker

```

---

## `cellium/services/audio_tts.py`

```python
#!/usr/bin/env python3
"""
CelStudio Cerebrium - Native PySide6 Desktop Application
Liquid Glass UI, Neon Glow Saturation & Dynamic Color-Shifting Wallpaper Engine
100% LGPL PySide6 Standard | Central Venv | Strict Signals
Telegram-Style Glass Input | Inbuilt Emoji Picker | Multi-Engine STT | 100% Inbuilt Views
Animal Crossing / Scratchin Melodi Musical Cel Voice | Cozy Sound System | Zero Popups
"""

import sys
import os
import io
import json
import time
import tempfile
import uuid
import base64
import hashlib
import threading
import requests
import urllib.request
import urllib.error
import subprocess
import math
import gc
import wave
import struct
import ctypes
import re
import shutil
import html
import queue
from pathlib import Path
from datetime import datetime
import numpy as np

# ============================================================
# GLOBAL REAL-TIME LOGGING SYSTEM - Immediate stdout/stderr flush
# ============================================================
_original_print = print

# --- CROSS IMPORTS ---
from cellium.core.logger import *
from cellium.core.config import *
from cellium.core.utils import *
from cellium.core.tools import *

def tts_gain_from_settings(settings) -> float:
    """Cel voice loudness: settings ``tts_volume`` 10–200, default 100.

    Over-100% uses a soft saturate (see :func:`apply_tts_gain`) so 200%
    is loud, not crunchy.
    """
    try:
        pct = float((settings or {}).get("tts_volume", 100))
    except (TypeError, ValueError):
        pct = 100.0
    return max(0.1, min(2.0, pct / 100.0))


def apply_tts_gain(samples, gain: float):
    """Multiply float32 mono samples by ``gain`` with soft saturation."""
    out = np.asarray(samples, dtype=np.float32) * float(gain)
    if float(gain) > 1.0:
        out = np.tanh(out)
    return np.clip(out, -1.0, 1.0).astype(np.float32)


class StreamPlayer:
    def __init__(self, sample_rate: int = 24000) -> None:
        self._sr = int(sample_rate)
        self._killed = False
        self._wrote = False
        self._extra_flags = True
        self._proc = self._spawn(self._extra_flags)
        self.ok = self._proc is not None

    def _cmd(self, extra: bool):
        if shutil.which("paplay"):
            cmd = ["paplay", "--raw", f"--rate={self._sr}", "--channels=1", "--format=s16le"]
            if extra:
                cmd += ["--latency-msec=300"]
            return cmd
        if shutil.which("aplay"):
            cmd = ["aplay", "-q", "-t", "raw", "-r", str(self._sr), "-c", "1", "-f", "S16_LE"]
            if extra:
                cmd += ["--buffer-size=131072", "--period-size=8192"]
            return cmd
        return None

    def _spawn(self, extra: bool):
        cmd = self._cmd(extra)
        if cmd is None:
            return None
        try:
            return subprocess.Popen(
                cmd, stdin=subprocess.PIPE,
                stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
                start_new_session=True,  # isolate process group
            )
        except OSError:
            return None

    def write(self, data: bytes) -> None:
        if self._proc is None or self._killed:
            return
        if not self._wrote and self._proc.poll() is not None and self._extra_flags:
            self._extra_flags = False
            self._proc = self._spawn(False)
            if self._proc is None:
                self.ok = False
                return
        try:
            self._proc.stdin.write(data)
            self._proc.stdin.flush()
            self._wrote = True
        except Exception:
            self.ok = False

    def close(self) -> None:
        if self._proc is None:
            return
        try:
            self._proc.stdin.close()
        except Exception:
            pass
        try:
            # Allow audio server (paplay/aplay) to finish draining audio buffer cleanly
            self._proc.wait(timeout=4.0)
        except Exception:
            try:
                self._proc.terminate()
            except Exception:
                self.kill()

    def kill(self) -> None:
        self._killed = True
        self.ok = False
        if self._proc is not None:
            try:
                self._proc.kill()
            except OSError:
                pass

class KokoroStreamingWorker(QObject):
    chunk_played = Signal(int, int)
    finished = Signal()
    error = Signal(str)

    def __init__(self, text: str, voice: str = "af_heart", speed: float = 1.0,
                 threads: int | None = None, volume: float = 1.0, parent=None):
        super().__init__(parent)
        self.text = text
        self.voice = voice
        self.speed = speed
        self.threads = threads
        self.volume = float(volume or 1.0)
        self._stop = threading.Event()
        self._player = None

    def stop(self):
        self._stop.set()
        if self._player:
            self._player.kill()

    def _put(self, q: queue.Queue, item) -> bool:
        while not self._stop.is_set():
            try:
                q.put(item, timeout=0.2)
                return True
            except queue.Full:
                continue
        return False

    def _writer(self, q: queue.Queue):
        self._player = StreamPlayer(24000)
        while not self._stop.is_set():
            try:
                item = q.get(timeout=0.2)
            except queue.Empty:
                continue
            if item is None:
                break
            sr, samples = item
            pcm = to_pcm(samples)
            if self._player and self._player.ok:
                self._player.write(pcm)
        if self._player:
            if self._stop.is_set():
                self._player.kill()
            else:
                self._player.close()

    def run(self):
        kokoro = get_kokoro(self.threads)
        if not kokoro:
            self.error.emit("Kokoro model files not found on disk!")
            self.finished.emit()
            return

        segments = segment_text(self.text)
        chunks = []
        for seg in segments:
            chunks.extend(chunk_text(seg))

        if not chunks:
            self.finished.emit()
            return

        audio_q = queue.Queue(maxsize=2)
        writer_thread = threading.Thread(target=self._writer, args=(audio_q,), daemon=True)
        writer_thread.start()

        try:
            total = len(chunks)
            for idx, ch in enumerate(chunks):
                if self._stop.is_set():
                    break
                samples, rate = kokoro.create(
                    ch, voice=self.voice, speed=self.speed, lang="en-us",
                    trim=True, sentence_pause=0.25, clause_pause=0.1
                )
                if samples is None or len(samples) == 0:
                    continue
                samples = np.asarray(samples, dtype=np.float32)
                sr = int(rate)
                samples = fade_edges(samples, sr)
                samples = apply_tts_gain(samples, self.volume)
                if idx < total - 1:
                    samples = np.concatenate(
                        [samples, np.zeros(int(sr * INTER_CHUNK_SILENCE_S), dtype=np.float32)]
                    )
                if not self._put(audio_q, (sr, samples)):
                    break
                self.chunk_played.emit(idx + 1, total)

            if not self._stop.is_set():
                self._put(audio_q, None)
            writer_thread.join(timeout=5)
        except Exception as e:
            self.stop()
            self.error.emit(str(e))
        finally:
            self.finished.emit()

class EdgeTTSStreamingWorker(QObject):
    finished = Signal()
    error = Signal(str)

    def __init__(self, text: str, voice: str = "en-US-JennyNeural", speed: float = 1.0, volume: float = 1.0, parent=None):
        super().__init__(parent)
        self.text = text
        self.voice = voice
        self.speed = speed
        self.volume = float(volume or 1.0)
        self._stop = threading.Event()
        self._proc = None

    def stop(self):
        self._stop.set()
        if self._proc:
            try:
                self._proc.kill()
            except OSError:
                pass

    def run(self):
        try:
            import edge_tts
            import asyncio
            import soundfile as sf
            import io

            rate_str = "+0%"
            if self.speed != 1.0:
                pct = int((self.speed - 1.0) * 100)
                rate_str = f"{pct:+d}%"

            async def _fetch():
                comm = edge_tts.Communicate(self.text, self.voice, rate=rate_str)
                audio_bytes = bytearray()
                try:
                    async for chunk in comm.stream():
                        if self._stop.is_set():
                            break
                        if chunk["type"] == "audio":
                            audio_bytes.extend(chunk["data"])
                finally:
                    # Properly close the internal aiohttp session to prevent
                    # "Unclosed client session" and "Event loop is closed" errors
                    try:
                        if hasattr(comm, 'session') and comm.session:
                            await comm.session.close()
                    except Exception:
                        pass
                    try:
                        if hasattr(comm, '_session') and comm._session:
                            await comm._session.close()
                    except Exception:
                        pass
                return audio_bytes

            # Always create a fresh event loop - asyncio.run() properly cleans
            # up the loop, pending tasks, and async generators on exit, which
            # prevents the "Task was destroyed but is pending" and
            # "RuntimeError: Event loop is closed" tracebacks.
            audio_data = asyncio.run(_fetch())
            if self._stop.is_set() or not audio_data:
                self.finished.emit()
                return

            data, sr = sf.read(io.BytesIO(audio_data), dtype="int16")
            if len(data.shape) > 1:
                data = data[:, 0]
            _f = np.asarray(data, dtype=np.float32) / 32768.0
            _f = apply_tts_gain(_f, self.volume)
            data = (_f * 32767.0).astype(np.int16)
            raw_bytes = data.tobytes()

            player = StreamPlayer(sr)
            self._proc = player._proc
            if player.ok and not self._stop.is_set():
                chunk_size = 4096
                for i in range(0, len(raw_bytes), chunk_size):
                    if self._stop.is_set():
                        break
                    player.write(raw_bytes[i:i+chunk_size])
                if not self._stop.is_set():
                    player.close()
                else:
                    player.kill()
        except Exception as e:
            self.error.emit(str(e))
        finally:
            self.finished.emit()


```

---

## `cellium/services/sound_engine.py`

```python
#!/usr/bin/env python3
"""
CelStudio Cerebrium - Native PySide6 Desktop Application
Liquid Glass UI, Neon Glow Saturation & Dynamic Color-Shifting Wallpaper Engine
100% LGPL PySide6 Standard | Central Venv | Strict Signals
Telegram-Style Glass Input | Inbuilt Emoji Picker | Multi-Engine STT | 100% Inbuilt Views
Animal Crossing / Scratchin Melodi Musical Cel Voice | Cozy Sound System | Zero Popups
"""

import sys
import os
import io
import json
import time
import tempfile
import uuid
import base64
import hashlib
import threading
import requests
import urllib.request
import urllib.error
import subprocess
import math
import gc
import wave
import struct
import ctypes
import re
import shutil
import html
import queue
from pathlib import Path
from datetime import datetime
import numpy as np

# --- Sound dependencies ---
try:
    import pygame
except Exception:
    pygame = None
try:
    from PySide6.QtMultimedia import QSoundEffect
    from PySide6.QtCore import QUrl
except Exception:
    QSoundEffect = None
    QUrl = None

# ============================================================
# GLOBAL REAL-TIME LOGGING SYSTEM - Immediate stdout/stderr flush
# ============================================================
_original_print = print

# --- CROSS IMPORTS ---
from cellium.core.logger import *
from cellium.core import config
from cellium.core.utils import *
from cellium.core.tools import *

def play_animalese_chirp(seed_char="a", enabled=True, variant=None):
    """Play a cute melodious Animal Crossing / Scratchin Melodi style musical chirp.

    variant: key into config.CEL_VOICE_VARIANTS (e.g. "Classic AC", "Hyper Kawaii").
    Falls back to the default variant when omitted/unknown.
    """
    if not enabled or not config.HAS_PYGAME:
        return
    if not variant:
        variant = get_ac_voice_variant()
    sounds = None
    if variant:
        sounds = config.CEL_VOICE_SOUND_OBJECTS.get(variant)
    if not sounds:
        sounds = config._AC_SOUND_OBJECTS
    if not sounds:
        return
    now = time.time()
    if now - config._LAST_AC_CHIRP < 0.065:
        return
    config._LAST_AC_CHIRP = now
    try:
        note_idx = (ord(seed_char) * 7 + int(now * 10)) % len(sounds)
        sounds[note_idx].play()
    except Exception:
        pass

def play_ui_sound(sound_name: str, volume: float = 0.5):
    """Play UI sound non-blocking using current sound pack preset.

    Two per-sound overrides are honoured before the pack: a custom ``.wav`` the
    user picked, and a per-sound volume. Both come from
    ``config.configure_sounds()``, so this module never has to know about the
    settings dict or the UI.
    """
    if config.CURRENT_SOUND_PACK == "Muted":
        return
    # Per-sound volume, as a multiplier on whatever the caller asked for.
    try:
        pct = (getattr(config, "SOUND_VOLUMES", {}) or {}).get(sound_name)
        if pct is not None:
            volume = float(volume) * (max(0, min(100, int(pct))) / 100.0)
        if volume <= 0.001:
            return
    except (TypeError, ValueError):
        pass
    # A custom file wins over the pack entirely.
    custom = (getattr(config, "CUSTOM_SOUNDS", {}) or {}).get(sound_name)
    path = custom if custom and Path(custom).exists() else None
    if not path:
        pack = config.SOUND_PRESET_MAPS.get(config.CURRENT_SOUND_PACK, config.SOUND_PRESET_MAPS["Modern Cozy & Musical"])
        path = pack.get(sound_name)
        if not path or not Path(path).exists():
            fallback = config.SOUND_PRESET_MAPS["Modern Cozy & Musical"].get(sound_name)
            if fallback and Path(fallback).exists():
                path = fallback
            else:
                return
    try:
        if config.HAS_PYGAME:
            snd = pygame.mixer.Sound(str(path))
            snd.set_volume(max(0.0, min(1.0, volume)))
            snd.play()
        elif config.HAS_QT_MULTIMEDIA:
            effect = QSoundEffect()
            effect.setSource(QUrl.fromLocalFile(str(path)))
            effect.setVolume(max(0.0, min(1.0, volume)))
            effect.play()
            # LRU cache for QSoundEffect to prevent unbounded growth
            if not hasattr(play_ui_sound, "_effects"):
                play_ui_sound._effects = []
            play_ui_sound._effects.append(effect)
            if len(play_ui_sound._effects) > 15:
                old = play_ui_sound._effects.pop(0)
                try:
                    old.deleteLater()
                except Exception:
                    pass
    except Exception as e:
        dev_log(f"Sound play failed: {e}")


```

---

## `cellium/services/noise_gate.py`

```python
"""Calibrated noise cancellation for captured voice.

First-run calibration records a few seconds of your *quiet room* and stores
it as a spectral-gating profile. Every clip captured afterwards is cleaned
with `noisereduce <https://github.com/timsainb/noisereduce>`_ (stationary
spectral gating) before any STT engine sees it - the settings slider maps
straight onto noisereduce's ``prop_decrease`` (0 = off, 100 = full gate).

Why this library: it needs no model download (metered-connection friendly),
runs on the already-installed numpy/scipy, and its noise-profile workflow is
exactly what mic calibration produces. If the import ever fails, clips pass
through untouched so transcription never breaks.
"""

from __future__ import annotations

import io
import wave
from pathlib import Path
from typing import Optional, Tuple

import numpy as np

from ..core.config import BASE_DIR

#: Sibling of cerebrium_settings.json - same persisted-state directory.
PROFILE_FILE: Path = BASE_DIR / "cel_noise_profile.npz"

_settings = {"enabled": True, "strength": 0.7}
_profile: Optional[np.ndarray] = None
_profile_sr = 16000
_profile_loaded = False
_nr = "unloaded"          # lazy noisereduce module | None | "unloaded"

__all__ = [
    "configure", "has_profile", "save_profile", "clear_profile", "profile_rms",
    "denoise", "measure", "estimate_reduction", "profile_gate",
    "effective_gate", "PROFILE_FILE",
]


# ── settings bridge ────────────────────────────────────────────────────────
def configure(settings) -> None:
    """Mirror the app settings dict (cheap; called on boot and on save)."""
    if not isinstance(settings, dict):
        return
    try:
        _settings["enabled"] = bool(settings.get("noise_cancel_enabled", True))
        s = float(settings.get("noise_cancel_strength", 70))
        _settings["strength"] = max(0.0, min(1.0, s / 100.0))
    except (TypeError, ValueError):
        pass


def set_enabled(on: bool) -> None:
    _settings["enabled"] = bool(on)


def set_strength(percent) -> None:
    try:
        _settings["strength"] = max(0.0, min(1.0, float(percent) / 100.0))
    except (TypeError, ValueError):
        pass


# ── wav helpers ────────────────────────────────────────────────────────────
def _decode_wav(wav_bytes: bytes) -> Tuple[np.ndarray, int]:
    """16-bit PCM wav bytes → float32 mono [-1, 1] + sample rate."""
    with wave.open(io.BytesIO(wav_bytes), "rb") as wf:
        if wf.getsampwidth() != 2:
            raise ValueError("only 16-bit PCM is supported")
        sr = wf.getframerate()
        ch = wf.getnchannels()
        raw = wf.readframes(wf.getnframes())
    y = np.frombuffer(raw, dtype=np.int16).astype(np.float32) / 32768.0
    if ch > 1:
        y = y.reshape(-1, ch).mean(axis=1)
    return y, sr


def _encode_wav(y: np.ndarray, sr: int) -> bytes:
    pcm = np.clip(np.asarray(y, dtype=np.float32), -1.0, 1.0)
    pcm = (pcm * 32767.0).astype(np.int16)
    bio = io.BytesIO()
    with wave.open(bio, "wb") as wf:
        wf.setnchannels(1)
        wf.setsampwidth(2)
        wf.setframerate(int(sr))
        wf.writeframes(pcm.tobytes())
    return bio.getvalue()


def measure(wav_bytes: bytes) -> float:
    """RMS of a clip (0..1) - the number the visualizer displays."""
    try:
        y, _ = _decode_wav(wav_bytes)
        if y.size == 0:
            return 0.0
        return float(np.sqrt(np.mean(np.square(y))))
    except Exception:
        return 0.0


# ── profile persistence ────────────────────────────────────────────────────
def has_profile() -> bool:
    global _profile, _profile_sr, _profile_loaded
    if not _profile_loaded:
        _profile_loaded = True
        _profile = None
        if PROFILE_FILE.is_file():
            try:
                data = np.load(str(PROFILE_FILE))
                _profile = np.asarray(data["noise"], dtype=np.float32)
                _profile_sr = int(data["sr"]) if "sr" in data else 16000
            except Exception:
                _profile = None
    return _profile is not None


def save_profile(wav_bytes: bytes) -> dict:
    """Persist a captured noise-floor clip. Returns measured stats."""
    global _profile, _profile_sr, _profile_loaded
    y, sr = _decode_wav(wav_bytes)
    if y.size < int(sr * 0.25):
        raise ValueError("noise sample too short")
    max_n = int(sr * 5.0)
    if y.size > max_n:
        y = y[:max_n].copy()
    _profile = y.astype(np.float32)
    _profile_sr = int(sr)
    _profile_loaded = True
    np.savez(str(PROFILE_FILE), noise=_profile, sr=np.int32(_profile_sr))
    rms = float(np.sqrt(np.mean(np.square(_profile))))
    return {"rms": rms, "seconds": round(_profile.size / max(1, sr), 2),
            "sr": _profile_sr}


def profile_rms() -> float:
    """RMS of the saved room floor (0.0 when no profile).

    The live VU meter subtracts ``profile_rms() * strength`` so the bar
    shows what the gate actually lets through - a quiet PC fan stops
    making the meter dance while you speak.
    """
    if not has_profile() or _profile is None or _profile.size == 0:
        return 0.0
    try:
        return float(np.sqrt(np.mean(np.square(_profile))))
    except Exception:
        return 0.0


def profile_gate(margin: float = 1.6, percentile: float = 95.0) -> float:
    """A silence gate that actually clears *this* room.

    ``profile_rms()`` is the mean of the calibration clip, which is the wrong
    number for silence detection. A steady fan can sit at 0.14 RMS while speech
    peaks at 0.3: with a flat 0.012 gate the recorder never sees a quiet
    second, the auto-stop never fires, and live mode looks completely dead.
    What matters is the loudest *background* block, so take a high percentile
    of 50 ms block RMS and clear it by ``margin``.
    """
    if not has_profile() or _profile is None or _profile.size == 0:
        return 0.0
    try:
        block = max(1, int(_profile_sr * 0.05))
        n = _profile.size // block
        if n < 1:
            return float(np.sqrt(np.mean(np.square(_profile)))) * float(margin)
        blocks = _profile[: n * block].reshape(n, block)
        rms = np.sqrt(np.mean(np.square(blocks), axis=1))
        return float(np.percentile(rms, percentile)) * float(margin)
    except Exception:
        return 0.0


def effective_gate(settings=None, base: float = 0.012,
                   cap: float = 0.40) -> float:
    """The silence gate to hand a recorder on *this* machine.

    One rule for every caller - live calls, the “Hey Cel” wizard, anything
    else that has to tell speech from a quiet room:

    * start from ``base``,
    * and if cancellation is on and a profile exists, raise it until it clears
      the room's own loudest background, scaled by the strength slider,
    * bounded at both ends - never so high that ordinary speech cannot cross
      it, never so low that a noisy room never reads as silence.

    Henny's floor is 0.137 RMS (fan, loudest block 0.147), so a flat 0.006 in
    the wizard meant the "silence" it waited for never happened.
    """
    try:
        gate = float(base)
    except (TypeError, ValueError):
        gate = 0.012
    try:
        if (isinstance(settings, dict)
                and settings.get("noise_cancel_enabled", True)
                and has_profile()):
            try:
                strength = max(0.0, min(1.0, float(
                    settings.get("noise_cancel_strength", 70)) / 100.0))
            except (TypeError, ValueError):
                strength = 0.7
            gate = max(gate, profile_gate(margin=1.15 + 0.85 * strength))
    except Exception:
        pass
    try:
        return max(0.006, min(gate, cap))
    except TypeError:
        return 0.012


def clear_profile() -> None:
    global _profile, _profile_loaded
    _profile = None
    _profile_loaded = True
    try:
        if PROFILE_FILE.is_file():
            PROFILE_FILE.unlink()
    except OSError:
        pass


def _resample(y: np.ndarray, sr_from: int, sr_to: int) -> np.ndarray:
    """Polyphase resample - profile captured at one rate, clip at another."""
    import scipy.signal
    g = np.gcd(int(sr_to), int(sr_from))
    if g <= 0:
        return y
    up, down = int(sr_to) // g, int(sr_from) // g
    return scipy.signal.resample_poly(y, up, down).astype(np.float32)


def _profile_for(sr: int) -> Optional[np.ndarray]:
    p = _profile
    if p is None or p.size < 64:
        return None
    if sr == _profile_sr:
        return p
    try:
        return _resample(p, _profile_sr, sr)
    except Exception:
        return p


# ── the actual gate ────────────────────────────────────────────────────────
def _nr_module():
    global _nr
    if _nr == "unloaded":
        try:
            import noisereduce as _mod
            _nr = _mod
        except Exception:
            _nr = None
    return None if _nr == "unloaded" else _nr


def denoise(wav_bytes: bytes, strength: Optional[float] = None) -> bytes:
    """Spectral-gate a clip against the calibrated room profile.

    ``strength`` overrides the slider (0..1) - the calibration preview uses
    it to audition levels before saving. Never raises: on any failure the
    original bytes are returned, because a broken denoise must not break
    transcription.
    """
    if not wav_bytes or not _settings["enabled"]:
        return wav_bytes
    if not has_profile():
        return wav_bytes
    s = _settings["strength"] if strength is None else max(0.0, min(1.0, float(strength)))
    if s <= 0.001:
        return wav_bytes
    mod = _nr_module()
    if mod is None:
        return wav_bytes
    try:
        y, sr = _decode_wav(wav_bytes)
        if y.size < 512:
            return wav_bytes
        noise = _profile_for(sr)
        if noise is None:
            return wav_bytes
        cleaned = mod.reduce_noise(y=y, sr=sr, y_noise=noise,
                                   prop_decrease=s, stationary=True)
        cleaned = np.asarray(cleaned, dtype=np.float32)
        if cleaned.size == 0:
            return wav_bytes
        return _encode_wav(cleaned, sr)
    except Exception:
        return wav_bytes


def estimate_reduction(wav_bytes: bytes, strength: float,
                       profile_wav: Optional[bytes] = None) -> Tuple[float, float]:
    """(rms_before, rms_after) at a candidate strength - for the preview.

    ``profile_wav`` lets the calibration dialog audition the *just-captured*
    room clip before it has been saved as the official profile.
    """
    before = measure(wav_bytes)
    after = before
    try:
        s = max(0.0, min(1.0, float(strength)))
        if s <= 0.001:
            return before, after
        mod = _nr_module()
        if mod is None:
            return before, after
        y, sr = _decode_wav(wav_bytes)
        if y.size < 512:
            return before, after
        if profile_wav is not None:
            noise, _nsr = _decode_wav(profile_wav)
            if noise.size < 64:
                return before, after
            if _nsr != sr:
                noise = _resample(noise, _nsr, sr)
        else:
            noise = _profile_for(sr)
        if noise is None:
            return before, after
        cleaned = mod.reduce_noise(y=y, sr=sr, y_noise=noise,
                                   prop_decrease=s, stationary=True)
        after = float(np.sqrt(np.mean(np.square(
            np.asarray(cleaned, dtype=np.float32)))))
    except Exception:
        after = before
    return before, after

```

---

## `cellium/services/wake.py`

```python
"""Always-on "Hey Cel" wake-word listener.

Battery- and quota-friendly by construction:

* The mic runs through the proven :class:`AudioRecordWorker`. A clip only
  reaches the speech model if it actually contains sound - silence is scored
  with a cheap RMS pass first, so an idle listener never spins Whisper.
* Transcription is forced to the **local** Kokoro Whisper engine: a wake word
  must not burn API quota.
* A cooldown stops one utterance from waking her twice, and ``stop()`` fully
  releases the microphone so Live Mode / push-to-talk can take it.

Toggle it from the 🎧 quick switch in the top bar; off means the mic is free.
"""

from __future__ import annotations

import array
import io
import re
import threading
import time
import wave
from pathlib import Path
from typing import Optional

from PySide6.QtCore import QObject, QThread, Signal

from .audio_stt import AudioRecordWorker, STTWorker

__all__ = ["WakeListener", "WAKE_PHRASES", "wav_rms", "matches_wake_phrase",
           "normalize", "resolve_oww_model"]

#: What Cel answers to. Whisper hears the phrase a few different ways, and a
#: wake word lives or dies on false negatives - bare "cel" is excluded on
#: purpose because it matches "cancel" / "cell".
WAKE_PHRASES = (
    "hey cel", "heycel", "hi cel", "hey cell", "hay cel",
    "okay cel", "ok cel", "yo cel", "aye cel",
)


def normalize(text: str) -> str:
    """Lower-case, strip punctuation, collapse whitespace."""
    t = re.sub(r"[^a-z0-9 ]+", " ", str(text or "").lower())
    return re.sub(r"\s+", " ", t).strip()


def matches_wake_phrase(text: str, extra=None) -> bool:
    """True when ``text`` contains a wake phrase.

    ``extra`` carries the user's own phrase from settings, so she answers to
    whatever they named her instead of only to "Hey Cel".
    """
    t = normalize(text)
    if not t:
        return False
    phrases = list(WAKE_PHRASES)
    if extra:
        for raw in extra:
            n = normalize(raw)
            if n and n not in phrases:
                phrases.append(n)
                phrases.append(n.replace(" ", ""))
    return any(p in t for p in phrases)


def wav_rms(wav_bytes: bytes) -> float:
    """Normalised 0..1 RMS of a 16-bit PCM WAV - used as the cheap energy gate
    so silence never reaches the speech model."""
    try:
        with wave.open(io.BytesIO(wav_bytes), "rb") as wf:
            raw = wf.readframes(wf.getnframes())
        a = array.array("h")
        a.frombytes(raw)
        if not a:
            return 0.0
        acc = 0
        for v in a:
            acc += v * v
        return (acc / len(a)) ** 0.5 / 32768.0
    except Exception:
        return 0.0


class WakeListener(QObject):
    """Continuous mic -> (energy gate) -> local STT -> wake phrase."""

    heard = Signal(str)            # any transcribed utterance
    woken = Signal(str)            # the wake phrase matched
    error = Signal(str)
    listening_changed = Signal(bool)

    def __init__(self, parent: Optional[QObject] = None,
                 settings: Optional[dict] = None):
        super().__init__(parent)
        self.settings = settings if isinstance(settings, dict) else {}
        self.recorder: Optional[AudioRecordWorker] = None
        self.stt: Optional[STTWorker] = None
        self._running = False
        self._stopping = False
        self._last_wake = 0.0
        self._oww = None
        self._engine = "whisper"

    # ── lifecycle ────────────────────────────────────────────────────────
    @property
    def running(self) -> bool:
        return self._running

    @property
    def engine_in_use(self) -> str:
        """Which backend is actually listening: openwakeword or whisper."""
        return self._engine if self._running else "off"

    def start(self) -> bool:
        if self._running:
            return False
        self._stopping = False
        # A previous scorer can still be winding down (stop() only waits 3 s).
        # Starting a second InputStream against the same mic fails, so reap
        # the old thread first instead of orphaning it.
        old = self._oww
        if old is not None:
            self._oww = None
            try:
                if old.isRunning():
                    old.wait(2000)
            except Exception:
                pass
        eng = _wake_engine(self.settings)
        if eng == "openwakeword":
            if not self._spawn_oww():
                return False
            self._engine = "openwakeword"
        else:
            self._spawn_capture()
            if self.recorder is None:
                return False
            self._engine = "whisper"
        self._running = True
        try:
            self.listening_changed.emit(True)
        except RuntimeError:
            pass
        return True

    def stop(self) -> None:
        """Stop capture and release the device. Safe to call repeatedly."""
        self._stopping = True
        self._running = False
        oww = self._oww
        self._oww = None
        if oww is not None:
            try:
                oww.request_stop()
            except Exception:
                pass
            try:
                if oww.isRunning():
                    oww.wait(3000)
            except Exception:
                pass
        rec = self.recorder
        self.recorder = None
        if rec is not None:
            self._disconnect(rec)
            try:
                if rec.is_recording:
                    rec.stop()
            except Exception:
                pass
            try:
                if rec.isRunning():
                    rec.wait(1500)
            except Exception:
                pass
        stt = self.stt
        self.stt = None
        if stt is not None:
            try:
                if stt.isRunning():
                    stt.requestInterruption()
                    stt.wait(1500)
            except Exception:
                pass
        try:
            self.listening_changed.emit(False)
        except RuntimeError:
            pass

    def dispose(self) -> None:
        self.stop()

    # ── capture ──────────────────────────────────────────────────────────
    def _spawn_capture(self) -> None:
        thr = float(self.settings.get("wake_threshold", 0.012))
        try:
            rec = AudioRecordWorker(
                auto_stop_silence_ms=1400,
                silence_threshold=max(0.004, thr),
                min_record_ms=350,
            )
        except Exception as exc:
            self.error.emit(f"Mic unavailable: {exc}")
            return
        rec.signals.finished.connect(self._on_captured)
        rec.signals.error.connect(self._on_error)
        self.recorder = rec
        try:
            rec.start()
        except Exception as exc:
            self.recorder = None
            self.error.emit(f"Mic could not start: {exc}")

    def _disconnect(self, rec: AudioRecordWorker) -> None:
        try:
            rec.signals.finished.disconnect(self._on_captured)
            rec.signals.error.disconnect(self._on_error)
        except (RuntimeError, TypeError):
            pass

    def _respawn(self) -> None:
        if self._stopping or not self._running:
            return
        old = self.recorder
        self.recorder = None
        if old is not None:
            try:
                if old.isRunning():
                    old.wait(1500)
            except Exception:
                pass
        self._spawn_capture()

    def _on_error(self, msg: str) -> None:
        # A dead mic must not leave the listener believing it is still up.
        self._running = False
        try:
            self.error.emit(str(msg))
            self.listening_changed.emit(False)
        except RuntimeError:
            pass

    # ── energy gate -> STT -> wake ───────────────────────────────────────
    def _custom_phrases(self):
        """The user's own wake phrase ("Hey Cel" unless they named another).

        Plus anything the setup wizard learned: distinct ways the user's own
        mouth renders the phrase ("hey chell"), so accents stop being false
        negatives.
        """
        try:
            raw = self.settings.get("live_wake_phrase", "") or ""
        except Exception:
            return []
        out = []
        n = normalize(raw)
        if n:
            out.append(n)
        try:
            extra = self.settings.get("wake_phrase_variants") or []
            for v in extra:
                nv = normalize(v)
                if nv and nv not in out:
                    out.append(nv)
        except Exception:
            pass
        return out

    def _on_captured(self, wav_bytes: bytes) -> None:
        if self._stopping:
            return
        # Silence is scored locally and never transcribed: this is the whole
        # reason an always-on listener is affordable.
        if wav_rms(wav_bytes) < max(0.004, float(self.settings.get("wake_threshold", 0.012)) * 0.5):
            self._respawn()
            return
        self._begin_transcription(wav_bytes)
        self._respawn()

    def _begin_transcription(self, wav_bytes: bytes) -> None:
        if self._stopping or not wav_bytes:
            return
        try:
            # Forced local: the wake word must not spend API quota.
            stt = STTWorker(wav_bytes, engine="Kokoro Whisper (Local)",
                            multi_mode=False,
                            ggml_path=self.settings.get("stt_ggml_path", ""))
        except Exception as exc:
            self.error.emit(f"Wake transcription unavailable: {exc}")
            return
        self.stt = stt
        stt.signals.single_result.connect(self._on_transcript)
        stt.signals.error.connect(self._on_stt_error)
        try:
            stt.start()
        except Exception as exc:
            self.stt = None
            self.error.emit(f"Wake transcription failed: {exc}")

    def _on_stt_error(self, msg: str) -> None:
        self.stt = None
        # Local STT failing is not fatal - keep listening.
        try:
            self.error.emit(str(msg))
        except RuntimeError:
            pass

    def _on_transcript(self, sid: str, text: str) -> None:
        self.stt = None
        cleaned = (text or "").strip()
        if not cleaned:
            return
        try:
            self.heard.emit(cleaned)
        except RuntimeError:
            return
        if not matches_wake_phrase(cleaned, self._custom_phrases()):
            return
        now = time.monotonic()
        if now - self._last_wake < 6.0:
            return
        self._last_wake = now
        try:
            self.woken.emit(cleaned)
        except RuntimeError:
            pass

    # ── openWakeWord backend ─────────────────────────────────────────
    def _spawn_oww(self) -> bool:
        """Start the streaming scorer. False = fall back or stay off."""
        model_path = resolve_oww_model(self.settings)
        if not model_path:
            try:
                self.error.emit(
                    "openWakeWord model not set - pick one in Settings → "
                    "Live, or switch the wake engine to Legacy Whisper.")
            except RuntimeError:
                pass
            return False
        try:
            thr = float(self.settings.get("wake_oww_threshold", 0.5))
        except (TypeError, ValueError):
            thr = 0.5
        thr = max(0.05, min(0.95, thr))
        try:
            t = _OWWStreamThread(model_path, threshold=thr, parent=self)
        except Exception as exc:
            try:
                self.error.emit(f"Wake listener unavailable: {exc}")
            except RuntimeError:
                pass
            return False
        t.detected.connect(self._on_oww_detected)
        t.error.connect(self._on_oww_error)
        self._oww = t
        try:
            t.start()
        except Exception as exc:
            self._oww = None
            try:
                self.error.emit(f"Wake listener failed to start: {exc}")
            except RuntimeError:
                pass
            return False
        return True

    def _on_oww_detected(self, score: float) -> None:
        if self._stopping or not self._running:
            return
        now = time.monotonic()
        if now - self._last_wake < 6.0:
            return
        self._last_wake = now
        try:
            phrase = str(self.settings.get("live_wake_phrase", "")
                         or "Okay Cel")
        except Exception:
            phrase = "Okay Cel"
        for sig in (self.heard, self.woken):
            try:
                sig.emit(phrase)
            except RuntimeError:
                pass

    def _on_oww_error(self, msg: str) -> None:
        self._running = False
        try:
            self.error.emit(str(msg))
            self.listening_changed.emit(False)
        except RuntimeError:
            pass


def _wake_models_dir() -> Path:
    """Folder the app looks in for wake-word .onnx models (created on demand)."""
    try:
        from ..core.config import ASSETS_DIR
        base = Path(ASSETS_DIR) / "wake"
    except Exception:
        base = (Path(__file__).resolve().parent.parent
                / "core" / "assets" / "wake")
    try:
        base.mkdir(parents=True, exist_ok=True)
    except Exception:
        pass
    return base


def resolve_oww_model(settings) -> str:
    """Path to the openWakeWord .onnx model, or "" when none is configured.

    Explicit ``wake_oww_model`` wins; otherwise ``<phrase-slug>.onnx`` and
    then any ``*.onnx`` inside the wake-models folder.
    """
    try:
        explicit = str((settings or {}).get("wake_oww_model", "")
                       or "").strip()
    except Exception:
        explicit = ""
    if explicit:
        p = Path(explicit).expanduser()
        if p.is_file() and p.suffix.lower() == ".onnx":
            return str(p)
    try:
        base = _wake_models_dir()
    except Exception:
        return ""
    try:
        phrase = str((settings or {}).get("live_wake_phrase", "") or "Okay Cel")
        slug = re.sub(r"[^a-z0-9]+", "_", phrase.strip().lower()).strip("_")
        slug = slug or "hey_cel"
    except Exception:
        slug = "hey_cel"
    try:
        cand = base / f"{slug}.onnx"
        if cand.is_file():
            return str(cand)
        onnxes = sorted(base.glob("*.onnx"))
        if onnxes:
            return str(onnxes[0])
    except Exception:
        pass
    return ""


def _wake_engine(settings) -> str:
    """Which backend should listen: "openwakeword" or "whisper"."""
    try:
        eng = str((settings or {}).get("wake_engine", "") or "auto")
        eng = eng.strip().lower()
    except Exception:
        eng = "auto"
    if "openwake" in eng:
        return "openwakeword"
    if "whisper" in eng or "legacy" in eng:
        return "whisper"
    try:
        if resolve_oww_model(settings):
            return "openwakeword"
    except Exception:
        pass
    return "whisper"


class _OWWStreamThread(QThread):
    """Always-on mic -> openWakeWord scores. ~1% CPU, no Whisper involved.

    Opens one 16 kHz mono stream, scores every 80 ms frame, and emits
    ``detected`` past the threshold (with a short cooldown so one utterance
    fires once). All errors come out of ``error``; the thread never raises.
    """

    detected = Signal(float)
    error = Signal(str)

    def __init__(self, model_path, threshold: float = 0.5,
                 cooldown_s: float = 3.0, parent=None):
        super().__init__(parent)
        self.setObjectName("cellium-oww")
        self.model_path = str(model_path)
        self.threshold = float(threshold)
        self.cooldown_s = float(cooldown_s)
        self._stop_flag = threading.Event()

    def request_stop(self) -> None:
        self._stop_flag.set()

    def run(self) -> None:
        try:
            from openwakeword.model import Model as OWWModel
        except Exception as exc:
            try:
                self.error.emit(f"openWakeWord not installed: {exc}")
            except RuntimeError:
                pass
            return
        try:
            import sounddevice as sd
        except Exception as exc:
            try:
                self.error.emit(f"Microphone unavailable: {exc}")
            except RuntimeError:
                pass
            return
        try:
            model = OWWModel(wakeword_model_paths=[self.model_path])
            key = next(iter(model.models.keys()))
        except Exception as exc:
            try:
                self.error.emit(f"Wake model failed to load: {exc}")
            except RuntimeError:
                pass
            return
        import queue
        frames: "queue.Queue[bytes]" = queue.Queue(maxsize=64)

        def _cb(indata, nframes, time_info, status):
            try:
                frames.put_nowait(bytes(indata))
            except queue.Full:
                pass

        try:
            stream = sd.InputStream(samplerate=16000, channels=1,
                                    dtype="int16", blocksize=1280,
                                    callback=_cb)
            stream.start()
        except Exception as exc:
            try:
                self.error.emit(f"Microphone unavailable: {exc}")
            except RuntimeError:
                pass
            return
        import numpy as np
        cooling = 0.0
        try:
            while not self._stop_flag.is_set():
                try:
                    raw = frames.get(timeout=0.2)
                except queue.Empty:
                    continue
                chunk = np.frombuffer(raw, dtype=np.int16)
                if len(chunk) != 1280:
                    continue
                try:
                    scores = model.predict(chunk)
                except Exception:
                    continue
                try:
                    score = float(scores.get(key, 0.0))
                except Exception:
                    continue
                now = time.monotonic()
                if score >= self.threshold and now >= cooling:
                    cooling = now + self.cooldown_s
                    try:
                        self.detected.emit(score)
                    except RuntimeError:
                        pass
        finally:
            try:
                stream.stop()
            except Exception:
                pass
            try:
                stream.close()
            except Exception:
                pass

```

---

