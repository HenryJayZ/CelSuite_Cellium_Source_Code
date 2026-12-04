# 08 Ui Widgets

*Auto-exported from Cellium for Gemini review*

---

## `cellium/ui/widgets/__init__.py`

```python

```

---

## `cellium/ui/widgets/command_palette.py`

```python
"""Ctrl+K command palette.

Qt widget. Ported in spirit from `CommandPalette` in the archived
`Cerebellium Opus.py`, which had no counterpart in Cellium.

Two pieces:

``CommandRegistry``
    A flat, ordered list of ``Command`` records with fuzzy subsequence matching.
    Qt-free, so it can be populated and unit-tested without a display.

``CommandPaletteDialog``
    The popup. Construct with a registry, or call
    ``main_window.install_command_palette(registry)`` to have it bind Ctrl+K
    automatically.

Matching is a subsequence test ("cnp" finds "New Chat Preview"), scored so that
contiguous and word-boundary hits rank first. That is enough for a few hundred
commands and avoids a dependency.
"""

from __future__ import annotations

from dataclasses import dataclass, field
from typing import Callable, Iterable, List, Optional, Sequence

from PySide6.QtCore import Qt, Signal
from PySide6.QtGui import QKeySequence, QShortcut
from PySide6.QtWidgets import (
    QDialog, QFrame, QHBoxLayout, QLabel, QLineEdit, QListWidget,
    QListWidgetItem, QVBoxLayout, QWidget,
)

__all__ = ["Command", "CommandRegistry", "CommandPaletteDialog", "fuzzy_score"]


def fuzzy_score(needle: str, haystack: str) -> Optional[int]:
    """Return a lower-is-better score, or None when not a subsequence.

    Rewards: early start, contiguous runs, and matches at word boundaries.
    """
    if not needle:
        return 0
    n = needle.lower()
    h = haystack.lower()
    pos = 0
    score = 0
    run = 0
    for i, ch in enumerate(n):
        found = h.find(ch, pos)
        if found < 0:
            return None
        if found == pos and pos > 0:
            run += 1
            score -= 3 * run          # contiguous run bonus
        else:
            run = 0
        score += found - pos          # gap penalty
        if found == 0 or h[found - 1] in " -_/.":
            score -= 4                 # word-boundary bonus
        score += found * 0.1          # prefer earlier matches
        pos = found + 1
    return max(0, int(score))


@dataclass
class Command:
    title: str
    action: Callable[[], None]
    category: str = "General"
    shortcut: str = ""
    keywords: str = ""
    enabled: Callable[[], bool] = lambda: True

    @property
    def search_blob(self) -> str:
        return f"{self.title} {self.category} {self.keywords}".strip()


class CommandRegistry:
    def __init__(self) -> None:
        self._commands: List[Command] = []
        self._seen: set[str] = set()

    def add(self, command: Command) -> Command:
        if command.title in self._seen:
            self.remove(command.title)
        self._seen.add(command.title)
        self._commands.append(command)
        return command

    def register(self, title: str, action: Callable[[], None], **kw) -> Command:
        return self.add(Command(title=title, action=action, **kw))

    def remove(self, title: str) -> None:
        self._commands = [c for c in self._commands if c.title != title]
        self._seen.discard(title)

    def clear(self) -> None:
        self._commands.clear()
        self._seen.clear()

    def __len__(self) -> int:
        return len(self._commands)

    def __iter__(self):
        return iter(self._commands)

    @property
    def commands(self) -> List[Command]:
        return list(self._commands)

    def search(self, query: str, limit: int = 50) -> List[Command]:
        """Ranked fuzzy matches. An empty query returns everything in order."""
        if not query.strip():
            return [c for c in self._commands if _safe_enabled(c)][:limit]
        scored: List[tuple] = []
        for c in self._commands:
            if not _safe_enabled(c):
                continue
            score = fuzzy_score(query, c.search_blob)
            if score is not None:
                scored.append((score, c.title, c))
        scored.sort(key=lambda t: (t[0], t[1]))
        return [c for _, _, c in scored[:limit]]

    def conflicts_with_shortcut(self, seq: str) -> List[Command]:
        return [c for c in self._commands if c.shortcut and c.shortcut == seq]


def _safe_enabled(command: Command) -> bool:
    try:
        return bool(command.enabled())
    except Exception:
        return False


class CommandPaletteDialog(QDialog):
    """Fuzzy-searchable action launcher."""

    command_activated = Signal(str)

    def __init__(self, registry: CommandRegistry, parent: QWidget | None = None):
        super().__init__(parent)
        self.registry = registry
        self.setWindowTitle("Command Palette")
        self.setModal(True)
        self.setWindowFlag(Qt.FramelessWindowHint, True)
        self.resize(620, 420)
        self._results: List[Command] = []

        root = QVBoxLayout(self)
        root.setContentsMargins(14, 14, 14, 14)
        root.setSpacing(10)

        self.search = QLineEdit()
        self.search.setPlaceholderText("Type a command…   (↑ ↓ to move, Enter to run, Esc to close)")
        self.search.setClearButtonEnabled(True)
        self.search.textChanged.connect(self._refresh)
        self.search.returnPressed.connect(self._activate_selected)

        self.list = QListWidget()
        self.list.itemActivated.connect(lambda _: self._activate_selected())
        self.list.itemClicked.connect(lambda _: self._activate_selected())

        self.hint = QLabel("")
        self.hint.setStyleSheet("color:#64748b;font-size:11px;")

        frame = QFrame()
        frame.setStyleSheet(
            "QFrame{background:#171530;border:1px solid rgba(167,139,250,0.30);"
            "border-radius:12px;}")
        inner = QVBoxLayout(frame)
        inner.setContentsMargins(12, 12, 12, 12)
        inner.setSpacing(8)
        inner.addWidget(self.search)
        inner.addWidget(self.list)
        inner.addWidget(self.hint)

        root.addWidget(frame)

    # ── behaviour ────────────────────────────────────────────────────────
    def show_palette(self) -> None:
        self.search.clear()
        self._refresh("")
        self.show()
        self.raise_()
        self.activateWindow()
        self.search.setFocus()

    def _refresh(self, query: str) -> None:
        self.list.clear()
        self._results = self.registry.search(query)
        for cmd in self._results:
            label = cmd.title
            if cmd.shortcut:
                label += f"    {cmd.shortcut}"
            item = QListWidgetItem(label)
            item.setData(Qt.UserRole, cmd.title)
            item.setToolTip(f"{cmd.category}")
            self.list.addItem(item)
        total = len(self.registry)
        shown = len(self._results)
        self.hint.setText(
            f"{shown} of {total} commands" if query.strip() else f"{total} commands - press Ctrl+K anytime"
        )
        if self.list.count():
            self.list.setCurrentRow(0)

    def _current_command(self) -> Optional[Command]:
        item = self.list.currentItem()
        if item is None:
            return None
        title = item.data(Qt.UserRole)
        for c in self._results:
            if c.title == title:
                return c
        return None

    def _activate_selected(self) -> None:
        cmd = self._current_command()
        self.close()
        if cmd is None:
            return
        self.command_activated.emit(cmd.title)
        try:
            cmd.action()
        except Exception:
            # A failing command must never take the app down with it.
            import traceback
            try:
                from cellium.core.logger import dev_log
                dev_log(f"[command_palette] '{cmd.title}' failed:\n{traceback.format_exc()}")
            except Exception:
                pass

    # ── keys ─────────────────────────────────────────────────────────────
    def keyPressEvent(self, event) -> None:
        key = event.key()
        if key in (Qt.Key_Escape,):
            self.close()
            return
        if key in (Qt.Key_Up, Qt.Key_Down):
            count = self.list.count()
            if count:
                cur = self.list.currentRow()
                step = -1 if key == Qt.Key_Up else 1
                self.list.setCurrentRow((cur + step) % count)
            return
        super().keyPressEvent(event)

    @staticmethod
    def install(parent: QWidget, registry: CommandRegistry,
                sequence: str = "Ctrl+K") -> "CommandPaletteDialog":
        """Create the dialog on ``parent`` and bind the shortcut to it."""
        dlg = CommandPaletteDialog(registry, parent)
        sc = QShortcut(QKeySequence(sequence), parent)
        sc.activated.connect(dlg.show_palette)
        dlg._shortcut = sc  # keep a reference alive  # noqa: SLF001
        return dlg
```

