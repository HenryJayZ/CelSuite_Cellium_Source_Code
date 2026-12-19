"""Reusable CelStudio glass widgets."""

from __future__ import annotations

from PySide6.QtCore import QEasingCurve, QRectF, QSize, Qt, QVariantAnimation
from PySide6.QtGui import QBrush, QColor, QConicalGradient, QFont, QFontMetrics, QLinearGradient, QPainter, QPen
from PySide6.QtWidgets import QCheckBox, QFrame, QLabel, QVBoxLayout, QWidget

from . import theme


def repolish(widget: QWidget) -> None:
    widget.style().unpolish(widget)
    widget.style().polish(widget)
    widget.update()


class ToggleSwitch(QCheckBox):
    """A modern animated pill toggle with an optional label.

    Keeps the full QCheckBox API (isChecked/setChecked/toggled/text) so every
    existing KCT settings binding works unchanged while looking like a
    bespoke liquid-glass switch.
    """

    TRACK_W = 44
    TRACK_H = 24
    KNOB_PAD = 3

    def __init__(self, text: str = "", parent=None) -> None:
        super().__init__(text, parent)
        self._pos = 1.0 if self.isChecked() else 0.0
        self._anim = QVariantAnimation(self)
        self._anim.setDuration(150)
        self._anim.setEasingCurve(QEasingCurve.Type.OutCubic)
        self._anim.valueChanged.connect(self._on_anim)
        self.toggled.connect(self._animate)
        self.setCursor(Qt.CursorShape.PointingHandCursor)
        self.setAttribute(Qt.WidgetAttribute.WA_Hover, True)
        self.setMinimumHeight(28)

    def _on_anim(self, value) -> None:
        try:
            self._pos = float(value)
        except (TypeError, ValueError):
            self._pos = 1.0 if self.isChecked() else 0.0
        self.update()

    def _animate(self, checked: bool) -> None:
        target = 1.0 if checked else 0.0
        self._anim.stop()
        self._anim.setStartValue(float(self._pos))
        self._anim.setEndValue(target)
        self._anim.start()

    def sizeHint(self) -> QSize:
        fm = QFontMetrics(self.font())
        text_w = fm.horizontalAdvance(self.text()) if self.text() else 0
        gap = 10 if self.text() else 0
        return QSize(self.TRACK_W + gap + text_w + 4, max(28, fm.height() + 8))

    def minimumSizeHint(self) -> QSize:
        return self.sizeHint()

    def hitButton(self, pos) -> bool:  # noqa: N802 - Qt naming
        return self.rect().contains(pos)

    def paintEvent(self, event) -> None:  # noqa: N802 - Qt naming
        painter = QPainter(self)
        painter.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        cy = self.height() / 2.0
        track = QRectF(1.0, cy - self.TRACK_H / 2.0, self.TRACK_W, self.TRACK_H)
        pos = max(0.0, min(1.0, float(self._pos)))
        radius = self.TRACK_H / 2.0

        off_bg = QColor(8, 13, 26, 200)
        off_border = QColor(140, 180, 255, 80)
        on_a = QColor(theme.ACCENT)
        on_b = QColor(theme.ACCENT2)
        track_color = QColor(
            int(off_bg.red() + (on_a.red() * (1 - pos) + on_b.red() * pos - off_bg.red()) * pos),
            int(off_bg.green() + (on_a.green() * (1 - pos) + on_b.green() * pos - off_bg.green()) * pos),
            int(off_bg.blue() + (on_a.blue() * (1 - pos) + on_b.blue() * pos - off_bg.blue()) * pos),
            int(off_bg.alpha() + (235 - off_bg.alpha()) * pos),
        )
        painter.setPen(QPen(QColor(
            int(off_border.red() + (255 - off_border.red()) * pos),
            int(off_border.green() + (255 - off_border.green()) * pos),
            int(off_border.blue() + (255 - off_border.blue()) * pos),
            int(off_border.alpha() + (120 - off_border.alpha()) * pos),
        ), 1.0))
        if pos > 0.01:
            grad = QLinearGradient(track.topLeft(), track.topRight())
            grad.setColorAt(0.0, on_a)
            grad.setColorAt(1.0, on_b)
            grad.setColorAt(1.0, QColor(on_b.red(), on_b.green(), on_b.blue(), int(70 + 165 * pos)))
            grad.setColorAt(0.0, QColor(on_a.red(), on_a.green(), on_a.blue(), int(70 + 165 * pos)))
            # Blend the off-state base underneath so the animation fades cleanly.
            painter.setBrush(QColor(
                int(off_bg.red() * (1 - pos) + 30 * pos),
                int(off_bg.green() * (1 - pos) + 50 * pos),
                int(off_bg.blue() * (1 - pos) + 70 * pos),
                int(off_bg.alpha() * (1 - pos) + 235 * pos),
            ))
        else:
            painter.setBrush(off_bg)
        painter.drawRoundedRect(track, radius, radius)
        if pos > 0.01:
            glow = QLinearGradient(track.topLeft(), track.topRight())
            glow.setColorAt(0.0, QColor(on_a.red(), on_a.green(), on_a.blue(), int(220 * pos)))
            glow.setColorAt(1.0, QColor(on_b.red(), on_b.green(), on_b.blue(), int(220 * pos)))
            painter.setPen(Qt.PenStyle.NoPen)
            painter.setBrush(glow)
            painter.drawRoundedRect(track.adjusted(1, 1, -1, -1), radius - 1, radius - 1)

        knob_r = (self.TRACK_H - self.KNOB_PAD * 2) / 2.0
        knob_cx = track.left() + self.KNOB_PAD + knob_r + pos * (self.TRACK_W - self.KNOB_PAD * 2 - knob_r * 2)
        knob_rect = QRectF(knob_cx - knob_r, cy - knob_r, knob_r * 2, knob_r * 2)
        painter.setPen(Qt.PenStyle.NoPen)
        painter.setBrush(QColor(0, 0, 0, 55))
        painter.drawEllipse(knob_rect.translated(0, 1.2))
        painter.setBrush(QColor(245, 250, 255, 255))
        painter.drawEllipse(knob_rect)

        text = self.text()
        if text:
            painter.setPen(QColor(theme.TEXT))
            painter.setFont(self.font())
            text_rect = QRectF(self.TRACK_W + 10, 0, max(0, self.width() - self.TRACK_W - 12), self.height())
            painter.drawText(text_rect, int(Qt.AlignmentFlag.AlignLeft | Qt.AlignmentFlag.AlignVCenter), text)
        painter.end()


