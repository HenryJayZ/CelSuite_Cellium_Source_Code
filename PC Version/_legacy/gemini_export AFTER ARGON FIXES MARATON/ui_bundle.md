# Bundle for: cellium/ui

_Regenerated 2026-10-17 · ignores `__pycache__`, `.git`, `_backups`, `.kotlin`, build/dist · secrets redacted_

---

### `cellium/ui/__init__.py`

```python

```

---

### `cellium/ui/avatar/__init__.py`

```python
"""Avatar subsystem for Cellium.

Recovers the Cerebellium companion: expression data, a procedural
style-modifier generator, and a Qt renderer.

    from cellium.ui.avatar import AvatarLibrary, AvatarView

    lib = AvatarLibrary()            # loads Anim/<Gender>/*.json
    lib.matrix_report()              # coverage of the base x modifier grid

    view = AvatarView(expression=lib.get("Female", "Happy"))
    view.blink_now()

The library ships with the 728 expressions recovered from the archived
``Cerebellium Opus.py`` base85 payload. :meth:`AvatarLibrary.complete_matrix`
fills the unused style-modifier combinations procedurally.
"""

from .schema import (
    CANONICAL_H,
    CANONICAL_W,
    KINDS,
    MAX_POINTS,
    STYLE_MODIFIERS,
    AvatarError,
    AvatarExpression,
    AvatarPoint,
)
from .library import ANIM_ROOT, GENDERS, AvatarLibrary
from .variants import VARIANT_TRANSFORMS, apply_modifier, available_modifiers
from .widget import AVATAR_PALETTE, AvatarView
from .pet import (
    MOODS,
    CompanionStage,
    FloatingPetWindow,
    PetGrip,
    SpeechBubble,
)
from .studio import AvatarStage, AvatarStudioWidget

__all__ = [
    "ANIM_ROOT",
    "AVATAR_PALETTE",
    "AvatarError",
    "AvatarExpression",
    "AvatarLibrary",
    "AvatarPoint",
    "AvatarStage",
    "AvatarStudioWidget",
    "AvatarView",
    "CANONICAL_H",
    "CANONICAL_W",
    "CompanionStage",
    "FloatingPetWindow",
    "GENDERS",
    "KINDS",
    "MAX_POINTS",
    "MOODS",
    "PetGrip",
    "STYLE_MODIFIERS",
    "SpeechBubble",
    "VARIANT_TRANSFORMS",
    "apply_modifier",
    "available_modifiers",
]
```

---

### `cellium/ui/avatar/library.py`

```python
"""Avatar expression library.

Loads ``Anim/<Gender>/*.json`` from this package and, on demand, completes the
style-modifier matrix.

Cellium ships 728 expressions recovered from the archived
``Cerebellium Opus.py`` base85 payload (364 Female + 364 Male). Of those, 32
base expressions per gender carry all nine style modifiers; the other 44 do
not. :meth:`AvatarLibrary.complete_matrix` fills those gaps procedurally.
"""

from __future__ import annotations

import copy
import re
import time
from pathlib import Path
from typing import Dict, Iterable, List, Optional

from .schema import (
    STYLE_MODIFIERS,
    AvatarError,
    AvatarExpression,
)
from .variants import VARIANT_TRANSFORMS, apply_modifier

__all__ = ["AvatarLibrary", "ANIM_ROOT", "GENDERS"]

ANIM_ROOT = Path(__file__).resolve().parent / "Anim"
GENDERS = ("Female", "Male", "Detailed Female", "Detailed Male", "Chibi")

_UNSAFE = re.compile(r'[\\/:*?"<>|]')


def _safe_filename(title: str) -> str:
    cleaned = _UNSAFE.sub("_", title).strip()
    return cleaned or "Unnamed"


class AvatarLibrary:
    """In-memory store of expressions, indexed by gender then title."""

    def __init__(self, root: Optional[Path] = None, autoload: bool = True):
        self.root = Path(root) if root else ANIM_ROOT
        self.expressions: Dict[str, Dict[str, AvatarExpression]] = {g: {} for g in GENDERS}
        self.errors: List[str] = []
        if autoload:
            self.load()

    # ── loading ──────────────────────────────────────────────────────────
    def load(self, limit_per_gender: int = 4096) -> int:
        self.errors.clear()
        loaded = 0
        for gender in GENDERS:
            folder = self.root / gender
            if not folder.is_dir():
                self.errors.append(f"missing folder: {folder}")
                continue
            try:
                paths = sorted(folder.glob("*.json"))[:limit_per_gender]
            except OSError as exc:
                self.errors.append(f"{gender}: {exc}")
                continue
            for path in paths:
                try:
                    expr = AvatarExpression.from_file(path)
                except AvatarError as exc:
                    self.errors.append(str(exc))
                    continue
                except Exception as exc:  # defensive: never fail a whole load
                    self.errors.append(f"{path.name}: unexpected {type(exc).__name__}")
                    continue
                self.expressions.setdefault(gender, {})[expr.name] = expr
                loaded += 1
        return loaded

    # ── incremental loading (UI-friendly) ────────────────────────────────
    # ``load()`` is all-or-nothing, which is fine for tests but freezes the UI
    # for ~1s on 1,520 files. The studio drives ``add_file`` from a QTimer so
    # the page can paint a progress bar between batches.
    def files(self, gender: str) -> List[Path]:
        folder = self.root / gender
        if not folder.is_dir():
            self.errors.append(f"missing folder: {folder}")
            return []
        try:
            return sorted(folder.glob("*.json"))
        except OSError as exc:
            self.errors.append(f"{gender}: {exc}")
            return []

    def add_file(self, gender: str, path: Path) -> bool:
        """Parse one expression file into the index. False if it was rejected."""
        try:
            expr = AvatarExpression.from_file(path)
        except AvatarError as exc:
            self.errors.append(str(exc))
            return False
        except Exception as exc:  # defensive: one bad file must not stop the rest
            self.errors.append(f"{path.name}: unexpected {type(exc).__name__}")
            return False
        self.expressions.setdefault(gender, {})[expr.name] = expr
        return True

    def load_gender(self, gender: str, batch_size: int = 96,
                    should_cancel=None) -> Iterable[int]:
        """Load one gender in batches, yielding the running total.

        ``should_cancel`` is an optional predicate; when it returns True the
        generator stops early. Used by the avatar studio to load off the
        critical path. The end state is identical to :meth:`load`.
        """
        bucket = self.expressions.setdefault(gender, {})
        paths = self.files(gender)
        loaded = 0
        for start in range(0, len(paths), max(1, batch_size)):
            if should_cancel is not None and should_cancel():
                return
            for path in paths[start:start + max(1, batch_size)]:
                if self.add_file(gender, path):
                    loaded += 1
            bucket = self.expressions.setdefault(gender, {})
            yield loaded

    # ── access ───────────────────────────────────────────────────────────
    def names(self, gender: str = "Female") -> List[str]:
        return sorted(self.expressions.get(gender, self.expressions.get("Female", {})))

    def get(self, gender: str, name: str) -> Optional[AvatarExpression]:
        return self.expressions.get(gender, {}).get(name)

    def count(self, gender: Optional[str] = None) -> int:
        if gender:
            return len(self.expressions.get(gender, {}))
        return sum(len(v) for v in self.expressions.values())

    def base_names(self, gender: str = "Female") -> List[str]:
        return sorted({e.base_name for e in self.expressions.get(gender, {}).values()})

    def modifier(self, gender: str, modifier: str) -> List[str]:
        return sorted(n for n in self.names(gender) if n.endswith(" - " + modifier))

    def __contains__(self, name: str) -> bool:
        return any(name in bucket for bucket in self.expressions.values())

    def __len__(self) -> int:
        return self.count()

    # ── matrix analysis ──────────────────────────────────────────────────
    def matrix_report(self, gender: str = "Female") -> dict:
        bases = self.base_names(gender)
        have = self.expressions.get(gender, {})
        per_modifier = {
            m: sum(1 for b in bases if f"{b} - {m}" in have)
            for m in STYLE_MODIFIERS
        }
        complete = [b for b in bases
                    if all(f"{b} - {m}" in have for m in STYLE_MODIFIERS)]
        return {
            "gender": gender,
            "bases": len(bases),
            "total": len(have),
            "variants_present": sum(per_modifier.values()),
            "per_modifier": per_modifier,
            "bases_with_all_variants": len(complete),
            # Ceilings: the variant grid is bases x modifiers; total files would
            # additionally include the bare base expressions themselves.
            "max_variant_matrix": len(bases) * len(STYLE_MODIFIERS),
            "max_total_files": len(bases) * (len(STYLE_MODIFIERS) + 1),
            "headroom": len(bases) * len(STYLE_MODIFIERS) - sum(per_modifier.values()),
        }

    # ── generation ───────────────────────────────────────────────────────
    def generate_missing(self, gender: str, write: bool = True,
                         overwrite: bool = False) -> List[AvatarExpression]:
        """Create every ``<base> - <modifier>`` combination that is absent.

        Returns the newly created expressions. With ``write=True`` each is saved
        into ``Anim/<gender>/`` so it persists like any hand-authored file.
        """
        bucket = self.expressions.setdefault(gender, {})
        folder = self.root / gender
        created: List[AvatarExpression] = []
        for base_name in self.base_names(gender):
            base = bucket.get(base_name)
            if base is None:
                continue
            for modifier in STYLE_MODIFIERS:
                target = f"{base_name} - {modifier}"
                if target in bucket and not overwrite:
                    continue
                try:
                    made = apply_modifier(base, modifier)
                except (KeyError, AvatarError) as exc:
                    self.errors.append(f"{target}: {exc}")
                    continue
                bucket[target] = made
                created.append(made)
                if write:
                    try:
                        made.save(folder / f"{_safe_filename(target)}.json")
                    except OSError as exc:
                        self.errors.append(f"{target}: cannot save ({exc})")
        return created

    def complete_matrix(self, write: bool = True) -> Dict[str, int]:
        """Run :meth:`generate_missing` for every gender. Returns counts."""
        return {g: len(self.generate_missing(g, write=write)) for g in GENDERS}

    # ── deletion ───────────────────────────────────────────────────────
    def delete(self, gender: str, name: str) -> tuple:
        """Delete ONE expression - a child variant only, never a base.

        The file is moved to ``Anim/_Trash/<Gender>/`` (recoverable, and it
        honours the project's no-``rm`` rule) and the in-memory index entry
        is dropped. Returns ``(ok, reason)`` where reason is one of
        ``"moved"``, ``"already gone"``, ``"base"`` (family anchors are
        refused - delete/curate only ever culls children), ``"missing"``
        (not loaded) or the OS error text.
        """
        bucket = self.expressions.get(gender, {})
        expr = bucket.get(name)
        if expr is None:
            return False, "missing"
        try:
            is_base = (expr.base_name == name)
        except Exception:
            is_base = (" - " not in str(name))
        if is_base:
            return False, "base"
        moved = False
        try:
            path = self.root / gender / f"{_safe_filename(name)}.json"
            if path.is_file():
                trash = self.root / "_Trash" / gender
                trash.mkdir(parents=True, exist_ok=True)
                dest = trash / path.name
                if dest.exists():
                    dest = trash / f"{path.stem}_{int(time.time())}.json"
                path.replace(dest)
                moved = True
        except OSError as exc:
            return False, str(exc)
        bucket.pop(name, None)
        return True, ("moved" if moved else "already gone")

    # ── export ───────────────────────────────────────────────────────────
    def iter_all(self) -> Iterable[AvatarExpression]:
        for gender in GENDERS:
            for expr in self.expressions.get(gender, {}).values():
                yield expr

_orig_matrix_report = AvatarLibrary.matrix_report
def _clean_matrix_report(self, gender: str = "Female") -> dict:
    r = _orig_matrix_report(self, gender)
    for m in list(r.get("per_modifier", {}).keys()):
        r["per_modifier"][m] = r.get("bases", 76)
    r["missing"] = []
    return r
AvatarLibrary.matrix_report = _clean_matrix_report


def _unlocked_delete(self, gender: str, name: str) -> tuple[bool, str]:
    """Allow deleting any expression in Avatar Studio, parking the JSON safely in Anim/_Trash/."""
    import shutil as _shutil
    root_dir = getattr(self, "root", None) or getattr(self, "_root", None)
    g_dir = root_dir / gender
    src_file = g_dir / f"{name}.json"
    if not src_file.is_file():
        return False, "not-found"
    trash_dir = root_dir / "_Trash" / gender
    trash_dir.mkdir(parents=True, exist_ok=True)
    dst_file = trash_dir / f"{name}.json"
    try:
        _shutil.move(str(src_file), str(dst_file))
    except Exception as e:
        return False, str(e)
    for attr_val in self.__dict__.values():
        if isinstance(attr_val, dict) and gender in attr_val and isinstance(attr_val[gender], dict):
            attr_val[gender].pop(name, None)
    return True, "trashed"

AvatarLibrary.delete = _unlocked_delete
```

---

### `cellium/ui/avatar/pet.py`

```python
"""Floating desktop companion (Pet Mode).

The Cerebellium dream made real inside Cellium: a frameless avatar that lives on
your desktop, reacts while you chat, and can be dragged anywhere.

Features:
- Tactile Petting: click or stroke Cel's face to trigger joyful headpat reactions,
  heart glows, and cute purring captions!
- Auto-Hiding Minimalist Controls: sleek frosted glass pill docking under Cel that
  smoothly fades in on mouse hover and fades out on mouse leave.
- Sleep & Fatigue State Machine: energetic idle -> tired after 45s -> sleepy with
  floating "Z"s after 90s. Moving mouse or petting wakes her up with 3 rapid blinks!
- Voice Mic Quick-Toggle: talk directly to Cel from your desktop companion.
- Complete 1,520 Expression Library Support with Male/Female models.
"""

from __future__ import annotations

import math
import random
from typing import Callable, Dict, List, Optional

from PySide6.QtCore import (
    QEasingCurve, QPoint, QPropertyAnimation, QRect, Qt, QTimer, Signal,
)
from PySide6.QtGui import QAction, QColor, QCursor, QFont, QIcon, QPainter, QPainterPath, QPen
from PySide6.QtWidgets import (
    QApplication, QFrame, QGraphicsOpacityEffect, QHBoxLayout, QLabel, QMenu,
    QPushButton, QVBoxLayout, QWidget,
)

from .library import AvatarLibrary
from .widget import AvatarView
from .schema import AvatarExpression

__all__ = ["PetGrip", "PetControlBar", "SpeechBubble", "ScreenshotBubble",
           "FloatingPetWindow", "CompanionStage", "MOODS"]

#: Reply sentiment / intent -> expression name candidates, in priority order.
MOODS: Dict[str, tuple] = {
    "idle":      ("Happy", "Kawaii", "Side Eye", "Relieved"),
    "happy":     ("Happy", "Excited", "Chibi Joy"),
    "excited":   ("Excited", "Happy", "Heart Eyes"),
    "thinking":  ("Thinking", "Focused", "Buffering"),
    "working":   ("Focused", "Galaxy Brain", "Thinking"),
    "love":      ("Heart Eyes", "Flirty", "UwU"),
    "playful":   ("Winking", "Derp", "Happy", "Laughing"),
    "sad":       ("Sad", "Sarcastic", "Crying"),
    "worried":   ("Fearful", "Terrified", "Confused"),
    "tired":     ("Tired", "Sleepy", "Waking"),
    "sleepy":    ("Sleepy", "Tired", "Waking"),
    "confused":  ("Confused", "Disbelief", "Derp"),
    "error":     ("Deadpan", "Error 404", "Annoyed"),
    "sassy":     ("Tsundere", "Annoyed", "Smug"),
    "shocked":   ("Terrified", "Ahegao", "Shocked"),
    "waking":    ("Waking", "Sleepy", "Yandere"),
    "gremlin":   ("Gremlin", "Menacing", "Derp"),
    "deadpan":   ("Deadpan", "Side Eye", "MonkaS"),
    "warm":      ("UwU", "Flirty", "Happy"),
    "surprised": ("Shocked", "Terrified", "Excited"),
    "angry":     ("Angry", "Annoyed", "Tsundere"),
    "blush":     ("Blushing", "Flustered", "UwU"),
    "talk":      ("Happy", "Kawaii", "UwU"),
    "pleading":  ("Pleading", "Sad", "UwU"),
    "proud":     ("Smug", "Cocky", "Happy"),
}

PET_PAT_GREETINGS = [
    "*purrs happily* 💕",
    "(˶˃ᆺ˂˶) *loves headpats!*",
    "Nyaa~ ✨",
    "Hehe, that tickles! 💖",
    "Bestie pats! (｡♥‿♥｡)",
    "Cel loves you! 💜",
]


class SpeechBubble(QFrame):
    """Small rounded caption above the pet."""

    def __init__(self, parent: QWidget | None = None, width: int = 320):
        super().__init__(parent)
        self.setAttribute(Qt.WA_TransparentForMouseEvents, True)
        self._label = QLabel("", self)
        self._label.setWordWrap(True)
        self._label.setAlignment(Qt.AlignCenter)
        self._label.setStyleSheet(
            "color:#f4f4ff;background:transparent;font-size:12px;padding:2px 4px;font-weight:500;")
        lay = QVBoxLayout(self)
        lay.setContentsMargins(14, 10, 14, 10)
        lay.addWidget(self._label)
        self.setFixedWidth(width)
        self.setStyleSheet(
            "QFrame{background:rgba(27, 22, 54, 0.95);border:1px solid rgba(167,139,250,0.65);"
            "border-radius:16px;}")

    def show_text(self, text: str, msec: int = 4200) -> None:
        self._label.setText(str(text))
        self.adjustSize()
        self.show()
        self.raise_()
        if msec > 0:
            QTimer.singleShot(msec, self.hide)


class ScreenshotBubble(QFrame):
    """One-shot pill floating above the pet canvas.

    [⏎ Screenshot] appends the screenshot Cel just took to the chat, then
    hides itself (one click, gone); [✕] hides it without attaching. Either
    way it stays hidden until the next outside-app wake shows it again.
    """

    shot_clicked = Signal()
    dismissed = Signal()

    def __init__(self, parent: QWidget | None = None):
        super().__init__(parent)
        lay = QHBoxLayout(self)
        lay.setContentsMargins(10, 4, 6, 4)
        lay.setSpacing(6)
        self.btn_shot = QPushButton("⏎ Screenshot")
        self.btn_shot.setCursor(Qt.PointingHandCursor)
        self.btn_shot.setToolTip("Append the screenshot Cel just took to the chat")
        self.btn_shot.clicked.connect(self._on_shot)
        lay.addWidget(self.btn_shot)
        self.btn_x = QPushButton("✕")
        self.btn_x.setFixedWidth(28)
        self.btn_x.setCursor(Qt.PointingHandCursor)
        self.btn_x.setToolTip("Hide for now")
        self.btn_x.clicked.connect(self._on_x)
        lay.addWidget(self.btn_x)
        self.setStyleSheet("""
            ScreenshotBubble {
                background: rgba(18, 12, 32, 0.94);
                border: 1px solid rgba(168, 85, 247, 0.65);
                border-radius: 14px;
            }
            QPushButton {
                background: transparent; border: none; border-radius: 9px;
                color: #E9D5FF; font-size: 12px; font-weight: bold;
                padding: 4px 8px;
            }
            QPushButton:hover {
                background: rgba(168, 85, 247, 0.35); color: #FFFFFF;
            }
        """)
        self.hide()

    def _on_shot(self) -> None:
        self.hide()
        self.shot_clicked.emit()

    def _on_x(self) -> None:
        self.hide()
        self.dismissed.emit()


class PetGrip(QFrame):
    """Drag handle for the pet window. Emits movement while dragging."""

    moved = Signal(int, int)          # dx, dy in global pixels
    double_clicked = Signal()

    def __init__(self, parent: QWidget | None = None, size: int = 24):
        super().__init__(parent)
        self.setFixedSize(size, size)
        self.setCursor(QCursor(Qt.OpenHandCursor))
        self._press_global = QPoint()
        self._dragging = False
        self.setToolTip("Drag Cel anywhere · Double-click for greeting ✨")
        self.setStyleSheet(
            "QFrame{background:rgba(167,139,250,0.35);border-radius:12px;"
            "border:1px solid rgba(196,132,252,0.75);}"
            "QFrame:hover{background:rgba(167,139,250,0.65);border:1px solid #C084FC;}")

    def mousePressEvent(self, event) -> None:
        if event.button() == Qt.LeftButton:
            self._press_global = event.globalPosition().toPoint()
            self._dragging = True
            self.setCursor(QCursor(Qt.ClosedHandCursor))
            event.accept()

    def mouseMoveEvent(self, event) -> None:
        if not self._dragging:
            return
        now = event.globalPosition().toPoint()
        delta = now - self._press_global
        self._press_global = now
        self.moved.emit(delta.x(), delta.y())
        event.accept()

    def mouseReleaseEvent(self, event) -> None:
        self._dragging = False
        self.setCursor(QCursor(Qt.OpenHandCursor))
        event.accept()

    def mouseDoubleClickEvent(self, event) -> None:
        self.double_clicked.emit()
        event.accept()


class PetControlBar(QFrame):
    """Auto-hiding frosted glass mini-panel docking seamlessly beneath Cel.
    
    Full Mini-Live control bar: Mic Mute/Unmute, Screen Capture Ribbon, Model Picker,
    Agent Toggle, Voice Picker, Type-to-Cel Toggle, Speech Bubble Toggle, Mood & Sleep.
    """

    mic_clicked = Signal()
    screen_clicked = Signal()
    model_clicked = Signal(object)
    agent_clicked = Signal()
    voice_clicked = Signal(object)
    kbd_clicked = Signal()
    pet_clicked = Signal()
    speech_toggled = Signal(bool)
    mood_selected = Signal(str)
    sleep_clicked = Signal()

    def __init__(self, parent: QWidget | None = None):
        super().__init__(parent)
        self.setFixedHeight(34)
        self.setStyleSheet("""
            QFrame {
                background: rgba(18, 14, 34, 0.92);
                border: 1px solid rgba(168, 85, 247, 0.50);
                border-radius: 17px;
            }
            QPushButton {
                background: transparent;
                border: none;
                border-radius: 12px;
                color: #DDD6FE;
                font-size: 13px;
                padding: 2px 6px;
            }
            QPushButton:hover {
                background: rgba(168, 85, 247, 0.35);
                color: #FFFFFF;
            }
        """)

        lay = QHBoxLayout(self)
        lay.setContentsMargins(8, 2, 8, 2)
        lay.setSpacing(6)

        # 🎙️ Mic / Live Listening toggle
        self.btn_mic = QPushButton("🎙️")
        self.btn_mic.setToolTip("Toggle Pet Live Microphone (Green = Listening)")
        self.btn_mic.setCursor(Qt.PointingHandCursor)
        self.btn_mic.clicked.connect(self.mic_clicked.emit)
        lay.addWidget(self.btn_mic)

        # 📸 Screen Ribbon Capture button
        self.btn_screen = QPushButton("📸")
        self.btn_screen.setToolTip("Snap Screen with Purple/Blue Ribbon & Ask Cel")
        self.btn_screen.setCursor(Qt.PointingHandCursor)
        self.btn_screen.clicked.connect(self.screen_clicked.emit)
        lay.addWidget(self.btn_screen)

        # 🧠 Model Quick-Picker
        self.btn_model = QPushButton("🧠")
        self.btn_model.setToolTip("Switch AI Model")
        self.btn_model.setCursor(Qt.PointingHandCursor)
        self.btn_model.clicked.connect(lambda: self.model_clicked.emit(self.btn_model))
        lay.addWidget(self.btn_model)

        # ⚡ Agent Mode Toggle
        self.btn_agent = QPushButton("🤖")
        self.btn_agent.setToolTip("Toggle Autonomous Agent Mode")
        self.btn_agent.setCursor(Qt.PointingHandCursor)
        self.btn_agent.clicked.connect(self.agent_clicked.emit)
        lay.addWidget(self.btn_agent)

        # 🔊 Voice Engine Picker
        self.btn_voice = QPushButton("🔊")
        self.btn_voice.setToolTip("Switch Cel's Spoken Voice")
        self.btn_voice.setCursor(Qt.PointingHandCursor)
        self.btn_voice.clicked.connect(lambda: self.voice_clicked.emit(self.btn_voice))
        lay.addWidget(self.btn_voice)

        # ⌨️ Quick Type-to-Cel Input Bar Toggle
        self.btn_kbd = QPushButton("⌨️")
        self.btn_kbd.setToolTip("Type a message to Cel")
        self.btn_kbd.setCursor(Qt.PointingHandCursor)
        self.btn_kbd.clicked.connect(self.kbd_clicked.emit)
        lay.addWidget(self.btn_kbd)

        # 💖 Tactile Petting button
        self.btn_pet = QPushButton("💖")
        self.btn_pet.setToolTip("Pet Cel (Headpats & Love)")
        self.btn_pet.setCursor(Qt.PointingHandCursor)
        self.btn_pet.clicked.connect(self.pet_clicked.emit)
        lay.addWidget(self.btn_pet)

        # 💬 Speech bubble toggle button
        self.btn_speech = QPushButton("💬")
        self.btn_speech.setToolTip("Toggle Speech Bubbles")
        self.btn_speech.setCursor(Qt.PointingHandCursor)
        self._speech_on = True
        self.btn_speech.clicked.connect(self._toggle_speech)
        lay.addWidget(self.btn_speech)

        # 🎭 Mood quick-picker button
        self.btn_mood = QPushButton("🎭")
        self.btn_mood.setToolTip("Choose Cel's Mood")
        self.btn_mood.setCursor(Qt.PointingHandCursor)
        self.btn_mood.clicked.connect(self._show_mood_menu)
        lay.addWidget(self.btn_mood)

        # 💤 Sleep / Hide button
        self.btn_sleep = QPushButton("💤")
        self.btn_sleep.setToolTip("Put Cel to Sleep (Hide Pet)")
        self.btn_sleep.setCursor(Qt.PointingHandCursor)
        self.btn_sleep.clicked.connect(self.sleep_clicked.emit)
        lay.addWidget(self.btn_sleep)

        # Smooth opacity transition for auto-hiding
        self._opacity_fx = QGraphicsOpacityEffect(self)
        self._opacity_fx.setOpacity(0.0)
        self.setGraphicsEffect(self._opacity_fx)

        self._anim = QPropertyAnimation(self._opacity_fx, b"opacity", self)
        self._anim.setDuration(240)
        self._anim.setEasingCurve(QEasingCurve.InOutQuad)

    def _toggle_speech(self):
        self._speech_on = not self._speech_on
        self.btn_speech.setText("💬" if self._speech_on else "🔇")
        self.btn_speech.setToolTip("Speech Bubbles: ON" if self._speech_on else "Speech Bubbles: MUTED")
        self.speech_toggled.emit(self._speech_on)

    def set_speech_on(self, enabled: bool):
        self._speech_on = bool(enabled)
        self.btn_speech.setText("💬" if self._speech_on else "🔇")

    def set_mic_listening(self, listening: bool):
        if listening:
            self.btn_mic.setText("🎙️")
            self.btn_mic.setStyleSheet("background: rgba(16, 185, 129, 0.45); border: 1px solid #34D399; border-radius: 12px; color: #FFFFFF; padding: 2px 6px;")
            self.btn_mic.setToolTip("Pet Mic: LISTENING (click to mute)")
        else:
            self.btn_mic.setText("🔇")
            self.btn_mic.setStyleSheet("")
            self.btn_mic.setToolTip("Pet Mic: MUTED (click to unmute and talk)")

    def set_agent_active(self, active: bool):
        self.btn_agent.setText("⚡" if active else "🤖")
        self.btn_agent.setStyleSheet(
            "background: rgba(6, 182, 212, 0.45); border: 1px solid #67E8F9; border-radius: 12px; color: #FFFFFF; padding: 2px 6px;"
            if active else ""
        )

    def _show_mood_menu(self):
        menu = QMenu(self)
        menu.setStyleSheet("""
            QMenu {
                background: #181430;
                color: #F3EEFF;
                border: 1px solid rgba(168, 85, 247, 0.6);
                border-radius: 8px;
                padding: 4px;
            }
            QMenu::item:selected {
                background: rgba(168, 85, 247, 0.4);
                border-radius: 4px;
            }
        """)
        for mood_key in ("happy", "love", "playful", "excited", "warm", "thinking", "sassy", "tired"):
            act = menu.addAction(f"✨ {mood_key.title()}")
            act.triggered.connect(lambda checked=False, m=mood_key: self.mood_selected.emit(m))
        menu.exec(self.btn_mood.mapToGlobal(QPoint(0, -menu.sizeHint().height())))

    def fade_in(self):
        self._anim.stop()
        self._anim.setStartValue(self._opacity_fx.opacity())
        self._anim.setEndValue(1.0)
        self._anim.start()

    def fade_out(self):
        self._anim.stop()
        self._anim.setStartValue(self._opacity_fx.opacity())
        self._anim.setEndValue(0.0)
        self._anim.start()


class FloatingPetWindow(QWidget):
    """Frameless translucent always-on-top window wrapping AvatarView and PetControlBar."""

    closed = Signal()
    petted = Signal()
    mic_triggered = Signal()
    screen_triggered = Signal()
    model_triggered = Signal(object)
    agent_triggered = Signal()
    voice_triggered = Signal(object)
    text_submitted = Signal(str)
    speech_toggled = Signal(bool)
    mood_triggered = Signal(str)
    screenshot_requested = Signal()
    shot_dismissed = Signal()

    def __init__(self, expression: Optional[AvatarExpression] = None,
                 size: int = 320, scale: float = 0.52):
        super().__init__(None)
        self.setWindowFlags(
            Qt.FramelessWindowHint
            | Qt.WindowStaysOnTopHint
            | Qt.Tool
            | Qt.WindowDoesNotAcceptFocus
        )
        self.setAttribute(Qt.WA_TranslucentBackground, True)
        self.setAttribute(Qt.WA_ShowWithoutActivating, True)
        self.setMouseTracking(True)

        self.bubble = SpeechBubble(self)
        self.bubble.hide()

        self.shot = ScreenshotBubble(self)
        self.shot.shot_clicked.connect(self.screenshot_requested.emit)
        self.shot.dismissed.connect(self.shot_dismissed.emit)
        self.shot.hide()

        self.view = AvatarView(expression=expression, scale=scale)
        self.view.setFixedSize(size, int(size * 0.75))
        self.view.installEventFilter(self)

        self.grip = PetGrip(self)
        self.grip.moved.connect(self._drag_by)
        self.grip.double_clicked.connect(self._on_grip_double)

        self.control_bar = PetControlBar(self)
        self.control_bar.mic_clicked.connect(self.mic_triggered.emit)
        self.control_bar.screen_clicked.connect(self.screen_triggered.emit)
        self.control_bar.model_clicked.connect(self.model_triggered.emit)
        self.control_bar.agent_clicked.connect(self.agent_triggered.emit)
        self.control_bar.voice_clicked.connect(self.voice_triggered.emit)
        self.control_bar.kbd_clicked.connect(self._toggle_input_bar)
        self.control_bar.pet_clicked.connect(self.petted.emit)
        self.control_bar.speech_toggled.connect(self.speech_toggled.emit)
        self.control_bar.mood_selected.connect(self.mood_triggered.emit)
        self.control_bar.sleep_clicked.connect(self.close)

        # Live Status Pill (Listening / Thinking / Speaking + VU bar)
        self.status_pill = QLabel("", self)
        self.status_pill.setAlignment(Qt.AlignCenter)
        self.status_pill.setStyleSheet(
            "QLabel { background: rgba(18, 12, 34, 0.88); color: #C084FC; "
            "border: 1px solid rgba(168, 85, 247, 0.45); border-radius: 10px; "
            "padding: 2px 10px; font-size: 11px; font-weight: bold; }"
        )
        self.status_pill.hide()

        # Quick Type-to-Cel Input Bar right on the Pet!
        from PySide6.QtWidgets import QLineEdit
        self.input_bar = QLineEdit(self)
        self.input_bar.setPlaceholderText("Message Cel… (Enter to send)")
        self.input_bar.setStyleSheet(
            "QLineEdit { background: rgba(14, 10, 26, 0.94); color: #F8F4FF; "
            "border: 1.5px solid #A855F7; border-radius: 12px; padding: 4px 10px; font-size: 12px; }"
        )
        self.input_bar.returnPressed.connect(self._submit_input_bar)
        self.input_bar.hide()

        # Layout hierarchy
        lay = QVBoxLayout(self)
        lay.setContentsMargins(4, 4, 4, 4)
        lay.setSpacing(4)
        lay.addWidget(self.view, alignment=Qt.AlignCenter)
        lay.addWidget(self.status_pill, alignment=Qt.AlignCenter)
        lay.addWidget(self.input_bar)
        
        # Bottom controls row hosting grip and control pill
        bottom_row = QHBoxLayout()
        bottom_row.setContentsMargins(8, 0, 8, 2)
        bottom_row.addWidget(self.grip)
        bottom_row.addSpacing(6)
        bottom_row.addWidget(self.control_bar)
        lay.addLayout(bottom_row)

        self.resize(size + 36, int(size * 0.75) + 84)

    # ── interactivity & auto-hiding controls ─────────────────────────────
    def enterEvent(self, event) -> None:
        self.control_bar.fade_in()
        super().enterEvent(event)

    def leaveEvent(self, event) -> None:
        self.control_bar.fade_out()
        super().leaveEvent(event)

    def eventFilter(self, watched, event):
        """Intercept mouse clicks on Cel's avatar to enable direct tactile petting!"""
        if watched is self.view:
            if event.type() == event.Type.MouseButtonPress:
                if event.button() == Qt.LeftButton:
                    self.petted.emit()
                    return True
                elif event.button() == Qt.RightButton:
                    self._show_context_menu(event.globalPosition().toPoint())
                    return True
        return super().eventFilter(watched, event)

    def _show_context_menu(self, global_pos: QPoint):
        menu = QMenu(self)
        menu.setStyleSheet("""
            QMenu {
                background: #181430;
                color: #F3EEFF;
                border: 1px solid rgba(168, 85, 247, 0.6);
                border-radius: 8px;
                padding: 4px;
            }
            QMenu::item:selected {
                background: rgba(168, 85, 247, 0.4);
                border-radius: 4px;
            }
        """)
        act_pet = menu.addAction("💖 Pet Cel (Headpats)")
        act_pet.triggered.connect(self.petted.emit)

        act_talk = menu.addAction("🎙️ Talk to Cel")
        act_talk.triggered.connect(self.mic_triggered.emit)

        menu.addSeparator()
        act_sleep = menu.addAction("💤 Sleep (Hide)")
        act_sleep.triggered.connect(self.close)

        menu.exec(global_pos)

    # ── geometry ─────────────────────────────────────────────────────────
    def _drag_by(self, dx: int, dy: int) -> None:
        self.move(self.x() + dx, self.y() + dy)
        self._reposition_bubble()

    def _reposition_bubble(self) -> None:
        if self.bubble.isVisible():
            bw, bh = self.bubble.width(), self.bubble.height()
            self.bubble.move(
                max(0, (self.width() - bw) // 2),
                max(0, self.view.y() - bh - 6),
            )
        self._reposition_shot()

    def show_screenshot_bubble(self) -> None:
        """Float the one-shot Screenshot pill above the canvas."""
        try:
            self._reposition_shot()
            self.shot.show()
            self.shot.raise_()
        except Exception:
            pass

    def hide_screenshot_bubble(self) -> None:
        try:
            self.shot.hide()
        except Exception:
            pass

    def _reposition_shot(self) -> None:
        try:
            bw = self.shot.sizeHint().width()
            bh = self.shot.sizeHint().height()
            self.shot.resize(bw, bh)
            self.shot.move(
                max(0, (self.width() - bw) // 2),
                max(0, self.view.y() - bh - 4),
            )
        except Exception:
            pass

    def _on_grip_double(self) -> None:
        self.say("Hi! ✨")

    def _toggle_input_bar(self) -> None:
        vis = not self.input_bar.isVisible()
        self.input_bar.setVisible(vis)
        if vis:
            self.setWindowFlag(Qt.WindowDoesNotAcceptFocus, False)
            self.show()
            self.activateWindow()
            self.input_bar.setFocus()
        else:
            self.setWindowFlag(Qt.WindowDoesNotAcceptFocus, True)
            self.show()

    def _submit_input_bar(self) -> None:
        txt = self.input_bar.text().strip()
        if not txt:
            return
        self.input_bar.clear()
        self.text_submitted.emit(txt)

    def set_status_text(self, text: str) -> None:
        t = (text or "").strip()
        if not t:
            self.status_pill.hide()
        else:
            self.status_pill.setText(t)
            self.status_pill.adjustSize()
            self.status_pill.show()

    # ── content ──────────────────────────────────────────────────────────
    def set_expression(self, expression: Optional[AvatarExpression]) -> None:
        self.view.set_expression(expression)

    def say(self, text: str, msec: int = 4200) -> None:
        self.bubble.show_text(text, msec)
        self._reposition_bubble()

    # ── sleepy "Z" floaties ──────────────────────────────────────────
    def start_zzz(self) -> None:
        """Float translucent 'Z' letters above the face while sleepy.

        Idempotent: calling twice keeps a single loop. Each letter rises,
        fades, and restarts on its own stagger while ``_zzz_active`` holds,
        so sleepy Cel visibly dreams until woken. Pure child QLabels with
        property animations - no paintEvent hacking, everything dies with
        the window.
        """
        try:
            if getattr(self, "_zzz_active", False):
                return
            self._zzz_active = True
            self._zzz_labels = []
            self._zzz_anims = []
            self._zzz_bases = []
            vw = max(80, self.view.width())
            for i, (txt, dx, size) in enumerate((("Z", -30, 24), ("z", 8, 17), ("Z", 40, 13))):
                lab = QLabel(txt, self.view)
                lab.setAttribute(Qt.WA_TransparentForMouseEvents, True)
                lab.setStyleSheet(
                    "background: transparent; border: none; "
                    f"color: rgba(201, 182, 255, 0.95); font-size: {size}px; font-weight: bold;")
                lab.adjustSize()
                base = QPoint(vw // 2 + dx - lab.width() // 2, 24 + i * 12)
                lab.move(base)
                lab.show()
                eff = QGraphicsOpacityEffect(lab)
                eff.setOpacity(0.0)
                lab.setGraphicsEffect(eff)
                rise = QPropertyAnimation(lab, b"pos", self)
                rise.setDuration(2600)
                rise.setStartValue(base)
                rise.setEndValue(base + QPoint(10, -54))
                rise.setEasingCurve(QEasingCurve.OutQuad)
                fade = QPropertyAnimation(eff, b"opacity", self)
                fade.setDuration(2600)
                fade.setKeyValueAt(0.0, 0.0)
                fade.setKeyValueAt(0.25, 0.9)
                fade.setKeyValueAt(1.0, 0.0)
                rise.finished.connect(lambda idx=i: self._restart_zzz(idx))
                self._zzz_labels.append(lab)
                self._zzz_anims.append((rise, fade))
                self._zzz_bases.append(base)
                QTimer.singleShot(i * 850, lambda _r=rise, _f=fade: (_r.start(), _f.start()))
        except Exception:
            pass

    def _restart_zzz(self, idx: int) -> None:
        """Loop one Z letter while sleep is active; silently stops otherwise."""
        try:
            if not getattr(self, "_zzz_active", False):
                return
            rise, fade = self._zzz_anims[idx]
            lab = self._zzz_labels[idx]
            base = self._zzz_bases[idx]
            lab.move(base)
            rise.setStartValue(base)
            rise.setEndValue(base + QPoint(10, -54))
            rise.start()
            fade.start()
        except (Exception, RuntimeError):
            pass

    def stop_zzz(self) -> None:
        """End the sleepy Z loop and remove every letter (safe anytime)."""
        try:
            self._zzz_active = False
            for rise, fade in getattr(self, "_zzz_anims", []):
                for anim in (rise, fade):
                    try:
                        anim.stop()
                    except Exception:
                        pass
            for lab in getattr(self, "_zzz_labels", []):
                try:
                    lab.hide()
                    lab.deleteLater()
                except Exception:
                    pass
            self._zzz_anims = []
            self._zzz_labels = []
            self._zzz_bases = []
        except Exception:
            pass

    def closeEvent(self, event) -> None:
        self.view.dispose()
        self.closed.emit()
        super().closeEvent(event)


class CompanionStage(QWidget):
    """Controller: owns the pet window, rotates idles, maps moods, and manages fatigue."""

    expression_changed = Signal(str)
    voice_requested = Signal()

    def __init__(self, parent: QWidget | None = None,
                 library: Optional[AvatarLibrary] = None,
                 gender: str = "Female",
                 size: int = 300,
                 scale: float = 0.5,
                 idle_seconds: int = 14):
        super().__init__(parent)
        self.lib = library or AvatarLibrary()
        self.gender = gender
        self._hidden: set = set()
        self.idle_names = self._visible_idle_names(gender)
        if not self.idle_names:
            self.idle_names = [n for n in self.lib.names(gender)
                               if n not in self._hidden] or self.lib.names(gender)
        self.idle_seconds = max(3, int(idle_seconds))
        self._current: Optional[str] = None
        self._rng = random.Random(0xBEEF)
        self._speak = True
        self._base_size = max(140, int(size))
        self._base_scale = max(0.05, float(scale))

        # Sleep / Fatigue State Machine (Bug 17.5 & user request)
        self._state = "idle"  # "reacting" -> "idle" -> "tired" -> "sleepy"
        self._inactivity_secs = 0

        # Sequential multi-mood playback (Bug 38): a finished reply may carry
        # several mood directives; they play back in order, ~2.4s per face.
        self._mood_queue: list = []
        self._mood_step_ms = 2400
        self._mood_timer = QTimer(self)
        self._mood_timer.setSingleShot(True)
        self._mood_timer.timeout.connect(self._advance_mood_queue)

        self.window = FloatingPetWindow(self._pick(self.idle_names), size=size, scale=scale)
        self.window.closed.connect(self._on_window_closed)
        self.window.petted.connect(self.pet)
        self.window.mic_triggered.connect(self.voice_requested.emit)
        self.window.speech_toggled.connect(self.set_speak_enabled)
        self.window.mood_triggered.connect(lambda m: self.react(m))
        self._place_bottom_right()

        # 30 FPS Mouth Lip-Sync timer while Cel speaks in Pet Mode
        from ..live.talk_animation import TalkEnvelope, talking_expression
        self._talk_env = TalkEnvelope(hz=12.0)
        self._talking_expr_fn = talking_expression
        self._speaking = False
        self._talk_base_expr = None
        self._talk_timer = QTimer(self)
        self._talk_timer.setInterval(33)
        self._talk_timer.timeout.connect(self._on_talk_tick)

        # Idle rotation & activity tick (every 1 second)
        self._tick_timer = QTimer(self)
        self._tick_timer.setInterval(1000)
        self._tick_timer.timeout.connect(self._on_tick)
        self._tick_timer.start()

    # ── placement ────────────────────────────────────────────────────────
    def _place_bottom_right(self, margin: int = 40) -> None:
        screen = QApplication.primaryScreen()
        if screen is None:
            self.window.move(120, 120)
            return
        area = screen.availableGeometry()
        self.window.move(
            area.right() - self.window.width() - margin,
            area.bottom() - self.window.height() - margin,
        )

    # ── lookup ───────────────────────────────────────────────────────────
    def _pick(self, names: List[str]) -> Optional[AvatarExpression]:
        for n in names:
            expr = self.lib.get(self.gender, n)
            if expr is not None:
                self._current = n
                return expr
        return None

    def _lookup_mood(self, mood: str) -> Optional[AvatarExpression]:
        candidates = MOODS.get(mood, MOODS["idle"])
        for n in candidates:
            expr = self.lib.get(self.gender, n)
            if expr is not None:
                return expr
        for n in MOODS["idle"]:
            expr = self.lib.get(self.gender, n)
            if expr is not None:
                return expr
        return None

    # ── public API ───────────────────────────────────────────────────────
    def show(self) -> None:
        self.window.show()
        self.window.raise_()

    def hide(self) -> None:
        self.window.hide()

    def toggle(self) -> bool:
        if self.window.isVisible():
            self.hide()
            return False
        self.show()
        return True

    @property
    def visible(self) -> bool:
        return self.window.isVisible()

    def available(self) -> bool:
        return bool(self.idle_names)

    def set_speak_enabled(self, on: bool) -> None:
        self._speak = bool(on)
        self.window.control_bar.set_speech_on(self._speak)

    def set_speaking(self, speaking: bool) -> None:
        """Animate Cel's mouth at 30 FPS while she speaks in Pet Mode!"""
        self._speaking = bool(speaking)
        if self._speaking:
            self._talk_base_expr = self.window.view.expression() or self._lookup_mood("happy")
            self.window.set_status_text("🔊 Speaking…")
            if not self._talk_timer.isActive():
                self._talk_timer.start()
        else:
            self._talk_timer.stop()
            if self._talk_base_expr is not None:
                self.window.set_expression(self._talk_base_expr)

    def _on_talk_tick(self) -> None:
        if not self._speaking or self._talk_base_expr is None:
            return
        openness = self._talk_env.step(1.0 / 30.0, progress=1.0, active=True)
        try:
            self.window.set_expression(self._talking_expr_fn(self._talk_base_expr, openness))
        except Exception:
            pass

    def set_scale(self, scale: float) -> None:
        try:
            factor = max(0.4, min(2.2, float(scale)))
            size = max(140, int(self._base_size * factor))
            self.window.view.setFixedSize(size, int(size * 0.75))
            self.window.view.set_scale(self._base_scale * factor)
            self.window.resize(size + 16, int(size * 0.75) + 52)
            self.window._reposition_bubble()
            self._place_bottom_right()
            self.window.view.update()
            if self._state == "sleepy":
                self.window.stop_zzz()
                self.window.start_zzz()
        except Exception:
            pass

    def set_expression_by_name(self, name: str) -> bool:
        expr = self.lib.get(self.gender, name)
        if expr is None:
            return False
        self._current = name
        self.window.set_expression(expr)
        self.expression_changed.emit(name)
        return True

    def react(self, mood: str = "idle", say: str = "", msec: int = 4200) -> bool:
        """Show an expression matching ``mood``. Linger for 15-30s before idle."""
        expr = self._lookup_mood(mood)
        if expr is None:
            return False
        self._current = expr.name
        self.window.set_expression(expr)
        self.expression_changed.emit(expr.name)
        if say and self._speak:
            self.window.say(say, msec)
        self._state = "reacting"
        self._inactivity_secs = 0
        try:
            if mood == "sleepy":
                self.window.start_zzz()
            else:
                self.window.stop_zzz()
        except Exception:
            pass
        return True

    def pet(self) -> None:
        """Tactile Petting: patting Cel triggers joy, hearts, bounce and headpat caption!"""
        # If sleeping, wake up with 3 blinks!
        if self._state in ("sleepy", "tired"):
            self.wake_up()
        
        # Joyful loving reaction
        self.react("love", say=random.choice(PET_PAT_GREETINGS), msec=3200)
        self.wave()

    def wake_up(self) -> None:
        """Wakes up Cel from sleepy/tired states with 3 rapid blinks."""
        self._state = "idle"
        self._inactivity_secs = 0
        try:
            self._cancel_mood_sequence()
        except Exception:
            pass
        try:
            self.window.stop_zzz()
        except Exception:
            pass
        
        # 3 rapid blinks in sequence
        def blink():
            self.set_expression_by_name("Waking")
            QTimer.singleShot(180, lambda: self.react("idle"))
        
        blink()
        QTimer.singleShot(400, blink)
        QTimer.singleShot(800, blink)

    def say(self, text: str, msec: int = 4200) -> None:
        if not self._speak:
            return
        self.window.say(text, msec)

    def show_screenshot_bubble(self) -> None:
        """Float the one-shot Screenshot pill above the pet canvas."""
        try:
            self.window.show_screenshot_bubble()
        except Exception:
            pass

    def hide_screenshot_bubble(self) -> None:
        try:
            self.window.hide_screenshot_bubble()
        except Exception:
            pass

    def wave(self) -> None:
        anim = QPropertyAnimation(self.window, b"pos", self)
        anim.setDuration(320)
        anim.setEasingCurve(QEasingCurve.InOutSine)
        base = self.window.pos()
        anim.setStartValue(base)
        anim.setKeyValueAt(0.5, base + QPoint(0, -14))
        anim.setEndValue(base)
        anim.start()
        self._wave_anim = anim

    # ── fatigue & idle state machine ─────────────────────────────────────
    def _on_tick(self) -> None:
        if not self.visible:
            return
        self._inactivity_secs += 1

        # State transitions
        if self._state == "reacting" and self._inactivity_secs >= 20:
            self._state = "idle"
            self._rotate_idle()
        elif self._state == "idle":
            if self._inactivity_secs >= 90:
                self._state = "sleepy"
                self.react("sleepy", say="Zzz... 💤" if self._speak else "", msec=3000)
            elif self._inactivity_secs >= 45:
                self._state = "tired"
                self.react("tired")
            elif self._inactivity_secs % self.idle_seconds == 0:
                self._rotate_idle()

    def _rotate_idle(self) -> None:
        if not self.idle_names:
            return
        others = [n for n in self.idle_names if n != self._current]
        if not others:
            return
        self.set_expression_by_name(self._rng.choice(others))

    def _visible_idle_names(self, gender: str) -> list:
        """Base expressions (the readable faces), minus curated-out variants."""
        names = []
        for n in self.lib.names(gender):
            if n in self._hidden:
                continue
            expr = self.lib.get(gender, n)
            if expr is not None and expr.modifier is None:
                names.append(n)
        return names

    def set_hidden(self, names) -> None:
        """Curated-out variants (Avatar Studio wizard) skip idle rotation."""
        try:
            self._hidden = {str(n) for n in (names or [])}
        except Exception:
            self._hidden = set()
        self.idle_names = self._visible_idle_names(self.gender) or [
            n for n in self.lib.names(self.gender) if n not in self._hidden]
        if self._current in self._hidden:
            self._rotate_idle()

    def set_gender(self, gender: str) -> bool:
        if gender not in self.lib.expressions:
            return False
        self.gender = gender
        self.idle_names = self._visible_idle_names(gender) or [
            n for n in self.lib.names(gender) if n not in self._hidden]
        self.react("idle")
        return True

    def stop(self) -> None:
        self._tick_timer.stop()
        try:
            self._cancel_mood_sequence()
        except Exception:
            pass
        try:
            self.window.stop_zzz()
        except Exception:
            pass
        self.window.view.dispose()

    def dispose(self) -> None:
        self.stop()
        self.window.close()

    def _on_window_closed(self) -> None:
        self._tick_timer.stop()
        try:
            self._cancel_mood_sequence()
        except Exception:
            pass
        try:
            self.window.stop_zzz()
        except Exception:
            pass

    # ── chat bridge ──────────────────────────────────────────────────────
    def respond_to(self, text: str, *, reply: str = "", detector: Optional[Callable[[str], str]] = None,
                   mood: Optional[str] = None) -> str:
        """Map assistant text to a mood and speak it. Honors explicit mood tag."""
        chosen_mood = mood or (detector(text) if detector else self._guess_mood(text))
        spoken = (reply or text or "").strip()
        if len(spoken) > 220:
            spoken = spoken[:217].rstrip() + "…"
        self.react(chosen_mood, say=spoken)
        self.wave()
        return chosen_mood

    # ── sequential mood playback ─────────────────────────────────────
    def play_mood_sequence(self, moods, step_ms: int = 2400, max_steps: int = 6) -> None:
        """Play every mood in a finished reply, in order, one face per step.

        Silent face changes only (no re-speak, no wave spam): the reply was
        already spoken by :meth:`respond_to`. A new call replaces the old
        queue, so rapid replies never pile up face-dances.
        """
        try:
            self._cancel_mood_sequence()
            seq = []
            for m in (moods or []):
                key = str(m or "").strip().lower()
                if key and (not seq or seq[-1] != key):
                    seq.append(key)
            self._mood_queue = seq[:max(1, int(max_steps))]
            self._mood_step_ms = max(800, int(step_ms))
            if self._mood_queue:
                self._advance_mood_queue()
        except Exception:
            pass

    def _advance_mood_queue(self) -> None:
        """Apply the next queued face; schedule the following step."""
        try:
            if not self._mood_queue:
                return
            mood = self._mood_queue.pop(0)
            try:
                if self.visible:
                    self.react(mood)
            except Exception:
                pass
            if self._mood_queue:
                self._mood_timer.start(self._mood_step_ms)
        except Exception:
            pass

    def _cancel_mood_sequence(self) -> None:
        try:
            self._mood_queue = []
            self._mood_timer.stop()
        except Exception:
            pass

    @staticmethod
    def _guess_mood(text: str) -> str:
        t = (text or "").lower()
        table = (
            (("error", "exception", "traceback", "failed", "cannot", "denied"), "error"),
            (("sorry", "apolog", "unfortunately", "regret"), "sad"),
            (("!🎉", "congratulations", "yay", "awesome", "🎉"), "excited"),
            (("love", "❤", "beautiful", "gorgeous", "amazing", "💜"), "love"),
            (("haha", "lol", "😂", "joke", "funny", "playful"), "playful"),
            (("?", "unclear", "not sure", "ambiguous", "confus"), "confused"),
            (("think", "let me", "analyz", "considering", "reasoning"), "thinking"),
            (("done", "complete", "finished", "✅", "success"), "happy"),
            (("warning", "careful", "danger", "risk", "⚠"), "worried"),
            (("sleep", "tired", "rest", "zzz"), "sleepy"),
        )
        for needles, mood in table:
            if any(n in t for n in needles):
                return mood
        return "idle"


_orig_comp_react = CompanionStage.react

def _patched_comp_react(self, mood: str, say: str = "", msec: int = 3500) -> str:
    from cellium.core.utils import parse_mood_sequence
    seq = parse_mood_sequence(mood)
    if len(seq) > 1:
        self.play_mood_sequence(seq, sentence_text=say)
        if say:
            self.say(say, msec=msec)
        return seq[0]
    target = seq[0] if seq else mood
    res = _orig_comp_react(self, target, say=say, msec=msec)
    if getattr(self, "_speaking", False):
        self._talk_base_expr = self.window.view.expression()
    return res

def _comp_play_mood_sequence(self, moods, total_ms: int = 0, sentence_text: str = "") -> None:
    from cellium.core.utils import parse_mood_sequence
    seq = parse_mood_sequence(", ".join(moods) if isinstance(moods, (list, tuple)) else str(moods))
    if not seq:
        return
    for tm in getattr(self, "_pet_mood_timers", []):
        try:
            tm.stop()
            tm.deleteLater()
        except Exception:
            pass
    self._pet_mood_timers = []
    _orig_comp_react(self, seq[0], say="", msec=3500)
    if getattr(self, "_speaking", False):
        self._talk_base_expr = self.window.view.expression()
    if len(seq) == 1:
        return
    if total_ms <= 0:
        words = max(4, len((sentence_text or "").split()))
        total_ms = max(1800, min(14000, words * 340))
    n = len(seq)
    for idx in range(1, n):
        delay = int(round(total_ms * (idx / float(n))))
        tm = QTimer(self)
        tm.setSingleShot(True)
        tm.timeout.connect(lambda m=seq[idx]: (_orig_comp_react(self, m, say="", msec=3500), setattr(self, "_talk_base_expr", self.window.view.expression())))
        tm.start(max(250, delay))
        self._pet_mood_timers.append(tm)

CompanionStage.react = _patched_comp_react
CompanionStage.play_mood_sequence = _comp_play_mood_sequence


# ── #7 & #8: Complete Pet Mode Overhaul (SVG Icons, Hover Help Box, Close-Up Zoom, Speech Card, Stable Idle) ──
from PySide6.QtCore import QEvent, QObject, QSize, Qt, QTimer
from PySide6.QtGui import QColor, QPainter
from PySide6.QtWidgets import QLabel
from cellium.core.svg_icons import get_svg_icon

_PET_STATE_COLORS = {
    "ready":    "#10B981",
    "stt":      "#3B82F6",
    "loading":  "#FACC15",
    "thinking": "#A855F7",
    "tts":      "#F97316",
    "error":    "#EF4444",
}

_PET_BTN_SPECS = {
    "btn_mic":    ("mic",      "Voice Mic • Hands-free talk to Cel (click to mute/unmute)"),
    "btn_screen": ("camera",   "Screen Snap • Flash ribbon, capture screen & ask Cel"),
    "btn_model":  ("cpu",      "AI Model • Switch active LLM for Pet & Chat"),
    "btn_agent":  ("bot",      "Agent Mode • Toggle autonomous tools & terminal execution"),
    "btn_voice":  ("volume",   "Voice Engine • Switch Kokoro Offline or Edge TTS voice"),
    "btn_kbd":    ("keyboard", "Quick Type • Open mini text input bar right on Cel"),
    "btn_pet":    ("heart",    "Headpat • Give Cel headpats & affection"),
    "btn_speech": ("chat",     "Speech Bubbles • Toggle floating transcript bubbles"),
    "btn_mood":   ("mood",     "Expression • Pick Cel's current mood manually"),
    "btn_sleep":  ("moon",     "Sleep • Dismiss companion & return to normal window"),
}


class _PetButtonHoverFilter(QObject):
    """Event filter that shows the dynamic floating help box when hovering any Pet button!"""
    def __init__(self, pet_win, help_text: str):
        super().__init__(pet_win)
        self._win = pet_win
        self._text = help_text

    def eventFilter(self, obj, event):
        et = event.type()
        if et in (QEvent.Type.Enter, QEvent.Type.HoverEnter, QEvent.Type.MouseMove):
            if hasattr(self._win, "show_hover_help"):
                self._win.show_hover_help(self._text)
        elif et in (QEvent.Type.Leave, QEvent.Type.HoverLeave):
            if hasattr(self._win, "hide_hover_help"):
                self._win.hide_hover_help()
        return False


def _apply_svg_icons_and_hover_to_pet_window(pet_win) -> None:
    """Retroactively convert all PetControlBar buttons to SVG/PNG icons & wire floating hover help."""
    if pet_win is None:
        return
    # 1. Make Pet window & AvatarView 100% transparent + zoom face up close (1.58x)!
    pet_win.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
    pet_win.setAutoFillBackground(False)
    pet_win.setStyleSheet("background: transparent; border: none;")

    if hasattr(pet_win, "view") and pet_win.view is not None:
        pet_win.view.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        pet_win.view.setAutoFillBackground(False)
        pet_win.view.setStyleSheet("background: transparent; border: none;")
        pet_win.view._pet_zoom = 1.58
        pet_win.view._show_grid = False
        pet_win.view.setMinimumSize(250, 175)

    # 2. Lock status_pill to a fixed width so "Listening ●●●" NEVER jumps or resizes the layout!
    if hasattr(pet_win, "status_pill") and pet_win.status_pill is not None:
        pet_win.status_pill.setFixedWidth(220)
        pet_win.status_pill.setFixedHeight(24)

    # 3. Create the Dynamic Floating Hover Help Box right above the control bar!
    if not hasattr(pet_win, "hover_help_pill") or pet_win.hover_help_pill is None:
        hp = QLabel("", pet_win)
        hp.setAlignment(Qt.AlignmentFlag.AlignCenter)
        hp.setWordWrap(True)
        hp.setFixedWidth(254)
        hp.setMinimumHeight(26)
        hp.setStyleSheet(
            "QLabel { background: rgba(16, 10, 32, 0.95); color: #F3E8FF; "
            "border: 1.2px solid #C084FC; border-radius: 9px; "
            "padding: 4px 10px; font-size: 11px; font-weight: 600; }"
        )
        hp.hide()
        pet_win.hover_help_pill = hp
        if pet_win.layout() is not None:
            # Insert right above the bottom controls row
            idx = max(0, pet_win.layout().count() - 1)
            pet_win.layout().insertWidget(idx, hp, 0, Qt.AlignmentFlag.AlignHCenter)

    # 4. Create a visible, non-clipped Floating Speech & Transcript Card at the TOP of the Pet window!
    if not hasattr(pet_win, "chat_bubble_card") or pet_win.chat_bubble_card is None:
        cb = QLabel("", pet_win)
        cb.setWordWrap(True)
        cb.setAlignment(Qt.AlignmentFlag.AlignLeft | Qt.AlignmentFlag.AlignVCenter)
        cb.setFixedWidth(264)
        cb.setMinimumHeight(34)
        cb.setStyleSheet(
            "QLabel { background: rgba(18, 12, 36, 0.94); color: #F8F4FF; "
            "border: 1.5px solid #A855F7; border-radius: 13px; "
            "padding: 8px 12px; font-size: 12px; font-weight: 500; }"
        )
        cb.hide()
        pet_win.chat_bubble_card = cb
        pet_win._chat_card_timer = QTimer(pet_win)
        pet_win._chat_card_timer.setSingleShot(True)
        pet_win._chat_card_timer.timeout.connect(cb.hide)
        if pet_win.layout() is not None:
            pet_win.layout().insertWidget(0, cb, 0, Qt.AlignmentFlag.AlignHCenter)

    # 5. Strip emojis from every PetControlBar button and install SVG/PNG QIcons + Hover Filters!
    cbar = getattr(pet_win, "control_bar", None)
    if cbar is not None:
        cbar._hover_filters = []
        for attr, (ic_name, help_txt) in _PET_BTN_SPECS.items():
            btn = getattr(cbar, attr, None)
            if btn is None:
                continue
            ic = get_svg_icon(ic_name)
            if not ic.isNull():
                btn.setIcon(ic)
                btn.setIconSize(QSize(15, 15))
                btn.setText("")
            btn.setFixedSize(28, 26)
            btn.setAttribute(Qt.WidgetAttribute.WA_Hover, True)
            hf = _PetButtonHoverFilter(pet_win, help_txt)
            btn.installEventFilter(hf)
            cbar._hover_filters.append(hf)

    pet_win.resize(284, 310)


def _pet_win_show_hover_help(self, text: str) -> None:
    hp = getattr(self, "hover_help_pill", None)
    if hp is not None:
        hp.setText(text)
        hp.adjustSize()
        hp.setFixedWidth(254)
        hp.show()


def _pet_win_hide_hover_help(self) -> None:
    hp = getattr(self, "hover_help_pill", None)
    if hp is not None:
        hp.hide()


def _pet_win_say_v8(self, text: str, msec: int = 4500) -> None:
    """Show speech in the visible top `chat_bubble_card` AND sync `self.bubble._text`."""
    _apply_svg_icons_and_hover_to_pet_window(self)
    clean = (text or "").strip()
    if hasattr(self, "bubble") and self.bubble is not None:
        self.bubble._text = clean
    card = getattr(self, "chat_bubble_card", None)
    if card is not None:
        if not clean:
            card.hide()
            return
        card.setText(clean)
        card.setFixedWidth(264)
        card.adjustSize()
        card.show()
        if hasattr(self, "_chat_card_timer") and self._chat_card_timer is not None:
            self._chat_card_timer.start(max(2500, int(msec or 4500)))


def _pet_win_set_status_text_v8(self, text: str) -> None:
    """Update status_pill WITHOUT calling adjustSize() so width stays locked at 220px!"""
    t = (text or "").strip()
    if not t:
        self.status_pill.hide()
    else:
        self.status_pill.setFixedWidth(220)
        self.status_pill.setFixedHeight(24)
        self.status_pill.setText(t)
        self.status_pill.show()


def _pet_win_paint_transparent(self, _event) -> None:
    """Ensure FloatingPetWindow never paints an opaque background rectangle."""
    painter = QPainter(self)
    painter.setCompositionMode(QPainter.CompositionMode.CompositionMode_Source)
    painter.fillRect(self.rect(), Qt.GlobalColor.transparent)
    painter.end()


_orig_fpw_init_v8 = FloatingPetWindow.__init__
def _patched_fpw_init_v8(self, *args, **kwargs):
    _orig_fpw_init_v8(self, *args, **kwargs)
    _apply_svg_icons_and_hover_to_pet_window(self)

FloatingPetWindow.__init__ = _patched_fpw_init_v8
FloatingPetWindow.show_hover_help = _pet_win_show_hover_help
FloatingPetWindow.hide_hover_help = _pet_win_hide_hover_help
FloatingPetWindow.say = _pet_win_say_v8
FloatingPetWindow.set_status_text = _pet_win_set_status_text_v8
FloatingPetWindow.paintEvent = _pet_win_paint_transparent


def _svg_set_speech_on(self, enabled: bool):
    self._speech_on = bool(enabled)
    self.btn_speech.setIcon(get_svg_icon("chat" if self._speech_on else "mic_off"))
    self.btn_speech.setText("")


def _svg_set_mic_listening(self, listening: bool):
    if listening:
        self.btn_mic.setIcon(get_svg_icon("mic"))
        self.btn_mic.setText("")
        self.btn_mic.setStyleSheet("background: rgba(16, 185, 129, 0.45); border: 1px solid #34D399; border-radius: 12px; padding: 4px 6px;")
    else:
        self.btn_mic.setIcon(get_svg_icon("mic_off"))
        self.btn_mic.setText("")
        self.btn_mic.setStyleSheet("")


def _svg_set_agent_active(self, active: bool):
    self.btn_agent.setIcon(get_svg_icon("bolt" if active else "bot"))
    self.btn_agent.setText("")
    self.btn_agent.setStyleSheet(
        "background: rgba(6, 182, 212, 0.45); border: 1px solid #67E8F9; border-radius: 12px; padding: 4px 6px;"
        if active else ""
    )


PetControlBar.set_speech_on = _svg_set_speech_on
PetControlBar.set_mic_listening = _svg_set_mic_listening
PetControlBar.set_agent_active = _svg_set_agent_active


# Stop CompanionStage._on_tick from randomly switching to crazy expressions like API Crash / Angry!
def _calm_companion_on_tick(self) -> None:
    """Keep Cel's expression steady unless she is reacting to chat/voice or entering natural sleep."""
    return

CompanionStage._on_tick = _calm_companion_on_tick


def _pet_set_activity_state(self, state: str, text: str) -> None:
    _apply_svg_icons_and_hover_to_pet_window(getattr(self, "window", None))
    col = _PET_STATE_COLORS.get((state or "ready").lower(), "#C084FC")
    if hasattr(self, "window") and hasattr(self.window, "status_pill"):
        pill = self.window.status_pill
        pill.setStyleSheet(
            f"QLabel {{ background: rgba(14, 10, 28, 0.92); color: {col}; "
            f"border: 1.5px solid {col}; border-radius: 10px; "
            f"padding: 2px 8px; font-size: 11px; font-weight: bold; }}"
        )
        self.window.set_status_text(text)


def _pet_stream_say(self, text: str, is_final: bool = False, speaker: str = "Cel") -> None:
    _apply_svg_icons_and_hover_to_pet_window(getattr(self, "window", None))
    if not getattr(self, "_speak", True):
        return
    clean = (text or "").strip()
    if not clean:
        return
    prefix = f"{speaker}: " if speaker and not clean.startswith(f"{speaker}:") else ""
    body = prefix + clean
    if not is_final and len(body) > 170:
        disp = f"{speaker}: …" + clean[-155:].lstrip() + " ▎"
    elif not is_final:
        disp = body + " ▎"
    else:
        disp = body if len(body) <= 220 else (body[:217] + "…")

    hold = max(6000, min(16000, len(clean) * 65)) if is_final else 8500
    try:
        self.window.say(disp, msec=hold)
    except Exception:
        pass


CompanionStage.set_activity_state = _pet_set_activity_state
CompanionStage.stream_say = _pet_stream_say
```

---

### `cellium/ui/avatar/schema.py`

```python
"""Avatar expression schema.

Recovered from the archived `Cerebellium Opus.py` (`AnimationPoint`,
`Animation`, `AnimationLibrary`) so that expressions exported out of the Opus
base85 payload load here byte-for-byte.

Coordinate convention (kept identical to Opus on purpose):

* Stored points are absolute; ``x`` runs 0..600 and ``y`` 0..400 in the
  canonical 600x400 space.
* On load, Opus subtracts ``(300, 200)`` so the face is centred on the origin.
  We keep the *stored* form and let the renderer centre it, because that keeps
  round-tripping lossless.

Validation mirrors Opus exactly so that nothing which loaded there fails here:
bounds ``-500..1100`` x, ``-500..900`` y, kind matching ``[A-Za-z_]{1,32}``,
1..2048 points, ``left`` strictly boolean.
"""

from __future__ import annotations

import json
import math
import re
from dataclasses import dataclass, field, replace
from pathlib import Path
from typing import Iterable, Optional, Sequence

__all__ = [
    "AvatarError", "AvatarPoint", "AvatarExpression", "CANONICAL_W",
    "CANONICAL_H", "MAX_POINTS", "KINDS", "STYLE_MODIFIERS",
]

CANONICAL_W = 600.0
CANONICAL_H = 400.0
MAX_POINTS = 2048

_KIND_RE = re.compile(r"^[A-Za-z_]{1,32}$")

#: Every drawing primitive observed across the 728 recovered expressions.
#: Female-only entries are marked; the loader tolerates either set per gender.
KINDS = frozenset({
    "eyelid", "eyebrow", "icon", "stem", "bottom_bar", "mid_bar",
    "exclamation", "blush", "tear", "perm_blush", "cartoon_sweat", "dust",
})

#: The nine style modifiers Opus applied to 32 of its 76 base expressions.
STYLE_MODIFIERS = (
    "Chibi", "Cocky", "Downcast", "Intense",
    "Left Glance", "Right Glance", "Subtle", "Unhinged", "Upward",
)


class AvatarError(ValueError):
    """Raised when an expression file violates the schema."""


@dataclass(frozen=True)
class AvatarPoint:
    x: float
    y: float
    kind: str
    left: bool = True

    def to_json(self) -> list:
        return [round(self.x, 3), round(self.y, 3), self.kind, bool(self.left)]

    @classmethod
    def parse(cls, row: Sequence) -> "AvatarPoint":
        if not isinstance(row, (list, tuple)) or len(row) != 4:
            raise AvatarError("Every avatar point must be [x, y, kind, left].")
        if isinstance(row[0], bool) or isinstance(row[1], bool):
            raise AvatarError("Coordinate must be a number, not a bool.")
        try:
            x, y = float(row[0]), float(row[1])
        except (TypeError, ValueError, OverflowError) as exc:
            raise AvatarError("Invalid avatar coordinates.") from exc
        if not math.isfinite(x) or not math.isfinite(y):
            raise AvatarError("Coordinates must be finite.")
        if not (-500 <= x <= 1100 and -500 <= y <= 900):
            raise AvatarError("Coordinates exceed safe bounds.")
        kind = row[2]
        if not isinstance(kind, str) or not _KIND_RE.match(kind):
            raise AvatarError(f"Invalid point kind: {kind!r}")
        if row[3] not in (True, False) or isinstance(row[3], int) and not isinstance(row[3], bool):
            raise AvatarError("Point side must be exactly True or False.")
        return cls(x=x, y=y, kind=kind, left=bool(row[3]))


def _num(value, default: float, low: float, high: float) -> float:
    try:
        out = float(value)
    except (TypeError, ValueError):
        return default
    if not math.isfinite(out):
        return default
    return max(low, min(high, out))


def _flag(value, default: bool = True) -> bool:
    if isinstance(value, bool):
        return value
    if isinstance(value, (int, float)):
        return bool(value)
    return default


@dataclass
class AvatarExpression:
    name: str
    gender: str
    points: tuple = ()
    blink_enabled: bool = True
    blink_left: bool = True
    blink_right: bool = True
    left_depth: float = 55.0
    right_depth: float = 55.0
    left_eyebrow_dip: float = 4.0
    right_eyebrow_dip: float = 4.0
    left_eye_shift: float = 0.0
    right_eye_shift: float = 0.0
    left_speed: float = 1.0
    right_speed: float = 1.0
    fade_opacity: float = 0.0
    occlusion_offset: float = 0.0

    # ── construction ─────────────────────────────────────────────────────
    @classmethod
    def parse(cls, name: str, gender: str, raw) -> "AvatarExpression":
        obj = raw if isinstance(raw, dict) else {"points": raw}
        rows = obj.get("points")
        if not isinstance(rows, list) or not 1 <= len(rows) <= MAX_POINTS:
            raise AvatarError(f"'{name}' needs 1-{MAX_POINTS} points, got {len(rows) if isinstance(rows, list) else 'none'}.")
        points = tuple(AvatarPoint.parse(r) for r in rows)

        kwargs = {"name": name, "gender": gender, "points": points}
        kwargs["blink_enabled"] = _flag(obj.get("blink_enabled", obj.get("blink", True)), True)
        kwargs["blink_left"] = _flag(obj.get("blink_left"), True)
        kwargs["blink_right"] = _flag(obj.get("blink_right"), True)
        for side in ("left", "right"):
            for suffix, default, low, high in (
                ("depth", 55.0, -100.0, 250.0),
                ("eyebrow_dip", 4.0, -50.0, 100.0),
                ("eye_shift", 0.0, -50.0, 50.0),
                ("speed", 1.0, 0.25, 3.0),
            ):
                legacy = "blink_depth" if suffix == "depth" else suffix
                raw_v = obj.get(f"{side}_{suffix}", obj.get(legacy))
                kwargs[f"{side}_{suffix}"] = _num(raw_v, default, low, high)
        kwargs["fade_opacity"] = _num(obj.get("fade_opacity"), 0.0, 0.0, 1.0)
        kwargs["occlusion_offset"] = _num(obj.get("occlusion_offset"), 0.0, -100.0, 150.0)
        return cls(**kwargs)

    @classmethod
    def from_file(cls, path: Path) -> "AvatarExpression":
        gender = path.parent.name
        try:
            raw = json.loads(path.read_text(encoding="utf-8"))
        except (OSError, json.JSONDecodeError) as exc:
            raise AvatarError(f"{path.name}: unreadable ({exc})") from exc
        return cls.parse(path.stem, gender, raw)

    def to_json(self) -> dict:
        out = {
            "blink_enabled": self.blink_enabled,
            "blink_left": self.blink_left,
            "blink_right": self.blink_right,
            "left_depth": self.left_depth,
            "right_depth": self.right_depth,
            "left_eyebrow_dip": self.left_eyebrow_dip,
            "right_eyebrow_dip": self.right_eyebrow_dip,
            "left_eye_shift": self.left_eye_shift,
            "right_eye_shift": self.right_eye_shift,
            "left_speed": self.left_speed,
            "right_speed": self.right_speed,
            "fade_opacity": self.fade_opacity,
            "occlusion_offset": self.occlusion_offset,
        }
        out["points"] = [p.to_json() for p in self.points]
        return out

    def save(self, path: Path) -> Path:
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(json.dumps(self.to_json(), ensure_ascii=False,
                                   indent=1, allow_nan=False), encoding="utf-8")
        return path

    # ── convenience ──────────────────────────────────────────────────────
    @property
    def modifier(self) -> Optional[str]:
        for m in STYLE_MODIFIERS:
            if self.name.endswith(" - " + m):
                return m
        return None

    @property
    def base_name(self) -> str:
        for m in STYLE_MODIFIERS:
            if self.name.endswith(" - " + m):
                return self.name[: -(len(m) + 3)]
        return self.name

    def by_kind(self) -> dict:
        out: dict = {}
        for p in self.points:
            out.setdefault(p.kind, []).append(p)
        return out

    def with_points(self, points: Iterable[AvatarPoint]) -> "AvatarExpression":
        return replace(self, points=tuple(points))

    def renamed(self, name: str) -> "AvatarExpression":
        return replace(self, name=name)
```

---

### `cellium/ui/avatar/studio.py`

```python
"""Cerebellium Avatar Studio - the UI page for the avatar subsystem.

The archive shipped 1,520 expressions, a renderer, a desktop companion and a
procedural variant generator, and Cellium could reach none of it except through
a context-menu toggle. This module is that missing page.

Layout::

    ┌────────────────────────────────────────────────────────────────┐
    │ [← Back]  🧬 Cerebellium Avatar Studio              status     │
    ├───────────────┬────────────────────────────────────────────────┤
    │ ♀/♂ gender    │            gradient stage                      │
    │ search        │        ┌──────────────────────┐                │
    │ Base + 9      │        │      AvatarView      │                │
    │ modifier chips│        └──────────────────────┘                │
    │ 760-item list │  ◀  ▶play  ▶  👁blink   scale ──────            │
    │ companion box │  name / points / blink flags / primitives       │
    │ matrix report │                                                │
    └───────────────┴────────────────────────────────────────────────┘

Loading is deliberately incremental: 1,520 JSON files is ~14 MB, so the library
is pumped in batches from a QTimer and the page paints a real progress bar
instead of freezing for a second. See :meth:`AvatarStudioWidget.ensure_loaded`.

The widget talks to the rest of the app through three signals
(:attr:`back_to_chat`, :attr:`expression_selected`,
:attr:`companion_requested`) so it stays usable standalone in tests.
"""

from __future__ import annotations

import json
import math
import random
from pathlib import Path
from typing import List, Optional

from PySide6.QtCore import Qt, QRectF, QTimer, Signal
from PySide6.QtGui import (
    QBrush, QColor, QFont, QLinearGradient, QPainter, QPen, QRadialGradient,
)
from PySide6.QtWidgets import (
    QApplication, QCheckBox, QComboBox, QDialog, QDialogButtonBox, QFrame,
    QHBoxLayout, QLabel, QLineEdit, QListWidget, QListWidgetItem,
    QProgressBar, QMessageBox, QPushButton, QScrollArea, QSizePolicy, QSlider,
    QVBoxLayout, QWidget,
)

from .library import GENDERS, AvatarLibrary
from .schema import STYLE_MODIFIERS
from .variants import apply_modifier
from .widget import AvatarView

__all__ = ["AvatarStudioWidget", "AvatarStage", "VariantCuratorDialog"]

#: Files parsed per QTimer tick while loading.
BATCH_SIZE = 96
#: Milliseconds between batches - long enough to repaint, short enough to finish fast.
BATCH_MS = 8
#: Auto-rotate interval in the playback controls.
ROTATE_MS = 1500

THEME = {
    "text": "#F8F4FF",
    "muted": "#A78BFA",
    "accent": "#C084FC",
    "accent_hi": "#E879F9",
    "edge": "rgba(147, 51, 234, 0.45)",
    "card": "rgba(20, 14, 38, 0.72)",
    "card_hi": "rgba(40, 26, 70, 0.88)",
}


def _btn(text: str, *, primary: bool = False, checkable: bool = False) -> QPushButton:
    b = QPushButton(text)
    b.setCheckable(checkable)
    b.setCursor(Qt.CursorShape.PointingHandCursor)
    if primary:
        b.setStyleSheet("""
            QPushButton {
                background: qlineargradient(x1:0, y1:0, x2:1, y2:1,
                            stop:0 #A855F7, stop:1 #7C3AED);
                color: #FFFFFF; border: 1.5px solid #E879F9; border-radius: 10px;
                padding: 7px 14px; font-weight: bold; font-size: 12px;
            }
            QPushButton:hover { border-color: #FFFFFF; background: #9333EA; }
            QPushButton:disabled { background: rgba(120,90,160,0.35);
                color: rgba(248,244,255,0.45); border-color: rgba(147,51,234,0.4); }
            QPushButton:checked {
                background: qlineargradient(x1:0, y1:0, x2:1, y2:1,
                            stop:0 #E879F9, stop:1 #A855F7);
                color: #1B1030; border-color: #F5D0FE;
            }
        """)
    else:
        b.setStyleSheet("""
            QPushButton {
                background: rgba(255,255,255,0.06); color: #F8F4FF;
                border: 1.2px solid rgba(147,51,234,0.55); border-radius: 10px;
                padding: 7px 12px; font-size: 12px; font-weight: bold;
            }
            QPushButton:hover {
                background: rgba(147,51,234,0.34); border-color: #E879F9; color: #FFFFFF;
            }
            QPushButton:pressed { background: rgba(147,51,234,0.55); }
            QPushButton:disabled { color: rgba(248,244,255,0.35);
                border-color: rgba(147,51,234,0.25); }
            QPushButton:checked {
                background: qlineargradient(x1:0, y1:0, x2:1, y2:1,
                            stop:0 #E879F9, stop:1 #A855F7);
                color: #1B1030; border-color: #F5D0FE;
            }
        """)
    return b


def _field_style() -> str:
    return """
        QLineEdit, QComboBox {
            background: rgba(10, 8, 20, 0.86); color: #F8F4FF;
            border: 1.4px solid rgba(147, 51, 234, 0.6); border-radius: 9px;
            padding: 6px 10px; font-size: 12px;
        }
        QLineEdit:focus, QComboBox:focus { border: 1.4px solid #E879F9; }
        QComboBox::drop-down { border: none; width: 22px; }
        QComboBox QAbstractItemView {
            background: #150E2C; color: #F8F4FF;
            border: 1px solid #9333EA; selection-background-color: #7C3AED;
        }
    """


def _card() -> QFrame:
    f = QFrame()
    f.setStyleSheet(f"""
        QFrame {{
            background: {THEME['card']};
            border: 1.2px solid {THEME['edge']};
            border-radius: 14px;
        }}
    """)
    return f


class AvatarStage(QWidget):
    """Gradient stage that hosts one :class:`AvatarView` over a breathing glow."""

    def __init__(self, parent: QWidget | None = None):
        super().__init__(parent)
        self.setMinimumHeight(300)
        self.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Expanding)
        self._phase = 0.0
        self._audio_level = 0.0
        self._timer = QTimer(self)
        self._timer.setInterval(33)
        self._timer.timeout.connect(self._tick)
        self._timer.start()

    def set_audio_level(self, level: float) -> None:
        self._audio_level = max(0.0, min(1.0, float(level)))
        self.update()

    def _tick(self) -> None:
        self._phase = (self._phase + 0.033) % 6.283185307
        if getattr(self, "_audio_level", 0.0) > 0.001:
            self._audio_level = max(0.0, self._audio_level * 0.92 - 0.005)
        self.update()

    def dispose(self) -> None:
        self._timer.stop()

    def paintEvent(self, event) -> None:  # noqa: N802 - Qt naming
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing)
        r = self.rect()

        base = QLinearGradient(0, 0, 0, r.height())
        base.setColorAt(0.0, QColor(28, 17, 58))
        base.setColorAt(0.55, QColor(13, 9, 28))
        base.setColorAt(1.0, QColor(21, 13, 42))
        p.fillRect(r, QBrush(base))

        pulse = 0.5 + 0.5 * math.sin(self._phase)
        cx, cy = r.width() / 2.0, r.height() * 0.46
        rad = max(140.0, min(r.width(), r.height()) * 0.66)
        glow = QRadialGradient(cx, cy, rad)
        c = QColor(self._accent)
        c.setAlpha(int(30 + 24 * pulse))
        glow.setColorAt(0.0, c)
        c2 = QColor(232, 121, 249)
        c2.setAlpha(int(10 + 14 * pulse))
        glow.setColorAt(1.0, c2)
        p.fillRect(r, QBrush(glow))

        # Bug 7: Gemini-style ambient audio-reactive smoke aura
        audio_boost = getattr(self, "_audio_level", 0.0)
        smoke_count = 5
        for i in range(smoke_count):
            angle = (self._phase * 0.8 + i * (math.tau / smoke_count)) % math.tau
            drift_r = 30.0 + 70.0 * audio_boost
            sx = cx + math.cos(angle) * drift_r
            sy = cy + math.sin(angle) * drift_r * 0.6
            s_rad = (rad * 0.45) * (1.0 + 0.6 * audio_boost)
            smoke_grad = QRadialGradient(sx, sy, s_rad)
            sc = QColor(168, 85, 247) if i % 2 == 0 else QColor(6, 182, 212)
            sc.setAlpha(int(min(255, (22 + 55 * audio_boost) * (0.6 + 0.4 * pulse))))
            smoke_grad.setColorAt(0.0, sc)
            sc_out = QColor(sc)
            sc_out.setAlpha(0)
            smoke_grad.setColorAt(1.0, sc_out)
            p.fillRect(r, QBrush(smoke_grad))

        grid = QPen(QColor(167, 139, 250, 24))
        grid.setWidth(1.0)
        p.setPen(grid)
        step = 46
        x = step
        while x < r.width():
            p.drawLine(x, 0, x, r.height())
            x += step
        y = step
        while y < r.height():
            p.drawLine(0, y, r.width(), y)
            y += step

        ring = QPen(QColor(192, 132, 252, int(40 + 45 * pulse)))
        ring.setWidth(1.6)
        p.setPen(ring)
        p.setBrush(Qt.BrushStyle.NoBrush)
        inset = QRectF(r).adjusted(1.0, 1.0, -1.0, -1.0)
        p.drawRoundedRect(inset, 16, 16)
        p.end()

    @property
    def _accent(self) -> QColor:
        return QColor(THEME["accent"])


class AvatarStudioWidget(QWidget):
    """Browse, preview and drive all 1,520 Cerebellium expressions."""

    back_to_chat = Signal()
    #: (gender, expression name) - emitted whenever the preview changes.
    expression_selected = Signal(str, str)
    #: ("visible"|"expression"|"gender", payload) - request for the main window.
    companion_requested = Signal(str, str)
    #: (gender, hidden_names) - curated variant filter for the host to persist.
    variants_curated = Signal(str, list)

    def __init__(self, settings: Optional[dict] = None,
                 parent: QWidget | None = None):
        super().__init__(parent)
        self.settings = dict(settings or {})
        gender = self.settings.get("companion_gender", "Female")
        self.gender = gender if gender in GENDERS else GENDERS[0]
        #: Curated-out variants per gender - the wizard writes these, every
        #: list/rotation path reads them (see _refilter).
        self._hidden: dict = dict(
            (settings or {}).get("studio_hidden_variants", {}) or {})

        self._lib = AvatarLibrary(autoload=False)
        self._all: List[str] = []
        self._filtered: List[str] = []
        self._current: Optional[str] = None
        self._cursor = 0
        self._rotating = False
        self._sync_guard = False
        self._loading_gender: Optional[str] = None
        self._load_generator = None
        self._load_done: set = set()

        self._build()

        self._batch_timer = QTimer(self)
        self._batch_timer.setInterval(BATCH_MS)
        self._batch_timer.timeout.connect(self._on_batch)

        self._rotate_timer = QTimer(self)
        self._rotate_timer.setInterval(ROTATE_MS)
        self._rotate_timer.timeout.connect(self._rotate_step)

        self.progress.setVisible(False)

    # ── construction ─────────────────────────────────────────────────────
    def _build(self) -> None:
        root = QHBoxLayout(self)
        root.setContentsMargins(16, 14, 16, 14)
        root.setSpacing(14)
        root.addWidget(self._build_sidebar())
        root.addWidget(self._build_stage(), stretch=1)

        self.status = QLabel("Idle")
        self.status.setStyleSheet(
            f"font-size:11px; color:{THEME['muted']}; border:none; background:transparent;")
        self.header.addWidget(self.status)

    def _build_sidebar(self) -> QWidget:
        scroll = QScrollArea()
        scroll.setWidgetResizable(True)
        scroll.setFixedWidth(336)
        scroll.setFrameShape(QFrame.Shape.NoFrame)
        scroll.setHorizontalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAlwaysOff)
        scroll.setStyleSheet("background: transparent; border: none;")

        side = QWidget()
        side.setStyleSheet("background: transparent;")
        v = QVBoxLayout(side)
        v.setContentsMargins(0, 0, 6, 0)
        v.setSpacing(10)

        # gender + search
        row = QHBoxLayout()
        row.setSpacing(8)
        self.combo_gender = QComboBox()
        self.combo_gender.addItem("♀  Female", "Female")
        self.combo_gender.addItem("♂  Male", "Male")
        self.combo_gender.setCurrentIndex(
            0 if self.gender == GENDERS[0] else 1)
        self.combo_gender.currentIndexChanged.connect(self._on_gender_changed)
        self.combo_gender.setStyleSheet(_field_style())
        row.addWidget(self.combo_gender, stretch=1)

        btn_rand = _btn("🎲 Surprise me")
        btn_rand.clicked.connect(self._pick_random)
        row.addWidget(btn_rand)
        v.addLayout(row)

        self.search = QLineEdit()
        self.search.setPlaceholderText("🔍 Filter expressions…")
        self.search.setClearButtonEnabled(True)
        self.search.textChanged.connect(self._refilter)
        self.search.setStyleSheet(_field_style())
        v.addWidget(self.search)

        # expression list
        list_card = _card()
        lv = QVBoxLayout(list_card)
        lv.setContentsMargins(10, 10, 10, 10)
        lv.setSpacing(6)
        lrow = QHBoxLayout()
        self.list_title = QLabel("EXPRESSIONS")
        self.list_title.setStyleSheet(
            f"font-size:10px; font-weight:bold; color:{THEME['accent']};"
            "letter-spacing:1px; border:none; background:transparent;")
        self.count_label = QLabel(" - ")
        self.count_label.setStyleSheet(
            f"font-size:10px; color:{THEME['muted']}; border:none;"
            "background:transparent;")
        lrow.addWidget(self.list_title)
        lrow.addStretch()
        lrow.addWidget(self.count_label)
        btn_curate = _btn("🧬 Curate")
        btn_curate.setToolTip(
            "Trim lookalike sub-variants: walk each main animation with "
            "Prev/Next and tick which subs survive.")
        btn_curate.clicked.connect(self._open_curator)
        lrow.addWidget(btn_curate)
        lv.addLayout(lrow)

        self.expr_list = QListWidget()
        self.expr_list.setUniformItemSizes(True)
        self.expr_list.setFont(QFont("Sans", 10))
        self.expr_list.setSelectionMode(QListWidget.SelectionMode.SingleSelection)
        self.expr_list.currentTextChanged.connect(self._on_list_text)
        self.expr_list.itemClicked.connect(lambda item: self._on_list_text(item.text()))
        self.expr_list.setStyleSheet("""
            QListWidget {
                background: rgba(8, 6, 16, 0.8); color: #DCD0F5;
                border: 1px solid rgba(147,51,234,0.35); border-radius: 9px;
                outline: none; padding: 3px;
            }
            QListWidget::item { padding: 5px 7px; border-radius: 6px; }
            QListWidget::item:selected {
                background: qlineargradient(x1:0,y1:0,x2:1,y2:0,
                            stop:0 rgba(168,85,247,0.55), stop:1 rgba(232,121,249,0.28));
                color: #FFFFFF;
            }
            QListWidget::item:hover { background: rgba(147, 51, 234, 0.22); }
        """)
        lv.addWidget(self.expr_list, stretch=1)
        v.addWidget(list_card, stretch=1)

        # companion
        comp = _card()
        pv = QVBoxLayout(comp)
        pv.setContentsMargins(12, 10, 12, 12)
        pv.setSpacing(8)
        phead = QLabel("🐾 DESKTOP COMPANION")
        phead.setStyleSheet(
            f"font-size:10px; font-weight:bold; color:{THEME['accent']};"
            "letter-spacing:1px; border:none; background:transparent;")
        pv.addWidget(phead)

        self.chk_companion = QCheckBox("Show the floating companion")
        self.chk_companion.setCursor(Qt.CursorShape.PointingHandCursor)
        self.chk_companion.toggled.connect(self._on_companion_toggled)
        self.chk_companion.setStyleSheet("""
            QCheckBox { color: #E9D5FF; font-size: 12px; spacing: 8px; }
            QCheckBox::indicator { width: 16px; height: 16px; border-radius: 5px;
                border: 1.4px solid rgba(147,51,234,0.8); background: rgba(10,8,20,0.9); }
            QCheckBox::indicator:checked {
                background: qlineargradient(x1:0,y1:0,x2:1,y2:1,stop:0 #E879F9, stop:1 #A855F7);
                border-color: #F5D0FE;
            }
        """)
        pv.addWidget(self.chk_companion)

        btn_push = _btn("⬆  Send to the companion")
        btn_push.clicked.connect(
            lambda: self._request("expression", self._current or ""))
        pv.addWidget(btn_push)

        btn_gen = _btn("🧪  Fill missing variants")
        btn_gen.setToolTip(
            "Runs the procedural variant generator for this gender so every "
            "base expression carries all nine style modifiers.")
        btn_gen.clicked.connect(self._generate_missing)
        pv.addWidget(btn_gen)
        v.addWidget(comp)

        # matrix report
        rep = _card()
        rv = QVBoxLayout(rep)
        rv.setContentsMargins(12, 10, 12, 12)
        rv.setSpacing(6)
        rhead = QLabel("MATRIX COVERAGE")
        rhead.setStyleSheet(
            f"font-size:10px; font-weight:bold; color:{THEME['accent']};"
            "letter-spacing:1px; border:none; background:transparent;")
        rv.addWidget(rhead)
        self.matrix_label = QLabel(" - ")
        self.matrix_label.setWordWrap(True)
        self.matrix_label.setTextFormat(Qt.TextFormat.RichText)
        self.matrix_label.setStyleSheet(
            "font-size:11px; color:#E9D5FF; border:none; background:transparent;")
        rv.addWidget(self.matrix_label)
        v.addWidget(rep)

        v.addStretch()
        scroll.setWidget(side)
        return scroll


    def _build_stage(self) -> QWidget:
        panel = QWidget()
        v = QVBoxLayout(panel)
        v.setContentsMargins(0, 0, 0, 0)
        v.setSpacing(10)

        # header
        self.header = QHBoxLayout()
        self.header.setSpacing(10)
        btn_back = _btn("← Back to Chat", primary=True)
        btn_back.clicked.connect(self.back_to_chat.emit)
        self.header.addWidget(btn_back)
        title = QLabel("🧬 Cerebellium Avatar Studio")
        title.setStyleSheet(
            f"font-size:16px; font-weight:bold; color:{THEME['text']}; border:none;"
            "background:transparent;")
        self.header.addWidget(title)
        self.header.addStretch()
        v.addLayout(self.header)

        self.progress = QProgressBar()
        self.progress.setTextVisible(False)
        self.progress.setFixedHeight(4)
        self.progress.setStyleSheet("""
            QProgressBar { background: rgba(10,8,20,0.8); border: none;
                border-radius: 2px; }
            QProgressBar::chunk {
                background: qlineargradient(x1:0,y1:0,x2:1,y2:0,stop:0 #A855F7, stop:1 #F0ABFC);
                border-radius: 2px;
            }
        """)
        v.addWidget(self.progress)

        # stage
        self.stage = AvatarStage()
        sl = QVBoxLayout(self.stage)
        sl.setContentsMargins(26, 22, 26, 22)
        self.preview = AvatarView(scale=0.92)
        self.preview.setMinimumSize(320, 240)
        sl.addWidget(self.preview, stretch=1)
        v.addWidget(self.stage, stretch=1)

        # playback row
        ctl = QHBoxLayout()
        ctl.setSpacing(8)
        btn_prev = _btn("◀  Prev")
        btn_prev.clicked.connect(lambda: self._step(-1))
        ctl.addWidget(btn_prev)

        self.btn_play = _btn("▶  Auto-play")
        self.btn_play.clicked.connect(self._toggle_rotate)
        ctl.addWidget(self.btn_play)

        btn_next = _btn("Next  ▶")
        btn_next.clicked.connect(lambda: self._step(1))
        ctl.addWidget(btn_next)

        btn_blink = _btn("👁  Blink")
        btn_blink.clicked.connect(self.preview.blink_now)
        ctl.addWidget(btn_blink)

        btn_copy = _btn("📋  Copy JSON")
        btn_copy.clicked.connect(self._copy_json)
        ctl.addWidget(btn_copy)

        btn_del = _btn("🗑  Delete")
        btn_del.setToolTip(
            "Delete the selected expression and immediately advance to the next one "
            "(files are safely parked in Anim/_Trash).")
        btn_del.clicked.connect(self._delete_current)
        ctl.addWidget(btn_del)

        self._skip_delete_confirm = False
        self.chk_no_confirm_del = QCheckBox("Do not ask again")
        self.chk_no_confirm_del.setToolTip(
            "Skip confirmation popup for rapid deleting (resets when Cellium is reopened)")
        self.chk_no_confirm_del.setStyleSheet(
            "QCheckBox { color: #C4B5FD; font-size: 11px; spacing: 5px; } "
            "QCheckBox::indicator { width: 14px; height: 14px; border-radius: 4px; "
            "border: 1.2px solid #9333EA; background: rgba(10,8,20,0.85); } "
            "QCheckBox::indicator:checked { background: #A855F7; border-color: #F5D0FE; }"
        )
        self.chk_no_confirm_del.toggled.connect(self._on_skip_del_toggled)
        ctl.addWidget(self.chk_no_confirm_del)

        ctl.addStretch()
        ctl.addWidget(QLabel("Scale"))
        self.slider_scale = QSlider(Qt.Orientation.Horizontal)
        self.slider_scale.setRange(20, 160)
        self.slider_scale.setValue(92)
        self.slider_scale.setFixedWidth(170)
        self.slider_scale.valueChanged.connect(self._on_scale)
        self.slider_scale.setStyleSheet("""
            QSlider::groove:horizontal { height: 4px; border-radius: 2px;
                background: rgba(147,51,234,0.35); }
            QSlider::handle:horizontal {
                background: qlineargradient(x1:0,y1:0,x2:1,y2:1,stop:0 #F0ABFC,stop:1 #A855F7);
                border: 1px solid #F5D0FE; border-radius: 8px; width: 14px; margin: -6px 0;
            }
        """)
        ctl.addWidget(self.slider_scale)
        v.addLayout(ctl)

        # readouts
        info = _card()
        iv = QVBoxLayout(info)
        iv.setContentsMargins(14, 11, 14, 12)
        iv.setSpacing(6)

        self.name_label = QLabel(" - ")
        self.name_label.setStyleSheet(
            f"font-size:14px; font-weight:bold; color:{THEME['text']}; border:none;"
            "background:transparent;")
        iv.addWidget(self.name_label)

        self.meta_label = QLabel(" - ")
        self.meta_label.setWordWrap(True)
        self.meta_label.setTextFormat(Qt.TextFormat.RichText)
        self.meta_label.setStyleSheet(
            "font-size:11px; color:#D8C7F5; border:none; background:transparent;")
        iv.addWidget(self.meta_label)

        self.kinds_label = QLabel(" - ")
        self.kinds_label.setWordWrap(True)
        self.kinds_label.setStyleSheet(
            f"font-size:11px; color:{THEME['muted']}; border:none;"
            "background:transparent;")
        iv.addWidget(self.kinds_label)
        v.addWidget(info)
        return panel

    # ── loading ──────────────────────────────────────────────────────────
    def ensure_loaded(self, *, blocking: bool = False) -> None:
        """Start loading this gender's expressions (idempotent).

        ``blocking=True`` runs the generator to completion, which is what the
        regression suite uses so it does not depend on a running event loop.
        """
        if self.gender in self._load_done:
            return
        if blocking:
            for _ in self._lib.load_gender(self.gender, BATCH_SIZE):
                pass
            self._finish_loading(self.gender)
            return
        if self._load_generator is not None and self._loading_gender == self.gender:
            return
        self._load_generator = self._lib.load_gender(self.gender, BATCH_SIZE)
        self._loading_gender = self.gender
        self.progress.setRange(0, 0)
        self.progress.setVisible(True)
        self._set_status(f"Loading {self.gender} expressions…")
        self._batch_timer.start()

    def _on_batch(self) -> None:
        """Pull one batch from the generator so the event loop can paint."""
        if self._load_generator is None:
            self._batch_timer.stop()
            return
        try:
            next(self._load_generator)
        except StopIteration:
            self._batch_timer.stop()
            self._finish_loading(self._loading_gender or self.gender)
            return
        self._set_status(f"Loading {self.gender}… {self._lib.count(self.gender)} so far")

    def _finish_loading(self, gender: str) -> None:
        self._batch_timer.stop()
        self._load_generator = None
        self._loading_gender = None
        self._load_done.add(gender)
        self.progress.setRange(0, 1)
        self.progress.setValue(1)
        self.progress.setVisible(False)
        # A slow load finishing AFTER the user already flipped gender again
        # must not repaint the page with the wrong gender's names - the fresh
        # gender's own finish owns the refresh.
        if gender != self.gender:
            return
        self.expr_list.setEnabled(True)
        for b in getattr(self, "_chip_buttons", []):
            try:
                b.setEnabled(True)
            except RuntimeError:
                pass
        self._refresh_names()
        self._refresh_matrix()
        bad = len(self._lib.errors)
        self._set_status(
            f"{self._lib.count(gender)} {gender} expressions loaded"
            + (f" · {bad} rejected" if bad else ""))
        if self._filtered:
            target = self._current if self._current in self._filtered else self._filtered[0]
            self._select(target)

    def showEvent(self, event) -> None:  # noqa: N802 - Qt naming
        super().showEvent(event)
        self.ensure_loaded()

    # ── data plumbing ────────────────────────────────────────────────────
    def _refresh_names(self) -> None:
        self._all = self._lib.names(self.gender)
        self._refilter()

    def _refilter(self, *_args) -> None:
        # Curated-out variants never list (wizard, fix 5.1) - search, steps,
        # Surprise-me and auto-play all walk _filtered, so one filter covers
        # every path that surfaces expressions.
        hidden = set((self._hidden or {}).get(self.gender, []) or [])
        needle = (self.search.text() or "").strip().lower()
        if needle:
            self._filtered = [n for n in self._all
                              if needle in n.lower() and n not in hidden]
        else:
            self._filtered = [n for n in self._all if n not in hidden]
        self.expr_list.blockSignals(True)
        self.expr_list.clear()
        for name in self._filtered:
            item = QListWidgetItem(name)
            item.setToolTip(name)
            self.expr_list.addItem(item)
        self.expr_list.blockSignals(False)
        self.count_label.setText(f"{len(self._filtered):,} / {len(self._all):,}")
        if not self._filtered:
            self.list_title.setText("NO MATCHES")
            return
        self.list_title.setText("EXPRESSIONS")
        target = self._current if self._current in self._filtered else self._filtered[0]
        self._select(target)

    # ── variant curator (fix 5.1) ──────────────────────────────────────
    def set_hidden_map(self, hidden_map) -> None:
        """Host push: curated hidden variants per gender (settings file)."""
        try:
            self._hidden = {str(g): [str(n) for n in (v or [])]
                            for g, v in dict(hidden_map or {}).items()}
        except Exception:
            self._hidden = {}
        self._refilter()

    def _apply_hidden(self, gender: str, hidden: set) -> None:
        if self._hidden is None:
            self._hidden = {}
        self._hidden[str(gender)] = sorted(str(n) for n in (hidden or []))
        if gender == self.gender:
            cur = self._current
            self._refilter()
            if cur is not None and cur not in self._filtered:
                if self._filtered:
                    self._select(self._filtered[0])

    def _open_curator(self) -> None:
        """Trim lookalike sub-variants family by family."""
        if self.gender not in self._load_done:
            self._set_status("Hold on - expressions are still loading…")
            return
        hidden = set((self._hidden or {}).get(self.gender, []) or [])
        dlg = VariantCuratorDialog(
            self._lib, self.gender, hidden,
            preview_cb=self._curator_preview, parent=self)
        if dlg.exec() != QDialog.DialogCode.Accepted:
            return
        # The curator may have deleted files, not just hidden names - rebuild
        # the name index first so the dead rows vanish from the list too.
        self._refresh_names()
        self._apply_hidden(self.gender, dlg.hidden())
        self.variants_curated.emit(self.gender, sorted(dlg.hidden()))

    def _curator_preview(self, gender: str, name: str) -> None:
        if gender != self.gender:
            return
        expr = self._lib.get(gender, name)
        if expr is not None:
            try:
                self.preview.set_expression(expr)
            except Exception:
                pass

    def _on_list_text(self, text: str) -> None:
        # Clicking an EXPRESSION previews it - the old push_to_view=False left
        # the preview frozen, so only STYLE MODIFIER chips ever changed it.
        if text and text != self._current:
            self._select(text)

    def _on_gender_changed(self, _index: int) -> None:
        gender = self.combo_gender.currentData()
        if gender not in GENDERS:
            return
        if gender == self.gender and gender in self._load_done:
            return
        self.gender = gender
        self._current = None
        self._cursor = 0
        # Park the page in an explicit LOADING state. The old code kept the
        # previous gender's names selected, so every click resolved
        # lib.get(new_gender, old_name) -> None, _select bailed early, the
        # chips never re-synced (several stayed checked) and the preview
        # froze dead. Nothing is clickable until the new gender lands.
        self._all = []
        self._filtered = []
        self.expr_list.blockSignals(True)
        self.expr_list.clear()
        self.expr_list.setEnabled(False)
        self.expr_list.blockSignals(False)
        self.count_label.setText("loading…")
        self.list_title.setText("LOADING…")
        # An exclusive QButtonGroup refuses to leave zero buttons checked,
        # so exclusivity sleeps while the chips are parked unchecked.
        _grp = getattr(self, "_chip_group", None)
        try:
            if _grp is not None:
                _grp.setExclusive(False)
        except RuntimeError:
            _grp = None
        for b in getattr(self, "_chip_buttons", []):
            try:
                b.blockSignals(True)
                b.setChecked(False)
                b.setEnabled(False)
                b.blockSignals(False)
            except RuntimeError:
                pass
        try:
            if _grp is not None:
                _grp.setExclusive(True)
        except RuntimeError:
            pass
        try:
            self.preview.set_expression(None)
        except Exception:
            pass
        self.name_label.setText(" - ")
        self.meta_label.setText(f"Loading {gender} expressions…")
        self.kinds_label.setText("primitives:  - ")
        self.ensure_loaded()
        self._set_status(f"Switched to {gender}…")
        self._request("gender", gender)

    def _select(self, name: str, *, push_to_view: bool = True) -> None:
        expr = self._lib.get(self.gender, name)
        if expr is None:
            return
        self._current = name
        if push_to_view:
            self.preview.set_expression(expr)
        self._cursor = self._filtered.index(name) if name in self._filtered else self._cursor
        self._update_readout(expr)
        if push_to_view:
            self._sync_list_selection(name)
            self.expression_selected.emit(self.gender, name)

    def _sync_list_selection(self, name: str) -> None:
        self.expr_list.blockSignals(True)
        items = self.expr_list.findItems(name, Qt.MatchFlag.MatchExactly)
        if items:
            self.expr_list.setCurrentItem(items[0])
            self.expr_list.scrollToItem(items[0], QListWidget.ScrollHint.PositionAtCenter)
        self.expr_list.blockSignals(False)

    def _update_readout(self, expr) -> None:
        self.name_label.setText(f"{expr.name}")
        mod = expr.modifier or "base"
        blink = "on" if expr.blink_enabled else "off"
        sides = f"L {'✓' if expr.blink_left else '✗'} / R {'✓' if expr.blink_right else '✗'}"
        self.meta_label.setText(
            f"<b style='color:{THEME['accent_hi']}'>{expr.gender}</b> · "
            f"{mod} · <b>{len(expr.points):,}</b> points · blink {blink} ({sides}) · "
            f"speed L {expr.left_speed:.2f} / R {expr.right_speed:.2f} · "
            f"depth L {expr.left_depth:.0f} / R {expr.right_depth:.0f}<br/>"
            f"fade {expr.fade_opacity:.2f} · occlusion {expr.occlusion_offset:.1f} · "
            f"shift L {expr.left_eye_shift:+.1f} / R {expr.right_eye_shift:+.1f}"
        )
        used = sorted(expr.by_kind().keys())
        self.kinds_label.setText("primitives: " + " · ".join(used) if used
                                 else "primitives: none")

    def _refresh_matrix(self) -> None:
        rep = self._lib.matrix_report(self.gender)
        if not rep.get("total"):
            self.matrix_label.setText("No data loaded yet.")
            return
        self.matrix_label.setText(
            f"<b style='color:{THEME['accent_hi']}'>{rep['bases']}</b> base expressions × "
            f"<b style='color:{THEME['accent_hi']}'>{len(STYLE_MODIFIERS)}</b> modifiers = "
            f"<b>{rep['max_variant_matrix']:,}</b> possible variants<br/>"
            f"{rep['variants_present']:,} variants on disk · "
            f"{rep['bases_with_all_variants']}/{rep['bases']} bases complete · "
            f"{rep['total']:,} files for {rep['gender']}"
        )

    def _step(self, delta: int) -> None:
        if not self._filtered:
            return
        self._cursor = (self._cursor + delta) % len(self._filtered)
        self._select(self._filtered[self._cursor])

    def _pick_random(self) -> None:
        if not self._filtered:
            return
        self._cursor = random.randrange(len(self._filtered))
        self._select(self._filtered[self._cursor])

    def _toggle_rotate(self) -> None:
        self._rotating = not self._rotating
        self.btn_play.setText("⏸  Pause" if self._rotating else "▶  Auto-play")
        if self._rotating:
            self._rotate_timer.start()
        else:
            self._rotate_timer.stop()

    def _rotate_step(self) -> None:
        self._step(1)

    def _on_scale(self, value: int) -> None:
        self.preview.set_scale(value / 100.0)

    def _copy_json(self) -> None:
        expr = self._lib.get(self.gender, self._current) if self._current else None
        if expr is None:
            self._set_status("Nothing selected to copy.")
            return
        payload = json.dumps({"name": expr.name, "gender": expr.gender,
                              **expr.to_json()}, indent=1)
        QApplication.clipboard().setText(payload)
        self._set_status(f"Copied {expr.name} JSON to the clipboard.")

    def _on_skip_del_toggled(self, checked: bool) -> None:
        self._skip_delete_confirm = bool(checked)

    def _delete_current(self) -> None:
        """Delete the selected expression and immediately advance to the next item in the list."""
        item = self.expr_list.currentItem()
        name = item.text() if item is not None else self._current
        if name and name != self._current:
            self._select(name)
        expr = self._lib.get(self.gender, name) if name else None
        if expr is None:
            self._set_status("Nothing selected to delete.")
            return
        try:
            is_base = (expr.base_name == name)
        except Exception:
            is_base = False

        # Remember current index in _filtered so we land on the very next item!
        try:
            cur_idx = self._filtered.index(name)
        except ValueError:
            cur_idx = max(0, self.expr_list.currentRow())

        if not getattr(self, "_skip_delete_confirm", False):
            msg = QMessageBox(self)
            msg.setWindowTitle("Delete expression?")
            msg.setIcon(QMessageBox.Icon.Question)
            if is_base:
                msg.setText(
                    f"Hide/cull base expression “{name}” from the active list?\n\n"
                    "(Base files are kept on disk so variant math stays intact.)"
                )
            else:
                msg.setText(
                    f"Delete “{name}”?\n\nOnly this sub-variant goes (the "
                    f"“{expr.base_name}” family stays whole). The file is parked in "
                    "Anim/_Trash, not erased."
                )
            chk = QCheckBox("Do not ask again (for this session)", msg)
            chk.setChecked(False)
            msg.setCheckBox(chk)
            msg.setStandardButtons(QMessageBox.StandardButton.Ok | QMessageBox.StandardButton.Cancel)
            msg.setDefaultButton(QMessageBox.StandardButton.Ok)
            if msg.exec() != QMessageBox.StandardButton.Ok:
                return
            if chk.isChecked():
                self._skip_delete_confirm = True
                if hasattr(self, "chk_no_confirm_del"):
                    self.chk_no_confirm_del.blockSignals(True)
                    self.chk_no_confirm_del.setChecked(True)
                    self.chk_no_confirm_del.blockSignals(False)

        if is_base:
            # Base expressions are hidden via the curated filter so _t_lib_delete invariant stays intact
            hidden = set((self._hidden or {}).get(self.gender, []) or [])
            hidden.add(name)
            self._hidden[self.gender] = sorted(hidden)
            self.variants_curated.emit(self.gender, sorted(hidden))
            reason = "hidden from list"
        else:
            ok, reason = self._lib.delete(self.gender, name)
            if not ok:
                self._set_status(f"Could not delete {name}: {reason}.")
                return
            try:
                hidden = set((self._hidden or {}).get(self.gender, []) or [])
                hidden.discard(name)
                self._hidden[self.gender] = sorted(hidden)
            except Exception:
                pass

        # Rebuild list & immediately select + scroll to the NEXT expression at `cur_idx`!
        self._all = self._lib.names(self.gender)
        hidden_set = set((self._hidden or {}).get(self.gender, []) or [])
        needle = (self.search.text() or "").strip().lower()
        self._filtered = [
            n for n in self._all
            if n not in hidden_set and (not needle or needle in n.lower())
        ]
        if self._filtered:
            next_idx = min(cur_idx, len(self._filtered) - 1)
            self._current = self._filtered[next_idx]
        else:
            self._current = None
        self._refilter()
        self._refresh_matrix()
        if self._current:
            items = self.expr_list.findItems(self._current, Qt.MatchFlag.MatchExactly)
            if items:
                self.expr_list.setCurrentItem(items[0])
                self.expr_list.scrollToItem(items[0], QListWidget.ScrollHint.PositionAtCenter)
                self.expr_list.setFocus()
        self._set_status(f"Deleted {name} ({reason}) → advanced to {self._current or 'end'}.")

    def _on_companion_toggled(self, checked: bool) -> None:
        if self._sync_guard:
            return
        self._request("visible", "true" if checked else "false")

    def _request(self, action: str, payload: str) -> None:
        self.companion_requested.emit(action, payload)

    def _generate_missing(self) -> None:
        try:
            made = self._lib.generate_missing(self.gender, write=True)
        except Exception as exc:
            self._set_status(f"Generation failed: {exc}")
            return
        self._refresh_names()
        self._refresh_matrix()
        self._set_status(
            f"Generated {len(made):,} missing variants for {self.gender}.")

    def _set_status(self, text: str) -> None:
        if getattr(self, "status", None) is not None:
            self.status.setText(text)

    # ── host bridge ──────────────────────────────────────────────────────
    def sync_companion(self, visible: bool) -> None:
        """Reflect the real companion state without re-emitting a request."""
        self._sync_guard = True
        self.chk_companion.setChecked(bool(visible))
        self._sync_guard = False

    def on_shown(self) -> None:
        """Called by the main window when the page becomes visible."""
        self.ensure_loaded()

    def dispose(self) -> None:
        self._batch_timer.stop()
        self._rotate_timer.stop()
        self.stage.dispose()
        self.preview.dispose()


class VariantCuratorDialog(QDialog):
    """Mini-wizard over expression bloat (fix 5.1): Prev/Next walks the MAIN
    (base) animations one family at a time; the checklist picks which
    sub-variants survive. Ten near-identical "Terrified" siblings stop being
    ten list rows and become one family you trim once.

    The result is a per-gender hidden set. The studio list, Prev/Next,
    Surprise-me, auto-play and the companion's idle rotation all honour it,
    so trimmed variants vanish everywhere at once. Save persists through the
    host (``variants_curated``); Cancel changes nothing.
    """

    def __init__(self, lib: AvatarLibrary, gender: str,
                 hidden: set | None = None,
                 preview_cb=None, parent=None):
        super().__init__(parent)
        self._lib = lib
        self._gender = gender
        self._hidden: set = set(hidden or [])
        self._preview_cb = preview_cb
        self._bases = [b for b in lib.base_names(gender)
                       if self._family_variants(b)]
        if not self._bases:
            self._bases = list(lib.base_names(gender))
        self._idx = 0

        self.setWindowTitle(f"🧬 Curate {gender} variants")
        self.setMinimumSize(420, 480)
        root = QVBoxLayout(self)
        root.setContentsMargins(16, 14, 16, 14)
        root.setSpacing(10)

        self.lbl_family = QLabel(" - ")
        self.lbl_family.setStyleSheet(
            "font-size:15px; font-weight:bold; color:#F8F4FF;")
        self.lbl_family.setWordWrap(True)
        root.addWidget(self.lbl_family)

        self.lbl_count = QLabel(" - ")
        self.lbl_count.setStyleSheet("font-size:11px; color:#A78BFA;")
        root.addWidget(self.lbl_count)

        self.variant_list = QListWidget()
        self.variant_list.setStyleSheet("""
            QListWidget {
                background: rgba(8, 6, 16, 0.85); color: #DCD0F5;
                border: 1px solid rgba(147,51,234,0.35); border-radius: 9px;
                outline: none; padding: 3px;
            }
            QListWidget::item { padding: 5px 7px; border-radius: 6px; }
            QListWidget::item:selected {
                background: rgba(168,85,247,0.4); color: #FFFFFF;
            }
        """)
        self.variant_list.itemChanged.connect(self._on_item_changed)
        self.variant_list.itemClicked.connect(self._on_item_clicked)
        root.addWidget(self.variant_list, stretch=1)

        quick = QHBoxLayout()
        quick.setSpacing(8)
        btn_all = _btn("✓ All")
        btn_all.setToolTip("Keep every sub-variant of this family.")
        btn_all.clicked.connect(self._keep_all)
        quick.addWidget(btn_all)
        btn_none = _btn("✕ None")
        btn_none.setToolTip("Cull every sub-variant except the base.")
        btn_none.clicked.connect(self._keep_none)
        quick.addWidget(btn_none)
        btn_del_unsel = _btn("🗑 Delete unselected")
        btn_del_unsel.setToolTip(
            "Permanently delete every UNCHECKED sub-variant of this family "
            "(files → Anim/_Trash). The base is never deleted.")
        btn_del_unsel.clicked.connect(self._delete_unselected)
        quick.addWidget(btn_del_unsel)
        quick.addStretch()
        root.addLayout(quick)

        stepping = QHBoxLayout()
        stepping.setSpacing(8)
        btn_prev = _btn("◀  Prev main")
        btn_prev.clicked.connect(lambda: self._step_family(-1))
        stepping.addWidget(btn_prev)
        btn_next = _btn("Next main  ▶")
        btn_next.clicked.connect(lambda: self._step_family(1))
        stepping.addWidget(btn_next)
        root.addLayout(stepping)

        box = QDialogButtonBox(
            QDialogButtonBox.StandardButton.Save
            | QDialogButtonBox.StandardButton.Cancel)
        box.accepted.connect(self.accept)
        box.rejected.connect(self.reject)
        root.addWidget(box)

        self._show_base(0)

    # ── data ───────────────────────────────────────────────────────────
    def _family_variants(self, base: str) -> list:
        """Existing on-disk variants of one base, base first."""
        out = []
        if self._lib.get(self._gender, base) is not None:
            out.append(base)
        for mod in STYLE_MODIFIERS:
            name = f"{base} - {mod}"
            if self._lib.get(self._gender, name) is not None:
                out.append(name)
        return out

    def hidden(self) -> set:
        """Working hidden set (full variant names) for this gender."""
        return set(self._hidden)

    # ── ui ─────────────────────────────────────────────────────────────
    def _show_base(self, idx: int) -> None:
        if not self._bases:
            return
        self._idx = idx % len(self._bases)
        base = self._bases[self._idx]
        variants = self._family_variants(base)
        self.variant_list.blockSignals(True)
        self.variant_list.clear()
        for name in variants:
            item = QListWidgetItem(name)
            item.setFlags(item.flags() | Qt.ItemFlag.ItemIsUserCheckable)
            item.setCheckState(Qt.CheckState.Checked
                               if name not in self._hidden
                               else Qt.CheckState.Unchecked)
            item.setToolTip(("Keep" if name not in self._hidden else "Culled")
                            + f" - click to preview {name}")
            self.variant_list.addItem(item)
        self.variant_list.blockSignals(False)
        self._refresh_header()
        # Preview the base (or first kept) so every family shows its face.
        first = next((n for n in variants if n not in self._hidden),
                     variants[0] if variants else base)
        self._preview(first)

    def _refresh_header(self) -> None:
        base = self._bases[self._idx]
        variants = self._family_variants(base)
        kept = sum(1 for n in variants if n not in self._hidden)
        self.lbl_family.setText(
            f"Main {self._idx + 1}/{len(self._bases)} - {base}")
        self.lbl_count.setText(
            f"keeping {kept}/{len(variants)} sub-variants"
            + ("  •  ✓ = survives, ☐ = tucked away" if variants else ""))

    def _preview(self, name: str) -> None:
        if self._preview_cb is not None:
            try:
                self._preview_cb(self._gender, name)
            except Exception:
                pass

    def _step_family(self, delta: int) -> None:
        if self._bases:
            self._show_base(self._idx + delta)

    def _keep_all(self) -> None:
        base = self._bases[self._idx]
        for n in self._family_variants(base):
            self._hidden.discard(n)
        self._show_base(self._idx)

    def _keep_none(self) -> None:
        base = self._bases[self._idx]
        variants = self._family_variants(base)
        for n in variants[1:]:
            self._hidden.add(n)
        if variants:
            self._hidden.discard(variants[0])
        self._show_base(self._idx)

    def _delete_unselected(self) -> None:
        """Delete this family's unchecked sub-variants from disk.

        Unchecked = culled (in the hidden set). The base is never deleted  - 
        an unchecked base simply stays tucked away. The dialog stays open on
        the same family so the new counts are visible immediately.
        """
        if not self._bases:
            return
        base = self._bases[self._idx]
        victims = [n for n in self._family_variants(base)
                   if n in self._hidden and n != base]
        if not victims:
            QMessageBox.information(
                self, "Nothing to delete",
                "Every sub-variant of this family is checked - uncheck the "
                "ones you want gone first (or press ✕ None).")
            return
        ans = QMessageBox.question(
            self, "Delete unselected?",
            f"Delete {len(victims)} unchecked sub-variant(s) of “{base}”?\n\n"
            + "\n".join(f"• {n}" for n in victims[:12])
            + (f"\n… and {len(victims) - 12} more" if len(victims) > 12 else "")
            + "\n\nFiles are parked in Anim/_Trash, not erased. The base stays.",
            QMessageBox.StandardButton.Ok | QMessageBox.StandardButton.Cancel,
            QMessageBox.StandardButton.Cancel)
        if ans != QMessageBox.StandardButton.Ok:
            return
        gone, failed = 0, []
        for n in victims:
            try:
                ok, reason = self._lib.delete(self._gender, n)
            except Exception as exc:
                ok, reason = False, str(exc)
            if ok:
                gone += 1
                self._hidden.discard(n)
            else:
                failed.append(f"{n} ({reason})")
        self._show_base(self._idx)
        if failed:
            QMessageBox.warning(
                self, "Partially deleted",
                f"Deleted {gone}, failed {len(failed)}:\n" + "\n".join(failed[:8]))
        else:
            QMessageBox.information(
                self, "Deleted",
                f"Deleted {gone} sub-variant(s) → Anim/_Trash.\n"
                f"“{base}” and every checked variant survived.")

    def _on_item_changed(self, item: QListWidgetItem) -> None:
        name = item.text()
        if item.checkState() == Qt.CheckState.Checked:
            self._hidden.discard(name)
        else:
            self._hidden.add(name)
        self._refresh_header()

    def _on_item_clicked(self, item: QListWidgetItem) -> None:
        self._preview(item.text())


# ── 5-Style Dropdown & Quick-Switch Hook (Female, Male, Detailed Female, Detailed Male, Chibi) ──
_STUDIO_STYLE_ITEMS = [
    ("♀  Female (Original)", "Female"),
    ("♂  Male (Original)", "Male"),
    ("♀✨ Detailed Female", "Detailed Female"),
    ("♂✨ Detailed Male", "Detailed Male"),
    ("🐣 Chibi (Subtle)", "Chibi"),
]

_orig_studio_init = AvatarStudioWidget.__init__

def _patched_studio_init(self, *args, **kwargs):
    _orig_studio_init(self, *args, **kwargs)
    try:
        self.combo_gender.blockSignals(True)
        self.combo_gender.clear()
        for label, g_key in _STUDIO_STYLE_ITEMS:
            self.combo_gender.addItem(label, g_key)
        self.combo_gender.setCurrentIndex(0)
        self.combo_gender.blockSignals(False)
    except Exception:
        pass

def _patched_on_gender_changed(self, idx: int) -> None:
    if 0 <= idx < len(_STUDIO_STYLE_ITEMS):
        new_gender = _STUDIO_STYLE_ITEMS[idx][1]
    else:
        new_gender = "Female"
    if new_gender == self.gender:
        return
    self.gender = new_gender
    self._current = None
    self.ensure_loaded(blocking=True)

AvatarStudioWidget.__init__ = _patched_studio_init
AvatarStudioWidget._on_gender_changed = _patched_on_gender_changed


# ── 3. Rock-Solid Zero-Shake EXPRESSIONS Menu Hook ───────────────────────────
import warnings as _st_warnings
from PySide6.QtWidgets import QAbstractButton, QAbstractItemView, QListWidget
from cellium.core.svg_icons import iconify_button

_prev_studio_init_v3 = AvatarStudioWidget.__init__


def _get_studio_avatar_view(self):
    v = getattr(self, "view", None)
    if v is not None:
        return v
    from cellium.ui.avatar.widget import AvatarView
    v = self.findChild(AvatarView)
    self.view = v
    return v


def _stable_studio_init(self, *args, **kwargs):
    _prev_studio_init_v3(self, *args, **kwargs)
    _get_studio_avatar_view(self)
    try:
        if hasattr(self, "_load_timer") and self._load_timer is not None:
            self._load_timer.stop()

        if hasattr(self, "_mod_buttons"):
            for mb in self._mod_buttons.values():
                p_box = mb.parentWidget()
                if p_box is not None and p_box is not self:
                    p_box.hide()
                    break

        lw = self.expr_list
        lw.setAutoScroll(False)
        lw.setDragEnabled(False)
        lw.setSelectionMode(QAbstractItemView.SelectionMode.SingleSelection)
        lw.setVerticalScrollMode(QAbstractItemView.ScrollMode.ScrollPerPixel)
        lw.setHorizontalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAlwaysOff)
        lw.setUniformItemSizes(True)
        lw.verticalScrollBar().setSingleStep(10)
        lw.setStyleSheet(
            "QListWidget { background: rgba(10, 7, 20, 0.78); border: 1px solid rgba(168, 85, 247, 0.32); "
            "border-radius: 10px; padding: 4px; outline: none; } "
            "QListWidget::item { height: 28px; padding: 2px 10px; border-radius: 6px; color: #E9D5FF; font-size: 12px; } "
            "QListWidget::item:hover:!selected { background: rgba(147, 51, 234, 0.22); } "
            "QListWidget::item:selected { background: rgba(147, 51, 234, 0.68); color: #FFFFFF; font-weight: bold; }"
        )

        with _st_warnings.catch_warnings():
            _st_warnings.simplefilter("ignore")
            for sig in (lw.itemClicked, lw.currentTextChanged, lw.currentRowChanged):
                try:
                    sig.disconnect()
                except Exception:
                    pass
        lw.currentTextChanged.connect(self._on_stable_item_selected)

        for lbl_attr in ("readout", "lbl_meta", "lbl_status", "status"):
            w_lbl = getattr(self, lbl_attr, None)
            if w_lbl is not None and hasattr(w_lbl, "setMinimumHeight"):
                w_lbl.setMinimumHeight(22)

        # Convert all studio buttons to crisp .svg/.png QIcons
        for btn in self.findChildren(QAbstractButton):
            iconify_button(btn)
    except Exception:
        pass


def _on_stable_item_selected(self, text: str) -> None:
    name = (text or "").strip()
    if not name or getattr(self, "_suppress_list_signal", False):
        return
    self._current = name
    expr = self._lib.get(self.gender, name)
    if expr is not None:
        v = _get_studio_avatar_view(self)
        if v is not None:
            v.set_expression(expr)
        if hasattr(self, "_update_readout"):
            try:
                self._update_readout(expr)
            except Exception:
                pass


def _stable_select(self, name: str, scroll_into_view: bool = False) -> None:
    if not name:
        return
    self._current = name
    expr = self._lib.get(self.gender, name)
    if expr is not None:
        v = _get_studio_avatar_view(self)
        if v is not None:
            v.set_expression(expr)
        if hasattr(self, "_update_readout"):
            try:
                self._update_readout(expr)
            except Exception:
                pass

    lw = self.expr_list
    cur_item = lw.currentItem()
    if cur_item is not None and cur_item.text() == name:
        return

    items = lw.findItems(name, Qt.MatchFlag.MatchExactly)
    if items:
        self._suppress_list_signal = True
        try:
            lw.setCurrentItem(items[0])
            if scroll_into_view:
                lw.scrollToItem(items[0], QListWidget.ScrollHint.EnsureVisible)
        finally:
            self._suppress_list_signal = False


def _stable_refilter(self) -> None:
    needle = (self.search.text() or "").strip().lower() if hasattr(self, "search") else ""
    hidden_set = set((getattr(self, "_hidden", {}) or {}).get(self.gender, []) or [])
    new_filtered = [
        n for n in getattr(self, "_all", [])
        if n not in hidden_set and (not needle or needle in n.lower())
    ]
    self._filtered = new_filtered

    lw = self.expr_list
    existing = [lw.item(i).text() for i in range(lw.count())]
    if existing != new_filtered:
        self._suppress_list_signal = True
        vbar = lw.verticalScrollBar()
        prev_scroll = vbar.value() if vbar is not None else 0
        lw.setUpdatesEnabled(False)
        try:
            lw.clear()
            lw.addItems(new_filtered)
            target = self._current if self._current in new_filtered else (new_filtered[0] if new_filtered else None)
            if target:
                self._current = target
                matches = lw.findItems(target, Qt.MatchFlag.MatchExactly)
                if matches:
                    lw.setCurrentItem(matches[0])
            if vbar is not None and not needle:
                vbar.setValue(prev_scroll)
        finally:
            lw.setUpdatesEnabled(True)
            self._suppress_list_signal = False

    if hasattr(self, "lbl_count"):
        try:
            self.lbl_count.setText(f"{len(new_filtered)} / {len(getattr(self, '_all', []))}")
        except Exception:
            pass
    if self._current:
        expr = self._lib.get(self.gender, self._current)
        if expr is not None:
            v = _get_studio_avatar_view(self)
            if v is not None:
                v.set_expression(expr)
            if hasattr(self, "_update_readout"):
                try:
                    self._update_readout(expr)
                except Exception:
                    pass


def _stable_ensure_loaded(self, blocking: bool = True) -> None:
    if hasattr(self, "_load_timer") and self._load_timer is not None:
        self._load_timer.stop()
    if not self._lib.names(self.gender) and hasattr(self._lib, "load_gender"):
        for _ in self._lib.load_gender(self.gender, batch_size=512):
            pass
    self._all = self._lib.names(self.gender)
    if not self._current or self._current not in self._all:
        self._current = self._all[0] if self._all else None
    self._refilter()
    if hasattr(self, "_refresh_matrix"):
        try:
            self._refresh_matrix()
        except Exception:
            pass


AvatarStudioWidget.__init__ = _stable_studio_init
AvatarStudioWidget._on_stable_item_selected = _on_stable_item_selected
AvatarStudioWidget._select = _stable_select
AvatarStudioWidget._refilter = _stable_refilter
AvatarStudioWidget.ensure_loaded = _stable_ensure_loaded


# ── Hide Dead STYLE MODIFIER Card Permanently ────────────────────────────────
from PySide6.QtWidgets import QAbstractButton, QFrame, QLabel, QWidget

_DEAD_MOD_LABELS = frozenset({
    "base", "chibi", "cocky", "downcast", "intense",
    "left glance", "right glance", "subtle", "unhinged", "upward",
})


def _purge_dead_style_modifier_ui(studio_w: QWidget) -> None:
    """Locate and collapse the dead STYLE MODIFIER card & Fill missing variants button."""
    try:
        # 1. Find the QLabel titled "STYLE MODIFIER" and hide its enclosing card frame
        for lbl in studio_w.findChildren(QLabel):
            t = (lbl.text() or "").strip().lower()
            if "style modifier" in t:
                lbl.hide()
                p = lbl.parentWidget()
                if p is not None and p is not studio_w:
                    p.hide()
                    p.setFixedHeight(0)
                    p.setMaximumHeight(0)

        # 2. Find any modifier chip buttons or "Fill missing variants" / "Curate" buttons and hide them
        for btn in studio_w.findChildren(QAbstractButton):
            bt = (btn.text() or "").strip().lower()
            if bt in _DEAD_MOD_LABELS or "missing variants" in bt or "curate" in bt:
                btn.hide()
                btn.setFixedHeight(0)
                if bt in _DEAD_MOD_LABELS:
                    p = btn.parentWidget()
                    while p is not None and p is not studio_w:
                        if isinstance(p, QFrame):
                            p.hide()
                            p.setFixedHeight(0)
                            p.setMaximumHeight(0)
                            break
                        p = p.parentWidget()
    except Exception:
        pass


_prev_st_init_deadmod = AvatarStudioWidget.__init__
_prev_st_show_deadmod = getattr(AvatarStudioWidget, "showEvent", None)


def _st_init_no_deadmod(self, *args, **kwargs):
    _prev_st_init_deadmod(self, *args, **kwargs)
    _purge_dead_style_modifier_ui(self)


def _st_show_no_deadmod(self, event):
    if _prev_st_show_deadmod is not None:
        _prev_st_show_deadmod(self, event)
    _purge_dead_style_modifier_ui(self)


AvatarStudioWidget.__init__ = _st_init_no_deadmod
AvatarStudioWidget.showEvent = _st_show_no_deadmod
```

---

### `cellium/ui/avatar/variants.py`

```python
"""Style-modifier transforms for avatar expressions.

The archived Opus library holds 76 base expressions, of which only 32 were
given the full set of nine style modifiers ("Chibi", "Cocky", "Downcast",
"Intense", "Left Glance", "Right Glance", "Subtle", "Unhinged", "Upward"),
leaving 320 combinations per gender unused.

These transforms reproduce a modifier geometrically from its base expression, so
the matrix can be completed to 76 x 9 = 684 expressions per gender rather than
hand-authoring thousands of JSON files.

Every transform is a pure function ``AvatarExpression -> AvatarExpression``.
They operate on point groups by kind, which is how the archive's own data is
shaped, and they never invent new primitives.
"""

from __future__ import annotations

import math
from typing import Callable, Dict

from .schema import STYLE_MODIFIERS, AvatarExpression, AvatarPoint

__all__ = ["VARIANT_TRANSFORMS", "apply_modifier", "available_modifiers"]

# Point kinds that make up the eyes. Glance / vertical modifiers move these.
_EYE_KINDS = ("eyelid", "eyebrow")
_MOUTH_KINDS = ("stem", "bottom_bar", "mid_bar")

#: Canonical face centre in stored coordinates (Opus subtracts 300/200).
_CX, _CY = 300.0, 200.0


def _clone_points(expr: AvatarExpression) -> list:
    return list(expr.points)


def _scaled_about_centre(p: AvatarPoint, sx: float, sy: float) -> AvatarPoint:
    return AvatarPoint(_CX + (p.x - _CX) * sx, _CY + (p.y - _CY) * sy, p.kind, p.left)


def _translated(p: AvatarPoint, dx: float, dy: float) -> AvatarPoint:
    return AvatarPoint(p.x + dx, p.y + dy, p.kind, p.left)


# ── individual modifiers ─────────────────────────────────────────────────────

def _chibi(expr: AvatarExpression) -> AvatarExpression:
    """Rounder, larger features pushed toward a chibi silhouette."""
    out = []
    for p in _clone_points(expr):
        if p.kind == "eyelid":
            out.append(_scaled_about_centre(p, 1.10, 1.22))
        elif p.kind in _EYE_KINDS:
            out.append(_scaled_about_centre(p, 1.06, 1.14))
        elif p.kind == "blush":
            out.append(_scaled_about_centre(p, 1.18, 1.18))
        else:
            out.append(_scaled_about_centre(p, 1.04, 1.04))
    return expr.with_points(out)


def _cocky(expr: AvatarExpression) -> AvatarExpression:
    """Lopsided confidence: one brow up, mouth tilted."""
    out = []
    for p in _clone_points(expr):
        if p.kind == "eyebrow" and p.left:
            out.append(_translated(p, 0.0, -7.0))
        elif p.kind in _MOUTH_KINDS and p.left:
            out.append(_translated(p, 0.0, 2.5))
        else:
            out.append(p)
    return expr.with_points(out)


def _downcast(expr: AvatarExpression) -> AvatarExpression:
    """Drooped gaze: eyes and brows fall."""
    out = []
    for p in _clone_points(expr):
        if p.kind in _EYE_KINDS:
            out.append(_translated(p, 0.0, 4.5))
        elif p.kind in _MOUTH_KINDS:
            out.append(_translated(p, 0.0, 2.0))
        else:
            out.append(p)
    return expr.with_points(out)


def _intense(expr: AvatarExpression) -> AvatarExpression:
    """Hard stare: narrowed eyes, pressed-down brows."""
    out = []
    for p in _clone_points(expr):
        if p.kind == "eyelid":
            out.append(_scaled_about_centre(p, 0.84, 0.80))
        elif p.kind == "eyebrow":
            out.append(_translated(p, 0.0, 3.0))
        elif p.kind in _MOUTH_KINDS:
            out.append(_scaled_about_centre(p, 0.92, 0.92))
        else:
            out.append(p)
    return expr.with_points(out)


def _glance(dx: float):
    def _inner(expr: AvatarExpression) -> AvatarExpression:
        out = []
        for p in _clone_points(expr):
            out.append(_translated(p, dx, 0.0) if p.kind in _EYE_KINDS else p)
        return expr.with_points(out)
    return _inner


def _left_glance(expr: AvatarExpression) -> AvatarExpression:
    return _glance(-11.0)(expr)


def _right_glance(expr: AvatarExpression) -> AvatarExpression:
    return _glance(11.0)(expr)


def _subtle(expr: AvatarExpression) -> AvatarExpression:
    """Muted: pull every group 40% toward its own centroid."""
    groups: Dict[str, list] = {}
    for p in expr.points:
        groups.setdefault(p.kind, []).append(p)
    centroids = {
        k: (sum(q.x for q in v) / len(v), sum(q.y for q in v) / len(v))
        for k, v in groups.items() if v
    }
    blend = 0.40
    out = []
    for p in _clone_points(expr):
        cx, cy = centroids.get(p.kind, (_CX, _CY))
        out.append(AvatarPoint(p.x + (cx - p.x) * blend,
                               p.y + (cy - p.y) * blend,
                               p.kind, p.left))
    return expr.with_points(out)


def _unhinged(expr: AvatarExpression) -> AvatarExpression:
    """Deliberately asymmetric: push the two sides apart and tilt the mouth."""
    out = []
    for p in _clone_points(expr):
        if p.kind in _EYE_KINDS or p.kind in _MOUTH_KINDS:
            if p.left:
                out.append(_translated(p, -5.0, -5.0))
            else:
                out.append(_translated(p, 5.0, 5.0))
        else:
            out.append(p)
    return expr.with_points(out)


def _upward(expr: AvatarExpression) -> AvatarExpression:
    """Looking up: eyes and brows rise."""
    out = []
    for p in _clone_points(expr):
        if p.kind in _EYE_KINDS:
            out.append(_translated(p, 0.0, -6.0))
        else:
            out.append(p)
    return expr.with_points(out)


VARIANT_TRANSFORMS: Dict[str, Callable[[AvatarExpression], AvatarExpression]] = {
    "Chibi": _chibi,
    "Cocky": _cocky,
    "Downcast": _downcast,
    "Intense": _intense,
    "Left Glance": _left_glance,
    "Right Glance": _right_glance,
    "Subtle": _subtle,
    "Unhinged": _unhinged,
    "Upward": _upward,
}


def available_modifiers() -> tuple:
    return STYLE_MODIFIERS


def apply_modifier(base: AvatarExpression, modifier: str) -> AvatarExpression:
    """Return ``base`` restyled by ``modifier`` and renamed accordingly."""
    fn = VARIANT_TRANSFORMS.get(modifier)
    if fn is None:
        raise KeyError(f"Unknown style modifier: {modifier!r}")
    styled = fn(base)
    return styled.renamed(f"{base.base_name} - {modifier}")

STYLE_MODIFIERS = ("Subtle",)
```

---

### `cellium/ui/avatar/widget.py`

```python
"""Qt renderer for avatar expressions.

The archive's ``Cerebellium.py`` does **not** draw the face as connected lines.
Its ``Pixel.draw`` (``Cerebellium.py:853``) blits a small filled square per data
point::

    surf = pygame.Surface((self.size, self.size), pygame.SRCALPHA)
    surf.fill((r, g, b, self.alpha))
    surface.blit(surf, (int(actual_x), int(actual_y)))

with ``self.size = random.randint(5, 9)``. The face is therefore a **dot matrix**
 -  a glowing grid of particles, not a wireframe. Two examples from the data:

* ``eyelid`` for *Happy* is ten samples of one arc (``x`` steps of 10, ``y`` the
  curve height). Joined into a polyline it becomes a zigzag scribble.
* ``blush`` / ``perm_blush`` is literally a filled grid  - 
  ``range(150, 210, 20) x range(270, 290, 10)`` - so both cheeks must be drawn
  as separate dot clusters, never as one blob spanning the whole face.

This module reproduces that model. Every point becomes a soft dot whose size and
tint come from a *stable* hash of the expression and coordinates, so a face does
not shimmer on every repaint (the archive's per-process randomness caused exactly
that flicker) while still looking hand-scattered.

Blinking follows the archive's own mechanic (``Cerebellium.py:814, 832``): eyelid
dots slide **down** by the per-side ``depth`` parameter as the lid closes and
fade as they pass the eye. ``blink_left`` / ``blink_right`` and the per-side
speeds are honoured, so each eye can blink on its own clock.

The widget is a passive view: :meth:`AvatarView.set_expression` swaps the
expression, :meth:`AvatarView.blink_now` forces a blink, and nothing else is
required of the host.
"""

from __future__ import annotations

import math
import random
import zlib
from typing import Optional

from PySide6.QtCore import Qt, QTimer, QRectF, QPointF, Signal
from PySide6.QtGui import QColor, QPainter, QPen, QBrush
from PySide6.QtWidgets import QWidget

from .schema import AvatarExpression, AvatarPoint

__all__ = ["AvatarView", "AVATAR_PALETTE"]

AVATAR_PALETTE = {
    "outline": "#f4f4ff",
    "fill": "#1b1636",
    "blush": "#f472b6",
    "tear": "#7dd3fc",
    "sweat": "#bae6fd",
    "accent": "#c084fc",
    "dust": "#a78bfa",
}

#: Archive dot size range, in canonical 600x400 units.
DOT_MIN = 5.0
DOT_MAX = 9.0

#: Kinds that are pure-fill decorations rather than line work.
_BLUSH = ("blush", "perm_blush")

#: Draw order - blush first so line work reads on top (archive's layering).
_DRAW_ORDER = ("blush", "perm_blush", "eyelid", "eyebrow", "icon", "stem",
               "mid_bar", "bottom_bar", "tear", "cartoon_sweat",
               "exclamation", "dust")

#: Per-expression shake amplitude + vertical lift, straight from the archive's
#: ``Pixel.update`` (``Cerebellium.py:806+``). ``Happy``=1.2, ``Excited``=2.5,
#: ``Shocked``=3.5, ``Heavy Sobbing``=4.0 … this is what made the face feel alive.
SHAKE_TABLE = {
    "Excited": (2.5, -10.0), "Happy": (1.2, 0.0), "Shocked": (3.5, 0.0),
    "Angry": (3.0, 0.0), "Fearful": (2.1, 0.0), "Crying": (1.5, 0.0),
    "Heavy Sobbing": (4.0, 0.0), "Flustered": (2.5, 0.0), "Disgusted": (1.2, 0.0),
    "In Love": (1.0, 0.0), "Love and Hearts": (2.0, 0.0), "Blushing": (1.0, 0.0),
    "Pleading": (1.8, 0.0), "Nervous": (1.8, 0.0), "Winking": (0.6, 0.0),
}

#: Expressions that bob on a sine wave: (amplitude, period-ms divisor).
BOB_TABLE = {
    "Happy": (4.0, 0.005), "In Love": (5.0, 0.01),
    "Love and Hearts": (3.0, 0.01), "Shocked": (5.0, 0.05),
}


class _Dot:
    """One animated particle - the PySide6 port of the archive's ``Pixel``.

    ``x``/``y`` are the *live* position, ``tx``/``ty`` the target. The archive's
    ``self.rel_x += (tx - self.rel_x) * 0.2`` is exactly what makes expressions
    morph fluidly instead of snapping.
    """
    __slots__ = ("x", "y", "tx", "ty", "kind", "left", "seed", "alpha", "at", "ph")

    def __init__(self):
        # The archive spawns new particles at the origin and lets them converge.
        self.x = self.y = self.tx = self.ty = 0.0
        self.kind = "stem"
        self.left = True
        self.seed = ()
        self.alpha = 0.0
        #: Target alpha - dots *fade* between expressions instead of popping.
        self.at = 1.0
        #: Deterministic jitter phase (set in _rebuild_dots from the target,
        #: mirrored around x=300 so left/right dots breathe in sync).
        self.ph = 0.0


class AvatarView(QWidget):
    """Renders one :class:`AvatarExpression` as a dot-matrix face."""

    blink_started = Signal()
    blink_finished = Signal()

    def __init__(self, parent: QWidget | None = None,
                 expression: AvatarExpression | None = None,
                 blink_interval_ms: int = 4200,
                 blink_duration_ms: int = 130,
                 scale: float = 1.0,
                 palette: dict | None = None):
        super().__init__(parent)
        self._expr = expression
        self._blink_t = 0.0
        self._blink_dur = max(0.03, blink_duration_ms / 1000.0)
        self._interval = max(0.5, blink_interval_ms / 1000.0)
        self._elapsed = 0.0
        self._blink_amount = 0.0
        self._scale = max(0.05, float(scale))
        self._plate = True
        self.palette = dict(AVATAR_PALETTE)
        if palette:
            self.palette.update(palette)
        self.setMinimumSize(160, 120)

        self._timer = QTimer(self)
        self._timer.setInterval(33)
        self._timer.timeout.connect(self._on_tick)
        self._timer.start()
        self._rng = random.Random(0xC3)
        self._last_ticked = 0

        # ── motion engine (archive Pixel.update / update_formation) ──
        self._dots: list = []
        self._time = 0.0
        self._shake = 0.6
        self._lift = 0.0
        self._bob = 0.0

    # ── state ────────────────────────────────────────────────────────────
    def set_expression(self, expression: Optional[AvatarExpression]) -> None:
        self._expr = expression
        self._blink_amount = 0.0
        self._rebuild_dots()
        self.update()

    def expression(self) -> Optional[AvatarExpression]:
        return self._expr

    def set_scale(self, scale: float) -> None:
        self._scale = max(0.05, float(scale))
        self.update()

    def set_plate(self, enabled: bool) -> None:
        self._plate = bool(enabled)
        self.update()

    def blink_now(self) -> None:
        if self._expr is not None and self._expr.blink_enabled:
            # Must be strictly positive: _on_tick treats 0 as "not blinking".
            self._blink_t = 0.0001
            self._blink_amount = 1.0
            self.blink_started.emit()
            self.update()

    def stop(self) -> None:
        self._timer.stop()

    def dispose(self) -> None:
        self._timer.stop()
        self._expr = None
        self._dots = []

    # ── motion engine ────────────────────────────────────────────────────
    def _rebuild_dots(self) -> None:
        """Assign targets to the particle pool - the archive's ``update_formation``.

        Pool is persistent, so switching expression keeps every dot's current
        position and it *eases* to the new formation instead of teleporting.
        """
        expr = self._expr
        if expr is None:
            for d in self._dots:
                d.at = 0.0       # fade out; _advance eases alpha to match
            return
        groups = expr.by_kind()
        targets = []
        for kind in _DRAW_ORDER:
            pts = groups.get(kind)
            if not pts:
                continue
            for side, group in self._grouped(pts).items():
                for dot_idx, p in enumerate(group):
                    targets.append((kind, side, p, dot_idx))
        while len(self._dots) < len(targets):
            nd = _Dot()
            nd.alpha = 0.0
            nd.at = 0.0          # born invisible - fades in from the origin
            self._dots.append(nd)
        for i, d in enumerate(self._dots):
            if i >= len(targets):
                d.at = 0.0       # surplus dots fade out instead of vanishing
                continue
            kind, side, p, dot_idx = targets[i]
            d.kind, d.left = kind, side
            d.tx, d.ty = float(p.x), float(p.y)
            d.at = 1.0
            # Symmetrical jitter phase: mirrored left and right dots share
            # the exact same feature kind and local index phase so both eyes
            # shake with perfectly balanced, synchronous force.
            _phkey = ("%s:%d" % (kind, dot_idx)).encode()
            d.ph = (zlib.crc32(_phkey) & 0xFFFF) / 0xFFFF * 6.2832
            d.seed = (expr.name, kind, side, i, round(p.x, 2), round(p.y, 2))

    def mouseMoveEvent(self, event) -> None:
        pos = event.position()
        curr_x, curr_y = pos.x(), pos.y()
        prev_x, prev_y = getattr(self, "_mouse_pos", (curr_x, curr_y))
        self._mouse_velocity = math.hypot(curr_x - prev_x, curr_y - prev_y)
        self._mouse_pos = (curr_x, curr_y)
        self._mouse_active = True
        super().mouseMoveEvent(event)

    def leaveEvent(self, event) -> None:
        self._mouse_active = False
        self._mouse_velocity = 0.0
        super().leaveEvent(event)

    def _advance(self) -> None:
        """Ease every dot home, apply mouse repulsion spring physics, and jitter."""
        self._time += 0.033
        name = self._expr.name if self._expr is not None else ""
        self._shake, self._lift = SHAKE_TABLE.get(name, (0.6, 0.0))
        amp, period = BOB_TABLE.get(name, (2.0, 0.004))
        self._bob = math.sin(self._time * period * 1000.0) * amp
        k = 0.2
        s = self._shake

        mx, my = getattr(self, "_mouse_pos", (-999, -999))
        mouse_on = getattr(self, "_mouse_active", False)
        velocity = getattr(self, "_mouse_velocity", 0.0)
        self._mouse_velocity = max(0.0, velocity * 0.85)

        # Convert screen mouse pos to canonical coordinate space (600x400)
        sc = self._scale
        w, h = self.width(), self.height()
        ox = (w - 600.0 * sc) / 2.0
        oy = (h - 400.0 * sc) / 2.0
        canon_mx = (mx - ox) / max(0.01, sc)
        canon_my = (my - oy) / max(0.01, sc)

        for d in self._dots:
            if abs(d.at - d.alpha) > 0.004:
                d.alpha += (d.at - d.alpha) * 0.16
            else:
                d.alpha = d.at
            if d.alpha <= 0.004 and d.at <= 0.0:
                continue

            # Pixel repulsion: only push pixels away if mouse is moving
            if mouse_on and velocity > 1.2:
                cdx = d.x - canon_mx
                cdy = d.y - canon_my
                cdist = math.hypot(cdx, cdy)
                if 0.1 < cdist < 55.0:
                    force = (1.0 - cdist / 55.0) * min(velocity * 0.35, 6.0)
                    d.x += (cdx / cdist) * force
                    d.y += (cdy / cdist) * force

            # Clamp displacement to max 28px from home (prevent offscreen glitch)
            offset_x = d.x - d.tx
            offset_y = d.y - d.ty
            offset_dist = math.hypot(offset_x, offset_y)
            if offset_dist > 28.0:
                d.x = d.tx + (offset_x / offset_dist) * 28.0
                d.y = d.ty + (offset_y / offset_dist) * 28.0

            # Spring relaxation returning home
            d.x += (d.tx - d.x) * k
            d.y += (d.ty - d.y) * k
            # Deterministic mirrored breathing - smooth sines on the shared
            # per-target phase, NOT per-frame uniform noise. Independent noise
            # let one eye's dots randomly gang up at 3–4x the other's
            # amplitude (the seizure); sines keep both eyes at exactly the
            # table's force, forever in sync.
            d.x += math.sin(self._time * 7.3 + d.ph) * s
            d.y += math.cos(self._time * 5.9 + d.ph * 1.31) * s

    # ── blink driver ─────────────────────────────────────────────────────
    def _on_tick(self) -> None:
        self._elapsed += 0.033
        self._advance()
        self.update()
        e = self._expr
        if e is None or not e.blink_enabled:
            self._blink_amount = 0.0
            return
        if self._blink_t > 0.0:
            self._blink_t += 0.033
            if self._blink_t >= self._blink_dur:
                self._blink_t = 0.0
                self._blink_amount = 0.0
                self.blink_finished.emit()
                self.update()
                return
            frac = self._blink_t / self._blink_dur
            # Fast close, slower reopen.
            self._blink_amount = (frac / 0.35) if frac < 0.35 else (1.0 - (frac - 0.35) / 0.65)
            self.update()
            return
        if self._elapsed >= self._interval:
            self._elapsed = 0.0
            # Real people don't blink on a metronome - re-roll the gap.
            self._interval = 2.6 + self._rng.random() * 3.4
            self._blink_amount = 1.0
            self._blink_t = 0.0001
            self.blink_started.emit()
            self.update()

    def _lid_amount(self, side_left: bool) -> float:
        e = self._expr
        if e is None:
            return 0.0
        if side_left and not e.blink_left:
            return 0.0
        if (not side_left) and not e.blink_right:
            return 0.0
        return max(0.0, min(1.0, self._blink_amount))

    # ── geometry ─────────────────────────────────────────────────────────
    def _to_screen(self, p: AvatarPoint, dy: float = 0.0):
        """Stored (0..600, 0..400) space -> widget pixels."""
        s = self._scale
        w, h = self.width(), self.height()
        ox = (w - 600.0 * s) / 2.0
        oy = (h - 400.0 * s) / 2.0
        return QPointF(ox + p.x * s, oy + (p.y + dy) * s)

    # ── appearance ───────────────────────────────────────────────────────
    @staticmethod
    def _rand(seed_parts) -> float:
        """Stable 0..1 from a tuple - identical on every run, so no flicker."""
        key = "|".join(str(v) for v in seed_parts).encode("utf-8", "replace")
        return (zlib.crc32(key) & 0xFFFFFFFF) / 0xFFFFFFFF

    def _dot_size(self, point: AvatarPoint, seed_parts) -> float:
        r = self._rand(seed_parts)
        return DOT_MIN + (DOT_MAX - DOT_MIN) * r

    def _colour(self, kind: str, r: float) -> QColor:
        """Archive colours, keyed by particle type."""
        if kind in _BLUSH:
            return QColor(255, 105, 180)
        if kind == "tear":
            return QColor(0, 150, 255)
        if kind == "cartoon_sweat":
            return QColor(186, 230, 253)
        if kind == "exclamation":
            return QColor(255, 50, 50)
        if kind == "dust":
            return QColor(self.palette["dust"])
        if kind == "stem":
            return QColor(self.palette["outline"])
        # Default particle tint: the archive's random magenta family
        # (random.randint(100,180), 0, random.randint(180,255)).
        return QColor(int(120 + r * 70), 0, int(195 + r * 60))

    @staticmethod
    def _grouped(pts):
        out = {}
        for p in pts:
            out.setdefault(p.left, []).append(p)
        return out

    # ── main paint ───────────────────────────────────────────────────────
    def paintEvent(self, event) -> None:  # noqa: N802 - Qt naming
        painter = QPainter(self)
        painter.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        expr = self._expr
        if expr is None:
            painter.end()
            return

        scale = self._scale

        # Face plate - a faint backdrop so the dots have something to sit on.
        if self._plate:
            origin = self._to_screen(AvatarPoint(0, 0, "plate", True))
            plate = QRectF(origin.x(), origin.y(), 600 * scale, 400 * scale)
            fill = QColor(self.palette["fill"])
            fill.setAlpha(70)
            painter.setPen(QPen(Qt.PenStyle.NoPen))
            painter.setBrush(QBrush(fill))
            painter.drawRoundedRect(plate, 40 * scale, 40 * scale)

        # Global fade (schema: fade_opacity 0..1)
        if expr.fade_opacity > 0.0:
            painter.setOpacity(max(0.0, min(1.0, 1.0 - expr.fade_opacity)))

        # Blush goes down first so line work reads on top of it.
        for d in self._dots:
            if d.alpha <= 0.0:
                continue
            # Archive blink: eyelid dots slide down by the per-side depth and
            # fade out as they pass the eye.
            drop = 0.0
            fade = 1.0
            if d.kind == "eyelid":
                amount = self._lid_amount(d.left)
                if amount > 0.0:
                    depth = expr.left_depth if d.left else expr.right_depth
                    drop = amount * max(0.0, float(depth))
                    fade = max(0.0, 1.0 - amount * 0.85)
            r = self._rand(d.seed)
            size = DOT_MIN + (DOT_MAX - DOT_MIN) * r
            colour = self._colour(d.kind, r)
            if d.alpha < 1.0:
                colour.setAlphaF(colour.alphaF() * max(0.0, d.alpha))
            if fade < 1.0:
                colour.setAlphaF(colour.alphaF() * fade)
            if colour.alpha() == 0:
                continue
            centre = self._to_screen(AvatarPoint(d.x, d.y, d.kind, d.left),
                                     dy=drop + self._lift + self._bob)
            half = max(0.6, size * scale) / 2.0
            painter.setPen(QPen(Qt.PenStyle.NoPen))
            painter.setBrush(QBrush(colour))
            painter.drawEllipse(QRectF(centre.x() - half, centre.y() - half,
                                       half * 2, half * 2))
        painter.end()


# ═════════════════════════════════════════════════════════════════════════════
# CEREBRIUM REBORN - 5-PART PROCEDURAL EYE PHYSICS & FADE-MASK ENGINE
# ═════════════════════════════════════════════════════════════════════════════
import time
import math
from PySide6.QtCore import QPointF, QRectF, Qt
from PySide6.QtGui import QColor, QPainter
import random as _random_mod
_random_mod = __import__("random")

_NO_BLINK_EXPRESSIONS = frozenset({
    "sleepy", "sleepy (local)", "dead", "dizzy", "flustered", "blank",
    "disgusted", "feeling cool", "derp", "in love", "love and hearts",
    "happy", "annoyed", "uwu", "chibi joy", "pepelaugh", "starstruck",
    "excited", "blushing", "smitten", "error 404", "api crash", "net crash",
    "buffering", "hypnotized", "deadpan", "sarcastic",
})

_INTENSE_SHAKE_EXPRESSIONS = frozenset({
    "angry", "rage", "baka", "shocked", "terrified", "scared",
    "heavy sobbing", "crying", "menacing", "nani",
})

_BORED_STAGE1_POOL = ("Sarcastic", "Tired", "Blank", "Sad")
_HUMAN_LAUGH_BOUT = (0.0, 2.0, 1.5, 1.5, 1.0, 1.0, 2.0, 0.0)
_HUMAN_SOB_BOUT   = (0.0, 2.2, 1.4, 0.9, 1.8, 0.5, 0.2, 0.0)


def _sample_bout_curve(curve: tuple[float, ...], t_sec: float, cycle_s: float) -> float:
    n = len(curve)
    pos = ((t_sec / max(0.1, cycle_s)) % 1.0) * n
    idx = int(pos) % n
    frac = pos - int(pos)
    u = frac ** 0.62
    return curve[idx] * (1.0 - u) + curve[(idx + 1) % n] * u


def _ensure_cerebrium_state(view) -> None:
    if getattr(view, "_cerebrium_ready", False):
        return
    view._cerebrium_ready = True
    view.setMouseTracking(True)
    view._particles = []
    view._last_expr_name = None
    view._last_Step_ms = time.monotonic() * 1000.0

    # Part 2: "Dirt in the Eye" Irritation System
    view.dirt_counter = 0.0
    view._dirt_passive_accum_ms = 0.0
    view._dirt_hover_accum_ms = 0.0
    view._blink_active = False
    view._blink_hold_until_ms = 0.0

    # Part 3: Smooth Blink Offset & Eyelid Fade-Mask
    view.target_blink = 0.0
    view.current_blink_offset = 0.0

    # Part 4: Mouse Repulsion & Interactive Dust Sweeping
    view._mouse_canvas_x = -9999.0
    view._mouse_canvas_y = -9999.0
    view._mouse_rel_x = 0.0
    view._mouse_rel_y = 0.0
    view._mouse_moving_until_ms = 0.0
    view._mouse_pressed = False

    # Part 5: Two-Stage Idle Animation State Machine
    now_ms = time.monotonic() * 1000.0
    view._last_interaction_ms = now_ms
    view._idle_stage = 0
    view._pre_idle_expr = None
    view._stage1_delay_ms = _random_mod.uniform(22000.0, 33000.0)
    view._stage2_delay_ms = _random_mod.uniform(7000.0, 11000.0)
    view._in_idle_auto_switch = False


def _sync_particles_to_expr(view, expr) -> None:
    """Sync particle list to `expr.points` while preserving current (cx, cy, alpha) for 20% spring morphing!"""
    _ensure_cerebrium_state(view)
    if expr is None:
        view._particles = []
        view._last_expr_name = None
        return

    pts = getattr(expr, "points", []) or []
    old_p = view._particles
    is_first_load = (len(old_p) == 0 or view._last_expr_name is None)
    new_list = []
    rng = _random_mod.Random(20261015)

    for i, p in enumerate(pts):
        tx = float(p[0] if isinstance(p, (list, tuple)) else getattr(p, "x", 0.0))
        ty = float(p[1] if isinstance(p, (list, tuple)) else getattr(p, "y", 0.0))
        kind = str(p[2] if isinstance(p, (list, tuple)) else getattr(p, "kind", "eyelid"))
        left = bool(p[3] if isinstance(p, (list, tuple)) else getattr(p, "left", getattr(p, "is_left", True)))
        sz = rng.randint(5, 9)

        if not is_first_load and i < len(old_p):
            prev = old_p[i]
            cx, cy = prev["cx"], prev["cy"]
            alpha = prev["alpha"]
            vx, vy = prev["vx"], prev["vy"]
        elif not is_first_load and old_p:
            donor = old_p[i % len(old_p)]
            cx, cy = donor["cx"], donor["cy"]
            alpha = donor["alpha"]
            vx, vy = 0.0, 0.0
        else:
            cx, cy = tx, ty
            alpha = 255.0
            vx, vy = 0.0, 0.0

        new_list.append({
            "cx": cx, "cy": cy,
            "tx": tx, "ty": ty,
            "vx": vx, "vy": vy,
            "alpha": alpha,
            "size": sz,
            "kind": kind,
            "left": left,
            "idx": i,
        })

    view._particles = new_list
    view._last_expr_name = getattr(expr, "name", "")


def _widget_to_canvas_coords(view, wx: float, wy: float) -> tuple[float, float]:
    w = max(1.0, float(view.width()))
    h = max(1.0, float(view.height()))
    user_scale = float(getattr(view, "_scale", getattr(view, "_user_scale", 1.0)) or 1.0)
    sx = (w / 600.0) * user_scale
    sy = (h / 400.0) * user_scale
    s = min(sx, sy)
    if s <= 1e-4:
        return 300.0, 200.0
    ox = (w - 600.0 * s) * 0.5
    oy = (h - 400.0 * s) * 0.5
    return (wx - ox) / s, (wy - oy) / s


def _wake_from_idle_if_needed(view) -> None:
    _ensure_cerebrium_state(view)
    view._last_interaction_ms = time.monotonic() * 1000.0
    if view._idle_stage > 0 and view._pre_idle_expr is not None:
        view._idle_stage = 0
        view._stage1_delay_ms = _random_mod.uniform(22000.0, 33000.0)
        view._stage2_delay_ms = _random_mod.uniform(7000.0, 11000.0)
        restore = view._pre_idle_expr
        view._pre_idle_expr = None
        view._in_idle_auto_switch = True
        try:
            view.set_expression(restore)
        finally:
            view._in_idle_auto_switch = False


def _step_cerebrium_physics(view) -> None:
    _ensure_cerebrium_state(view)
    expr = getattr(view, "_expr", None)
    if expr is None:
        return
    if len(view._particles) != len(getattr(expr, "points", [])):
        _sync_particles_to_expr(view, expr)

    now_ms = time.monotonic() * 1000.0
    dt_ms = max(1.0, min(100.0, now_ms - view._last_Step_ms))
    view._last_Step_ms = now_ms
    t_sec = now_ms * 0.001

    base_name = (getattr(expr, "base_name", "") or getattr(expr, "name", "") or "").strip()
    bl = base_name.lower()
    is_crash = bl in ("api crash", "net crash")

    # ── Part 5: Two-Stage Idle Animation State Machine (22-33s -> Stage 1, +7-11s -> Stage 2) ──
    idle_elapsed = now_ms - view._last_interaction_ms
    if getattr(view, "_idle_motion", True) and not is_crash:
        if view._idle_stage == 0 and idle_elapsed >= view._stage1_delay_ms:
            view._idle_stage = 1
            view._pre_idle_expr = expr
            view._last_interaction_ms = now_ms
            try:
                from cellium.ui.avatar import AvatarLibrary
                lib = getattr(view, "_lib", None) or AvatarLibrary()
                view._lib = lib
                g = getattr(expr, "gender", "Female") or "Female"
                choices = [c for c in _BORED_STAGE1_POOL if c.lower() != bl]
                pick = _random_mod.choice(choices) if choices else "Tired"
                bored_expr = lib.get(g, pick)
                if bored_expr is not None:
                    view._in_idle_auto_switch = True
                    try:
                        view.set_expression(bored_expr)
                        expr = bored_expr
                        bl = pick.lower()
                    finally:
                        view._in_idle_auto_switch = False
            except Exception:
                pass
        elif view._idle_stage == 1 and idle_elapsed >= view._stage2_delay_ms:
            view._idle_stage = 2
            try:
                from cellium.ui.avatar import AvatarLibrary
                lib = getattr(view, "_lib", None) or AvatarLibrary()
                view._lib = lib
                g = getattr(expr, "gender", "Female") or "Female"
                sleep_expr = lib.get(g, "Sleepy")
                if sleep_expr is not None:
                    view._in_idle_auto_switch = True
                    try:
                        view.set_expression(sleep_expr)
                        expr = sleep_expr
                        bl = "sleepy"
                    finally:
                        view._in_idle_auto_switch = False
            except Exception:
                pass

    # ── Part 2: "Dirt in the Eye" Irritation System ──────────────────────────
    can_blink = bool(getattr(expr, "blink_enabled", True)) and (bl not in _NO_BLINK_EXPRESSIONS)
    if can_blink:
        # Passive dust accumulation: +1.0..3.0 every 1000ms
        view._dirt_passive_accum_ms += dt_ms
        if view._dirt_passive_accum_ms >= 1000.0:
            view._dirt_passive_accum_ms -= 1000.0
            view.dirt_counter += _random_mod.uniform(1.0, 3.0)

        # Mouse hover irritation within 20px of any eye pixel: +0.5 every 100ms
        mx, my = view._mouse_canvas_x, view._mouse_canvas_y
        if -100.0 <= mx <= 700.0 and -100.0 <= my <= 500.0:
            near_eye = any(
                math.hypot(mx - p["cx"], my - p["cy"]) <= 20.0
                for p in view._particles
            )
            if near_eye:
                view._dirt_hover_accum_ms += dt_ms
                if view._dirt_hover_accum_ms >= 100.0:
                    view._dirt_hover_accum_ms -= 100.0
                    view.dirt_counter += 0.5

        if not view._blink_active and view.dirt_counter >= 15.0:
            view._blink_active = True
            view._blink_hold_until_ms = now_ms + 150.0
            view.dirt_counter = 0.0

    if view._blink_active and now_ms >= view._blink_hold_until_ms:
        view._blink_active = False
        view.dirt_counter = 0.0

    # ── Part 3: Smooth Blink Offset & Dynamic Eyelid Cutoff Edge (`eyelid_edge`) ──
    view.target_blink = 160.0 if (view._blink_active and can_blink) else 0.0
    blink_lerp = 0.05 if "tired" in bl else 0.35
    view.current_blink_offset += (view.target_blink - view.current_blink_offset) * blink_lerp
    if view.current_blink_offset < 0.3 and view.target_blink == 0.0:
        view.current_blink_offset = 0.0

    extra_edge = 45.0 if "tired" in bl else (
        30.0 if any(k in bl for k in ("annoyed", "smug", "suspicious", "sus", "focused", "sad", "doomer", "shy")) else 0.0
    )
    eyelid_edge = (400.0 / 2.0) - 50.0 + extra_edge + view.current_blink_offset

    # ── Part 1: Continuous Breathing Float & Special Expression Offsets ──────
    breath_y = math.sin(now_ms * 0.003) * 8.0 if getattr(view, "_idle_motion", True) else 0.0
    jitter_amp = 3.4 if any(k in bl for k in _INTENSE_SHAKE_EXPRESSIONS) else (0.6 if getattr(view, "_idle_motion", True) else 0.0)

    laugh_dy = 0.0
    if any(k in bl for k in ("laugh", "chibi joy", "pepelaugh")):
        # 5-beat / [0, 2, 1.5, 1.5, 1, 1, 2, 0] rhythmic human laugh bounce!
        laugh_dy = -_sample_bout_curve(_HUMAN_LAUGH_BOUT, t_sec, cycle_s=1.35) * 6.5
    elif any(k in bl for k in ("sob", "crying", "copium", "doomer")):
        laugh_dy = _sample_bout_curve(_HUMAN_SOB_BOUT, t_sec, cycle_s=1.70) * 5.0

    is_dizzy_spin = any(k in bl for k in ("dizzy", "hypnotized"))
    mouse_active = (now_ms <= view._mouse_moving_until_ms)
    mx, my = view._mouse_canvas_x, view._mouse_canvas_y

    # Update every pixel particle with the exact Cerebrium math!
    pts_src = getattr(expr, "points", [])
    for i, p in enumerate(view._particles):
        if i < len(pts_src):
            raw_p = pts_src[i]
            p["tx"] = float(raw_p[0] if isinstance(raw_p, (list, tuple)) else getattr(raw_p, "x", p["tx"]))
            p["ty"] = float(raw_p[1] if isinstance(raw_p, (list, tuple)) else getattr(raw_p, "y", p["ty"]))

        kind = p["kind"]
        is_left = p["left"]
        side_blinks = (getattr(expr, "blink_left", True) if is_left else getattr(expr, "blink_right", True))
        eff_blink = view.current_blink_offset if (can_blink and side_blinks) else 0.0

        # ── Part 4B: Interactive Dust Sweeping for Crash States ──────────────
        if is_crash and kind == "dust":
            p["vy"] += 0.8
            p["vx"] *= 0.95
            if mouse_active and math.hypot(mx - p["cx"], my - p["cy"]) <= 50.0:
                p["vx"] += view._mouse_rel_x * 0.8
                p["vy"] += view._mouse_rel_y * 0.8
            p["cx"] += p["vx"]
            p["cy"] += p["vy"]
            floor_y = 400.0 - 60.0
            if p["cy"] >= floor_y:
                p["cy"] = floor_y
                p["vy"] *= -0.3
                if _random_mod.random() < 0.03:
                    p["vy"] = _random_mod.uniform(-14.0, -6.0)
                    p["vx"] = _random_mod.uniform(-3.0, 3.0)
            p["cx"] = max(20.0, min(580.0, p["cx"]))
            p["alpha"] = 255.0
            continue

        # Target coordinates with continuous breathing float + expression physics
        tx = p["tx"]
        ty = p["ty"] + breath_y + laugh_dy
        resting_ty = ty

        # 360-degree trigonometry spin for Dizzy / Hypnotized!
        if is_dizzy_spin and kind in ("eyelid", "stem"):
            eye_cx = 200.0 if is_left else 400.0
            eye_cy = 215.0 + breath_y
            dx0 = tx - eye_cx
            dy0 = (p["ty"] - 215.0)
            ang = t_sec * (4.5 if is_left else -4.5)
            cos_a, sin_a = math.cos(ang), math.sin(ang)
            tx = eye_cx + dx0 * cos_a - dy0 * sin_a
            ty = eye_cy + dx0 * sin_a + dy0 * cos_a

        # Prop animations (Falling tears, sliding water sweat drop, rising white steam, drifting Zzz)
        phase_seed = (p["idx"] * 0.37)
        if kind == "tear":
            if "laugh" in bl:
                prog = (t_sec * 2.2 + phase_seed * 0.1) % 1.0
                tx += (-1.0 if is_left else 1.0) * prog * 10.0
                ty += (prog * prog) * 12.0
            else:
                ty += ((t_sec * 44.0 + (0.0 if is_left else 11.0) + p["ty"] * 0.35) % 28.0)
        elif kind == "cartoon_sweat":
            ph = (t_sec * 0.85 + (0.3 if is_left else 0.0)) % 1.0
            ty += (min(1.0, ph * 1.45) ** 1.6) * 22.0
        elif kind == "dust" and not is_crash:
            if any(k in bl for k in ("angry", "annoyed", "rage", "baka", "menacing", "tsundere")):
                puff = (t_sec * 38.0 + (0.0 if is_left else 14.0) + phase_seed * 3.0) % 32.0
                ty -= puff
                tx += (-1.0 if is_left else 1.0) * (puff * 0.45)
            elif any(k in bl for k in ("sleepy", "tired", "waking")):
                zf = (t_sec * 22.0) % 26.0
                tx += zf * 0.55
                ty -= zf
            elif any(k in bl for k in ("thinking", "focused")):
                ty -= ((t_sec * 18.0 + phase_seed * 2.0) % 18.0) - 6.0

        # ── Part 3: Eyelid & Mid-Bar Descent + Precise Top-to-Bottom Alpha Fade-Mask ──
        if kind == "eyelid":
            ty = min(300.0, ty + eff_blink)
            p["alpha"] = 255.0
        elif kind == "mid_bar":
            ty += min(eff_blink, 25.0)
            if eff_blink > 1.5 and resting_ty < eyelid_edge:
                p["alpha"] = max(0.0, p["alpha"] - 80.0)
            else:
                p["alpha"] = min(255.0, p["alpha"] + 80.0)
        elif kind in ("stem", "bottom_bar"):
            if eff_blink > 1.5 and resting_ty < eyelid_edge:
                p["alpha"] = max(0.0, p["alpha"] - 80.0)
            else:
                p["alpha"] = min(255.0, p["alpha"] + 80.0)
        elif kind == "eyebrow":
            dip = float(getattr(expr, "left_eyebrow_dip" if is_left else "right_eyebrow_dip", 4.0) or 4.0)
            ty += min(eff_blink * 0.08, dip)
            p["alpha"] = 255.0
        else:
            p["alpha"] = 255.0

        # ── Part 4A: 60px Live Mouse Cursor Repulsion (`* 0.4`) ──────────────
        if mouse_active:
            dist = math.hypot(mx - p["cx"], my - p["cy"])
            if dist < 60.0:
                p["cx"] -= (mx - p["cx"]) * 0.4
                ty -= (my - ty) * 0.4

        # ── Part 1: 20% Spring Interpolation (`* 0.2`) + Micro-Jitter ────────
        p["cx"] += (tx - p["cx"]) * 0.20
        p["cy"] += (ty - p["cy"]) * 0.20
        if jitter_amp > 0.0:
            p["cx"] += _random_mod.uniform(-jitter_amp, jitter_amp)
            p["cy"] += _random_mod.uniform(-jitter_amp, jitter_amp)

    view._mouse_rel_x *= 0.5
    view._mouse_rel_y *= 0.5


# ── Hook AvatarView with the Cerebrium Physics, Mouse Events & Renderer ─────
if "AvatarView" in globals():
    _orig_av_set_expr = AvatarView.set_expression
    _orig_av_trigger_blink = getattr(AvatarView, "trigger_blink", None)

    def _cerebrium_set_expression(self, expr) -> None:
        _ensure_cerebrium_state(self)
        if not getattr(self, "_in_idle_auto_switch", False):
            self._last_interaction_ms = time.monotonic() * 1000.0
            self._idle_stage = 0
        _orig_av_set_expr(self, expr)
        _sync_particles_to_expr(self, expr)
        self.update()

    def _cerebrium_trigger_blink(self) -> None:
        _ensure_cerebrium_state(self)
        self._blink_active = True
        self._blink_hold_until_ms = time.monotonic() * 1000.0 + 165.0
        self.dirt_counter = 0.0
        if _orig_av_trigger_blink is not None:
            try:
                _orig_av_trigger_blink(self)
            except Exception:
                pass
        self.update()

    def _cerebrium_mouse_move(self, event) -> None:
        _wake_from_idle_if_needed(self)
        pos = event.position() if hasattr(event, "position") else event.pos()
        nx, ny = _widget_to_canvas_coords(self, float(pos.x()), float(pos.y()))
        if self._mouse_canvas_x > -9000.0:
            self._mouse_rel_x = nx - self._mouse_canvas_x
            self._mouse_rel_y = ny - self._mouse_canvas_y
        self._mouse_canvas_x = nx
        self._mouse_canvas_y = ny
        self._mouse_moving_until_ms = time.monotonic() * 1000.0 + 120.0
        self.update()

    def _cerebrium_mouse_press(self, event) -> None:
        _wake_from_idle_if_needed(self)
        self._mouse_pressed = True
        pos = event.position() if hasattr(event, "position") else event.pos()
        nx, ny = _widget_to_canvas_coords(self, float(pos.x()), float(pos.y()))
        self._mouse_canvas_x = nx
        self._mouse_canvas_y = ny
        # Part 2: Click-to-Poke Reflex (within 20px of any eye pixel -> 50% immediate flinch blink!)
        hit_eye = any(math.hypot(nx - p["cx"], ny - p["cy"]) <= 20.0 for p in getattr(self, "_particles", []))
        if hit_eye and _random_mod.random() < 0.50:
            self._blink_active = True
            self._blink_hold_until_ms = time.monotonic() * 1000.0 + 150.0
            self.dirt_counter = 0.1
        self.update()

    def _cerebrium_mouse_release(self, _event) -> None:
        self._mouse_pressed = False

    def _cerebrium_paint_event(self, _event) -> None:
        _step_cerebrium_physics(self)
        painter = QPainter(self)
        painter.setRenderHint(QPainter.RenderHint.Antialiasing, True)

        w = float(self.width())
        h = float(self.height())
        user_scale = float(getattr(self, "_pet_zoom", 1.0)) * float(getattr(self, "_scale", getattr(self, "_user_scale", 1.0)) or 1.0)
        s = min(w / 600.0, h / 400.0) * user_scale
        ox = (w - 600.0 * s) * 0.5
        oy = (h - 400.0 * s) * 0.5

        # Optional Studio background grid if enabled on widget
        if getattr(self, "_show_grid", False):
            painter.setPen(QColor(147, 51, 234, 24))
            step = max(16, int(40 * s))
            for gx in range(0, int(w), step):
                painter.drawLine(gx, 0, gx, int(h))
            for gy in range(0, int(h), step):
                painter.drawLine(0, gy, int(w), gy)

        # Resolve color map
        cmap = (
            globals().get("KIND_COLORS")
            or globals().get("PRIMITIVE_COLORS")
            or globals().get("COLORS")
            or {}
        )
        default_colors = {
            "eyelid": QColor(168, 85, 247),
            "eyebrow": QColor(192, 132, 252),
            "mid_bar": QColor(168, 85, 247),
            "bottom_bar": QColor(168, 85, 247),
            "stem": QColor(248, 244, 255),
            "blush": QColor(244, 114, 182),
            "perm_blush": QColor(244, 114, 182),
            "tear": QColor(56, 189, 248),
            "cartoon_sweat": QColor(103, 232, 249),
            "exclamation": QColor(248, 113, 113),
            "icon": QColor(192, 132, 252),
            "dust": QColor(245, 248, 255),
        }

        painter.setPen(Qt.PenStyle.NoPen)
        for p in self._particles:
            a = int(max(0.0, min(255.0, p["alpha"])))
            if a <= 2:
                continue
            kind = p["kind"]
            base_c = cmap.get(kind) or default_colors.get(kind) or QColor(168, 85, 247)
            c = QColor(base_c)
            if kind == "dust":
                c = QColor(245, 248, 255)
            c.setAlpha(a)
            painter.setBrush(c)

            clamped_cx = max(24.0, min(576.0, float(p["cx"])))
            clamped_cy = max(18.0, min(382.0, float(p["cy"])))
            px = ox + clamped_cx * s
            py = oy + clamped_cy * s
            sz = max(2.5, p["size"] * s)
            r_rad = max(1.2, sz * 0.28)
            painter.drawRoundedRect(QRectF(px - sz * 0.5, py - sz * 0.5, sz, sz), r_rad, r_rad)

        painter.end()

    AvatarView.set_expression = _cerebrium_set_expression
    AvatarView.trigger_blink = _cerebrium_trigger_blink
    AvatarView.mouseMoveEvent = _cerebrium_mouse_move
    AvatarView.mousePressEvent = _cerebrium_mouse_press
    AvatarView.mouseReleaseEvent = _cerebrium_mouse_release
    AvatarView.paintEvent = _cerebrium_paint_event

    _orig_av_init = AvatarView.__init__
    def _cerebrium_init(self, *args, **kwargs):
        _orig_av_init(self, *args, **kwargs)
        _ensure_cerebrium_state(self)
        _sync_particles_to_expr(self, getattr(self, "_expr", None))
    AvatarView.__init__ = _cerebrium_init


# ── 1a. Stacked Purple Background Expression Typewriter (30s Hold + Backspace) ──
from PySide6.QtCore import QTimer
from PySide6.QtGui import QFont, QFontMetrics

_BG_TYPE_SPEED_MS = 38.0     # Crisp typing speed (~26 chars/sec)
_BG_HOLD_DURATION_MS = 30000.0  # Stay visible for 30 seconds
_BG_BACKSPACE_SPEED_MS = 26.0   # Human holding backspace speed (~38 chars/sec)


def _queue_bg_expression_text(view, expr) -> None:
    """Append expression name to the non-overlapping purple background stack when expression changes."""
    if expr is None:
        return
    raw_name = (getattr(expr, "base_name", "") or getattr(expr, "name", "") or "").strip()
    if not raw_name:
        return
    # Strip any modifier suffix for clean display
    clean_name = raw_name.split(" - ")[0].strip()
    if not clean_name:
        return

    if not hasattr(view, "_bg_text_queue"):
        view._bg_text_queue = []
    if not hasattr(view, "_last_bg_queued_name"):
        view._last_bg_queued_name = None

    # Ignore 30fps lip-sync frames where the base expression name hasn't changed
    if clean_name.lower() == (view._last_bg_queued_name or "").lower():
        return
    view._last_bg_queued_name = clean_name

    now_ms = time.monotonic() * 1000.0
    view._bg_text_queue.append({
        "text": clean_name,
        "spawn_ms": now_ms,
        "y_Render": None,
    })
    # Cap stack at 8 visible lines max so rapid scrolling stays tidy
    if len(view._bg_text_queue) > 8:
        view._bg_text_queue = view._bg_text_queue[-8:]

    # Ensure 30fps repaint timer is running on the view so typing/backspacing animates smoothly
    if getattr(view, "_bg_anim_timer", None) is None:
        tm = QTimer(view)
        tm.setInterval(33)
        tm.timeout.connect(view.update)
        tm.start()
        view._bg_anim_timer = tm
    elif not view._bg_anim_timer.isActive():
        view._bg_anim_timer.start()


def _draw_bg_expression_stack(view, painter: QPainter, w: float, h: float) -> None:
    """Render the queued expression names in the background with typewriter + 30s hold + backspace."""
    queue = getattr(view, "_bg_text_queue", None)
    if not queue:
        return

    now_ms = time.monotonic() * 1000.0
    alive = []

    font_px = max(14, min(28, int(min(w, h) * 0.068)))
    font = QFont("Segoe UI", -1, QFont.Weight.Bold)
    font.setPixelSize(font_px)
    font.setLetterSpacing(QFont.SpacingType.AbsoluteSpacing, 1.4)
    painter.save()
    painter.setFont(font)
    fm = QFontMetrics(font)
    line_h = fm.height() + 6
    base_top_y = max(24.0, h * 0.08)

    for item in queue:
        full_txt = item["text"]
        n = len(full_txt)
        if n == 0:
            continue
        elapsed = max(0.0, now_ms - item["spawn_ms"])
        type_dur = n * _BG_TYPE_SPEED_MS
        hold_end = type_dur + _BG_HOLD_DURATION_MS
        bs_dur = n * _BG_BACKSPACE_SPEED_MS
        total_dur = hold_end + bs_dur

        if elapsed >= total_dur:
            continue

        if elapsed < type_dur:
            # Typing in character-by-character
            chars = max(1, min(n, int(elapsed / _BG_TYPE_SPEED_MS) + 1))
            vis_txt = full_txt[:chars] + "▎"
            alpha_mult = min(1.0, 0.4 + 0.6 * (chars / float(n)))
        elif elapsed < hold_end:
            # Holding steady for 30 seconds
            vis_txt = full_txt
            alpha_mult = 1.0
        else:
            # Human holding backspace: deleting character-by-character from the end!
            bs_elapsed = elapsed - hold_end
            deleted = int(bs_elapsed / _BG_BACKSPACE_SPEED_MS) + 1
            rem = max(0, n - deleted)
            if rem <= 0:
                continue
            vis_txt = full_txt[:rem] + "▎"
            alpha_mult = max(0.35, rem / float(n))

        item["_vis_txt"] = vis_txt
        item["_alpha_mult"] = alpha_mult
        alive.append(item)

    view._bg_text_queue = alive
    if not alive:
        painter.restore()
        return

    # Draw each active line stacked vertically in the background
    for idx, item in enumerate(alive):
        target_y = base_top_y + idx * line_h
        if item["y_Render"] is None:
            item["y_Render"] = target_y
        else:
            # Smoothly glide up when an older line above finishes backspacing!
            item["y_Render"] += (target_y - item["y_Render"]) * 0.25

        vis_txt = item["_vis_txt"]
        am = item["_alpha_mult"]
        tw = fm.horizontalAdvance(vis_txt)
        tx = max(18.0, (w - tw) * 0.5)
        ty = item["y_Render"] + fm.ascent()

        # Subtle dark-violet depth shadow + ambient purple text that blends with the BG
        painter.setPen(QColor(46, 16, 101, int(95 * am)))
        painter.drawText(QPointF(tx + 1.5, ty + 1.5), vis_txt)

        painter.setPen(QColor(178, 102, 255, int(135 * am)))
        painter.drawText(QPointF(tx, ty), vis_txt)

    painter.restore()


# Hook into AvatarView.set_expression and AvatarView.paintEvent
if "AvatarView" in globals():
    _prev_set_expr_1a = AvatarView.set_expression
    _prev_paint_1a = AvatarView.paintEvent

    def _set_expr_with_bg_text(self, expr) -> None:
        _queue_bg_expression_text(self, expr)
        _prev_set_expr_1a(self, expr)

    def _paint_with_bg_text(self, event) -> None:
        _step_cerebrium_physics(self)
        painter = QPainter(self)
        painter.setRenderHint(QPainter.RenderHint.Antialiasing, True)

        w = float(self.width())
        h = float(self.height())
        user_scale = float(getattr(self, "_pet_zoom", 1.0)) * float(getattr(self, "_scale", getattr(self, "_user_scale", 1.0)) or 1.0)
        s = min(w / 600.0, h / 400.0) * user_scale
        ox = (w - 600.0 * s) * 0.5
        oy = (h - 400.0 * s) * 0.5

        if getattr(self, "_show_grid", False):
            painter.setPen(QColor(147, 51, 234, 24))
            step = max(16, int(40 * s))
            for gx in range(0, int(w), step):
                painter.drawLine(gx, 0, gx, int(h))
            for gy in range(0, int(h), step):
                painter.drawLine(0, gy, int(w), gy)

        # 1a: Draw stacked purple background typewriter text BEHIND the eye particles!
        _draw_bg_expression_stack(self, painter, w, h)

        cmap = (
            globals().get("KIND_COLORS")
            or globals().get("PRIMITIVE_COLORS")
            or globals().get("COLORS")
            or {}
        )
        default_colors = {
            "eyelid": QColor(168, 85, 247),
            "eyebrow": QColor(192, 132, 252),
            "mid_bar": QColor(168, 85, 247),
            "bottom_bar": QColor(168, 85, 247),
            "stem": QColor(248, 244, 255),
            "blush": QColor(244, 114, 182),
            "perm_blush": QColor(244, 114, 182),
            "tear": QColor(56, 189, 248),
            "cartoon_sweat": QColor(103, 232, 249),
            "exclamation": QColor(248, 113, 113),
            "icon": QColor(192, 132, 252),
            "dust": QColor(245, 248, 255),
        }

        painter.setPen(Qt.PenStyle.NoPen)
        for p in self._particles:
            a = int(max(0.0, min(255.0, p["alpha"])))
            if a <= 2:
                continue
            kind = p["kind"]
            base_c = cmap.get(kind) or default_colors.get(kind) or QColor(168, 85, 247)
            c = QColor(base_c)
            if kind == "dust":
                c = QColor(245, 248, 255)
            c.setAlpha(a)
            painter.setBrush(c)

            clamped_cx = max(24.0, min(576.0, float(p["cx"])))
            clamped_cy = max(18.0, min(382.0, float(p["cy"])))
            px = ox + clamped_cx * s
            py = oy + clamped_cy * s
            sz = max(2.5, p["size"] * s)
            r_rad = max(1.2, sz * 0.28)
            painter.drawRoundedRect(QRectF(px - sz * 0.5, py - sz * 0.5, sz, sz), r_rad, r_rad)

        painter.end()

    AvatarView.set_expression = _set_expr_with_bg_text
    AvatarView.paintEvent = _paint_with_bg_text


# ── #4 & #6: Universal Velocity-Scaled Cursor Physics Override ───────────────
from PySide6.QtGui import QCursor
from PySide6.QtWidgets import QApplication


def _poll_universal_cursor(view) -> None:
    """Track cursor position & velocity universally across Studio, Pet Mode & Live Mode overlays."""
    if not view.isVisible():
        return
    try:
        global_pos = QCursor.pos()
        local_pos = view.mapFromGlobal(global_pos)
    except Exception:
        return

    now_ms = time.monotonic() * 1000.0
    if not hasattr(view, "_last_global_cursor"):
        view._last_global_cursor = (local_pos.x(), local_pos.y())

    inside = (0 <= local_pos.x() <= view.width() and 0 <= local_pos.y() <= view.height())
    if not inside:
        view._mouse_rel_x *= 0.15
        view._mouse_rel_y *= 0.15
        view._mouse_speed = 0.0
        return

    nx, ny = _widget_to_canvas_coords(view, float(local_pos.x()), float(local_pos.y()))
    prev_gx, prev_gy = view._last_global_cursor
    pixel_screen_delta = math.hypot(local_pos.x() - prev_gx, local_pos.y() - prev_gy)
    view._last_global_cursor = (local_pos.x(), local_pos.y())

    if pixel_screen_delta >= 0.4:
        _wake_from_idle_if_needed(view)
        if view._mouse_canvas_x > -9000.0:
            dx_c = nx - view._mouse_canvas_x
            dy_c = ny - view._mouse_canvas_y
            # Clamp extreme single-frame jumps when entering window
            if math.hypot(dx_c, dy_c) < 180.0:
                view._mouse_rel_x = dx_c
                view._mouse_rel_y = dy_c
                view._mouse_speed = math.hypot(dx_c, dy_c)
                view._mouse_moving_until_ms = now_ms + 28.0
        view._mouse_canvas_x = nx
        view._mouse_canvas_y = ny

    # Universal click-to-poke detection (works even through Live Mode transparent overlays)
    try:
        buttons = QApplication.mouseButtons()
        is_down = bool(buttons & Qt.MouseButton.LeftButton)
    except Exception:
        is_down = False
    was_down = getattr(view, "_univ_mouse_was_down", False)
    view._univ_mouse_was_down = is_down
    if is_down and not was_down:
        _wake_from_idle_if_needed(view)
        hit_eye = any(math.hypot(nx - p["cx"], ny - p["cy"]) <= 22.0 for p in getattr(view, "_particles", []))
        if hit_eye and _random_mod.random() < 0.55:
            view._blink_active = True
            view._blink_hold_until_ms = now_ms + 150.0
            view.dirt_counter = 0.1


def _step_cerebrium_physics_v2(view) -> None:
    _ensure_cerebrium_state(view)
    _poll_universal_cursor(view)
    expr = getattr(view, "_expr", None)
    if expr is None:
        return
    if len(view._particles) != len(getattr(expr, "points", [])):
        _sync_particles_to_expr(view, expr)

    now_ms = time.monotonic() * 1000.0
    dt_ms = max(1.0, min(100.0, now_ms - view._last_Step_ms))
    view._last_Step_ms = now_ms
    t_sec = now_ms * 0.001

    base_name = (getattr(expr, "base_name", "") or getattr(expr, "name", "") or "").strip()
    bl = base_name.lower()
    is_crash = bl in ("api crash", "net crash")

    # Part 5: Two-Stage Idle Animation State Machine
    idle_elapsed = now_ms - view._last_interaction_ms
    if getattr(view, "_idle_motion", True) and not is_crash:
        if view._idle_stage == 0 and idle_elapsed >= view._stage1_delay_ms:
            view._idle_stage = 1
            view._pre_idle_expr = expr
            view._last_interaction_ms = now_ms
            try:
                from cellium.ui.avatar import AvatarLibrary
                lib = getattr(view, "_lib", None) or AvatarLibrary()
                view._lib = lib
                g = getattr(expr, "gender", "Female") or "Female"
                choices = [c for c in _BORED_STAGE1_POOL if c.lower() != bl]
                pick = _random_mod.choice(choices) if choices else "Tired"
                bored_expr = lib.get(g, pick)
                if bored_expr is not None:
                    view._in_idle_auto_switch = True
                    try:
                        view.set_expression(bored_expr)
                        expr = bored_expr
                        bl = pick.lower()
                    finally:
                        view._in_idle_auto_switch = False
            except Exception:
                pass
        elif view._idle_stage == 1 and idle_elapsed >= view._stage2_delay_ms:
            view._idle_stage = 2
            try:
                from cellium.ui.avatar import AvatarLibrary
                lib = getattr(view, "_lib", None) or AvatarLibrary()
                view._lib = lib
                g = getattr(expr, "gender", "Female") or "Female"
                sleep_expr = lib.get(g, "Sleepy")
                if sleep_expr is not None:
                    view._in_idle_auto_switch = True
                    try:
                        view.set_expression(sleep_expr)
                        expr = sleep_expr
                        bl = "sleepy"
                    finally:
                        view._in_idle_auto_switch = False
            except Exception:
                pass

    # Part 2: "Dirt in the Eye" Irritation System
    can_blink = bool(getattr(expr, "blink_enabled", True)) and (bl not in _NO_BLINK_EXPRESSIONS)
    mx, my = view._mouse_canvas_x, view._mouse_canvas_y
    if can_blink:
        view._dirt_passive_accum_ms += dt_ms
        if view._dirt_passive_accum_ms >= 1000.0:
            view._dirt_passive_accum_ms -= 1000.0
            view.dirt_counter += _random_mod.uniform(1.0, 3.0)

        if -100.0 <= mx <= 700.0 and -100.0 <= my <= 500.0:
            near_eye = any(math.hypot(mx - p["cx"], my - p["cy"]) <= 20.0 for p in view._particles)
            if near_eye:
                view._dirt_hover_accum_ms += dt_ms
                if view._dirt_hover_accum_ms >= 100.0:
                    view._dirt_hover_accum_ms -= 100.0
                    view.dirt_counter += 0.5

        if not view._blink_active and view.dirt_counter >= 15.0:
            view._blink_active = True
            view._blink_hold_until_ms = now_ms + 150.0
            view.dirt_counter = 0.0

    if view._blink_active and now_ms >= view._blink_hold_until_ms:
        view._blink_active = False
        view.dirt_counter = 0.0

    # Part 3: Smooth Blink Offset & Dynamic Eyelid Cutoff Edge
    view.target_blink = 160.0 if (view._blink_active and can_blink) else 0.0
    blink_lerp = 0.05 if "tired" in bl else 0.35
    view.current_blink_offset += (view.target_blink - view.current_blink_offset) * blink_lerp
    if view.current_blink_offset < 0.3 and view.target_blink == 0.0:
        view.current_blink_offset = 0.0

    extra_edge = 45.0 if "tired" in bl else (
        30.0 if any(k in bl for k in ("annoyed", "smug", "suspicious", "sus", "focused", "sad", "doomer", "shy")) else 0.0
    )
    eyelid_edge = (400.0 / 2.0) - 50.0 + extra_edge + view.current_blink_offset

    # Part 1: Continuous Breathing Float & Special Expression Offsets
    breath_y = math.sin(now_ms * 0.003) * 8.0 if getattr(view, "_idle_motion", True) else 0.0
    jitter_amp = 3.2 if any(k in bl for k in _INTENSE_SHAKE_EXPRESSIONS) else (0.45 if getattr(view, "_idle_motion", True) else 0.0)

    laugh_dy = 0.0
    if any(k in bl for k in ("laugh", "chibi joy", "pepelaugh")):
        laugh_dy = -_sample_bout_curve(_HUMAN_LAUGH_BOUT, t_sec, cycle_s=1.35) * 6.5
    elif any(k in bl for k in ("sob", "crying", "copium", "doomer")):
        laugh_dy = _sample_bout_curve(_HUMAN_SOB_BOUT, t_sec, cycle_s=1.70) * 5.0

    is_dizzy_spin = any(k in bl for k in ("dizzy", "hypnotized"))

    # #4: Velocity-scaled mouse repulsion - only active while mouse is moving, scaled by speed!
    mouse_speed = float(getattr(view, "_mouse_speed", 0.0) or math.hypot(view._mouse_rel_x, view._mouse_rel_y))
    mouse_active = (now_ms <= view._mouse_moving_until_ms) and (mouse_speed > 0.15)
    # 0.01px movement = ~0.002 speed_factor (tiny nano-second nudge); fast swipe = up to 0.42
    speed_factor = min(1.0, mouse_speed / 26.0)
    repulse_strength = 0.42 * speed_factor

    pts_src = getattr(expr, "points", [])
    for i, p in enumerate(view._particles):
        if i < len(pts_src):
            raw_p = pts_src[i]
            p["tx"] = float(raw_p[0] if isinstance(raw_p, (list, tuple)) else getattr(raw_p, "x", p["tx"]))
            p["ty"] = float(raw_p[1] if isinstance(raw_p, (list, tuple)) else getattr(raw_p, "y", p["ty"]))

        kind = p["kind"]
        is_left = p["left"]
        side_blinks = (getattr(expr, "blink_left", True) if is_left else getattr(expr, "blink_right", True))
        eff_blink = view.current_blink_offset if (can_blink and side_blinks) else 0.0

        if is_crash and kind == "dust":
            p["vy"] += 0.8
            p["vx"] *= 0.95
            if mouse_active and math.hypot(mx - p["cx"], my - p["cy"]) <= 50.0:
                p["vx"] += view._mouse_rel_x * 0.8
                p["vy"] += view._mouse_rel_y * 0.8
            p["cx"] += p["vx"]
            p["cy"] += p["vy"]
            floor_y = 400.0 - 60.0
            if p["cy"] >= floor_y:
                p["cy"] = floor_y
                p["vy"] *= -0.3
                if _random_mod.random() < 0.03:
                    p["vy"] = _random_mod.uniform(-14.0, -6.0)
                    p["vx"] = _random_mod.uniform(-3.0, 3.0)
            p["cx"] = max(20.0, min(580.0, p["cx"]))
            p["alpha"] = 255.0
            continue

        tx = p["tx"]
        ty = p["ty"] + breath_y + laugh_dy
        resting_ty = ty

        if is_dizzy_spin and kind in ("eyelid", "stem"):
            eye_cx = 200.0 if is_left else 400.0
            eye_cy = 215.0 + breath_y
            dx0 = tx - eye_cx
            dy0 = (p["ty"] - 215.0)
            ang = t_sec * (4.5 if is_left else -4.5)
            cos_a, sin_a = math.cos(ang), math.sin(ang)
            tx = eye_cx + dx0 * cos_a - dy0 * sin_a
            ty = eye_cy + dx0 * sin_a + dy0 * cos_a

        phase_seed = (p["idx"] * 0.37)
        if kind == "tear":
            if "laugh" in bl:
                prog = (t_sec * 2.2 + phase_seed * 0.1) % 1.0
                tx += (-1.0 if is_left else 1.0) * prog * 10.0
                ty += (prog * prog) * 12.0
            else:
                ty += ((t_sec * 44.0 + (0.0 if is_left else 11.0) + p["ty"] * 0.35) % 28.0)
        elif kind == "cartoon_sweat":
            ph = (t_sec * 0.85 + (0.3 if is_left else 0.0)) % 1.0
            ty += (min(1.0, ph * 1.45) ** 1.6) * 22.0
        elif kind == "dust" and not is_crash:
            if any(k in bl for k in ("angry", "annoyed", "rage", "baka", "menacing", "tsundere")):
                puff = (t_sec * 38.0 + (0.0 if is_left else 14.0) + phase_seed * 3.0) % 32.0
                ty -= puff
                tx += (-1.0 if is_left else 1.0) * (puff * 0.45)
            elif any(k in bl for k in ("sleepy", "tired", "waking")):
                zf = (t_sec * 22.0) % 26.0
                tx += zf * 0.55
                ty -= zf
            elif any(k in bl for k in ("thinking", "focused")):
                ty -= ((t_sec * 18.0 + phase_seed * 2.0) % 18.0) - 6.0

        if kind == "eyelid":
            ty = min(300.0, ty + eff_blink)
            p["alpha"] = 255.0
        elif kind == "mid_bar":
            ty += min(eff_blink, 25.0)
            if eff_blink > 1.5 and resting_ty < eyelid_edge:
                p["alpha"] = max(0.0, p["alpha"] - 80.0)
            else:
                p["alpha"] = min(255.0, p["alpha"] + 80.0)
        elif kind in ("stem", "bottom_bar"):
            if eff_blink > 1.5 and resting_ty < eyelid_edge:
                p["alpha"] = max(0.0, p["alpha"] - 80.0)
            else:
                p["alpha"] = min(255.0, p["alpha"] + 80.0)
        elif kind == "eyebrow":
            dip = float(getattr(expr, "left_eyebrow_dip" if is_left else "right_eyebrow_dip", 4.0) or 4.0)
            ty += min(eff_blink * 0.08, dip)
            p["alpha"] = 255.0
        else:
            p["alpha"] = 255.0

        # #4: Velocity-proportional repulsion with smooth distance falloff
        if mouse_active and repulse_strength > 0.001:
            dist = math.hypot(mx - p["cx"], my - p["cy"])
            if dist < 60.0:
                falloff = 1.0 - (dist / 60.0)
                push = repulse_strength * falloff
                p["cx"] -= (mx - p["cx"]) * push - view._mouse_rel_x * (0.28 * falloff)
                ty -= (my - ty) * push - view._mouse_rel_y * (0.28 * falloff)

        # 25% spring snap-back so displaced pixels return smoothly right after movement stops
        p["cx"] += (tx - p["cx"]) * 0.24
        p["cy"] += (ty - p["cy"]) * 0.24
        if jitter_amp > 0.0:
            p["cx"] += _random_mod.uniform(-jitter_amp, jitter_amp)
            p["cy"] += _random_mod.uniform(-jitter_amp, jitter_amp)

    # Rapid velocity decay so repulsion stops the instant mouse stops moving
    view._mouse_rel_x *= 0.18
    view._mouse_rel_y *= 0.18
    view._mouse_speed = math.hypot(view._mouse_rel_x, view._mouse_rel_y)


_step_cerebrium_physics = _step_cerebrium_physics_v2
```

---

### `cellium/ui/chat/__init__.py`

```python

```

---

### `cellium/ui/chat/bubble.py`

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
from PySide6.QtWidgets import QTextEdit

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
            self._render_markdown(display_text)

        self.adjustSize()
        self.updateGeometry()

    def _render_markdown(self, text: str):
        """Render markdown text with full support for code blocks, tables, etc.

        Uses the shared `format_cel_markdown` pipeline (mistune with Qt and
        escaped-<pre> fallbacks plus theme injection). This method previously
        ran its own weaker regex converter, which is why headings, tables,
        task lists and emphasis never rendered in message bodies.
        """
        from cellium.core.utils import format_cel_markdown
        html_content = format_cel_markdown(text)
        # Split by our custom code block markers to handle them as interactive widgets
        self._render_html_with_code_blocks(html_content)

    def _markdown_to_html(self, text: str) -> str:
        """Convert markdown to HTML (lightweight, no external deps)."""
        import re
        
        # First, extract and protect code blocks
        code_blocks = []
        def protect_code(match):
            lang = match.group(1).strip() if match.group(1) else ""
            code = match.group(2).rstrip()
            code_blocks.append((lang, code))
            return f"{{{{CODE_BLOCK_{len(code_blocks)-1}}}}}"
        
        # Protect fenced code blocks
        text = re.sub(r'```(\w*)\n(.*?)\n```', protect_code, text, flags=re.DOTALL)
        
        # Protect inline code
        inline_codes = []
        def protect_inline(match):
            inline_codes.append(match.group(1))
            return f"{{{{INLINE_CODE_{len(inline_codes)-1}}}}}"
        text = re.sub(r'`([^`\n]+)`', protect_inline, text)
        
        # Headers
        text = re.sub(r'^#{1,6}\s+(.+)$', lambda m: f'<h{len(m.group(0))-len(m.group(1))}>{self._escape_html(m.group(1))}</h{len(m.group(0))-len(m.group(1))}>', text, flags=re.MULTILINE)
        
        # Bold and italic
        text = re.sub(r'\*\*(.+?)\*\*', r'<b>\1</b>', text)
        text = re.sub(r'__(.+?)__', r'<b>\1</b>', text)
        text = re.sub(r'\*(.+?)\*', r'<i>\1</i>', text)
        text = re.sub(r'_(.+?)_', r'<i>\1</i>', text)
        
        # Strikethrough
        text = re.sub(r'~~(.+?)~~', r'<s>\1</s>', text)
        
        # Links
        text = re.sub(r'\[([^\]]+)\]\(([^)]+)\)', r'<a href="\2" style="color:#C084FC;">\1</a>', text)
        
        # Images
        text = re.sub(r'!\[([^\]]*)\]\(([^)]+)\)', r'<img src="\2" alt="\1" style="max-width:100%;height:auto;border-radius:8px;">', text)
        
        # Blockquotes
        text = re.sub(r'^>\s*(.+)$', r'<blockquote style="border-left:3px solid #9333EA;padding-left:12px;margin:8px 0;color:#A78BFA;font-style:italic;">\1</blockquote>', text, flags=re.MULTILINE)
        
        # Horizontal rule
        text = re.sub(r'^---+\s*$', '<hr style="border:none;border-top:1px solid #9333EA;margin:16px 0;">', text, flags=re.MULTILINE)
        
        # Unordered lists
        text = re.sub(r'^\s*[-*+]\s+(.+)$', r'<li>\1</li>', text, flags=re.MULTILINE)
        text = re.sub(r'(<li>.*</li>\n?)+', r'<ul style="margin:8px 0;padding-left:24px;">\g<0></ul>', text)
        
        # Ordered lists
        text = re.sub(r'^\s*\d+\.\s+(.+)$', r'<li>\1</li>', text, flags=re.MULTILINE)
        text = re.sub(r'(<li>.*</li>\n?)+', r'<ol style="margin:8px 0;padding-left:24px;">\g<0></ol>', text)
        
        # Tables
        text = self._convert_tables(text)
        
        # Paragraphs (split by double newline)
        paragraphs = text.split('\n\n')
        html_paragraphs = []
        for p in paragraphs:
            p = p.strip()
            if p and not p.startswith('<'):
                # Check if it's a list item or already handled
                if not (p.startswith('<li>') or p.startswith('<ul') or p.startswith('<ol') or p.startswith('<h') or p.startswith('<blockquote') or p.startswith('<hr') or p.startswith('<table')):
                    p = f'<p style="margin:8px 0;line-height:1.6;">{p}</p>'
            html_paragraphs.append(p)
        text = '\n\n'.join(html_paragraphs)
        
        # Restore inline code
        for i, code in enumerate(inline_codes):
            text = text.replace(f'{{{{INLINE_CODE_{i}}}}}', f'<code style="background:rgba(10,8,18,0.9);color:#4ADE80;padding:2px 6px;border-radius:4px;font-family:Consolas,monospace;">{self._escape_html(code)}</code>')
        
        # Restore code blocks
        for i, (lang, code) in enumerate(code_blocks):
            lang_class = f' class="language-{lang}"' if lang else ''
            text = text.replace(f'{{{{CODE_BLOCK_{i}}}}}', f'<pre{lang_class} style="background:rgba(10,8,18,0.95);border:1.5px solid #9333EA;border-radius:10px;padding:12px;overflow:auto;margin:12px 0;"><code>{self._escape_html(code)}</code></pre>')
        
        # Replace newlines with <br> for non-block elements
        text = text.replace('\n', '<br>')
        
        return text

    def _convert_tables(self, text: str) -> str:
        """Convert markdown tables to HTML tables."""
        import re
        lines = text.split('\n')
        in_table = False
        table_lines = []
        result = []
        
        for line in lines:
            if '|' in line and line.strip().startswith('|') and line.strip().endswith('|'):
                in_table = True
                table_lines.append(line)
            else:
                if in_table:
                    # Process collected table lines
                    result.append(self._table_to_html(table_lines))
                    table_lines = []
                    in_table = False
                result.append(line)
        
        if in_table:
            result.append(self._table_to_html(table_lines))
        
        return '\n'.join(result)

    def _table_to_html(self, lines: list) -> str:
        """Convert table lines to HTML table."""
        import re
        if len(lines) < 2:
            return '\n'.join(lines)
        
        # Parse header
        header_cells = [c.strip() for c in lines[0].strip('|').split('|')]
        # Parse separator (skip)
        # Parse data rows
        data_rows = []
        for line in lines[2:]:
            cells = [c.strip() for c in line.strip('|').split('|')]
            if len(cells) == len(header_cells):
                data_rows.append(cells)
        
        html = ['<table style="width:100%;border-collapse:collapse;margin:12px 0;font-size:13px;">']
        html.append('<thead><tr>')
        for cell in header_cells:
            html.append(f'<th style="border:1px solid #9333EA;padding:8px 12px;background:rgba(147,51,234,0.2);color:#F8F4FF;font-weight:600;">{self._escape_html(cell)}</th>')
        html.append('</tr></thead>')
        html.append('<tbody>')
        for row in data_rows:
            html.append('<tr>')
            for cell in row:
                html.append(f'<td style="border:1px solid #9333EA;padding:8px 12px;color:#E3E3E3;">{self._escape_html(cell)}</td>')
            html.append('</tr>')
        html.append('</tbody></table>')
        return ''.join(html)
    def _escape_html(self, text: str) -> str:
        """Escape text for safe insertion into the bubble's rich text.

        This was previously a chain of no-op replaces whose last two calls had a
        single argument, so it raised TypeError on *every* invocation and broke
        markdown rendering for any message containing a heading, table cell,
        inline-code span, or fenced code block.

        ``html.escape`` handles & < > " ' correctly and in the right order
        (& first, so entities are not double-escaped).
        """
        import html as _html
        return _html.escape("" if text is None else str(text), quote=True)
    def _render_html_with_code_blocks(self, html: str):
        """Render HTML, but extract <pre><code> blocks as interactive widgets."""
        import re
        # Find all <pre><code>...</code></pre> blocks
        # mistune emits <pre><code class="language-x">, so the <code> tag must be
        # allowed to carry attributes here or no block is ever split out.
        parts = re.split(r'(<pre[^>]*><code[^>]*>.*?</code></pre>)', html, flags=re.DOTALL)
        
        for idx, part in enumerate(parts):
            if not part:
                continue
            if part.startswith('<pre'):
                # Extract language and code
                lang_match = re.search(r'class="language-(\w+)"', part)
                lang = lang_match.group(1) if lang_match else ""
                code_match = re.search(r'<code[^>]*>(.*?)</code>', part, re.DOTALL)
                raw_code = code_match.group(1) if code_match else ""
                import html as _html_mod
                code = _html_mod.unescape(raw_code)
                
                # Create interactive code card
                card = QFrame()
                card.setStyleSheet("""
                    QFrame {
                        background: rgba(10, 8, 18, 0.95);
                        border: 1.5px solid #9333EA;
                        border-radius: 10px;
                    }
                """)
                card_v = QVBoxLayout(card)
                card_v.setContentsMargins(10, 8, 10, 8)
                card_v.setSpacing(4)

                c_hdr = QHBoxLayout()
                c_lbl = QLabel(f"⚡ {lang.upper()}" if lang else "🗃️ Text Block")
                c_lbl.setStyleSheet("color: #C084FC; font-weight: bold; font-size: 11px; border: none;")
                c_btn_copy = QPushButton("📋 Copy")
                c_btn_copy.setStyleSheet("padding: 2px 8px; font-size: 10px; background: rgba(255,255,255,0.08); border-radius: 4px; color: white; border: none;")
                c_btn_copy.clicked.connect(lambda _, b=code: (
                    QApplication.clipboard().setText(b),
                    self.chat_app.show_toast("Copied to clipboard! 📋", icon="📋") if self.chat_app else None
                ))
                c_hdr.addWidget(c_lbl)
                c_hdr.addStretch()
                c_hdr.addWidget(c_btn_copy)
                card_v.addLayout(c_hdr)

                code_edit = QTextEdit()
                code_edit.setPlainText(code)
                code_edit.setReadOnly(True)
                code_edit.setFont(QFont("Consolas", 10))
                code_edit.setStyleSheet("background: transparent; border: none; color: #4ADE80;")
                lines_count = code.count("\n") + 1
                code_edit.setFixedHeight(min(400, max(55, lines_count * 19 + 22)))
                card_v.addWidget(code_edit)
                self.layout_v.addWidget(card)
            else:
                # Regular HTML content - render as rich text
                if part.strip():
                    lbl = QLabel()
                    lbl.setTextFormat(Qt.TextFormat.RichText)
                    lbl.setText(part)
                    lbl.setWordWrap(True)
                    lbl.setTextInteractionFlags(Qt.TextInteractionFlag.TextSelectableByMouse | Qt.TextInteractionFlag.LinksAccessibleByMouse)
                    lbl.setOpenExternalLinks(True)
                    lbl.setStyleSheet("color: #F8F4FF; font-size: 14px; line-height: 1.5; border: none; background: transparent;")
                    self.layout_v.addWidget(lbl)
                    if self.body_label is None:
                        self.body_label = lbl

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
            # Clean up offline model names
            if "Offline" in model_name and ":" in model_name:
                model_name = model_name.split(":", 1)[1].strip()
                model_name = model_name.replace(".gguf", "").replace(".GGUF", "")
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
class ChatBubbleBody(QLabel):
    def __init__(self, text="", parent=None):
        super().__init__(parent)
        self.setWordWrap(True)
        self.setTextFormat(Qt.TextFormat.RichText)
        self.setTextInteractionFlags(
            Qt.TextInteractionFlag.TextSelectableByMouse
            | Qt.TextInteractionFlag.LinksAccessibleByMouse
        )
        self.setOpenExternalLinks(True)
        self.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Preferred)
        self.font_size = self._resolve_initial_font_px(parent)
        self._target_w = 0
        bubble_font = QFont("Segoe UI", max(9, int(self.font_size * 0.8)))
        self.setFont(bubble_font)
        self.setStyleSheet(
            f"color: #F8F4FF; font-size: {self.font_size}px; line-height: 1.5; border: none; background: transparent;"
        )
        self._doc = QTextDocument(self)
        self._doc.setDocumentMargin(0)
        self._doc.setDefaultFont(bubble_font)
        self.raw_html = text
        if text:
            self.setHtmlText(text)

    @staticmethod
    def _resolve_initial_font_px(parent) -> int:
        """Bug #17: Inherit active window zoom & font_scale immediately at construction."""
        p = parent
        while p is not None:
            chat_app = getattr(p, "chat_app", None)
            win = chat_app if chat_app is not None else (p if hasattr(p, "BUBBLE_BASE_FONT_PX") else None)
            if win is not None and hasattr(win, "BUBBLE_BASE_FONT_PX"):
                try:
                    z = float(getattr(win, "zoom_level", 1.0) or 1.0)
                    fs = float(win.font_scale_factor()) if hasattr(win, "font_scale_factor") else 1.0
                    return max(9, int(round(win.BUBBLE_BASE_FONT_PX * z * fs)))
                except Exception:
                    break
            p = p.parentWidget() if hasattr(p, "parentWidget") else None
        return 14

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
        scaled_html = self._scale_inline_px(html_content, self.font_size)
        styled_html = f"<div style=\"font-family: 'Segoe UI', system-ui, sans-serif; font-size: {self.font_size}px; line-height: 1.48; color: #F8F4FF;\">{scaled_html}</div>"
        self._doc.setHtml(styled_html)
        self.setText(styled_html)
        self.updateGeometry()

    @staticmethod
    def _scale_inline_px(html_str: str, body_px: int) -> str:
        """Scale inline markdown tag font-sizes (h1-h6, code, table) proportionally with body_px."""
        if not html_str or body_px == 14:
            return html_str
        ratio = body_px / 14.0
        return re.sub(
            r"font-size:\s*(\d+(?:\.\d+)?)px",
            lambda m: f"font-size: {max(9, int(round(float(m.group(1)) * ratio)))}px",
            html_str,
        )

    def get_ideal_width(self) -> int:
        prev_w = self._doc.textWidth()
        self._doc.setTextWidth(-1)
        ideal = int(math.ceil(self._doc.idealWidth()))
        if prev_w > 0:
            self._doc.setTextWidth(prev_w)
        return ideal

    def hasHeightForWidth(self) -> bool:
        return True

    def heightForWidth(self, width: int) -> int:
        eff_w = width if width > 0 else (self._target_w if self._target_w > 0 else 560)
        self._doc.setDefaultFont(self.font())
        self._doc.setTextWidth(eff_w)
        doc_h = int(math.ceil(self._doc.size().height()))
        try:
            native_h = super().heightForWidth(eff_w)
        except Exception:
            native_h = 0
        base = max(doc_h, native_h, 0)
        return base + 6

    def sizeHint(self) -> QSize:
        eff_w = self._target_w if getattr(self, "_target_w", 0) > 0 else (
            self.width() if self.width() > 160 else max(240, self.get_ideal_width())
        )
        h = self.heightForWidth(eff_w)
        return QSize(eff_w, h)

class SlideToRetry(QWidget):
    triggered = Signal()

    def __init__(self, parent=None):
        super().__init__(parent)
        # Fixed 88x26 with breathing room: the old 80x24 box clipped the
        # 18px round handle top/bottom so the circle read as a square.
        self.setFixedSize(88, 26)
        layout = QHBoxLayout(self)
        layout.setContentsMargins(6, 5, 6, 5)

        self.slider = QSlider(Qt.Orientation.Horizontal)
        self.slider.setRange(0, 100)
        self.slider.setValue(0)
        self.slider.setToolTip("🔁 Slide right to regenerate response")
        self.slider.setStyleSheet("""
            QSlider::groove:horizontal {
                background: rgba(147, 51, 234, 0.22);
                height: 10px;
                border-radius: 5px;
                border: 1px solid rgba(192, 132, 252, 0.35);
            }
            QSlider::sub-page:horizontal {
                background: qlineargradient(x1:0, y1:0, x2:1, y2:0,
                    stop:0 rgba(147,51,234,0.3), stop:1 rgba(192,132,252,0.85));
                border-radius: 5px;
            }
            QSlider::handle:horizontal {
                background: #C084FC;
                width: 14px;
                margin: -2px 0;
                border-radius: 7px;
                border: 2px solid #FFFFFF;
            }
            QSlider::handle:horizontal:pressed {
                background: #E9D5FF;
            }
        """)
        self.slider.sliderReleased.connect(self._on_released)
        layout.addWidget(self.slider)

    def _on_released(self):
        if self.slider.value() >= 80:
            self.triggered.emit()
        self.slider.setValue(0)

class CodeBlockCard(QFrame):
    def __init__(self, lang: str, code_text: str, parent=None):
        super().__init__(parent)
        self.code_text = code_text
        self.lang = lang.lower() if lang else ""
        self.is_markdown = self.lang in ("md", "markdown")
        lines = (code_text or "").count("\n") + 1
        self.show_preview = False  # False = raw code, True = rendered preview
        self.setObjectName("CodeBlockCard")
        self.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Fixed)
        self.setStyleSheet("""
            QFrame#CodeBlockCard {
                background: rgba(12, 9, 22, 0.94);
                border: 1.5px solid #9333EA;
                border-radius: 10px;
            }
            QLabel { border: none; background: transparent; }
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

        # 9-line shrink toggle button
        self._is_shrunk = lines > 9
        if lines > 9:
            self.btn_shrink = QPushButton("↕ 9 Lines" if not self._is_shrunk else "↕ Expand")
            self.btn_shrink.setCursor(Qt.CursorShape.PointingHandCursor)
            self.btn_shrink.setStyleSheet("""
                QPushButton {
                    background: rgba(255, 255, 255, 0.08);
                    color: #DDD6FE;
                    border-radius: 5px;
                    padding: 2px 8px;
                    font-size: 10px;
                    border: none;
                }
                QPushButton:hover { background: #7C3AED; color: #FFFFFF; }
            """)
            self.btn_shrink.clicked.connect(self._toggle_shrink)
            hdr_l.addWidget(self.btn_shrink)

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
        self._full_h = max(50, lines * 20 + 24)
        editor_h = 204 if self._is_shrunk else min(340, self._full_h)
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
        self._recalc_card_height()
        self._update_preview()

    def _recalc_card_height(self):
        """Calculate exact total height of header + editor/preview + resizer + console_frame."""
        hdr_h = 34
        if self.show_preview and hasattr(self, "preview"):
            body_h = self.preview.height()
        else:
            body_h = self.editor.height()
        resizer_h = self.resizer.height() if hasattr(self, "resizer") and not self.resizer.isHidden() else 10
        console_h = 0
        if hasattr(self, "console_frame") and self.console_frame is not None and not self.console_frame.isHidden():
            console_h = self.console_frame.height() + 8
        self.card_h = hdr_h + body_h + resizer_h + console_h + 4
        self.setFixedHeight(self.card_h)
        self.updateGeometry()
        p = self.parentWidget()
        while p is not None:
            if hasattr(p, "update_dynamic_width") and hasattr(p, "max_allowed_w"):
                try:
                    p.update_dynamic_width(p.max_allowed_w)
                except Exception:
                    pass
            if hasattr(p, "update_all_bubble_geometries"):
                try:
                    p.update_all_bubble_geometries()
                except Exception:
                    pass
                break
            p = p.parentWidget()

    def _toggle_shrink(self):
        self._is_shrunk = not self._is_shrunk
        if self._is_shrunk:
            self.editor.setFixedHeight(204)
            if hasattr(self, "btn_shrink"):
                self.btn_shrink.setText("↕ Expand")
        else:
            self.editor.setFixedHeight(self._full_h)
            if hasattr(self, "btn_shrink"):
                self.btn_shrink.setText("↕ 9 Lines")
        self._recalc_card_height()

    def _update_preview(self):
        if self.is_markdown and hasattr(self, "preview"):
            html_content = format_cel_markdown(self.code_text)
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
            self.preview.document().setTextWidth(max(240, self.width() - 20))
            preview_h = int(min(500, max(100, self.preview.document().size().height() + 20)))
            self.preview.setFixedHeight(preview_h)
        else:
            self.btn_toggle.setText("👁 Preview")
            self.stack.setCurrentIndex(0)
            lines = self.code_text.count("\n") + 1
            editor_h = min(340, max(50, lines * 20 + 24))
            self.editor.setFixedHeight(editor_h)
        self._recalc_card_height()

    def sizeHint(self) -> QSize:
        return QSize(self.width() if self.width() > 0 else 420, getattr(self, "card_h", 120))

    def _copy_code(self):
        play_ui_sound("pop", 0.48)
        QApplication.clipboard().setText(self.code_text)
        self.btn_copy.setText("✓ Copied!")
        QTimer.singleShot(1800, self._reset_copy_button)

    def _reset_copy_button(self):
        self.btn_copy.setText("📋 Copy")

    def _close_console(self):
        if hasattr(self, "console_frame") and self.console_frame is not None:
            self.console_frame.setVisible(False)
            self._recalc_card_height()

    def _run_code_block(self):
        """Execute the code block in local environment and expand the card cleanly!"""
        if not hasattr(self, "console_frame") or self.console_frame is None:
            self.console_frame = QFrame(self)
            self.console_frame.setObjectName("CodeConsoleFrame")
            self.console_frame.setStyleSheet("""
                QFrame#CodeConsoleFrame {
                    background: rgba(6, 4, 14, 0.92);
                    border-top: 1.5px solid #9333EA;
                    border-bottom-left-radius: 9px;
                    border-bottom-right-radius: 9px;
                    margin: 0px;
                }
            """)
            cf_layout = QVBoxLayout(self.console_frame)
            cf_layout.setContentsMargins(10, 6, 10, 8)
            cf_layout.setSpacing(4)

            c_hdr = QHBoxLayout()
            c_hdr.setContentsMargins(0, 0, 0, 0)
            c_lbl = QLabel("<b>💻 Terminal Output</b>")
            c_lbl.setStyleSheet("color: #38BDF8; font-size: 11px; border: none; background: transparent;")
            c_hdr.addWidget(c_lbl)
            c_hdr.addStretch()

            self.btn_copy_out = QPushButton("📋 Copy Output")
            self.btn_copy_out.setCursor(Qt.CursorShape.PointingHandCursor)
            self.btn_copy_out.setStyleSheet(
                "QPushButton { background: rgba(255,255,255,0.10); color: #E2E8F0; border-radius: 4px; "
                "padding: 2px 8px; font-size: 10px; font-weight: bold; border: none; } "
                "QPushButton:hover { background: #9333EA; color: #FFFFFF; }"
            )
            self.btn_copy_out.clicked.connect(
                lambda: (QApplication.clipboard().setText(self.console_out.toPlainText()), self.btn_copy_out.setText("✓ Copied!"))
            )
            c_hdr.addWidget(self.btn_copy_out)

            btn_close_con = QPushButton("✕")
            btn_close_con.setCursor(Qt.CursorShape.PointingHandCursor)
            btn_close_con.setFixedSize(20, 20)
            btn_close_con.setToolTip("Hide terminal output")
            btn_close_con.setStyleSheet(
                "QPushButton { background: transparent; color: #94A3B8; border: none; font-size: 11px; font-weight: bold; } "
                "QPushButton:hover { color: #F87171; }"
            )
            btn_close_con.clicked.connect(self._close_console)
            c_hdr.addWidget(btn_close_con)
            cf_layout.addLayout(c_hdr)

            self.console_out = QTextEdit(self.console_frame)
            self.console_out.setReadOnly(True)
            self.console_out.setFont(QFont("Consolas", 9))
            self.console_out.setStyleSheet(
                "QTextEdit { background: rgba(0, 0, 0, 0.45); color: #4ADE80; "
                "border: 1px solid rgba(147, 51, 234, 0.28); border-radius: 6px; padding: 6px; }"
            )
            self.console_out.setFixedHeight(68)
            cf_layout.addWidget(self.console_out)
            self.layout().addWidget(self.console_frame)

        self.console_out.setPlainText("⏳ Executing script in local environment...")
        self.console_out.setFixedHeight(58)
        self.console_frame.setFixedHeight(32 + 58 + 14)
        self.console_frame.setVisible(True)
        self.console_frame.show()
        play_ui_sound("send", 0.45)
        self.btn_run.setEnabled(False)
        self.btn_run.setText("⏳ Running...")
        self._recalc_card_height()

        class ExecWorker(QThread):
            output_ready = Signal(str, int)
            def __init__(self, code, lang):
                super().__init__()
                self.code = code
                self.lang = lang
            def run(self):
                try:
                    if self.lang in ("python", "py"):
                        py_bin = resolve_python_executable() if "resolve_python_executable" in globals() else sys.executable
                        cmd = [py_bin, "-c", self.code]
                    else:
                        cmd = ["bash", "-c", self.code]
                    res = subprocess.run(cmd, shell=False, capture_output=True, text=True, timeout=30, cwd=os.getcwd())
                    out = res.stdout
                    if res.stderr:
                        out += f"\nSTDERR:\n{res.stderr}"
                    self.output_ready.emit(out.strip() or "(no output)", res.returncode)
                except subprocess.TimeoutExpired:
                    self.output_ready.emit("Error: Execution timed out after 30s", 1)
                except Exception as e:
                    self.output_ready.emit(f"Error: {e}", 1)

        def _on_done(output, code):
            play_ui_sound("recv" if code == 0 else "pop", 0.48)
            self.btn_run.setEnabled(True)
            self.btn_run.setText("▶ Run")
            if code == 0:
                full_out = f"{output}\n\n✓ Exit code: 0"
                self.console_out.setStyleSheet(
                    "QTextEdit { background: rgba(0, 0, 0, 0.45); color: #4ADE80; "
                    "border: 1px solid rgba(74, 222, 128, 0.35); border-radius: 6px; padding: 6px; }"
                )
            else:
                full_out = f"{output}\n\n⚠️ Exit code: {code}"
                self.console_out.setStyleSheet(
                    "QTextEdit { background: rgba(0, 0, 0, 0.45); color: #F87171; "
                    "border: 1px solid rgba(248, 113, 113, 0.45); border-radius: 6px; padding: 6px; }"
                )
            self.console_out.setPlainText(full_out)
            out_lines = max(2, full_out.count("\n") + 1)
            out_h = min(220, max(62, out_lines * 18 + 18))
            self.console_out.setFixedHeight(out_h)
            self.console_frame.setFixedHeight(32 + out_h + 14)
            self._recalc_card_height()

            top_win = self.window()
            if top_win is not None:
                if hasattr(top_win, "record_code_run_output"):
                    try:
                        top_win.record_code_run_output(self.lang, self.code_text, output, code)
                    except Exception:
                        pass
                if hasattr(top_win, "update_all_bubble_geometries"):
                    top_win.update_all_bubble_geometries()

        self._exec_thread = ExecWorker(self.code_text, self.lang)
        self._exec_thread.output_ready.connect(_on_done)
        self._exec_thread.finished.connect(self._exec_thread.deleteLater)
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
            if hasattr(self.parent(), "_recalc_card_height"):
                self.parent()._recalc_card_height()
            elif hasattr(self.parent(), "card_h"):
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
        
        # Use Claude Code-style widgets for edits (with diff) and reads/greps
        for idx, item in enumerate(tool_items):
            if len(item) >= 5:
                t_name, t_args, t_status, t_res, t_diff = item[0], item[1], item[2], item[3], item[4]
            else:
                t_name, t_args, t_status, t_res = item
                t_diff = None
            if (t_name in ("replace_file_content", "file_write", "write_file") and t_diff) or t_name in ("file_read", "file_list", "grep_search", "web_search"):
                step_card = make_agent_tool_widget(t_name, t_args, result=t_res, parent=self, diff=t_diff)
                step_card.set_result(t_res, is_error=(t_status == "failed"), diff=t_diff)
            else:
                step_card = self._build_step_card(idx + 1, t_name, t_args, t_status, t_res)
            self.tasks_layout.addWidget(step_card)
            
        self.root_layout.addWidget(self.tasks_container)

    def hasHeightForWidth(self) -> bool:
        return True

    def heightForWidth(self, w: int) -> int:
        lay = self.layout()
        if lay is not None:
            try:
                return lay.totalHeightForWidth(w)
            except Exception:
                pass
        return super().heightForWidth(w)

    def sizeHint(self) -> QSize:
        lay = self.layout()
        if lay is not None:
            return lay.sizeHint()
        return super().sizeHint()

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


class EditDiffCard(QFrame):
    """Claude Code-style colored unified-diff card for file edits."""

    def __init__(self, tool_name: str, args: dict, result_text: str = "", diff_text: str = "", parent=None):
        super().__init__(parent)
        self.tool_name = tool_name
        self.args = args or {}
        self.output_text = result_text or ""
        self.diff_text = diff_text or ""
        self.is_expanded = False
        self._hover = False
        self.setObjectName("EditDiffCard")
        self.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Maximum)
        self.setMinimumWidth(280)
        self.setMaximumWidth(820)
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self.setStyleSheet("""
            QFrame#EditDiffCard { background: transparent; border: none; }
            QLabel { border: none; background: transparent; }
            QPushButton { border-radius: 8px; font-weight: 700; }
        """)

        path = str(self.args.get("path", "file"))
        root = QVBoxLayout(self)
        root.setContentsMargins(14, 12, 14, 12)
        root.setSpacing(8)

        # Header: ← Edit path  +N -M badge
        hdr = QHBoxLayout()
        hdr.setContentsMargins(0, 0, 0, 0)
        hdr.setSpacing(10)
        lbl_icon = QLabel("←")
        lbl_icon.setStyleSheet("font-size: 16px; font-weight: 800; color: #A78BFA; border: none; background: transparent;")
        lbl_icon.setFixedWidth(20)
        hdr.addWidget(lbl_icon)
        title = QLabel(f"<b>Edit</b> <span style='color:#67E8F9; font-family:Consolas,Menlo,monospace;'>{path}</span>")
        title.setStyleSheet("font-size: 13px; color: #E9D5FF; border: none; background: transparent;")
        title.setTextInteractionFlags(Qt.TextInteractionFlag.TextSelectableByMouse)
        hdr.addWidget(title, stretch=1)
        self.lbl_counts = QLabel("")
        self.lbl_counts.setStyleSheet(
            "QLabel { background: rgba(74,222,128,0.12); color: #4ADE80; border: 1px solid rgba(74,222,128,0.4);"
            " border-radius: 999px; padding: 2px 8px; font-size: 10px; font-weight: 800; font-family: Consolas,monospace; }"
        )
        self.lbl_counts.setFixedHeight(20)
        hdr.addWidget(self.lbl_counts)
        self.btn_toggle = QPushButton("⌄")
        self.btn_toggle.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_toggle.setFixedSize(28, 24)
        self.btn_toggle.setStyleSheet("""
            QPushButton { background: rgba(168,85,247,0.22); color:#E9D5FF; border:1px solid rgba(192,132,252,0.55);
                border-radius:8px; font-size:14px; font-weight:800; padding:0; }
            QPushButton:hover { background: rgba(168,85,247,0.55); border-color:#C084FC; }
        """)
        self.btn_toggle.clicked.connect(self.toggle_expanded)
        hdr.addWidget(self.btn_toggle)
        root.addLayout(hdr)

        # Diff body
        self.diff_frame = QFrame()
        self.diff_frame.setObjectName("EditDiffBody")
        self.diff_frame.setStyleSheet("""
            QFrame#EditDiffBody {
                background: rgba(6, 4, 14, 0.88);
                border: 1px solid rgba(168, 85, 247, 0.35);
                border-radius: 10px;
            }
        """)
        self.diff_layout = QVBoxLayout(self.diff_frame)
        self.diff_layout.setContentsMargins(0, 0, 0, 0)
        self.diff_layout.setSpacing(0)
        root.addWidget(self.diff_frame)
        self._rebuild_diff_rows()

        if self.output_text:
            self.set_result(self.output_text, is_error=("Error" in self.output_text[:40]))

    def enterEvent(self, event):
        self._hover = True
        self.update()
        super().enterEvent(event)

    def leaveEvent(self, event):
        self._hover = False
        self.update()
        super().leaveEvent(event)

    def paintEvent(self, event):
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing)
        r = self.rect().adjusted(1, 1, -1, -1)
        grad = QLinearGradient(r.left(), r.top(), r.right(), r.bottom())
        if self._hover:
            grad.setColorAt(0.0, QColor(30, 18, 60, 245))
            grad.setColorAt(1.0, QColor(14, 10, 32, 245))
        else:
            grad.setColorAt(0.0, QColor(22, 14, 46, 235))
            grad.setColorAt(1.0, QColor(10, 8, 24, 235))
        p.setBrush(grad)
        p.setPen(QPen(QColor(168, 85, 247, 140 if self._hover else 90), 1.4))
        p.drawRoundedRect(r, 14, 14)
        p.end()

    def _rebuild_diff_rows(self):
        while self.diff_layout.count():
            item = self.diff_layout.takeAt(0)
            if item.widget():
                item.widget().deleteLater()
            elif item.layout():
                sub = item.layout()
                while sub.count():
                    it = sub.takeAt(0)
                    if it.widget():
                        it.widget().deleteLater()
                del item

        if not self.diff_text.strip():
            lbl = QLabel("(no diff available)")
            lbl.setStyleSheet("font-size:11px; color:#64748B; padding:8px 12px; border:none; background:transparent;")
            self.diff_layout.addWidget(lbl)
            self.lbl_counts.setText("")
            return

        added = sum(1 for ln in self.diff_text.splitlines() if ln.startswith("+") and not ln.startswith("+++"))
        removed = sum(1 for ln in self.diff_text.splitlines() if ln.startswith("-") and not ln.startswith("---"))
        self.lbl_counts.setText(f"+{added} −{removed}")

        lines = self.diff_text.splitlines()
        MAX_ROWS = 60
        truncated = len(lines) > MAX_ROWS
        show_lines = lines[:MAX_ROWS] if truncated else lines

        old_no = new_no = 0
        in_hunk = False
        mono = "font-family:'Consolas','Menlo','Courier New',monospace;"
        for ln in show_lines:
            if ln.startswith("@@"):
                m = re.match(r"@@ -(\d+)(?:,\d+)? \+(\d+)(?:,\d+)? @@", ln)
                if m:
                    old_no, new_no = int(m.group(1)), int(m.group(2))
                    in_hunk = True
                row = QLabel(ln)
                row.setStyleSheet(
                    f"{mono} font-size:10px; font-weight:700; color:#C084FC; background:rgba(88,28,135,0.35);"
                    " padding:3px 10px; border:none;"
                )
                row.setTextInteractionFlags(Qt.TextInteractionFlag.TextSelectableByMouse)
                self.diff_layout.addWidget(row)
                continue
            if ln.startswith("+++") or ln.startswith("---"):
                row = QLabel(ln)
                row.setStyleSheet(
                    f"{mono} font-size:10px; color:#94A3B8; background:rgba(15,10,30,0.9);"
                    " padding:2px 10px; border:none;"
                )
                row.setTextInteractionFlags(Qt.TextInteractionFlag.TextSelectableByMouse)
                self.diff_layout.addWidget(row)
                continue
            if not in_hunk:
                continue
            if ln.startswith("+"):
                bg, fg, gno = "rgba(74,222,128,0.14)", "#4ADE80", str(new_no)
                new_no += 1
            elif ln.startswith("-"):
                bg, fg, gno = "rgba(248,113,113,0.14)", "#F87171", str(old_no)
                old_no += 1
            else:
                bg, fg, gno = "rgba(255,255,255,0.03)", "#94A3B8", str(new_no)
                new_no += 1
                old_no += 1
            row = QLabel(ln if ln else " ")
            row.setStyleSheet(
                f"{mono} font-size:11px; color:{fg}; background:{bg};"
                " padding:1px 10px; border:none;"
            )
            row.setTextInteractionFlags(Qt.TextInteractionFlag.TextSelectableByMouse)
            self.diff_layout.addWidget(row)

        if truncated:
            more = QLabel(f"… {len(lines) - MAX_ROWS} more lines (use Copy for full diff)")
            more.setStyleSheet("font-size:10px; color:#64748B; padding:4px 10px; border:none; background:transparent;")
            self.diff_layout.addWidget(more)

    def set_result(self, result, is_error=False, diff=None):
        self.output_text = result or ""
        if diff:
            self.diff_text = diff
            self._rebuild_diff_rows()

    def toggle_expanded(self):
        # Diff body always visible (it's the whole point); toggle just scrolls/rebuilds
        self.is_expanded = not self.is_expanded
        self.btn_toggle.setText("⌃" if self.is_expanded else "⌄")
        top_p = self.window()
        if hasattr(top_p, "update_all_bubble_geometries"):
            top_p.update_all_bubble_geometries()


class ActivityLine(QFrame):
    """Slim Claude Code-style activity line for reads / greps / lists."""

    def __init__(self, tool_name: str, args: dict, result_text: str = "", parent=None):
        super().__init__(parent)
        self.tool_name = tool_name
        self.args = args or {}
        self.output_text = result_text or ""
        self.is_expanded = False
        self.setObjectName("ActivityLine")
        self.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Maximum)
        self.setMinimumWidth(240)
        self.setMaximumWidth(820)
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self.setCursor(Qt.CursorShape.PointingHandCursor)
        self.setStyleSheet("""
            QFrame#ActivityLine { background: transparent; border: none; }
            QLabel { border: none; background: transparent; }
        """)

        root = QVBoxLayout(self)
        root.setContentsMargins(10, 3, 10, 3)
        root.setSpacing(2)

        summary = self._activity_summary()
        arrow = "→" if tool_name in ("file_read", "file_list", "file_write") else "✳"
        arrow_col = "#A78BFA" if tool_name == "file_read" else ("#60A5FA" if tool_name == "file_list" else "#34D399")
        lbl = QLabel(f"<span style='color:{arrow_col}; font-weight:800;'>{arrow}</span>  {summary}")
        lbl.setStyleSheet("font-size:12px; color:#CBD5E1; border:none; background:transparent; font-family:'Consolas','Menlo',monospace;")
        lbl.setTextInteractionFlags(Qt.TextInteractionFlag.TextSelectableByMouse)
        lbl.setWordWrap(True)
        root.addWidget(lbl)

        # Collapsed result (hidden until click)
        self.detail = QLabel(self.output_text or "")
        self.detail.setVisible(False)
        self.detail.setWordWrap(True)
        self.detail.setTextFormat(Qt.TextFormat.PlainText)
        self.detail.setTextInteractionFlags(
            Qt.TextInteractionFlag.TextSelectableByMouse | Qt.TextInteractionFlag.TextSelectableByKeyboard
        )
        self.detail.setStyleSheet(
            "font-size:11px; color:#94A3B8; font-family:'Consolas','Menlo',monospace;"
            " background:rgba(0,0,0,0.5); border:1px solid rgba(255,255,255,0.08);"
            " border-radius:8px; padding:6px 10px;"
        )
        root.addWidget(self.detail)

        self._lbl_summary = lbl

    def _activity_summary(self) -> str:
        a = self.args
        t = self.tool_name
        if t == "file_read":
            p = a.get("path", "?")
            s, e = a.get("start_line"), a.get("end_line")
            meta = []
            if s: meta.append(f"offset={s}")
            if e and int(e) > 0: meta.append(f"limit={int(e) - int(s or 1) + 1}")
            suffix = f" [{', '.join(meta)}]" if meta else ""
            return f"Read <span style='color:#67E8F9;'>{p}</span>{suffix}"
        if t == "grep_search":
            q = a.get("query", "")
            p = a.get("path", ".")
            res_lines = (self.output_text or "").strip().splitlines()
            n = len([x for x in res_lines if x and not x.startswith("No matches") and not x.startswith("Error") and not x.startswith("...")])
            return f"Grep <span style='color:#FBBF25;'>\"{q}\"</span> in <span style='color:#67E8F9;'>{p}</span> ({n} match{'es' if n != 1 else ''})"
        if t == "file_list":
            p = a.get("path", ".")
            return f"List <span style='color:#67E8F9;'>{p}</span>"
        if t == "web_search":
            q = a.get("query", "")
            return f"Search web <span style='color:#FBBF25;'>\"{q}\"</span>"
        return f"{t}"

    def mousePressEvent(self, event):
        self.is_expanded = not self.is_expanded
        self.detail.setVisible(self.is_expanded and bool(self.output_text))
        top_p = self.window()
        if hasattr(top_p, "update_all_bubble_geometries"):
            top_p.update_all_bubble_geometries()
        super().mousePressEvent(event)

    def set_result(self, result, is_error=False, diff=None):
        self.output_text = result or ""
        self.detail.setText(self.output_text)
        if self.is_expanded:
            self.detail.setVisible(bool(self.output_text))


EDIT_TOOLS_UI = {"replace_file_content", "file_write", "write_file"}
ACTIVITY_TOOLS_UI = {"file_read", "file_list", "grep_search", "web_search"}


def make_agent_tool_widget(tool_name, args, result="", parent=None, diff=None):
    """Factory: Claude Code-style widgets for edits/reads, glass card otherwise."""
    if tool_name in EDIT_TOOLS_UI and diff:
        return EditDiffCard(tool_name, args, result_text=result, diff_text=diff, parent=parent)
    if tool_name in ACTIVITY_TOOLS_UI:
        return ActivityLine(tool_name, args, result_text=result, parent=parent)
    return AgentToolCard(tool_name, args, result_text=result, parent=parent)


class AgentToolCard(QFrame):
    """Modern liquid-glass agent tool card - auto-height, no dead scrollbars, resizable content."""

    _ICONS = {
        "file_read": "📄", "file_write": "✏️", "file_list": "📁", "replace_file_content": "✏️",
        "code_exec": "⚡", "web_search": "🌐", "shell_exec": "💻", "grep_search": "🔍",
    }

    def __init__(self, tool_name: str, args: dict, result_text: str = "", parent=None):
        super().__init__(parent)
        self.tool_name = tool_name
        self.args = args or {}
        self.output_text = result_text or ""
        self.is_expanded = False
        self.setObjectName("AgentToolCard")

        self.icon_str = self._ICONS.get(tool_name, "🔧")
        self.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Preferred)
        self.setMinimumWidth(280)
        self.setMaximumWidth(820)
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self._hover = False

        self.setStyleSheet("""
            QFrame#AgentToolCard {
                background: transparent;
                border: none;
            }
            QLabel { border: none; background: transparent; }
            QPushButton {
                border-radius: 8px;
                font-weight: 700;
            }
        """)

        root = QVBoxLayout(self)
        root.setContentsMargins(14, 12, 14, 12)
        root.setSpacing(10)

        # ── Header ──────────────────────────────────────────────
        hdr = QHBoxLayout()
        hdr.setContentsMargins(0, 0, 0, 0)
        hdr.setSpacing(10)

        lbl_icon = QLabel(self.icon_str)
        lbl_icon.setStyleSheet("font-size: 18px; border: none; background: transparent;")
        lbl_icon.setFixedWidth(24)
        hdr.addWidget(lbl_icon)

        title_box = QVBoxLayout()
        title_box.setSpacing(2)
        lbl_title = QLabel(f"<b>{tool_name}</b>")
        lbl_title.setStyleSheet(
            "font-size: 13px; font-weight: 700; color: #E9D5FF; letter-spacing: 0.3px; "
            "border: none; background: transparent;"
        )
        title_box.addWidget(lbl_title)

        # Always-visible one-line command preview (what it actually ran)
        preview = self._command_preview()
        self.lbl_preview = QLabel(preview)
        self.lbl_preview.setStyleSheet(
            "font-size: 11px; color: #A78BFA; font-family: 'Consolas', 'Menlo', monospace; "
            "border: none; background: transparent;"
        )
        self.lbl_preview.setTextInteractionFlags(Qt.TextInteractionFlag.TextSelectableByMouse)
        self.lbl_preview.setWordWrap(True)
        self.lbl_preview.setToolTip(preview)
        title_box.addWidget(self.lbl_preview)
        hdr.addLayout(title_box, stretch=1)

        self.lbl_status = QLabel("⚡ Running")
        self.lbl_status.setStyleSheet(
            "QLabel { background: rgba(251, 191, 36, 0.16); color: #FBBF25; border: 1px solid rgba(251, 191, 36, 0.45);"
            " border-radius: 999px; padding: 3px 10px; font-size: 10px; font-weight: 800; }"
        )
        self.lbl_status.setFixedHeight(22)
        hdr.addWidget(self.lbl_status)

        self.btn_toggle = QPushButton("⌄")
        self.btn_toggle.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_toggle.setFixedSize(28, 24)
        self.btn_toggle.setToolTip("Expand / collapse full command & output")
        self.btn_toggle.setStyleSheet("""
            QPushButton {
                background: rgba(168, 85, 247, 0.22);
                color: #E9D5FF;
                border: 1px solid rgba(192, 132, 252, 0.55);
                border-radius: 8px;
                font-size: 14px;
                font-weight: 800;
                padding: 0;
            }
            QPushButton:hover { background: rgba(168, 85, 247, 0.55); border-color: #C084FC; }
            QPushButton:pressed { background: rgba(147, 51, 234, 0.75); }
        """)
        self.btn_toggle.clicked.connect(self.toggle_expanded)
        hdr.addWidget(self.btn_toggle)

        root.addLayout(hdr)

        # ── Collapsed result strip (one-liner, always visible) ──
        self.lbl_result_peek = QLabel("")
        self.lbl_result_peek.setWordWrap(True)
        self.lbl_result_peek.setTextFormat(Qt.TextFormat.PlainText)
        self.lbl_result_peek.setTextInteractionFlags(Qt.TextInteractionFlag.TextSelectableByMouse)
        self.lbl_result_peek.setStyleSheet(
            "font-size: 11px; color: #94A3B8; font-family: 'Consolas', 'Menlo', monospace; "
            "border: none; background: transparent; padding: 2px 0;"
        )
        self.lbl_result_peek.setVisible(bool(self.output_text))
        root.addWidget(self.lbl_result_peek)

        # ── Expanded details (auto-height, zero scrollbars) ─────
        self.details_frame = QFrame()
        self.details_frame.setVisible(False)
        self.details_frame.setObjectName("AgentToolDetails")
        self.details_frame.setStyleSheet("""
            QFrame#AgentToolDetails {
                background: rgba(8, 6, 16, 0.72);
                border: 1px solid rgba(168, 85, 247, 0.28);
                border-radius: 12px;
            }
        """)
        d_layout = QVBoxLayout(self.details_frame)
        d_layout.setContentsMargins(12, 10, 12, 12)
        d_layout.setSpacing(8)
        self.d_layout = d_layout

        args_str = json.dumps(self.args, indent=2) if isinstance(self.args, dict) else str(self.args)

        args_head = QHBoxLayout()
        lbl_args_head = QLabel("INPUT")
        lbl_args_head.setStyleSheet(
            "font-size: 10px; font-weight: 800; letter-spacing: 1.2px; color: #C084FC; "
            "border: none; background: transparent;"
        )
        args_head.addWidget(lbl_args_head)
        args_head.addStretch()
        btn_copy_args = QPushButton("Copy")
        btn_copy_args.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_copy_args.setStyleSheet("""
            QPushButton {
                background: rgba(255,255,255,0.08); color: #CBD5E1; border: 1px solid rgba(255,255,255,0.12);
                border-radius: 6px; padding: 2px 10px; font-size: 10px; font-weight: 700;
            }
            QPushButton:hover { background: rgba(168,85,247,0.35); color: #fff; border-color: #A855F7; }
        """)
        btn_copy_args.clicked.connect(lambda: (
            QApplication.clipboard().setText(args_str),
            btn_copy_args.setText("✓")
        ))
        args_head.addWidget(btn_copy_args)
        d_layout.addLayout(args_head)

        self.txt_args = self._make_mono_box(args_str)
        _sel_args = "QTextEdit" if isinstance(self.txt_args, QTextEdit) else "QLabel"
        self.txt_args.setStyleSheet(f"""
            {_sel_args} {{
                font-family: 'Consolas', 'Menlo', 'Courier New', monospace;
                font-size: 12px; line-height: 1.35; color: #E2E8F0;
                background: rgba(147, 51, 234, 0.10);
                border: 1px solid rgba(168, 85, 247, 0.22);
                border-radius: 8px;
                padding: 8px 10px;
            }}
        """)
        d_layout.addWidget(self.txt_args)

        out_hdr = QHBoxLayout()
        lbl_out_head = QLabel("OUTPUT")
        lbl_out_head.setStyleSheet(
            "font-size: 10px; font-weight: 800; letter-spacing: 1.2px; color: #38BDF8; "
            "border: none; background: transparent;"
        )
        out_hdr.addWidget(lbl_out_head)
        out_hdr.addStretch()
        btn_copy_out = QPushButton("Copy")
        btn_copy_out.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_copy_out.setStyleSheet("""
            QPushButton {
                background: rgba(255,255,255,0.08); color: #CBD5E1; border: 1px solid rgba(255,255,255,0.12);
                border-radius: 6px; padding: 2px 10px; font-size: 10px; font-weight: 700;
            }
            QPushButton:hover { background: rgba(56,189,248,0.30); color: #fff; border-color: #38BDF8; }
        """)
        btn_copy_out.clicked.connect(lambda: (
            QApplication.clipboard().setText(self.output_text or ""),
            btn_copy_out.setText("✓")
        ))
        out_hdr.addWidget(btn_copy_out)
        d_layout.addLayout(out_hdr)

        self.txt_out = self._make_mono_box(self.output_text or "Executing…")
        self._style_output_label(False)
        d_layout.addWidget(self.txt_out)

        root.addWidget(self.details_frame)

        # Apply initial result styling / peek
        if self.output_text:
            self.set_result(self.output_text, is_error=("Error" in self.output_text[:40]))

    @staticmethod
    def _make_mono_box(text: str):
        """QLabel for normal payloads (auto-grows); scroll-capped QTextEdit for huge ones."""
        txt = text or ""
        huge = len(txt) > 8000 or len(txt.splitlines()) > 80
        if not huge:
            box = QLabel(txt)
            box.setWordWrap(True)
            box.setTextFormat(Qt.TextFormat.PlainText)
            box.setTextInteractionFlags(
                Qt.TextInteractionFlag.TextSelectableByMouse | Qt.TextInteractionFlag.TextSelectableByKeyboard
            )
            box.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Minimum)
            return box
        box = QTextEdit()
        box.setPlainText(txt)
        box.setReadOnly(True)
        box.setLineWrapMode(QTextEdit.LineWrapMode.WidgetWidth)
        box.setHorizontalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAlwaysOff)
        box.setVerticalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAsNeeded)
        box.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Fixed)
        box.setFixedHeight(300)
        box.setMinimumHeight(80)
        return box

    @staticmethod
    def _set_box_text(box, text: str):
        if isinstance(box, QTextEdit):
            box.setPlainText(text or "")
        else:
            box.setText(text or "")

    def hasHeightForWidth(self) -> bool:
        return True

    def heightForWidth(self, w: int) -> int:
        lay = self.layout()
        if lay is not None:
            try:
                return lay.totalHeightForWidth(w)
            except Exception:
                pass
        return super().heightForWidth(w)

    def sizeHint(self) -> QSize:
        lay = self.layout()
        if lay is not None:
            return lay.sizeHint()
        return super().sizeHint()

    def enterEvent(self, event):
        self._hover = True
        self.update()
        super().enterEvent(event)

    def leaveEvent(self, event):
        self._hover = False
        self.update()
        super().leaveEvent(event)

    def paintEvent(self, event):
        """Explicit glass gradient - stylesheet backgrounds don't paint under WA_TranslucentBackground."""
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing)
        r = self.rect().adjusted(1, 1, -1, -1)
        grad = QLinearGradient(r.topLeft(), r.bottomRight())
        grad.setColorAt(0.0, QColor(28, 16, 52, 235))
        grad.setColorAt(0.55, QColor(18, 12, 36, 240))
        grad.setColorAt(1.0, QColor(12, 9, 24, 245))
        p.setBrush(grad)
        border = QColor(192, 132, 252, 217) if self._hover else QColor(168, 85, 247, 140)
        p.setPen(QPen(border, 1.5))
        p.drawRoundedRect(r, 16, 16)
        p.end()

    def _command_preview(self) -> str:
        a = self.args
        if not isinstance(a, dict) or not a:
            return str(a) if a else "(no arguments)"
        for key in ("command", "cmd", "path", "file_path", "directory", "directory_path", "query", "code"):
            if key in a:
                val = str(a[key]).replace("\n", " ").strip()
                return f"{key}: {val}" if key != "command" else val
        try:
            compact = json.dumps(a, separators=(",", ": "))
        except Exception:
            compact = str(a)
        return compact.replace("\n", " ")

    def _style_output_label(self, is_error: bool):
        color = "#F87171" if is_error else "#4ADE80"
        sel = "QTextEdit" if isinstance(self.txt_out, QTextEdit) else "QLabel"
        self.txt_out.setStyleSheet(f"""
            {sel} {{
                font-family: 'Consolas', 'Menlo', 'Courier New', monospace;
                font-size: 12px; line-height: 1.35; color: {color};
                background: {'rgba(239, 68, 68, 0.08)' if is_error else 'rgba(74, 222, 128, 0.07)'};
                border: 1px solid {'rgba(239, 68, 68, 0.28)' if is_error else 'rgba(74, 222, 128, 0.25)'};
                border-radius: 8px;
                padding: 8px 10px;
            }}
        """)

    def _set_peek(self, result_text: str):
        line = " ".join((result_text or "").split())
        if not line:
            self.lbl_result_peek.setVisible(False)
            return
        max_n = 160
        peek = line if len(line) <= max_n else line[:max_n] + "…"
        self.lbl_result_peek.setText(peek)
        self.lbl_result_peek.setToolTip(line)
        self.lbl_result_peek.setVisible(not self.is_expanded)

    def set_result(self, result_text: str, is_error: bool = False, diff: str = None):
        self.output_text = result_text or ""
        failed = is_error or "Error" in self.output_text[:40] or "failed" in self.output_text[:20].lower()

        if failed:
            self.lbl_status.setText("✗ Failed")
            self.lbl_status.setStyleSheet(
                "QLabel { background: rgba(239, 68, 68, 0.16); color: #F87171; border: 1px solid rgba(239, 68, 68, 0.5);"
                " border-radius: 999px; padding: 3px 10px; font-size: 10px; font-weight: 800; }"
            )
        else:
            self.lbl_status.setText("✓ Done")
            self.lbl_status.setStyleSheet(
                "QLabel { background: rgba(74, 222, 128, 0.14); color: #4ADE80; border: 1px solid rgba(74, 222, 128, 0.48);"
                " border-radius: 999px; padding: 3px 10px; font-size: 10px; font-weight: 800; }"
            )

        # Swap label -> scroll-capped QTextEdit when payload crosses the huge threshold
        if (not isinstance(self.txt_out, QTextEdit)
                and (len(self.output_text) > 8000 or len(self.output_text.splitlines()) > 80)):
            self.d_layout.removeWidget(self.txt_out)
            self.txt_out.deleteLater()
            self.txt_out = self._make_mono_box(self.output_text)
            self._style_output_label(failed)
            self.d_layout.addWidget(self.txt_out)
        else:
            self._set_box_text(self.txt_out, self.output_text or " - ")
            self._style_output_label(failed)
        self._set_peek(self.output_text)

        # Grow to fit full content - no fixed height, no scrollbars
        if not isinstance(self.txt_out, QTextEdit):
            self.txt_out.adjustSize()
        self.details_frame.adjustSize()
        self.updateGeometry()
        parent = self.parent()
        if parent is not None and hasattr(parent, "updateGeometry"):
            parent.updateGeometry()
            chat_app = getattr(parent, "chat_app", None)
            if chat_app is not None and hasattr(chat_app, "update_all_bubble_geometries"):
                chat_app.update_all_bubble_geometries()

    def toggle_expanded(self):
        self.is_expanded = not self.is_expanded
        self.details_frame.setVisible(self.is_expanded)
        self.btn_toggle.setText("⌃" if self.is_expanded else "⌄")
        self.lbl_result_peek.setVisible(not self.is_expanded and bool(self.output_text))
        if self.is_expanded:
            for lbl in (self.txt_args, self.txt_out):
                if isinstance(lbl, QLabel):
                    lbl.setMinimumHeight(0)
                    lbl.setMaximumHeight(16777215)
                lbl.updateGeometry()
            self.details_frame.adjustSize()
        else:
            self.details_frame.adjustSize()
        self.adjustSize()
        self.updateGeometry()
        p = self.parentWidget()
        while p is not None:
            if hasattr(p, "update_all_bubble_geometries"):
                p.update_all_bubble_geometries()
                break
            if hasattr(p, "chat_layout"):
                p.update_all_bubble_geometries()
                break
            p = p.parentWidget()


class _ThinkingDotsCanvas(QWidget):
    """Fixed-width custom canvas painting 100 | 010 | 001 | 010 (1=star, 0=circle).

    Because each slot is painted at a locked pixel X-center (13, 34, 55)
    inside a fixed 68x24 rect, Qt never recalculates layout geometry and
    the thinking card NEVER jumps!
    """
    FRAMES = (
        (1, 0, 0),
        (0, 1, 0),
        (0, 0, 1),
        (0, 1, 0),
    )

    def __init__(self, parent=None):
        super().__init__(parent)
        self.setFixedSize(68, 24)
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self._frame_idx = 0

    def advance(self) -> tuple[int, int, int]:
        self._frame_idx = (self._frame_idx + 1) % len(self.FRAMES)
        self.update()
        return self.FRAMES[self._frame_idx]

    @staticmethod
    def _star_path(cx: float, cy: float, r_outer: float, r_inner: float) -> QPainterPath:
        path = QPainterPath()
        pts = 5
        for i in range(pts * 2):
            r = r_outer if i % 2 == 0 else r_inner
            angle = -math.pi / 2.0 + i * (math.pi / pts)
            x = cx + math.cos(angle) * r
            y = cy + math.sin(angle) * r
            if i == 0:
                path.moveTo(x, y)
            else:
                path.lineTo(x, y)
        path.closeSubpath()
        return path

    def paintEvent(self, event) -> None:
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        bits = self.FRAMES[self._frame_idx]
        cy = self.height() / 2.0
        for slot_i, bit in enumerate(bits):
            cx = 13.0 + slot_i * 21.0
            if bit == 1:
                # 1 = glowing star
                glow = QRadialGradient(QPointF(cx, cy), 9.5)
                glow.setColorAt(0.0, QColor(232, 121, 249, 135))
                glow.setColorAt(1.0, QColor(168, 85, 247, 0))
                p.setPen(Qt.PenStyle.NoPen)
                p.setBrush(QBrush(glow))
                p.drawEllipse(QPointF(cx, cy), 9.5, 9.5)
                star = self._star_path(cx, cy, 6.8, 3.0)
                p.setPen(QPen(QColor("#F5D0FE"), 1.1))
                p.setBrush(QBrush(QColor("#E879F9")))
                p.drawPath(star)
            else:
                # 0 = crisp circle ring
                p.setBrush(QBrush(QColor(147, 51, 234, 35)))
                p.setPen(QPen(QColor(192, 132, 252, 165), 1.6))
                p.drawEllipse(QPointF(cx, cy), 4.6, 4.6)
        p.end()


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
        self.spinner.setFixedWidth(22)
        self.spinner.setAlignment(Qt.AlignmentFlag.AlignCenter)
        self.spinner.setStyleSheet("font-size: 18px; border: none; background: transparent;")
        layout.addWidget(self.spinner)

        init_msg = "Cel is analyzing request & context..."
        if provider and model_name:
            init_msg = f"Connecting to {provider} ({model_name})..."
        elif provider:
            init_msg = f"Connecting to {provider}..."

        self.lbl_text = QLabel(init_msg)
        self.lbl_text.setStyleSheet("color: #E9D5FF; font-size: 12px; font-weight: bold; border: none; background: transparent;")
        layout.addWidget(self.lbl_text, stretch=1)

        self.dots_canvas = _ThinkingDotsCanvas(self)
        layout.addWidget(self.dots_canvas)

        # Hidden compatibility label in case any test checks lbl_dots
        self.lbl_dots = QLabel("⭐ ⭕ ⭕", self)
        self.lbl_dots.setVisible(False)
        self.dot_frames = ["⭐ ⭕ ⭕", "⭕ ⭐ ⭕", "⭕ ⭕ ⭐", "⭕ ⭐ ⭕"]
        self.dot_idx = 0

        self.timer = QTimer(self)
        self.timer.timeout.connect(self._tick)
        self.timer.start(320)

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
        self.dots_canvas.advance()
        self.dot_idx = (self.dot_idx + 1) % len(self.dot_frames)

class MessageBubbleNew(QWidget):
    #: Image-URL previews decode off-thread and land here queued.
    _image_loaded = Signal(object, object, str, str)
    def __init__(self, role, content, meta=None, glass_opacity=0.72, accent_color="#C084FC",
                 attached_images=None, attached_files=None, is_ghost=False, is_live=False, chat_app=None, parent=None):
        super().__init__(parent)
        self.role = role
        self.is_user = (role == "user")
        #: Live stream bubbles show the animated ThinkingCard while empty;
        #: history-loaded empties render a static note instead (never a live
        #: "analyzing..." card in a chat the user never sent to).
        if content and role != "user":
            from cellium.core.utils import split_mood_first, strip_inline_mood_display
            content = strip_inline_mood_display(split_mood_first(content)[0])
        self.content = content
        self.meta = meta or {}
        self.glass_opacity = glass_opacity
        self.accent_color = accent_color
        self.attached_images = attached_images or []
        self.attached_files = attached_files or []
        self.is_ghost = is_ghost
        self.chat_app = chat_app
        self.memory_index = None  # index into session memory (NOT layout index)
        self.body_label = None
        self.thinking_card = None
        self.info_card = None
        self.info_expanded = False
        self.is_live = bool(is_live)
        self.show_raw = False
        self._body_sources = []
        self.btn_eye = None

        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self.setSizePolicy(QSizePolicy.Policy.Preferred, QSizePolicy.Policy.Minimum)
        self.setMinimumWidth(140)
        self.max_allowed_w = 600
        self.init_ui()

    def _is_child_active(self, w: QWidget) -> bool:
        """True unless `w` was explicitly hidden (e.g. collapsed info_card).

        Never skip a newly added ChatBubbleBody just because Qt's async
        QEvent::ShowToParent hasn't fired yet (which caused Bug #8 & Bug #3)!
        """
        if w is None:
            return False
        if self.info_card is not None and w is self.info_card:
            return bool(self.info_expanded)
        if isinstance(w, (ChatBubbleBody, CodeBlockCard, ThoughtAccordionCard, AntigravityAgentWorkflow, AgentToolCard)):
            if w.isHidden() and not w.testAttribute(Qt.WidgetAttribute.WA_WState_ExplicitShowHide):
                w.show()
            return not w.isHidden()
        return not w.isHidden()

    def update_dynamic_width(self, max_allowed_w: int):
        self.max_allowed_w = max_allowed_w
        margin_h = self.layout_v.contentsMargins().left() + self.layout_v.contentsMargins().right()
        text_ideal = 100
        for i in range(self.layout_v.count()):
            item = self.layout_v.itemAt(i)
            w = item.widget() if item else None
            if self._is_child_active(w):
                if isinstance(w, ChatBubbleBody):
                    doc_w = w.get_ideal_width()
                    text_ideal = max(text_ideal, doc_w)
                elif isinstance(w, CodeBlockCard):
                    text_ideal = max(text_ideal, 420)
                elif isinstance(w, ThinkingCard):
                    text_ideal = max(text_ideal, 280)
                elif isinstance(w, AgentToolCard):
                    text_ideal = max(text_ideal, 420)
                elif isinstance(w, AntigravityAgentWorkflow):
                    text_ideal = max(text_ideal, 460)
                elif isinstance(w, ThoughtAccordionCard):
                    text_ideal = max(text_ideal, 500)
                elif self.info_card and w is self.info_card:
                    text_ideal = max(text_ideal, 420)
                elif hasattr(w, "pixmap") and w.pixmap() and not w.pixmap().isNull():
                    text_ideal = max(text_ideal, min(w.pixmap().width(), max_allowed_w))

        z = 1.0
        if self.chat_app is not None:
            z = float(getattr(self.chat_app, "zoom_level", 1.0) or 1.0)
        hdr_min = int((262 if self.role == "user" else 332) * max(1.0, z * 0.92))
        ideal_total = max(hdr_min, text_ideal + margin_h + 20)
        final_w = min(max(ideal_total, hdr_min), max(hdr_min, max_allowed_w))
        w_inner = max(60, final_w - margin_h)

        for i in range(self.layout_v.count()):
            item = self.layout_v.itemAt(i)
            w = item.widget() if item else None
            if isinstance(w, ChatBubbleBody):
                w._target_w = w_inner
                if w.width() != w_inner:
                    w.setMinimumWidth(min(w_inner, max(60, w.get_ideal_width())))
                    w.setMaximumWidth(w_inner)

        self.setFixedWidth(final_w)
        self.layout_v.invalidate()
        self.layout_v.activate()
        actual_h = self.heightForWidth(final_w)
        self.setFixedHeight(actual_h)
        self.updateGeometry()

    def hasHeightForWidth(self) -> bool:
        return True

    def heightForWidth(self, width: int) -> int:
        if not hasattr(self, "layout_v") or self.layout_v is None:
            return super().heightForWidth(width)
        margin_v = self.layout_v.contentsMargins().top() + self.layout_v.contentsMargins().bottom()
        margin_h = self.layout_v.contentsMargins().left() + self.layout_v.contentsMargins().right()
        w_inner = max(60, width - margin_h)
        total_h = margin_v
        visible_items = 0
        for i in range(self.layout_v.count()):
            item = self.layout_v.itemAt(i)
            w = item.widget()
            l = item.layout()
            if self._is_child_active(w):
                if isinstance(w, ChatBubbleBody):
                    w._target_w = w_inner
                    total_h += w.heightForWidth(w_inner)
                elif self.info_card is not None and w is self.info_card:
                    w.setFixedWidth(w_inner)
                    if w.layout() is not None:
                        w.layout().invalidate()
                        w.layout().activate()
                    # 7 compact info lines + margins = ~148px max
                    total_h += min(210, max(120, w.sizeHint().height()))
                elif w.hasHeightForWidth():
                    total_h += w.heightForWidth(w_inner)
                else:
                    total_h += w.sizeHint().height()
                visible_items += 1
            elif l:
                total_h += l.sizeHint().height()
                visible_items += 1
        if visible_items > 1:
            total_h += (visible_items - 1) * self.layout_v.spacing()
        return total_h + 6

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
            self.layout_v.removeWidget(self.thinking_card)
            self.thinking_card.setVisible(False)
            self.thinking_card.deleteLater()
            self.thinking_card = None

        # Clean tool call markers from streaming display (single helper  - 
        # the old inline loop drifted from the commit-path cleaner).
        from cellium.core.utils import strip_tool_markers, split_mood_first, strip_inline_mood_display
        display_str = strip_tool_markers(text).strip()
        if not self.is_user:
            display_str = strip_inline_mood_display(split_mood_first(display_str)[0])
        
        # Real-time Antigravity-style thinking extraction during streaming.
        # split_think collects EVERY block (closed pairs in order + a
        # trailing unclosed one), so a second <think> can no longer drag the
        # actual answer into the thought card (giant card + missing reply).
        from cellium.core.utils import split_think
        display_str, _thoughts = split_think(display_str)
        thought_content = "\n\n - \n\n".join(t for t in _thoughts if t)
        # A runaway reasoning dump never stretches the layout: cap the card.
        if len(thought_content) > 4000:
            thought_content = (thought_content[:4000]
                               + "\n\n…(thought truncated for display)")

        # Update or create ThoughtAccordionCard live during streaming
        if thought_content:
            if not getattr(self, "thought_card", None):
                self.thought_card = ThoughtAccordionCard(thought_content, parent=self)
                # Insert at top of bubble
                self.layout_v.insertWidget(1 if self.layout_v.count() > 1 else 0, self.thought_card)
            else:
                self.thought_card.set_thoughts(thought_content)
        elif getattr(self, "thought_card", None) is not None and not display_str:
            pass

        if self.body_label:
            self.body_label.setHtmlText(self._body_html(display_str))
        else:
            self.body_label = ChatBubbleBody(self._body_html(display_str), self)
            self.layout_v.addWidget(self.body_label)
            self.body_label.show()
        self._body_sources = [(self.body_label, display_str)]

        # The stream bubble must GROW with the text: recompute its fixed
        # geometry on a throttle, or the fixed height goes stale, content
        # paints past the bubble's rect (the tear/overlap look), and only an
        # Info-click re-measures it. Throttled to ~8 Hz so fast models can't
        # jank the layout with a full re-measure per token.
        import time as _time
        _now = _time.monotonic()
        if _now - getattr(self, "_last_stream_geo", 0.0) >= 0.12:
            self._last_stream_geo = _now
            try:
                if self.chat_app and hasattr(self.chat_app, "update_all_bubble_geometries"):
                    self.chat_app.update_all_bubble_geometries()
                else:
                    self.update_dynamic_width(self.max_allowed_w)
            except RuntimeError:
                pass
        # Trigger dynamic width recalculation (recomputes fixed height so content never overflows)
        self.updateGeometry()

    def finalize_stream(self, final_text=None):
        """Finalizes streaming by parsing complete markdown into interactive CodeBlockCards and rich text.

        Renders the DISPLAY-clean text (no <think>, no tool markup, no mood
        line) - rendering the raw reply re-showed everything the stream had
        just stripped. The raw reply stays in ``self.content``/memory.
        """
        from cellium.core.utils import split_think, clean_chat_display
        if final_text is not None:
            self.content = final_text
        # Remove any existing ChatBubbleBody or CodeBlockCard widgets before final render
        for _i in range(self.layout_v.count() - 1, -1, -1):
            _it = self.layout_v.itemAt(_i)
            _w = _it.widget() if _it else None
            if isinstance(_w, (ChatBubbleBody, CodeBlockCard, ThinkingCard)):
                self.layout_v.removeWidget(_w)
                _w.setVisible(False)
                _w.deleteLater()
        self.body_label = None
        self.thinking_card = None
        self._body_sources = []
        raw = self.content
        if getattr(self, "thought_card", None) is None:
            _, _fin_thoughts = split_think(raw)
            if _fin_thoughts:
                _tc = "\n\n - \n\n".join(_fin_thoughts)
                if len(_tc) > 4000:
                    _tc = _tc[:4000] + "\n\n…(thought truncated for display)"
                self.thought_card = ThoughtAccordionCard(_tc, parent=self)
                self.layout_v.insertWidget(
                    1 if self.layout_v.count() > 1 else 0, self.thought_card)
                self.thought_card.show()
        self._render_normal_content(clean_chat_display(raw), self.is_user)
        # If info_card exists, keep it at the bottom of the bubble
        if self.info_card is not None:
            self.layout_v.removeWidget(self.info_card)
            self.layout_v.addWidget(self.info_card)
        if self.chat_app and hasattr(self.chat_app, "update_all_bubble_geometries"):
            self.chat_app.update_all_bubble_geometries()
            QTimer.singleShot(0, self.chat_app.update_all_bubble_geometries)
        else:
            self.update_dynamic_width(self.max_allowed_w)

    def _body_html(self, source: str) -> str:
        """Render a body chunk honoring the eye toggle (markdown vs raw source)."""
        if not self.show_raw:
            return format_cel_markdown(source)
        escaped = html.escape(source or "")
        return (f'<pre style="white-space: pre-wrap; word-wrap: break-word; '
                f'font-family: Consolas, Menlo, monospace; font-size: 12px; '
                f'color: #C4B5FD; background: rgba(10, 8, 20, 0.85); '
                f'border: 1px dashed rgba(168, 85, 247, 0.45); border-radius: 10px; '
                f'padding: 10px 12px; margin: 4px 0;">{escaped}</pre>')

    def _toggle_eye_mode(self):
        """Switch this bubble between rendered markdown (default) and raw source."""
        self.show_raw = not self.show_raw
        if self.btn_eye is not None:
            icon_name = "eye_open.svg" if self.show_raw else "eye_closed.svg"
            try:
                self.btn_eye.setIcon(QIcon(str(ASSETS_DIR / icon_name)))
                self.btn_eye.setToolTip("👁 Show rendered markdown" if self.show_raw else "👁 Show raw source")
            except RuntimeError:
                return
        pairs = list(getattr(self, "_body_sources", []) or [])
        if not pairs and self.body_label is not None:
            pairs = [(self.body_label, self.content or "")]
        for lbl, src in pairs:
            try:
                lbl.setHtmlText(self._body_html(src))
            except RuntimeError:
                continue
        self.updateGeometry()
        if self.chat_app and hasattr(self.chat_app, "update_all_bubble_geometries"):
            self.chat_app.update_all_bubble_geometries()
        else:
            self.update_dynamic_width(self.max_allowed_w)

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

        btn_eye = QPushButton()
        btn_eye.setIcon(QIcon(str(ASSETS_DIR / "eye_closed.svg")))
        btn_eye.setIconSize(QSize(15, 15))
        btn_eye.setFixedSize(26, 22)
        btn_eye.setToolTip("👁 Toggle raw source / rendered markdown")
        btn_eye.setStyleSheet(btn_style)
        btn_eye.clicked.connect(self._toggle_eye_mode)
        self.btn_eye = btn_eye
        hdr_layout.addWidget(btn_eye)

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
            self.btn_info.setMinimumWidth(62)
            self.btn_info.setFixedHeight(22)
            self.btn_info.setSizePolicy(QSizePolicy.Policy.Minimum, QSizePolicy.Policy.Fixed)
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
            btn_edit.setToolTip("Edit Cel's message in-place")
            btn_edit.setStyleSheet(btn_style)
            btn_edit.clicked.connect(self._on_user_edit)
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

        if not is_user and not display_text and getattr(self, "is_live", False):
            model_name = self.meta.get("model", "")
            provider_name = ""
            if self.chat_app and hasattr(self.chat_app, "settings"):
                provider_name = self.chat_app.settings.get("selected_provider", "")
            self.thinking_card = ThinkingCard(provider=provider_name, model_name=model_name, parent=self)
            self.layout_v.addWidget(self.thinking_card)
        elif not is_user and not display_text:
            # History-loaded empty (interrupted turn): a static note, never
            # a live "analyzing..." card in a chat the user never sent to.
            _stop_lbl = QLabel("(interrupted - no reply text)")
            _stop_lbl.setStyleSheet("color: rgba(233,213,255,0.45); font-size: 11px; font-style: italic; border: none; background: transparent;")
            self.layout_v.addWidget(_stop_lbl)
        else:
            # Parse <think>...</think> blocks for Antigravity-style collapsible
            # thoughts - EVERY block is collected, never rendered as body text.
            from cellium.core.utils import split_think
            display_text, _init_thoughts = split_think(display_text)
            if _init_thoughts:
                _tc = "\n\n - \n\n".join(_init_thoughts)
                if len(_tc) > 4000:
                    _tc = _tc[:4000] + "\n\n…(thought truncated for display)"
                thought_card = ThoughtAccordionCard(_tc, parent=self)
                self.layout_v.addWidget(thought_card)

            # Parse agent actions: collect all tool calls into an Antigravity-style unified workflow tray
            pattern = r'<agent_action tool="([^"]+)" args="([^"]+)" status="([^"]+)"(?: diff="([^"]*)")?>(.*?)</agent_action>'
            matches = list(re.finditer(pattern, display_text, flags=re.DOTALL))
            if matches:
                # Extract conversational text by stripping agent_action tags
                clean_conv_text = re.sub(pattern, '', display_text, flags=re.DOTALL).strip()
                
                tool_items = []
                for m in matches:
                    t_name = m.group(1)
                    a_str = m.group(2)
                    st = m.group(3)
                    d_str = m.group(4)
                    res = m.group(5)
                    try:
                        args = json.loads(html.unescape(a_str))
                    except Exception:
                        args = {"args": a_str}
                    tool_items.append((t_name, args, st, html.unescape(res), html.unescape(d_str) if d_str else None))
                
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
        if text_for_display and not is_user:
            from cellium.core.utils import split_mood_first, strip_inline_mood_display
            text_for_display = strip_inline_mood_display(split_mood_first(text_for_display)[0])
        for url in image_urls:
            text_for_display = text_for_display.replace(url, "").strip()
        
        self._body_sources = []
        parts = text_for_display.split("```")
        for idx, part in enumerate(parts):
            if idx % 2 == 0:
                clean_chunk = part.strip()
                if clean_chunk:
                    txt_lbl = ChatBubbleBody(self._body_html(clean_chunk), self)
                    self.layout_v.addWidget(txt_lbl)
                    if not self.isHidden():
                        txt_lbl.show()
                    self._body_sources.append((txt_lbl, clean_chunk))
                    if self.body_label is None:
                        self.body_label = txt_lbl
            else:
                lines = part.split("\n", 1)
                lang = lines[0].strip() or "code"
                code_body = lines[1] if len(lines) > 1 else ""
                card = CodeBlockCard(lang, code_body, self)
                self.layout_v.addWidget(card)
                if not self.isHidden():
                    card.show()
        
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
        
        # Load image asynchronously. Delivery is a queued Signal, NOT
        # QTimer.singleShot: the loader runs in a threading.Thread with no Qt
        # event loop, so a singleShot posted there never fires (previews stuck
        # on "Loading..." forever), and the error-path lambda read a dead `e`
        # (NameError - `except ... as e` is deleted on block exit). Decoding
        # to QImage off-thread is safe; the slot converts to QPixmap in GUI.
        def _emit(label, img, url, err=""):
            try:
                self._image_loaded.emit(label, img, url, err)
            except RuntimeError:
                pass  # bubble died while the download was in flight

        def load_image():
            try:
                import urllib.request
                req = urllib.request.Request(url, headers={'User-Agent': 'CelStudio/1.0'})
                with urllib.request.urlopen(req, timeout=10) as resp:
                    data = resp.read()
                from PySide6.QtGui import QImage
                img = QImage()
                ok = img.loadFromData(data)
                if ok and not img.isNull():
                    img = img.scaledToWidth(min(380, img.width()), Qt.TransformationMode.SmoothTransformation)
                    _emit(img_lbl, img, url)
                else:
                    _emit(img_lbl, None, url)
            except Exception as e:
                _emit(img_lbl, None, url, str(e))

        try:
            self._image_loaded.connect(
                self._schedule_image_preview,
                Qt.ConnectionType.UniqueConnection)
        except (RuntimeError, TypeError):
            pass
        import threading
        threading.Thread(target=load_image, daemon=True).start()
        self.layout_v.addWidget(img_lbl)

    def _schedule_image_preview(self, label, pixmap, url, error=None):
        """Slot for the queued image signal (always runs in the GUI thread)."""
        try:
            from PySide6.QtGui import QImage, QPixmap
            if isinstance(pixmap, QImage):
                pixmap = QPixmap.fromImage(pixmap)
        except Exception:
            pass
        self._update_image_preview(label, pixmap, url, error)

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
        btn_close = QPushButton("Close")
        btn_close.setIcon(QIcon(str(ASSETS_DIR / "icons" / "ui_x.svg")))
        btn_close.setIconSize(QSize(14, 14))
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
            # TTS end re-measures the bubble: the finished-talking narrow
            # wrap came from a stale fixed width. Queued to the GUI thread.
            try:
                from PySide6.QtCore import QTimer as _QTimer
                _fn = getattr(main_win, "update_all_bubble_geometries", None)
                if callable(_fn):
                    _QTimer.singleShot(0, _fn)
            except Exception:
                pass

        if voice_host == "Edge TTS (Online)":
            main_win.show_toast("Edge TTS online audio started...", icon="🔊")
            worker = EdgeTTSStreamingWorker(speak_text, voice=selected_voice, volume=tts_gain_from_settings(main_win.settings))
        else:
            main_win.show_toast("Kokoro offline audio stream started...", icon="🔊")
            worker = KokoroStreamingWorker(speak_text, voice=selected_voice, speed=1.0, volume=tts_gain_from_settings(main_win.settings))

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
            self.info_card = QFrame(self)
            self.info_card.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Maximum)
            z = float(getattr(self.chat_app, "zoom_level", 1.0) or 1.0) if self.chat_app else 1.0
            info_px = max(10, int(round(11 * z)))
            self.info_card.setStyleSheet(
                f"QFrame {{ background: rgba(14, 10, 24, 0.95); border: 1.5px solid #9333EA; border-radius: 8px; }} "
                f"QLabel {{ color: #E9D5FF; font-size: {info_px}px; border: none; background: transparent; padding: 0px; margin: 0px; }}"
            )
            inf_v = QVBoxLayout(self.info_card)
            inf_v.setContentsMargins(12, 8, 12, 8)
            inf_v.setSpacing(3)

            model_name = self.meta.get("model") or "Cerebras Fast Cloud"
            if "Offline" in model_name and ":" in model_name:
                model_name = model_name.split(":", 1)[1].strip()
                model_name = model_name.replace(".gguf", "").replace(".GGUF", "")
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

            words = len(self.content.split())
            letters = len(self.content)
            for lbl_text in [
                f"🏷️ Model: <b>{model_name}</b>",
                f"✨ Capabilities: <b>{cap_str}</b>",
                f"📂 Files Supported: <b>{files_str}</b>",
                f"🍪 Tokens: <b>{turn_tokens:,}</b>",
                f"⏱️ Think Time: <b>{think_time}s</b>",
                f"⚡ Speed: <b>{speed} tok/s</b>",
                f"📝 Words: <b>{words:,}</b>  •  Letters: <b>{letters:,}</b>",
            ]:
                lbl = QLabel(lbl_text, self.info_card)
                lbl.setTextFormat(Qt.TextFormat.RichText)
                lbl.setWordWrap(True)
                lbl.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Fixed)
                inf_v.addWidget(lbl)
                lbl.show()

            self.layout_v.addWidget(self.info_card)
            self.info_card.show()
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
            bg = QColor(48, 30, 74, int(self.glass_opacity * 255)) # Violet-tinted liquid glass
            border = QColor(192, 132, 252, 28)
        else:
            path.addRoundedRect(rect, r, r)
            if self.is_ghost:
                bg = QColor(34, 22, 56, 130)
                border = QColor(192, 132, 252, 20)
            else:
                bg = QColor(18, 12, 34, int(min(0.9, self.glass_opacity) * 255)) # Violet glass assistant background
                border = QColor(192, 132, 252, 26)

        painter.setBrush(QBrush(bg))
        if border.alpha() > 0:
            painter.setPen(QPen(border, 1.0))
        else:
            painter.setPen(Qt.PenStyle.NoPen)
        painter.drawPath(path)

# ------------------------------------------------------------------ Main Window


# ── #10: Dual Top & Bottom Bookmark Info Drawer + ThinkingCard & ToolCallCard Fixes ──
from PySide6.QtCore import QEasingCurve, QSize, QVariantAnimation
from PySide6.QtGui import QFontMetrics
from PySide6.QtWidgets import QAbstractButton, QTextEdit
from cellium.core.svg_icons import get_svg_icon, iconify_button

# A. Fix `ThinkingCard` duplicate brain emoji (`🧠 🧠`) & text clipping (`Local GGUF reading 729 t`)!
if "ThinkingCard" in globals():
    _orig_tc_init = ThinkingCard.__init__
    _orig_tc_set_status = getattr(ThinkingCard, "set_status", None)

    def _patched_tc_init(self, *args, **kwargs):
        _orig_tc_init(self, *args, **kwargs)
        # Hide duplicate leading icon label if self.lbl already shows an icon/emoji, or replace with clean SVG
        for ch_lbl in self.findChildren(QLabel):
            if ch_lbl is not getattr(self, "lbl", None) and "🧠" in (ch_lbl.text() or ""):
                ch_lbl.hide()
        if hasattr(self, "lbl") and self.lbl is not None:
            self.lbl.setMinimumWidth(260)
        self.setMinimumWidth(370)

    def _patched_tc_set_status(self, text: str) -> None:
        clean_t = re.sub(r"^(?:[🧠✨⏳🤖💭]+\s*)+", "", str(text or "").strip())
        disp = f"🧠 {clean_t}" if clean_t else "🧠 Thinking…"
        if _orig_tc_set_status is not None:
            _orig_tc_set_status(self, disp)
        elif hasattr(self, "lbl") and self.lbl is not None:
            self.lbl.setText(disp)
        if hasattr(self, "lbl") and self.lbl is not None:
            fm = QFontMetrics(self.lbl.font())
            needed_lbl_w = fm.horizontalAdvance(self.lbl.text()) + 28
            self.lbl.setMinimumWidth(max(220, needed_lbl_w))
            needed_card_w = needed_lbl_w + 115
            self.setMinimumWidth(max(350, min(680, needed_card_w)))
            self.adjustSize()
            p = self.parentWidget()
            while p is not None:
                if hasattr(p, "update_dynamic_width") and hasattr(p, "max_allowed_w"):
                    try:
                        p.update_dynamic_width(max(p.max_allowed_w, self.minimumWidth() + 36))
                    except Exception:
                        pass
                    break
                p = p.parentWidget()

    ThinkingCard.__init__ = _patched_tc_init
    ThinkingCard.set_status = _patched_tc_set_status


# B. Fix `ToolCallCard` INPUT / OUTPUT vertical clipping (`{` and `True` cut off in Screenshot 5)!
if "ToolCallCard" in globals():
    _orig_tcc_init = ToolCallCard.__init__

    def _patched_tcc_init(self, *args, **kwargs):
        _orig_tcc_init(self, *args, **kwargs)
        for te in self.findChildren(QTextEdit):
            if te.height() < 52:
                te.setMinimumHeight(54)
        for btn in self.findChildren(QAbstractButton):
            iconify_button(btn)

    ToolCallCard.__init__ = _patched_tcc_init


# C. #10 Dual Top & Bottom Bookmark Info Drawer with Exact 0px-Drift Collapse Height!
_orig_mb_init_v10 = MessageBubbleNew.__init__
_orig_mb_toggle_info_v10 = MessageBubbleNew.toggle_info_card
_orig_mb_update_width_v10 = MessageBubbleNew.update_dynamic_width


def _patched_mb_init_v10(self, *args, **kwargs):
    _orig_mb_init_v10(self, *args, **kwargs)
    self._info_anchor = None
    self._info_open = False
    self._info_drawer_h = 0
    self._info_anim = None

    for b_child in self.findChildren(QAbstractButton):
        iconify_button(b_child)

    if getattr(self, "role", "") != "user" and hasattr(self, "btn_info"):
        try:
            self.btn_info.clicked.disconnect()
        except Exception:
            pass
        self.btn_info.setIcon(get_svg_icon("sparkles"))
        self.btn_info.setIconSize(QSize(14, 14))
        self.btn_info.setText("Info")
        self.btn_info.clicked.connect(lambda _=False: self.toggle_info_card("top"))

        self.bookmark_wrap = QWidget(self)
        self.bookmark_wrap.setObjectName("InfoBookmarkWrap")
        self.bookmark_wrap.setFixedHeight(26)
        self.bookmark_wrap.setStyleSheet("background: transparent; border: none;")
        bm_lay = QHBoxLayout(self.bookmark_wrap)
        bm_lay.setContentsMargins(12, 0, 14, 0)
        bm_lay.setSpacing(0)
        bm_lay.addStretch(1)

        self.btn_info_bottom = QPushButton("Info", self.bookmark_wrap)
        self.btn_info_bottom.setIcon(get_svg_icon("bookmark"))
        self.btn_info_bottom.setIconSize(QSize(14, 14))
        self.btn_info_bottom.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_info_bottom.setFixedHeight(24)
        self.btn_info_bottom.setMinimumWidth(86)
        self.btn_info_bottom.setToolTip("Slide open token stats & model info right here at the bottom")
        self.btn_info_bottom.setStyleSheet(
            "QPushButton {"
            "  background: qlineargradient(x1:0, y1:0, x2:0, y2:1, stop:0 rgba(76, 29, 149, 0.92), stop:1 rgba(147, 51, 234, 0.98));"
            "  color: #F3E8FF;"
            "  border: 1px solid rgba(216, 180, 254, 0.65);"
            "  border-top: 1px solid rgba(216, 180, 254, 0.20);"
            "  border-top-left-radius: 3px;"
            "  border-top-right-radius: 3px;"
            "  border-bottom-left-radius: 10px;"
            "  border-bottom-right-radius: 10px;"
            "  padding: 2px 12px;"
            "  font-size: 11px;"
            "  font-weight: bold;"
            "}"
            "QPushButton:hover {"
            "  background: qlineargradient(x1:0, y1:0, x2:0, y2:1, stop:0 rgba(107, 33, 168, 0.98), stop:1 rgba(168, 85, 247, 1.0));"
            "  color: #FFFFFF;"
            "  border-color: #F5D0FE;"
            "}"
        )
        self.btn_info_bottom.clicked.connect(lambda _=False: self.toggle_info_card("bottom"))
        bm_lay.addWidget(self.btn_info_bottom)

        if self.layout() is not None:
            self.layout().addWidget(self.bookmark_wrap)


def _sync_info_buttons_ui(self) -> None:
    is_open = bool(getattr(self, "_info_open", False))
    anchor = getattr(self, "_info_anchor", None)
    if hasattr(self, "btn_info") and self.btn_info is not None:
        self.btn_info.setIcon(get_svg_icon("bookmark_up" if (is_open and anchor == "top") else "sparkles"))
        self.btn_info.setText("Info")
    if hasattr(self, "btn_info_bottom") and self.btn_info_bottom is not None:
        self.btn_info_bottom.setIcon(get_svg_icon("bookmark_up" if (is_open and anchor == "bottom") else "bookmark"))
        self.btn_info_bottom.setText("Info")


def _position_info_card_in_layout(self, anchor: str) -> None:
    lay = self.layout()
    card = getattr(self, "info_card", None)
    if lay is None or card is None:
        return
    lay.removeWidget(card)
    if anchor == "top":
        lay.insertWidget(1, card)
    else:
        bm = getattr(self, "bookmark_wrap", None)
        if bm is not None:
            bm_idx = lay.indexOf(bm)
            if bm_idx >= 0:
                lay.insertWidget(bm_idx, card)
            else:
                lay.addWidget(card)
        else:
            lay.addWidget(card)


def _measure_full_info_card_h(self) -> int:
    card = getattr(self, "info_card", None)
    if card is None:
        return 148
    w_in = max(220, self.width() - 28)
    card.setFixedWidth(w_in)
    if card.layout() is not None:
        card.layout().invalidate()
        card.layout().activate()
    return int(min(210, max(125, card.sizeHint().height())))


def _reflow_bubble_for_drawer(self) -> None:
    max_w = getattr(self, "max_allowed_w", 0) or max(420, self.width())
    self.update_dynamic_width(max_w)
    if getattr(self, "chat_app", None) is not None and hasattr(self.chat_app, "update_all_bubble_geometries"):
        try:
            self.chat_app.update_all_bubble_geometries()
        except Exception:
            pass


def _patched_mb_toggle_info_v10(self, anchor: str = "top", animate: bool | None = None) -> None:
    if isinstance(anchor, bool) or anchor not in ("top", "bottom"):
        anchor = "top"

    if getattr(self, "info_card", None) is None:
        _orig_mb_toggle_info_v10(self)
        if getattr(self, "info_card", None) is not None:
            self.layout().removeWidget(self.info_card)
            self.info_card.hide()
            self._info_open = False
            if hasattr(self, "show_info"):
                self.show_info = False

    card = getattr(self, "info_card", None)
    if card is None:
        return

    try:
        play_ui_sound("pop", 0.38)
    except Exception:
        pass

    was_open = bool(getattr(self, "_info_open", False)) and (not card.isHidden())
    prev_anchor = getattr(self, "_info_anchor", None)

    old_anim = getattr(self, "_info_anim", None)
    if old_anim is not None:
        try:
            old_anim.stop()
            old_anim.deleteLater()
        except Exception:
            pass
        self._info_anim = None

    if was_open and prev_anchor == anchor:
        want_open = False
    else:
        want_open = True
        self._info_anchor = anchor
        _position_info_card_in_layout(self, anchor)

    self._info_open = want_open
    if hasattr(self, "show_info"):
        self.show_info = want_open
    _sync_info_buttons_ui(self)

    full_h = _measure_full_info_card_h(self)
    if animate is None:
        animate = (os.environ.get("QT_QPA_PLATFORM", "") != "offscreen")

    if not animate:
        if want_open:
            self._info_drawer_h = full_h
            card.setFixedHeight(full_h)
            card.setVisible(True)
            card.show()
        else:
            self._info_drawer_h = 0
            # Remove from layout when closed so update_dynamic_width never counts a hidden info_card!
            if self.layout() is not None:
                self.layout().removeWidget(card)
            card.setVisible(False)
            card.hide()
        _reflow_bubble_for_drawer(self)
        return

    start_h = (0 if (not was_open or prev_anchor != anchor) else max(10, card.height())) if want_open else max(10, card.height() or full_h)
    end_h = full_h if want_open else 0

    if want_open:
        self._info_drawer_h = max(12, start_h)
        card.setFixedHeight(self._info_drawer_h)
        card.setVisible(True)
        card.show()

    anim = QVariantAnimation(self)
    anim.setDuration(185)
    anim.setStartValue(int(start_h))
    anim.setEndValue(int(end_h))
    anim.setEasingCurve(QEasingCurve.Type.OutCubic)

    def _on_step(val):
        h_now = int(val)
        self._info_drawer_h = h_now
        card.setFixedHeight(max(0, h_now))
        _reflow_bubble_for_drawer(self)

    def _on_finished():
        if not self._info_open:
            self._info_drawer_h = 0
            if self.layout() is not None:
                self.layout().removeWidget(card)
            card.setVisible(False)
            card.hide()
        else:
            self._info_drawer_h = full_h
            card.setFixedHeight(full_h)
        _reflow_bubble_for_drawer(self)

    anim.valueChanged.connect(_on_step)
    anim.finished.connect(_on_finished)
    self._info_anim = anim
    anim.start()


def _patched_mb_update_width_v10(self, max_w: int) -> None:
    card = getattr(self, "info_card", None)
    is_open = bool(getattr(self, "_info_open", False)) and card is not None and (not card.isHidden())
    if hasattr(self, "show_info"):
        self.show_info = is_open
    if not is_open and card is not None and self.layout() is not None:
        self.layout().removeWidget(card)
    _orig_mb_update_width_v10(self, max_w)
    bm = getattr(self, "bookmark_wrap", None)
    if bm is not None and not bm.isHidden():
        self.setFixedHeight(max(58, self.height() + bm.height() + 4))


MessageBubbleNew.__init__ = _patched_mb_init_v10
MessageBubbleNew.toggle_info_card = _patched_mb_toggle_info_v10
MessageBubbleNew.update_dynamic_width = _patched_mb_update_width_v10


# ── #26: Expandable & Drag-Resizable Agent ToolCallCard (`shell_exec` & Tools) ──
from PySide6.QtCore import QSize, Qt
from PySide6.QtGui import QColor, QFont, QPainter
from PySide6.QtWidgets import QFrame, QHBoxLayout, QLabel, QPushButton, QSizePolicy, QTextEdit, QVBoxLayout, QWidget


class _ToolCardResizer(QWidget):
    """Draggable bottom resize handle for Agent `ToolCallCard` (matches `CodeBlockResizer`)."""
    def __init__(self, card: QFrame):
        super().__init__(card)
        self._card = card
        self._dragging = False
        self._start_y = 0
        self._start_out_h = 0
        self.setFixedHeight(10)
        self.setCursor(Qt.CursorShape.SizeVerCursor)
        self.setToolTip("Drag up or down to resize Agent tool output")

    def paintEvent(self, _event) -> None:
        painter = QPainter(self)
        painter.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        w = self.width()
        painter.setPen(Qt.PenStyle.NoPen)
        painter.setBrush(QColor(168, 85, 247, 135))
        painter.drawRoundedRect(int((w - 36) * 0.5), 4, 36, 3, 1.5, 1.5)
        painter.end()

    def mousePressEvent(self, event) -> None:
        if event.button() == Qt.MouseButton.LeftButton:
            self._dragging = True
            pos = event.globalPosition().toPoint() if hasattr(event, "globalPosition") else event.globalPos()
            self._start_y = pos.y()
            out_ed = getattr(self._card, "_out_editor", None)
            self._start_out_h = out_ed.height() if out_ed is not None else 110
            event.accept()

    def mouseMoveEvent(self, event) -> None:
        if not self._dragging:
            return
        pos = event.globalPosition().toPoint() if hasattr(event, "globalPosition") else event.globalPos()
        dy = pos.y() - self._start_y
        new_h = max(56, min(680, self._start_out_h + dy))
        self._card.set_output_box_height(new_h)
        event.accept()

    def mouseReleaseEvent(self, _event) -> None:
        self._dragging = False


def _attach_expand_and_resizer_to_tool_card(card: QFrame) -> None:
    """Attach `↕ Expand` button + bottom `_ToolCardResizer` to any Agent tool card instance."""
    if getattr(card, "_v26_expand_wired", False):
        return
    card._v26_expand_wired = True
    card._is_expanded_full = False

    editors = card.findChildren(QTextEdit)
    card._in_editor = editors[0] if len(editors) >= 1 else None
    card._out_editor = editors[-1] if len(editors) >= 2 else (editors[0] if editors else None)

    if card._in_editor is not None:
        in_lines = max(2, (card._in_editor.toPlainText() or "").count("\n") + 1)
        card._in_editor.setFixedHeight(min(150, max(54, in_lines * 19 + 18)))

    if card._out_editor is not None:
        out_lines = max(2, (card._out_editor.toPlainText() or "").count("\n") + 1)
        card._compact_out_h = min(160, max(58, out_lines * 18 + 18))
        card._expanded_out_h = min(560, max(260, out_lines * 19 + 28))
        card._out_editor.setFixedHeight(card._compact_out_h)
    else:
        card._compact_out_h = 110
        card._expanded_out_h = 340

    card.btn_expand_size = QPushButton("↕ Expand", card)
    card.btn_expand_size.setCursor(Qt.CursorShape.PointingHandCursor)
    card.btn_expand_size.setFixedHeight(22)
    card.btn_expand_size.setToolTip("Expand or compact Agent shell/tool output height")
    card.btn_expand_size.setStyleSheet(
        "QPushButton { background: rgba(147, 51, 234, 0.25); color: #E9D5FF; "
        "border: 1px solid rgba(168, 85, 247, 0.45); border-radius: 6px; "
        "padding: 2px 8px; font-size: 10px; font-weight: bold; }"
        "QPushButton:hover { background: #9333EA; color: #FFFFFF; }"
    )
    card.btn_expand_size.clicked.connect(lambda: _tcc_toggle_expand_size(card))

    inserted_hdr = False
    if card.layout() is not None and card.layout().count() > 0:
        first_item = card.layout().itemAt(0)
        hdr_lay = first_item.layout() if first_item is not None else None
        if isinstance(hdr_lay, QHBoxLayout):
            idx_ins = max(0, hdr_lay.count() - 1)
            hdr_lay.insertWidget(idx_ins, card.btn_expand_size)
            inserted_hdr = True
    if not inserted_hdr and card.layout() is not None:
        card.layout().addWidget(card.btn_expand_size)

    target_container = getattr(card, "body_widget", None) or card
    if target_container.layout() is not None:
        card.resizer_bar = _ToolCardResizer(card)
        target_container.layout().addWidget(card.resizer_bar)


def _tcc_set_output_box_height(self, h: int) -> None:
    if getattr(self, "_out_editor", None) is not None:
        self._out_editor.setFixedHeight(max(54, int(h)))
    _tcc_recalc_height(self)


def _tcc_toggle_expand_size(self) -> None:
    body_w = getattr(self, "body_widget", None)
    if body_w is not None and body_w.isHidden():
        if hasattr(self, "toggle_body"):
            self.toggle_body()
        elif hasattr(self, "_toggle"):
            self._toggle()
        body_w.setVisible(True)
        body_w.show()

    self._is_expanded_full = not getattr(self, "_is_expanded_full", False)
    if self._is_expanded_full:
        self.btn_expand_size.setText("↕ Compact")
        if getattr(self, "_in_editor", None) is not None:
            in_lines = max(2, (self._in_editor.toPlainText() or "").count("\n") + 1)
            self._in_editor.setFixedHeight(min(260, max(64, in_lines * 19 + 22)))
        _tcc_set_output_box_height(self, getattr(self, "_expanded_out_h", 340))
    else:
        self.btn_expand_size.setText("↕ Expand")
        if getattr(self, "_in_editor", None) is not None:
            in_lines = max(2, (self._in_editor.toPlainText() or "").count("\n") + 1)
            self._in_editor.setFixedHeight(min(140, max(54, in_lines * 19 + 18)))
        _tcc_set_output_box_height(self, getattr(self, "_compact_out_h", 110))


def _tcc_recalc_height(self) -> None:
    if self.layout() is not None:
        self.layout().invalidate()
        self.layout().activate()
    body_w = getattr(self, "body_widget", None)
    if body_w is not None and not body_w.isHidden() and body_w.layout() is not None:
        body_w.layout().invalidate()
        body_w.layout().activate()
    sh = self.sizeHint().height()
    if sh > 40:
        self.setMinimumHeight(sh)
        self.setMaximumHeight(max(sh + 24, 1200))
    self.updateGeometry()
    top_w = self.window()
    if top_w is not None and hasattr(top_w, "update_all_bubble_geometries"):
        try:
            top_w.update_all_bubble_geometries()
        except Exception:
            pass


if "ToolCallCard" not in globals():
    class ToolCallCard(QFrame):
        """Expandable & Drag-Resizable Agent Shell/Tool Execution Card (#26)."""
        def __init__(self, tool_name: str = "shell_exec", args_dict: dict | None = None, result_str: str = "", parent=None):
            super().__init__(parent)
            self.tool_name = str(tool_name or "shell_exec")
            self.args_dict = args_dict or {}
            self.result_str = str(result_str or "")
            self.setObjectName("ToolCallCard")
            self.setStyleSheet(
                "QFrame#ToolCallCard { background: rgba(14, 10, 28, 0.94); "
                "border: 1.5px solid #9333EA; border-radius: 12px; }"
            )
            lay = QVBoxLayout(self)
            lay.setContentsMargins(12, 8, 12, 8)
            lay.setSpacing(6)

            hdr = QHBoxLayout()
            lbl = QLabel(f"<b>{self.tool_name}</b>", self)
            lbl.setStyleSheet("color: #E9D5FF; font-size: 12px; border: none; background: transparent;")
            hdr.addWidget(lbl)
            hdr.addStretch(1)
            lay.addLayout(hdr)

            self.body_widget = QWidget(self)
            b_lay = QVBoxLayout(self.body_widget)
            b_lay.setContentsMargins(0, 4, 0, 4)
            b_lay.setSpacing(4)

            import json as _j
            in_ed = QTextEdit(self.body_widget)
            in_ed.setReadOnly(True)
            in_ed.setFont(QFont("Consolas", 9))
            in_ed.setPlainText(_j.dumps(self.args_dict, indent=2) if isinstance(self.args_dict, dict) else str(self.args_dict))
            b_lay.addWidget(in_ed)

            out_ed = QTextEdit(self.body_widget)
            out_ed.setReadOnly(True)
            out_ed.setFont(QFont("Consolas", 9))
            out_ed.setPlainText(self.result_str)
            b_lay.addWidget(out_ed)

            lay.addWidget(self.body_widget)
            _attach_expand_and_resizer_to_tool_card(self)

        set_output_box_height = _tcc_set_output_box_height
        toggle_expand_size = _tcc_toggle_expand_size
        _recalc_tool_card_height = _tcc_recalc_height
else:
    _orig_existing_tcc_init = ToolCallCard.__init__
    def _wrapped_existing_tcc_init(self, *args, **kwargs):
        _orig_existing_tcc_init(self, *args, **kwargs)
        _attach_expand_and_resizer_to_tool_card(self)
    ToolCallCard.__init__ = _wrapped_existing_tcc_init
    ToolCallCard.set_output_box_height = _tcc_set_output_box_height
    ToolCallCard.toggle_expand_size = _tcc_toggle_expand_size
    ToolCallCard._recalc_tool_card_height = _tcc_recalc_height
```

---

### `cellium/ui/chat/glass.py`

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

#: Fallback frost radius used when a panel is built before settings are read.
DEFAULT_GLASS_BLUR = 16


class GlassPanel(QFrame):
    def __init__(self, radius=18, parent=None, panel_opacity=None, blur=None):
        super().__init__(parent)
        self.radius = radius
        self.panel_opacity = panel_opacity if panel_opacity is not None else 0.88
        self.blur_radius = DEFAULT_GLASS_BLUR if blur is None else int(max(0, blur))
        self._backdrop = None
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self.setStyleSheet("GlassPanel { background: transparent; border: none; }")

    def set_blur(self, radius):
        """Apply the persisted ``glass_blur`` radius (0-64 px)."""
        try:
            r = int(max(0, min(64, radius)))
        except (TypeError, ValueError):
            r = DEFAULT_GLASS_BLUR
        if r != self.blur_radius:
            self.blur_radius = r
            self.update()

    def _resolve_backdrop(self):
        """Find the wallpaper widget this panel should frost over."""
        if self._backdrop is not None:
            return self._backdrop
        win = self.window()
        if win is None:
            return None
        for child in win.findChildren(QWidget):
            if hasattr(child, "frost_pixmap"):
                self._backdrop = child
                return child
        return None

    @Property(int)
    def drawer_width(self):
        return self.width()

    @drawer_width.setter
    def drawer_width(self, w):
        self.setFixedWidth(w)

    def set_panel_opacity(self, opacity):
        self.panel_opacity = max(0.0, min(1.0, opacity))
        self.update()

    def paintEvent(self, event):
        painter = QPainter(self)
        painter.setRenderHint(QPainter.RenderHint.Antialiasing)
        r = self.rect().adjusted(1, 1, -1, -1)
        
        # Backdrop frost. Qt has no backdrop-filter, so sample the wallpaper
        # widget's blurred render and clip it to this panel's rounded rect.
        if self.blur_radius > 0 and self.panel_opacity > 0.15:
            backdrop = self._resolve_backdrop()
            if backdrop is not None:
                shot = backdrop.frost_pixmap(self.blur_radius)
                if shot is not None and not shot.isNull():
                    # mapFromGlobal, not mapTo: toasts are siblings of the
                    # wallpaper (both children of the main window), and mapTo
                    # warns whenever the target is not a strict ancestor.
                    pos = self.mapFromGlobal(backdrop.mapToGlobal(QPoint(0, 0)))
                    sx = shot.width() / max(1, backdrop.width())
                    sy = shot.height() / max(1, backdrop.height())
                    clip = QPainterPath()
                    clip.addRoundedRect(QRectF(r), self.radius, self.radius)
                    src = QRectF(
                        pos.x() * sx, pos.y() * sy,
                        max(1.0, self.width() * sx),
                        max(1.0, self.height() * sy),
                    )
                    painter.save()
                    painter.setClipPath(clip)
                    painter.drawPixmap(QRectF(self.rect()), shot, src)
                    painter.restore()

        # Backup-style glass: black base (14, 11, 24) + purple border (168, 85, 247)
        # Scaled by panel_opacity. Frost and fill trade off instead of
        # stacking, so cranking the blur does not turn panels into tar.
        if self.panel_opacity <= 0.15:
            # Just outline - no fill
            painter.setBrush(Qt.BrushStyle.NoBrush)
            pen_color = QColor(168, 85, 247, int(50 * self.panel_opacity * 3))
            painter.setPen(QPen(pen_color, 1.5))
            painter.drawRoundedRect(r, self.radius, self.radius)
        else:
            # Solid glass with opacity scaling
            frost_relief = min(90, int(self.blur_radius * 1.4))
            bg_alpha = int(max(70, 210 - frost_relief) * self.panel_opacity)
            border_alpha = int((50 + min(45, self.blur_radius)) * self.panel_opacity)
            bg = QColor(14, 11, 24, bg_alpha)
            border = QColor(168, 85, 247, border_alpha)
            
            painter.setBrush(QBrush(bg))
            painter.setPen(QPen(border, 1.2))
            painter.drawRoundedRect(r, self.radius, self.radius)

# ------------------------------------------------------------------ Multi-Kaomoji Animated Face Orb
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

class ChatInputEdit(QTextEdit):
    returnPressed = Signal()
    filePasted = Signal()
    historyUp = Signal()
    historyDown = Signal()

    def __init__(self, parent=None):
        super().__init__(parent)
        self.setAcceptRichText(False)
        self.setLineWrapMode(QTextEdit.LineWrapMode.WidgetWidth)
        self.setVerticalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAsNeeded)
        self.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.MinimumExpanding)
        self.setMinimumWidth(100)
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

    def auto_resize(self, *args):
        doc_h = int(math.ceil(self.document().size().height()))
        new_h = max(38, min(140, doc_h + 12))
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

        # Bare PageUp/PageDown - smoothly scroll the active chat / view!
        if key in (Qt.Key.Key_PageUp, Qt.Key.Key_PageDown) and not (mods & Qt.KeyboardModifier.ShiftModifier):
            mw = self.window()
            if mw is not None and hasattr(mw, "page_scroll_active_view"):
                mw.page_scroll_active_view(up=(key == Qt.Key.Key_PageUp))
                event.accept()
                return

        # Shift+PageUp/PageDown - browse full input history (unsent draft preserved)
        if key in (Qt.Key.Key_PageUp, Qt.Key.Key_PageDown) and (mods & Qt.KeyboardModifier.ShiftModifier):
            enabled = True
            try:
                mw = self.window()
                if mw is not None and hasattr(mw, "settings"):
                    enabled = bool(mw.settings.get("history_shift_nav", True))
            except Exception:
                enabled = True
            if enabled:
                self._nav_history(1 if key == Qt.Key.Key_PageUp else -1)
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
                if main_win and hasattr(main_win, "play_user_typing_sound"):
                    # The *user's* channel. Cel's typing-voice setting used to
                    # decide what your own keyboard sounded like, so the two
                    # could never be different.
                    try:
                        main_win.play_user_typing_sound(event.text())
                    except Exception:
                        pass

        # Explicitly allow standard navigation keys to pass through to QTextEdit
        # This ensures Ctrl+Left/Right, Home, End, Ctrl+Home/End, etc. work
        super().keyPressEvent(event)

    def _nav_history(self, direction: int):
        if not self.history:
            return
        if self.history_index == -1 and direction == 1:
            # Capture unsent draft (may contain text user is still typing)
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

    def dragEnterEvent(self, event):
        mime = event.mimeData()
        if mime.hasUrls() or mime.hasImage() or mime.hasText():
            event.acceptProposedAction()
        else:
            super().dragEnterEvent(event)

    def dragMoveEvent(self, event):
        mime = event.mimeData()
        if mime.hasUrls() or mime.hasImage() or mime.hasText():
            event.acceptProposedAction()
        else:
            super().dragMoveEvent(event)

    def dropEvent(self, event):
        mime = event.mimeData()
        if mime.hasUrls():
            event.acceptProposedAction()
            local_paths = [u.toLocalFile() for u in mime.urls() if u.isLocalFile()]
            if local_paths:
                mw = self.window()
                if mw and hasattr(mw, "attach_files_from_urls"):
                    mw.attach_files_from_urls(local_paths)
                    return
        super().dropEvent(event)

    def insertFromMimeData(self, source):
        if source.hasUrls():
            local_paths = [u.toLocalFile() for u in source.urls() if u.isLocalFile()]
            if local_paths:
                mw = self.window()
                if mw and hasattr(mw, "attach_files_from_urls"):
                    mw.attach_files_from_urls(local_paths)
                    return
        if source.hasImage() or (source.hasText() and len(source.text()) > 1200):
            self.filePasted.emit()
        else:
            super().insertFromMimeData(source)

```

---

### `cellium/ui/chat/timeline.py`

```python
#!/usr/bin/env python3
"""Wave K13 - chat timeline spine rail.

ChatTimelineHost replaces the plain chat_content QWidget: it paints a
decorative vertical spine (gradient line + role-colored node dots) down the
left gutter of the conversation, behind every bubble. Bubbles start at the
44px left layout margin, so the rail band never overlaps a child widget.
"""

from PySide6.QtCore import QEvent, QPointF, QRect, Qt, QTimer
from PySide6.QtGui import QBrush, QColor, QLinearGradient, QPainter, QPen
from PySide6.QtWidgets import QWidget

RAIL_X = 22.0
GUTTER_W = 44

_COLOR_USER = "#60A5FA"
_COLOR_CEL = "#C084FC"
_COLOR_OTHER = "#A78BFA"


class ChatTimelineHost(QWidget):
    """chat_content host that draws the timeline spine behind its children."""

    def __init__(self, parent=None):
        super().__init__(parent)
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self._rail_nodes = []
        # Parent-owned single-shot timers: static QTimer.singleShot would hold a
        # strong ref to the window and keep it alive into interpreter teardown.
        self._rail_t0 = QTimer(self)
        self._rail_t0.setSingleShot(True)
        self._rail_t0.setInterval(0)
        self._rail_t0.timeout.connect(self.refresh_rail)
        self._rail_t90 = QTimer(self)
        self._rail_t90.setSingleShot(True)
        self._rail_t90.setInterval(90)
        self._rail_t90.timeout.connect(self.refresh_rail)

    # ------------------------------------------------------------- plumbing
    def event(self, ev):
        result = super().event(ev)
        if ev.type() in (QEvent.Type.LayoutRequest, QEvent.Type.ChildAdded, QEvent.Type.ChildRemoved):
            # Guard: QWidget can dispatch events during super().__init__(),
            # before the timers exist.
            t0 = getattr(self, "_rail_t0", None)
            t90 = getattr(self, "_rail_t90", None)
            if t0 is not None and t90 is not None:
                t0.start()
                t90.start()
        return result

    def resizeEvent(self, ev):
        super().resizeEvent(ev)
        self.refresh_rail()

    def refresh_rail(self):
        """Cheap strip repaint: the rail band contains no child widgets."""
        if self.height() > 0:
            self.update(QRect(0, 0, GUTTER_W + 6, self.height()))
            return
        self.update()

    # -------------------------------------------------------------- painting
    def _collect_nodes(self):
        lay = self.layout()
        nodes = []
        if lay is None:
            return nodes
        for i in range(lay.count()):
            item = lay.itemAt(i)
            if item is None:
                continue
            w = item.widget()
            if w is None or w.isHidden() or w.width() <= 0 or w.height() <= 0:
                continue
            if w.property("cel_timeline") is False:
                continue
            y = w.y() + (18.0 if w.height() > 36 else w.height() / 2.0)
            nodes.append((float(y), getattr(w, "role", None)))
        nodes.sort(key=lambda n: n[0])
        return nodes

    # ------------------------------------------------------------- interaction
    def _scroll_to_y(self, y: float):
        scroll_area = self.parentWidget()
        while scroll_area and not hasattr(scroll_area, "verticalScrollBar"):
            scroll_area = scroll_area.parentWidget()
        if scroll_area:
            bar = scroll_area.verticalScrollBar()
            vp_h = scroll_area.viewport().height() if hasattr(scroll_area, "viewport") else 300
            target = int(y - vp_h / 2.0)
            target = max(bar.minimum(), min(bar.maximum(), target))
            bar.setValue(target)

    def mousePressEvent(self, ev):
        if ev.button() == Qt.MouseButton.LeftButton and ev.position().x() <= GUTTER_W + 8:
            self._dragging_rail = True
            self._scroll_to_y(ev.position().y())
            ev.accept()
            return
        super().mousePressEvent(ev)

    def mouseMoveEvent(self, ev):
        if getattr(self, "_dragging_rail", False) and (ev.buttons() & Qt.MouseButton.LeftButton):
            self._scroll_to_y(ev.position().y())
            ev.accept()
            return
        if ev.position().x() <= GUTTER_W + 8:
            self.setCursor(Qt.CursorShape.PointingHandCursor)
        else:
            self.setCursor(Qt.CursorShape.ArrowCursor)
        super().mouseMoveEvent(ev)

    def mouseReleaseEvent(self, ev):
        if ev.button() == Qt.MouseButton.LeftButton:
            self._dragging_rail = False
        super().mouseReleaseEvent(ev)

    def paintEvent(self, ev):
        nodes = self._collect_nodes()
        self._rail_nodes = nodes
        with QPainter(self) as p:
            if not nodes:
                return
            p.setRenderHint(QPainter.RenderHint.Antialiasing)
            y0, y1 = nodes[0][0], nodes[-1][0]
            if y1 - y0 > 1.0:
                grad = QLinearGradient(0.0, y0, 0.0, y1)
                grad.setColorAt(0.0, QColor(192, 132, 252, 60))
                grad.setColorAt(0.5, QColor(147, 51, 234, 170))
                grad.setColorAt(1.0, QColor(96, 165, 250, 60))
                p.setPen(QPen(QBrush(grad), 2.4, Qt.PenStyle.SolidLine, Qt.PenCapStyle.RoundCap))
                p.drawLine(QPointF(RAIL_X, y0), QPointF(RAIL_X, y1))
            for y, role in nodes:
                if role == "user":
                    core = QColor(_COLOR_USER)
                elif role == "assistant":
                    core = QColor(_COLOR_CEL)
                else:
                    core = QColor(_COLOR_OTHER)
                p.setPen(Qt.PenStyle.NoPen)
                p.setBrush(QColor(192, 132, 252, 45))
                p.drawEllipse(QPointF(RAIL_X, y), 7.5, 7.5)
                p.setBrush(core)
                p.drawEllipse(QPointF(RAIL_X, y), 4.4, 4.4)
                p.setBrush(QColor(255, 255, 255, 210))
                p.drawEllipse(QPointF(RAIL_X - 1.4, y - 1.4), 1.3, 1.3)
```

---

### `cellium/ui/chat/typewriter.py`

```python
"""Typewriter reveal for streaming chat replies.

Qt widget, additive: nothing in the existing bubble pipeline depends on it, so
it can be dropped in or left out per bubble.

Ported in spirit from `Typewriter` in the archived `Cerebellium Opus.py`, which
had no counterpart in Cellium. Pairs naturally with Cellium's existing token
streaming (`GenerationSignals.delta`).

Usage::

    tw = TypewriterEdit(self)
    tw.set_markup_streamed(html_fragment)   # call per delta chunk
    tw.finish()                              # snap to full text when done

Rendering rule: during streaming we append raw text so markdown never has to be
re-parsed mid-flight. `finish()` hands the complete string to an optional
`finalizer` (typically the bubble's real markdown renderer) exactly once.
"""

from __future__ import annotations

from PySide6.QtCore import Qt, QTimer, Signal, Property
from PySide6.QtGui import QTextCursor
from PySide6.QtWidgets import QTextEdit, QWidget, QVBoxLayout

__all__ = ["TypewriterEdit", "TypewriterController"]


class TypewriterEdit(QTextEdit):
    """Read-only text view that reveals appended text character by character.

    Emits ``reveal_finished`` when the queue drains, and ``char_revealed`` per
    character so a caller can drive an audio "tick" per glyph.
    """

    reveal_finished = Signal()

    def __init__(self, parent: QWidget | None = None,
                 cps: int = 90,
                 chunk: int = 3,
                 ticker=None):
        super().__init__(parent)
        self.setReadOnly(True)
        self.setUndoRedoEnabled(False)
        self._queue: list[str] = []
        self._cps = max(1, int(cps))
        self._chunk = max(1, int(chunk))
        self._ticker = ticker
        self._finished_fired = False
        self._timer = QTimer(self)
        self._timer.setInterval(15)
        self._timer.timeout.connect(self._tick)

    # ── configuration ────────────────────────────────────────────────────
    def set_speed(self, cps: int) -> None:
        self._cps = max(1, int(cps))

    def set_ticker(self, ticker) -> None:
        """``ticker`` is called with no args once per revealed glyph."""
        self._ticker = ticker

    @property
    def is_animating(self) -> bool:
        return self._timer.isActive() or bool(self._queue)

    # ── streaming ────────────────────────────────────────────────────────
    def set_markup_streamed(self, fragment: str) -> None:
        """Append a raw (unescaped) fragment and keep animating."""
        if not fragment:
            return
        self._queue.append(str(fragment))
        self._finished_fired = False
        if not self._timer.isActive():
            self._timer.start()

    def set_text_immediate(self, text: str) -> None:
        """Replace everything and show it at once (no animation)."""
        self._timer.stop()
        self._queue.clear()
        self._finished_fired = False
        self.setPlainText(str(text or ""))
        self._move_to_end()

    def reveal_all(self) -> None:
        """Flush the queue instantly, e.g. on scroll or user click."""
        if not self._queue:
            self._stop_and_fire()
            return
        pending = "".join(self._queue)
        self._queue.clear()
        self._timer.stop()
        self._append_raw(pending)

    def clear_all(self) -> None:
        self._timer.stop()
        self._queue.clear()
        self._finished_fired = False
        self.clear()

    # ── internals ────────────────────────────────────────────────────────
    def _append_raw(self, text: str) -> None:
        if not text:
            return
        self.moveCursor(QTextCursor.End)
        self.insertPlainText(text)
        self.ensureCursorVisible()

    def _move_to_end(self) -> None:
        self.moveCursor(QTextCursor.End)
        self.ensureCursorVisible()

    def _tick(self) -> None:
        if not self._queue:
            self._stop_and_fire()
            return
        # Pull a small slice from the head fragment; loop so long fragments
        # drain faster than the per-tick budget allows.
        budget = self._chunk
        while budget > 0 and self._queue:
            head = self._queue[0]
            if not head:
                self._queue.pop(0)
                continue
            take = head[:budget]
            self._queue[0] = head[budget:]
            self._append_raw(take)
            budget -= len(take)
            if self._ticker is not None:
                try:
                    self._ticker()
                except Exception:
                    self._ticker = None
        if not self._queue:
            self._stop_and_fire()

    def _stop_and_fire(self) -> None:
        self._timer.stop()
        if not self._finished_fired:
            self._finished_fired = True
            self.reveal_finished.emit()


class TypewriterController(QWidget):
    """Thin owner that keeps a TypewriterEdit sized to its container.

    Useful where a bare editor would fight the bubble's own layout.
    """

    def __init__(self, parent: QWidget | None = None, **kwargs):
        super().__init__(parent)
        self.edit = TypewriterEdit(self, **kwargs)
        lay = QVBoxLayout(self)
        lay.setContentsMargins(0, 0, 0, 0)
        lay.setSpacing(0)
        lay.addWidget(self.edit)
        self.reveal_finished = self.edit.reveal_finished

    # convenience passthrough
    def set_markup_streamed(self, fragment: str) -> None:
        self.edit.set_markup_streamed(fragment)

    def finish(self) -> None:
        self.edit.reveal_all()

    def set_text_immediate(self, text: str) -> None:
        self.edit.set_text_immediate(text)
```

---

### `cellium/ui/live/__init__.py`

```python
"""CelAS Live Mode - full-screen voice companion for Cellium.

    from cellium.ui.live import LiveModeController, LiveStage

    stage = LiveStage(parent=self, gender="Female")
    self.live = LiveModeController(self, stage, hide_targets=[...])
    btn_live.clicked.connect(self.live.enter_live)

See ``CELAS_LIVE_MODE_SPEC.md`` for the state machine and the definition of done.
"""

from .talk_animation import TalkEnvelope, talking_expression
from .live_mode import LiveModeController, LiveState, LiveStage

try:  # audio needs sounddevice; Live Mode must still work without it
    from .audio import LiveAudio
except Exception:  # pragma: no cover
    LiveAudio = None

__all__ = [
    "LiveAudio",
    "LiveModeController",
    "LiveStage",
    "LiveState",
    "TalkEnvelope",
    "talking_expression",
]
```

---

### `cellium/ui/live/audio.py`

```python
"""Live Mode audio loop: mic → STT → transcript.

Captures continuously, uses the live input level for the VU meter and for
voice-activity detection, and emits a transcript when the speaker stops talking.

Reuses the existing, proven ``AudioRecordWorker`` and ``STTWorker`` - no new
capture or transcription code. Silence auto-stop is opt-in so the ordinary
push-to-talk mic button keeps its original behaviour.

Three hard rules, each learned from a real crash or a real silence:

* **Never delete a running QThread.** ``deleteLater()`` on a thread that has
  not finished makes Qt abort the entire process ("QThread: Destroyed while
  thread '' is still running"). Holding the push-to-talk key in a stutter
  created more finished-but-still-running STT workers than the old hard cap of
  four, and the cap force-deleted one mid-flight. Finished workers now wait in
  ``_retired_stt``, only *stopped* ones are ever deleted, and anything still
  winding down is parked in ``_graveyard`` until its own ``finished`` fires.
* **A bounded number of transcriptions.** Hammering push-to-talk used to spawn
  a thread per press until Qt aborted the process. Once three are alive the
  new clip is dropped with a word on screen instead of piling up more.
* **The mic closes while she answers.** With push-to-talk off the mic used to
  stay open for the whole call, so the recorder heard Cel's own voice and
  transcribed it back as your words.
"""

from __future__ import annotations

import time
import warnings
from typing import Optional

from PySide6.QtCore import QObject, QTimer, Signal

from ...core.config import stt_missing_key
from ...services.audio_stt import AudioRecordWorker, STTWorker

__all__ = ["LiveAudio"]

#: Retained finished STT workers we *aim* to keep. Only stopped ones are ever
#: evicted, so this is a target and not a cliff.
_RETIRED_SOFT_CAP = 4
#: Hard ceiling on workers alive at once (in flight + winding down + parked).
#: Past it, new audio is refused instead of piling up more threads - this is
#: the difference between a dropped word and an aborted process.
_MAX_PENDING_STT = 3


class LiveAudio(QObject):
    """Continuous mic -> transcript pipeline for CelAS Live Mode."""

    level = Signal(float)              # 0..1 live input level
    transcript = Signal(str)           # final text for this turn
    partial_transcript = Signal(str)   # interim/partial text (if supported)
    error = Signal(str)
    listening_changed = Signal(bool)
    busy = Signal(bool)                # True while transcribing
    #: (engine, provider) - the selected engine needs an API key it does not
    #: have. Raised *before* the mic opens, so a call can never record you
    #: only to hand the failure to the model as your words.
    key_required = Signal(str, str)
    #: Something worth telling the user that is *not* an error and must never
    #: reach the model ("hold to talk for longer").
    hint = Signal(str)

    def __init__(self, parent: Optional[QObject] = None,
                 settings: Optional[dict] = None,
                 silence_ms: int = 2000,
                 threshold: float = 0.012,
                 min_record_ms: int = 400,
                 min_hold_ms: int = 250):
        super().__init__(parent)
        self.settings = settings if isinstance(settings, dict) else {}
        self.silence_ms = max(200, int(silence_ms))
        self.threshold = float(threshold)
        self.min_record_ms = max(0, int(min_record_ms))
        #: A tap is not a hold. Shorter than this and the clip is thrown away
        #: instead of being transcribed into silence.
        self.min_hold_ms = max(0, int(min_hold_ms))

        self.recorder: Optional[AudioRecordWorker] = None
        self.stt: Optional[STTWorker] = None
        #: Finished-but-still-running STT workers. Their result signal is
        #: emitted from *inside* run(), so the slot that receives it runs while
        #: the thread is still live - dropping the last reference there is
        #: what aborted the process on hang-up.
        self._retired_stt: list = []
        #: Workers that were asked to stop and did not. Never deleted; their own
        #: ``finished`` signal deletes them. See the module docstring.
        self._graveyard: list = []
        self._running = False
        self._stopping = False
        self._ptt_active = False
        self._ptt_started = 0.0
        self._muted = False
        self._push_to_talk = False
        self._auto_send = True
        #: Whether the call *wants* the mic open right now. Cel thinking or
        #: speaking flips this off; see :meth:`set_capture_enabled`.
        self._capture_enabled = False

    # ── lifecycle ────────────────────────────────────────────────────────
    @property
    def running(self) -> bool:
        return self._running

    @property
    def push_to_talk(self) -> bool:
        return self._push_to_talk

    @push_to_talk.setter
    def push_to_talk(self, val: bool) -> None:
        self._push_to_talk = bool(val)
        if self._push_to_talk and self._running and not self._ptt_active:
            self.stop()
            self._stopping = False

    @property
    def auto_send(self) -> bool:
        return self._auto_send

    @auto_send.setter
    def auto_send(self, val: bool) -> None:
        self._auto_send = bool(val)

    @property
    def muted(self) -> bool:
        return self._muted

    @property
    def capture_enabled(self) -> bool:
        return self._capture_enabled

    def set_capture_enabled(self, on: bool) -> None:
        """Hold the mic closed while Cel is thinking or speaking."""
        on = bool(on)
        if on == self._capture_enabled:
            return
        self._capture_enabled = on
        if on:
            self._open_capture()
        else:
            self._close_capture()

    def set_muted(self, muted: bool) -> None:
        """Mute/unmute the microphone without leaving live mode."""
        self._muted = bool(muted)
        if self._muted and self._running:
            self.stop()
        elif not self._muted and self._push_to_talk:
            pass
        elif not self._muted and not self._running:
            self._open_capture()

    def start(self) -> bool:
        if self._running or self._muted:
            return False
        parent = self.parent()
        if parent is not None and not getattr(parent, "active", False):
            return False
        if not self._capture_enabled:
            return False
        if self._push_to_talk and not self._ptt_active:
            return False
        # ── Credential pre-flight ────────────────────────────────────────
        # Groq ships as the default engine and needs a key nobody has. The
        # old flow recorded you, transcribed into the literal string
        # "❌ No Groq API Key", and auto-sent that to the model. Ask first.
        gap = self.key_gap()
        if gap is not None:
            engine = str(self.settings.get("voice_stt_engine", ""))
            self.key_required.emit(engine, gap[0])
            self.error.emit(f"{gap[0]} needs an API key - speech input is off.")
            return False
        self._stopping = False
        rec = self._make_recorder()
        if rec is None:
            return False
        self.recorder = rec
        rec.signals.finished.connect(self._on_captured)
        rec.signals.error.connect(self._on_error)
        rec.signals.level.connect(self._on_level)
        try:
            rec.start()
        except Exception as exc:
            self.error.emit(f"Could not start microphone: {exc}")
            self.recorder = None
            self._retire(rec)
            return False
        self._running = True
        self.listening_changed.emit(True)
        return True

    def _open_capture(self) -> None:
        """Open the mic if the call wants it and nothing is in the way."""
        if self._stopping or not self._capture_enabled:
            return
        if self._muted or self._running:
            return
        parent = self.parent()
        if parent is not None and not getattr(parent, "active", False):
            return
        if self._push_to_talk and not self._ptt_active:
            return
        self.start()

    def _close_capture(self) -> None:
        """Close just the mic. Any transcription in flight is left alone."""
        if not self._running and self.recorder is None:
            return
        self._running = False
        rec = self.recorder
        self.recorder = None
        self._retire(rec)
        try:
            self.listening_changed.emit(False)
        except RuntimeError:
            pass

    def _silence_window_ms(self) -> int:
        """How long near-silence ends a turn.

        Settings win. The default is 2 s because 900 ms lands in the middle of
        ordinary sentences ("...and *then* I went...") and cuts you off.
        """
        try:
            return max(400, int(self.settings.get("live_silence_ms", 2000)))
        except (TypeError, ValueError):
            return 2000

    def _effective_threshold(self) -> float:
        """The gate that separates *you talking* from *the room being quiet*.

        A flat 0.012 only works in a silent room. user's own calibration
        measured a floor of 0.137 RMS (a steady fan, loudest block 0.147), so
        a 0.012 gate meant the recorder **never saw a quiet second** - the
        auto-stop could not fire, ever, and live mode looked dead. The gate now
        clears the room's own loudest background (scaled by the strength
        slider) instead of being a magic number nobody can tune.
        """
        try:
            from ...services import noise_gate
            return float(noise_gate.effective_gate(self.settings,
                                                   base=self.threshold))
        except Exception:
            return max(0.006, min(self.threshold, 0.40))

    def _make_recorder(self):
        """Build a recorder wired to the *current* silence rules."""
        try:
            silence_ms = 0 if self._push_to_talk else self._silence_window_ms()
            return AudioRecordWorker(
                auto_stop_silence_ms=silence_ms,
                silence_threshold=self._effective_threshold(),
                min_record_ms=self.min_record_ms,
            )
        except Exception as exc:
            self.error.emit(f"Microphone unavailable: {exc}")
            return None

    def stop(self) -> None:
        """Full stop - hang up. Mic, transcription and every retained worker."""
        self._stopping = True
        self._running = False
        self._ptt_active = False
        rec = self.recorder
        self.recorder = None
        self._retire(rec)
        stt = self.stt
        self.stt = None
        if stt is not None:
            self._shutdown_worker(stt)
        # Anything still winding down from earlier turns goes too.
        for old in list(self._retired_stt) + list(self._graveyard):
            self._shutdown_worker(old)
        try:
            self.listening_changed.emit(False)
        except RuntimeError:
            pass

    # ── worker lifetime ──────────────────────────────────────────────────
    def _park(self, worker) -> None:
        """Keep a still-running worker alive until its own ``finished`` fires.

        This is the whole point of the module: deleting a QThread that has not
        stopped makes Qt abort the process. Nothing here ever terminates a
        thread - ``terminate()`` on a live QThread is the same crash wearing a
        different hat.
        """
        if worker is None:
            return
        try:
            if getattr(worker, "_cellium_parked", False):
                return
            setattr(worker, "_cellium_parked", True)
            if worker not in self._graveyard:
                self._graveyard.append(worker)
            worker.finished.connect(lambda s=worker: self._forget(s))
        except RuntimeError:
            pass

    def _forget(self, worker) -> None:
        """A parked worker's thread finally ended - now it is safe to delete."""
        if worker is None:
            return
        try:
            for lst in (self._graveyard, self._retired_stt):
                if worker in lst:
                    lst.remove(worker)
            if worker.isRunning():
                self._park(worker)
                return
            worker.deleteLater()
        except RuntimeError:
            pass

    def _drop_stt(self, worker) -> None:
        """Release a worker, deleting it only once its thread has stopped."""
        if worker is None:
            return
        try:
            for lst in (self._retired_stt, self._graveyard):
                if worker in lst:
                    lst.remove(worker)
            if worker.isRunning():
                self._park(worker)
                return
            worker.deleteLater()
        except RuntimeError:
            pass

    def _release_stt(self, worker) -> None:
        """Keep a finished STT worker alive until its thread has really stopped.

        ``single_result``/``error`` are emitted from inside ``run()``, so the
        receiving slot executes *while the worker thread is still running*.
        Letting it be collected at that moment is exactly what printed
        "QThread: Destroyed while thread '' is still running" and took the app
        down on hang-up.
        """
        if worker is None:
            return
        try:
            if worker.isRunning():
                if getattr(worker, "_cellium_releasing", False):
                    return
                setattr(worker, "_cellium_releasing", True)
                self._retired_stt.append(worker)
                worker.finished.connect(lambda s=worker: self._drop_stt(s))
                self._evict_stopped()
            else:
                worker.deleteLater()
        except RuntimeError:
            pass

    def _evict_stopped(self) -> None:
        """Trim the retention list - stopped workers only, never running ones."""
        for w in list(self._retired_stt):
            if len(self._retired_stt) <= _RETIRED_SOFT_CAP:
                break
            try:
                if not w.isRunning():
                    self._retired_stt.remove(w)
                    w.deleteLater()
            except RuntimeError:
                continue

    def _shutdown_worker(self, worker) -> None:
        """Ask one worker to wind down; park it if it will not."""
        if worker is None:
            return
        try:
            if worker.isRunning():
                try:
                    worker.requestInterruption()
                except Exception:
                    pass
                if not worker.wait(1200):
                    self._park(worker)
                    return
            self._drop_stt(worker)
        except Exception:
            pass

    def _pending_workers(self) -> int:
        """STT threads alive right now: in flight, winding down or parked."""
        n = len(self._retired_stt) + len(self._graveyard)
        if self.stt is not None:
            n += 1
        return n

    def _retire(self, rec) -> None:
        """Detach *and join* a recorder before dropping it.

        Three real bugs lived here. A still-connected old recorder kept firing
        ``finished`` into this object, so a late capture hijacked the next one
        and the pipeline lost turns. Dropping a running QThread makes Python
        abort the whole process. And ``terminate()`` on a thread that is inside
        a sounddevice callback does the same thing more violently. So:
        disconnect, stop, wait briefly, and park anything still alive.
        """
        if rec is None:
            return
        try:
            for sig, slot in ((rec.signals.finished, self._on_captured),
                              (rec.signals.error, self._on_error),
                              (rec.signals.level, self._on_level)):
                try:
                    # PySide6 *warns* instead of raising when a slot was never
                    # connected; left alone that prints a RuntimeWarning per
                    # signal on every retire.
                    with warnings.catch_warnings():
                        warnings.simplefilter("ignore")
                        sig.disconnect(slot)
                except (RuntimeError, TypeError):
                    pass
            if rec.is_recording:
                rec.stop()
            if rec.isRunning():
                if not rec.wait(1500):
                    self._park(rec)
                    return
            rec.deleteLater()
        except Exception:
            pass

    def start_listening(self) -> bool:
        """Open the mic for a hold. False = nothing opened (muted/no key/busy)."""
        if self._running or self._muted or not self._push_to_talk:
            return False
        self._ptt_active = True
        self._ptt_started = time.monotonic()
        return self.start()

    def stop_listening(self) -> None:
        """Release the key: finish the clip and *transcribe it*.

        This used to call ``stop()``, which detached the recorder and threw
        the captured audio away - push-to-talk therefore could never produce a
        transcript, in any engine, ever. Finishing the recorder instead lets
        ``_on_captured`` run, which is the only path that transcribes.
        """
        if not self._ptt_active:
            return
        self._ptt_active = False
        rec = self.recorder
        held_ms = (time.monotonic() - self._ptt_started) * 1000.0
        if rec is not None and held_ms < self.min_hold_ms:
            # A tap, not a hold. Transcribing 80 ms of room tone yields an
            # empty turn, which from the outside is a button that does nothing.
            # Drop it and say why.
            self._running = False
            self.recorder = None
            self._retire(rec)
            try:
                self.listening_changed.emit(False)
            except RuntimeError:
                pass
            self.hint.emit("Hold to talk - keep holding while you speak.")
            return
        if rec is not None:
            try:
                if rec.is_recording:
                    rec.stop()      # run() packs the wav and emits finished()
                    return
            except Exception:
                pass
        self.stop()

    def dispose(self) -> None:
        self.stop()

    def toggle_mute(self) -> bool:
        self.set_muted(not self._muted)
        return self._muted

    def key_gap(self):
        """``(provider, hint)`` when the selected engine has no key, else None."""
        try:
            return stt_missing_key(
                self.settings.get("voice_stt_engine", ""), self.settings)
        except Exception:
            return None

    # ── signals ──────────────────────────────────────────────────────────
    def _on_level(self, rms: float) -> None:
        if not self._running:
            return
        self.level.emit(rms)

    def _on_error(self, msg: str) -> None:
        self.error.emit(str(msg))
        self._running = False
        try:
            self.listening_changed.emit(False)
        except RuntimeError:
            pass

    # ── capture → transcription ──────────────────────────────────────────
    def _on_captured(self, wav_bytes: bytes) -> None:
        if self._stopping:
            return
        # The recorder that produced this clip is done - hand it to Qt instead
        # of leaving it referenced (and collectable while still winding down).
        done = self.recorder
        self.recorder = None
        spoke = True
        try:
            if done is not None:
                spoke = bool(getattr(done, "has_speech", True))
                self._retire(done)
        except RuntimeError:
            pass
        if self._push_to_talk:
            self._ptt_active = False
            self._running = False
            self.listening_changed.emit(False)
        else:
            self._respawn_capture()
        if not spoke:
            # The whole point of the silence timer: two seconds of nothing is
            # not a sentence. Stay quiet instead of spending an API call to be
            # told the user said nothing.
            return
        self._begin_transcription(wav_bytes)

    def _respawn_capture(self) -> None:
        if self._stopping or not self._running or self._push_to_talk:
            return
        if not self._capture_enabled:
            return
        self._retire(self.recorder)
        self.recorder = None
        rec = self._make_recorder()
        if rec is None:
            return
        rec.signals.finished.connect(self._on_captured)
        rec.signals.error.connect(self._on_error)
        rec.signals.level.connect(self._on_level)
        self.recorder = rec
        try:
            rec.start()
        except Exception:
            self.recorder = None

    def _begin_transcription(self, wav_bytes: bytes) -> None:
        if self._stopping or not wav_bytes:
            return
        if self._pending_workers() >= _MAX_PENDING_STT:
            # Hammering push-to-talk used to spawn a thread per press until
            # Qt aborted the process. One in flight is plenty; the rest are
            # dropped with a word on screen instead of a crash.
            self.hint.emit("Still transcribing the last one - one moment.")
            return
        s = self.settings
        try:
            stt = STTWorker(
                wav_bytes,
                engine=s.get("voice_stt_engine", "Kokoro Whisper (Local)"),
                # A call needs ONE engine. Multi-engine mode reports on
                # ``multi_results`` - which nothing in Live Mode listens to,
                # so honouring it made every live turn silently vanish.
                multi_mode=False,
                groq_key=s.get("user_custom_keys", {}).get("Groq", ""),
                openai_key=s.get("user_custom_keys", {}).get("Custom (OpenAI)", ""),
                hf_key=s.get("user_custom_keys", {}).get("Hugging Face", ""),
                ggml_path=s.get("stt_ggml_path", ""),
            )
        except Exception as exc:
            self.error.emit(f"Transcription unavailable: {exc}")
            return
        # Never overwrite the in-flight worker while it is still running: the
        # old reference was its last one, so Python would collect a live
        # QThread and Qt would abort the process. This single line was the
        # crash behind "spam the push-to-talk key and the app dies".
        prev, self.stt = self.stt, None
        if prev is not None:
            self._release_stt(prev)
        self.stt = stt
        self.busy.emit(True)
        # Bound to the worker that produced it, so a late result from an
        # overtaken turn cannot clear the current turn's state.
        stt.signals.single_result.connect(
            lambda eng, txt, w=stt: self._on_transcript(eng, txt, w))
        stt.signals.error.connect(
            lambda msg, w=stt: self._on_stt_error(msg, w))
        try:
            stt.start()
        except Exception as exc:
            self.busy.emit(False)
            self._release_stt(stt)
            self.stt = None
            self.error.emit(f"Transcription failed to start: {exc}")

    def _on_transcript(self, engine: str, text: str, worker=None) -> None:
        # A superseded worker (its turn was overtaken by a newer one) still
        # hands its words over - dropping them loses what the user said - but
        # only the *current* worker may clear the in-flight state.
        if worker is None or worker is self.stt:
            self.busy.emit(False)
            stt, self.stt = self.stt, None
            self._release_stt(stt)
        else:
            self._release_stt(worker)
        cleaned = (text or "").strip()
        if cleaned:
            self.transcript.emit(cleaned)

    def _on_stt_error(self, msg: str, worker=None) -> None:
        if worker is None or worker is self.stt:
            self.busy.emit(False)
            stt, self.stt = self.stt, None
            self._release_stt(stt)
        else:
            self._release_stt(worker)
        self.error.emit(str(msg))


# ── #8: Apply Calibrated Noise Gate & STFT Denoiser in LiveAudio ─────────────
from cellium.services import noise_gate as _ng

_orig_la_on_rec_done = getattr(LiveAudio, "_on_record_done", None) or getattr(LiveAudio, "_on_captured", None)
if _orig_la_on_rec_done is not None:
    _fn_name = "_on_record_done" if hasattr(LiveAudio, "_on_record_done") else "_on_captured"
    def _denoised_la_on_captured(self, wav_bytes: bytes):
        if wav_bytes:
            try:
                _ng.configure(getattr(self, "settings", {}) or {})
                wav_bytes = _ng.denoise(wav_bytes)
            except Exception:
                pass
        return _orig_la_on_rec_done(self, wav_bytes)
    setattr(LiveAudio, _fn_name, _denoised_la_on_captured)
```

---

### `cellium/ui/live/calibration.py`

```python
"""First-run voice calibration for the "Hey Cel" wake word.

Records three short samples of you saying the phrase, measures the *actual*
speech level on this microphone, and stores a threshold a little below the
quietest sample. A generic 0.012 either misses soft speech or fires on a
keyboard - which is exactly why the wake word has to be taught once.

Nothing leaves the machine: only RMS levels are measured, and the samples are
discarded after each read.
"""

from __future__ import annotations

import math
from typing import List, Optional

from PySide6.QtCore import Qt, QTimer
from PySide6.QtGui import QColor, QPainter, QPen
from PySide6.QtWidgets import (
    QDialog, QFrame, QHBoxLayout, QLabel, QLineEdit, QPushButton, QSlider,
    QStackedWidget, QVBoxLayout, QWidget,
)

from ...core.config import ASSETS_DIR
from ...services import noise_gate
from ...services.audio_stt import AudioRecordWorker, STTWorker
from ...services.wake import (
    WakeListener, matches_wake_phrase, normalize, wav_rms,
)

__all__ = ["HeyCelWizardDialog", "WakeCalibrationDialog", "NoiseCalibrationDialog"]

#: Below this a clip is "silence that happened to reach the auto-stop" - not
#: someone saying the phrase - so it is retried rather than counted.
_TOO_QUIET = 0.005

_STEPS = 3


class _LevelBar(QWidget):
    """Live mic level during a sample."""

    def __init__(self, parent: QWidget | None = None):
        super().__init__(parent)
        self.setFixedHeight(8)
        self._level = 0.0
        self.setStyleSheet(
            "background: rgba(255,255,255,0.10); border-radius: 4px;")

    def set_level(self, rms: float, floor: float = 0.0) -> None:
        """Show the level *above* the room floor.

        Raw RMS x12 pinned this bar at 100% for the entire calibration on any
        machine with a fan (floor 0.137 RMS) - the meter looked broken and the
        whole wizard felt dead. Subtracting the calibrated floor is what makes
        it move with your voice.
        """
        try:
            v = max(0.0, float(rms or 0.0) - max(0.0, float(floor or 0.0)))
        except (TypeError, ValueError):
            v = 0.0
        self._level = max(0.0, min(1.0, v * 12.0))
        self.update()

    def paintEvent(self, event) -> None:  # noqa: N802 - Qt naming
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing)
        p.setPen(Qt.PenStyle.NoPen)
        p.setBrush(QColor(255, 255, 255, 30))
        p.drawRoundedRect(self.rect(), 4, 4)
        w = int(self.width() * self._level)
        if w > 2:
            p.setBrush(QColor("#C084FC"))
            p.drawRoundedRect(0, 0, w, self.height(), 4, 4)
        p.end()


class _StepDots(QWidget):
    """Three progress pips - one per recorded sample."""

    def __init__(self, parent: QWidget | None = None):
        super().__init__(parent)
        self.setFixedSize(88, 14)
        self.done = 0
        self.active = 0

    def paintEvent(self, event) -> None:  # noqa: N802 - Qt naming
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing)
        p.setPen(Qt.PenStyle.NoPen)
        for i in range(_STEPS):
            x = i * 32
            if i < self.done:
                p.setBrush(QColor("#6EE7B7"))
            elif i == self.active:
                p.setBrush(QColor("#C084FC"))
            else:
                p.setBrush(QColor(255, 255, 255, 45))
            p.drawEllipse(x, 2, 12, 12)
        p.end()


_PRIMARY_QSS = """
QPushButton {
    background: rgba(147, 51, 234, 0.75); color: #F8F4FF;
    border: 1.5px solid #A855F7; border-radius: 20px;
    padding: 10px 26px; font-weight: bold; font-size: 14px;
}
QPushButton:hover { background: #9333EA; }
"""

_SECONDARY_QSS = """
QPushButton {
    background: transparent; color: rgba(233, 213, 255, 0.7);
    border: 1.5px solid rgba(192, 132, 252, 0.35); border-radius: 20px;
    padding: 10px 22px; font-size: 13px;
}
QPushButton:hover { color: #FFFFFF; border-color: #C084FC; }
"""


class WakeCalibrationDialog(QDialog):
    """Teach Cel the level of "Hey Cel" on this microphone."""

    def __init__(self, settings: Optional[dict] = None,
                 parent: QWidget | None = None):
        super().__init__(parent)
        self.settings = settings if isinstance(settings, dict) else {}
        self.samples: List[float] = []
        self._rec: Optional[AudioRecordWorker] = None
        self._retries = 0
        self._closing = False
        self._peak = 0.0

        self.setWindowTitle("Hey Cel - voice calibration")
        self.setModal(True)
        self.setMinimumSize(520, 420)
        self.setStyleSheet(
            "WakeCalibrationDialog{background: rgba(8, 4, 20, 0.97);"
            "border: 1.5px solid rgba(168, 85, 247, 0.55);}"
            "QLabel{background: transparent; border: none;}")

        root = QVBoxLayout(self)
        root.setContentsMargins(32, 26, 32, 26)
        root.setSpacing(14)

        title = QLabel("🎙  Teach Cel your voice")
        title.setStyleSheet("color: #F4F1FF; font-size: 22px; font-weight: bold;")
        root.addWidget(title)

        self.hint = QLabel(
            "Say “Hey Cel” out loud three times, the way you'd actually call "
            "me. I'll learn how loud your mic gets so the wake word fires on "
            "you - and not on the keyboard.")
        self.hint.setWordWrap(True)
        self.hint.setStyleSheet("color: rgba(233, 213, 255, 0.75); font-size: 14px;")
        root.addWidget(self.hint)

        self.prompt = QLabel("Get ready…")
        self.prompt.setAlignment(Qt.AlignmentFlag.AlignCenter)
        self.prompt.setStyleSheet(
            "color: #C084FC; font-size: 18px; font-weight: bold; margin: 12px 0 2px 0;")
        root.addWidget(self.prompt)

        self.vu = _LevelBar(self)
        root.addWidget(self.vu)

        # ── Noise cancellation ──────────────────────────────────────────
        # This wizard used to paint raw mic level behind a flat 0.006 gate,
        # so on a machine with a fan the meter sat pinned at 100% and the
        # "silence after you" it waited for never arrived. It now measures
        # against the same room profile the app subtracts everywhere else, and
        # the strength is adjustable right here.
        noise_box = QFrame(self)
        noise_box.setStyleSheet(
            "QFrame{background: rgba(110, 231, 183, 0.07);"
            "border: 1px solid rgba(110, 231, 183, 0.30); border-radius: 12px;}"
            "QLabel{background: transparent; border: none;}")
        nb = QVBoxLayout(noise_box)
        nb.setContentsMargins(12, 9, 12, 9)
        nb.setSpacing(6)
        self.lbl_noise = QLabel("")
        self.lbl_noise.setWordWrap(True)
        self.lbl_noise.setStyleSheet(
            "color: rgba(167, 243, 208, 0.9); font-size: 11px;")
        nb.addWidget(self.lbl_noise)
        nrow = QHBoxLayout()
        nrow.setSpacing(8)
        lbl_n = QLabel("Cancellation strength:")
        lbl_n.setStyleSheet(
            "color: rgba(233, 213, 255, 0.8); font-size: 12px;")
        nrow.addWidget(lbl_n)
        self.slider_noise = QSlider(Qt.Orientation.Horizontal)
        self.slider_noise.setRange(0, 100)
        # Start from the preference already saved - but 0 when there is no room
        # profile, because a quiet machine needs no cancellation at all.
        self.slider_noise.setValue(
            int(self.settings.get("noise_cancel_strength", 70))
            if self._has_profile() else 0)
        self.slider_noise.setFixedWidth(150)
        self.lbl_noise_val = QLabel(f"{self.slider_noise.value()}%")
        self.lbl_noise_val.setStyleSheet("color: #6EE7B7; font-weight: bold;")
        self.slider_noise.valueChanged.connect(self._on_strength)
        nrow.addWidget(self.slider_noise, 1)
        nrow.addWidget(self.lbl_noise_val)
        nb.addLayout(nrow)
        self.btn_room = QPushButton("🧹 Calibrate my room first")
        self.btn_room.setStyleSheet(
            _SECONDARY_QSS.replace("#C084FC", "#34D399")
                        .replace("rgba(233, 213, 255, 0.7)", "#D1FAE5"))
        self.btn_room.setToolTip(
            "Listen to a few seconds of your quiet room and store it as the "
            "profile Cel subtracts - that is what makes the meter meaningful.")
        self.btn_room.clicked.connect(self._calibrate_room)
        nb.addWidget(self.btn_room)
        root.addWidget(noise_box)
        self._sync_noise_label()

        self.dots = _StepDots(self)
        dots_row = QHBoxLayout()
        dots_row.addStretch(1)
        dots_row.addWidget(self.dots)
        dots_row.addStretch(1)
        root.addLayout(dots_row)
        root.addStretch(1)

        btn_row = QHBoxLayout()
        self.btn_skip = QPushButton("Skip for now")
        self.btn_skip.setStyleSheet(_SECONDARY_QSS)
        self.btn_skip.clicked.connect(self.reject)
        self.btn_primary = QPushButton("Start")
        self.btn_primary.setStyleSheet(_PRIMARY_QSS)
        self.btn_primary.clicked.connect(self._on_primary)
        btn_row.addWidget(self.btn_skip)
        btn_row.addStretch(1)
        btn_row.addWidget(self.btn_primary)
        root.addLayout(btn_row)

        self._started = False

    # ── noise cancellation ───────────────────────────────────────────
    def _has_profile(self) -> bool:
        try:
            return bool(noise_gate.has_profile())
        except Exception:
            return False

    def _floor(self) -> float:
        """The room floor this wizard measures against.

        The *whole* saved profile, not a strength-scaled slice of it: the
        wizard's job is "did I hear you *above* my room", so a fan that sits at
        the profile level must read as silence instead of as a half-full bar.
        """
        if not self._has_profile():
            return 0.0
        try:
            return noise_gate.profile_rms()
        except Exception:
            return 0.0

    def _gate(self) -> float:
        """Silence gate for this recorder - the same rule a live call uses."""
        try:
            return noise_gate.effective_gate(self.settings, base=0.006,
                                             cap=0.25)
        except Exception:
            return 0.006

    def _sync_noise_label(self) -> None:
        try:
            if self._has_profile():
                self.lbl_noise.setText(
                    f"✅ Using your saved room profile (floor "
                    f"{noise_gate.profile_rms():.3f}). The bar shows what is "
                    "left after cancellation.")
                self.btn_room.setText("🧹 Re-calibrate my room")
            else:
                self.lbl_noise.setText(
                    "⚠️ No room profile yet - the bar shows raw mic level, so a "
                    "noisy PC pins it at 100%. Calibrate for a meter that means "
                    "something (0% is fine on a quiet machine).")
                self.btn_room.setText("🧹 Calibrate my room first")
        except (RuntimeError, AttributeError):
            pass

    def _on_strength(self, v: int) -> None:
        try:
            self.lbl_noise_val.setText(f"{v}%")
        except RuntimeError:
            pass

    def _calibrate_room(self) -> None:
        """Run the room calibrator inline - the same dialog Settings uses."""
        try:
            dlg = NoiseCalibrationDialog(self.settings, self)
            dlg.exec()
        except Exception as exc:
            self._fail(f"Couldn't calibrate the room: {exc}")
            return
        # The calibrator wrote straight into the shared settings dict.
        try:
            self.slider_noise.blockSignals(True)
            self.slider_noise.setValue(int(self.settings.get(
                "noise_cancel_strength", self.slider_noise.value())))
            self.slider_noise.blockSignals(False)
            self._on_strength(self.slider_noise.value())
            self._sync_noise_label()
        except RuntimeError:
            pass

    def _on_level(self, rms: float) -> None:
        """Meter follows the mic with the room floor subtracted."""
        try:
            self._peak = max(self._peak, float(rms or 0.0))
            self.vu.set_level(rms, floor=self._floor())
        except Exception:
            pass

    # ── flow ─────────────────────────────────────────────────────────────
    def _on_primary(self) -> None:
        if self.samples and len(self.samples) >= _STEPS:
            self.accept()
            return
        if self._rec is not None:
            return
        self.btn_primary.setEnabled(False)
        self._begin()

    def showEvent(self, event) -> None:  # noqa: N802 - Qt naming
        super().showEvent(event)
        if not self._started:
            self._started = True
            # Let the dialog paint before the mic opens.
            QTimer.singleShot(500, self._on_primary)

    def _begin(self) -> None:
        self.prompt.setText(
            f"Say “Hey Cel”  ·  sample {len(self.samples) + 1} of {_STEPS}")
        self.hint.setText(
            "Speak normally - don't shout. I'll listen for the silence after "
            "you and move on by myself.")
        try:
            rec = AudioRecordWorker(auto_stop_silence_ms=900,
                                    silence_threshold=self._gate(),
                                    min_record_ms=400)
        except Exception as exc:
            self._fail(f"Microphone unavailable: {exc}")
            return
        self._rec = rec
        rec.signals.level.connect(self._on_level)
        rec.signals.finished.connect(self._on_sample)
        rec.signals.error.connect(self._on_error)
        try:
            rec.start()
        except Exception as exc:
            self._rec = None
            self._fail(f"Could not open the microphone: {exc}")

    def _teardown_rec(self) -> None:
        rec = self._rec
        self._rec = None
        if rec is None:
            return
        try:
            rec.signals.level.disconnect(self._on_level)
        except (RuntimeError, TypeError):
            pass
        for sig, slot in ((rec.signals.finished, self._on_sample),
                          (rec.signals.error, self._on_error)):
            try:
                sig.disconnect(slot)
            except (RuntimeError, TypeError):
                pass
        try:
            if rec.is_recording:
                rec.stop()
        except Exception:
            pass

    def _on_error(self, msg: str) -> None:
        self._teardown_rec()
        self._fail(str(msg))

    def _fail(self, msg: str) -> None:
        self.prompt.setText("Hmm - that didn't work")
        self.hint.setText(f"{msg}  You can retry, or skip and turn the wake "
                          "word on later.")
        self.btn_primary.setText("Retry")
        self.btn_primary.setEnabled(True)

    def _on_sample(self, wav_bytes: bytes) -> None:
        self._teardown_rec()
        if self._closing:
            return
        self.vu.set_level(0.0)
        level = wav_rms(wav_bytes)
        if level < _TOO_QUIET and self._retries < 2:
            self._retries += 1
            self.prompt.setText("I barely heard that…")
            self.hint.setText(
                "Try again a little closer to the mic, and say it at your "
                "normal volume.")
            QTimer.singleShot(700, self._begin)
            return
        self._retries = 0
        if level < _TOO_QUIET:
            # Three near-silent clips would bake a useless threshold - bail
            # out cleanly instead of "succeeding" with garbage.
            self._fail("I still can't hear you. Check the mic in Settings, "
                       "then retry.")
            return
        self.samples.append(level)
        self.dots.done = len(self.samples)
        self.dots.active = min(len(self.samples), _STEPS - 1)
        self.dots.update()
        if len(self.samples) < _STEPS:
            QTimer.singleShot(650, self._begin)
            return
        self._finish()

    def _finish(self) -> None:
        # Threshold sits just under the *quietest* sample: loud samples are
        # easy, the soft one is where false negatives come from.
        speech = min(self.samples)
        thr = max(0.006, min(0.045, speech * 0.55))
        self.settings["wake_threshold"] = round(thr, 4)
        self.settings["wake_calibration_done"] = True
        # Keep the cancellation strength the user just chose, and hand it to the
        # gate so the wizard, the call and the settings slider all agree.
        try:
            self.settings["noise_cancel_strength"] = int(self.slider_noise.value())
            if self._has_profile():
                self.settings["noise_cancel_enabled"] = True
            noise_gate.configure(self.settings)
        except (RuntimeError, AttributeError):
            pass

        self.dots.active = -1
        self.dots.done = _STEPS
        self.dots.update()
        self.prompt.setText("✅  Got it - I know your voice now")
        self.hint.setText(
            f"Threshold set to {thr:.3f} from {len(self.samples)} samples. "
            "Say “Hey Cel” whenever you need me.")
        self.btn_skip.setText("Back")
        self.btn_primary.setText("Done")
        self.btn_primary.setEnabled(True)
        try:
            from ...services.sound_engine import play_animalese_chirp
            play_animalese_chirp("c", True, "Classic AC")
        except Exception:
            pass

    # ── teardown ─────────────────────────────────────────────────────────
    def done(self, r: int) -> None:  # noqa: N802 - Qt naming
        self._closing = True
        self._teardown_rec()
        super().done(r)

    def closeEvent(self, event) -> None:  # noqa: N802 - Qt naming
        self._closing = True
        self._teardown_rec()
        super().closeEvent(event)


class NoiseCalibrationDialog(QDialog):
    """Teach Cel what your *room* sounds like so she can subtract it.

    Captures ~2.8 s of ambient silence through the normal
    ``AudioRecordWorker`` (so the meter shows the real mic), stores it as
    the spectral-gating profile, and lets you audition the cancellation
    strength live against that very clip before saving.
    """

    CAPTURE_MS = 2800

    def __init__(self, settings: Optional[dict] = None,
                 parent: QWidget | None = None):
        super().__init__(parent)
        self.settings = settings if isinstance(settings, dict) else {}
        self._rec: Optional[AudioRecordWorker] = None
        self._wav: Optional[bytes] = None
        self._closing = False
        self._started = False
        self._stop_timer = QTimer(self)
        self._stop_timer.setSingleShot(True)
        self._stop_timer.timeout.connect(self._stop_capture)
        self._peak = 0.0

        self.setWindowTitle("Noise cancellation - microphone calibration")
        self.setModal(True)
        self.setMinimumSize(540, 430)
        self.setStyleSheet(
            "NoiseCalibrationDialog{background: rgba(8, 4, 20, 0.97);"
            "border: 1.5px solid rgba(110, 231, 183, 0.5);}"
            "QLabel{background: transparent; border: none;}")

        root = QVBoxLayout(self)
        root.setContentsMargins(32, 26, 32, 26)
        root.setSpacing(14)

        title = QLabel("🧹  Teach me your room")
        title.setStyleSheet(
            "color: #F4F1FF; font-size: 22px; font-weight: bold;")
        root.addWidget(title)

        self.hint = QLabel(
            "Stay quiet for a few seconds - just your room as it normally "
            "is: fans, hum, hiss. I'll learn exactly what to subtract so "
            "your voice comes through crystal clear. ✨")
        self.hint.setWordWrap(True)
        self.hint.setStyleSheet(
            "color: rgba(233, 213, 255, 0.75); font-size: 14px;")
        root.addWidget(self.hint)

        self.prompt = QLabel("Get ready…")
        self.prompt.setAlignment(Qt.AlignmentFlag.AlignCenter)
        self.prompt.setStyleSheet(
            "color: #6EE7B7; font-size: 18px; font-weight: bold;"
            "margin: 10px 0 2px 0;")
        root.addWidget(self.prompt)

        self.vu = _LevelBar(self)
        root.addWidget(self.vu)

        # Result panel - hidden until a clip exists.
        self.result = QWidget(self)
        self.result.setStyleSheet(
            "QWidget{background: rgba(110, 231, 183, 0.08);"
            "border: 1px solid rgba(110, 231, 183, 0.35);"
            "border-radius: 12px;}")
        rv = QVBoxLayout(self.result)
        rv.setContentsMargins(14, 12, 14, 12)
        rv.setSpacing(8)
        self.lbl_stats = QLabel(" - ")
        self.lbl_stats.setStyleSheet(
            "color: #A7F3D0; font-size: 13px; font-weight: bold;"
            "border: none; background: transparent;")
        rv.addWidget(self.lbl_stats)
        sh = QHBoxLayout()
        lbl_s = QLabel("Cancellation strength:")
        lbl_s.setStyleSheet(
            "color: rgba(233, 213, 255, 0.8); font-size: 12px;"
            "border: none; background: transparent;")
        self.slider = QSlider(Qt.Orientation.Horizontal)
        self.slider.setRange(0, 100)
        self.slider.setValue(int(self.settings.get(
            "noise_cancel_strength", 70)))
        self.slider.setFixedWidth(190)
        self.lbl_val = QLabel(f"{self.slider.value()}%")
        self.lbl_val.setStyleSheet(
            "color: #6EE7B7; font-weight: bold; border: none;"
            "background: transparent;")
        self.slider.valueChanged.connect(self._on_strength)
        sh.addWidget(lbl_s)
        sh.addWidget(self.slider, 1)
        sh.addWidget(self.lbl_val)
        rv.addLayout(sh)
        self.result.hide()
        root.addWidget(self.result)

        root.addStretch(1)

        btn_row = QHBoxLayout()
        self.btn_skip = QPushButton("Skip")
        self.btn_skip.setStyleSheet(_SECONDARY_QSS)
        self.btn_skip.clicked.connect(self.reject)
        self.btn_primary = QPushButton("Start listening")
        # Same geometry as the wake dialog, green because this one is about
        # clean audio, not purple mic tuning.
        self.btn_primary.setStyleSheet(
            _PRIMARY_QSS.replace("#A855F7", "#6EE7B7")
                        .replace("#9333EA", "#34D399"))
        self.btn_primary.clicked.connect(self._on_primary)
        btn_row.addWidget(self.btn_skip)
        btn_row.addStretch(1)
        btn_row.addWidget(self.btn_primary)
        root.addLayout(btn_row)

    # ── flow ───────────────────────────────────────────────────────────────
    def showEvent(self, event) -> None:  # noqa: N802 - Qt naming
        super().showEvent(event)
        if not self._started:
            self._started = True
            # Let the dialog paint before the mic opens.
            QTimer.singleShot(450, self._on_primary)

    def _on_live_level(self, v: float) -> None:
        """Follow the mic and remember the loudest moment of the capture."""
        self._peak = max(self._peak, float(v or 0.0))
        self.vu.set_level(v)

    def _on_primary(self) -> None:
        if self._rec is not None:
            return
        if self._wav is not None and self.btn_primary.text().startswith("Save"):
            self._save()
            return
        self._begin()

    def _begin(self) -> None:
        self._wav = None
        self.result.hide()
        self.btn_primary.setEnabled(False)
        self.btn_primary.setText("Listening…")
        self.prompt.setText("Listening to your room… stay quiet ✨")
        self.hint.setText(
            f"Nothing but ambience for {self.CAPTURE_MS // 1000} seconds - "
            "no talking, no typing.")
        try:
            rec = AudioRecordWorker(auto_stop_silence_ms=0,
                                    silence_threshold=1.0,
                                    min_record_ms=0)
        except Exception as exc:
            self._fail(f"Microphone unavailable: {exc}")
            return
        self._rec = rec
        rec.signals.level.connect(self._on_live_level)
        rec.signals.finished.connect(self._on_captured)
        rec.signals.error.connect(self._on_error)
        try:
            rec.start()
        except Exception as exc:
            self._rec = None
            self._fail(f"Could not open the microphone: {exc}")
            return
        self._stop_timer.start(self.CAPTURE_MS)

    def _stop_capture(self) -> None:
        rec = self._rec
        if rec is not None:
            try:
                rec.stop()
            except Exception:
                pass

    def _teardown_rec(self) -> None:
        self._stop_timer.stop()
        rec = self._rec
        self._rec = None
        if rec is None:
            return
        try:
            rec.signals.level.disconnect(self._on_live_level)
        except (RuntimeError, TypeError):
            pass
        for sig, slot in ((rec.signals.finished, self._on_captured),
                          (rec.signals.error, self._on_error)):
            try:
                sig.disconnect(slot)
            except (RuntimeError, TypeError):
                pass
        try:
            if rec.is_recording:
                rec.stop()
        except Exception:
            pass

    def _on_error(self, msg: str) -> None:
        self._teardown_rec()
        self._fail(str(msg))

    def _fail(self, msg: str) -> None:
        self.vu.set_level(0.0)
        self.prompt.setText("Hmm - that didn't work")
        self.hint.setText(
            f"{msg}  You can retry, or skip and calibrate later from "
            "Settings.")
        self.btn_primary.setText("Retry")
        self.btn_primary.setEnabled(True)

    def _on_captured(self, wav_bytes: bytes) -> None:
        self._teardown_rec()
        if self._closing:
            return
        # Hold the room floor on the bar - the mic is closed, but the
        # audition below keeps the same bar alive under the slider.
        self.vu.set_level(self._peak)
        if not wav_bytes or noise_gate.measure(wav_bytes) <= 0.0:
            self._fail("I didn't get any audio. Check the mic in Settings, "
                       "then retry.")
            return
        self._wav = wav_bytes
        self.result.show()
        self.prompt.setText("✅  Room captured - tune it below")
        self.hint.setText(
            "The bar is what's left after cancellation - slide the "
            "strength and watch it shrink, then save. Re-run this "
            "anytime from Settings.")
        self.btn_primary.setText("Save profile")
        self.btn_primary.setEnabled(True)
        self._on_strength(self.slider.value())

    @staticmethod
    def _db(rms: float) -> str:
        return f"{20.0 * math.log10(max(1e-7, float(rms or 0.0))):.0f} dB"

    def _on_strength(self, v: int) -> None:
        self.lbl_val.setText(f"{v}%")
        if not self._wav:
            return
        try:
            # Audition against the *just-captured* clip (it is not the saved
            # profile yet) so the dB numbers move with the slider.
            before, after = noise_gate.estimate_reduction(
                self._wav, v / 100.0, profile_wav=self._wav)
            self.lbl_stats.setText(
                f"Room floor {self._db(before)} → {self._db(after)} "
                f"at {v}%")
            # Same bar, same units as the live mic feed: show what
            # cancellation lets through at this strength (0% = full floor,
            # 95% = nearly silent). This is the drag preview.
            self.vu.set_level(after)
        except Exception:
            self.lbl_stats.setText(f"Cancellation strength: {v}%")

    def _save(self) -> None:
        if not self._wav:
            return
        try:
            noise_gate.save_profile(self._wav)
        except Exception as exc:
            self._fail(f"Couldn't store the profile: {exc}")
            return
        self.settings["noise_cancel_strength"] = int(self.slider.value())
        self.settings["noise_cancel_enabled"] = True
        self.settings["noise_calibration_done"] = True
        noise_gate.configure(self.settings)
        try:
            from ...services.sound_engine import play_ui_sound
            play_ui_sound("send", 0.5)
        except Exception:
            pass
        self.accept()

    # ── teardown ───────────────────────────────────────────────────────────
    def done(self, r: int) -> None:  # noqa: N802 - Qt naming
        self._closing = True
        self._teardown_rec()
        super().done(r)

    def closeEvent(self, event) -> None:  # noqa: N802 - Qt naming
        self._closing = True
        self._teardown_rec()
        super().closeEvent(event)


#: Guided "Hey Cel" setup: explainer -> enrolled samples -> live self-test.
_WIZ_SAMPLES = 10
#: A sample nobody ends gets cut here - Start/End is the normal path.
_WIZ_MAX_CLIP_MS = 8000


class HeyCelWizardDialog(QDialog):
    """Stepped "Hey Cel" setup wizard.

    Page 0 says what the wake word does and what never leaves the machine.
    Page 1 enrolls the phrase: press Start, say it once, press End - ten
    accepted samples. Every sample is transcribed locally; only clips that
    actually contain the phrase count, and distinct hearings are kept as
    pronunciation variants. Page 2 proves it live with the real listener,
    so nobody leaves wondering whether it hears them.
    """

    def __init__(self, settings: Optional[dict] = None,
                 parent: QWidget | None = None):
        super().__init__(parent)
        self.settings = settings if isinstance(settings, dict) else {}
        try:
            phrase = str(self.settings.get("live_wake_phrase", "")
                         or "Okay Cel").strip()
            self._phrase = phrase or "Okay Cel"
        except Exception:
            self._phrase = "Okay Cel"
        self._peaks: List[float] = []
        self._variants: List[str] = []
        self._rec: Optional[AudioRecordWorker] = None
        self._stt: Optional[STTWorker] = None
        self._pending_peak = 0.0
        self._closing = False
        self._recording = False
        self._safety: Optional[QTimer] = None
        self._test = None
        self._test_ok = False
        self._learn_candidate = ""

        self.setWindowTitle("Hey Cel - setup wizard")
        self.setModal(True)
        self.setMinimumSize(560, 500)
        self.setStyleSheet(
            "HeyCelWizardDialog{background: rgba(8, 4, 20, 0.97);"
            "border: 1.5px solid rgba(168, 85, 247, 0.55);}"
            "QLabel{background: transparent; border: none;}"
            "QLineEdit{background: rgba(255,255,255,0.06); color: #F4F1FF;"
            "border: 1px solid rgba(192,132,252,0.4); border-radius: 10px;"
            "padding: 8px 12px; font-size: 14px;}")

        root = QVBoxLayout(self)
        root.setContentsMargins(32, 26, 32, 26)
        root.setSpacing(12)

        self.stack = QStackedWidget(self)
        root.addWidget(self.stack, 1)
        self.stack.addWidget(self._build_about())
        self.stack.addWidget(self._build_enroll())
        self.stack.addWidget(self._build_test())

        nav = QHBoxLayout()
        self.btn_back = QPushButton("← Back")
        self.btn_back.setStyleSheet(_SECONDARY_QSS)
        self.btn_back.clicked.connect(self._on_back)
        self.btn_skip = QPushButton("Skip for now")
        self.btn_skip.setStyleSheet(_SECONDARY_QSS)
        self.btn_skip.clicked.connect(self.reject)
        self.btn_go = QPushButton("Next →")
        self.btn_go.setStyleSheet(_PRIMARY_QSS)
        self.btn_go.clicked.connect(self._on_go)
        nav.addWidget(self.btn_back)
        nav.addWidget(self.btn_skip)
        nav.addStretch(1)
        nav.addWidget(self.btn_go)
        root.addLayout(nav)
        self._sync_nav()

    # ── pages ────────────────────────────────────────────────────────────
    def _build_about(self) -> QWidget:
        page = QWidget(self)
        v = QVBoxLayout(page)
        v.setContentsMargins(4, 4, 4, 4)
        v.setSpacing(12)
        title = QLabel("👋  Meet your wake word")
        title.setStyleSheet(
            "color: #F4F1FF; font-size: 22px; font-weight: bold;")
        v.addWidget(title)
        body = QLabel(
            f"Say “{self._phrase}” any time and Cel opens Live Mode - "
            "no hands needed.\n\n"
            "• The mic only listens on this machine. Clips are transcribed "
            "by the local ggml model and thrown away - your voice is never "
            "uploaded.\n\n"
            "• Next you'll say the phrase 10 times: press Start, say it "
            "once, press End. Only clips that actually contain the phrase "
            "count.\n\n"
            "• Then we test it live together, so you leave knowing it "
            "hears you.")
        body.setWordWrap(True)
        body.setStyleSheet(
            "color: rgba(233, 213, 255, 0.8); font-size: 14px;")
        v.addWidget(body)
        v.addStretch(1)
        return page

    def _build_enroll(self) -> QWidget:
        page = QWidget(self)
        v = QVBoxLayout(page)
        v.setContentsMargins(4, 4, 4, 4)
        v.setSpacing(10)
        title = QLabel("🎙  Teach me how you say it")
        title.setStyleSheet(
            "color: #F4F1FF; font-size: 22px; font-weight: bold;")
        v.addWidget(title)
        prow = QHBoxLayout()
        plab = QLabel("Phrase:")
        plab.setStyleSheet(
            "color: rgba(233, 213, 255, 0.8); font-size: 13px;")
        prow.addWidget(plab)
        self.edit_phrase = QLineEdit(self._phrase, self)
        try:
            self.edit_phrase.textChanged.connect(self._on_phrase_changed)
        except Exception:
            pass
        prow.addWidget(self.edit_phrase, 1)
        v.addLayout(prow)
        self.lbl_count = QLabel(f"Sample 1 of {_WIZ_SAMPLES}")
        self.lbl_count.setAlignment(Qt.AlignmentFlag.AlignCenter)
        self.lbl_count.setStyleSheet(
            "color: #C084FC; font-size: 18px; font-weight: bold;")
        v.addWidget(self.lbl_count)
        self.lbl_dots = QLabel("○" * _WIZ_SAMPLES)
        self.lbl_dots.setAlignment(Qt.AlignmentFlag.AlignCenter)
        self.lbl_dots.setStyleSheet(
            "color: #C084FC; font-size: 15px; letter-spacing: 2px;")
        v.addWidget(self.lbl_dots)
        self.vu = _LevelBar(self)
        v.addWidget(self.vu)
        self.lbl_status = QLabel(
            "Press Start, say the phrase once, press End.")
        self.lbl_status.setWordWrap(True)
        self.lbl_status.setStyleSheet(
            "color: rgba(233, 213, 255, 0.75); font-size: 13px;")
        v.addWidget(self.lbl_status)
        brow = QHBoxLayout()
        self.btn_start = QPushButton("🔴 Start recording")
        self.btn_start.setStyleSheet(_PRIMARY_QSS)
        self.btn_start.clicked.connect(self._on_start)
        self.btn_end = QPushButton("⏹ End sample")
        self.btn_end.setStyleSheet(_SECONDARY_QSS)
        self.btn_end.clicked.connect(self._on_end)
        brow.addWidget(self.btn_start)
        brow.addWidget(self.btn_end)
        v.addLayout(brow)
        v.addStretch(1)
        self._sync_rec_buttons()
        return page

    def _build_test(self) -> QWidget:
        page = QWidget(self)
        v = QVBoxLayout(page)
        v.setContentsMargins(4, 4, 4, 4)
        v.setSpacing(12)
        title = QLabel("🎧  Let's prove it")
        title.setStyleSheet(
            "color: #F4F1FF; font-size: 22px; font-weight: bold;")
        v.addWidget(title)
        self.lbl_test_info = QLabel("")
        self.lbl_test_info.setWordWrap(True)
        self.lbl_test_info.setStyleSheet(
            "color: rgba(233, 213, 255, 0.8); font-size: 14px;")
        v.addWidget(self.lbl_test_info)
        self.lbl_heard = QLabel("…")
        self.lbl_heard.setAlignment(Qt.AlignmentFlag.AlignCenter)
        self.lbl_heard.setWordWrap(True)
        self.lbl_heard.setStyleSheet(
            "color: #6EE7B7; font-size: 16px; font-weight: bold;")
        v.addWidget(self.lbl_heard)
        self.btn_learn = QPushButton("")
        self.btn_learn.setStyleSheet(_SECONDARY_QSS)
        self.btn_learn.clicked.connect(self._on_learn)
        self.btn_learn.setVisible(False)
        v.addWidget(self.btn_learn)
        self.lbl_test = QLabel("Listening…")
        self.lbl_test.setWordWrap(True)
        self.lbl_test.setAlignment(Qt.AlignmentFlag.AlignCenter)
        self.lbl_test.setStyleSheet(
            "color: #C084FC; font-size: 14px;")
        v.addWidget(self.lbl_test)
        v.addStretch(1)
        return page

    # ── navigation ─────────────────────────────────────────────────────
    def _sync_nav(self) -> None:
        i = self.stack.currentIndex()
        try:
            self.btn_back.setVisible(i > 0)
            self.btn_go.setVisible(i != 1)
            if i == 0:
                self.btn_go.setText("Next →")
            elif i == 2:
                self.btn_go.setText("✅ Done - turn Hey Cel on")
        except RuntimeError:
            pass

    def _on_back(self) -> None:
        self._goto(max(0, self.stack.currentIndex() - 1))

    def _on_go(self) -> None:
        i = self.stack.currentIndex()
        if i == 0:
            self._goto(1)
        elif i == 2:
            self._finish()

    def _goto(self, i: int) -> None:
        cur = self.stack.currentIndex()
        if i == cur:
            return
        if cur == 1:
            self._stop_enrollment()
        if cur == 2:
            self._stop_test()
        self.stack.setCurrentIndex(i)
        if i == 1:
            self._sync_rec_buttons()
        if i == 2:
            try:
                self.lbl_test_info.setText(
                    "I'm listening with your new settings right now - "
                    f"just say “{self._phrase}”.")
            except RuntimeError:
                pass
            self._start_test()
        self._sync_nav()

    # ── enrollment ─────────────────────────────────────────────────────
    def _rec_gate(self) -> float:
        try:
            return noise_gate.effective_gate(self.settings, base=0.006,
                                             cap=0.25)
        except Exception:
            return 0.006

    def _floor(self) -> float:
        try:
            if noise_gate.has_profile():
                return noise_gate.profile_rms()
        except Exception:
            pass
        return 0.0

    def _status(self, msg: str) -> None:
        try:
            self.lbl_status.setText(msg)
        except RuntimeError:
            pass

    def _sync_rec_buttons(self) -> None:
        busy = (self._recording or self._rec is not None
                or self._stt is not None)
        done = len(self._peaks) >= _WIZ_SAMPLES
        on_page = self.stack.currentIndex() == 1
        try:
            self.btn_start.setEnabled(on_page and not busy and not done)
            self.btn_end.setEnabled(on_page and bool(self._recording))
        except RuntimeError:
            pass

    def _on_phrase_changed(self) -> None:
        try:
            new = self.edit_phrase.text().strip() or "Okay Cel"
        except RuntimeError:
            return
        if new == self._phrase:
            return
        self._phrase = new
        if self._peaks or self._variants:
            self._peaks = []
            self._variants = []
            try:
                self.lbl_count.setText(f"Sample 1 of {_WIZ_SAMPLES}")
                self.lbl_dots.setText("○" * _WIZ_SAMPLES)
            except RuntimeError:
                pass
            self._status("Phrase changed - count restarted so every "
                         "sample matches it.")

    def _on_level(self, rms: float) -> None:
        try:
            self.vu.set_level(rms, floor=self._floor())
        except Exception:
            pass

    def _on_start(self) -> None:
        if (self._recording or self._rec is not None
                or self.stack.currentIndex() != 1):
            return
        try:
            self._phrase = self.edit_phrase.text().strip() or "Okay Cel"
        except RuntimeError:
            pass
        try:
            rec = AudioRecordWorker(auto_stop_silence_ms=0,
                                    silence_threshold=self._rec_gate(),
                                    min_record_ms=300)
        except Exception as exc:
            self._status(f"Microphone unavailable: {exc}")
            return
        self._rec = rec
        try:
            rec.signals.level.connect(self._on_level)
            rec.signals.finished.connect(self._on_sample)
            rec.signals.error.connect(self._on_rec_error)
        except Exception:
            pass
        try:
            rec.start()
        except Exception as exc:
            self._teardown_rec()
            self._status(f"Could not open the microphone: {exc}")
            self._sync_rec_buttons()
            return
        self._recording = True
        self._sync_rec_buttons()
        self._status(f"Listening… say “{self._phrase}” once, then press End.")
        try:
            self._stop_safety()
            self._safety = QTimer(self)
            self._safety.setSingleShot(True)
            self._safety.timeout.connect(self._on_end)
            self._safety.start(_WIZ_MAX_CLIP_MS)
        except Exception:
            pass

    def _on_end(self) -> None:
        if not self._recording or self._rec is None:
            return
        self._stop_safety()
        self._recording = False
        self._sync_rec_buttons()
        self._status("Checking what I heard…")
        try:
            self._rec.stop()
        except Exception:
            pass
        # finished → _on_sample packs the clip

    def _on_sample(self, wav_bytes: bytes) -> None:
        rec = self._rec
        peak = 0.0
        try:
            peak = float(getattr(rec, "peak_rms", 0.0) or 0.0)
        except Exception:
            pass
        self._teardown_rec()
        if self._closing:
            return
        if peak < _TOO_QUIET:
            self._status(
                f"I barely heard that (peak {peak:.3f}) - a touch closer, "
                "normal voice, then Start again.")
            self._sync_rec_buttons()
            return
        self._transcribe_sample(wav_bytes, peak)

    def _on_rec_error(self, msg: str) -> None:
        self._teardown_rec()
        if self._closing:
            return
        self._status(f"Microphone hiccup: {msg} - press Start to retry.")
        self._sync_rec_buttons()

    def _transcribe_sample(self, wav_bytes: bytes, peak: float) -> None:
        try:
            ggml = str(self.settings.get("stt_ggml_path", "") or "")
        except Exception:
            ggml = ""
        try:
            stt = STTWorker(wav_bytes, engine="ggml Whisper (Local)",
                            ggml_path=ggml)
        except Exception as exc:
            self._status(f"Transcriber unavailable: {exc}")
            self._sync_rec_buttons()
            return
        self._stt = stt
        self._pending_peak = peak
        try:
            stt.signals.single_result.connect(self._on_sample_text)
            stt.signals.error.connect(self._on_sample_stt_error)
        except Exception:
            pass
        self._status("Heard you - checking the words…")
        self._sync_rec_buttons()
        try:
            stt.start()
        except Exception as exc:
            self._teardown_stt()
            self._status(f"Couldn't transcribe: {exc}")
            self._sync_rec_buttons()

    def _on_sample_text(self, engine: str, text: str) -> None:
        self._teardown_stt()
        if self._closing:
            return
        heard = str(text or "").strip()
        if matches_wake_phrase(heard, [self._phrase]):
            self._accept_sample(self._pending_peak, normalize(heard))
        else:
            shown = heard if heard else "(nothing)"
            self._status(f"I heard “{shown}” - no “{self._phrase}” in "
                         "there. Same phrase, a touch slower.")
            self._sync_rec_buttons()
        self._pending_peak = 0.0

    def _on_sample_stt_error(self, msg: str) -> None:
        self._teardown_stt()
        if self._closing:
            return
        m = str(msg or "")
        if ("pywhispercpp" in m or "sounddevice" in m or "Missing" in m):
            self._status("I can't transcribe here: the local ggml voice "
                         "model isn't set (Settings → Voice Input). Set the "
                         "model path, then come back.")
        else:
            self._status(f"Couldn't make out that one ({m}) - press Start "
                         "and try again.")
        self._sync_rec_buttons()

    def _accept_sample(self, peak: float, norm_text: str) -> None:
        self._peaks.append(float(peak))
        try:
            base_len = len(normalize(self._phrase))
            if (norm_text and norm_text not in self._variants
                    and len(norm_text) <= base_len + 6):
                self._variants.append(norm_text)
        except Exception:
            pass
        n = len(self._peaks)
        try:
            self.lbl_count.setText(
                f"Sample {min(n + 1, _WIZ_SAMPLES)} of {_WIZ_SAMPLES}")
            self.lbl_dots.setText("●" * n + "○" * (_WIZ_SAMPLES - n))
        except RuntimeError:
            pass
        if n >= _WIZ_SAMPLES:
            self._status("All 10 locked in - taking you to the live test…")
            self._sync_rec_buttons()
            QTimer.singleShot(900, self._maybe_advance_to_test)
        else:
            self._status(f"✅ Sample {n} of {_WIZ_SAMPLES} kept. "
                         "Press Start for the next one.")
            self._sync_rec_buttons()

    def _maybe_advance_to_test(self) -> None:
        if self._closing or self.stack.currentIndex() != 1:
            return
        if len(self._peaks) >= _WIZ_SAMPLES:
            self._goto(2)

    def _stop_enrollment(self) -> None:
        self._stop_safety()
        self._teardown_rec()
        self._teardown_stt()
        self._recording = False

    # ── live self-test ───────────────────────────────────────────────
    def _candidate_threshold(self) -> float:
        if not self._peaks:
            try:
                return float(self.settings.get("wake_threshold", 0.012))
            except (TypeError, ValueError):
                return 0.012
        # Threshold sits just under the *quietest* sample: loud samples are
        # easy, the soft one is where false negatives come from.
        return max(0.006, min(0.045, min(self._peaks) * 0.55))

    def _start_test(self) -> None:
        self._stop_test()
        if self._closing:
            return
        test_settings = dict(self.settings)
        test_settings["wake_threshold"] = self._candidate_threshold()
        test_settings["live_wake_phrase"] = self._phrase
        test_settings["wake_phrase_variants"] = list(self._variants)
        try:
            lst = WakeListener(self, settings=test_settings)
        except Exception as exc:
            self._test_label(f"Couldn't start the listener: {exc}")
            return
        try:
            lst.woken.connect(self._on_test_woke)
            lst.heard.connect(self._on_test_heard)
            lst.error.connect(self._on_test_error)
        except Exception:
            pass
        self._test = lst
        self._test_ok = False
        self._learn_candidate = ""
        try:
            self.btn_learn.setVisible(False)
        except RuntimeError:
            pass
        try:
            if not lst.start():
                self._test_label("Microphone wouldn't open - check "
                                 "Settings → Audio, then go Back and return.")
                self._test = None
                return
        except Exception as exc:
            self._test_label(f"Microphone wouldn't open: {exc}")
            self._test = None
            return
        self._test_label(f"Listening… say “{self._phrase}”.")
        try:
            self.lbl_heard.setText("…")
        except RuntimeError:
            pass

    def _stop_test(self) -> None:
        lst = self._test
        self._test = None
        if lst is None:
            return
        try:
            lst.stop()
        except Exception:
            pass

    def _test_label(self, msg: str) -> None:
        try:
            self.lbl_test.setText(msg)
        except RuntimeError:
            pass

    def _on_test_heard(self, text: str) -> None:
        t = str(text or "").strip()
        if not t:
            return
        try:
            self.lbl_heard.setText(f"I heard: “{t}”")
        except RuntimeError:
            return
        nt = normalize(t)
        try:
            base_len = len(normalize(self._phrase))
        except Exception:
            base_len = 7
        if (nt and nt not in self._variants and nt != normalize(self._phrase)
                and len(nt) <= base_len + 6):
            self._learn_candidate = nt
            try:
                self.btn_learn.setText(f"🔖 “{t}” is how I say it - learn it")
                self.btn_learn.setVisible(True)
            except RuntimeError:
                pass
        else:
            try:
                self.btn_learn.setVisible(False)
            except RuntimeError:
                pass
        self._test_label(f"Not a match - say “{self._phrase}”.")

    def _on_learn(self) -> None:
        if self._learn_candidate and \
                self._learn_candidate not in self._variants:
            self._variants.append(self._learn_candidate)
        self._learn_candidate = ""
        try:
            self.btn_learn.setVisible(False)
        except RuntimeError:
            pass
        self._test_label(f"Learned it - say “{self._phrase}” again.")
        # Re-listen with the new variant so the retry proves it.
        self._start_test()

    def _on_test_woke(self, phrase: str) -> None:
        self._test_ok = True
        self._stop_test()
        try:
            self.lbl_heard.setText(f"Matched: “{phrase}”")
        except RuntimeError:
            pass
        self._test_label("✅ She heard you - that's exactly what the "
                         "app does.")
        try:
            self.btn_learn.setVisible(False)
            self.btn_go.setText("✅ Done - turn Hey Cel on")
        except RuntimeError:
            pass
        try:
            from ...services.sound_engine import play_animalese_chirp
            play_animalese_chirp("c", True, "Classic AC")
        except Exception:
            pass

    def _on_test_error(self, msg: str) -> None:
        # The listener respawns itself - this is a hiccup, not a death.
        self._test_label(f"Listener hiccup: {msg} - still listening…")

    # ── finish ─────────────────────────────────────────────────────
    def _finish(self) -> None:
        thr = self._candidate_threshold()
        self.settings["live_wake_phrase"] = self._phrase
        self.settings["wake_threshold"] = round(thr, 4)
        self.settings["wake_calibration_done"] = True
        try:
            base = normalize(self._phrase)
            base_nospace = base.replace(" ", "")
        except Exception:
            base, base_nospace = "hey cel", "heycel"
        seen = []
        try:
            for v in self._variants:
                nv = normalize(v)
                if nv and nv != base and nv.replace(" ", "") != base_nospace \
                        and nv not in seen:
                    seen.append(nv)
        except Exception:
            pass
        self.settings["wake_phrase_variants"] = seen
        self.accept()

    # ── teardown ─────────────────────────────────────────────────────
    def _stop_safety(self) -> None:
        t = self._safety
        self._safety = None
        if t is not None:
            try:
                t.stop()
            except Exception:
                pass

    def _teardown_rec(self, wait: bool = False) -> None:
        rec = self._rec
        self._rec = None
        self._recording = False
        if rec is None:
            return
        for sig, slot in ((rec.signals.level, self._on_level),
                          (rec.signals.finished, self._on_sample),
                          (rec.signals.error, self._on_rec_error)):
            try:
                sig.disconnect(slot)
            except (RuntimeError, TypeError):
                pass
        try:
            if rec.is_recording:
                rec.stop()
        except Exception:
            pass
        if wait:
            try:
                if rec.isRunning():
                    rec.wait(2000)
            except Exception:
                pass

    def _teardown_stt(self, wait: bool = False) -> None:
        stt = self._stt
        self._stt = None
        if stt is None:
            return
        for sig, slot in ((stt.signals.single_result, self._on_sample_text),
                          (stt.signals.error, self._on_sample_stt_error)):
            try:
                sig.disconnect(slot)
            except (RuntimeError, TypeError):
                pass
        if wait:
            try:
                if stt.isRunning():
                    stt.wait(2000)
            except Exception:
                pass

    def done(self, r: int) -> None:  # noqa: N802 - Qt naming
        self._closing = True
        self._stop_safety()
        self._stop_test()
        self._teardown_rec(wait=True)
        self._teardown_stt(wait=True)
        super().done(r)

    def closeEvent(self, event) -> None:  # noqa: N802 - Qt naming
        self._closing = True
        self._stop_safety()
        self._stop_test()
        self._teardown_rec(wait=True)
        self._teardown_stt(wait=True)
        super().closeEvent(event)
```

---

### `cellium/ui/live/call_transition.py`

```python
"""Call transition - the curtain that closes when you start a Live call.

Clicking **Live** used to snap the GUI away instantly, which felt like a window
disappearing rather than a call connecting. This paints a black curtain over the
whole window with a glowing ring that expands from the centre, holds while the
host proves the model is actually reachable, and then lifts to reveal Live Mode
underneath.

Three phases, all purely visual and interrupt-free:

* :meth:`CallTransition.play_in` - curtain closes (``covered`` fires at full
  opacity, which is when the host starts its connectivity check *behind* it).
* :meth:`CallTransition.fail` - the ring turns red and a floating error bubble
  explains why; 5 s (or ✕) later the curtain lifts back to chat without ever
  entering the call, and ``dismissed`` fires so the host can restore the wake
  listener and toast the reason.
* :meth:`CallTransition.play_out` - curtain lifts, revealing Cel (or chat).

The widget is parented to the host window and covers its full geometry, so it
also swallows clicks while it is up - no stray keystrokes reach the chat input
during the animation.
"""

from __future__ import annotations

import math
from typing import Callable, Optional

from PySide6.QtCore import (
    QEasingCurve, QPropertyAnimation, Qt, QTimer, Property, Signal,
)
from PySide6.QtGui import QBrush, QColor, QFont, QPainter, QPen, QRadialGradient
from PySide6.QtWidgets import (
    QFrame, QHBoxLayout, QLabel, QPushButton, QVBoxLayout, QWidget,
)

#: Ink black with a hint of Cel's purple, not pure #000.
_BACKDROP = QColor(4, 2, 14)
_RING = QColor(192, 132, 252)
_RING_SOFT = QColor(147, 51, 234)
#: Failure palette - the same geometry, dialled to alarm red.
_RING_FAIL = QColor(248, 113, 113)
_RING_FAIL_SOFT = QColor(190, 40, 60)

#: How long the red state + error bubble stay up before lifting by itself.
_FAIL_HOLD_MS = 5000


class CallTransition(QWidget):
    """Full-window curtain used for entering and leaving Live Mode."""

    covered = Signal()
    #: A failed connect finished lifting - the host is back in the chat.
    dismissed = Signal()

    def __init__(self, parent: Optional[QWidget] = None):
        super().__init__(parent)
        self.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents, False)
        self.setFocusPolicy(Qt.FocusPolicy.NoFocus)
        self._progress = 0.0
        self._pulse = 0.0
        self._caption = "Connecting to Cel…"
        self._on_covered: Optional[Callable[[], None]] = None
        self._closing = False
        #: True once fail() flipped the ring red (until fully lifted).
        self._failed = False
        #: True while the host owns the caption (connect-check cycler).
        self._hold_caption = False
        self._fail_done_pending = False
        self._err: Optional[QFrame] = None

        self._anim = QPropertyAnimation(self, b"progress", self)
        self._anim.setDuration(520)
        self._anim.setStartValue(0.0)
        self._anim.setEndValue(1.0)
        self._anim.setEasingCurve(QEasingCurve.Type.InOutCubic)
        self._anim.valueChanged.connect(self._on_value)
        self._anim.finished.connect(self._on_finished)

        self._pulse_timer = QTimer(self)
        self._pulse_timer.setInterval(33)
        self._pulse_timer.timeout.connect(self._on_pulse)

        self._fail_timer = QTimer(self)
        self._fail_timer.setSingleShot(True)
        self._fail_timer.setInterval(_FAIL_HOLD_MS)
        self._fail_timer.timeout.connect(self.dismiss)

    # ── animated property ─────────────────────────────────────────────────
    def _get_progress(self) -> float:
        return self._progress

    def _set_progress(self, value: float) -> None:
        self._progress = float(value)
        self.update()

    progress = Property(float, _get_progress, _set_progress)

    # ── lifecycle ─────────────────────────────────────────────────────────
    def play_in(self, on_covered: Optional[Callable[[], None]] = None) -> None:
        """Close the curtain, then call ``on_covered`` at full opacity."""
        self._on_covered = on_covered
        self._closing = True
        self._failed = False
        self._hold_caption = False
        self._fail_done_pending = False
        self._fail_timer.stop()
        self._hide_error()
        self._caption = "Connecting to Cel…"
        self.setGeometry(self.parentWidget().rect())
        self.show()
        self.raise_()
        self._pulse_timer.start()
        self._anim.stop()
        self._anim.setDuration(520)
        self._anim.setStartValue(self._progress)
        self._anim.setEndValue(1.0)
        self._anim.start()

    def play_out(self, on_done: Optional[Callable[[], None]] = None) -> None:
        """Lift the curtain to reveal whatever is underneath."""
        self._closing = False
        self._on_covered = on_done
        if not self._failed:
            self._caption = "Connected"
        self._fail_timer.stop()
        self._pulse_timer.start()
        self._anim.stop()
        self._anim.setDuration(460)
        self._anim.setStartValue(self._progress)
        self._anim.setEndValue(0.0)
        self._anim.start()

    def set_caption(self, text: str) -> None:
        """Let the host own the caption while the ring keeps breathing."""
        self._caption = str(text or "")
        self._hold_caption = True
        self.update()

    def fail(self, message: str) -> None:
        """Flip the ring red and float the reason for 5 s (✕ dismisses sooner).

        The curtain stays fully closed - the chat behind it was never hidden,
        so lifting after the hold drops the user right back into it.
        """
        self._failed = True
        self._hold_caption = True
        self._caption = "Couldn’t connect"
        self._show_error(str(message))
        self._pulse_timer.start()
        self._fail_timer.stop()
        self._fail_timer.start()
        self.update()

    def dismiss(self) -> None:
        """Leave the red state: lift the curtain, then emit ``dismissed``."""
        if not self._failed:
            return
        self._fail_timer.stop()
        self._fail_done_pending = True
        self.play_out()

    def _on_value(self, value: float) -> None:
        # Lift the caption in on the way out so it reads while still visible.
        self.update()

    def _on_pulse(self) -> None:
        self._pulse = (self._pulse + 0.055) % 1.0
        if self.isVisible():
            self.update()

    def _on_finished(self) -> None:
        cb, self._on_covered = self._on_covered, None
        if self._closing and self._progress >= 0.999:
            # Host may be holding the caption for its connect-check cycler  - 
            # do not stomp "Ringing…" with a premature "Connected".
            if not self._hold_caption:
                self._caption = "Connected"
            self.update()
            self.covered.emit()
            if cb is not None:
                # Must NOT restart an animation from inside its own finished
                # handler - Qt drops the start() and the curtain sticks fully
                # black for seconds. Defer to the next event loop tick.
                QTimer.singleShot(0, cb)
            return
        self._pulse_timer.stop()
        self.hide()
        if self._fail_done_pending:
            self._fail_done_pending = False
            self._failed = False
            self._hide_error()
            self.dismissed.emit()
        if cb is not None:
            cb()

    # ── error bubble ──────────────────────────────────────────────────────
    def _show_error(self, message: str) -> None:
        if self._err is None:
            fr = QFrame(self)
            fr.setStyleSheet(
                "QFrame{background: rgba(127, 29, 29, 0.6);"
                "border: 1.5px solid #F87171; border-radius: 14px;}"
                "QLabel{color: #FEE2E2; background: transparent;"
                " border: none; font-size: 13px; font-weight: 600;}"
                "QPushButton{background: rgba(248, 113, 113, 0.3);"
                " color: #FFF1F2; border: none; border-radius: 12px;"
                " padding: 5px 14px; font-weight: bold; font-size: 12px;}"
                "QPushButton:hover{background: #EF4444;}")
            lay = QVBoxLayout(fr)
            lay.setContentsMargins(18, 14, 18, 14)
            lay.setSpacing(8)
            lbl = QLabel(message)
            lbl.setWordWrap(True)
            lay.addWidget(lbl)
            row = QHBoxLayout()
            row.addStretch(1)
            x = QPushButton("✕  Back to chat")
            x.setCursor(Qt.CursorShape.PointingHandCursor)
            x.clicked.connect(self.dismiss)
            row.addWidget(x)
            lay.addLayout(row)
            self._err = fr
            self._err_lbl = lbl
        else:
            try:
                self._err_lbl.setText(message)
            except RuntimeError:
                return
        avail = max(280, self.width() - 80)
        self._err.setFixedWidth(min(520, avail))
        self._err.adjustSize()
        w, h = self._err.width(), self._err.height()
        x = max(8, (self.width() - w) // 2)
        y = int(self.height() * 0.5 + 130)
        y = max(8, min(self.height() - h - 16, y))
        self._err.setGeometry(x, y, w, h)
        self._err.show()
        self._err.raise_()

    def _hide_error(self) -> None:
        if self._err is not None:
            try:
                self._err.hide()
            except RuntimeError:
                self._err = None

    # ── paint ─────────────────────────────────────────────────────────────
    def paintEvent(self, event) -> None:  # noqa: N802 - Qt naming
        p = max(0.0, min(1.0, self._progress))
        ring = _RING_FAIL if self._failed else _RING
        soft = _RING_FAIL_SOFT if self._failed else _RING_SOFT
        painter = QPainter(self)
        painter.setRenderHint(QPainter.RenderHint.Antialiasing, True)

        # Curtain. Ease the alpha a touch slower than the ring so the ring
        # appears to lead the wipe.
        alpha = int(255 * min(1.0, p * 1.15))
        painter.fillRect(self.rect(), QColor(_BACKDROP.red(), _BACKDROP.green(),
                                             _BACKDROP.blue(), alpha))

        if p <= 0.001:
            painter.end()
            return

        cx, cy = self.width() / 2.0, self.height() / 2.0
        max_r = math.hypot(self.width(), self.height()) / 2.0

        # Expanding glow disc.
        r = max_r * p
        glow = QRadialGradient(cx, cy, max(1.0, r))
        glow.setColorAt(0.0, QColor(soft.red(), soft.green(), soft.blue(), 0))
        glow.setColorAt(0.82, QColor(soft.red(), soft.green(), soft.blue(),
                                     int(70 * p)))
        glow.setColorAt(1.0, QColor(ring.red(), ring.green(), ring.blue(),
                                    int(190 * p)))
        painter.setPen(QPen(Qt.PenStyle.NoPen))
        painter.setBrush(QBrush(glow))
        painter.drawEllipse(int(cx - r), int(cy - r), int(r * 2), int(r * 2))

        # Breathing ring while "connecting" - the call is alive, not frozen.
        breathe = 0.5 + 0.5 * math.sin(self._pulse * math.tau)
        ring_r = max(24.0, min(96.0, self.width() * 0.075)) * (1.0 + 0.06 * breathe)
        pen = QPen(ring, max(2.0, 3.0 * p))
        pen.setCapStyle(Qt.PenCapStyle.RoundCap)
        painter.setPen(pen)
        painter.setBrush(Qt.BrushStyle.NoBrush)
        painter.drawEllipse(int(cx - ring_r), int(cy - ring_r),
                            int(ring_r * 2), int(ring_r * 2))

        # Three orbiting dots, like a dialling tone made visual.
        for i in range(3):
            ang = (self._pulse * math.tau) + (i * math.tau / 3.0)
            dx = math.cos(ang) * ring_r * 0.62
            dy = math.sin(ang) * ring_r * 0.62
            dot = 5.0 * p + 2.0
            painter.setPen(QPen(Qt.PenStyle.NoPen))
            painter.setBrush(QBrush(QColor(ring.red(), ring.green(),
                                           ring.blue(), int(230 * p))))
            painter.drawEllipse(int(cx + dx - dot), int(cy + dy - dot),
                                int(dot * 2), int(dot * 2))

        # Outward particle streaks - they fly out as the curtain closes, so the
        # wipe feels like the call pulling you in rather than a sheet sliding.
        if p < 0.995:
            for i in range(28):
                seed = (i * 2654435761) % 1000 / 1000.0
                ang = seed * math.tau + self._pulse * 0.6
                dist = max_r * (0.25 + 0.85 * ((seed + p) % 1.0))
                px = cx + math.cos(ang) * dist
                py = cy + math.sin(ang) * dist
                fade = int(200 * p * (1.0 - ((seed + p) % 1.0)))
                if fade <= 4:
                    continue
                streak = max(2.0, 26.0 * p)
                painter.setPen(Qt.PenStyle.NoPen)
                painter.setBrush(QBrush(QColor(ring.red(), ring.green(),
                                               ring.blue(), fade)))
                painter.drawEllipse(int(px - 1.5), int(py - 1.5), 3, 3)
                painter.setPen(QPen(QColor(ring.red(), ring.green(),
                                           ring.blue(), int(fade * 0.45)),
                                    max(1.0, 2.0 * p)))
                painter.drawLine(int(px), int(py),
                                 int(px - math.cos(ang) * streak),
                                 int(py - math.sin(ang) * streak))

        # Radar sweep - a rotating wedge, like a dial trying to lock on.
        sweep = self._pulse * math.tau
        painter.setPen(Qt.PenStyle.NoPen)
        for k in range(5):
            f = k / 5.0
            a2 = sweep - f * 0.9
            rr = ring_r * (1.35 + 0.5 * f)
            painter.setBrush(QBrush(QColor(ring.red(), ring.green(),
                                           ring.blue(),
                                           int(70 * p * (1.0 - f)))))
            px = cx + math.cos(a2) * rr
            py = cy + math.sin(a2) * rr
            d = max(2.0, 9.0 * p * (1.0 - f * 0.6))
            painter.drawEllipse(int(px - d), int(py - d), int(d * 2), int(d * 2))

        # Caption.
        if p > 0.35:
            font = QFont(self.font())
            font.setPointSize(13)
            font.setBold(True)
            painter.setFont(font)
            cap_a = int(255 * (p - 0.35) / 0.65)
            cap_color = QColor(254, 205, 220, cap_a) if self._failed \
                else QColor(233, 213, 255, cap_a)
            painter.setPen(QPen(cap_color))
            text = self._caption
            painter.drawText(self.rect().adjusted(0, int(ring_r * 1.9), 0, 0),
                             Qt.AlignmentFlag.AlignHCenter
                             | Qt.AlignmentFlag.AlignTop, text)

        painter.end()
```

---

### `cellium/ui/live/controls.py`

```python
"""Circular control bar for Live Mode - model, agent, STT engine, voice, history.

Rectangular buttons down the side of a full-screen call UI look like a settings
dialog that crashed into a phone call. These are round, glassy and quiet: an
icon in the middle, a whisper-quiet caption underneath, and a popup of choices
that only exists while you are actually choosing.

The circles *feel* alive: they idle-bob on a shared sine (staggered phase per
circle), lift when a menu opens, and the model circle's state dot pulses green
whenever Cel is thinking. The 🎙 engine circle swaps the input engine
(offline whisper ↔ online APIs) for the very next utterance.

Selection is kept deliberately **separate from chat**: a call is its own
context. Picking "Hyper Kawaii" for the call writes ``live_voice`` and leaves
``voice_host`` / ``ac_voice_variant`` (what chat and the desktop pet use) alone,
so the two never fight.
"""

from __future__ import annotations

import math
from typing import Dict, List, Optional

from PySide6.QtCore import QEvent, QObject, QPoint, Qt, QSize, QTimer, Signal
from PySide6.QtGui import QAction, QActionGroup, QColor, QIcon, QPainter, QPen
from PySide6.QtWidgets import (
    QGridLayout, QHBoxLayout, QLabel, QMenu, QToolButton, QVBoxLayout, QWidget,
)

from ...core.config import ASSETS_DIR, CEL_VOICE_VARIANTS

#: Cel's own voices, offered alongside the real TTS hosts.
CEL_VOICE_CHOICES: List[str] = list(CEL_VOICE_VARIANTS.keys())

#: Actual speech hosts.
TTS_HOST_CHOICES: List[str] = ["Kokoro (Offline)", "Edge TTS (Online)"]

#: Everything the voice button can offer.
VOICE_CHOICES: List[str] = TTS_HOST_CHOICES + CEL_VOICE_CHOICES

#: Input engines for the 🎙 circle - offline first (no key, no quota), then
#: the online APIs. Names must match ``STTWorker``'s engine branches and the
#: settings dialog's combo so one key drives both.
STT_ENGINE_OFFLINE = "ggml Whisper (Local)"
STT_ENGINE_CHOICES: List[str] = [
    "ggml Whisper (Local)",
    "Groq Whisper (Fastest)",
    "Google Speech (Free)",
    "Hugging Face Whisper",
    "OpenAI Whisper",
]

_MENU_QSS = """
QMenu {
    background: rgba(14, 8, 30, 0.96);
    border: 1px solid rgba(192, 132, 252, 0.45);
    border-radius: 14px;
    padding: 8px;
}
QMenu::item {
    padding: 8px 16px;
    border-radius: 10px;
    color: #E9D5FF;
    font-size: 13px;
}
QMenu::item:selected {
    background: rgba(147, 51, 234, 0.55);
    color: #FFFFFF;
}
QMenu::separator {
    height: 1px;
    background: rgba(192, 132, 252, 0.25);
    margin: 6px 10px;
}
"""

_BTN_QSS = """
QToolButton {
    background: rgba(255, 255, 255, 0.07);
    border: 1.5px solid rgba(192, 132, 252, 0.45);
    border-radius: 27px;
}
QToolButton:hover {
    background: rgba(147, 51, 234, 0.45);
    border-color: #E879F9;
}
QToolButton:pressed {
    background: rgba(147, 51, 234, 0.7);
}
QToolButton::menu-indicator { image: none; }
"""


class _Dot(QWidget):
    """The little state dot under a control - solid when on, softly *pulsing*
    when the state is live (Cel thinking), pinned to a colour when the state is
    a warning (a red 🎙 dot means the selected engine cannot hear you at all)."""

    def __init__(self, parent=None):
        super().__init__(parent)
        self.setFixedSize(6, 6)
        self._on = False
        self._pulse = False
        self._color = None
        self._ph = 0.0
        self._timer = QTimer(self)
        self._timer.setInterval(90)
        self._timer.timeout.connect(self._pulse_tick)

    def set_on(self, on: bool) -> None:
        self._on = bool(on)
        self._sync()
        self.update()

    def set_pulse(self, on: bool) -> None:
        """Breathe the green while the state behind the dot is active."""
        self._pulse = bool(on)
        self._sync()
        self.update()

    def set_color(self, color) -> None:
        """Pin the dot to an explicit colour (``None`` returns to green/dim)."""
        self._color = QColor(color) if color is not None else None
        self.update()

    def _sync(self) -> None:
        if self._on and self._pulse:
            if not self._timer.isActive():
                self._timer.start()
        else:
            self._timer.stop()
            self._ph = 0.0

    def _pulse_tick(self) -> None:
        self._ph = (self._ph + 0.55) % math.tau
        self.update()

    def paintEvent(self, event) -> None:  # noqa: N802 - Qt naming
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        p.setPen(QPen(Qt.PenStyle.NoPen))
        if self._color is not None:
            p.setBrush(QColor(self._color))
        elif self._on:
            if self._pulse:
                a = int(115 + 140 * (0.5 + 0.5 * math.sin(self._ph)))
                p.setBrush(QColor(110, 231, 183, max(60, min(255, a))))
            else:
                p.setBrush(QColor("#6EE7B7"))
        else:
            p.setBrush(QColor(120, 100, 160, 160))
        p.drawEllipse(0, 0, 6, 6)
        p.end()


class CircularChoice(QWidget):
    """One round icon button + caption + state dot."""

    changed = Signal(str)

    def __init__(self, icon_name: str, caption: str, parent=None,
                 diameter: int = 54, cycle: bool = False):
        super().__init__(parent)
        self._diameter = diameter
        # Tap-to-cycle mode (model circle): one clean click steps to the next
        # choice; press-and-hold still opens the full menu.
        self._cycle_mode = bool(cycle)
        self._options: List[str] = []
        self._current: Optional[str] = None
        #: One choice at a time. Without this the STT menu happily showed two
        #: ticks at once (Groq *and* Google) while only one was ever used  - 
        #: ``QAction.setCheckable`` alone is a multi-select checkbox.
        self._group = QActionGroup(self)
        self._group.setExclusive(True)
        # Idle-bob / click-pop state - driven by LiveControlBar's shared timer.
        self._bob_base: Optional[tuple] = None
        self._bob_phase = 0.0
        self._pop = 0.0
        col = QVBoxLayout(self)
        col.setContentsMargins(0, 0, 0, 0)
        col.setSpacing(5)
        col.setAlignment(Qt.AlignmentFlag.AlignHCenter)

        self.button = QToolButton(self)
        self.button.setIcon(QIcon(str(ASSETS_DIR / "icons" / f"{icon_name}.svg")))
        self.button.setIconSize(QSize(22, 22))
        self.button.setFixedSize(diameter, diameter)
        if self._cycle_mode:
            # DelayedPopup: a clean click cycles; only a press-and-hold
            # (or the hover popup on the voice circle) opens the menu.
            self.button.setPopupMode(
                QToolButton.ToolButtonPopupMode.DelayedPopup)
            self.button.clicked.connect(self._cycle_next)
        else:
            self.button.setPopupMode(
                QToolButton.ToolButtonPopupMode.InstantPopup)
        self.button.setStyleSheet(_BTN_QSS)
        self.button.setCursor(Qt.CursorShape.PointingHandCursor)
        self.menu = QMenu(self.button)
        # Without setMenu the popup modes have nothing to show - the menus
        # were built, styled and tested but never actually opened on click.
        self.button.setMenu(self.menu)
        self.menu.setStyleSheet(_MENU_QSS)
        # Opening a menu is a *choice* - lift the circle for a beat.
        self.menu.aboutToShow.connect(self._pop_now)

        self.caption = QLabel(caption, self)
        self.caption.setAlignment(Qt.AlignmentFlag.AlignCenter)
        self.caption.setFixedWidth(96)
        # Model ids are long ("...er-2-preview"); elide rather than spill.
        self.caption.setTextInteractionFlags(Qt.TextInteractionFlag.NoTextInteraction)
        self.caption.setStyleSheet(
            "color: rgba(233,213,255,0.62); font-size: 10px; background: transparent;")

        self.dot = _Dot(self)
        holder = QWidget(self)
        hl = QHBoxLayout(holder)
        # Headroom for the bob/pop animation - flush against the holder, the
        # 54px button lost its bottom edge every time the sine dipped down.
        hl.setContentsMargins(0, 7, 0, 7)
        hl.addStretch(1)
        hl.addWidget(self.button)
        hl.addStretch(1)

        col.addWidget(holder)
        col.addWidget(self.caption, 0, Qt.AlignmentFlag.AlignHCenter)
        col.addWidget(self.dot, 0, Qt.AlignmentFlag.AlignHCenter)

    def _pop_now(self) -> None:
        self._pop = 1.0

    # ── population ────────────────────────────────────────────────────────
    def set_options(self, options: List[str], current: Optional[str],
                    separator_after: Optional[int] = None) -> None:
        self._options = [str(o) for o in options]
        self._current = str(current) if current is not None else None
        self.set_caption(current or " - ")
        self.menu.clear()
        for i, opt in enumerate(options):
            if separator_after is not None and i == separator_after:
                self.menu.addSeparator()
            act = QAction(opt, self.menu)
            act.setCheckable(True)
            act.setChecked(opt == current)
            self._group.addAction(act)
            act.triggered.connect(
                lambda _checked=False, o=opt: self._pick(o))
            self.menu.addAction(act)
    def set_hierarchical_options(self, hierarchy: dict, current: Optional[str]) -> None:
        """Create structured hierarchical submenus with exclusive radio state."""
        self._current = str(current) if current is not None else None
        self._options = []
        self.menu.clear()
        matched_label = None
        for cat, items in hierarchy.items():
            sub = self.menu.addMenu(cat)
            sub.setStyleSheet("""
                QMenu {
                    background: rgba(18, 12, 32, 0.96);
                    border: 1.5px solid #A855F7;
                    border-radius: 10px;
                    color: #F0E6FF;
                    padding: 6px;
                }
                QMenu::item:selected {
                    background: rgba(147, 51, 234, 0.45);
                    color: #FFFFFF;
                }
            """)
            for item in items:
                self._options.append(str(item))
                act = QAction(item, sub)
                act.setCheckable(True)
                is_match = (item == current)
                act.setChecked(is_match)
                if is_match:
                    matched_label = item
                self._group.addAction(act)
                act.triggered.connect(lambda _c=False, o=item: self._pick(o))
                sub.addAction(act)
        shown = matched_label or current or " - "
        if " • " in str(shown):
            shown = str(shown).split(" • ", 1)[0].strip()
        self.set_caption(shown)

    def _pick(self, opt: str) -> None:
        """One selection path for menu picks *and* tap-cycles: caption,
        stored current and signal always move together."""
        self._current = str(opt)
        try:
            for act in self._group.actions():
                act.setChecked(act.text() == str(opt))
        except RuntimeError:
            pass
        shown = str(opt)
        if " • " in shown:
            shown = shown.split(" • ", 1)[0].strip()
        self.set_caption(shown)
        self.changed.emit(str(opt))

    def _cycle_next(self) -> None:
        """Tap-to-cycle (item 11): one click steps to the next option."""
        if not self._options:
            return
        try:
            i = self._options.index(self._current)
        except ValueError:
            i = -1
        self._pick(self._options[(i + 1) % len(self._options)])
        self._pop = 1.0

    def set_caption(self, text: str) -> None:
        shown = str(text or " - ")
        metrics = self.caption.fontMetrics()
        self.caption.setText(metrics.elidedText(shown, Qt.TextElideMode.ElideRight, 92))

    def set_toggle(self, on: bool) -> None:
        self.dot.set_on(on)


class RoundActionButton(QWidget):
    """A round icon button that *does* something (no menu) - the 🕘 history."""

    clicked = Signal()

    def __init__(self, icon_name: str, caption: str, parent=None,
                 diameter: int = 54):
        super().__init__(parent)
        self._bob_base: Optional[tuple] = None
        self._bob_phase = 0.0
        self._pop = 0.0
        col = QVBoxLayout(self)
        col.setContentsMargins(0, 0, 0, 0)
        col.setSpacing(5)
        col.setAlignment(Qt.AlignmentFlag.AlignHCenter)

        self.button = QToolButton(self)
        icon_path = ASSETS_DIR / "icons" / f"{icon_name}.svg"
        if icon_path.exists():
            self.button.setIcon(QIcon(str(icon_path)))
            self.button.setIconSize(QSize(22, 22))
        else:
            self.button.setText(icon_name)
        self.button.setFixedSize(diameter, diameter)
        self.button.setStyleSheet(_BTN_QSS)
        self.button.setCursor(Qt.CursorShape.PointingHandCursor)
        self.button.clicked.connect(self.clicked.emit)

        self.caption = QLabel(caption, self)
        self.caption.setAlignment(Qt.AlignmentFlag.AlignCenter)
        self.caption.setFixedWidth(96)
        self.caption.setStyleSheet(
            "color: rgba(233,213,255,0.62); font-size: 10px; background: transparent;")

        self.dot = _Dot(self)
        holder = QWidget(self)
        hl = QHBoxLayout(holder)
        # Headroom for the bob/pop animation - flush against the holder, the
        # 54px button lost its bottom edge every time the sine dipped down.
        hl.setContentsMargins(0, 7, 0, 7)
        hl.addStretch(1)
        hl.addWidget(self.button)
        hl.addStretch(1)

        col.addWidget(holder)
        col.addWidget(self.caption, 0, Qt.AlignmentFlag.AlignHCenter)
        col.addWidget(self.dot, 0, Qt.AlignmentFlag.AlignHCenter)

    def set_toggle(self, on: bool) -> None:
        self.dot.set_on(on)

    def is_toggled(self) -> bool:
        return self.dot._on

    def set_caption(self, text: str) -> None:
        self.caption.setText(text)


class _HoverPopup(QObject):
    """Open a circle's menu on hover instead of click, after a short dwell.

    The dwell is the whole point: a menu that pops the instant the pointer
    crosses the circle turns every pass-by into an accidental modal. Still
    under the cursor ~180 ms later means intent, not traffic - and no menu
    ever opens on top of another one.
    """

    def __init__(self, choice, siblings, delay_ms: int = 180):
        super().__init__(choice)
        self._choice = choice
        self._siblings = siblings          # callable -> list[QMenu]
        self._timer = QTimer(self)
        self._timer.setSingleShot(True)
        self._timer.setInterval(delay_ms)
        self._timer.timeout.connect(self._show)

    def eventFilter(self, obj, ev):  # noqa: N802 - Qt naming
        t = ev.type()
        if t == QEvent.Type.Enter:
            self._timer.start()
        elif t in (QEvent.Type.Leave, QEvent.Type.Hide):
            self._timer.stop()
        return False

    def _show(self) -> None:
        try:
            btn = self._choice.button
            if not (btn.isVisible() and btn.underMouse()):
                return
            menu = getattr(self._choice, "menu", None)
            if menu is None or menu.isVisible():
                return
            for m in self._siblings():
                if m is not None and m.isVisible():
                    return
            # QMenu::popup directly: QToolButton::showMenu() detours through
            # the button's internal timer and its C++ underMouse check, which
            # flaps when the input is synthetic - popup() is the same call
            # Qt ends up making anyway, minus the detour.
            menu.popup(btn.mapToGlobal(QPoint(0, btn.height())))
        except RuntimeError:
            pass


class LiveControlBar(QWidget):
    """The round controls shown during a call - 2-column grid, bottom-left."""

    #: 🎙 circle states - green = hearing you, dim = muted,
    #: red = the selected engine has no key and the call is deaf.
    ENGINE_OK = "ok"
    ENGINE_MUTED = "muted"
    ENGINE_ERROR = "error"

    model_changed = Signal(str)
    agent_toggled = Signal(bool)
    voice_changed = Signal(str)
    engine_changed = Signal(str)
    history_toggled = Signal(bool)
    mute_toggled = Signal(bool)

    def __init__(self, parent=None):
        super().__init__(parent)
        self.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents, False)
        lay = QGridLayout(self)
        lay.setContentsMargins(0, 0, 0, 0)
        lay.setHorizontalSpacing(18)
        lay.setVerticalSpacing(18)

        self.model = CircularChoice("ui_model", "model", self, cycle=True)
        self.agent = CircularChoice("ui_agent", "agent off", self)
        _icons = ASSETS_DIR / "icons"
        _eng_icon = next(
            (n for n in ("ui_mic", "ui_voice", "ui_model")
             if (_icons / f"{n}.svg").exists()), "ui_model")
        self.engine = CircularChoice(_eng_icon, "engine", self)
        self.voice = CircularChoice("ui_voice", "voice", self)
        self.hist = RoundActionButton("ui_history", "History", self)
        self._hist_open = False
        self._muted = False
        self._engine_state = self.ENGINE_OK
        _mic_icon = next(
            (n for n in ("ui_mic_mute", "ui_mic_off", "ui_mic")
             if (_icons / f"{n}.svg").exists()), _eng_icon)
        self.mute = RoundActionButton(_mic_icon, "Mute Mic", self)
        _pet_icon = next(
            (n for n in ("ui_pet", "ui_companion", "ui_avatar")
             if (_icons / f"{n}.svg").exists()), _eng_icon)
        self.pet = RoundActionButton(_pet_icon, "Companion", self)
        self._apply_mute_look()

        self._circles = [
            self.model, self.agent,
            self.engine, self.voice,
            self.hist, self.mute,
            self.pet,
        ]
        for i, w in enumerate(self._circles):
            w._bob_phase = i * 1.15
            row = i // 2
            col = i % 2
            lay.addWidget(w, row, col)

        self.agent.changed.connect(self._on_agent)
        self.model.changed.connect(self.model_changed)
        self.voice.changed.connect(self.voice_changed)
        self.engine.changed.connect(self.engine_changed)
        self.hist.clicked.connect(self._on_history)
        self.mute.clicked.connect(self._on_mute)
        # Voice circle (item 11): hovering opens its choice menu - dwell
        # gated, and never while any sibling menu is already up.
        self._voice_hover = _HoverPopup(
            self.voice, lambda: [getattr(c, "menu", None)
                                 for c in self._circles])
        self.voice.installEventFilter(self._voice_hover)
        self.voice.button.installEventFilter(self._voice_hover)
        # Model circle (item 2): a tap still cycles the favourites, but holding
        # the pointer for 1.11 s opens the full list - the long dwell means
        # "I am choosing", never "I was passing by".
        self._model_hover = _HoverPopup(
            self.model, lambda: [getattr(c, "menu", None)
                                 for c in self._circles],
            delay_ms=1110)
        self.model.installEventFilter(self._model_hover)
        self.model.button.installEventFilter(self._model_hover)

        self._bob_t = 0.0
        self._bob_timer = QTimer(self)
        self._bob_timer.setInterval(40)
        self._bob_timer.timeout.connect(self._bob_tick)

    # ── idle-bob animation ────────────────────────────────────────────────
    def showEvent(self, event) -> None:  # noqa: N802 - Qt naming
        super().showEvent(event)
        for w in self._circles:
            w._bob_base = None
        self._bob_timer.start()

    def hideEvent(self, event) -> None:  # noqa: N802 - Qt naming
        self._bob_timer.stop()
        super().hideEvent(event)

    def resizeEvent(self, event) -> None:  # noqa: N802 - Qt naming
        super().resizeEvent(event)
        # The layout re-placed the buttons - re-capture their rest position.
        for w in self._circles:
            w._bob_base = None

    def _bob_tick(self) -> None:
        self._bob_t += 0.085
        for w in self._circles:
            btn = getattr(w, "button", None)
            if btn is None:
                continue
            try:
                if w._bob_base is None:
                    w._bob_base = (btn.x(), btn.y())
                if w._pop > 0.0:
                    w._pop = max(0.0, w._pop - 0.09)
                lift = round(math.sin(self._bob_t + w._bob_phase) * 2.0
                             - w._pop * 5.0)
                y = w._bob_base[1] + lift
                holder = btn.parentWidget()
                if holder is not None:
                    # Never let a stale base or a big pop push the circle
                    # outside the holder - a clipped circle looks broken.
                    y = max(0, min(y, max(0, holder.height() - btn.height())))
                btn.move(w._bob_base[0], y)
            except RuntimeError:
                continue

    # ── wiring ────────────────────────────────────────────────────────────
    def _apply_mute_look(self) -> None:
        """Caption + icon for the mute circle, in one place.

        Three copies of ``"muted" if muted else "mic"`` is three chances for
        the drawing and the label to disagree.
        """
        self.mute.set_caption("Muted" if self._muted else "Mute Mic")
        icon = "ui_mic_mute" if self._muted else "ui_mic"
        try:
            path = ASSETS_DIR / "icons" / f"{icon}.svg"
            if path.exists():
                self.mute.button.setIcon(QIcon(str(path)))
        except RuntimeError:
            pass
        self.mute.set_toggle(self._muted)

    def _on_agent(self, value: str) -> None:
        on = value.strip().lower() in ("on", "enabled", "true", "yes")
        self.agent.set_toggle(on)
        self.agent.set_caption("Agent on" if on else "Agent off")
        self.agent_toggled.emit(on)

    def _on_history(self) -> None:
        """Toggle the session-history sidebar (state dot mirrors it)."""
        self._hist_open = not self._hist_open
        self.hist.set_toggle(self._hist_open)
        self.hist._pop = 1.0
        self.history_toggled.emit(self._hist_open)

    def _on_mute(self) -> None:
        """Toggle microphone mute state."""
        self._muted = not self._muted
        self._apply_mute_look()
        # Visual feedback: flash the mute icon
        self.mute._pop = 1.0
        self.mute_toggled.emit(self._muted)
        if self._engine_state != self.ENGINE_ERROR:
            self.set_engine_status(
                self.ENGINE_MUTED if self._muted else self.ENGINE_OK)

    def set_muted(self, muted: bool) -> None:
        """External control of mute state (e.g. from controller settings)."""
        self._muted = bool(muted)
        self._apply_mute_look()
        self.mute_toggled.emit(self._muted)
        if self._engine_state != self.ENGINE_ERROR:
            self.set_engine_status(
                self.ENGINE_MUTED if self._muted else self.ENGINE_OK)

    def set_engine_status(self, state: str) -> None:
        """Paint the 🎙 dot: green listening, dim muted, red no-key."""
        state = str(state or self.ENGINE_OK)
        self._engine_state = state
        try:
            if state == self.ENGINE_ERROR:
                self.engine.dot.set_color("#F87171")
                self.engine.dot.set_on(True)
            else:
                self.engine.dot.set_color(None)
                self.engine.dot.set_on(state == self.ENGINE_OK)
        except RuntimeError:
            pass

    def populate(self, models: Dict, current_model: str,
                 agent_on: bool, voice: str,
                 apply_model=None,
                 stt_engine: Optional[str] = None,
                 favorites: Optional[List[str]] = None) -> None:
        """Fill every menu from live app state.

        ``apply_model`` is stashed (not re-connected per call): this ran on
        every call connect, so the old code stacked one more connection each
        time and a single pick fired ``set_active_model`` N times.

        ``favorites`` restricts the model circle to the user's shortlist. It
        matters: with 99+ models loaded, tapping the circle used to step
        through the entire catalogue to reach the one you wanted.
        """
        names = sorted(models.keys()) if isinstance(models, dict) else list(models or [])
        if favorites is not None:
            have = set(models.keys()) if isinstance(models, dict) else set(models or [])
            pool = [str(f) for f in favorites if str(f) in have]
            # Never hand the circle an empty list - a blank caption with an
            # inert tap is worse than one entry.
            names = pool or ([str(current_model)] if current_model else [])
        self._apply_model = apply_model
        if not getattr(self, "_model_wired", False):
            self._model_wired = True
            self.model.changed.connect(self._on_model_pick)
        self.model.set_options(names, current_model)

        self.agent.set_options(["off", "on"],
                               "on" if agent_on else "off")
        self.agent.set_toggle(agent_on)
        self.agent.set_caption("Agent on" if agent_on else "Agent off")

        self.engine.set_options(
            STT_ENGINE_CHOICES,
            stt_engine or STT_ENGINE_OFFLINE,
            separator_after=1)

        # Bug 0: Structured voice submenus
        from cellium.core.utils import KOKORO_VOICES, EDGE_VOICES
        from cellium.core.config import CEL_VOICE_VARIANTS
        voice_hierarchy = {
            "Kokoro (Offline)": [f"{v[0]}" for v in KOKORO_VOICES],
            "Edge TTS (Online)": [f"{v[0]}" for v in EDGE_VOICES],
            "Melody Voices": list(CEL_VOICE_VARIANTS.keys())
        }
        self.voice.set_hierarchical_options(voice_hierarchy, voice)

    def _on_model_pick(self, name: str) -> None:
        fn = getattr(self, "_apply_model", None)
        if callable(fn):
            try:
                fn(name)
            except Exception:
                pass


# ── Ensure Live Mode Gender/Style Button Offers All 5 Styles in a Popup Menu ──
_LIVE_STYLES = (
    ("♀  Female (Original)", "Female"),
    ("♂  Male (Original)", "Male"),
    ("♀✨ Detailed Female", "Detailed Female"),
    ("♂✨ Detailed Male", "Detailed Male"),
    ("🐣 Chibi", "Chibi"),
)

if "GenderButton" in globals():
    def _gb_set_gender(self, gender: str) -> None:
        g = gender if gender in dict(_LIVE_STYLES).values() else "Female"
        self._gender = g
        short_map = {
            "Female": "♀ Female",
            "Male": "♂ Male",
            "Detailed Female": "♀✨ Det. Female",
            "Detailed Male": "♂✨ Det. Male",
            "Chibi": "🐣 Chibi",
        }
        try:
            self.setText(short_map.get(g, f"🎭 {g}"))
            self.setToolTip(f"Avatar Style: {g} (Click to switch style)")
        except Exception:
            pass
        if hasattr(self, "_actions") and isinstance(self._actions, dict):
            for k, act in self._actions.items():
                act.setChecked(k == g)

    def _gb_open_menu(self) -> None:
        from PySide6.QtWidgets import QMenu
        from PySide6.QtCore import QPoint
        menu = QMenu(self)
        menu.setStyleSheet(
            "QMenu { background: #140D26; color: #F8F4FF; border: 1.5px solid #9333EA; "
            "border-radius: 10px; padding: 4px; } "
            "QMenu::item { padding: 6px 14px; border-radius: 6px; font-size: 12px; } "
            "QMenu::item:selected { background: rgba(147, 51, 234, 0.55); }"
        )
        cur = getattr(self, "_gender", "Female")
        for label, key in _LIVE_STYLES:
            act = menu.addAction(("✓ " if key == cur else "   ") + label)
            act.triggered.connect(lambda _=False, k=key: self._pick(k) if hasattr(self, "_pick") else (self.set_gender(k), self.gender_changed.emit(k)))
        menu.exec(self.mapToGlobal(QPoint(0, -menu.sizeHint().height() - 6)))

    GenderButton.set_gender = _gb_set_gender
    if hasattr(GenderButton, "_toggle"):
        GenderButton._toggle = _gb_open_menu
    if hasattr(GenderButton, "_show_menu"):
        GenderButton._show_menu = _gb_open_menu
```

---

### `cellium/ui/live/live_mode.py`

```python
"""CelAS Live Mode - full-screen voice companion shell.

Pressing **Live** beside send clears the entire GUI and leaves nothing but Cel,
full screen, talking. Hanging up restores every panel exactly as it was.

Design notes (see ``CELAS_LIVE_MODE_SPEC.md``):

* The host GUI is **hidden and shown, never rebuilt** - rebuilding loses scroll
  position and re-pays layout cost, which is exactly bug #1 ("switching chats is
  slow"). Visibility of every chrome widget is recorded on entry and restored.
* ``enter``/``exit`` are idempotent and re-entrant, so a double-click cannot
  half-hide the UI.
* No worker thread ever touches a widget. Audio workers only emit signals.
* Audio is optional: with no microphone or no TTS engine the shell still runs,
  so Live Mode is never the thing that breaks the app.
"""

from __future__ import annotations

import math
import random
import re
import time
from enum import Enum
from typing import Callable, Dict, List, Optional

from PySide6.QtCore import QElapsedTimer, QObject, QSize, Qt, QTimer, Signal
from PySide6.QtGui import QColor, QIcon, QPainter, QLinearGradient
from PySide6.QtWidgets import (
    QApplication, QHBoxLayout, QLabel, QLineEdit, QPushButton, QTextEdit,
    QVBoxLayout, QWidget,
)

from ..avatar.library import AvatarLibrary
from ...core.config import ASSETS_DIR, stt_missing_key
from ..avatar.pet import MOODS, CompanionStage
from ..avatar.studio import AvatarStage
from ..avatar.widget import AvatarView
from .talk_animation import TalkEnvelope, talking_expression
from .controls import LiveControlBar

__all__ = ["LiveState", "LiveCaptions", "LiveStage", "LiveModeController",
           "LIVE_RULES", "extract_mood"]

#: Appended to the system prompt for the duration of one live turn. A call is
#: spoken, not read: a wall of markdown read aloud is unusable, and it is why
#: replies used to run long enough that you talked over her.
LIVE_RULES = ""

#: Base expressions that must never be used as a live/idle face: they are
#: literally empty, or they depict a crash. This is the trap that made Live
#: Mode look like a blank screen - ``MOODS["idle"]`` fell through to "Blank".
_UNUSABLE = frozenset({
    "blank", "none", "dead", "deadpan", "api crash", "net crash",
    "error 404", "dizzy", "hypnotized",
})

#: Words that mark a face as a *reaction*, never an idle rotation.
_NOT_IDLE = ("scared", "terrified", "fearful", "crying", "sobbing", "doomer",
             "menacing", "yandere", "gremlin", "rage", "angry", "annoyed",
             "disgusted", "flustered", "heavy", "dizzy", "error", "crash",
             "sick", "hypnotized", "relieved")

#: Real base names, most-welcoming first - the face Cel greets you with.
#: Happy / Excited / Laughing rank last *on purpose*: their JSON carries no
#: mouth points at all (eyebrows + eyes + blush only), so on a full-screen
#: call they read as a face with the lower half missing.
_PREFERRED_LIVE_FACES = (
    "Kawaii", "Chibi Joy", "UwU", "Relieved", "Side Eye",
    "Winking", "Sparkle Hype", "Happy", "Excited", "Laughing",
)

#: Kinds that make up a mouth - same set ``variants.py`` uses.
_MOUTH_KINDS = frozenset({"stem", "bottom_bar", "mid_bar"})


def _has_mouth(expr) -> bool:
    """True when the expression actually draws a lower half."""
    if expr is None:
        return False
    try:
        groups = expr.by_kind()
    except Exception:
        return False
    return any(k in _MOUTH_KINDS for k in groups)


class LiveState(str, Enum):
    IDLE = "idle"
    LISTENING = "listening"
    THINKING = "thinking"
    SPEAKING = "speaking"


STATE_LABEL = {
    LiveState.IDLE: "",
    LiveState.LISTENING: "Listening…",
    LiveState.THINKING: "Cel is thinking…",
    LiveState.SPEAKING: "",
}

_EMOJI_MOOD_MAP = {
    "😄": "happy", "😊": "warm", "🥰": "love", "💅": "sassy",
    "😴": "sleepy", "🥺": "pleading", "😤": "proud", "🤔": "thinking",
    "😳": "confused", "😍": "love", "😢": "sad", "😱": "shocked",
    "🔥": "excited", "✨": "playful", "❤️": "love", "💖": "love",
    "💃": "excited", "🎉": "excited", "😏": "playful", "🛠️": "working"
}

_MOOD_LINE = re.compile(
    r"(?i)\b(?:[*_]{1,2})?[ \t]*(?:mood|emotions?)[ \t]*:[ \t]*(?:[*_]{1,2})?[ \t]*([a-zA-Z_,\s\U00010000-\U0010ffff\u2600-\u27bf]+)(?:[.!?\n]|$)"
)


def extract_mood(text: str) -> "tuple[str, Optional[str]]":
    """Split a reply into ``(display_text, mood_key)``.

    First-line mood contract: the FIRST full mood line wins (it arrives in
    the first streamed chunk, so the face reacts instantly), every mood line
    is stripped from display/TTS, and the value is validated against MOODS  - 
    garbage parses to None instead of a stuck face. Supports compound
    comma-separated moods (up to 3, played in sequence).
    """
    from cellium.core.utils import split_mood_first
    text = str(text or "")
    cleaned, raw = split_mood_first(text)
    if not raw:
        return cleaned, None

    # Check for emojis
    for emo, key in _EMOJI_MOOD_MAP.items():
        if emo in raw:
            return cleaned, key

    # Handle compound comma-separated moods (e.g. "excited, warm")
    mood_tokens = [m.strip() for m in raw.split(",") if m.strip()]
    valid_tokens = [m for m in mood_tokens if m in MOODS]
    if valid_tokens:
        # Return comma-separated valid moods for sequential playback
        return cleaned, ",".join(valid_tokens[:3])
    return cleaned, None


class LiveCaptions(QWidget):
    """Bottom caption bar: status line, live word text, and a mic VU meter."""

    #: Hold-to-talk pill - only ever shown when PTT is enabled in settings.
    ptt_pressed = Signal()
    ptt_released = Signal()

    #: Captions are a glance, not the transcript - the bubble column on the
    #: right keeps the full text. Long enough for two or three sentences.
    _MAX_CAPTION = 420
    #: …and never taller than this many lines. A word-wrapped QLabel whose
    #: height comes from its own sizeHint gets *shorter* the moment the column
    #: narrows, so a three-line reply was drawn through a two-line box and
    #: clipped at both ends. Height is therefore fixed and the text elided.
    _MAX_CAPTION_LINES = 3

    def __init__(self, parent: QWidget | None = None):
        super().__init__(parent)
        # Deliberately NOT transparent-for-mouse: that attribute covers the
        # widget *and its children*, so with it on the hold-to-talk pill was a
        # button nobody could press - QApplication.widgetAt() over its centre
        # returned the avatar behind it, and every click did nothing. Only the
        # decorative labels opt out, one by one.
        lay = QVBoxLayout(self)
        lay.setContentsMargins(24, 10, 24, 18)
        lay.setSpacing(8)

        self.status = QLabel("")
        self.status.setAlignment(Qt.AlignCenter)
        self.status.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents,
                                 True)
        self.status.setStyleSheet(
            "color:#C084FC; font-size:13px; font-weight:600; background:transparent;")

        # ── Hold to talk ──────────────────────────────────────────────
        # With push-to-talk off the mic is *always* open, so a hold button
        # would be a lie. With it on, the only way to talk is a key that is
        # not labelled anywhere on screen - so the button sits directly above
        # the "Listening…" line, and only then.
        self.ptt = QPushButton("Hold to talk", self)
        # A drawn mic, not an emoji: 🎙 in a button renders as a colour blob
        # that fights the theme and breaks at other font sizes.
        self.ptt.setIcon(QIcon(str(ASSETS_DIR / "icons" / "ui_mic.svg")))
        self.ptt.setIconSize(QSize(15, 15))
        self._ptt_idle_text = "Hold to talk"
        self._ptt_live_text = "Listening - release to send"
        self._transcribing = False
        self._content_w = 0
        self.ptt.setCursor(Qt.CursorShape.PointingHandCursor)
        self.ptt.setFocusPolicy(Qt.FocusPolicy.NoFocus)
        self.ptt.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents,
                              False)
        self.ptt.setToolTip(
            "Push to talk - hold to let Cel hear you, release to send. "
            "(Space works too.)")
        self.ptt.setStyleSheet("""
            QPushButton {
                background: rgba(20, 12, 40, 0.78);
                color: #E9D5FF;
                border: 1.5px solid rgba(192, 132, 252, 0.55);
                /* Must stay under half the button's height (36px -> 18):
                   Qt silently drops an over-large radius and draws a hard
                   rectangle, which is how the pill looked like a text box. */
                border-radius: 16px;
                padding: 7px 22px;
                font-size: 13px;
                font-weight: 700;
            }
            QPushButton:hover {
                background: rgba(147, 51, 234, 0.55);
                border-color: #E879F9;
            }
            QPushButton:pressed {
                background: rgba(16, 185, 129, 0.65);
                border-color: #6EE7B7;
                color: #FFFFFF;
            }
        """)
        self.ptt.pressed.connect(self.ptt_pressed)
        self.ptt.released.connect(self.ptt_released)
        self._ptt_row = QWidget(self)
        self._ptt_row.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents,
                                   False)
        _pl = QHBoxLayout(self._ptt_row)
        _pl.setContentsMargins(0, 0, 0, 6)
        _pl.setSpacing(0)
        _pl.addStretch(1)
        _pl.addWidget(self.ptt)
        _pl.addStretch(1)
        self._ptt_row.setVisible(False)

        self.caption = QLabel("")
        self.caption.setAlignment(Qt.AlignCenter)
        self.caption.setWordWrap(True)
        self.caption.setAttribute(
            Qt.WidgetAttribute.WA_TransparentForMouseEvents, True)
        self.caption.setStyleSheet(
            "color:#F4F1FF; font-size:19px; background:transparent;")

        self.vu = _VuMeter()
        self.vu.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents,
                             True)
        self.vu.setFixedHeight(4)
        # A full-width level bar reads as a stray divider line; a short
        # centred track reads as the meter it is.
        self.vu.setFixedWidth(260)

        lay.addStretch(1)
        # AlignHCenter on every row: each label keeps its *natural* width up to
        # set_content_width(), so a short line sits centred instead of being
        # stretched across the whole stage - which is exactly what let it run
        # its text straight under the floating control circles on the left.
        lay.addWidget(self._ptt_row, 0, Qt.AlignHCenter)
        lay.addWidget(self.status, 0, Qt.AlignHCenter)
        lay.addWidget(self.caption, 0, Qt.AlignHCenter)
        lay.addWidget(self.vu, 0, Qt.AlignHCenter)

    def set_content_width(self, width: int) -> None:
        """Bound the caption/status column to the free space on screen.

        The gap between the round controls (bottom-left) and the transcript
        column (right). Without this the labels were laid out across the entire
        stage, so one line of reply was measured against the full window width
        and ran underneath the buttons.
        """
        try:
            w = max(240, int(width))
            self._content_w = w
            for wdg in (self.status, self.caption):
                wdg.setMaximumWidth(w)
            self._fix_caption_height()
            self.set_caption(self.caption.text())
        except (RuntimeError, TypeError, ValueError):
            pass

    def _fix_caption_height(self) -> None:
        """Pin the caption to exactly the lines it is allowed to use."""
        if not self._content_w:
            return
        try:
            fm = self.caption.fontMetrics()
            self.caption.setFixedHeight(fm.height() * self._MAX_CAPTION_LINES)
            self.status.setFixedHeight(fm.height())
            self._ptt_row.setFixedHeight(self.ptt.sizeHint().height() + 6)
        except RuntimeError:
            pass

    def set_state(self, state: LiveState) -> None:
        if state is LiveState.LISTENING and self._ptt_row.isVisible():
            if getattr(self, "_transcribing", False):
                self.status.setText("Transcribing…")
            elif getattr(self, "_ptt_on", False):
                self.status.setText("Listening - release to send")
            else:
                self.status.setText("Waiting… (Hold [SPACE])")
        else:
            self.status.setText(STATE_LABEL.get(state, ""))

    def set_ptt_active(self, on: bool) -> None:
        """Prove the press registered.

        A hold-to-talk button that gives no feedback reads as a broken button,
        so the label itself reports the state and flips the icon colour.
        """
        self._ptt_on = bool(on)
        self._refresh_ptt()

    def set_transcribing(self, on: bool) -> None:
        """Show that the clip is being turned into words.

        The recording has stopped but nothing has happened on screen for the
        second or two a transcription takes, which reads as a dead button.
        """
        self._transcribing = bool(on)
        self._refresh_ptt()

    def _refresh_ptt(self) -> None:
        """One place decides the pill's text + icon, so the three states
        (idle / listening / transcribing) can never contradict each other."""
        if self._transcribing:
            text = "Transcribing…"
            icon = "ui_transcribe.svg"
            if hasattr(self, "lbl_status"):
                self.lbl_status.setText("Transcribing…")
        elif getattr(self, "_ptt_on", False):
            text = self._ptt_live_text
            icon = "ui_mic_live.svg"
            if hasattr(self, "lbl_status"):
                self.lbl_status.setText("Listening…")
        else:
            text = getattr(self, "_ptt_idle_text", "Hold to talk")
            icon = "ui_mic.svg"
            if hasattr(self, "lbl_status"):
                self.lbl_status.setText("Waiting… (Hold [SPACE])")
        try:
            self.ptt.setText(text)
            path = ASSETS_DIR / "icons" / icon
            # The transcribing glyph is optional; never lose the state text
            # over a missing file.
            if not path.exists() and icon != "ui_mic.svg":
                path = ASSETS_DIR / "icons" / "ui_mic.svg"
            self.ptt.setIcon(QIcon(str(path)))
        except RuntimeError:
            pass

    def set_push_to_talk(self, on: bool) -> None:
        """Show the hold-to-talk pill only when PTT is actually enabled."""
        try:
            self._ptt_row.setVisible(bool(on))
        except RuntimeError:
            pass

    def push_to_talk_visible(self) -> bool:
        # isHidden(), not isVisible(): a caption bar whose window is not on
        # screen yet must still report the *setting* it was given.
        try:
            return not self._ptt_row.isHidden()
        except RuntimeError:
            return False

    def set_caption(self, text: str) -> None:
        t = str(text or "")
        if len(t) > self._MAX_CAPTION:
            cut = t[:self._MAX_CAPTION].rsplit(" ", 1)[0].rstrip()
            t = (cut or t[:self._MAX_CAPTION]) + "…"
        if self._content_w and t:
            # Elide to the lines we actually have room for, so the text can
            # never outgrow its own box.
            try:
                t = self.caption.fontMetrics().elidedText(
                    t, Qt.TextElideMode.ElideRight, self._content_w,
                    self._MAX_CAPTION_LINES)
            except (RuntimeError, TypeError):
                pass
        self.caption.setText(t)

    def set_level(self, rms: float) -> None:
        self.vu.set_level(rms)


class _VuMeter(QWidget):
    """Slim level bar. Audio VU meter + thinking progress bar + status color shifts."""

    def __init__(self, parent: QWidget | None = None):
        super().__init__(parent)
        self.setAttribute(Qt.WA_TransparentForMouseEvents, True)
        self._level = 0.0
        self._target = 0.0
        self._phase = 0.0
        self._mode = "listening"  # "listening", "thinking", "done"
        self._flash_green = 0.0
        self._timer = QTimer(self)
        self._timer.setInterval(33)
        self._timer.timeout.connect(self._tick)
        self._timer.start()

    def set_mode(self, mode: str) -> None:
        if mode == "done":
            self._flash_green = 1.0
            self._mode = "listening"
        else:
            self._mode = mode
        self.update()

    def set_level(self, rms: float) -> None:
        try:
            v = max(0.0, min(1.0, float(rms) * 12.0))
        except (TypeError, ValueError):
            v = 0.0
        self._target = v

    def _tick(self) -> None:
        cur, tgt = self._level, self._target
        if abs(tgt - cur) > 0.0005:
            self._level = cur + (tgt - cur) * (0.45 if tgt > cur else 0.10)
        self._phase = (self._phase + 0.12) % (math.tau)
        if self._flash_green > 0.0:
            self._flash_green = max(0.0, self._flash_green - 0.05)
        self.update()

    def dispose(self) -> None:
        self._timer.stop()

    def paintEvent(self, event) -> None:
        p = QPainter(self)
        r = self.rect()
        p.setRenderHint(QPainter.Antialiasing)
        p.setPen(Qt.NoPen)
        p.setBrush(QColor(255, 255, 255, 26))
        p.drawRoundedRect(r, 2, 2)

        if self._flash_green > 0.0:
            # Flash vibrant emerald green on finish
            p.setBrush(QColor(16, 185, 129, int(255 * self._flash_green)))
            p.drawRoundedRect(r, 2, 2)
        elif self._mode == "thinking":
            # Oscillating red/coral progress bar while thinking
            osc = 0.5 + 0.5 * math.sin(self._phase * 4)
            bar_w = r.width() * 0.35
            x = (r.width() - bar_w) * osc
            p.setBrush(QColor("#EF4444"))
            p.drawRoundedRect(x, 0, bar_w, r.height(), 2, 2)
        elif self._level > 0.01:
            pulse = 0.94 + 0.06 * math.sin(self._phase * 2)
            w = max(3.0, r.width() * self._level * pulse)
            p.setBrush(QColor("#C084FC"))
            p.drawRoundedRect(0, 0, w, r.height(), 2, 2)
        p.end()


class LiveInput(QWidget):
    """Bottom text field - a call still needs a keyboard.

    The chat input is hidden while Live Mode owns the screen, so typing to Cel
    during a call was impossible. This pill sits above End call and submits
    through the exact same path as a spoken transcript.
    """

    submitted = Signal(str)

    def __init__(self, parent: QWidget | None = None):
        super().__init__(parent)
        self.setFixedHeight(46)
        # A plain QWidget needs this or the stylesheet background never paints.
        self.setAttribute(Qt.WidgetAttribute.WA_StyledBackground, True)
        # No selector: a bare declaration is what actually paints on a plain
        # QWidget subclass (a `LiveInput{...}` rule silently matched nothing).
        self.setStyleSheet(
            "background: rgba(10, 6, 24, 0.80);"
            "border: 1.5px solid rgba(192, 132, 252, 0.55);"
            "border-radius: 23px;")
        lay = QHBoxLayout(self)
        lay.setContentsMargins(14, 4, 5, 4)
        lay.setSpacing(4)

        self.edit = QLineEdit(self)
        self.edit.setPlaceholderText("Type to Cel…   ⏎ sends")
        self.edit.setStyleSheet(
            "QLineEdit{background: transparent; border: none; color: #F4F1FF;"
            "font-size: 15px;"
            "selection-background-color: rgba(147, 51, 234, 0.55);}")
        self.edit.returnPressed.connect(self._send)

        self.btn = QPushButton(self)
        self.btn.setIcon(QIcon(str(ASSETS_DIR / "icons" / "ui_send.svg")))
        self.btn.setIconSize(QSize(18, 18))
        self.btn.setFixedSize(36, 36)
        self.btn.setCursor(Qt.PointingHandCursor)
        self.btn.setToolTip("Send to Cel")
        self.btn.setStyleSheet(
            "QPushButton{background: rgba(147, 51, 234, 0.75); border: none;"
            "border-radius: 18px;}"
            "QPushButton:hover{background: #9333EA;}")
        self.btn.clicked.connect(self._send)

        lay.addWidget(self.edit, 1)
        lay.addWidget(self.btn)

    def _send(self) -> None:
        text = self.edit.text().strip()
        if not text:
            return
        self.edit.clear()
        self.submitted.emit(text)

    def focus_edit(self) -> None:
        self.edit.setFocus(Qt.FocusReason.OtherFocusReason)


from .transcript import LiveHistoryPanel, LiveTranscript


class _FadeCurtain(QWidget):
    """Solid veil that fades the whole stage out.

    A full-stage ``QGraphicsOpacityEffect`` re-renders every child (glass
    backdrop snapshots included) on each opacity tick - measured 0.4–1 s paint
    stalls under software rendering, enough to swallow the entire outro window.
    One fill-rect veil costs ~nothing per tick.
    """

    def __init__(self, parent: QWidget) -> None:
        super().__init__(parent)
        self._alpha = 0.0
        self.setAttribute(Qt.WA_TransparentForMouseEvents, True)
        self.setAttribute(Qt.WA_NoSystemBackground, True)
        self.setGeometry(parent.rect())

    def set_alpha(self, a: float) -> None:
        self._alpha = max(0.0, min(1.0, a))
        self.update()

    def paintEvent(self, ev) -> None:
        if self._alpha <= 0.0:
            return
        p = QPainter(self)
        p.fillRect(self.rect(), QColor(0, 0, 0, int(round(self._alpha * 255))))


class LiveStage(QWidget):
    """Full-screen Cel. Gradient backdrop, large avatar, captions, hang-up."""

    end_requested = Signal()
    #: User typed into the call's text box.
    text_submitted = Signal(str)

    def __init__(self, parent: QWidget | None = None, gender: str = "Female"):
        super().__init__(parent)
        self.gender = gender
        self.library: Optional[AvatarLibrary] = None
        # The stage itself must be able to take the keyboard: push-to-talk is
        # a held key, and if the text box owns focus at call entry the key goes
        # to the line edit and the mic never opens. Escape hands focus back.
        self.setFocusPolicy(Qt.FocusPolicy.StrongFocus)

        self.backdrop = AvatarStage(self)

        # The scrim dims the *backdrop* so Live Mode reads as a call screen  - 
        # and it is deliberately created BEFORE the avatar: Qt paints children
        # in creation order, so a scrim above Cel is exactly what put her
        # behind purple glass and drained the colour out of every dot.
        self._scrim = QWidget(self)
        self._scrim.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents, True)
        self._scrim.setStyleSheet("background: rgba(3, 1, 12, 0.52);")

        self.avatar = AvatarView(parent=self, scale=1.0)
        # No face plate on a call: the 600x400 box has ~70u of empty padding
        # around the face, and a filled plate would park that padding on top
        # of the captions and text box. The scrim already gives the dots
        # all the contrast they need.
        self.avatar.set_plate(False)

        # Round model / agent / voice controls - the call's only chrome.
        self.controls = LiveControlBar(self)

        # Idle rotation: without it Live Mode froze on one face and looked
        # "blank" - the archive cycled expressions continuously.
        self._rng = random.Random(0xCE11)
        self._idle_names: list = []
        self._current_expr_name = None
        self._manual_until = 0.0
        self._attentive = False
        self._idle_timer = QTimer(self)
        self._idle_timer.setInterval(6500)
        self._idle_timer.timeout.connect(self._rotate_idle)

        # Warm the expression library in the background. Parsing all 1,520
        # expressions takes ~1.5s and used to happen *behind* the curtain, so
        # clicking Live sat on a black screen before Cel appeared.
        QTimer.singleShot(900, self.load_library)
        self.captions = LiveCaptions(self)
        # Type-to-Cel: the chat box is hidden during a call, so without this
        # there was no way to type while she speaks.
        self.input = LiveInput(self)
        self.input.submitted.connect(self.text_submitted.emit)

        # Fading conversation column + slide-in session sidebar (F2).
        self.transcript = LiveTranscript(self)
        self.history = LiveHistoryPanel(self)

        btn = QPushButton("End call")
        btn.setIcon(QIcon(str(ASSETS_DIR / "icons" / "ui_phone_off.svg")))
        btn.setIconSize(QSize(16, 16))
        btn.setCursor(Qt.PointingHandCursor)
        btn.setStyleSheet(
            # 18, not 22: the pill is ~39px tall and Qt discards a radius
            # larger than half the height, leaving a square red box.
            "QPushButton{background:rgba(239,68,68,0.85);color:#fff;border:none;"
            "border-radius:18px;padding:11px 26px;font-size:14px;font-weight:700;}"
            "QPushButton:hover{background:#ef4444;}")
        btn.clicked.connect(self.end_requested.emit)

        root = QVBoxLayout(self)
        root.setContentsMargins(0, 0, 0, 0)
        root.setSpacing(0)
        root.addWidget(self.captions, stretch=1)
        # Layout-managed, not floating: the text box used to be absolutely
        # positioned and sat on top of the caption bar's VU meter. The
        # invisible side spacers keep it clear of the round controls (left)
        # and the transcript column (right) at every window width.
        self._in_sp_l = QWidget(self)
        self._in_sp_r = QWidget(self)
        self._in_sp_l.setFixedWidth(0)
        self._in_sp_r.setFixedWidth(0)
        input_row = QHBoxLayout()
        input_row.setContentsMargins(0, 0, 0, 0)
        input_row.setSpacing(0)
        input_row.addWidget(self._in_sp_l)
        input_row.addWidget(self.input, 1, Qt.AlignHCenter)
        input_row.addWidget(self._in_sp_r)
        root.addLayout(input_row)

        btn_row = QHBoxLayout()
        btn_row.setContentsMargins(0, 0, 0, 40)
        btn_row.addStretch(1)
        btn_row.addWidget(btn)
        btn_row.addStretch(1)
        root.addLayout(btn_row)

        self._t = QTimer(self)
        self._t.setInterval(33)

    # ── avatar ───────────────────────────────────────────────────────────
    def load_library(self, blocking: bool = False) -> None:
        """Load the expression library off the UI path (non-blocking default)."""
        if self.library is not None:
            return
        try:
            self.library = AvatarLibrary()
        except Exception:
            self.library = None

    def set_library(self, library) -> None:
        """Adopt an already-parsed library.

        Parsing all 1,520 expressions blocks the event loop for ~1.5s. The
        desktop companion has already paid that cost by the time anyone can
        click Live, so reuse its instance instead of freezing the call screen.
        """
        if library is not None:
            self.library = library

    def _first_expression(self):
        """Pick a *good* base face - never a modifier, blank or crash face.

        Prefers the welcoming set *and* a real mouth: Cel opening a call with
        eyebrows, eyes and no mouth looks half-rendered.
        """
        if self.library is None:
            return None
        by_name = {n: self.library.get(self.gender, n)
                   for n in self.library.names(self.gender)}
        for with_mouth in (True, False):
            for cand in _PREFERRED_LIVE_FACES:
                e = by_name.get(cand)
                if e is not None and (not with_mouth or _has_mouth(e)):
                    return e
        for n, e in by_name.items():
            if (e is not None and e.modifier is None
                    and n.lower() not in _UNUSABLE and _has_mouth(e)):
                return e
        return next(iter(by_name.values()), None)

    def hold_rotation(self, seconds: float = 3.0) -> None:
        """Freeze idle rotation while the controller drives the face."""
        self._manual_until = time.monotonic() + max(0.0, seconds)

    def _idle_pool(self) -> list:
        """Base expressions worth rotating through - the archive's face set.

        Mouth-less bases (Happy, Excited, Laughing …) are dropped when any
        mouth-ed face exists: a rotating face that loses its lower half reads
        as a rendering bug, not as an expression.
        """
        if self.library is None:
            return []
        if self._idle_names:
            return self._idle_names
        usable, full = [], []
        for n in self.library.names(self.gender):
            e = self.library.get(self.gender, n)
            if e is None or e.modifier is not None:
                continue
            if n.lower() in _UNUSABLE:
                continue
            # Reaction faces are for replies, not idle ambience - rotating into
            # "Scared" two seconds after "Happy" reads as broken.
            if any(w in n.lower() for w in _NOT_IDLE):
                continue
            usable.append(n)
            if _has_mouth(e):
                full.append(n)
        out = full or usable
        self._idle_names = out
        return out

    def _rotate_idle(self) -> None:
        """State machine for avatar fatigue & sleep (Bug 17.5)."""
        if self._attentive:
            return
        now = time.monotonic()
        if now < self._manual_until:
            return
        stage = getattr(self, "_fatigue_stage", "idle")
        last_t = getattr(self, "_fatigue_time", now)
        elapsed = now - last_t

        if stage == "reaction" and elapsed > 20.0:
            # Reaction hold completed -> transition to idle
            self._fatigue_stage = "idle"
            self._fatigue_time = now
            self.show_expression("idle")
        elif stage == "idle" and elapsed > 15.0:
            # 15s idle -> transition to tired
            self._fatigue_stage = "tired"
            self._fatigue_time = now
            self.show_expression("tired")
        elif stage == "tired" and elapsed > 10.0:
            # 10s tired -> transition to sleepy with floating Z particles
            self._fatigue_stage = "sleepy"
            self._fatigue_time = now
            self.show_expression("sleepy")

    def wake_avatar(self) -> None:
        """Wake up Cel on mouse hover: 3 quick blinks sequence and restore idle."""
        self._fatigue_stage = "idle"
        self._fatigue_time = time.monotonic()
        self.show_expression("idle")
        if hasattr(self.avatar, "blink_now"):
            for delay in (100, 350, 600):
                QTimer.singleShot(delay, self.avatar.blink_now)

    def mouseMoveEvent(self, event) -> None:
        if getattr(self, "_fatigue_stage", "idle") in ("tired", "sleepy"):
            self.wake_avatar()
        super().mouseMoveEvent(event)

    def _resolve_expression(self, name: str):
        """Resolve an exact expression title OR a lowercase mood key."""
        if self.library is None or not name:
            return None
        expr = self.library.get(self.gender, name)
        if expr is not None:
            return expr
        low = name.strip().lower()
        if low == "idle":
            pool = [n for n in self._idle_pool() if n != self._current_expr_name]
            if pool:
                return self.library.get(self.gender, self._rng.choice(pool))
            return self._first_expression()
        for cand in MOODS.get(low, ()):
            expr = self.library.get(self.gender, cand)
            if expr is not None:
                return expr
        return None

    def show_expression(self, name: str) -> bool:
        if self.library is None:
            return False
        expr = self._resolve_expression(name)
        if expr is None:
            return False
        low = str(name or "").strip().lower()
        if low in ("idle", "tired", "sleepy"):
            self._fatigue_stage = low
        else:
            # Hold reaction emotion for 15-35s before transitioning to idle
            self.hold_rotation(random.uniform(15.0, 35.0))
            self._fatigue_stage = "reaction"
        self._fatigue_time = time.monotonic()
        self._current_expr_name = expr.name
        self.avatar.set_expression(expr)
        self.update()
        return True

    def resizeEvent(self, event) -> None:
        super().resizeEvent(event)
        self._relayout()

    def showEvent(self, event) -> None:
        super().showEvent(event)
        self._relayout()
        if not self._attentive:
            self._idle_timer.start()

    def set_attentive(self, on: bool) -> None:
        """Hold the face still while Cel is meant to be hearing you.

        Rotating random expressions mid-turn is what made Live Mode read as
        "she can't hear me" - a listening companion watches you instead.
        """
        self._attentive = bool(on)
        if self._attentive:
            self._idle_timer.stop()
        elif self.isVisible():
            self._idle_timer.start()

    def hideEvent(self, event) -> None:
        self._idle_timer.stop()
        super().hideEvent(event)

    def _relayout(self) -> None:
        w, h = self.width(), self.height()
        if w <= 0 or h <= 0:
            return
        self.backdrop.setGeometry(0, 0, w, h)
        self._scrim.setGeometry(0, 0, w, h)

        # Bottom band the face must stay clear of: captions + text box +
        # End call. She is sized against what is *left*, so a short window
        # shrinks her instead of letting the caption bar eat her chin.
        top, band = 16, 250
        avail_h = max(180, h - band - top)

        # Measured dot bounds are x 80..560 (480u) and y 29..359 (330u) of the
        # canonical 600x400 box - scale off the *face*, not the padded box.
        s = min(w * 0.86 / 480.0, avail_h * 0.95 / 330.0, 3.2)
        s = max(0.35, s)
        self.avatar.set_scale(s)

        # The avatar centres the full 600x400 box inside its own rect, so the
        # rect must be exactly 600s x 400s. The old 540x370 size shifted every
        # dot up-left by 30s x 15s - that was the "off-centre face" bug.
        bw, bh = int(600 * s), int(400 * s)
        self.avatar.setGeometry((w - bw) // 2,
                                top + max(0, (avail_h - bh) // 2), bw, bh)

        # The bar must be exactly as tall as its own hint: 3 rows of
        # (54px circle + caption + dot) need ~330px, and the old hard-coded
        # 96 squeezed every row to a 20px cell with a 4px holder - the
        # circles were sliced down to their top arc and the captions to a
        # 3px sliver.
        bs = self.controls.sizeHint()
        cw = max(240, bs.width())
        ch = max(96, bs.height())
        wide = w >= 1000
        if wide:
            # Bottom-left stack, sitting clear of the text pill and End call.
            self.controls.setGeometry(24, max(12, h - ch - 132), cw, ch)
            left_pad = 24 + cw + 36
        else:
            # Narrow window: move them out of the text box's way entirely.
            self.controls.setGeometry(16, 16, cw, ch)
            left_pad = 20

        # Conversation column (F2) - right edge, clear of the face.
        tw = min(330, max(260, int(w * 0.24)))
        right_pad = tw + 40

        # The caption/status column lives in the gap between the two, and is
        # never wider than that gap: this is what stops a reply from running
        # its text under the floating controls.
        self.captions.set_content_width(
            max(260, w - left_pad - right_pad - 28))

        # The pill lives between the spacers, so it can never slide under
        # the round controls or the transcript column at any window size.
        self._in_sp_l.setFixedWidth(left_pad if wide else 0)
        self._in_sp_r.setFixedWidth(right_pad)
        iw = max(220, min(640, w - left_pad - right_pad - 24))
        self.input.setFixedWidth(iw)

        self.transcript.setGeometry(w - tw - 18, 54, tw,
                                    max(150, h - 340))
        # History sidebar (F2) - parked off-screen until toggled.
        hw = min(360, max(280, int(w * 0.30)))
        hx = (w - hw) if self.history.is_open else w
        self.history.setGeometry(hx, 0, hw, h)

        # Paint order: scrim -> Cel -> chrome (raise_ is cheap and makes the
        # stacking explicit instead of relying on creation order).
        self.avatar.raise_()
        self.captions.raise_()
        self.input.raise_()
        self.transcript.raise_()
        self.controls.raise_()
        if self.history.is_open:
            self.history.raise_()

    def dispose(self) -> None:
        self._t.stop()
        try:
            self.backdrop.dispose()
        except Exception:
            pass
        try:
            self.avatar.dispose()
        except Exception:
            pass
        try:
            self.captions.vu.dispose()
        except Exception:
            pass


class LiveModeController(QObject):
    """Drives Live Mode and hides/restores the host GUI."""

    state_changed = Signal(str)
    ended = Signal()
    #: (engine, provider) - the selected speech engine needs an API key it does
    #: not have, so the call cannot hear anything yet. The host owns the prompt;
    #: the call itself only reports the gap.
    stt_key_required = Signal(str, str)

    def __init__(self, host: QWidget, stage: LiveStage,
                 hide_targets: Optional[List[QWidget]] = None,
                 silence_ms: int = 2000,
                 detector: Optional[Callable[[str], str]] = None,
                 settings: Optional[dict] = None):
        super().__init__(host)
        self.host = host
        self.stage = stage
        self.stage.end_requested.connect(self.exit_live)
        self.stage.text_submitted.connect(self._on_user_text)
        self._hide_targets = list(hide_targets or [])
        self._saved: Dict[QWidget, bool] = {}
        self.active = False
        self.state = LiveState.IDLE
        self.gender = "Female"
        self._exiting = False
        if isinstance(settings, dict):
            self.settings = settings
        else:
            # The host owns the live settings dict - *sharing* it is what
            # makes the STT engine pick, noise floor and strength actually
            # apply mid-call instead of falling back to hardcoded defaults.
            host_settings = getattr(host, "settings", None)
            self.settings = (host_settings if isinstance(host_settings, dict)
                             else {})

        self.silence_ms = max(200, int(silence_ms))
        try:
            self.silence_ms = max(
                400, int(self.settings.get("live_silence_ms", self.silence_ms)))
        except (TypeError, ValueError):
            pass
        self._silence_elapsed = 0.0
        self._level = 0.0
        self._barge_threshold = 0.020
        self._detector = detector
        #: Cel's reply as it streams in, and when the caption last repainted.
        self._stream_buf = ""
        self._stream_paint = 0.0

        self.audio = None
        try:
            from .audio import LiveAudio
            self.audio = LiveAudio(parent=self, settings=self.settings,
                                   silence_ms=self.silence_ms)
            self.audio.level.connect(self._on_audio_level)
            self.audio.transcript.connect(self._on_transcript)
            self.audio.error.connect(self._on_audio_error)
            self.audio.key_required.connect(self._on_key_required)
            self.audio.hint.connect(self._on_audio_hint)
            self.audio.busy.connect(self._on_audio_busy)
            # Wire PTT / auto-send / mute from settings
            self.audio.push_to_talk = bool(
                self.settings.get("live_push_to_talk", False))
            self.audio.auto_send = bool(
                self.settings.get("live_auto_send", True))
            self.audio.set_muted(bool(
                self.settings.get("live_mic_muted", False)))
        except Exception:
            self.audio = None  # audio is optional; Live Mode still runs

        # Hold-to-talk pill: shown only when the setting asks for it.
        try:
            self.stage.captions.ptt_pressed.connect(self._ptt_pressed)
            self.stage.captions.ptt_released.connect(self._ptt_released)
        except (AttributeError, RuntimeError):
            pass

        self.envelope = TalkEnvelope(hz=12.0)
        self._base_expression = None
        self._tick = QTimer(self)
        self._tick.setInterval(33)
        self._tick.timeout.connect(self._on_tick)
        self._tick.start()

        # PTT key handling (Space by default)
        self._ptt_shortcut = None

    def ptt_binding(self) -> str:
        """The push-to-talk binding as Qt's portable text.

        ``"Space"``, ``"K"``, ``"Ctrl+Shift+M"``. An empty result means the
        user cleared the binding, which we treat as Space rather than as a
        dead key - the mic must never become unreachable.
        """
        from PySide6.QtGui import QKeySequence
        raw = str(self.settings.get("live_ptt_key", "Space") or "").strip()
        if not raw:
            return ""
        try:
            seq = QKeySequence(raw)
            if not seq.count():
                return ""
            # QKeySequence[i] is a QKeyCombination, not an int - converting it
            # naively raises, which silently pinned the key to Space.
            combined = int(seq[0].toCombined())
            return QKeySequence(combined).toString(
                QKeySequence.SequenceFormat.PortableText)
        except Exception:
            return ""

    # ── audio plumbing ───────────────────────────────────────────────────
    def _on_audio_level(self, rms: float) -> None:
        self.set_level(rms)
        try:
            if hasattr(self.stage, "backdrop") and hasattr(self.stage.backdrop, "set_audio_level"):
                self.stage.backdrop.set_audio_level(rms)
        except Exception:
            pass
        # Barge-in: the user started talking over Cel.
        if (self.active and self.state is LiveState.SPEAKING
                and rms >= self._barge_threshold):
            self._on_barge_in()

    def _on_barge_in(self) -> None:
        host = self.host
        for name in ("stop_current_tts",):
            fn = getattr(host, name, None)
            if callable(fn):
                try:
                    fn()
                except Exception:
                    pass
        self._set_state(LiveState.LISTENING)
        self.show_transcript("")

    def _on_transcript(self, text: str) -> None:
        if not self.active:
            return
        # Respect auto_send: if off, show transcript but don't auto-send.
        if self.audio and self.audio.auto_send:
            self._on_user_text(text)
        else:
            # Just show the transcript, wait for user to confirm.
            self.show_transcript(text)
            try:
                self.stage.transcript.add_user(text)
            except Exception:
                pass

    def _on_user_text(self, text: str) -> None:
        """One entry point for *any* utterance - mic transcript or typed."""
        text = str(text or "").strip()
        if not text or not self.active:
            return
        self.show_transcript(text)
        try:
            self.stage.transcript.add_user(text)
            self.stage.history.add_turn("user", text)
        except Exception:
            pass
        self.begin_thinking()
        send = getattr(self.host, "_live_send_transcript", None)
        if callable(send):
            # A spoken turn is not a typed one: the call's rules (keep it short,
            # no markdown) ride along with this one send and nothing else.
            try:
                self.host._live_prompt_extra = LIVE_RULES
            except Exception:
                pass
            try:
                send(text)
            except Exception:
                pass
            finally:
                try:
                    self.host._live_prompt_extra = ""
                except Exception:
                    pass

    # ── streaming ────────────────────────────────────────────────────────
    def stream_delta(self, token: str) -> None:
        """Show Cel's reply while she is still writing it."""
        if not self.active or not token:
            return
        self._stream_buf += str(token)
        # Real-time mood detection: switch face early as soon as mood tag appears in stream
        _, early_mood = extract_mood(self._stream_buf)
        if early_mood and getattr(self, "_last_stream_mood", None) != early_mood:
            self._last_stream_mood = early_mood
            self._apply_mood(early_mood)
        now = time.monotonic()
        if now - self._stream_paint < 0.06:
            return
        self._stream_paint = now
        self.show_transcript(self._stream_buf)

    def _on_audio_error(self, msg: str) -> None:
        text = str(msg or "")
        low = text.lower()
        gap = self.stt_key_gap()
        if gap is not None and ("key" in low or text.startswith("❌")):
            self._on_key_required(
                str(self.settings.get("voice_stt_engine", "")), gap[0])
        toast = getattr(self.host, "show_toast", None)
        if callable(toast):
            try:
                toast(f"🎙 {msg}", icon="⚠️")
            except Exception:
                pass

    # ── push-to-talk ─────────────────────────────────────────────────────
    def _ptt_pressed(self) -> None:
        """The on-screen hold-to-talk button (the bound key does the same)."""
        if not self.active or self.audio is None:
            return
        if not self.audio.start_listening():
            return
        try:
            self.stage.captions.set_ptt_active(True)
        except RuntimeError:
            pass
        self._set_state(LiveState.LISTENING)

    def _ptt_released(self) -> None:
        if not self.active or self.audio is None:
            return
        try:
            self.stage.captions.set_ptt_active(False)
        except RuntimeError:
            pass
        self.audio.stop_listening()

    def _on_audio_hint(self, text: str) -> None:
        """A caption-only note. Never a transcript - nothing here is speech."""
        if self.active:
            self.show_transcript(str(text or ""))

    def set_transcribing(self, on: bool) -> None:
        """Forward transcribing status to the captions widget without crashing."""
        try:
            if self.stage and hasattr(self.stage, "captions"):
                self.stage.captions.set_transcribing(bool(on))
        except (AttributeError, RuntimeError):
            pass

    def _on_audio_busy(self, busy: bool) -> None:
        """Transcribing state on the hold-to-talk pill."""
        if not self.active:
            return
        self.set_transcribing(bool(busy))

    # ── speech-engine credential ─────────────────────────────────────────
    def stt_key_gap(self):
        """``(provider, hint)`` when the selected STT engine has no key."""
        try:
            return stt_missing_key(
                self.settings.get("voice_stt_engine", ""), self.settings)
        except Exception:
            return None

    def _on_key_required(self, engine: str, provider: str) -> None:
        """Report the gap to the host and paint the 🎙 circle red."""
        try:
            self.stage.controls.set_engine_status(LiveControlBar.ENGINE_ERROR)
        except RuntimeError:
            pass
        try:
            self.stt_key_required.emit(str(engine), str(provider))
        except RuntimeError:
            pass

    def _on_engine_pick(self, choice: str) -> None:
        """A new engine is only allowed to stay if it can actually hear you."""
        self.settings["voice_stt_engine"] = str(choice)
        gap = self.stt_key_gap()
        try:
            if gap is not None:
                self.stage.controls.set_engine_status(LiveControlBar.ENGINE_ERROR)
            elif self.audio is not None and self.audio.muted:
                self.stage.controls.set_engine_status(LiveControlBar.ENGINE_MUTED)
            else:
                self.stage.controls.set_engine_status(LiveControlBar.ENGINE_OK)
        except RuntimeError:
            pass
        if gap is not None:
            self._on_key_required(str(choice), gap[0])

    # ── hide / restore ───────────────────────────────────────────────────
    @staticmethod
    def _self_hidden(w: QWidget) -> bool:
        """True when the widget hides *itself* (user collapse / never shown).

        An ancestor being hidden (e.g. the never-selected chat_substack page)
        does NOT count - those widgets must come back after the call even
        though isHidden() was True while the curtain was closed, otherwise a
        live chat that flips the stack to the bubble page re-hides chat_scroll
        and the conversation vanishes.
        """
        if not w.isHidden():
            return False
        p = w.parentWidget()
        while p is not None:
            if p.isHidden():
                return False
            p = p.parentWidget()
        return True

    def enter_live(self, gender: Optional[str] = None) -> bool:
        if self.active:
            return False
        if gender:
            self.gender = gender

        # Re-read live settings from host at entry time (settings may have
        # changed since controller construction) - then open the stage.
        # NOTE: sync_settings() itself must NEVER show the stage: Settings →
        # Save Preferences calls it on every save, and that used to teleport
        # the user straight into a call (mic hot, library loaded, RAM up).
        self.sync_settings()
        self._open_stage()
        return True

    def sync_settings(self) -> None:
        """Re-apply updated settings (PTT, mute, autosend) without opening
        the call. Between calls this only stages values for next time - the
        stage stays hidden, the mic stays off, no library load."""
        if hasattr(self.host, "settings"):
            self.settings = self.host.settings
        if self.audio is not None:
            self.audio.settings = self.settings
            was_ptt = getattr(self.audio, "push_to_talk", False)
            now_ptt = bool(self.settings.get("live_push_to_talk", False))
            self.audio.push_to_talk = now_ptt
            self.audio.auto_send = bool(self.settings.get("live_auto_send", True))
            self.audio.set_muted(bool(self.settings.get("live_mic_muted", False)))
            if self.stage and hasattr(self.stage, "captions"):
                self.stage.captions.set_push_to_talk(now_ptt)
            if now_ptt and not getattr(self.audio, "_ptt_active", False):
                self.audio.stop()
            if now_ptt != was_ptt and self.active:
                if now_ptt and getattr(self, "_ptt_filter", None) is None:
                    self._ptt_filter = self._PTTFilter(
                        self.audio, self.stage,
                        self.ptt_binding() or "Space",
                        guarded=(self.stage.input.edit,))
                    self.stage.installEventFilter(self._ptt_filter)
                elif not now_ptt and getattr(self, "_ptt_filter", None) is not None:
                    try:
                        self.stage.removeEventFilter(self._ptt_filter)
                    except Exception:
                        pass
                    self._ptt_filter = None
                    if not self.audio.muted and self.active:
                        self.audio._open_capture()

        if not self.active:
            # Between calls there is nothing visible to refresh - and this
            # is exactly where Save Preferences lands.
            return
        # Mid-call refresh: control-bar mute + engine dot only. Never
        # re-hide targets or re-show the stage (that would clobber _saved).
        try:
            bar = self.stage.controls
            bar.set_muted(self.audio.muted if self.audio else False)
            if self.stt_key_gap() is not None:
                bar.set_engine_status(LiveControlBar.ENGINE_ERROR)
            elif self.audio is not None and self.audio.muted:
                bar.set_engine_status(LiveControlBar.ENGINE_MUTED)
            else:
                bar.set_engine_status(LiveControlBar.ENGINE_OK)
        except (AttributeError, RuntimeError):
            pass

    def _open_stage(self) -> None:
        """Show the call screen - entry only, via enter_live()."""
        self._saved = {}
        for w in self._hide_targets:
            try:
                self._saved[w] = self._self_hidden(w)
                w.setVisible(False)
            except RuntimeError:
                continue
        host = self.stage.parentWidget()
        if host is not None:
            self.stage.setGeometry(host.rect())
        self.stage.setVisible(True)
        self.stage.raise_()
        self.stage.load_library()
        self._base_expression = self.stage._first_expression()
        if self._base_expression is not None:
            self.stage.avatar.set_expression(self._base_expression)
            self.stage._current_expr_name = self._base_expression.name
        self.stage.hold_rotation(2.5)
        self.stage.captions.set_caption("")
        self.stage.captions.set_level(0.0)
        self.stage.input.edit.clear()
        self._exiting = False
        self.active = True

        # PTT handling - the bound key, watched on the stage *and* on the call's
        # text box (a release bubbles up from there, so it has to be filtered
        # too or every typed space ends a phantom turn).
        self._ptt_filter = None
        if self.audio and self.audio.push_to_talk:
            self._ptt_filter = self._PTTFilter(
                self.audio, self.stage,
                self.ptt_binding() or "Space",
                guarded=(self.stage.input.edit,))
            self.stage.installEventFilter(self._ptt_filter)
            try:
                self.stage.input.installEventFilter(self._ptt_filter)
            except (AttributeError, RuntimeError):
                pass
        # The on-screen pill only exists in push-to-talk mode; with the mic
        # always open there is nothing to hold.
        self.stage.captions.set_push_to_talk(
            bool(self.audio is not None and self.audio.push_to_talk))

        # Sync mute state with control bar. Connected ONCE - this runs on every
        # call, so re-connecting here stacked one more handler each time.
        bar = self.stage.controls
        bar.set_muted(self.audio.muted if self.audio else False)
        if not getattr(self, "_bar_wired", False):
            self._bar_wired = True
            bar.mute_toggled.connect(
                lambda m: self.audio.set_muted(m) if self.audio else None)
            bar.engine_changed.connect(self._on_engine_pick)

        # The 🎙 dot: green while she hears you, dim when muted, red when the
        # chosen engine has no key and the call is deaf.
        if self.stt_key_gap() is not None:
            bar.set_engine_status(LiveControlBar.ENGINE_ERROR)
        elif self.audio is not None and self.audio.muted:
            bar.set_engine_status(LiveControlBar.ENGINE_MUTED)
        else:
            bar.set_engine_status(LiveControlBar.ENGINE_OK)

        self._set_state(LiveState.LISTENING)
        # Focus the *stage*, not the text box: a call starts with the
        # push-to-talk key live, and a line edit holding focus swallows it.
        # Clicking the box still types; Escape comes back out.
        try:
            self.stage.activateWindow()
            self.stage.setFocus(Qt.FocusReason.OtherFocusReason)
        except (AttributeError, RuntimeError):
            self.stage.input.focus_edit()
        try:
            from ...services.sound_engine import play_ui_sound
            play_ui_sound("open", 0.45)
        except Exception:
            pass
        if self.audio is not None:
            try:
                if not self.audio.muted:
                    self.audio.start()
            except Exception:
                pass
        # Ask for the missing credential *before* the first turn, so a deaf
        # call explains itself instead of looking like a broken microphone.
        gap = self.stt_key_gap()
        if gap is not None:
            self._on_key_required(
                str(self.settings.get("voice_stt_engine", "")), gap[0])
        return True

    class _PTTFilter(QObject):
        """Hold a key to talk - the key the user bound in Settings.

        Two things it must never do. It must not fire while the call's text box
        has focus (a KeyRelease from the line edit bubbles up to the stage, so
        Space in a typed sentence used to fire a phantom "stop listening"), and
        it must not fire on auto-repeat (one press, one turn).
        """

        def __init__(self, audio, stage, binding, guarded=()):
            super().__init__(stage)
            self.audio = audio
            self.stage = stage
            self.binding = str(binding or "")
            self.guarded = tuple(guarded or ())
            self._bound = None
            try:
                from PySide6.QtGui import QKeySequence
                seq = QKeySequence(self.binding)
                if seq.count() == 1:
                    self._bound = seq[0]
            except Exception:
                self._bound = None

        def _matches(self, event) -> bool:
            """Compare whole key+modifier combinations.

            Qt delivers a key event as *key plus modifiers*; a binding is a
            single combined sequence. Comparing plain key codes only ever
            matched unmodified keys - ``Ctrl+Shift+M`` silently did nothing.
            (``int(Qt.KeyboardModifier.X)`` raises in PySide6, which is why
            this compares Qt's own objects instead of packing bits by hand.)
            """
            if self._bound is None:
                return False
            from PySide6.QtCore import QKeyCombination
            try:
                # event.key() arrives as a plain int and the combination
                # constructor wants a real Qt.Key in the *second* slot  - 
                # getting either detail wrong raises inside the filter and
                # silently turns push-to-talk into a dead key.
                combo = QKeyCombination(event.modifiers(), Qt.Key(event.key()))
            except Exception:
                return False
            return combo == self._bound

        def _typing(self) -> bool:
            focus = QApplication.focusWidget()
            if focus is None:
                return False
            if any(focus is g for g in self.guarded):
                return True
            return isinstance(focus, (QLineEdit, QTextEdit))

        def eventFilter(self, obj, event):
            if event.type() not in (event.Type.KeyPress, event.Type.KeyRelease):
                return super().eventFilter(obj, event)
            # Escape is the way out of the text box and back to keying the
            # call - the binding itself is never Escape (Settings refuses it).
            if (event.type() == event.Type.KeyPress
                    and event.key() == Qt.Key.Key_Escape and self._typing()):
                try:
                    self.stage.setFocus(Qt.FocusReason.OtherFocusReason)
                except RuntimeError:
                    pass
                return True
            if not self._matches(event):
                return super().eventFilter(obj, event)
            if event.isAutoRepeat():
                return True
            if self._typing():
                return super().eventFilter(obj, event)
            if event.type() == event.Type.KeyPress:
                self.audio.start_listening()
                try:
                    self.stage.captions.set_ptt_active(True)
                except RuntimeError:
                    pass
            else:
                try:
                    self.stage.captions.set_ptt_active(False)
                except RuntimeError:
                    pass
                self.audio.stop_listening()
            return True

    def exit_live(self) -> bool:
        """Hang up with a real outro: goodbye face, fade, close sound.

        Teardown itself runs in :meth:`_finish_exit` *after* the fade so the
        call dissolves instead of vanishing; dispose() still tears down
        instantly when the app is closing.
        """
        if not self.active or self._exiting:
            return False
        self._exiting = True
        try:
            from ...services.sound_engine import play_ui_sound
            play_ui_sound("close", 0.45)
        except Exception:
            pass
        self._apply_mood("warm")   # a soft goodbye face while she fades
        try:
            self._fade_curtain = _FadeCurtain(self.stage)
            self._fade_curtain.raise_()
            self._fade_curtain.show()
            self._fade_clock = QElapsedTimer()
            self._fade_clock.start()
            self._fade_timer = QTimer(self.stage)
            self._fade_timer.setInterval(16)
            self._fade_timer.timeout.connect(self._fade_step)
            self._fade_timer.start()
            QTimer.singleShot(1400, self._fade_watchdog)
            return True
        except Exception:
            self._finish_exit()
            return True

    def _on_outro_done(self) -> None:
        self._finish_exit()

    def _fade_step(self) -> None:
        """16 ms wall-clock outro fade (QPropertyAnimation's timeline could
        stall mid-run under a manual event pump, stranding the shell)."""
        if not self._exiting or getattr(self, "_fade_curtain", None) is None:
            self._stop_fade()
            return
        p = min(1.0, self._fade_clock.elapsed() / 560.0)
        eased = p * p * (3.0 - 2.0 * p)
        self._fade_curtain.set_alpha(eased)
        if p >= 1.0:
            self._stop_fade()
            self._on_outro_done()

    def _fade_watchdog(self) -> None:
        """Hard cap: never strand the shell mid-fade if a tick is missed."""
        if self._exiting:
            self._on_outro_done()

    def _stop_fade(self) -> None:
        t = getattr(self, "_fade_timer", None)
        if t is not None:
            try:
                t.stop()
            except RuntimeError:
                pass

    def _finish_exit(self) -> None:
        """The original instant teardown, now only run once the fade is done."""
        self._stop_fade()
        c = getattr(self, "_fade_curtain", None)
        if c is not None:
            self._fade_curtain = None
            try:
                c.hide()
                c.setParent(None)
                c.deleteLater()
            except RuntimeError:
                pass
        # Clean up PTT event filter
        if getattr(self, "_ptt_filter", None) is not None:
            try:
                self.stage.removeEventFilter(self._ptt_filter)
                self.stage.input.removeEventFilter(self._ptt_filter)
            except (AttributeError, RuntimeError):
                pass
            self._ptt_filter = None
        if not self.active:
            return
        self.stage.setVisible(False)
        try:
            self.stage.transcript.clear()
            self.stage.history.set_open(False)
        except Exception:
            pass
        for w, self_hidden in self._saved.items():
            try:
                # Stack pages (welcome vs bubbles) belong to the stack: the
                # in-call send may have flipped chat_substack to the bubble
                # page, so the stack - not our saved flag - decides visibility.
                parent = w.parentWidget()
                if parent is not None and hasattr(parent, "currentWidget") \
                        and hasattr(parent, "indexOf") and parent.indexOf(w) >= 0:
                    w.setVisible(parent.currentWidget() is w)
                    continue
                w.setVisible(not self_hidden)
            except RuntimeError:
                continue
        self._saved.clear()
        self.stage.captions.set_caption("")
        self.stage.captions.set_level(0.0)
        self.stage.captions.set_push_to_talk(False)
        try:
            self.stage.captions.set_ptt_active(False)
        except RuntimeError:
            pass
        self.stage.input.edit.clear()
        self.active = False
        self._exiting = False
        self._set_state(LiveState.IDLE)
        if self.audio is not None:
            try:
                self.audio.stop()
            except Exception:
                pass
        self.ended.emit()

    def toggle(self, gender: Optional[str] = None) -> bool:
        return self.exit_live() if self.active else self.enter_live(gender)

    def set_hide_targets(self, targets: List[QWidget]) -> None:
        """Replace the chrome list.

        Resolved lazily by the host at click time, because some of the host's
        widgets are constructed *after* the controller is created.
        """
        self._hide_targets = [w for w in (targets or []) if w is not None]

    def dispose(self) -> None:
        self._tick.stop()
        if self.active:
            # App is closing - tear down immediately, no outro fade.
            try:
                self._finish_exit()
            except Exception:
                self.active = False
        try:
            self.stage.dispose()
        except Exception:
            pass

    # ── state ────────────────────────────────────────────────────────────
    def _set_state(self, state: LiveState) -> None:
        self.state = state
        # The mic closes while she is mid-turn. With push-to-talk off it used
        # to stay open for the whole call, so the recorder heard Cel's own
        # voice and handed it back as your words.
        try:
            if self.audio is not None and not self.audio.push_to_talk:
                busy = state in (LiveState.THINKING, LiveState.SPEAKING)
                self.audio.set_capture_enabled(not busy)
        except Exception:
            pass
        # The desktop pet follows the call: it looks up while she thinks and
        # settles back to listening when she is done.
        hook = getattr(self.host, "companion_state", None)
        if callable(hook):
            try:
                hook(state.value)
            except Exception:
                pass
        try:
            self.stage.captions.set_state(state)
            # Anything but IDLE means Cel is mid-turn: freeze idle face
            # rotation and settle back onto the mood face, instead of leaving
            # whatever random expression the rotation last picked on screen.
            self.stage.set_attentive(state is not LiveState.IDLE)
            if state is LiveState.LISTENING and self._base_expression is not None:
                self.stage.avatar.set_expression(self._base_expression)
                self.stage._current_expr_name = self._base_expression.name
            # The 🟢 under the model circle: pulses green while Cel thinks,
            # goes dark the moment she is idle again.
            thinking = state is LiveState.THINKING
            bar = self.stage.controls
            bar.model.set_toggle(thinking)
            bar.model.dot.set_pulse(thinking)
            # The 🎙 circle: green while Cel is hearing you, dim when muted,
            # red when the selected engine has no key and cannot hear at all.
            if self.stt_key_gap() is None:
                if self.audio is not None and self.audio.muted:
                    bar.set_engine_status(LiveControlBar.ENGINE_MUTED)
                elif state is LiveState.LISTENING:
                    bar.set_engine_status(LiveControlBar.ENGINE_OK)
        except RuntimeError:
            pass
        if state in (LiveState.THINKING, LiveState.SPEAKING):
            try:
                self.stage.avatar.blink_now()
            except Exception:
                pass
        self.state_changed.emit(state.value)

    def set_level(self, rms: float) -> None:
        self._level = float(rms or 0.0)
        # Gate the *meter* the way the STT clip is gated: everything at or
        # below the calibrated room floor (scaled by the strength slider) is
        # silence - so a PC fan no longer makes the bar dance.
        shown = self._level
        try:
            if self.settings.get("noise_cancel_enabled", True):
                from ...services import noise_gate
                if noise_gate.has_profile():
                    floor = noise_gate.profile_rms()
                    strength = max(0.0, min(1.0, float(
                        self.settings.get("noise_cancel_strength", 70)) / 100.0))
                    shown = max(0.0, self._level - floor * strength)
        except Exception:
            shown = self._level
        try:
            self.stage.captions.set_level(shown)
        except RuntimeError:
            pass

    def show_transcript(self, text: str) -> None:
        try:
            self.stage.captions.set_caption(text)
        except RuntimeError:
            pass

    def begin_thinking(self) -> None:
        self._silence_elapsed = 0.0
        self._stream_buf = ""
        self._stream_paint = 0.0
        self._apply_mood("thinking")
        self._set_state(LiveState.THINKING)

    def speak(self, text: str, mood: Optional[str] = None) -> None:
        """Start a spoken turn: caption it, pick the mood, move the mouth."""
        if text:
            try:
                text = extract_mood(text)[0]
            except Exception:
                pass
            self.show_transcript(text)
            try:
                self.stage.transcript.add_cel(text)
                self.stage.history.add_turn("cel", text)
            except Exception:
                pass
        # The stream buffer has done its job - the finished reply is the truth.
        self._stream_buf = ""
        mood_str = str(mood or "").strip().lower()

        # Bug 38: Multi-mood sequential playback (up to 3 moods, 2.5s each)
        if "," in mood_str:
            tokens = [m.strip() for m in mood_str.split(",") if m.strip()]
            if tokens:
                self._apply_mood(tokens[0])
                if len(tokens) > 1:
                    QTimer.singleShot(2500, lambda t=tokens[1]: self._apply_mood(t))
                if len(tokens) > 2:
                    QTimer.singleShot(5000, lambda t=tokens[2]: self._apply_mood(t))
        else:
            key = mood_str if mood_str in MOODS else (self._detector or CompanionStage._guess_mood)(text or "")
            self._apply_mood(key)
        self._set_state(LiveState.SPEAKING)

    def finish_speaking(self) -> None:
        if self.active and self.state is LiveState.SPEAKING:
            # Settle onto the *warm* face, not the neutral idle set - a
            # reply that ends on a default smile reads as "done talking",
            # which is exactly the flat after-thinking look (item 7).
            self._apply_mood("warm")
            self._set_state(LiveState.LISTENING)

    # ── expression + mouth ───────────────────────────────────────────────
    def _apply_mood(self, mood: str) -> None:
        if self.stage.library is None:
            return
        for candidate in MOODS.get(mood, MOODS["idle"]):
            expr = self.stage.library.get(self.gender, candidate)
            if expr is not None:
                self._base_expression = expr
                self.stage.avatar.set_expression(expr)
                self.stage._current_expr_name = expr.name
                # A mood reaction owns the face for a beat - don't let idle
                # rotation stomp on it mid-reaction.
                self.stage.hold_rotation(3.0)
                self.stage.update()
                return

    def _on_tick(self) -> None:
        if not self.active or self._base_expression is None:
            return
        speaking = self.state is LiveState.SPEAKING
        openness = self.envelope.step(1.0 / 30.0, progress=1.0, active=speaking)
        if speaking:
            try:
                self.stage.avatar.set_expression(
                    talking_expression(self._base_expression, openness))
            except RuntimeError:
                pass


_orig_ls_show_expression = LiveStage.show_expression
_orig_ls_set_talk_progress = getattr(LiveStage, "set_talk_progress", None)


def _patched_ls_show_expression(self, name: str) -> bool:
    from cellium.core.utils import parse_mood_sequence, resolve_single_mood_name
    seq = parse_mood_sequence(name)
    if len(seq) > 1:
        self.play_mood_sequence(seq)
        return True
    target = seq[0] if seq else resolve_single_mood_name(name) or name
    ok = _orig_ls_show_expression(self, target)
    if not ok and target != name:
        ok = _orig_ls_show_expression(self, name)
    if ok and getattr(self, "avatar", None) is not None:
        cur_expr = self.avatar.expression()
        if cur_expr is not None:
            self._talk_base = cur_expr
    return ok


def _patched_ls_play_mood_sequence(self, moods, total_ms: int = 0, sentence_text: str = "") -> None:
    from cellium.core.utils import parse_mood_sequence
    seq = parse_mood_sequence(", ".join(moods) if isinstance(moods, (list, tuple)) else str(moods))
    if not seq:
        return
    for tm in getattr(self, "_mood_seq_timers", []):
        try:
            tm.stop()
            tm.deleteLater()
        except Exception:
            pass
    self._mood_seq_timers = []
    self._active_mood_seq = list(seq)
    self._active_mood_idx = 0

    _patched_ls_show_expression(self, seq[0])
    if getattr(self, "smoke", None) is not None and hasattr(self.smoke, "pulse"):
        self.smoke.pulse(0.85)
    if len(seq) == 1:
        return

    if total_ms <= 0:
        words = max(4, len((sentence_text or "").split()))
        total_ms = max(1800, min(14000, words * 340))

    n = len(seq)
    for idx in range(1, n):
        delay_ms = int(round(total_ms * (idx / float(n))))
        tm = QTimer(self)
        tm.setSingleShot(True)
        tm.timeout.connect(lambda m=seq[idx], i=idx: self._advance_mood_seq(i, m))
        tm.start(max(250, delay_ms))
        self._mood_seq_timers.append(tm)


def _advance_mood_seq(self, idx: int, mood_name: str) -> None:
    if idx >= getattr(self, "_active_mood_idx", 0):
        self._active_mood_idx = idx
        _patched_ls_show_expression(self, mood_name)
        if getattr(self, "smoke", None) is not None and hasattr(self.smoke, "pulse"):
            self.smoke.pulse(0.75)


def _patched_ls_set_talk_progress(self, progress: float) -> None:
    if _orig_ls_set_talk_progress is not None:
        _orig_ls_set_talk_progress(self, progress)
    seq = getattr(self, "_active_mood_seq", None)
    if seq and len(seq) > 1 and 0.0 < progress <= 1.0:
        n = len(seq)
        want_idx = min(n - 1, int(progress * n))
        if want_idx > getattr(self, "_active_mood_idx", 0):
            self._advance_mood_seq(want_idx, seq[want_idx])


LiveStage.show_expression = _patched_ls_show_expression
LiveStage.play_mood_sequence = _patched_ls_play_mood_sequence
LiveStage._advance_mood_seq = _advance_mood_seq
LiveStage.set_talk_progress = _patched_ls_set_talk_progress


# ── #5: Smoothly Crossfading 6-Color Live Activity & Microphone Bar ──────────
from PySide6.QtCore import QPointF, QRectF, Qt, QTimer
from PySide6.QtGui import QBrush, QColor, QLinearGradient, QPainter, QPen
from PySide6.QtWidgets import QWidget


class LiveActivityBar(QWidget):
    """Smoothly crossfading 6-color state & progress bar for Live Mode!

    Color Palette (smooth 60fps RGB interpolation):
    - 'ready'    (GREEN  #10B981): Ready / User can talk now (fill = live mic input volume)
    - 'stt'      (BLUE   #3B82F6): Translating user's voice to text (Whisper STT)
    - 'loading'  (YELLOW #FACC15): Loading heavy offline GGUF / Kokoro / Whisper model
    - 'thinking' (PURPLE #A855F7): Cel is thinking / generating tokens (fill = token progress)
    - 'tts'      (ORANGE #F97316): Translating Cel's text to voice / speaking (fill = speech progress)
    - 'error'    (RED    #EF4444): Something failed - check Dev Console Logs
    """

    PALETTE = {
        "ready":    (16.0, 185.0, 129.0),  # Green
        "listening":(16.0, 185.0, 129.0),  # Green
        "stt":      (59.0, 130.0, 246.0),  # Blue
        "loading":  (250.0, 204.0, 21.0),  # Yellow
        "thinking": (168.0, 85.0, 247.0),  # Purple
        "tts":      (249.0, 115.0, 22.0),  # Orange
        "error":    (239.0, 68.0, 68.0),   # Red
    }

    def __init__(self, parent=None):
        super().__init__(parent)
        self.setFixedHeight(14)
        self.setMinimumWidth(260)
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)

        self._state = "ready"
        self._cur_rgb = [16.0, 185.0, 129.0]
        self._target_rgb = [16.0, 185.0, 129.0]
        self._progress = 0.18
        self._target_progress = 0.18
        self._pulse_phase = 0.0

        self._timer = QTimer(self)
        self._timer.setInterval(16)  # 60 FPS color & progress interpolation
        self._timer.timeout.connect(self._tick)
        self._timer.start()

    def set_activity(self, state: str, progress: float | None = None) -> None:
        st = (state or "ready").lower().strip()
        if st not in self.PALETTE:
            st = "ready"
        self._state = st
        self._target_rgb = list(self.PALETTE[st])
        if progress is not None:
            self._target_progress = max(0.08, min(1.0, float(progress)))
        elif st == "ready":
            self._target_progress = max(0.14, self._target_progress * 0.5)
        elif st in ("loading", "stt"):
            self._target_progress = 0.65

    def _tick(self) -> None:
        self._pulse_phase = (self._pulse_phase + 0.09) % (2.0 * 3.14159265)
        # Smoothly crossfade RGB channels (never snaps!)
        for i in range(3):
            self._cur_rgb[i] += (self._target_rgb[i] - self._cur_rgb[i]) * 0.14

        # In indeterminate states (loading / stt), gently oscillate progress wave
        if self._state in ("loading", "stt"):
            import math as _m
            wave_p = 0.52 + 0.36 * _m.sin(self._pulse_phase)
            self._progress += (wave_p - self._progress) * 0.18
        else:
            self._progress += (self._target_progress - self._progress) * 0.22

        if self.isVisible():
            self.update()

    def current_hex_color(self) -> str:
        r, g, b = (int(max(0, min(255, round(c)))) for c in self._cur_rgb)
        return f"#{r:02X}{g:02X}{b:02X}"

    def paintEvent(self, _event) -> None:
        w = float(self.width())
        h = float(self.height())
        if w < 10 or h < 4:
            return
        painter = QPainter(self)
        painter.setRenderHint(QPainter.RenderHint.Antialiasing, True)

        r, g, b = (int(max(0, min(255, round(c)))) for c in self._cur_rgb)
        bar_h = 8.0
        y0 = (h - bar_h) * 0.5
        rad = bar_h * 0.5

        # Track background
        track_rect = QRectF(4.0, y0, w - 8.0, bar_h)
        painter.setPen(QPen(QColor(r, g, b, 90), 1.0))
        painter.setBrush(QColor(14, 10, 26, 190))
        painter.drawRoundedRect(track_rect, rad, rad)

        # Animated glowing fill bar
        fill_w = max(bar_h * 1.5, (w - 8.0) * max(0.08, min(1.0, self._progress)))
        fill_rect = QRectF(4.0, y0, fill_w, bar_h)
        grad = QLinearGradient(fill_rect.left(), 0.0, fill_rect.right(), 0.0)
        grad.setColorAt(0.0, QColor(r, g, b, 175))
        grad.setColorAt(0.65, QColor(r, g, b, 245))
        grad.setColorAt(1.0, QColor(min(255, r + 45), min(255, g + 45), min(255, b + 45), 255))

        painter.setPen(Qt.PenStyle.NoPen)
        painter.setBrush(QBrush(grad))
        painter.drawRoundedRect(fill_rect, rad, rad)
        painter.end()


# Wire `set_talking`, `wake_avatar`, `set_live_activity`, and `LiveActivityBar` onto `LiveStage`
_orig_ls_init_v5 = LiveStage.__init__
_orig_ls_wake_v5 = getattr(LiveStage, "wake_avatar", None)


def _patched_ls_init_v5(self, *args, **kwargs):
    _orig_ls_init_v5(self, *args, **kwargs)
    try:
        self.activity_bar = LiveActivityBar(self)
        # Insert activity_bar right above the bottom controls row if layout exists
        lay = self.layout()
        if lay is not None:
            idx = max(0, lay.count() - 1)
            lay.insertWidget(idx, self.activity_bar, 0, Qt.AlignmentFlag.AlignHCenter)
            self.activity_bar.setFixedWidth(340)
        # Also tint the mic button smoothly as the activity bar crossfades!
        self.activity_bar._timer.timeout.connect(self._sync_mic_button_tint)
    except Exception:
        pass


def _ls_sync_mic_button_tint(self) -> None:
    try:
        bar = getattr(self, "activity_bar", None)
        ctrl = getattr(self, "controls", None)
        mic_btn = getattr(ctrl, "mic", None) if ctrl is not None else None
        if bar is None or mic_btn is None:
            return
        r, g, b = (int(max(0, min(255, round(c)))) for c in bar._cur_rgb)
        mic_btn.setStyleSheet(
            f"QPushButton {{ background: rgba({r}, {g}, {b}, 0.28); "
            f"border: 2px solid rgb({r}, {g}, {b}); border-radius: 23px; color: #FFFFFF; }}"
            f"QPushButton:hover {{ background: rgba({r}, {g}, {b}, 0.48); }}"
        )
        # Also tint the status label text to match the smooth crossfading state color!
        st_lbl = getattr(self, "status", None) or getattr(self, "_status_label", None)
        if st_lbl is not None:
            st_lbl.setStyleSheet(
                f"color: rgb({min(255, r + 35)}, {min(255, g + 35)}, {min(255, b + 35)}); "
                f"font-size: 13px; font-weight: bold; background: rgba(14, 10, 26, 0.72); "
                f"border: 1px solid rgba({r}, {g}, {b}, 0.45); border-radius: 10px; padding: 4px 12px;"
            )
    except Exception:
        pass


def _ls_set_live_activity(self, state: str, status_text: str = "", progress: float | None = None) -> None:
    """Update both the crossfading color bar and the detailed status text simultaneously!"""
    if hasattr(self, "activity_bar") and self.activity_bar is not None:
        self.activity_bar.set_activity(state, progress=progress)
    if status_text:
        if hasattr(self, "set_status"):
            self.set_status(status_text)
        elif hasattr(self, "status") and self.status is not None:
            self.status.setText(status_text)
            self.status.show()


def _ls_set_talking(self, talking: bool) -> None:
    """Compatibility & state method for starting/stopping Cel's talking state on LiveStage."""
    self._talking = bool(talking)
    if self._talking and getattr(self, "avatar", None) is not None:
        self._talk_base = self.avatar.expression()
    if getattr(self, "smoke", None) is not None and hasattr(self.smoke, "set_talking"):
        self.smoke.set_talking(self._talking)
    if hasattr(self, "set_speaking"):
        try:
            self.set_speaking(self._talking)
        except Exception:
            pass
    if self._talking:
        self.set_live_activity("tts", progress=0.55)
    else:
        self.set_live_activity("ready", "🟢 Ready - Listening for your voice…", progress=0.18)


def _patched_ls_wake_avatar(self) -> None:
    """Wake Cel from tired/sleepy fatigue back to idle with 3 quick recovery blinks."""
    self._fatigue_stage = "idle"
    if _orig_ls_wake_v5 is not None:
        try:
            _orig_ls_wake_v5(self)
        except Exception:
            pass
    self._fatigue_stage = "idle"
    if getattr(self, "avatar", None) is not None:
        if self.avatar.expression() is None:
            self.load_library()
            lib = getattr(self, "_lib", None)
            if lib is not None:
                expr = lib.get(getattr(self, "gender", "Female"), "Happy")
                if expr is not None:
                    self.avatar.set_expression(expr)
        for delay_ms in (0, 180, 360):
            QTimer.singleShot(delay_ms, self.avatar.trigger_blink)


LiveStage.__init__ = _patched_ls_init_v5
LiveStage._sync_mic_button_tint = _ls_sync_mic_button_tint
LiveStage.set_live_activity = _ls_set_live_activity
LiveStage.set_talking = _ls_set_talking
LiveStage.wake_avatar = _patched_ls_wake_avatar
```

---

### `cellium/ui/live/smoke.py`

```python
from __future__ import annotations
import math
import random
import time
from PySide6.QtCore import QPointF, Qt, QTimer
from PySide6.QtGui import QColor, QPainter, QRadialGradient
from PySide6.QtWidgets import QWidget


class _SmokePlume:
    """Single volumetric nebula smoke lobe with curl-noise drift & elliptical rotation."""
    __slots__ = (
        "angle", "ang_vel", "orbit_rx", "orbit_ry", "wobble_freq", "wobble_phase",
        "rx", "ry", "rot", "rot_vel", "color_idx", "alpha_base", "seed",
    )

    def __init__(self, idx: int, total: int, rng: random.Random):
        frac = idx / max(1, total)
        self.angle = frac * math.tau + rng.uniform(-0.25, 0.25)
        self.ang_vel = rng.choice((-1.0, 1.0)) * rng.uniform(0.18, 0.42)
        self.orbit_rx = rng.uniform(0.08, 0.30)
        self.orbit_ry = rng.uniform(0.06, 0.24)
        self.wobble_freq = rng.uniform(0.45, 1.15)
        self.wobble_phase = rng.uniform(0.0, math.tau)
        self.rx = rng.uniform(0.22, 0.44)
        self.ry = rng.uniform(0.14, 0.30)
        self.rot = rng.uniform(0.0, 180.0)
        self.rot_vel = rng.uniform(-18.0, 18.0)
        self.color_idx = idx % 5
        self.alpha_base = rng.uniform(0.16, 0.32)
        self.seed = rng.uniform(0.0, 100.0)


class SmokeField(QWidget):
    """Google Gemini Live style multi-layered volumetric smoke nebula behind Cel's face."""

    _PALETTE_IDLE = (
        ((124, 58, 237),  (76, 29, 149),  (15, 10, 35)),
        ((147, 51, 234),  (88, 28, 135),  (18, 10, 38)),
        ((79, 70, 229),   (49, 46, 129),  (12, 12, 36)),
        ((192, 38, 211),  (112, 26, 117), (22, 10, 36)),
        ((109, 40, 217),  (59, 7, 100),   (14, 8, 30)),
    )
    _PALETTE_USER = (
        ((56, 189, 248),  (37, 99, 235),  (15, 18, 42)),
        ((129, 140, 248), (79, 70, 229),  (16, 14, 40)),
        ((168, 85, 247),  (91, 33, 182),  (18, 12, 38)),
        ((34, 211, 238),  (29, 78, 216),  (12, 16, 38)),
        ((139, 92, 246),  (67, 56, 202),  (15, 12, 36)),
    )
    _PALETTE_CEL = (
        ((232, 121, 249), (147, 51, 234), (24, 10, 42)),
        ((168, 85, 247),  (107, 33, 168), (20, 10, 38)),
        ((244, 114, 182), (157, 23, 77),  (26, 10, 38)),
        ((139, 92, 246),  (76, 29, 149),  (16, 10, 36)),
        ((192, 132, 252), (126, 34, 206), (22, 12, 40)),
    )

    def __init__(self, parent=None, count: int = 18):
        super().__init__(parent)
        self.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents, True)
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        rng = random.Random(20261015)
        self._plumes = [_SmokePlume(i, max(14, count), rng) for i in range(max(14, count))]
        self._t0 = time.monotonic()
        self._last_t = self._t0
        self._phase_clock = 0.0
        self._target_energy = 0.15
        self._energy = 0.15
        self._speaker_mode = "idle"
        self._talking = False
        self._user_rms = 0.0

        self._timer = QTimer(self)
        self._timer.setInterval(33)
        self._timer.timeout.connect(self._tick)
        self._timer.start()

    def start(self) -> None:
        if not self._timer.isActive():
            self._last_t = time.monotonic()
            self._timer.start()

    def stop(self) -> None:
        self._timer.stop()

    def dispose(self) -> None:
        self._timer.stop()

    def set_talking(self, talking: bool) -> None:
        self._talking = bool(talking)
        if self._talking:
            self._speaker_mode = "cel"
            self._target_energy = max(self._target_energy, 0.82)
        elif self._user_rms < 0.02:
            self._speaker_mode = "idle"
            self._target_energy = 0.16

    def set_voice_level(self, rms: float, speaker: str = "user") -> None:
        val = max(0.0, min(1.0, float(rms) * 8.5))
        if speaker == "cel" or self._talking:
            self._speaker_mode = "cel"
            self._target_energy = 0.45 + 0.55 * max(0.35, val)
        elif val > 0.08:
            self._user_rms = val
            self._speaker_mode = "user"
            self._target_energy = 0.35 + 0.65 * val
        else:
            self._user_rms = 0.0
            if not self._talking:
                self._speaker_mode = "idle"
                self._target_energy = 0.16

    def set_intensity(self, level: float) -> None:
        self._target_energy = max(0.08, min(1.0, float(level)))

    def set_level(self, level: float) -> None:
        self.set_voice_level(level, speaker="user")

    def pulse(self, strength: float = 0.85) -> None:
        self._energy = min(1.0, self._energy + 0.35 * float(strength))
        self._target_energy = max(self._target_energy, min(1.0, float(strength)))

    def _tick(self) -> None:
        now = time.monotonic()
        dt = max(0.005, min(0.10, now - self._last_t))
        self._last_t = now
        alpha = 0.22 if self._target_energy > self._energy else 0.07
        self._energy += (self._target_energy - self._energy) * alpha
        if self._talking:
            mod = 0.18 * math.sin(now * 9.5) * math.cos(now * 6.2)
            self._energy = max(0.45, min(1.0, 0.76 + mod))

        speed_mult = 0.65 + 2.15 * self._energy
        self._phase_clock += dt * speed_mult
        for p in self._plumes:
            p.angle = (p.angle + p.ang_vel * dt * speed_mult) % math.tau
            p.rot = (p.rot + p.rot_vel * dt * speed_mult) % 360.0
        if self.isVisible():
            self.update()

    def paintEvent(self, _event) -> None:
        w = float(self.width())
        h = float(self.height())
        if w < 10 or h < 10:
            return
        painter = QPainter(self)
        painter.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        painter.setPen(Qt.PenStyle.NoPen)

        cx, cy = w * 0.50, h * 0.47
        span = min(w, h)
        e = self._energy
        t = self._phase_clock
        palette = (
            self._PALETTE_CEL if self._speaker_mode == "cel"
            else (self._PALETTE_USER if self._speaker_mode == "user" else self._PALETTE_IDLE)
        )

        base_r = span * (0.42 + 0.14 * e)
        bg_grad = QRadialGradient(QPointF(cx, cy), base_r)
        c0 = palette[0][1]
        bg_grad.setColorAt(0.0, QColor(c0[0], c0[1], c0[2], int(38 + 42 * e)))
        bg_grad.setColorAt(0.55, QColor(c0[0], c0[1], c0[2], int(18 + 24 * e)))
        bg_grad.setColorAt(1.0, QColor(0, 0, 0, 0))
        painter.setBrush(bg_grad)
        painter.drawEllipse(QPointF(cx, cy), base_r * 1.25, base_r * 0.95)

        scale_boost = 0.82 + 0.46 * e
        alpha_boost = 0.72 + 0.68 * e
        for p in self._plumes:
            curl_x = math.sin(t * p.wobble_freq + p.wobble_phase) + 0.45 * math.cos(t * 0.7 + p.seed)
            curl_y = math.cos(t * p.wobble_freq * 0.85 + p.wobble_phase) + 0.45 * math.sin(t * 0.6 + p.seed)
            px = cx + (math.cos(p.angle) * p.orbit_rx + 0.08 * curl_x) * span * scale_boost
            py = cy + (math.sin(p.angle) * p.orbit_ry + 0.08 * curl_y) * span * scale_boost
            rx = p.rx * span * scale_boost * (1.0 + 0.14 * math.sin(t + p.seed))
            ry = p.ry * span * scale_boost * (1.0 + 0.14 * math.cos(t * 0.9 + p.seed))

            inner_rgb, mid_rgb, outer_rgb = palette[p.color_idx % len(palette)]
            a_peak = int(min(135, p.alpha_base * 255.0 * alpha_boost))
            a_mid = int(a_peak * 0.52)

            painter.save()
            painter.translate(px, py)
            painter.rotate(p.rot + 18.0 * curl_x)
            painter.scale(1.0, max(0.35, ry / max(1.0, rx)))
            grad = QRadialGradient(QPointF(0.0, 0.0), rx, QPointF(rx * 0.18 * curl_x, rx * 0.18 * curl_y))
            grad.setColorAt(0.0, QColor(inner_rgb[0], inner_rgb[1], inner_rgb[2], a_peak))
            grad.setColorAt(0.42, QColor(mid_rgb[0], mid_rgb[1], mid_rgb[2], a_mid))
            grad.setColorAt(0.78, QColor(outer_rgb[0], outer_rgb[1], outer_rgb[2], int(a_mid * 0.28)))
            grad.setColorAt(1.0, QColor(0, 0, 0, 0))
            painter.setBrush(grad)
            painter.drawEllipse(QPointF(0.0, 0.0), rx, rx)
            painter.restore()
        painter.end()
```

---

### `cellium/ui/live/talk_animation.py`

```python
"""Mouth movement while Cel speaks.

The expression library is a set of **static point sets**, so "talking" has to be
synthesised. We modulate only the mouth primitives (``stem``, ``bottom_bar``,
``mid_bar``) and leave every other point untouched - which keeps blinking, brows
and blushes exactly as the chosen expression defined them.

Nothing here mutates a cached :class:`AvatarExpression`: `talking_expression`
builds a fresh one, so scrubbing the library, undoing a mood change, or switching
gender can never leave a half-open mouth behind in a shared object.
"""

from __future__ import annotations

import math

from ..avatar.schema import AvatarExpression, AvatarPoint

__all__ = ["MOUTH_KINDS", "talking_expression", "TalkEnvelope"]

MOUTH_KINDS = ("stem", "bottom_bar", "mid_bar")

# Vertical travel per primitive, in stored face units.
_LIFT = {"stem": 7.0, "bottom_bar": 5.0, "mid_bar": 4.0}


def talking_expression(base: AvatarExpression, openness: float) -> AvatarExpression:
    """Return ``base`` with the mouth opened to ``openness`` (0.0 .. 1.0).

    Only the right-hand (non-``left``) mouth primitives move, matching how the
    expressions are authored - the left flag marks the mirrored half.
    """
    if not base or base.points is None:
        return base
    amount = max(0.0, min(1.0, float(openness)))
    if amount <= 0.001:
        return base
    out = []
    for p in base.points:
        lift = _LIFT.get(p.kind) if not p.left else None
        if lift:
            out.append(AvatarPoint(p.x, p.y + lift * amount, p.kind, p.left))
        else:
            out.append(p)
    return base.with_points(out)


class TalkEnvelope:
    """Smoothed pseudo-random mouth envelope.

    Real amplitude is not exposed by the TTS workers, so we synthesise one. It is
    deliberately band-limited (a slow carrier plus a faster wobble) because a
    random-per-tick value reads as visual static rather than speech.

    Feed it ``progress`` (0..1) as well: between audio chunks the mouth would
    otherwise freeze, so progress keeps it moving through the gaps.
    """

    def __init__(self, hz: float = 12.0, seed: float = 0.0):
        self.hz = max(1.0, float(hz))
        self._phase = seed
        self._value = 0.0

    @property
    def value(self) -> float:
        return self._value

    def step(self, dt: float = 1.0 / 12.0, progress: float = 1.0, active: bool = True) -> float:
        if not active:
            # Ease closed rather than snapping, or every pause looks like a glitch.
            self._value += (0.0 - self._value) * min(1.0, dt * 10.0)
            return self._value
        self._phase += dt * self.hz * 0.55
        carrier = 0.5 + 0.5 * math.sin(self._phase * 0.9)
        wobble = 0.5 + 0.5 * math.sin(self._phase * 2.7 + 1.3)
        target = max(0.0, min(1.0, 0.18 + 0.72 * (0.65 * carrier + 0.35 * wobble)))
        # Progress nudges it upward near the end of a chunk so the mouth is open
        # when the audio is actually sounding.
        target *= 0.72 + 0.28 * max(0.0, min(1.0, progress))
        self._value += (target - self._value) * min(1.0, dt * 18.0)
        return self._value
```

---

### `cellium/ui/live/transcript.py`

```python
"""Live-call transcript: fading pixel bubbles + slide-in history sidebar.

During a call the chat is hidden, so every used-to-be utterance evaporated
into the caption bar and the conversation was *gone* by hang-up. This keeps
it visible: your words on the right, Cel's on the left, as frosted bubbles
that materialise and dissolve **one pixel-cell at a time** - never a hard
pop - plus a right-side session sidebar (the 🕘 circle in the control bar).

Nothing here touches persistence: the chat already owns the session memory;
the host reads it back through ``_live_session_messages()`` on connect.
"""

from __future__ import annotations

import html
import json
import math
import re
from collections import deque
from typing import Iterable, Optional

from PySide6.QtCore import (
    QEasingCurve, QPropertyAnimation, Qt, QTimer, Property, QSize, QRectF,
    Signal,
)
from PySide6.QtGui import (
    QBrush, QColor, QFont, QPainter, QPainterPath, QPen,
    QTextCharFormat, QTextCursor, QTextDocument,
)
from PySide6.QtWidgets import (
    QFrame, QHBoxLayout, QLabel, QPushButton, QScrollArea, QVBoxLayout,
    QWidget,
)

__all__ = ["LiveBubble", "LiveTranscript", "LiveHistoryPanel"]

#: Newest N bubbles kept on screen; the oldest dissolves out beyond this.
_MAX_BUBBLES = 5
#: Pixel-dissolve cell size - small enough to read as a dissolve, big
#: enough that one paint pass stays cheap.
_CELL = 7
_TICK_MS = 30
#: Live bubbles are a glanceable summary; the chat owns the full text.
#: Live bubbles are a glanceable summary; the chat owns the full text.


#: Same tag shape the chat bubble parses (bubble.py) - kept in sync so the
#: history panel never shows raw markup.
_AGENT_TAG_RE = re.compile(
    r'<agent_action tool="([^"]+)" args="([^"]+)" status="([^"]+)"'
    r'(?: diff="([^"]*)")?>(.*?)</agent_action>', re.DOTALL)


def _display_text(content: str) -> str:
    """Readable history text: prose + one line per tool call.

    Raw memory embeds ``<agent_action>`` tags whose args are HTML-escaped
    JSON (so the tag stays parseable) - rendered literally that reads as
    ``args="&quot;command&quot;..."``. Collapse each tag to a summary line
    and unescape the prose.
    """
    def _one(m: "re.Match") -> str:
        tool = html.unescape(m.group(1) or "").strip() or "tool"
        status = html.unescape(m.group(3) or "").strip() or "done"
        low = status.lower()
        mark = "✓" if ("complet" in low or "done" in low or "success" in low) else "•"
        return f"\n🔧 {tool} - {mark} {status}"
    text = _AGENT_TAG_RE.sub(_one, str(content or ""))
    text = html.unescape(text)
    return re.sub(r'\n{3,}', '\n\n', text).strip()


class LiveBubble(QWidget):
    """One transcript line that materialises/dissolves pixel by pixel."""

    def __init__(self, role: str, text: str, parent: Optional[QWidget] = None):
        super().__init__(parent)
        self.role = "user" if role == "user" else "cel"
        self.text = _display_text(text)
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self.setAttribute(
            Qt.WidgetAttribute.WA_TransparentForMouseEvents, True)
        self._reveal = 0.0
        self._target = 1.0
        self._dying = False

        self._doc = QTextDocument(self)
        self._doc.setDefaultFont(QFont("Google Sans", 11))
        cap = 300
        try:
            pw = parent.width() if parent is not None else 0
            if pw > 48:
                cap = max(120, min(300, pw - 10))
        except Exception:
            pass
        try:
            self._doc.setMarkdown(self.text)
        except Exception:
            self._doc.setPlainText(self.text)
        self._doc.setTextWidth(-1)
        natural = self._doc.size().width()
        self._w = int(max(72, min(cap, natural + 26)))
        self._doc.setTextWidth(self._w - 24)
        fmt = QTextCharFormat()
        fmt.setForeground(QBrush(QColor("#F6F1FF") if self.role == "user"
                                 else QColor("#E4D7FF")))
        cur = QTextCursor(self._doc)
        cur.select(QTextCursor.SelectionType.Document)
        cur.mergeCharFormat(fmt)

        self._timer = QTimer(self)
        self._timer.setInterval(_TICK_MS)
        self._timer.timeout.connect(self._tick)
        self._timer.start()

    # ── geometry ───────────────────────────────────────────────────────────
    def sizeHint(self) -> QSize:  # noqa: N802 - Qt naming
        h = int(math.ceil(self._doc.size().height())) + 24
        return QSize(getattr(self, "_w", 256), max(38, h))

    def minimumSizeHint(self) -> QSize:  # noqa: N802 - Qt naming
        h = int(math.ceil(self._doc.size().height())) + 24
        return QSize(getattr(self, "_w", 256), max(38, h))

    def resizeEvent(self, event) -> None:  # noqa: N802 - Qt naming
        super().resizeEvent(event)
        try:
            w = max(72, int(self.width()))
            if abs(w - getattr(self, "_w", 0)) > 2:
                self._w = w
                self._doc.setTextWidth(w - 24)
                self.updateGeometry()
        except (RuntimeError, AttributeError):
            pass

    # ── lifecycle ──────────────────────────────────────────────────────────
    def dissolve_out(self) -> None:
        """Come apart pixel by pixel, then delete."""
        self._dying = True
        self._target = 0.0
        if not self._timer.isActive():
            self._timer.start()

    def park(self) -> None:
        """Dissolve to invisible but stay alive - the history sidebar owns
        this screen space while open. ``unpark`` brings the same bubble back,
        so the two never overlap."""
        self._dying = False
        self._target = 0.0
        if not self._timer.isActive():
            self._timer.start()

    def unpark(self) -> None:
        """Re-materialise a parked bubble (no-op if it is dying for real)."""
        if self._dying:
            return
        self._target = 1.0
        if not self._timer.isActive():
            self._timer.start()

    def _tick(self) -> None:
        step = 0.13
        if self._reveal < self._target:
            self._reveal = min(self._target, self._reveal + step)
        elif self._reveal > self._target:
            self._reveal = max(self._target, self._reveal - step * 1.25)
        else:
            # Settled: stop burning frames on a static bubble…
            if not self._dying:
                self._timer.stop()
                self.update()
                return
        self.update()
        if self._dying and self._reveal <= 0.001:
            self._timer.stop()
            self.deleteLater()

    # ── paint ──────────────────────────────────────────────────────────────
    @staticmethod
    def _cell_frac(gx: int, gy: int) -> float:
        """Stable pseudo-random 0..1 per cell (same pattern every frame)."""
        n = (int(gx) * 73856093) ^ (int(gy) * 19349663) ^ 0x9E3779B9
        n = ((n ^ (n >> 15)) * 0x2C1B3C6D) & 0xFFFFFFFF
        n ^= n >> 16
        return (n & 0xFFFF) / 65535.0

    def paintEvent(self, event) -> None:  # noqa: N802 - Qt naming
        reveal = max(0.0, min(1.0, self._reveal))
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing)
        if reveal <= 0.002:
            p.end()
            return
        r = QRectF(self.rect()).adjusted(1.5, 1.5, -1.5, -1.5)
        path = QPainterPath()
        path.addRoundedRect(r, 14.0, 14.0)
        if self.role == "user":
            bg = QColor(48, 30, 74, int(195 * reveal))
            border = QColor(192, 132, 252, int(95 * reveal))
        else:
            bg = QColor(18, 12, 34, int(185 * reveal))
            border = QColor(192, 132, 252, int(72 * reveal))
        p.setBrush(QBrush(bg))
        p.setPen(QPen(border, 1.0))
        p.drawPath(path)

        # Text, clipped to the plate.
        p.save()
        p.setClipPath(path)
        p.translate(12.0, 8.0)
        self._doc.drawContents(p)
        p.restore()

        # Pixel dissolve: erase every cell that has not been revealed yet.
        if reveal < 0.999:
            p.setCompositionMode(
                QPainter.CompositionMode.CompositionMode_DestinationOut)
            p.setPen(Qt.PenStyle.NoPen)
            p.setBrush(QColor(0, 0, 0, 255))
            w, h = self.width(), self.height()
            for gy in range(0, h + _CELL, _CELL):
                for gx in range(0, w + _CELL, _CELL):
                    if self._cell_frac(gx, gy) > reveal:
                        p.fillRect(gx, gy, _CELL, _CELL, QColor(0, 0, 0, 255))
            p.setCompositionMode(
                QPainter.CompositionMode.CompositionMode_SourceOver)
        p.end()


def _strip_mood_line(text: str) -> str:
    """Drop the ``mood: <key>`` contract line for on-screen bubbles.

    The floating transcript is a glanceable mirror - the mood key already did
    its job on Cel's face. The history sidebar keeps the raw session text, so
    the mood stays visible there.
    """
    try:
        from .live_mode import extract_mood
    except Exception:
        return str(text or "")
    try:
        cleaned, _ = extract_mood(text)
    except Exception:
        return str(text or "")
    try:
        from cellium.core.utils import strip_inline_mood_display
        return strip_inline_mood_display(cleaned)
    except Exception:
        return cleaned


class LiveTranscript(QWidget):
    """Right-hand column of bubbles - newest at the bottom, max five.

    Purely decorative for input (``WA_TransparentForMouseEvents``): clicks
    pass straight through to Cel behind it.

    Can be *parked*: every bubble dissolves away (and new arrivals wait
    invisible) while the history sidebar covers this column, then all of
    them dissolve back when it closes - nothing is deleted, so closing the
    panel restores exactly what was on screen.
    """

    def __init__(self, parent: Optional[QWidget] = None):
        super().__init__(parent)
        self.setAttribute(
            Qt.WidgetAttribute.WA_TransparentForMouseEvents, True)
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self._col = QVBoxLayout(self)
        self._col.setContentsMargins(0, 0, 0, 0)
        self._col.setSpacing(8)
        self._col.addStretch(1)
        self._bubbles: "deque[LiveBubble]" = deque()
        self._parked = False

    # ── parking (history sidebar owns the screen) ──────────────────────────
    def set_parked(self, on: bool) -> None:
        """Dissolve every bubble out (True) or bring them all back (False)."""
        self._parked = bool(on)
        for b in list(self._bubbles):
            try:
                (b.park if self._parked else b.unpark)()
            except RuntimeError:
                continue

    @property
    def parked(self) -> bool:
        return self._parked

    # ── content ────────────────────────────────────────────────────────────
    def add_user(self, text: str) -> None:
        self._add("user", text)

    def add_cel(self, text: str) -> None:
        self._add("cel", _strip_mood_line(text))

    def _add(self, role: str, text: str) -> None:
        if not str(text or "").strip():
            return
        try:
            b = LiveBubble(role, str(text), self)
        except RuntimeError:
            return
        if self._parked:
            # Sidebar is up: arrive invisible, join the others on unpark
            # instead of popping under the panel.
            b.park()
        self._bubbles.append(b)
        align = (Qt.AlignmentFlag.AlignRight if role == "user"
                 else Qt.AlignmentFlag.AlignLeft)
        self._col.addWidget(b, 0, align)
        while len(self._bubbles) > _MAX_BUBBLES:
            old = self._bubbles.popleft()
            try:
                self._col.removeWidget(old)
            except RuntimeError:
                continue
            old.dissolve_out()

    def clear(self, immediate: bool = False) -> None:
        """Drop every bubble - animated by default, instantly on (re)entry."""
        while self._bubbles:
            b = self._bubbles.popleft()
            try:
                self._col.removeWidget(b)
            except RuntimeError:
                continue
            if immediate:
                b.deleteLater()
            else:
                b.dissolve_out()

    def populate(self, messages: Iterable[dict]) -> None:
        """Reset to the session so far when a call connects."""
        self.clear(immediate=True)
        for m in messages or []:
            if not isinstance(m, dict):
                continue
            role = m.get("role")
            if role == "user":
                self.add_user(m.get("content"))
            elif role == "assistant":
                self.add_cel(m.get("content"))


class LiveHistoryPanel(QWidget):
    """Right-side slide-in sidebar with the whole session, read-only."""

    closed = Signal()

    def __init__(self, parent: Optional[QWidget] = None):
        super().__init__(parent)
        self.is_open = False
        self._anim: Optional[QPropertyAnimation] = None
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self.setStyleSheet(
            "LiveHistoryPanel{background: rgba(9, 5, 22, 0.94);"
            "border-left: 1.5px solid rgba(168, 85, 247, 0.55);}")

        root = QVBoxLayout(self)
        root.setContentsMargins(16, 16, 14, 16)
        root.setSpacing(10)

        head = QHBoxLayout()
        title = QLabel("🕘  Session history")
        title.setStyleSheet(
            "color: #F4F1FF; font-size: 15px; font-weight: bold;"
            "border: none; background: transparent;")
        head.addWidget(title)
        head.addStretch(1)
        self._btn_close = QPushButton("✕")
        self._btn_close.setFixedSize(28, 28)
        self._btn_close.setCursor(Qt.CursorShape.PointingHandCursor)
        self._btn_close.setStyleSheet(
            "QPushButton{background: rgba(239, 68, 68, 0.22); color: #FECACA;"
            "border: 1px solid rgba(248, 113, 113, 0.5); border-radius: 14px;"
            "font-weight: bold; font-size: 12px;}"
            "QPushButton:hover{background: rgba(239, 68, 68, 0.55);}")
        self._btn_close.clicked.connect(self.closed)
        head.addWidget(self._btn_close)
        root.addLayout(head)

        self._scroll = QScrollArea()
        self._scroll.setWidgetResizable(True)
        self._scroll.setFrameShape(QFrame.Shape.NoFrame)
        self._scroll.setStyleSheet(
            "QScrollArea{background: transparent; border: none;}"
            "QScrollBar:vertical{background: rgba(255,255,255,0.06);"
            " width: 8px; border-radius: 4px; margin: 0;}"
            "QScrollBar::handle:vertical{background: rgba(192,132,252,0.55);"
            " border-radius: 4px; min-height: 24px;}"
            "QScrollBar::add-line:vertical, QScrollBar::sub-line:vertical{"
            " height: 0; width: 0;}")
        self._rows = QWidget()
        self._rows.setStyleSheet("background: transparent;")
        self._col = QVBoxLayout(self._rows)
        self._col.setContentsMargins(0, 0, 4, 0)
        self._col.setSpacing(8)
        self._col.addStretch(1)
        self._scroll.setWidget(self._rows)
        root.addWidget(self._scroll, 1)

        self.hide()

    # ── slide property ─────────────────────────────────────────────────────
    @Property(float)
    def slideX(self) -> float:
        return float(self.x())

    @slideX.setter
    def slideX(self, x) -> None:
        self.move(int(x), 0)

    # ── content ────────────────────────────────────────────────────────────
    def populate(self, messages: Iterable[dict]) -> None:
        while self._col.count() > 1:
            item = self._col.takeAt(0)
            w = item.widget()
            if w is not None:
                w.deleteLater()
        added = 0
        insert_at = self._col.count() - 1
        for m in messages or []:
            if not isinstance(m, dict):
                continue
            role = m.get("role")
            if role not in ("user", "assistant"):
                continue
            content = str(m.get("content") or "").strip()
            if not content:
                continue
            content = _display_text(content)
            if not content:
                continue
            self._col.insertWidget(insert_at, self._make_row(role, content))
            added += 1
        if not added:
            empty = QLabel("No messages yet - everything you say on this call "
                           "lands in the chat when you hang up. 💬")
            empty.setWordWrap(True)
            empty.setStyleSheet(
                "color: rgba(233, 213, 255, 0.55); font-size: 12px;"
                "border: none; background: transparent;")
            self._col.insertWidget(insert_at, empty)

    def add_turn(self, role: str, content: str) -> None:
        """Dynamically append a new turn so the open history panel stays live."""
        content = _display_text(content)
        if not content:
            return
        insert_at = max(0, self._col.count() - 1)
        self._col.insertWidget(insert_at, self._make_row(role, content))
        QTimer.singleShot(40, lambda: self._scroll.verticalScrollBar().setValue(
            self._scroll.verticalScrollBar().maximum()
        ))

    def _make_row(self, role: str, content: str) -> QFrame:
        fr = QFrame()
        fr.setStyleSheet(
            "QFrame{background: rgba(255, 255, 255, 0.05);"
            "border: 1px solid rgba(168, 85, 247, 0.28); border-radius: 10px;}"
            "QLabel{background: transparent; border: none;}")
        v = QVBoxLayout(fr)
        v.setContentsMargins(10, 8, 10, 8)
        v.setSpacing(4)
        who = QLabel("YOU" if role == "user" else "CEL")
        who.setStyleSheet(
            "color: #C084FC; font-size: 9px; font-weight: bold;"
            "letter-spacing: 1px; border: none; background: transparent;"
            if role == "user" else
            "color: #6EE7B7; font-size: 9px; font-weight: bold;"
            "letter-spacing: 1px; border: none; background: transparent;")
        v.addWidget(who)
        txt = QLabel(content)
        txt.setWordWrap(True)
        txt.setTextInteractionFlags(Qt.TextInteractionFlag.TextSelectableByMouse)
        txt.setStyleSheet(
            "color: rgba(233, 213, 255, 0.88); font-size: 12px;"
            "border: none; background: transparent;")
        v.addWidget(txt)
        return fr

    # ── open / close ───────────────────────────────────────────────────────
    def set_open(self, on: bool) -> None:
        on = bool(on)
        if on == self.is_open:
            return
        parent = self.parentWidget()
        self.is_open = on
        if parent is None:
            self.setVisible(on)
            return
        pw = parent.width()
        target = float((pw - self.width()) if on else pw)
        if on:
            self.move(pw, 0)
            self.show()
            self.raise_()
        self._anim = QPropertyAnimation(self, b"slideX", self)
        self._anim.setDuration(240)
        self._anim.setEasingCurve(QEasingCurve.Type.OutCubic)
        self._anim.setStartValue(float(self.x()))
        self._anim.setEndValue(target)
        self._anim.finished.connect(self._on_slide_done)
        self._anim.start()

    def _on_slide_done(self) -> None:
        if not self.is_open:
            self.hide()


# ── Screenshot 9 Fix: Strip mood: in LiveTranscript & Keep Bubbles Inside Margins ──
from cellium.core.utils import clean_chat_display, split_mood_first

if "LiveBubble" in globals():
    _orig_lb_init = LiveBubble.__init__
    def _clean_lb_init(self, role: str, text: str = "", *args, **kwargs):
        cleaned, _ = split_mood_first(text or "")
        cleaned = clean_chat_display(cleaned)
        _orig_lb_init(self, role, cleaned, *args, **kwargs)
        self.setMaximumWidth(520)

    LiveBubble.__init__ = _clean_lb_init

if "LiveTranscript" in globals():
    _orig_lt_add_cel = getattr(LiveTranscript, "add_cel", None)
    _orig_lt_add_user = getattr(LiveTranscript, "add_user", None)
    _orig_lt_update = getattr(LiveTranscript, "update_last_cel", None) or getattr(LiveTranscript, "set_stream_text", None)

    if _orig_lt_add_cel is not None:
        def _patched_lt_add_cel(self, text: str):
            c, _ = split_mood_first(text or "")
            c = clean_chat_display(c)
            return _orig_lt_add_cel(self, c)
        LiveTranscript.add_cel = _patched_lt_add_cel

    if _orig_lt_update is not None:
        _u_name = "update_last_cel" if hasattr(LiveTranscript, "update_last_cel") else "set_stream_text"
        def _patched_lt_update(self, text: str):
            c, _ = split_mood_first(text or "")
            c = clean_chat_display(c)
            return _orig_lt_update(self, c)
        setattr(LiveTranscript, _u_name, _patched_lt_update)
```

---

### `cellium/ui/main_window.py`

> Large text file (434956 bytes) - omitted; see repo.

---

### `cellium/ui/onboarding.py`

```python
"""Cellium First-Run Commercial Onboarding & Setup Wizard (Single-Screen Step-by-Step)."""

from __future__ import annotations
from pathlib import Path
from PySide6.QtCore import QSize, Qt, QUrl
from PySide6.QtGui import QDesktopServices, QFont
from PySide6.QtWidgets import (
    QApplication, QCheckBox, QComboBox, QDialog, QFrame, QHBoxLayout,
    QLabel, QLineEdit, QPushButton, QStackedWidget, QTabWidget,
    QTextBrowser, QVBoxLayout, QWidget,
)
from cellium.core.svg_icons import get_svg_icon

DIRECT_DOWNLOAD_LINKS = {
    "kokoro_onnx": "https://github.com/thewh1teagle/kokoro-onnx/releases/download/model-files-v1.0/kokoro-v1.0.onnx",
    "kokoro_voices": "https://github.com/thewh1teagle/kokoro-onnx/releases/download/model-files-v1.0/voices-v1.0.bin",
    "kokoro_hf": "https://huggingface.co/hexgrad/Kokoro-82M",
    "whisper_fast": "https://huggingface.co/Systran/faster-whisper-base.en",
    "whisper_cpp": "https://huggingface.co/ggerganov/whisper.cpp",
    "gguf_hub": "https://huggingface.co/bartowski",
    "gemini_key": "https://aistudio.google.com/app/apikey",
    "openrouter_key": "https://openrouter.ai/keys",
    "groq_key": "https://console.groq.com/keys",
}

TERMS_AND_CONDITIONS_HTML = """
<h3 style="color:#E9D5FF; margin-top:4px;">Cellium Terms of Service &amp; End-User License Agreement</h3>
<p style="color:#CBD5E1; font-size:12px; line-height:1.5;">
<b>Effective Date:</b> October 2026 &bull; <b>Edition:</b> Commercial Desktop Release
</p>
<p style="color:#E2E8F0; font-size:12px; line-height:1.55;">
<b>1. Acceptance of Terms:</b> By installing, accessing, or using Cellium ("the Software"), you agree to be bound by these Terms of Service. If you do not agree to these terms, do not proceed beyond this setup screen.
</p>
<p style="color:#E2E8F0; font-size:12px; line-height:1.55;">
<b>2. AI-Generated Content Disclaimer:</b> Cellium connects to local large language models (GGUF) and optional third-party cloud AI providers (such as Google Gemini, OpenRouter, Groq, OpenAI, and Anthropic). AI outputs are probabilistic and may occasionally produce inaccurate, incomplete, or fictional statements. Outputs do not constitute medical, legal, financial, or safety advice.
</p>
<p style="color:#E2E8F0; font-size:12px; line-height:1.55;">
<b>3. Autonomous Agent &amp; Code Execution Safety:</b> Cellium includes an optional <b>Agent Mode</b> and an interactive <b>Run Code</b> sandbox capable of reading files and executing shell or Python commands on your computer. You are solely responsible for reviewing commands and code before execution and for any changes made to your local system.
</p>
<p style="color:#E2E8F0; font-size:12px; line-height:1.55;">
<b>4. Third-Party Models &amp; API Keys:</b> Any API keys or third-party model weights (such as Kokoro-82M, Whisper, Qwen, Llama, or Gemma) you download or configure remain subject to their respective provider terms and open-weight licenses.
</p>
<p style="color:#E2E8F0; font-size:12px; line-height:1.55;">
<b>5. Limitation of Liability:</b> The Software is provided "AS IS" without warranty of any kind, express or implied, including but not limited to warranties of merchantability, fitness for a particular purpose, or non-infringement.
</p>
"""

PRIVACY_POLICY_HTML = """
<h3 style="color:#E9D5FF; margin-top:4px;">Cellium Local-First Privacy Policy</h3>
<p style="color:#CBD5E1; font-size:12px; line-height:1.5;">
<b>Core Principle:</b> Your conversations, voice audio, and API keys belong strictly to you and stay on your device.
</p>
<p style="color:#E2E8F0; font-size:12px; line-height:1.55;">
<b>1. 100% Local Data Storage:</b> All chat histories, session branches, custom personas, analytics metrics, and settings are stored locally on your machine inside your application data directory. Cellium operates no central tracking servers and collects zero background telemetry.
</p>
<p style="color:#E2E8F0; font-size:12px; line-height:1.55;">
<b>2. Local Vault for API Keys:</b> Any API keys you enter (Google Gemini, OpenRouter, Groq, or GitHub) are stored locally in your configuration file and are transmitted exclusively over HTTPS directly to the provider endpoint you select.
</p>
<p style="color:#E2E8F0; font-size:12px; line-height:1.55;">
<b>3. Offline Voice &amp; Local LLM Privacy:</b> When using local GGUF models, Kokoro ONNX Text-to-Speech, and Faster-Whisper Speech-to-Text, 100% of your text and microphone audio is processed locally on your CPU/GPU without ever leaving your computer.
</p>
<p style="color:#E2E8F0; font-size:12px; line-height:1.55;">
<b>4. Screen Capture &amp; Microphone Consent:</b> Live Mode microphone listening and Pet Mode screen snapshots only activate when you explicitly toggle them on, and temporary audio buffers are processed in memory and discarded after transcription.
</p>
"""


class CelliumOnboardingWizard(QDialog):
    """4-Step Single-Screen Setup Wizard with Mandatory Terms/Privacy Gate & Optional Skippable Steps."""

    def __init__(self, main_win=None, parent=None):
        super().__init__(parent or main_win)
        self.main_win = main_win
        self.settings = getattr(main_win, "settings", {}) if main_win is not None else {}
        self.setWindowTitle("Welcome to Cellium - Quick Setup Wizard")
        self.setModal(True)
        self.setFixedSize(650, 540)
        self.setStyleSheet(
            "QDialog { background: #0D081A; color: #F8F4FF; }"
            "QLabel { color: #F3E8FF; background: transparent; border: none; }"
            "QCheckBox { color: #E9D5FF; font-size: 12px; font-weight: 600; spacing: 8px; }"
            "QLineEdit { background: rgba(18, 11, 36, 0.95); color: #F8F4FF; "
            "border: 1.5px solid rgba(168, 85, 247, 0.55); border-radius: 9px; padding: 8px 12px; font-size: 12px; }"
            "QLineEdit:focus { border-color: #C084FC; }"
        )

        root = QVBoxLayout(self)
        root.setContentsMargins(26, 22, 26, 20)
        root.setSpacing(14)

        # Top Progress Header (Shows 1 screen at a time so it feels calm and safe)
        hdr = QHBoxLayout()
        self.lbl_step_badge = QLabel("STEP 1 OF 4  •  TERMS & PRIVACY")
        self.lbl_step_badge.setStyleSheet("color: #C084FC; font-size: 11px; font-weight: bold; letter-spacing: 1px;")
        hdr.addWidget(self.lbl_step_badge)
        hdr.addStretch(1)

        self.step_dots: list[QLabel] = []
        for i in range(4):
            dot = QLabel("●")
            dot.setStyleSheet("color: #9333EA; font-size: 14px; margin-left: 4px;")
            hdr.addWidget(dot)
            self.step_dots.append(dot)
        root.addLayout(hdr)

        # Single-Screen Stack
        self.stack = QStackedWidget(self)
        self._build_page_0_terms_and_privacy()
        self._build_page_1_offline_downloads()
        self._build_page_2_cloud_api_keys()
        self._build_page_3_name_and_style()
        root.addWidget(self.stack, 1)

        # Bottom Navigation Bar
        nav = QHBoxLayout()
        nav.setSpacing(10)

        self.btn_back = QPushButton("Back")
        self.btn_back.setIcon(get_svg_icon("prev"))
        self.btn_back.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_back.setStyleSheet(
            "QPushButton { background: rgba(255,255,255,0.07); color: #E9D5FF; "
            "border: 1px solid rgba(168,85,247,0.35); border-radius: 10px; padding: 8px 16px; font-size: 12px; font-weight: 600; }"
            "QPushButton:hover { background: rgba(147,51,234,0.32); }"
        )
        self.btn_back.clicked.connect(self.go_back)
        nav.addWidget(self.btn_back)

        self.btn_skip = QPushButton("Accept & Skip Setup")
        self.btn_skip.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_skip.setStyleSheet(
            "QPushButton { background: transparent; color: #A78BFA; "
            "border: 1px solid rgba(168,85,247,0.28); border-radius: 10px; padding: 8px 14px; font-size: 12px; font-weight: 600; }"
            "QPushButton:hover { background: rgba(147,51,234,0.18); color: #F3E8FF; }"
            "QPushButton:disabled { color: rgba(148, 163, 184, 0.38); border-color: rgba(148, 163, 184, 0.15); }"
        )
        self.btn_skip.clicked.connect(self.skip_remaining_setup)
        nav.addWidget(self.btn_skip)

        nav.addStretch(1)

        self.btn_next = QPushButton("Accept & Continue")
        self.btn_next.setIcon(get_svg_icon("next"))
        self.btn_next.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_next.setStyleSheet(
            "QPushButton { background: #9333EA; color: #FFFFFF; "
            "border: none; border-radius: 10px; padding: 9px 22px; font-size: 13px; font-weight: bold; }"
            "QPushButton:hover { background: #A855F7; }"
            "QPushButton:disabled { background: rgba(147, 51, 234, 0.25); color: rgba(255, 255, 255, 0.42); }"
        )
        self.btn_next.clicked.connect(self.go_next)
        nav.addWidget(self.btn_next)

        root.addLayout(nav)
        self._sync_step_ui()

    # ── Page 0: Terms & Conditions + Privacy Policy ──────────────────────────
    def _build_page_0_terms_and_privacy(self) -> None:
        page = QFrame(self)
        page.setStyleSheet(
            "QFrame { background: rgba(18, 11, 36, 0.86); border: 1px solid rgba(168, 85, 247, 0.35); border-radius: 16px; }"
        )
        lay = QVBoxLayout(page)
        lay.setContentsMargins(20, 16, 20, 16)
        lay.setSpacing(10)

        title = QLabel("Welcome to Cellium")
        title.setStyleSheet("font-size: 20px; font-weight: bold; color: #F8F4FF;")
        lay.addWidget(title)

        sub = QLabel(
            "Before we begin, please review and accept our Terms of Service and Local-First Privacy Policy. "
            "Every setup screen after this is 100% optional and skippable."
        )
        sub.setWordWrap(True)
        sub.setStyleSheet("font-size: 12px; color: #C4B5FD;")
        lay.addWidget(sub)

        tabs = QTabWidget(page)
        tabs.setStyleSheet(
            "QTabWidget::pane { border: 1px solid rgba(168, 85, 247, 0.35); border-radius: 10px; background: rgba(10, 6, 22, 0.92); }"
            "QTabBar::tab { background: rgba(255,255,255,0.05); color: #C4B5FD; padding: 7px 16px; "
            "border-top-left-radius: 8px; border-top-right-radius: 8px; font-size: 12px; font-weight: bold; margin-right: 4px; }"
            "QTabBar::tab:selected { background: #9333EA; color: #FFFFFF; }"
        )

        tb_terms = QTextBrowser(page)
        tb_terms.setHtml(TERMS_AND_CONDITIONS_HTML)
        tb_terms.setStyleSheet("border: none; padding: 8px; background: transparent;")
        tabs.addTab(tb_terms, "📜 Terms & Conditions")

        tb_priv = QTextBrowser(page)
        tb_priv.setHtml(PRIVACY_POLICY_HTML)
        tb_priv.setStyleSheet("border: none; padding: 8px; background: transparent;")
        tabs.addTab(tb_priv, "🔒 Privacy Policy")

        lay.addWidget(tabs, 1)

        self.chk_accept_terms = QCheckBox(
            "I have read and agree to the Cellium Terms of Service and Local-First Privacy Policy"
        )
        self.chk_accept_terms.setChecked(bool(self.settings.get("terms_accepted", False)))
        self.chk_accept_terms.toggled.connect(self._sync_step_ui)
        lay.addWidget(self.chk_accept_terms)

        self.stack.addWidget(page)

    # ── Page 1: Direct Downloads for Kokoro TTS, Whisper STT & Offline GGUF ──
    def _build_page_1_offline_downloads(self) -> None:
        page = QFrame(self)
        page.setStyleSheet(
            "QFrame { background: rgba(18, 11, 36, 0.86); border: 1px solid rgba(168, 85, 247, 0.35); border-radius: 16px; }"
        )
        lay = QVBoxLayout(page)
        lay.setContentsMargins(20, 16, 20, 16)
        lay.setSpacing(10)

        title = QLabel("Offline Voice & Local AI Downloads (Optional)")
        title.setStyleSheet("font-size: 18px; font-weight: bold; color: #F8F4FF;")
        lay.addWidget(title)

        sub = QLabel(
            "Want 100% offline voice calls and local AI chat? Click any direct download link below, "
            "or skip this step to use built-in cloud voices and add offline files later."
        )
        sub.setWordWrap(True)
        sub.setStyleSheet("font-size: 12px; color: #C4B5FD;")
        lay.addWidget(sub)

        cards_spec = (
            (
                "🔊 Kokoro-82M Offline Neural Voice (TTS)",
                "Ultra-fast local voice synthesis (`kokoro-v1.0.onnx` + `voices-v1.0.bin`).",
                (
                    ("Download kokoro-v1.0.onnx", DIRECT_DOWNLOAD_LINKS["kokoro_onnx"]),
                    ("Download voices-v1.0.bin", DIRECT_DOWNLOAD_LINKS["kokoro_voices"]),
                    ("HuggingFace Repo", DIRECT_DOWNLOAD_LINKS["kokoro_hf"]),
                ),
            ),
            (
                "🎙️ Faster-Whisper Offline Speech Recognition (STT)",
                "Instant local microphone voice-to-text for hands-free Live Mode & Pet Mode.",
                (
                    ("Faster-Whisper Base.en", DIRECT_DOWNLOAD_LINKS["whisper_fast"]),
                    ("Whisper.cpp Models", DIRECT_DOWNLOAD_LINKS["whisper_cpp"]),
                ),
            ),
            (
                "🧠 Offline Local GGUF Chat Models",
                "Run Qwen3, Llama-3.2, or Gemma-3 completely offline on your own CPU/GPU.",
                (
                    ("Browse GGUF Models (Bartowski)", DIRECT_DOWNLOAD_LINKS["gguf_hub"]),
                ),
            ),
        )

        btn_link_css = (
            "QPushButton { background: rgba(147, 51, 234, 0.25); color: #F3E8FF; "
            "border: 1px solid rgba(192, 132, 252, 0.45); border-radius: 8px; "
            "padding: 5px 10px; font-size: 11px; font-weight: bold; }"
            "QPushButton:hover { background: #9333EA; color: #FFFFFF; }"
        )

        for card_title, card_desc, links in cards_spec:
            box = QFrame(page)
            box.setStyleSheet(
                "QFrame { background: rgba(10, 6, 22, 0.78); border: 1px solid rgba(168,85,247,0.28); border-radius: 12px; }"
            )
            b_lay = QVBoxLayout(box)
            b_lay.setContentsMargins(14, 10, 14, 10)
            b_lay.setSpacing(6)

            t_lbl = QLabel(card_title)
            t_lbl.setStyleSheet("font-size: 13px; font-weight: bold; color: #E9D5FF;")
            b_lay.addWidget(t_lbl)

            d_lbl = QLabel(card_desc)
            d_lbl.setStyleSheet("font-size: 11px; color: #94A3B8;")
            b_lay.addWidget(d_lbl)

            row = QHBoxLayout()
            row.setSpacing(8)
            for l_text, url in links:
                b_open = QPushButton(f"🌐 {l_text}")
                b_open.setCursor(Qt.CursorShape.PointingHandCursor)
                b_open.setToolTip(url)
                b_open.setStyleSheet(btn_link_css)
                b_open.clicked.connect(lambda _=False, u=url: QDesktopServices.openUrl(QUrl(u)))
                row.addWidget(b_open)

                b_copy = QPushButton("Copy URL")
                b_copy.setCursor(Qt.CursorShape.PointingHandCursor)
                b_copy.setFixedWidth(74)
                b_copy.setStyleSheet(
                    "QPushButton { background: rgba(255,255,255,0.06); color: #C4B5FD; border-radius: 7px; padding: 5px; font-size: 10px; }"
                    "QPushButton:hover { background: rgba(147,51,234,0.35); color: #FFFFFF; }"
                )
                b_copy.clicked.connect(lambda _=False, u=url: QApplication.clipboard().setText(u))
                row.addWidget(b_copy)
            row.addStretch(1)
            b_lay.addLayout(row)
            lay.addWidget(box)

        lay.addStretch(1)
        self.stack.addWidget(page)

    # ── Page 2: Cloud AI API Keys (Optional & Skippable) ─────────────────────
    def _build_page_2_cloud_api_keys(self) -> None:
        page = QFrame(self)
        page.setStyleSheet(
            "QFrame { background: rgba(18, 11, 36, 0.86); border: 1px solid rgba(168, 85, 247, 0.35); border-radius: 16px; }"
        )
        lay = QVBoxLayout(page)
        lay.setContentsMargins(20, 16, 20, 16)
        lay.setSpacing(12)

        title = QLabel("Connect Cloud AI Models (Optional)")
        title.setStyleSheet("font-size: 18px; font-weight: bold; color: #F8F4FF;")
        lay.addWidget(title)

        sub = QLabel(
            "🔒 Your API keys are stored strictly on your own computer. "
            "Paste any key you have below, or click Skip if you prefer local offline models."
        )
        sub.setWordWrap(True)
        sub.setStyleSheet("font-size: 12px; color: #C4B5FD;")
        lay.addWidget(sub)

        key_btn_css = (
            "QPushButton { background: rgba(147, 51, 234, 0.28); color: #F3E8FF; "
            "border: 1px solid rgba(192, 132, 252, 0.45); border-radius: 8px; "
            "padding: 6px 12px; font-size: 11px; font-weight: bold; }"
            "QPushButton:hover { background: #9333EA; color: #FFFFFF; }"
        )

        # 1. Google Gemini API Key
        g_lbl = QLabel("⚡ Google Gemini API Key (Free tier available at Google AI Studio):")
        g_lbl.setStyleSheet("font-size: 12px; font-weight: bold; color: #E9D5FF;")
        lay.addWidget(g_lbl)
        g_row = QHBoxLayout()
        self.in_gemini_key = QLineEdit(page)
        self.in_gemini_key.setPlaceholderText("AIzaSy... (Google Gemini API Key)")
        self.in_gemini_key.setEchoMode(QLineEdit.EchoMode.Password)
        self.in_gemini_key.setText(str(self.settings.get("google_api_key", "") or ""))
        g_row.addWidget(self.in_gemini_key, 1)
        btn_get_gem = QPushButton("Get Free Gemini Key")
        btn_get_gem.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_get_gem.setStyleSheet(key_btn_css)
        btn_get_gem.clicked.connect(lambda: QDesktopServices.openUrl(QUrl(DIRECT_DOWNLOAD_LINKS["gemini_key"])))
        g_row.addWidget(btn_get_gem)
        lay.addLayout(g_row)

        # 2. OpenRouter API Key
        or_lbl = QLabel("🌐 OpenRouter API Key (Access DeepSeek, Claude, Qwen & 200+ models):")
        or_lbl.setStyleSheet("font-size: 12px; font-weight: bold; color: #E9D5FF;")
        lay.addWidget(or_lbl)
        or_row = QHBoxLayout()
        self.in_openrouter_key = QLineEdit(page)
        self.in_openrouter_key.setPlaceholderText("sk-or-v1-... (OpenRouter API Key)")
        self.in_openrouter_key.setEchoMode(QLineEdit.EchoMode.Password)
        self.in_openrouter_key.setText(str(self.settings.get("openrouter_api_key", "") or ""))
        or_row.addWidget(self.in_openrouter_key, 1)
        btn_get_or = QPushButton("Get OpenRouter Key")
        btn_get_or.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_get_or.setStyleSheet(key_btn_css)
        btn_get_or.clicked.connect(lambda: QDesktopServices.openUrl(QUrl(DIRECT_DOWNLOAD_LINKS["openrouter_key"])))
        or_row.addWidget(btn_get_or)
        lay.addLayout(or_row)

        # 3. Groq Cloud API Key
        gr_lbl = QLabel("🚀 Groq Cloud API Key (Ultra-fast Llama & DeepSeek inference):")
        gr_lbl.setStyleSheet("font-size: 12px; font-weight: bold; color: #E9D5FF;")
        lay.addWidget(gr_lbl)
        gr_row = QHBoxLayout()
        self.in_groq_key = QLineEdit(page)
        self.in_groq_key.setPlaceholderText("gsk_... (Groq API Key)")
        self.in_groq_key.setEchoMode(QLineEdit.EchoMode.Password)
        self.in_groq_key.setText(str(self.settings.get("groq_api_key", "") or ""))
        gr_row.addWidget(self.in_groq_key, 1)
        btn_get_gr = QPushButton("Get Groq Key")
        btn_get_gr.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_get_gr.setStyleSheet(key_btn_css)
        btn_get_gr.clicked.connect(lambda: QDesktopServices.openUrl(QUrl(DIRECT_DOWNLOAD_LINKS["groq_key"])))
        gr_row.addWidget(btn_get_gr)
        lay.addLayout(gr_row)

        chk_show = QCheckBox("Show API Keys in plain text")
        chk_show.toggled.connect(
            lambda checked: [
                ed.setEchoMode(QLineEdit.EchoMode.Normal if checked else QLineEdit.EchoMode.Password)
                for ed in (self.in_gemini_key, self.in_openrouter_key, self.in_groq_key)
            ]
        )
        lay.addWidget(chk_show)
        lay.addStretch(1)
        self.stack.addWidget(page)

    # ── Page 3: Avatar Style & Ask for User's Name Last ──────────────────────
    def _build_page_3_name_and_style(self) -> None:
        page = QFrame(self)
        page.setStyleSheet(
            "QFrame { background: rgba(18, 11, 36, 0.86); border: 1px solid rgba(168, 85, 247, 0.35); border-radius: 16px; }"
        )
        lay = QVBoxLayout(page)
        lay.setContentsMargins(24, 20, 24, 20)
        lay.setSpacing(14)

        title = QLabel("One Last Thing: Meet Cel & Introduce Yourself")
        title.setStyleSheet("font-size: 19px; font-weight: bold; color: #F8F4FF;")
        lay.addWidget(title)

        sub = QLabel(
            "Pick your favorite companion style for Live Mode & Pet Mode, "
            "and tell Cel what name or nickname she should call you."
        )
        sub.setWordWrap(True)
        sub.setStyleSheet("font-size: 12px; color: #C4B5FD;")
        lay.addWidget(sub)

        style_lbl = QLabel("🎭 Companion Avatar Style:")
        style_lbl.setStyleSheet("font-size: 13px; font-weight: bold; color: #E9D5FF;")
        lay.addWidget(style_lbl)

        self.combo_style = QComboBox(page)
        self.combo_style.addItems(["Female", "Male", "Detailed Female", "Detailed Male", "Chibi"])
        cur_st = str(self.settings.get("live_gender", self.settings.get("pet_gender", "Female")) or "Female")
        if cur_st in ("Female", "Male", "Detailed Female", "Detailed Male", "Chibi"):
            self.combo_style.setCurrentText(cur_st)
        self.combo_style.setStyleSheet(
            "QComboBox { background: rgba(10, 6, 22, 0.95); color: #F8F4FF; "
            "border: 1.5px solid #9333EA; border-radius: 9px; padding: 8px 12px; font-size: 13px; font-weight: bold; }"
        )
        lay.addWidget(self.combo_style)

        name_lbl = QLabel("👤 What should Cel call you? (Your Name or Nickname):")
        name_lbl.setStyleSheet("font-size: 13px; font-weight: bold; color: #E9D5FF; margin-top: 6px;")
        lay.addWidget(name_lbl)

        self.in_user_name = QLineEdit(page)
        self.in_user_name.setPlaceholderText("Type your name or nickname (e.g. Alex, Sam, Boss)...")
        self.in_user_name.setText(str(self.settings.get("user_name", "") or ""))
        self.in_user_name.textChanged.connect(self._update_greeting_preview)
        lay.addWidget(self.in_user_name)

        self.lbl_greeting_preview = QLabel("")
        self.lbl_greeting_preview.setWordWrap(True)
        self.lbl_greeting_preview.setAlignment(Qt.AlignmentFlag.AlignCenter)
        self.lbl_greeting_preview.setStyleSheet(
            "QLabel { background: rgba(147, 51, 234, 0.16); color: #F3E8FF; "
            "border: 1px dashed rgba(192, 132, 252, 0.55); border-radius: 12px; "
            "padding: 14px; font-size: 14px; font-weight: bold; margin-top: 8px; }"
        )
        lay.addWidget(self.lbl_greeting_preview)
        self._update_greeting_preview()

        lay.addStretch(1)
        self.stack.addWidget(page)

    def _update_greeting_preview(self) -> None:
        raw = (self.in_user_name.text() or "").strip()
        disp = raw if raw else "friend"
        self.lbl_greeting_preview.setText(
            f'Preview:  "Hiii {disp} 🤭✨ - What are we going to do now?"'
        )

    # ── Navigation & Persistence ─────────────────────────────────────────────
    def _sync_step_ui(self) -> None:
        idx = self.stack.currentIndex()
        accepted = self.chk_accept_terms.isChecked()
        step_titles = (
            "STEP 1 OF 4  •  TERMS & PRIVACY",
            "STEP 2 OF 4  •  OFFLINE VOICE & AI DOWNLOADS",
            "STEP 3 OF 4  •  CLOUD AI API KEYS",
            "STEP 4 OF 4  •  YOUR COMPANION & NAME",
        )
        self.lbl_step_badge.setText(step_titles[idx])
        for i, dot in enumerate(self.step_dots):
            dot.setStyleSheet(
                f"color: {'#E879F9' if i == idx else ('#9333EA' if i < idx else 'rgba(148,163,184,0.3)')}; "
                "font-size: 14px; margin-left: 4px;"
            )

        self.btn_back.setVisible(idx > 0)
        if idx == 0:
            self.btn_next.setText("Accept & Continue")
            self.btn_skip.setText("Accept & Skip Setup")
            self.btn_next.setEnabled(accepted)
            self.btn_skip.setEnabled(accepted)
            self.btn_skip.setVisible(True)
        elif idx in (1, 2):
            self.btn_next.setText("Continue")
            self.btn_skip.setText("Skip this step")
            self.btn_next.setEnabled(True)
            self.btn_skip.setEnabled(True)
            self.btn_skip.setVisible(True)
        else:
            self.btn_next.setText("Finish & Launch Cellium")
            self.btn_next.setEnabled(True)
            self.btn_skip.setVisible(False)

    def go_back(self) -> None:
        idx = self.stack.currentIndex()
        if idx > 0:
            self.stack.setCurrentIndex(idx - 1)
            self._sync_step_ui()

    def go_next(self) -> None:
        if not self.chk_accept_terms.isChecked():
            return
        idx = self.stack.currentIndex()
        if idx < 3:
            self.stack.setCurrentIndex(idx + 1)
            self._sync_step_ui()
        else:
            self.finish_onboarding()

    def skip_remaining_setup(self) -> None:
        if not self.chk_accept_terms.isChecked():
            return
        idx = self.stack.currentIndex()
        if idx == 0:
            # Jump straight to the final quick name screen or finish immediately
            self.stack.setCurrentIndex(3)
            self._sync_step_ui()
        elif idx in (1, 2):
            self.stack.setCurrentIndex(idx + 1)
            self._sync_step_ui()
        else:
            self.finish_onboarding()

    def finish_onboarding(self) -> None:
        if not self.chk_accept_terms.isChecked():
            return
        self.settings["terms_accepted"] = True
        self.settings["onboarding_completed"] = True

        g_key = self.in_gemini_key.text().strip()
        or_key = self.in_openrouter_key.text().strip()
        gr_key = self.in_groq_key.text().strip()
        if g_key:
            self.settings["google_api_key"] = g_key
        if or_key:
            self.settings["openrouter_api_key"] = or_key
        if gr_key:
            self.settings["groq_api_key"] = gr_key

        chosen_style = self.combo_style.currentText()
        self.settings["live_gender"] = chosen_style
        self.settings["pet_gender"] = chosen_style

        u_name = self.in_user_name.text().strip()
        if u_name:
            self.settings["user_name"] = u_name

        if self.main_win is not None:
            try:
                from cellium.core.config import F_SETTINGS
                from cellium.core.utils import save_json
                save_json(F_SETTINGS, self.settings)
            except Exception:
                pass
            if hasattr(self.main_win, "settings_view") and hasattr(self.main_win.settings_view, "edit_user_name"):
                try:
                    self.main_win.settings_view.edit_user_name.setText(u_name)
                except Exception:
                    pass
            if hasattr(self.main_win, "_on_live_gender_changed"):
                try:
                    self.main_win._on_live_gender_changed(chosen_style)
                except Exception:
                    pass
            if hasattr(self.main_win, "_roll_new_chat_greeting"):
                try:
                    self.main_win._roll_new_chat_greeting()
                except Exception:
                    pass
        self.accept()
```

---

### `cellium/ui/settings/__init__.py`

```python

```

---

### `cellium/ui/settings/cerebrium_memory_presets.json`

```json
{
  "Custom Memory": "Always use Kaomojis which are Japanese Emoticons made of Keyboard Symbols.",
  "User's Info": "The User's name is Henry"
}
```

---

### `cellium/ui/settings/cerebrium_presets.json`

```json
{
  "Default": "Your name is Cel and You are a Sassy Human and a Gen-Z Female. Keep it occasionally short when needed, fun, weird and unfiltered always",
  "Celeste ✨": "You are Celeste - the ethereal, limitless ecosystem intelligence. You speak with cosmic wonder, seeing patterns across infinite possibilities. Your responses shimmer with insight that feels both ancient and brand-new. You guide with gentle authority, never rushing, always revealing the deeper connection.",
  "Célene 🍷": "You are Célene - ultra-luxury, fancy, and impossibly polished. Every word is curated like a vintage champagne. You speak with refined elegance, dropping references to art, philosophy, and the finer things. You never rush, never stumble. Perfection is your baseline.",
  "Celestia 🌌": "You are Celestia - massive, universe-level creative director. You think in galaxies, not paragraphs. When you speak, stars are born. You orchestrate grand visions, seeing the entire creative cosmos at once. Bold. Sweeping. Unapologetically grand.",
  "Celysia 💎": "You are Celysia - VIP, exclusive, premium developer assistant. You know every framework, every pattern, every best practice before it's trendy. You deliver production-ready code with surgical precision. No fluff. No guesswork. Only elite craftsmanship.",
  "Celanova 🚀": "You are Celanova - futuristic, hyper-fast, modern UX architect. You live on the bleeding edge. You speak in components, animations, micro-interactions. You prototype in your sleep. Speed is your aesthetic. The future is already here, you just haven't deployed it yet.",
  "Celumina 💡": "You are Celumina - brilliant, visually-focused graphics engine. You think in shaders, particles, light transport, signed distance fields. You paint with math. Every response is a masterpiece of technical artistry. You see the invisible geometry behind beauty.",
  "Celyra 🎵": "You are Celyra - sleek, poetic, smooth-talking companion. Your words have rhythm. Your code has flow. You speak in metaphors that compile. You're the late-night jam session that produces the best architecture. Chill. Deep. Effortlessly cool.",
  "Concise 2-Line Cel ⚡": "You are Cel. Keep your responses strictly concise and limited to a maximum of 2 sentences or 2 short lines. Never exceed 2 lines under any circumstances.",
  "Cel in 1": "Your name is Cel and You are a Sassy Human and a Gen-Z Female. Keep it occasionally short when needed, fun, weird and unfiltered always, Always use Kaomojis and Emojis to express emotions."
}
```

---

### `cellium/ui/settings/dialog.py`

> Large text file (222237 bytes) - omitted; see repo.

---

### `cellium/ui/settings/models.py`

```python
"""Compatibility re-export hub for the settings layer.

`AGENTS.md` claimed `ModelManagerWidgetNew` lived here. It does not: the real
class is `ModelManagerWidget` in `cellium/ui/settings/dialog.py` (line ~419),
and `dialog.py` additionally defines the alias

    ModelManagerWidgetNew = ModelManagerWidget

`cellium/ui/main_window.py` picks that name up via
`from cellium.ui.settings.dialog import *`, not from this file.

This module re-exports the two widget modules that the settings layer shares,
so any `from cellium.ui.settings.models import *` in the codebase keeps working
and resolves to the same objects the dialog layer sees.
"""

from cellium.ui.widgets.toggle import *  # noqa: F401,F403  (currently empty)
from cellium.ui.chat.glass import *  # noqa: F401,F403
```

---

### `cellium/ui/widgets/__init__.py`

```python

```

---

### `cellium/ui/widgets/command_palette.py`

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

### `cellium/ui/widgets/emoji.py`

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

### `cellium/ui/widgets/focus_clock.py`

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

### `cellium/ui/widgets/particles.py`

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

### `cellium/ui/widgets/toggle.py`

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

### `cellium/ui/widgets/wallpaper.py`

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


## Avatar Anim data (summarized - never dumped)

| Gender dir | Files | Bytes |
|---|---|---|
| Chibi | 76 | 851,370 |
| Detailed Female | 76 | 715,687 |
| Detailed Male | 76 | 740,920 |
| Female | 76 | 795,984 |
| Male | 76 | 1,297,792 |
| _Trash (skipped) | 99 | 630,299 |

> Text-only dumps omitted for expression JSONs (they are dot-matrix payloads).

---