---

## `cellium/ui/widgets/emoji.py`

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
from cellium.ui.chat.glass import *
from cellium.core.logger import *
from cellium.core.config import *
from cellium.core.utils import *
from cellium.core.tools import *
from cellium.services.sound_engine import *
from cellium.services.ai_llama import *
from cellium.services.audio_stt import *
from cellium.services.audio_tts import *
from cellium.services.ai_workers import *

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



```

---

## `cellium/ui/widgets/focus_clock.py`

```python
"""Focus / pomodoro clock widget.

Qt widget. Ported in spirit from `FocusClock` in the archived
`Cerebellium Opus.py`, which had no counterpart in Cellium.

Self-contained: owns its own QTimer, emits `session_completed` so a caller can
drive TTS ("break's over") or log the session. No dependency on Cellium's
`core.config` so it stays testable and droppable.
"""

from __future__ import annotations

import time
from dataclasses import dataclass

from PySide6.QtCore import Qt, QTimer, Signal
from PySide6.QtGui import QColor, QPainter, QPen
from PySide6.QtWidgets import QWidget, QVBoxLayout, QLabel, QPushButton, QHBoxLayout

__all__ = ["FocusClock", "FocusSettings", "PHASES"]


@dataclass(frozen=True)
class FocusSettings:
    work_minutes: int = 25
    short_break_minutes: int = 5
    long_break_minutes: int = 15
    rounds_before_long_break: int = 4