class GlassCard(QFrame):
    def __init__(self, parent=None, soft: bool = False) -> None:
        super().__init__(parent)
        self.setObjectName("soft" if soft else "glass")
        self.body = QVBoxLayout(self)
        self.body.setContentsMargins(20, 18, 20, 18)
        self.body.setSpacing(11)


class StatusPill(QLabel):
    def __init__(self, text: str = "OFFLINE", tone: str = "idle") -> None:
        super().__init__()
        self.setObjectName("pill")
        self.setAlignment(Qt.AlignCenter)
        self.set_state(text, tone)

    def set_state(self, text: str, tone: str = "idle") -> None:
        self.setText(text.upper())
        self.setProperty("tone", tone)
        repolish(self)


class StageList(QWidget):
    STEPS = (
        ("save", "Preparing notebook"),
        ("boot", "Booting Kaggle session"),
        ("sshd", "Installing SSH + tools"),
        ("tunnel", "Opening Cloudflare tunnel"),
        ("sync", "Restoring work + chats"),
        ("ready", "Ready to connect"),
    )
    ALIASES = {"env": "sshd", "tools": "sshd", "cloudflared": "tunnel"}

    def __init__(self, parent=None) -> None:
        super().__init__(parent)
        layout = QVBoxLayout(self)
        layout.setContentsMargins(0, 0, 0, 0)
        layout.setSpacing(5)
        self.labels: list[QLabel] = []
        for _key, text in self.STEPS:
            label = QLabel()
            label.setObjectName("caption")
            layout.addWidget(label)
            self.labels.append(label)
        self.reset()

    def reset(self) -> None:
        for label, (_key, text) in zip(self.labels, self.STEPS):
            label.setText(f"○   {text}")
            label.setStyleSheet(f"color: {theme.DIM}; font-size: 8.8pt;")

    def fail(self) -> None:
        for label, (_key, text) in zip(self.labels, self.STEPS):
            if label.text().startswith("◐"):
                label.setText(f"✕   {text}")
                label.setStyleSheet(f"color: {theme.DANGER}; font-size: 8.8pt;")

    def mark(self, key: str) -> None:
        key = self.ALIASES.get(key, key)
        index = next((i for i, (candidate, _text) in enumerate(self.STEPS) if candidate == key), None)
        if index is None:
            return
        for position, (label, (_step, text)) in enumerate(zip(self.labels, self.STEPS)):
            if position < index:
                label.setText(f"✓   {text}")
                label.setStyleSheet(f"color: {theme.MINT}; font-size: 8.8pt;")
            elif position == index:
                if key == "ready":
                    label.setText(f"✓   {text}")
                    label.setStyleSheet(f"color: {theme.MINT}; font-size: 8.8pt; font-weight: 700;")
                else:
                    label.setText(f"◐   {text}")
                    label.setStyleSheet(f"color: {theme.ACCENT}; font-size: 8.8pt; font-weight: 700;")
            else:
                label.setText(f"○   {text}")
                label.setStyleSheet(f"color: {theme.DIM}; font-size: 8.8pt;")


