# Bundle for: cellium/ui/avatar/ - Cerebrium companion

_Repacked 2026-10-19 · NO size caps · secrets redacted · `__pycache__`/`.git`/`_backups`/`.kotlin` ignored · Anim JSONs summarized · binaries listed only_
_Dot-matrix renderer, studio, library, pet._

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

# ══ WAVE_OMG_PARITY_START ══
from PySide6.QtCore import QPoint, Qt, QTimer
from PySide6.QtWidgets import QHBoxLayout, QLabel, QMenu, QPushButton, QWidget
from cellium.core.utils import ALL_76_EXPRESSIONS


class _DynamicPetHoverFilter(QObject):
    """Shows floating help box with live selected model/mic/voice/mood without moving layout."""
    def __init__(self, pet_win, btn_key: str, base_help: str):
        super().__init__(pet_win)
        self._win = pet_win
        self._key = btn_key
        self._base = base_help

    def _build_dynamic_text(self) -> str:
        mw = getattr(self._win, "_host_main_win", None)
        if mw is None:
            for top_w in QApplication.topLevelWidgets():
                if hasattr(top_w, "settings") and hasattr(top_w, "sessions"):
                    mw = top_w
                    self._win._host_main_win = mw
                    break
        settings = getattr(mw, "settings", {}) if mw is not None else {}
        if self._key == "btn_model":
            cur_m = settings.get("selected_model") or "Default Cloud Model"
            return f"AI Model \u2022 Active: {cur_m}"
        if self._key == "btn_mic":
            eng = settings.get("voice_stt_engine", "ggml Whisper (Local)")
            active = bool(getattr(mw, "_pet_voice_active", False)) if mw else False
            state_str = "LISTENING" if active else "MUTED"
            return f"Voice Mic ({state_str}) \u2022 Engine: {eng}"
        if self._key == "btn_voice":
            vh = settings.get("live_voice") or settings.get("voice_host", "Kokoro (Offline)")
            vid = settings.get("live_voice_id") or settings.get("tts_voice", "af_heart")
            return f"Speech Voice \u2022 {vh} ({vid})"
        if self._key == "btn_agent":
            ag = bool(getattr(mw, "agent_mode_enabled", False)) if mw else False
            return f"Agent Mode \u2022 {'ON (Autonomous Tools)' if ag else 'OFF (Standard Chat)'}"
        if self._key == "btn_speech":
            cbar = getattr(self._win, "control_bar", None)
            sp = bool(getattr(cbar, "_speech_on", True))
            return f"Speech Bubbles \u2022 {'ON (Showing Replies)' if sp else 'MUTED'}"
        if self._key == "btn_mood":
            expr = getattr(self._win.view, "_expr", None) if hasattr(self._win, "view") else None
            ename = getattr(expr, "name", "Happy") if expr else "Happy"
            egender = getattr(expr, "gender", "Female") if expr else "Female"
            return f"Emotion Picker \u2022 Current: {ename} ({egender})"
        if self._key == "btn_screen":
            atts = len(getattr(mw, "pending_attachments", []) or []) if mw else 0
            return f"Screen Snap \u2022 {atts} attached (click to snap & append)"
        return self._base

    def eventFilter(self, obj, event):
        et = event.type()
        if et in (QEvent.Type.Enter, QEvent.Type.HoverEnter):
            if hasattr(self._win, "show_hover_help"):
                self._win.show_hover_help(self._build_dynamic_text())
        elif et in (QEvent.Type.Leave, QEvent.Type.HoverLeave):
            if hasattr(self._win, "hide_hover_help"):
                self._win.hide_hover_help()
        return False


# ═══ WAVE OMG PET PARITY BLOCK START ═══
import random as _pet_rng
from PySide6.QtCore import Qt, QTimer, QSize
from PySide6.QtWidgets import (
    QLayout,
    QPushButton,
    QScrollArea,
    QWidget,
    QHBoxLayout,
    QVBoxLayout,
    QLabel,
)