PHASES = ("work", "short_break", "long_break")


class FocusClock(QWidget):
    """Circular countdown with work/break phases and round tracking.

    Signals
    ------
    phase_changed(str)        new phase name entered
    session_completed(str)    phase finished (``"work"`` or a break name)
    tick(int)                 every second; ``int`` = seconds remaining
    """

    phase_changed = Signal(str)
    session_completed = Signal(str)
    tick = Signal(int)

    def __init__(self, parent: QWidget | None = None,
                 settings: FocusSettings | None = None,
                 accent: str = "#a78bfa",
                 track: str = "#2e2a4a",
                 bg: str = "#0d0b1a"):
        super().__init__(parent)
        self.settings = settings or FocusSettings()
        self.accent = accent
        self.track = track
        self.bg = bg

        self._phase = "work"
        self._round = 1
        self._remaining = self.settings.work_minutes * 60
        self._total = self._remaining
        self._running = False

        self._timer = QTimer(self)
        self._timer.setInterval(1000)
        self._timer.timeout.connect(self._on_tick)

        self.setMinimumSize(180, 180)
        self._build_ui()

    # ── ui ───────────────────────────────────────────────────────────────
    def _build_ui(self) -> None:
        root = QVBoxLayout(self)
        root.setContentsMargins(10, 10, 10, 10)
        root.setSpacing(8)

        self._label = QLabel(self._fmt(self._remaining))
        self._label.setAlignment(Qt.AlignCenter)
        self._label.setStyleSheet(
            f"color:{self.accent};font-size:26px;font-weight:700;")
        self._phase_label = QLabel("Focus")
        self._phase_label.setAlignment(Qt.AlignCenter)
        self._phase_label.setStyleSheet(f"color:{self.accent};font-size:11px;letter-spacing:1px;")
        self._round_label = QLabel(f"Round {self._round}")
        self._round_label.setAlignment(Qt.AlignCenter)
        self._round_label.setStyleSheet("color:#94a3b8;font-size:10px;")

        self._toggle = QPushButton("Start")
        self._toggle.clicked.connect(self.toggle)
        self._skip = QPushButton("Skip")
        self._skip.clicked.connect(self.skip)
        self._reset = QPushButton("Reset")
        self._reset.clicked.connect(self.reset)

        btns = QHBoxLayout()
        btns.setSpacing(6)
        for b in (self._toggle, self._skip, self._reset):
            btns.addWidget(b)

        root.addStretch(1)
        root.addWidget(self._label)
        root.addWidget(self._phase_label)
        root.addWidget(self._round_label)
        root.addStretch(1)
        root.addLayout(btns)

    # ── state ────────────────────────────────────────────────────────────
    @staticmethod
    def _fmt(seconds: int) -> str:
        seconds = max(0, int(seconds))
        return f"{seconds // 60:02d}:{seconds % 60:02d}"

    @property
    def phase(self) -> str:
        return self._phase

    @property
    def remaining(self) -> int:
        return self._remaining

    @property
    def running(self) -> bool:
        return self._running

    @property
    def fraction(self) -> float:
        if self._total <= 0:
            return 0.0
        return max(0.0, min(1.0, self._remaining / self._total))

    def _duration_for(self, phase: str) -> int:
        s = self.settings
        return {
            "work": s.work_minutes * 60,
            "short_break": s.short_break_minutes * 60,
            "long_break": s.long_break_minutes * 60,
        }[phase]

    def _label_for(self, phase: str) -> str:
        return {"work": "Focus", "short_break": "Short Break",
                "long_break": "Long Break"}[phase]

    def _set_phase(self, phase: str) -> None:
        self._phase = phase
        self._total = self._duration_for(phase)
        self._remaining = self._total
        self._phase_label.setText(self._label_for(phase))
        self._round_label.setText(f"Round {self._round}")
        self._label.setText(self._fmt(self._remaining))
        self.phase_changed.emit(phase)
        self.update()

    # ── controls ─────────────────────────────────────────────────────────
    def start(self) -> None:
        if self._running:
            return
        self._running = True
        self._toggle.setText("Pause")
        self._timer.start()
        self.update()

    def pause(self) -> None:
        if not self._running:
            return
        self._running = False
        self._toggle.setText("Start")
        self._timer.stop()
        self.update()

    def toggle(self) -> None:
        self.pause() if self._running else self.start()

    def reset(self) -> None:
        was = self._running
        self._timer.stop()
        self._running = False
        self._toggle.setText("Start")
        self._set_phase("work")
        if was:
            self.start()

    def skip(self) -> None:
        self._complete_phase(advance=True)

    def _on_tick(self) -> None:
        self._remaining -= 1
        if self._remaining <= 0:
            self._complete_phase(advance=True)
        else:
            self._label.setText(self._fmt(self._remaining))
            self.tick.emit(self._remaining)
            self.update()

    def _complete_phase(self, advance: bool) -> None:
        finished = self._phase
        self.session_completed.emit(finished)
        if not advance:
            self._set_phase(finished)
            return
        if finished == "work":
            self._round += 1
            is_long = self._round % max(1, self.settings.rounds_before_long_break) == 1
            self._set_phase("long_break" if is_long else "short_break")
        else:
            self._set_phase("work")
        # Auto-continue so the cycle keeps running without babysitting.
        if self._running:
            self._timer.start()

    # ── painting ─────────────────────────────────────────────────────────
    def paintEvent(self, event) -> None:
        p = QPainter(self)
        p.setRenderHint(QPainter.Antialiasing, True)
        size = min(self.width(), self.height() - 70)
        if size <= 0:
            return
        # Centre the dial in the space above the labels.
        cx = self.width() / 2
        cy = (self.height() - 70) / 2 + 8
        radius = size / 2 - 6
        thickness = 8

        p.setPen(QPen(QColor(self.track), thickness, Qt.SolidLine, Qt.RoundCap))
        p.drawArc(int(cx - radius), int(cy - radius), int(radius * 2), int(radius * 2),
                  0, 360 * 16)

        if self.fraction > 0:
            p.setPen(QPen(QColor(self.accent), thickness, Qt.SolidLine, Qt.RoundCap))
            span = int(-360 * 16 * self.fraction)
            p.drawArc(int(cx - radius), int(cy - radius), int(radius * 2), int(radius * 2),
                      90 * 16, span)
        p.end()