class QuotaRing(QWidget):
    """A circular gauge for hours used / total."""

    def __init__(self, accent: str = theme.ACCENT, accent2: str = theme.ACCENT2, parent=None) -> None:
        super().__init__(parent)
        self.accent = accent
        self.accent2 = accent2
        self.used: float | None = None
        self.total: float | None = None
        self.setMinimumSize(132, 132)
        self.setMaximumHeight(230)

    def set_data(self, used: float | None, total: float | None) -> None:
        self.used = used
        self.total = total
        self.update()

    def paintEvent(self, event) -> None:  # noqa: N802
        painter = QPainter(self)
        painter.setRenderHint(QPainter.Antialiasing)
        side = min(self.width(), self.height()) - 24
        if side <= 10:
            return
        rect = QRectF(
            (self.width() - side) / 2,
            (self.height() - side) / 2,
            side,
            side,
        )

        painter.setPen(
            QPen(QColor(140, 180, 255, 36), 9, Qt.SolidLine, Qt.RoundCap)
        )
        painter.drawArc(rect, 90 * 16, -360 * 16)

        if self.total and self.total > 0 and self.used is not None:
            fraction = max(0.0, min(1.0, self.used / self.total))
            gradient = QConicalGradient(rect.center(), 90)
            gradient.setColorAt(0.0, QColor(self.accent))
            gradient.setColorAt(1.0, QColor(self.accent2))
            painter.setPen(QPen(QBrush(gradient), 9, Qt.SolidLine, Qt.RoundCap))
            painter.drawArc(rect, 90 * 16, -int(360 * 16 * fraction))

        font = QFont("DejaVu Sans Mono", 15)
        font.setBold(True)
        painter.setFont(font)
        painter.setPen(QColor(theme.TEXT))
        if self.total and self.used is not None:
            text = f"{self.used:.1f}h"
        else:
            text = "-"
        painter.drawText(rect, Qt.AlignCenter, text)

        painter.setFont(QFont("Noto Sans", 8))
        painter.setPen(QColor(theme.MUTED))
        caption = f"of {self.total:.0f}h" if self.total else "not synced"
        painter.drawText(rect.adjusted(0, 34, 0, 0), Qt.AlignCenter, caption)
