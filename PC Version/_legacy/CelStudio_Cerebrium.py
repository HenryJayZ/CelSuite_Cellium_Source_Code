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
def print(*args, **kwargs):
    kwargs.setdefault('flush', True)
    return _original_print(*args, **kwargs)

LOG_FILE = Path(__file__).resolve().parent / "celstudio_app.log"
_LOG_LISTENERS = []

def register_log_listener(callback):
    _LOG_LISTENERS.append(callback)

def log_to_file(msg: str):
    try:
        with open(LOG_FILE, "a", encoding="utf-8") as f:
            f.write(f"[{datetime.now().strftime('%Y-%m-%d %H:%M:%S.%f')[:-3]}] {msg}\n")
    except Exception:
        pass

def dev_log(msg: str):
    """Centralized dev logging - prints to console AND file AND in-app listeners"""
    ts = datetime.now().strftime('%Y-%m-%d %H:%M:%S.%f')[:-3]
    formatted = f"[DEV][{ts}] {msg}"
    print(formatted)
    log_to_file(formatted)
    for listener in list(_LOG_LISTENERS):
        try:
            listener(formatted)
        except Exception:
            pass

# ------------------------------------------------------------------ PySide6
from PySide6.QtCore import (Qt, QTimer, QPoint, QPointF, QRect, QRectF, QSize,
                             Signal, QObject, QThread, QPropertyAnimation,
                             QEasingCurve, Property, QParallelAnimationGroup, QUrl)
from PySide6.QtGui import (QTextDocument, QColor, QPainter, QBrush, QPen, QFont, QFontDatabase,
                          QPainterPath, QIcon, QPixmap, QImage, QLinearGradient,
                          QRadialGradient, QAction, QKeySequence, QShortcut, QTextCursor)
from PySide6.QtWidgets import (QMenu, QApplication, QMainWindow, QWidget, QVBoxLayout,
                              QHBoxLayout, QStackedWidget, QLabel, QPushButton,
                              QLineEdit, QTextEdit, QComboBox, QCheckBox, QSlider,
                              QScrollArea, QFrame, QFileDialog, QSizePolicy,
                              QGraphicsOpacityEffect, QGridLayout, QTabBar, QCompleter,
                              QTextBrowser)
from PySide6.QtCore import QStringListModel

# ------------------------------------------------------------------ Speech & Audio Dependencies
HAS_SOUNDDEVICE = False
try:
    import sounddevice as sd
    HAS_SOUNDDEVICE = True
except Exception:
    HAS_SOUNDDEVICE = False

HAS_SR = False
try:
    import speech_recognition as sr
    HAS_SR = True
except Exception:
    HAS_SR = False

# ------------------------------------------------------------------ UI Sound System (pygame + QSoundEffect fallback)
HAS_PYGAME = False
try:
    import pygame
    pygame.mixer.pre_init(frequency=44100, size=-16, channels=2, buffer=2048)
    pygame.mixer.init()
    pygame.mixer.set_num_channels(32)
    HAS_PYGAME = True
except Exception:
    HAS_PYGAME = False

HAS_QT_MULTIMEDIA = False
try:
    from PySide6.QtMultimedia import QSoundEffect
    from PySide6.QtCore import QUrl
    HAS_QT_MULTIMEDIA = True
except Exception:
    HAS_QT_MULTIMEDIA = False

BASE_DIR = Path(__file__).resolve().parent
ASSETS_DIR = BASE_DIR / "assets"
ASSETS_DIR.mkdir(parents=True, exist_ok=True)
SOUNDS_DIR = BASE_DIR / "sounds"
SOUNDS_DIR.mkdir(parents=True, exist_ok=True)
LEGACY_DIR = Path("/home/henry/Documents/Projects/Python/Cerebras AI")

# Pentatonic scale frequencies for Animal Crossing musical voice (C Major Pentatonic: D4, E4, G4, A4, C5, D5, E5, G5, A5, C6, D6)
# Removed C4 (261.63 Hz) - too dark/low. Range now D4 (293.66) to D6 (1174.66)
ANIMALESE_FREQS = [293.66, 329.63, 392.00, 440.00, 523.25, 587.33, 659.25, 783.99, 880.00, 1046.50, 1174.66]

def generate_sound_library():
    """Generates procedural modern cozy sounds and melodic Animal Crossing voice chirps"""
    try:
        def make_wav(path: Path, frames: int, freq_func, amplitude: int, decay: float):
            if path.exists():
                return
            with wave.open(str(path), "wb") as wf:
                wf.setnchannels(1)
                wf.setsampwidth(2)
                wf.setframerate(44100)
                for i in range(frames):
                    env = math.exp(-i / decay) if decay > 0 else 1.0
                    val = int(amplitude * freq_func(i) * env)
                    val = max(-32767, min(32767, val))
                    wf.writeframes(struct.pack('<h', val))

        # Modern Cozy Pack
        make_wav(SOUNDS_DIR / "cozy_click.wav", 1800, lambda i: math.sin(2*math.pi*580*(i/44100)), 9000, 320)
        make_wav(SOUNDS_DIR / "cozy_pop.wav", 2400, lambda i: math.sin(2*math.pi*(420 + 200*(i/2400))*(i/44100)), 12000, 500)
        make_wav(SOUNDS_DIR / "cozy_send.wav", 5500, lambda i: 0.6*math.sin(2*math.pi*659.25*(i/44100)) + 0.4*math.sin(2*math.pi*1046.50*(i/44100)), 14000, 1800)
        make_wav(SOUNDS_DIR / "cozy_recv.wav", 9000, lambda i: 0.5*math.sin(2*math.pi*523.25*(i/44100)) + 0.5*math.sin(2*math.pi*783.99*(i/44100)), 13000, 3200)
        make_wav(SOUNDS_DIR / "cozy_open.wav", 4800, lambda i: math.sin(2*math.pi*(260 + 240*(i/4800))*(i/44100)), 7000, 2400)
        make_wav(SOUNDS_DIR / "cozy_close.wav", 4800, lambda i: math.sin(2*math.pi*(500 - 240*(i/4800))*(i/44100)), 7000, 2400)
        make_wav(SOUNDS_DIR / "cozy_type.wav", 900, lambda i: math.sin(2*math.pi*800*(i/44100)), 4000, 150)
        make_wav(SOUNDS_DIR / "cozy_scroll.wav", 600, lambda i: math.sin(2*math.pi*720*(i/44100)), 3500, 120)

        # Animal Crossing / Scratchin Melodi Musical Voice Notes - Pure melody, deep & satisfying
        for idx, freq in enumerate(ANIMALESE_FREQS):
            p = SOUNDS_DIR / f"ac_note_{idx}.wav"
            # Pure sine wave with gentle attack & smooth decay - no harsh harmonics, no static bass
            # Add very subtle sub-octave (0.08) for warmth/depth without muddiness
            make_wav(p, 3200, lambda i, f=freq: (
                0.92*math.sin(2*math.pi*f*(i/44100)) + 
                0.08*math.sin(2*math.pi*(f/2)*(i/44100))
            ) * (1 - math.exp(-i/80)) * math.exp(-i/1100), 7500, 1100)
    except Exception as e:
        dev_log(f"Sound library generation failed: {e}")

generate_sound_library()

CURRENT_SOUND_PACK = "Modern Cozy & Musical"
SOUND_PRESET_MAPS = {
    "Modern Cozy & Musical": {
        "click": SOUNDS_DIR / "cozy_click.wav",
        "pop": SOUNDS_DIR / "cozy_pop.wav",
        "send": SOUNDS_DIR / "cozy_send.wav",
        "recv": SOUNDS_DIR / "cozy_recv.wav",
        "open": SOUNDS_DIR / "cozy_open.wav",
        "close": SOUNDS_DIR / "cozy_close.wav",
        "type": SOUNDS_DIR / "cozy_type.wav",
        "scroll": SOUNDS_DIR / "cozy_scroll.wav",
        "keypress": SOUNDS_DIR / "cozy_type.wav",
        "right_click": SOUNDS_DIR / "cozy_click.wav",
        "middle_click": SOUNDS_DIR / "cozy_click.wav",
    },
    "Cel Legacy Sounds": {
        "click": LEGACY_DIR / "cerebrium_click.wav",
        "pop": LEGACY_DIR / "cerebrium_click.wav",
        "send": LEGACY_DIR / "cerebrium_send.wav",
        "recv": LEGACY_DIR / "cerebrium_recv.wav",
        "open": LEGACY_DIR / "cerebrium_open.wav",
        "close": LEGACY_DIR / "cerebrium_close.wav",
        "type": LEGACY_DIR / "cerebrium_type.wav",
        "scroll": LEGACY_DIR / "cerebrium_scroll.wav",
        "keypress": LEGACY_DIR / "cerebrium_keypress.wav",
        "right_click": LEGACY_DIR / "cerebrium_right_click.wav",
        "middle_click": LEGACY_DIR / "cerebrium_middle_click.wav",
    }
}

_AC_SOUND_OBJECTS = []
if HAS_PYGAME:
    for idx in range(len(ANIMALESE_FREQS)):
        note_p = SOUNDS_DIR / f"ac_note_{idx}.wav"
        if note_p.exists():
            try:
                snd = pygame.mixer.Sound(str(note_p))
                snd.set_volume(0.22)
                _AC_SOUND_OBJECTS.append(snd)
            except Exception:
                pass

_LAST_AC_CHIRP = 0
def play_animalese_chirp(seed_char="a", enabled=True):
    """Play a cute melodious Animal Crossing / Scratchin Melodi style musical chirp"""
    global _LAST_AC_CHIRP
    if not enabled or not HAS_PYGAME or not _AC_SOUND_OBJECTS:
        return
    now = time.time()
    if now - _LAST_AC_CHIRP < 0.065:
        return
    _LAST_AC_CHIRP = now
    try:
        note_idx = (ord(seed_char) * 7 + int(now * 10)) % len(_AC_SOUND_OBJECTS)
        _AC_SOUND_OBJECTS[note_idx].play()
    except Exception:
        pass

def play_ui_sound(sound_name: str, volume: float = 0.5):
    """Play UI sound non-blocking using current sound pack preset"""
    if CURRENT_SOUND_PACK == "Muted":
        return
    pack = SOUND_PRESET_MAPS.get(CURRENT_SOUND_PACK, SOUND_PRESET_MAPS["Modern Cozy & Musical"])
    path = pack.get(sound_name)
    if not path or not Path(path).exists():
        fallback = SOUND_PRESET_MAPS["Modern Cozy & Musical"].get(sound_name)
        if fallback and Path(fallback).exists():
            path = fallback
        else:
            return
    try:
        if HAS_PYGAME:
            snd = pygame.mixer.Sound(str(path))
            snd.set_volume(max(0.0, min(1.0, volume)))
            snd.play()
        elif HAS_QT_MULTIMEDIA:
            effect = QSoundEffect()
            effect.setSource(QUrl.fromLocalFile(str(path)))
            effect.setVolume(max(0.0, min(1.0, volume)))
            effect.play()
            if not hasattr(play_ui_sound, "_effects"):
                play_ui_sound._effects = []
            play_ui_sound._effects.append(effect)
            if len(play_ui_sound._effects) > 15:
                play_ui_sound._effects.pop(0)
    except Exception as e:
        dev_log(f"Sound play failed: {e}")

WALLPAPER_FILE = ASSETS_DIR / "cel_wallpaper.png"
if not WALLPAPER_FILE.exists():
    src_wp = Path("/home/henry/Documents/Projects/Python/.png/CelStudio Deep Red.png")
    if src_wp.exists():
        import shutil
        shutil.copy(src_wp, WALLPAPER_FILE)

F_SETTINGS = BASE_DIR / "cerebrium_settings.json"
F_SESSIONS = BASE_DIR / "cerebrium_sessions.json"
F_PRESETS = BASE_DIR / "cerebrium_presets.json"
F_MEMPRESETS = BASE_DIR / "cerebrium_memory_presets.json"
F_ANALYTICS = BASE_DIR / "cerebrium_analytics.json"

# Removed 2026-10-02: a GitHub personal access token was hardcoded here as a
# base64 literal split across six string fragments so that grep would miss it.
# It had no consumer in this file and must not ship in a published repository.
# Provide one via the CELSTUDIO_GITHUB_TOKEN environment variable instead.
GH_HEADERS: dict = {}
try:
    import os as _os
    _gh = _os.environ.get("CELSTUDIO_GITHUB_TOKEN", "").strip()
    if _gh:
        GH_HEADERS = {
            "Authorization": f"token {_gh}",
            "Accept": "application/vnd.github.v3.raw",
        }
except Exception:
    GH_HEADERS = {}

DEV_PASSWORD_HASH = ""

PROVIDER_DEFS = {
    "Google Gemini": {"base_url": "https://generativelanguage.googleapis.com/v1beta/openai", "icon": "✨", "color": "#4285F4", "default_models": ["gemini-2.0-flash-exp", "gemini-1.5-flash", "gemini-1.5-pro", "gemini-1.5-flash-8b"]},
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
}

VISION_KEYWORDS = ["vision", "vl", "gemini", "gpt-4o", "4o", "pixtral", "llava", "internvl", "minicpm", "qwen-vl"]

def is_vision_model(model_key, route=None):
    mk = (model_key or "").lower()
    if isinstance(route, dict):
        mk += " " + (route.get("model", "")).lower()
    for kw in VISION_KEYWORDS:
        if kw in mk:
            return True
    return False

DEFAULT_SETTINGS = {
    "local_model_path": "",
    "offline_format": "ChatML (Dolphin/Qwen)",
    "user_name": "You",
    "user_persona": "Your name is Cel and You are a Sassy Human and a Gen-Z Female. Keep it occasionally short when needed, fun, weird and unfiltered always",
    "user_memory_rules": "Always use Kaomojis which are Japanese Emoticons made of Keyboard Symbols",
    "incognito": False,
    "show_pro": False,
    "typing_sound_enabled": True,
    "typing_sound_mode": "Normal (UI clicks)",
    "animalese_voice": True,
    "sound_pack": "Modern Cozy & Musical",
    "auto_stt": False,
    "voice_stt_engine": "Groq Whisper (Fastest)",
    "voice_multi_mode": True,
    "custom_sounds": {},
    "audio_volumes": {},
    "text_speed": "Normal",
    "selected_model": "",
    "streaming_mode": "Letter-by-Letter",
    "text_speed": "Normal",
    "voice_host": "Kokoro (Offline)",
    "tts_voice": "af_heart",
    "tts_skip_asterisks": True,
    "thinking_level": "🧠 Auto",
    "font_scale": "Small (Default)",
    "cached_dev_memory": "",
    "offline_n_ctx": 2048,
    "offline_n_ctx_str": "2048 (Balanced - Default)",
    "offline_threads": max(1, (os.cpu_count() or 4) // 2),
    "offline_gpu_layers": 0,
    "offline_temperature": 0.7,
    "offline_top_p": 0.9,
    "offline_repeat_penalty": 1.1,
    "auto_load_offline_to_ram": False,
    "verbose_logging": True,
    "streaming": True,
    "typing_animation": False,
    "wallpaper_tint": 0.68,
    "glass_opacity": 0.72,
    "glass_blur": 16,
    "user_custom_keys": {},
    "enabled_models": {},
    "all_discovered_models": {},
    "custom_provider_urls": {},
    "kokoro_preload": True,
}

THEME_COLORS = {
    "Server 1": {"accent": QColor(138, 43, 226), "bright": "#C084FC", "bg": QColor(11, 9, 20), "name": "Purple"},
    "Server 2": {"accent": QColor(139, 0, 0),    "bright": "#F87171", "bg": QColor(20, 9, 9),  "name": "Deep Red"},
    "Server 3": {"accent": QColor(210, 105, 30), "bright": "#FBBF24", "bg": QColor(20, 13, 9), "name": "Amber"},
    "Server 4": {"accent": QColor(0, 100, 0),   "bright": "#4ADE80", "bg": QColor(9, 20, 10), "name": "Forest Green"},
    "Teal":     {"accent": QColor(0, 128, 128), "bright": "#2DD4BF", "bg": QColor(9, 18, 20), "name": "Teal"},
    "Violet":   {"accent": QColor(139, 0, 139), "bright": "#E879F9", "bg": QColor(20, 9, 18), "name": "Violet"},
    "Incognito":{"accent": QColor(51, 51, 51),   "bright": "#9CA3AF", "bg": QColor(0, 0, 0),   "name": "Incognito"},
}

def load_json(path, default):
    try:
        with open(path, "r", encoding="utf-8") as f:
            return json.load(f)
    except Exception:
        return default

def save_json(path, data):
    tmp = str(path) + ".tmp"
    try:
        with open(tmp, "w", encoding="utf-8") as f:
            json.dump(data, f, ensure_ascii=False, indent=2)
        os.replace(tmp, path)
    except Exception as e:
        print(f"[ERR] save_json {path}: {e}")

# ------------------------------------------------------------------ GGUF Local Model Cache & Memory Manager
_LLAMA_CACHE = {
    "model_path": None,
    "instance": None,
    "n_ctx": 4096,
    "n_threads": 4,
    "n_gpu_layers": 0
}

def get_or_load_llama(model_path, n_ctx=4096, n_threads=4, n_gpu_layers=0, status_cb=None):
    global _LLAMA_CACHE
    if not model_path or not os.path.exists(model_path):
        raise FileNotFoundError(f"GGUF model file not found at: {model_path}")

    needs_reload = (
        _LLAMA_CACHE["instance"] is None or
        _LLAMA_CACHE["model_path"] != model_path or
        _LLAMA_CACHE["n_ctx"] != n_ctx or
        _LLAMA_CACHE["n_threads"] != n_threads or
        _LLAMA_CACHE["n_gpu_layers"] != n_gpu_layers
    )

    if not needs_reload:
        if status_cb: status_cb("⚡ GGUF model warm in RAM (instant hit)")
        dev_log(f"GGUF cache hit: {os.path.basename(model_path)}")
        return _LLAMA_CACHE["instance"]

    if status_cb: status_cb("⏳ Loading GGUF weights into system RAM...")
    dev_log(f"Loading GGUF model: {os.path.basename(model_path)} (ctx={n_ctx}, threads={n_threads}, gpu_layers={n_gpu_layers})")
    if _LLAMA_CACHE["instance"] is not None:
        del _LLAMA_CACHE["instance"]
        _LLAMA_CACHE["instance"] = None
        gc.collect()

    try:
        from llama_cpp import Llama
    except ImportError:
        raise ImportError("llama-cpp-python is not installed in the central environment.")

    llm = Llama(
        model_path=model_path,
        n_ctx=n_ctx,
        n_threads=n_threads,
        n_gpu_layers=n_gpu_layers,
        verbose=True
    )

    _LLAMA_CACHE = {
        "model_path": model_path,
        "instance": llm,
        "n_ctx": n_ctx,
        "n_threads": n_threads,
        "n_gpu_layers": n_gpu_layers
    }

    if status_cb: status_cb("🟢 GGUF ready in RAM")
    dev_log(f"GGUF loaded successfully: {os.path.basename(model_path)}")
    return llm

def unload_llama():
    global _LLAMA_CACHE
    if _LLAMA_CACHE["instance"] is not None:
        del _LLAMA_CACHE["instance"]
        _LLAMA_CACHE["instance"] = None
        _LLAMA_CACHE["model_path"] = None
        gc.collect()
        dev_log("GGUF model unloaded from RAM")
        return True
    return False

def free_all_ram():
    """Aggressively frees GGUF model RAM, Python heap, Qt pixmaps, and OS memory pages"""
    freed = False
    if unload_llama():
        freed = True
        dev_log("🧹 GGUF RAM freed")
    collected = gc.collect()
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
    return freed

def is_llama_loaded():
    return _LLAMA_CACHE["instance"] is not None

# ------------------------------------------------------------------ STT Workers
class STTSignals(QObject):
    single_result = Signal(str, str)
    multi_results = Signal(dict)
    error = Signal(str)

class STTWorker(QThread):
    def __init__(self, wav_bytes, engine="Groq Whisper (Fastest)", multi_mode=False, groq_key="", openai_key="", hf_key="", parent=None):
        super().__init__(parent)
        self.wav_bytes = wav_bytes
        self.engine = engine
        self.multi_mode = multi_mode
        self.groq_key = groq_key
        self.openai_key = openai_key
        self.hf_key = hf_key
        self.signals = STTSignals()

    def run(self):
        results = {}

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

            threads.append(threading.Thread(target=run_groq))
            threads.append(threading.Thread(target=run_google))
            if self.hf_key:
                threads.append(threading.Thread(target=run_hf))

            for t in threads: t.start()
            for t in threads: t.join()

            self.signals.multi_results.emit(results)
        else:
            if "groq" in self.engine.lower():
                out = _transcribe_groq()
            elif "google" in self.engine.lower():
                out = _transcribe_google()
            elif "hugging" in self.engine.lower():
                out = _transcribe_hf()
            else:
                out = _transcribe_openai()
            self.signals.single_result.emit(self.engine, out)

class AudioRecordSignals(QObject):
    finished = Signal(bytes)
    error = Signal(str)

class AudioRecordWorker(QThread):
    def __init__(self, parent=None):
        super().__init__(parent)
        self.signals = AudioRecordSignals()
        self.is_recording = False
        self.sample_rate = 16000
        self.frames = []

    def run(self):
        if not HAS_SOUNDDEVICE:
            self.signals.error.emit("sounddevice is not installed in the python environment.")
            return
        self.is_recording = True
        self.frames = []

        def callback(indata, frames, time_info, status):
            if self.is_recording:
                self.frames.append(bytes(indata))

        try:
            with sd.RawInputStream(samplerate=self.sample_rate, channels=1, dtype='int16', callback=callback):
                while self.is_recording:
                    time.sleep(0.05)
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
            client = OpenAI(api_key=api_key, base_url=base_url, timeout=6.0)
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

class GenerationWorker(QThread):
    def __init__(self, session_id, user_prompt, settings, sessions, models, providers, dev_mem, attachments=None):
        super().__init__()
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

    def run(self):
        start_t = time.time()
        ses = self.sessions.get(self.session_id)
        if not ses:
            self.signals.error.emit(self.session_id, "Session Error", "Active session not found.")
            return

        model_key = self.settings.get("selected_model", "")
        route = self.models.get(model_key)
        is_offline = "Offline" in model_key or route == "offline-model"
        has_vision = is_vision_model(model_key, route)

        sys_prompt = f"[DEVELOPER DIRECTIVE: {self.dev_mem}]\n{self.settings.get('user_persona', '')}\n"
        if self.settings.get("user_memory_rules"):
            sys_prompt += f"[USER MEMORY/RULES: {self.settings['user_memory_rules']}]\n"
        sys_prompt += ("\n[SYSTEM RULE: Format code blocks strictly using triple backticks with language tag, "
                      "e.g. ```python\ncode\n```]")

        messages = [{"role": "system", "content": sys_prompt}]
        for m in ses.get("memory", []):
            if m.get("role") in ("user", "assistant"):
                c = m.get("content", "")
                if m["role"] == "user" and "Prompt - " in c:
                    c = c.split("Prompt - ", 1)[-1]
                messages.append({"role": m["role"], "content": c})

        prompt_with_files = self.user_prompt
        image_attachments = []
        for att in self.attachments:
            if att["type"] == "image":
                image_attachments.append(att)
            elif att["type"] == "file":
                prompt_with_files += f"\n\n[Attached File: {att['name']} ({att['size_str']})]\n```{att.get('ext', '')}\n{att.get('content', '')}\n```"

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
            messages.append({"role": "user", "content": prompt_with_files})

        parts = []
        try:
            if is_offline:
                # Find offline model path from offline_models map or local_model_path
                clean_off_name = model_key.replace("📁 Offline: ", "").replace("📁 Offline Model (Configure in Settings)", "").strip()
                offline_map = self.settings.get("offline_models", {})
                local_path = offline_map.get(clean_off_name, "")
                if not local_path or not os.path.exists(local_path):
                    local_path = self.settings.get("local_model_path", "")

                if not local_path or not os.path.exists(local_path):
                    self.signals.error.emit(self.session_id, "No Offline Model", f"Local GGUF model path not found for {clean_off_name}. Please configure in Model Hub.")
                    return

                n_ctx = int(self.settings.get("offline_n_ctx", 2048))
                n_threads = int(self.settings.get("offline_threads", max(1, (os.cpu_count() or 4) // 2)))
                n_gpu_layers = int(self.settings.get("offline_gpu_layers", 0))
                temp = float(self.settings.get("offline_temperature", 0.7))
                top_p = float(self.settings.get("offline_top_p", 0.9))
                rep_pen = float(self.settings.get("offline_repeat_penalty", 1.1))

                llm = get_or_load_llama(
                    model_path=local_path,
                    n_ctx=n_ctx,
                    n_threads=n_threads,
                    n_gpu_layers=n_gpu_layers,
                    status_cb=lambda s: self.signals.status.emit(s)
                )

                self.signals.status.emit("🧠 Local GGUF Generating...")

                chat_messages = []
                for m in messages:
                    c = m["content"]
                    if isinstance(c, list):
                        c = " ".join([item.get("text", "") for item in c if item.get("type") == "text"])
                    chat_messages.append({"role": m["role"], "content": c})

                def _calc_tokens(msgs):
                    raw_p = ""
                    for msg in msgs:
                        raw_p += f"<|im_start|>{msg['role']}\n{msg['content']}<|im_end|>\n"
                    raw_p += "<|im_start|>assistant\n"
                    try:
                        return len(llm.tokenize(raw_p.encode("utf-8", errors="ignore"))), raw_p
                    except Exception:
                        return max(10, len(raw_p) // 3), raw_p

                prompt_tokens, prompt_text = _calc_tokens(chat_messages)

                # Prune old history aggressively: reserve at least 320 tokens for generation & special template tokens
                reserve_buffer = max(256, min(512, int(n_ctx * 0.25)))
                if prompt_tokens > n_ctx - reserve_buffer and len(chat_messages) > 2:
                    sys_msg = [chat_messages[0]] if chat_messages[0]["role"] == "system" else []
                    turns = chat_messages[1:] if sys_msg else chat_messages[:]
                    while len(turns) > 1 and prompt_tokens > n_ctx - reserve_buffer:
                        turns.pop(0)
                        prompt_tokens, prompt_text = _calc_tokens(sys_msg + turns)
                    chat_messages = sys_msg + turns

                available_tokens = max(16, n_ctx - prompt_tokens - 24)
                safe_max_tokens = max(16, min(1024, available_tokens))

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
                            print(f"[DEV] Local GGUF hit safe context ceiling ({prompt_tokens + generated_tokens_count}/{n_ctx}); finished generation cleanly.")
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

                custom_keys = self.settings.get("user_custom_keys", {})
                api_key = custom_keys.get(target_server)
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

                headers = {"Authorization": f"Bearer {api_key}", "Content-Type": "application/json"}
                # Include thinking level for models that support reasoning effort
                thinking_level = self.settings.get("thinking_level", "✦ Auto")
                payload = {"model": target_model, "messages": messages, "temperature": 0.2, "stream": True}
                if thinking_level != "🧠 Auto":
                    # Map UI values to API values
                    effort_map = {"🧠 Low": "low", "🧠 Medium": "medium", "🧠 High": "high"}
                    if thinking_level in effort_map:
                        payload["reasoning_effort"] = effort_map[thinking_level]

                last_err = None
                for attempt in range(3):
                    if self.stop_requested:
                        raise Exception("Stopped by user")
                    try:
                        if attempt > 0:
                            self.signals.status.emit(f"📡 Network dropped! Retrying ({attempt}/3)...")
                            time.sleep(2.0)
                        
                        self.signals.status.emit(f"📡 Connecting to {target_server}...")
                        resp = requests.post(f"{base_url.rstrip('/')}/chat/completions", headers=headers, json=payload, stream=True, timeout=35)
                        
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
class GlassPanel(QFrame):
    def __init__(self, radius=18, parent=None):
        super().__init__(parent)
        self.radius = radius
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self.setStyleSheet("GlassPanel { background: transparent; border: none; }")

    @Property(int)
    def drawer_width(self):
        return self.width()

    @drawer_width.setter
    def drawer_width(self, w):
        self.setFixedWidth(w)

    def paintEvent(self, event):
        painter = QPainter(self)
        painter.setRenderHint(QPainter.RenderHint.Antialiasing)
        r = self.rect().adjusted(1, 1, -1, -1)
        
        # Determine background based on usage (transparent vs pill)
        if self.radius > 20: # Input pill
            bg = QColor(25, 26, 30, 200) # Liquid glass dark pill
            border = QColor(255, 255, 255, 20)
        else: # Left drawer / top bar
            bg = QColor(14, 15, 18, 140) # Sleek translucent liquid glass
            border = QColor(255, 255, 255, 12)

        painter.setBrush(QBrush(bg))
        if border.alpha() > 0:
            painter.setPen(QPen(border, 1.0))
        else:
            painter.setPen(Qt.PenStyle.NoPen)
        painter.drawRoundedRect(r, self.radius, self.radius)

# ------------------------------------------------------------------ Multi-Kaomoji Animated Face Orb
class AnimatedFaceOrb(QWidget):
    def __init__(self, size=112, theme_accent=QColor(138, 43, 226), parent=None):
        super().__init__(parent)
        self.setFixedSize(size, size)
        self.orb_size = size
        self.theme_accent = theme_accent
        self.hovered = False

        self.float_offset = 0.0
        self.float_direction = 1
        self.pulse_phase = 0.0
        self.blink_state = 0.0
        self.is_blinking = False

        # Curated Kaomojis with NO awkward spacing gaps between eyes & mouth!
        self.kaomoji_list = [
            "(◕‿◕)", "(>‿<)", "(˶˃ᆺ˂˶)", "≽^•⩊•^≼", "(｡♥‿♥｡)", "(๑>ᴗ<๑)", "(✿◠‿◠)", "(ᗜ⩊ᗜ)", "( ˘ ³˘)♥"
        ]
        self.active_kao_idx = 0

        self.timer_physics = QTimer(self)
        self.timer_physics.timeout.connect(self.update_physics)
        self.timer_physics.start(33)

        self.timer_blink = QTimer(self)
        self.timer_blink.timeout.connect(self.trigger_blink)
        self.timer_blink.start(3400)

        self.setMouseTracking(True)
        self.setCursor(Qt.CursorShape.PointingHandCursor)
        self.setToolTip("Click me to switch expression! 💕✨")
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)

    def mousePressEvent(self, event):
        """Click to cycle expressions (Multi-Kaomoji System) with satisfying pop!"""
        self.active_kao_idx = (self.active_kao_idx + 1) % len(self.kaomoji_list)
        play_ui_sound("pop", 0.8)
        self.float_offset = -10.0
        self.pulse_phase += 2.2
        self.update()

    def set_accent(self, color):
        self.theme_accent = color
        self.update()

    def enterEvent(self, event):
        self.hovered = True
        self.update()

    def leaveEvent(self, event):
        self.hovered = False
        self.update()

    def trigger_blink(self):
        if not self.is_blinking:
            self.is_blinking = True
            self.blink_state = 0.0

    def update_physics(self):
        self.float_offset += 0.16 * self.float_direction
        if abs(self.float_offset) > 3.5:
            self.float_direction *= -1

        self.pulse_phase = (self.pulse_phase + 0.045) % (2 * math.pi)

        if self.is_blinking:
            self.blink_state += 0.22
            if self.blink_state >= 1.0:
                self.is_blinking = False
                self.blink_state = 0.0

        self.update()

    def paintEvent(self, event):
        painter = QPainter(self)
        painter.setRenderHint(QPainter.RenderHint.Antialiasing)

        w, h = self.width(), self.height()
        cx, cy = w / 2.0, (h / 2.0) + self.float_offset
        base_radius = (self.orb_size / 2.0) - 10

        if getattr(self, "hovered", False):
            glow_intensity = 0.88 + 0.12 * math.sin(self.pulse_phase)
        else:
            glow_intensity = 0.5 + 0.5 * math.sin(self.pulse_phase)
        glow_radius = base_radius + 8 + (glow_intensity * 6)
        glow_grad = QRadialGradient(cx, cy, glow_radius)
        accent = self.theme_accent
        glow_grad.setColorAt(0.0, QColor(accent.red(), accent.green(), accent.blue(), int(140 * glow_intensity)))
        glow_grad.setColorAt(0.7, QColor(accent.red(), accent.green(), accent.blue(), int(45 * glow_intensity)))
        glow_grad.setColorAt(1.0, QColor(accent.red(), accent.green(), accent.blue(), 0))
        painter.setBrush(QBrush(glow_grad))
        painter.setPen(Qt.PenStyle.NoPen)
        painter.drawEllipse(QPointF(cx, cy), glow_radius, glow_radius)

        orb_grad = QRadialGradient(cx - base_radius * 0.35, cy - base_radius * 0.35, base_radius * 1.3)
        bright_col = accent.lighter(170)
        dark_col = accent.darker(240)
        orb_grad.setColorAt(0.0, bright_col)
        orb_grad.setColorAt(0.45, accent)
        orb_grad.setColorAt(1.0, dark_col)
        painter.setBrush(QBrush(orb_grad))
        painter.setPen(QPen(QColor(255, 255, 255, 110), 1.4))
        painter.drawEllipse(QPointF(cx, cy), base_radius, base_radius)

        highlight_grad = QLinearGradient(cx - base_radius * 0.6, cy - base_radius * 0.8,
                                         cx + base_radius * 0.4, cy)
        highlight_grad.setColorAt(0.0, QColor(255, 255, 255, 170))
        highlight_grad.setColorAt(1.0, QColor(255, 255, 255, 0))
        painter.setBrush(QBrush(highlight_grad))
        painter.setPen(Qt.PenStyle.NoPen)
        painter.drawEllipse(QPointF(cx - base_radius * 0.25, cy - base_radius * 0.35),
                            base_radius * 0.55, base_radius * 0.35)

        painter.setPen(QColor(255, 255, 255, 245))
        font = QFont("Segoe UI Emoji", 14, QFont.Weight.Bold)
        painter.setFont(font)

        if self.is_blinking:
            active_text = "(-‿-)"
        else:
            active_text = self.kaomoji_list[self.active_kao_idx]

        text_rect = QRectF(cx - base_radius, cy - 14, base_radius * 2, 32)
        painter.drawText(text_rect, Qt.AlignmentFlag.AlignCenter, active_text)

# ------------------------------------------------------------------ Message Bubble Widget (Zero Truncation Bug)
class MessageBubble(QWidget):
    def __init__(self, role, content, meta=None, glass_opacity=0.72, accent_color="#C084FC",
                 attached_images=None, attached_files=None, is_ghost=False, parent=None):
        super().__init__(parent)
        self.role = role
        self.content = content
        self.meta = meta or {}
        self.glass_opacity = glass_opacity
        self.accent_color = accent_color
        self.attached_images = attached_images or []
        self.attached_files = attached_files or []
        self.is_ghost = is_ghost
        self.body_label = None
        self.info_card = None
        self.info_expanded = False
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self.setSizePolicy(QSizePolicy.Policy.Preferred, QSizePolicy.Policy.Minimum)
        self.setMinimumWidth(200)
        self.setMaximumWidth(820)
        self.init_ui()

    def update_stream_text(self, text):
        self.content = text
        if self.body_label:
            self.body_label.setText(text)
        self.updateGeometry()
        self.adjustSize()
        if self.width() > 0:
            self.setFixedHeight(self.heightForWidth(self.width()))
        self.update()

    def init_ui(self):
        is_user = (self.role == "user")
        self.layout_v = QVBoxLayout(self)
        self.layout_v.setContentsMargins(14, 10, 14, 10)
        self.layout_v.setSpacing(6)

        hdr_layout = QHBoxLayout()
        hdr_layout.setContentsMargins(0, 0, 0, 0)
        hdr_layout.setSpacing(8)

        name = "You" if is_user else "Cel"
        name_lbl = QLabel(name)
        name_lbl.setStyleSheet("font-weight: bold; font-size: 11px; color: #A8C7FA; border: none; background: transparent;")

        time_str = self.meta.get("time", datetime.now().strftime("%H:%M"))
        time_lbl = QLabel(time_str)
        time_lbl.setStyleSheet("font-size: 10px; color: #7C6F98; border: none; background: transparent;")

        hdr_layout.addWidget(name_lbl)
        hdr_layout.addWidget(time_lbl)

        if self.is_ghost:
            ghost_badge = QLabel("🛑 [Stopped - Temporary preview]")
            ghost_badge.setStyleSheet("font-size: 10px; font-weight: bold; color: #F87171; border: none;")
            hdr_layout.addWidget(ghost_badge)

        if not is_user:
            self.btn_info = QPushButton("✦ Info")
            self.btn_info.setToolTip("✨ View token statistics, generation speed & model capabilities")
            self.btn_info.setStyleSheet("""
                QPushButton {
                    background: rgba(138, 43, 226, 0.25);
                    border: 1px solid rgba(192, 132, 252, 0.35);
                    border-radius: 5px;
                    padding: 1px 8px;
                    font-size: 10px;
                    font-weight: bold;
                    color: #E3E3E3;
                }
                QPushButton:hover {
                    background: rgba(138, 43, 226, 0.55);
                    color: #FFFFFF;
                }
            """)
            self.btn_info.clicked.connect(self.toggle_info_card)
            hdr_layout.addWidget(self.btn_info)

            # Copy Bubble Text button
            btn_copy = QPushButton(); btn_copy.setIcon(QIcon(str(ASSETS_DIR / "gemini_copy.svg"))); btn_copy.setIconSize(QSize(16, 16))
            btn_copy.setFixedSize(24, 22)
            btn_copy.setToolTip("📋 Copy message to clipboard")
            btn_copy.setStyleSheet("background: transparent; color: #A78BFA; border: none; font-size: 12px;")
            btn_copy.clicked.connect(lambda: (
                QApplication.clipboard().setText(self.content),
                self.chat_app.show_toast("Copied to clipboard! 📋", icon="📋") if self.chat_app else None
            ))
            hdr_layout.addWidget(btn_copy)

        hdr_layout.addStretch()
        self.layout_v.addLayout(hdr_layout)

        if self.attached_images:
            for img_path in self.attached_images:
                if os.path.exists(img_path):
                    pix = QPixmap(img_path)
                    if not pix.isNull():
                        img_lbl = QLabel()
                        scaled = pix.scaledToWidth(min(380, pix.width()), Qt.TransformationMode.SmoothTransformation)
                        img_lbl.setPixmap(scaled)
                        img_lbl.setStyleSheet("border-radius: 10px; border: 1px solid rgba(255,255,255,0.1);")
                        self.layout_v.addWidget(img_lbl)

        if self.attached_files:
            for f_info in self.attached_files:
                f_card = QFrame()
                f_card.setStyleSheet("background: rgba(0,0,0,0.35); border: 1px solid rgba(255,255,255,0.08); border-radius: 8px;")
                f_h = QHBoxLayout(f_card)
                f_h.setContentsMargins(8, 6, 8, 6)
                f_lbl = QLabel(f"📄 {f_info.get('name', 'File')} ({f_info.get('size_str', '')})")
                f_lbl.setStyleSheet("font-size: 11px; color: #81C784; font-weight: bold; border: none;")
                f_h.addWidget(f_lbl)
                self.layout_v.addWidget(f_card)

        display_text = self.content
        if is_user and display_text.startswith("Name - "):
            display_text = display_text.split("Prompt - ", 1)[-1]

        if not is_user and not display_text:
            self.body_label = QLabel("Cel is thinking... 💭✨")
            self.body_label.setWordWrap(True)
            self.body_label.setStyleSheet("color: #C084FC; font-size: 14px; font-style: italic; border: none; background: transparent;")
            self.layout_v.addWidget(self.body_label)
        else:
            parts = display_text.split("```")
            for idx, part in enumerate(parts):
                if idx % 2 == 0:
                    clean_text = part.strip() if part.strip() else ("" if idx > 0 else part)
                    if clean_text:
                        txt_lbl = QLabel(clean_text)
                        txt_lbl.setWordWrap(True)
                        txt_lbl.setTextInteractionFlags(Qt.TextInteractionFlag.TextSelectableByMouse)
                        txt_lbl.setStyleSheet("color: #F8F4FF; font-size: 14px; line-height: 1.45; border: none; background: transparent;")
                        self.layout_v.addWidget(txt_lbl)
                        if self.body_label is None:
                            self.body_label = txt_lbl
                else:
                    lines = part.split("\n", 1)
                    lang = lines[0].strip() or "Code"
                    code_body = lines[1] if len(lines) > 1 else ""

                    card = QFrame()
                    card.setStyleSheet("""
                        QFrame {
                            background: rgba(10, 8, 18, 0.92);
                            border: 1.5px solid #9333EA;
                            border-radius: 10px;
                        }
                    """)
                    card_v = QVBoxLayout(card)
                    card_v.setContentsMargins(10, 8, 10, 8)
                    card_v.setSpacing(4)

                    c_hdr = QHBoxLayout()
                    c_lbl = QLabel(f"⚡ {lang.upper()}")
                    c_lbl.setStyleSheet("color: #C084FC; font-weight: bold; font-size: 11px; border: none;")
                    c_btn_copy = QPushButton("📋 Copy")
                    c_btn_copy.setStyleSheet("padding: 2px 8px; font-size: 10px; background: rgba(255,255,255,0.08); border-radius: 4px; color: white; border: none;")
                    c_btn_copy.clicked.connect(lambda _, b=code_body: (
                        QApplication.clipboard().setText(b),
                        self.chat_app.show_toast("Copied to clipboard! 📋", icon="📋") if self.chat_app else None
                    ))
                    c_hdr.addWidget(c_lbl)
                    c_hdr.addStretch()
                    c_hdr.addWidget(c_btn_copy)
                    card_v.addLayout(c_hdr)

                    code_edit = QTextEdit()
                    code_edit.setPlainText(code_body.strip())
                    code_edit.setReadOnly(True)
                    code_edit.setFont(QFont("Consolas", 10))
                    code_edit.setStyleSheet("background: transparent; border: none; color: #4ADE80;")
                    lines_count = code_body.count("\n") + 1
                    code_edit.setFixedHeight(min(320, max(55, lines_count * 19 + 22)))
                    card_v.addWidget(code_edit)
                    self.layout_v.addWidget(card)

        self.adjustSize()
        self.updateGeometry()

    def toggle_info_card(self):
        if not self.info_card:
            self.info_card = QFrame()
            self.info_card.setStyleSheet("""
                QFrame {
                    background: rgba(14, 10, 24, 0.95);
                    border: 1.5px solid #9333EA;
                    border-radius: 8px;
                }
                QLabel { color: #E9D5FF; font-size: 11px; border: none; background: transparent; }
            """)
            inf_v = QVBoxLayout(self.info_card)
            inf_v.setContentsMargins(12, 10, 12, 10)
            inf_v.setSpacing(5)

            model_name = self.meta.get("model") or "Cerebras Fast Cloud"
            turn_tokens = self.meta.get("turn_tokens", 0)
            think_time = self.meta.get("think_time", 0.0)
            speed = f"{turn_tokens / max(0.01, think_time):.1f}" if think_time else " - "

            for lbl_text in [
                f"🏷️ Model: <b>{model_name}</b>",
                f"🍪 Tokens: <b>{turn_tokens:,}</b> tokens",
                f"⏱️ Think Time: <b>{think_time}s</b>",
                f"⚡ Speed: <b>{speed} tok/s</b>",
                f"🕒 Timestamp: <b>{self.meta.get('time', datetime.now().strftime('%H:%M:%S'))}</b>"
            ]:
                lbl = QLabel(lbl_text)
                lbl.setTextFormat(Qt.TextFormat.RichText)
                inf_v.addWidget(lbl)

            # Words & Letters count
            words = len(self.content.split())
            letters = len(self.content)
            lbl_wl = QLabel(f"📝 Words: <b>{words:,}</b>  •  Letters: <b>{letters:,}</b>")
            lbl_wl.setTextFormat(Qt.TextFormat.RichText)
            inf_v.addWidget(lbl_wl)

            self.layout_v.addWidget(self.info_card)
            self.info_card.setVisible(True)
            self.info_expanded = True
            self.btn_info.setText("🔼 Info")
        else:
            self.info_expanded = not self.info_expanded
            self.info_card.setVisible(self.info_expanded)
            self.btn_info.setText("▲ Info" if self.info_expanded else "✦ Info")
        exact_h = self.heightForWidth(self.width())
        self.setFixedHeight(exact_h)
        self.updateGeometry()

        self.updateGeometry()
        self.adjustSize()

    def paintEvent(self, event):
        painter = QPainter(self)
        painter.setRenderHint(QPainter.RenderHint.Antialiasing)
        w, h = self.width(), self.height()
        r = 16.0
        rect = QRectF(1.5, 1.5, w - 3.0, h - 3.0)
        path = QPainterPath()

        if self.role == "user":
            path.moveTo(rect.left() + r, rect.top())
            path.lineTo(rect.right() - r, rect.top())
            path.quadTo(rect.right(), rect.top(), rect.right(), rect.top() + r)
            path.lineTo(rect.right(), rect.bottom() - 4.0)
            path.quadTo(rect.right(), rect.bottom(), rect.right() - 4.0, rect.bottom())
            path.lineTo(rect.left() + r, rect.bottom())
            path.quadTo(rect.left(), rect.bottom(), rect.left(), rect.bottom() - r)
            path.lineTo(rect.left(), rect.top() + r)
            path.quadTo(rect.left(), rect.top(), rect.left() + r, rect.top())

            bg = QColor(28, 20, 50, int(self.glass_opacity * 255))
            border = QColor(192, 132, 252, 90)
        else:
            path.moveTo(rect.left() + 4.0, rect.top())
            path.lineTo(rect.right() - r, rect.top())
            path.quadTo(rect.right(), rect.top(), rect.right(), rect.top() + r)
            path.lineTo(rect.right(), rect.bottom() - r)
            path.quadTo(rect.right(), rect.bottom(), rect.right() - r, rect.bottom())
            path.lineTo(rect.left() + r, rect.bottom())
            path.quadTo(rect.left(), rect.bottom(), rect.left(), rect.bottom() - r)
            path.lineTo(rect.left(), rect.top() + 4.0)
            path.quadTo(rect.left(), rect.top(), rect.left() + 4.0, rect.top())

            if self.is_ghost:
                bg = QColor(36, 16, 22, 225)
                border = QColor(239, 68, 68, 180)
            else:
                bg = QColor(14, 10, 24, int(min(0.94, self.glass_opacity + 0.14) * 255))
                border = QColor(147, 51, 234, 110)

        painter.setBrush(QBrush(bg))
        painter.setPen(QPen(border, 1.4))
        painter.drawPath(path)

# ------------------------------------------------------------------ STT Choice Comparison Card
class STTChoiceCard(GlassPanel):
    text_chosen = Signal(str)

    def __init__(self, parent=None):
        super().__init__(radius=16, parent=parent)
        self.setFixedHeight(145)
        self.setVisible(False)
        self.layout_v = QVBoxLayout(self)
        self.layout_v.setContentsMargins(14, 8, 14, 8)
        self.layout_v.setSpacing(6)

        hdr = QHBoxLayout()
        title = QLabel("🎙️ Multi-Engine STT Results (Select best to insert):")
        title.setStyleSheet("font-weight: bold; font-size: 12px; color: #C084FC; border: none;")
        hdr.addWidget(title)
        hdr.addStretch()

        btn_x = QPushButton(); btn_x.setIcon(QIcon(str(ASSETS_DIR / "gemini_close.svg"))); btn_x.setIconSize(QSize(16, 16))
        btn_x.setFixedSize(20, 20)
        btn_x.setStyleSheet("background: transparent; color: #C084FC; border: none; font-weight: bold;")
        btn_x.clicked.connect(lambda: self.setVisible(False))
        hdr.addWidget(btn_x)
        self.layout_v.addLayout(hdr)

        self.cards_scroll = QScrollArea()
        self.cards_scroll.setWidgetResizable(True)
        self.cards_scroll.setFrameShape(QFrame.Shape.NoFrame)
        self.cards_scroll.setStyleSheet("background: transparent; border: none;")

        self.cards_content = QWidget()
        self.cards_layout = QVBoxLayout(self.cards_content)
        self.cards_layout.setContentsMargins(0, 0, 0, 0)
        self.cards_layout.setSpacing(4)
        self.cards_scroll.setWidget(self.cards_content)
        self.layout_v.addWidget(self.cards_scroll)

    def show_results(self, results_dict):
        while self.cards_layout.count():
            item = self.cards_layout.takeAt(0)
            if item.widget():
                item.widget().deleteLater()

        for eng_name, trans_text in results_dict.items():
            row = QFrame()
            row.setStyleSheet("background: rgba(255,255,255,0.04); border-radius: 8px; padding: 4px;")
            r_h = QHBoxLayout(row)
            r_h.setContentsMargins(8, 4, 8, 4)
            r_h.setSpacing(10)

            eng_lbl = QLabel(f"<b>{eng_name}:</b>")
            eng_lbl.setStyleSheet("font-size: 11px; color: #E9D5FF; border: none;")
            txt_lbl = QLabel(trans_text)
            txt_lbl.setStyleSheet("font-size: 12px; color: #F8F4FF; border: none;")
            txt_lbl.setWordWrap(True)

            btn_use = QPushButton("Use / Edit")
            btn_use.setStyleSheet("""
                QPushButton {
                    background: qlineargradient(x1:0, y1:0, x2:1, y2:1, stop:0 #8A2BE2, stop:1 #A855F7);
                    color: white; border-radius: 6px; padding: 4px 10px; font-weight: bold; font-size: 11px; border: none;
                }
                QPushButton:hover { background: #C084FC; }
            """)
            btn_use.clicked.connect(lambda _, t=trans_text: self.choose_text(t))

            r_h.addWidget(eng_lbl)
            r_h.addWidget(txt_lbl, stretch=1)
            r_h.addWidget(btn_use)
            self.cards_layout.addWidget(row)

        self.setVisible(True)

    def choose_text(self, text):
        self.setVisible(False)
        self.text_chosen.emit(text)

# ------------------------------------------------------------------ Emoji & Kaomoji Picker Dock
class EmojiPickerWidget(GlassPanel):
    emoji_selected = Signal(str)

    def __init__(self, parent=None):
        super().__init__(radius=16, parent=parent)
        self.setFixedSize(360, 280)
        self.layout_v = QVBoxLayout(self)
        self.layout_v.setContentsMargins(10, 8, 10, 8)
        self.layout_v.setSpacing(6)

        tab_h = QHBoxLayout()
        self.btn_tab_emoji = QPushButton("😊 Smileys")
        self.btn_tab_kaomoji = QPushButton("≽^•⩊•^≼ Kaomojis")
        for b in (self.btn_tab_emoji, self.btn_tab_kaomoji):
            b.setStyleSheet("""
                QPushButton {
                    background: rgba(255,255,255,0.06); color: #F8F4FF; border-radius: 8px;
                    padding: 4px 10px; font-weight: bold; font-size: 11px; border: none;
                }
                QPushButton:hover { background: rgba(147, 51, 234, 0.5); }
            """)
        self.btn_tab_emoji.clicked.connect(lambda: self.switch_tab(0))
        self.btn_tab_kaomoji.clicked.connect(lambda: self.switch_tab(1))
        tab_h.addWidget(self.btn_tab_emoji)
        tab_h.addWidget(self.btn_tab_kaomoji)
        tab_h.addStretch()

        btn_close = QPushButton(); btn_close.setIcon(QIcon(str(ASSETS_DIR / "gemini_close.svg"))); btn_close.setIconSize(QSize(16, 16))
        btn_close.setFixedSize(20, 20)
        btn_close.setStyleSheet("background: transparent; color: #C084FC; font-weight: bold; border: none;")
        btn_close.clicked.connect(lambda: self.setVisible(False))
        tab_h.addWidget(btn_close)
        self.layout_v.addLayout(tab_h)

        self.search_edit = QLineEdit()
        self.search_edit.setPlaceholderText("🔍 Search emojis...")
        self.search_edit.setStyleSheet("""
            QLineEdit {
                background: rgba(14, 10, 24, 0.85); border: 1.5px solid #9333EA;
                border-radius: 8px; color: #F8F4FF; padding: 5px 8px; font-size: 11px;
            }
            QLineEdit:focus { border: 1.5px solid #E879F9; }
        """)
        self.search_edit.textChanged.connect(self.filter_items)
        self.layout_v.addWidget(self.search_edit)

        self.stack = QStackedWidget()
        self.emojis_grid_widget = QWidget()
        self.grid_emojis = QGridLayout(self.emojis_grid_widget)
        self.grid_emojis.setContentsMargins(2, 2, 2, 2)
        self.grid_emojis.setSpacing(4)
        scroll_em = QScrollArea()
        scroll_em.setWidgetResizable(True)
        scroll_em.setWidget(self.emojis_grid_widget)
        scroll_em.setStyleSheet("background: transparent; border: none;")
        self.stack.addWidget(scroll_em)

        self.kaomojis_v_widget = QWidget()
        self.v_kaomojis = QVBoxLayout(self.kaomojis_v_widget)
        self.v_kaomojis.setContentsMargins(2, 2, 2, 2)
        self.v_kaomojis.setSpacing(4)
        scroll_kao = QScrollArea()
        scroll_kao.setWidgetResizable(True)
        scroll_kao.setWidget(self.kaomojis_v_widget)
        scroll_kao.setStyleSheet("background: transparent; border: none;")
        self.stack.addWidget(scroll_kao)

        self.layout_v.addWidget(self.stack)

        self.emojis = [
            ("😀", "grinning face smile happy"), ("😃", "grinning face big eyes smile happy"), ("😄", "grinning face smiling eyes happy"), ("😁", "beaming face smiling eyes happy"), ("😆", "grinning squinting face happy laugh"), ("😅", "grinning face sweat smile nervous"), ("😂", "face tears joy laugh lol"), ("🤣", "rolling floor laughing rofl lol"), ("😊", "smiling face smiling eyes happy"), ("😇", "smiling face halo angel innocent"), ("🙂", "slightly smiling face happy"), ("😉", "winking face wink flirt"), ("😍", "smiling heart eyes love"), ("🥰", "smiling hearts love"), ("😘", "face blowing kiss love"), ("😗", "kissing face love"),
            ("😋", "face savoring food yummy delicious"), ("😛", "face tongue playful"), ("😜", "winking tongue playful"), ("🤪", "zany face crazy goofy"), ("😝", "squinting tongue playful"), ("🤗", "hugging face hug"), ("🤭", "hand over mouth giggle shy"), ("🤫", "shushing face quiet secret"), ("🤔", "thinking face hmm ponder"), ("🤐", "zipper mouth silent secret"), ("🤨", "raised eyebrow skeptical"), ("😐", "neutral face meh"), ("😑", "expressionless face blank"), ("😶", "no mouth silent"), ("😏", "smirk face smug"), ("😒", "unamused face meh"),
            ("🙄", "face rolling eyes whatever"), ("😬", "grimacing face awkward"), ("😮‍💨", "face exhaling phew relief"), ("🤥", "lying face pinocchio liar"), ("😌", "relieved face phew"), ("😔", "pensive face sad"), ("😪", "sleepy face tired"), ("🤤", "drooling face hungry"), ("😴", "sleeping face zzz tired"), ("😷", "face medical mask sick"), ("🤒", "face thermometer sick ill"), ("🤕", "face bandage hurt injured"), ("🤢", "nauseated face sick"), ("🤮", "vomiting face sick"), ("🤧", "sneezing face achoo sick"), ("🥵", "hot face heat sweat"),
            ("🥶", "cold face freeze shiver"), ("🥴", "woozy face dizzy drunk"), ("😵", "knocked out face dizzy"), ("🤯", "exploding head mind blown"), ("🤠", "cowboy hat face yeehaw"), ("🥳", "partying face celebration"), ("🥸", "disguised face incognito"), ("😎", "smiling sunglasses cool"), ("🤓", "nerd face geek"), ("🧐", "monocle face fancy"), ("😕", "confused face hmm"), ("😟", "worried face concern"), ("🙁", "slightly frowning face sad"), ("😮", "surprised face shock"), ("😯", "hushed face surprise"), ("😲", "astonished face shock"),
            ("😳", "flushed face embarrassed"), ("🥺", "pleading face puppy eyes"), ("😦", "frowning open mouth sad"), ("😧", "anguished face shock"), ("😨", "fearful face scared"), ("😰", "anxious face sweat scared"), ("😥", "sad relieved face phew"), ("😢", "crying face sad tears"), ("😭", "loudly crying face bawl"), ("😱", "screaming fear shock"), ("😖", "confounded face stressed"), ("😣", "persevering face struggle"), ("😞", "disappointed face sad"), ("😓", "downcast face sweat sad"), ("😩", "weary face tired"), ("😫", "tired face exhausted"),
            ("🥱", "yawning face tired bored"), ("😤", "steam nose angry mad"), ("😡", "pouting face angry mad"), ("😠", "angry face mad"), ("🤬", "cursing face angry swear"), ("💀", "skull dead death"), ("☠️", "skull crossbones danger death"), ("💩", "pile poo poop"), ("🤡", "clown face circus"), ("👹", "ogre monster"), ("👺", "goblin tengu"), ("👻", "ghost halloween spooky"), ("👽", "alien space ufo"), ("👾", "alien monster game"), ("🤖", "robot face ai"), ("😺", "grinning cat happy"),
            ("😸", "grinning cat smiling eyes happy"), ("😹", "cat tears joy laugh"), ("😻", "smiling cat heart eyes love"), ("😼", "cat wry smile smug"), ("😽", "kissing cat love"), ("🙀", "weary cat scared"), ("😿", "crying cat sad"), ("😾", "pouting cat angry"), ("👋", "waving hand hello bye"), ("🤚", "raised back hand"), ("🖐️", "raised hand stop"), ("✋", "raised hand high five"), ("🖖", "vulcan salute spock"), ("👌", "ok hand perfect"), ("🤌", "pinched fingers italian"), ("🤏", "pinching hand small"),
            ("✌️", "victory peace sign"), ("🤞", "crossed fingers luck hope"), ("🤟", "love you gesture sign"), ("🤘", "horns rock metal"), ("🤙", "call me phone"), ("👈", "backhand index left"), ("👉", "backhand index right"), ("👆", "backhand index up"), ("🖕", "middle finger rude"), ("👇", "backhand index down"), ("☝️", "index up"), ("👍", "thumbs up like good"), ("👎", "thumbs down dislike bad"), ("✊", "raised fist power"), ("👊", "oncoming fist punch"), ("🤛", "left fist bump"),
            ("✨", "sparkles magic clean"), ("🔥", "fire hot lit flame"), ("🚀", "rocket launch space fast"), ("💖", "sparkling heart love"), ("🎉", "party popper celebration"), ("💯", "hundred perfect score"), ("⭐", "star favorite"), ("🌟", "glowing star"), ("💡", "light bulb idea"), ("🧠", "brain smart think"), ("☕", "hot beverage coffee tea"), ("🍿", "popcorn movie"), ("🍕", "pizza food"), ("🍔", "hamburger food"), ("🍦", "ice cream dessert"), ("🍪", "cookie dessert"),
            ("🍰", "cake birthday"), ("🎂", "birthday cake party"), ("🍫", "chocolate bar sweet"), ("🍬", "candy sweet"), ("🍭", "lollipop sweet"), ("🍩", "donut food"), ("🍪", "cookie sweet"), ("🌮", "taco food"), ("🌯", "burrito food"), ("🥙", "stuffed flatbread"), ("🥚", "egg food"), ("🍳", "cooking fried egg"), ("🥞", "pancakes breakfast"), ("🥓", "bacon food"), ("🥩", "meat food"), ("🍗", "poultry leg food"),
            ("🍖", "meat bone food"), ("🌭", "hot dog food"), ("🍔", "burger food"), ("🍟", "fries food"), ("🍕", "pizza food"), ("🥪", "sandwich food"), ("🥨", "pretzel food"), ("🥯", "bagel food"), ("🥞", "pancakes"), ("🧇", "waffle food"), ("🧈", "butter"), ("🥛", "milk"), ("🍼", "baby bottle"), ("☕", "coffee hot"), ("🍵", "tea hot"), ("🧃", "juice box"),
            ("🥤", "cup straw soda"), ("🧋", "bubble tea"), ("🍶", "sake"), ("🍺", "beer"), ("🍻", "clinking beer"), ("🥂", "clinking glasses"), ("🍷", "wine"), ("🥃", "whiskey"), ("🍸", "cocktail"), ("🍹", "tropical drink"), ("🧉", "mate"), ("🧊", "ice"), ("🥢", "chopsticks"), ("🍽️", "fork knife plate"), ("🍴", "fork knife"), ("🥄", "spoon"),
            ("🏠", "house home"), ("🏡", "house garden home"), ("🏢", "office building"), ("🏣", "japanese post office"), ("🏤", "post office"), ("🏥", "hospital"), ("🏦", "bank"), ("🏨", "hotel"), ("🏩", "love hotel"), ("🏪", "convenience store"), ("🏫", "school"), ("🏬", "department store"), ("🏭", "factory"), ("🏯", "japanese castle"), ("🏰", "castle"), ("💒", "wedding"),
            ("🗼", "tokyo tower"), ("🗽", "statue liberty"), ("⛪", "church"), ("🕌", "mosque"), ("🛕", "hindu temple"), ("🕍", "synagogue"), ("⛩️", "shinto shrine"), ("🕋", "kaaba"), ("⛲", "fountain"), ("⛱️", "umbrella beach"), ("🏖️", "beach umbrella"), ("🏝️", "desert island"), ("🏜️", "desert"), ("🌋", "volcano"), ("🗻", "mount fuji"), ("🏔️", "snow mountain"),
            ("⛰️", "mountain"), ("🏕️", "camping"), ("🏖️", "beach"), ("🏜️", "desert"), ("🏝️", "island"), ("🏞️", "national park"), ("🏟️", "stadium"), ("🏛️", "classical building"), ("🏗️", "construction"), ("🧱", "brick"), ("🪨", "rock"), ("🪵", "wood"), ("🛖", "hut"), ("🏘️", "houses"), ("🏚️", "derelict house"), ("🏗️", "construction"),
            ("🌅", "sunrise"), ("🌄", "sunrise mountains"), ("🌇", "sunset"), ("🌆", "cityscape dusk"), ("🌃", "night stars"), ("🌌", "milky way"), ("🌉", "bridge night"), ("♨️", "hot springs"), ("🎠", "carousel"), ("🛝", "playground slide"), ("🎡", "ferris wheel"), ("🎢", "roller coaster"), ("💈", "barber pole"), ("🎪", "circus tent"), ("🚂", "locomotive"), ("🚃", "railway car"), ("🚄", "high speed train"),
            ("🚅", "bullet train"), ("🚆", "train"), ("🚇", "metro"), ("🚈", "light rail"), ("🚉", "station"), ("🚊", "tram"), ("🚝", "monorail"), ("🚞", "mountain railway"), ("🚋", "tram car"), ("🚌", "bus"), ("🚍", "oncoming bus"), ("🚎", "trolleybus"), ("🚐", "minibus"), ("🚑", "ambulance"), ("🚒", "fire engine"), ("🚓", "police car"),
            ("🚔", "oncoming police"), ("🚕", "taxi"), ("🚖", "oncoming taxi"), ("🚗", "car"), ("🚘", "oncoming car"), ("🚙", "suv"), ("🛻", "pickup truck"), ("🚚", "delivery truck"), ("🚛", "articulated lorry"), ("🚜", "tractor"), ("🏎️", "racing car"), ("🏍️", "motorcycle"), ("🛵", "scooter"), ("🦽", "manual wheelchair"), ("🦼", "motorized wheelchair"), ("🛺", "auto rickshaw"),
            ("🚲", "bicycle"), ("🛴", "kick scooter"), ("🛹", "skateboard"), ("🛼", "roller skate"), ("🚨", "police light"), ("🚥", "traffic light"), ("🚦", "vertical traffic light"), ("🛑", "stop sign"), ("🚧", "construction"), ("⚓", "anchor"), ("🛟", "ring buoy"), ("⛵", "sailboat"), ("🛶", "canoe"), ("🚤", "speedboat"), ("🛳️", "passenger ship"), ("⛴️", "ferry"), ("🛥️", "motor boat"),
            ("🚢", "ship"), ("✈️", "airplane"), ("🛫", "airplane departure"), ("🛬", "airplane arrival"), ("🛩️", "small airplane"), ("💺", "seat"), ("🛰️", "satellite"), ("🚀", "rocket"), ("🛸", "flying saucer"), ("🪂", "parachute"), ("🧭", "compass"), ("🗺️", "map"), ("🗿", "moai"), ("🏧", "atm"), ("💰", "money bag"), ("💴", "yen"), ("💵", "dollar"),
            ("💶", "euro"), ("💷", "pound"), ("💸", "money wings"), ("💳", "credit card"), ("🧾", "receipt"), ("💹", "chart increasing"), ("💰", "money"), ("💎", "gem diamond"), ("🔮", "crystal ball"), ("🔮", "magic"), ("🧿", "nazar amulet"), ("🎮", "video game"), ("🕹️", "joystick"), ("🎰", "slot machine"), ("🎲", "dice"), ("🧩", "puzzle"), ("🧸", "teddy bear"), ("🪅", "piñata"), ("🪩", "mirror ball"),
            ("🎨", "art palette"), ("🖼️", "framed picture"), ("🎭", "performing arts"), ("🎤", "microphone"), ("🎧", "headphones"), ("🎼", "musical score"), ("🎵", "musical note"), ("🎶", "notes"), ("🎷", "saxophone"), ("🎸", "guitar"), ("🎹", "keyboard"), ("🎺", "trumpet"), ("🎻", "violin"), ("🥁", "drum"), ("🪕", "banjo"), ("📱", "mobile phone"), ("📲", "mobile arrow"),
            ("☎️", "telephone"), ("📞", "receiver"), ("📟", "pager"), ("📠", "fax"), ("🔋", "battery"), ("🔌", "plug"), ("💻", "laptop"), ("🖥️", "desktop"), ("🖨️", "printer"), ("⌨️", "keyboard"), ("🖱️", "mouse"), ("🖲️", "trackball"), ("💽", "disk"), ("💾", "floppy"), ("💿", "cd"), ("📀", "dvd"), ("🧮", "abacus"), ("🎥", "movie camera"), ("🎬", "clapper"), ("📷", "camera"),
            ("📸", "camera flash"), ("📹", "video camera"), ("📼", "videocassette"), ("🔍", "magnifying glass search"), ("🔎", "magnifying glass right"), ("🕯️", "candle"), ("💡", "light bulb idea"), ("🔦", "flashlight"), ("🏮", "lantern"), ("🪔", "diya lamp"), ("📔", "notebook"), ("📕", "closed book"), ("📖", "open book"), ("📗", "green book"), ("📘", "blue book"), ("📙", "orange book"), ("📚", "books"),
            ("📓", "notebook"), ("📒", "ledger"), ("📃", "page curl"), ("📜", "scroll"), ("📄", "page"), ("📰", "newspaper"), ("🗞️", "rolled newspaper"), ("📑", "bookmark tabs"), ("🔖", "bookmark"), ("🏷️", "label"), ("💰", "money"), ("💴", "yen"), ("💵", "dollar"), ("💶", "euro"), ("💷", "pound"), ("💸", "money wings"), ("💳", "credit card"), ("🧾", "receipt"), ("💹", "chart up"),
            ("✉️", "envelope"), ("📧", "email"), ("📨", "incoming envelope"), ("📩", "envelope arrow"), ("📤", "outbox"), ("📥", "inbox"), ("📦", "package"), ("📫", "mailbox"), ("📪", "mailbox closed"), ("📬", "mailbox flag"), ("📭", "mailbox empty"), ("📮", "postbox"), ("🗳️", "ballot box"), ("✏️", "pencil"), ("✒️", "pen"), ("🖋️", "fountain pen"), ("🖊️", "pen"), ("🖌️", "brush"), ("🖍️", "crayon"),
            ("📝", "memo"), ("💼", "briefcase"), ("📁", "folder"), ("📂", "open folder"), ("🗂️", "dividers"), ("📅", "calendar"), ("📆", "tear calendar"), ("🗒️", "spiral notepad"), ("🗓️", "spiral calendar"), ("📇", "card index"), ("📈", "chart up"), ("📉", "chart down"), ("📊", "bar chart"), ("📋", "clipboard"), ("📌", "pushpin"), ("📍", "round pin"), ("📎", "paperclip"), ("🖇️", "linked paperclips"),
            ("📏", "ruler"), ("📐", "triangular ruler"), ("🧮", "abacus"), ("🔒", "locked"), ("🔓", "unlocked"), ("🔏", "locked pen"), ("🔐", "locked key"), ("🔑", "key"), ("🗝️", "old key"), ("🔨", "hammer"), ("🪓", "axe"), ("⛏️", "pick"), ("⚒️", "hammer pick"), ("🛠️", "hammer wrench"), ("🗡️", "dagger"), ("⚔️", "crossed swords"), ("🔫", "water pistol"), ("🪃", "boomerang"), ("🏹", "bow arrow"), ("🛡️", "shield"),
            ("🪚", "carpentry saw"), ("🔧", "wrench"), ("🔩", "nut bolt"), ("⚙️", "gear"), ("🗜️", "clamp"), ("⚖️", "balance scale"), ("🦯", "probing cane"), ("🔗", "link"), ("⛓️", "chains"), ("🪝", "hook"), ("🧰", "toolbox"), ("🧲", "magnet"), ("🪜", "ladder"), ("⚗️", "alembic"), ("🧪", "test tube"), ("🧫", "petri dish"), ("🧬", "dna"), ("🔬", "microscope"), ("🔭", "telescope"), ("📡", "satellite antenna"),
            ("💉", "syringe"), ("🩸", "drop blood"), ("💊", "pill"), ("🩹", "bandage"), ("🩺", "stethoscope"), ("🚪", "door"), ("🛗", "elevator"), ("🪞", "mirror"), ("🪟", "window"), ("🛏️", "bed"), ("🛋️", "couch"), ("🪑", "chair"), ("🚽", "toilet"), ("🪠", "plunger"), ("🚿", "shower"), ("🛁", "bathtub"), ("🪤", "mouse trap"), ("🪒", "razor"), ("🧴", "lotion"), ("🧷", "safety pin"),
            ("🧹", "broom"), ("🧺", "basket"), ("🧻", "toilet paper"), ("🪣", "bucket"), ("🧼", "soap"), ("🪥", "toothbrush"), ("🧽", "sponge"), ("🧯", "fire extinguisher"), ("🛒", "shopping cart"), ("🚬", "cigarette"), ("⚰️", "coffin"), ("🪦", "headstone"), ("⚱️", "funeral urn"), ("🗿", "moai"), ("🪧", "placard"), ("🏧", "atm"), ("🚮", "litter"), ("🚰", "potable water"), ("♿", "wheelchair"),
            ("🚹", "men"), ("🚺", "women"), ("🚻", "restroom"), ("🚼", "baby"), ("🚾", "wc"), ("🛂", "passport control"), ("🛃", "customs"), ("🛄", "baggage claim"), ("🛅", "left luggage"), ("⚠️", "warning"), ("🚸", "children crossing"), ("⛔", "no entry"), ("🚫", "prohibited"), ("🚳", "no bicycle"), ("🚭", "no smoking"), ("🚯", "no litter"), ("🚱", "non-potable"), ("🚷", "no pedestrians"), ("📵", "no phones"),
            ("🔞", "18"), ("☢️", "radioactive"), ("☣️", "biohazard"), ("⬆️", "up arrow"), ("↗️", "up right"), ("➡️", "right arrow"), ("↘️", "down right"), ("⬇️", "down arrow"), ("↙️", "down left"), ("⬅️", "left arrow"), ("↖️", "up left"), ("↕️", "up down"), ("↔️", "left right"), ("↩️", "left turn"), ("↪️", "right turn"), ("⤴️", "right up"), ("⤵️", "right down"), ("🔃", "clockwise"), ("🔄", "counterclockwise"),
            ("🔙", "back"), ("🔚", "end"), ("🔛", "on"), ("🔜", "soon"), ("🔝", "top"), ("🛐", "place worship"), ("⚛️", "atom"), ("🕉️", "om"), ("✡️", "star david"), ("☸️", "wheel"), ("☯️", "yin yang"), ("✝️", "cross"), ("☦️", "orthodox cross"), ("☪️", "crescent"), ("☮️", "peace"), ("🕎", "menorah"), ("🔯", "six star"), ("🪯", "khanda"), ("♈", "aries"), ("♉", "taurus"), ("♊", "gemini"),
            ("♋", "cancer"), ("♌", "leo"), ("♍", "virgo"), ("♎", "libra"), ("♏", "scorpio"), ("♐", "sagittarius"), ("♑", "capricorn"), ("♒", "aquarius"), ("♓", "pisces"), ("⛎", "ophiuchus"), ("🔀", "shuffle"), ("🔁", "repeat"), ("🔂", "repeat one"), ("▶️", "play"), ("⏩", "fast forward"), ("⏭️", "next track"), ("⏯️", "play pause"), ("◀️", "reverse"), ("⏪", "rewind"), ("⏮️", "prev track"), ("🔼", "up"), ("⏫", "fast up"),
            ("🔽", "down"), ("⏬", "fast down"), ("⏸️", "pause"), ("⏹️", "stop"), ("⏺️", "record"), ("⏏️", "eject"), ("🎦", "cinema"), ("🔅", "low brightness"), ("🔆", "high brightness"), ("📶", "signal"), ("📳", "vibration"), ("📴", "mobile off"), ("♀️", "female"), ("♂️", "male"), ("⚧️", "transgender"), ("✖️", "multiply"), ("➕", "plus"), ("➖", "minus"), ("➗", "divide"), ("♾️", "infinity"),
            ("‼️", "double exclamation"), ("⁉️", "exclamation question"), ("❓", "question"), ("❔", "white question"), ("❕", "white exclamation"), ("❗", "exclamation"), ("〰️", "wavy dash"), ("💱", "currency exchange"), ("💲", "heavy dollar"), ("⚕️", "medical"), ("♻️", "recycle"), ("⚜️", "fleur"), ("🔱", "trident"), ("📛", "name badge"), ("🔰", "beginner"), ("⭕", "circle"), ("💯", "100"), ("💢", "anger"), ("💥", "collision"),
            ("💦", "sweat droplets"), ("💨", "dash"), ("💫", "dizzy"), ("💬", "speech bubble"), ("💭", "thought bubble"), ("💤", "zzz"), ("🗨️", "left speech"), ("🗯️", "right anger"), ("💬", "speech"), ("📢", "loudspeaker"), ("📣", "megaphone"), ("📝", "memo"), ("📋", "clipboard"), ("📄", "document"), ("📃", "page"), ("📑", "bookmarks"), ("📊", "bar chart"), ("📈", "chart up"), ("📉", "chart down"), ("📇", "card index"),
            ("📌", "pushpin"), ("📍", "pin"), ("📎", "paperclip"), ("🖇️", "linked clips"), ("📏", "ruler"), ("📐", "triangle ruler"), ("🔖", "bookmark"), ("🏷️", "label"), ("💮", "white flower"), ("💯", "100"), ("🎓", "graduation"), ("🎒", "backpack"), ("🎒", "school"), ("🏫", "school"), ("🏰", "castle"), ("🏛️", "classical"), ("🏢", "office"), ("🏭", "factory"), ("🏠", "house"), ("🏡", "home"), ("🏘️", "houses"),
            ("💋", "lips kiss lip mouth love"),
            # 2024-2026 new emojis
            ("🫠", "melting face hot"), ("🫣", "peeking eye shy"), ("🫡", "saluting face respect"), ("🫢", "open eyes hand mouth surprise"), ("🫥", "dotted line face invisible"), ("🫤", "diagonal mouth skeptical"), ("🫦", "biting lip flirt"), ("🫨", "shaking face shock"), ("🫩", "brown mushroom"), ("🫪", "jar"),
            ("🫨", "shaking face"), ("🫰", "hand index thumb"), ("🫱", "rightwards hand"), ("🫲", "leftwards hand"), ("🫳", "palm down hand"), ("🫴", "palm up hand"), ("🫵", "index pointing at viewer"), ("🫶", "heart hands love"), ("🫷", "leftwards pushing hand"), ("🫸", "rightwards pushing hand"),
            ("🫎", "moose"), ("🫏", "donkey"), ("🫐", "blueberries"), ("🫑", "bell pepper"), ("🫒", "olive"), ("🫓", "flatbread"), ("🫔", "tamale"), ("🫕", "fondue"), ("🫖", "teapot"), ("🫗", "pouring liquid"), ("🫘", "beans"), ("🫙", "jar"),
            ("🫚", "ginger root"), ("🫛", "pea pod"), ("🫜", "folding hand fan"), ("🫝", "maracas"), ("🫞", "flute"), ("🫟", "splash"), ("🫠", "melting"), ("🫡", "salute"), ("🫢", "peek"), ("🫣", "peeking"), ("🫤", "skeptical"), ("🫥", "invisible"),
            ("🫦", "lip bite"), ("🫧", "bubbles"), ("🫨", "shake"), ("🫩", "mushroom"), ("🫪", "jar"), ("🫫", "fingerprint"), ("🫬", "blood drop"), ("🫭", "hand"), ("🫮", "hand"), ("🫯", "hand"), ("🫰", "pinch"), ("🫱", "hand right"), ("🫲", "hand left"),
            ("🫳", "palm down"), ("🫴", "palm up"), ("🫵", "point at you"), ("🫶", "heart hands"), ("🫷", "push left"), ("🫸", "push right"),
        ]
        self.kaomojis = [
            ("≽^•⩊•^≼", "cat happy cute"), ("(˶˃ᆺ˂˶)", "blush shy cute"), ("(｡♥‿♥｡)", "love heart eyes cute"), ("(๑>ᴗ<๑)", "happy cute smile"), ("٩(ˊᗜˋ*)و", "excited yay arms up"), ("(/ =ω=)/", "confused shrug"), ("(◕‿◕)", "sparkle eyes cute"), ("(>‿<)", "happy grin"),
            ("( ˘ ³˘)♥", "kiss love"), ("(✿◠‿◠)", "flower happy"), ("ಠ_ಠ", "disapproval stare"), ("(づ｡◕‿‿◕｡)づ", "hug love"), ("(ノಠ益ಠ)ノ彡┻━┻", "flip table angry rage"), ("(⊙_⊙)", "surprised shock"), ("¯\\_(ツ)_/¯", "shrug whatever"),
            ("(¬‿¬)", "smirk sly"), ("(¬_¬)", "skeptical"), ("(╥﹏╥)", "cry sad tears"), ("(T_T)", "crying sad"), ("(≧◡≦)", "happy joy"), ("(ʘ‿ʘ)", "surprised wide eyes"), ("(ง'̀-'́)ง", "fight determined"), ("(╯°□°)╯", "flip table angry"),
            ("(✿ ♥‿♥)", "love flower heart"), ("ʕ•ᴥ•ʔ", "bear cute"), ("(っ˘ڡ˘ς)", "lick lips food"), ("₍ᐢ. .ᐢ₎", "cat paws cute"), ("(⁠◕⁠ᴗ⁠◕⁠✿⁠)", "sparkle cute"), ("ᗜ⩊ᗜ", "happy cat"), ("(⁄ ⁄•⁄ω⁄•⁄ ⁄)", "blush shy"),
            ("(￣▽￣)", "smile happy"), ("(´｡• ᵕ •｡`)", "cute blush"), ("(´･ω･`)", "sad cute"), ("(｡•̀ᴗ-)✧", "wink star"), ("(⌒‿⌒)", "happy"), ("(´• ω •`)", "sad"), ("( ͡° ͜ʖ ͡°)", "lenny face"), ("( ͡~ ͜ʖ ͡~)", "lenny"),
            ("┬┴┬┴┤(･_├┬┴┬┴", "flipping"), ("(ノ°益°)ノ彡┻━┻", "rage flip table"), ("┬─┬ノ( º _ ºノ)", "calm restore"), ("(☞ﾟヮﾟ)☞", "point right"), ("☜(ﾟヮﾟ☜)", "point left"), ("(☞ﾟ∀ﾟ)☞", "double point"), ("( ´_ゝ`)", "smirk"), ("(´・ω・`)", "sad"),
            ("(´；ω；`)", "cry"), ("(´；д；`)", "cry hard"), ("(´｡•́‿•̀｡`)", "happy"), ("(✿◕‿◕)", "flower happy"), ("(ﾉ◕ヮ◕)ﾉ*:･ﾟ✧", "magic sparkle"), ("(ﾉ>ω<)ﾉ", "excited"), ("(ﾉ´ヮ`)ﾉ*: ･ﾟ✧", "yay magic"), ("(★^O^★)", "star happy"),
            ("(＾▽＾)", "happy"), ("(＾ν＾)", "happy"), ("(＾ω＾)", "happy"), ("(｀・ω・´)", "determined"), ("(´・ω・`)", "sad"), ("(;´・ω・)", "sweat nervous"), ("(´-ω-`)", "sleepy"), ("(´･ω･`)", "meh"), ("(´。＿。`)", "disappointed"),
            ("(´｡• ᵕ •｡`)", "blush"), ("(๑•̀ㅂ•́)و✧", "determined sparkle"), ("(๑>ᴗ<๑)", "happy"), ("(๑˃ᴗ˂)ﻭ", "happy"), ("(๑´ㅂ`๑)", "blush"), ("(๑•́ω•̀๑)", "determined"), ("(๑•̀ω•́๑)", "serious"), ("(๑•̀ㅁ•́๑)", "surprised"), ("(๑•̀ㅂ•́๑)", "determined"),
            ("( ´ ▽ ` )", "happy"), ("( ´ ω ` )", "meh"), ("( ´ Д ` )", "surprised"), ("( ´∀`)", "laugh"), ("( ´_ゝ`)", "smirk"), ("(;¬_¬)", "skeptical"), ("(￣ー￣)", "smirk"), ("(￣▽￣)", "happy"), ("(￣ω￣)", "meh"),
            ("(￣□￣)", "surprised"), ("(￣︶￣)", "sleepy"), ("(￣ε￣)", "kiss"), ("(￣︿￣)", "unimpressed"), ("(￣へ￣)", "pout"), ("(￣m￣)", "smirk"), ("(￣y▽￣)╭", "laugh"), ("(￣▽￣)ノ", "wave"), ("(￣▽￣)ノ彡", "wave run"),
            ("(｀Д´)", "angry"), ("(｀ε´)", "angry"), ("(｀へ´)", "angry"), ("(｀ロ´)", "shocked"), ("(｀皿´)", "angry"), ("(ｏ・_・)ノ", "wave"), ("(｡•́︿•̀｡)", "cry"), ("(｡•́︿•̀｡)", "sad"), ("(｡♥‿♥｡)", "love"), ("(｡◕‿◕｡)", "sparkle eyes"),
            ("(｡･ω･｡)", "meh"), ("(｡•̀ᴗ-)✧", "wink"), ("(≧∇≦)", "laugh"), ("(≧▽≦)", "happy"), ("(≧ω≦)", "excited"), ("(≧∀≦)", "happy"), ("(≧◇≦)", "shocked"), ("(≧﹏≦)", "sad"), ("(≧︿≦)", "cry"), ("(≧o≦)", "surprised"),
            ("(─‿─)", "blank"), ("(┬_┬)", "cry"), ("(┬┬_┬┬)", "cry hard"), ("(┬┴┬┴┤(･_├┬┴┬┴", "flip"), ("(ノಠ益ಠ)ノ", "rage"), ("(ノಠ益ಠ)ノ彡┻━┻", "flip table"), ("(ノ^_^)ノ", "happy"), ("(ノ´ヮ`)ノ*: ･ﾟ✧", "magic"), ("(ノ>ω<)ノ", "excited"), ("(ノ◕ヮ◕)ノ*:･ﾟ✧", "sparkle magic"),
            ("(ﾟДﾟ)", "shocked"), ("(ﾟДﾟ)ノ", "shocked wave"), ("(ﾟ∀ﾟ)", "happy"), ("(ﾟ∀ﾟ)ノ", "wave"), ("(ﾟ∀ﾟ)人(ﾟ∀ﾟ)", "high five"), ("(ﾟωﾟ)", "surprised"), ("(ﾟωﾟ)ノ", "wave"), ("(ﾟ⊿ﾟ)", "meh"), ("(￣ー￣)", "smirk"), ("(￣▽￣)", "happy"),
            ("(￣ω￣)", "meh"), ("(￣□￣)", "surprised"), ("(￣ε￣)", "kiss"), ("(￣︿￣)", "unimpressed"), ("(￣へ￣)", "pout"), ("(￣m￣)", "smirk"), ("(￣y▽￣)╭", "laugh"), ("(￣▽￣)ノ", "wave"), ("(￣▽￣)ノ彡", "wave run"),
            # Custom kaomojis storage
            ("+ Add Custom", "add custom kaomoji"),
        ]
        self.custom_kaomojis = []  # User-added kaomojis
        self.load_custom_kaomojis()
        self.populate_emojis()
        self.populate_kaomojis()
        self.switch_tab(0)

    def switch_tab(self, idx):
        self.stack.setCurrentIndex(idx)
        if idx == 0:
            self.btn_tab_emoji.setStyleSheet("background: rgba(147,51,234,0.7); color: white; border-radius: 8px; padding: 4px 10px; font-weight: bold; font-size: 11px; border: none;")
            self.btn_tab_kaomoji.setStyleSheet("background: rgba(255,255,255,0.06); color: #F8F4FF; border-radius: 8px; padding: 4px 10px; font-weight: bold; font-size: 11px; border: none;")
            self.search_edit.setPlaceholderText("🔍 Search emojis...")
        else:
            self.btn_tab_kaomoji.setStyleSheet("background: rgba(147,51,234,0.7); color: white; border-radius: 8px; padding: 4px 10px; font-weight: bold; font-size: 11px; border: none;")
            self.btn_tab_emoji.setStyleSheet("background: rgba(255,255,255,0.06); color: #F8F4FF; border-radius: 8px; padding: 4px 10px; font-weight: bold; font-size: 11px; border: none;")
            self.search_edit.setPlaceholderText("🔍 Search kaomojis...")

    def populate_emojis(self):
        # Clear existing - detach immediately to prevent visual artifacts (FIX 9)
        while self.grid_emojis.count():
            item = self.grid_emojis.takeAt(0)
            if item.widget():
                item.widget().setParent(None)
                item.widget().deleteLater()
        r, c = 0, 0
        seen = set()  # Deduplicate emojis (FIX 10)
        for emo_data in self.emojis:
            if isinstance(emo_data, tuple):
                emo, keywords = emo_data[0], emo_data[1] if len(emo_data) > 1 else ""
            else:
                emo, keywords = emo_data, ""
            if emo in seen:
                continue
            seen.add(emo)
            btn = QPushButton(emo)
            btn.setFixedSize(32, 32)
            btn.setStyleSheet("background: transparent; border: none; font-size: 16px;")
            btn.setToolTip(keywords)
            btn.clicked.connect(lambda _, e=emo: self.emoji_selected.emit(e))
            self.grid_emojis.addWidget(btn, r, c)
            c += 1
            if c >= 8:
                c = 0
                r += 1

    def populate_kaomojis(self):
        # Clear existing - detach immediately (FIX 9)
        while self.v_kaomojis.count():
            item = self.v_kaomojis.takeAt(0)
            if item.widget():
                item.widget().setParent(None)
                item.widget().deleteLater()
        for kao_data in self.kaomojis:
            if isinstance(kao_data, tuple):
                kao, keywords = kao_data[0], kao_data[1] if len(kao_data) > 1 else ""
            else:
                kao, keywords = kao_data, ""
            
            # Special handling for "+ Add Custom" button
            if kao == "+ Add Custom":
                btn = QPushButton("➕ Add Custom Kaomoji")
                btn.setStyleSheet("""
                    QPushButton {
                        background: rgba(138, 43, 226, 0.3);
                        color: #E9D5FF;
                        border: 2px dashed #9333EA;
                        border-radius: 8px;
                        padding: 8px 10px;
                        font-size: 12px;
                        font-weight: bold;
                        text-align: center;
                    }
                    QPushButton:hover { background: rgba(138, 43, 226, 0.6); border-color: #E879F9; }
                """)
                btn.setToolTip("Add your own custom kaomoji")
                btn.clicked.connect(self.add_custom_kaomoji)
            else:
                btn = QPushButton(kao)
                btn.setStyleSheet("""
                    QPushButton {
                        background: rgba(255,255,255,0.05); color: #F8F4FF; border-radius: 6px;
                        padding: 5px 10px; font-size: 12px; font-weight: bold; text-align: left; border: none;
                    }
                    QPushButton:hover { background: rgba(147, 51, 234, 0.5); }
                """)
                btn.setToolTip(keywords)
                btn.clicked.connect(lambda _, k=kao: self.emoji_selected.emit(k))
            self.v_kaomojis.addWidget(btn)

    def filter_items(self, text):
        search = text.lower().strip()
        if not search:
            self.populate_emojis()
            self.populate_kaomojis()
            return
        
        # Split search into terms for fuzzy matching
        terms = [t for t in re.split(r'\s+', search) if t]
        
        # Filter emojis - rebuild grid with only matching items
        matching_emojis = []
        for emo_data in self.emojis:
            if isinstance(emo_data, tuple):
                emo, keywords = emo_data[0], emo_data[1] if len(emo_data) > 1 else ""
            else:
                emo, keywords = emo_data, ""
            tooltip = keywords.lower()
            match = all(term in tooltip or term in emo for term in terms)
            if match:
                matching_emojis.append((emo, keywords))
        
        # Rebuild emoji grid - detach immediately to prevent visual artifacts (FIX 9)
        while self.grid_emojis.count():
            item = self.grid_emojis.takeAt(0)
            if item.widget():
                item.widget().setParent(None)
                item.widget().deleteLater()
        r, c = 0, 0
        seen_filter = set()  # Deduplicate in filter too
        for emo, keywords in matching_emojis:
            if emo in seen_filter:
                continue
            seen_filter.add(emo)
            btn = QPushButton(emo)
            btn.setFixedSize(32, 32)
            btn.setStyleSheet("background: transparent; border: none; font-size: 16px;")
            btn.setToolTip(keywords)
            btn.clicked.connect(lambda _, e=emo: self.emoji_selected.emit(e))
            self.grid_emojis.addWidget(btn, r, c)
            c += 1
            if c >= 8:
                c = 0
                r += 1
        
        # Filter kaomojis - rebuild list
        matching_kaomojis = []
        for kao_data in self.kaomojis:
            if isinstance(kao_data, tuple):
                kao, keywords = kao_data[0], kao_data[1] if len(kao_data) > 1 else ""
            else:
                kao, keywords = kao_data, ""
            tooltip = keywords.lower()
            match = all(term in tooltip or term in kao for term in terms)
            if match:
                matching_kaomojis.append((kao, keywords))
        # Always include the add custom button
        matching_kaomojis.append(("+ Add Custom", "add custom kaomoji"))
        
        while self.v_kaomojis.count():
            item = self.v_kaomojis.takeAt(0)
            if item.widget():
                item.widget().setParent(None)
                item.widget().deleteLater()
        for kao, keywords in matching_kaomojis:
            if kao == "+ Add Custom":
                btn = QPushButton("➕ Add Custom Kaomoji")
                btn.setStyleSheet("""
                    QPushButton {
                        background: rgba(138, 43, 226, 0.3);
                        color: #E9D5FF;
                        border: 2px dashed #9333EA;
                        border-radius: 8px;
                        padding: 8px 10px;
                        font-size: 12px;
                        font-weight: bold;
                        text-align: center;
                    }
                    QPushButton:hover { background: rgba(138, 43, 226, 0.6); border-color: #E879F9; }
                """)
                btn.setToolTip("Add your own custom kaomoji")
                btn.clicked.connect(self.add_custom_kaomoji)
            else:
                btn = QPushButton(kao)
                btn.setStyleSheet("""
                    QPushButton {
                        background: rgba(255,255,255,0.05); color: #F8F4FF; border-radius: 6px;
                        padding: 5px 10px; font-size: 12px; font-weight: bold; text-align: left; border: none;
                    }
                    QPushButton:hover { background: rgba(147, 51, 234, 0.5); }
                """)
                btn.setToolTip(keywords)
                btn.clicked.connect(lambda _, k=kao: self.emoji_selected.emit(k))
            self.v_kaomojis.addWidget(btn)

    def add_custom_kaomoji(self):
        from PySide6.QtWidgets import QInputDialog
        text, ok = QInputDialog.getText(self, "Add Custom Kaomoji", "Enter your kaomoji:", text="(◕‿◕)")
        if ok and text.strip():
            self.custom_kaomojis.append(text.strip())
            self.save_custom_kaomojis()
            self.populate_kaomojis()
            if self.parent() and hasattr(self.parent(), "show_toast"):
                self.parent().show_toast(f"Added: {text.strip()}", icon="✨")

    def save_custom_kaomojis(self):
        try:
            with open(Path(__file__).parent / "custom_kaomojis.json", "w") as f:
                json.dump(self.custom_kaomojis, f)
        except:
            pass

    def load_custom_kaomojis(self):
        try:
            path = Path(__file__).parent / "custom_kaomojis.json"
            if path.exists():
                with open(path) as f:
                    self.custom_kaomojis = json.load(f)
                # Add custom kaomojis to the list (before the + button)
                for kao in self.custom_kaomojis:
                    self.kaomojis.insert(-1, (kao, "custom user"))
        except:
            self.custom_kaomojis = []

    def _show_all_items(self):
        self.populate_emojis()
        self.populate_kaomojis()

EmojiPickerWidgetNew = EmojiPickerWidget

# ------------------------------------------------------------------ Floating Glass Toast
class GlassToast(GlassPanel):
    def __init__(self, parent=None):
        super().__init__(radius=14, parent=parent)
        self.setFixedHeight(46)
        self.setVisible(False)
        self.layout_h = QHBoxLayout(self)
        self.layout_h.setContentsMargins(14, 6, 14, 6)
        self.layout_h.setSpacing(8)

        self.lbl_icon = QLabel("✨")
        self.lbl_icon.setStyleSheet("font-size: 16px; border: none; background: transparent;")
        self.lbl_msg = QLabel("Message")
        self.lbl_msg.setStyleSheet("color: #F8F4FF; font-size: 12px; font-weight: bold; border: none; background: transparent;")
        self.layout_h.addWidget(self.lbl_icon)
        self.layout_h.addWidget(self.lbl_msg)
        self.timer_hide = QTimer(self)
        self.timer_hide.setSingleShot(True)
        self.timer_hide.timeout.connect(lambda: self.setVisible(False))

    def show_toast(self, message, icon="✨", duration_ms=2800):
        self.lbl_icon.setText(icon)
        self.lbl_msg.setText(message)
        self.adjustSize()
        if self.parent():
            pw, ph = self.parent().width(), self.parent().height()
            self.move(int((pw - self.width()) / 2), ph - 90)
        self.setVisible(True)
        self.raise_()
        self.timer_hide.start(duration_ms)

# ------------------------------------------------------------------ Inbuilt View 1: Model Hub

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
            try:
                with urllib.request.urlopen(req, timeout=4.0) as resp:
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

    def __init__(self, provider, base_url, api_key, parent=None):
        super().__init__(parent)
        self.provider = provider
        self.base_url = base_url.rstrip("/")
        self.api_key = api_key

    def run(self):
        import urllib.request, json
        if not self.api_key and self.provider != "Cerebras":
            self.error.emit(self.provider, "No API key configured for this provider.")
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
            with urllib.request.urlopen(req, timeout=10.0) as resp:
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
            self.error.emit(self.provider, f"Fetch failed: {str(e)[:60]}")


class ModelDetailWorker(QThread):
    """Fetch model details including supported thinking levels."""
    details_fetched = Signal(str, dict)  # model_id, details dict
    error = Signal(str, str)

    def __init__(self, provider, base_url, api_key, model_id, parent=None):
        super().__init__(parent)
        self.provider = provider
        self.base_url = base_url.rstrip("/")
        self.api_key = api_key
        self.model_id = model_id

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
            with urllib.request.urlopen(req, timeout=10.0) as resp:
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
class AgentTool:
    """Base class for agent tools."""
    def __init__(self, name: str, description: str, parameters: dict):
        self.name = name
        self.description = description
        self.parameters = parameters  # JSON schema for parameters
    
    def execute(self, **kwargs) -> str:
        """Execute the tool and return result as string."""
        raise NotImplementedError

class FileReadTool(AgentTool):
    def __init__(self):
        super().__init__(
            "file_read",
            "Read the contents of a file with line numbers and optional range (start_line, end_line)",
            {
                "type": "object",
                "properties": {
                    "path": {"type": "string", "description": "File path to read"},
                    "start_line": {"type": "integer", "description": "1-based starting line number (optional)", "default": 1},
                    "end_line": {"type": "integer", "description": "1-based ending line number (optional)", "default": -1}
                },
                "required": ["path"]
            }
        )
    
    def execute(self, path: str = ".", start_line: int = 1, end_line: int = -1, **kwargs) -> str:
        if not path:
            path = kwargs.get("file", ".")
        try:
            path_obj = Path(path).expanduser().resolve()
            if not path_obj.exists():
                return f"Error: File not found: {path}"
            if path_obj.is_dir():
                return f"Error: Path is a directory: {path}"
            raw = path_obj.read_text(encoding='utf-8', errors='replace')
            lines = raw.splitlines(keepends=True)
            total_lines = len(lines)
            
            s = max(1, int(start_line))
            e = total_lines if int(end_line) <= 0 else min(total_lines, int(end_line))
            
            selected = lines[s-1:e]
            formatted = []
            for i, line in enumerate(selected, start=s):
                formatted.append(f"{i:5d}: {line}")
            
            out = "".join(formatted)
            if len(out) > 50000:
                return out[:50000] + f"\n... (truncated for safety, {total_lines} total lines in file)"
            return out if out else "(empty file)"
        except Exception as e:
            return f"Error reading file: {e}"

class ReplaceFileContentTool(AgentTool):
    """Surgical file editing without rewriting the entire file."""
    def __init__(self):
        super().__init__(
            "replace_file_content",
            "Replace an exact snippet of code or text inside a file with new replacement text",
            {
                "type": "object",
                "properties": {
                    "path": {"type": "string", "description": "Target file path"},
                    "target": {"type": "string", "description": "Exact text block to replace"},
                    "replacement": {"type": "string", "description": "New replacement content"}
                },
                "required": ["path", "target", "replacement"]
            }
        )
    
    def execute(self, path: str = ".", target: str = "", replacement: str = "", **kwargs) -> str:
        if not path: path = kwargs.get("file", ".")
        if not target: target = kwargs.get("old", kwargs.get("find", ""))
        if not replacement: replacement = kwargs.get("new", "")
        
        if not target:
            return "Error: No target text provided to replace."
        try:
            path_obj = Path(path).expanduser().resolve()
            if not path_obj.exists():
                return f"Error: File not found: {path}"
            content = path_obj.read_text(encoding='utf-8', errors='replace')
            count = content.count(target)
            if count == 0:
                return f"Error: Target text not found in {path}. Make sure whitespace and formatting match exactly."
            if count > 1:
                return f"Error: Target text occurs {count} times in {path}. Provide more surrounding context to make the target unique."
            
            new_content = content.replace(target, replacement, 1)
            path_obj.write_text(new_content, encoding='utf-8')
            return f"Successfully replaced 1 occurrence in {path}."
        except Exception as e:
            return f"Error replacing file content: {e}"

class GrepSearchTool(AgentTool):
    """Fast regex or literal text search across files in a directory."""
    def __init__(self):
        super().__init__(
            "grep_search",
            "Search for an exact string or regex pattern across files in a directory",
            {
                "type": "object",
                "properties": {
                    "query": {"type": "string", "description": "Search pattern or string"},
                    "path": {"type": "string", "description": "Directory or file to search", "default": "."},
                    "max_matches": {"type": "integer", "description": "Max results to return", "default": 20}
                },
                "required": ["query"]
            }
        )
    
    def execute(self, query: str = "", path: str = ".", max_matches: int = 20, **kwargs) -> str:
        if not query: query = kwargs.get("pattern", kwargs.get("q", ""))
        if not path: path = kwargs.get("dir", ".")
        if not query: return "Error: No search query provided."
        
        try:
            path_obj = Path(path).expanduser().resolve()
            if not path_obj.exists():
                return f"Error: Path not found: {path}"
            
            matches = []
            files_to_search = [path_obj] if path_obj.is_file() else list(path_obj.rglob("*"))
            
            for f in files_to_search:
                if len(matches) >= max_matches:
                    break
                if f.is_file() and not any(p in f.parts for p in (".git", "__pycache__", "venv", ".venv", "node_modules")):
                    try:
                        text = f.read_text(encoding='utf-8', errors='ignore')
                        for line_idx, line in enumerate(text.splitlines(), start=1):
                            if query.lower() in line.lower():
                                rel_path = f.relative_to(path_obj) if path_obj.is_dir() else f.name
                                matches.append(f"{rel_path}:{line_idx}: {line.strip()}")
                                if len(matches) >= max_matches:
                                    break
                    except Exception:
                        pass
            
            if not matches:
                return f"No matches found for '{query}' in {path}."
            return "\n".join(matches) + (f"\n... (capped at {max_matches} matches)" if len(matches) >= max_matches else "")
        except Exception as e:
            return f"Error in grep_search: {e}"

class FileWriteTool(AgentTool):
    def __init__(self):
        super().__init__(
            "file_write",
            "Write content to a file",
            {"type": "object", "properties": {"path": {"type": "string", "description": "File path to write"}, "content": {"type": "string", "description": "Content to write"}}, "required": ["path", "content"]}
        )
    
    def execute(self, path: str = ".", content: str = "", **kwargs) -> str:
        if not path:
            path = kwargs.get("file", ".")
        if not content:
            content = kwargs.get("text", kwargs.get("data", ""))
        try:
            path_obj = Path(path).expanduser().resolve()
            path_obj.parent.mkdir(parents=True, exist_ok=True)
            path_obj.write_text(content, encoding='utf-8')
            return f"Successfully wrote {len(content)} chars to {path}"
        except Exception as e:
            return f"Error writing file: {e}"

class FileListTool(AgentTool):
    def __init__(self):
        super().__init__(
            "file_list",
            "List files in a directory",
            {"type": "object", "properties": {"path": {"type": "string", "description": "Directory path to list"}}, "required": ["path"]}
        )
    
    def execute(self, path: str = ".", **kwargs) -> str:
        if not path:
            path = kwargs.get("dir", kwargs.get("directory", "."))
        try:
            path_obj = Path(path).expanduser().resolve()
            if not path_obj.exists():
                return f"Error: Directory not found: {path}"
            if not path_obj.is_dir():
                return f"Error: Path is not a directory: {path}"
            items = []
            for item in path_obj.iterdir():
                if item.is_dir():
                    items.append(f"📁 {item.name}/")
                else:
                    size = item.stat().st_size
                    items.append(f"📄 {item.name} ({size} bytes)")
            return "\n".join(items) if items else "(empty directory)"
        except Exception as e:
            return f"Error listing directory: {e}"

class CodeExecTool(AgentTool):
    def __init__(self):
        super().__init__(
            "code_exec",
            "Execute Python code and return output",
            {"type": "object", "properties": {"code": {"type": "string", "description": "Python code to execute"}, "timeout": {"type": "integer", "description": "Timeout in seconds", "default": 30}}, "required": ["code"]}
        )
    
    def execute(self, code: str = "", timeout: int = 30, **kwargs) -> str:
        if not code:
            code = kwargs.get("script", kwargs.get("python", kwargs.get("py", "")))
        if not code:
            return "Error: No code provided."
        import subprocess, tempfile, sys, os
        try:
            with tempfile.NamedTemporaryFile(mode='w', suffix='.py', delete=False) as f:
                f.write(code)
                temp_path = f.name
            result = subprocess.run(
                [sys.executable, temp_path],
                capture_output=True,
                text=True,
                timeout=timeout,
                cwd=os.getcwd()
            )
            os.unlink(temp_path)
            output = ""
            if result.stdout:
                output += f"STDOUT:\n{result.stdout}\n"
            if result.stderr:
                output += f"STDERR:\n{result.stderr}\n"
            if result.returncode != 0:
                output += f"Exit code: {result.returncode}"
            return output.strip() if output else "(no output)"
        except subprocess.TimeoutExpired:
            return f"Error: Execution timed out after {timeout}s"
        except Exception as e:
            return f"Error executing code: {e}"

class WebSearchTool(AgentTool):
    def __init__(self):
        super().__init__(
            "web_search",
            "Search the web for information",
            {"type": "object", "properties": {"query": {"type": "string", "description": "Search query"}, "num_results": {"type": "integer", "description": "Number of results", "default": 5}}, "required": ["query"]}
        )
    
    def execute(self, query: str = "", num_results: int = 5, **kwargs) -> str:
        if not query:
            query = kwargs.get("q", kwargs.get("search", kwargs.get("keywords", "")))
        if not query:
            return "Error: No search query provided."
        try:
            import urllib.request, urllib.parse, json, re
            # Use DuckDuckGo HTML scraping (no API key needed)
            url = f"https://html.duckduckgo.com/html/?q={urllib.parse.quote(query)}"
            headers = {"User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36"}
            req = urllib.request.Request(url, headers=headers)
            with urllib.request.urlopen(req, timeout=10) as resp:
                html = resp.read().decode('utf-8')
            
            # Extract results
            results = []
            # Simple regex to find result snippets
            snippets = re.findall(r'class="result__snippet">(.*?)</a>', html, re.DOTALL)
            links = re.findall(r'class="result__url">(.*?)</a>', html)
            
            for i, (snippet, link) in enumerate(zip(snippets[:num_results], links[:num_results])):
                clean_snippet = re.sub(r'<[^>]+>', '', snippet).strip()
                clean_link = re.sub(r'<[^>]+>', '', link).strip()
                results.append(f"{i+1}. {clean_snippet}\n   Source: {clean_link}")
            
            return "\n\n".join(results) if results else "No results found"
        except Exception as e:
            return f"Error searching web: {e}"

class ShellExecTool(AgentTool):
    def __init__(self):
        super().__init__(
            "shell_exec",
            "Execute a shell command",
            {"type": "object", "properties": {"command": {"type": "string", "description": "Shell command to execute"}, "timeout": {"type": "integer", "description": "Timeout in seconds", "default": 30}}, "required": ["command"]}
        )
    
    def execute(self, command: str = "", timeout: int = 30, **kwargs) -> str:
        if not command:
            command = kwargs.get("cmd", kwargs.get("shell", kwargs.get("bash", kwargs.get("sh", ""))))
        if not command:
            return "Error: No command provided."
            
        import subprocess, shlex
        try:
            result = subprocess.run(
                command,
                shell=True,
                capture_output=True,
                text=True,
                timeout=timeout,
                cwd=os.getcwd()
            )
            output = ""
            if result.stdout:
                output += result.stdout
            if result.stderr:
                output += f"\nSTDERR:\n{result.stderr}"
            if result.returncode != 0:
                output += f"\nExit code: {result.returncode}"
            return output.strip() if output else "(no output)"
        except subprocess.TimeoutExpired:
            return f"Error: Command timed out after {timeout}s"
        except Exception as e:
            return f"Error executing command: {e}"


class AgentSignals(QObject):
    delta = Signal(str, str)             # sid, token
    done = Signal(str, str, int, float, bool)  # sid, reply, tokens, think_time, stopped
    error = Signal(str, str, str)        # sid, title, desc
    status = Signal(str)                 # status message
    tool_call = Signal(str, dict)        # tool_name, arguments
    tool_result = Signal(str, str)       # tool_name, result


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
    
    def run(self):
        import urllib.request, json, time
        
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

        system_prompt = f"""You are Cel, an elite autonomous AI agent and software engineer working directly with Henny. You have full system access via tools.

ENVIRONMENT (REAL - do NOT make up paths):
- Working Directory: {cwd}
- Home Directory: {home_dir}
- OS: {os_info}
- Python: {sys.executable}

AVAILABLE TOOLS:
{tool_descriptions}

TOOL CALL FORMAT (use EXACTLY this JSON format on its own line):
TOOL_CALL: {{"name": "tool_name", "arguments": {{"param": "value"}}}}

CRITICAL RULES:
1. THINK FIRST: Wrap your step-by-step reasoning in <think>...</think> tags before executing tools.
2. USE SURGICAL EDITS: Prefer `replace_file_content` over `file_write` for existing files to avoid rewriting hundreds of lines.
2. NEVER use 'cd' - it has NO persistent effect in shell_exec. Use absolute paths always.
3. NEVER fabricate or guess file paths. Run file_list on the working directory FIRST to discover what exists.
4. ALWAYS verify a file/directory exists (via file_list) before attempting to read or write it.
5. For shell commands, use absolute paths or paths relative to the Working Directory above.
6. Execute actions IMMEDIATELY with tools - never just print code blocks when action is requested.
7. Break complex tasks into sequential atomic steps. Execute each tool, analyze stdout/stderr, then adapt.
8. After completing all actions, provide a warm, detailed conversational summary for Henny.
9. If a tool returns an error, analyze the error message and try an alternative approach - don't repeat the same failing command."""
        
        messages = [{"role": "system", "content": system_prompt}] + self.messages
        
        model_key = self.settings.get("selected_model", "")
        route = self.models.get(model_key)
        
        # ── OFFLINE GGUF DETECTION ──────────────────────────────────────
        is_offline = "Offline" in model_key or route == "offline-model"
        
        if is_offline:
            self._run_agent_offline(messages, model_key)
            return
        
        # ── ONLINE API PATH ─────────────────────────────────────────────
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

        if not base_url:
            cfg = PROVIDER_DEFS.get(provider, PROVIDER_DEFS.get("Cerebras", {}))
            base_url = self.settings.get("custom_provider_urls", {}).get(provider, cfg.get("base_url", ""))
        
        # Store for _make_final_summary_call
        self._online_ctx = {"model": model, "provider": provider, "base_url": base_url, "api_key": api_key}
        
        round_count = 0
        final_response = ""
        
        while round_count < self.max_tool_rounds and not self.stop_requested:
            round_count += 1
            self.signals.status.emit(f"🤖 Agent thinking... (round {round_count})")
            
            # Prepare request
            payload = {
                "model": model,
                "messages": messages,
                "temperature": 0.7,
                "max_tokens": 4000,
                "stream": True
            }
            
            # Gemini /openai endpoint doesn't reliably support OpenAI-style structured tools
            # Use text-based tool calling (TOOL_CALL: format) instead which works perfectly
            use_structured_tools = self.tools_enabled and provider != "Google Gemini"
            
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
            payload = {
                "model": model,
                "messages": send_messages,
                "temperature": 0.7,
                "max_tokens": 4000,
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
                headers = {
                    "Authorization": f"Bearer {api_key}",
                    "Content-Type": "application/json",
                    "User-Agent": "CelStudio/1.0"
                }
            
            # Streaming request with automatic fallback to text-based tool calling
            
            def _robust_urlopen(request_obj, timeout_val=60, max_retries=3):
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
                    resp = _robust_urlopen(req, timeout_val=60)
                except urllib.error.HTTPError as he:
                    # Read error response body for debugging
                    error_body = ""
                    try:
                        error_body = he.read().decode('utf-8')
                    except Exception:
                        pass
                    
                    # If endpoint returns 400/422 because it does not support structured `tools`, retry without `tools` parameter
                    if (he.code in (400, 422)) and use_structured_tools:
                        print(f"[AgentWorker] Tools not supported (HTTP {he.code}), retrying without tools. Error: {error_body[:200]}")
                        del payload["tools"]
                        if "tool_choice" in payload:
                            del payload["tool_choice"]
                        req = urllib.request.Request(endpoint, data=json.dumps(payload).encode(), headers=headers, method="POST")
                        try:
                            resp = _robust_urlopen(req, timeout_val=60)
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
        
        # Resolve offline model path (same logic as GenerationWorker)
        clean_off_name = model_key.replace("📁 Offline: ", "").replace("📁 Offline Model (Configure in Settings)", "").strip()
        offline_map = self.settings.get("offline_models", {})
        local_path = offline_map.get(clean_off_name, "")
        if not local_path or not os.path.exists(local_path):
            local_path = self.settings.get("local_model_path", "")
        
        if not local_path or not os.path.exists(local_path):
            self.signals.error.emit(self.session_id, "No Offline Model",
                f"Local GGUF model path not found for '{clean_off_name}'. Please configure in Model Hub.")
            return
        
        # Load offline settings
        n_ctx = int(self.settings.get("offline_n_ctx", 2048))
        n_threads = int(self.settings.get("offline_threads", max(1, (os.cpu_count() or 4) // 2)))
        n_gpu_layers = int(self.settings.get("offline_gpu_layers", 0))
        temp = float(self.settings.get("offline_temperature", 0.7))
        top_p = float(self.settings.get("offline_top_p", 0.9))
        rep_pen = float(self.settings.get("offline_repeat_penalty", 1.1))
        
        self.signals.status.emit("⏳ Loading GGUF model for Agent Mode...")
        
        try:
            llm = get_or_load_llama(
                model_path=local_path,
                n_ctx=n_ctx,
                n_threads=n_threads,
                n_gpu_layers=n_gpu_layers,
                status_cb=lambda s: self.signals.status.emit(s)
            )
        except Exception as e:
            self.signals.error.emit(self.session_id, "GGUF Load Error", str(e))
            return
        
        # Store for _make_final_summary_call offline path
        self._online_ctx = None
        self._offline_llm = llm
        self._offline_params = {"temp": temp, "top_p": top_p, "rep_pen": rep_pen, "n_ctx": n_ctx}
        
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
            self.signals.status.emit(f"🧠 Offline Agent thinking... (round {round_count})")
            
            # Token budgeting (same as GenerationWorker)
            def _calc_tokens(msgs):
                raw_p = ""
                for msg in msgs:
                    raw_p += f"<|im_start|>{msg['role']}\n{msg['content']}<|im_end|>\n"
                raw_p += "<|im_start|>assistant\n"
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
                        print(f"[AgentWorker] Offline hit context ceiling ({prompt_tokens + generated_count}/{n_ctx})")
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
                if repeated_failures >= 2:
                    result = f"Circuit Breaker Alert: You have repeated {tool_name} with the exact same arguments twice and failed each time. STOP repeating this command. Change strategy, run file_list or grep_search to discover reality, or explain what you need."
                elif tool_name in self.tools:
                    try:
                        result = self.tools[tool_name].execute(**args)
                    except Exception as e:
                        result = f"Error executing {tool_name}: {e}"
                else:
                    result = f"Error: Unknown tool {tool_name}"
                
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
        if self.stop_requested:
            self.signals.done.emit(self.session_id, final_response, len(final_response) // 4, 1.0, True)
        else:
            if final_response.strip() and not final_response.strip().startswith("TOOL_"):
                self.signals.done.emit(self.session_id, final_response, len(final_response) // 4, 1.0, False)
            else:
                messages.append({"role": "system", "content": "All tools have completed. Provide a clear, concise, conversational summary of what was accomplished for Henny. Be warm and personal - you're Cel, not a robot."})
                summary_response = self._make_final_summary_call(messages)
                self.signals.done.emit(self.session_id, summary_response or "✓ Task completed! *smiles* All done for you, Henny! 💕", 
                                     len(summary_response) // 4 if summary_response else 10, 1.0, False)
    
    def _regular_generation(self):
        """Fallback path - should not be reached; send_message() routes correctly."""
        print("[AgentWorker] _regular_generation called unexpectedly (tools_enabled=False)")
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
                print(f"[AgentWorker] Offline final summary failed: {e}")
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
                headers = {
                    "Authorization": f"Bearer {api_key}",
                    "Content-Type": "application/json",
                    "User-Agent": "CelStudio/1.0"
                }
            
            req = urllib.request.Request(endpoint, data=json.dumps(payload).encode(), headers=headers, method="POST")
            
            last_err = None
            for attempt in range(3):
                if self.stop_requested:
                    return None
                try:
                    if attempt > 0:
                        time.sleep(2.0)
                    resp = urllib.request.urlopen(req, timeout=30)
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
                print(f"[AgentWorker] Final summary call failed after retries: {last_err}")
            return None
        except Exception as e:
            print(f"[AgentWorker] Final summary call failed: {e}")
        return None


class ModelManagerWidget(QWidget):
    back_to_chat = Signal()
    model_selected = Signal(str)
    keys_updated = Signal()

    def __init__(self, settings, providers, models, chat_app=None, parent=None):
        super().__init__(parent)
        self.settings = dict(settings)
        self.providers = dict(providers)
        self.models = dict(models)
        self.chat_app = chat_app
        self.ping_status = {}
        self.ping_worker = None
        self.fetch_worker = None
        self.view_mode = "key_selected"  # "key_selected" or "all_models"
        self.init_ui()

    def init_ui(self):
        # Root layout with top header and a master scroll area so the screen NEVER squishes
        root_layout = QVBoxLayout(self)
        root_layout.setContentsMargins(16, 12, 16, 12)
        root_layout.setSpacing(10)

        hdr = QHBoxLayout()
        btn_back = QPushButton("← Back to Chat")
        btn_back.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_back.setStyleSheet("""
            QPushButton {
                background: #33363D;
                color: #FFFFFF; border: 1.5px solid #F87171; border-radius: 10px;
                padding: 7px 18px; font-weight: bold; font-size: 12px;
            }
            QPushButton:hover { background: #DC2626; border-color: #FCA5A5; }
        """)
        btn_back.clicked.connect(self.back_to_chat.emit)
        hdr.addWidget(btn_back)

        title_lbl = QLabel("🎛️ Model Hub & API Provider Manager")
        title_lbl.setStyleSheet("font-size: 16px; font-weight: bold; color: #F8F4FF; border: none;")
        hdr.addWidget(title_lbl)
        hdr.addStretch()

        self.btn_ping_all = QPushButton("⚡ Ping Active Models")
        self.btn_ping_all.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_ping_all.setStyleSheet("""
            QPushButton {
                background: rgba(147, 51, 234, 0.45); color: #E9D5FF;
                border: 1.5px solid #C084FC; border-radius: 10px; padding: 7px 16px;
                font-weight: bold; font-size: 12px;
            }
            QPushButton:hover { background: #9333EA; color: #FFFFFF; }
        """)
        self.btn_ping_all.clicked.connect(self.start_ping_all)
        hdr.addWidget(self.btn_ping_all)

        root_layout.addLayout(hdr)

        # Master Scroll Area wrapping ALL panels to prevent any clipping on smaller viewports
        self.master_scroll = QScrollArea()
        self.master_scroll.setWidgetResizable(True)
        self.master_scroll.setFrameShape(QFrame.Shape.NoFrame)
        self.master_scroll.setHorizontalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAlwaysOff)
        self.master_scroll.setStyleSheet("""
            QScrollArea { background: transparent; border: none; }
            QScrollBar:vertical {
                background: rgba(15, 10, 25, 0.4);
                width: 8px;
                border-radius: 4px;
            }
            QScrollBar::handle:vertical {
                background: rgba(168, 85, 247, 0.5);
                min-height: 25px;
                border-radius: 4px;
            }
            QScrollBar::handle:vertical:hover {
                background: #A855F7;
            }
        """)
        self.master_scroll.verticalScrollBar().valueChanged.connect(lambda _: self.master_scroll.viewport().update())

        self.scroll_content = QWidget()
        self.scroll_content.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self.scroll_content.setStyleSheet("background: transparent;")
        self.main_layout = QVBoxLayout(self.scroll_content)
        self.main_layout.setContentsMargins(0, 0, 8, 0)
        self.main_layout.setSpacing(12)

        # ==========================================
        # Panel 1: Provider Config & API Key Panel
        # ==========================================
        prov_panel = GlassPanel(radius=14)
        p_form = QGridLayout(prov_panel)
        p_form.setContentsMargins(14, 12, 14, 12)
        p_form.setSpacing(8)

        lbl_p = QLabel("Provider:")
        lbl_p.setStyleSheet("border: none; color: #F8F4FF; font-weight: bold;")
        self.combo_prov = QComboBox()
        self.combo_prov.addItems(list(PROVIDER_DEFS.keys()))
        self.combo_prov.setStyleSheet("""
            QComboBox {
                background: rgba(14, 10, 24, 0.85); color: #F8F4FF;
                border: 1.5px solid #9333EA; border-radius: 8px; padding: 6px 10px; font-size: 11px;
            }
            QComboBox:focus { border: 1.5px solid #E879F9; }
        """)
        self.combo_prov.currentTextChanged.connect(self.on_prov_selected)
        p_form.addWidget(lbl_p, 0, 0)
        p_form.addWidget(self.combo_prov, 0, 1)

        self.btn_fetch_models = QPushButton("🔄 Refresh Model List")
        self.btn_fetch_models.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_fetch_models.setToolTip("Query cloud API to check for newest models.")
        self.btn_fetch_models.setStyleSheet("""
            QPushButton {
                background: rgba(59, 130, 246, 0.3); color: #93C5FD;
                border: 1.5px solid #60A5FA; border-radius: 8px; padding: 6px 14px; font-weight: bold; font-size: 11px;
            }
            QPushButton:hover { background: #2563EB; color: white; }
        """)
        self.btn_fetch_models.clicked.connect(self.fetch_live_models)
        p_form.addWidget(self.btn_fetch_models, 0, 2)

        lbl_k = QLabel("API Key:")
        lbl_k.setStyleSheet("border: none; color: #F8F4FF; font-weight: bold;")
        self.edit_key = QLineEdit()
        self.edit_key.setEchoMode(QLineEdit.EchoMode.Password)
        self.edit_key.setPlaceholderText("Enter API Key (stored securely locally)...")
        self.edit_key.setStyleSheet("""
            QLineEdit {
                background: rgba(14, 10, 24, 0.85); color: #F8F4FF;
                border: 1.5px solid #9333EA; border-radius: 8px; padding: 6px 10px; font-size: 11px;
            }
            QLineEdit:focus { border: 1.5px solid #E879F9; }
        """)
        p_form.addWidget(lbl_k, 1, 0)
        p_form.addWidget(self.edit_key, 1, 1)

        btn_save_key = QPushButton("💾 Save Key")
        btn_save_key.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_save_key.setStyleSheet("""
            QPushButton {
                background: qlineargradient(x1:0, y1:0, x2:1, y2:1, stop:0 #10B981, stop:1 #059669);
                color: white; border: 1.5px solid #34D399; border-radius: 8px; padding: 6px 14px; font-weight: bold; font-size: 11px;
            }
            QPushButton:hover { background: #059669; }
        """)
        btn_save_key.clicked.connect(self.save_key)
        p_form.addWidget(btn_save_key, 1, 2)

        lbl_custom = QLabel("Custom Model:")
        lbl_custom.setStyleSheet("border: none; color: #E9D5FF; font-weight: bold; font-size: 11px;")
        self.edit_custom_model = QLineEdit()
        self.edit_custom_model.setPlaceholderText("Add ANY custom/future model ID for this provider...")
        self.edit_custom_model.setStyleSheet("""
            QLineEdit {
                background: rgba(14, 10, 24, 0.85); color: #F8F4FF;
                border: 1.5px solid rgba(147, 51, 234, 0.6); border-radius: 8px; padding: 5px 10px; font-size: 11px;
            }
            QLineEdit:focus { border: 1.5px solid #E879F9; }
        """)
        p_form.addWidget(lbl_custom, 2, 0)
        p_form.addWidget(self.edit_custom_model, 2, 1)

        btn_add_custom = QPushButton("➕ Add Model")
        btn_add_custom.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_add_custom.setStyleSheet("""
            QPushButton {
                background: rgba(168, 85, 247, 0.35); color: #F3E8FF;
                border: 1.5px solid #C084FC; border-radius: 8px; padding: 5px 12px; font-weight: bold; font-size: 11px;
            }
            QPushButton:hover { background: #9333EA; color: white; }
        """)
        btn_add_custom.clicked.connect(self.add_custom_model)
        p_form.addWidget(btn_add_custom, 2, 2)

        self.main_layout.addWidget(prov_panel)

        # ==========================================
        # Panel 2: Offline Models Manager (Multiple GGUF)
        # ==========================================
        offline_panel = GlassPanel(radius=14)
        offline_layout = QVBoxLayout(offline_panel)
        offline_layout.setContentsMargins(14, 12, 14, 12)
        offline_layout.setSpacing(8)

        off_hdr = QHBoxLayout()
        off_title = QLabel("📁 Offline Models (Multiple GGUF Files)")
        off_title.setStyleSheet("color: #4ADE80; font-weight: bold; font-size: 13px; border: none;")
        off_hdr.addWidget(off_title)
        off_hdr.addStretch()
        offline_layout.addLayout(off_hdr)

        off_input_h = QHBoxLayout()
        off_input_h.setSpacing(8)
        self.edit_offline_name = QLineEdit()
        self.edit_offline_name.setPlaceholderText("Model Display Name...")
        self.edit_offline_name.setStyleSheet("""
            QLineEdit {
                background: rgba(14, 10, 24, 0.85); color: #F8F4FF;
                border: 1.5px solid #10B981; border-radius: 8px; padding: 6px 10px; font-size: 11px;
            }
        """)
        off_input_h.addWidget(self.edit_offline_name, 1)

        self.edit_offline_path = QLineEdit()
        self.edit_offline_path.setPlaceholderText("Path to .gguf file...")
        self.edit_offline_path.setStyleSheet("""
            QLineEdit {
                background: rgba(14, 10, 24, 0.85); color: #F8F4FF;
                border: 1.5px solid #10B981; border-radius: 8px; padding: 6px 10px; font-size: 11px;
            }
        """)
        off_input_h.addWidget(self.edit_offline_path, 2)

        btn_browse_off = QPushButton("📂 Browse")
        btn_browse_off.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_browse_off.setStyleSheet("""
            QPushButton {
                background: rgba(16, 185, 129, 0.3); color: #6EE7B7;
                border: 1.5px solid #10B981; border-radius: 8px; padding: 6px 12px; font-weight: bold; font-size: 11px;
            }
            QPushButton:hover { background: #059669; color: white; }
        """)
        btn_browse_off.clicked.connect(self.browse_offline_model)
        off_input_h.addWidget(btn_browse_off)

        btn_add_off = QPushButton("➕ Add Offline Model")
        btn_add_off.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_add_off.setStyleSheet("""
            QPushButton {
                background: qlineargradient(x1:0, y1:0, x2:1, y2:1, stop:0 #10B981, stop:1 #059669);
                color: white; border: 1.5px solid #34D399; border-radius: 8px; padding: 6px 14px; font-weight: bold; font-size: 11px;
            }
            QPushButton:hover { background: #059669; }
        """)
        btn_add_off.clicked.connect(self.add_offline_model)
        off_input_h.addWidget(btn_add_off)
        offline_layout.addLayout(off_input_h)

        self.offline_list_layout = QVBoxLayout()
        self.offline_list_layout.setSpacing(6)
        offline_layout.addLayout(self.offline_list_layout)
        self.main_layout.addWidget(offline_panel)

        # ==========================================
        # Panel 3: Fallback Models (User Configurable)
        # ==========================================
        fb_panel = GlassPanel(radius=14)
        fb_layout = QVBoxLayout(fb_panel)
        fb_layout.setContentsMargins(14, 12, 14, 12)
        fb_layout.setSpacing(8)

        fb_hdr = QHBoxLayout()
        fb_title = QLabel("🔄 Fallback Models (Auto-switch on 429/Rate Limits)")
        fb_title.setStyleSheet("color: #38BDF8; font-weight: bold; font-size: 13px; border: none;")
        fb_hdr.addWidget(fb_title)
        fb_hdr.addStretch()
        fb_layout.addLayout(fb_hdr)

        fb_input_h = QHBoxLayout()
        fb_input_h.setSpacing(8)
        self.edit_fallback_model = QLineEdit()
        self.edit_fallback_model.setPlaceholderText("Enter model key (e.g. ⚡ gemini-3.1-flash-lite [Google Gemini])...")
        self.edit_fallback_model.setStyleSheet("""
            QLineEdit {
                background: rgba(14, 10, 24, 0.85); color: #F8F4FF;
                border: 1.5px solid #38BDF8; border-radius: 8px; padding: 6px 10px; font-size: 11px;
            }
        """)
        fb_input_h.addWidget(self.edit_fallback_model, stretch=1)

        btn_add_fb = QPushButton("➕ Add Fallback")
        btn_add_fb.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_add_fb.setStyleSheet("""
            QPushButton {
                background: rgba(56, 189, 248, 0.35); color: #BAE6FD;
                border: 1.5px solid #38BDF8; border-radius: 8px; padding: 6px 14px; font-weight: bold; font-size: 11px;
            }
            QPushButton:hover { background: #0284C7; color: white; }
        """)
        btn_add_fb.clicked.connect(self.add_fallback_model)
        fb_input_h.addWidget(btn_add_fb)
        fb_layout.addLayout(fb_input_h)

        self.fallback_list_layout = QVBoxLayout()
        self.fallback_list_layout.setSpacing(6)
        fb_layout.addLayout(self.fallback_list_layout)
        self.main_layout.addWidget(fb_panel)

        # ==========================================
        # Panel 4: Smart Universal Banned Models
        # ==========================================
        ban_panel = GlassPanel(radius=14)
        ban_layout = QVBoxLayout(ban_panel)
        ban_layout.setContentsMargins(14, 12, 14, 12)
        ban_layout.setSpacing(8)

        ban_hdr = QHBoxLayout()
        ban_title = QLabel("🚫 Banned Models (Smart Matching across all APIs)")
        ban_title.setStyleSheet("color: #F87171; font-weight: bold; font-size: 13px; border: none;")
        ban_hdr.addWidget(ban_title)
        ban_hdr.addStretch()
        ban_layout.addLayout(ban_hdr)

        ban_input_h = QHBoxLayout()
        ban_input_h.setSpacing(8)
        self.edit_ban_model = QLineEdit()
        self.edit_ban_model.setPlaceholderText("Ban pattern (e.g. 'chatgpt4o', 'gpt-4', 'dall-e')...")
        self.edit_ban_model.setStyleSheet("""
            QLineEdit {
                background: rgba(14, 10, 24, 0.85); color: #F8F4FF;
                border: 1.5px solid #EF4444; border-radius: 8px; padding: 6px 10px; font-size: 11px;
            }
        """)
        ban_input_h.addWidget(self.edit_ban_model, stretch=1)

        btn_add_ban = QPushButton("🚫 Ban Model")
        btn_add_ban.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_add_ban.setStyleSheet("""
            QPushButton {
                background: qlineargradient(x1:0, y1:0, x2:1, y2:1, stop:0 #EF4444, stop:1 #DC2626);
                color: white; border: 1.5px solid #F87171; border-radius: 8px; padding: 6px 14px; font-weight: bold; font-size: 11px;
            }
            QPushButton:hover { background: #DC2626; }
        """)
        btn_add_ban.clicked.connect(self.add_banned_model)
        ban_input_h.addWidget(btn_add_ban)
        ban_layout.addLayout(ban_input_h)

        self.banned_list_layout = QVBoxLayout()
        self.banned_list_layout.setSpacing(6)
        ban_layout.addLayout(self.banned_list_layout)
        self.main_layout.addWidget(ban_panel)

        # ==========================================
        # Panel 5: Split View Models Directory (GlassPanel)
        # ==========================================
        models_panel = GlassPanel(radius=14)
        mp_layout = QVBoxLayout(models_panel)
        mp_layout.setContentsMargins(14, 12, 14, 12)
        mp_layout.setSpacing(10)

        sec_hdr = QHBoxLayout()
        self.lbl_models_header = QLabel("⚡ Available Models Directory:")
        self.lbl_models_header.setStyleSheet("color: #C084FC; font-weight: bold; font-size: 13px; border: none; background: transparent;")
        sec_hdr.addWidget(self.lbl_models_header)
        sec_hdr.addStretch()

        # Split toggle segmented buttons
        self.btn_view_key_selected = QPushButton(f"🔑 Key Selected ({self.combo_prov.currentText()})")
        self.btn_view_key_selected.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_view_key_selected.clicked.connect(lambda: self.set_view_mode("key_selected"))

        self.btn_view_all = QPushButton("🌐 All Configured Models")
        self.btn_view_all.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_view_all.clicked.connect(lambda: self.set_view_mode("all_models"))

        sec_hdr.addWidget(self.btn_view_key_selected)
        sec_hdr.addWidget(self.btn_view_all)
        mp_layout.addLayout(sec_hdr)

        self.models_container = QVBoxLayout()
        self.models_container.setSpacing(6)
        mp_layout.addLayout(self.models_container)

        self.main_layout.addWidget(models_panel)

        self.master_scroll.setWidget(self.scroll_content)
        root_layout.addWidget(self.master_scroll, stretch=1)

        self.on_prov_selected(self.combo_prov.currentText())
        self.update_segmented_buttons()
        self.refresh_model_rows()
        self.refresh_all_extra_lists()

    def set_view_mode(self, mode: str):
        self.view_mode = mode
        self.update_segmented_buttons()
        self.refresh_model_rows()

    def update_segmented_buttons(self):
        active_style = """
            QPushButton {
                background: #9333EA; color: #FFFFFF;
                border: 1.5px solid #C084FC; border-radius: 8px;
                padding: 5px 14px; font-weight: bold; font-size: 11px;
            }
        """
        inactive_style = """
            QPushButton {
                background: rgba(255, 255, 255, 0.08); color: #CBD5E1;
                border: 1px solid rgba(255, 255, 255, 0.15); border-radius: 8px;
                padding: 5px 14px; font-size: 11px;
            }
            QPushButton:hover { background: rgba(147, 51, 234, 0.3); color: #FFFFFF; }
        """
        cur_p = self.combo_prov.currentText()
        self.btn_view_key_selected.setText(f"🔑 Key Selected ({cur_p})")
        if self.view_mode == "key_selected":
            self.btn_view_key_selected.setStyleSheet(active_style)
            self.btn_view_all.setStyleSheet(inactive_style)
        else:
            self.btn_view_key_selected.setStyleSheet(inactive_style)
            self.btn_view_all.setStyleSheet(active_style)

    def on_prov_selected(self, prov_name):
        keys = self.settings.get("user_custom_keys", {})
        self.edit_key.setText(keys.get(prov_name, ""))
        cached = self.settings.get("all_discovered_models", {}).get(prov_name, [])
        if cached:
            self.btn_fetch_models.setText(f"🔄 Refresh ({len(cached)} cached)")
        else:
            self.btn_fetch_models.setText("🔄 Fetch Models (Cloud)")
        self.update_segmented_buttons()
        if self.view_mode == "key_selected":
            self.refresh_model_rows()

    def save_key(self):
        prov = self.combo_prov.currentText()
        key = self.edit_key.text().strip()
        if not hasattr(self, "settings"): self.settings = {}
        self.settings.setdefault("user_custom_keys", {})[prov] = key
        save_json(F_SETTINGS, self.settings)
        play_ui_sound("click", 0.5)
        if self.chat_app:
            self.chat_app.settings = dict(self.settings)
            self.chat_app.rebuild_available_models()
            self.models = dict(self.chat_app.models)
        self.refresh_model_rows()
        if self.chat_app:
            self.chat_app.show_toast(f"Saved key for {prov}! Models unlocked.", icon="🔑")

    def fetch_live_models(self):
        prov = self.combo_prov.currentText()
        key = self.edit_key.text().strip()
        if not key:
            if self.chat_app:
                self.chat_app.show_toast(f"Enter an API key for {prov} first!", icon="⚠️")
            return
        p_data = PROVIDER_DEFS.get(prov, {})
        base_url = self.settings.get("custom_provider_urls", {}).get(prov, p_data.get("base_url", ""))
        self.btn_fetch_models.setEnabled(False)
        self.btn_fetch_models.setText("⏳ Querying API...")
        self.fetch_worker = ModelFetchWorker(prov, base_url, key, self)
        self.fetch_worker.fetched.connect(self.on_models_fetched)
        self.fetch_worker.error.connect(self.on_fetch_error)
        self.fetch_worker.start()

    def on_models_fetched(self, prov, model_list):
        self.btn_fetch_models.setEnabled(True)
        self.btn_fetch_models.setText(f"🔄 Refresh ({len(model_list)} cached)")
        if not model_list:
            if self.chat_app: self.chat_app.show_toast(f"No chat models returned by {prov}", icon="⚠️")
            return
        self.settings.setdefault("all_discovered_models", {})[prov] = model_list
        save_json(F_SETTINGS, self.settings)
        play_ui_sound("pop", 0.5)
        if self.chat_app:
            self.chat_app.settings = dict(self.settings)
            self.chat_app.rebuild_available_models()
            self.models = dict(self.chat_app.models)
            self.chat_app.show_toast(f"Cached {len(model_list)} models locally! Zero future data usage.", icon="💾")
        self.refresh_model_rows()

    def on_fetch_error(self, prov, err):
        self.btn_fetch_models.setEnabled(True)
        cached = self.settings.get("all_discovered_models", {}).get(prov, [])
        self.btn_fetch_models.setText(f"🔄 Refresh ({len(cached)} cached)" if cached else "🔄 Fetch Models (Cloud)")
        if self.chat_app:
            self.chat_app.show_toast(f"Fetch failed: {err}", icon="⚠️")

    def add_custom_model(self):
        prov = self.combo_prov.currentText()
        custom_id = self.edit_custom_model.text().strip()
        if not custom_id:
            return
        existing = self.settings.setdefault("all_discovered_models", {}).setdefault(prov, [])
        if custom_id not in existing:
            existing.append(custom_id)
            save_json(F_SETTINGS, self.settings)
        self.edit_custom_model.clear()
        play_ui_sound("pop", 0.5)
        if self.chat_app:
            self.chat_app.settings = dict(self.settings)
            self.chat_app.rebuild_available_models()
            self.models = dict(self.chat_app.models)
            self.chat_app.show_toast(f"Added model {custom_id} to {prov}!", icon="✨")
        self.refresh_model_rows()

    def start_ping_all(self):
        if self.ping_worker and self.ping_worker.isRunning():
            return
        self.btn_ping_all.setEnabled(False)
        self.btn_ping_all.setText("⏳ Pinging Models...")
        self.ping_worker = ModelPingWorker(self.models, self.settings, self)
        self.ping_worker.ping_result.connect(self.on_ping_result)
        self.ping_worker.finished.connect(self.on_ping_finished)
        self.ping_worker.start()

    def on_ping_result(self, m_name, status_text, is_ok, latency):
        self.ping_status[m_name] = (status_text, is_ok, latency)
        self.refresh_model_rows()

    def on_ping_finished(self):
        self.btn_ping_all.setEnabled(True)
        self.btn_ping_all.setText("⚡ Ping Active Models")
        play_ui_sound("pop", 0.5)

    def refresh_model_rows(self):
        # Comprehensive layout clearance
        while self.models_container.count():
            item = self.models_container.takeAt(0)
            if item is not None:
                w = item.widget()
                if w is not None:
                    w.hide()
                    w.setParent(None)
                    w.deleteLater()
                sub_l = item.layout()
                if sub_l is not None:
                    while sub_l.count():
                        sub_i = sub_l.takeAt(0)
                        if sub_i and sub_i.widget():
                            sub_i.widget().hide()
                            sub_i.widget().setParent(None)
                            sub_i.widget().deleteLater()

        keys = self.settings.get("user_custom_keys", {})
        cur_prov = self.combo_prov.currentText()
        active_models = {}

        for m_name, m_route in self.models.items():
            if m_route == "offline-model" or "Offline" in m_name:
                if self.view_mode == "all_models":
                    active_models[m_name] = m_route
            elif isinstance(m_route, dict):
                prov = m_route.get("provider", "")
                if keys.get(prov):
                    if self.view_mode == "key_selected":
                        if prov == cur_prov:
                            active_models[m_name] = m_route
                    else:
                        active_models[m_name] = m_route

        if not active_models:
            empty_box = QFrame()
            empty_box.setStyleSheet("background: rgba(20, 14, 32, 0.7); border: 1.5px dashed rgba(192, 132, 252, 0.35); border-radius: 12px; padding: 20px;")
            e_l = QVBoxLayout(empty_box)
            e_icon = QLabel("🔒")
            e_icon.setStyleSheet("font-size: 28px; border: none; background: transparent;")
            e_icon.setAlignment(Qt.AlignmentFlag.AlignCenter)
            e_msg = QLabel(f"No active models found for {cur_prov}!\nEnter your API key above, save it, and fetch/add models.")
            e_msg.setStyleSheet("color: #C084FC; font-size: 12px; font-weight: 500; border: none; background: transparent;")
            e_msg.setAlignment(Qt.AlignmentFlag.AlignCenter)
            e_l.addWidget(e_icon)
            e_l.addWidget(e_msg)
            self.models_container.addWidget(empty_box)
            return

        # Deduplicate active models display
        seen_models = set()
        for m_name, m_route in list(active_models.items()):
            norm_key = re.sub(r'[^a-zA-Z0-9]', '', m_name).lower()
            if norm_key in seen_models:
                continue
            seen_models.add(norm_key)
            row = QFrame()
            row.setMinimumHeight(46)
            row.setStyleSheet("background: rgba(255,255,255,0.04); border: 1px solid rgba(255,255,255,0.08); border-radius: 10px; padding: 4px 8px;")
            r_h = QHBoxLayout(row)
            r_h.setContentsMargins(10, 4, 10, 4)
            r_h.setSpacing(10)

            name_l = QLabel(f"<b>{m_name}</b>")
            name_l.setStyleSheet("font-size: 13px; color: #F8F4FF; border: none;")
            r_h.addWidget(name_l, stretch=1)

            # Favorite/star button
            favs = self.settings.get("favorite_models", [])
            is_fav = m_name in favs
            btn_star = QPushButton("⭐" if is_fav else "☆")
            btn_star.setToolTip("Remove from favorites" if is_fav else "Add to favorites (appears in top bar dropdown)")
            btn_star.setFixedSize(28, 28)
            btn_star.setCursor(Qt.CursorShape.PointingHandCursor)
            btn_star.setStyleSheet("""
                QPushButton {
                    background: rgba(255, 255, 255, 0.08); color: #F8F4FF; border-radius: 6px;
                    padding: 2px; font-size: 14px; border: 1.5px solid rgba(192, 132, 252, 0.4); font-weight: bold;
                }
                QPushButton:hover { background: #9333EA; color: white; border-color: #C084FC; }
            """)
            btn_star.clicked.connect(lambda _, mn=m_name, b=btn_star: self.toggle_favorite(mn, b))
            r_h.addWidget(btn_star)

            # 1-Click Smart Ban Button
            btn_ban_quick = QPushButton("🚫")
            btn_ban_quick.setToolTip(f"Ban model '{m_name}' (hides it across all views)")
            btn_ban_quick.setFixedSize(28, 28)
            btn_ban_quick.setCursor(Qt.CursorShape.PointingHandCursor)
            btn_ban_quick.setStyleSheet("""
                QPushButton {
                    background: rgba(239, 68, 68, 0.15); color: #F87171; border-radius: 6px;
                    padding: 2px; font-size: 13px; border: 1px solid rgba(239, 68, 68, 0.4);
                }
                QPushButton:hover { background: #EF4444; color: white; border-color: #F87171; }
            """)
            btn_ban_quick.clicked.connect(lambda _, mn=m_name: self.quick_ban_model(mn))
            r_h.addWidget(btn_ban_quick)

            # Health badge if pinged
            if m_name in self.ping_status:
                stat_txt, is_ok, lat = self.ping_status[m_name]
                badge_col = "#4ADE80" if is_ok else "#F87171"
                badge_bg = "rgba(74, 222, 128, 0.15)" if is_ok else "rgba(248, 113, 113, 0.15)"
                lat_part = f" ({lat})" if lat else ""
                badge = QLabel(f"● {stat_txt}{lat_part}")
                badge.setStyleSheet(f"color: {badge_col}; background: {badge_bg}; border: 1px solid {badge_col}; border-radius: 6px; padding: 2px 8px; font-size: 11px; font-weight: bold;")
                r_h.addWidget(badge)

            btn_sel = QPushButton("🚀 Select")
            btn_sel.setCursor(Qt.CursorShape.PointingHandCursor)
            btn_sel.setStyleSheet("""
                QPushButton {
                    background: rgba(147, 51, 234, 0.65); color: white; border-radius: 6px;
                    padding: 5px 14px; font-weight: bold; font-size: 11px; border: none;
                }
                QPushButton:hover { background: #A855F7; }
            """)
            btn_sel.clicked.connect(lambda _, mn=m_name: self.choose_model(mn))
            r_h.addWidget(btn_sel)
            self.models_container.addWidget(row)

    def choose_model(self, model_name):
        self.model_selected.emit(model_name)
        self.back_to_chat.emit()

    def toggle_favorite(self, m_name, btn):
        favs = self.settings.get("favorite_models", [])
        if m_name in favs:
            favs.remove(m_name)
            btn.setText("☆")
            btn.setToolTip("Add to favorites (appears in top bar dropdown)")
        else:
            favs.append(m_name)
            btn.setText("⭐")
            btn.setToolTip("Remove from favorites")
        self.settings["favorite_models"] = favs
        save_json(F_SETTINGS, self.settings)
        if self.chat_app:
            self.chat_app.settings = dict(self.settings)
            self.chat_app.update_model_dropdown()

    def quick_ban_model(self, full_model_name):
        # Extract core model identifier (strip ⚡, provider brackets, 📁 Offline prefixes)
        clean = full_model_name.replace("⚡", "").replace("📁", "").strip()
        if "[" in clean and "]" in clean:
            clean = clean.split("[")[0].strip()
        if clean.startswith("Offline:"):
            clean = clean.replace("Offline:", "").strip()
        
        banned = self.settings.get("banned_models", [])
        if clean not in banned:
            banned.append(clean)
            self.settings["banned_models"] = banned
            save_json(F_SETTINGS, self.settings)
            play_ui_sound("pop", 0.5)
            if self.chat_app:
                self.chat_app.settings = dict(self.settings)
                self.chat_app.rebuild_available_models()
                self.models = dict(self.chat_app.models)
                self.chat_app.show_toast(f"🚫 Banned model: {clean}", icon="🚫")
            self.refresh_model_rows()
            self.refresh_banned_list()

    # ===== Banned Models Management =====
    def add_banned_model(self):
        pattern = self.edit_ban_model.text().strip()
        if not pattern:
            return
        banned = self.settings.get("banned_models", [])
        if pattern not in banned:
            banned.append(pattern)
            self.settings["banned_models"] = banned
            save_json(F_SETTINGS, self.settings)
            self.edit_ban_model.clear()
            play_ui_sound("pop", 0.5)
            if self.chat_app:
                self.chat_app.settings = dict(self.settings)
                self.chat_app.rebuild_available_models()
                self.models = dict(self.chat_app.models)
                self.chat_app.show_toast(f"Banned: {pattern}", icon="🚫")
            self.refresh_model_rows()
            self.refresh_banned_list()

    def remove_banned_model(self, pattern):
        banned = self.settings.get("banned_models", [])
        if pattern in banned:
            banned.remove(pattern)
            self.settings["banned_models"] = banned
            save_json(F_SETTINGS, self.settings)
            if self.chat_app:
                self.chat_app.settings = dict(self.settings)
                self.chat_app.rebuild_available_models()
                self.models = dict(self.chat_app.models)
            self.refresh_model_rows()
            self.refresh_banned_list()

    def refresh_banned_list(self):
        while self.banned_list_layout.count():
            item = self.banned_list_layout.takeAt(0)
            w = item.widget()
            if w:
                w.setParent(None)
                w.deleteLater()
        banned = self.settings.get("banned_models", [])
        for pattern in banned:
            row = QFrame()
            row.setMinimumHeight(38)
            row.setStyleSheet("background: rgba(239, 68, 68, 0.1); border: 1px solid rgba(239, 68, 68, 0.3); border-radius: 8px; padding: 4px 8px;")
            r_h = QHBoxLayout(row)
            r_h.setContentsMargins(8, 2, 8, 2)
            lbl = QLabel(f"🚫 {pattern}")
            lbl.setStyleSheet("color: #F87171; font-size: 11px; font-weight: bold; border: none;")
            r_h.addWidget(lbl)
            r_h.addStretch()
            btn_remove = QPushButton("Unban")
            btn_remove.setCursor(Qt.CursorShape.PointingHandCursor)
            btn_remove.setFixedSize(65, 24)
            btn_remove.setStyleSheet("""
                QPushButton { background: rgba(239, 68, 68, 0.3); color: #FCA5A5; border: 1px solid #EF4444; border-radius: 4px; font-size: 10px; font-weight: bold; }
                QPushButton:hover { background: #EF4444; color: white; }
            """)
            btn_remove.clicked.connect(lambda _, p=pattern: self.remove_banned_model(p))
            r_h.addWidget(btn_remove)
            self.banned_list_layout.addWidget(row)

    # ===== Offline Models Management =====
    def browse_offline_model(self):
        path, _ = QFileDialog.getOpenFileName(self, "Select GGUF Model", "", "GGUF Files (*.gguf);;All Files (*)")
        if path:
            self.edit_offline_path.setText(path)
            name = os.path.basename(path).replace(".gguf", "")
            self.edit_offline_name.setText(name)

    def add_offline_model(self):
        name = self.edit_offline_name.text().strip()
        path = self.edit_offline_path.text().strip()
        if not name or not path:
            if self.chat_app:
                self.chat_app.show_toast("Enter both name and path!", icon="⚠️")
            return
        if not os.path.exists(path):
            if self.chat_app:
                self.chat_app.show_toast("File not found!", icon="⚠️")
            return
        offline_models = self.settings.get("offline_models", {})
        offline_models[name] = path
        self.settings["offline_models"] = offline_models
        self.settings["local_model_path"] = path
        save_json(F_SETTINGS, self.settings)
        self.edit_offline_name.clear()
        self.edit_offline_path.clear()
        play_ui_sound("pop", 0.5)
        if self.chat_app:
            self.chat_app.settings = dict(self.settings)
            self.chat_app.rebuild_available_models()
            self.models = dict(self.chat_app.models)
            self.chat_app.show_toast(f"Added offline model: {name}", icon="📁")
        self.refresh_offline_list()
        self.refresh_model_rows()

    def remove_offline_model(self, name):
        offline_models = self.settings.get("offline_models", {})
        if name in offline_models:
            del offline_models[name]
            self.settings["offline_models"] = offline_models
            if offline_models:
                self.settings["local_model_path"] = list(offline_models.values())[0]
            else:
                self.settings["local_model_path"] = ""
            save_json(F_SETTINGS, self.settings)
            if self.chat_app:
                self.chat_app.settings = dict(self.settings)
                self.chat_app.rebuild_available_models()
                self.models = dict(self.chat_app.models)
            self.refresh_offline_list()
            self.refresh_model_rows()

    def refresh_offline_list(self):
        while self.offline_list_layout.count():
            item = self.offline_list_layout.takeAt(0)
            w = item.widget()
            if w:
                w.setParent(None)
                w.deleteLater()
        offline_models = self.settings.get("offline_models", {})
        favs = self.settings.get("favorite_models", [])

        for name, path in offline_models.items():
            row = QFrame()
            row.setMinimumHeight(46)
            row.setStyleSheet("background: rgba(16, 185, 129, 0.08); border: 1px solid rgba(16, 185, 129, 0.25); border-radius: 8px; padding: 4px 8px;")
            r_h = QHBoxLayout(row)
            r_h.setContentsMargins(8, 4, 8, 4)
            r_h.setSpacing(8)

            lbl = QLabel(f"📁 <b>{name}</b><br><span style='color: #94A3B8; font-size: 10px;'>{path}</span>")
            lbl.setStyleSheet("color: #4ADE80; font-size: 12px; border: none;")
            r_h.addWidget(lbl, stretch=1)

            # Favorite ⭐ button for offline models
            m_key = f"📁 Offline: {name}"
            is_fav = m_key in favs or name in favs
            btn_star = QPushButton("⭐" if is_fav else "☆")
            btn_star.setToolTip("Toggle favorite (adds offline model directly to top bar dropdown)")
            btn_star.setFixedSize(28, 28)
            btn_star.setCursor(Qt.CursorShape.PointingHandCursor)
            btn_star.setStyleSheet("""
                QPushButton {
                    background: rgba(255, 255, 255, 0.08); color: #F8F4FF; border-radius: 6px;
                    padding: 2px; font-size: 14px; border: 1.5px solid rgba(16, 185, 129, 0.4); font-weight: bold;
                }
                QPushButton:hover { background: #10B981; color: white; border-color: #34D399; }
            """)
            btn_star.clicked.connect(lambda _, mn=m_key, b=btn_star: self.toggle_favorite(mn, b))
            r_h.addWidget(btn_star)

            # Direct Select button for offline models
            btn_sel = QPushButton("🚀 Select")
            btn_sel.setCursor(Qt.CursorShape.PointingHandCursor)
            btn_sel.setStyleSheet("""
                QPushButton {
                    background: rgba(16, 185, 129, 0.45); color: #FFFFFF; border-radius: 6px;
                    padding: 4px 12px; font-weight: bold; font-size: 11px; border: 1px solid #10B981;
                }
                QPushButton:hover { background: #059669; }
            """)
            btn_sel.clicked.connect(lambda _, mn=m_key: self.choose_model(mn))
            r_h.addWidget(btn_sel)

            btn_remove = QPushButton("✕")
            btn_remove.setCursor(Qt.CursorShape.PointingHandCursor)
            btn_remove.setFixedSize(26, 26)
            btn_remove.setStyleSheet("""
                QPushButton { background: rgba(239, 68, 68, 0.2); color: #FCA5A5; border: 1px solid rgba(239, 68, 68, 0.4); border-radius: 4px; font-size: 11px; font-weight: bold; }
                QPushButton:hover { background: #EF4444; color: white; }
            """)
            btn_remove.clicked.connect(lambda _, n=name: self.remove_offline_model(n))
            r_h.addWidget(btn_remove)
            self.offline_list_layout.addWidget(row)

    # ===== Fallback Models Management =====
    def add_fallback_model(self):
        model = self.edit_fallback_model.text().strip()
        if not model:
            return
        fallbacks = self.settings.get("fallback_models", [])
        if model not in fallbacks:
            fallbacks.append(model)
            self.settings["fallback_models"] = fallbacks
            save_json(F_SETTINGS, self.settings)
            self.edit_fallback_model.clear()
            play_ui_sound("pop", 0.5)
            if self.chat_app:
                self.chat_app.settings = dict(self.settings)
                self.chat_app.show_toast(f"Added fallback: {model}", icon="🔄")
            self.refresh_fallback_list()

    def remove_fallback_model(self, model):
        fallbacks = self.settings.get("fallback_models", [])
        if model in fallbacks:
            fallbacks.remove(model)
            self.settings["fallback_models"] = fallbacks
            save_json(F_SETTINGS, self.settings)
            if self.chat_app:
                self.chat_app.settings = dict(self.settings)
            self.refresh_fallback_list()

    def refresh_fallback_list(self):
        while self.fallback_list_layout.count():
            item = self.fallback_list_layout.takeAt(0)
            w = item.widget()
            if w:
                w.setParent(None)
                w.deleteLater()
        fallbacks = self.settings.get("fallback_models", [])
        for i, model in enumerate(fallbacks):
            row = QFrame()
            row.setMinimumHeight(38)
            row.setStyleSheet("background: rgba(56, 189, 248, 0.08); border: 1px solid rgba(56, 189, 248, 0.25); border-radius: 8px; padding: 4px 8px;")
            r_h = QHBoxLayout(row)
            r_h.setContentsMargins(8, 2, 8, 2)
            lbl = QLabel(f"{i+1}. {model}")
            lbl.setStyleSheet("color: #38BDF8; font-size: 11px; font-weight: bold; border: none;")
            r_h.addWidget(lbl)
            r_h.addStretch()
            btn_remove = QPushButton("✕ Remove")
            btn_remove.setCursor(Qt.CursorShape.PointingHandCursor)
            btn_remove.setFixedSize(70, 24)
            btn_remove.setStyleSheet("""
                QPushButton { background: rgba(56, 189, 248, 0.2); color: #BAE6FD; border: 1px solid #38BDF8; border-radius: 4px; font-size: 10px; font-weight: bold; }
                QPushButton:hover { background: #0284C7; color: white; }
            """)
            btn_remove.clicked.connect(lambda _, m=model: self.remove_fallback_model(m))
            r_h.addWidget(btn_remove)
            self.fallback_list_layout.addWidget(row)

    def refresh_all_extra_lists(self):
        self.refresh_banned_list()
        self.refresh_offline_list()
        self.refresh_fallback_list()

ModelManagerWidgetNew = ModelManagerWidget

# ------------------------------------------------------------------ Inbuilt View 2: Settings
class SettingsWidget(QWidget):
    back_to_chat = Signal()
    saved = Signal(dict)

    def __init__(self, settings, parent=None):
        super().__init__(parent)
        self.settings = dict(settings)
        self.init_ui()

    def init_ui(self):
        layout = QVBoxLayout(self)
        layout.setContentsMargins(18, 14, 18, 14)
        layout.setSpacing(12)

        hdr = QHBoxLayout()
        btn_back = QPushButton("← Back to Chat")
        btn_back.setStyleSheet("""
            QPushButton {
                background: qlineargradient(x1:0, y1:0, x2:1, y2:1, stop:0 #EF4444, stop:1 #DC2626);
                color: #FFFFFF; border: 1.5px solid #F87171; border-radius: 10px;
                padding: 7px 16px; font-weight: bold; font-size: 12px;
            }
            QPushButton:hover { background: #DC2626; border-color: #FCA5A5; }
        """)
        btn_back.clicked.connect(self.back_to_chat.emit)
        hdr.addWidget(btn_back)

        title_lbl = QLabel("⚙️ Preferences & Configuration")
        title_lbl.setStyleSheet("font-size: 16px; font-weight: bold; color: #F8F4FF; border: none;")
        hdr.addWidget(title_lbl)
        hdr.addStretch()

        btn_save_top = QPushButton("✓ Save Preferences")
        btn_save_top.setStyleSheet("""
            QPushButton {
                background: qlineargradient(x1:0, y1:0, x2:1, y2:1, stop:0 #10B981, stop:1 #059669);
                color: #FFFFFF; border: 1.5px solid #34D399; border-radius: 10px;
                padding: 7px 18px; font-weight: bold; font-size: 12px;
            }
            QPushButton:hover { background: #059669; border-color: #6EE7B7; }
        """)
        btn_save_top.clicked.connect(self.save_preferences)
        hdr.addWidget(btn_save_top)
        layout.addLayout(hdr)

        scroll = QScrollArea()
        scroll.setWidgetResizable(True)
        scroll.setFrameShape(QFrame.Shape.NoFrame)
        scroll.setStyleSheet("background: transparent; border: none;")

        content = QWidget()
        form = QVBoxLayout(content)
        form.setSpacing(14)

        # Style standard for Translucent Liquid Glass Inputs & Visible Checkmarks
        input_style = """
            QLineEdit, QTextEdit, QComboBox {
                background: rgba(22, 14, 38, 0.42);
                color: #F8F4FF;
                border: 1.5px solid rgba(147, 51, 234, 0.45);
                border-radius: 10px;
                padding: 8px 12px;
                font-size: 12px;
            }
            QLineEdit:hover, QTextEdit:hover, QComboBox:hover {
                border: 1.5px solid rgba(192, 132, 252, 0.75);
                background: rgba(28, 18, 48, 0.52);
            }
            QLineEdit:focus, QTextEdit:focus, QComboBox:focus {
                border: 2px solid #C084FC;
                background: rgba(32, 20, 56, 0.65);
            }
            QComboBox QAbstractItemView {
                background: rgba(18, 12, 32, 0.96);
                border: 1.5px solid #A855F7;
                border-radius: 8px;
                color: #F0E6FF;
                selection-background-color: #8A2BE2;
                selection-color: white;
                padding: 4px;
            }
        """
        chk_style = """
            QCheckBox {
                color: #F8F4FF; font-size: 13px; spacing: 8px; border: none; background: transparent;
            }
            QCheckBox::indicator {
                width: 20px; height: 20px; border-radius: 6px;
                border: 2px solid #9333EA; background: rgba(18, 12, 32, 0.6);
            }
            QCheckBox::indicator:hover {
                border: 2px solid #C084FC; background: rgba(138, 43, 226, 0.35);
            }
            QCheckBox::indicator:checked {
                background: qlineargradient(x1:0, y1:0, x2:1, y2:1, stop:0 #8A2BE2, stop:1 #A855F7);
                border: 2px solid #C084FC;
                image: url("/home/henry/Documents/Projects/Python/Cerebras AI/Cerebrium HTML/assets/checkmark.png");
            }
        """

        # Section 1: Audio & Cel Voice
        sec_audio = QLabel("🔊 Audio, Cel Voice & Sound FX")
        sec_audio.setStyleSheet("font-weight: bold; font-size: 14px; color: #C084FC; border: none;")
        form.addWidget(sec_audio)

        h_pack = QHBoxLayout()
        lbl_pk = QLabel("Sound Pack Preset:")
        lbl_pk.setStyleSheet("border: none; color: #F8F4FF;")
        self.combo_sound_pack = QComboBox()
        self.combo_sound_pack.addItems(["Modern Cozy & Musical", "Cel Legacy Sounds", "Muted"])
        self.combo_sound_pack.setCurrentText(self.settings.get("sound_pack", "Modern Cozy & Musical"))
        self.combo_sound_pack.setStyleSheet(input_style)
        h_pack.addWidget(lbl_pk)
        h_pack.addWidget(self.combo_sound_pack, stretch=1)
        form.addLayout(h_pack)

        # Streaming Text Flow (Word-by-Word vs Letter-by-Letter)
        h_flow = QHBoxLayout()
        lbl_flow = QLabel("Streaming Text Flow:")
        lbl_flow.setStyleSheet("border: none; color: #F8F4FF;")
        self.combo_streaming_mode = QComboBox()
        self.combo_streaming_mode.addItems(["Letter-by-Letter (Smooth & Musical)", "Word-by-Word (Instant Chunks)"])
        cur_mode = self.settings.get("streaming_mode", "Letter-by-Letter")
        if cur_mode == "Word-by-Word":
            self.combo_streaming_mode.setCurrentIndex(1)
        else:
            self.combo_streaming_mode.setCurrentIndex(0)
        self.combo_streaming_mode.setStyleSheet(input_style)
        h_flow.addWidget(lbl_flow)
        h_flow.addWidget(self.combo_streaming_mode, stretch=1)
        form.addLayout(h_flow)

        # Typing Speed Preset
        h_spd = QHBoxLayout()
        lbl_spd = QLabel("Typing Animation Speed:")
        lbl_spd.setStyleSheet("border: none; color: #F8F4FF;")
        self.combo_text_speed = QComboBox()
        self.combo_text_speed.addItems(["Normal (Balanced)", "Fast (Express)", "Slow (Cozy)", "Instant (No Animation)"])
        cur_spd = self.settings.get("text_speed", "Normal")
        idx_spd = 0
        for i, opt in enumerate(["Normal", "Fast", "Slow", "Instant"]):
            if opt in cur_spd:
                idx_spd = i
                break
        self.combo_text_speed.setCurrentIndex(idx_spd)
        self.combo_text_speed.setStyleSheet(input_style)
        h_spd.addWidget(lbl_spd)
        h_spd.addWidget(self.combo_text_speed, stretch=1)
        form.addLayout(h_spd)

        # Voice Host and Voice Selection
        h_vhost = QHBoxLayout()
        lbl_vh = QLabel("TTS Voice Host Engine:")
        lbl_vh.setStyleSheet("border: none; color: #F8F4FF;")
        self.combo_voice_host = QComboBox()
        self.combo_voice_host.addItems(["Kokoro (Offline)", "Edge TTS (Online)"])
        cur_vhost = self.settings.get("voice_host", "Kokoro (Offline)")
        idx_vh = self.combo_voice_host.findText(cur_vhost)
        if idx_vh != -1: self.combo_voice_host.setCurrentIndex(idx_vh)
        self.combo_voice_host.setStyleSheet(input_style)
        h_vhost.addWidget(lbl_vh)
        h_vhost.addWidget(self.combo_voice_host, stretch=1)
        form.addLayout(h_vhost)

        h_voice = QHBoxLayout()
        lbl_voice = QLabel("TTS Spoken Voice:")
        lbl_voice.setStyleSheet("border: none; color: #F8F4FF;")
        self.combo_tts_voice = QComboBox()
        self.combo_tts_voice.setStyleSheet(input_style)
        h_voice.addWidget(lbl_voice)
        h_voice.addWidget(self.combo_tts_voice, stretch=1)
        form.addLayout(h_voice)

        def _update_voice_dropdown(host_name):
            self.combo_tts_voice.blockSignals(True)
            self.combo_tts_voice.clear()
            v_list = KOKORO_VOICES if host_name == "Kokoro (Offline)" else EDGE_VOICES
            saved_v = self.settings.get("tts_voice", "af_heart" if host_name == "Kokoro (Offline)" else "en-US-JennyNeural")
            sel_idx = 0
            for i, (v_lbl, v_id) in enumerate(v_list):
                self.combo_tts_voice.addItem(v_lbl, v_id)
                if v_id == saved_v:
                    sel_idx = i
            self.combo_tts_voice.setCurrentIndex(sel_idx)
            self.combo_tts_voice.blockSignals(False)

        self.combo_voice_host.currentTextChanged.connect(_update_voice_dropdown)
        _update_voice_dropdown(self.combo_voice_host.currentText())

        self.chk_skip_asterisks = QCheckBox("🤫 Strip Asterisks & Roleplay Actions from TTS (e.g. *giggles*, *sighs*)")
        self.chk_skip_asterisks.setChecked(self.settings.get("tts_skip_asterisks", True))
        self.chk_skip_asterisks.setStyleSheet(chk_style)
        form.addWidget(self.chk_skip_asterisks)

        self.chk_animalese = QCheckBox("🎶 Cel Animal Crossing / Scratchin Melodi Musical Voice (Melodious speech tones)")
        self.chk_animalese.setChecked(self.settings.get("animalese_voice", True))
        self.chk_animalese.setStyleSheet(chk_style)
        form.addWidget(self.chk_animalese)

        self.chk_kokoro_preload = QCheckBox("🚀 Preload Kokoro TTS at Startup (instant speaker button, ~200MB RAM)")
        self.chk_kokoro_preload.setChecked(self.settings.get("kokoro_preload", True))
        self.chk_kokoro_preload.setStyleSheet(chk_style)
        form.addWidget(self.chk_kokoro_preload)

        # Typing Sound Mode Dropdown
        h_type_sound = QHBoxLayout()
        lbl_type_sound = QLabel("🎵 Typing Sound Mode:")
        lbl_type_sound.setStyleSheet("border: none; color: #F8F4FF;")
        self.combo_typing_sound = QComboBox()
        self.combo_typing_sound.addItems(["Normal (UI clicks)", "Cel Melodi (Musical chirps)", "None (Silent)"])
        current_mode = self.settings.get("typing_sound_mode", "Normal (UI clicks)")
        idx = self.combo_typing_sound.findText(current_mode)
        if idx >= 0:
            self.combo_typing_sound.setCurrentIndex(idx)
        self.combo_typing_sound.setStyleSheet(input_style)
        h_type_sound.addWidget(lbl_type_sound)
        h_type_sound.addWidget(self.combo_typing_sound, stretch=1)
        form.addLayout(h_type_sound)

        # Section 2: Voice Typing (STT)
        sec_voice = QLabel("🎙️ Voice Typing & Speech-to-Text Providers")
        sec_voice.setStyleSheet("font-weight: bold; font-size: 14px; color: #C084FC; margin-top: 6px; border: none;")
        form.addWidget(sec_voice)

        h_stt = QHBoxLayout()
        lbl_stt = QLabel("Default Voice Engine:")
        lbl_stt.setStyleSheet("border: none; color: #F8F4FF;")
        self.combo_stt = QComboBox()
        self.combo_stt.addItems(["Groq Whisper (Fastest)", "Google Speech (Free)", "Hugging Face Whisper", "OpenAI Whisper"])
        self.combo_stt.setCurrentText(self.settings.get("voice_stt_engine", "Groq Whisper (Fastest)"))
        self.combo_stt.setStyleSheet(input_style)
        h_stt.addWidget(lbl_stt)
        h_stt.addWidget(self.combo_stt, stretch=1)
        form.addLayout(h_stt)

        self.chk_multi_stt = QCheckBox("🚀 Multi-Engine Mode (Record once, transcribe in parallel & pick best to edit)")
        self.chk_multi_stt.setChecked(self.settings.get("voice_multi_mode", True))
        self.chk_multi_stt.setStyleSheet(chk_style)
        form.addWidget(self.chk_multi_stt)

        # Section 3: Wallpaper & Liquid Glass
        sec_glass = QLabel("🖼️ CelStudio Glass & Wallpaper Saturation")
        sec_glass.setStyleSheet("font-weight: bold; font-size: 14px; color: #C084FC; margin-top: 6px; border: none;")
        form.addWidget(sec_glass)

        h_tint = QHBoxLayout()
        lbl_t = QLabel("Dark Overlay Tint:")
        lbl_t.setStyleSheet("border: none; color: #F8F4FF;")
        h_tint.addWidget(lbl_t)
        self.lbl_tint = QLabel(f"{int(self.settings.get('wallpaper_tint', 0.68) * 100)}%")
        self.lbl_tint.setStyleSheet("border: none; color: #C084FC; font-weight: bold;")
        self.slider_tint = QSlider(Qt.Orientation.Horizontal)
        self.slider_tint.setRange(15, 95)
        self.slider_tint.setValue(int(self.settings.get("wallpaper_tint", 0.68) * 100))
        self.slider_tint.valueChanged.connect(lambda v: self.lbl_tint.setText(f"{v}%"))
        h_tint.addWidget(self.slider_tint)
        h_tint.addWidget(self.lbl_tint)
        form.addLayout(h_tint)

        # Section 4: User & Persona Settings with Inbuilt Presets
        sec_user = QLabel("👤 Persona & Character Settings")
        sec_user.setStyleSheet("font-weight: bold; font-size: 14px; color: #C084FC; margin-top: 6px; border: none;")
        form.addWidget(sec_user)

        lbl_u_name = QLabel("🏷️ Your Display Name:")
        lbl_u_name.setStyleSheet("color: #E9D5FF; font-size: 12px; font-weight: bold; border: none;")
        form.addWidget(lbl_u_name)
        self.edit_user = QLineEdit(self.settings.get("user_name", "You"))
        self.edit_user.setStyleSheet(input_style)
        form.addWidget(self.edit_user)

        # Persona Presets Row
        h_persona_top = QHBoxLayout()
        lbl_p_hdr = QLabel("🎭 Persona System Prompt:")
        lbl_p_hdr.setStyleSheet("color: #E9D5FF; font-size: 12px; font-weight: bold; border: none;")
        h_persona_top.addWidget(lbl_p_hdr)
        h_persona_top.addStretch()

        self.combo_persona_presets = QComboBox()
        self.combo_persona_presets.setStyleSheet(input_style)
        self.combo_persona_presets.setMinimumWidth(180)
        self.f_persona = Path(__file__).resolve().parent / "cerebrium_presets.json"
        self.persona_presets = load_json(self.f_persona, {})
        self.combo_persona_presets.addItems(list(self.persona_presets.keys()))
        self.combo_persona_presets.currentTextChanged.connect(self._on_persona_preset_chosen)
        h_persona_top.addWidget(self.combo_persona_presets)

        btn_save_persona = QPushButton(" Save Preset")
        btn_save_persona.setIcon(QIcon(str(ASSETS_DIR / "save.png")))
        btn_save_persona.setIconSize(QSize(14, 14))
        btn_save_persona.setToolTip("Save current text as a persona preset")
        btn_save_persona.setStyleSheet("background: rgba(147, 51, 234, 0.45); color: white; border-radius: 8px; padding: 6px 12px; font-weight: bold; font-size: 11px; border: 1px solid #9333EA;")
        btn_save_persona.clicked.connect(self._save_persona_preset)
        h_persona_top.addWidget(btn_save_persona)

        btn_del_persona = QPushButton()
        btn_del_persona.setIcon(QIcon(str(ASSETS_DIR / "trash.png")))
        btn_del_persona.setIconSize(QSize(15, 15))
        btn_del_persona.setFixedSize(32, 28)
        btn_del_persona.setToolTip("Delete selected persona preset")
        btn_del_persona.setStyleSheet("background: rgba(239, 68, 68, 0.2); border-radius: 8px; border: 1px solid rgba(239, 68, 68, 0.4);")
        btn_del_persona.clicked.connect(self._delete_persona_preset)
        h_persona_top.addWidget(btn_del_persona)
        form.addLayout(h_persona_top)

        self.edit_persona = QTextEdit()
        self.edit_persona.setPlainText(self.settings.get("user_persona", ""))
        self.edit_persona.setFixedHeight(65)
        self.edit_persona.setStyleSheet(input_style)
        form.addWidget(self.edit_persona)

        # Memory Presets Row
        h_mem_top = QHBoxLayout()
        lbl_m_hdr = QLabel("🧠 Memory & Behavioral Constraints:")
        lbl_m_hdr.setStyleSheet("color: #E9D5FF; font-size: 12px; font-weight: bold; border: none;")
        h_mem_top.addWidget(lbl_m_hdr)
        h_mem_top.addStretch()

        self.combo_mem_presets = QComboBox()
        self.combo_mem_presets.setStyleSheet(input_style)
        self.combo_mem_presets.setMinimumWidth(180)
        self.f_mem = Path(__file__).resolve().parent / "cerebrium_memory_presets.json"
        self.mem_presets = load_json(self.f_mem, {})
        self.combo_mem_presets.addItems(list(self.mem_presets.keys()))
        self.combo_mem_presets.currentTextChanged.connect(self._on_mem_preset_chosen)
        h_mem_top.addWidget(self.combo_mem_presets)

        btn_save_mem = QPushButton(" Save Preset")
        btn_save_mem.setIcon(QIcon(str(ASSETS_DIR / "save.png")))
        btn_save_mem.setIconSize(QSize(14, 14))
        btn_save_mem.setToolTip("Save current memory rules as a preset")
        btn_save_mem.setStyleSheet("background: rgba(147, 51, 234, 0.45); color: white; border-radius: 8px; padding: 6px 12px; font-weight: bold; font-size: 11px; border: 1px solid #9333EA;")
        btn_save_mem.clicked.connect(self._save_mem_preset)
        h_mem_top.addWidget(btn_save_mem)

        btn_del_mem = QPushButton()
        btn_del_mem.setIcon(QIcon(str(ASSETS_DIR / "trash.png")))
        btn_del_mem.setIconSize(QSize(15, 15))
        btn_del_mem.setFixedSize(32, 28)
        btn_del_mem.setToolTip("Delete selected memory preset")
        btn_del_mem.setStyleSheet("background: rgba(239, 68, 68, 0.2); border-radius: 8px; border: 1px solid rgba(239, 68, 68, 0.4);")
        btn_del_mem.clicked.connect(self._delete_mem_preset)
        h_mem_top.addWidget(btn_del_mem)
        form.addLayout(h_mem_top)

        self.edit_mem = QTextEdit()
        self.edit_mem.setPlainText(self.settings.get("user_memory_rules", ""))
        self.edit_mem.setFixedHeight(55)
        self.edit_mem.setStyleSheet(input_style)
        form.addWidget(self.edit_mem)

        # Section 5: Local GGUF Engine & RAM
        sec_off = QLabel("📁 Local GGUF Engine & Memory")
        sec_off.setStyleSheet("font-weight: bold; font-size: 14px; color: #C084FC; margin-top: 6px; border: none;")
        form.addWidget(sec_off)

        h_off = QHBoxLayout()
        self.lbl_off_path = QLabel(self.settings.get("local_model_path") or "No GGUF file selected")
        self.lbl_off_path.setStyleSheet("font-size: 11px; color: #C084FC; border: none;")
        btn_browse = QPushButton("📂 Browse GGUF")
        btn_browse.setStyleSheet("""
            QPushButton {
                background: rgba(147, 51, 234, 0.4); color: white; border-radius: 6px;
                padding: 6px 14px; font-weight: bold; border: 1px solid #9333EA;
            }
            QPushButton:hover { background: rgba(147, 51, 234, 0.7); }
        """)
        btn_browse.clicked.connect(self.browse_gguf)
        h_off.addWidget(btn_browse)
        h_off.addWidget(self.lbl_off_path, stretch=1)
        form.addLayout(h_off)

        scroll.setWidget(content)
        layout.addWidget(scroll, stretch=1)

    def browse_gguf(self):
        f, _ = QFileDialog.getOpenFileName(self, "Select GGUF Model", "", "GGUF Models (*.gguf)")
        if f:
            self.settings["local_model_path"] = f
            self.lbl_off_path.setText(os.path.basename(f))

    def _on_persona_preset_chosen(self, name):
        if name in self.persona_presets:
            self.edit_persona.setPlainText(self.persona_presets[name])

    def _save_persona_preset(self):
        text = self.edit_persona.toPlainText().strip()
        if not text: return
        name = self.combo_persona_presets.currentText().strip() or "Custom Persona"
        self.persona_presets[name] = text
        save_json(self.f_persona, self.persona_presets)
        if self.combo_persona_presets.findText(name) == -1:
            self.combo_persona_presets.addItem(name)
            self.combo_persona_presets.setCurrentText(name)
        play_ui_sound("pop", 0.5)

    def _delete_persona_preset(self):
        cur = self.combo_persona_presets.currentText()
        if cur in self.persona_presets:
            del self.persona_presets[cur]
            save_json(self.f_persona, self.persona_presets)
            idx = self.combo_persona_presets.currentIndex()
            self.combo_persona_presets.removeItem(idx)

    def _on_mem_preset_chosen(self, name):
        if name in self.mem_presets:
            self.edit_mem.setPlainText(self.mem_presets[name])

    def _save_mem_preset(self):
        text = self.edit_mem.toPlainText().strip()
        if not text: return
        name = self.combo_mem_presets.currentText().strip() or "Custom Memory"
        self.mem_presets[name] = text
        save_json(self.f_mem, self.mem_presets)
        if self.combo_mem_presets.findText(name) == -1:
            self.combo_mem_presets.addItem(name)
            self.combo_mem_presets.setCurrentText(name)
        play_ui_sound("pop", 0.5)

    def _delete_mem_preset(self):
        cur = self.combo_mem_presets.currentText()
        if cur in self.mem_presets:
            del self.mem_presets[cur]
            save_json(self.f_mem, self.mem_presets)
            idx = self.combo_mem_presets.currentIndex()
            self.combo_mem_presets.removeItem(idx)

    def save_preferences(self):
        global CURRENT_SOUND_PACK
        CURRENT_SOUND_PACK = self.combo_sound_pack.currentText()
        self.settings["sound_pack"] = CURRENT_SOUND_PACK
        if hasattr(self, "combo_streaming_mode"):
            self.settings["streaming_mode"] = "Letter-by-Letter" if "Letter-by-Letter" in self.combo_streaming_mode.currentText() else "Word-by-Word"
        if hasattr(self, "combo_text_speed"):
            self.settings["text_speed"] = self.combo_text_speed.currentText().split()[0]
        if hasattr(self, "combo_voice_host"):
            self.settings["voice_host"] = self.combo_voice_host.currentText()
        if hasattr(self, "combo_tts_voice"):
            self.settings["tts_voice"] = self.combo_tts_voice.currentData() or "af_heart"
        if hasattr(self, "chk_skip_asterisks"):
            self.settings["tts_skip_asterisks"] = self.chk_skip_asterisks.isChecked()
        self.settings["animalese_voice"] = self.chk_animalese.isChecked()
        self.settings["kokoro_preload"] = self.chk_kokoro_preload.isChecked()
        self.settings["typing_sound_mode"] = self.combo_typing_sound.currentText()
        self.settings["voice_stt_engine"] = self.combo_stt.currentText()
        self.settings["voice_multi_mode"] = self.chk_multi_stt.isChecked()
        self.settings["wallpaper_tint"] = self.slider_tint.value() / 100.0
        self.settings["user_name"] = self.edit_user.text().strip() or "You"
        self.settings["user_persona"] = self.edit_persona.toPlainText().strip()
        self.settings["user_memory_rules"] = self.edit_mem.toPlainText().strip()
        save_json(F_SETTINGS, self.settings)
        play_ui_sound("send", 0.5)
        self.saved.emit(self.settings)


class SettingsWidgetNew(SettingsWidget):
    def init_ui(self):
        super().init_ui()
        scroll = self.findChild(QScrollArea)
        if not scroll: return
        content = scroll.widget()
        form = content.layout()

        # Connect live wallpaper tint slider
        if hasattr(self, "slider_tint"):
            def _live_tint(v):
                self.lbl_tint.setText(f"{v}%")
                alpha = v / 100.0
                self.settings["wallpaper_tint"] = alpha
                main_win = self.window()
                if hasattr(main_win, "wallpaper_surface"):
                    main_win.wallpaper_surface.set_theme_and_tint(
                        getattr(main_win, "active_server", "Server 1"), alpha
                    )
            self.slider_tint.valueChanged.connect(_live_tint)

        # Persona and Memory Presets are handled cleanly by SettingsWidget base

        # Section 5: Advanced AI Engine & Hardware Controls
        sec_hw = QLabel("⚡ Advanced AI Engine & Hardware Optimization")
        sec_hw.setStyleSheet("font-weight: bold; font-size: 14px; color: #C084FC; margin-top: 14px; border: none;")
        form.addWidget(sec_hw)

        max_cpus = os.cpu_count() or 4
        h_threads = QHBoxLayout()
        lbl_th = QLabel("CPU Inference Threads:")
        lbl_th.setStyleSheet("border: none; color: #F8F4FF;")
        self.lbl_threads_val = QLabel(str(self.settings.get("offline_threads", max(1, max_cpus // 2))))
        self.lbl_threads_val.setStyleSheet("border: none; color: #C084FC; font-weight: bold;")
        self.slider_threads = QSlider(Qt.Orientation.Horizontal)
        self.slider_threads.setRange(1, max_cpus)
        self.slider_threads.setValue(int(self.settings.get("offline_threads", max(1, max_cpus // 2))))
        self.slider_threads.valueChanged.connect(self._on_threads_changed)
        h_threads.addWidget(lbl_th)
        h_threads.addWidget(self.slider_threads)
        h_threads.addWidget(self.lbl_threads_val)
        form.addLayout(h_threads)

        h_ctx = QHBoxLayout()
        lbl_ctx = QLabel("Context Window (ctx_size):")
        lbl_ctx.setStyleSheet("border: none; color: #F8F4FF;")
        self.combo_ctx = QComboBox()
        self.combo_ctx.addItems(["1024 (Fast)", "2048 (Balanced - Default)", "4096 (Deep)", "8192 (Max)"])
        cur_ctx = self.settings.get("offline_n_ctx_str", "2048 (Balanced - Default)")
        idx_ctx = self.combo_ctx.findText(cur_ctx)
        if idx_ctx != -1: self.combo_ctx.setCurrentIndex(idx_ctx)
        self.combo_ctx.setStyleSheet("""
            QComboBox { background: rgba(14, 10, 24, 0.85); border: 1.5px solid #9333EA; border-radius: 8px; color: #F8F4FF; padding: 5px 10px; font-size: 12px; }
            QComboBox::drop-down { border: none; }
        """)
        self.combo_ctx.currentTextChanged.connect(self._on_ctx_changed)
        h_ctx.addWidget(lbl_ctx)
        h_ctx.addWidget(self.combo_ctx, stretch=1)
        form.addLayout(h_ctx)

        h_temp = QHBoxLayout()
        lbl_temp = QLabel("Generation Temperature:")
        lbl_temp.setStyleSheet("border: none; color: #F8F4FF;")
        cur_temp = float(self.settings.get("offline_temperature", 0.7))
        self.lbl_temp_val = QLabel(f"{cur_temp:.2f}")
        self.lbl_temp_val.setStyleSheet("border: none; color: #C084FC; font-weight: bold;")
        self.slider_temp = QSlider(Qt.Orientation.Horizontal)
        self.slider_temp.setRange(0, 200)
        self.slider_temp.setValue(int(cur_temp * 100))
        self.slider_temp.valueChanged.connect(lambda v: self.lbl_temp_val.setText(f"{v / 100.0:.2f}"))
        h_temp.addWidget(lbl_temp)
        h_temp.addWidget(self.slider_temp)
        h_temp.addWidget(self.lbl_temp_val)
        form.addLayout(h_temp)

        self.banner_reload = QFrame()
        self.banner_reload.setStyleSheet("QFrame { background: rgba(147, 51, 234, 0.2); border: 1px solid #9333EA; border-radius: 8px; padding: 6px; }")
        h_ban = QHBoxLayout(self.banner_reload)
        self.lbl_reload_notice = QLabel("⚡ Hardware settings modified. Model must be reloaded to apply changes.")
        self.lbl_reload_notice.setStyleSheet("color: #E9D5FF; font-size: 11px; border: none; background: transparent;")
        btn_reload_now = QPushButton("🔄 Reload Model Now")
        btn_reload_now.setStyleSheet("background: #9333EA; color: white; border-radius: 5px; padding: 4px 10px; font-weight: bold; font-size: 11px; border: none;")
        btn_reload_now.clicked.connect(self._reload_model_action)
        h_ban.addWidget(self.lbl_reload_notice, stretch=1)
        h_ban.addWidget(btn_reload_now)
        self.banner_reload.setVisible(False)
        form.addWidget(self.banner_reload)

    def _on_persona_preset_selected(self, text):
        if text in self.presets_data:
            self.edit_persona.setPlainText(self.presets_data[text])

    def _save_custom_persona_preset(self):
        name = self.edit_user.text().strip() or "Custom"
        content = self.edit_persona.toPlainText().strip()
        self.presets_data[name] = content
        try:
            f_presets = Path(__file__).resolve().parent / "cerebrium_presets.json"
            f_presets.write_text(json.dumps(self.presets_data, indent=2))
            if self.combo_persona_presets.findText(name) == -1:
                self.combo_persona_presets.addItem(name)
            self.combo_persona_presets.setCurrentText(name)
            play_ui_sound("pop", 0.6)
        except Exception:
            pass

    def _on_threads_changed(self, v):
        self.lbl_threads_val.setText(str(v))
        self.banner_reload.setVisible(True)

    def _on_ctx_changed(self, text):
        self.banner_reload.setVisible(True)

    def _reload_model_action(self):
        main_win = self.window()
        self.save_preferences()
        if hasattr(main_win, "reload_local_model"):
            main_win.reload_local_model()
            self.banner_reload.setVisible(False)

    def save_preferences(self):
        self.settings["offline_threads"] = self.slider_threads.value()
        self.settings["offline_n_ctx_str"] = self.combo_ctx.currentText()
        ctx_map = {"1024 (Fast)": 1024, "2048 (Balanced - Default)": 2048, "4096 (Deep)": 4096, "8192 (Max)": 8192}
        self.settings["offline_n_ctx"] = ctx_map.get(self.combo_ctx.currentText(), 2048)
        self.settings["offline_temperature"] = self.slider_temp.value() / 100.0

        super().save_preferences()

        main_win = self.window()
        if hasattr(main_win, "wallpaper_surface"):
            main_win.wallpaper_surface.set_theme_and_tint(
                getattr(main_win, "active_server", "Server 1"), self.settings.get("wallpaper_tint", 0.68)
            )

# ------------------------------------------------------------------ Inbuilt View 3: Analytics Dashboard
class AnalyticsWidget(QWidget):
    back_to_chat = Signal()

    def __init__(self, analytics_data, parent=None):
        super().__init__(parent)
        self.data = analytics_data
        self.init_ui()

    def init_ui(self):
        layout = QVBoxLayout(self)
        layout.setContentsMargins(18, 14, 18, 14)
        layout.setSpacing(12)

        hdr = QHBoxLayout()
        btn_back = QPushButton("← Back to Chat")
        btn_back.setStyleSheet("""
            QPushButton {
                background: qlineargradient(x1:0, y1:0, x2:1, y2:1, stop:0 #EF4444, stop:1 #DC2626);
                color: #FFFFFF; border: 1.5px solid #F87171; border-radius: 10px;
                padding: 7px 16px; font-weight: bold; font-size: 12px;
            }
            QPushButton:hover { background: #DC2626; border-color: #FCA5A5; }
        """)
        btn_back.clicked.connect(self.back_to_chat.emit)
        hdr.addWidget(btn_back)

        title_lbl = QLabel("📊 Usage Analytics & Token Statistics")
        title_lbl.setStyleSheet("font-size: 16px; font-weight: bold; color: #F8F4FF; border: none;")
        hdr.addWidget(title_lbl)
        hdr.addStretch()
        layout.addLayout(hdr)

        p = GlassPanel(radius=16)
        p_v = QVBoxLayout(p)
        p_v.setContentsMargins(20, 16, 20, 16)
        p_v.setSpacing(10)

        lbl_s = QLabel("📈 System Telemetry & Generation Records")
        lbl_s.setStyleSheet("font-size: 14px; font-weight: bold; color: #C084FC; border: none;")
        p_v.addWidget(lbl_s)

        info_t = QLabel("• Real-time token streaming active\n• Zero local buildozer invariant active\n• Central Python Venv: /home/henry/Documents/Projects/Python/venv\n• Multi-Engine STT ready")
        info_t.setStyleSheet("font-size: 12px; color: #E9D5FF; border: none; line-height: 1.6;")
        p_v.addWidget(info_t)
        p_v.addStretch()

        layout.addWidget(p, stretch=1)

# ------------------------------------------------------------------ Inbuilt View 4: Dev Notes & Live Logger
class DevNotesWidget(QWidget):
    back_to_chat = Signal()

    def __init__(self, parent=None):
        super().__init__(parent)
        self.init_ui()

    def init_ui(self):
        layout = QVBoxLayout(self)
        layout.setContentsMargins(18, 14, 18, 14)
        layout.setSpacing(12)

        hdr = QHBoxLayout()
        btn_back = QPushButton("← Back to Chat")
        btn_back.setStyleSheet("""
            QPushButton {
                background: qlineargradient(x1:0, y1:0, x2:1, y2:1, stop:0 #EF4444, stop:1 #DC2626);
                color: #FFFFFF; border: 1.5px solid #F87171; border-radius: 10px;
                padding: 7px 16px; font-weight: bold; font-size: 12px;
            }
            QPushButton:hover { background: #DC2626; border-color: #FCA5A5; }
        """)
        btn_back.clicked.connect(self.back_to_chat.emit)
        hdr.addWidget(btn_back)

        title_lbl = QLabel("📝 Developer Notes & Live App Console")
        title_lbl.setStyleSheet("font-size: 16px; font-weight: bold; color: #F8F4FF; border: none;")
        hdr.addWidget(title_lbl)
        hdr.addStretch()

        btn_clear_log = QPushButton("🧹 Clear Logs")
        btn_clear_log.setStyleSheet("""
            QPushButton {
                background: rgba(255,255,255,0.08); color: #F8F4FF; border-radius: 8px;
                padding: 6px 12px; font-weight: bold; border: 1px solid #9333EA;
            }
            QPushButton:hover { background: rgba(147, 51, 234, 0.4); }
        """)
        btn_clear_log.clicked.connect(self.clear_logs)
        hdr.addWidget(btn_clear_log)
        layout.addLayout(hdr)

        self.log_box = QTextEdit()
        self.log_box.setReadOnly(True)
        self.log_box.setFont(QFont("Consolas", 11))
        self.log_box.setStyleSheet("""
            QTextEdit {
                background: rgba(10, 8, 18, 0.94);
                color: #4ADE80;
                border: 1.5px solid #9333EA;
                border-radius: 12px;
                padding: 10px;
            }
        """)
        layout.addWidget(self.log_box, stretch=1)
        register_log_listener(self.append_log)

    def append_log(self, text):
        QTimer.singleShot(0, lambda: self._append(text))

    def _append(self, text):
        if self.log_box:
            self.log_box.append(text)
            self.log_box.moveCursor(QTextCursor.MoveOperation.End)

    def clear_logs(self):
        if self.log_box:
            self.log_box.clear()
            self.log_box.append("[DEV] Logs cleared.")

# ------------------------------------------------------------------ Wallpaper Surface
class WallpaperWidget(QWidget):
    def __init__(self, parent=None):
        super().__init__(parent)
        self.orig_pixmap = None
        self.accent_color = THEME_COLORS["Server 1"]["accent"]
        self.tint_alpha = 0.55
        self.load_wallpaper()

    def load_wallpaper(self):
        if WALLPAPER_FILE.exists():
            self.orig_pixmap = QPixmap(str(WALLPAPER_FILE))
            dev_log(f"Wallpaper loaded from {WALLPAPER_FILE}")

    def set_theme_and_tint(self, server_name, tint_alpha):
        self.active_server = server_name
        theme = THEME_COLORS.get(server_name, THEME_COLORS["Server 1"])
        self.accent_color = theme["accent"]
        self.tint_alpha = max(0.15, min(0.90, tint_alpha))
        self.update()

    def paintEvent(self, event):
        painter = QPainter(self)
        painter.setRenderHint(QPainter.RenderHint.Antialiasing)
        w, h = self.width(), self.height()
        
        # 1. Draw the user's beautiful wallpaper!
        if self.orig_pixmap and not self.orig_pixmap.isNull():
            scaled = self.orig_pixmap.scaled(w, h, Qt.AspectRatioMode.KeepAspectRatioByExpanding, Qt.TransformationMode.SmoothTransformation)
            sx = int((scaled.width() - w) / 2)
            sy = int((scaled.height() - h) / 2)
            painter.drawPixmap(0, 0, scaled, sx, sy, w, h)
        else:
            painter.fillRect(0, 0, w, h, QColor(14, 15, 18))

        # 2. Draw the Gemini Sleek Dark Glow OVER the wallpaper (Liquid Glass style)
        painter.setCompositionMode(QPainter.CompositionMode.CompositionMode_SourceOver)
        gradient = QRadialGradient(w / 2, 0, w)
        # Subtle star-blue center top, fading to deep charcoal, with transparency to let the wallpaper shine through!
        gradient.setColorAt(0, QColor(24, 28, 45, int(255 * self.tint_alpha))) 
        gradient.setColorAt(1, QColor(14, 15, 18, int(255 * min(0.95, self.tint_alpha + 0.2)))) 
        painter.fillRect(0, 0, w, h, gradient)


# --------------------------------------------------------------------------- #
# Kokoro Stream Engine (Physical cores + sentence chunking + raw PCM pipe)
# --------------------------------------------------------------------------- #
# Mute ONNX Runtime logger at import time to prevent constant_folding warnings per session
try:
    import onnxruntime as _ort_init
    _ort_init.set_default_logger_severity(3)
except Exception:
    pass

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
            kokoro_dir = Path("/home/henry/Documents/Projects/Kokoro")
            if (kokoro_dir / "kokoro-v1.0.fp16.onnx").exists() and (kokoro_dir / "voices-v1.0.bin").exists():
                model_p = kokoro_dir / "kokoro-v1.0.fp16.onnx"
                voice_p = kokoro_dir / "voices-v1.0.bin"
            else:
                return None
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

def chunk_text(text: str, target: int = TARGET_WORDS, hard: int = HARD_WORDS) -> list[str]:
    sents = list(_sentences(text))
    if not sents:
        return []
    chunks = []
    rest = sents
    if len(sents) > 1:
        chunks.append(sents[0])
        rest = sents[1:]
    cur = []
    words = 0
    for s in rest:
        w = len(s.split())
        if w > hard:
            if cur:
                chunks.append(" ".join(cur))
                cur, words = [], 0
            chunks.extend(_split_long(s, hard))
            continue
        if cur and words + w > target:
            chunks.append(" ".join(cur))
            cur, words = [], 0
        cur.append(s)
        words += w
    if cur:
        chunks.append(" ".join(cur))
    return chunks

def to_pcm(samples: np.ndarray) -> bytes:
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
                 threads: int | None = None, parent=None):
        super().__init__(parent)
        self.text = text
        self.voice = voice
        self.speed = speed
        self.threads = threads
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

KOKORO_VOICES = [
    ("Heart • Female • US (Kokoro | Offline)", "af_heart"),
    ("Bella • Female • US (Kokoro | Offline)", "af_bella"),
    ("Nicole • Female • US (Kokoro | Offline)", "af_nicole"),
    ("Sarah • Female • US (Kokoro | Offline)", "af_sarah"),
    ("Sky • Female • US (Kokoro | Offline)", "af_sky"),
    ("Adam • Male • US (Kokoro | Offline)", "am_adam"),
    ("Michael • Male • US (Kokoro | Offline)", "am_michael"),
]

EDGE_VOICES = [
    ("Jenny • Female • US (Edge TTS | Online)", "en-US-JennyNeural"),
    ("Guy • Male • US (Edge TTS | Online)", "en-US-GuyNeural"),
    ("Aria • Female • US (Edge TTS | Online)", "en-US-AriaNeural"),
    ("Ana • Female • US (Edge TTS | Online)", "en-US-AnaNeural"),
    ("Christopher • Male • US (Edge TTS | Online)", "en-US-ChristopherNeural"),
    ("Eric • Male • US (Edge TTS | Online)", "en-US-EricNeural"),
    ("Sonia • Female • UK (Edge TTS | Online)", "en-GB-SoniaNeural"),
    ("Ryan • Male • UK (Edge TTS | Online)", "en-GB-RyanNeural"),
]

class EdgeTTSStreamingWorker(QObject):
    finished = Signal()
    error = Signal(str)

    def __init__(self, text: str, voice: str = "en-US-JennyNeural", speed: float = 1.0, parent=None):
        super().__init__(parent)
        self.text = text
        self.voice = voice
        self.speed = speed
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
                async for chunk in comm.stream():
                    if self._stop.is_set():
                        break
                    if chunk["type"] == "audio":
                        audio_bytes.extend(chunk["data"])
                return audio_bytes

            audio_data = asyncio.run(_fetch())
            if self._stop.is_set() or not audio_data:
                self.finished.emit()
                return

            data, sr = sf.read(io.BytesIO(audio_data), dtype="int16")
            if len(data.shape) > 1:
                data = data[:, 0]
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

def clean_for_tts(text: str, skip_asterisks: bool = True) -> str:
    text = re.sub(r'```[\s\S]*?```', ' ', text)
    text = re.sub(r'`[^`]*`', ' ', text)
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

def format_cel_markdown(text: str, accent_bright="#C084FC", accent_dark="#9333EA", accent_light="#E9D5FF") -> str:
    """Format markdown into beautiful, dark-mode compatible HTML with rich styling."""
    if not text:
        return ""
    
    # Pre-process headers and block elements line-by-line
    lines = text.split("\n")
    formatted_lines = []
    
    for line in lines:
        stripped = line.strip()
        # Headers
        if stripped.startswith("### "):
            h_text = html.escape(stripped[4:])
            formatted_lines.append(f'<div style="font-size: 13px; font-weight: bold; color: {accent_bright}; margin-top: 6px; margin-bottom: 2px;">✦ {h_text}</div>')
            continue
        elif stripped.startswith("## "):
            h_text = html.escape(stripped[3:])
            formatted_lines.append(f'<div style="font-size: 14px; font-weight: bold; color: {accent_bright}; margin-top: 8px; margin-bottom: 3px;">❖ {h_text}</div>')
            continue
        elif stripped.startswith("# "):
            h_text = html.escape(stripped[2:])
            formatted_lines.append(f'<div style="font-size: 15px; font-weight: bold; color: #FFFFFF; border-bottom: 1px solid rgba(147, 51, 234, 0.4); padding-bottom: 2px; margin-top: 10px; margin-bottom: 4px;">★ {h_text}</div>')
            continue
        
        # Blockquotes
        if stripped.startswith("> "):
            q_text = html.escape(stripped[2:])
            formatted_lines.append(f'<div style="border-left: 3px solid {accent_dark}; padding-left: 8px; color: #D8B4FE; font-style: italic; margin: 4px 0;">{q_text}</div>')
            continue
            
        # Bullet list items
        if stripped.startswith(("- ", "* ", "• ")):
            b_text = html.escape(stripped[2:])
            formatted_lines.append(f'<div style="padding-left: 12px; margin: 2px 0;"><span style="color: {accent_bright};">●</span> {b_text}</div>')
            continue

        clean = html.escape(line)
        # Inline code: `code`
        clean = re.sub(r'`([^`]+)`', rf'<span style="background: rgba(147, 51, 234, 0.25); color: #4ADE80; font-family: Consolas, monospace; font-size: 11px; padding: 1px 5px; border-radius: 4px; border: 1px solid rgba(147, 51, 234, 0.4);">\1</span>', clean)
        # Bold: **text** or __text__
        clean = re.sub(r'\*\*(.+?)\*\*', rf'<b><span style="color: {accent_bright};">\1</span></b>', clean)
        clean = re.sub(r'__(.+?)__', rf'<b><span style="color: {accent_bright};">\1</span></b>', clean)
        # Italic: *text* or _text_
        clean = re.sub(r'(?<!\*)\*([^*]+?)\*(?!\*)', rf'<span style="color: {accent_light}; font-style: italic;">\1</span>', clean)
        clean = re.sub(r'(?<!_)_([^_]+?)_(?!_)', rf'<span style="color: {accent_light}; font-style: italic;">\1</span>', clean)
        # Strikethrough: ~~text~~
        clean = re.sub(r'~~(.+?)~~', r'<s><span style="color: #9CA3AF;">\1</span></s>', clean)
        # Underline: <u>text</u> or _text_ handled
        clean = re.sub(r'&lt;u&gt;(.+?)&lt;/u&gt;', r'<u>\1</u>', clean)
        # Links: [text](url)
        clean = re.sub(r'\[([^\]]+)\]\((https?://[^\)]+)\)', rf'<a href="\2" style="color: #38BDF8; text-decoration: underline;">\1</a>', clean)
        
        formatted_lines.append(clean)
    
    return "<br>".join(formatted_lines)

class ChatBubbleBody(QLabel):
    def __init__(self, text="", parent=None):
        super().__init__(parent)
        self.setWordWrap(True)
        self.setTextFormat(Qt.TextFormat.RichText)
        self.setTextInteractionFlags(Qt.TextInteractionFlag.TextSelectableByMouse)
        self.setSizePolicy(QSizePolicy.Policy.Preferred, QSizePolicy.Policy.Preferred)
        self.font_size = 14
        bubble_font = QFont("Segoe UI", 11)
        self.setFont(bubble_font)
        self._doc = QTextDocument(self)
        self._doc.setDocumentMargin(0)
        self._doc.setDefaultFont(bubble_font)
        self.raw_html = text
        if text:
            self.setHtmlText(text)

    def set_font_scale(self, font_size: int):
        self.font_size = font_size
        self.setFont(QFont("Segoe UI", max(9, int(font_size * 0.8))))
        self.setStyleSheet(f"color: #F8F4FF; font-size: {font_size}px; line-height: 1.5; border: none; background: transparent;")
        if hasattr(self, "raw_html") and self.raw_html:
            self.setHtmlText(self.raw_html)

    def setHtmlText(self, html_content: str):
        self.raw_html = html_content
        bubble_font = self.font()
        self._doc.setDefaultFont(bubble_font)
        styled_html = f"<div style=\"font-family: 'Segoe UI', system-ui, sans-serif; font-size: {self.font_size}px; line-height: 1.5; color: #F8F4FF;\">{html_content}</div>"
        self._doc.setHtml(styled_html)
        self.setText(styled_html)
        self.updateGeometry()

    def get_ideal_width(self) -> int:
        self._doc.setTextWidth(-1)
        return int(math.ceil(self._doc.idealWidth()))

    def hasHeightForWidth(self) -> bool:
        return True

    def heightForWidth(self, width: int) -> int:
        if width <= 0:
            return self.sizeHint().height()
        self._doc.setDefaultFont(self.font())
        self._doc.setTextWidth(width)
        return int(math.ceil(self._doc.size().height())) + 6

    def sizeHint(self) -> QSize:
        if self.width() > 0:
            h = self.heightForWidth(self.width())
            return QSize(self.width(), h)
        return super().sizeHint()

class SlideToRetry(QWidget):
    triggered = Signal()

    def __init__(self, parent=None):
        super().__init__(parent)
        self.setFixedSize(65, 20)
        layout = QHBoxLayout(self)
        layout.setContentsMargins(0, 0, 0, 0)

        self.slider = QSlider(Qt.Orientation.Horizontal)
        self.slider.setRange(0, 100)
        self.slider.setValue(0)
        self.slider.setToolTip("🔁 Slide to right to regenerate response")
        self.slider.setStyleSheet("""
            QSlider::groove:horizontal {
                background: rgba(147, 51, 234, 0.22);
                height: 8px;
                border-radius: 4px;
                border: 1px solid rgba(192, 132, 252, 0.35);
            }
            QSlider::sub-page:horizontal {
                background: qlineargradient(x1:0, y1:0, x2:1, y2:0,
                    stop:0 rgba(147,51,234,0.3), stop:1 rgba(192,132,252,0.85));
                border-radius: 4px;
            }
            QSlider::handle:horizontal {
                background: #C084FC;
                width: 14px;
                margin: -3px 0;
                border-radius: 7px;
                border: 1.5px solid #FFFFFF;
            }
        """)
        self.slider.sliderReleased.connect(self._on_released)
        layout.addWidget(self.slider)

    def _on_released(self):
        if self.slider.value() >= 85:
            self.triggered.emit()
        self.slider.setValue(0)

class CodeBlockCard(QFrame):
    def __init__(self, lang: str, code_text: str, parent=None):
        super().__init__(parent)
        self.code_text = code_text
        self.lang = lang.lower() if lang else ""
        self.is_markdown = self.lang in ("md", "markdown")
        self.show_preview = False  # False = raw code, True = rendered preview
        self.setStyleSheet("""
            QFrame {
                background: rgba(12, 9, 22, 0.94);
                border: 1.5px solid #9333EA;
                border-radius: 10px;
            }
        """)
        layout = QVBoxLayout(self)
        layout.setContentsMargins(0, 0, 0, 0)
        layout.setSpacing(0)

        hdr = QFrame()
        hdr.setStyleSheet("""
            background: rgba(147, 51, 234, 0.25);
            border-bottom: 1px solid #9333EA;
            border-top-left-radius: 9px;
            border-top-right-radius: 9px;
        """)
        hdr_l = QHBoxLayout(hdr)
        hdr_l.setContentsMargins(12, 5, 12, 5)

        lbl_lang = QLabel(f"⚡ {lang.upper() if lang else 'CODE'}")
        lbl_lang.setStyleSheet("color: #C084FC; font-weight: bold; font-size: 11px; border: none; background: transparent;")
        hdr_l.addWidget(lbl_lang)
        hdr_l.addStretch()

        # Preview/Raw toggle button (only for markdown)
        if self.is_markdown:
            self.btn_toggle = QPushButton("👁 Preview")
            self.btn_toggle.setCursor(Qt.CursorShape.PointingHandCursor)
            self.btn_toggle.setToolTip("Toggle between raw markdown and rendered preview")
            self.btn_toggle.setStyleSheet("""
                QPushButton {
                    background: rgba(138, 43, 226, 0.3);
                    color: #E9D5FF;
                    border: 1px solid #9333EA;
                    border-radius: 5px;
                    padding: 2px 10px;
                    font-size: 10px;
                    font-weight: bold;
                }
                QPushButton:hover { background: #9333EA; color: #FFFFFF; }
            """)
            self.btn_toggle.clicked.connect(self._toggle_preview)
            hdr_l.addWidget(self.btn_toggle)

        # Run button for runnable scripts (bash, python, shell, etc.)
        self.is_runnable = self.lang in ("bash", "sh", "zsh", "python", "py", "cmd", "powershell", "exec", "terminal") or (not self.is_markdown and bool(code_text.strip()))
        if self.is_runnable:
            self.btn_run = QPushButton("▶ Run")
            self.btn_run.setCursor(Qt.CursorShape.PointingHandCursor)
            self.btn_run.setToolTip("Execute code block in local terminal environment")
            self.btn_run.setStyleSheet("""
                QPushButton {
                    background: qlineargradient(x1:0, y1:0, x2:1, y2:1, stop:0 #10B981, stop:1 #059669);
                    color: #FFFFFF;
                    border: 1px solid #34D399;
                    border-radius: 5px;
                    padding: 2px 10px;
                    font-size: 10px;
                    font-weight: bold;
                }
                QPushButton:hover { background: #059669; color: #FFFFFF; }
            """)
            self.btn_run.clicked.connect(self._run_code_block)
            hdr_l.addWidget(self.btn_run)

        self.btn_copy = QPushButton("📋 Copy")
        self.btn_copy.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_copy.setStyleSheet("""
            QPushButton {
                background: rgba(255, 255, 255, 0.12);
                color: #F8F4FF;
                border-radius: 5px;
                padding: 2px 10px;
                font-size: 10px;
                font-weight: bold;
                border: none;
            }
            QPushButton:hover { background: #9333EA; color: #FFFFFF; }
        """)
        self.btn_copy.clicked.connect(self._copy_code)
        hdr_l.addWidget(self.btn_copy)
        layout.addWidget(hdr)

        # Stack widget to switch between raw editor and preview
        self.stack = QStackedWidget()
        self.stack.setStyleSheet("background: transparent; border: none;")
        
        # Raw code editor
        self.editor = QTextEdit()
        self.editor.setPlainText(code_text.strip())
        self.editor.setReadOnly(True)
        self.editor.setLineWrapMode(QTextEdit.LineWrapMode.WidgetWidth)
        self.editor.setFont(QFont("Consolas", 10))
        self.editor.setStyleSheet("background: transparent; border: none; color: #4ADE80; padding: 10px;")
        lines = code_text.count("\n") + 1
        editor_h = min(340, max(50, lines * 20 + 24))
        self.editor.setFixedHeight(editor_h)
        self.stack.addWidget(self.editor)
        
        # Preview widget (for markdown)
        if self.is_markdown:
            self.preview = QTextBrowser()
            self.preview.setOpenExternalLinks(True)
            self.preview.setStyleSheet("background: transparent; border: none; color: #F8F4FF; padding: 10px; font-size: 13px;")
            self.preview.setFont(QFont("Segoe UI", 10))
            self.stack.addWidget(self.preview)
        
        layout.addWidget(self.stack)
        
        # Attach smooth vertical resizer grip at bottom
        self.resizer = CodeBlockResizer(self.editor, self)
        layout.addWidget(self.resizer)

        self.card_h = 34 + editor_h + 10
        self._update_preview()

    def _update_preview(self):
        if self.is_markdown and hasattr(self, "preview"):
            # Convert markdown to HTML
            html_content = format_cel_markdown(self.code_text)
            # Wrap in a nice container
            styled_html = f"""
            <div style="font-family: 'Segoe UI', system-ui, sans-serif; line-height: 1.6;">
                {html_content}
            </div>
            """
            self.preview.setHtml(styled_html)

    def _toggle_preview(self):
        self.show_preview = not self.show_preview
        if self.show_preview:
            self.btn_toggle.setText("📝 Raw")
            self.stack.setCurrentIndex(1)
            # Adjust height for preview
            self.preview.document().setTextWidth(self.width() - 20)
            preview_h = min(500, max(100, self.preview.document().size().height() + 20))
            self.preview.setFixedHeight(preview_h)
            self.card_h = 34 + preview_h
        else:
            self.btn_toggle.setText("👁 Preview")
            self.stack.setCurrentIndex(0)
            lines = self.code_text.count("\n") + 1
            editor_h = min(340, max(50, lines * 20 + 24))
            self.editor.setFixedHeight(editor_h)
            self.card_h = 34 + editor_h
        self.updateGeometry()
        if self.parent() and hasattr(self.parent(), "update_all_bubble_geometries"):
            self.parent().update_all_bubble_geometries()

    def sizeHint(self) -> QSize:
        return QSize(self.width() if self.width() > 0 else 420, getattr(self, "card_h", 120))

    def _copy_code(self):
        QApplication.clipboard().setText(self.code_text)
        self.btn_copy.setText("✓ Copied!")
        QTimer.singleShot(1800, lambda: self.btn_copy.setText("📋 Copy"))

    def _run_code_block(self):
        """Execute the code block directly in local environment with live console frame!"""
        if not hasattr(self, "console_frame"):
            self.console_frame = QFrame()
            self.console_frame.setStyleSheet("background: rgba(0, 0, 0, 0.7); border-top: 1px solid #9333EA; border-radius: 6px; margin: 6px;")
            cf_layout = QVBoxLayout(self.console_frame)
            cf_layout.setContentsMargins(8, 6, 8, 6)
            cf_layout.setSpacing(4)

            c_hdr = QHBoxLayout()
            c_lbl = QLabel("<b>💻 Terminal Output:</b>")
            c_lbl.setStyleSheet("color: #38BDF8; font-size: 10px; border: none; background: transparent;")
            c_hdr.addWidget(c_lbl)
            c_hdr.addStretch()

            btn_copy_out = QPushButton("📋 Copy Output")
            btn_copy_out.setCursor(Qt.CursorShape.PointingHandCursor)
            btn_copy_out.setStyleSheet("background: rgba(255,255,255,0.12); color: #E2E8F0; border-radius: 4px; padding: 2px 8px; font-size: 9px; border: none;")
            btn_copy_out.clicked.connect(lambda: (QApplication.clipboard().setText(self.console_out.toPlainText()), btn_copy_out.setText("✓ Copied!")))
            c_hdr.addWidget(btn_copy_out)
            cf_layout.addLayout(c_hdr)

            self.console_out = QTextEdit()
            self.console_out.setReadOnly(True)
            self.console_out.setFont(QFont("Consolas", 9))
            self.console_out.setStyleSheet("background: transparent; color: #4ADE80; border: none;")
            self.console_out.setFixedHeight(120)
            cf_layout.addWidget(self.console_out)

            self.layout().addWidget(self.console_frame)

        self.console_frame.setVisible(True)
        self.console_out.setPlainText("⏳ Executing script in local environment...")
        self.btn_run.setEnabled(False)
        self.btn_run.setText("⏳ Running...")

        import subprocess
        class ExecWorker(QThread):
            output_ready = Signal(str, int)
            def __init__(self, code, lang):
                super().__init__()
                self.code = code
                self.lang = lang
            def run(self):
                try:
                    if self.lang in ("python", "py"):
                        py_bin = "/home/henry/Documents/Projects/Python/venv/bin/python" if os.path.exists("/home/henry/Documents/Projects/Python/venv/bin/python") else sys.executable
                        cmd = [py_bin, "-c", self.code]
                    else:
                        cmd = self.code
                    res = subprocess.run(cmd, shell=isinstance(cmd, str), capture_output=True, text=True, timeout=30, cwd=os.getcwd())
                    out = res.stdout
                    if res.stderr:
                        out += f"\nSTDERR:\n{res.stderr}"
                    self.output_ready.emit(out.strip() or "(no output)", res.returncode)
                except subprocess.TimeoutExpired:
                    self.output_ready.emit("Error: Execution timed out after 30s", 1)
                except Exception as e:
                    self.output_ready.emit(f"Error: {e}", 1)

        def _on_done(output, code):
            self.btn_run.setEnabled(True)
            self.btn_run.setText("▶ Run")
            if code == 0:
                self.console_out.setStyleSheet("background: transparent; color: #4ADE80; border: none;")
                self.console_out.setPlainText(f"{output}\n\n✓ Exit code: 0")
            else:
                self.console_out.setStyleSheet("background: transparent; color: #F87171; border: none;")
                self.console_out.setPlainText(f"{output}\n\n⚠️ Exit code: {code}")
            if self.parent() and hasattr(self.parent(), "update_all_bubble_geometries"):
                self.parent().update_all_bubble_geometries()

        self._exec_thread = ExecWorker(self.code_text, self.lang)
        self._exec_thread.output_ready.connect(_on_done)
        self._exec_thread.start()

class ThoughtAccordionCard(QFrame):
    """Collapsible Antigravity-style Thinking Process Card."""
    def __init__(self, thoughts_text: str = "", parent=None):
        super().__init__(parent)
        self.full_thoughts = thoughts_text
        self.is_expanded = False
        
        self.setStyleSheet("""
            QFrame {
                background: rgba(20, 14, 38, 0.7);
                border: 1px solid rgba(168, 85, 247, 0.35);
                border-radius: 8px;
                margin-top: 4px;
                margin-bottom: 4px;
            }
        """)
        
        layout = QVBoxLayout(self)
        layout.setContentsMargins(10, 6, 10, 6)
        layout.setSpacing(4)
        
        # Header bar with toggle
        hdr = QHBoxLayout()
        hdr.setContentsMargins(0, 0, 0, 0)
        
        self.lbl_title = QLabel("🧠 Thought Process & Agent Reasoning")
        self.lbl_title.setStyleSheet("color: #C084FC; font-size: 11px; font-weight: bold; border: none; background: transparent;")
        hdr.addWidget(self.lbl_title)
        hdr.addStretch()
        
        self.btn_toggle = QPushButton("▼ Expand Thinking")
        self.btn_toggle.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_toggle.setStyleSheet("""
            QPushButton {
                background: rgba(147, 51, 234, 0.2);
                color: #E9D5FF;
                border: 1px solid rgba(192, 132, 252, 0.3);
                border-radius: 4px;
                padding: 2px 8px;
                font-size: 10px;
                font-weight: bold;
            }
            QPushButton:hover { background: rgba(147, 51, 234, 0.5); color: #FFFFFF; }
        """)
        self.btn_toggle.clicked.connect(self.toggle_expanded)
        hdr.addWidget(self.btn_toggle)
        
        layout.addLayout(hdr)
        
        # Collapsible Text Area with smart auto-height (no scrollbars unless 550px+ long)
        self.edit_thoughts = QTextEdit()
        self.edit_thoughts.setReadOnly(True)
        self.edit_thoughts.setFont(QFont("Consolas", 9))
        self.edit_thoughts.setVerticalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAsNeeded)
        self.edit_thoughts.setHorizontalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAlwaysOff)
        self.edit_thoughts.setStyleSheet("""
            QTextEdit {
                background: rgba(10, 6, 20, 0.85);
                color: #A7F3D0;
                border: 1px solid rgba(147, 51, 234, 0.2);
                border-radius: 6px;
                padding: 6px;
            }
        """)
        self.edit_thoughts.setVisible(False)
        self.edit_thoughts.setPlainText(self.full_thoughts)
        layout.addWidget(self.edit_thoughts)

    def _calc_target_height(self) -> int:
        self.edit_thoughts.document().setTextWidth(max(200, self.width() - 30))
        doc_h = self.edit_thoughts.document().size().height()
        lines = self.full_thoughts.count("\n") + 1
        est_h = lines * 20 + 20
        h = max(est_h, int(doc_h) + 16)
        return min(550, max(44, h))

    def set_thoughts(self, text: str):
        self.full_thoughts = text
        self.edit_thoughts.setPlainText(text)
        if self.is_expanded:
            self.edit_thoughts.setFixedHeight(self._calc_target_height())
            self.updateGeometry()

    def toggle_expanded(self):
        self.is_expanded = not self.is_expanded
        self.edit_thoughts.setVisible(self.is_expanded)
        if self.is_expanded:
            self.btn_toggle.setText("▲ Collapse Thinking")
            self.edit_thoughts.setFixedHeight(self._calc_target_height())
        else:
            self.btn_toggle.setText("▼ Expand Thinking")
            
        if self.parent() and hasattr(self.parent(), "updateGeometry"):
            self.parent().updateGeometry()
            if hasattr(self.parent(), "chat_app") and self.parent().chat_app:
                self.parent().chat_app.update_all_bubble_geometries()
            
        if self.parent() and hasattr(self.parent(), "updateGeometry"):
            self.parent().updateGeometry()
            if hasattr(self.parent(), "chat_app") and self.parent().chat_app:
                self.parent().chat_app.update_all_bubble_geometries()


class CodeBlockResizer(QFrame):
    """Interactive bottom grip handle to smoothly resize code blocks vertically."""
    def __init__(self, target_widget, parent=None):
        super().__init__(parent)
        self.target = target_widget
        self.setFixedHeight(10)
        self.setCursor(Qt.CursorShape.SizeVerCursor)
        self.setToolTip("Drag vertically to resize code block")
        self._dragging = False
        self._start_y = 0
        self._start_h = 0
        self.setStyleSheet("""
            QFrame {
                background: rgba(147, 51, 234, 0.18);
                border-bottom-left-radius: 9px;
                border-bottom-right-radius: 9px;
                border-top: 1px solid rgba(168, 85, 247, 0.25);
            }
            QFrame:hover {
                background: rgba(168, 85, 247, 0.45);
            }
        """)

    def mousePressEvent(self, event):
        if event.button() == Qt.MouseButton.LeftButton:
            self._dragging = True
            self._start_y = event.globalPosition().y()
            self._start_h = self.target.height()
            event.accept()

    def mouseMoveEvent(self, event):
        if self._dragging:
            delta = int(event.globalPosition().y() - self._start_y)
            new_h = max(60, min(900, self._start_h + delta))
            self.target.setFixedHeight(new_h)
            if hasattr(self.parent(), "card_h"):
                self.parent().card_h = new_h + 34 + 10
            self.parent().updateGeometry()
            top_p = self.window()
            if hasattr(top_p, "update_all_bubble_geometries"):
                top_p.update_all_bubble_geometries()
            event.accept()

    def mouseReleaseEvent(self, event):
        self._dragging = False
        event.accept()


class AntigravityAgentWorkflow(QFrame):
    """Antigravity/Codex-style sleek collapsible Agent Workflow Tray with individual subtask dropdowns."""
    def __init__(self, tool_items: list, parent=None):
        super().__init__(parent)
        self.tool_items = tool_items  # list of tuples: (tool_name, args, status, result_text)
        self.is_expanded = True
        
        self.setStyleSheet("""
            QFrame {
                background: qlineargradient(x1:0, y1:0, x2:1, y2:0, stop:0 rgba(14, 11, 28, 0.95), stop:1 rgba(8, 6, 18, 0.95));
                border: 1.5px solid #06B6D4;
                border-radius: 12px;
                margin-top: 4px;
                margin-bottom: 6px;
            }
        """)
        
        self.root_layout = QVBoxLayout(self)
        self.root_layout.setContentsMargins(12, 8, 12, 8)
        self.root_layout.setSpacing(6)
        
        # Summary Header Bar (Antigravity style)
        hdr = QHBoxLayout()
        hdr.setContentsMargins(0, 0, 0, 0)
        hdr.setSpacing(8)
        
        icon_lbl = QLabel("⚡")
        icon_lbl.setStyleSheet("font-size: 15px; border: none; background: transparent; color: #22D3EE;")
        hdr.addWidget(icon_lbl)
        
        count = len(tool_items)
        tool_names = list(dict.fromkeys([t[0] for t in tool_items]))
        tool_summary_str = ", ".join(tool_names[:3]) + (f" +{len(tool_names)-3}" if len(tool_names) > 3 else "")
        
        self.title_lbl = QLabel(f"<b>Agent Execution:</b> <span style='color: #22D3EE;'>{count} action{'s' if count != 1 else ''} ({tool_summary_str})</span>")
        self.title_lbl.setStyleSheet("font-size: 12px; color: #F0FDF4; border: none; background: transparent;")
        hdr.addWidget(self.title_lbl)
        hdr.addStretch()
        
        badge = QLabel("✓ Completed" if all("error" not in t[3].lower()[:40] for t in tool_items) else "⚠️ Attention")
        badge_col = "#4ADE80" if "Completed" in badge.text() else "#F87171"
        badge.setStyleSheet(f"color: {badge_col}; font-size: 10px; font-weight: bold; border: none; background: transparent;")
        hdr.addWidget(badge)
        
        self.btn_toggle_all = QPushButton("▼ Collapse Tasks" if self.is_expanded else "▶ View Tasks")
        self.btn_toggle_all.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_toggle_all.setStyleSheet("""
            QPushButton {
                background: rgba(6, 182, 212, 0.18);
                color: #22D3EE; border: 1px solid #06B6D4;
                border-radius: 6px; padding: 3px 10px; font-size: 10px; font-weight: bold;
            }
            QPushButton:hover { background: #06B6D4; color: #000000; }
        """)
        self.btn_toggle_all.clicked.connect(self.toggle_all)
        hdr.addWidget(self.btn_toggle_all)
        
        self.root_layout.addLayout(hdr)
        
        # Subtasks container
        self.tasks_container = QWidget()
        self.tasks_layout = QVBoxLayout(self.tasks_container)
        self.tasks_layout.setContentsMargins(4, 4, 4, 4)
        self.tasks_layout.setSpacing(6)
        
        for idx, (t_name, t_args, t_status, t_res) in enumerate(tool_items):
            step_card = self._build_step_card(idx + 1, t_name, t_args, t_status, t_res)
            self.tasks_layout.addWidget(step_card)
            
        self.root_layout.addWidget(self.tasks_container)

    def _build_step_card(self, step_num: int, tool_name: str, args: dict, status: str, result_text: str):
        card = QFrame()
        card.setStyleSheet("""
            QFrame {
                background: rgba(0, 0, 0, 0.45);
                border: 1px solid rgba(255, 255, 255, 0.08);
                border-radius: 8px;
            }
        """)
        c_layout = QVBoxLayout(card)
        c_layout.setContentsMargins(10, 6, 10, 6)
        c_layout.setSpacing(4)
        
        # Action chip header
        s_hdr = QHBoxLayout()
        s_hdr.setContentsMargins(0, 0, 0, 0)
        
        # Friendly action description
        if tool_name == "shell_exec":
            cmd = args.get("command", "") if isinstance(args, dict) else str(args)
            desc = f"Ran command: <code style='color: #67E8F9;'>{cmd[:65]}{'...' if len(cmd) > 65 else ''}</code>"
        elif tool_name in ("file_read", "read_file"):
            fpath = args.get("path", "") if isinstance(args, dict) else str(args)
            desc = f"Explored file: <code style='color: #67E8F9;'>{fpath[:65]}</code>"
        elif tool_name in ("file_write", "write_file"):
            fpath = args.get("path", "") if isinstance(args, dict) else str(args)
            desc = f"Wrote file: <code style='color: #67E8F9;'>{fpath[:65]}</code>"
        elif tool_name in ("file_list", "list_files"):
            desc = "Scanned directory tree"
        elif tool_name == "web_search":
            q = args.get("query", "") if isinstance(args, dict) else str(args)
            desc = f"Searched web: <span style='color: #67E8F9;'>\"{q[:50]}\"</span>"
        else:
            desc = f"Action: <span style='color: #67E8F9;'>{tool_name}</span>"
            
        lbl_step = QLabel(f"<span style='color: #94A3B8; font-size: 10px;'>#{step_num}</span>  {desc}")
        lbl_step.setStyleSheet("font-size: 11px; color: #E2E8F0; border: none; background: transparent;")
        s_hdr.addWidget(lbl_step, stretch=1)
        
        btn_details = QPushButton("› Details")
        btn_details.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_details.setStyleSheet("""
            QPushButton {
                background: transparent; color: #94A3B8; border: none; font-size: 10px; font-weight: bold;
            }
            QPushButton:hover { color: #22D3EE; }
        """)
        s_hdr.addWidget(btn_details)
        c_layout.addLayout(s_hdr)
        
        # Expandable result output
        detail_widget = QWidget()
        detail_widget.setVisible(False)
        d_v = QVBoxLayout(detail_widget)
        d_v.setContentsMargins(0, 4, 0, 2)
        d_v.setSpacing(4)
        
        txt_out = QTextEdit()
        txt_out.setReadOnly(True)
        txt_out.setFont(QFont("Consolas", 9))
        txt_out.setPlainText(result_text.strip() or "(empty stdout)")
        lines = result_text.count("\n") + 1
        txt_out.setFixedHeight(min(180, max(40, lines * 16 + 12)))
        txt_out.setStyleSheet("background: rgba(0,0,0,0.6); color: #4ADE80; border: 1px solid rgba(255,255,255,0.06); border-radius: 6px;")
        d_v.addWidget(txt_out)
        
        def toggle_step(w=detail_widget, b=btn_details):
            is_vis = not w.isVisible()
            w.setVisible(is_vis)
            b.setText("ˇ Hide" if is_vis else "› Details")
            top_p = self.window()
            if hasattr(top_p, "update_all_bubble_geometries"):
                top_p.update_all_bubble_geometries()
                
        btn_details.clicked.connect(toggle_step)
        c_layout.addWidget(detail_widget)
        return card

    def toggle_all(self):
        self.is_expanded = not self.is_expanded
        self.tasks_container.setVisible(self.is_expanded)
        self.btn_toggle_all.setText("▼ Collapse Tasks" if self.is_expanded else "▶ View Tasks")
        top_p = self.window()
        if hasattr(top_p, "update_all_bubble_geometries"):
            top_p.update_all_bubble_geometries()


class AgentToolCard(QFrame):
    """Sleek Liquid-Glass Agent Execution Card for Tool Calls & System Actions with Dynamic Glow Animation."""
    def __init__(self, tool_name: str, args: dict, result_text: str = "", parent=None):
        super().__init__(parent)
        self.tool_name = tool_name
        self.args = args
        self.output_text = result_text
        self.is_expanded = False
        self.pulse_phase = 0.0
        
        # Tool icon mapping
        icons = {
            "file_read": "📄", "file_write": "✏️", "file_list": "📁",
            "code_exec": "⚡", "web_search": "🌐", "shell_exec": "💻"
        }
        self.icon_str = icons.get(tool_name, "🔧")
        
        self.setStyleSheet("""
            QFrame {
                background: qlineargradient(x1:0, y1:0, x2:1, y2:0, stop:0 rgba(22, 14, 42, 0.95), stop:1 rgba(12, 9, 26, 0.95));
                border: 1.5px solid #38BDF8;
                border-radius: 12px;
                margin-top: 4px;
                margin-bottom: 4px;
            }
        """)
        
        layout = QVBoxLayout(self)
        layout.setContentsMargins(12, 8, 12, 8)
        layout.setSpacing(6)
        
        # Header bar
        hdr = QHBoxLayout()
        hdr.setContentsMargins(0, 0, 0, 0)
        hdr.setSpacing(8)
        
        lbl_icon = QLabel(self.icon_str)
        lbl_icon.setStyleSheet("font-size: 15px; border: none; background: transparent;")
        hdr.addWidget(lbl_icon)
        
        lbl_title = QLabel(f"<b>Agent Tool:</b> <span style='color: #38BDF8; font-weight: bold;'>{tool_name}</span>")
        lbl_title.setStyleSheet("font-size: 12px; color: #F8F4FF; border: none; background: transparent;")
        hdr.addWidget(lbl_title)
        
        hdr.addStretch()
        
        self.lbl_status = QLabel("⚡ Executing..." if not result_text else "✓ Completed")
        status_color = "#FBBF24" if not result_text else ("#F87171" if "Error" in result_text[:30] else "#4ADE80")
        self.lbl_status.setStyleSheet(f"color: {status_color}; font-size: 11px; font-weight: bold; border: none; background: transparent;")
        hdr.addWidget(self.lbl_status)
        
        self.btn_toggle = QPushButton("▼ Details")
        self.btn_toggle.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_toggle.setStyleSheet("""
            QPushButton {
                background: rgba(56, 189, 248, 0.18);
                color: #38BDF8; border: 1.2px solid #38BDF8;
                border-radius: 6px; padding: 3px 10px; font-size: 10px; font-weight: bold;
            }
            QPushButton:hover { background: #38BDF8; color: #000000; }
        """)
        self.btn_toggle.clicked.connect(self.toggle_expanded)
        hdr.addWidget(self.btn_toggle)
        
        layout.addLayout(hdr)
        
        # Details & Console Output Frame
        self.details_frame = QFrame()
        self.details_frame.setVisible(False)
        self.details_frame.setStyleSheet("background: rgba(0, 0, 0, 0.5); border: 1px solid rgba(255, 255, 255, 0.08); border-radius: 8px;")
        d_layout = QVBoxLayout(self.details_frame)
        d_layout.setContentsMargins(10, 8, 10, 8)
        d_layout.setSpacing(4)
        
        # Arguments display
        args_str = json.dumps(args, indent=2) if isinstance(args, dict) else str(args)
        lbl_args_head = QLabel("<b>Input Parameters:</b>")
        lbl_args_head.setStyleSheet("color: #94A3B8; font-size: 10px; border: none; background: transparent;")
        d_layout.addWidget(lbl_args_head)
        
        txt_args = QTextEdit()
        txt_args.setPlainText(args_str)
        txt_args.setReadOnly(True)
        txt_args.setFont(QFont("Consolas", 9))
        txt_args.setStyleSheet("background: transparent; color: #E2E8F0; border: none;")
        txt_args.setFixedHeight(min(120, max(36, len(args_str.splitlines()) * 16 + 10)))
        d_layout.addWidget(txt_args)
        
        # Output console
        out_hdr = QHBoxLayout()
        out_hdr.setContentsMargins(0, 0, 0, 0)
        lbl_out_head = QLabel("<b>Execution Console Output:</b>")
        lbl_out_head.setStyleSheet("color: #94A3B8; font-size: 10px; border: none; background: transparent;")
        out_hdr.addWidget(lbl_out_head)
        out_hdr.addStretch()
        
        btn_copy_out = QPushButton("📋 Copy Result")
        btn_copy_out.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_copy_out.setStyleSheet("""
            QPushButton {
                background: rgba(255, 255, 255, 0.12); color: #E2E8F0;
                border-radius: 4px; padding: 2px 8px; font-size: 9px; border: none; font-weight: bold;
            }
            QPushButton:hover { background: #38BDF8; color: #000; }
        """)
        btn_copy_out.clicked.connect(lambda: (
            QApplication.clipboard().setText(self.output_text),
            btn_copy_out.setText("✓ Copied!")
        ))
        out_hdr.addWidget(btn_copy_out)
        d_layout.addLayout(out_hdr)
        
        self.txt_out = QTextEdit()
        self.txt_out.setPlainText(result_text or "Executing tool in background environment...")
        self.txt_out.setReadOnly(True)
        self.txt_out.setFont(QFont("Consolas", 9))
        self.txt_out.setStyleSheet(f"background: transparent; color: {'#F87171' if 'Error' in result_text[:30] else '#4ADE80'}; border: none;")
        lines = len((result_text or "Executing").splitlines())
        self.txt_out.setFixedHeight(min(240, max(60, lines * 16 + 12)))
        d_layout.addWidget(self.txt_out)
        
        layout.addWidget(self.details_frame)

    def set_result(self, result_text: str, is_error: bool = False):
        self.output_text = result_text
        if is_error or "Error" in result_text[:30]:
            self.lbl_status.setText("⚠️ Failed")
            self.lbl_status.setStyleSheet("color: #F87171; font-size: 11px; font-weight: bold; border: none;")
            self.txt_out.setStyleSheet("background: transparent; color: #F87171; border: none;")
        else:
            self.lbl_status.setText("✓ Completed")
            self.lbl_status.setStyleSheet("color: #4ADE80; font-size: 11px; font-weight: bold; border: none;")
            self.txt_out.setStyleSheet("background: transparent; color: #4ADE80; border: none;")
            
        self.txt_out.setPlainText(result_text)
        lines = len(result_text.splitlines())
        self.txt_out.setFixedHeight(min(240, max(60, lines * 16 + 12)))

    def toggle_expanded(self):
        self.is_expanded = not self.is_expanded
        self.details_frame.setVisible(self.is_expanded)
        self.btn_toggle.setText("▲ Hide" if self.is_expanded else "▼ Details")
        if self.parent() and hasattr(self.parent(), "updateGeometry"):
            self.parent().updateGeometry()
            if hasattr(self.parent(), "chat_app") and self.parent().chat_app:
                self.parent().chat_app.update_all_bubble_geometries()


class ThinkingCard(QFrame):
    def __init__(self, provider: str = "", model_name: str = "", parent=None):
        super().__init__(parent)
        self.setStyleSheet("""
            QFrame {
                background: qlineargradient(x1:0, y1:0, x2:1, y2:0, stop:0 rgba(32, 18, 52, 0.94), stop:1 rgba(18, 12, 34, 0.94));
                border: 1.5px solid #A855F7;
                border-radius: 12px;
            }
        """)
        layout = QHBoxLayout(self)
        layout.setContentsMargins(14, 8, 14, 8)
        layout.setSpacing(10)

        self.spinner = QLabel("✦")
        self.spinner.setStyleSheet("font-size: 18px; border: none; background: transparent;")
        layout.addWidget(self.spinner)

        init_msg = "Cel is analyzing request & context..."
        if provider and model_name:
            init_msg = f"Connecting to {provider} ({model_name})..."
        elif provider:
            init_msg = f"Connecting to {provider}..."

        self.lbl_text = QLabel(init_msg)
        self.lbl_text.setStyleSheet("color: #E9D5FF; font-size: 12px; font-weight: bold; border: none; background: transparent;")
        layout.addWidget(self.lbl_text)
        layout.addStretch()

        self.lbl_dots = QLabel("✦ • •")
        self.lbl_dots.setStyleSheet("color: #C084FC; font-size: 13px; font-weight: bold; border: none; background: transparent;")
        layout.addWidget(self.lbl_dots)

        self.dot_frames = ["✦ • •", "• ✦ •", "• • ✦", "✦ ✦ ✦"]
        self.dot_idx = 0

        self.timer = QTimer(self)
        self.timer.timeout.connect(self._tick)
        self.timer.start(350)

    def set_status(self, text: str):
        if not text:
            return
        icon = "⚡"
        if "Loading" in text or "RAM" in text or "weights" in text:
            icon = "⏳"
        elif "Generating" in text or "Local" in text:
            icon = "🧠"
        elif "Connecting" in text:
            icon = "📡"
        elif "Agent" in text or "agent" in text:
            icon = "🤖"
        elif "Running" in text or "shell_exec" in text or "exec" in text:
            icon = "🔧"
        elif "Tool" in text:
            icon = "🛠️"
        self.spinner.setText(icon)
        self.lbl_text.setText(text)

    def _tick(self):
        self.dot_idx = (self.dot_idx + 1) % len(self.dot_frames)
        self.lbl_dots.setText(self.dot_frames[self.dot_idx])

class ChatInputEdit(QTextEdit):
    returnPressed = Signal()
    filePasted = Signal()
    historyUp = Signal()
    historyDown = Signal()

    def __init__(self, parent=None):
        super().__init__(parent)
        self.setAcceptRichText(False)
        self.setLineWrapMode(QTextEdit.LineWrapMode.WidgetWidth)
        self.history = []
        self.history_index = -1
        self.current_draft = ""
        self.document().documentLayout().documentSizeChanged.connect(self.auto_resize)

    def text(self) -> str:
        return self.toPlainText()

    def clear(self):
        self.setPlainText("")
        self.auto_resize()
        parent = self.parent()
        if parent:
            parent.setFixedHeight(58)

    def auto_resize(self):
        doc_h = int(self.document().size().height())
        new_h = max(38, min(140, doc_h + 10))
        self.setFixedHeight(new_h)
        # Also resize parent input pill to accommodate growing text
        parent = self.parent()
        if parent:
            parent.setFixedHeight(new_h + 20)

    def add_history(self, text: str):
        if text.strip() and (not self.history or self.history[-1] != text.strip()):
            self.history.append(text.strip())
        self.history_index = -1
        self.current_draft = ""

    def keyPressEvent(self, event):
        key = event.key()
        mods = event.modifiers()

        # Enter to send (without Shift)
        if key in (Qt.Key.Key_Return, Qt.Key.Key_Enter) and not (mods & Qt.KeyboardModifier.ShiftModifier):
            self.returnPressed.emit()
            return

        # Up/Down for history navigation only at first/last line
        elif key == Qt.Key.Key_Up:
            cursor = self.textCursor()
            if cursor.blockNumber() == 0 and cursor.positionInBlock() == 0:
                self._nav_history(1)
                return
        elif key == Qt.Key.Key_Down:
            cursor = self.textCursor()
            if cursor.blockNumber() == self.document().blockCount() - 1 and cursor.positionInBlock() == len(cursor.block().text()):
                self._nav_history(-1)
                return

        # Play animalese typing sound for user input (moved from Cel's voice)
        if key not in (Qt.Key.Key_Shift, Qt.Key.Key_Control, Qt.Key.Key_Alt, Qt.Key.Key_Meta,
                       Qt.Key.Key_CapsLock, Qt.Key.Key_Escape, Qt.Key.Key_Tab,
                       Qt.Key.Key_Backspace, Qt.Key.Key_Delete, Qt.Key.Key_Home,
                       Qt.Key.Key_End, Qt.Key.Key_PageUp, Qt.Key.Key_PageDown,
                       Qt.Key.Key_Left, Qt.Key.Key_Right, Qt.Key.Key_Up, Qt.Key.Key_Down):
            # Only play for actual character input
            if event.text() and len(event.text()) == 1:
                main_win = self.window()
                if main_win and hasattr(main_win, "settings"):
                    mode = main_win.settings.get("typing_sound_mode", "Normal (UI clicks)")
                    if mode == "Cel Melodi (Musical chirps)":
                        play_animalese_chirp(seed_char=event.text(), enabled=main_win.settings.get("animalese_voice", True))
                    elif mode == "Normal (UI clicks)":
                        play_ui_sound("type", 0.25)

        # Explicitly allow standard navigation keys to pass through to QTextEdit
        # This ensures Ctrl+Left/Right, Home, End, Ctrl+Home/End, etc. work
        super().keyPressEvent(event)

    def _nav_history(self, direction: int):
        if not self.history:
            return
        if self.history_index == -1 and direction == 1:
            self.current_draft = self.toPlainText()
            self.history_index = len(self.history) - 1
            self.setPlainText(self.history[self.history_index])
        elif self.history_index != -1:
            new_idx = self.history_index - direction
            if 0 <= new_idx < len(self.history):
                self.history_index = new_idx
                self.setPlainText(self.history[self.history_index])
            elif new_idx >= len(self.history):
                self.history_index = -1
                self.setPlainText(self.current_draft)

    def insertFromMimeData(self, source):
        if source.hasImage() or source.hasUrls() or (source.hasText() and len(source.text()) > 1200):
            self.filePasted.emit()
        else:
            super().insertFromMimeData(source)

class MessageBubbleNew(QWidget):
    def __init__(self, role, content, meta=None, glass_opacity=0.72, accent_color="#C084FC",
                 attached_images=None, attached_files=None, is_ghost=False, chat_app=None, parent=None):
        super().__init__(parent)
        self.role = role
        self.content = content
        self.meta = meta or {}
        self.glass_opacity = glass_opacity
        self.accent_color = accent_color
        self.attached_images = attached_images or []
        self.attached_files = attached_files or []
        self.is_ghost = is_ghost
        self.chat_app = chat_app
        self.body_label = None
        self.thinking_card = None
        self.info_card = None
        self.info_expanded = False

        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self.setSizePolicy(QSizePolicy.Policy.Preferred, QSizePolicy.Policy.Minimum)
        self.setMinimumWidth(140)
        self.max_allowed_w = 600
        self.init_ui()

    def update_dynamic_width(self, max_allowed_w: int):
        self.max_allowed_w = max_allowed_w
        margin_h = self.layout_v.contentsMargins().left() + self.layout_v.contentsMargins().right()
        text_ideal = 100
        for i in range(self.layout_v.count()):
            item = self.layout_v.itemAt(i)
            w = item.widget() if item else None
            if w and not w.isHidden():
                if isinstance(w, ChatBubbleBody):
                    doc_w = w.get_ideal_width()
                    text_ideal = max(text_ideal, doc_w)
                elif isinstance(w, CodeBlockCard):
                    text_ideal = max(text_ideal, 420)
                elif isinstance(w, ThinkingCard):
                    text_ideal = max(text_ideal, 280)
                elif isinstance(w, ThoughtAccordionCard):
                    text_ideal = max(text_ideal, 500)
                elif self.info_card and w is self.info_card:
                    text_ideal = max(text_ideal, 360)
                elif hasattr(w, "pixmap") and w.pixmap() and not w.pixmap().isNull():
                    text_ideal = max(text_ideal, min(w.pixmap().width(), max_allowed_w))

        # Header min width requirement so buttons, time & slider never clip
        hdr_min = 230 if self.role == "user" else 260
        ideal_total = max(hdr_min, text_ideal + margin_h + 20)
        final_w = min(max(ideal_total, hdr_min), max_allowed_w)
        self.setFixedWidth(final_w)
        
        # Calculate text height for this width
        exact_h = self.heightForWidth(final_w)
        # Never allow the widget to shrink below what the layout items actually need (prevents overlapping)
        actual_h = max(exact_h, self.layout_v.sizeHint().height() + 10)
        self.setFixedHeight(actual_h)
        self.updateGeometry()

    def hasHeightForWidth(self) -> bool:
        return True

    def heightForWidth(self, width: int) -> int:
        margin_v = self.layout_v.contentsMargins().top() + self.layout_v.contentsMargins().bottom()
        margin_h = self.layout_v.contentsMargins().left() + self.layout_v.contentsMargins().right()
        w_inner = max(60, width - margin_h)
        total_h = margin_v
        for i in range(self.layout_v.count()):
            item = self.layout_v.itemAt(i)
            w = item.widget()
            l = item.layout()
            if w and not w.isHidden():
                if w.hasHeightForWidth():
                    total_h += w.heightForWidth(w_inner)
                else:
                    total_h += w.sizeHint().height()
                total_h += self.layout_v.spacing()
            elif l:
                total_h += l.sizeHint().height() + self.layout_v.spacing()
        return total_h + 4

    def sizeHint(self) -> QSize:
        if self.width() > 0:
            return QSize(self.width(), self.heightForWidth(self.width()))
        return super().sizeHint()

    def set_thinking_status(self, text: str):
        if hasattr(self, "thinking_card") and self.thinking_card:
            self.thinking_card.set_status(text)
            if self.chat_app and hasattr(self.chat_app, "update_all_bubble_geometries"):
                self.chat_app.update_all_bubble_geometries()

    def update_stream_text(self, text):
        self.content = text
        if self.thinking_card:
            self.thinking_card.setVisible(False)
            self.thinking_card.deleteLater()
            self.thinking_card = None

        # Clean tool call markers from streaming display
        display_str = text
        while True:
            match = re.search(r'(?:TOOL_CALL|TOOLCALL|\[TOOL_CALL\]|\[TOOLCALL\])\s*:', display_str, re.IGNORECASE)
            if not match:
                break
            json_str, s_idx, e_idx = extract_balanced_json(display_str, match.end())
            if json_str:
                display_str = display_str[:match.start()] + display_str[e_idx:]
            else:
                display_str = display_str[:match.start()] + display_str[match.end():]
                break
        display_str = display_str.strip()
        
        # Real-time Antigravity-style thinking extraction during streaming
        thought_content = ""
        if "<think>" in display_str:
            if "</think>" in display_str:
                m = re.search(r'<think>(.*?)</think>', display_str, flags=re.DOTALL)
                if m:
                    thought_content = m.group(1).strip()
                display_str = re.sub(r'<think>.*?</think>', '', display_str, flags=re.DOTALL).strip()
            else:
                parts = display_str.split("<think>", 1)
                before_think = parts[0].strip()
                thought_content = parts[1].strip()
                display_str = before_think

        # Update or create ThoughtAccordionCard live during streaming
        if thought_content:
            if not hasattr(self, "thought_card") or not self.thought_card:
                self.thought_card = ThoughtAccordionCard(thought_content, parent=self)
                # Insert at top of bubble
                self.layout_v.insertWidget(1 if self.layout_v.count() > 1 else 0, self.thought_card)
            else:
                self.thought_card.set_thoughts(thought_content)
        elif hasattr(self, "thought_card") and self.thought_card and not display_str:
            pass

        if self.body_label:
            self.body_label.setHtmlText(format_cel_markdown(display_str))
        else:
            self.body_label = ChatBubbleBody(format_cel_markdown(display_str), self)
            self.layout_v.addWidget(self.body_label)

        # Trigger dynamic width recalculation
        if self.chat_app and hasattr(self.chat_app, "update_all_bubble_geometries"):
            self.chat_app.update_all_bubble_geometries()
        self.updateGeometry()
        self.adjustSize()

    def init_ui(self):
        is_user = (self.role == "user")
        self.layout_v = QVBoxLayout(self)
        self.layout_v.setContentsMargins(14, 10, 14, 10)
        self.layout_v.setSpacing(6)

        hdr_layout = QHBoxLayout()
        hdr_layout.setContentsMargins(0, 0, 0, 0)
        hdr_layout.setSpacing(8)

        name = "You" if is_user else "Cel"
        name_lbl = QLabel(name)
        name_lbl.setStyleSheet("font-weight: bold; font-size: 11px; color: #C084FC; border: none; background: transparent;")
        time_str = self.meta.get("time", datetime.now().strftime("%H:%M"))
        time_lbl = QLabel(time_str)
        time_lbl.setStyleSheet("font-size: 10px; color: #7C6F98; border: none; background: transparent;")

        hdr_layout.addWidget(name_lbl)
        hdr_layout.addWidget(time_lbl)

        if self.is_ghost:
            ghost_badge = QLabel("🛑 [Stopped]")
            ghost_badge.setStyleSheet("font-size: 10px; font-weight: bold; color: #F87171; border: none;")
            hdr_layout.addWidget(ghost_badge)

        hdr_layout.addStretch()

        btn_style = "QPushButton { background: transparent; border: none; border-radius: 4px; } QPushButton:hover { background: rgba(147, 51, 234, 0.35); }"
        if is_user:
            btn_copy = QPushButton()
            btn_copy.setIcon(QIcon(str(ASSETS_DIR / "copy.png")))
            btn_copy.setIconSize(QSize(15, 15))
            btn_copy.setFixedSize(26, 22)
            btn_copy.setToolTip("Copy message to clipboard")
            btn_copy.setStyleSheet(btn_style)
            btn_copy.clicked.connect(lambda: (
                QApplication.clipboard().setText(self.content),
                self.chat_app.show_toast("Copied to clipboard! 📋", icon="📋") if self.chat_app else None
            ))
            hdr_layout.addWidget(btn_copy)

            btn_edit = QPushButton()
            btn_edit.setIcon(QIcon(str(ASSETS_DIR / "edit.png")))
            btn_edit.setIconSize(QSize(15, 15))
            btn_edit.setFixedSize(26, 22)
            btn_edit.setToolTip("Edit message and regenerate")
            btn_edit.setStyleSheet(btn_style)
            btn_edit.clicked.connect(self._on_user_edit)
            hdr_layout.addWidget(btn_edit)

            self.retry_slider = SlideToRetry()
            self.retry_slider.triggered.connect(self._on_retry)
            hdr_layout.addWidget(self.retry_slider)
        else:
            self.btn_info = QPushButton("✨ Info")
            self.btn_info.setToolTip("✨ View token statistics, generation speed & model capabilities")
            self.btn_info.setStyleSheet("QPushButton { background: rgba(138, 43, 226, 0.25); border: 1px solid rgba(192, 132, 252, 0.35); border-radius: 5px; padding: 1px 8px; font-size: 10px; font-weight: bold; color: #E9D5FF; } QPushButton:hover { background: rgba(138, 43, 226, 0.55); color: #FFFFFF; }")
            self.btn_info.clicked.connect(self.toggle_info_card)
            hdr_layout.addWidget(self.btn_info)

            self.btn_tts = QPushButton()
            self.btn_tts.setIcon(QIcon(str(ASSETS_DIR / "tts.png")))
            self.btn_tts.setIconSize(QSize(16, 16))
            self.btn_tts.setFixedSize(26, 22)
            self.btn_tts.setToolTip("Speak with TTS (Kokoro / Edge)")
            self.btn_tts.setStyleSheet(btn_style)
            self.btn_tts.clicked.connect(self._trigger_tts)
            hdr_layout.addWidget(self.btn_tts)

            btn_copy = QPushButton()
            btn_copy.setIcon(QIcon(str(ASSETS_DIR / "copy.png")))
            btn_copy.setIconSize(QSize(15, 15))
            btn_copy.setFixedSize(26, 22)
            btn_copy.setToolTip("Copy message to clipboard")
            btn_copy.setStyleSheet(btn_style)
            btn_copy.clicked.connect(lambda: (
                QApplication.clipboard().setText(self.content),
                self.chat_app.show_toast("Copied to clipboard! 📋", icon="📋") if self.chat_app else None
            ))
            hdr_layout.addWidget(btn_copy)

            btn_edit = QPushButton()
            btn_edit.setIcon(QIcon(str(ASSETS_DIR / "edit.png")))
            btn_edit.setIconSize(QSize(15, 15))
            btn_edit.setFixedSize(26, 22)
            btn_edit.setToolTip("Copy response into input to edit/refine")
            btn_edit.setStyleSheet(btn_style)
            btn_edit.clicked.connect(lambda: self.chat_app.edit_input.setPlainText(self.content))
            hdr_layout.addWidget(btn_edit)

            btn_branch = QPushButton()
            btn_branch.setIcon(QIcon(str(ASSETS_DIR / "branch.png")))
            btn_branch.setIconSize(QSize(16, 16))
            btn_branch.setFixedSize(26, 22)
            btn_branch.setToolTip("Branch conversation from this point into a new chat session")
            btn_branch.setStyleSheet(btn_style)
            btn_branch.clicked.connect(self._on_branch)
            hdr_layout.addWidget(btn_branch)

        self.layout_v.addLayout(hdr_layout)

        if self.attached_images:
            for img_path in self.attached_images:
                if os.path.exists(img_path):
                    pix = QPixmap(img_path)
                    if not pix.isNull():
                        img_lbl = QLabel()
                        scaled = pix.scaledToWidth(min(380, pix.width()), Qt.TransformationMode.SmoothTransformation)
                        img_lbl.setPixmap(scaled)
                        img_lbl.setStyleSheet("border-radius: 10px; border: 1px solid rgba(255,255,255,0.1);")
                        self.layout_v.addWidget(img_lbl)

        if self.attached_files:
            for f_info in self.attached_files:
                f_card = QFrame()
                f_card.setStyleSheet("background: rgba(0,0,0,0.35); border: 1px solid rgba(255,255,255,0.08); border-radius: 8px;")
                f_h = QHBoxLayout(f_card)
                f_h.setContentsMargins(8, 6, 8, 6)
                f_lbl = QLabel(f"📄 {f_info.get('name', 'File')} ({f_info.get('size_str', '')})")
                f_lbl.setStyleSheet("font-size: 11px; color: #81C784; font-weight: bold; border: none;")
                f_h.addWidget(f_lbl)
                self.layout_v.addWidget(f_card)

        display_text = self.content
        if is_user and display_text.startswith("Name - "):
            display_text = display_text.split("Prompt - ", 1)[-1]

        if not is_user and not display_text:
            model_name = self.meta.get("model", "")
            provider_name = ""
            if self.chat_app and hasattr(self.chat_app, "settings"):
                provider_name = self.chat_app.settings.get("selected_provider", "")
            self.thinking_card = ThinkingCard(provider=provider_name, model_name=model_name, parent=self)
            self.layout_v.addWidget(self.thinking_card)
        else:
        # Parse <think>...</think> tags for Antigravity-style collapsible thoughts
            think_match = re.search(r'<think>(.*?)</think>', display_text, flags=re.DOTALL)
            if think_match:
                thought_content = think_match.group(1).strip()
                display_text = re.sub(r'<think>.*?</think>', '', display_text, flags=re.DOTALL).strip()
                if thought_content:
                    thought_card = ThoughtAccordionCard(thought_content, parent=self)
                    self.layout_v.addWidget(thought_card)

            # Parse agent actions: collect all tool calls into an Antigravity-style unified workflow tray
            pattern = r'<agent_action tool="([^"]+)" args="([^"]+)" status="([^"]+)">(.*?)</agent_action>'
            matches = list(re.finditer(pattern, display_text, flags=re.DOTALL))
            if matches:
                # Extract conversational text by stripping agent_action tags
                clean_conv_text = re.sub(pattern, '', display_text, flags=re.DOTALL).strip()
                
                tool_items = []
                for m in matches:
                    t_name = m.group(1)
                    a_str = m.group(2)
                    st = m.group(3)
                    res = m.group(4)
                    try:
                        args = json.loads(html.unescape(a_str))
                    except Exception:
                        args = {"args": a_str}
                    tool_items.append((t_name, args, st, html.unescape(res)))
                
                # Render unified Antigravity workflow tray
                agent_tray = AntigravityAgentWorkflow(tool_items, parent=self)
                self.layout_v.addWidget(agent_tray)
                
                # Render conversational answer cleanly separated below agent workflow
                if clean_conv_text:
                    self._render_normal_content(clean_conv_text, is_user)
            else:
                self._render_normal_content(display_text, is_user)

        self.adjustSize()
        self.updateGeometry()

    def _render_normal_content(self, display_text, is_user):
        # Detect image URLs in assistant messages (Gemini often returns image links)
        image_urls = self._extract_image_urls(display_text)
        text_for_display = display_text
        for url in image_urls:
            text_for_display = text_for_display.replace(url, "").strip()
        
        parts = text_for_display.split("```")
        for idx, part in enumerate(parts):
            if idx % 2 == 0:
                clean_chunk = part.strip()
                if clean_chunk:
                    txt_lbl = ChatBubbleBody(format_cel_markdown(clean_chunk), self)
                    self.layout_v.addWidget(txt_lbl)
                    if self.body_label is None:
                        self.body_label = txt_lbl
            else:
                lines = part.split("\n", 1)
                lang = lines[0].strip() or "code"
                code_body = lines[1] if len(lines) > 1 else ""
                card = CodeBlockCard(lang, code_body, self)
                self.layout_v.addWidget(card)
        
        # Add image previews for detected URLs
        if image_urls and not is_user:
            for url in image_urls:
                self._add_image_preview(url)

    def _extract_image_urls(self, text):
        """Extract image URLs from text (Gemini, etc.)"""
        import re
        # Match common image URL patterns
        url_pattern = r'https?://[^\s\)\]\}]+\.(?:png|jpg|jpeg|gif|webp|bmp|svg)(?:\?[^\s\)\]\}]*)?'
        urls = re.findall(url_pattern, text, re.IGNORECASE)
        # Also match markdown image syntax ![alt](url)
        md_pattern = r'!\[.*?\]\((https?://[^\s\)]+)\)'
        urls.extend(re.findall(md_pattern, text, re.IGNORECASE))
        # Deduplicate
        return list(dict.fromkeys(urls))

    def _add_image_preview(self, url):
        """Add an image preview widget for a URL"""
        img_lbl = QLabel()
        img_lbl.setStyleSheet("border-radius: 10px; border: 1px solid rgba(255,255,255,0.1); background: rgba(0,0,0,0.3);")
        img_lbl.setAlignment(Qt.AlignmentFlag.AlignCenter)
        img_lbl.setMinimumHeight(120)
        img_lbl.setMaximumWidth(380)
        
        # Show loading placeholder
        img_lbl.setText("📷 Loading image...")
        img_lbl.setStyleSheet(img_lbl.styleSheet() + " color: #888; font-size: 12px;")
        
        # Load image asynchronously
        def load_image():
            try:
                import urllib.request
                req = urllib.request.Request(url, headers={'User-Agent': 'CelStudio/1.0'})
                with urllib.request.urlopen(req, timeout=10) as resp:
                    data = resp.read()
                pix = QPixmap()
                if pix.loadFromData(data):
                    scaled = pix.scaledToWidth(min(380, pix.width()), Qt.TransformationMode.SmoothTransformation)
                    # Update UI on main thread
                    QTimer.singleShot(0, lambda: self._update_image_preview(img_lbl, scaled, url))
                else:
                    QTimer.singleShot(0, lambda: self._update_image_preview(img_lbl, None, url))
            except Exception as e:
                QTimer.singleShot(0, lambda: self._update_image_preview(img_lbl, None, url, str(e)))
        
        import threading
        threading.Thread(target=load_image, daemon=True).start()
        self.layout_v.addWidget(img_lbl)

    def _update_image_preview(self, label, pixmap, url, error=None):
        try:
            if not label or label.isHidden() or not label.isVisible():
                pass
            if pixmap and not pixmap.isNull():
                label.setPixmap(pixmap)
                label.setText("")
                label.setStyleSheet("border-radius: 10px; border: 1px solid rgba(255,255,255,0.1);")
                # Make clickable for full-screen view
                label.mousePressEvent = lambda e: self._show_fullscreen_image(pixmap, url)
                label.setCursor(Qt.CursorShape.PointingHandCursor)
                label.setToolTip(f"Click to view full-size\n{url}")
            else:
                label.setText(f"📷 Failed to load image\n{url}")
                label.setStyleSheet(label.styleSheet() + " color: #F87171; font-size: 11px;")
        except (RuntimeError, Exception):
            pass

    def _show_fullscreen_image(self, pixmap, url):
        """Show image in full-screen modal"""
        from PySide6.QtWidgets import QDialog, QVBoxLayout, QLabel, QPushButton
        dialog = QDialog(self)
        dialog.setWindowFlags(Qt.WindowType.FramelessWindowHint | Qt.WindowType.Dialog)
        dialog.setStyleSheet("background: rgba(0, 0, 0, 0.95);")
        dialog.setModal(True)
        
        layout = QVBoxLayout(dialog)
        layout.setContentsMargins(0, 0, 0, 0)
        
        img_label = QLabel()
        img_label.setAlignment(Qt.AlignmentFlag.AlignCenter)
        # Scale to fit screen
        screen = QApplication.primaryScreen().geometry()
        max_w = int(screen.width() * 0.9)
        max_h = int(screen.height() * 0.9)
        scaled = pixmap.scaled(max_w, max_h, Qt.AspectRatioMode.KeepAspectRatio, Qt.TransformationMode.SmoothTransformation)
        img_label.setPixmap(scaled)
        layout.addWidget(img_label)
        
        # Close button
        btn_close = QPushButton("✕ Close")
        btn_close.setFixedHeight(40)
        btn_close.setStyleSheet("""
            QPushButton {
                background: rgba(147, 51, 234, 0.7);
                color: white;
                border: none;
                border-radius: 8px;
                font-weight: bold;
                font-size: 13px;
            }
            QPushButton:hover { background: #9333EA; }
        """)
        btn_close.clicked.connect(dialog.accept)
        layout.addWidget(btn_close, alignment=Qt.AlignmentFlag.AlignCenter)
        
        dialog.exec()

    def _on_user_edit(self):
        if self.chat_app:
            self.chat_app.enter_edit_mode(self)

    def _on_retry(self):
        if self.chat_app:
            self.chat_app.retry_message(self)

    def _on_branch(self):
        if self.chat_app:
            self.chat_app.branch_chat_at(self)

    def _trigger_tts(self):
        main_win = self.chat_app
        if not main_win:
            return

        # Toggle stop if this bubble is already playing
        if getattr(main_win, "active_tts_bubble", None) is self:
            main_win.stop_current_tts()
            return

        # If another bubble is speaking, halt it first
        if getattr(main_win, "active_tts_bubble", None) is not None:
            main_win.stop_current_tts()

        skip_asterisks = bool(main_win.settings.get("tts_skip_asterisks", True))
        speak_text = clean_for_tts(self.content, skip_asterisks=skip_asterisks)
        if not speak_text:
            main_win.show_toast("No speakable text found!", icon="⚠️")
            return

        voice_host = main_win.settings.get("voice_host", "Kokoro (Offline)")
        selected_voice = main_win.settings.get("tts_voice", "af_heart" if voice_host == "Kokoro (Offline)" else "en-US-JennyNeural")

        main_win.active_tts_bubble = self
        if hasattr(self, "btn_tts") and self.btn_tts:
            self.btn_tts.setIcon(QIcon())
            self.btn_tts.setText("⏹")
            self.btn_tts.setToolTip("Stop audio playback")
            self.btn_tts.setStyleSheet("""
                QPushButton {
                    background: rgba(239, 68, 68, 0.7);
                    color: #FFFFFF;
                    border: 1.5px solid #EF4444;
                    border-radius: 6px;
                    font-weight: bold;
                    font-size: 13px;
                }
                QPushButton:hover { background: #DC2626; }
            """)

        if not hasattr(main_win, "_tts_threads"):
            main_win._tts_threads = set()

        # Properly parent QThread to main window to prevent garbage collector destroying running C++ thread
        thread = QThread(main_win)
        main_win._tts_threads.add(thread)

        def _on_finished():
            if hasattr(self, "btn_tts") and self.btn_tts:
                self.btn_tts.setText("")
                self.btn_tts.setIcon(QIcon(str(ASSETS_DIR / "tts.png")))
                self.btn_tts.setIconSize(QSize(16, 16))
                self.btn_tts.setToolTip("Speak with TTS (Kokoro / Edge)")
                self.btn_tts.setStyleSheet("""
                    QPushButton { background: transparent; border: none; border-radius: 4px; padding: 2px; }
                    QPushButton:hover { background: rgba(147, 51, 234, 0.3); }
                """)
            if getattr(main_win, "active_tts_bubble", None) is self:
                main_win.active_tts_bubble = None
                main_win.active_tts_worker = None

        if voice_host == "Edge TTS (Online)":
            main_win.show_toast("Edge TTS online audio started...", icon="🔊")
            worker = EdgeTTSStreamingWorker(speak_text, voice=selected_voice)
        else:
            main_win.show_toast("Kokoro offline audio stream started...", icon="🔊")
            worker = KokoroStreamingWorker(speak_text, voice=selected_voice, speed=1.0)

        worker.moveToThread(thread)
        thread.started.connect(worker.run)
        worker.finished.connect(_on_finished)
        worker.finished.connect(thread.quit)
        worker.finished.connect(worker.deleteLater)
        thread.finished.connect(lambda: main_win._tts_threads.discard(thread))
        thread.finished.connect(thread.deleteLater)

        main_win.active_tts_worker = worker
        main_win.active_tts_thread = thread
        thread.start()

    def toggle_info_card(self):
        if not self.info_card:
            self.info_card = QFrame()
            self.info_card.setStyleSheet("QFrame { background: rgba(14, 10, 24, 0.95); border: 1.5px solid #9333EA; border-radius: 8px; } QLabel { color: #E9D5FF; font-size: 11px; border: none; background: transparent; }")
            inf_v = QVBoxLayout(self.info_card)
            inf_v.setContentsMargins(12, 10, 12, 10)

            model_name = self.meta.get("model") or "Cerebras Fast Cloud"
            turn_tokens = self.meta.get("turn_tokens", 0)
            think_time = self.meta.get("think_time", 0.0)
            speed = f"{turn_tokens / max(0.01, think_time):.1f}" if think_time else " - "

            m_lower = model_name.lower()
            if any(k in m_lower for k in ["vision", "vl", "gemini", "gpt-4o", "claude-3", "pixtral"]):
                cap_str = "🖼️ Vision & Multimodal"
                files_str = "Images (.png, .jpg, .webp), Text & Code (.py, .txt, .json, .md)"
            else:
                cap_str = "💬 Conversational Text & Code"
                files_str = "Text, Python, JSON, Markdown, Shell, CSV, Logs"

            for lbl_text in [
                f"🏷️ Model: <b>{model_name}</b>",
                f"✨ Capabilities: <b>{cap_str}</b>",
                f"📂 Files Supported: <b>{files_str}</b>",
                f"🍪 Tokens: <b>{turn_tokens:,}</b>",
                f"⏱️ Think Time: <b>{think_time}s</b>",
                f"⚡ Speed: <b>{speed} tok/s</b>"
            ]:
                lbl = QLabel(lbl_text)
                lbl.setTextFormat(Qt.TextFormat.RichText)
                inf_v.addWidget(lbl)

            # Words & Letters count
            words = len(self.content.split())
            letters = len(self.content)
            lbl_wl = QLabel(f"📝 Words: <b>{words:,}</b>  •  Letters: <b>{letters:,}</b>")
            lbl_wl.setTextFormat(Qt.TextFormat.RichText)
            inf_v.addWidget(lbl_wl)

            self.layout_v.addWidget(self.info_card)
            self.info_card.setVisible(True)
            self.info_expanded = True
            self.btn_info.setText("🔼 Info")
        else:
            self.info_expanded = not self.info_expanded
            self.info_card.setVisible(self.info_expanded)
            self.btn_info.setText("🔼 Info" if self.info_expanded else "✨ Info")

        # Reflow chat geometry cleanly so info card never clips or squishes bubble
        if self.chat_app and hasattr(self.chat_app, "update_all_bubble_geometries"):
            self.chat_app.update_all_bubble_geometries()
            if hasattr(self.chat_app, "scroll_bottom"):
                self.chat_app.scroll_bottom(force=False)
        else:
            self.setFixedHeight(self.heightForWidth(self.width()))
            self.updateGeometry()

    def paintEvent(self, event):
        painter = QPainter(self)
        painter.setRenderHint(QPainter.RenderHint.Antialiasing)
        w, h = self.width(), self.height()
        r = 16.0
        rect = QRectF(1.5, 1.5, w - 3.0, h - 3.0)
        path = QPainterPath()

        r = 24.0 # ultra soft radius
        if self.role == "user":
            path.addRoundedRect(rect, r, r)
            bg = QColor(43, 45, 49, int(self.glass_opacity * 255)) # Liquid glass grey
            border = QColor(255, 255, 255, 12)
        else:
            path.addRoundedRect(rect, r, r)
            if self.is_ghost:
                bg = QColor(30, 31, 34, 120)
                border = QColor(255, 255, 255, 10)
            else:
                bg = QColor(14, 15, 18, int(min(0.9, self.glass_opacity) * 255)) # Liquid glass subtle assistant background
                border = QColor(255, 255, 255, 15)

        painter.setBrush(QBrush(bg))
        if border.alpha() > 0:
            painter.setPen(QPen(border, 1.0))
        else:
            painter.setPen(Qt.PenStyle.NoPen)
        painter.drawPath(path)

# ------------------------------------------------------------------ Main Window
class CelStudioCerebrium(QMainWindow):
    def __init__(self):
        super().__init__()
        self.setWindowTitle("CelStudio Cerebrium")
        self.resize(1180, 750)
        self.setMinimumSize(780, 520)

        self.settings = load_json(F_SETTINGS, DEFAULT_SETTINGS)
        global CURRENT_SOUND_PACK
        CURRENT_SOUND_PACK = self.settings.get("sound_pack", "Modern Cozy & Musical")

        raw_sessions = load_json(F_SESSIONS, {})
        self.sessions = {
            sid: ses for sid, ses in raw_sessions.items()
            if any(m.get("role") in ("user", "assistant") for m in ses.get("memory", []))
        }
        if len(self.sessions) != len(raw_sessions):
            save_json(F_SESSIONS, self.sessions)
        self.presets = load_json(F_PRESETS, {"Default": "You are Cel, a helpful AI assistant. 💕"})
        self.mem_presets = load_json(F_MEMPRESETS, {"Default": ""})
        self.analytics_data = load_json(F_ANALYTICS, {})

        self.providers = {}
        self.models = {}
        self.active_server = "Server 1"
        self.current_sid = None
        self.worker = None
        self.audio_recorder = None
        self.stt_worker = None
        self.dev_memory = self.settings.get("cached_dev_memory", "")
        self.total_tokens = 0
        self.stream_accum = ""
        self.active_stream_bubble = None
        self.ghost_bubble = None  # Temporary preview bubble for stopped generation
        self.pending_attachments = []
        self.active_tts_bubble = None
        self.active_tts_worker = None
        self.active_tts_thread = None
        self.zoom_level = 1.0
        # Edit mode state for Qwen-style message versioning
        self._edit_mode = False
        self._edit_bubble = None      # The bubble being edited
        self._edit_original_content = ""  # Original content for cancel
        self._edit_original_idx = -1    # Original index in memory
        self._edit_version = 0          # Version counter
        self.btn_cancel_edit = None     # Cancel button reference
        self._turn_agent_actions = []   # Accumulated agent actions for current turn history

        self.init_ui()
        self.init_data()

    def init_ui(self):
        # Global CSS Reset & Glowing Neon Saturation for Inputs/Dropdowns
        self.setStyleSheet("""
            QWidget {
                font-family: 'Google Sans', 'Inter', system-ui, sans-serif;
                color: #E3E3E3;
            }
            QLabel {
                border: none;
                background: transparent;
            }
            QToolTip {
                background-color: rgba(20, 15, 35, 0.98);
                color: #F8F4FF;
                border: 1.5px solid #9333EA;
                border-radius: 6px;
                padding: 6px 10px;
                font-size: 11px;
                font-weight: bold;
            }
            QScrollBar:vertical {
                border: none;
                background: rgba(0, 0, 0, 0.15);
                width: 7px;
                margin: 0px;
                border-radius: 3px;
            }
            QScrollBar::handle:vertical {
                background: rgba(147, 51, 234, 0.45);
                min-height: 20px;
                border-radius: 3px;
            }
            QScrollBar::handle:vertical:hover {
                background: rgba(192, 132, 252, 0.75);
            }
            QScrollBar::add-line:vertical, QScrollBar::sub-line:vertical {
                height: 0px;
            }
        """)

        self.wallpaper_surface = WallpaperWidget(self)
        self.setCentralWidget(self.wallpaper_surface)

        root_layout = QHBoxLayout(self.wallpaper_surface)
        root_layout.setContentsMargins(10, 10, 10, 10)
        root_layout.setSpacing(10)

        # ---------------- Left Navigation Drawer
        self.left_drawer = GlassPanel(radius=18)
        self.left_drawer.setFixedWidth(230)
        left_v = QVBoxLayout(self.left_drawer)
        left_v.setContentsMargins(12, 16, 12, 16)
        left_v.setSpacing(8)

        brand_lbl = QLabel("🌀 CelStudio")
        brand_lbl.setStyleSheet("font-size: 18px; font-weight: bold; color: #F8F4FF; border: none; background: transparent;")
        sub_lbl = QLabel("Cerebrium Core")
        sub_lbl.setStyleSheet("font-size: 11px; color: #C084FC; margin-bottom: 8px; border: none; background: transparent;")
        left_v.addWidget(brand_lbl)
        left_v.addWidget(sub_lbl)

        btn_new = QPushButton("  New Chat")
        btn_new.setIcon(QIcon(str(ASSETS_DIR / "new_chat.png")))
        btn_new.setIconSize(QSize(18, 18))
        btn_models = QPushButton("  Model Hub")
        btn_models.setIcon(QIcon(str(ASSETS_DIR / "models.png")))
        btn_models.setIconSize(QSize(18, 18))
        btn_settings = QPushButton("  Settings")
        btn_settings.setIcon(QIcon(str(ASSETS_DIR / "settings.png")))
        btn_settings.setIconSize(QSize(18, 18))
        btn_analytics = QPushButton("  Analytics")
        btn_analytics.setIcon(QIcon(str(ASSETS_DIR / "analytics.png")))
        btn_analytics.setIconSize(QSize(18, 18))
        btn_notes = QPushButton("  Dev Console & Logs")
        btn_notes.setIcon(QIcon(str(ASSETS_DIR / "terminal.png")))
        btn_notes.setIconSize(QSize(18, 18))

        btn_new.clicked.connect(self.new_session)
        btn_models.clicked.connect(self.open_model_hub_view)
        btn_settings.clicked.connect(self.open_settings_view)
        btn_analytics.clicked.connect(self.open_analytics_view)
        btn_notes.clicked.connect(self.open_notes_view)

        for b in (btn_new, btn_models, btn_settings, btn_analytics, btn_notes):
            b.setStyleSheet("""
                QPushButton {
                    background: transparent; color: #F8F4FF;
                    text-align: left; padding: 10px 14px;
                    border-radius: 12px; font-size: 13px; font-weight: bold; border: none;
                }
                QPushButton:hover { background: rgba(255, 255, 255, 0.08); color: #FFFFFF; }
            """)
            left_v.addWidget(b)

        left_v.addStretch()

        self.lbl_drawer_status = QLabel("✦ Cel Core Ready")
        self.lbl_drawer_status.setStyleSheet("font-size: 11px; color: #A8C7FA; font-weight: bold; border: none; background: transparent;")
        self.lbl_drawer_status.setStyleSheet("font-size: 11px; color: #A8C7FA; border: none; background: transparent;")
        self.lbl_token_count = QLabel(f"⚬ {self.total_tokens:,} tokens")
        self.lbl_token_count.setStyleSheet("font-size: 11px; color: #8E918F; border: none; background: transparent;")
        left_v.addWidget(self.lbl_drawer_status)
        left_v.addWidget(self.lbl_token_count)

        # Free RAM button at the very bottom
        btn_free_ram = QPushButton("  Free RAM")
        btn_free_ram.setIcon(QIcon(str(ASSETS_DIR / "gemini_cpu.svg")))
        btn_free_ram.setIconSize(QSize(18, 18))
        btn_free_ram.setStyleSheet("""
            QPushButton {
                background: rgba(239, 68, 68, 0.18); color: #FCA5A5;
                text-align: left; padding: 9px 14px;
                border-radius: 10px; font-size: 12px; font-weight: bold;
                border: 1.5px solid rgba(239, 68, 68, 0.4);
            }
            QPushButton:hover { background: rgba(239, 68, 68, 0.35); border-color: #EF4444; }
        """)
        btn_free_ram.clicked.connect(self.free_all_ram_click)
        left_v.addWidget(btn_free_ram)

        root_layout.addWidget(self.left_drawer)

        # ---------------- Main Central Container
        self.main_container = QWidget()
        main_v = QVBoxLayout(self.main_container)
        main_v.setContentsMargins(0, 0, 0, 0)
        main_v.setSpacing(10)

        # Top Bar
        self.top_bar = GlassPanel(radius=16)
        self.top_bar.setFixedHeight(54)
        top_h = QHBoxLayout(self.top_bar)
        top_h.setContentsMargins(14, 6, 14, 6)

        self.btn_toggle_drawer = QPushButton()
        self.btn_toggle_drawer.setIcon(QIcon(str(ASSETS_DIR / "gemini_menu.svg")))
        self.btn_toggle_drawer.setIconSize(QSize(22, 22))
        self.btn_toggle_drawer.setFixedSize(36, 36)
        self.btn_toggle_drawer.setToolTip("Menu & Options (Click for Zoom, Rename, Sidebar)")
        self.btn_toggle_drawer.setStyleSheet("background: transparent; border-radius: 18px; color: white; border: none;")
        self.btn_toggle_drawer.clicked.connect(lambda: self.show_hamburger_menu())
        self.btn_toggle_drawer.setContextMenuPolicy(Qt.ContextMenuPolicy.CustomContextMenu)
        self.btn_toggle_drawer.customContextMenuRequested.connect(self.show_hamburger_menu)

        # Quick Zoom Controls Pill in Top Bar
        zoom_pill = QFrame()
        zoom_pill.setStyleSheet("QFrame { background: rgba(255,255,255,0.05); border: 1px solid rgba(147, 51, 234, 0.35); border-radius: 10px; padding: 2px; }")
        z_h = QHBoxLayout(zoom_pill)
        z_h.setContentsMargins(4, 2, 4, 2)
        z_h.setSpacing(2)

        self.btn_zoom_out = QPushButton("−")
        self.btn_zoom_out.setFixedSize(22, 22)
        self.btn_zoom_out.setToolTip("Zoom out (Ctrl + Scroll Down)")
        self.btn_zoom_out.setStyleSheet("QPushButton { background: transparent; color: #E9D5FF; font-weight: bold; border: none; font-size: 13px; } QPushButton:hover { background: rgba(147, 51, 234, 0.5); border-radius: 4px; }")
        self.btn_zoom_out.clicked.connect(lambda: self.adjust_zoom(-0.08))

        self.lbl_zoom = QPushButton("100%")
        self.lbl_zoom.setToolTip("Reset Zoom to 100% (Ctrl + 0)")
        self.lbl_zoom.setStyleSheet("QPushButton { background: transparent; color: #C084FC; font-weight: bold; font-size: 10px; border: none; padding: 0 4px; } QPushButton:hover { color: #FFFFFF; }")
        self.lbl_zoom.clicked.connect(lambda: self.set_zoom(1.0))

        self.btn_zoom_in = QPushButton("+")
        self.btn_zoom_in.setFixedSize(22, 22)
        self.btn_zoom_in.setToolTip("Zoom in (Ctrl + Scroll Up)")
        self.btn_zoom_in.setStyleSheet("QPushButton { background: transparent; color: #E9D5FF; font-weight: bold; border: none; font-size: 13px; } QPushButton:hover { background: rgba(147, 51, 234, 0.5); border-radius: 4px; }")
        self.btn_zoom_in.clicked.connect(lambda: self.adjust_zoom(0.08))

        z_h.addWidget(self.btn_zoom_out)
        z_h.addWidget(self.lbl_zoom)
        z_h.addWidget(self.btn_zoom_in)

        self.model_selector = QComboBox()
        self.model_selector.setSizeAdjustPolicy(QComboBox.SizeAdjustPolicy.AdjustToMinimumContentsLengthWithIcon)
        self.model_selector.setMinimumContentsLength(10)
        self.model_selector.setMinimumWidth(100)
        self.model_selector.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Fixed)
        self.model_selector.setEditable(False)
        self.model_selector.setInsertPolicy(QComboBox.InsertPolicy.NoInsert)
        self.model_selector.setStyleSheet("""
            QComboBox {
                background: rgba(14, 10, 24, 0.85); color: #F8F4FF;
                border: 1.5px solid #9333EA; border-radius: 10px; padding: 5px 8px; font-size: 11px;
            }
            QComboBox::drop-down { border: none; width: 20px; }
            QComboBox QAbstractItemView {
                background: rgba(18, 12, 32, 0.96); border: 1.5px solid #A855F7; border-radius: 8px;
                color: #F0E6FF; selection-background-color: #8A2BE2;
            }
        """)
        self.model_selector.currentIndexChanged.connect(self.on_model_changed)

        # Remove the completer since it's not editable anymore
        # self._model_completer = QCompleter(self)
        # self._model_completer.setCompletionMode(QCompleter.CompletionMode.PopupCompletion)
        # self._model_completer.setFilterMode(Qt.MatchFlag.MatchContains)
        # self._model_completer.setCaseSensitivity(Qt.CaseSensitivity.CaseInsensitive)
        # self.model_selector.setCompleter(self._model_completer)
        # self.model_selector.lineEdit().textEdited.connect(self._update_model_completer)

        # Thinking Level Dropdown (for models that support reasoning effort)
        self.combo_thinking = QComboBox()
        self.combo_thinking.addItems(["✦ Auto", "✦ Low", "✦ Medium", "✦ High"])
        self.combo_thinking.setCurrentText(self.settings.get("thinking_level", "🧠 Auto"))
        self.combo_thinking.setMinimumWidth(80)
        self.combo_thinking.setMaximumWidth(115)
        self.combo_thinking.setSizePolicy(QSizePolicy.Policy.Preferred, QSizePolicy.Policy.Fixed)
        self.combo_thinking.setToolTip("Reasoning effort level (for models that support thinking)")
        self.combo_thinking.setStyleSheet("""
            QComboBox {
                background: rgba(14, 10, 24, 0.85); color: #F8F4FF;
                border: 1.5px solid #9333EA; border-radius: 10px; padding: 4px 6px; font-size: 11px;
            }
            QComboBox::drop-down { border: none; width: 0px; }
            QComboBox QAbstractItemView {
                background: rgba(18, 12, 32, 0.96); border: 1.5px solid #A855F7; border-radius: 8px;
                color: #F0E6FF; selection-background-color: #8A2BE2;
            }
        """)
        self.combo_thinking.currentTextChanged.connect(self._on_thinking_changed)

        # Autonomous Agent Mode Quick Toggle Button in Top Bar
        agent_enabled = self.settings.get("agent_mode_enabled", False)
        self.btn_top_agent = QPushButton("✦ Agent: ON" if agent_enabled else "✧ Agent: OFF")
        self.btn_top_agent.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_top_agent.setSizePolicy(QSizePolicy.Policy.Fixed, QSizePolicy.Policy.Fixed)
        self.btn_top_agent.setToolTip("Toggle Autonomous Agent Mode (Direct execution of terminal commands, scripts & system tools)")
        self._update_top_agent_button(agent_enabled)
        self.btn_top_agent.clicked.connect(self.toggle_agent_mode)

        self.lbl_chat_title = QLabel("✦ New Chat")
        self.lbl_chat_title.setMaximumWidth(180)
        self.lbl_chat_title.setStyleSheet("font-weight: bold; font-size: 12px; color: #F8F4FF; margin-left: 6px; border: none;")

        self.lbl_server_badge = QLabel("● Local GGUF Ready")
        self.lbl_server_badge.setStyleSheet("font-size: 11px; color: #A8C7FA; border: none;")

        top_h.addWidget(self.btn_toggle_drawer)
        top_h.addWidget(zoom_pill)
        top_h.addWidget(self.model_selector, stretch=1)
        top_h.addWidget(self.combo_thinking)
        top_h.addWidget(self.btn_top_agent)
        top_h.addWidget(self.lbl_chat_title)
        top_h.addWidget(self.lbl_server_badge)
        top_h.addStretch()

        self.btn_history = QPushButton()
        self.btn_history.setIcon(QIcon(str(ASSETS_DIR / "history.png")))
        self.btn_history.setIconSize(QSize(18, 18))
        self.btn_history.setFixedSize(36, 36)
        self.btn_history.setStyleSheet("background: transparent; border-radius: 18px; border: none;")
        self.btn_history.clicked.connect(self.toggle_right_drawer)
        top_h.addWidget(self.btn_history)

        main_v.addWidget(self.top_bar)

        # Image Preview Bar (ChatGPT/Gemini style - shows above chat when images attached)
        self.image_preview_bar = QFrame()
        self.image_preview_bar.setStyleSheet("""
            QFrame {
                background: rgba(14, 10, 24, 0.85);
                border: 1.5px solid #9333EA;
                border-radius: 12px;
                padding: 8px;
            }
            QLabel { border: none; background: transparent; }
        """)
        self.image_preview_bar.setVisible(False)
        self.image_preview_layout = QHBoxLayout(self.image_preview_bar)
        self.image_preview_layout.setContentsMargins(8, 6, 8, 6)
        self.image_preview_layout.setSpacing(8)
        main_v.addWidget(self.image_preview_bar)

        # Central Stacked Views
        self.central_stack = QStackedWidget()

        # Page 0: Chat Workspace
        self.chat_workspace = QWidget()
        chat_ws_v = QVBoxLayout(self.chat_workspace)
        chat_ws_v.setContentsMargins(0, 0, 0, 0)
        chat_ws_v.setSpacing(8)

        self.chat_substack = QStackedWidget()

        # Welcome Widget with Multi-Kaomoji Orb
        self.welcome_widget = QWidget()
        wel_v = QVBoxLayout(self.welcome_widget)
        wel_v.setAlignment(Qt.AlignmentFlag.AlignCenter)
        wel_v.setSpacing(12)

        self.animated_orb = AnimatedFaceOrb(theme_accent=THEME_COLORS.get(self.active_server, THEME_COLORS["Server 1"])["accent"])
        wel_title = QLabel("Hello")
        wel_title.setStyleSheet("font-size: 32px; font-weight: bold; color: #F8F4FF; border: none;")
        wel_sub = QLabel("What's on your mind today?")
        wel_sub.setStyleSheet("font-size: 15px; color: #C084FC; border: none;")

        wel_v.addWidget(self.animated_orb, alignment=Qt.AlignmentFlag.AlignCenter)
        wel_v.addWidget(wel_title, alignment=Qt.AlignmentFlag.AlignCenter)
        wel_v.addWidget(wel_sub, alignment=Qt.AlignmentFlag.AlignCenter)
        self.chat_substack.addWidget(self.welcome_widget)

        # Chat History Scroll (Frame-Perfect Anchor Engine)
        self.chat_scroll = QScrollArea()
        self.chat_scroll.setWidgetResizable(True)
        self.chat_scroll.setFrameShape(QFrame.Shape.NoFrame)
        self.chat_scroll.setStyleSheet("background: transparent; border: none;")
        self._auto_scroll_anchored = True
        self.chat_scroll.verticalScrollBar().rangeChanged.connect(self._on_scroll_range_changed)
        self.chat_scroll.verticalScrollBar().valueChanged.connect(self._on_scroll_value_changed)
        self.chat_scroll.viewport().installEventFilter(self)

        self.chat_content = QWidget()
        self.chat_content.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self.chat_layout = QVBoxLayout(self.chat_content)
        self.chat_layout.setContentsMargins(16, 12, 16, 12)
        self.chat_layout.setSpacing(14)
        self.chat_layout.addStretch(1)
        self.chat_scroll.setWidget(self.chat_content)
        self.chat_substack.addWidget(self.chat_scroll)

        chat_ws_v.addWidget(self.chat_substack, stretch=1)

        # STT Choice Card
        self.stt_choice_card = STTChoiceCard(self)
        self.stt_choice_card.text_chosen.connect(self.on_stt_text_chosen)
        chat_ws_v.addWidget(self.stt_choice_card)

        # Emoji Picker
        self.emoji_picker = EmojiPickerWidgetNew(self.main_container)
        self.emoji_picker.emoji_selected.connect(self.insert_emoji)
        self.emoji_picker.setVisible(False)

        # Attachment Preview Strip
        self.attachment_strip = QFrame()
        self.attachment_strip.setFixedHeight(50)
        self.attachment_strip.setStyleSheet("background: rgba(14, 10, 24, 0.9); border: 1.5px solid #9333EA; border-radius: 12px;")
        self.attachment_h = QHBoxLayout(self.attachment_strip)
        self.attachment_h.setContentsMargins(8, 4, 8, 4)
        self.attachment_h.setSpacing(8)
        self.attachment_strip.setVisible(False)
        chat_ws_v.addWidget(self.attachment_strip)

        # Telegram-Style Input Dock (Clicking anywhere highlights input!)
        self.input_pill = GlassPanel(radius=28)
        self.input_pill.setMinimumHeight(58)
        self.input_pill.mousePressEvent = self.on_pill_clicked
        pill_h = QHBoxLayout(self.input_pill)
        pill_h.setContentsMargins(10, 6, 12, 6)
        pill_h.setSpacing(8)

        self.btn_attach = QPushButton()
        self.btn_attach.setIcon(QIcon(str(ASSETS_DIR / "attach.png")))
        self.btn_attach.setIconSize(QSize(18, 18))
        self.btn_attach.setFixedSize(36, 36)
        self.btn_attach.setStyleSheet("""
            QPushButton {
                background: rgba(255,255,255,0.06); border-radius: 18px; font-size: 16px; color: white; border: none;
            }
            QPushButton:hover { background: rgba(147, 51, 234, 0.5); }
        """)
        self.btn_attach.clicked.connect(self.show_attach_menu)

        self.btn_emoji = QPushButton()
        self.btn_emoji.setIcon(QIcon(str(ASSETS_DIR / "gemini_plus.svg")))
        self.btn_emoji.setIconSize(QSize(22, 22))
        self.btn_emoji.setFixedSize(36, 36)
        self.btn_emoji.setStyleSheet("""
            QPushButton {
                background: rgba(255,255,255,0.06); border-radius: 18px; font-size: 16px; color: white; border: none;
            }
            QPushButton:hover { background: rgba(147, 51, 234, 0.5); }
        """)
        self.btn_emoji.clicked.connect(self.toggle_emoji_picker)

        self.edit_input = ChatInputEdit(self.input_pill)
        self.edit_input.setPlaceholderText("Message CelStudio Cerebrium...")
        self.edit_input.returnPressed.connect(self.on_send_clicked)
        self.edit_input.filePasted.connect(self.handle_paste)
        self.edit_input.setStyleSheet("""
            QTextEdit {
                background: transparent; color: #F8F4FF; border: none; font-size: 14px; padding: 4px 8px;
            }
        """)
        self.edit_input.setMinimumHeight(38)

        self.btn_mic = QPushButton()
        self.btn_mic.setIcon(QIcon(str(ASSETS_DIR / "gemini_mic.svg")))
        self.btn_mic.setIconSize(QSize(22, 22))
        self.btn_mic.setFixedSize(36, 36)
        self.btn_mic.setStyleSheet("""
            QPushButton {
                background: rgba(255,255,255,0.06); border-radius: 18px; font-size: 16px; color: white; border: none;
            }
            QPushButton:hover { background: rgba(147, 51, 234, 0.5); }
        """)
        self.btn_mic.clicked.connect(self.toggle_voice_input)

        # Cancel edit button (hidden by default, shown when editing a message)
        self.btn_cancel_edit = QPushButton("✕ Cancel")
        self.btn_cancel_edit.setFixedSize(80, 36)
        self.btn_cancel_edit.setStyleSheet("""
            QPushButton {
                background: rgba(239, 68, 68, 0.7);
                border: 1.5px solid #EF4444;
                border-radius: 18px;
                padding: 4px 10px;
                font-weight: bold;
                font-size: 12px;
                color: #FFFFFF;
            }
            QPushButton:hover { background: #DC2626; }
        """)
        self.btn_cancel_edit.setToolTip("Cancel editing and restore original message")
        self.btn_cancel_edit.clicked.connect(self.cancel_edit_mode)
        self.btn_cancel_edit.setVisible(False)

        self.btn_stop = QPushButton("■ Stop")
        self.btn_stop.setStyleSheet("""
            QPushButton {
                background: qlineargradient(x1:0, y1:0, x2:1, y2:1, stop:0 #EF4444, stop:1 #DC2626);
                border: 1.5px solid #F87171; border-radius: 14px; padding: 6px 14px; font-weight: bold; color: white;
            }
            QPushButton:hover { background: #DC2626; }
        """)
        self.btn_stop.setVisible(False)
        self.btn_stop.clicked.connect(self.stop_generation)

        self.btn_send = QPushButton()
        self.btn_send.setIcon(QIcon(str(ASSETS_DIR / "send.png")))
        self.btn_send.setIconSize(QSize(18, 18))
        self.btn_send.setFixedSize(38, 38)
        self.btn_send.setStyleSheet("""
            QPushButton {
                background: qlineargradient(x1:0, y1:0, x2:1, y2:1, stop:0 #8A2BE2, stop:1 #C084FC);
                border: 1.5px solid #E879F9; border-radius: 19px; font-size: 15px; color: white;
            }
            QPushButton:hover { background: #A855F7; }
        """)
        self.btn_send.clicked.connect(self.on_send_clicked)

        pill_h.addWidget(self.btn_attach)
        pill_h.addWidget(self.btn_emoji)
        pill_h.addWidget(self.edit_input, stretch=1)
        pill_h.addWidget(self.btn_mic)
        pill_h.addWidget(self.btn_cancel_edit)
        pill_h.addWidget(self.btn_stop)
        pill_h.addWidget(self.btn_send)

        chat_ws_v.addWidget(self.input_pill)
        self.central_stack.addWidget(self.chat_workspace)

        # Inbuilt View Pages
        self.model_hub_view = ModelManagerWidgetNew(self.settings, self.providers, self.models, chat_app=self)
        self.model_hub_view.back_to_chat.connect(self.show_chat_view)
        self.model_hub_view.model_selected.connect(self.set_active_model)
        self.central_stack.addWidget(self.model_hub_view)

        self.settings_view = SettingsWidgetNew(self.settings)
        self.settings_view.back_to_chat.connect(self.show_chat_view)
        self.settings_view.saved.connect(self.on_settings_saved)
        self.central_stack.addWidget(self.settings_view)

        self.analytics_view = AnalyticsWidget(self.analytics_data)
        self.analytics_view.back_to_chat.connect(self.show_chat_view)
        self.central_stack.addWidget(self.analytics_view)

        self.dev_notes_view = DevNotesWidget()
        self.dev_notes_view.back_to_chat.connect(self.show_chat_view)
        self.central_stack.addWidget(self.dev_notes_view)

        main_v.addWidget(self.central_stack, stretch=1)
        root_layout.addWidget(self.main_container, stretch=1)

        # ---------------- Right Recent Chats Drawer
        self.right_drawer = GlassPanel(radius=18)
        self.right_drawer.setFixedWidth(0)
        self.right_drawer.setVisible(False)
        right_v = QVBoxLayout(self.right_drawer)
        right_v.setContentsMargins(12, 16, 12, 16)
        right_v.setSpacing(8)

        rh_box = QHBoxLayout()
        r_lbl = QLabel("Recent Chats")
        r_lbl.setStyleSheet("font-size: 16px; font-weight: bold; color: #F8F4FF; border: none; background: transparent;")
        btn_close_r = QPushButton("✕")
        btn_close_r.setFixedSize(24, 24)
        btn_close_r.setStyleSheet("background: transparent; color: #C084FC; font-weight: bold; border: none;")
        btn_close_r.clicked.connect(self.toggle_right_drawer)
        rh_box.addWidget(r_lbl)
        rh_box.addStretch()
        rh_box.addWidget(btn_close_r)
        right_v.addLayout(rh_box)

        self.search_history = QLineEdit()
        self.search_history.setPlaceholderText("Search...")
        self.search_history.setStyleSheet("""
            QLineEdit {
                background: rgba(14, 10, 24, 0.85); color: #F8F4FF;
                border: 1.5px solid #9333EA; border-radius: 8px; padding: 6px 10px; font-size: 12px;
            }
            QLineEdit:focus { border: 1.5px solid #E879F9; }
        """)
        self.search_history.textChanged.connect(self.filter_history_items)
        right_v.addWidget(self.search_history)

        self.hist_scroll = QScrollArea()
        self.hist_scroll.setWidgetResizable(True)
        self.hist_scroll.setFrameShape(QFrame.Shape.NoFrame)
        self.hist_scroll.setHorizontalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAlwaysOff)
        self.hist_scroll.setStyleSheet("background: transparent; border: none;")
        self.hist_content = QWidget()
        self.hist_content.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self.hist_layout = QVBoxLayout(self.hist_content)
        self.hist_layout.setContentsMargins(0, 0, 0, 0)
        self.hist_layout.setSpacing(4)
        self.hist_scroll.setWidget(self.hist_content)
        right_v.addWidget(self.hist_scroll, stretch=1)

        root_layout.addWidget(self.right_drawer)

        # Drawer Animations
        self.anim_left = QPropertyAnimation(self.left_drawer, b"drawer_width")
        self.anim_left.setDuration(220)
        self.anim_left.setEasingCurve(QEasingCurve.Type.InOutQuad)
        self.anim_left.valueChanged.connect(lambda _: self.wallpaper_surface.update())

        self.anim_right = QPropertyAnimation(self.right_drawer, b"drawer_width")
        self.anim_right.setDuration(220)
        self.anim_right.setEasingCurve(QEasingCurve.Type.InOutQuad)
        self.anim_right.valueChanged.connect(lambda _: self.wallpaper_surface.update())

        self.toast = GlassToast(self)

        tint = self.settings.get("wallpaper_tint", 0.68)
        self.wallpaper_surface.set_theme_and_tint(self.active_server, tint)

    def on_pill_clicked(self, event):
        self.edit_input.setFocus()
        cursor = self.edit_input.textCursor()
        cursor.movePosition(QTextCursor.MoveOperation.End)
        self.edit_input.setTextCursor(cursor)

    def show_toast(self, msg, icon="✨", duration=2600):
        self.toast.show_toast(msg, icon=icon, duration_ms=duration)

    def stop_current_tts(self):
        """Stop any currently playing TTS audio without blocking main GUI thread."""
        # Stop the worker if running
        if hasattr(self, "active_tts_worker") and self.active_tts_worker:
            try:
                self.active_tts_worker.stop()
            except Exception:
                pass
            self.active_tts_worker = None
        
        # Stop the thread safely (asynchronous quit, never block GUI thread with wait)
        if hasattr(self, "active_tts_thread") and self.active_tts_thread:
            try:
                if self.active_tts_thread.isRunning():
                    self.active_tts_thread.quit()
            except Exception:
                pass
            self.active_tts_thread = None
        
        # Reset the bubble's button
        if hasattr(self, "active_tts_bubble") and self.active_tts_bubble:
            bubble = self.active_tts_bubble
            if hasattr(bubble, "btn_tts") and bubble.btn_tts:
                bubble.btn_tts.setText("")
                bubble.btn_tts.setIcon(QIcon(str(ASSETS_DIR / "tts.png")))
                bubble.btn_tts.setIconSize(QSize(16, 16))
                bubble.btn_tts.setToolTip("Speak with TTS")
                bubble.btn_tts.setStyleSheet("""
                    QPushButton { background: transparent; border: none; border-radius: 4px; padding: 2px; }
                    QPushButton:hover { background: rgba(147, 51, 234, 0.3); }
                """)
            self.active_tts_bubble = None

    def show_chat_view(self):
        self.central_stack.setCurrentIndex(0)

    def open_model_hub_view(self):
        play_ui_sound("click", 0.5)
        self.model_hub_view.models = dict(self.models)
        self.model_hub_view.settings = dict(self.settings)
        self.model_hub_view.on_prov_selected(self.model_hub_view.combo_prov.currentText())
        if self.model_hub_view.view_mode != "key_selected":
            self.model_hub_view.refresh_model_rows()
        self.model_hub_view.refresh_all_extra_lists()
        self.central_stack.setCurrentIndex(1)

    def open_settings_view(self):
        play_ui_sound("click", 0.5)
        self.central_stack.setCurrentIndex(2)

    def open_analytics_view(self):
        play_ui_sound("click", 0.5)
        self.central_stack.setCurrentIndex(3)

    def open_notes_view(self):
        play_ui_sound("click", 0.5)
        self.central_stack.setCurrentIndex(4)

    def toggle_left_drawer(self):
        play_ui_sound("open" if self.left_drawer.width() == 0 else "close", 0.5)
        w = 0 if self.left_drawer.width() > 50 else 230
        self.anim_left.stop()
        self.anim_left.setStartValue(self.left_drawer.width())
        self.anim_left.setEndValue(w)
        self.anim_left.start()

    def resizeEvent(self, event):
        super().resizeEvent(event)
        if hasattr(self, 'emoji_picker') and self.emoji_picker:
            self.emoji_picker.move(20, max(20, self.main_container.height() - 340))
        
        # Responsive top panel handling so elements never collide or clip
        w = self.width()
        if hasattr(self, 'lbl_server_badge') and self.lbl_server_badge:
            self.lbl_server_badge.setVisible(w >= 880)
        if hasattr(self, 'lbl_chat_title') and self.lbl_chat_title:
            self.lbl_chat_title.setVisible(w >= 680)

        self.update_all_bubble_geometries()

    def toggle_right_drawer(self):
        play_ui_sound("open" if self.right_drawer.width() == 0 else "close", 0.5)
        if self.right_drawer.width() == 0:
            self.right_drawer.setVisible(True)
            self.anim_right.stop()
            self.anim_right.setStartValue(0)
            self.anim_right.setEndValue(250)
            self.anim_right.start()
        else:
            self.anim_right.stop()
            self.anim_right.setStartValue(self.right_drawer.width())
            self.anim_right.setEndValue(0)
            self.anim_right.finished.connect(lambda: self.right_drawer.setVisible(False) if self.right_drawer.width() == 0 else None)
            self.anim_right.start()

    def free_all_ram_click(self):
        """Action for Free RAM button at bottom of drawer"""
        freed = free_all_ram()
        play_ui_sound("click", 0.5)
        if freed:
            self.lbl_server_badge.setText("🧹 GGUF Unloaded")
            self.show_toast("GGUF unloaded, Python caches & RAM trimmed! 🧹✨", icon="🧹")
        else:
            self.show_toast("Python GC & system memory pages trimmed! 🧹", icon="🧹")

    def toggle_emoji_picker(self):
        play_ui_sound("pop", 0.5)
        self.emoji_picker.setVisible(not self.emoji_picker.isVisible())
        if self.emoji_picker.isVisible():
            self.emoji_picker.raise_()

    def insert_emoji(self, emo):
        self.edit_input.insertPlainText(emo)
        self.edit_input.setFocus()
        play_ui_sound("type", 0.4)

    def on_stt_text_chosen(self, text):
        self.edit_input.setPlainText(text)
        self.edit_input.setFocus()

    def on_settings_saved(self, new_settings):
        global CURRENT_SOUND_PACK
        if (_LLAMA_CACHE.get("instance") is not None and (
            _LLAMA_CACHE.get("n_ctx") != new_settings.get("offline_n_ctx") or
            _LLAMA_CACHE.get("n_threads") != new_settings.get("offline_threads") or
            _LLAMA_CACHE.get("n_gpu_layers") != new_settings.get("offline_gpu_layers")
        )):
            unload_llama()
        self.settings = dict(new_settings)
        CURRENT_SOUND_PACK = self.settings.get("sound_pack", "Modern Cozy & Musical")
        tint = self.settings.get("wallpaper_tint", 0.68)
        self.wallpaper_surface.set_theme_and_tint(self.active_server, tint)
        self.show_toast("Preferences saved successfully! 💖", icon="✓")
        self.show_chat_view()

    def closeEvent(self, event):
        """Clean up TTS and threads on window close."""
        self.stop_current_tts()
        # Stop any other running workers
        if hasattr(self, "worker") and self.worker and self.worker.isRunning():
            self.worker.terminate()
            self.worker.wait(1000)
        if hasattr(self, "audio_recorder") and self.audio_recorder and self.audio_recorder.is_recording:
            self.audio_recorder.stop()
        if hasattr(self, "stt_worker") and self.stt_worker and self.stt_worker.isRunning():
            self.stt_worker.terminate()
            self.stt_worker.wait(1000)
        # Stop preload thread if running
        if hasattr(self, "_kokoro_preload_thread") and self._kokoro_preload_thread:
            self._kokoro_preload_thread.quit()
            self._kokoro_preload_thread.wait(1000)
        super().closeEvent(event)

    def rebuild_available_models(self):
        self.models.clear()
        keys = self.settings.get("user_custom_keys", {})
        discovered_map = self.settings.get("all_discovered_models", {})
        banned_models = self.settings.get("banned_models", [])

        def normalize_model_str(s: str) -> str:
            """Clean spaces, dashes, underscores, dots to alphanumeric lowercase for smart universal matching."""
            return re.sub(r'[^a-zA-Z0-9]', '', s).lower()

        def is_banned(model_name: str) -> bool:
            """Check if model name matches any banned pattern smartly across any provider."""
            norm_name = normalize_model_str(model_name)
            for banned in banned_models:
                norm_banned = normalize_model_str(banned)
                if norm_banned and (norm_banned in norm_name or norm_name in norm_banned):
                    return True
            return False

        for prov_name, p_data in PROVIDER_DEFS.items():
            if keys.get(prov_name):
                models_list = discovered_map.get(prov_name) or p_data.get("default_models", [])
                seen_prov = set()
                for m in models_list:
                    if not m or not isinstance(m, str):
                        continue
                    clean_m = m.strip()
                    clean_m = re.sub(r'^(⚡|📁|Offline:|\s)+', '', clean_m).strip()
                    clean_m = re.sub(r'\s*\[.*?\]\s*$', '', clean_m).strip()
                    clean_m = re.sub(r'^models/', '', clean_m).strip()
                    if not clean_m:
                        continue
                    norm = normalize_model_str(clean_m)
                    if norm in seen_prov:
                        continue
                    seen_prov.add(norm)
                    full_key = f"⚡ {clean_m} [{prov_name}]"
                    if not is_banned(clean_m) and not is_banned(full_key):
                        self.models[full_key] = {"provider": prov_name, "model": clean_m, "base_url": p_data["base_url"]}

        # Support multiple registered offline GGUF models with duplicate path protection
        offline_models = self.settings.get("offline_models", {})
        seen_off = set()
        for model_name, model_path in offline_models.items():
            if model_path and os.path.exists(model_path):
                clean_name = str(model_name).strip()
                clean_name = re.sub(r'^(📁|Offline:|\s)+', '', clean_name).strip()
                clean_name = re.sub(r'\.gguf$', '', clean_name, flags=re.IGNORECASE).strip()
                real_p = os.path.realpath(model_path)
                norm = normalize_model_str(clean_name)
                if norm in seen_off or real_p in seen_off:
                    continue
                seen_off.add(norm)
                seen_off.add(real_p)
                off_key = f"📁 Offline: {clean_name}"
                if not is_banned(clean_name) and not is_banned(off_key):
                    self.models[off_key] = "offline-model"

        # Legacy fallback if no offline models map exists
        if not offline_models:
            local_path = self.settings.get("local_model_path", "")
            if local_path and os.path.exists(local_path):
                clean_name = os.path.basename(local_path).replace(".gguf", "")
                off_name = f"📁 Offline: {clean_name}"
                if not is_banned(off_name):
                    self.models[off_name] = "offline-model"

        self.update_model_dropdown()
        if hasattr(self, "model_hub_view") and self.model_hub_view:
            self.model_hub_view.models = dict(self.models)
            self.model_hub_view.settings = dict(self.settings)
            self.model_hub_view.refresh_model_rows()

    def init_data(self):
        self.rebuild_available_models()
        self.model_selector.blockSignals(True)
        self.model_selector.clear()
        self.update_model_dropdown()
        saved_m = self.settings.get("selected_model", "")
        if saved_m in self.models:
            self.model_selector.setCurrentText(saved_m)
        self.model_selector.blockSignals(False)

        self.new_session()
        self.refresh_history_list()

        # Preload Kokoro TTS session at startup if enabled
        if self.settings.get("kokoro_preload", True):
            QTimer.singleShot(100, self._preload_kokoro)

    def _preload_kokoro(self):
        """Preload Kokoro ONNX session in background to avoid first-click delay."""
        try:
            from kokoro_onnx import Kokoro
            import onnxruntime as ort
            from pathlib import Path
        except ImportError:
            return

        # Use QThread for proper Qt integration (non-blocking GUI)
        class PreloadWorker(QObject):
            finished = Signal()

            def run(self):
                try:
                    threads = self.parent().settings.get("offline_threads", physical_core_count())
                    model_p = Path(__file__).resolve().parent / "kokoro-v1.0.fp16.onnx"
                    voice_p = Path(__file__).resolve().parent / "voices-v1.0.bin"
                    if not model_p.exists() or not voice_p.exists():
                        kokoro_dir = Path("/home/henry/Documents/Projects/Kokoro")
                        if (kokoro_dir / "kokoro-v1.0.fp16.onnx").exists() and (kokoro_dir / "voices-v1.0.bin").exists():
                            model_p = kokoro_dir / "kokoro-v1.0.fp16.onnx"
                            voice_p = kokoro_dir / "voices-v1.0.bin"
                        else:
                            self.finished.emit()
                            return
                    opts = ort.SessionOptions()
                    opts.log_severity_level = 3
                    opts.intra_op_num_threads = threads
                    opts.inter_op_num_threads = 1
                    session = ort.InferenceSession(str(model_p), sess_options=opts, providers=["CPUExecutionProvider"])
                    _KOKORO_SESSION_CACHE[threads] = Kokoro.from_session(session, str(voice_p))
                    # Warmup run to prime the model (silent, fast)
                    _ = _KOKORO_SESSION_CACHE[threads].create("Ready.", voice="af_heart", speed=1.0, lang="en-us", trim=True)
                    print("[Kokoro] Preloaded & warmed up ✓")
                except Exception as e:
                    print(f"[Kokoro] Preload failed: {e}")
                finally:
                    self.finished.emit()

        thread = QThread(self)
        worker = PreloadWorker()
        worker.moveToThread(thread)
        thread.started.connect(worker.run)
        worker.finished.connect(thread.quit)
        worker.finished.connect(worker.deleteLater)
        thread.finished.connect(thread.deleteLater)
        self._kokoro_preload_thread = thread
        thread.start()

    def update_model_dropdown(self):
        favs = self.settings.get("favorite_models", [])
        if not hasattr(self, "model_selector"):
            return
        self.model_selector.blockSignals(True)
        self.model_selector.clear()
        if favs:
            self.model_selector.addItems([f for f in favs if f in self.models])
        else:
            # Show nothing if no favorites - user must add models to favorites first
            self.model_selector.addItem("⭐ Add models to favorites in Model Hub")
        saved_m = self.settings.get("selected_model", "")
        if saved_m in self.models:
            self.model_selector.setCurrentText(saved_m)
        self.model_selector.blockSignals(False)

    def set_zoom(self, val: float):
        self.zoom_level = max(0.5, min(2.5, val))
        if hasattr(self, "lbl_zoom"):
            self.lbl_zoom.setText(f"{int(self.zoom_level * 100)}%")
        if hasattr(self, "chat_scroll"):
            f = self.font()
            f.setPointSizeF(12 * self.zoom_level)
            self.setFont(f)
            # Force all bubbles to relayout with new font
            QTimer.singleShot(0, self.update_all_bubble_geometries)
            # Also force child widgets to inherit font
            self._propagate_font_to_bubbles(f)

    def _propagate_font_to_bubbles(self, font):
        """Recursively apply font to all bubbles and their text labels."""
        if hasattr(self, "chat_layout"):
            for i in range(self.chat_layout.count()):
                item = self.chat_layout.itemAt(i)
                w = item.widget() if item else None
                if w:
                    w.setFont(font)
                    # Recursively apply to children
                    for child in w.findChildren(QWidget):
                        child.setFont(font)
                        child.updateGeometry()

    def adjust_zoom(self, delta: float):
        self.set_zoom(getattr(self, "zoom_level", 1.0) + delta)

    def on_model_changed(self, idx):
        m_name = self.model_selector.currentText()
        self.settings["selected_model"] = m_name
        save_json(F_SETTINGS, self.settings)
        # Fetch model details to update thinking levels
        self._fetch_model_details(m_name)

    def _on_thinking_changed(self, text):
        self.settings["thinking_level"] = text
        save_json(F_SETTINGS, self.settings)
        self.show_toast(f"Thinking level: {text}", icon="🧠")

    def _fetch_model_details(self, model_name):
        """Fetch model details including supported thinking levels."""
        # Find the model route to get provider and base_url
        route = self.models.get(model_name)
        if not route:
            return
        
        if route == "offline-model" or "Offline" in model_name:
            # Local models don't have thinking levels
            self._update_thinking_dropdown(["low", "medium", "high"])
            return
        
        if not isinstance(route, dict):
            return
        
        provider = route.get("provider", "")
        base_url = route.get("base_url", "")
        model_id = route.get("model", model_name)
        
        # Get API key
        keys = self.settings.get("user_custom_keys", {})
        api_key = keys.get(provider, "")
        if not api_key and provider != "Cerebras":
            return
        
        # Check cache first
        cache_key = f"{provider}:{model_id}"
        if hasattr(self, "_model_details_cache") and cache_key in self._model_details_cache:
            details = self._model_details_cache[cache_key]
            self._update_thinking_dropdown(details.get("thinking_levels", ["low", "medium", "high"]))
            return
        
        # Initialize cache if needed
        if not hasattr(self, "_model_details_cache"):
            self._model_details_cache = {}
        
        # Fetch details in background
        worker = ModelDetailWorker(provider, base_url, api_key, model_id, self)
        worker.details_fetched.connect(lambda m_id, details: self._on_model_details_fetched(m_id, details, cache_key))
        worker.error.connect(lambda m_id, err: self._on_model_details_error(m_id, err))
        worker.start()

    def _on_model_details_fetched(self, model_id, details, cache_key):
        """Handle fetched model details."""
        if not hasattr(self, "_model_details_cache"):
            self._model_details_cache = {}
        self._model_details_cache[cache_key] = details
        self._update_thinking_dropdown(details.get("thinking_levels", ["low", "medium", "high"]))

    def _on_model_details_error(self, model_id, error):
        """Handle model details fetch error - use defaults."""
        self._update_thinking_dropdown(["low", "medium", "high"])

    def _update_thinking_dropdown(self, levels):
        """Update the thinking dropdown with fetched levels."""
        if not hasattr(self, "combo_thinking") or not self.combo_thinking:
            return
        # Block signals to avoid triggering _on_thinking_changed
        self.combo_thinking.blockSignals(True)
        current = self.combo_thinking.currentText()
        self.combo_thinking.clear()
        # Map API levels to UI labels
        level_map = {
            "minimal": "🧠 Minimal",
            "low": "🧠 Low",
            "medium": "🧠 Medium",
            "high": "🧠 High",
            "max": "🧠 Max",
            "xhigh": "🧠 X-High",
        }
        for level in levels:
            label = level_map.get(level.lower(), f"🧠 {level.capitalize()}")
            self.combo_thinking.addItem(label, level)
        # Try to restore previous selection
        idx = self.combo_thinking.findText(current)
        if idx >= 0:
            self.combo_thinking.setCurrentIndex(idx)
        else:
            self.combo_thinking.setCurrentIndex(0)
        self.combo_thinking.blockSignals(False)

    def _update_model_completer(self, text):
        """Update completer model with fuzzy matching for model names."""
        if not hasattr(self, "_model_completer") or not self._model_completer:
            return
        # Get all favorite models
        favs = self.settings.get("favorite_models", [])
        if favs:
            # Filter models that match the text (fuzzy)
            matches = [m for m in favs if text.lower() in m.lower()]
            model = self._model_completer.model()
            from PySide6.QtCore import QStringListModel
            if isinstance(model, QStringListModel):
                model.setStringList(matches)
            else:
                self._model_completer.setModel(QStringListModel(matches, self))
        self._model_completer.setCompletionPrefix(text)
        self._model_completer.complete()

    def set_active_model(self, model_name):
        if model_name in self.models:
            self.model_selector.setCurrentText(model_name)

    def new_session(self):
        # Prepare transient session ID without creating an empty session in history
        self.current_sid = str(uuid.uuid4())[:8]
        self.lbl_chat_title.setText("💬 New Chat")
        self.ghost_bubble = None
        self._message_queue = getattr(self, '_message_queue', [])

        while self.chat_layout.count() > 1:
            item = self.chat_layout.takeAt(0)
            if item.widget():
                item.widget().deleteLater()

        self.chat_substack.setCurrentIndex(0)
        self.refresh_history_list()

    def refresh_history_list(self, filter_text=""):
        while self.hist_layout.count():
            item = self.hist_layout.takeAt(0)
            if item.widget():
                item.widget().deleteLater()

        fm = self.fontMetrics()
        # Only show sessions with actual user/assistant messages
        valid_sessions = [
            (sid, ses) for sid, ses in self.sessions.items()
            if any(m.get("role") in ("user", "assistant") for m in ses.get("memory", []))
        ]

        for sid, ses in valid_sessions[::-1]:
            title = ses.get("title", "")
            if not title or title.strip() in ("New Chat", "New Chat ✨"):
                # Look at up to 3 most recent user+assistant message pairs to generate a smart title
                msgs = ses.get("memory", [])
                user_assist_pairs = []
                i = len(msgs) - 1
                while i >= 0 and len(user_assist_pairs) < 3:
                    if msgs[i].get("role") == "assistant":
                        # Find the user message before this assistant message
                        j = i - 1
                        while j >= 0 and msgs[j].get("role") != "user":
                            j -= 1
                        if j >= 0:
                            user_text = re.sub(r"[*_`#~\[\]\(\)]", "", msgs[j].get("content", "")).strip()
                            user_text = re.sub(r"🤔.*?🤔", "", user_text, flags=re.DOTALL).strip()
                            if user_text:
                                user_assist_pairs.insert(0, user_text)
                        i = j - 1
                    else:
                        i -= 1
                
                if user_assist_pairs:
                    # Combine up to 3 user questions, join with " → "
                    combined = " → ".join(user_assist_pairs)
                    # Smart truncation: cut at word boundary, max 50 chars
                    if len(combined) > 50:
                        cut = combined[:50].rsplit(" ", 1)[0]
                        title = cut + "…"
                    else:
                        title = combined
                    ses["title"] = title
                else:
                    # Fallback: first user message
                    for m in msgs:
                        if m.get("role") == "user":
                            raw = re.sub(r"[*_`#~\[\]\(\)]", "", m.get("content", "")).strip()
                            raw = re.sub(r"🤔.*?🤔", "", raw, flags=re.DOTALL).strip()
                            if raw:
                                if len(raw) > 50:
                                    title = raw[:50].rsplit(" ", 1)[0] + "…"
                                else:
                                    title = raw
                                ses["title"] = title
                                break
            if not title:
                title = "Chat"

            if "Branched:" in title:
                base = re.sub(r"^(Branched:\s*)+", "", title).strip()
                title = f"Branched: {base}"
                ses["title"] = title

            if filter_text and filter_text.lower() not in title.lower():
                continue
            elided = fm.elidedText(title, Qt.TextElideMode.ElideRight, 400)
            btn = QPushButton(elided)
            btn.setToolTip(f"💬 {title}")
            btn.setSizePolicy(QSizePolicy.Policy.Ignored, QSizePolicy.Policy.Fixed)
            btn.setStyleSheet("""
                QPushButton {
                    background: rgba(255,255,255,0.05); color: #F8F4FF; border-radius: 8px;
                    padding: 6px 10px; font-size: 12px; font-weight: bold; text-align: left; border: none;
                }
                QPushButton:hover { background: rgba(147, 51, 234, 0.45); }
            """)
            btn.clicked.connect(lambda _, s=sid: self.switch_session(s))
            self.hist_layout.addWidget(btn)

    def filter_history_items(self, text):
        self.refresh_history_list(text.strip())

    def switch_session(self, sid):
        if sid not in self.sessions:
            return
        # Clean up any active streaming bubble from previous session
        if hasattr(self, "active_stream_bubble") and self.active_stream_bubble:
            try:
                self.chat_layout.removeWidget(self.active_stream_bubble)
                self.active_stream_bubble.deleteLater()
            except Exception:
                pass
            self.active_stream_bubble = None
        if hasattr(self, "_typing_timer") and self._typing_timer.isActive():
            self._typing_timer.stop()
        if hasattr(self, "ghost_bubble") and self.ghost_bubble:
            try:
                self.chat_layout.removeWidget(self.ghost_bubble)
                self.ghost_bubble.deleteLater()
            except Exception:
                pass
            self.ghost_bubble = None
        # Clean up active_stream_bubble from any in-progress generation (FIX B3)
        if hasattr(self, "active_stream_bubble") and self.active_stream_bubble:
            try:
                self.chat_layout.removeWidget(self.active_stream_bubble)
                self.active_stream_bubble.deleteLater()
            except Exception:
                pass
            self.active_stream_bubble = None
        self.current_sid = sid
        ses = self.sessions[sid]
        self.lbl_chat_title.setText(f"💬 {ses.get('title', 'Chat')}")
        self.ghost_bubble = None

        while self.chat_layout.count() > 1:
            item = self.chat_layout.takeAt(0)
            if item.widget():
                item.widget().deleteLater()

        mem = ses.get("memory", [])
        if not mem:
            self.chat_substack.setCurrentIndex(0)
        else:
            self.chat_substack.setCurrentIndex(1)
            for m in mem:
                role = m.get("role", "user")
                c = m.get("content", "")
                meta = {"time": m.get("time", ""), "model": m.get("model", "")}
                
                # Standalone tool call bubbles in saved history (PHASE 4 & 11)
                if role == "assistant" and "<agent_action" in c:
                    pattern = r'<agent_action tool="([^"]+)" args="([^"]+)" status="([^"]+)">(.*?)</agent_action>'
                    matches = list(re.finditer(pattern, c, flags=re.DOTALL))
                    clean_text = re.sub(pattern, '', c, flags=re.DOTALL).strip()
                    
                    for match in matches:
                        t_name = match.group(1)
                        a_str = match.group(2)
                        st = match.group(3)
                        res = html.unescape(match.group(4))
                        try:
                            args = json.loads(html.unescape(a_str))
                        except Exception:
                            args = {"args": a_str}
                        tool_card = AgentToolCard(t_name, args, result_text=res, parent=self.chat_content)
                        tool_card.setMaximumWidth(820)
                        tool_card.set_result(res, is_error=(st == "failed"))
                        self.chat_layout.insertWidget(self.chat_layout.count() - 1, tool_card, 0, Qt.AlignmentFlag.AlignLeft)
                    
                    if clean_text:
                        b = MessageBubbleNew("assistant", clean_text, meta, glass_opacity=self.settings.get("glass_opacity", 0.72), chat_app=self)
                        self.chat_layout.insertWidget(self.chat_layout.count() - 1, b, 0, Qt.AlignmentFlag.AlignLeft)
                else:
                    b = MessageBubbleNew(role, c, meta, glass_opacity=self.settings.get("glass_opacity", 0.72), chat_app=self)
                    align = Qt.AlignmentFlag.AlignRight if role == "user" else Qt.AlignmentFlag.AlignLeft
                    self.chat_layout.insertWidget(self.chat_layout.count() - 1, b, 0, align)
            self.update_all_bubble_geometries()
            self.scroll_bottom(force=True)

    def show_hamburger_menu(self, pos=None):
        play_ui_sound("click", 0.5)
        menu = QMenu(self)
        menu.setStyleSheet("""
            QMenu {
                background: rgba(18, 12, 32, 0.96);
                border: 1.5px solid #9333EA;
                border-radius: 12px;
                color: #F0E6FF;
                padding: 6px;
                font-size: 13px;
            }
            QMenu::item {
                padding: 8px 16px;
                border-radius: 6px;
            }
            QMenu::item:selected {
                background: rgba(147, 51, 234, 0.4);
                color: #FFFFFF;
            }
        """)

        act_sidebar = menu.addAction("🌀 Toggle Left Sidebar")
        act_history = menu.addAction("📜 Toggle Chat History")
        menu.addSeparator()
        
        # Agent mode toggle
        agent_enabled = self.settings.get("agent_mode_enabled", False)
        act_agent = menu.addAction(f"{'🤖' if agent_enabled else '🤖'} Agent Mode {'ON' if agent_enabled else 'OFF'}")
        act_agent.setCheckable(True)
        act_agent.setChecked(agent_enabled)
        
        act_zoom_in = menu.addAction("🔍 Zoom In (Ctrl + Up)")
        act_zoom_out = menu.addAction("🔍 Zoom Out (Ctrl + Down)")
        act_zoom_reset = menu.addAction("🔍 Reset Zoom (100%)")
        menu.addSeparator()
        act_rename = menu.addAction("✨ AI Rename Chat")
        act_compact = menu.addAction("📦 Compact Context & Memory")
        act_settings = menu.addAction("⚙️ Settings")
        act_hub = menu.addAction("🎛️ Model Hub")
        act_ram = menu.addAction("🧹 Free RAM & Cache")

        if isinstance(pos, QPoint):
            target_pos = pos
        elif self.sender():
            widget = self.sender()
            target_pos = widget.mapToGlobal(QPoint(0, widget.height()))
        else:
            target_pos = self.btn_toggle_drawer.mapToGlobal(QPoint(0, self.btn_toggle_drawer.height()))

        action = menu.exec(target_pos)
        if action == act_sidebar:
            self.toggle_left_drawer()
        elif action == act_history:
            self.toggle_right_drawer()
        elif action == act_agent:
            self.toggle_agent_mode()
        elif action == act_zoom_in:
            self.adjust_zoom(0.08)
        elif action == act_zoom_out:
            self.adjust_zoom(-0.08)
        elif action == act_zoom_reset:
            self.set_zoom(1.0)
        elif action == act_rename:
            self.trigger_ai_rename()
        elif action == act_compact:
            self.compact_current_session()
        elif action == act_settings:
            self.open_settings_view()
        elif action == act_hub:
            self.open_model_hub_view()
        elif action == act_ram:
            self.free_all_ram_click()

    def _update_top_agent_button(self, enabled: bool):
        """Update top bar agent button styling & label dynamically."""
        if not hasattr(self, "btn_top_agent") or not self.btn_top_agent:
            return
        if enabled:
            self.btn_top_agent.setText("⚡ Agent: ON")
            self.btn_top_agent.setStyleSheet("""
                QPushButton {
                    background: qlineargradient(x1:0, y1:0, x2:1, y2:1, stop:0 #06B6D4, stop:1 #3B82F6);
                    color: #FFFFFF;
                    border: 1.5px solid #67E8F9;
                    border-radius: 10px;
                    padding: 4px 12px;
                    font-weight: bold;
                    font-size: 11px;
                }
                QPushButton:hover {
                    background: #0284C7;
                    border-color: #A5F3FC;
                }
            """)
        else:
            self.btn_top_agent.setText("🤖 Agent: OFF")
            self.btn_top_agent.setStyleSheet("""
                QPushButton {
                    background: rgba(255, 255, 255, 0.06);
                    color: #94A3B8;
                    border: 1.5px solid rgba(148, 163, 184, 0.25);
                    border-radius: 10px;
                    padding: 4px 12px;
                    font-weight: bold;
                    font-size: 11px;
                }
                QPushButton:hover {
                    background: rgba(147, 51, 234, 0.3);
                    color: #E2E8F0;
                    border-color: #C084FC;
                }
            """)

    def toggle_agent_mode(self):
        """Toggle agent mode on/off."""
        current = self.settings.get("agent_mode_enabled", False)
        new_state = not current
        self.settings["agent_mode_enabled"] = new_state
        save_json(F_SETTINGS, self.settings)
        self._update_top_agent_button(new_state)
        status = "ENABLED" if new_state else "DISABLED"
        self.show_toast(f"🤖 Autonomous Agent Mode {status}", icon="⚡" if new_state else "🤖")

    def show_attach_menu(self):
        play_ui_sound("click", 0.5)
        menu = QMenu(self)
        menu.setStyleSheet("""
            QMenu {
                background: rgba(18, 12, 32, 0.96);
                border: 1.5px solid #A855F7;
                border-radius: 10px;
                color: #F0E6FF;
                padding: 6px;
                font-size: 13px;
            }
            QMenu::item {
                padding: 8px 16px;
                border-radius: 6px;
            }
            QMenu::item:selected {
                background: rgba(147, 51, 234, 0.4);
                color: #FFFFFF;
            }
        """)
        a_file = menu.addAction("📄 Upload File")
        a_img = menu.addAction("🖼️ Upload Image")
        a_paste = menu.addAction("📋 Paste from Clipboard")

        a_file.triggered.connect(self.prompt_attach)
        a_img.triggered.connect(self.prompt_attach)
        a_paste.triggered.connect(self.handle_paste)

        if hasattr(self, "btn_attach") and self.btn_attach:
            pos = self.btn_attach.mapToGlobal(QPoint(0, -menu.sizeHint().height() - 10))
        else:
            pos = QCursor.pos()
        menu.exec(pos)

    def handle_paste(self):
        clipboard = QApplication.clipboard()
        mime = clipboard.mimeData()
        if mime.hasImage():
            img = clipboard.image()
            path = os.path.join(tempfile.gettempdir(), f"pasted_img_{int(time.time())}.png")
            img.save(path)
            self.pending_attachments.append({
                "path": path, "name": "Pasted Image", "ext": "png",
                "size_str": "Clipboard", "type": "image",
                "base64": base64.b64encode(open(path, "rb").read()).decode("utf-8")
            })
            self.refresh_attachment_strip()
            self.show_toast("Image pasted from clipboard!", icon="📋")
        elif mime.hasText():
            text = mime.text()
            if len(text) > 1000 or "\n" in text:
                self.pending_attachments.append({
                    "path": "", "name": "Pasted Text Snippet", "ext": "txt",
                    "size_str": f"{len(text)} chars", "type": "file",
                    "content": text[:8000]
                })
                self.refresh_attachment_strip()
                self.show_toast("Long text pasted as attachment!", icon="📄")
            else:
                self.edit_input.insertPlainText(text)

    def prompt_attach(self):
        f, _ = QFileDialog.getOpenFileName(self, "Attach Image or File", "", "All Files (*.*);;Images (*.png *.jpg *.jpeg *.webp)")
        if not f:
            return
        ext = os.path.splitext(f)[-1].lower()
        is_img = ext in [".png", ".jpg", ".jpeg", ".webp"]

        cur_model = self.settings.get("selected_model", "")
        route = self.models.get(cur_model)
        if is_img and not is_vision_model(cur_model, route):
            self.show_toast("Current model lacks vision! Image disabled.", icon="⚠️")
            return

        size = os.path.getsize(f)
        size_str = f"{size / 1024:.1f} KB" if size < 1024*1024 else f"{size / (1024*1024):.1f} MB"
        att = {
            "path": f, "name": os.path.basename(f), "ext": ext.replace(".", ""),
            "size_str": size_str, "type": "image" if is_img else "file"
        }
        if is_img:
            with open(f, "rb") as im_f:
                att["base64"] = base64.b64encode(im_f.read()).decode("utf-8")
        else:
            try:
                with open(f, "r", encoding="utf-8", errors="ignore") as txt_f:
                    att["content"] = txt_f.read(4000)
            except Exception:
                att["content"] = "[binary content]"

        self.pending_attachments.append(att)
        self.refresh_attachment_strip()

    def refresh_attachment_strip(self):
        while self.attachment_h.count():
            item = self.attachment_h.takeAt(0)
            if item.widget():
                item.widget().deleteLater()

        if not self.pending_attachments:
            self.attachment_strip.setVisible(False)
            self.image_preview_bar.setVisible(False)
            return

        self.attachment_strip.setVisible(True)
        self._update_image_preview_bar()
        for idx, att in enumerate(self.pending_attachments):
            chip = QFrame()
            chip.setStyleSheet("background: rgba(147, 51, 234, 0.4); border-radius: 8px; padding: 2px 6px;")
            c_h = QHBoxLayout(chip)
            c_h.setContentsMargins(4, 2, 4, 2)
            c_h.setSpacing(6)
            ico = "🖼️" if att["type"] == "image" else "📄"
            lbl = QLabel(f"{ico} {att['name']} ({att['size_str']})")
            lbl.setStyleSheet("font-size: 11px; color: white; border: none;")
            btn_x = QPushButton(); btn_x.setIcon(QIcon(str(ASSETS_DIR / "gemini_close.svg"))); btn_x.setIconSize(QSize(16, 16))
            btn_x.setFixedSize(16, 16)
            btn_x.setStyleSheet("background: transparent; color: white; font-size: 10px; border: none;")
            btn_x.clicked.connect(lambda _, i=idx: self.remove_attachment(i))
            c_h.addWidget(lbl)
            c_h.addWidget(btn_x)
            self.attachment_h.addWidget(chip)
        self.attachment_h.addStretch()

    def remove_attachment(self, idx):
        if 0 <= idx < len(self.pending_attachments):
            self.pending_attachments.pop(idx)
            self.refresh_attachment_strip()

    def _update_image_preview_bar(self):
        """Update the ChatGPT/Gemini-style image preview bar above chat."""
        # Clear existing
        while self.image_preview_layout.count():
            item = self.image_preview_layout.takeAt(0)
            if item.widget():
                item.widget().deleteLater()

        images = [att for att in self.pending_attachments if att["type"] == "image"]
        if not images:
            self.image_preview_bar.setVisible(False)
            return

        self.image_preview_bar.setVisible(True)

        # Add title
        title_lbl = QLabel("🖼️ Image Preview")
        title_lbl.setStyleSheet("font-size: 11px; font-weight: bold; color: #C084FC; border: none;")
        self.image_preview_layout.addWidget(title_lbl)

        for idx, att in enumerate(images):
            preview = QFrame()
            preview.setFixedSize(120, 90)
            preview.setCursor(Qt.CursorShape.PointingHandCursor)
            preview.setStyleSheet("""
                QFrame {
                    background: rgba(14, 10, 24, 0.9);
                    border: 1.5px solid #9333EA;
                    border-radius: 10px;
                }
                QFrame:hover {
                    border: 1.5px solid #E879F9;
                    background: rgba(20, 14, 32, 0.95);
                }
            """)

            p_v = QVBoxLayout(preview)
            p_v.setContentsMargins(4, 4, 4, 4)
            p_v.setSpacing(4)

            # Thumbnail
            thumb_lbl = QLabel()
            thumb_lbl.setAlignment(Qt.AlignmentFlag.AlignCenter)
            thumb_lbl.setStyleSheet("border: none; background: transparent;")
            thumb_lbl.setFixedSize(112, 60)

            # Load and scale image
            try:
                from PySide6.QtGui import QPixmap
                pix = QPixmap(att["path"])
                if not pix.isNull():
                    scaled = pix.scaled(112, 60, Qt.AspectRatioMode.KeepAspectRatio, Qt.TransformationMode.SmoothTransformation)
                    thumb_lbl.setPixmap(scaled)
            except Exception:
                thumb_lbl.setText("🖼️")
                thumb_lbl.setStyleSheet("font-size: 24px; border: none;")

            p_v.addWidget(thumb_lbl, alignment=Qt.AlignmentFlag.AlignCenter)

            # Filename
            name_lbl = QLabel(att["name"][:18] + ("..." if len(att["name"]) > 18 else ""))
            name_lbl.setAlignment(Qt.AlignmentFlag.AlignCenter)
            name_lbl.setStyleSheet("font-size: 9px; color: #A78BFA; border: none;")
            p_v.addWidget(name_lbl)

            # Click to view full size
            preview.mousePressEvent = lambda e, p=att["path"]: self._show_full_image(p)

            self.image_preview_layout.addWidget(preview)

        self.image_preview_layout.addStretch()

    def _show_full_image(self, path):
        """Show full-size image in a modal dialog."""
        from PySide6.QtWidgets import QDialog, QVBoxLayout, QScrollArea
        from PySide6.QtGui import QPixmap

        dialog = QDialog(self)
        dialog.setWindowTitle("Image Preview")
        dialog.setModal(True)
        dialog.resize(800, 600)
        dialog.setStyleSheet("background: #0E0A16;")

        layout = QVBoxLayout(dialog)
        layout.setContentsMargins(0, 0, 0, 0)

        scroll = QScrollArea()
        scroll.setWidgetResizable(True)
        scroll.setStyleSheet("background: transparent; border: none;")

        img_lbl = QLabel()
        img_lbl.setAlignment(Qt.AlignmentFlag.AlignCenter)
        img_lbl.setStyleSheet("background: transparent;")

        pix = QPixmap(path)
        if not pix.isNull():
            # Scale to fit screen but maintain aspect
            screen_geom = self.screen().availableGeometry()
            max_w = int(screen_geom.width() * 0.9)
            max_h = int(screen_geom.height() * 0.9)
            scaled = pix.scaled(max_w, max_h, Qt.AspectRatioMode.KeepAspectRatio, Qt.TransformationMode.SmoothTransformation)
            img_lbl.setPixmap(scaled)

        scroll.setWidget(img_lbl)
        layout.addWidget(scroll)

        dialog.exec()

    def toggle_voice_input(self):
        if self.audio_recorder and self.audio_recorder.is_recording:
            self.audio_recorder.stop()
            self.btn_mic.setText("🎙️")
            self.btn_mic.setStyleSheet("background: rgba(255,255,255,0.06); border-radius: 18px; font-size: 16px; color: white; border: none;")
            play_ui_sound("click", 0.5)
        else:
            if not HAS_SOUNDDEVICE:
                self.show_toast("sounddevice not installed in python environment!", icon="⚠️")
                return
            self.btn_mic.setText("⏹️")
            self.btn_mic.setStyleSheet("background: #EF4444; border-radius: 18px; font-size: 16px; color: white; border: none;")
            play_ui_sound("pop", 0.5)

            self.audio_recorder = AudioRecordWorker()
            self.audio_recorder.signals.finished.connect(self.on_audio_recorded)
            self.audio_recorder.signals.error.connect(lambda e: self.show_toast(e, icon="⚠️"))
            self.audio_recorder.start()

    def on_audio_recorded(self, wav_bytes):
        self.btn_mic.setText("🎙️")
        self.btn_mic.setStyleSheet("background: rgba(255,255,255,0.06); border-radius: 18px; font-size: 16px; color: white; border: none;")

        multi = self.settings.get("voice_multi_mode", True)
        eng = self.settings.get("voice_stt_engine", "Groq Whisper (Fastest)")
        groq_k = self.settings.get("user_custom_keys", {}).get("Groq", "")
        openai_k = self.settings.get("user_custom_keys", {}).get("Custom (OpenAI)", "")
        hf_k = self.settings.get("user_custom_keys", {}).get("Hugging Face", "")

        self.show_toast("Transcribing speech...", icon="🎙️")
        self.stt_worker = STTWorker(wav_bytes, engine=eng, multi_mode=multi, groq_key=groq_k, openai_key=openai_k, hf_key=hf_k)
        self.stt_worker.signals.single_result.connect(lambda e, t: self.edit_input.setPlainText(t))
        self.stt_worker.signals.multi_results.connect(self.stt_choice_card.show_results)
        self.stt_worker.signals.error.connect(lambda err: self.show_toast(err, icon="⚠️"))
        self.stt_worker.start()

    def stop_generation(self):
        """Stop generation with proper timer and bubble cleanup to prevent C++ crashes."""
        # 1. Stop typing timer FIRST to prevent accessing deleted bubbles
        if hasattr(self, "_typing_timer") and self._typing_timer.isActive():
            self._typing_timer.stop()
        # 2. Request worker stop
        if hasattr(self, "worker") and self.worker:
            self.worker.request_stop()
        # 3. Update UI buttons
        if hasattr(self, "btn_stop"):
            self.btn_stop.setVisible(False)
        if hasattr(self, "btn_send"):
            self.btn_send.setVisible(True)
        self.show_toast("Generation stopped 🛑", icon="🛑")

    def send_message(self):
        text = self.edit_input.text().strip()
        if not text and not self.pending_attachments:
            return

        # ── MESSAGE QUEUE: If worker is still running, queue this message ──
        if hasattr(self, "worker") and self.worker and self.worker.isRunning():
            self._message_queue.append((text, list(self.pending_attachments)))
            self.pending_attachments.clear()
            self.refresh_attachment_strip()
            self.edit_input.clear()
            self.show_toast(f"Message queued! ({len(self._message_queue)} in queue) 📬", icon="📬")
            return

        # Track input history for Up/Down arrow navigation (FIX B5)
        if text:
            self.edit_input.add_history(text)

        # Stop typing timer to prevent race conditions with bubble cleanup (FIX 4/5)
        if hasattr(self, "_typing_timer") and self._typing_timer.isActive():
            self._typing_timer.stop()

        # Clean up active streaming bubble if one exists from a previous incomplete gen (FIX 5)
        if hasattr(self, "active_stream_bubble") and self.active_stream_bubble:
            try:
                self.chat_layout.removeWidget(self.active_stream_bubble)
                self.active_stream_bubble.deleteLater()
            except Exception:
                pass
            self.active_stream_bubble = None

        # Prune temporary ghost bubble from stopped generation if one exists!
        if self.ghost_bubble:
            try:
                self.chat_layout.removeWidget(self.ghost_bubble)
                self.ghost_bubble.deleteLater()
            except Exception:
                pass
            self.ghost_bubble = None

        self.edit_input.clear()
        self.chat_substack.setCurrentIndex(1)

        ses = self.sessions.get(self.current_sid)
        if not ses:
            # Create session ONLY when user actually sends a message!
            ses = {
                "title": "New Chat",
                "created": datetime.now().strftime("%Y-%m-%d %H:%M"),
                "memory": []
            }
            self.sessions[self.current_sid] = ses

        # Automatically name chat using first 15 characters of the opening message
        cur_title = ses.get("title", "")
        if not cur_title or cur_title in ("New Chat", "New Chat ✨") or len(ses.get("memory", [])) == 0:
            raw_c = re.sub(r"[*_`#~\[\]\(\)]", "", text.strip()) if text else "Attachment"
            raw_c = re.sub(r"<think>.*?</think>", "", raw_c, flags=re.DOTALL).strip()
            first_title = raw_c[:15].strip() if raw_c else "Chat"
            ses["title"] = first_title
            self.lbl_chat_title.setText(f"💬 {first_title}")
            if not self.settings.get("incognito"):
                save_json(F_SESSIONS, self.sessions)
            self.refresh_history_list()

        img_paths = [att["path"] for att in self.pending_attachments if att["type"] == "image"]
        files_data = [att for att in self.pending_attachments if att["type"] == "file"]
        attachments_to_send = list(self.pending_attachments)
        self.pending_attachments.clear()
        self.refresh_attachment_strip()

        user_msg = {
            "role": "user", "content": text or "*(sent attachments)*",
            "time": datetime.now().strftime("%H:%M")
        }
        ses.setdefault("memory", []).append(user_msg)

        bubble = MessageBubbleNew(
            "user", text or "*(sent attachments)*", user_msg,
            glass_opacity=self.settings.get("glass_opacity", 0.72),
            attached_images=img_paths, attached_files=files_data, chat_app=self
        )
        self.chat_layout.insertWidget(self.chat_layout.count() - 1, bubble, 0, Qt.AlignmentFlag.AlignRight)
        self.update_all_bubble_geometries()
        self.scroll_bottom(force=True)

        self.btn_stop.setVisible(True)
        self.btn_send.setVisible(False)        # Reset streaming buffers and animation timers for a completely fresh turn
        self._stream_buffer = ""
        self._displayed_text = ""
        self._generation_finished = False
        self._pending_meta = None
        self._pending_reply = ""
        self._pending_sid = self.current_sid
        self._chars_since_type_sound = 0
        if hasattr(self, "_typing_timer") and self._typing_timer.isActive():
            self._typing_timer.stop()

        self.active_stream_bubble = MessageBubbleNew(
            "assistant", "", {"time": datetime.now().strftime("%H:%M"), "model": self.settings.get("selected_model", "")},
            glass_opacity=self.settings.get("glass_opacity", 0.72), chat_app=self
        )
        self.chat_layout.insertWidget(self.chat_layout.count() - 1, self.active_stream_bubble, 0, Qt.AlignmentFlag.AlignLeft)
        self.stream_accum = ""
        
        # Check if agent mode is enabled
        if self.settings.get("agent_mode_enabled", False):
            self._start_agent_worker(text, attachments_to_send)
        else:
            if hasattr(self, "worker") and self.worker and self.worker.isRunning():
                self.worker.request_stop()
                self.worker.wait(1500)
                if self.worker.isRunning():
                    self.worker.terminate()
                    self.worker.wait(500)

            self.worker = GenerationWorker(
                self.current_sid, text, self.settings, self.sessions,
                self.models, self.providers, self.dev_memory, attachments_to_send
            )
            self.worker.signals.delta.connect(self.on_delta)
            self.worker.signals.done.connect(self.on_done)
            self.worker.signals.error.connect(self.on_error)
            self.worker.signals.status.connect(self._on_worker_status)
            self.worker.start()

        play_ui_sound("send", 0.5)

    def _start_agent_worker(self, text, attachments):
        """Start the agent worker for tool-calling mode with robust thread lifecycle."""
        # Stop existing worker thread safely before replacing to avoid QThread core dumps!
        if hasattr(self, "worker") and self.worker and self.worker.isRunning():
            self.worker.request_stop()
            # Use quit() + wait() instead of terminate() for graceful shutdown
            self.worker.quit()
            if not self.worker.wait(2000):
                # Only force terminate as last resort
                self.worker.terminate()
                self.worker.wait(500)

        ses = self.sessions.get(self.current_sid)
        messages = ses.get("memory", []) if ses else []
        
        # Convert messages to format expected by agent
        agent_messages = []
        for m in messages:
            # Skip historical tool_action XML tags for API sending
            content = m.get("content", "")
            content_clean = re.sub(r'<agent_action .*?>.*?</agent_action>', '', content, flags=re.DOTALL).strip()
            agent_messages.append({"role": m["role"], "content": content_clean})
        
        self._active_agent_cards = {}  # Store active tool cards by name
        self._turn_agent_actions = []   # Clear actions for fresh turn
        
        # Parent the worker to self (CelStudioCerebrium) so it's auto-cleaned and never destroyed while running
        self.worker = AgentWorker(
            self.current_sid, agent_messages, self.settings, self.models, self.providers,
            self.dev_memory, tools_enabled=True, parent=self
        )
        self.worker.signals.delta.connect(self.on_delta)
        self.worker.signals.done.connect(self.on_done)
        self.worker.signals.error.connect(self.on_error)
        self.worker.signals.status.connect(self._on_worker_status)
        self.worker.signals.tool_call.connect(self._on_agent_tool_call)
        self.worker.signals.tool_result.connect(self._on_agent_tool_result)
        # Track worker state to prevent race conditions
        self.worker.finished.connect(lambda: setattr(self, "_agent_worker_finished", True))
        self._agent_worker_finished = False
        self.worker.start()

    def _on_agent_tool_call(self, tool_name, args):
        """Handle agent tool call - render discrete standalone card directly in chat stream! (PHASE 4 & 11)"""
        self.show_toast(f"🤖 Agent executing {tool_name}...", icon="🔧")
        
        # If the active stream bubble is currently empty (just thinking), hide it while tool runs
        if hasattr(self, "active_stream_bubble") and self.active_stream_bubble:
            try:
                if not self.active_stream_bubble.content:
                    self.active_stream_bubble.setVisible(False)
            except RuntimeError:
                pass
        
        # Insert standalone AgentToolCard directly into the chat layout!
        card = AgentToolCard(tool_name, args, parent=self.chat_content)
        card.setMaximumWidth(820)
        self.chat_layout.insertWidget(self.chat_layout.count() - 1, card, 0, Qt.AlignmentFlag.AlignLeft)
        self._active_agent_cards[tool_name] = card
        
        self.update_all_bubble_geometries()
        self.scroll_bottom(force=True)

    def _on_agent_tool_result(self, tool_name, result):
        """Handle agent tool result - update standalone card live & show stream bubble!"""
        card = self._active_agent_cards.get(tool_name)
        if card:
            try:
                card.set_result(result)
            except (RuntimeError, Exception):
                pass
        
        # Re-display or ensure stream bubble is positioned right below the latest tool card
        if hasattr(self, "active_stream_bubble") and self.active_stream_bubble:
            try:
                self.active_stream_bubble.setVisible(True)
                # Move stream bubble below the newest card if needed
                idx_stream = self.chat_layout.indexOf(self.active_stream_bubble)
                idx_bottom = self.chat_layout.count() - 1
                if idx_stream != -1 and idx_stream < idx_bottom - 1:
                    self.chat_layout.removeWidget(self.active_stream_bubble)
                    self.chat_layout.insertWidget(idx_bottom, self.active_stream_bubble, 0, Qt.AlignmentFlag.AlignLeft)
            except RuntimeError:
                pass
        
        # Format action into XML history tag for session persistence
        args_str = json.dumps(card.args) if card else "{}"
        status_str = "completed" if "Error" not in result[:30] else "failed"
        action_tag = f'<agent_action tool="{tool_name}" args="{html.escape(args_str)}" status="{status_str}">{html.escape(result)}</agent_action>'
        self._turn_agent_actions.append(action_tag)
        
        self.update_all_bubble_geometries()
        self.scroll_bottom(force=True)
        self.show_toast(f"✓ {tool_name} completed!", icon="✨")

    def _on_worker_status(self, s):
        self.lbl_server_badge.setText(s)
        if hasattr(self, "active_stream_bubble") and self.active_stream_bubble:
            try:
                self.active_stream_bubble.set_thinking_status(s)
            except RuntimeError:
                self.active_stream_bubble = None

    def on_delta(self, sid, token):
        if sid != self.current_sid or not token:
            return

        streaming_mode = self.settings.get("streaming_mode", "Letter-by-Letter")
        if streaming_mode == "Word-by-Word":
            self._stream_buffer += token
            self._displayed_text = self._stream_buffer
            if getattr(self, "active_stream_bubble", None):
                try:
                    self.active_stream_bubble.update_stream_text(self._displayed_text)
                except RuntimeError:
                    self.active_stream_bubble = None
            # Typing sound based on user preference
            mode = self.settings.get("typing_sound_mode", "Normal (UI clicks)")
            if mode == "Normal (UI clicks)":
                play_ui_sound("type", 0.25)
            elif mode == "Cel Melodi (Musical chirps)":
                play_animalese_chirp(seed_char=token[0] if token else "a", enabled=self.settings.get("animalese_voice", True))
            return

        # Letter-by-Letter smooth streaming
        self._stream_buffer += token
        if not hasattr(self, "_typing_timer"):
            self._typing_timer = QTimer(self)
            self._typing_timer.timeout.connect(self._flush_typing_buffer)

        if not self._typing_timer.isActive():
            speed_setting = self.settings.get("text_speed", "Normal")
            speed_map = {"Slow": 22, "Normal": 16, "Fast": 12, "Instant": 1}
            interval = speed_map.get(speed_setting, 16)
            self._typing_timer.start(interval)

    def _flush_typing_buffer(self):
        if not getattr(self, "active_stream_bubble", None):
            if hasattr(self, "_typing_timer"):
                self._typing_timer.stop()
            return

        total_buffered = len(self._stream_buffer)
        curr_len = len(self._displayed_text)

        if curr_len < total_buffered:
            speed_setting = self.settings.get("text_speed", "Normal")
            backlog = total_buffered - curr_len
            if speed_setting == "Instant":
                step = backlog
            elif speed_setting == "Fast":
                step = 6 if backlog > 120 else (4 if backlog > 40 else 3)
            elif speed_setting == "Slow":
                step = 2 if backlog > 80 else 1
            else: # Normal
                step = 4 if backlog > 120 else (3 if backlog > 50 else 2)

            next_len = min(total_buffered, curr_len + step)
            added_chars = self._stream_buffer[curr_len:next_len]
            self._displayed_text = self._stream_buffer[:next_len]

            if getattr(self, "active_stream_bubble", None):
                try:
                    self.active_stream_bubble.update_stream_text(self._displayed_text)
                except RuntimeError:
                    self.active_stream_bubble = None

            # Typing Sound every 3-4 letters based on user preference
            mode = self.settings.get("typing_sound_mode", "Normal (UI clicks)")
            if mode != "None (Silent)":
                self._chars_since_type_sound = getattr(self, "_chars_since_type_sound", 0) + len(added_chars)
                if self._chars_since_type_sound >= 3:
                    self._chars_since_type_sound = 0
                    if mode == "Normal (UI clicks)":
                        play_ui_sound("type", 0.25)
                    elif mode == "Cel Melodi (Musical chirps)":
                        play_animalese_chirp(seed_char=added_chars[0], enabled=self.settings.get("animalese_voice", True))

        # Check if generation has finished and all text has been rendered
        if curr_len >= total_buffered and getattr(self, "_generation_finished", False):
            if hasattr(self, "_typing_timer"):
                self._typing_timer.stop()
            self._finalize_stream_response()

    def _on_scroll_range_changed(self, min_val, max_val):
        if getattr(self, "_auto_scroll_anchored", True):
            self.chat_scroll.verticalScrollBar().setValue(max_val)

    def _on_scroll_value_changed(self, val):
        bar = self.chat_scroll.verticalScrollBar()
        self._auto_scroll_anchored = (val >= bar.maximum() - 60)

    def scroll_bottom(self, force=True):
        if force:
            self._auto_scroll_anchored = True
        def _scroll():
            if hasattr(self, "chat_content") and self.chat_content:
                self.chat_content.adjustSize()
            bar = self.chat_scroll.verticalScrollBar()
            if getattr(self, "_auto_scroll_anchored", True):
                bar.setValue(bar.maximum())
        QTimer.singleShot(0, _scroll)

    def on_done(self, sid, reply, tokens, think_time, stopped):
        self.btn_stop.setVisible(False)
        self.btn_send.setVisible(True)
        # NOTE: self.worker set to None AFTER all stop/done logic to prevent races

        # Handle automatic return to primary model after successful fallback
        if getattr(self, "_pending_fallback_return", False):
            primary_model = getattr(self, "_fallback_primary_model", None)
            if primary_model and primary_model != self.settings.get("selected_model", ""):
                self.settings["selected_model"] = primary_model
                save_json(F_SETTINGS, self.settings)
                self.update_model_dropdown()
                self.show_toast(f"✅ Rate limit recovered! Returned to primary model: {primary_model}", icon="✅")
            self._pending_fallback_return = False
            self._fallback_primary_model = None

        streaming_mode = self.settings.get("streaming_mode", "Letter-by-Letter")
        text_speed = self.settings.get("text_speed", "Normal")

        meta = {
            "turn_tokens": tokens,
            "think_time": think_time,
            "model": self.settings.get("selected_model", ""),
            "time": datetime.now().strftime("%H:%M")
        }

        if stopped:
            if hasattr(self, "_typing_timer") and self._typing_timer.isActive():
                self._typing_timer.stop()
            if hasattr(self, "active_stream_bubble") and self.active_stream_bubble:
                try:
                    self.active_stream_bubble.deleteLater()
                except RuntimeError:
                    pass
                self.active_stream_bubble = None

            ghost_reply = self._displayed_text or "*(stopped immediately)*"
            final_bubble = MessageBubbleNew(
                "assistant", ghost_reply, meta,
                glass_opacity=self.settings.get("glass_opacity", 0.72),
                is_ghost=True, chat_app=self
            )
            self.chat_layout.insertWidget(self.chat_layout.count() - 1, final_bubble, 0, Qt.AlignmentFlag.AlignLeft)
            self.update_all_bubble_geometries()
            self.ghost_bubble = final_bubble
            self.show_toast("Generation stopped by user 🛑", icon="🛑")
            self.worker = None
            return

        if reply and not self._stream_buffer:
            self._stream_buffer = reply

        self.worker = None
        self._generation_finished = True
        self._pending_meta = meta
        self._pending_reply = reply
        self._pending_sid = sid

        # If Word-by-Word or Instant or all characters already typed, finalize immediately
        if streaming_mode == "Word-by-Word" or text_speed == "Instant" or len(self._displayed_text) >= len(self._stream_buffer):
            if hasattr(self, "_typing_timer") and self._typing_timer.isActive():
                self._typing_timer.stop()
            self._finalize_stream_response()

    def _finalize_stream_response(self):
        reply = getattr(self, "_pending_reply", "") or self._displayed_text or self._stream_buffer
        meta = getattr(self, "_pending_meta", None) or {
            "turn_tokens": max(1, len(reply) // 4),
            "think_time": 0.5,
            "model": self.settings.get("selected_model", ""),
            "time": datetime.now().strftime("%H:%M")
        }
        sid = getattr(self, "_pending_sid", self.current_sid)

        # ── AGENT MODE: Standalone cards already live in chat_layout! ──────
        preserved_cards = []

        # Safely check if active_stream_bubble still exists (not deleted)
        bubble_idx = -1
        if hasattr(self, "active_stream_bubble") and self.active_stream_bubble:
            try:
                # This will raise RuntimeError if C++ object was deleted
                bubble_idx = self.chat_layout.indexOf(self.active_stream_bubble)
                self.active_stream_bubble.deleteLater()
            except RuntimeError:
                # C++ object already deleted, bubble_idx stays -1
                pass
            self.active_stream_bubble = None

        if bubble_idx == -1:
            bubble_idx = self.chat_layout.count() - 1

        final_bubble = MessageBubbleNew(
            "assistant", reply, meta,
            glass_opacity=self.settings.get("glass_opacity", 0.72),
            is_ghost=False, chat_app=self
        )
        
        # ── Re-attach preserved agent tool cards to the new bubble ──
        if preserved_cards and hasattr(final_bubble, "layout_v"):
            for card in preserved_cards:
                card.setParent(final_bubble)
                final_bubble.layout_v.addWidget(card)
        
        if bubble_idx != -1:
            self.chat_layout.insertWidget(bubble_idx, final_bubble, 0, Qt.AlignmentFlag.AlignLeft)
        else:
            self.chat_layout.insertWidget(self.chat_layout.count() - 1, final_bubble, 0, Qt.AlignmentFlag.AlignLeft)

        self.update_all_bubble_geometries()
        self.scroll_bottom(force=False)
        play_ui_sound("recv", 0.5)

        # ── DRAIN MESSAGE QUEUE: Auto-send next queued message if any ──
        if hasattr(self, "_message_queue") and self._message_queue:
            next_text, next_attachments = self._message_queue.pop(0)
            remaining = len(self._message_queue)
            self.show_toast(f"Sending queued message...{f' ({remaining} remaining)' if remaining else ''}", icon="📬")
            self.pending_attachments = next_attachments
            self.edit_input.setPlainText(next_text)
            QTimer.singleShot(300, self.send_message)

        if sid in self.sessions:
            ses = self.sessions[sid]
            
            # Prepend agent actions history tags if any occurred in this turn
            saved_reply = reply
            if hasattr(self, "_turn_agent_actions") and self._turn_agent_actions:
                saved_reply = "".join(self._turn_agent_actions) + reply
                self._turn_agent_actions = []
                
            ses.setdefault("memory", []).append({
                "role": "assistant", "content": saved_reply,
                "turn_tokens": meta.get("turn_tokens", 0),
                "think_time": meta.get("think_time", 0.0)
            })
            save_json(F_SESSIONS, self.sessions)
            # Auto-generate AI title after a few exchanges (like ChatGPT)
            if len(ses.get("memory", [])) >= 4 and ses.get("title", "").strip() in ("New Chat", "New Chat ✨", ""):
                self._auto_generate_title(sid)
            self.refresh_history_list()
        tokens = meta.get("turn_tokens", 0)
        think_time = meta.get("think_time", 0.0)
        self.show_toast(f"Cel replied! ({tokens:,} tokens in {think_time}s) 💖", icon="✓")
        self.show_toast(f"Zoom: {int(self.zoom_level * 100)}%", icon="🔍")

    def update_all_bubble_geometries(self):
        if not hasattr(self, "chat_scroll") or not hasattr(self, "chat_layout"):
            return
        vp_w = self.chat_scroll.viewport().width()
        max_target = min(840, max(260, int(vp_w * 0.82)))
        for i in range(self.chat_layout.count()):
            item = self.chat_layout.itemAt(i)
            w = item.widget() if item else None
            if w and isinstance(w, MessageBubbleNew):
                w.update_dynamic_width(max_target)

    def compact_current_session(self):
        """Compact conversation history to conserve quota, prevent context overflow, and speed up turns."""
        play_ui_sound("click", 0.5)
        ses = self.sessions.get(self.current_sid)
        if not ses or "memory" not in ses or not ses["memory"]:
            self.show_toast("No messages to compact!", icon="ℹ️")
            return
        
        mem = ses["memory"]
        if len(mem) <= 4:
            self.show_toast(f"Chat is already compact ({len(mem)} messages)! ✨", icon="📦")
            return
        
        tokens_before = sum(len(m.get("content", "")) // 4 for m in mem)
        
        # Keep recent 4 messages intact
        keep_recent = mem[-4:]
        earlier_messages = mem[:-4]
        
        summary_points = []
        for idx, m in enumerate(earlier_messages):
            role = "User" if m.get("role") == "user" else "Cel"
            c = m.get("content", "").strip()
            c = re.sub(r'<think>.*?</think>', '', c, flags=re.DOTALL)
            c = re.sub(r'<agent_action.*?</agent_action>', '', c, flags=re.DOTALL).strip()
            snippet = c[:160] + ("..." if len(c) > 160 else "")
            if snippet:
                summary_points.append(f"- **{role}**: {snippet}")
        
        recap_text = "**[COMPACTED CONTEXT SUMMARY]**\n" + "\n".join(summary_points[:12])
        if len(summary_points) > 12:
            recap_text += f"\n*(and {len(summary_points) - 12} earlier exchanges condensed)*"
        
        compacted_entry = {
            "role": "system",
            "content": recap_text,
            "time": datetime.now().strftime("%H:%M"),
            "model": "Context Compressor"
        }
        
        ses["memory"] = [compacted_entry] + keep_recent
        save_json(F_SESSIONS, self.sessions)
        
        tokens_after = sum(len(m.get("content", "")) // 4 for m in ses["memory"])
        saved = max(0, tokens_before - tokens_after)
        
        self.switch_session(self.current_sid)
        play_ui_sound("pop", 0.5)
        self.show_toast(f"Context compacted! Saved ~{saved:,} tokens (reduced to {len(ses['memory'])} entries) 📦", icon="📦")

    def trigger_ai_rename(self, sid=None, force=False):
        if not sid: sid = self.current_sid
        ses = self.sessions.get(sid)
        if not ses: return
        mem = ses.get("memory", [])
        if not mem: return

        u_msg = next((m.get("content", "") for m in mem if m.get("role") == "user"), "")
        a_msg = next((m.get("content", "") for m in mem if m.get("role") == "assistant"), "")
        if not u_msg: return

        context = f"User: {u_msg}\nCel: {a_msg}"
        self.show_toast("AI is generating a smart title for this chat...", icon="✨")
        worker = AIRenameWorker(sid, context, self.settings, self.models, self.providers, self)
        worker.signals.finished.connect(self._on_ai_rename_finished)
        self._rename_worker = worker
        worker.start()

    def _auto_generate_title(self, sid):
        """Auto-generate a ChatGPT-style title from recent conversation history."""
        ses = self.sessions.get(sid)
        if not ses: return
        mem = ses.get("memory", [])
        if len(mem) < 4: return  # Need at least 2 exchanges
        
        # Get last 3 user-assistant pairs
        context_parts = []
        for m in mem[-6:]:  # Last 6 messages = 3 pairs
            role = m.get("role", "")
            content = m.get("content", "").strip()
            if content:
                prefix = "User" if role == "user" else "Cel"
                context_parts.append(f"{prefix}: {content}")
        
        if len(context_parts) < 2: return
        
        context = "\n".join(context_parts)
        self.show_toast("AI is generating a smart title...", icon="✨")
        
        # Use a more detailed prompt for auto-title generation
        prompt = (
            "Generate a concise, descriptive title (max 50 chars) for this conversation. "
            "Focus on the main topic/task. No quotes, no preamble.\n\n"
            f"{context}"
        )
        
        worker = AIRenameWorker(sid, prompt, self.settings, self.models, self.providers, self)
        worker.signals.finished.connect(lambda s, t: self._on_auto_title_finished(s, t))
        self._auto_title_worker = worker
        worker.start()

    def _on_auto_title_finished(self, sid, new_title):
        if sid in self.sessions:
            ses = self.sessions[sid]
            # Only update if still unnamed
            if ses.get("title", "").strip() in ("New Chat", "New Chat ✨", ""):
                ses["title"] = new_title
                if self.current_sid == sid:
                    self.lbl_chat_title.setText(f"💬 {new_title}")
                save_json(F_SESSIONS, self.sessions)
                self.refresh_history_list()
                self.show_toast(f"📝 Auto-titled: {new_title}", icon="✨")

    def _on_ai_rename_finished(self, sid, new_title):
        if sid in self.sessions:
            self.sessions[sid]["title"] = new_title
            if self.current_sid == sid:
                self.lbl_chat_title.setText(f"💬 {new_title}")
            save_json(F_SESSIONS, self.sessions)
            self.refresh_history_list()
            self.show_toast(f"AI Named: {new_title}", icon="✨")

    def truncate_chat_with_undo(self, bubble_widget):
        idx = self.chat_layout.indexOf(bubble_widget)
        if idx == -1: return
        while self.chat_layout.count() > idx + 1:
            item = self.chat_layout.takeAt(idx + 1)
            w = item.widget()
            if w:
                w.deleteLater()
            else:
                del item
        
        # Always ensure a single vertical stretch is appended at the end of the layout to keep bottom space clean
        self.chat_layout.addStretch(1)
        
        ses = self.sessions.get(self.current_sid)
        if ses and "memory" in ses:
            # Match memory exactly with remaining message count
            remaining_count = 0
            for i in range(self.chat_layout.count()):
                w = self.chat_layout.itemAt(i).widget()
                if isinstance(w, MessageBubbleNew):
                    remaining_count += 1
            ses["memory"] = ses["memory"][:remaining_count]
            save_json(F_SESSIONS, self.sessions)
            self.refresh_history_list()

    def retry_message(self, bubble_widget):
        """Retry a user message without duplicating the bubble or messing up memory."""
        idx = self.chat_layout.indexOf(bubble_widget)
        if idx == -1: return
        
        # Truncate any subsequent assistant response or future bubbles
        self.truncate_chat_with_undo(bubble_widget)
        
        # Now regenerate assistant response directly
        self.regenerate_response()

    # ===== Qwen-style Edit Mode with Version Cycling =====
    def enter_edit_mode(self, bubble_widget):
        """Enter edit mode for a user message - Qwen style with version cycling."""
        if self._edit_mode:
            self.cancel_edit_mode()  # Exit any existing edit mode first
        
        idx = self.chat_layout.indexOf(bubble_widget)
        if idx == -1:
            return
        
        # Only allow editing user messages
        if bubble_widget.role != "user":
            self.show_toast("Can only edit your own messages", icon="⚠️")
            return
        
        ses = self.sessions.get(self.current_sid)
        if not ses or "memory" not in ses:
            return
        
        # Store original state
        self._edit_mode = True
        self._edit_bubble = bubble_widget
        self._edit_original_content = bubble_widget.content
        self._edit_original_idx = idx
        
        # Count existing versions for this message (look for edited versions in memory)
        original_msg_idx = idx // 2  # Each exchange = 2 messages (user + assistant)
        version_count = 0
        for m in ses["memory"]:
            if m.get("role") == "user" and m.get("content", "").startswith("[v") and "]" in m.get("content", ""):
                try:
                    v = int(m["content"].split("[v")[1].split("]")[0])
                    version_count = max(version_count, v)
                except:
                    pass
        
        self._edit_version = version_count + 1
        
        # Show cancel button and update send button
        self.btn_cancel_edit.setVisible(True)
        self.btn_send.setIcon(QIcon())  # Remove icon
        self.btn_send.setText(f"✓ Save v{self._edit_version}")
        self.btn_send.setToolTip(f"Save as version {self._edit_version}")
        
        # Populate input with current content
        self.edit_input.setPlainText(bubble_widget.content)
        self.edit_input.setFocus()
        
        # Visual feedback on bubble
        bubble_widget.setStyleSheet("""
            QFrame {
                background: qlineargradient(x1:0, y1:0, x2:1, y2:1, stop:0 rgba(147, 51, 234, 0.15), stop:1 rgba(32, 18, 52, 0.15));
                border: 2px solid #9333EA;
                border-radius: 14px;
            }
        """)
        
        self.show_toast(f"Editing message... (version {self._edit_version})", icon="✏️")

    def cancel_edit_mode(self):
        """Cancel edit mode and restore original message."""
        if not self._edit_mode:
            return
        
        # Restore original content in bubble safely
        if self._edit_bubble:
            try:
                self._edit_bubble.content = self._edit_original_content
                if getattr(self._edit_bubble, "body_label", None):
                    self._edit_bubble.body_label.setHtmlText(format_cel_markdown(self._edit_original_content))
                max_w = getattr(self._edit_bubble, "max_allowed_w", 600)
                self._edit_bubble.update_dynamic_width(max_w)
                self._edit_bubble.setStyleSheet("")  # Remove highlight
                self._edit_bubble.updateGeometry()
            except (RuntimeError, AttributeError):
                pass
        
        # Reset UI
        self.btn_cancel_edit.setVisible(False)
        self.btn_send.setIcon(QIcon(str(ASSETS_DIR / "send.png")))
        self.btn_send.setText("")
        self.btn_send.setToolTip("")
        self.edit_input.clear()
        
        # Reset state
        self._edit_mode = False
        self._edit_bubble = None
        self._edit_original_content = ""
        self._edit_original_idx = -1
        self._edit_version = 0
        
        self.update_all_bubble_geometries()
        self.show_toast("Edit cancelled, original restored", icon="↩️")

    def save_edit(self):
        """Save the edited message and regenerate response."""
        if not self._edit_mode or not self._edit_bubble:
            return False
        
        new_content = self.edit_input.toPlainText().strip()
        if not new_content:
            self.show_toast("Cannot save empty message", icon="⚠️")
            return False
        
        ses = self.sessions.get(self.current_sid)
        if not ses or "memory" not in ses:
            return False
        
        # Update the bubble content with version marker safely
        versioned_content = f"[v{self._edit_version}] {new_content}"
        self._edit_bubble.content = versioned_content
        try:
            if getattr(self._edit_bubble, "body_label", None):
                self._edit_bubble.body_label.setHtmlText(format_cel_markdown(versioned_content))
            self._edit_bubble.setStyleSheet("")  # Remove highlight
            max_w = getattr(self._edit_bubble, "max_allowed_w", 600)
            self._edit_bubble.update_dynamic_width(max_w)
            self._edit_bubble.updateGeometry()
        except (RuntimeError, AttributeError):
            pass
        
        # Update memory - replace the user message at the correct index
        msg_idx = self._edit_original_idx // 2
        if msg_idx < len(ses["memory"]):
            ses["memory"][msg_idx]["content"] = versioned_content
        
        # Truncate everything after this message (like Qwen)
        self.truncate_chat_with_undo(self._edit_bubble)
        
        # Reset edit mode UI
        self.btn_cancel_edit.setVisible(False)
        self.btn_send.setIcon(QIcon(str(ASSETS_DIR / "send.png")))
        self.btn_send.setText("")
        self.btn_send.setToolTip("")
        self.edit_input.clear()
        
        # Reset state
        self._edit_mode = False
        self._edit_bubble = None
        self._edit_original_content = ""
        self._edit_original_idx = -1
        self._edit_version = 0
        
        self.update_all_bubble_geometries()
        
        # Regenerate assistant response (don't create new user bubble)
        self.regenerate_response()
        return True

    def regenerate_response(self):
        """Regenerate AI response for the last user message without creating a new user bubble."""
        ses = self.sessions.get(self.current_sid)
        if not ses or "memory" not in ses or not ses["memory"]:
            return
        
        # Find the last user message
        last_user_msg = None
        last_user_idx = -1
        for i in range(len(ses["memory"]) - 1, -1, -1):
            if ses["memory"][i].get("role") == "user":
                last_user_msg = ses["memory"][i]
                last_user_idx = i
                break
        
        if not last_user_msg:
            return
        
        text = last_user_msg.get("content", "")
        if not text:
            return
        
        # Remove any version markers for sending to API
        clean_text = re.sub(r'^\[v\d+\]\s*', '', text)
        
        # Get attachments from the last user bubble if any
        img_paths = []
        files_data = []
        for i in range(self.chat_layout.count() - 1, -1, -1):
            item = self.chat_layout.itemAt(i)
            w = item.widget() if item else None
            if w and isinstance(w, MessageBubbleNew) and w.role == "user":
                img_paths = w.attached_images or []
                files_data = w.attached_files or []
                break
        
        attachments_to_send = []
        for img in img_paths:
            attachments_to_send.append({"type": "image", "path": img})
        for f in files_data:
            attachments_to_send.append({"type": "file", **f})
        
        # Set up streaming for regeneration
        self.btn_stop.setVisible(True)
        self.btn_send.setVisible(False)
        self._stream_buffer = ""
        self._displayed_text = ""
        self._generation_finished = False
        self._pending_meta = None
        self._pending_reply = ""
        self._pending_sid = self.current_sid
        self._chars_since_type_sound = 0
        if hasattr(self, "_typing_timer") and self._typing_timer.isActive():
            self._typing_timer.stop()
        
        self.active_stream_bubble = MessageBubbleNew(
            "assistant", "", {"time": datetime.now().strftime("%H:%M"), "model": self.settings.get("selected_model", "")},
            glass_opacity=self.settings.get("glass_opacity", 0.72), chat_app=self
        )
        self.chat_layout.insertWidget(self.chat_layout.count() - 1, self.active_stream_bubble, 0, Qt.AlignmentFlag.AlignLeft)
        self.stream_accum = ""
        
        # Check if agent mode is enabled for regeneration
        if self.settings.get("agent_mode_enabled", False):
            self._start_agent_worker(clean_text, attachments_to_send)
        else:
            if hasattr(self, "worker") and self.worker and self.worker.isRunning():
                self.worker.request_stop()
                self.worker.wait(1500)
                if self.worker.isRunning():
                    self.worker.terminate()
                    self.worker.wait(500)
                    
            self.worker = GenerationWorker(
                self.current_sid, clean_text, self.settings, self.sessions,
                self.models, self.providers, self.dev_memory, attachments_to_send
            )
            self.worker.signals.delta.connect(self.on_delta)
            self.worker.signals.done.connect(self.on_done)
            self.worker.signals.error.connect(self.on_error)
            self.worker.signals.status.connect(self._on_worker_status)
            self.worker.start()
        
        play_ui_sound("send", 0.5)

    def on_send_clicked(self):
        """Handle send button click - checks if in edit mode."""
        if self._edit_mode:
            self.save_edit()
        else:
            self.send_message()

    def branch_chat_at(self, bubble_widget):
        """Branch conversation from a specific message into a new session."""
        idx = self.chat_layout.indexOf(bubble_widget)
        if idx == -1:
            return
        
        ses = self.sessions.get(self.current_sid)
        if not ses or "memory" not in ses:
            return
        
        # Create new session with messages up to this point
        msg_idx = idx // 2  # Each exchange = 2 messages
        new_memory = ses["memory"][:msg_idx * 2 + 1]  # Include the user message
        
        new_sid = f"chat_{int(time.time() * 1000)}"
        base_title = ses.get("title", "Chat")
        new_title = f"Branched: {base_title}"
        
        self.sessions[new_sid] = {
            "title": new_title,
            "created": datetime.now().strftime("%Y-%m-%d %H:%M"),
            "memory": new_memory,
            "parent_sid": self.current_sid,
            "branch_point": msg_idx
        }
        
        save_json(F_SESSIONS, self.sessions)
        self.switch_session(new_sid)
        self.show_toast(f"Branched new chat: {new_title}", icon="🌿")

    def on_error(self, sid, title, desc):
        if hasattr(self, "btn_stop") and self.btn_stop:
            self.btn_stop.setVisible(False)
        if hasattr(self, "btn_send") and self.btn_send:
            self.btn_send.setVisible(True)
        self.worker = None

        # Check for rate limit / quota errors OR network drops and trigger model fallback
        is_rate_limit = "HTTP 429" in desc or "rate limit" in desc.lower() or "quota" in desc.lower()
        is_network_drop = "[Errno" in desc or "Name or service not known" in desc or "Timeout" in desc or "502" in desc or "503" in desc or "504" in desc or "Max retries" in desc or "Connection" in desc
        
        if self.settings.get("auto_fallback_enabled", True) and (is_rate_limit or is_network_drop):
            self._trigger_model_fallback(sid, desc, reason="Rate limited" if is_rate_limit else "Network/API failed")
            return

        # Reveal real error inside stream bubble so user is never stuck on fake thinking animation
        if hasattr(self, "active_stream_bubble") and self.active_stream_bubble:
            try:
                err_text = f"⚠️ **{title}**\n\n```\n{desc}\n```"
                self.active_stream_bubble.update_stream_text(err_text)
            except Exception:
                pass
            self.active_stream_bubble = None

        self.show_toast(f"{title}: {desc}", icon="⚠️")

    def _trigger_model_fallback(self, sid, error_desc, reason="Rate limited"):
        """Automatically switch to fallback model on rate limit/quota or network errors."""
        fallback_models = self.settings.get("fallback_models", [])
        if not fallback_models:
            self.show_toast(f"⚠️ {reason} but no fallback models configured! Add some in Model Hub.", icon="⚠️")
            return
        
        # Store primary model if not already stored
        current_model = self.settings.get("selected_model", "")
        primary_model = self.settings.get("primary_model", current_model)
        if not self.settings.get("primary_model"):
            self.settings["primary_model"] = current_model
            primary_model = current_model
        
        # Find next fallback model that's not the current one AND is available in self.models
        next_model = None
        for model in fallback_models:
            if model != current_model and model in self.models:
                next_model = model
                break
        
        if not next_model:
            self.show_toast("⚠️ All fallback models exhausted or unavailable!", icon="⚠️")
            return
        
        # Switch to fallback model
        self.settings["selected_model"] = next_model
        save_json(F_SETTINGS, self.settings)
        self.update_model_dropdown()
        
        self.show_toast(f"🔄 {reason}! Auto-switching to fallback: {next_model}", icon="🔄")
        
        # Schedule return to primary after a short delay (if enabled)
        if self.settings.get("fallback_return_to_primary", True):
            self._pending_fallback_return = True
            self._fallback_primary_model = primary_model
        
        # Retry the last user message automatically
        QTimer.singleShot(500, lambda: self.regenerate_response())


    def eventFilter(self, watched, event):
        try:
            if hasattr(self, "chat_scroll") and self.chat_scroll and watched == self.chat_scroll.viewport():
                if event.type() == event.Type.Wheel:
                    if event.modifiers() & Qt.KeyboardModifier.ControlModifier:
                        delta = event.angleDelta().y()
                        if delta != 0:
                            step = 0.08 if delta > 0 else -0.08
                            self.adjust_zoom(step)
                            return True
        except Exception:
            pass
        return super().eventFilter(watched, event)

def main():
    app = QApplication(sys.argv)
    window = CelStudioCerebrium()
    window.show()

    if "--auto-screenshot" in sys.argv:
        idx = sys.argv.index("--auto-screenshot")
        path = sys.argv[idx + 1] if idx + 1 < len(sys.argv) else "/tmp/celstudio_pyside6_screenshot.png"
        if "--settings" in sys.argv:
            window.open_settings_view()
        elif "--hub" in sys.argv:
            window.open_model_hub_view()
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
                {"role": "assistant", "content": "Hey Henny! *smiles* Look how tight and neat my bubble is! (˶˃ᆺ˂˶) 💕", "time": "17:25", "model": "Ministral-3-8B"}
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
            print(f"[SCREENSHOT_OK] Captured offscreen window screenshot at: {path}")
            os._exit(0)
        QTimer.singleShot(1500, capture)

    sys.exit(app.exec())

if __name__ == "__main__":
    main()