```

---

## `cellium/ui/widgets/particles.py`

```python
"""Ambient particle background.

Qt widget. Ported in spirit from `ParticleSystem` / `ParticleCanvas` in the
archived `Cerebellium Opus.py`, which had no counterpart in Cellium.

Design notes
------------
- Bounded particle count with a hard cap so a high-DPI display cannot make the
  paint loop unbounded.
- Repaints on a single QTimer; no per-particle timers.
- Intended to sit *behind* translucent panels, so it must honour
  ``WA_TransparentForMouseEvents`` to avoid swallowing clicks.
"""

from __future__ import annotations

import math
import random
import time

from PySide6.QtCore import Qt, QTimer, QRectF, Signal
from PySide6.QtGui import QColor, QPainter
from PySide6.QtWidgets import QWidget

__all__ = ["Particle", "ParticleCanvas"]


class Particle:
    __slots__ = ("x", "y", "vx", "vy", "radius", "alpha", "hue", "wobble", "phase")

    def __init__(self, w: float, h: float, rng: random.Random):
        self.x = rng.uniform(0, w)
        self.y = rng.uniform(0, h)
        self.vx = rng.uniform(-0.22, 0.22)
        self.vy = rng.uniform(-0.30, -0.06)      # gentle upward drift
        self.radius = rng.uniform(1.2, 3.4)
        self.alpha = rng.uniform(0.18, 0.65)
        self.hue = rng.choice([192, 258, 268, 286, 312])
        self.wobble = rng.uniform(0.3, 1.1)
        self.phase = rng.uniform(0, math.tau)

    def step(self, w: float, h: float, dt: float, rng: random.Random) -> None:
        self.phase += dt * self.wobble
        self.x += (self.vx + math.sin(self.phase) * 0.28) * dt
        self.y += self.vy * dt
        # Wrap rather than bounce: cheaper and reads better as ambient fog.
        if self.y < -8:
            self.y = h + 8
            self.x = rng.uniform(0, w)
        if self.x < -8:
            self.x = w + 8
        elif self.x > w + 8:
            self.x = -8


