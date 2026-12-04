# 03 Ui Main Window

*Auto-exported from Cellium for Gemini review*

---

## `cellium/ui/main_window.py`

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
import random
from pathlib import Path
from datetime import datetime
import numpy as np

# ============================================================
# GLOBAL REAL-TIME LOGGING SYSTEM - Immediate stdout/stderr flush
# ============================================================
_original_print = print

# --- CROSS IMPORTS ---
from cellium.ui.widgets.toggle import *
from cellium.ui.chat.glass import *
from cellium.core.logger import *
from cellium.core.config import CTX_MAP, stt_key_hint, stt_key_provider, stt_missing_key
from cellium.core.utils import *
from cellium.core.tools import *

# Wave K8: stable per-session tint colors for the history list.
SESSION_TINT_PALETTE = ("#C084FC", "#60A5FA", "#34D399", "#F472B6",
                        "#FBBF24", "#22D3EE", "#A3E635", "#FB7185")


def session_tint_color(sid) -> str:
    """Deterministic md5-based tint so every session keeps its own color."""
    digest = hashlib.md5(str(sid).encode("utf-8")).hexdigest()
    return SESSION_TINT_PALETTE[int(digest, 16) % len(SESSION_TINT_PALETTE)]
from cellium.services.sound_engine import *
from cellium.services.ai_llama import *
from cellium.services.audio_stt import *
from cellium.services.audio_tts import *
from cellium.services.ai_workers import *
from cellium.ui.settings.dialog import *
from cellium.ui.settings.models import *
from cellium.ui.widgets.emoji import *
from cellium.ui.widgets.wallpaper import *
from cellium.ui.avatar.studio import AvatarStudioWidget
from cellium.ui.live import LiveModeController, LiveStage
from cellium.ui.live.call_transition import CallTransition


from cellium.ui.chat.bubble import *
from cellium.ui.chat.timeline import ChatTimelineHost

#: Bubbles rendered per event-loop tick when opening a chat. Small enough that
#: the window repaints between batches - 40 in one pass measured 784 ms of jank.
RENDER_CHUNK_SIZE = 8


def _wake_retry_delay(fails: int) -> float:
    """Backoff between Hey Cel restarts: 5 s, 10 s, 20 s, 40 s, then 60 s.

    A broken mic must not hot-spin the watchdog - but a mic that was merely
    busy while the call tore down is retried within seconds.
    """
    try:
        n = max(1, int(fails))
    except (TypeError, ValueError):
        n = 1
    return min(60.0, 5.0 * (2.0 ** (n - 1)))


class _WakeRingOverlay(QWidget):
    """Gemini-style wake ring: purple → dark-blue → white glow travelling the
    screen edge while Cel snapshots the desktop.

    Frameless Tool + StayOnTop so it floats over borderless-fullscreen games
    too (exclusive-fullscreen apps bypass the compositor - there it cannot
    show, and the chime + pet still fire). Transparent to the mouse, deletes
    itself after ~2.4 s. Pure QTimer repaints - no OpenGL, no threads.
    """

    DURATION_MS = 2400

    def __init__(self):
        super().__init__(None, Qt.WindowType.FramelessWindowHint
                         | Qt.WindowType.WindowStaysOnTopHint
                         | Qt.WindowType.Tool)
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents, True)
        self.setAttribute(Qt.WidgetAttribute.WA_ShowWithoutActivating, True)
        try:
            screen = QGuiApplication.primaryScreen()
            if screen is not None:
                self.setGeometry(screen.geometry())
        except Exception:
            pass
        self._t0 = time.monotonic()
        self._tick = QTimer(self)
        self._tick.setInterval(16)
        self._tick.timeout.connect(self._step)
        self._tick.start()

    def _progress(self) -> float:
        try:
            return min(1.0, (time.monotonic() - self._t0) * 1000.0
                       / self.DURATION_MS)
        except Exception:
            return 1.0

    def _step(self) -> None:
        try:
            if self._progress() >= 1.0:
                self._tick.stop()
                self.close()
                self.deleteLater()
                return
            self.update()
        except Exception:
            pass

    def paintEvent(self, event) -> None:  # noqa: N802 - Qt naming
        try:
            p = self._progress()
            # Envelope: fade in, hold, fade out.
            if p < 0.12:
                alpha = p / 0.12
            elif p > 0.72:
                alpha = max(0.0, (1.0 - p) / 0.28)
            else:
                alpha = 1.0
            q = QPainter(self)
            q.setRenderHint(QPainter.RenderHint.Antialiasing)
            r = self.rect()
            w, h = max(1, r.width()), max(1, r.height())
            m = 14
            pw, ph = w - 2 * m, h - 2 * m
            # 1. soft purple aura (wide, translucent)
            aura = QPen(QColor(168, 85, 247, int(90 * alpha)))
            aura.setWidth(16)
            q.setPen(aura)
            q.drawRoundedRect(m, m, pw, ph, 26, 26)
            # 2. dark-blue body
            body = QPen(QColor(37, 64, 199, int(210 * alpha)))
            body.setWidth(6)
            q.setPen(body)
            q.drawRoundedRect(m, m, pw, ph, 26, 26)
            # 3. travelling white dashes - the motion cue
            march = QPen(QColor(255, 255, 255, int(235 * alpha)))
            march.setWidth(2.5)
            march.setStyle(Qt.PenStyle.DashLine)
            try:
                march.setDashOffset(-p * (2 * (pw + ph)))
            except Exception:
                pass
            q.setPen(march)
            q.drawRoundedRect(m + 1, m + 1, pw - 2, ph - 2, 25, 25)
            q.end()
        except Exception:
            pass


class ChatScrollArea(QScrollArea):
    """Zero-ghosting transparent scroll area that forces full repaints on scroll."""
    def __init__(self, parent=None):
        super().__init__(parent)
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self.setFrameShape(QFrame.Shape.NoFrame)
        self.setStyleSheet("background: transparent; border: none;")
        if self.viewport():
            self.viewport().setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
            self.viewport().setAutoFillBackground(False)
            self.viewport().setStyleSheet("background: transparent; border: none;")

    def scrollContentsBy(self, dx, dy):
        super().scrollContentsBy(dx, dy)
        if self.viewport():
            self.viewport().update()