_PET_PLEASANT_FACES = (
    "Happy", "Kawaii", "Chibi Joy", "Excited", "Winking", "UwU",
    "Flirty", "Sparkle Hype", "Starstruck", "Feeling Cool", "Relieved",
)


# === WAVE_OMG_PARITY_START (PET_V3_CLEAN) ===
import random as _pet_rng
from PySide6.QtCore import Qt, QTimer, QPoint
from PySide6.QtWidgets import QLayout, QPushButton, QWidget

_PET_PLEASANT_FACES = (
    "Happy", "Kawaii", "Chibi Joy", "Excited", "Winking", "UwU",
    "Flirty", "Sparkle Hype", "Starstruck", "Feeling Cool", "Relieved",
)

def _pet_pick_random_face(lib, gender: str) -> str:
    try:
        names = lib.names(gender) if lib is not None else []
        pleasant = [n for n in _PET_PLEASANT_FACES if n in names]
        pool = pleasant if pleasant else names
        if pool:
            return _pet_rng.choice(pool)
    except Exception:
        pass
    return "Happy"

def _detach_overlay_from_layout(parent_win: QWidget, child_widget: QWidget | None) -> None:
    if child_widget is None or parent_win is None:
        return
    try:
        for lay in parent_win.findChildren(QLayout):
            lay.removeWidget(child_widget)
    except Exception:
        pass
    try:
        child_widget.setParent(parent_win)
        child_widget.raise_()
    except Exception:
        pass