class ParticleCanvas(QWidget):
    """Animated particle field. Emits ``clicked`` when the user clicks it."""

    clicked = Signal()

    def __init__(self, parent: QWidget | None = None,
                 count: int = 90,
                 interval_ms: int = 33,
                 opacity: float = 1.0,
                 seed: int | None = None):
        super().__init__(parent)
        self.setAttribute(Qt.WA_TransparentForMouseEvents, False)
        self.setAttribute(Qt.WA_NoSystemBackground, True)
        self._rng = random.Random(seed)
        self._count = max(0, int(count))
        self._interval = max(16, int(interval_ms))
        self._opacity = max(0.0, min(1.0, float(opacity)))
        self._last_ms = 0
        self._paused = False
        self._particles: list[Particle] = []
        self._ensure_particles()

        self._timer = QTimer(self)
        self._timer.setInterval(self._interval)
        self._timer.timeout.connect(self._on_tick)
        self._timer.start()

    # ── lifecycle ────────────────────────────────────────────────────────
    def _ensure_particles(self) -> None:
        while len(self._particles) < self._count:
            self._particles.append(Particle(max(1.0, self.width()), max(1.0, self.height()), self._rng))
        del self._particles[self._count:]

    def set_count(self, count: int) -> None:
        self._count = max(0, int(count))
        self._ensure_particles()
        self.update()

    def set_opacity(self, opacity: float) -> None:
        self._opacity = max(0.0, min(1.0, float(opacity)))
        self.update()

    def start(self) -> None:
        self._paused = False
        self._timer.start()

    def stop(self) -> None:
        self._paused = True
        self._timer.stop()

    def dispose(self) -> None:
        self._timer.stop()
        self._particles.clear()

    def resizeEvent(self, event) -> None:
        # Existing particles keep the coordinates they were born with, so after
        # a shrink many sit outside the new viewport and simply vanish until
        # they drift back. Re-wrap them on every resize.
        self._ensure_particles()
        w, h = float(max(1, self.width())), float(max(1, self.height()))
        for p in self._particles:
            if not (-16 <= p.x <= w + 16):
                p.x = self._rng.uniform(0, w)
            if not (-16 <= p.y <= h + 16):
                p.y = self._rng.uniform(0, h)
        super().resizeEvent(event)

    # ── tick ─────────────────────────────────────────────────────────────
    def _on_tick(self) -> None:
        if self._paused:
            return
        # Monotonic delta so animation speed is frame-rate independent.
        now = time.monotonic()
        if self._last_ms == 0:
            self._last_ms = now
        dt = max(0.001, min(0.05, now - self._last_ms))
        self._last_ms = now

        w, h = float(self.width()), float(self.height())
        for p in self._particles:
            p.step(w, h, dt, self._rng)
        self.update()

    # ── painting ─────────────────────────────────────────────────────────
    def paintEvent(self, event) -> None:
        if not self._particles or self._opacity <= 0.0:
            return
        p = QPainter(self)
        p.setRenderHint(QPainter.Antialiasing, True)
        for part in self._particles:
            a = part.alpha * self._opacity
            if a <= 0.01:
                continue
            colour = QColor.fromHsv(part.hue, int(0.62 * 255), 255)
            colour.setAlphaF(min(1.0, a))
            p.setPen(Qt.NoPen)
            p.setBrush(colour)
            p.drawEllipse(QRectF(part.x - part.radius, part.y - part.radius,
                                 part.radius * 2, part.radius * 2))
        p.end()

    def mousePressEvent(self, event) -> None:
        self.clicked.emit()
        super().mousePressEvent(event)