class CelStudioCerebrium(QMainWindow):
    def __init__(self):
        super().__init__()
        self.setWindowTitle("Cellium")
        self.resize(1180, 750)
        self.setMinimumSize(780, 520)

        # Set window icon
        icon_path = ASSETS_DIR / "icon.webp"
        if icon_path.exists():
            self.setWindowIcon(QIcon(str(icon_path)))

        # Load settings and merge with defaults to ensure all new keys exist
        loaded_settings = load_json(F_SETTINGS, {})
        self.settings = {**DEFAULT_SETTINGS, **loaded_settings}
        global CURRENT_SOUND_PACK
        CURRENT_SOUND_PACK = self.settings.get("sound_pack", "Modern Cozy & Musical")
        # Per-sound volumes + custom .wav overrides, mirrored for play_ui_sound.
        try:
            configure_sounds(self.settings)
        except Exception:
            pass
        # Noise gate reads profile + strength from these keys at boot (F1).
        try:
            from cellium.services import noise_gate
            noise_gate.configure(self.settings)
        except Exception:
            pass
        # verbose_logging: the console and the in-app log viewer always run;
        # only the on-disk file is optional.
        try:
            set_verbose(bool(self.settings.get("verbose_logging", True)))
        except Exception:
            pass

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
        self._turn_parts = []           # Chronological turn segments: text blobs + agent_action tags
        self._active_agent_cards = {}   # tool_name -> list of pending AgentToolCards (FIFO)
        self._worker_watchdog = None    # QTimer syncing Stop/Send with worker.isRunning()
        self._stop_btn_locked = False   # User pressed Stop - don't re-show Stop until next send
        self._orphan_ticks = 0          # Grace ticks before force-finalizing dead streams
        self._pending_tool_diff = None  # Unified diff stashed between tool_diff and tool_result
        self._render_queue = []         # Tail bubbles still to render (progressive open)
        self._rendered_mem = set()      # (sid, mem_i) already on screen - never paint twice
        self._wheel_locked = bool(self.settings.get("disable_chat_wheel", False))

        self.init_ui()
        self._install_apple_tactile_sound_filter()
        self.init_data()
        # Restore persisted zoom (stylesheets use font-size: Npx which overrides setFont).
        # Applied synchronously - the old singleShot(0) restore could lose to
        # later startup work, leaving the pill showing e.g. 116% on a 100% UI.
        try:
            self._restore_zoom()
        except Exception:
            pass

    def _restore_zoom(self):
        saved_zoom = float(self.settings.get("zoom_level", 1.0) or 1.0)
        self.zoom_level = max(0.5, min(2.5, saved_zoom))
        if hasattr(self, "lbl_zoom"):
            self.lbl_zoom.setText(f"{int(self.zoom_level * 100)}%")
        if abs(self.zoom_level - 1.0) > 1e-6 or self.font_scale_factor() != 1.0:
            self.set_zoom(self.zoom_level)

    def showEvent(self, event):
        super().showEvent(event)
        if not getattr(self, "_initial_zoom_synced", False):
            self._initial_zoom_synced = True
            if abs(getattr(self, "zoom_level", 1.0) - 1.0) > 1e-6 or self.font_scale_factor() != 1.0:
                self.set_zoom(self.zoom_level)
                QTimer.singleShot(0, lambda: self.set_zoom(self.zoom_level))

    def init_ui(self):
        # Global CSS Reset & Glowing Neon Saturation for Inputs/Dropdowns
        self.setStyleSheet("""
            QWidget {
                font-family: 'Google Sans', 'Inter', system-ui, sans-serif;
                font-size: 13px;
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
        panel_opacity = self.settings.get("panel_opacity", 0.88)
        self.left_drawer = GlassPanel(radius=18, panel_opacity=panel_opacity)
        self.left_drawer.setFixedWidth(230)
        left_v = QVBoxLayout(self.left_drawer)
        left_v.setContentsMargins(12, 16, 12, 16)
        left_v.setSpacing(8)

        brand_lbl = QLabel("🌀 Cellium")
        brand_lbl.setStyleSheet("font-size: 18px; font-weight: bold; color: #F8F4FF; border: none; background: transparent;")
        sub_lbl = QLabel("A Made Easy LLM Bridge")
        sub_lbl.setStyleSheet("font-size: 11px; color: #C084FC; margin-bottom: 8px; border: none; background: transparent;")
        left_v.addWidget(brand_lbl)
        left_v.addWidget(sub_lbl)

        btn_new = QPushButton("  New Chat")
        btn_new.setIcon(QIcon(str(ASSETS_DIR / "new_chat.png")))
        btn_new.setIconSize(QSize(18, 18))
        btn_models = QPushButton("  Model Hub")
        btn_models.setIcon(QIcon(str(ASSETS_DIR / "models.png")))
        btn_models.setIconSize(QSize(18, 18))
        btn_avatar = QPushButton("  Avatar Studio")
        btn_avatar.setIcon(QIcon(str(ASSETS_DIR / "avatar.svg")))
        btn_avatar.setIconSize(QSize(18, 18))
        btn_avatar.setToolTip("Browse all 1,520 Cerebellium expressions")
        btn_settings = QPushButton("  Settings")
        btn_settings.setIcon(QIcon(str(ASSETS_DIR / "settings.png")))
        btn_settings.setIconSize(QSize(18, 18))
        btn_analytics = QPushButton("  Analytics")
        btn_analytics.setIcon(QIcon(str(ASSETS_DIR / "analytics.png")))
        btn_analytics.setIconSize(QSize(18, 18))
        btn_notes = QPushButton("  Dev Console & Logs")
        btn_notes.setIcon(QIcon(str(ASSETS_DIR / "terminal.png")))
        btn_notes.setIconSize(QSize(18, 18))

        btn_new.clicked.connect(self.nav_new_chat)
        btn_models.clicked.connect(self.open_model_hub_view)
        btn_avatar.clicked.connect(self.open_avatar_view)
        btn_settings.clicked.connect(self.open_settings_view)
        btn_analytics.clicked.connect(self.open_analytics_view)
        btn_notes.clicked.connect(self.open_notes_view)

        for b in (btn_new, btn_models, btn_avatar, btn_settings, btn_analytics, btn_notes):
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
        self.top_bar = GlassPanel(radius=16, panel_opacity=panel_opacity)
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

        # Thinking Level Dropdown (for models that support reasoning effort).
        # Items carry stable level KEYS as userData ("low", not "✦ Low"):
        # labels were rebuilt with a different emoji set on every model change
        # ("🧠 Low" vs "✦ Low"), so text matching forgot the pick each time.
        self.combo_thinking = QComboBox()
        for _think_key, _think_label in (
                ("off", "✦ Off"), ("auto", "✦ Auto"), ("low", "✦ Low"),
                ("medium", "✦ Medium"), ("high", "✦ High")):
            self.combo_thinking.addItem(_think_label, _think_key)
        from cellium.core.utils import thinking_level_key
        _saved_think = thinking_level_key(
            self.settings.get("thinking_level", "auto"))
        _think_idx = self.combo_thinking.findData(_saved_think)
        self.combo_thinking.setCurrentIndex(_think_idx if _think_idx >= 0 else 0)
        # Normalise in memory so every reader sees one format (persisted to
        # disk at the next real save; construction itself never writes).
        self.settings["thinking_level"] = _saved_think
        self.combo_thinking.setMinimumWidth(112)
        self.combo_thinking.setMaximumWidth(175)
        try:
            self.combo_thinking.setSizeAdjustPolicy(
                QComboBox.SizeAdjustPolicy.AdjustToContents)
        except Exception:
            pass
        try:
            self.combo_thinking.view().setMinimumWidth(160)
        except Exception:
            pass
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

        # "Hey Cel" quick toggle - the panel switch for the always-on wake
        # word. Off releases the microphone entirely (battery).
        wake_on = bool(self.settings.get("listen_activation", False))
        self.btn_wake = QPushButton("🎧 Hey Cel: ON" if wake_on else "🎧 Hey Cel: OFF")
        self.btn_wake.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_wake.setSizePolicy(QSizePolicy.Policy.Fixed, QSizePolicy.Policy.Fixed)
        self.btn_wake.setToolTip("Always-on wake word: say “Okay Cel” to open Live Mode hands-free. OFF releases the mic and saves battery.")
        self._update_wake_button(wake_on)
        self.btn_wake.clicked.connect(self.toggle_wake_word)
        if wake_on:
            # Deferred so the wake word never fights startup for the mic.
            QTimer.singleShot(3000, self.refresh_wake_listener)
            # Pet mode is a saved preference, not a per-session toggle: if it
            # was on when the app closed, she comes back.
            QTimer.singleShot(3400, self.apply_companion_settings)

        self.lbl_chat_title = QLabel("✦ New Chat")
        self.lbl_chat_title.setMaximumWidth(180)
        self.lbl_chat_title.setStyleSheet("font-weight: bold; font-size: 12px; color: #F8F4FF; margin-left: 6px; border: none;")

        self.lbl_server_badge = QLabel("● Local GGUF Ready")
        self.lbl_server_badge.setStyleSheet("font-size: 11px; color: #A8C7FA; border: none;")

        # Pet Mode Quick Toggle Button in Top Bar
        pet_enabled = self.settings.get("pet_mode_enabled", False)
        top_h.addWidget(self.btn_toggle_drawer)
        top_h.addWidget(zoom_pill)
        top_h.addWidget(self.model_selector, stretch=1)
        top_h.addWidget(self.combo_thinking)
        top_h.addWidget(self.btn_top_agent)
        top_h.addWidget(self.btn_wake)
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
        self.chat_workspace.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self.chat_workspace.setStyleSheet("background: transparent; border: none;")
        chat_ws_v = QVBoxLayout(self.chat_workspace)
        chat_ws_v.setContentsMargins(0, 0, 0, 0)
        chat_ws_v.setSpacing(8)

        self.chat_substack = QStackedWidget()
        self.chat_substack.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self.chat_substack.setStyleSheet("background: transparent; border: none;")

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
        self.chat_scroll = ChatScrollArea()
        self.chat_scroll.setWidgetResizable(True)
        self.chat_scroll.setFrameShape(QFrame.Shape.NoFrame)
        self.chat_scroll.setStyleSheet("background: transparent; border: none;")
        self._auto_scroll_anchored = True
        self.chat_scroll.verticalScrollBar().rangeChanged.connect(self._on_scroll_range_changed)
        self.chat_scroll.verticalScrollBar().valueChanged.connect(self._on_scroll_value_changed)
        self.chat_scroll.viewport().installEventFilter(self)

        self.chat_content = ChatTimelineHost()
        self.chat_content.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self.chat_layout = QVBoxLayout(self.chat_content)
        self.chat_layout.setContentsMargins(44, 12, 16, 12)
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
        # CelMoji merge: the picker reads/writes frecency + pins + bans here.
        try:
            self.emoji_picker.settings = self.settings
        except Exception:
            pass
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
        self.input_pill = GlassPanel(radius=28, panel_opacity=panel_opacity)
        self.input_pill.setMinimumHeight(58)
        self.input_pill.mousePressEvent = self.on_pill_clicked
        pill_h = QHBoxLayout(self.input_pill)
        pill_h.setContentsMargins(10, 6, 12, 6)
        pill_h.setSpacing(8)

        self.btn_attach = QPushButton()
        self.btn_attach.setIcon(QIcon(str(ASSETS_DIR / "icons" / "ui_paperclip.svg")))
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
        self.btn_emoji.setFixedSize(36, 36)
        self.btn_emoji.setStyleSheet("""
            QPushButton {
                background: rgba(255,255,255,0.06); border-radius: 18px;
                font-size: 18px; color: white; border: none;
            }
            QPushButton:hover { background: rgba(147, 51, 234, 0.5); }
        """)
        self.btn_emoji.clicked.connect(self.toggle_emoji_picker)
        self._emoji_face_pool = all_emoji_pool()
        self._emoji_face_prev = None
        self.roll_emoji_face_button()

        self.edit_input = ChatInputEdit(self.input_pill)
        self.edit_input.setPlaceholderText("Message Cellium...")
        self.edit_input.returnPressed.connect(self.on_send_clicked)
        self.edit_input.filePasted.connect(self.handle_paste)
        self.edit_input.setStyleSheet("""
            QTextEdit {
                background: transparent; color: #F8F4FF; border: none; font-size: 14px; padding: 4px 8px;
            }
        """)
        self.edit_input.setMinimumHeight(38)

        self.btn_mic = QPushButton()
        self.btn_mic.setIcon(QIcon(str(ASSETS_DIR / "icons" / "ui_mic.svg")))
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
        self.btn_cancel_edit = QPushButton("Cancel")
        self.btn_cancel_edit.setIcon(QIcon(str(ASSETS_DIR / "icons" / "ui_x.svg")))
        self.btn_cancel_edit.setIconSize(QSize(14, 14))
        self.btn_cancel_edit.setFixedSize(96, 36)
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

        self.btn_stop = QPushButton("Stop")
        self.btn_stop.setIcon(QIcon(str(ASSETS_DIR / "icons" / "ui_stop.svg")))
        self.btn_stop.setIconSize(QSize(14, 14))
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
        self.btn_send.setIcon(QIcon(str(ASSETS_DIR / "icons" / "ui_send.svg")))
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

        # ── CelAS Live Mode: full-screen voice companion ───────────────
        self.btn_live = QPushButton()
        self.btn_live.setIcon(QIcon(str(ASSETS_DIR / "icons" / "ui_phone.svg")))
        self.btn_live.setIconSize(QSize(20, 20))
        self.btn_live.setToolTip("Live call with Cel - clears the whole screen")
        self.btn_live.setCursor(Qt.PointingHandCursor)
        self.btn_live.setFixedSize(38, 38)
        self.btn_live.setStyleSheet("""
            QPushButton {
                background: qlineargradient(x1:0, y1:0, x2:1, y2:1, stop:0 #059669, stop:1 #34D399);
                border: 1.5px solid #6EE7B7; border-radius: 19px; font-size: 15px; color: white;
            }
            QPushButton:hover { background: #10B981; }
        """)
        self._live_stage = LiveStage(parent=self)
        self._live_stage.setVisible(False)
        self._live = LiveModeController(self, self._live_stage)
        # Wired here, once, at construction: enter_live() already checks the
        # speech-engine credential, and _wire_live_controls() only runs
        # *after* that - so a handler attached there would miss the first call.
        try:
            self._live.stt_key_required.connect(self._live_stt_key_required)
        except Exception:
            pass
        self.btn_live.clicked.connect(self._enter_live_mode)
        self._live.ended.connect(self._exit_live_mode)
        # Hey Cel self-heal: the post-call restart can land while the OS is
        # still releasing the mic, and a dead listener used to stay deaf
        # forever. This ticks every 4 s (a few attribute reads - free) and
        # restarts the listener with backoff when it should be up but is not.
        self._wake = None
        self._wake_fails = 0
        self._wake_next_retry = 0.0
        self._wake_last_heard = ("", 0.0)
        self._wake_last_err_toast = 0.0
        self._wake_watchdog = QTimer(self)
        self._wake_watchdog.setInterval(4000)
        self._wake_watchdog.timeout.connect(self._wake_watchdog_tick)
        self._wake_watchdog.start()

        pill_h.addWidget(self.btn_attach)
        pill_h.addWidget(self.btn_emoji)
        pill_h.addWidget(self.edit_input, stretch=1)
        pill_h.addWidget(self.btn_mic)
        pill_h.addWidget(self.btn_cancel_edit)
        pill_h.addWidget(self.btn_stop)
        pill_h.addWidget(self.btn_live)
        pill_h.addWidget(self.btn_send)

        # Worker watchdog: keep Stop visible while thread runs; recover stuck "thinking"
        self._worker_watchdog = QTimer(self)
        self._worker_watchdog.setInterval(350)
        self._worker_watchdog.timeout.connect(self._sync_worker_buttons)
        self._worker_watchdog.start()

        # Progressive chat rendering: drains _render_queue in small slices so
        # switching chats paints instead of freezing (#1).
        self._render_timer = QTimer(self)
        self._render_timer.setInterval(0)
        self._render_timer.timeout.connect(self._on_render_chunk)

        # Let chatbox stretch dynamically across the workspace dock
        input_container = QWidget()
        input_container_h = QHBoxLayout(input_container)
        input_container_h.setContentsMargins(20, 0, 20, 4)
        self.input_pill.setMinimumWidth(520)
        self.input_pill.setMaximumWidth(1200)
        self.input_pill.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Minimum)
        input_container_h.addWidget(self.input_pill, stretch=1)
        chat_ws_v.addWidget(input_container)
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
        self.analytics_view.cleared.connect(self._on_analytics_cleared)
        self.central_stack.addWidget(self.analytics_view)

        self.dev_notes_view = DevNotesWidget()
        self.dev_notes_view.back_to_chat.connect(self.show_chat_view)
        self.central_stack.addWidget(self.dev_notes_view)

        # Inbuilt View 5: Cerebellium Avatar Studio
        self.avatar_view = AvatarStudioWidget(self.settings)
        self.avatar_view.back_to_chat.connect(self.show_chat_view)
        self.avatar_view.companion_requested.connect(self._on_avatar_companion_request)
        self.avatar_view.variants_curated.connect(self._on_studio_variants_curated)
        self.avatar_view.set_hidden_map(self.settings.get("studio_hidden_variants", {}))
        self.central_stack.addWidget(self.avatar_view)

        # Inbuilt View 6: the Focus Clock. Built and regression-tested since
        # before the Avatar Studio, but nothing ever added it to the stack  - 
        # so a finished pomodoro timer sat unreachable at 0 references.
        self.focus_clock_view = self._build_focus_clock_page()
        self.central_stack.addWidget(self.focus_clock_view)

        # Draggable timeline scrollbar with sleek neon glass thumb
        self.chat_scroll.setStyleSheet("""
            QScrollArea { background: transparent; border: none; }
            QScrollBar:vertical {
                background: rgba(20, 14, 34, 0.4);
                width: 10px;
                margin: 0px;
                border-radius: 5px;
            }
            QScrollBar::handle:vertical {
                background: rgba(168, 85, 247, 0.5);
                min-height: 24px;
                border-radius: 5px;
            }
            QScrollBar::handle:vertical:hover {
                background: rgba(192, 132, 252, 0.85);
            }
            QScrollBar::handle:vertical:pressed {
                background: #C084FC;
            }
            QScrollBar::add-line:vertical, QScrollBar::sub-line:vertical {
                height: 0px;
            }
        """)

        # Tier-1 widgets that existed but were never attached. AGENTS.md
        # admitted this; these three lines are the fix.
        self._install_ambient_particles()
        self._install_command_palette()
        self._ensure_tray()

        main_v.addWidget(self.central_stack, stretch=1)
        root_layout.addWidget(self.main_container, stretch=1)

        # ---------------- Right Recent Chats Drawer
        self.right_drawer = GlassPanel(radius=18, panel_opacity=panel_opacity)
        self.right_drawer.setFixedWidth(0)
        self.right_drawer.setVisible(False)
        right_v = QVBoxLayout(self.right_drawer)
        right_v.setContentsMargins(12, 16, 12, 16)
        right_v.setSpacing(8)

        rh_box = QHBoxLayout()
        r_lbl = QLabel("Recent Chats")
        r_lbl.setStyleSheet("font-size: 16px; font-weight: bold; color: #F8F4FF; border: none; background: transparent;")
        btn_close_r = QPushButton()
        btn_close_r.setIcon(QIcon(str(ASSETS_DIR / "icons" / "ui_x.svg")))
        btn_close_r.setIconSize(QSize(13, 13))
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

        tint = self.settings.get("wallpaper_tint", 0.32)
        panel_opacity = self.settings.get("panel_opacity", 0.88)
        self.wallpaper_surface.set_theme_and_tint(self.active_server, tint, panel_opacity)
        self._ensure_tray()

    def on_pill_clicked(self, event):
        self.edit_input.setFocus()
        cursor = self.edit_input.textCursor()
        cursor.movePosition(QTextCursor.MoveOperation.End)
        self.edit_input.setTextCursor(cursor)

    def _apply_glass_blur(self):
        """Push the persisted glass_blur into every GlassPanel (#3).

        The setting was written by the slider but nothing ever read it, so the
        whole "Glass Blur Radius" control was decoration.
        """
        try:
            radius = int(max(0, min(64, int(self.settings.get("glass_blur", 16) or 0))))
        except (TypeError, ValueError):
            radius = 16
        self.settings["glass_blur"] = radius
        for panel in self.findChildren(GlassPanel):
            try:
                panel.set_blur(radius)
            except Exception:
                continue
        # No cache wipe here on purpose: the frost cache is keyed on the
        # *quantized* radius (4 px steps, 24-entry LRU), so slider ticks hit
        # warm entries. Wiping it every tick is what made the wallpaper look
        # permanently blurred while dragging Glass Blur (F3).

    def _apply_wheel_locks(self):
        """Honour the mouse-wheel preferences (#8)."""
        self._wheel_locked = bool(self.settings.get("disable_chat_wheel", False))

    def _on_analytics_cleared(self):
        self.analytics_data = {}
        try:
            save_json(F_ANALYTICS, self.analytics_data)
        except Exception:
            pass

    def _record_analytics(self, reply="", meta=None):
        """Append one finished turn to the persistent analytics log (#11)."""
        try:
            if meta is None:
                meta = getattr(self, "_pending_meta", None) or {}
            now = datetime.now()
            rows = self.analytics_data.get("turns")
            if not isinstance(rows, list):
                rows = []
            raw_tokens = int(meta.get("turn_tokens", 0) or 0)
            if raw_tokens <= 0 and reply and not meta:
                raw_tokens = max(1, len(reply) // 4)
            raw_secs = round(float(meta.get("think_time", 0.0) or 0.0), 2)
            rows.append({
                "ts": now.isoformat(timespec="seconds"),
                "day": now.strftime("%Y-%m-%d"),
                "model": str(meta.get("model")
                             or self.settings.get("selected_model") or "unknown"),
                "tokens": raw_tokens,
                "seconds": raw_secs,
                "chars": len(reply or ""),
            })
            self.analytics_data["turns"] = rows[-2000:]
            save_json(F_ANALYTICS, self.analytics_data)
            view = getattr(self, "analytics_view", None)
            if view is not None:
                view.set_data(self.analytics_data)
        except Exception as e:
            dev_log(f"[ANALYTICS] record failed: {e}")

    def show_toast(self, msg, icon="✨", duration=2600):
        if icon in ("⚠️", "❌", "🚨", "🚫"):
            try:
                dev_log(f"[UI-WARN] {msg}")
            except Exception:
                pass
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
        if abs(getattr(self, "zoom_level", 1.0) - 1.0) > 1e-6:
            self._apply_stylesheet_zoom(self.model_hub_view)
        self.roll_emoji_face_button()
        self.central_stack.setCurrentIndex(1)

    # ── Tier-1 widgets, finally attached ─────────────────────────────────
    def _build_focus_clock_page(self):
        """The pomodoro clock, as a real page in the stack."""
        from PySide6.QtWidgets import QSpinBox
        from cellium.ui.widgets.focus_clock import FocusClock, FocusSettings

        page = QWidget()
        lay = QVBoxLayout(page)
        lay.setContentsMargins(24, 18, 24, 24)
        lay.setSpacing(12)

        head = QHBoxLayout()
        title = QLabel("⏳  Focus Clock")
        title.setStyleSheet(
            "color:#F4F1FF; font-size:22px; font-weight:bold;"
            "background:transparent;")
        head.addWidget(title)
        head.addStretch(1)
        btn_back = QPushButton("← Back to chat")
        btn_back.setCursor(Qt.PointingHandCursor)
        btn_back.setStyleSheet("""
            QPushButton{background:rgba(255,255,255,0.06);color:#E9D5FF;
              border:1px solid rgba(192,132,252,0.40);border-radius:14px;
              padding:7px 16px;font-size:12px;}
            QPushButton:hover{background:rgba(147,51,234,0.35);}
        """)
        btn_back.clicked.connect(self.show_chat_view)
        head.addWidget(btn_back)
        lay.addLayout(head)

        hint = QLabel("Work and break rounds - entirely local, nothing uploaded. "
                      "Press Ctrl+K any time to jump back to a command.")
        hint.setWordWrap(True)
        hint.setStyleSheet(
            "color:rgba(233,213,255,0.70);font-size:12px;background:transparent;")
        lay.addWidget(hint)

        def _spin(lo, hi, val):
            sb = QSpinBox(page)
            sb.setRange(lo, hi)
            sb.setValue(val)
            sb.setSuffix(" min")
            sb.setFixedWidth(96)
            sb.setStyleSheet("""
                QSpinBox{background:rgba(22,14,38,0.55);color:#F8F4FF;
                  border:1.5px solid rgba(147,51,234,0.45);border-radius:10px;
                  padding:5px 8px;font-size:12px;}
            """)
            return sb

        dur = QHBoxLayout()
        dur.setSpacing(10)
        self.focus_work_spin = _spin(5, 90, 25)
        self.focus_short_spin = _spin(1, 30, 5)
        self.focus_long_spin = _spin(5, 60, 15)
        for label, sb in (("Work", self.focus_work_spin),
                          ("Short break", self.focus_short_spin),
                          ("Long break", self.focus_long_spin)):
            dur.addWidget(QLabel(f"{label}:"))
            dur.addWidget(sb)
        dur.addStretch(1)
        lay.addLayout(dur)

        self.focus_clock = FocusClock(page, settings=FocusSettings())
        self.focus_clock.setMinimumSize(300, 300)
        # The clock paints its own dial but builds ordinary buttons, which came
        # out as bright white Qt defaults against the dark glass. Style them here
        # so the page reads as part of the app.
        self.focus_clock.setStyleSheet("""
            QPushButton {
                background: rgba(147, 51, 234, 0.55); color: #F8F4FF;
                border: 1px solid rgba(192, 132, 252, 0.55);
                border-radius: 14px; padding: 8px 18px;
                font-size: 12px; font-weight: 600;
                min-width: 92px; max-width: 150px;
            }
            QPushButton:hover { background: rgba(147, 51, 234, 0.85); }
            QPushButton:disabled {
                background: rgba(255, 255, 255, 0.06);
                color: rgba(233, 213, 255, 0.35);
            }
        """)
        self.focus_clock.session_completed.connect(self._on_focus_session)
        lay.addWidget(self.focus_clock, stretch=1)
        return page

    def _on_focus_session(self, phase: str) -> None:
        """A round finished - say so, and flash her face."""
        try:
            play_ui_sound("recv" if phase == "work" else "pop", 0.4)
        except Exception:
            pass
        verb = "Focus round done - take a break 🌿" if phase == "work" \
            else "Break's over - back to it 💪"
        try:
            self.show_toast(verb, icon="⏳")
        except Exception:
            pass

    def open_focus_clock_view(self):
        """Inbuilt View 6 - the pomodoro clock."""
        play_ui_sound("click", 0.5)
        self.roll_emoji_face_button()
        self.central_stack.setCurrentIndex(6)
        try:
            from cellium.ui.widgets.focus_clock import FocusSettings
            self.focus_clock.settings = FocusSettings(
                work_minutes=self.focus_work_spin.value(),
                short_break_minutes=self.focus_short_spin.value(),
                long_break_minutes=self.focus_long_spin.value())
        except Exception:
            pass

    def _install_ambient_particles(self):
        """Drifting dust behind the glass.

        A child of the wallpaper surface, so the glass panels still frost the
        *image* (frost_pixmap samples ``orig_pixmap``, not the widget) and the
        particles show through the gaps. Mouse-transparent: a full-window
        overlay must never swallow a click meant for the page beneath it.
        """
        try:
            from cellium.ui.widgets.particles import ParticleCanvas
            self.particles = ParticleCanvas(self.wallpaper_surface)
            self.particles.setAttribute(
                Qt.WidgetAttribute.WA_TransparentForMouseEvents, True)
            self.particles.set_count(48)
            self.particles.set_opacity(0.55)
            self.particles.setGeometry(self.wallpaper_surface.rect())
            self.particles.lower()
            if self.settings.get("ambient_particles", True):
                self.particles.start()
            else:
                self.particles.hide()
        except Exception as exc:
            self.particles = None
            dev_log(f"[PARTICLES] unavailable: {exc}")

    def set_ambient_particles(self, on: bool) -> bool:
        """Turn the drifting dust on/off and remember it."""
        self.settings["ambient_particles"] = bool(on)
        try:
            save_json(F_SETTINGS, self.settings)
        except Exception:
            pass
        canvas = getattr(self, "particles", None)
        if canvas is None:
            return False
        if on:
            canvas.show()
            canvas.start()
        else:
            canvas.stop()
            canvas.hide()
        return True

    def _install_command_palette(self):
        """Ctrl+K - the app's own command palette, registered with what it does."""
        try:
            from cellium.ui.widgets.command_palette import (
                CommandPaletteDialog, CommandRegistry,
            )
        except Exception as exc:
            dev_log(f"[PALETTE] unavailable: {exc}")
            return
        reg = CommandRegistry()
        self._command_registry = reg

        def _reg(title, fn, **kw):
            try:
                reg.register(title, fn, **kw)
            except Exception:
                pass

        # Navigation
        _reg("Go to chat", self.show_chat_view, category="Navigate")
        _reg("Go to Model Hub", self.open_model_hub_view, category="Navigate")
        _reg("Open Settings", self.open_settings_view, category="Navigate")
        _reg("Open Analytics", self.open_analytics_view, category="Navigate")
        _reg("Open Dev Notes", self.open_notes_view, category="Navigate")
        _reg("Open Avatar Studio", self.open_avatar_view, category="Navigate")
        _reg("Open Focus Clock", self.open_focus_clock_view,
             category="Navigate", shortcut="Ctrl+Shift+F")
        # Calls
        _reg("Start / end Live call", self.toggle_live_mode_call,
             category="Live", keywords="call phone celas")
        _reg("Stop generating", self.stop_generation,
             category="Live", keywords="cancel abort")
        # View
        _reg("Toggle desktop companion (pet mode)", self.toggle_companion,
             category="Pet", keywords="pet companion floating avatar")
        _reg("Toggle ambient particles", lambda: self.set_ambient_particles(
            not self.settings.get("ambient_particles", True)),
             category="View", keywords="dust background")
        _reg("Zoom in", lambda: self.adjust_zoom(0.08), category="View")
        _reg("Zoom out", lambda: self.adjust_zoom(-0.08), category="View")
        _reg("Reset zoom", lambda: self.set_zoom(1.0), category="View")
        _reg("Rename this chat", self.trigger_ai_rename,
             category="Chat", keywords="title name")
        _reg("Compact conversation", self.compact_current_session,
             category="Chat", keywords="summarise trim tokens")
        # Sessions
        _reg("New chat", self.nav_new_chat,
             category="Chat", keywords="fresh start")

        try:
            self._command_palette = CommandPaletteDialog.install(
                self, reg, "Ctrl+K")
        except Exception as exc:
            dev_log(f"[PALETTE] install failed: {exc}")
            self._command_palette = None

    def open_settings_view(self):
        """Open Settings on a FRESH staging copy - every open rebuilds the
        page from the saved dict, so unsaved edits can never linger in the
        form and look “already saved”. Save is the only commit point."""
        play_ui_sound("click", 0.5)
        self.roll_emoji_face_button()
        try:
            cur = self.central_stack.currentIndex()
            if cur != 2:
                self._settings_return_index = cur
        except Exception:
            pass
        old = getattr(self, "settings_view", None)
        if old is not None:
            try:
                self.central_stack.removeWidget(old)
            except Exception:
                pass
            try:
                old.deleteLater()
            except Exception:
                pass
        self.settings_view = SettingsWidgetNew(self.settings)
        self.settings_view.back_to_chat.connect(self.show_chat_view)
        self.settings_view.saved.connect(self.on_settings_saved)
        self.central_stack.insertWidget(2, self.settings_view)
        if abs(getattr(self, "zoom_level", 1.0) - 1.0) > 1e-6:
            self._apply_stylesheet_zoom(self.settings_view)
        self.central_stack.setCurrentIndex(2)

    def open_analytics_view(self):
        play_ui_sound("click", 0.5)
        self.roll_emoji_face_button()
        if hasattr(self, "analytics_view") and self.analytics_view is not None:
            self.analytics_view.set_data(self.analytics_data)
        self.central_stack.setCurrentIndex(3)

    def open_notes_view(self):
        play_ui_sound("click", 0.5)
        self.roll_emoji_face_button()
        self.central_stack.setCurrentIndex(4)

    def open_avatar_view(self):
        """Inbuilt View 5 - the Cerebellium Avatar Studio."""
        play_ui_sound("click", 0.5)
        self.roll_emoji_face_button()
        self.central_stack.setCurrentIndex(5)
        view = getattr(self, "avatar_view", None)
        if view is None:
            return
        view.ensure_loaded()
        comp = getattr(self, "_companion", None)
        view.sync_companion(comp is not None and comp.visible)

    def _on_avatar_companion_request(self, action, value=""):
        """Handle requests coming out of the Avatar Studio page."""
        view = getattr(self, "avatar_view", None)
        try:
            if action == "visible":
                comp = self._ensure_companion()
                if comp is None:
                    return
                want = value == "true"
                if comp.visible != want:
                    comp.toggle()
                view.sync_companion(comp.visible)
                self.show_toast("🐾 Companion awake." if comp.visible
                                else "💤 Companion sleeping.",
                                icon="🐾" if comp.visible else "💤")
            elif action == "expression":
                comp = self._ensure_companion()
                if comp is None or not value:
                    return
                if comp.gender != view.gender and comp.set_gender(view.gender):
                    pass
                if comp.set_expression_by_name(value):
                    comp.show()
                    comp.wave()
                    view.sync_companion(comp.visible)
                    self.show_toast(f"🐾 Companion wearing {value}", icon="🐾")
            elif action == "gender":
                self.settings["companion_gender"] = value
                save_json(F_SETTINGS, self.settings)
                comp = getattr(self, "_companion", None)
                if comp is not None:
                    comp.set_gender(value)
        except Exception as e:
            # Never let a companion request break the page.
            dev_log(f"[AVATAR] companion request failed: {e}")
            self.show_toast(f"⚠️ Companion: {e}", icon="⚠️")

    def _on_studio_variants_curated(self, gender, hidden):
        """Persist the Avatar Studio wizard's keep/cull choices (fix 5.1)."""
        try:
            all_hidden = dict(self.settings.get("studio_hidden_variants", {}) or {})
            all_hidden[str(gender)] = [str(n) for n in (hidden or [])]
            self.settings["studio_hidden_variants"] = all_hidden
            save_json(F_SETTINGS, self.settings)
        except Exception:
            pass
        try:
            comp = getattr(self, "_companion", None)
            if comp is not None and hasattr(comp, "set_hidden"):
                comp.set_hidden(hidden or [])
        except Exception:
            pass
        self.show_toast(
            f"🧬 Variants curated for {gender} "
            f"({len(hidden or [])} tucked away).", icon="🧬")

    def roll_emoji_face_button(self):
        """Random face on the emoji-pill button - re-rolled on app open & panel hops."""
        if not hasattr(self, "btn_emoji") or self.btn_emoji is None:
            return
        pool = list(getattr(self, "_emoji_face_pool", None) or all_emoji_pool())
        prev = getattr(self, "_emoji_face_prev", None)
        # The raw pool carries ~1600 multi-glyph sequences (ZWJ families,
        # flags, skin tones) that render as 2-4 faces crammed into this button.
        def _one_glyph(e):
            if "‍" in e or "‎" in e or "‏" in e:
                return False
            if any("\U0001F3FB" <= c <= "\U0001F3FF" for c in e):
                return False
            if len(e) == 2 and all("\U0001F1E6" <= c <= "\U0001F1FF" for c in e):
                return False
            return len(e) <= 3
        single = [e for e in pool if _one_glyph(e)]
        choices = [f for f in (single or pool) if f != prev] or (single or pool)
        face = random.choice(choices)
        self._emoji_face_prev = face
        try:
            self.btn_emoji.setIcon(QIcon())
            self.btn_emoji.setIconSize(QSize(0, 0))
            self.btn_emoji.setText(face)
            self.btn_emoji.setToolTip("Open emoji picker 💕")
        except RuntimeError:
            pass

    def toggle_left_drawer(self):
        play_ui_sound("open" if self.left_drawer.width() == 0 else "close", 0.5)
        w = 0 if self.left_drawer.width() > 50 else 230
        self.anim_left.stop()
        self.anim_left.setStartValue(self.left_drawer.width())
        self.anim_left.setEndValue(w)
        self.anim_left.start()

    def resizeEvent(self, event):
        super().resizeEvent(event)
        # The particle canvas is a plain child of the wallpaper surface (no
        # layout manager owns it), so it kept its 100x30 construction size and
        # the dust stayed in the top-left corner of every window but the first.
        try:
            particles = getattr(self, "particles", None)
            if particles is not None and particles.parentWidget() is self.wallpaper_surface:
                particles.setGeometry(self.wallpaper_surface.rect())
        except Exception:
            pass
        if hasattr(self, 'emoji_picker') and self.emoji_picker:
            self.emoji_picker.move(20, max(20, self.main_container.height() - 340))

        # The live stage is a plain child (no layout manager), so it kept its
        # old geometry while the window grew - raw wallpaper leaked in behind
        # the call on every resize. Keep it glued to the window.
        try:
            if getattr(self, "_live", None) is not None and self._live.active:
                self._live_stage.setGeometry(self.rect())
        except Exception:
            pass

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
            self.anim_right.setEndValue(230)
            self.anim_right.start()
        else:
            self.anim_right.stop()
            self.anim_right.setStartValue(self.right_drawer.width())
            self.anim_right.setEndValue(0)
            self.anim_right.finished.connect(lambda: self.right_drawer.setVisible(False) if self.right_drawer.width() == 0 else None)
            self.anim_right.start()

    def free_all_ram_click(self):
        """Action for Free RAM button at bottom of drawer"""
        _generating = bool(
            getattr(self, "worker", None) is not None
            and self.worker.isRunning()
            and not getattr(self, "_stop_btn_locked", False)
        )
        if not _generating and hasattr(self, "_retired_workers"):
            for rw in list(self._retired_workers):
                try:
                    if hasattr(rw, "_offline_llm"):
                        rw._offline_llm = None
                except Exception:
                    pass
            self._retired_workers.clear()
        stats = free_all_ram(skip_gguf=_generating) or {}
        if _generating:
            # Generation owns the context right now - caches trimmed, model kept.
            self.show_toast("🧹 Caches trimmed - GGUF stays warm until generation ends.", icon="🧹", duration=3200)
            return
        play_ui_sound("click", 0.5)
        gguf = bool(stats.get("gguf"))
        freed_mb = float(stats.get("freed_mb") or 0.0)
        objects = int(stats.get("objects") or 0)
        if gguf:
            self.lbl_server_badge.setText("🧹 GGUF Unloaded")
        if gguf and freed_mb >= 1.0:
            self.show_toast(
                f"Freed {freed_mb:.0f} MB ({objects} objs, GGUF out) 🧹✨",
                icon="🧹", duration=3200,
            )
        elif freed_mb >= 0.5 or objects > 0:
            self.show_toast(
                f"Freed {freed_mb:.1f} MB ({objects} objs) 🧹",
                icon="🧹", duration=3000,
            )
        else:
            self.show_toast("Caches trimmed - RSS unchanged 🧹", icon="🧹")

    def toggle_emoji_picker(self):
        play_ui_sound("pop", 0.5)
        self.emoji_picker.setVisible(not self.emoji_picker.isVisible())
        if self.emoji_picker.isVisible():
            self.emoji_picker.raise_()

    def play_user_typing_sound(self, char=""):
        """Your keystrokes - a channel of their own.

        ``typing_sound_mode`` is *Cel's* streaming voice: it decides what she
        sounds like as her reply types out. It used to decide your keyboard as
        well, so changing her voice changed yours and muting her muted you.
        The user's channel is ``user_typing_sound_*``.
        """
        s = self.settings
        if not s.get("user_typing_sound_enabled", True):
            return
        mode = str(s.get("user_typing_sound_mode", "") or "")
        if mode == "None (Silent)":
            return
        try:
            vol = max(0.0, min(1.0, float(
                s.get("user_typing_sound_volume", 40)) / 100.0))
        except (TypeError, ValueError):
            vol = 0.4
        if vol <= 0.001:
            return
        if mode == "Cel Melodi (Musical chirps)":
            play_animalese_chirp(
                seed_char=str(char or "a")[:1] or "a",
                enabled=s.get("animalese_voice", True),
                variant=s.get("ac_voice_variant", "Classic AC"))
            return
        play_ui_sound("type" if mode == "Normal (UI clicks)" else "keypress",
                      vol)

    def play_typing_sound(self):
        """Back-compat alias - your keystrokes, not Cel's voice."""
        self.play_user_typing_sound()

    def _live_voice_speaks(self) -> bool:
        """True while a live call voices replies through a voice TTS host.

        Cel's typing melody (clicks/chirps) plays as each token streams in  - 
        on top of her spoken voice that is beep-boop soup, so the melody
        yields whenever a voice model owns the call.
        """
        try:
            live = getattr(self, "_live", None)
            if live is None or not live.active:
                return False
        except Exception:
            return False
        return bool(str(self.settings.get("live_voice") or "").strip())

    def insert_emoji(self, emo):
        self.edit_input.insertPlainText(emo)
        self.edit_input.setFocus()
        self.play_typing_sound()

    def on_stt_text_chosen(self, text):
        """A picked transcript lands in the box - it never replaces it.

        The multi-engine card's "Use / Edit" used to ``setPlainText`` the
        whole input, wiping whatever was half-typed. Both STT entry points
        now share the append-at-caret path.
        """
        self._append_transcript(text)
        self.edit_input.setFocus()

    def on_settings_saved(self, new_settings):
        global CURRENT_SOUND_PACK
        # Also grab context from Model Hub view if it exists (user might hit Save on main Settings tab)
        if hasattr(self, "model_hub_view") and self.model_hub_view and hasattr(self.model_hub_view, "combo_ctx"):
            ctx_text = self.model_hub_view.combo_ctx.currentText()
            new_settings["offline_n_ctx_str"] = ctx_text
            ctx_val = CTX_MAP.get(ctx_text)
            if ctx_val is not None:
                new_settings["offline_n_ctx"] = ctx_val
        # GGUF stays warm: get_or_load_llama's lazy param check reloads on next message only if needed
        prev_model = self.settings.get("selected_model", "")
        self.settings = dict(new_settings)
        if prev_model and (not self.settings.get("selected_model") or self.settings.get("selected_model") not in self.models):
            self.settings["selected_model"] = prev_model
        CURRENT_SOUND_PACK = self.settings.get("sound_pack", "Modern Cozy & Musical")
        try:
            from cellium.core.utils import set_kokoro_tts_dir
            set_kokoro_tts_dir(self.settings.get("kokoro_tts_dir", ""))
        except Exception:
            pass
        try:
            configure_sounds(self.settings)
        except Exception:
            pass
        try:
            set_verbose(bool(self.settings.get("verbose_logging", True)))
        except Exception:
            pass
        # font_scale only affects the bubble bodies, which bake their size into
        # inline HTML - so the existing bubbles have to be re-rendered, not just
        # the stylesheet updated.
        try:
            self._propagate_font_to_bubbles(self.font())
        except Exception:
            pass
        # Pet mode may have just been switched on or off in Settings.
        try:
            QTimer.singleShot(0, self.apply_companion_settings)
        except Exception:
            pass
        tint = self.settings.get("wallpaper_tint", 0.32)
        panel_opacity = self.settings.get("panel_opacity", 0.88)
        # F3: darkness is tint-only now - the old 3rd arg multiplied the two
        # together and made the wallpaper opaque whenever either slider moved.
        self.wallpaper_surface.set_theme_and_tint(self.active_server, tint)
        
        # Update all GlassPanels with new panel_opacity
        for panel in [self.left_drawer, self.top_bar, self.input_pill, self.right_drawer]:
            if hasattr(panel, 'set_panel_opacity'):
                panel.set_panel_opacity(panel_opacity)

        # glass_blur and the wheel locks finally take effect (#3, #8)
        self._apply_glass_blur()
        self._apply_wheel_locks()
        
        # F1: apply the noise gate with the freshly saved strength/enable.
        try:
            from cellium.services import noise_gate
            noise_gate.configure(self.settings)
        except Exception:
            pass

        # F3: glass_opacity is a bubble property now - repaint live bubbles.
        try:
            go = float(self.settings.get("glass_opacity", 0.72))
            for b in self.findChildren(MessageBubbleNew):
                if hasattr(b, "glass_opacity"):
                    b.glass_opacity = go
                    b.update()
        except Exception:
            pass

        # Bug 34 & 35: Re-sync Live Controller and model dropdown
        if getattr(self, "_live", None) is not None:
            try:
                self._live.sync_settings()
            except Exception:
                pass
        self.rebuild_available_models()
        self.update_model_dropdown()

        self.show_toast("Preferences saved successfully! 💖", icon="✓")
        # Back to whatever was behind Settings - not always chat, and never
        # the call stage (sync_settings no longer opens it; see live_mode).
        try:
            idx = int(getattr(self, "_settings_return_index", 0))
            if idx < 0 or idx >= self.central_stack.count() or idx == 2:
                idx = 0
        except Exception:
            idx = 0
        self.central_stack.setCurrentIndex(idx)

    # ── system tray (minimize-to-dock listening) ─────────────────────────
    def _ensure_tray(self) -> bool:
        """Create the dock icon on first minimize. False = no tray here."""
        if getattr(self, "_tray", None) is not None:
            return True
        try:
            from PySide6.QtWidgets import QMenu, QSystemTrayIcon
            from PySide6.QtGui import QAction
        except Exception:
            return False
        try:
            if not QSystemTrayIcon.isSystemTrayAvailable():
                return False
        except Exception:
            return False
        try:
            from PySide6.QtGui import QIcon
            from cellium.core.config import ASSETS_DIR
            _icon_path = ASSETS_DIR / "icon.webp"
            icon = QIcon(str(_icon_path)) if _icon_path.exists() else QIcon()
        except Exception:
            icon = None
        try:
            tray = (QSystemTrayIcon(icon, self) if icon is not None
                    else QSystemTrayIcon(self))
            tray.setToolTip(
                "Cellium - click to show, right-click for options")
            menu = QMenu()
            act_show = QAction("Show / Hide Cellium", menu)
            act_show.triggered.connect(self._tray_toggle)
            menu.addAction(act_show)
            self._act_wake = QAction("🎧 Hey Cel listening", menu)
            try:
                self._act_wake.setCheckable(True)
                self._act_wake.setChecked(bool(
                    self.settings.get("listen_activation", False)))
            except Exception:
                pass
            self._act_wake.triggered.connect(self._tray_wake_flip)
            menu.addAction(self._act_wake)
            act_quit = QAction("Quit Cellium", menu)
            act_quit.triggered.connect(self._tray_quit)
            menu.addAction(act_quit)
            tray.setContextMenu(menu)
            tray.activated.connect(self._tray_activated)
            tray.show()
            self._tray = tray
            return True
        except Exception:
            return False

    def _tray_activated(self, reason) -> None:
        try:
            from PySide6.QtWidgets import QSystemTrayIcon
            if reason in (QSystemTrayIcon.ActivationReason.Trigger,
                          QSystemTrayIcon.ActivationReason.DoubleClick):
                self._tray_toggle()
        except Exception:
            pass

    def _tray_toggle(self) -> None:
        try:
            if self.isVisible():
                self.hide()
            else:
                self.showNormal()
                self.show()
                self.raise_()
                try:
                    self.activateWindow()
                except Exception:
                    pass
        except Exception:
            pass

    def _tray_wake_flip(self) -> None:
        try:
            self.toggle_wake_word()
        except Exception:
            pass
        try:
            if getattr(self, "_act_wake", None) is not None:
                self._act_wake.setChecked(bool(
                    self.settings.get("listen_activation", False)))
        except Exception:
            pass

    def _tray_quit(self) -> None:
        self._force_quit = True
        try:
            self.close()
        except Exception:
            pass

    def changeEvent(self, event) -> None:  # noqa: N802 - Qt naming
        try:
            from PySide6.QtCore import QEvent
            if (event.type() == QEvent.Type.WindowStateChange
                    and self.isMinimized()
                    and bool(self.settings.get("minimize_to_tray", True))
                    and not getattr(self, "_force_quit", False)
                    and self._ensure_tray()):
                self.hide()
                try:
                    if not getattr(self, "_tray_notified", False):
                        from PySide6.QtWidgets import QSystemTrayIcon
                        # Never claim to be listening when Hey Cel is off.
                        _wake_on = bool(self.settings.get("listen_activation", False))
                        self._tray.showMessage(
                            "Cellium is still here 🎧" if _wake_on else "Cellium is resting 💤",
                            "Listening from the dock - click the icon to bring me back."
                            if _wake_on else
                            "Hey Cel is off - parked in the dock. Click the icon to bring me back.",
                            QSystemTrayIcon.MessageIcon.Information, 4000)
                        self._tray_notified = True
                except Exception:
                    pass
                return
        except Exception:
            pass
        try:
            super().changeEvent(event)
        except Exception:
            pass

    def closeEvent(self, event):
        """Clean up TTS and threads on window close."""
        try:
            park = (bool(self.settings.get("close_to_tray", False))
                    and not getattr(self, "_force_quit", False)
                    and self._ensure_tray())
        except Exception:
            park = False
        if park:
            event.ignore()
            try:
                self.hide()
            except Exception:
                pass
            try:
                from PySide6.QtWidgets import QSystemTrayIcon
                _wake_on = bool(self.settings.get("listen_activation", False))
                self._tray.showMessage(
                    "Cellium is still here 🎧" if _wake_on else "Cellium is resting 💤",
                    "Listening from the dock - right-click the icon to quit."
                    if _wake_on else
                    "Hey Cel is off - parked in the dock. Right-click the icon to quit.",
                    QSystemTrayIcon.MessageIcon.Information, 4000)
            except Exception:
                pass
            return
        # From here no new work may start: a pending wake refresh would respawn
        # the mic thread mid-teardown (the 'cellium-rec destroyed while running'
        # hang), and the live outro would rebuild the chat for nobody.
        self._closing = True
        # Live mode owns mic + STT + stage threads - tear it down first, and
        # without the outro (which would replay the fade and rebuild chat).
        try:
            live = getattr(self, "_live", None)
            if live is not None:
                try:
                    live.ended.disconnect(self._exit_live_mode)
                except (RuntimeError, TypeError):
                    pass
                live.dispose()
        except Exception:
            pass
        # The always-on wake listener owns its own 'cellium-rec' mic thread.
        try:
            wake = getattr(self, "_wake", None)
            if wake is not None:
                wake.stop()
        except Exception:
            pass
        # A floating mini call owns a second capture loop - release it too.
        try:
            self._stop_mini_audio(silent=True)
        except Exception:
            pass
        # TTS thread: the async quit alone left it running past close on slow
        # machines, so wait for it to actually land.
        tts_thread = getattr(self, "active_tts_thread", None)
        self.stop_current_tts()
        try:
            if tts_thread is not None and tts_thread.isRunning():
                tts_thread.wait(2000)
        except Exception:
            pass
        # Stop any other running workers
        if hasattr(self, "worker") and self.worker and self.worker.isRunning():
            self.worker.terminate()
            self.worker.wait(1000)
        # Mic-button recorder: stop() is async - wait for the thread to land
        # or Qt destroys it mid-run and hangs the shutdown.
        try:
            rec = getattr(self, "audio_recorder", None)
            if rec is not None:
                try:
                    if rec.is_recording:
                        rec.stop()
                except Exception:
                    pass
                try:
                    if rec.isRunning():
                        rec.wait(2000)
                except Exception:
                    pass
        except Exception:
            pass
        if hasattr(self, "stt_worker") and self.stt_worker and self.stt_worker.isRunning():
            self.stt_worker.terminate()
            self.stt_worker.wait(1000)
        # Stop preload thread if running
        if hasattr(self, "_kokoro_preload_thread") and self._kokoro_preload_thread:
            self._kokoro_preload_thread.quit()
            self._kokoro_preload_thread.wait(1000)
        # Ambient canvas has no threads (its timers die with the loop), but
        # release it so nothing repaints during teardown.
        try:
            if getattr(self, "particles", None) is not None:
                self.particles.stop()
                self.particles.dispose()
        except Exception:
            pass
        super().closeEvent(event)
        # main() disables quit-on-last-window-closed for tray parking, so a
        # real quit must end the loop explicitly. Offscreen (tests) keeps the
        # old behaviour - no global side effects from a test close().
        if os.environ.get("QT_QPA_PLATFORM", "") != "offscreen":
            try:
                from PySide6.QtWidgets import QApplication
                inst = QApplication.instance()
                if inst is not None:
                    inst.quit()
            except Exception:
                pass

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
            _has_key = bool(keys.get(prov_name))
            if not _has_key and prov_name == "GitHub Copilot":
                _has_key = bool(copilot_github_token(self.settings))
            if _has_key:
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
        # Headless runs never speak: skip the preload QThread so test teardown
        # cannot destroy a running thread (SIGABRT, exit 134).
        if os.environ.get("QT_QPA_PLATFORM") == "offscreen":
            return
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
                        from cellium.core.config import KOKORO_DIR
                        kokoro_dir = Path(os.environ.get("KOKORO_MODELS_DIR", "") or KOKORO_DIR)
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
                    dev_log("[Kokoro] Preloaded & warmed up ✓")
                except Exception as e:
                    dev_log(f"[Kokoro] Preload failed: {e}")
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
        visible_favs = [f for f in favs if f in self.models]
        if favs:
            self.model_selector.addItems(visible_favs)
        else:
            # Show nothing if no favorites - user must add models to favorites first
            self.model_selector.addItem("⭐ Add models to favorites in Model Hub")
        saved_m = self.settings.get("selected_model", "")
        # The active model may be a non-favourite picked in the Hub or the
        # live circle - without it in the list, setCurrentText below silently
        # no-ops and the visible combo disagrees with the model that answers.
        target_model = None
        if saved_m in self.models:
            target_model = saved_m
        else:
            # Smart normalized matching: match "Phil" to "📁 Offline: Phil"
            norm_saved = re.sub(r'[^a-zA-Z0-9]', '', str(saved_m)).lower()
            if norm_saved:
                for k in self.models:
                    if norm_saved in re.sub(r'[^a-zA-Z0-9]', '', k).lower():
                        target_model = k
                        self.settings["selected_model"] = k
                        break

        if target_model:
            if target_model not in visible_favs:
                self.model_selector.addItem(target_model)
            self.model_selector.setCurrentText(target_model)
        elif self.model_selector.count() > 0:
            visible = self.model_selector.currentText()
            if visible and visible in self.models:
                self.settings["selected_model"] = visible
                save_json(F_SETTINGS, self.settings)
        self.model_selector.blockSignals(False)

    def set_zoom(self, val: float):
        self.zoom_level = max(0.5, min(2.5, val))
        if abs(float(self.settings.get("zoom_level", 1.0) or 1.0) - self.zoom_level) > 1e-6:
            self.settings["zoom_level"] = self.zoom_level
            save_json(F_SETTINGS, self.settings)
        if hasattr(self, "lbl_zoom"):
            self.lbl_zoom.setText(f"{int(self.zoom_level * 100)}%")
        f = self.font()
        f.setPointSizeF(12 * self.zoom_level)
        self.setFont(f)
        self.setUpdatesEnabled(False)
        try:
            self._apply_stylesheet_zoom()
            self.update_all_bubble_geometries()
        finally:
            self.setUpdatesEnabled(True)

    def _apply_stylesheet_zoom(self, root=None):
        """Scale font-size: Npx in stylesheets by zoom_level. Scoped to visible views for 60fps speed."""
        z = getattr(self, "zoom_level", 1.0)
        if root is None:
            roots = [w for w in (
                getattr(self, "top_bar", None),
                getattr(self, "left_drawer", None),
                getattr(self, "input_pill", None),
                getattr(self, "right_drawer", None) if getattr(self, "right_drawer", None) and self.right_drawer.isVisible() else None,
                self.central_stack.currentWidget() if hasattr(self, "central_stack") else None,
            ) if w is not None]
            targets = [self]
            for r in roots:
                targets.append(r)
                targets.extend(r.findChildren(QWidget))
        elif isinstance(root, QWidget):
            targets = [root] + root.findChildren(QWidget)
        else:
            targets = list(root)
        for w in targets:
            try:
                ss = w.styleSheet()
            except RuntimeError:
                continue
            if not ss:
                continue
            orig = w.property("cellium_orig_ss")
            if orig is None:
                if "font-size" not in ss:
                    continue
                orig = ss
                w.setProperty("cellium_orig_ss", orig)
            new_ss = re.sub(
                r"font-size:\s*(\d+(?:\.\d+)?)px",
                lambda m: f"font-size: {max(6, int(round(float(m.group(1)) * z)))}px",
                orig,
            )
            if new_ss != ss:
                w.setStyleSheet(new_ss)

    #: Base body text size inside a bubble body; zoom multiplies it.
    BUBBLE_BASE_FONT_PX = 14

    #: ``font_scale`` (Settings -> Appearance -> Chat Text) -> multiplier on the
    #: bubble body size. Zoom and this are independent: zoom scales the whole
    #: window, this scales only the words, and both multiply.
    FONT_SCALES = {
        "Small (Default)": 1.0, "Default": 1.0, "Medium": 1.12,
        "Large": 1.25, "Extra Large": 1.40,
    }

    def font_scale_factor(self) -> float:
        try:
            raw = str(self.settings.get("font_scale", "Small (Default)"))
        except Exception:
            raw = "Small (Default)"
        if raw.isdigit():
            # Tolerate a plain percentage if one was ever stored.
            try:
                return max(0.6, min(2.0, int(raw) / 100.0))
            except (TypeError, ValueError):
                return 1.0
        return float(self.FONT_SCALES.get(raw, 1.0))

    def _propagate_font_to_bubbles(self, font):
        """Recursively apply font to all bubbles and their text labels."""
        if hasattr(self, "chat_layout"):
            body_px = max(9, int(round(self.BUBBLE_BASE_FONT_PX
                                       * getattr(self, "zoom_level", 1.0)
                                       * self.font_scale_factor())))
            for i in range(self.chat_layout.count()):
                item = self.chat_layout.itemAt(i)
                w = item.widget() if item else None
                if w:
                    w.setFont(font)
                    # Recursively apply to children
                    kids = w.findChildren(QWidget)
                    for child in kids:
                        child.setFont(font)
                        child.updateGeometry()
                    # Bubble bodies bake font-size into *inline HTML*, which beats
                    # any stylesheet, so scaling the stylesheet did nothing for the
                    # message text. set_font_scale() re-renders that HTML - it
                    # existed but had zero callers, so zoom never reached the
                    # body copy (#4).
                    for target in [w] + list(kids):
                        if hasattr(target, "set_font_scale"):
                            try:
                                target.set_font_scale(body_px)
                            except Exception:
                                pass

    def adjust_zoom(self, delta: float):
        self.set_zoom(getattr(self, "zoom_level", 1.0) + delta)
        self.show_toast(f"Zoom: {int(self.zoom_level * 100)}%", icon="🔍")

    def save_settings(self) -> None:
        """Persist self.settings to disk (used by Live Mode controls & views)."""
        save_json(F_SETTINGS, self.settings)

    def toggle_live_mode_call(self) -> None:
        """Start or hang up a CelAS Live Mode call."""
        if getattr(self, "_live", None) is not None and self._live.active:
            self._exit_live_mode()
        else:
            self._enter_live_mode()

    def on_model_changed(self, idx):
        m_name = self.model_selector.currentText()
        self.settings["selected_model"] = m_name
        save_json(F_SETTINGS, self.settings)
        # Fetch model details to update thinking levels
        self._fetch_model_details(m_name)

    def _on_thinking_changed(self, text):
        from cellium.core.utils import thinking_level_key, thinking_level_label
        key = self.combo_thinking.currentData() or thinking_level_key(text)
        self.settings["thinking_level"] = key
        save_json(F_SETTINGS, self.settings)
        self.show_toast(f"Thinking level: {thinking_level_label(key)}", icon="🧠")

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
        worker = ModelDetailWorker(provider, base_url, api_key, model_id, self, self.settings)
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
        from cellium.core.utils import thinking_level_key
        # Restore by level KEY, not label text - the label set is rebuilt
        # here with one emoji style while construction used another, so text
        # matching silently reset the pick to Auto on every model change.
        current_key = thinking_level_key(
            self.combo_thinking.currentData()
            or self.settings.get("thinking_level", "auto"))
        self.combo_thinking.clear()
        # Map API levels to UI labels
        level_map = {
            "off": "✦ Off",
            "auto": "✦ Auto",
            "minimal": "✦ Minimal",
            "low": "✦ Low",
            "medium": "✦ Medium",
            "high": "✦ High",
            "max": "✦ Max",
            "xhigh": "✦ X-High",
        }
        all_levels = ["off", "auto"] + [str(l).lower() for l in levels if str(l).lower() not in ("off", "auto")]
        for level in all_levels:
            key = str(level).lower()
            label = level_map.get(key, f"✦ {str(level).capitalize()}")
            self.combo_thinking.addItem(label, key)
        # Try to restore previous selection
        idx = self.combo_thinking.findData(current_key)
        if idx < 0:
            idx = self.combo_thinking.findData("auto")
        self.combo_thinking.setCurrentIndex(idx if idx >= 0 else 0)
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
        """Apply a model pick from anywhere (Model Hub, live circle, palette).

        The top-bar selector is a *favourites shortlist*, so a name that is a
        real model but not a combo item used to silently no-op - Generation
        then kept running on whatever was selected before, which is how a
        Live call could answer on the offline GGUF "even when Gemini is
        selected". A valid model now always lands in the combo and in
        ``settings["selected_model"]``.
        """
        if model_name not in self.models:
            return False
        if self.model_selector.findText(model_name) < 0:
            # Not a favourite - make room instead of dropping the pick.
            self.model_selector.addItem(model_name)
        self.model_selector.setCurrentText(model_name)
        # currentIndexChanged → on_model_changed persists it; belt-and-braces
        # for the case where the index was already correct but settings lagged.
        if self.settings.get("selected_model") != model_name:
            self.settings["selected_model"] = model_name
            save_json(F_SETTINGS, self.settings)
        return True

    def _build_system_prompt(self, for_offline=False):
        """Build system prompt - minimal for offline, standard for online."""
        parts = []
        if self.settings.get("user_persona"):
            parts.append(self.settings["user_persona"])
        if self.settings.get("user_memory_rules"):
            parts.append(f"[USER MEMORY/RULES: {self.settings['user_memory_rules']}]")
        if self.dev_memory:
            parts.append(f"[DEVELOPER DIRECTIVE: {self.dev_memory}]")
        
        base = "\n".join(parts) + "\n" if parts else ""

        live_on = bool(getattr(self, "_live", None) is not None and self._live.active)
        comp = getattr(self, "_companion", None)
        pet_on = bool(self.settings.get("pet_mode_enabled", False) or (comp is not None and comp.visible))
        self.settings["_mood_contract_active"] = bool(live_on or pet_on)
        if live_on or pet_on:
            mood_rule = (
                "\n[MOOD CONTRACT: Start EVERY reply with exactly one first line "
                "in the form `mood: <key>` - on its own line, no bold, no bullet "
                " -  where <key> is the face that best matches your emotion, chosen "
                "from: happy, excited, thinking, working, love, playful, sad, "
                "worried, tired, sleepy, confused, error, sassy, shocked, waking, "
                "gremlin, deadpan, warm, idle. Example:\nmood: warm\n"
                "That line drives your expression and is never shown to the "
                "user or spoken aloud. Never skip it, never put it last.]"
            )
        else:
            mood_rule = ""

        # A live call swaps in its own rules for the length of one turn
        # (short replies, spoken register, no markdown). Set by the live
        # controller; empty everywhere else, so chat is untouched.
        live_rule = str(getattr(self, "_live_prompt_extra", "") or "")

        style_rule = (
            "\n[STYLE RULE: Be natural and concise. Do NOT explain your code or "
            "commands unless the user explicitly asks for an explanation.]"
        )
        return base + style_rule + mood_rule + live_rule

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

        # Pinned chats first (stable sort - otherwise newest-first as before).
        ordered_sessions = sorted(
            valid_sessions[::-1],
            key=lambda _t: (not bool(_t[1].get("pinned", False))))
        for sid, ses in ordered_sessions:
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
            if not hasattr(self, "_filtered_hist_items"):
                self._filtered_hist_items = []
            self._filtered_hist_items.append((sid, ses, title))

        items_all = getattr(self, "_filtered_hist_items", [])
        self._filtered_hist_items = []
        page_size = 20
        total_pages = max(1, (len(items_all) + page_size - 1) // page_size)
        if filter_text != getattr(self, "_last_hist_filter", ""):
            self._hist_page = 1
            self._last_hist_filter = filter_text
        cur_page = max(1, min(int(getattr(self, "_hist_page", 1) or 1), total_pages))
        self._hist_page = cur_page
        start_i = (cur_page - 1) * page_size
        page_slice = items_all[start_i : start_i + page_size]

        for sid, ses, title in page_slice:
            elided = fm.elidedText(title, Qt.TextElideMode.ElideRight, 400)
            btn = QPushButton(("📌 " if ses.get("pinned", False) else "") + elided)
            _created = ses.get("created", " - ")
            _last = ses.get("last_active", _created)
            _pin_mark = "📌 Pinned\n" if ses.get("pinned", False) else ""
            btn.setToolTip(f"{_pin_mark}💬 {title}\n📅 Created: {_created}\n🕘 Last chat: {_last}")
            btn.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Fixed)
            btn.setMinimumHeight(36)
            tint = session_tint_color(sid)
            btn.setStyleSheet(f"""
                QPushButton {{
                    background: rgba(255,255,255,0.05); color: {tint}; border-radius: 8px;
                    padding: 8px 12px; font-size: 12px; font-weight: bold; text-align: left;
                    border-left: 3px solid {tint};
                }}
                QPushButton:hover {{ background: rgba(147, 51, 234, 0.45); color: #FFFFFF; }}
            """)
            btn.clicked.connect(lambda _, s=sid: self.switch_session(s))
            btn.setContextMenuPolicy(Qt.ContextMenuPolicy.CustomContextMenu)
            btn.customContextMenuRequested.connect(
                lambda _pos, _s=sid: self._session_context_menu(_s))
            self.hist_layout.addWidget(btn)

        if total_pages > 1:
            pager = QFrame()
            pager.setStyleSheet(
                "QFrame { background: rgba(20, 14, 38, 0.85); border: 1px solid rgba(168, 85, 247, 0.4); "
                "border-radius: 10px; margin-top: 6px; padding: 4px; }"
            )
            p_lay = QHBoxLayout(pager)
            p_lay.setContentsMargins(6, 4, 6, 4)
            p_lay.setSpacing(4)
            for p_num in range(1, total_pages + 1):
                is_cur = (p_num == cur_page)
                p_btn = QPushButton(f"Page {p_num}" if total_pages <= 4 else str(p_num))
                p_btn.setCursor(Qt.CursorShape.PointingHandCursor)
                p_btn.setFixedHeight(26)
                p_btn.setStyleSheet(
                    "QPushButton { background: #9333EA; color: #FFFFFF; border: 1px solid #E879F9; "
                    "border-radius: 6px; padding: 2px 8px; font-size: 11px; font-weight: bold; }"
                    if is_cur else
                    "QPushButton { background: rgba(255,255,255,0.06); color: #C4B5FD; border: none; "
                    "border-radius: 6px; padding: 2px 8px; font-size: 11px; font-weight: bold; } "
                    "QPushButton:hover { background: rgba(147, 51, 234, 0.45); color: #FFFFFF; }"
                )
                p_btn.clicked.connect(lambda _=False, pn=p_num: self._set_history_page(pn))
                p_lay.addWidget(p_btn)
            self.hist_layout.addWidget(pager)

        # Add stretch at end to push items to top and prevent empty space at bottom
        self.hist_layout.addStretch(1)
        if abs(getattr(self, "zoom_level", 1.0) - 1.0) > 1e-6 and hasattr(self, "hist_content"):
            self._apply_stylesheet_zoom(self.hist_content)

    def _set_history_page(self, page_num: int) -> None:
        self._hist_page = max(1, int(page_num))
        filt = self.search_history.text().strip() if hasattr(self, "search_history") else ""
        self.refresh_history_list(filt)
        if hasattr(self, "hist_scroll"):
            self.hist_scroll.verticalScrollBar().setValue(0)

    def filter_history_items(self, text):
        self._hist_page = 1
        self.refresh_history_list(text.strip())

    def _session_context_menu(self, sid):
        """Right-click a history entry: open / rename / pin / delete."""
        if sid not in self.sessions:
            return
        ses = self.sessions[sid]
        try:
            from PySide6.QtWidgets import QMenu
            from PySide6.QtGui import QCursor
            menu = QMenu(self)
            act_open = menu.addAction("💬 Open chat")
            act_rename = menu.addAction("✏️ Rename chat")
            act_dup = menu.addAction("📋 Duplicate chat")
            _pinned = bool(ses.get("pinned", False))
            act_pin = menu.addAction("📌 Unpin chat" if _pinned else "📌 Pin chat")
            menu.addSeparator()
            act_del = menu.addAction("🗑 Delete chat")
            chosen = menu.exec(QCursor.pos())
        except Exception:
            return
        try:
            if chosen == act_open:
                self.switch_session(sid)
            elif chosen == act_rename:
                self._rename_session_dialog(sid)
            elif chosen == act_dup:
                self._duplicate_session(sid)
            elif chosen == act_pin:
                ses["pinned"] = not _pinned
                save_json(F_SESSIONS, self.sessions)
                self.refresh_history_list()
                self.show_toast("📌 Chat pinned to the top." if ses["pinned"]
                                else "📌 Chat unpinned.", icon="📌")
            elif chosen == act_del:
                self._delete_session_dialog(sid)
        except Exception:
            pass

    def _duplicate_session(self, sid: str) -> None:
        """Deep-copy a chat session into a new session and switch to it."""
        if sid not in self.sessions:
            return
        import copy
        src_ses = self.sessions[sid]
        base_title = str(src_ses.get("title", "Chat") or "Chat").strip()
        existing_titles = {str(s.get("title", "")) for s in self.sessions.values()}
        new_title = f"{base_title} (Copy)"
        n = 2
        while new_title in existing_titles:
            new_title = f"{base_title} (Copy {n})"
            n += 1
        new_sid = str(uuid.uuid4())[:8]
        while new_sid in self.sessions:
            new_sid = str(uuid.uuid4())[:8]
        now_str = datetime.now().strftime("%Y-%m-%d %H:%M")
        self.sessions[new_sid] = {
            "title": new_title,
            "created": now_str,
            "last_active": now_str,
            "pinned": bool(src_ses.get("pinned", False)),
            "memory": copy.deepcopy(src_ses.get("memory", [])),
        }
        save_json(F_SESSIONS, self.sessions)
        self.refresh_history_list()
        self.switch_session(new_sid)
        self.show_toast(f"📋 Duplicated chat: {new_title}", icon="📋")

    def _rename_session_dialog(self, sid):
        """Manual chat rename (instant - no AI round-trip needed)."""
        if sid not in self.sessions:
            return
        try:
            from PySide6.QtWidgets import QInputDialog
            cur = str(self.sessions[sid].get("title", "Chat"))
            name, ok = QInputDialog.getText(
                self, "Rename chat", "Chat name:", text=cur)
        except Exception:
            return
        name = (name or "").strip()
        if not ok or not name:
            return
        if len(name) > 60:
            name = name[:60]
        self.sessions[sid]["title"] = name
        save_json(F_SESSIONS, self.sessions)
        if sid == self.current_sid and hasattr(self, "lbl_chat_title"):
            try:
                self.lbl_chat_title.setText(f"💬 {name}")
            except RuntimeError:
                pass
        self.refresh_history_list()

    def _delete_session_dialog(self, sid):
        """Delete a chat after confirmation. Never strands the UI."""
        if sid not in self.sessions:
            return
        title = str(self.sessions[sid].get("title", "Chat"))
        try:
            from PySide6.QtWidgets import QMessageBox
            ans = QMessageBox.question(
                self, "Delete chat?",
                f"Permanently delete “{title}”?\nThis cannot be undone.",
                QMessageBox.StandardButton.Yes | QMessageBox.StandardButton.No,
                QMessageBox.StandardButton.No)
        except Exception:
            return
        if ans != QMessageBox.StandardButton.Yes:
            return
        try:
            del self.sessions[sid]
            save_json(F_SESSIONS, self.sessions)
        except Exception:
            return
        if sid == self.current_sid:
            rest = [s for s in self.sessions.keys()]
            if rest:
                self.switch_session(rest[-1])
            else:
                self.new_session()
        self.refresh_history_list()
        self.show_toast("🗑 Chat deleted.", icon="🗑")

    def _safe_delete(self, widget):
        """Safely delete a widget if it exists and hasn't been deleted."""
        if widget is not None:
            try:
                # Check if C++ object still exists
                widget.deleteLater()
            except (RuntimeError, AttributeError):
                pass

    def nav_new_chat(self):
        """Sidebar 'New Chat': return to the chat page *then* start a session.

        It used to call new_session() alone, so pressing it while Settings /
        Model Hub / Analytics / Avatar was open looked like it did nothing  - 
        the stack never left the page you were on (#2).
        """
        if self.central_stack.currentIndex() != 0:
            self.show_chat_view()
        self.new_session()

    def new_session(self):
        """Create a fresh chat session."""
        self._render_timer.stop()
        self._render_queue = []
        self._rendered_mem = set()
        self._auto_scroll_anchored = True
        self.current_sid = str(uuid.uuid4())[:8]
        self.lbl_chat_title.setText("💬 New Chat")
        self.ghost_bubble = None
        self._message_queue = getattr(self, '_message_queue', [])
        self._earlier_queue = []
        self._load_more_btn = None

        while self.chat_layout.count() > 1:
            item = self.chat_layout.takeAt(0)
            if item.widget():
                item.widget().deleteLater()

        self.chat_substack.setCurrentIndex(0)
        self.refresh_history_list()

    def switch_session(self, sid):
        if sid not in self.sessions:
            return
        # Persist / finalize in-flight turn BEFORE wiping layout so segment
        # split text + agent_action tags are never dropped on a session hop.
        if getattr(self, "active_stream_bubble", None) and getattr(self, "_streaming_msg_idx", -1) >= 0:
            worker_alive = bool(getattr(self, "worker", None) and self.worker and self.worker.isRunning())
            if not worker_alive:
                if not getattr(self, "_generation_finished", True):
                    self._stream_buffer = self._stream_buffer or self._displayed_text or ""
                    if hasattr(self, "_typing_timer") and self._typing_timer.isActive():
                        self._typing_timer.stop()
                try:
                    self._finalize_stream_response()
                except Exception:
                    pass
            else:
                # Worker still running: freeze composed content into memory now;
                # keep _turn_parts so a later on_done can still append the tail.
                try:
                    self._persist_stream_text(self._displayed_text or self._stream_buffer or "")
                except Exception:
                    pass
        # Clean up any active streaming bubble from previous session
        self._safe_delete(self.active_stream_bubble)
        self.active_stream_bubble = None
        if hasattr(self, "_typing_timer") and self._typing_timer.isActive():
            self._typing_timer.stop()
        self._safe_delete(self.ghost_bubble)
        self.ghost_bubble = None
        self.current_sid = sid
        ses = self.sessions[sid]
        # Layout is rebuilt from scratch below - drop this chat's painted
        # record so every entry renders exactly once (no duplication).
        try:
            self._rendered_mem = {(s, i) for (s, i) in
                                  getattr(self, "_rendered_mem", set())
                                  if s != sid}
        except Exception:
            self._rendered_mem = set()
        self.lbl_chat_title.setText(f"💬 {ses.get('title', 'Chat')}")
        self.ghost_bubble = None

        # Full clear - layout index ≠ memory index (system is memory-only;
        # tool cards are layout-only). Never use layout idx for memory math.
        while self.chat_layout.count():
            item = self.chat_layout.takeAt(0)
            if item.widget():
                item.widget().deleteLater()
            else:
                del item
        self.chat_layout.addStretch(1)
        self._load_more_btn = None
        self._earlier_queue = []

        mem = ses.get("memory", [])
        if not mem:
            self.chat_substack.setCurrentIndex(0)
        else:
            self.chat_substack.setCurrentIndex(1)
            # INSTANT OPEN: the newest slice paints synchronously, the rest
            # streams in on a zero-delay timer so the window never freezes.
            # Measured before this change: 40 bubbles in one pass = 784 ms.
            renderable = [(i, m) for i, m in enumerate(mem) if m.get("role") != "system"]
            tail_n = 40
            if len(renderable) > tail_n:
                self._earlier_queue = renderable[:-tail_n]
                tail = renderable[-tail_n:]
            else:
                self._earlier_queue = []
                tail = renderable
            for mem_i, m in tail[:RENDER_CHUNK_SIZE]:
                self._render_mem_entry(mem_i, m)
            rest = list(tail[RENDER_CHUNK_SIZE:])
            if self._earlier_queue:
                self._add_load_more_pill()
            if rest:
                self._render_queue = rest
                self._auto_scroll_anchored = False
                self._render_timer.start(0)
            else:
                self.update_all_bubble_geometries()
                self.scroll_bottom(force=True)

    def _on_render_chunk(self):
        """Render the next slice of the tail, then hand the scrollbar back."""
        queue = getattr(self, "_render_queue", None)
        if not queue:
            self._render_timer.stop()
            self._render_queue = []
            self._auto_scroll_anchored = True
            self.update_all_bubble_geometries()
            self.scroll_bottom(force=True)
            return
        for mem_i, m in queue[:RENDER_CHUNK_SIZE]:
            self._render_mem_entry(mem_i, m)
        del queue[:RENDER_CHUNK_SIZE]

    def _render_mem_entry(self, mem_i, m, at_index=None):
        """Render one memory entry (text bubble and/or agent tool cards).
        at_index=None appends before the trailing stretch; a fixed index
        prepends at that position (used to load earlier history above)."""
        _rkey = (getattr(self, "current_sid", None), mem_i)
        _seen = getattr(self, "_rendered_mem", None)
        if _seen is None:
            self._rendered_mem = _seen = set()
        if _rkey in _seen:
            return  # already on screen - a second paint is the "multiplication" glitch
        _seen.add(_rkey)
        role = m.get("role", "user")
        if role == "system":
            return
        c = m.get("content", "")
        if c and role != "user":
            c = re.sub(r'(?im)^[ \t]*(?:\*\*|__)?(?:mood|emotions?)(?:\*\*|__)?[ \t]*:.*$', '', str(c))
            c = re.sub(r'(?i)\b(?:mood|emotions?)\s*:\s*[a-zA-Z_,\s]+(?:[.!?\n]|$)', '', c).strip()
        meta = {"time": m.get("time", ""), "model": m.get("model", "")}
        cursor = [at_index]

        def _ins(widget, align):
            if cursor[0] is None:
                self.chat_layout.insertWidget(self.chat_layout.count() - 1, widget, 0, align)
            else:
                self.chat_layout.insertWidget(cursor[0], widget, 0, align)
                cursor[0] += 1

        if role == "assistant" and "<agent_action" in c:
            pattern = r'<agent_action tool="([^"]+)" args="([^"]+)" status="([^"]+)"(?: diff="([^"]*)")?>(.*?)</agent_action>'
            matches = list(re.finditer(pattern, c, flags=re.DOTALL))

            def _insert_text_seg(chunk):
                chunk = (chunk or "").strip()
                if not chunk:
                    return
                b = MessageBubbleNew("assistant", chunk, meta, glass_opacity=self.settings.get("glass_opacity", 0.72), chat_app=self)
                b.memory_index = mem_i
                _ins(b, Qt.AlignmentFlag.AlignLeft)

            pos = 0
            for match in matches:
                _insert_text_seg(c[pos:match.start()])
                t_name = match.group(1)
                a_str = match.group(2)
                st = match.group(3)
                d_str = match.group(4)
                res = html.unescape(match.group(5))
                try:
                    args = json.loads(html.unescape(a_str))
                except Exception:
                    args = {"args": a_str}
                diff = html.unescape(d_str) if d_str else None
                tool_card = make_agent_tool_widget(t_name, args, result=res, parent=self.chat_content, diff=diff)
                tool_card.setMaximumWidth(820)
                tool_card.set_result(res, is_error=(st == "failed"), diff=diff)
                _ins(tool_card, Qt.AlignmentFlag.AlignLeft)
                pos = match.end()
            _insert_text_seg(c[pos:])
        else:
            worker_alive = bool(getattr(self, "worker", None) and self.worker and self.worker.isRunning())
            is_active_turn = (
                worker_alive
                and getattr(self, "current_sid", None) == getattr(self, "_pending_sid", None)
                and mem_i == getattr(self, "_streaming_msg_idx", -1)
                and role == "assistant"
            )
            if role == "assistant" and not c and not is_active_turn:
                # Never show an empty/interrupted assistant placeholder in other chats
                return
            b = MessageBubbleNew(
                role,
                c,
                meta,
                glass_opacity=self.settings.get("glass_opacity", 0.72),
                attached_images=m.get("attached_images"),
                attached_files=m.get("attached_files"),
                is_live=is_active_turn,
                chat_app=self,
            )
            b.memory_index = mem_i
            if is_active_turn:
                self.active_stream_bubble = b
                last_st = getattr(self, "_last_worker_status", "")
                if last_st and not c:
                    b.set_thinking_status(last_st)
            align = Qt.AlignmentFlag.AlignRight if role == "user" else Qt.AlignmentFlag.AlignLeft
            _ins(b, align)

    def _add_load_more_pill(self):
        if getattr(self, "_load_more_btn", None) is not None:
            return
        btn = QPushButton(f"📜 Load earlier messages ({len(self._earlier_queue)})")
        btn.setCursor(Qt.CursorShape.PointingHandCursor)
        btn.setMinimumHeight(34)
        btn.setProperty("cel_timeline", False)
        btn.setStyleSheet("""
            QPushButton {
                background: rgba(147, 51, 234, 0.16);
                color: #E9D5FF;
                border: 1px dashed #A855F7;
                border-radius: 17px;
                padding: 7px 22px;
                font-size: 12px;
                font-weight: bold;
            }
            QPushButton:hover {
                background: rgba(147, 51, 234, 0.42);
                color: #FFFFFF;
                border-style: solid;
            }
        """)
        btn.clicked.connect(self._load_earlier_batch)
        self._load_more_btn = btn
        self.chat_layout.insertWidget(0, btn, 0, Qt.AlignmentFlag.AlignHCenter)

    def _load_earlier_batch(self):
        """Prepend the previous chunk of history above the current view."""
        if getattr(self, "_loading_earlier", False):
            return
        queue = getattr(self, "_earlier_queue", None)
        if not queue:
            return
        self._loading_earlier = True
        try:
            # Consume from the END of the queue so each chunk sits directly
            # above what is already rendered (tail-first, then upwards).
            batch = queue[-40:]
            del queue[-40:]
            bar = self.chat_scroll.verticalScrollBar()
            old_val, old_max = bar.value(), bar.maximum()
            pill = getattr(self, "_load_more_btn", None)
            start = 0
            if pill is not None:
                try:
                    if self.chat_layout.indexOf(pill) == 0:
                        start = 1
                except RuntimeError:
                    pill = None
                    self._load_more_btn = None
            for mem_i, m in reversed(batch):
                self._render_mem_entry(mem_i, m, at_index=start)
            if not queue and pill is not None:
                try:
                    self.chat_layout.removeWidget(pill)
                    pill.deleteLater()
                except RuntimeError:
                    pass
                self._load_more_btn = None
            elif pill is not None:
                try:
                    pill.setText(f"📜 Load earlier messages ({len(queue)})")
                except RuntimeError:
                    pass
            self.update_all_bubble_geometries()

            def _restore_scroll():
                try:
                    bar2 = self.chat_scroll.verticalScrollBar()
                    if old_val <= 4:
                        bar2.setValue(0)
                    else:
                        bar2.setValue(old_val + max(0, bar2.maximum() - old_max))
                except Exception:
                    pass
            QTimer.singleShot(0, _restore_scroll)
        finally:
            self._loading_earlier = False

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
        act_zoom_out = menu.addAction("🔍 Zoom Out")
        act_zoom_reset = menu.addAction("🔍 Reset Zoom (100%)")
        menu.addSeparator()
        act_rename = menu.addAction("✨ AI Rename Chat")
        act_compact = menu.addAction("📦 Compact Context & Memory")
        act_settings = menu.addAction("⚙️ Settings")
        act_hub = menu.addAction("🎛️ Model Hub")
        act_ram = menu.addAction("🧹 Free RAM & Cache")
        act_companion = menu.addAction("🐾 Desktop Companion")
        act_companion.setCheckable(True)
        _comp = getattr(self, "_companion", None)
        act_companion.setChecked(bool(_comp is not None and _comp.visible))
        # Two more entries that had no way in before: the pomodoro clock and
        # the ambient particles were both built and then left unreachable.
        act_focus = menu.addAction("⏳ Focus Clock")
        act_dust = menu.addAction("✨ Ambient particles")
        act_dust.setCheckable(True)
        act_dust.setChecked(bool(self.settings.get("ambient_particles", True)))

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
        elif action == act_companion:
            self.toggle_companion()
        elif action == act_focus:
            self.open_focus_clock_view()
        elif action == act_dust:
            self.set_ambient_particles(bool(act_dust.isChecked()))

    # ── Desktop companion (the Cerebellium avatar) ──────────────────────
    def _companion_library(self):
        """Reuse an already-parsed avatar library.

        Parsing all 1,520 expressions costs ~1.5 s of blocked UI. Live Mode
        and the Avatar Studio have usually paid that already, so the pet
        borrows their instance instead of re-parsing on every toggle.
        """
        try:
            stage = getattr(self, "_live_stage", None)
            lib = getattr(stage, "library", None) if stage else None
            if lib is not None:
                return lib
        except Exception:
            pass
        from cellium.ui.avatar import AvatarLibrary
        return AvatarLibrary()

    def _ensure_companion(self):
        """Build the floating avatar on first use.

        Imported lazily and fully guarded so Cellium still starts cleanly if the
        avatar data folder is missing or unreadable.
        """
        comp = getattr(self, "_companion", None)
        if comp is not None:
            return comp
        try:
            from cellium.ui.avatar import CompanionStage
        except Exception as e:
            self.show_toast(f"🐾 Companion unavailable: {e}", icon="⚠️")
            return None
        gender = self.settings.get("companion_gender", "Female")
        try:
            comp = CompanionStage(library=self._companion_library(),
                                 gender=gender)
        except Exception as e:
            self.show_toast(f"🐾 Companion failed to start: {e}", icon="⚠️")
            return None
        try:
            comp.voice_requested.connect(self._on_companion_voice_requested)
            comp.window.screen_triggered.connect(self._on_pet_screen_snap)
            comp.window.model_triggered.connect(self._on_pet_model_menu)
            comp.window.agent_triggered.connect(self._on_pet_agent_toggle)
            comp.window.voice_triggered.connect(self._on_pet_voice_menu)
            comp.window.text_submitted.connect(self._on_mini_transcript)
            comp.window.control_bar.set_agent_active(bool(self.settings.get("agent_mode_enabled", False)))
            if not getattr(self, "_shot_bubble_wired", False):
                comp.window.screenshot_requested.connect(self._on_shot_bubble_clicked)
                comp.window.shot_dismissed.connect(self._on_shot_bubble_hidden)
                comp.window.closed.connect(self._on_pet_closed_during_mini)
                self._shot_bubble_wired = True
        except Exception:
            pass
        self._companion = comp
        return comp

    def _capture_screen_with_ribbon(self, auto_queue_for_pet: bool = True) -> str:
        """Capture the desktop screen, flash the purple/dark-blue ribbon, and optionally queue for Pet Mode."""
        shot_path = ""
        try:
            screen = QApplication.primaryScreen()
            if screen is not None:
                pix = screen.grabWindow(0)
                shot_path = os.path.join(tempfile.gettempdir(), f"cel_screen_{int(time.time())}.png")
                pix.save(shot_path, "PNG")
                self._last_screen_shot = shot_path
                if auto_queue_for_pet:
                    self._pet_pending_shot = shot_path
            self._show_screen_ring_pulse()
        except Exception as e:
            dev_log(f"[ScreenRibbon] capture error: {e}")
        return shot_path

    def _on_pet_screen_snap(self) -> None:
        """Clicked 📸 on the Pet: flash purple/dark-blue ribbon, snap screen & attach to next Pet turn!"""
        path = self._capture_screen_with_ribbon(auto_queue_for_pet=True)
        comp = getattr(self, "_companion", None)
        if comp is not None and comp.visible:
            comp.react("excited", say="📸 Saw your screen! Ask me anything about it~ ✨", msec=3500)
            comp.show_screenshot_bubble()
        if path and not getattr(self, "_mini_active", False):
            self._start_mini_audio()

    def _on_pet_model_menu(self, btn) -> None:
        menu = QMenu(self)
        menu.setStyleSheet("QMenu { background: #181430; color: #F3EEFF; border: 1px solid #A855F7; border-radius: 8px; padding: 4px; } QMenu::item:selected { background: rgba(168,85,247,0.45); }")
        favs = [f for f in self.settings.get("favorite_models", []) if f in self.models] or list(self.models.keys())[:15]
        cur = self.settings.get("selected_model", "")
        for m in favs:
            act = menu.addAction(f"✓ {m}" if m == cur else f"   {m}")
            act.triggered.connect(lambda _=False, mn=m: (self.set_active_model(mn), self.show_toast(f"🐾 Pet Model: {mn}", icon="🧠")))
        menu.exec(btn.mapToGlobal(QPoint(0, -menu.sizeHint().height())))

    def _on_pet_agent_toggle(self) -> None:
        self.toggle_agent_mode()
        comp = getattr(self, "_companion", None)
        if comp is not None:
            on = bool(self.settings.get("agent_mode_enabled", False))
            comp.window.control_bar.set_agent_active(on)
            comp.say("⚡ Agent Mode: ON!" if on else "🤖 Agent Mode: OFF", msec=2200)

    def _on_pet_voice_menu(self, btn) -> None:
        menu = QMenu(self)
        menu.setStyleSheet("QMenu { background: #181430; color: #F3EEFF; border: 1px solid #A855F7; border-radius: 8px; padding: 4px; } QMenu::item:selected { background: rgba(168,85,247,0.45); }")
        sub_k = menu.addMenu("Kokoro (Offline)")
        for lbl, vid in KOKORO_VOICES:
            a = sub_k.addAction(lbl.split(" • ")[0])
            a.triggered.connect(lambda _=False, v=vid: self._set_pet_voice("Kokoro (Offline)", v))
        sub_e = menu.addMenu("Edge TTS (Online)")
        for lbl, vid in EDGE_VOICES:
            a = sub_e.addAction(lbl.split(" • ")[0])
            a.triggered.connect(lambda _=False, v=vid: self._set_pet_voice("Edge TTS (Online)", v))
        menu.exec(btn.mapToGlobal(QPoint(0, -menu.sizeHint().height())))

    def _set_pet_voice(self, host: str, vid: str) -> None:
        self.settings["live_voice"] = host
        self.settings["live_voice_id"] = vid
        save_json(F_SETTINGS, self.settings)
        self.show_toast(f"🔊 Pet Voice: {vid}", icon="🔊")

    def _on_companion_voice_requested(self) -> None:
        """Handle clicking the 🎙️ Talk button on the floating desktop pet."""
        if getattr(self, "_live", None) is not None and self._live.active:
            self._exit_live_mode()
            return
        if getattr(self, "_mini_active", False):
            self._stop_mini_audio(silent=False)
            return
        comp = getattr(self, "_companion", None)
        if comp is not None and comp.visible:
            comp.react("excited", say="Listening! Talk to me~ 🎙️✨", msec=2600)
        self._start_mini_audio()

    def apply_companion_settings(self):
        """Honour Pet Mode (Settings -> Live Mode).

        Off hides her without destroying anything, so turning her back on is
        instant and she keeps her expression, position and idle rotation.
        """
        try:
            want = bool(self.settings.get("pet_mode_enabled", False))
            speak = bool(self.settings.get("pet_speak_replies", True))
            try:
                scale = max(40, min(200, int(
                    self.settings.get("pet_scale", 100) or 100))) / 100.0
            except (TypeError, ValueError):
                scale = 1.0
            comp = getattr(self, "_companion", None)
            if not want:
                if comp is not None:
                    try:
                        comp.hide()
                    except Exception:
                        pass
                return
            comp = self._ensure_companion()
            if comp is None:
                return
            comp.set_speak_enabled(speak)
            comp.set_scale(scale)
            if not comp.visible:
                comp.show()
                comp.react("waking", say="I'm here! ✨")
            if not comp.available():
                self.show_toast("🐾 Pet mode is on, but no expressions loaded.",
                                icon="⚠️")
        except Exception as e:
            self.show_toast(f"🐾 Companion: {e}", icon="⚠️")

    def companion_state(self, state: str):
        """Let the floating pet follow a live call."""
        comp = getattr(self, "_companion", None)
        if comp is None:
            return
        try:
            if not comp.visible:
                return
            if state == "thinking":
                comp.react("thinking")
            elif state == "listening":
                comp.react("idle")
        except Exception:
            pass

    def toggle_companion(self):
        comp = self._ensure_companion()
        if comp is None:
            return
        try:
            if comp.toggle():
                self.settings["pet_mode_enabled"] = True
                save_json(F_SETTINGS, self.settings)
                self._update_pet_mode_button(True)
                self._capture_screen_with_ribbon(auto_queue_for_pet=True)
                comp.react("waking", say="I'm here & listening! ✨")
                comp.show_screenshot_bubble()
                self._start_mini_audio()
                self.show_toast("🐾 Pet Mode live - listening & screen captured!", icon="🐾")
            else:
                self.settings["pet_mode_enabled"] = False
                save_json(F_SETTINGS, self.settings)
                self._update_pet_mode_button(False)
                self._stop_mini_audio(silent=True)
                self.show_toast("💤 Companion sleeping.", icon="💤")
                QTimer.singleShot(600, self.refresh_wake_listener)
        except Exception as e:
            self.show_toast(f"🐾 Companion error: {e}", icon="⚠️")

    def _update_pet_mode_button(self, on: bool) -> None:
        """Reflect pet-mode state on the live call bar's Companion button.

        This method was CALLED but never defined, so every companion toggle
        ended in a "Companion error" toast even though the toggle itself had
        worked. It flips the call bar toggle and never raises - the toggle
        already happened, UI paint must not be able to undo it.
        """
        try:
            bar = getattr(getattr(self, "_live_stage", None), "controls", None)
            btn = getattr(bar, "pet", None)
            if btn is not None and hasattr(btn, "set_toggle"):
                btn.set_toggle(bool(on))
        except Exception:
            pass

    def companion_react(self, text, reply="", mood=None):
        """Let the visible companion react to a finished assistant reply."""
        comp = getattr(self, "_companion", None)
        if comp is None:
            return
        try:
            if comp.visible:
                comp.respond_to(text or "", reply=reply or "", mood=mood)
        except Exception:
            pass  # never let the companion break a chat turn

    # ── CelAS Live Mode ──────────────────────────────────────────────────
    def _enter_live_mode(self):
        """Clear the entire GUI and hand the screen to Cel."""
        # Ignore a second click while the curtain is already animating,
        # otherwise two overlapping animations fight over one widget.
        if self._live.active:
            return
        # A floating mini call owns the mic - hang it up before the curtain.
        try:
            self._stop_mini_audio(silent=True)
        except Exception:
            pass
        # A floating mini call owns the mic - hang it up before the curtain.
        try:
            self._stop_mini_audio(silent=True)
        except Exception:
            pass
        wipe = getattr(self, "_call_wipe", None)
        if wipe is not None and wipe.isVisible():
            return
        # One-time room calibration (F1): teach the gate what your quiet
        # room sounds like before the first call ever uses the mic. Skips
        # itself afterwards - Settings can re-run it on demand.
        if not bool(self.settings.get("noise_calibration_done", False)) \
                and not getattr(self, "_noise_prompted", False):
            self._noise_prompted = True
            try:
                self._run_noise_calibration()
            except Exception:
                pass
        # Only one capture stream can own the mic - release the wake word
        # listener before the call opens its own.
        try:
            wake = getattr(self, "_wake", None)
            if wake is not None:
                wake.stop()
        except Exception:
            pass
        # Resolved now, not at construction: every chrome widget exists by the
        # time the user can possibly click the button.
        self._live.set_hide_targets([
            self.left_drawer, self.top_bar, self.input_pill,
            self.right_drawer, self.chat_scroll,
            # chat_workspace carries the wallpaper and the "Hello" empty state.
            # Hiding only chat_scroll left it painted over the call screen.
            self.chat_workspace,
        ])
        self._live.settings = self.settings
        if self._live.audio is not None:
            self._live.audio.settings = self.settings

        # Curtain closes -> we switch to Live Mode *behind* it -> curtain lifts
        # to reveal Cel. Feels like a call connecting, not a window vanishing.
        if wipe is None:
            wipe = self._call_wipe = CallTransition(self)
            # A failed connect lifts back to chat - restore the wake word
            # and tell the user why (wired once, when created).
            wipe.dismissed.connect(self._live_connect_aborted)

        import time as _time
        t0 = _time.monotonic()

        def _begin() -> None:
            # Curtain fully closed. Prove the model answers *behind* it
            # while the ring keeps breathing; only then lift into the call.
            # On failure the ring goes red, the error bubble floats for 5 s
            # and the curtain lifts back to the untouched chat - never a
            # black sheet with no way out.
            self._start_live_connect_check(wipe, t0)

        wipe.play_in(_begin)

    # ── connect check (F4) ────────────────────────────────────────────────
    _CONN_CAPTIONS = ["Connecting to Cel…", "Ringing…", "Checking your model…"]

    def _start_live_connect_check(self, wipe, t0):
        """Ping the selected model behind the closed curtain.

        Offline GGUF → the file must exist; online → one real HTTP
        round-trip (single-model ModelPingWorker). Success lifts into the
        call after a minimum ring time so a fast ping can't flash the
        curtain; failure flips it red with a floating error bubble and
        returns to the untouched chat.
        """
        self._wipe_t0 = t0
        self._conn_caption_i = 0
        old = getattr(self, "_conn_caption", None)
        if old is not None:
            try:
                old.stop()
            except RuntimeError:
                pass
        combo_text = self.model_selector.currentText() if hasattr(self, "model_selector") else ""
        model_key = str(combo_text or self.settings.get("selected_model", "") or "")
        if model_key in self.models:
            self.settings["selected_model"] = model_key
        route = self.models.get(model_key)
        if wipe is not None:
            wipe.set_caption(self._CONN_CAPTIONS[0])
        self._conn_caption = QTimer(self)
        self._conn_caption.setInterval(950)

        def _rotate():
            self._conn_caption_i = (
                (self._conn_caption_i + 1) % len(self._CONN_CAPTIONS))
            if wipe is not None and not getattr(wipe, "_failed", False):
                wipe.set_caption(self._CONN_CAPTIONS[self._conn_caption_i])

        self._conn_caption.timeout.connect(_rotate)
        self._conn_caption.start()

        resolved_off = (
            resolve_offline_model_path(model_key, self.settings, self.models)
            or resolve_any_offline_path(self.settings)
        )
        is_offline = (
            ("Offline" in model_key)
            or ("offline" in model_key.lower())
            or (route == "offline-model")
            or bool(resolved_off)
        )
        if is_offline:
            if resolved_off and not self.settings.get("local_model_path"):
                self.settings["local_model_path"] = resolved_off
            # User picked an offline model - bypass the call-failed screen!
            self._stop_conn_caption()
            QTimer.singleShot(0, lambda: self._commit_live(wipe))
            return
        if not model_key:
            self._live_connect_fail(
                wipe, "No model selected - pick one in the model menu first.")
            return
        if not isinstance(route, dict):
            self._live_connect_fail(
                wipe, f"Model “{model_key}” isn’t configured - open "
                      "Settings → Models.")
            return
        try:
            from cellium.services.ai_workers import ModelPingWorker
            ping = ModelPingWorker({model_key: route}, self.settings,
                                   parent=self)
            ping.finished.connect(ping.deleteLater)
            ping.ping_result.connect(self._live_connect_result)
            self._connect_ping = ping
            ping.start()
        except Exception as e:
            self._live_connect_fail(wipe, f"Connectivity check failed: {e}")

    def _stop_conn_caption(self):
        c = getattr(self, "_conn_caption", None)
        if c is not None:
            try:
                c.stop()
            except RuntimeError:
                pass

    def _live_connect_result(self, model_key, status, ok, latency):
        wipe = getattr(self, "_call_wipe", None)
        if ok:
            self._live_connect_ok(wipe)
        else:
            self._live_connect_fail(wipe, f"{model_key}: {status}")

    def _live_connect_ok(self, wipe):
        """Hold the ring for a minimum beat, then commit the call."""
        self._stop_conn_caption()
        import time as _time
        t0 = getattr(self, "_wipe_t0", None)
        elapsed_ms = (_time.monotonic() - t0) * 1000.0 if t0 else 0.0
        hold_ms = int(max(0.0, 1700.0 - elapsed_ms))
        QTimer.singleShot(hold_ms, lambda: self._commit_live(wipe))

    def _commit_live(self, wipe):
        """Enter live behind the (still closed) curtain, then lift it.

        The curtain MUST lift even if entering fails, otherwise the app is
        stuck behind an opaque black sheet with no way out.
        """
        if wipe is None:
            return
        try:
            # Reuse the companion's parsed library: parsing 1,520
            # expressions blocks the UI for ~1.5s, which used to freeze the
            # curtain mid-wipe on every call.
            try:
                comp = getattr(self, "_companion", None)
                lib = getattr(comp, "lib", None) if comp is not None else None
                if lib is not None:
                    self._live_stage.set_library(lib)
            except Exception:
                pass
            self._live.enter_live(
                self.settings.get("companion_gender", "Female"))
            self._wire_live_controls()
            # Fresh transcript + a closed history sidebar on every call (F2).
            try:
                bar = self._live_stage.controls
                bar._hist_open = False
                bar.hist.set_toggle(False)
                self._live_stage.transcript.populate(
                    self._live_session_messages())
            except Exception:
                pass
        finally:
            wipe.play_out()

    def _live_connect_fail(self, wipe, msg):
        """Red ring + floating error bubble for 5 s, then back to chat."""
        self._stop_conn_caption()
        if wipe is None:
            self.show_toast(f"📱 {msg}", icon="⚠️")
            self.refresh_wake_listener()
            return
        wipe.fail(str(msg))

    def _live_connect_aborted(self):
        """The red curtain lifted without entering the call."""
        self.refresh_wake_listener()
        self.show_toast(
            "📱 Cel didn’t answer - check your model in Settings.",
            icon="⚠️")

    # ── live history helpers (F2) ──────────────────────────────────────────
    def _live_session_messages(self):
        ses = self.sessions.get(self.current_sid) if self.current_sid else None
        if not isinstance(ses, dict):
            return []
        return [m for m in ses.get("memory", [])
                if isinstance(m, dict)
                and m.get("role") in ("user", "assistant")]

    def _toggle_live_history(self, on: bool) -> None:
        try:
            stage = getattr(self, "_live_stage", None)
            if stage is None:
                return
            if on:
                stage.history.populate(self._live_session_messages())
            # The on-screen pixel bubbles sit exactly where the sidebar
            # lands - dissolve them (parked, not deleted) so the two never
            # overlap. Closing the panel brings the same bubbles back.
            stage.transcript.set_parked(bool(on))
            stage.history.set_open(bool(on))
        except Exception:
            pass

    def _live_history_closed(self) -> None:
        try:
            stage = getattr(self, "_live_stage", None)
            if stage is not None:
                stage.history.set_open(False)
                stage.transcript.set_parked(False)
                bar = stage.controls
                bar._hist_open = False
                bar.hist.set_toggle(False)
        except Exception:
            pass

    def _live_favorite_models(self):
        """Favourites only - the call's model circle must stay short.

        With 99+ models loaded, tapping the circle walked the whole catalogue,
        and the menu needed scrolling to find anything. The rest of the app
        already treats favourites as the shortlist; the call now does too.
        """
        try:
            favs = self.settings.get("favorite_models") or []
        except Exception:
            return []
        return [str(f) for f in favs if str(f) in (self.models or {})]

    def _wire_live_controls(self) -> None:
        """Feed the call's round controls from real app state.

        Voice is stored under its own ``live_voice`` key on purpose: whatever
        you pick for a call must not hijack the chat voice or the desktop pet's
        Animal Crossing chirps.
        """
        bar = self._live_stage.controls
        # Reuse the companion's parsed library - saves ~1.5s of frozen UI on
        # every call when the desktop pet is already running.
        try:
            comp = getattr(self, "_companion", None)
            if comp is not None and getattr(comp, "lib", None) is not None:
                self._live_stage.set_library(comp.lib)
        except Exception:
            pass
        try:
            current_model = self.model_selector.currentText()
        except Exception:
            current_model = self.settings.get("active_model", "")

        _cur_host = self.settings.get("live_voice", "Kokoro (Offline)")
        _cur_vid = self.settings.get("live_voice_id", "")
        _voice_display = _cur_host
        if _cur_host == "Kokoro (Offline)":
            _target_id = _cur_vid or "af_heart"
            for _lbl, _vid in KOKORO_VOICES:
                if _vid == _target_id:
                    _voice_display = _lbl
                    break
        elif _cur_host == "Edge TTS (Online)":
            _target_id = _cur_vid or "en-US-JennyNeural"
            for _lbl, _vid in EDGE_VOICES:
                if _vid == _target_id:
                    _voice_display = _lbl
                    break

        bar.populate(
            models=self.models,
            current_model=current_model,
            agent_on=bool(self.settings.get("agent_mode_enabled", False)),
            voice=_voice_display,
            apply_model=self.set_active_model,
            stt_engine=self.settings.get(
                "voice_stt_engine", "Kokoro Whisper (Local)"),
            favorites=self._live_favorite_models(),
        )

        # One-shot wiring: this runs on every call, so connecting here each
        # time would stack N handlers per click. Stale closures were part of
        # why the circles felt "dead" - a pick now fires exactly once.
        if not getattr(bar, "_cel_wired", False):
            bar._cel_wired = True

            def _on_agent(on: bool) -> None:
                self.settings["agent_mode_enabled"] = bool(on)
                self._update_top_agent_button(bool(on))
                try:
                    self.save_settings()
                except Exception:
                    pass

            def _on_voice(choice: str) -> None:
                kokoro_map = {lbl: vid for lbl, vid in KOKORO_VOICES}
                edge_map = {lbl: vid for lbl, vid in EDGE_VOICES}
                if choice in kokoro_map:
                    self.settings["live_voice"] = "Kokoro (Offline)"
                    self.settings["live_voice_id"] = kokoro_map[choice]
                elif choice in edge_map:
                    self.settings["live_voice"] = "Edge TTS (Online)"
                    self.settings["live_voice_id"] = edge_map[choice]
                else:
                    self.settings["live_voice"] = choice
                    self.settings["live_voice_id"] = ""
                try:
                    self.save_settings()
                except Exception:
                    pass
                try:
                    from cellium.services.sound_engine import play_animalese_chirp
                    from cellium.core.config import CEL_VOICE_VARIANTS
                    if choice in CEL_VOICE_VARIANTS:
                        play_animalese_chirp(choice[0], True, choice)
                except Exception:
                    pass

            def _on_engine(choice: str) -> None:
                # 🎙 offline ↔ online input engine - applies from the very
                # next utterance (LiveAudio reads this key per capture).
                self.settings["voice_stt_engine"] = choice
                try:
                    self.save_settings()
                except Exception:
                    pass
                gap = stt_missing_key(choice, self.settings)
                if gap is not None:
                    # Selecting an engine that cannot work is a dead mic. Say
                    # why, and hand over the key box.
                    self.show_toast(f"🎙 {gap[0]} has no key saved yet",
                                    icon="🔑")
                    self.prompt_stt_api_key(choice, gap[0], gap[1])
                else:
                    self.show_toast(f"🎙 Input engine: {choice}",
                                    icon="🎙", duration=2400)

            def _on_model_cycle(name: str) -> None:
                # Tap-to-cycle (item 11) needs visible feedback - the circle
                # caption is 10px tall; a toast says which model took over.
                try:
                    self.show_toast(f"📱 Model: {name}", icon="🧠",
                                    duration=2200)
                except Exception:
                    pass

            bar.agent_toggled.connect(_on_agent)
            bar.voice_changed.connect(_on_voice)
            bar.engine_changed.connect(_on_engine)
            bar.model_changed.connect(_on_model_cycle)
            bar.history_toggled.connect(self._toggle_live_history)
            bar.pet.clicked.connect(self.toggle_companion)
            try:
                self._live_stage.history.closed.connect(
                    self._live_history_closed)
            except Exception:
                pass

    def _live_send_transcript(self, text):
        """Submit a Live Mode utterance as a normal turn."""
        if not text:
            return
        try:
            self.edit_input.setPlainText(text)
        except RuntimeError:
            return
        # The controller normally sets this around the send; keep it here too so
        # any other route into a live turn gets the same spoken-call rules.
        if not getattr(self, "_live_prompt_extra", ""):
            try:
                from cellium.ui.live.live_mode import LIVE_RULES
                self._live_prompt_extra = LIVE_RULES
            except Exception:
                self._live_prompt_extra = ""
        try:
            self.send_message()
        finally:
            self._live_prompt_extra = ""
        # Mid-call persistence: send_message only writes the session when it
        # creates the title, so hanging up mid-turn used to drop everything
        # typed on the way in (F2).
        try:
            if not self.settings.get("incognito"):
                save_json(F_SESSIONS, self.sessions)
        except Exception:
            pass

    def _exit_live_mode(self):
        """Tear down audio/mic on hang-up so no capture device is left open.

        Uses the existing teardown APIs rather than inventing new ones:
        ``stop_current_tts()`` and ``AudioRecordWorker.stop()``.
        """
        # Also drive the controller's own exit so the hidden chrome comes back.
        # End-call already does this, but any other route (error, shortcut,
        # programmatic) would otherwise leave the GUI hidden with no way out.
        try:
            if self._live.active:
                self._live.exit_live()
        except Exception:
            pass
        try:
            self.stop_current_tts()
        except Exception:
            pass
        try:
            rec = getattr(self, "audio_recorder", None)
            if rec is not None and rec.is_recording:
                rec.stop()
        except Exception:
            pass
        # The call hid the chat - put the conversation back on screen with
        # the stack/state/status chip reset (F2).
        try:
            self._restore_chat_after_live()
        except Exception:
            pass
        # Mic is free again - hand it back to the wake word. 1.5 s, not 0.5:
        # the call's teardown joins its recorder threads first, and
        # restarting into a still-busy device killed the listener outright.
        # The 4 s watchdog re-covers any restart that still fails.
        QTimer.singleShot(1500, self.refresh_wake_listener)

    # ── Hey Cel wake word ────────────────────────────────────────────────
    def _update_wake_button(self, on: bool):
        """Restyle the 🎧 quick toggle. Mirrors _update_top_agent_button."""
        if not hasattr(self, "btn_wake") or not self.btn_wake:
            return
        # The tray checkbox mirrors the same setting - without this it goes
        # stale (ON here, OFF there) and the next click does the opposite of
        # what the menu shows.
        try:
            act = getattr(self, "_act_wake", None)
            if act is not None:
                act.setChecked(bool(on))
        except Exception:
            pass
        if on:
            self.btn_wake.setText("🎧 Hey Cel: ON")
            self.btn_wake.setStyleSheet("""
                QPushButton {
                    background: qlineargradient(x1:0, y1:0, x2:1, y2:1, stop:0 #7C3AED, stop:1 #C026D3);
                    color: #FFFFFF; border: 1.5px solid #E879F9;
                    border-radius: 10px; padding: 4px 12px;
                    font-weight: bold; font-size: 11px;
                }
                QPushButton:hover { background: #9333EA; border-color: #F0ABFC; }
            """)
        else:
            self.btn_wake.setText("🎧 Hey Cel: OFF")
            self.btn_wake.setStyleSheet("""
                QPushButton {
                    background: rgba(255, 255, 255, 0.06);
                    color: #94A3B8; border: 1.5px solid rgba(148, 163, 184, 0.25);
                    border-radius: 10px; padding: 4px 12px;
                    font-weight: bold; font-size: 11px;
                }
                QPushButton:hover {
                    background: rgba(147, 51, 234, 0.3);
                    color: #E2E8F0; border-color: #C084FC;
                }
            """)
        self._refresh_wake_indicator()

    def toggle_wake_word(self):
        """Flip the always-on wake word - the bundled “Okay Cel” model needs
        no calibration, so this just works now."""
        on = not bool(self.settings.get("listen_activation", False))
        self.settings["listen_activation"] = on
        save_json(F_SETTINGS, self.settings)
        self._update_wake_button(on)
        try:
            self._wake_fails = 0
            self._wake_next_retry = 0.0
        except Exception:
            pass
        self.refresh_wake_listener()
        self.show_toast(
            "🎧 Hey Cel is live - say “Okay Cel” to open Live Mode." if on
            else "🎧 Hey Cel off - microphone released.",
            icon="🎧")

    # NOTE (retired): _run_wake_calibration / _run_wake_wizard used to gate
    # wake-word listening behind the 10-sample Hey Cel wizard. The bundled
    # oh_kay_sell.onnx model needs no per-user training, so the wizard is
    # unwired - HeyCelWizardDialog stays in calibration.py as archived code.

    # ── noise cancellation calibration (F1) ─────────────────────────────────
    def _run_noise_calibration(self):
        """Teach the gate what this room sounds like (first run or Settings)."""
        try:
            from cellium.ui.live.calibration import NoiseCalibrationDialog
        except Exception as e:
            self.show_toast(f"🧹 Noise calibration unavailable: {e}", icon="⚠️")
            return
        try:
            dlg = NoiseCalibrationDialog(self.settings, self)
            accepted = bool(dlg.exec())
        except Exception as e:
            self.show_toast(f"🧹 Calibration failed: {e}", icon="⚠️")
            return
        # Save writes the profile + keys into self.settings itself; a Skip
        # leaves them untouched, so re-configuring here is always safe.
        try:
            from cellium.services import noise_gate
            noise_gate.configure(self.settings)
        except Exception:
            pass
        if accepted:
            try:
                save_json(F_SETTINGS, self.settings)
            except Exception:
                pass
            self.show_toast(
                "🧹 Room profile saved - I subtract it from your mic now.",
                icon="🧹")

    def _restore_chat_after_live(self):
        """F2: hand the screen back to the conversation when a call ends."""
        try:
            self.show_chat_view()
        except Exception:
            pass
        try:
            if self.current_sid:
                self.switch_session(self.current_sid)
        except Exception:
            pass
        # A dead worker leaves the last "Receiving…" chip stuck on top.
        try:
            w = getattr(self, "worker", None)
            alive = bool(w is not None and w.isRunning())
            txt = str(self.lbl_server_badge.text())
            busy = any(k in txt for k in
                       ("Receiving", "Thinking", "Streaming", "✨"))
            if not alive and busy:
                sel = str(self.settings.get("selected_model", "") or "").strip()
                self.lbl_server_badge.setText(
                    f"● {sel} Ready 💕" if sel else "● Ready 💕")
        except Exception:
            pass
        try:
            self.refresh_history_list()
        except Exception:
            pass
        try:
            if not self.settings.get("incognito"):
                save_json(F_SESSIONS, self.sessions)
        except Exception:
            pass

    def refresh_wake_listener(self):
        """Start/stop the wake word listener to match settings and call state."""
        if getattr(self, "_closing", False):
            try:
                lst = getattr(self, "_wake", None)
                if lst is not None:
                    lst.stop()
            except Exception:
                pass
            return
        want = bool(self.settings.get("listen_activation", False))
        try:
            if getattr(self, "_live", None) is not None and self._live.active:
                want = False  # Live Mode owns the mic
            if getattr(self, "_mini_active", False):
                want = False  # Pet Mode Mini-Live owns the mic
            wipe = getattr(self, "_call_wipe", None)
            if wipe is not None and wipe.isVisible():
                want = False  # Call transition curtain is up
        except Exception:
            pass
        lst = getattr(self, "_wake", None)
        if want:
            if lst is None:
                try:
                    from cellium.services.wake import WakeListener
                    lst = self._wake = WakeListener(self, settings=self.settings)
                    lst.woken.connect(self._on_wake_word)
                    lst.listening_changed.connect(self._on_wake_listening_changed)
                    lst.heard.connect(self._on_wake_heard)
                    lst.error.connect(self._on_wake_error)
                except Exception as e:
                    self.show_toast(f"🎧 Wake word unavailable: {e}", icon="⚠️")
                    return
            if not lst.running:
                lst.start()
                if lst.running:
                    try:
                        self._wake_fails = 0
                    except Exception:
                        pass
        elif lst is not None:
            lst.stop()

    def _refresh_wake_indicator(self, listening=None) -> None:
        """Mirror the real mic state on the top-bar pill.

        ON + actually listening gets a ● dot; the tooltip names the engine,
        the state and the last thing she heard - so "is it even listening?"
        is answered at a glance instead of by shouting at the screen.
        """
        try:
            on = bool(self.settings.get("listen_activation", False))
            if listening is None:
                lst = getattr(self, "_wake", None)
                listening = bool(lst is not None and lst.running)
            if hasattr(self, "btn_wake") and self.btn_wake:
                self.btn_wake.setText(
                    "🎧 Hey Cel: ON ●" if (on and listening)
                    else "🎧 Hey Cel: ON" if on
                    else "🎧 Hey Cel: OFF")
                try:
                    eng = ""
                    lst = getattr(self, "_wake", None)
                    if lst is not None:
                        eng = str(getattr(lst, "engine_in_use", "") or "")
                    heard, when = getattr(self, "_wake_last_heard", ("", 0.0))
                    ago = ""
                    if heard and when:
                        try:
                            ago = (f" · last heard “{heard}” "
                                   f"{int(time.monotonic() - when)}s ago")
                        except Exception:
                            ago = f" · last heard “{heard}”"
                    self.btn_wake.setToolTip(
                        f"Always-on wake word ({eng or 'off'}) - "
                        f"{'listening' if (on and listening) else 'idle'}{ago}. "
                        "Say “Okay Cel” to open Live Mode hands-free. "
                        "OFF releases the mic and saves battery.")
                except Exception:
                    pass
        except Exception:
            pass

    def _on_wake_listening_changed(self, on: bool) -> None:
        """The mic really opened/closed - mirror it, and clear the failure
        count (a live listener needs no watchdog)."""
        try:
            if on and bool(self.settings.get("listen_activation", False)):
                try:
                    self._wake_fails = 0
                except Exception:
                    pass
            self._refresh_wake_indicator(listening=bool(on))
        except Exception:
            pass

    def _on_wake_heard(self, text: str) -> None:
        """Any transcribed utterance while the wake word is armed - proof of
        listening, surfacing in the pill tooltip."""
        try:
            self._wake_last_heard = (str(text or "")[:60], time.monotonic())
            self._refresh_wake_indicator()
        except Exception:
            pass

    def _on_wake_error(self, msg: str) -> None:
        """Toast listener faults at most once a minute - the watchdog keeps
        retrying quietly in between instead of nagging every 4 seconds."""
        try:
            now = time.monotonic()
            last = float(getattr(self, "_wake_last_err_toast", 0.0) or 0.0)
            if now - last < 60.0:
                return
            self._wake_last_err_toast = now
            self.show_toast(f"🎧 {msg}", icon="⚠️")
        except Exception:
            pass

    def _wake_watchdog_tick(self) -> None:
        """Self-healing loop: if Hey Cel should be listening but is not (mic
        was busy when the call ended, a hiccup killed the scorer, …),
        restart it with backoff instead of staying deaf forever."""
        try:
            if getattr(self, "_closing", False):
                return
            try:
                live_active = bool(getattr(self, "_live", None) is not None
                                   and self._live.active)
            except Exception:
                live_active = False
            if not bool(self.settings.get("listen_activation", False)) or live_active:
                self._wake_fails = 0
                return
            # The floating mini call owns the mic - the always-on scorer
            # stands down instead of fighting it (and error-toasting).
            try:
                if getattr(self, "_mini_active", False):
                    return
            except Exception:
                pass
            lst = getattr(self, "_wake", None)
            if lst is not None and lst.running:
                self._wake_fails = 0
                return
            now = time.monotonic()
            if now < float(getattr(self, "_wake_next_retry", 0.0) or 0.0):
                return
            had_fails = int(getattr(self, "_wake_fails", 0) or 0)
            self.refresh_wake_listener()
            lst = getattr(self, "_wake", None)
            if lst is not None and lst.running:
                self._wake_fails = 0
                if had_fails:
                    self.show_toast("🎧 Hey Cel is listening again.", icon="🎧")
            else:
                self._wake_fails = had_fails + 1
                self._wake_next_retry = now + _wake_retry_delay(self._wake_fails)
        except Exception:
            pass

    def _app_is_active(self) -> bool:
        """True when the user is inside the app.

        Main window visible, not minimized, and holding (or sharing) focus.
        Anything else means Cel must come to the user as a floater instead
        of hijacking the screen with the full call stage.
        """
        try:
            if self.isMinimized() or not self.isVisible():
                return False
            if self.isActiveWindow():
                return True
            try:
                return QApplication.activeWindow() is not None
            except Exception:
                return False
        except Exception:
            return False

    def _on_wake_word(self, phrase: str):
        """She heard “Hey Cel” - screenshot, ring + chime, then go where the
        user is: the full call stage when they are in the app, the floating
        mini-live when they are anywhere else."""
        if getattr(self, "_live", None) is not None and self._live.active:
            return
        if getattr(self, "_mini_active", False):
            return
        # Consent is re-checked at fire time, not just at detection time: if
        # Hey Cel was switched off after the detection (or the listener is
        # stale while the setting is off), there is no permission to open the
        # mic, so stand down instead of teleporting into a call.
        if not bool(self.settings.get("listen_activation", False)):
            return
        try:
            # Capture screen to keep
            screen = QGuiApplication.primaryScreen()
            if screen:
                pix = screen.grabWindow(0)
                shot_path = os.path.join(tempfile.gettempdir(), f"cel_screen_{int(time.time())}.png")
                pix.save(shot_path, "PNG")
                self._last_screen_shot = shot_path
                self._show_screen_ring_pulse()
        except Exception:
            pass
        if self._app_is_active():
            try:
                if not self.isVisible():
                    self.showNormal()
                self.show()
                self.raise_()
                try:
                    self.activateWindow()
                except Exception:
                    pass
            except Exception:
                pass
            self.show_toast("🎧 Heard you - connecting to Cel…", icon="🎙")
            QTimer.singleShot(200, self._enter_live_mode_from_wake)
        else:
            # Outside the app: no screen hijack - the ring + chime already
            # fired above, now surface the floating mini-live instead.
            self.show_toast("🎧 Heard you - Cel is here beside you…", icon="🎙")
            QTimer.singleShot(350, self._enter_mini_live_from_wake)

    def _enter_live_mode_from_wake(self):
        """Wake-word entry gate: the 200 ms timer must not outlive consent.

        Opening settings (or the toggle) after a detection must never land
        the user in a hot-mic call they did not ask for - live mode starts
        from an explicit click or a still-armed wake word, nothing else.
        """
        if getattr(self, "_live", None) is not None and self._live.active:
            return
        if not bool(self.settings.get("listen_activation", False)):
            return
        self._enter_live_mode()

    # ── mini-live: wake outside the app ──────────────────────────────────
    def _enter_mini_live_from_wake(self):
        """Wake-word entry for when the user is OUTSIDE the app.

        Same consent gate as the in-app path. Instead of the full-screen
        call stage, the floating companion surfaces - pet mode is minimized
        live: talk while you work, nothing hijacked - with the one-shot
        Screenshot pill and an open mic turn loop.
        """
        if getattr(self, "_live", None) is not None and self._live.active:
            return
        if getattr(self, "_closing", False):
            return
        if not bool(self.settings.get("listen_activation", False)):
            return
        try:
            comp = self._ensure_companion()
        except Exception:
            comp = None
        if comp is None:
            # No avatar data - fall back to the full call rather than nothing.
            try:
                if not self.isVisible():
                    self.showNormal()
                    self.show()
                    self.raise_()
            except Exception:
                pass
            QTimer.singleShot(0, self._enter_live_mode_from_wake)
            return
        try:
            if not comp.visible:
                comp.show()
            comp.react("waking", say="Yes? I'm listening~ ✨")
        except Exception:
            pass
        try:
            comp.show_screenshot_bubble()
        except Exception:
            pass
        try:
            if not getattr(self, "_shot_bubble_wired", False):
                comp.window.screenshot_requested.connect(self._on_shot_bubble_clicked)
                comp.window.shot_dismissed.connect(self._on_shot_bubble_hidden)
                comp.window.closed.connect(self._on_pet_closed_during_mini)
                self._shot_bubble_wired = True
        except Exception:
            pass
        self._start_mini_audio()

    def _start_mini_audio(self) -> None:
        """Open the hands-free mic loop behind the floating pet (stops WakeListener first!)."""
        if getattr(self, "_mini_active", False):
            return
        # 1. Release the wake-word listener first so the microphone device is free!
        try:
            if getattr(self, "_wake", None) is not None:
                self._wake.stop()
        except Exception:
            pass
        try:
            old = getattr(self, "_mini_audio", None)
            if old is not None:
                try:
                    old.stop()
                except Exception:
                    pass
            from cellium.ui.live.audio import LiveAudio
            audio = LiveAudio(None, settings=self.settings)
            # Pet Mode is always hands-free (push_to_talk=False) and unmuted on start
            audio.push_to_talk = False
            audio.set_muted(False)
            audio.transcript.connect(self._on_mini_transcript)
            audio.busy.connect(self._on_mini_busy)
            audio.level.connect(self._on_mini_level)
            audio.error.connect(self._on_mini_audio_error)
            audio.key_required.connect(self._on_mini_key_required)
            self._mini_audio = audio
            # NOTE: set_capture_enabled(True) calls _open_capture() -> start()!
            audio.set_capture_enabled(True)
            if not audio.running and not audio.start():
                self._mini_audio = None
                self.show_toast("🎙 Mini-live mic would not open.", icon="⚠️")
                return
            self._mini_active = True
            comp = getattr(self, "_companion", None)
            if comp is not None:
                comp.window.control_bar.set_mic_listening(True)
                comp.window.set_status_text("🎙️ Listening…")
            self._mini_arm_timeout()
        except Exception as e:
            self._mini_active = False
            self.show_toast(f"🎙 Mini-live unavailable: {e}", icon="⚠️")

    def _on_mini_busy(self, busy: bool) -> None:
        comp = getattr(self, "_companion", None)
        if comp is not None and comp.visible:
            comp.window.set_status_text("⏳ Transcribing…" if busy else "🎙️ Listening…")

    def _on_mini_level(self, rms: float) -> None:
        comp = getattr(self, "_companion", None)
        if comp is not None and comp.visible and getattr(self, "_mini_active", False):
            bars = min(5, int(rms * 45))
            if bars > 0:
                comp.window.set_status_text("🎙️ Listening " + ("●" * bars))

    def _mini_arm_timeout(self) -> None:
        """5-minute idle cap so a forgotten floater cannot hold the mic all day."""
        try:
            t = getattr(self, "_mini_timer", None)
            if t is None:
                t = self._mini_timer = QTimer(self)
                t.setSingleShot(True)
                t.timeout.connect(lambda: self._stop_mini_audio())
            t.start(300000)
        except Exception:
            pass

    def _on_mini_transcript(self, text: str) -> None:
        cleaned = (text or "").strip()
        if not cleaned:
            return
        self._mini_arm_timeout()
        try:
            comp = getattr(self, "_companion", None)
            if comp is not None and comp.visible:
                comp.say(f"💬 {cleaned[:140]}", msec=2500)
        except Exception:
            pass
        # Auto-attach the wake/pet screen capture if the user is asking about their screen
        shot_p = getattr(self, "_pet_pending_shot", None)
        if shot_p and os.path.exists(shot_p):
            self._pet_pending_shot = None
            cur_m = self.settings.get("selected_model", "")
            if is_vision_model(cur_m, self.models.get(cur_m)):
                try:
                    with open(shot_p, "rb") as f_im:
                        b64 = base64.b64encode(f_im.read()).decode("utf-8")
                    self.pending_attachments.append({
                        "path": shot_p, "name": "Screen Capture.png", "ext": "png",
                        "size_str": "Screen", "type": "image", "base64": b64,
                    })
                except Exception:
                    pass
        try:
            comp = getattr(self, "_companion", None)
            if comp is not None and comp.visible:
                comp.react("thinking")
                comp.window.set_status_text("🧠 Cel is thinking…")
            if hasattr(self, "edit_input") and self.edit_input:
                self.edit_input.setPlainText(cleaned)
                from cellium.ui.live.live_mode import LIVE_RULES
                self._live_prompt_extra = LIVE_RULES
                try:
                    self.send_message()
                finally:
                    self._live_prompt_extra = ""
        except Exception as e:
            self.show_toast(f"🎙 Could not send that: {e}", icon="⚠️")

    def _on_mini_audio_error(self, msg: str) -> None:
        try:
            self.show_toast(f"🎙 {msg}", icon="⚠️")
        except Exception:
            pass

    def _on_mini_key_required(self, engine: str, provider: str) -> None:
        try:
            self.show_toast(f"🎙 {provider or engine} needs an API key - mini-live off.",
                            icon="⚠️")
        except Exception:
            pass
        try:
            self._stop_mini_audio(silent=True)
        except Exception:
            pass

    def _mini_speak_reply(self, reply: str) -> None:
        """Speak a finished chat reply through the floating pet.

        Mirrors _live_speak_reply's engine choice (the call's own live_voice)
        but completion re-arms the mini mic instead of the call's listener.
        """
        if not getattr(self, "_mini_active", False):
            return
        if not reply:
            return
        try:
            from cellium.core.config import CEL_VOICE_VARIANTS
            from cellium.core.utils import clean_for_tts
        except Exception:
            return
        choice = self.settings.get("live_voice", "Kokoro (Offline)")
        text = clean_for_tts(
            reply,
            skip_asterisks=bool(self.settings.get("tts_skip_asterisks", True)))
        # Mic off while she talks so she never transcribes herself.
        try:
            audio = getattr(self, "_mini_audio", None)
            if audio is not None:
                audio.set_capture_enabled(False)
        except Exception:
            pass
        if not text:
            self._mini_listen_again()
            return
        comp = getattr(self, "_companion", None)
        if comp is not None and comp.visible:
            comp.set_speaking(True)
        if choice in CEL_VOICE_VARIANTS:
            try:
                from cellium.services.sound_engine import play_animalese_chirp
                play_animalese_chirp(text[0], True, choice)
            except Exception:
                pass
            ms = max(700, min(15000, len(text) * 55))
            QTimer.singleShot(ms, self._mini_listen_again)
            return
        try:
            self.stop_current_tts()
        except Exception:
            pass
        try:
            from cellium.services.audio_tts import (
                EdgeTTSStreamingWorker, KokoroStreamingWorker,
            )
            from PySide6.QtCore import QThread
            from cellium.core.utils import EDGE_VOICES, KOKORO_VOICES
        except Exception:
            self._mini_listen_again()
            return
        offline = choice == "Kokoro (Offline)"
        known = {v for _, v in (KOKORO_VOICES if offline else EDGE_VOICES)}
        default_voice = "af_heart" if offline else "en-US-JennyNeural"
        voice = self.settings.get("live_voice_id", "") or default_voice
        if voice not in known:
            voice = default_voice
        if offline:
            worker = KokoroStreamingWorker(text, voice=voice, speed=1.0, volume=tts_gain_from_settings(self.settings))
        else:
            worker = EdgeTTSStreamingWorker(text, voice=voice, volume=tts_gain_from_settings(self.settings))
        thread = QThread(self)
        if not hasattr(self, "_tts_threads") or self._tts_threads is None:
            self._tts_threads = set()
        self._tts_threads.add(thread)
        worker.moveToThread(thread)
        thread.started.connect(worker.run)
        worker.finished.connect(lambda: self._mini_listen_again(),
                                Qt.ConnectionType.QueuedConnection)
        worker.finished.connect(thread.quit)
        worker.finished.connect(worker.deleteLater)
        thread.finished.connect(lambda t=thread: self._tts_threads.discard(t))
        thread.finished.connect(thread.deleteLater)
        try:
            self.active_tts_worker = worker
            self.active_tts_thread = thread
        except Exception:
            pass
        thread.start()

    def _mini_listen_again(self) -> None:
        """Her reply finished - stop mouth animation & re-open the pet mic."""
        try:
            comp = getattr(self, "_companion", None)
            if comp is not None:
                comp.set_speaking(False)
                if comp.visible and getattr(self, "_mini_active", False):
                    comp.window.set_status_text("🎙️ Listening…")
            if not getattr(self, "_mini_active", False):
                return
            audio = getattr(self, "_mini_audio", None)
            if audio is None:
                return
            audio.set_capture_enabled(True)
            if not audio.running:
                audio.start()
            self._mini_arm_timeout()
        except Exception:
            pass

    def _stop_mini_audio(self, silent: bool = False) -> None:
        """Release the mini-live mic. Safe anytime, silent by default."""
        try:
            self._mini_active = False
        except Exception:
            pass
        try:
            t = getattr(self, "_mini_timer", None)
            if t is not None:
                t.stop()
        except Exception:
            pass
        try:
            audio = getattr(self, "_mini_audio", None)
            self._mini_audio = None
            if audio is not None:
                try:
                    audio.set_capture_enabled(False)
                except Exception:
                    pass
                try:
                    audio.stop()
                except Exception:
                    pass
                try:
                    audio.deleteLater()
                except Exception:
                    pass
        except Exception:
            pass
        try:
            comp = getattr(self, "_companion", None)
            if comp is not None:
                comp.set_speaking(False)
                comp.window.control_bar.set_mic_listening(False)
                comp.window.set_status_text("")
        except Exception:
            pass
        if not silent:
            try:
                self.show_toast("🎙 Pet Mode mic muted - click 🎙️ on Cel to talk again.", icon="🎙")
            except Exception:
                pass

    def _on_shot_bubble_clicked(self) -> None:
        """One-shot Screenshot pill: append the wake screenshot, then gone."""
        try:
            self._attach_last_screenshot()
        except Exception:
            pass
        try:
            comp = getattr(self, "_companion", None)
            if comp is not None:
                comp.hide_screenshot_bubble()
        except Exception:
            pass

    def _on_shot_bubble_hidden(self) -> None:
        """User ✕'d the pill - nothing to do, it stays hidden till next wake."""

    def _on_pet_closed_during_mini(self) -> None:
        """Sleeping the pet hangs up the mini call too (mic must not linger)."""
        try:
            if getattr(self, "_mini_active", False):
                self._stop_mini_audio(silent=True)
        except Exception:
            pass

    def _show_screen_ring_pulse(self):
        """Wake intro: edge ring + appear chime (screenshot was taken first).

        The ring means "Cel is up and saw your screen"; the chime marks
        ring|screenshot|ready in one modern futuristic swoosh.
        """
        try:
            from cellium.services.sound_engine import play_ui_sound
            play_ui_sound("appear", 0.6)
        except Exception:
            pass
        try:
            old = getattr(self, "_screen_ring_widget", None)
            if old is not None:
                try:
                    old.close()
                except Exception:
                    pass
            ring = _WakeRingOverlay()
            self._screen_ring_widget = ring
            ring.show()
        except Exception:
            pass

    def _preview_live_voice(self, host=None, voice_id=None):
        """Speak the voice-preview line with the call's own engine + voice.

        The settings "▶ Preview" button used to fire a *click* for anything
        that was not an Animal Crossing chirp, which is why no voice ever
        previewed. This runs the same workers the call itself uses, so what
        you hear is exactly what she sounds like on the line.
        """
        from cellium.core.config import (CEL_VOICE_VARIANTS,
                                         LIVE_VOICE_PREVIEW)
        from cellium.core.utils import (EDGE_VOICES, KOKORO_VOICES,
                                        clean_for_tts)

        choice = host or self.settings.get("live_voice", "Kokoro (Offline)")
        if choice in CEL_VOICE_VARIANTS:
            # The chirp synth has no words - it can only warble.
            try:
                from cellium.services.sound_engine import play_animalese_chirp
                play_animalese_chirp("h", True, choice)
            except Exception:
                pass
            return True

        offline = choice == "Kokoro (Offline)"
        pool = KOKORO_VOICES if offline else EDGE_VOICES
        known = {v for _, v in pool}
        default_voice = "af_heart" if offline else "en-US-JennyNeural"
        vid = voice_id or self.settings.get("live_voice_id", "") or default_voice
        if vid not in known:
            vid = default_voice

        text = clean_for_tts(LIVE_VOICE_PREVIEW)
        if not text:
            return False
        try:
            self.stop_current_tts()
        except Exception:
            pass
        try:
            from cellium.services.audio_tts import (
                EdgeTTSStreamingWorker, KokoroStreamingWorker,
            )
            from PySide6.QtCore import QThread
        except Exception:
            return False
        if not offline:
            worker = EdgeTTSStreamingWorker(text, voice=vid, volume=tts_gain_from_settings(self.settings))
        else:
            worker = KokoroStreamingWorker(text, voice=vid, speed=1.0, volume=tts_gain_from_settings(self.settings))

        thread = QThread(self)
        if not getattr(self, "_tts_threads", None):
            self._tts_threads = set()
        self._tts_threads.add(thread)
        worker.moveToThread(thread)
        thread.started.connect(worker.run)
        worker.finished.connect(self._on_preview_tts_done,
                                Qt.ConnectionType.QueuedConnection)
        worker.finished.connect(thread.quit)
        worker.finished.connect(worker.deleteLater)
        thread.finished.connect(lambda t=thread: self._tts_threads.discard(t))
        thread.finished.connect(thread.deleteLater)
        self.active_tts_worker = worker
        self.active_tts_thread = thread
        thread.start()
        return True

    def _on_preview_tts_done(self):
        """Preview finished or failed - drop the handles, never touch Live."""
        try:
            self.active_tts_worker = None
            self.active_tts_thread = None
        except RuntimeError:
            pass

    def _live_speak_reply(self, reply: str):
        """Speak a finished reply *on the call* using the call's own voice.

        ``live_voice`` is deliberately separate from ``voice_host`` /
        ``ac_voice_variant``, so chat and the desktop pet are never hijacked by
        whatever the call happens to be using.
        """
        if getattr(self, "_live", None) is None or not self._live.active:
            return
        if not reply:
            return
        from cellium.core.config import CEL_VOICE_VARIANTS
        from cellium.core.utils import clean_for_tts

        choice = self.settings.get("live_voice", "Kokoro (Offline)")
        text = clean_for_tts(
            reply,
            skip_asterisks=bool(self.settings.get("tts_skip_asterisks", True)))
        if not text:
            self._live.finish_speaking()
            return

        if choice in CEL_VOICE_VARIANTS:
            # Cel's own chirp voice is fire-and-forget, so estimate the run
            # time and flip back to listening when the syllables are done.
            try:
                from cellium.services.sound_engine import play_animalese_chirp
                play_animalese_chirp(text[0], True, choice)
            except Exception:
                pass
            ms = max(700, min(15000, len(text) * 55))
            QTimer.singleShot(ms, self._live.finish_speaking)
            return

        try:
            self.stop_current_tts()
        except Exception:
            pass
        try:
            from cellium.services.audio_tts import (
                EdgeTTSStreamingWorker, KokoroStreamingWorker,
            )
            from PySide6.QtCore import QThread
        except Exception:
            self._live.finish_speaking()
            return
        # The call's own voice wins over the chat voice. An id left over from a
        # different host (the pick changed hands) falls back to that host's
        # default instead of handing the worker a voice it cannot speak.
        from cellium.core.utils import EDGE_VOICES, KOKORO_VOICES
        offline = choice == "Kokoro (Offline)"
        known = {v for _, v in (KOKORO_VOICES if offline else EDGE_VOICES)}
        default_voice = "af_heart" if offline else "en-US-JennyNeural"
        voice = self.settings.get("live_voice_id", "") or default_voice
        if voice not in known:
            voice = default_voice
        if offline:
            worker = KokoroStreamingWorker(text, voice=voice, speed=1.0, volume=tts_gain_from_settings(self.settings))
        else:
            worker = EdgeTTSStreamingWorker(text, voice=voice, volume=tts_gain_from_settings(self.settings))

        thread = QThread(self)
        if not hasattr(self, "_tts_threads") or self._tts_threads is None:
            self._tts_threads = set()
        self._tts_threads.add(thread)
        worker.moveToThread(thread)
        thread.started.connect(worker.run)
        # Queued: the worker lives in its own thread and this slot touches the
        # GUI-side controller.
        worker.finished.connect(self._on_live_tts_done,
                                 Qt.ConnectionType.QueuedConnection)
        worker.finished.connect(thread.quit)
        worker.finished.connect(worker.deleteLater)
        thread.finished.connect(lambda t=thread: self._tts_threads.discard(t))
        thread.finished.connect(thread.deleteLater)
        self.active_tts_worker = worker
        self.active_tts_thread = thread
        thread.start()

    def _on_live_tts_done(self):
        try:
            if getattr(self, "_live", None) is not None:
                self._live.finish_speaking()
        except Exception:
            pass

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

    def reload_local_model(self):
        """Unload cached GGUF so hardware settings apply on next generation."""
        try:
            unload_llama()
        except Exception:
            pass
        self.show_toast("🧠 GGUF cleared - fresh hardware settings apply on next message", icon="🔄")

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
        a_screen = menu.addAction("📸 Attach Screen")
        a_paste = menu.addAction("📋 Paste from Clipboard")

        a_file.triggered.connect(self.prompt_attach)
        a_img.triggered.connect(self.prompt_attach)
        a_screen.triggered.connect(self.attach_screen_grab)
        a_paste.triggered.connect(self.handle_paste)
        # The menu was built and then never shown - the button silently did
        # nothing. Pop it under the paperclip.
        try:
            from PySide6.QtGui import QCursor
            anchor = QCursor.pos()
            try:
                if self.btn_attach.isVisible():
                    anchor = self.btn_attach.mapToGlobal(
                        QPoint(0, self.btn_attach.height()))
            except Exception:
                pass
            menu.exec(anchor)
        except Exception:
            pass

    def _attach_last_screenshot(self) -> bool:
        """Append the wake screenshot to the pending attachments (no menu).

        Shared by the attach menu and the pet's one-shot Screenshot pill.
        True when an image actually landed in the strip.
        """
        try:
            path = getattr(self, "_last_screen_shot", None)
            if not path or not os.path.exists(path):
                screen = QGuiApplication.primaryScreen()
                if screen:
                    pix = screen.grabWindow(0)
                    path = os.path.join(tempfile.gettempdir(), f"cel_screen_{int(time.time())}.png")
                    pix.save(path, "PNG")
                    self._last_screen_shot = path
            if path and os.path.exists(path):
                with open(path, "rb") as im_f:
                    b64 = base64.b64encode(im_f.read()).decode("utf-8")
                self.pending_attachments.append({
                    "path": path, "name": "Screen Capture.png", "ext": "png",
                    "size_str": "Screen", "type": "image", "base64": b64
                })
                self.refresh_attachment_strip()
                self.show_toast("📸 Screen attached - send whenever you're ready!", icon="📸")
                return True
            self.show_toast("📸 No screenshot to attach.", icon="⚠️")
            return False
        except Exception as e:
            self.show_toast(f"📸 Screenshot failed: {e}", icon="⚠️")
            return False

    def attach_screen_grab(self):
        """Attaches the screen shot captured during Hey Cel or captures a fresh one."""
        # (The old tail showed an attach menu here, but `menu` was never
        # defined in this scope - it raised NameError after attaching.)
        self._attach_last_screenshot()

    def attach_files_from_urls(self, file_paths):
        """Attach dropped or pasted files with real filenames, paths, lines, and character count."""
        if not file_paths:
            return
        cur_model = self.settings.get("selected_model", "")
        route = self.models.get(cur_model)
        for f in file_paths:
            if not f or not os.path.exists(f):
                continue
            ext = os.path.splitext(f)[-1].lower()
            is_img = ext in [".png", ".jpg", ".jpeg", ".webp"]
            if is_img and not is_vision_model(cur_model, route):
                self.show_toast(f"Current model lacks vision! Image {os.path.basename(f)} skipped.", icon="⚠️")
                continue

            size = os.path.getsize(f)
            size_str = f"{size / 1024:.1f} KB" if size < 1024*1024 else f"{size / (1024*1024):.1f} MB"
            att = {
                "path": f, "name": os.path.basename(f), "ext": ext.replace(".", ""),
                "size_str": size_str, "type": "image" if is_img else "file"
            }
            if is_img:
                try:
                    with open(f, "rb") as im_f:
                        att["base64"] = base64.b64encode(im_f.read()).decode("utf-8")
                except Exception:
                    continue
            else:
                try:
                    with open(f, "r", encoding="utf-8", errors="ignore") as txt_f:
                        content = txt_f.read(65536)  # up to 64KB
                        att["content"] = content
                        line_count = content.count("\n") + 1
                        att["size_str"] = f"{size_str}, {line_count} lines"
                except Exception:
                    att["content"] = "[binary content]"
            self.pending_attachments.append(att)
        self.refresh_attachment_strip()
        self.show_toast(f"Attached {len(file_paths)} file(s)! 📎", icon="📎")

    def handle_paste(self):
        clipboard = QApplication.clipboard()
        mime = clipboard.mimeData()
        if mime.hasUrls():
            local_paths = [u.toLocalFile() for u in mime.urls() if u.isLocalFile()]
            if local_paths:
                self.attach_files_from_urls(local_paths)
                return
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
                line_count = text.count("\n") + 1
                self.pending_attachments.append({
                    "path": "Clipboard", "name": "Pasted Snippet", "ext": "txt",
                    "size_str": f"{len(text)} chars, {line_count} lines", "type": "file",
                    "content": text[:32000]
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
            self.btn_mic.setText("")
            self.btn_mic.setIcon(QIcon(str(ASSETS_DIR / "icons" / "ui_mic.svg")))
            self.btn_mic.setStyleSheet("background: rgba(255,255,255,0.06); border-radius: 18px; font-size: 16px; color: white; border: none;")
            play_ui_sound("click", 0.5)
        else:
            # ── Credential pre-flight ────────────────────────────────────
            # Groq is the shipped default engine and needs a key nobody has.
            # Recording first meant transcribing into the literal string
            # "❌ No Groq API Key (Set in Settings)" and *typing that into the
            # chat box as if you had said it*. Ask for the key now, while the
            # only thing lost is one click.
            engine = self.settings.get("voice_stt_engine", "Kokoro Whisper (Local)")
            gap = stt_missing_key(engine, self.settings)
            if gap is not None:
                self.show_toast(f"🎙 {gap[0]} needs an API key to hear you",
                                icon="🔑")
                self.prompt_stt_api_key(engine, gap[0], gap[1])
                return
            if not HAS_SOUNDDEVICE:
                self.show_toast("sounddevice not installed in python environment!", icon="⚠️")
                return
            self.btn_mic.setText("")
            self.btn_mic.setIcon(QIcon(str(ASSETS_DIR / "icons" / "ui_stop.svg")))
            self.btn_mic.setStyleSheet("background: #EF4444; border-radius: 18px; font-size: 16px; color: white; border: none;")
            play_ui_sound("pop", 0.5)

            self.audio_recorder = AudioRecordWorker()
            self.audio_recorder.signals.finished.connect(self.on_audio_recorded)
            self.audio_recorder.signals.error.connect(lambda e: self.show_toast(e, icon="⚠️"))
            self.audio_recorder.start()

    def on_audio_recorded(self, wav_bytes):
        self.btn_mic.setText("")
        self.btn_mic.setIcon(QIcon(str(ASSETS_DIR / "icons" / "ui_mic.svg")))
        self.btn_mic.setStyleSheet("background: rgba(255,255,255,0.06); border-radius: 18px; font-size: 16px; color: white; border: none;")

        # Never overwrite a worker that is still transcribing: dropping the
        # last reference to a live QThread aborts the process.
        old = getattr(self, "stt_worker", None)
        if old is not None:
            try:
                if old.isRunning():
                    old.requestInterruption()
                    if not old.wait(2000):
                        old.terminate()
                        old.wait(400)
                old.deleteLater()
            except RuntimeError:
                pass

        multi = self.settings.get("voice_multi_mode", True)
        eng = self.settings.get("voice_stt_engine", "Groq Whisper (Fastest)")
        groq_k = self.settings.get("user_custom_keys", {}).get("Groq", "")
        openai_k = self.settings.get("user_custom_keys", {}).get("Custom (OpenAI)", "")
        hf_k = self.settings.get("user_custom_keys", {}).get("Hugging Face", "")

        self.show_toast("Transcribing speech...", icon="🎙️")
        self.stt_worker = STTWorker(wav_bytes, engine=eng, multi_mode=multi, groq_key=groq_k, openai_key=openai_k, hf_key=hf_k)
        self.stt_worker.signals.single_result.connect(self._on_stt_result)
        self.stt_worker.signals.multi_results.connect(self.stt_choice_card.show_results)
        self.stt_worker.signals.error.connect(self._on_stt_error)
        self.stt_worker.start()

    def _on_stt_result(self, engine, text) -> None:
        """A real transcript *lands in* the input box - it never replaces it."""
        self._append_transcript(text)

    def _append_transcript(self, text) -> None:
        """Shared by the mic result and the multi-engine picker card.

        ``setPlainText`` wiped the whole box, so a stray click on the mic
        deleted a half-written message. Dictation has to behave like typing:
        append at the caret, with a space so words never fuse.
        """
        spoken = str(text or "").strip()
        if not spoken:
            return
        try:
            from PySide6.QtGui import QTextCursor
            edit = self.edit_input
            cursor = edit.textCursor()
            cursor.movePosition(QTextCursor.MoveOperation.End)
            existing = edit.toPlainText()
            if existing and not existing[-1].isspace():
                cursor.insertText(" ")
            cursor.insertText(spoken)
            edit.setTextCursor(cursor)
            resize = getattr(edit, "auto_resize", None)
            if callable(resize):
                resize()
        except RuntimeError:
            pass

    def _on_stt_error(self, err) -> None:
        """A transcription *failure* is never allowed to look like speech."""
        msg = str(err or "")
        engine = self.settings.get("voice_stt_engine", "")
        gap = stt_missing_key(engine, self.settings)
        if gap is not None and ("key" in msg.lower() or msg.startswith("❌")):
            self.show_toast(f"🎙 {gap[0]} needs an API key to hear you",
                            icon="🔑")
            self.prompt_stt_api_key(engine, gap[0], gap[1])
            return
        self.show_toast(f"🎙 {msg}", icon="⚠️")

    # ── STT API key prompt ───────────────────────────────────────────────
    def build_stt_key_dialog(self, engine, provider, hint=""):
        """Build (do not show) the speech-engine key prompt.

        Split from :meth:`prompt_stt_api_key` so it can be driven without a
        blocking modal loop - and so "the user closes it" stays a first-class
        answer: the engine stays selected, the app carries on, and the next
        mic click asks again.
        """
        from PySide6.QtWidgets import (QDialog, QHBoxLayout, QLabel,
                                       QLineEdit, QPushButton, QVBoxLayout)
        dlg = QDialog(self)
        dlg.setWindowTitle(f"🔑 {provider} API key")
        dlg.setModal(True)
        dlg.setMinimumWidth(470)
        dlg.setStyleSheet("background:#120C22;")

        urls = {
            "Groq": "console.groq.com/keys",
            "Hugging Face": "huggingface.co/settings/tokens",
            "Custom (OpenAI)": "platform.openai.com/api-keys",
        }
        v = QVBoxLayout(dlg)
        v.setContentsMargins(22, 18, 22, 16)
        v.setSpacing(9)

        title = QLabel(f"<b>{provider}</b> is selected for speech input, but "
                       f"no key is saved - so Cel cannot hear anything.")
        title.setWordWrap(True)
        title.setStyleSheet("color:#F4F1FF; font-size:14px;")
        v.addWidget(title)

        sub = QLabel(f"Engine: {engine}   ·   key: {urls.get(str(provider), 'the provider dashboard')}")
        sub.setWordWrap(True)
        sub.setStyleSheet("color:rgba(233,213,255,0.6); font-size:11px;")
        v.addWidget(sub)

        edit = QLineEdit()
        edit.setEchoMode(QLineEdit.EchoMode.Password)
        edit.setPlaceholderText(hint or "paste your key")
        edit.setText(str(self.settings.get("user_custom_keys", {}).get(provider, "") or ""))
        edit.setStyleSheet("""
            QLineEdit {
                background: rgba(22, 14, 38, 0.55); color: #F8F4FF;
                border: 1.5px solid rgba(147, 51, 234, 0.55);
                border-radius: 10px; padding: 9px 12px; font-size: 13px;
            }
            QLineEdit:focus { border: 2px solid #C084FC; }
        """)
        v.addWidget(edit)

        note = QLabel("The key stays on this machine and is only sent to that "
                      "provider. You can close this without one - pick another "
                      "engine instead (Local or Google need no key).")
        note.setWordWrap(True)
        note.setStyleSheet("color:rgba(167,243,208,0.75); font-size:11px;")
        v.addWidget(note)

        row = QHBoxLayout()
        row.setSpacing(8)
        skip = QPushButton("Not now")
        skip.setCursor(Qt.PointingHandCursor)
        skip.setToolTip("Close without a key. Cel keeps this engine selected.")
        skip.setStyleSheet(
            "QPushButton{background:rgba(255,255,255,0.07);color:#E9D5FF;"
            "border:1px solid rgba(192,132,252,0.35);border-radius:10px;"
            "padding:8px 16px;font-size:12px;font-weight:600;}"
            "QPushButton:hover{background:rgba(147,51,234,0.35);}")
        save = QPushButton("💾 Save key")
        save.setCursor(Qt.PointingHandCursor)
        save.setDefault(True)
        save.setStyleSheet(
            "QPushButton{background:rgba(16,185,129,0.55);color:#ECFDF5;"
            "border:1px solid #34D399;border-radius:10px;padding:8px 18px;"
            "font-size:12px;font-weight:700;}"
            "QPushButton:hover{background:rgba(16,185,129,0.8);}")

        def _accept() -> None:
            key = edit.text().strip()
            if key:
                self.settings.setdefault("user_custom_keys", {})[provider] = key
                save_json(F_SETTINGS, self.settings)
                self.show_toast(f"🔑 {provider} key saved - Cel can hear you",
                                icon="✅")
            dlg.accept()

        save.clicked.connect(_accept)
        skip.clicked.connect(dlg.reject)
        edit.returnPressed.connect(_accept)
        row.addWidget(skip)
        row.addStretch(1)
        row.addWidget(save)
        v.addLayout(row)
        return dlg, edit

    def prompt_stt_api_key(self, engine, provider, hint=""):
        """Ask for the selected speech engine's key.

        Non-modal on purpose. The gap is usually discovered *inside* a Live
        call's signal handler, and a blocking ``exec()`` there would freeze the
        very UI that has to explain it. Closing the box without a key is a
        legitimate answer: the engine stays selected and the next mic click
        asks again.
        """
        try:
            existing = getattr(self, "_stt_key_dialog", None)
            if existing is not None and existing.isVisible():
                existing.raise_()
                return ""
            dlg, _edit = self.build_stt_key_dialog(engine, provider, hint)
            dlg.setModal(False)
            dlg.setWindowModality(Qt.WindowModality.NonModal)
            self._stt_key_dialog = dlg      # keep a reference; Qt won't own it
            dlg.finished.connect(lambda *_a: setattr(
                self, "_stt_key_dialog", None))
            dlg.show()
            dlg.raise_()
        except Exception:
            pass
        return ""

    def _live_stt_key_required(self, engine, provider) -> None:
        """Live Mode is deaf - say so and offer the key right there."""
        hint = stt_key_hint(engine)
        self.show_toast(f"🎙 {provider} has no API key - Cel can't hear you yet",
                        icon="🔑", duration=4200)
        try:
            self.prompt_stt_api_key(str(engine), str(provider), hint)
        except Exception:
            pass

    def _sync_worker_buttons(self):
        """Watchdog: mirror worker.isRunning() onto Stop/Send; force-finalize orphans."""
        running = bool(getattr(self, "worker", None) and self.worker and self.worker.isRunning())
        model_loading = bool(getattr(self, "_model_loading", False) or (getattr(self, "_kokoro_preload_thread", None) and self._kokoro_preload_thread.isRunning()))
        busy = running or model_loading or not getattr(self, "_generation_finished", True)
        if hasattr(self, "btn_live"):
            self.btn_live.setEnabled(not busy)
            self.btn_live.setVisible(not busy)
        if hasattr(self, "btn_send"):
            if running:
                self.btn_send.setIcon(QIcon(str(ASSETS_DIR / "icons" / "ui_stop.svg")))
                self.btn_send.setIconSize(QSize(16, 16))
                self.btn_send.setStyleSheet("""
                    QPushButton {
                        background: qlineargradient(x1:0, y1:0, x2:1, y2:1, stop:0 #EF4444, stop:1 #DC2626);
                        border: 1.5px solid #F87171; border-radius: 19px; color: white;
                    }
                    QPushButton:hover { background: #DC2626; }
                """)
                self.btn_send.setToolTip("Stop response generation 🛑")
            else:
                self.btn_send.setIcon(QIcon(str(ASSETS_DIR / "icons" / "ui_send.svg")))
                self.btn_send.setIconSize(QSize(18, 18))
                self.btn_send.setStyleSheet("""
                    QPushButton {
                        background: qlineargradient(x1:0, y1:0, x2:1, y2:1, stop:0 #8A2BE2, stop:1 #C084FC);
                        border: 1.5px solid #E879F9; border-radius: 19px; font-size: 15px; color: white;
                    }
                    QPushButton:hover { background: #A855F7; }
                """)
                self.btn_send.setToolTip("Send message")
        if running:
            self._orphan_ticks = 0
            return
        # Worker dead but stream bubble never finalized → stuck "thinking" forever
        bub = getattr(self, "active_stream_bubble", None)
        has_stuck_cards = any(len(c) > 0 for c in getattr(self, "_active_agent_cards", {}).values())
        if (bub is not None or has_stuck_cards) and not getattr(self, "_generation_finished", True):
            self._orphan_ticks += 1
            if self._orphan_ticks >= 5:  # ~1.75s grace so on_done can win the race
                self._force_finalize_orphan()
            return
        self._orphan_ticks = 0
        if self.btn_stop.isVisible() and getattr(self, "_generation_finished", True):
            self.btn_stop.setVisible(False)
            if hasattr(self, "btn_send"):
                self.btn_send.setVisible(True)

    def _force_finalize_orphan(self):
        """Finalize a stream whose worker died without done/error (crash / silent exit)."""
        if hasattr(self, "_typing_timer") and self._typing_timer.isActive():
            self._typing_timer.stop()
            
        if hasattr(self, "_active_agent_cards"):
            for cards in self._active_agent_cards.values():
                for card in cards:
                    if hasattr(card, "set_result"):
                        card.set_result("Worker terminated unexpectedly.", is_error=True)
            self._active_agent_cards.clear()
            
        self._stream_buffer = self._stream_buffer or self._displayed_text or "*(connection interrupted)*"
        self._displayed_text = self._stream_buffer
        self._generation_finished = True
        self._pending_reply = self._stream_buffer
        self._pending_sid = self.current_sid
        if not self._pending_meta:
            self._pending_meta = {
                "turn_tokens": max(1, len(self._stream_buffer) // 4),
                "think_time": 0.5,
                "model": self.settings.get("selected_model", ""),
                "time": datetime.now().strftime("%H:%M"),
            }
        # Orphan never hit on_done - apply token count here (finalize only refreshes label)
        self.total_tokens += int(self._pending_meta.get("turn_tokens", 0) or 0)
        if hasattr(self, "lbl_token_count"):
            self.lbl_token_count.setText(f"⚬ {self.total_tokens:,} tokens")
        try:
            self._finalize_stream_response()
        except Exception:
            pass
        self.worker = None
        self._orphan_ticks = 0
        self._stop_btn_locked = False
        if hasattr(self, "btn_stop"):
            self.btn_stop.setVisible(False)
        if hasattr(self, "btn_send"):
            self.btn_send.setVisible(True)

    @staticmethod
    def _stop_worker_gracefully(worker, *, name="worker") -> bool:
        """Cooperative stop with a staged grace - terminate() is the last resort.

        QThread.terminate() inside llama.cpp native sampling corrupts the GGML
        heap and segfaults a *later* turn. Slow GGUF legitimately exceeds a
        2 s stop grace between tokens, so wait in stages (2 s + 3 s + 5 s)
        before ever terminating. True = thread gone.
        """
        try:
            if worker is None or not worker.isRunning():
                return True
        except RuntimeError:
            return True
        try:
            if hasattr(worker, "request_stop"):
                worker.request_stop()
            else:
                worker.quit()
        except RuntimeError:
            return True
        for ms in (2000, 3000, 5000):
            try:
                if worker.wait(ms):
                    return True
            except RuntimeError:
                return True
        try:
            dev_log(f"[DEV] {name} ignored cooperative stop - terminating")
        except Exception:
            pass
        try:
            worker.terminate()
            return bool(worker.wait(1000))
        except RuntimeError:
            return True
        except Exception:
            return False

    def stop_generation(self):
        """Force-stop generation immediately: sever signals, close network stream, kill tool subprocesses, and unlock UI."""
        self._stop_btn_locked = True
        self._generation_finished = True
        self._orphan_ticks = 0

        # 1. Stop typing timer FIRST so no buffered characters keep typing
        if hasattr(self, "_typing_timer") and self._typing_timer.isActive():
            self._typing_timer.stop()

        # 2. Detach & sever the active worker immediately
        w = getattr(self, "worker", None)
        self.worker = None
        if w is not None:
            for sig_name in ("delta", "done", "error", "status", "tool_call", "tool_result", "tool_diff"):
                sig = getattr(getattr(w, "signals", None), sig_name, None)
                if sig is not None:
                    try:
                        sig.disconnect()
                    except Exception:
                        pass
            try:
                w.request_stop()
            except Exception:
                pass
            # Park dying worker so Python GC doesn't collect a running QThread
            if not hasattr(self, "_retired_workers"):
                self._retired_workers = set()
            self._retired_workers.add(w)
            try:
                w.finished.connect(lambda _w=w: self._retired_workers.discard(_w))
            except Exception:
                pass
            # For cloud API workers (not local C++ GGUF), force-terminate if still alive after 600ms
            cur_m = str(self.settings.get("selected_model", "") or "")
            is_off = "Offline" in cur_m or self.models.get(cur_m) == "offline-model"
            if not is_off:
                def _reap_cloud(_w=w):
                    try:
                        if _w.isRunning():
                            _w.terminate()
                            _w.wait(200)
                    except Exception:
                        pass
                    self._retired_workers.discard(_w)
                QTimer.singleShot(600, _reap_cloud)

        # 3. Mark any running Agent tool cards as aborted
        if hasattr(self, "_active_agent_cards"):
            for cards in self._active_agent_cards.values():
                for card in cards:
                    if hasattr(card, "set_result"):
                        try:
                            card.set_result("🛑 Aborted by user.", is_error=True)
                        except Exception:
                            pass
            self._active_agent_cards.clear()

        # 4. Finalize the live stream bubble in-place with actual accumulated text
        partial = (getattr(self, "_displayed_text", "") or getattr(self, "_stream_buffer", "") or "").strip()
        abort_note = "\n\n🛑 **[SYSTEM: USER ABORTED TASK]**" if partial else "🛑 **[SYSTEM: USER ABORTED TASK]**"
        ghost_reply = partial + abort_note
        meta = {
            "turn_tokens": max(1, len(partial) // 4) if partial else 0,
            "think_time": 0.5,
            "model": self.settings.get("selected_model", ""),
            "time": datetime.now().strftime("%H:%M"),
        }

        stopped_bubble = getattr(self, "active_stream_bubble", None)
        self.active_stream_bubble = None
        if stopped_bubble is not None:
            try:
                stopped_bubble.content = ghost_reply
                stopped_bubble.meta = meta
                stopped_bubble.is_ghost = True
                stopped_bubble.update_stream_text(ghost_reply)
            except Exception:
                pass

        # 5. Persist aborted turn in session memory
        sid = getattr(self, "_pending_sid", None) or self.current_sid
        if hasattr(self, "_streaming_msg_idx") and self._streaming_msg_idx >= 0 and sid in self.sessions:
            ses = self.sessions[sid]
            if "memory" in ses and self._streaming_msg_idx < len(ses["memory"]):
                if getattr(self, "_turn_parts", None):
                    ses["memory"][self._streaming_msg_idx]["content"] = self._composed_turn_content(ghost_reply)
                else:
                    self._persist_stream_text(ghost_reply)
                ses["memory"][self._streaming_msg_idx].update(meta)
                ses["memory"][self._streaming_msg_idx]["is_ghost"] = True
                ses["last_active"] = datetime.now().strftime("%Y-%m-%d %H:%M")
                save_json(F_SESSIONS, self.sessions)

        self._turn_parts = []
        self._turn_agent_actions = []
        self._streaming_msg_idx = -1

        # 6. Restore UI buttons & status badge immediately
        if hasattr(self, "btn_stop"):
            self.btn_stop.setVisible(False)
        if hasattr(self, "btn_send"):
            self.btn_send.setVisible(True)
        self._sync_worker_buttons()
        if hasattr(self, "lbl_server_badge"):
            self.lbl_server_badge.setText("🛑 Task Aborted")
        self.update_all_bubble_geometries()
        if stopped_bubble is not None:
            self._schedule_bubble_settle(stopped_bubble)
        play_ui_sound("click", 0.5)
        self.show_toast("Task force-stopped immediately! 🛑", icon="🛑")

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

        # Finalize any completed stream FIRST so its bubble + agent_action tags
        # stay in chronological order instead of being deleted mid-turn.
        if getattr(self, "active_stream_bubble", None):
            worker_alive = bool(getattr(self, "worker", None) and self.worker and self.worker.isRunning())
            if not worker_alive:
                if not self._generation_finished:
                    self._stream_buffer = self._stream_buffer or self._displayed_text
                    self._generation_finished = True
                    self._pending_reply = self._stream_buffer
                    self._pending_sid = self.current_sid
                try:
                    self._finalize_stream_response()
                except Exception:
                    pass
            if self.active_stream_bubble:
                self._safe_delete(self.active_stream_bubble)
                self.active_stream_bubble = None

        # Prune temporary ghost bubble from stopped generation if one exists!
        self._safe_delete(self.ghost_bubble)
        self.ghost_bubble = None

        self.edit_input.clear()
        self.chat_substack.setCurrentIndex(1)
        self._stop_btn_locked = False
        self._orphan_ticks = 0

        ses = self.sessions.get(self.current_sid)
        if not ses:
            # Create session ONLY when user actually sends a message!
            # Store system prompt as FIRST memory entry (role="system") so it's sent once
            model_key = self.settings.get("selected_model", "")
            route = self.models.get(model_key)
            is_offline = "Offline" in model_key or route == "offline-model"
            sys_prompt = self._build_system_prompt(for_offline=is_offline)
            ses = {
                "title": "New Chat",
                "created": datetime.now().strftime("%Y-%m-%d %H:%M"),
                "last_active": datetime.now().strftime("%Y-%m-%d %H:%M"),
                "pinned": False,
                "memory": [{"role": "system", "content": sys_prompt}]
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

        attached_files_text = ""
        for att in files_data:
            f_name = att.get("name", "file")
            f_path = att.get("path", "unknown")
            f_content = att.get("content", "")
            line_count = f_content.count("\n") + 1 if f_content else 0
            char_count = len(f_content)
            attached_files_text += (
                f"\n\n[Attached File: {f_name} (Location: {f_path}, "
                f"Lines: {line_count}, Characters: {char_count})]\n"
                f"```{att.get('ext', '')}\n{f_content}\n```"
            )

        user_msg = {
            "role": "user",
            "content": text or "*(sent attachments)*",
            "time": datetime.now().strftime("%H:%M"),
        }
        if attached_files_text:
            user_msg["attached_files_text"] = attached_files_text
        if files_data:
            user_msg["attached_files"] = [
                {"name": a.get("name", "File"), "size_str": a.get("size_str", ""), "ext": a.get("ext", "")}
                for a in files_data
            ]
        if img_paths:
            user_msg["attached_images"] = list(img_paths)
        ses.setdefault("memory", []).append(user_msg)
        ses["last_active"] = datetime.now().strftime("%Y-%m-%d %H:%M")

        bubble = MessageBubbleNew(
            "user", text or "*(sent attachments)*", user_msg,
            glass_opacity=self.settings.get("glass_opacity", 0.72),
            attached_images=img_paths, attached_files=files_data, chat_app=self
        )
        bubble.memory_index = len(ses["memory"]) - 1
        self.chat_layout.insertWidget(self.chat_layout.count() - 1, bubble, 0, Qt.AlignmentFlag.AlignRight)
        self.update_all_bubble_geometries()
        self.scroll_bottom(force=True)

        self.btn_stop.setVisible(True)
        self.btn_send.setVisible(False)
        self._stream_buffer = ""
        self._displayed_text = ""
        self._turn_mood_applied = False
        self._generation_finished = False
        self._pending_meta = None
        self._pending_reply = ""
        self._pending_sid = self.current_sid
        self._chars_since_type_sound = 0
        self._turn_parts = []
        self._turn_agent_actions = []
        if hasattr(self, "_typing_timer") and self._typing_timer.isActive():
            self._typing_timer.stop()

        # Create assistant message in memory NOW (persistent, for crash recovery)
        # This gets updated in-place during streaming
        assistant_msg = {
            "role": "assistant", "content": "",
            "time": datetime.now().strftime("%H:%M"),
            "model": self.settings.get("selected_model", "")
        }
        ses["memory"].append(assistant_msg)
        self._streaming_msg_idx = len(ses["memory"]) - 1  # Index of the assistant message we're streaming

        # Create the persistent streaming bubble for this memory entry
        self.active_stream_bubble = MessageBubbleNew(
            "assistant", "", {"time": assistant_msg["time"], "model": assistant_msg["model"]},
            glass_opacity=self.settings.get("glass_opacity", 0.72), is_live=True, chat_app=self
        )
        self.active_stream_bubble.memory_index = self._streaming_msg_idx
        self.chat_layout.insertWidget(self.chat_layout.count() - 1, self.active_stream_bubble, 0, Qt.AlignmentFlag.AlignLeft)
        self.update_all_bubble_geometries()
        self.stream_accum = ""

        # Agent mode on → always AgentWorker with tools in context.
        # tool_choice=auto lets the model decide per-turn (Claude Code / Codex pattern);
        # regex pre-filtering caused false-negatives → fake tool output.
        agent_on = self.settings.get("agent_mode_enabled", False)
        if agent_on:
            self._start_agent_worker(text, attachments_to_send)
        else:
            if hasattr(self, "worker") and self.worker and self.worker.isRunning():
                self._stop_worker_gracefully(self.worker, name="GenerationWorker")
            _live_on = bool(getattr(self, "_live", None) is not None and self._live.active)
            _comp = getattr(self, "_companion", None)
            _pet_on = bool(self.settings.get("pet_mode_enabled", False) or (_comp is not None and _comp.visible))
            self.settings["_mood_contract_active"] = bool(_live_on or _pet_on)

            self.worker = GenerationWorker(
                self.current_sid, text, self.settings, self.sessions,
                self.models, self.providers, self.dev_memory, attachments_to_send,
                parent=self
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
            self._stop_worker_gracefully(self.worker, name="AgentWorker")

        ses = self.sessions.get(self.current_sid)
        messages = ses.get("memory", []) if ses else []
        
        live_on = bool(getattr(self, "_live", None) is not None and self._live.active)
        comp = getattr(self, "_companion", None)
        pet_on = bool(self.settings.get("pet_mode_enabled", False) or (comp is not None and comp.visible))
        self.settings["_mood_contract_active"] = bool(live_on or pet_on)

        # Convert messages to format expected by agent (including pasted snippets!)
        agent_messages = []
        for m in messages:
            content = m.get("content", "")
            content_clean = re.sub(r'<agent_action .*?>.*?</agent_action>', '', content, flags=re.DOTALL).strip()
            run_log = m.get("code_run_log", "")
            if m.get("role") == "assistant" and run_log:
                content_clean = f"{content_clean}\n\n{run_log}".strip()
            att_txt = m.get("attached_files_text", "")
            if m.get("role") == "user" and att_txt and att_txt not in content_clean:
                if content_clean == "*(sent attachments)*":
                    content_clean = f"Please inspect the attached snippet/file(s):{att_txt}"
                else:
                    content_clean = f"{content_clean}{att_txt}"
            agent_messages.append({"role": m["role"], "content": content_clean})
        
        self._active_agent_cards = {}  # tool_name -> list of pending cards
        self._turn_agent_actions = []   # Clear actions for fresh turn
        self._turn_parts = []           # Clear chronological segments for fresh turn
        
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
        self.worker.signals.tool_diff.connect(self._on_agent_tool_diff)
        # Track worker state to prevent race conditions
        self.worker.finished.connect(lambda: setattr(self, "_agent_worker_finished", True))
        self._agent_worker_finished = False
        self.worker.start()

    def _agent_actions_prefix(self):
        return "".join(self._turn_agent_actions or [])

    def _clean_agent_segment(self, text):
        """Strip tool-call markup / thinking from a committed text segment."""
        if not text:
            return ""
        clean = text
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
        clean = re.sub(r'\{\{\s*\w+\(.*?\)\s*\}\}', '', clean, flags=re.DOTALL)
        clean = re.sub(r'(?:FILECONTENT|FILE_CONTENT)\s*:\s*\{\{.*?\}\}', '', clean, flags=re.DOTALL | re.IGNORECASE)
        clean = re.sub(r'<respond>.*?</respond>', '', clean, flags=re.DOTALL | re.IGNORECASE)
        clean = re.sub(r'<agent_action.*?>.*?</agent_action>', '', clean, flags=re.DOTALL | re.IGNORECASE)
        # Thinking markers: closed blocks, orphan open-to-EOF, stray closes, emoji pairs
        clean = re.sub(r'<\x74hink>.*?</\x74hink>', '', clean, flags=re.DOTALL | re.IGNORECASE)
        clean = re.sub(r'<\x74hink>.*$', '', clean, flags=re.DOTALL | re.IGNORECASE)
        clean = re.sub(r'</\x74hink>', '', clean, flags=re.IGNORECASE)
        clean = re.sub(r'🤔.*?🤔', '', clean, flags=re.DOTALL)
        clean = re.sub(r'煋.*?煋', '', clean, flags=re.DOTALL)
        # Mood-contract line - metadata for the face engine, never displayed.
        clean = re.sub(r'(?im)^[ \t]*(?:\*\*|__)?mood(?:\*\*|__)?[ \t]*:.*$',
                       '', clean)
        return clean.strip()

    def _composed_turn_content(self, current_segment=""):
        """Chronological memory content: committed text segments + action tags + live tail."""
        parts = list(self._turn_parts or [])
        tail = current_segment or ""
        if tail:
            parts.append(tail)
        return "".join(parts)

    def _commit_stream_segment(self):
        """Freeze the live stream bubble as its own permanent segment; open a fresh one.

        Called when a tool_call arrives mid-stream so intermediate Cel text
        survives above its tool cards instead of being wiped by finalize.
        """
        bubble = getattr(self, "active_stream_bubble", None)
        if bubble is None:
            return
        # Flush ALL pending typed chars so the frozen segment is complete
        if hasattr(self, "_typing_timer") and self._typing_timer.isActive():
            self._typing_timer.stop()
        self._displayed_text = self._stream_buffer or self._displayed_text or ""
        raw = self._displayed_text
        from cellium.core.utils import split_think, split_mood_first, strip_inline_mood_display
        _prose, _thoughts = split_think(raw)
        cleaned = strip_inline_mood_display(split_mood_first(self._clean_agent_segment(_prose))[0])
        has_content = bool(cleaned or _thoughts)

        if has_content:
            try:
                bubble.content = raw
                bubble.meta = {
                    "time": bubble.meta.get("time") or datetime.now().strftime("%H:%M"),
                    "model": self.settings.get("selected_model", ""),
                }
                bubble.update_stream_text(raw)
                bubble.setVisible(True)
                bubble.memory_index = None  # frozen segment - not independently editable
                self._turn_parts.append(cleaned if cleaned.endswith("\n") else cleaned + "\n")
            except RuntimeError:
                self.active_stream_bubble = None
                bubble = None
        elif bubble is not None:
            # Empty (thinking-only) - keep it as the live bubble, just reset buffers
            self._stream_buffer = ""
            self._displayed_text = ""
            try:
                bubble.setVisible(True)
            except RuntimeError:
                self.active_stream_bubble = None
            return

        # Open a fresh stream bubble for post-tool text
        self._stream_buffer = ""
        self._displayed_text = ""
        idx = getattr(self, "_streaming_msg_idx", -1)
        meta = {
            "time": datetime.now().strftime("%H:%M"),
            "model": self.settings.get("selected_model", ""),
        }
        new_bubble = MessageBubbleNew(
            "assistant", "", meta,
            glass_opacity=self.settings.get("glass_opacity", 0.72), chat_app=self
        )
        if idx is not None and idx >= 0:
            new_bubble.memory_index = idx
        self.chat_layout.insertWidget(self.chat_layout.count() - 1, new_bubble, 0, Qt.AlignmentFlag.AlignLeft)
        self.active_stream_bubble = new_bubble

    def _persist_stream_text(self, text):
        """Write streaming text into memory without wiping prior segments / agent_action tags."""
        idx = getattr(self, "_streaming_msg_idx", -1)
        if idx is None or idx < 0:
            return
        sid = getattr(self, "_pending_sid", None) or self.current_sid
        ses = self.sessions.get(sid)
        if not ses or "memory" not in ses or idx >= len(ses["memory"]):
            return
        reply = text or ""
        if not self._turn_parts:
            if "<agent_action" in reply:
                ses["memory"][idx]["content"] = reply
            else:
                ses["memory"][idx]["content"] = self._agent_actions_prefix() + reply
        else:
            ses["memory"][idx]["content"] = self._composed_turn_content(reply)

    def _insert_agent_card_chronological(self, card):
        """Insert tool card immediately before the streaming bubble (or before stretch).

        Never use bare count-1 while the stream bubble is still in the layout  - 
        that parks cards after the response and scrambles date order.
        """
        card.setMaximumWidth(820)
        stream = getattr(self, "active_stream_bubble", None)
        idx = -1
        if stream is not None:
            try:
                idx = self.chat_layout.indexOf(stream)
            except RuntimeError:
                idx = -1
                self.active_stream_bubble = None
        if idx < 0:
            idx = max(0, self.chat_layout.count() - 1)
        self.chat_layout.insertWidget(idx, card, 0, Qt.AlignmentFlag.AlignLeft)

    def _ensure_stream_bubble_last(self):
        """Keep the live response bubble as the last non-stretch item (chronological)."""
        stream = getattr(self, "active_stream_bubble", None)
        if stream is None:
            return
        try:
            idx = self.chat_layout.indexOf(stream)
        except RuntimeError:
            self.active_stream_bubble = None
            return
        if idx < 0:
            return
        after_has_widget = False
        for i in range(idx + 1, self.chat_layout.count()):
            w = self.chat_layout.itemAt(i).widget()
            if w is not None:
                after_has_widget = True
                break
        if after_has_widget:
            self.chat_layout.removeWidget(stream)
            self.chat_layout.insertWidget(self.chat_layout.count() - 1, stream, 0, Qt.AlignmentFlag.AlignLeft)

    def _on_agent_tool_call(self, tool_name, args):
        """Handle agent tool call - only render in layout if viewing the generating chat!"""
        if getattr(self, "_pending_sid", None) and self.current_sid != self._pending_sid:
            return
        self.show_toast(f"🤖 Agent executing {tool_name}...", icon="🔧")

        # Split: freeze any Cel prose typed so far into its OWN bubble above the card
        self._commit_stream_segment()

        # If the active stream bubble is currently empty (just thinking), hide it while tool runs
        if hasattr(self, "active_stream_bubble") and self.active_stream_bubble:
            try:
                if not self.active_stream_bubble.content:
                    self.active_stream_bubble.setVisible(False)
            except RuntimeError:
                self.active_stream_bubble = None

        # Chronological insert: card goes BEFORE the stream bubble / before stretch
        card = make_agent_tool_widget(tool_name, args, parent=self.chat_content)
        self._insert_agent_card_chronological(card)
        # FIFO stack - same tool can run multiple times in one turn
        self._active_agent_cards.setdefault(tool_name, []).append(card)
        # Diff arrives via tool_diff signal just before tool_result (queued order preserved)
        self._pending_tool_diff = None

        self.update_all_bubble_geometries()
        self.scroll_bottom(force=True)

    def _on_agent_tool_diff(self, path, diff):
        """Stash unified diff for the card about to receive its tool_result."""
        self._pending_tool_diff = diff or None

    def _on_agent_tool_result(self, tool_name, result):
        """Handle agent tool result - update standalone card live & show stream bubble!"""
        stack = self._active_agent_cards.get(tool_name) or []
        card = stack.pop(0) if stack else None
        pending_diff = getattr(self, "_pending_tool_diff", None)
        self._pending_tool_diff = None
        if card:
            # Live upgrade: glass card → colored EditDiffCard once the diff arrives
            if pending_diff and type(card).__name__ == "AgentToolCard" and tool_name in ("replace_file_content", "file_write", "write_file"):
                try:
                    layout = self.chat_layout
                    pos = layout.indexOf(card)
                    new_card = EditDiffCard(tool_name, card.args, result_text=result, diff_text=pending_diff, parent=self.chat_content)
                    new_card.set_result(result, diff=pending_diff)
                    if pos >= 0:
                        layout.removeWidget(card)
                        card.deleteLater()
                        layout.insertWidget(pos, new_card, 0, Qt.AlignmentFlag.AlignLeft)
                    else:
                        self._insert_agent_card_chronological(new_card)
                    stack = self._active_agent_cards.get(tool_name)
                    # card already popped; stack empty means this was the live card
                    card = new_card
                except (RuntimeError, Exception):
                    pass
            try:
                card.set_result(result, diff=pending_diff)
            except (RuntimeError, Exception):
                pass

        # Re-display stream bubble and keep it last (after all cards for this turn)
        if hasattr(self, "active_stream_bubble") and self.active_stream_bubble:
            try:
                self.active_stream_bubble.setVisible(True)
                self._ensure_stream_bubble_last()
            except RuntimeError:
                self.active_stream_bubble = None

        # Format action into XML history tag for session persistence
        args_str = json.dumps(card.args) if card else "{}"
        status_str = "completed" if "Error" not in result[:30] else "failed"
        diff_attr = f' diff="{html.escape(pending_diff)}"' if pending_diff else ""
        action_tag = f'<agent_action tool="{tool_name}" args="{html.escape(args_str)}" status="{status_str}"{diff_attr}>{html.escape(result)}</agent_action>'
        self._turn_agent_actions.append(action_tag)
        self._turn_parts.append(action_tag)

        # Persist IMMEDIATELY so flush/stop/reload never drop tool history
        self._persist_stream_text(self._displayed_text or self._stream_buffer or "")

        if getattr(self, "_pending_sid", None) and self.current_sid != self._pending_sid:
            return
        self.update_all_bubble_geometries()
        self.scroll_bottom(force=True)
        self.show_toast(f"✓ {tool_name} completed!", icon="✨")

    def _on_worker_status(self, s):
        self._last_worker_status = s
        if getattr(self, "_pending_sid", None) and self.current_sid != self._pending_sid:
            return
        self.lbl_server_badge.setText(s)
        if hasattr(self, "active_stream_bubble") and self.active_stream_bubble:
            try:
                self.active_stream_bubble.set_thinking_status(s)
            except RuntimeError:
                self.active_stream_bubble = None

    def _maybe_apply_early_mood(self) -> None:
        """First-line mood → face reacts mid-stream, not at the end.

        Slow offline models take seconds per reply; the mood contract puts
        the key on line one precisely so the companion can wear it while the
        rest is still generating. Once per turn; the on_done react stays the
        authority for the final face.
        """
        if getattr(self, "_turn_mood_applied", False):
            return
        _clean, _mood = None, None
        try:
            from cellium.ui.live.live_mode import extract_mood
            _clean, _mood = extract_mood(self._stream_buffer or "")
        except Exception:
            _mood = None

        # Heuristic fallback if model didn't emit a mood tag within the first ~40 chars
        buf = self._stream_buffer or ""
        if not _mood and len(buf) > 35:
            low = buf[:120].lower()
            if any(k in low for k in ("haha", "lol", "yay", "happy", "great", "love", "awesome", "cute")):
                _mood = "happy"
            elif any(k in low for k in ("sorry", "sad", "unfortunate", "cry", "pout", "sigh")):
                _mood = "sad"
            elif any(k in low for k in ("hmm", "think", "let's see", "wonder", "ponder", "analyze")):
                _mood = "thinking"
            elif any(k in low for k in ("what?", "whoa", "omg", "shock", "gasp", "no way")):
                _mood = "surprised"
            elif any(k in low for k in ("grr", "angry", "hate", "mad", "annoy")):
                _mood = "angry"
            elif any(k in low for k in ("blush", "flirt", "hehe", "owo", "uwu", "darling", "babe")):
                _mood = "blush"
            else:
                _mood = "talk"

        if not _mood:
            return
        self._turn_mood_applied = True
        try:
            comp = getattr(self, "_companion", None)
            # React silently: respond_to would ALSO speak the partial reply
            # through the pet's own caption bubble.
            if comp is not None and comp.visible:
                comp.react((_mood.split(",")[0] or "idle").strip() or "idle")
        except Exception:
            pass

    def on_delta(self, sid, token):
        if getattr(self, "_stop_btn_locked", False) or getattr(self, "_generation_finished", False):
            return
        if not token:
            return
        if sid != self.current_sid:
            if sid == getattr(self, "_pending_sid", None):
                self._stream_buffer = getattr(self, "_stream_buffer", "") + token
                self._displayed_text = self._stream_buffer
                self._persist_stream_text(self._displayed_text)
            return

        # A live call must *show* the reply while it is being written. With a
        # slow local model the caption stayed blank for the whole generation
        # and then dropped the finished text in at once.
        live = getattr(self, "_live", None)
        if live is not None and getattr(live, "active", False):
            try:
                live.stream_delta(token)
            except Exception:
                pass

        streaming_mode = self.settings.get("streaming_mode", "Letter-by-Letter")
        if streaming_mode == "Word-by-Word":
            self._stream_buffer += token
            self._displayed_text = self._stream_buffer
            if getattr(self, "active_stream_bubble", None):
                try:
                    self.active_stream_bubble.update_stream_text(self._displayed_text)
                except RuntimeError:
                    self.active_stream_bubble = None
            self._maybe_apply_early_mood()
            # Typing sound based on user preference - but never under her
            # spoken voice: on a live call the melody would play behind
            # every word she says.
            if not self.settings.get("typing_sound_enabled", True):
                return
            if self._live_voice_speaks():
                return
            mode = self.settings.get("typing_sound_mode", "Normal (UI clicks)")
            if mode == "Normal (UI clicks)":
                play_ui_sound("type", 0.25)
            elif mode == "Cel Melodi (Musical chirps)":
                play_animalese_chirp(
                    seed_char=token[0] if token else "a",
                    enabled=self.settings.get("animalese_voice", True),
                    variant=self.settings.get("ac_voice_variant", "Classic AC"),
                )
            return

        # Letter-by-Letter smooth streaming
        self._stream_buffer += token
        if not hasattr(self, "_typing_timer"):
            self._typing_timer = QTimer(self)
            self._typing_timer.timeout.connect(self._flush_typing_buffer)

        if not self._typing_timer.isActive():
            speed_setting = self.settings.get("text_speed", "Normal")
            speed_map = {"Slow": 22, "Normal": 16, "Fast": 12, "Instant": 1}
            # "Animate her typing" off = the reply appears as fast as the model
            # produces it. The timer still runs (so the finalise path is shared)
            # but at the Instant cadence, which dumps the whole buffer at once.
            if not self.settings.get("typing_animation", True):
                speed_setting = "Instant"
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
            self._maybe_apply_early_mood()

            # Persist to memory for crash recovery (update in-place) - keep agent tags
            if hasattr(self, "_streaming_msg_idx") and self._streaming_msg_idx >= 0:
                self._persist_stream_text(self._displayed_text)

            # Typing Sound every 3-4 letters based on user preference
            if self._live_voice_speaks():
                # Her voice owns the call - the melody stays out of it.
                self._chars_since_type_sound = 0
            elif not self.settings.get("typing_sound_enabled", True):
                self._chars_since_type_sound = 0
                step = len(added_chars) if curr_len < total_buffered else step
            mode = self.settings.get("typing_sound_mode", "Normal (UI clicks)")
            if mode != "None (Silent)":
                self._chars_since_type_sound = getattr(self, "_chars_since_type_sound", 0) + len(added_chars)
                if self._chars_since_type_sound >= 3:
                    self._chars_since_type_sound = 0
                    if mode == "Normal (UI clicks)":
                        play_ui_sound("type", 0.25)
                    elif mode == "Cel Melodi (Musical chirps)":
                        play_animalese_chirp(
                            seed_char=added_chars[0],
                            enabled=self.settings.get("animalese_voice", True),
                            variant=self.settings.get("ac_voice_variant", "Classic AC"),
                        )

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
        # Repaint viewport and wallpaper to permanently prevent ghosting/tearing
        if hasattr(self, "chat_scroll") and self.chat_scroll:
            self.chat_scroll.viewport().update()
        if hasattr(self, "wallpaper_surface") and self.wallpaper_surface:
            self.wallpaper_surface.update()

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
        # The mood contract: pull `mood: <key>` off the reply before anything
        # sees it - the face gets the key; the bubble and TTS never see it.
        # Multi-mood playback (Bug 38): collect EVERY directive first, in
        # order - extract_mood below strips them all from the reply.
        try:
            from cellium.core.utils import split_moods_all
            _all_moods = split_moods_all(reply)
        except Exception:
            _all_moods = []
        try:
            from cellium.ui.live.live_mode import extract_mood
            reply, reply_mood = extract_mood(reply)
        except Exception:
            reply_mood = None
        # Let the desktop companion react to the finished reply.
        self.companion_react(reply, mood=reply_mood)
        # ...then walk her face through the rest of the moods in sequence.
        try:
            comp = getattr(self, "_companion", None)
            if len(_all_moods) > 1 and comp is not None and comp.visible:
                comp.play_mood_sequence(_all_moods)
        except Exception:
            pass
        # If Live Mode is up, speak the reply and animate her mouth.
        try:
            if getattr(self._live, "active", False):
                self._live.speak(reply, mood=reply_mood)
                # …and actually *say* it on the call with the call's voice.
                self._live_speak_reply(reply)
        except Exception:
            pass
        # Mini-live (floating pet) owns no stage - speak here instead.
        try:
            if getattr(self, "_mini_active", False):
                self._mini_speak_reply(reply)
        except Exception:
            pass
        self._pending_meta = {
            "turn_tokens": tokens,
            "think_time": think_time,
            "model": self.settings.get("selected_model", ""),
            "time": datetime.now().strftime("%H:%M")
        }
        self._record_analytics(reply, self._pending_meta)
        # NOTE: self.worker set to None AFTER all stop/done logic to prevent races

        # Update total token count
        self.total_tokens += tokens
        if hasattr(self, "lbl_token_count"):
            self.lbl_token_count.setText(f"⚬ {self.total_tokens:,} tokens")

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
            
            ghost_reply = self._displayed_text or ""
            if ghost_reply and not ghost_reply.endswith("[SYSTEM: USER ABORTED TASK]"):
                ghost_reply += "\n\n[SYSTEM: USER ABORTED TASK]"
            elif not ghost_reply:
                ghost_reply = "[SYSTEM: USER ABORTED TASK]"
            meta = {
                "turn_tokens": max(1, len(ghost_reply) // 4),
                "think_time": 0.5,
                "model": self.settings.get("selected_model", ""),
                "time": datetime.now().strftime("%H:%M")
            }
            
            # Update existing bubble in place as ghost (current segment only  - 
            # frozen segment bubbles above are already permanent)
            stopped_bubble = None
            if hasattr(self, "active_stream_bubble") and self.active_stream_bubble:
                stopped_bubble = self.active_stream_bubble
                try:
                    self.active_stream_bubble.content = ghost_reply
                    self.active_stream_bubble.meta = meta
                    self.active_stream_bubble.is_ghost = True
                    self.active_stream_bubble.update_stream_text(ghost_reply)
                except RuntimeError:
                    pass
                self.active_stream_bubble = None
            
            # Persist FULL turn (committed segments + action tags + ghost tail)
            if hasattr(self, "_streaming_msg_idx") and self._streaming_msg_idx >= 0:
                if sid in self.sessions:
                    ses = self.sessions[sid]
                    if "memory" in ses and self._streaming_msg_idx < len(ses["memory"]):
                        if self._turn_parts:
                            ses["memory"][self._streaming_msg_idx]["content"] = self._composed_turn_content(ghost_reply)
                        else:
                            self._persist_stream_text(ghost_reply)
                        ses["memory"][self._streaming_msg_idx].update(meta)
                        ses["memory"][self._streaming_msg_idx]["is_ghost"] = True
                        ses["last_active"] = datetime.now().strftime("%Y-%m-%d %H:%M")
                        save_json(F_SESSIONS, self.sessions)
            
            self._turn_parts = []
            self._turn_agent_actions = []
            self._streaming_msg_idx = -1
            self.update_all_bubble_geometries()
            self._schedule_bubble_settle(stopped_bubble)
            self.ghost_bubble = None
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
        # Prefer the LIVE typed segment (full buffer) over worker's final-only reply  - 
        # wiping to _pending_reply is what deleted intermediate Cel text.
        from cellium.core.utils import split_mood_first, strip_inline_mood_display, strip_tool_markers
        raw_live = self._displayed_text or self._stream_buffer or ""
        live = strip_inline_mood_display(split_mood_first(strip_tool_markers(raw_live))[0])
        worker_final = strip_inline_mood_display(
            split_mood_first(strip_tool_markers(getattr(self, "_pending_reply", "") or ""))[0]
        )
        if live and worker_final and worker_final not in live:
            # Summary-only path (no deltas) or cleaned mismatch: keep the longer text
            segment = worker_final if len(worker_final) > len(live) else live
        else:
            segment = live or worker_final
        reply = segment
        meta = getattr(self, "_pending_meta", None) or {
            "turn_tokens": max(1, len(reply) // 4),
            "think_time": 0.5,
            "model": self.settings.get("selected_model", ""),
            "time": datetime.now().strftime("%H:%M")
        }
        sid = getattr(self, "_pending_sid", self.current_sid)
        # Session-scoped finalize: memory always lands on the turn's own sid,
        # but VISIBLE bubble work must only touch the layout when the user is
        # actually looking at that chat - otherwise a background finish paints
        # thinking bubbles and scroll jumps into the wrong conversation.
        _visible_here = (sid == getattr(self, "current_sid", sid))

        # ── AGENT MODE: Standalone cards already live in chat_layout! ──────
        # (preserved_cards logic kept for compatibility)
        preserved_cards = []

        # Use the EXISTING active_stream_bubble - just update it in place!
        # (Only when this finish belongs to the chat on screen - a background
        # session's bubble was already persisted by switch_session.)
        if _visible_here and hasattr(self, "active_stream_bubble") and self.active_stream_bubble:
            try:
                # Update the bubble content and meta
                self.active_stream_bubble.content = reply
                self.active_stream_bubble.meta = meta
                if hasattr(self.active_stream_bubble, "finalize_stream"):
                    self.active_stream_bubble.finalize_stream(reply)
                else:
                    self.active_stream_bubble.update_stream_text(reply)
                self.active_stream_bubble.setVisible(True)
                self._ensure_stream_bubble_last()
            except RuntimeError:
                pass
            bubble_idx = self.chat_layout.indexOf(self.active_stream_bubble)
            final_bubble = self.active_stream_bubble
            self.active_stream_bubble = None
        else:
            bubble_idx = -1
            final_bubble = None

        # Persist FULL turn: committed segments + action tags + final segment
        if hasattr(self, "_streaming_msg_idx") and self._streaming_msg_idx >= 0:
            if sid in self.sessions:
                ses = self.sessions[sid]
                if "memory" in ses and self._streaming_msg_idx < len(ses["memory"]):
                    clean_seg = self._clean_agent_segment(reply)
                    if self._turn_parts:
                        final_content = self._composed_turn_content(clean_seg)
                    elif "<agent_action" in (reply or ""):
                        final_content = reply
                    else:
                        final_content = self._agent_actions_prefix() + (reply or "")
                    self._turn_agent_actions = []
                    self._turn_parts = []
                    ses["memory"][self._streaming_msg_idx]["content"] = final_content
                    # Add meta to the memory entry
                    ses["memory"][self._streaming_msg_idx].update(meta)
                    ses["last_active"] = datetime.now().strftime("%Y-%m-%d %H:%M")
                    save_json(F_SESSIONS, self.sessions)

        self._streaming_msg_idx = -1

        # Token count already applied in on_done - only refresh the label here
        # (orphan path applies its own count before calling finalize)
        if hasattr(self, "lbl_token_count"):
            self.lbl_token_count.setText(f"⚬ {self.total_tokens:,} tokens")

        self.update_all_bubble_geometries()
        self.scroll_bottom(force=False)
        self._schedule_bubble_settle(final_bubble)
        play_ui_sound("recv", 0.5)

        # ── DRAIN MESSAGE QUEUE: Auto-send next queued message if any ──
        if hasattr(self, "_message_queue") and self._message_queue:
            next_text, next_attachments = self._message_queue.pop(0)
            remaining = len(self._message_queue)
            self.show_toast(f"Sending queued message...{f' ({remaining} remaining)' if remaining else ''}", icon="📬")
            self.pending_attachments = next_attachments
            self.edit_input.setPlainText(next_text)
            QTimer.singleShot(300, self.send_message)
            if len(ses.get("memory", [])) >= 4 and ses.get("title", "").strip() in ("New Chat", "New Chat ✨", ""):
                self._auto_generate_title(sid)
            self.refresh_history_list()
        tokens = meta.get("turn_tokens", 0)
        think_time = meta.get("think_time", 0.0)
        self.show_toast(f"Cel replied! ({tokens:,} tokens in {think_time}s) 💖", icon="✓")

    def update_all_bubble_geometries(self):
        if not hasattr(self, "chat_scroll") or not hasattr(self, "chat_layout"):
            return
        z = getattr(self, "zoom_level", 1.0)
        body_px = max(
            9,
            int(round(self.BUBBLE_BASE_FONT_PX * z * self.font_scale_factor())),
        )
        app_font = self.font()
        is_zoomed = abs(z - 1.0) > 1e-6
        for i in range(self.chat_layout.count()):
            item = self.chat_layout.itemAt(i)
            w = item.widget() if item else None
            if w is None:
                continue
            try:
                if is_zoomed or getattr(w, "_was_ss_zoomed", False):
                    self._apply_stylesheet_zoom(w)
                    w._was_ss_zoomed = is_zoomed
                for target in [w] + w.findChildren(QWidget):
                    if hasattr(target, "set_font_scale"):
                        if getattr(target, "font_size", None) != body_px:
                            target.set_font_scale(body_px)
                    elif target.font().pointSizeF() != app_font.pointSizeF():
                        target.setFont(app_font)
            except RuntimeError:
                pass
        vp_w = self.chat_scroll.viewport().width()
        if vp_w < 240:
            # Bug #3 & #8: Right after flipping chat_substack from welcome_widget (0)
            # to chat_scroll (1), viewport().width() is still 100px until the next
            # event-loop tick! Use the real container width so turn #1 is never squished.
            stack_w = self.central_stack.width() if hasattr(self, "central_stack") else 0
            vp_w = max(vp_w, stack_w - 24, self.width() - 280, 640)
        max_cap = int(840 * max(1.0, z * 0.92))
        max_target = min(max_cap, max(260, int(vp_w * 0.82)))
        for i in range(self.chat_layout.count()):
            item = self.chat_layout.itemAt(i)
            w = item.widget() if item else None
            if w and isinstance(w, MessageBubbleNew):
                w.update_dynamic_width(max_target)
        cc = getattr(self, "chat_content", None)
        if cc is not None and hasattr(cc, "refresh_rail"):
            cc.refresh_rail()

    def _schedule_bubble_settle(self, bubble):
        """Gentle post-stream re-measure: delayed passes fix geometry the same-frame pass misses (fast replies, expand reflow)."""
        if bubble is None:
            return
        for delay in (25, 110, 350):
            QTimer.singleShot(delay, lambda b=bubble: self._settle_bubble_now(b))

    def _settle_bubble_now(self, bubble):
        try:
            if bubble is None:
                return
            z = getattr(self, "zoom_level", 1.0)
            vp_w = self.chat_scroll.viewport().width() if hasattr(self, "chat_scroll") else 0
            if vp_w < 240:
                stack_w = self.central_stack.width() if hasattr(self, "central_stack") else 0
                vp_w = max(vp_w, stack_w - 24, self.width() - 280, 640)
            max_cap = int(840 * max(1.0, z * 0.92))
            max_target = min(max_cap, max(260, int(vp_w * 0.82)))
            bubble.update_dynamic_width(max_target)
            cc = getattr(self, "chat_content", None)
            if cc is not None and hasattr(cc, "refresh_rail"):
                cc.refresh_rail()
            self.scroll_bottom(force=False)
        except RuntimeError:
            pass

    def _animate_bubble_height(self, bubble, target):
        try:
            from PySide6.QtCore import QPropertyAnimation, QEasingCurve, QAbstractAnimation
            bubble.setMaximumHeight(16777215)
            anim = QPropertyAnimation(bubble, b"minimumHeight", bubble)
            anim.setDuration(160)
            anim.setStartValue(bubble.height())
            anim.setEndValue(int(target))
            anim.setEasingCurve(QEasingCurve.Type.OutCubic)

            def _finish():
                try:
                    bubble.setFixedHeight(int(target))
                except RuntimeError:
                    pass
            anim.finished.connect(_finish)
            anim.start(QAbstractAnimation.DeletionPolicy.DeleteWhenStopped)
            bubble._settle_anim = anim
        except Exception:
            try:
                bubble.setFixedHeight(int(target))
            except Exception:
                pass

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
        worker.finished.connect(worker.deleteLater)
        worker.signals.finished.connect(self._on_ai_rename_finished)
        worker.signals.error.connect(lambda err: dev_log(f"AI rename error: {err}"))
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
        worker.finished.connect(worker.deleteLater)
        worker.signals.finished.connect(lambda s, t: self._on_auto_title_finished(s, t))
        worker.signals.error.connect(lambda err: dev_log(f"AI auto-title error: {err}"))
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

    def _memory_index_for_bubble(self, bubble_widget):
        """Resolve a bubble to its session-memory index."""
        ses = self.sessions.get(self.current_sid)
        if not ses or "memory" not in ses or bubble_widget is None:
            return None
        mem = ses["memory"]
        role = getattr(bubble_widget, "role", None)
        content = (getattr(bubble_widget, "content", "") or "").strip()

        idx = getattr(bubble_widget, "memory_index", None)
        if idx is not None and 0 <= idx < len(mem):
            entry = mem[idx]
            if entry.get("role") == role:
                return idx

        from cellium.core.utils import clean_chat_display
        for i in range(len(mem) - 1, -1, -1):
            if mem[i].get("role") != role:
                continue
            mc = (mem[i].get("content", "") or "").strip()
            if mc == content or clean_chat_display(mc) == clean_chat_display(content):
                return i
        return None

    def truncate_chat_with_undo(self, bubble_widget):
        idx = self.chat_layout.indexOf(bubble_widget)
        if idx == -1: return
        # Remove all widgets after the given bubble
        while self.chat_layout.count() > idx + 1:
            item = self.chat_layout.takeAt(idx + 1)
            w = item.widget()
            if w:
                w.deleteLater()
            else:
                del item

        # Ensure stretch at end (remove existing stretches first)
        while self.chat_layout.count() > 0:
            item = self.chat_layout.itemAt(self.chat_layout.count() - 1)
            w = item.widget() if item else None
            if w is None:  # stretch item
                self.chat_layout.takeAt(self.chat_layout.count() - 1)
            else:
                break
        self.chat_layout.addStretch(1)

        ses = self.sessions.get(self.current_sid)
        if ses and "memory" in ses:
            # NEVER use layout idx for memory - system/tool-card skew makes them differ.
            mem_idx = self._memory_index_for_bubble(bubble_widget)
            if mem_idx is not None and mem_idx + 1 < len(ses["memory"]):
                ses["memory"] = ses["memory"][:mem_idx + 1]
            save_json(F_SESSIONS, self.sessions)
            self.refresh_history_list()

    def retry_message(self, bubble_widget):
        """Retry a user message without duplicating the bubble or messing up memory."""
        if getattr(bubble_widget, "role", None) != "user":
            return
        mem_idx = self._memory_index_for_bubble(bubble_widget)
        if mem_idx is None:
            self.show_toast("Could not locate message in history", icon="⚠️")
            return
        # regenerate truncates after this user msg, then rebuilds the assistant turn
        self.regenerate_response(target_user_idx=mem_idx)

    # ===== Qwen-style Edit Mode → Branch Session =====
    def enter_edit_mode(self, bubble_widget):
        """Enter edit mode for either a user message (Save & Resend) or Cel's message (Save In-Place)."""
        if self._edit_mode:
            self.cancel_edit_mode()

        idx = self.chat_layout.indexOf(bubble_widget)
        if idx == -1:
            return

        if bubble_widget.role not in ("user", "assistant"):
            return

        ses = self.sessions.get(self.current_sid)
        if not ses or "memory" not in ses:
            return

        mem_idx = self._memory_index_for_bubble(bubble_widget)
        if mem_idx is None:
            self.show_toast("Could not locate message in history", icon="⚠️")
            return
        self._edit_mode = True
        self._edit_bubble = bubble_widget
        self._edit_original_content = bubble_widget.content
        self._edit_original_idx = mem_idx

        is_cel = (bubble_widget.role == "assistant")
        self.btn_cancel_edit.setVisible(True)
        self.btn_send.setFixedSize(132 if is_cel else 140, 38)
        self.btn_send.setIcon(QIcon())
        self.btn_send.setText("✓ Save Edit" if is_cel else "✓ Save & Resend")
        self.btn_send.setToolTip(
            "Save Cel's message in-place without sending" if is_cel else "Save edit and regenerate response"
        )

        self.edit_input.setPlainText(bubble_widget.content)
        self.edit_input.setFocus()

        bubble_widget.setStyleSheet("""
            QFrame {
                background: qlineargradient(x1:0, y1:0, x2:1, y2:1, stop:0 rgba(147, 51, 234, 0.15), stop:1 rgba(32, 18, 52, 0.15));
                border: 2px solid #9333EA;
                border-radius: 14px;
            }
        """)
        self.show_toast("Editing Cel's message in-place..." if is_cel else "Editing message...", icon="✏️")

    def cancel_edit_mode(self):
        """Cancel edit mode and restore original message."""
        if not self._edit_mode:
            return
        
        # Restore original content in bubble safely
        if self._edit_bubble:
            try:
                self._edit_bubble.content = self._edit_original_content
                eb = self._edit_bubble
                if getattr(eb, "_body_sources", None):
                    eb._body_sources = [(lbl, self._edit_original_content if lbl is eb.body_label else src)
                                        for lbl, src in eb._body_sources]
                if getattr(eb, "body_label", None):
                    eb.body_label.setHtmlText(eb._body_html(self._edit_original_content))
                max_w = getattr(self._edit_bubble, "max_allowed_w", 600)
                self._edit_bubble.update_dynamic_width(max_w)
                self._edit_bubble.setStyleSheet("")
                self._edit_bubble.updateGeometry()
            except (RuntimeError, AttributeError):
                pass
        
        # Reset UI
        self.btn_cancel_edit.setVisible(False)
        self.btn_send.setFixedSize(38, 38)
        self.btn_send.setIcon(QIcon(str(ASSETS_DIR / "icons" / "ui_send.svg")))
        self.btn_send.setText("")
        self.btn_send.setToolTip("")
        self.edit_input.clear()
        
        # Reset state
        self._edit_mode = False
        self._edit_bubble = None
        self._edit_original_content = ""
        self._edit_original_idx = -1
        
        self.update_all_bubble_geometries()
        self.show_toast("Edit cancelled, original restored", icon="↩️")

    def save_edit(self):
        """Save the edited message IN-PLACE and re-generate from that turn (ChatGPT/Gemini style)."""
        if not self._edit_mode or not self._edit_bubble:
            return False
        
        new_content = self.edit_input.toPlainText().strip()
        if not new_content:
            self.show_toast("Cannot save empty message", icon="⚠️")
            return False
        
        ses = self.sessions.get(self.current_sid)
        if not ses or "memory" not in ses:
            return False
        
        msg_idx = self._edit_original_idx
        if msg_idx < 0 or msg_idx >= len(ses["memory"]):
            return False
        target_role = ses["memory"][msg_idx].get("role")
        if target_role == "assistant":
            # Bug #18: Edit Cel's message in-place like nothing ever happened!
            ses["memory"][msg_idx]["content"] = new_content
            save_json(F_SESSIONS, self.sessions)
            eb = self._edit_bubble
            try:
                eb.setStyleSheet("")
                eb.content = new_content
                if hasattr(eb, "finalize_stream"):
                    eb.finalize_stream(new_content)
                elif getattr(eb, "body_label", None):
                    eb.body_label.setHtmlText(eb._body_html(new_content))
            except Exception:
                pass
            self.btn_cancel_edit.setVisible(False)
            self.btn_send.setFixedSize(38, 38)
            self.btn_send.setIcon(QIcon(str(ASSETS_DIR / "icons" / "ui_send.svg")))
            self.btn_send.setText("")
            self.btn_send.setToolTip("Send message")
            self.edit_input.clear()
            self._edit_mode = False
            self._edit_bubble = None
            self._edit_original_content = ""
            self._edit_original_idx = -1
            self.update_all_bubble_geometries()
            self.show_toast("Cel's message updated! ✨", icon="✓")
            return True

        if target_role != "user":
            return False
        
        # Update content in place and truncate downstream turns
        ses["memory"] = ses["memory"][:msg_idx + 1]
        ses["memory"][msg_idx]["content"] = new_content
        save_json(F_SESSIONS, self.sessions)
        
        # Update user bubble UI
        try:
            self._edit_bubble.content = new_content
            if getattr(self._edit_bubble, "body_label", None):
                self._edit_bubble.body_label.setHtmlText(self._edit_bubble._body_html(new_content))
        except Exception:
            pass

        # Clear downstream bubbles from chat layout
        bubble_idx = self.chat_layout.indexOf(self._edit_bubble)
        if bubble_idx != -1:
            while self.chat_layout.count() > bubble_idx + 1:
                item = self.chat_layout.takeAt(bubble_idx + 1)
                w = item.widget()
                if w:
                    w.deleteLater()

        # Reset edit mode cleanly
        self.btn_cancel_edit.setVisible(False)
        self.btn_send.setFixedSize(38, 38)
        self.btn_send.setIcon(QIcon(str(ASSETS_DIR / "icons" / "ui_send.svg")))
        self.btn_send.setText("")
        self.btn_send.setToolTip("")
        self.edit_input.clear()
        self._edit_mode = False
        self._edit_bubble = None
        self._edit_original_content = ""
        self._edit_original_idx = -1

        # Automatically re-generate Cel's response!
        self.regenerate_response(target_user_idx=msg_idx)
        return True

    def regenerate_response(self, target_user_idx=None):
        """Regenerate AI response for a user message (default: last user turn).

        Always truncates anything after the target user message first, then
        streams into a freshly created assistant bubble - never reuses an
        assistant bubble from an earlier exchange.
        """
        ses = self.sessions.get(self.current_sid)
        if not ses or "memory" not in ses or not ses["memory"]:
            return

        mem = ses["memory"]
        if target_user_idx is None:
            target_user_idx = -1
            for i in range(len(mem) - 1, -1, -1):
                if mem[i].get("role") == "user":
                    target_user_idx = i
                    break
        if target_user_idx < 0 or target_user_idx >= len(mem) or mem[target_user_idx].get("role") != "user":
            return

        # Locate the target user bubble so we can drop everything after it in the layout
        target_content = mem[target_user_idx].get("content", "")
        user_bubble = None
        for i in range(self.chat_layout.count()):
            item = self.chat_layout.itemAt(i)
            w = item.widget() if item else None
            if w and isinstance(w, MessageBubbleNew) and w.role == "user":
                if getattr(w, "memory_index", None) == target_user_idx or w.content == target_content:
                    user_bubble = w
                    break

        if user_bubble is not None:
            self.truncate_chat_with_undo(user_bubble)
        elif len(ses["memory"]) > target_user_idx + 1:
            ses["memory"] = ses["memory"][:target_user_idx + 1]

        # Safety: memory must end at the target user turn
        if len(ses["memory"]) > target_user_idx + 1:
            ses["memory"] = ses["memory"][:target_user_idx + 1]
        mem = ses["memory"]

        text = mem[target_user_idx].get("content", "")
        if not text:
            return

        # Remove any version markers for sending to API
        clean_text = re.sub(r'^\[v\d+\]\s*', '', text)

        # Get attachments from the target user bubble if any
        img_paths = []
        files_data = []
        if user_bubble is not None:
            img_paths = user_bubble.attached_images or []
            files_data = user_bubble.attached_files or []
        else:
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
        self._stop_btn_locked = False
        self._orphan_ticks = 0
        self._stream_buffer = ""
        self._displayed_text = ""
        self._generation_finished = False
        self._pending_meta = None
        self._pending_reply = ""
        self._pending_sid = self.current_sid
        self._chars_since_type_sound = 0
        self._turn_parts = []
        self._turn_agent_actions = []
        if hasattr(self, "_typing_timer") and self._typing_timer.isActive():
            self._typing_timer.stop()

        # Prior turns (and the target user msg) are intact - append a fresh assistant turn
        assistant_msg = {
            "role": "assistant", "content": "",
            "time": datetime.now().strftime("%H:%M"),
            "model": self.settings.get("selected_model", "")
        }
        ses["memory"].append(assistant_msg)
        self._streaming_msg_idx = len(ses["memory"]) - 1

        self.active_stream_bubble = MessageBubbleNew(
            "assistant", "", {"time": assistant_msg["time"], "model": assistant_msg["model"]},
            glass_opacity=self.settings.get("glass_opacity", 0.72), is_live=True, chat_app=self
        )
        self.active_stream_bubble.memory_index = self._streaming_msg_idx
        self.chat_layout.insertWidget(self.chat_layout.count() - 1, self.active_stream_bubble, 0, Qt.AlignmentFlag.AlignLeft)

        self.stream_accum = ""
        
        # Agent mode on → always AgentWorker (same routing as send_message).
        agent_on = self.settings.get("agent_mode_enabled", False)
        if agent_on:
            self._start_agent_worker(clean_text, attachments_to_send)
        else:
            if hasattr(self, "worker") and self.worker and self.worker.isRunning():
                self._stop_worker_gracefully(self.worker, name="GenerationWorker")
                    
            self.worker = GenerationWorker(
                self.current_sid, clean_text, self.settings, self.sessions,
                self.models, self.providers, self.dev_memory, attachments_to_send,
                parent=self
            )
            self.worker.signals.delta.connect(self.on_delta)
            self.worker.signals.done.connect(self.on_done)
            self.worker.signals.error.connect(self.on_error)
            self.worker.signals.status.connect(self._on_worker_status)
            self.worker.start()
        
        play_ui_sound("send", 0.5)

    def on_send_clicked(self):
        """Handle send button click - stops generation if worker is running and button is in Stop state."""
        if self._edit_mode:
            self.save_edit()
            return
        running = bool(getattr(self, "worker", None) and self.worker and self.worker.isRunning())
        if running and (self.sender() is getattr(self, "btn_send", None) or not self.edit_input.text().strip()):
            self.stop_generation()
            return
        self.send_message()

    def branch_chat_at(self, bubble_widget):
        """Branch conversation from a specific message into a new session."""
        mem_idx = self._memory_index_for_bubble(bubble_widget)
        if mem_idx is None:
            return

        ses = self.sessions.get(self.current_sid)
        if not ses or "memory" not in ses:
            return

        # Create new session with messages up to and including this bubble's memory entry
        new_memory = ses["memory"][:mem_idx + 1].copy()

        new_sid = f"chat_{int(time.time() * 1000)}"
        base_title = ses.get("title", "Chat")
        new_title = f"Branched: {base_title}"

        self.sessions[new_sid] = {
            "title": new_title,
            "created": datetime.now().strftime("%Y-%m-%d %H:%M"),
            "last_active": datetime.now().strftime("%Y-%m-%d %H:%M"),
            "pinned": False,
            "memory": new_memory,
            "parent_sid": self.current_sid,
            "branch_point": mem_idx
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
        QTimer.singleShot(500, self._delayed_regenerate)

    def _delayed_regenerate(self) -> None:
        """Cleanly retry the last user turn after an automatic model fallback."""
        if getattr(self, "_closing", False):
            return
        if getattr(self, "active_stream_bubble", None) is not None:
            self._safe_delete(self.active_stream_bubble)
            self.active_stream_bubble = None
        self.regenerate_response()

    def record_code_run_output(self, lang: str, code_text: str, output: str, exit_code: int) -> None:
        """Bug #21: Store the output & exit code of a user-clicked ▶ Run block in session memory."""
        ses = self.sessions.get(self.current_sid)
        if not ses or "memory" not in ses:
            return
        snippet = (code_text or "").strip()
        if len(snippet) > 600:
            snippet = snippet[:600] + "\n... (truncated)"
        out_clean = (output or "(no output)").strip()
        if len(out_clean) > 2500:
            out_clean = out_clean[:2500] + "\n... (truncated)"
        log_block = (
            f"[User Executed Code Block ({lang or 'code'}) via ▶ Run Button]\n"
            f"```{lang or ''}\n{snippet}\n```\n"
            f"Terminal Output:\n```\n{out_clean}\n```\n"
            f"Exit code: {exit_code}"
        )
        mem = ses["memory"]
        for i in range(len(mem) - 1, -1, -1):
            if mem[i].get("role") == "assistant":
                prev = mem[i].get("code_run_log", "")
                mem[i]["code_run_log"] = (f"{prev}\n\n{log_block}".strip() if prev else log_block)
                break
        else:
            mem.append({"role": "system", "content": log_block})
        if not self.settings.get("incognito"):
            save_json(F_SESSIONS, self.sessions)

    def _active_scroll_bar(self):
        """Find the vertical scrollbar of the currently active view/page."""
        idx = self.central_stack.currentIndex() if hasattr(self, "central_stack") else 0
        if idx == 0 and hasattr(self, "chat_scroll"):
            return self.chat_scroll.verticalScrollBar(), self.chat_scroll.viewport().height()
        page = self.central_stack.currentWidget() if hasattr(self, "central_stack") else None
        if page is not None:
            for sa in page.findChildren(QScrollArea):
                if sa.isVisible() and sa.verticalScrollBar().maximum() > 0:
                    return sa.verticalScrollBar(), sa.viewport().height()
            for te in page.findChildren(QTextEdit):
                if te.isVisible() and te.verticalScrollBar().maximum() > 0:
                    return te.verticalScrollBar(), te.viewport().height()
        if hasattr(self, "chat_scroll"):
            return self.chat_scroll.verticalScrollBar(), self.chat_scroll.viewport().height()
        return None, 0

    def page_scroll_active_view(self, up: bool = True) -> None:
        """Bug #20: Smoothly page-scroll the active view on PageUp / PageDown."""
        bar, vp_h = self._active_scroll_bar()
        if bar is None:
            return
        step = max(180, int((vp_h or 500) * 0.82))
        target = max(bar.minimum(), min(bar.maximum(), bar.value() + (-step if up else step)))
        if up:
            self._auto_scroll_anchored = False
        elif target >= bar.maximum() - 20:
            self._auto_scroll_anchored = True
        try:
            anim = getattr(self, "_page_scroll_anim", None)
            if anim is not None:
                anim.stop()
            anim = QPropertyAnimation(bar, b"value", self)
            anim.setDuration(135)
            anim.setStartValue(bar.value())
            anim.setEndValue(target)
            anim.setEasingCurve(QEasingCurve.Type.OutCubic)
            self._page_scroll_anim = anim
            anim.start()
        except Exception:
            bar.setValue(target)

    def keyPressEvent(self, event):
        if event.key() in (Qt.Key.Key_PageUp, Qt.Key.Key_PageDown) and not (
            event.modifiers() & Qt.KeyboardModifier.ShiftModifier
        ):
            self.page_scroll_active_view(up=(event.key() == Qt.Key.Key_PageUp))
            event.accept()
            return
        super().keyPressEvent(event)

    def _install_apple_tactile_sound_filter(self) -> None:
        """Attach a universal tactile sound filter so every button, tab, checkbox & menu has Apple/ChatGPT feedback."""
        try:
            from cellium.core.utils import generate_sound_library
            generate_sound_library()
        except Exception:
            pass
        from PySide6.QtCore import QEvent, QObject
        from PySide6.QtWidgets import QAbstractButton, QTabBar, QComboBox, QMenu

        class _AppleTactileFilter(QObject):
            def eventFilter(self, obj, ev):
                et = ev.type()
                if et == QEvent.Type.MouseButtonRelease and hasattr(ev, "button"):
                    btn = ev.button()
                    if btn == Qt.MouseButton.RightButton:
                        play_ui_sound("right_click", 0.42)
                    elif btn == Qt.MouseButton.MiddleButton:
                        play_ui_sound("middle_click", 0.42)
                    elif btn == Qt.MouseButton.LeftButton:
                        if isinstance(obj, QAbstractButton) and obj.isEnabled():
                            play_ui_sound("pop" if obj.isCheckable() else "click", 0.42)
                        elif isinstance(obj, QTabBar):
                            play_ui_sound("click", 0.40)
                        elif isinstance(obj, QComboBox) and obj.isEnabled():
                            play_ui_sound("click", 0.38)
                elif et == QEvent.Type.Show and isinstance(obj, QMenu):
                    play_ui_sound("pop", 0.36)
                return False

        app = QApplication.instance()
        if app is not None and not getattr(app, "_cellium_tactile_installed", False):
            self._tactile_filter = _AppleTactileFilter(self)
            app.installEventFilter(self._tactile_filter)
            app._cellium_tactile_installed = True

    def eventFilter(self, watched, event):
        try:
            if getattr(self, "_wheel_locked", False) and event.type() == event.Type.Wheel:
                if hasattr(self, "chat_scroll") and watched == self.chat_scroll.viewport():
                    event.ignore()
                    return True
            if hasattr(self, "chat_scroll") and self.chat_scroll and watched == self.chat_scroll.viewport():
                if event.type() == event.Type.Resize:
                    self.update_all_bubble_geometries()
                elif event.type() == event.Type.Wheel:
                    if event.modifiers() & Qt.KeyboardModifier.ControlModifier:
                        delta = event.angleDelta().y()
                        if delta != 0:
                            step = 0.08 if delta > 0 else -0.08
                            self.adjust_zoom(step)
                            return True
        except Exception:
            pass
        return super().eventFilter(watched, event)


```

---

