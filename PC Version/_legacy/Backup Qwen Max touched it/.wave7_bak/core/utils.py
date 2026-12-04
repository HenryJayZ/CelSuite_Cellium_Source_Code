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
from cellium.core.logger import dev_log
from cellium.core.config import *

def print(*args, **kwargs):
    kwargs.setdefault('flush', True)
    return _original_print(*args, **kwargs)

_LOG_LISTENERS = []

_SOUND_ENGINE_VERSION = "v3_apple_chatgpt_studio"


def generate_sound_library(force: bool = False):
    """Synthesize Apple iOS / visionOS & ChatGPT style acoustic UI sounds (vectorized NumPy DSP)."""
    try:
        marker = SOUNDS_DIR / f".{_SOUND_ENGINE_VERSION}"
        need_regen = bool(force or not marker.exists())
        sr = 44100

        def _lp_smooth(sig: np.ndarray, alpha: float = 0.28) -> np.ndarray:
            """One-pole warm low-pass filter to remove harsh digitalfizz."""
            out = np.empty_like(sig)
            acc = 0.0
            b = 1.0 - alpha
            for k in range(sig.size):
                acc = alpha * float(sig[k]) + b * acc
                out[k] = acc
            return out

        def _write_wav(path: Path, samples: np.ndarray, overwrite: bool = True):
            if path.exists() and not overwrite:
                return
            path.parent.mkdir(parents=True, exist_ok=True)
            s = np.asarray(samples, dtype=np.float32)
            # 1.5ms cosine fade-in & 3ms fade-out so zero DC click ever occurs
            fi = min(int(sr * 0.0015), s.size // 4)
            fo = min(int(sr * 0.003), s.size // 3)
            if fi > 1:
                s[:fi] *= np.linspace(0.0, 1.0, fi, dtype=np.float32)
            if fo > 1:
                s[-fo:] *= np.linspace(1.0, 0.0, fo, dtype=np.float32)
            pcm = (np.clip(s, -1.0, 1.0) * 32767.0).astype("<i2")
            with wave.open(str(path), "wb") as wf:
                wf.setnchannels(1)
                wf.setsampwidth(2)
                wf.setframerate(sr)
                wf.writeframes(pcm.tobytes())

        def _pluck_note(freq: float, dur_s: float, tau: float, amp: float = 0.55) -> np.ndarray:
            """Warm damped Rhodes / visionOS glass-mallet note."""
            t = np.linspace(0.0, dur_s, int(sr * dur_s), endpoint=False, dtype=np.float32)
            # Subtle pitch transient on attack (mallet strike)
            f_env = freq * (1.0 + 0.018 * np.exp(-t / 0.004))
            phase = 2.0 * np.pi * np.cumsum(f_env) / sr
            attack = 1.0 - np.exp(-t / 0.0022)
            body = (
                1.00 * np.sin(phase) * np.exp(-t / tau)
                + 0.28 * np.sin(2.0 * phase) * np.exp(-t / (tau * 0.45))
                + 0.09 * np.sin(3.0 * phase) * np.exp(-t / (tau * 0.22))
                + 0.32 * np.sin(0.5 * phase) * np.exp(-t / (tau * 1.15))
            )
            return np.tanh(body * attack * amp)

        rng = np.random.default_rng(20261015)

        # 1. CLICK: Apple Taptic Engine / macOS polycarbonate micro-tap (16ms)
        t_c = np.linspace(0.0, 0.016, int(sr * 0.016), endpoint=False, dtype=np.float32)
        f_c = 240.0 + 1150.0 * np.exp(-t_c / 0.0022)
        ph_c = 2.0 * np.pi * np.cumsum(f_c) / sr
        noise_c = _lp_smooth(rng.normal(0.0, 1.0, t_c.size).astype(np.float32), 0.35) * np.exp(-t_c / 0.0012)
        sig_click = np.tanh((0.72 * np.sin(ph_c) * np.exp(-t_c / 0.0032) + 0.38 * np.sin(2 * np.pi * 175.0 * t_c) * np.exp(-t_c / 0.005) + 0.22 * noise_c) * 0.85)

        # 2. TYPE / KEYPRESS: Apple Magic Keyboard / iOS Haptic key thock (13ms)
        t_k = np.linspace(0.0, 0.013, int(sr * 0.013), endpoint=False, dtype=np.float32)
        f_k = 195.0 + 820.0 * np.exp(-t_k / 0.0018)
        ph_k = 2.0 * np.pi * np.cumsum(f_k) / sr
        noise_k = _lp_smooth(rng.normal(0.0, 1.0, t_k.size).astype(np.float32), 0.25) * np.exp(-t_k / 0.0010)
        sig_type = np.tanh((0.68 * np.sin(ph_k) * np.exp(-t_k / 0.0026) + 0.45 * np.sin(2 * np.pi * 145.0 * t_k) * np.exp(-t_k / 0.0042) + 0.18 * noise_k) * 0.72)

        # 3. SCROLL: Apple Digital Crown ultra-subtle detent tick (7ms)
        t_s = np.linspace(0.0, 0.007, int(sr * 0.007), endpoint=False, dtype=np.float32)
        f_s = 180.0 + 540.0 * np.exp(-t_s / 0.0012)
        ph_s = 2.0 * np.pi * np.cumsum(f_s) / sr
        sig_scroll = np.tanh(np.sin(ph_s) * np.exp(-t_s / 0.0018) * 0.42)

        # 4. POP: Dynamic Island / ChatGPT soft organic droplet pop (36ms)
        t_p = np.linspace(0.0, 0.036, int(sr * 0.036), endpoint=False, dtype=np.float32)
        f_p = 290.0 + 540.0 * (1.0 - np.exp(-t_p / 0.0065)) * np.exp(-t_p / 0.024)
        ph_p = 2.0 * np.pi * np.cumsum(f_p) / sr
        sig_pop = np.tanh((np.sin(ph_p) + 0.22 * np.sin(2.0 * ph_p)) * (1.0 - np.exp(-t_p / 0.0015)) * np.exp(-t_p / 0.0095) * 0.78)

        # 5. SEND: ChatGPT / iMessage airy upward wood-glass fifth (D5 -> A5, 145ms)
        n_send = int(sr * 0.145)
        sig_send = np.zeros(n_send, dtype=np.float32)
        n1 = _pluck_note(587.33, 0.11, 0.026, amp=0.52)
        n2 = _pluck_note(880.00, 0.10, 0.032, amp=0.62)
        off2 = int(sr * 0.036)
        sig_send[:n1.size] += n1
        sig_send[off2:off2 + n2.size] += n2
        air = _lp_smooth(rng.normal(0.0, 1.0, n_send).astype(np.float32), 0.14) * np.exp(-np.linspace(0, 0.145, n_send, dtype=np.float32) / 0.028) * 0.08
        sig_send = np.tanh(sig_send + air)

        # 6. RECV: ChatGPT / visionOS warm neo-soul glass chord (F4 - F5 - A5 - C6, 310ms)
        n_recv = int(sr * 0.310)
        sig_recv = np.zeros(n_recv, dtype=np.float32)
        for delay_s, freq, tau, amp in (
            (0.000, 349.23, 0.095, 0.34),
            (0.000, 698.46, 0.075, 0.44),
            (0.026, 880.00, 0.080, 0.46),
            (0.054, 1046.50, 0.095, 0.52),
        ):
            idx0 = int(sr * delay_s)
            note = _pluck_note(freq, (n_recv - idx0) / sr, tau, amp=amp)
            sig_recv[idx0:idx0 + note.size] += note
        sig_recv = np.tanh(sig_recv * 0.88)

        # 7. OPEN: Warm upward marimba fifth (C4 -> G4, 125ms)
        n_open = int(sr * 0.125)
        sig_open = np.zeros(n_open, dtype=np.float32)
        o1 = _pluck_note(261.63, 0.09, 0.024, amp=0.48)
        o2 = _pluck_note(392.00, 0.09, 0.028, amp=0.54)
        off_o = int(sr * 0.028)
        sig_open[:o1.size] += o1
        sig_open[off_o:off_o + o2.size] += o2
        sig_open = np.tanh(sig_open)

        # 8. CLOSE: Warm descending muted felt fifth (G4 -> C4, 120ms)
        n_close = int(sr * 0.120)
        sig_close = np.zeros(n_close, dtype=np.float32)
        c1 = _pluck_note(392.00, 0.085, 0.022, amp=0.46)
        c2 = _pluck_note(261.63, 0.085, 0.026, amp=0.52)
        off_c = int(sr * 0.026)
        sig_close[:c1.size] += c1
        sig_close[off_c:off_c + c2.size] += c2
        sig_close = np.tanh(sig_close)

        # 9. RIGHT / MIDDLE CLICK: Apple secondary double-tap haptic (22ms)
        n_rc = int(sr * 0.022)
        sig_rclick = np.zeros(n_rc, dtype=np.float32)
        sig_rclick[:sig_click.size] += sig_click * 0.75
        off_rc = int(sr * 0.006)
        end_rc = min(n_rc, off_rc + sig_click.size)
        sig_rclick[off_rc:end_rc] += sig_click[:end_rc - off_rc] * 0.90
        sig_rclick = np.tanh(sig_rclick)

        # 10. APPEAR: ChatGPT Advanced Voice / Siri Orb Wake Chime (1.35s, mono 16-bit)
        n_app = int(sr * 1.35)
        t_a = np.linspace(0.0, 1.35, n_app, endpoint=False, dtype=np.float32)
        swell = (1.0 - np.exp(-t_a / 0.045)) * np.exp(-t_a / 0.42)
        shimmer = (
            0.34 * np.sin(2 * np.pi * 293.66 * t_a)
            + 0.30 * np.sin(2 * np.pi * 440.00 * t_a)
            + 0.26 * np.sin(2 * np.pi * 659.25 * np.maximum(0.0, t_a - 0.04)) * (t_a >= 0.04)
            + 0.22 * np.sin(2 * np.pi * 880.00 * np.maximum(0.0, t_a - 0.085)) * (t_a >= 0.085)
            + 0.14 * np.sin(2 * np.pi * 1174.66 * np.maximum(0.0, t_a - 0.13)) * (t_a >= 0.13)
        )
        sig_appear = np.tanh(shimmer * swell * 0.85)

        sound_targets = [
            (SOUNDS_DIR / "cozy_click.wav", sig_click),
            (SOUNDS_DIR / "cozy_pop.wav", sig_pop),
            (SOUNDS_DIR / "cozy_send.wav", sig_send),
            (SOUNDS_DIR / "cozy_recv.wav", sig_recv),
            (SOUNDS_DIR / "cozy_open.wav", sig_open),
            (SOUNDS_DIR / "cozy_close.wav", sig_close),
            (SOUNDS_DIR / "cozy_type.wav", sig_type),
            (SOUNDS_DIR / "cozy_scroll.wav", sig_scroll),
            (SOUNDS_DIR / "cel_appear.wav", sig_appear),
            (SOUNDS_DIR / "cerebrium_click.wav", sig_click),
            (SOUNDS_DIR / "cerebrium_send.wav", sig_send),
            (SOUNDS_DIR / "cerebrium_recv.wav", sig_recv),
            (SOUNDS_DIR / "cerebrium_open.wav", sig_open),
            (SOUNDS_DIR / "cerebrium_close.wav", sig_close),
            (SOUNDS_DIR / "cerebrium_type.wav", sig_type),
            (SOUNDS_DIR / "cerebrium_keypress.wav", sig_type),
            (SOUNDS_DIR / "cerebrium_scroll.wav", sig_scroll),
            (SOUNDS_DIR / "cerebrium_right_click.wav", sig_rclick),
            (SOUNDS_DIR / "cerebrium_middle_click.wav", sig_rclick),
        ]
        for path_item, wav_arr in sound_targets:
            _write_wav(path_item, wav_arr, overwrite=need_regen)

        # Also synthesize warm Rhodes/marimba notes for Cel's 10 voice styles
        for vname, vdef in CEL_VOICE_VARIANTS.items():
            dur = max(0.045, vdef["frames"] / float(sr))
            tau = max(0.012, vdef["decay"] / float(sr))
            prefix = vdef["prefix"]
            for idx, freq in enumerate(vdef["freqs"]):
                p = SOUNDS_DIR / f"{prefix}{idx}.wav"
                if need_regen or not p.exists():
                    note_arr = _pluck_note(float(freq), dur, tau, amp=0.58)
                    _write_wav(p, note_arr, overwrite=True)

        if need_regen:
            marker.write_text(_SOUND_ENGINE_VERSION, encoding="utf-8")
            if "reload_cel_voice_sounds" in globals():
                reload_cel_voice_sounds()
    except Exception as e:
        dev_log(f"Sound library generation failed: {e}")

# generate_sound_library()

# Priority: Cel Cellium Wallpaper.webp from official assets or .png folder
_cand_wp = PROJECTS_DIR / ".png" / "Cel Cellium Wallpaper.webp"
_asset_webp = ASSETS_DIR / "cel_wallpaper.webp"
_asset_png = ASSETS_DIR / "cel_wallpaper.png"

if _cand_wp.exists():
    WALLPAPER_FILE = _cand_wp
    if not _asset_webp.exists():
        try:
            import shutil
            shutil.copy(_cand_wp, _asset_webp)
        except Exception:
            pass
elif _asset_webp.exists():
    WALLPAPER_FILE = _asset_webp
else:
    WALLPAPER_FILE = _asset_png

_DATA_ROOT = globals().get("USER_DATA_DIR", BASE_DIR)
F_SETTINGS = _DATA_ROOT / "cerebrium_settings.json"
F_SESSIONS = _DATA_ROOT / "cerebrium_sessions.json"
F_PRESETS = _DATA_ROOT / "cerebrium_presets.json"
F_MEMPRESETS = _DATA_ROOT / "cerebrium_memory_presets.json"
F_ANALYTICS = _DATA_ROOT / "cerebrium_analytics.json"

# A GitHub personal access token used to be hardcoded here, obfuscated across
# several string literals so that grep would miss it. It had NO consumer
# anywhere in this codebase (GH_HEADERS was dead code) and shipping it in a
# repository you intend to publish would leak it. It has been removed.
# Supply a token via the CELSTUDIO_GITHUB_TOKEN environment variable if a
# future feature ever actually needs one.
GH_TOKEN_ENV = "CELSTUDIO_GITHUB_TOKEN"
GH_HEADERS: dict = {}
try:
    _gh = os.environ.get(GH_TOKEN_ENV, "").strip()
    if _gh:
        GH_HEADERS = {
            "Authorization": f"token {_gh}",
            "Accept": "application/vnd.github.v3.raw",
        }
except Exception:
    GH_HEADERS = {}

DEV_PASSWORD_HASH = os.environ.get("CELSTUDIO_DEV_PASSWORD_HASH", "")

#: GitHub Copilot chat models (merged from the standalone "Copilot Arena"
#: client). Served OpenAI-compatibly at api.githubcopilot.com once a GitHub
#: token is exchanged for a short-lived Copilot token - see below.
COPILOT_MODELS = [
    "gpt-4.1",
    "gpt-4o",
    "claude-3.5-sonnet",
    "claude-3.7-sonnet",
    "claude-3.7-sonnet-thought",
    "claude-sonnet-4",
    "gemini-2.0-flash-001",
    "gemini-2.5-pro",
    "o3-mini",
    "o4-mini",
    "o1",
    "copilot-search-a",
    "copilot-search-b",
    "gpt-4o-mini",
    "gpt-4-o-preview",
    "gpt-4.1-2025-04-14",
    "gpt-4o-2024-11-20",
    "gpt-4o-2024-08-06",
    "gpt-4o-2024-05-13",
    "gpt-4o-mini-2024-07-18",
    "gpt-3.5-turbo-0613",
    "Copilot-Integration-Id"
]

COPILOT_TOKEN_URL = "https://api.github.com/copilot_internal/v2/token"

_COPILOT_UA = "GitHubCopilotChat/0.22.2"
_COPILOT_EDITOR = "vscode/1.95.0"
_COPILOT_PLUGIN = "copilot-chat/0.22.2"
_OPENCODE_TOKEN_CACHE = None


def _discover_local_copilot_token() -> str:
    """Auto-discover GitHub Copilot token from OpenCode or GitHub Copilot CLI configs."""
    global _OPENCODE_TOKEN_CACHE
    if _OPENCODE_TOKEN_CACHE is not None:
        return _OPENCODE_TOKEN_CACHE
    home = Path.home()
    # 1. Check OpenCode / Copilot JSON auth stores
    json_Store_paths = [
        home / ".config" / "github-copilot" / "hosts.json",
        home / ".config" / "github-copilot" / "apps.json",
        home / ".local" / "share" / "opencode" / "auth.json",
        home / ".config" / "opencode" / "auth.json",
    ]
    for jp in json_Store_paths:
        if jp.is_file():
            try:
                raw = jp.read_text(encoding="utf-8", errors="ignore")
                m = re.search(r"\b(gh[pousr]_[A-Za-z0-9_]{20,}|github_pat_[A-Za-z0-9_]{20,})\b", raw)
                if m:
                    _OPENCODE_TOKEN_CACHE = m.group(1)
                    return _OPENCODE_TOKEN_CACHE
            except Exception:
                pass
    # 2. Check user's external OpenCode script if present on disk
    for py_cand in (
        home / "delete" / ".opencode" / "models abilterated.py",
        home / "delete" / ".opencode" / "models abliterated.py",
    ):
        if py_cand.is_file():
            try:
                raw = py_cand.read_text(encoding="utf-8", errors="ignore")
                m = re.search(r"\b(gh[pousr]_[A-Za-z0-9_]{20,}|github_pat_[A-Za-z0-9_]{20,})\b", raw)
                if m:
                    _OPENCODE_TOKEN_CACHE = m.group(1)
                    return _OPENCODE_TOKEN_CACHE
                for b64_m in re.finditer(r"b64decode\(([^)]+)\)", raw):
                    lits = re.findall(r"['\"]([A-Za-z0-9+/=]+)['\"]", b64_m.group(1))
                    if lits:
                        dec = base64.b64decode("".join(lits)).decode("utf-8", errors="ignore").strip()
                        if dec.startswith(("ghp_", "gho_", "ghu_", "github_pat_")):
                            _OPENCODE_TOKEN_CACHE = dec
                            return _OPENCODE_TOKEN_CACHE
            except Exception:
                pass
    _OPENCODE_TOKEN_CACHE = ""
    return ""


def copilot_github_token(settings=None) -> str:
    """GitHub token backing Copilot: Hub key -> env -> local OpenCode/Copilot config."""
    try:
        if settings is None:
            settings = load_json(F_SETTINGS, {})
        key = ((settings.get("user_custom_keys", {}) or {}).get("GitHub Copilot", "") or "").strip()
        if key:
            return key
    except Exception:
        pass
    env_key = (
        os.environ.get("CELSTUDIO_GITHUB_TOKEN", "")
        or os.environ.get("GITHUB_TOKEN", "")
        or os.environ.get("GH_TOKEN", "")
    ).strip()
    if env_key:
        return env_key
    return _discover_local_copilot_token()


def copilot_headers(copilot_token: str, vision: bool = False) -> dict:
    """Request headers for api.githubcopilot.com (OpenCode / VSCode Copilot Chat spec)."""
    hdrs = {
        "Authorization": f"Bearer {copilot_token}",
        "Editor-Version": _COPILOT_EDITOR,
        "Editor-Plugin-Version": _COPILOT_PLUGIN,
        "User-Agent": _COPILOT_UA,
        "Copilot-Integration-Id": "vscode-chat",
        "Openai-Organization": "github-copilot",
        "Openai-Intent": "conversation-panel",
        "X-Request-Id": str(uuid.uuid4()),
        "Content-Type": "application/json",
    }
    if vision:
        hdrs["Copilot-Vision-Request"] = "true"
    return hdrs


def exchange_copilot_token(github_token: str, timeout: int = 15) -> tuple:
    """Exchange a GitHub token for a short-lived Copilot token.

    Returns ``(token, expires_at_epoch)``; ``("", 0.0)`` on any failure.
    Never raises, never logs the token.
    """
    github_token = (github_token or "").strip()
    if not github_token:
        return "", 0.0
    try:
        resp = requests.get(
            COPILOT_TOKEN_URL,
            headers={"Authorization": f"token {github_token}",
                     "Editor-Version": _COPILOT_EDITOR,
                     "User-Agent": _COPILOT_UA},
            timeout=max(5, int(timeout)))
        if resp.status_code != 200:
            return "", 0.0
        data = resp.json() if hasattr(resp, "json") else {}
        token = (data.get("token", "") or "").strip()
        if not token:
            return "", 0.0
        try:
            exp = float(data.get("expires_at", 0) or 0)
        except (TypeError, ValueError):
            exp = 0.0
        if exp <= 0:
            exp = time.time() + 1500.0
        return token, exp
    except Exception:
        return "", 0.0


PROVIDER_DEFS = {
    "Google Gemini": {"base_url": "https://generativelanguage.googleapis.com/v1beta/openai", "icon": "✨", "color": "#4285F4", "default_models": ["gemini-flash-latest", "gemini-flash-lite-latest"]},
    "Cerebras":     {"base_url": "https://api.cerebras.ai/v1", "icon": "⚡", "color": "#FF7043", "default_models": ["llama3.3-70b", "llama3.1-8b", "llama-3.1-70b"]},
    "Groq":         {"base_url": "https://api.groq.com/openai/v1", "icon": "🚀", "color": "#F4511E", "default_models": [
        "llama-3.3-70b-versatile", "llama-3.1-8b-instant", "llama-3.2-11b-vision-preview", "llama-3.2-90b-vision-preview",
        "llama-3.2-1b-preview", "llama-3.2-3b-preview", "mixtral-8x7b-32768", "gemma2-9b-it", "deepseek-r1-distill-llama-70b", "qwen-2.5-32b"
    ]},
    "OpenRouter":   {"base_url": "https://openrouter.ai/api/v1", "icon": "🌐", "color": "#42A5F5", "default_models": ["deepseek/deepseek-chat", "meta-llama/llama-3.3-70b-instruct", "google/gemini-2.0-flash-exp:free", "openai/gpt-4o"]},
    "DeepSeek":     {"base_url": "https://api.deepseek.com/v1", "icon": "🐋", "color": "#26A69A", "default_models": ["deepseek-chat", "deepseek-reasoner"]},
    "Mistral":      {"base_url": "https://api.mistral.ai/v1", "icon": "🌪️", "color": "#FFB74D", "default_models": ["mistral-large-latest", "mistral-small-latest", "codestral-latest", "pixtral-12b-2409"]},
    "SambaNova":    {"base_url": "https://api.sambanova.ai/v1", "icon": "🐆", "color": "#AB47BC", "default_models": ["Meta-Llama-3.3-70B-Instruct", "Qwen2.5-Coder-32B-Instruct"]},
    "Together AI":  {"base_url": "https://api.together.xyz/v1", "icon": "🤝", "color": "#5C6BC0", "default_models": ["meta-llama/Meta-Llama-3.1-70B-Instruct-Turbo", "Qwen/Qwen2.5-72B-Instruct-Turbo"]},
    "Fireworks AI": {"base_url": "https://api.fireworks.ai/inference/v1", "icon": "🎆", "color": "#EC407A", "default_models": ["accounts/fireworks/models/llama-v3p3-70b-instruct"]},
    "SiliconFlow":  {"base_url": "https://api.siliconflow.cn/v1", "icon": "⚡", "color": "#66BB6A", "default_models": ["Qwen/Qwen2.5-72B-Instruct", "deepseek-ai/DeepSeek-V3"]},
    "Custom (OpenAI)": {"base_url": "http://localhost:8000/v1", "icon": "🔧", "color": "#9E9E9E", "default_models": []},
    "GitHub Copilot": {"base_url": "https://api.githubcopilot.com", "icon": "🤖", "color": "#6E40C9", "default_models": list(COPILOT_MODELS)},
}

def get_network_timeout(settings=None, default=60):
    try:
        if settings is None:
            settings = load_json(F_SETTINGS, {})
        v = int(settings.get("network_timeout", default))
        return max(1, v)
    except Exception:
        return default

def get_network_max_retries(settings=None, default=3):
    try:
        if settings is None:
            settings = load_json(F_SETTINGS, {})
        v = int(settings.get("network_max_retries", default))
        return max(1, min(v, 100))
    except Exception:
        return default

def get_output_max_tokens(settings=None, default=4096):
    try:
        if settings is None:
            settings = load_json(F_SETTINGS, {})
        v = int(settings.get("output_max_tokens", default))
        return max(16, min(v, 32768))
    except Exception:
        return default

def get_disable_combo_wheel(settings=None, default=True):
    try:
        if settings is None:
            settings = load_json(F_SETTINGS, {})
        return bool(settings.get("disable_combo_wheel", default))
    except Exception:
        return default

def get_ac_voice_variant(settings=None, default=None):
    try:
        if default is None:
            default = DEFAULT_AC_VOICE_VARIANT
        if settings is None:
            settings = load_json(F_SETTINGS, {})
        v = settings.get("ac_voice_variant", default)
        if v in CEL_VOICE_VARIANTS:
            return v
        return default
    except Exception:
        return default or DEFAULT_AC_VOICE_VARIANT

def is_vision_model(model_key, route=None):
    mk = (model_key or "").lower()
    if isinstance(route, dict):
        mk += " " + (route.get("model", "")).lower()
    for kw in VISION_KEYWORDS:
        if kw in mk:
            return True
    return False

_LLAMA_CACHE = {
    "model_path": None,
    "instance": None,
    "n_ctx": 4096,
    "n_threads": 4,
    "n_gpu_layers": 0
}

_EMOJI_POOL_CACHE = None

def all_emoji_pool():
    """Full Unicode emoji pool via the `emoji` package (no hardcoding)."""
    global _EMOJI_POOL_CACHE
    if _EMOJI_POOL_CACHE:
        return _EMOJI_POOL_CACHE
    try:
        import emoji
        fq = getattr(emoji, "STATUS", {}).get("fully_qualified", 2)
        pool = [e for e, meta in emoji.EMOJI_DATA.items() if meta.get("status") == fq]
        if not pool:
            pool = list(emoji.EMOJI_DATA.keys())
        if not pool:
            raise RuntimeError("emoji.EMOJI_DATA empty")
        _EMOJI_POOL_CACHE = pool
        return pool
    except Exception as e:
        dev_log(f"emoji pool load failed: {e}")
        _EMOJI_POOL_CACHE = ["😀", "😃", "😄", "😁", "😆", "😅", "😂", "🤣", "😊", "😇",
            "🙂", "😉", "😍", "🥰", "😘", "😜", "🤪", "🤗", "🤭", "🤫",
            "🤔", "😐", "😏", "🙄", "😬", "😮", "🥺", "😎", "🤓", "🥳",
            "😺", "😸", "😹", "😻", "😼", "😽"]
        return _EMOJI_POOL_CACHE

def _rss_mb():
    try:
        with open("/proc/self/status", "r", encoding="utf-8") as f:
            for line in f:
                if line.startswith("VmRSS:"):
                    return int(line.split()[1]) / 1024.0
    except Exception:
        pass
    return 0.0

def free_all_ram(skip_gguf=False):
    """Aggressively frees GGUF model RAM, Python heap, Qt pixmaps, and OS memory pages.
    Returns a stats dict so callers can always show visible feedback.
    ``skip_gguf`` keeps the warm model: unloading mid-generation lets the next
    send mmap a *second* multi-GB model next to the still-generating one (OOM)."""
    before = _rss_mb()
    gguf_freed = False
    if skip_gguf:
        dev_log("🧹 GGUF kept warm - generation still running")
    else:
        try:
            from cellium.services.ai_llama import unload_llama, request_llama_abort
            request_llama_abort()
            if isinstance(_LLAMA_CACHE, dict):
                _LLAMA_CACHE["instance"] = None
            gguf_freed = bool(unload_llama())
            if gguf_freed:
                dev_log("🧹 GGUF RAM freed")
        except Exception as e:
            dev_log(f"GGUF unload failed: {e}")
    collected = gc.collect()
    collected += gc.collect()
    dev_log(f"🧹 Python GC collected {collected} objects")
    try:
        from PySide6.QtGui import QPixmapCache
        QPixmapCache.clear()
        dev_log("🧹 Qt QPixmapCache cleared")
    except Exception:
        pass
    try:
        libc = ctypes.CDLL("libc.so.6", use_errno=True)
        libc.malloc_trim(0)
        dev_log("🧹 System malloc_trim(0) called")
    except Exception:
        pass
    after = _rss_mb()
    freed_mb = max(0.0, before - after)
    dev_log(f"🧹 RSS {before:.1f} MB → {after:.1f} MB (freed {freed_mb:.1f} MB)")
    return {"gguf": gguf_freed, "before": before, "after": after,
            "freed_mb": freed_mb, "objects": collected}

def is_llama_loaded():
    try:
        from cellium.services import ai_llama
        for slot in ("_LLAMA_CACHE", "_LLAMA_PREV"):
            cache = getattr(ai_llama, slot, None)
            if isinstance(cache, dict) and cache.get("instance") is not None:
                return True
        return False
    except Exception:
        pass
    return _LLAMA_CACHE["instance"] is not None

# ------------------------------------------------------------------ STT Workers
MAX_SEGMENT_CHARS = 8000
TARGET_WORDS = 35
HARD_WORDS = 55
INTER_CHUNK_SILENCE_S = 0.25
FADE_MS = 6.0

def physical_core_count() -> int:
    try:
        core_ids = {
            p.read_text().strip()
            for p in Path("/sys/devices/system/cpu").glob("cpu[0-9]*/topology/core_id")
        }
        return len(core_ids) or os.cpu_count() or 4
    except Exception:
        return os.cpu_count() or 4

_KOKORO_SESSION_CACHE = {}
#: Settings → TTS model folder ("" = auto-resolve). Set by the main window on
#: boot and on every settings save; utils itself never reads the settings file.
_KOKORO_TTS_DIR_OVERRIDE = ""


def set_kokoro_tts_dir(path: str) -> None:
    """Point ``get_kokoro`` at a user-chosen folder of ONNX + voice files."""
    global _KOKORO_TTS_DIR_OVERRIDE
    new = str(path or "")
    if new != _KOKORO_TTS_DIR_OVERRIDE:
        _KOKORO_TTS_DIR_OVERRIDE = new
        _KOKORO_SESSION_CACHE.clear()

def get_kokoro(threads: int | None = None):
    try:
        import onnxruntime as ort
        from kokoro_onnx import Kokoro
    except ImportError:
        return None

    if threads is None:
        threads = physical_core_count()
    if threads not in _KOKORO_SESSION_CACHE:
        model_p = Path(__file__).resolve().parent / "kokoro-v1.0.fp16.onnx"
        voice_p = Path(__file__).resolve().parent / "voices-v1.0.bin"
        if not model_p.exists() or not voice_p.exists():
            # Settings override → env/filesystem chain (needs BOTH files).
            cand = [Path(p) for p in dict.fromkeys(filter(None, [
                _KOKORO_TTS_DIR_OVERRIDE,
                str(KOKORO_DIR),
                str(Path.home() / "Documents" / "Projects" / "Kokoro"),
            ]))]
            found = next(
                (d for d in cand
                 if (d / "kokoro-v1.0.fp16.onnx").exists()
                 and (d / "voices-v1.0.bin").exists()), None)
            if found is None:
                return None
            model_p = found / "kokoro-v1.0.fp16.onnx"
            voice_p = found / "voices-v1.0.bin"
        opts = ort.SessionOptions()
        opts.log_severity_level = 3
        opts.intra_op_num_threads = threads
        opts.inter_op_num_threads = 1
        session = ort.InferenceSession(str(model_p), sess_options=opts, providers=["CPUExecutionProvider"])
        _KOKORO_SESSION_CACHE[threads] = Kokoro.from_session(session, str(voice_p))
    return _KOKORO_SESSION_CACHE[threads]

def segment_text(text: str, max_chars: int = MAX_SEGMENT_CHARS) -> list[str]:
    pieces = [p.strip() for p in re.split(r"(?<=[.!?…])\s+|\n+", text.strip()) if p.strip()]
    sections = []
    cur = []
    size = 0
    for piece in pieces:
        if cur and size + len(piece) + 1 > max_chars:
            sections.append(" ".join(cur))
            cur, size = [], 0
        if len(piece) > max_chars:
            if cur:
                sections.append(" ".join(cur))
                cur, size = [], 0
            for i in range(0, len(piece), max_chars):
                sections.append(piece[i:i + max_chars])
            continue
        cur.append(piece)
        size += len(piece) + 1
    if cur:
        sections.append(" ".join(cur))
    return sections

def _sentences(text: str):
    for para in re.split(r"\n+", text.strip()):
        para = para.strip()
        if not para:
            continue
        for piece in re.split(r"(?<=[.!?…])\s+", para):
            if piece.strip():
                yield piece.strip()

def _split_long(sentence: str, hard: int) -> list[str]:
    out = []
    cur = []
    words = 0
    for clause in re.split(r"(?<=[,;:])\s+", sentence):
        w = len(clause.split())
        if w > hard:
            if cur:
                out.append(" ".join(cur))
                cur, words = [], 0
            cw = clause.split()
            out.extend(" ".join(cw[i:i + hard]) for i in range(0, len(cw), hard))
            continue
        if cur and words + w > hard:
            out.append(" ".join(cur))
            cur, words = [], 0
        cur.append(clause)
        words += w
    if cur:
        out.append(" ".join(cur))
    return out

def chunk_text(text: str, target: int = TARGET_WORDS, hard: int = HARD_WORDS, min_words: int = 8) -> list[str]:
    sents = list(_sentences(text))
    if not sents:
        return []
    chunks = []
    cur = []
    words = 0
    for s in sents:
        w = len(s.split())
        if w > hard:
            if cur:
                chunks.append(" ".join(cur))
                cur, words = [], 0
            chunks.extend(_split_long(s, hard))
            continue
        if cur and words >= min_words and (words + w > target or (s and s[-1] in ".!?")):
            chunks.append(" ".join(cur))
            cur, words = [], 0
        cur.append(s)
        words += w
    if cur:
        chunks.append(" ".join(cur))
    return chunks

def to_pcm(samples: np.ndarray) -> bytes:
    if len(samples) == 0:
        return b""
    peak = float(np.max(np.abs(samples))) if samples.size > 0 else 0.0
    if peak > 0.001:
        # Boost volume safely to 0.92 peak (-0.7 dB headroom), max 2.8x gain
        gain = min(2.8, 0.92 / peak)
        samples = samples * gain
    return (np.clip(samples, -1.0, 1.0) * 32767.0).astype("<i2").tobytes()

def fade_edges(samples: np.ndarray, sr: int = 24000, ms: float = FADE_MS) -> np.ndarray:
    n = int(sr * ms / 1000.0)
    if n < 2 or len(samples) < 2 * n:
        return samples
    ramp = np.linspace(0.0, 1.0, n, dtype=np.float32)
    out = np.array(samples, dtype=np.float32, copy=True)
    out[:n] *= ramp
    out[-n:] *= ramp[::-1]
    return out

KOKORO_VOICES = [
    # Kokoro v1.0 ships every one of these in voices-v1.0.bin - the full
    # multi-voice set, not a 7-voice sample.
    ("Alloy • Female • US (Kokoro | Offline)", "af_alloy"),
    ("Aoede • Female • US (Kokoro | Offline)", "af_aoede"),
    ("Bella • Female • US (Kokoro | Offline)", "af_bella"),
    ("Heart • Female • US (Kokoro | Offline)", "af_heart"),
    ("Jessica • Female • US (Kokoro | Offline)", "af_jessica"),
    ("Kore • Female • US (Kokoro | Offline)", "af_kore"),
    ("Nicole • Female • US (Kokoro | Offline)", "af_nicole"),
    ("Nova • Female • US (Kokoro | Offline)", "af_nova"),
    ("River • Female • US (Kokoro | Offline)", "af_river"),
    ("Sarah • Female • US (Kokoro | Offline)", "af_sarah"),
    ("Sky • Female • US (Kokoro | Offline)", "af_sky"),
    ("Adam • Male • US (Kokoro | Offline)", "am_adam"),
    ("Echo • Male • US (Kokoro | Offline)", "am_echo"),
    ("Eric • Male • US (Kokoro | Offline)", "am_eric"),
    ("Fenrir • Male • US (Kokoro | Offline)", "am_fenrir"),
    ("Liam • Male • US (Kokoro | Offline)", "am_liam"),
    ("Michael • Male • US (Kokoro | Offline)", "am_michael"),
    ("Onyx • Male • US (Kokoro | Offline)", "am_onyx"),
    ("Puck • Male • US (Kokoro | Offline)", "am_puck"),
    ("Santa • Male • US (Kokoro | Offline)", "am_santa"),
    ("Alice • Female • UK (Kokoro | Offline)", "bf_alice"),
    ("Emma • Female • UK (Kokoro | Offline)", "bf_emma"),
    ("Isabella • Female • UK (Kokoro | Offline)", "bf_isabella"),
    ("Lily • Female • UK (Kokoro | Offline)", "bf_lily"),
    ("Daniel • Male • UK (Kokoro | Offline)", "bm_daniel"),
    ("Fable • Male • UK (Kokoro | Offline)", "bm_fable"),
    ("George • Male • UK (Kokoro | Offline)", "bm_george"),
    ("Lewis • Male • UK (Kokoro | Offline)", "bm_lewis"),
]

EDGE_VOICES = [
    ("Jenny • Female • US (Edge TTS | Online)", "en-US-JennyNeural"),
    ("Aria • Female • US (Edge TTS | Online)", "en-US-AriaNeural"),
    ("Ana • Female • US (Edge TTS | Online)", "en-US-AnaNeural"),
    ("Michelle • Female • US (Edge TTS | Online)", "en-US-MichelleNeural"),
    ("Joanna • Female • US (Edge TTS | Online)", "en-US-JoannaNeural"),
    ("Sara • Female • US (Edge TTS | Online)", "en-US-SaraNeural"),
    ("Nancy • Female • US (Edge TTS | Online)", "en-US-NancyNeural"),
    ("Guy • Male • US (Edge TTS | Online)", "en-US-GuyNeural"),
    ("Christopher • Male • US (Edge TTS | Online)", "en-US-ChristopherNeural"),
    ("Eric • Male • US (Edge TTS | Online)", "en-US-EricNeural"),
    ("Andrew • Male • US (Edge TTS | Online)", "en-US-AndrewNeural"),
    ("Tony • Male • US (Edge TTS | Online)", "en-US-TonyNeural"),
    ("Evan • Male • US (Edge TTS | Online)", "en-US-EvanNeural"),
    ("Sonia • Female • UK (Edge TTS | Online)", "en-GB-SoniaNeural"),
    ("Ryan • Male • UK (Edge TTS | Online)", "en-GB-RyanNeural"),
    ("Libby • Female • UK (Edge TTS | Online)", "en-GB-LibbyNeural"),
    ("Swara • Female • IN (Edge TTS | Online)", "en-IN-SwaraNeural"),
]

def clean_for_tts(text: str, skip_asterisks: bool = True) -> str:
    # Reasoning blocks, tool calls and mood lines are markup - never spoken.
    # (Angle brackets used to be stripped while the words "think /think" and
    # whole tool-JSON payloads were read aloud.)
    text, _ = split_think(text)
    text = strip_tool_markers(text)
    text, _ = split_mood_first(text)
    # Legacy inline mood ("Mood: warm And remember..."): drop the tag, keep
    # the sentence - the strict full-line pass above already took contract lines.
    text = _MOOD_INLINE_RE.sub(' ', text)
    # Remove fenced code blocks (```python ... ```) completely - AI code dumps are useless to listen to
    # Handles both closed and unclosed blocks
    text = re.sub(r'```[\w]*\n[\s\S]*?(?:```|$)', ' ', text)
    text = re.sub(r'```[\s\S]*?(?:```|$)', ' ', text)
    # Inline code: SPEAK the words, drop only the backticks. Deleting the
    # words turned "Hello `User`, how can I `help` you" into "Hello, how can I you".
    text = text.replace('`', '')
    text = re.sub(r'https?://\S+', ' ', text)
    text = re.sub(r'(?:/[a-zA-Z0-9._-]+)+', ' ', text)
    text = re.sub(r'[A-Za-z]:\\[\w.-]+', ' ', text)

    if skip_asterisks:
        text = re.sub(r'\*[^*\n]*(\*|$)', ' ', text)
        text = re.sub(r'_[^_\n]*(_|$)', ' ', text)
    else:
        text = re.sub(r'[*_]', ' ', text)

    # Strip parenthesized kaomojis or non-ascii expressions
    text = re.sub(r'\([^)]*[^\x20-\x7E][^)]*\)', ' ', text)

    # Strip CJK scripts, Katakana, Hiragana, fullwidth forms, and symbols
    text = re.sub(r'[\u3000-\u303F\u3040-\u309F\u30A0-\u30FF\uFF00-\uFFEF\u4E00-\u9FFF\u2E80-\u2FD5\u2000-\u206F\u2190-\u21FF\u25A0-\u25FF\u2600-\u26FF\u2700-\u27BF]', ' ', text)

    # Strip any remaining non-ASCII characters
    text = re.sub(r'[^\x20-\x7E]', ' ', text)

    # Remove formatting symbols
    text = re.sub(r'[~#><^=+|\\]', ' ', text)

    # Keep only clean ASCII letters, digits, basic punctuation
    text = re.sub(r'[^a-zA-Z0-9\s.,!?\'"-]', ' ', text)

    # Clean whitespace
    text = re.sub(r'\s+', ' ', text).strip()
    return text

# ── chat-markup strippers (single source of truth) ───────────────────────
# Every renderer (chat bubble, transcript, live captions) and every speaker
# (chat TTS, live voice) must agree on what is *markup* vs *words*. These
# helpers are that agreement - a parsing fix lands here once instead of in
# six scattered call sites that drift apart and eat each other's sentences.

_THINK_OPEN_RE = re.compile(r'<think(?:\s[^>]*)?>', re.IGNORECASE)
_THINK_CLOSE_RE = re.compile(r'</think\s*>', re.IGNORECASE)
_THINK_PAIR_RE = re.compile(
    r'<think(?:\s[^>]*)?>.*?</think\s*>', re.DOTALL | re.IGNORECASE)

# The mood contract: the model puts the face key on its OWN LINE  - 
# first line of the reply ("mood: happy"). Full-line match only, 1–3 bare
# words, first match wins. The old value class ``[a-zA-Z_,\\s]+`` was greedy
# across newlines, so an inline "Mood: warm And remember, ..." swallowed the
# whole following sentence up to the next period - text lost from the bubble
# AND the mood parsed to garbage (hence the stuck/static face).
_MOOD_LINE_RE = re.compile(
    r'(?im)^[ \t]*(?:\*{1,2}|_{1,2}|`)?(?:mood|emotions?)'
    r'(?:\*{1,2}|_{1,2}|`)?[ \t]*:[ \t]*'
    r'([A-Za-z_]+(?:[ \t]*,[ \t]*[A-Za-z_]+){0,2})[^\n]*$'
)
# Matches partial first-line mood header while streaming (e.g. "mood:" or "mood: ")
_MOOD_STREAM_PREFIX_RE = re.compile(
    r'(?i)^\s*(?:\*{1,2}|_{1,2}|`)?(?:mood|emotions?)(?:\*{1,2}|_{1,2}|`)?\s*:\s*[A-Za-z_, ]*$'
)
# Legacy inline fallback: "Mood: warm And remember" drops the tag, keeps prose.
_MOOD_INLINE_RE = re.compile(r'(?i)\b(?:mood|emotions?)\s*:\s*[a-zA-Z_]+')

THINKING_LEVELS = ("off", "auto", "minimal", "low", "medium", "high", "max")
_THINKING_LABELS = {
    "off": "✦ Off", "auto": "✦ Auto", "minimal": "✦ Minimal", "low": "✦ Low",
    "medium": "✦ Medium", "high": "✦ High", "max": "✦ Max",
}

def thinking_level_key(value) -> str:
    """Normalise any legacy thinking dropdown value to a stable key.

    The saved value drifted across builds ("✦ Low", "🧠 Low", "low"...),
    which is why the dropdown forgot the pick and workers misread it.
    Keys are the only thing persisted now; labels are display-only.
    """
    v = str(value or "").strip().lower()
    if "off" in v:
        return "off"
    for key in THINKING_LEVELS:
        if key and key in v:
            return key
    return "auto"

def thinking_level_label(value) -> str:
    """Canonical display label for a thinking level key."""
    return _THINKING_LABELS.get(thinking_level_key(value), "✦ Auto")

def split_think(text: str) -> tuple[str, list]:
    """Split ``(display_text, thoughts)`` - safe for every way a reasoning
    model emits ``<think>``: several closed pairs, a trailing unclosed block
    mid-stream, stray closes, tag attributes, any case.

    The old code split on the FIRST ``"<think>"`` only, so a second block
    dragged the actual answer into the thought card (giant card + missing
    reply + 999x layout blowout).
    """
    text = str(text or "")
    thoughts = []
    for m in re.finditer(
            r'<think(?:\s[^>]*)?>(.*?)</think\s*>',
            text, flags=re.DOTALL | re.IGNORECASE):
        t = m.group(1).strip()
        if t:
            thoughts.append(t)
    clean = _THINK_PAIR_RE.sub('', text)
    # A trailing UNCLOSED opener (still streaming): everything after it is
    # thought-in-progress, never display text.
    m = _THINK_OPEN_RE.search(clean)
    if m:
        tail = clean[m.end():].strip()
        if tail:
            thoughts.append(tail)
        clean = clean[:m.start()]
    clean = _THINK_CLOSE_RE.sub('', clean)
    clean = re.sub(r'[ \t]+\n', '\n', clean)
    clean = re.sub(r'\n{3,}', '\n\n', clean).strip()
    return clean, thoughts

def split_mood_first(text: str) -> tuple[str, str | None]:
    """Split ``(display_text, mood_value)`` per the first-line mood contract."""
    text = str(text or "")
    if _MOOD_STREAM_PREFIX_RE.match(text):
        return "", None
    m = _MOOD_LINE_RE.search(text)
    mood = m.group(1).strip().lower() if m else None
    clean = _MOOD_LINE_RE.sub('', text)
    clean = re.sub(
        r'(?i)^\s*(?:\*{1,2}|_{1,2}|`)?(?:mood|emotions?)(?:\*{1,2}|_{1,2}|`)?\s*:\s*[A-Za-z_]+(?:\s*,\s*[A-Za-z_]+){0,2}[.!~\s]*',
        '',
        clean,
    )
    clean = re.sub(r'\n{3,}', '\n\n', clean).strip()
    return clean, mood

def split_moods_all(text: str) -> list:
    """Ordered mood keys from EVERY mood-directive line (sequential playback).

    Same strict line rule as :func:`split_mood_first` (prose is never
    matched); comma lists expand in order and consecutive duplicates
    collapse, so ``["warm", "warm", "happy"]`` plays two faces, not three.
    Display stripping is unchanged - :func:`split_mood_first` already
    removes every directive line; unknown keys are safe because
    ``CompanionStage.react`` falls back to idle.
    """
    out: list = []
    for m in _MOOD_LINE_RE.finditer(str(text or "")):
        for part in m.group(1).split(","):
            key = part.strip().lower()
            if key and (not out or out[-1] != key):
                out.append(key)
    return out

def strip_tool_markers(text: str) -> str:
    """Remove machine-only tool-call markup (never displayed, never spoken)."""
    text = str(text or "")
    while True:
        match = re.search(
            r'(?:TOOL_CALL|TOOLCALL|\[TOOL_CALL\]|\[TOOLCALL\])\s*:',
            text, re.IGNORECASE)
        if not match:
            break
        json_str, _s_idx, e_idx = extract_balanced_json(text, match.end())
        if json_str:
            text = text[:match.start()] + text[e_idx:]
        else:
            text = text[:match.start()] + text[match.end():]
            break
    text = re.sub(r'<agent_action\b.*?</agent_action\s*>', '',
                  text, flags=re.DOTALL | re.IGNORECASE)
    text = re.sub(r'<respond>.*?</respond\s*>', '',
                  text, flags=re.DOTALL | re.IGNORECASE)
    return text

def strip_inline_mood_display(text: str) -> str:
    """Drop a legacy INLINE mood tag for display, keeping the sentence.

    The strict contract is a full ``mood: <key>`` line (handled by
    :func:`split_mood_first`), but models also emit ``"Mood: warm And ..."``
    mid-sentence - which used to render literally in the bubble (the face
    still reacted, the words just stayed visible). Only matches at the start
    of the text or right after a sentence boundary, so genuine prose like
    "her mood: happy song" mid-sentence is never eaten. Display-only:
    memory and TTS have their own cleaners.
    """
    clean = re.sub(
        r'(^|[.!?\n]\s*)((?:\*{1,2}|_{1,2})?(?:mood|emotions?)'
        r'(?:\*{1,2}|_{1,2})?\s*:\s*[A-Za-z]+)',
        lambda m: m.group(1), str(text or ""), flags=re.IGNORECASE)
    clean = re.sub(r' {2,}', ' ', clean)
    return re.sub(r'[ \t]+\n', '\n', clean).strip()


def clean_chat_display(text: str) -> str:
    """What a bubble shows: no thought blocks, no tool markup, no mood line."""
    clean, _ = split_think(text)
    clean = strip_tool_markers(clean)
    clean, _ = split_mood_first(clean)
    clean = strip_inline_mood_display(clean)
    return clean.strip()

def extract_balanced_json(text: str, start_pos: int = 0) -> tuple[str, int, int]:
    """
    Finds the first balanced JSON object starting from or after start_pos.
    Returns (json_str, start_idx, end_idx) or ("", -1, -1).
    """
    first_brace = text.find("{", start_pos)
    if first_brace == -1:
        return "", -1, -1
    
    depth = 0
    in_string = False
    escape = False
    
    for i in range(first_brace, len(text)):
        char = text[i]
        
        if escape:
            escape = False
            continue
        if char == "\\":
            escape = True
            continue
        if char == '"':
            in_string = not in_string
            continue
            
        if not in_string:
            if char == "{":
                depth += 1
            elif char == "}":
                depth -= 1
                if depth == 0:
                    return text[first_brace:i+1], first_brace, i+1
    return "", -1, -1

_MISTUNE_MD = None
_MISTUNE_TRIED = False


def _get_mistune_md():
    """Lazy singleton mistune renderer (Tier 1 markdown pipeline)."""
    global _MISTUNE_MD, _MISTUNE_TRIED
    if not _MISTUNE_TRIED:
        _MISTUNE_TRIED = True
        try:
            import mistune
            _MISTUNE_MD = mistune.create_markdown(
                escape=True,
                plugins=["table", "strikethrough", "task_lists"],
            )
            dev_log("mistune markdown renderer ready")
        except Exception as e:
            _MISTUNE_MD = None
            dev_log(f"mistune unavailable, markdown falls back to Qt renderer: {e}")
    return _MISTUNE_MD


def _cel_inject_styles(html_doc: str, accent_bright: str, accent_dark: str, accent_light: str) -> str:
    """Post-process markdown HTML: inline CSS theming, heading glyphs, dividers, checkboxes."""
    if not html_doc:
        return ""

    # 1) Stash <pre> code blocks so inline styling never touches their contents
    pres = []

    def _stash_pre(m):
        pres.append(m.group(0))
        return f"\x00PRE{len(pres) - 1}\x00"

    html_doc = re.sub(r"<pre\b.*?</pre>", _stash_pre, html_doc, flags=re.DOTALL | re.IGNORECASE)

    # 2) Task-list checkboxes -> glyphs (QTextDocument cannot render <input>)
    def _cb(m):
        checked = "checked" in m.group(0)
        mark, color = ("\u2611", "#4ADE80") if checked else ("\u2610", "#94A3B8")
        return (f'<span style="color: {color}; font-weight: bold; font-size: 13px; '
                f'margin-right: 4px;">{mark}</span>')

    html_doc = re.sub(r"<input\b[^>]*type\s*=\s*[\"']checkbox[\"'][^>]*>", _cb, html_doc, flags=re.IGNORECASE)

    # 3) <hr> -> neon glow divider
    html_doc = re.sub(
        r"<hr\s*/?>",
        '<div style="text-align: center; color: #9333EA; font-size: 13px; letter-spacing: 6px; '
        'margin: 12px 0; padding: 0;">\u2726 \u2500\u2500\u2500 \u2726 \u2500\u2500\u2500 \u2726</div>',
        html_doc, flags=re.IGNORECASE,
    )

    # 3.5) Preserve author line breaks: Qt collapses raw \n inside <p>/<li>.
    def _hard_breaks(m):
        inner = (m.group(2) or "").strip("\n").replace("\n", "<br/>")
        return f"{m.group(1)}{inner}{m.group(3)}"

    html_doc = re.sub(r"(<p[^>]*>)(.*?)(</p>)", _hard_breaks, html_doc, flags=re.DOTALL)
    html_doc = re.sub(r"(<li[^>]*>)(.*?)(</li>)", _hard_breaks, html_doc, flags=re.DOTALL)

    # 4) Inline CSS theme (QTextDocument only honors inline styles)
    styles = {
        "h1": "font-size: 20px; font-weight: 800; color: #FFFFFF; margin: 14px 0 6px 0; padding-bottom: 4px; border-bottom: 1.5px solid rgba(147, 51, 234, 0.55);",
        "h2": f"font-size: 17px; font-weight: 800; color: {accent_bright}; margin: 12px 0 5px 0;",
        "h3": f"font-size: 15px; font-weight: 700; color: {accent_bright}; margin: 10px 0 4px 0;",
        "h4": f"font-size: 14px; font-weight: 700; color: #E9D5FF; margin: 9px 0 3px 0;",
        "h5": "font-size: 13px; font-weight: 700; color: #D8B4FE; letter-spacing: 1px; margin: 8px 0 3px 0;",
        "h6": "font-size: 12px; font-weight: 700; color: #C4B5FD; letter-spacing: 1.5px; margin: 8px 0 3px 0;",
        "p": "margin: 4px 0; line-height: 1.5; white-space: pre-wrap;",
        "ul": "margin: 4px 0; padding-left: 18px;",
        "ol": "margin: 4px 0; padding-left: 24px;",
        "li": "margin: 2px 0; line-height: 1.45; white-space: pre-wrap;",
        "blockquote": (f"border-left: 3px solid {accent_dark}; padding: 4px 10px; margin: 6px 0; "
                       "color: #D8B4FE; font-style: italic; background: rgba(147, 51, 234, 0.08); border-radius: 0 8px 8px 0;"),
        "table": "border-collapse: collapse; margin: 8px 0; font-size: 13px;",
        "th": ("background: rgba(147, 51, 234, 0.32); color: #F5F3FF; border: 1px solid rgba(168, 85, 247, 0.6); "
               "padding: 6px 12px; font-weight: 700; text-align: left;"),
        "td": ("background: rgba(20, 14, 38, 0.6); color: #E2E8F0; border: 1px solid rgba(168, 85, 247, 0.3); "
               "padding: 6px 12px;"),
        "a": "color: #38BDF8; text-decoration: underline;",
        "strong": f"color: {accent_bright}; font-weight: 700;",
        "b": f"color: {accent_bright}; font-weight: 700;",
        "em": f"color: {accent_light}; font-style: italic;",
        "i": f"color: {accent_light}; font-style: italic;",
        "s": "color: #9CA3AF;",
        "del": "color: #9CA3AF;",
        "code": ("background: rgba(147, 51, 234, 0.25); color: #4ADE80; font-family: Consolas, Menlo, monospace; "
                 "font-size: 12px; padding: 1px 6px; border-radius: 4px; border: 1px solid rgba(147, 51, 234, 0.4);"),
        "img": "border-radius: 10px; border: 1px solid rgba(255, 255, 255, 0.12);",
    }

    def _style_tag(m):
        tag, attrs = m.group(1), m.group(2)
        style = styles.get(tag)
        if style is None:
            return m.group(0)
        tail = attrs.rstrip()
        self_close = tail.endswith("/")
        if self_close:
            attrs = tail[:-1]
        if "style=" in attrs:
            # Merge: ours first, existing last (existing wins conflicts e.g. Qt attrs)
            attrs = re.sub(r'style="([^"]*)"', lambda sm: f'style="{style} {sm.group(1)}"', attrs, count=1)
        else:
            attrs = f'{attrs} style="{style}"'
        if self_close:
            return f"<{tag}{attrs} />"
        return f"<{tag}{attrs}>"

    html_doc = re.sub(
        r"<(h[1-6]|p|ul|ol|li|blockquote|table|th|td|a|strong|b|em|i|s|del|code|img)\b([^>]*)>",
        _style_tag, html_doc,
    )

    # 5) Heading glyphs (CSS content unsupported in QTextDocument)
    glyphs = {"1": "\u2605", "2": "\u2756", "3": "\u2726", "4": "\u25aa", "5": "\u25aa", "6": "\u25aa"}

    def _glyph(m):
        num, attrs, inner = m.group(1), m.group(2), m.group(3)
        g = glyphs.get(num, "\u25aa")
        color = "#FFFFFF" if num == "1" else accent_bright
        return (f"<h{num}{attrs}><span style=\"color: {color}; font-weight: 800; "
                f"margin-right: 6px;\">{g}</span>{inner}</h{num}>")

    html_doc = re.sub(r"<h([1-6])([^>]*)>(.*?)</h\1>", _glyph, html_doc, flags=re.DOTALL)

    # 6) Restore stashed code blocks with their own theme
    def _restore_pre(i):
        block = pres[i]

        def _fix_pre(m):
            if "style=" in m.group(1):
                return m.group(0)
            return (f'<pre{m.group(1)} style="background: rgba(10, 8, 20, 0.94); color: #E2E8F0; '
                    'border: 1px solid rgba(168, 85, 247, 0.4); border-radius: 10px; padding: 10px 12px; '
                    'margin: 6px 0; font-family: Consolas, Menlo, monospace; font-size: 12px; '
                    'white-space: pre-wrap;">')

        def _fix_code(m):
            if "style=" in m.group(1):
                return m.group(0)
            return (f'<code{m.group(1)} style="background: transparent; border: none; padding: 0; '
                    'color: #E2E8F0; font-family: Consolas, Menlo, monospace; font-size: 12px;">')

        block = re.sub(r"^<pre\b([^>]*)>", _fix_pre, block, count=1, flags=re.IGNORECASE)
        block = re.sub(r"<code\b([^>]*)>", _fix_code, block, count=1, flags=re.IGNORECASE)
        return block

    for i in range(len(pres) - 1, -1, -1):
        html_doc = html_doc.replace(f"\x00PRE{i}\x00", _restore_pre(i))

    return html_doc


def format_cel_markdown(text: str, accent_bright="#C084FC", accent_dark="#9333EA", accent_light="#E9D5FF") -> str:
    """Render markdown to beautiful, dark-mode compatible HTML.
    Tier 1: mistune (tables/HR/h4+/task-lists/strikethrough) + inline CSS theme.
    Tier 2: Qt setMarkdown body extraction. Tier 3: escaped <pre>."""
    if not text:
        return ""
    # Normalize unicode bullets to real markdown list markers (line starts only)
    src = re.sub(r"(?m)^(\s*)[\u2022\u2219\u00b7]\s+", r"\1- ", text)

    md = _get_mistune_md()
    if md is not None:
        try:
            return _cel_inject_styles(md(src), accent_bright, accent_dark, accent_light)
        except Exception as e:
            dev_log(f"mistune render failed, falling back to Qt: {e}")
    try:
        from PySide6.QtGui import QTextDocument
        doc = QTextDocument()
        doc.setMarkdown(src)
        m = re.search(r"<body[^>]*>(.*)</body>", doc.toHtml(), flags=re.DOTALL | re.IGNORECASE)
        if m:
            return _cel_inject_styles(m.group(1), accent_bright, accent_dark, accent_light)
    except Exception as e:
        dev_log(f"Qt markdown fallback failed: {e}")
    return (f'<pre style="white-space: pre-wrap; word-wrap: break-word; font-family: Consolas, monospace; '
            f'font-size: 12px; color: #E9D5FF; background: rgba(10, 8, 20, 0.9); border: 1px solid '
            f'rgba(168, 85, 247, 0.35); border-radius: 10px; padding: 10px 12px;">{html.escape(src)}</pre>')

def main():
    app = QApplication(sys.argv)
    from cellium.ui.main_window import CelStudioCerebrium
    window = CelStudioCerebrium()
    window.show()

    if "--auto-screenshot" in sys.argv:
        idx = sys.argv.index("--auto-screenshot")
        path = sys.argv[idx + 1] if idx + 1 < len(sys.argv) else "/tmp/celstudio_pyside6_screenshot.png"
        if "--settings" in sys.argv:
            window.open_settings_view()
        elif "--hub" in sys.argv:
            window.open_model_hub_view()
        elif "--avatar" in sys.argv:
            window.open_avatar_view()
        elif "--analytics" in sys.argv:
            window.open_analytics_view()
        elif "--history" in sys.argv:
            window.right_drawer.setFixedWidth(250)
            window.right_drawer.setVisible(True)
        elif "--chat-sample" in sys.argv:
            sid = window.current_sid
            if sid not in window.sessions:
                window.sessions[sid] = {
                    "title": "Chat Sample",
                    "created": datetime.now().strftime("%Y-%m-%d %H:%M"),
                    "memory": []
                }
            window.sessions[sid]["memory"] = [
                {"role": "user", "content": "HIiii", "time": "17:25", "model": ""},
                {"role": "assistant", "content": "Hey user! *smiles* Look how tight and neat my bubble is! (˶˃ᆺ˂˶) 💕", "time": "17:25", "model": "Ministral-3-8B"}
            ]
            window.switch_session(sid)

        if "--zoom" in sys.argv:
            z_idx = sys.argv.index("--zoom")
            try:
                z_val = float(sys.argv[z_idx + 1]) / 100.0
                window.set_zoom(z_val)
            except Exception:
                pass
        def capture():
            pix = window.grab()
            pix.save(path, "PNG")
            dev_log(f"[SCREENSHOT_OK] Captured offscreen window screenshot at: {path}")
            QCoreApplication.quit()
        QTimer.singleShot(1500, capture)

    sys.exit(app.exec())


# ── Multi-Mood Sequence Parser & 76-Expression Resolver (1:1 / 1:1:1 Choreography) ──
ALL_76_EXPRESSIONS = (
    "API Crash", "Ahegao", "Angry", "Annoyed", "Awkward", "Baka", "Blank", "Blushing",
    "Buffering", "Chibi Joy", "Confused", "Copium", "Crying", "Dead", "Deadpan", "Derp",
    "Disbelief", "Disgusted", "Dizzy", "Doomer", "Error 404", "Excited", "Fearful",
    "Feeling Cool", "Flirty", "Flustered", "Focused", "Galaxy Brain", "Gremlin", "Happy",
    "Heart Eyes", "Heavy Sobbing", "Hypnotized", "In Love", "Kawaii", "Laughing",
    "Love and Hearts", "Menacing", "Mischievous", "MonkaS", "Nani", "Nervous",
    "Nervous Smile", "Net Crash", "None", "OwO", "PepeLaugh", "Pleading", "Pog", "Rage",
    "Really Puzzled", "Relieved", "Sad", "Sarcastic", "Scared", "Shocked",
    "Shonen Resolve", "Shy", "Side Eye", "Sleepy", "Sleepy (Local)", "Smitten", "Smug",
    "Smug (Procedural)", "Sparkle Hype", "Starstruck", "Sus", "Suspicious", "Terrified",
    "Thinking", "Tired", "Tsundere", "UwU", "Waking", "Winking", "Yandere",
)

_MOOD_SYNONYMS = {
    "neutral": "None", "idle": "None", "calm": "Relieved", "joy": "Chibi Joy",
    "smile": "Happy", "grin": "Happy", "lol": "Laughing", "rofl": "PepeLaugh",
    "haha": "Laughing", "love": "In Love", "hearts": "Heart Eyes", "blush": "Blushing",
    "embarrassed": "Flustered", "crying": "Crying", "sobbing": "Heavy Sobbing",
    "tears": "Crying", "mad": "Angry", "furious": "Rage", "pissed": "Rage",
    "irritated": "Annoyed", "unamused": "Deadpan", "bored": "Deadpan",
    "wink": "Winking", "cool": "Feeling Cool", "sunglasses": "Feeling Cool",
    "puzzled": "Really Puzzled", "hmm": "Thinking", "ponder": "Thinking",
    "curious": "Confused", "what": "Nani", "wtf": "Disbelief", "omg": "Shocked",
    "surprised": "Shocked", "amazed": "Starstruck", "hype": "Sparkle Hype",
    "determined": "Shonen Resolve", "smart": "Galaxy Brain", "genius": "Galaxy Brain",
    "afraid": "Fearful", "panic": "Scared", "sweat": "Nervous", "anxious": "MonkaS",
    "sneaky": "Mischievous", "evil": "Menacing", "playful": "Winking",
    "sleep": "Sleepy", "yawn": "Tired", "exhausted": "Tired",
}


def resolve_single_mood_name(raw_token: str) -> str:
    t = re.sub(r"[^a-zA-Z0-9 ()_-]", "", (raw_token or "")).strip()
    if not t:
        return ""
    tl = t.lower()
    for exp in ALL_76_EXPRESSIONS:
        if exp.lower() == tl:
            return exp
    if tl in _MOOD_SYNONYMS:
        return _MOOD_SYNONYMS[tl]
    for exp in ALL_76_EXPRESSIONS:
        if tl in exp.lower() or exp.lower() in tl:
            return exp
    first_w = tl.split()[0] if tl.split() else ""
    if first_w in _MOOD_SYNONYMS:
        return _MOOD_SYNONYMS[first_w]
    for exp in ALL_76_EXPRESSIONS:
        if exp.lower().startswith(first_w):
            return exp
    return t


def parse_mood_sequence(raw_mood_str: str) -> list[str]:
    if not raw_mood_str:
        return []
    parts = re.split(r"[,;/]|->|→|\|", str(raw_mood_str))
    out: list[str] = []
    for p in parts:
        cleaned_p = re.sub(r"^mood\s*:\s*", "", p.strip(), flags=re.IGNORECASE).strip()
        resolved = resolve_single_mood_name(cleaned_p)
        if resolved:
            out.append(resolved)
    return out[:6]


def split_mood_first(text: str):
    if not text:
        return "", None
    s = str(text)
    if "\n" not in s and len(s.strip()) < 48 and re.match(r"^\s*(?:[\*_~`>#-]+\s*)*mood\b", s, flags=re.IGNORECASE):
        return "", None

    m = re.match(
        r"^\s*(?:[\*_~`>#-]+\s*)*mood\s*:\s*([^\n\r]+)(?:\r?\n|$)",
        s,
        flags=re.IGNORECASE,
    )
    if m:
        raw_line = m.group(1).strip().strip("*_`~")
        seq = parse_mood_sequence(raw_line)
        rest = s[m.end():]
        rest = _MOOD_LINE_RE.sub("", rest).lstrip("\r\n ")
        mood_str = ", ".join(seq) if seq else (raw_line.split()[0].lower() if raw_line else None)
        return rest, mood_str

    cleaned = _MOOD_LINE_RE.sub("", s)
    return cleaned, None


# ── #12: Sanitize 3B Persona-Motto Echoes in clean_chat_display ──────────────
_orig_clean_chat_display_v12 = clean_chat_display

_MOTTO_BANNER_RE = re.compile(
    r"^[ \t]*(?:[🎨🌈🎭🤖✨🔥💥👑💡]+\s*)*(?:Cel\s+the\s+[^\n]+|All\s+opinions\s+are\s+mine[^\n]*|Persona\s*:\s*[^\n]+|Role\s*:\s*[^\n]+)[ \t]*$",
    re.IGNORECASE | re.MULTILINE,
)

def clean_chat_display(text: str) -> str:
    out = _orig_clean_chat_display_v12(text)
    if not out:
        return ""
    out = _MOTTO_BANNER_RE.sub("", out)
    # Fix 3B role-reversal where the model says "User here is..." instead of addressing User
    out = re.sub(r"\b(?:User|Human)\s+here\s+is\b", "Cel here, ready for", out, flags=re.IGNORECASE)
    out = re.sub(r"\n{3,}", "\n\n", out).strip()
    return out


# ── Screenshot Fixes: Google Model ID Normalizer & Stub Sanitizer ────────────
def normalize_google_model_id(raw_model: str) -> str:
    """Normalize any user-entered Google Gemini / Gemma model name into a valid API slug.

    Fixes Screenshot 1 (`gemma-4-31B-it [Google Gemini]` -> HTTP 400 unexpected model name format).
    """
    s = str(raw_model or "").strip()
    # Strip provider suffix like `[Google Gemini]` and leading icons like `⚡`
    s = re.sub(r"\[[^\]]*\]", "", s)
    s = re.sub(r"^[^a-zA-Z0-9]+", "", s).strip()
    if s.lower().startswith("models/"):
        s = s[7:].strip()
    s_low = s.lower().replace(" ", "-")
    # Map non-existent or mistyped Gemma/Gemini IDs to valid Google API slugs
    if s_low.startswith("gemma-4") or "31b" in s_low:
        return "gemma-3-27b-it"
    if s_low in ("gemini-3.5-flash-lite", "gemini-3.5-flash"):
        return "gemini-2.5-flash"
    return s_low or "gemini-2.5-flash"


_prev_clean_chat_v9 = clean_chat_display

def clean_chat_display(text: str) -> str:
    if not text:
        return ""
    s = str(text)
    # Strip leading or inline `mood: <anything>` lines (even single-word or unknown moods like `mood: sassy`)
    s = re.sub(r"^\s*(?:[\*_~`>#-]+\s*)*mood\s*:\s*[^\n\r]*(\r?\n|$)", "", s, flags=re.IGNORECASE)
    s = re.sub(r"\n[ \t]*mood\s*:\s*[^\n\r]*(?=\r?\n|$)", "", s, flags=re.IGNORECASE)
    # Strip corrupted replacement glyphs like `⸮` or `\ufffd` from local/TTS streams (Screenshot 9)
    s = s.replace("⸮", "").replace("\ufffd", "")
    out = _prev_clean_chat_v9(s)
    # Strip dangling `<think`, `<tool_call`, or lone `<` stub fragments (Screenshots 2-7)
    out = re.sub(r"(?:^|\n)\s*<(?:think|tool_call|/think)?\s*$", "", out, flags=re.IGNORECASE).strip()
    if out in ("<", "<think", "</think>", "(interrupted - no reply text)"):
        return ""
    return out


# ── #20: Accurate Subword & Code Token Estimator ─────────────────────────────
_TOKEN_PIECE_RE = re.compile(r"[A-Za-z]+|\d+|[^\sA-Za-z\d]")

def estimate_accurate_tokens(text: str) -> int:
    """Estimate LLM subword tokens accurately across prose, code, numbers & punctuation."""
    if not text:
        return 0
    s = str(text)
    pieces = _TOKEN_PIECE_RE.findall(s)
    total = 0
    for p in pieces:
        n = len(p)
        if n <= 4:
            total += 1
        else:
            # Long words/identifiers split into ~4.2-char subword tokens on Llama/GPT/Gemini BPE
            total += max(1, (n + 3) // 4)
    # Account for newline structural tokens
    total += s.count("\n") // 2
    return max(1, total)


# ── #24: Universal Online & Offline Thinking Variant Engine ──────────────────
THINKING_BUDGET_TOKENS = {
    "off": 0,
    "none": 0,
    "minimal": 512,
    "low": 1024,
    "medium": 4096,
    "high": 16384,
}

OFFLINE_THINK_CHAR_LIMITS = {
    "off": 0,
    "low": 650,      # ~150 thinking tokens (quick deliberation)
    "medium": 2400,  # ~550 thinking tokens (balanced step-by-step)
    "high": 9600,    # ~2200 thinking tokens (deep multi-angle reasoning)
}


def normalize_thinking_level(raw_level: str) -> str:
    """Normalize UI thinking selector ('Off', 'Low', 'Medium', 'High') to lowercase key."""
    s = re.sub(r"[^a-zA-Z]", "", str(raw_level or "off")).lower()
    if s in ("off", "none", "disabled", "false"):
        return "off"
    if s.startswith("low") or s.startswith("min"):
        return "low"
    if s.startswith("med"):
        return "medium"
    if s.startswith("high") or s.startswith("max") or s.startswith("xh"):
        return "high"
    return "off"


def build_online_thinking_params(provider: str, model_id: str, raw_level: str) -> dict:
    """Return provider-specific API payload parameters for Off / Low / Medium / High thinking."""
    lvl = normalize_thinking_level(raw_level)
    prov = (provider or "").lower()
    mid = (model_id or "").lower()
    budget = THINKING_BUDGET_TOKENS.get(lvl, 0)

    # 1. Google Gemini 2.5 / 3 REST API (`generationConfig.thinkingConfig`)
    if "google" in prov or "gemini" in prov or mid.startswith("gemini"):
        if "gemma" in mid:
            return {}  # Gemma instruct models do not accept thinkingConfig on the REST API
        if lvl == "off":
            return {"thinkingConfig": {"thinkingBudget": 0}}
        return {
            "thinkingConfig": {
                "includeThoughts": True,
                "thinkingBudget": budget,
            }
        }

    # 2. OpenRouter Unified Reasoning API (`reasoning`)
    if "openrouter" in prov:
        if lvl == "off":
            return {"reasoning": {"enabled": False, "exclude": True}}
        return {"reasoning": {"effort": lvl}}

    # 3. Anthropic Claude API (`thinking` + `output_config.effort`)
    if "anthropic" in prov or "claude" in mid:
        if lvl == "off":
            return {}
        return {
            "thinking": {"type": "enabled", "budget_tokens": budget},
            "output_config": {"effort": lvl},
        }

    # 4. OpenAI / GitHub Copilot / Groq / Cerebras / DeepSeek (`reasoning_effort`)
    is_reasoning_capable = any(
        k in mid for k in ("o1", "o3", "o4", "gpt-5", "deepseek-r1", "qwq", "qwen3", "reason")
    )
    if is_reasoning_capable and lvl != "off":
        return {"reasoning_effort": lvl}
    return {}


def build_offline_thinking_config(model_name: str, raw_level: str) -> dict:
    """Build system directive, Qwen3 `/think` or `/no_think` token, and budget for local GGUF models."""
    lvl = normalize_thinking_level(raw_level)
    m_low = (model_name or "").lower()
    is_qwen3 = "qwen3" in m_low or "qwq" in m_low
    is_deepseek_r1 = "deepseek" in m_low or "r1" in m_low

    if lvl == "off":
        prefix_tok = "/no_think\n" if is_qwen3 else ""
        directive = (
            f"\n{prefix_tok}[THINKING MODE: OFF] Respond directly and immediately with your final answer. "
            "Do NOT output a <think>...</think> reasoning block."
        )
        qwen_effort = "low"
    elif lvl == "low":
        prefix_tok = "/think\n" if is_qwen3 else ""
        directive = (
            f"\n{prefix_tok}[THINKING MODE: LOW] Think briefly inside <think>...</think> "
            "(2 to 3 short sentences max, under 120 words), then immediately close </think> and write your final answer."
        )
        qwen_effort = "low"
    elif lvl == "medium":
        prefix_tok = "/think\n" if is_qwen3 else ""
        directive = (
            f"\n{prefix_tok}[THINKING MODE: MEDIUM] Reason step-by-step inside <think>...</think> "
            "(concise structured analysis, under 350 words), then close </think> and provide your complete answer."
        )
        qwen_effort = "medium"
    else:
        prefix_tok = "/think\n" if is_qwen3 else ""
        directive = (
            f"\n{prefix_tok}[THINKING MODE: HIGH] Perform deep, rigorous multi-angle verification inside <think>...</think> "
            "before closing </think> and delivering your comprehensive final response."
        )
        # Qwen3.8 Jinja templates use 'xhigh' as their top level
        qwen_effort = "xhigh"

    return {
        "level": lvl,
        "enable_thinking": (lvl != "off"),
        "directive": directive,
        "qwen_reasoning_effort": qwen_effort,
        "max_think_chars": OFFLINE_THINK_CHAR_LIMITS.get(lvl, 0),
        "is_hybrid_thinker": (is_qwen3 or is_deepseek_r1),
    }


# ── Official Gemini Latest Aliases & Ping Helper ──
OFFICIAL_GEMINI_MODELS = ['gemini-flash-latest', 'gemini-flash-lite-latest', 'gemini-pro-latest', 'gemini-2.5-flash', 'gemini-2.5-flash-lite', 'gemini-2.5-pro', 'gemma-4-31b-it', 'gemma-4-26b-a4b-it']


def ping_single_provider_model(provider: str, model_id: str, api_key: str, timeout: float = 8.0) -> tuple[bool, str]:
    """Ping a single model with a 1-token request to verify if the API key + model work."""
    import json as _json
    import urllib.request as _req
    import urllib.error as _err

    clean_key = (api_key or "").strip().strip('"').strip("'")
    clean_model = model_id.split("[")[0].strip().removeprefix("models/")
    if not clean_key and provider != "Cerebras":
        return False, "No key"
    try:
        if provider == "Google Gemini" or clean_key.startswith("AIza"):
            url = f"https://generativelanguage.googleapis.com/v1beta/models/{clean_model}:generateContent?key={clean_key}"
            body = _json.dumps({
                "contents": [{"parts": [{"text": "hi"}]}],
                "generationConfig": {"maxOutputTokens": 1}
            }).encode("utf-8")
            r = _req.Request(url, data=body, headers={"Content-Type": "application/json", "x-goog-api-key": clean_key}, method="POST")
        else:
            base_map = {
                "Groq": "https://api.groq.com/openai/v1/chat/completions",
                "Cerebras": "https://api.cerebras.ai/v1/chat/completions",
                "DeepSeek": "https://api.deepseek.com/v1/chat/completions",
                "Mistral": "https://api.mistral.ai/v1/chat/completions",
                "OpenRouter": "https://openrouter.ai/api/v1/chat/completions",
            }
            url = base_map.get(provider, "https://openrouter.ai/api/v1/chat/completions")
            body = _json.dumps({"model": clean_model, "messages": [{"role": "user", "content": "hi"}], "max_tokens": 1}).encode("utf-8")
            r = _req.Request(url, data=body, headers={"Content-Type": "application/json", "Authorization": f"Bearer {clean_key}"}, method="POST")
        with _req.urlopen(r, timeout=timeout) as resp:
            return (200 <= resp.status < 300), f"HTTP {resp.status}"
    except _err.HTTPError as he:
        return False, f"HTTP {he.code}"
    except Exception as exc:
        return False, str(exc)[:32]