```

---

## `cellium/ui/widgets/toggle.py`

```python
"""Shared small widgets for Cellium UI.

History
-------
`AGENTS.md` previously claimed a `SwitchControl` class lived here. That class
was never present in any version of Cellium or in the archived Cerebrium
lineage -- the navigation map was written aspirationally during the monolith
refactor and the file was left at zero bytes.

Settings toggles are currently built with Qt's own QCheckBox / QToolButton in
`cellium/ui/settings/dialog.py`, so nothing imports anything from here today.
The module is kept (rather than deleted) because three modules star-import it:

    cellium/ui/main_window.py
    cellium/ui/settings/dialog.py
    cellium/ui/settings/models.py

`from <empty module> import *` is a silent no-op in Python, so those imports
are harmless -- but they are also misleading to anyone reading the code.

If a shared animated switch is ever wanted, add it here and update AGENTS.md.
Do not document a class here before it exists.
"""

__all__ = []
```

---

## `cellium/ui/widgets/wallpaper.py`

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
from cellium.services.sound_engine import *
from cellium.services.ai_llama import *
from cellium.services.audio_stt import *
from cellium.services.audio_tts import *
from cellium.services.ai_workers import *

class WallpaperWidget(QWidget):
    def __init__(self, parent=None):
        super().__init__(parent)
        self.setAttribute(Qt.WidgetAttribute.WA_OpaquePaintEvent, True)
        self.orig_pixmap = None
        self.accent_color = THEME_COLORS["Server 1"]["accent"]
        self.tint_alpha = 0.55
        self.panel_opacity = 0.88
        self._frost_cache = {}
        self.load_wallpaper()

    def load_wallpaper(self):
        if WALLPAPER_FILE.exists():
            self.orig_pixmap = QPixmap(str(WALLPAPER_FILE))
            dev_log(f"Wallpaper loaded from {WALLPAPER_FILE}")

    def set_theme_and_tint(self, server_name, tint_alpha, panel_opacity=None):
        self.active_server = server_name
        theme = THEME_COLORS.get(server_name, THEME_COLORS["Server 1"])
        self.accent_color = theme["accent"]
        self.tint_alpha = max(0.05, min(0.95, tint_alpha))
        if panel_opacity is not None:
            self.panel_opacity = max(0.0, min(1.0, panel_opacity))
        self._frost_cache = {}
        self.update()

    def resizeEvent(self, event):
        self._frost_cache = {}
        super().resizeEvent(event)

    def frost_pixmap(self, blur: int = 0):
        """Render the wallpaper through a Gaussian blur, cached per radius.

        Qt has no CSS ``backdrop-filter``, so glass panels sample this and clip
        the result to their own rounded rect. The old implementation was a
        downscale/upscale box trick - blocky at 64 px, invisible at 4 - and
        cleared its 8-entry cache on every slider tick, which is exactly what
        made the wallpaper look *permanently blurred* while dragging Glass
        Blur. This one runs Pillow's real GaussianBlur and quantizes the key
        to 4 px steps (≤17 variants, 24-entry LRU), so ticks hit warm
        entries. Returns ``None`` when there is no wallpaper, which makes
        callers fall back to plain glass.
        """
        if self.orig_pixmap is None or self.orig_pixmap.isNull():
            return None
        if self.width() < 8 or self.height() < 8:
            return None
        key = int(max(0, min(64, blur)))
        if key > 0:
            key = min(64, ((key + 2) // 4) * 4)   # 0, 4, 8 … 64
        cache = getattr(self, "_frost_cache", None)
        if cache is None:
            cache = self._frost_cache = {}
        hit = cache.get(key)
        if hit is not None:
            # Re-insert as most-recent (dicts keep insertion order = LRU).
            cache.pop(key, None)
            cache[key] = hit
            return hit
        shot = QPixmap(self.size())
        p = QPainter(shot)
        p.setRenderHint(QPainter.RenderHint.Antialiasing)
        self._paint_backdrop(p)
        p.end()
        if key > 0:
            shot = self._gaussian_frost(shot, key)
        cache[key] = shot
        while len(cache) > 24:
            cache.pop(next(iter(cache)), None)
        return shot

    @staticmethod
    def _gaussian_frost(shot, radius: int):
        """Pillow GaussianBlur via a bytes round-trip (QImage has no blur)."""
        try:
            from PIL import Image, ImageFilter
            from PySide6.QtGui import QImage
            img = shot.toImage().convertToFormat(QImage.Format.Format_RGBA8888)
            w, h = img.width(), img.height()
            if w < 4 or h < 4:
                return shot
            stride = img.bytesPerLine()
            arr = np.frombuffer(bytes(img.constBits()), dtype=np.uint8)
            arr = arr.reshape(h, stride)[:, :w * 4].reshape(h, w, 4)
            pil = Image.fromarray(np.ascontiguousarray(arr), "RGBA")
            pil = pil.filter(ImageFilter.GaussianBlur(radius=radius * 0.5))
            out = QImage(pil.tobytes(), w, h, w * 4,
                         QImage.Format.Format_RGBA8888).copy()
            return QPixmap.fromImage(out)
        except Exception:
            return shot  # never break the frost - fall back to sharp

    def paintEvent(self, event):
        painter = QPainter(self)
        painter.setRenderHint(QPainter.RenderHint.Antialiasing)
        self._paint_backdrop(painter)
        painter.end()

    def _paint_backdrop(self, painter):
        """Draw the wallpaper layers only - never children.

        frost_pixmap() calls this instead of QWidget.render(): render() also
        paints the child widgets layered on top of this one, i.e. every
        GlassPanel, and each of those asks for a frost snapshot while it is
        being produced. That recursed until the stack died.
        """
        w, h = self.width(), self.height()
        
        # ALWAYS fill opaque background first to prevent Win95 duplicate draw trails!
        painter.fillRect(0, 0, w, h, QColor(11, 9, 20))
        
        # 1. Draw the user's beautiful wallpaper!
        if self.orig_pixmap and not self.orig_pixmap.isNull():
            scaled = self.orig_pixmap.scaled(w, h, Qt.AspectRatioMode.KeepAspectRatioByExpanding, Qt.TransformationMode.SmoothTransformation)
            sx = int((scaled.width() - w) / 2)
            sy = int((scaled.height() - h) / 2)
            painter.drawPixmap(0, 0, scaled, sx, sy, w, h)
        else:
            painter.fillRect(0, 0, w, h, QColor(11, 9, 20))
        
        # Dynamic color change removed per user instruction - Cel Cellium Wallpaper displays its natural colors!
        
        # 3. Black darkness overlay (not purple!) - driven by the tint slider
        # ONLY. It used to also multiply by panel_opacity, which made "Panel
        # Transparency" permanently murk the wallpaper behind every panel.
        darkness = QColor(10, 8, 18,
                          int(max(0.0, min(1.0, self.tint_alpha)) * 255))
        painter.fillRect(0, 0, w, h, darkness)


# --------------------------------------------------------------------------- #
# Kokoro Stream Engine (Physical cores + sentence chunking + raw PCM pipe)
# --------------------------------------------------------------------------- #
# Mute ONNX Runtime logger at import time to prevent constant_folding warnings per session
try:
    import onnxruntime as _ort_init
    _ort_init.set_default_logger_severity(3)
except Exception:
    pass


```

---