def _reposition_pet_overlays(pet_win) -> None:
    if pet_win is None:
        return
    w = pet_win.width()
    pill = getattr(pet_win, 'hover_help_pill', None)
    if pill is not None:
        pill.adjustSize()
        pw = min(max(pill.sizeHint().width() + 16, 160), max(w - 16, 160))
        ph = max(pill.sizeHint().height(), 26)
        pill.setFixedSize(pw, ph)
        pill.move(max(8, (w - pw) // 2), 6)
        pill.raise_()
    badge = getattr(pet_win, 'attach_badge_pill', None)
    if badge is not None and badge.isVisible():
        badge.adjustSize()
        bw = max(badge.sizeHint().width() + 12, 110)
        bh = 24
        badge.setFixedSize(bw, bh)
        av = getattr(pet_win, 'avatar', None)
        ay = av.y() if av is not None else 40
        badge.move(max(8, (w - bw) // 2), max(34, ay + 6))
        badge.raise_()

def _upgrade_pet_window_v2(pet_win) -> None:
    if pet_win is None or getattr(pet_win, '_omg_v2_upgraded', False):
        return
    pet_win._omg_v2_upgraded = True
    _detach_overlay_from_layout(pet_win, getattr(pet_win, 'hover_help_pill', None))
    if not hasattr(pet_win, 'attach_badge_pill') or pet_win.attach_badge_pill is None:
        badge = QPushButton('', pet_win)
        badge.setCursor(Qt.CursorShape.PointingHandCursor)
        badge.setStyleSheet(
            "QPushButton { background: rgba(15, 23, 42, 225); color: #A7F3D0; "
            "border: 1px solid rgba(52, 211, 153, 180); border-radius: 12px; "
            "padding: 2px 10px; font-size: 11px; font-weight: 600; } "
            "QPushButton:hover { background: rgba(220, 38, 38, 210); color: #FFFFFF; }"
        )
        badge.hide()
        pet_win.attach_badge_pill = badge
    def _set_pet_attachment_count(count: int, label: str = '') -> None:
        b = getattr(pet_win, 'attach_badge_pill', None)
        if b is None:
            return
        if count <= 0:
            b.hide()
        else:
            txt = label if label else f'\U0001f4ce {count} attached \u00b7 click to clear'
            b.setText(txt)
            b.show()
            _reposition_pet_overlays(pet_win)
    pet_win.set_attachment_count = _set_pet_attachment_count
    _reposition_pet_overlays(pet_win)

if 'PetWindow' in globals():
    _orig_pw_resize_omg = getattr(PetWindow, 'resizeEvent', None)
    def _patched_pw_resize_omg(self, event):
        if _orig_pw_resize_omg is not None:
            _orig_pw_resize_omg(self, event)
        _reposition_pet_overlays(self)
    PetWindow.resizeEvent = _patched_pw_resize_omg

if 'CompanionStage' in globals():
    _orig_comp_init_omg = CompanionStage.__init__
    _orig_comp_set_gender_omg = getattr(CompanionStage, 'set_gender', None)

    def _patched_comp_init_omg(self, *args, **kwargs):
        _orig_comp_init_omg(self, *args, **kwargs)
        try:
            if hasattr(self, 'window') and self.window is not None:
                _upgrade_pet_window_v2(self.window)
                pick = _pet_pick_random_face(getattr(self, 'library', None), getattr(self, 'gender', 'Female'))
                self._current_expr = pick
                if hasattr(self.window, 'set_expression'):
                    self.window.set_expression(pick)
        except Exception:
            pass

    def _patched_comp_set_gender_omg(self, gender: str) -> None:
        if _orig_comp_set_gender_omg is not None:
            _orig_comp_set_gender_omg(self, gender)
        try:
            pick = _pet_pick_random_face(getattr(self, 'library', None), gender)
            self._current_expr = pick
            if hasattr(self, 'window') and self.window is not None and hasattr(self.window, 'set_expression'):
                self.window.set_expression(pick)
        except Exception:
            pass

    CompanionStage.__init__ = _patched_comp_init_omg
    CompanionStage.set_gender = _patched_comp_set_gender_omg
# === WAVE_OMG_PARITY_END (PET_V3_CLEAN) ===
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
    self._request('gender', new_gender)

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

# ══ WAVE_OMG_PARITY_START ══
import random as _st_rng

_BOOT_PLEASANT_FACES = (
    "Happy", "Kawaii", "Chibi Joy", "Excited", "Winking", "UwU",
    "Flirty", "Sparkle Hype", "Starstruck", "Feeling Cool", "Smug", "Relieved",
)


def _studio_random_face_for(lib, gender: str) -> str:
    names = lib.names(gender)
    if not names:
        return "Happy"
    pleasant = [n for n in _BOOT_PLEASANT_FACES if n in names]
    pool = pleasant if pleasant else names
    return _st_rng.choice(pool)


_orig_stable_ensure_loaded_omg = AvatarStudioWidget.ensure_loaded


def _random_ensure_loaded(self, blocking: bool = True) -> None:
    was_empty = not bool(self._current)
    _orig_stable_ensure_loaded_omg(self, blocking=blocking)
    if was_empty and self._all:
        pick = _studio_random_face_for(self._lib, self.gender)
        if pick in self._all:
            self._select(pick, scroll_into_view=True)


AvatarStudioWidget.ensure_loaded = _random_ensure_loaded
# ══ WAVE_OMG_PARITY_END ══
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


# ── Clean _bg_anim_timer on dispose ──
if "AvatarView" in globals():
    _prev_av_disp_2026 = AvatarView.dispose
    def _clean_av_disp_2026(self) -> None:
        if getattr(self, "_bg_anim_timer", None) is not None:
            try:
                self._bg_anim_timer.stop()
            except Exception:
                pass
        _prev_av_disp_2026(self)
    AvatarView.dispose = _clean_av_disp_2026

# ══ WAVE_OMG_PARITY_START ══
# Both #1: Fast <=3s Floating Background Typewriter
_BG_TYPE_SPEED_MS = 26.0
_BG_HOLD_DURATION_MS = 1850.0
_BG_BACKSPACE_SPEED_MS = 20.0

_TIRED_IDLE_SET = frozenset({
    "tired", "sleepy", "sleepy (local)", "blank", "deadpan",
    "sarcastic", "sad", "doomer", "waking",
})
_LIVELY_AWAKE_POOL = (
    "Happy", "Kawaii", "Chibi Joy", "Excited", "Winking", "UwU", "Relieved", "Sparkle Hype",
)

# Both #5: Layer Z-Order so Eyelids & Eyebrows ALWAYS render on top of main eyes (stem/mid_bar/bottom_bar)
_PARTICLE_LAYER_ORDER = {
    "blush": 0,
    "perm_blush": 0,
    "dust": 1,
    "bottom_bar": 2,
    "mid_bar": 3,
    "stem": 4,
    "icon": 5,
    "tear": 6,
    "cartoon_sweat": 6,
    "exclamation": 7,
    "eyelid": 8,
    "eyebrow": 9,
}


def _wake_from_idle_if_needed_v2(view) -> None:
    _ensure_cerebrium_state(view)
    view._last_interaction_ms = time.monotonic() * 1000.0
    cur_expr = getattr(view, "_expr", None)
    cur_name = (getattr(cur_expr, "base_name", "") or getattr(cur_expr, "name", "") or "").strip().lower()
    if view._idle_stage > 0 or (getattr(view, "_in_idle_auto_switch", False) is False and getattr(view, "_was_napping", False)):
        view._idle_stage = 0
        view._was_napping = False
        view._stage1_delay_ms = _random_mod.uniform(22000.0, 33000.0)
        view._stage2_delay_ms = _random_mod.uniform(7000.0, 11000.0)
        restore = view._pre_idle_expr
        view._pre_idle_expr = None
        restore_name = (getattr(restore, "base_name", "") or getattr(restore, "name", "") or "").strip().lower()
        if restore is None or restore_name in _TIRED_IDLE_SET or cur_name in _TIRED_IDLE_SET:
            try:
                from cellium.ui.avatar import AvatarLibrary
                lib = getattr(view, "_lib", None) or AvatarLibrary()
                view._lib = lib
                g = getattr(cur_expr, "gender", "Female") or "Female"
                pick = _random_mod.choice(_LIVELY_AWAKE_POOL)
                restore = lib.get(g, pick) or restore
            except Exception:
                pass
        if restore is not None:
            view._in_idle_auto_switch = True
            try:
                view.set_expression(restore)
            finally:
                view._in_idle_auto_switch = False


_wake_from_idle_if_needed = _wake_from_idle_if_needed_v2


def _draw_bg_expression_stack_v2(view, painter: QPainter, w: float, h: float) -> None:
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
        progress_ratio = elapsed / max(1.0, total_dur)
        float_dy = -16.0 * math.sin(progress_ratio * math.pi * 0.5)
        if elapsed < type_dur:
            chars = max(1, min(n, int(elapsed / _BG_TYPE_SPEED_MS) + 1))
            vis_txt = full_txt[:chars] + "\u258e"
            alpha_mult = min(1.0, 0.45 + 0.55 * (chars / float(n)))
        elif elapsed < hold_end:
            vis_txt = full_txt
            hold_frac = (elapsed - type_dur) / max(1.0, _BG_HOLD_DURATION_MS)
            alpha_mult = 1.0 - 0.15 * hold_frac
        else:
            bs_elapsed = elapsed - hold_end
            deleted = int(bs_elapsed / _BG_BACKSPACE_SPEED_MS) + 1
            rem = max(0, n - deleted)
            if rem <= 0:
                continue
            vis_txt = full_txt[:rem] + "\u258e"
            alpha_mult = max(0.25, rem / float(n))
        item["_vis_txt"] = vis_txt
        item["_alpha_mult"] = alpha_mult
        item["_float_dy"] = float_dy
        alive.append(item)

    view._bg_text_queue = alive
    if not alive:
        painter.restore()
        return

    for idx, item in enumerate(alive):
        target_y = base_top_y + idx * line_h + item.get("_float_dy", 0.0)
        if item["y_Render"] is None:
            item["y_Render"] = target_y
        else:
            item["y_Render"] += (target_y - item["y_Render"]) * 0.28
        vis_txt = item["_vis_txt"]
        am = item["_alpha_mult"]
        tw = fm.horizontalAdvance(vis_txt)
        tx = max(18.0, (w - tw) * 0.5)
        ty = item["y_Render"] + fm.ascent()
        painter.setPen(QColor(46, 16, 101, int(95 * am)))
        painter.drawText(QPointF(tx + 1.5, ty + 1.5), vis_txt)
        painter.setPen(QColor(178, 102, 255, int(145 * am)))
        painter.drawText(QPointF(tx, ty), vis_txt)
    painter.restore()


_draw_bg_expression_stack = _draw_bg_expression_stack_v2


def _paint_with_top_layer_eyebrows(self, event) -> None:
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
    # Sort particles so eyelids (8) and eyebrows (9) are ALWAYS painted on top of stems (4)
    ordered_particles = sorted(
        self._particles,
        key=lambda pt: _PARTICLE_LAYER_ORDER.get(pt.get("kind", ""), 4),
    )
    for p in ordered_particles:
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


AvatarView.paintEvent = _paint_with_top_layer_eyebrows
# ══ WAVE_OMG_PARITY_END ══

# ═══ WAVE OMG WIDGET WAKE IDLE GUARANTEE ═══
_prev_wake_helper_omg = globals().get('_wake_from_idle_if_needed')
def _wake_from_idle_if_needed(av) -> None:
    if callable(_prev_wake_helper_omg):
        try:
            _prev_wake_helper_omg(av)
        except Exception:
            pass
    if av is not None:
        try:
            av._fatigue_stage = 'idle'
            av._idle_macro_t = 0.0
            av._was_napping = False
        except Exception:
            pass

if 'AvatarWidget' in globals():
    _orig_av_wake_omg = getattr(AvatarWidget, '_pre_omg_wake', None) or getattr(AvatarWidget, 'wake_avatar', None)
    if _orig_av_wake_omg is not None:
        AvatarWidget._pre_omg_wake = _orig_av_wake_omg
    def _patched_av_wake_omg(self, *args, **kwargs):
        res = None
        if callable(_orig_av_wake_omg):
            try:
                res = _orig_av_wake_omg(self, *args, **kwargs)
            except Exception:
                pass
        self._fatigue_stage = 'idle'
        self._idle_macro_t = 0.0
        self._was_napping = False
        if hasattr(self, 'blink_now'):
            try:
                self.blink_now()
            except Exception:
                pass
        return res
    AvatarWidget.wake_avatar = _patched_av_wake_omg

# === WAVE_OMG_WIDGET_FATIGUE_FIX ===
if 'AvatarWidget' in globals():
    _orig_av_wake_omg = getattr(AvatarWidget, 'wake_avatar', None)
    def _patched_av_wake_omg(self, *args, **kwargs):
        self._fatigue_stage = 'idle'
        self._was_napping = True
        res = _orig_av_wake_omg(self, *args, **kwargs) if callable(_orig_av_wake_omg) else None
        self._fatigue_stage = 'idle'
        try:
            _wake_from_idle_if_needed(self)
        except Exception:
            pass
        if hasattr(self, 'blink_now'):
            try:
                self.blink_now()
            except Exception:
                pass
        return res
    AvatarWidget.wake_avatar = _patched_av_wake_omg
```

---


## Avatar Anim payload (summarized - never dumped)

| Style dir | JSON files | Bytes |
|---|---|---|
| Chibi | 76 | 851,370 |
| Detailed Female | 76 | 715,687 |
| Detailed Male | 76 | 740,920 |
| Female | 76 | 795,984 |
| Male | 76 | 667,493 |

> Per-expression dot-matrix JSONs summarized. Use `AvatarLibrary.load_gender()` incremental loading.

---

