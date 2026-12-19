"""Box vitals: vertical CPU / RAM / GPU / disk cards with live sparklines."""

from __future__ import annotations

from PySide6.QtCore import QPointF, Qt, QTimer, Signal
from PySide6.QtGui import QColor, QPainter, QPainterPath, QPen
from PySide6.QtWidgets import (
    QFrame,
    QHBoxLayout,
    QLabel,
    QProgressBar,
    QVBoxLayout,
    QWidget,
)

from kcolab import vitals

from . import theme
from .uploads import human_bytes
from .widgets import GlassCard, StatusPill


class Sparkline(QWidget):
    """Tiny filled line chart of the last few samples."""

    def __init__(self, colour: str = theme.ACCENT, parent=None) -> None:
        super().__init__(parent)
        self.values: list[float] = []
        self.colour = QColor(colour)
        self.setMinimumHeight(32)
        self.setMaximumHeight(44)
        self.setSizePolicy(self.sizePolicy().Policy.Expanding, self.sizePolicy().Policy.Fixed)

    def push(self, value: float) -> None:
        self.values.append(max(0.0, float(value)))
        self.values = self.values[-60:]
        self.update()

    def reset(self) -> None:
        self.values = []
        self.update()

    def paintEvent(self, event) -> None:  # noqa: N802
        painter = QPainter(self)
        painter.setRenderHint(QPainter.RenderHint.Antialiasing)
        rect = self.rect().adjusted(1, 4, -1, -2)
        # Soft baseline so an empty chart still reads as a chart, not a blank.
        baseline = QPen(QColor(140, 180, 255, 34), 1.0)
        painter.setPen(baseline)
        painter.drawLine(rect.left(), rect.bottom(), rect.right(), rect.bottom())
        if len(self.values) < 2 or rect.width() <= 4:
            return
        step = rect.width() / (len(self.values) - 1)

        def point(index: int, value: float) -> QPointF:
            clamped = min(100.0, max(0.0, value))
            return QPointF(
                rect.left() + index * step,
                rect.bottom() - rect.height() * clamped / 100.0,
            )

        line = QPainterPath(point(0, self.values[0]))
        for index, value in enumerate(self.values[1:], 1):
            line.lineTo(point(index, value))
        fill = QPainterPath(line)
        fill.lineTo(QPointF(rect.right(), rect.bottom()))
        fill.lineTo(QPointF(rect.left(), rect.bottom()))
        fill.closeSubpath()

        tint = QColor(self.colour)
        tint.setAlpha(42)
        painter.fillPath(fill, tint)
        pen = QPen(self.colour, 1.8)
        pen.setCapStyle(Qt.PenCapStyle.RoundCap)
        pen.setJoinStyle(Qt.PenJoinStyle.RoundJoin)
        painter.setPen(pen)
        painter.drawPath(line)

        painter.setPen(Qt.PenStyle.NoPen)
        painter.setBrush(self.colour)
        painter.drawEllipse(point(len(self.values) - 1, self.values[-1]), 2.8, 2.8)


class VitalTile(QFrame):
    """One vertical, information-dense resource card."""

    def __init__(self, key: str, label: str, colour: str, parent=None) -> None:
        super().__init__(parent)
        self.key = key
        self.colour = colour
        self.setObjectName("vitalTile")
        self.setStyleSheet(
            "QFrame#vitalTile {"
            " background: rgba(8, 14, 28, 0.58);"
            " border: 1px solid rgba(140, 180, 255, 0.12);"
            f" border-left: 3px solid {colour};"
            " border-radius: 13px;"
            "}"
        )
        self.setMinimumHeight(102)
        outer = QVBoxLayout(self)
        outer.setContentsMargins(12, 9, 12, 9)
        outer.setSpacing(5)

        head = QHBoxLayout()
        head.setSpacing(7)
        dot = QLabel("●")
        dot.setStyleSheet(f"color: {colour}; font-size: 10pt; border: none; background: transparent;")
        dot.setFixedWidth(12)
        head.addWidget(dot)
        self.name = QLabel(label)
        self.name.setStyleSheet(
            "color: #EAF2FF; font-size: 9.6pt; font-weight: 800; letter-spacing: 0.6px;"
            " border: none; background: transparent;"
        )
        head.addWidget(self.name)
        head.addStretch(1)
        self.value = QLabel("-")
        self.value.setStyleSheet(
            "color: #FFFFFF; font-family: 'DejaVu Sans Mono'; font-size: 12pt;"
            " font-weight: 800; border: none; background: transparent;"
        )
        self.value.setAlignment(Qt.AlignmentFlag.AlignRight | Qt.AlignmentFlag.AlignVCenter)
        head.addWidget(self.value)
        outer.addLayout(head)

        self.spark = Sparkline(colour)
        outer.addWidget(self.spark)

        self.bar = QProgressBar()
        self.bar.setRange(0, 100)
        self.bar.setValue(0)
        self.bar.setTextVisible(False)
        self.bar.setFixedHeight(5)
        self.bar.setStyleSheet(
            "QProgressBar { background: rgba(140, 180, 255, 0.12); border: none; border-radius: 2px; }"
            f"QProgressBar::chunk {{ background: {colour}; border-radius: 2px; }}"
        )
        outer.addWidget(self.bar)

        self.detail = QLabel("waiting for first sample…")
        self.detail.setWordWrap(True)
        self.detail.setStyleSheet(
            "color: #9BB0D4; font-size: 8.7pt; border: none; background: transparent;"
        )
        outer.addWidget(self.detail)
        outer.addStretch(1)


class VitalsCard(GlassCard):
    """Live vertical resource gauges for the box (polls only while visible)."""

    #: Emitted once after the box stops answering several polls in a row.
    lost = Signal()

    def __init__(self, runner=None, log=None, parent=None) -> None:
        super().__init__(parent)
        self._runner = runner
        self._log = log or (lambda _line: None)
        self.alias = ""
        self.ssh_ok = False
        self._inflight = False
        self._fails = 0
        self._lost_announced = False

        head = QHBoxLayout()
        head.setSpacing(8)
        title = QLabel("Box vitals")
        title.setObjectName("h2")
        head.addWidget(title)
        head.addStretch(1)
        self.pill = StatusPill("-", "idle")
        self.pill.setMaximumHeight(22)
        head.addWidget(self.pill, 0, Qt.AlignmentFlag.AlignVCenter)
        self.body.addLayout(head)

        self.meta = QLabel("launch a box to see live resources")
        self.meta.setObjectName("caption")
        self.meta.setWordWrap(True)
        self.body.addWidget(self.meta)

        stack = QVBoxLayout()
        stack.setContentsMargins(0, 2, 0, 0)
        stack.setSpacing(9)
        self.metrics: dict[str, dict] = {}
        for key, label, colour in (
            ("cpu", "CPU", theme.ACCENT),
            ("ram", "MEMORY", theme.MINT),
            ("gpu", "GPU", theme.PINK),
            ("disk", "DISK", theme.AMBER),
        ):
            tile = VitalTile(key, label, colour)
            stack.addWidget(tile)
            self.metrics[key] = {
                "tile": tile,
                "value": tile.value,
                "spark": tile.spark,
                "bar": tile.bar,
                "detail": tile.detail,
                "hint": "",
            }
        self.body.addLayout(stack)
        self.body.addStretch(1)

        self.timer = QTimer(self)
        self.timer.setInterval(6000)
        self.timer.timeout.connect(self.poll)
        self.timer.start()

    # ------------------------------------------------------------------ target

    def set_target(self, alias: str, ssh_ok: bool) -> None:
        changed = alias != self.alias or ssh_ok != self.ssh_ok
        self.alias = alias
        self.ssh_ok = ssh_ok
        if changed:
            self._fails = 0
            self._lost_announced = False
            self._set_interval(6000)
        if changed and not ssh_ok:
            self.reset()
        if ssh_ok and changed and self.isVisible():
            QTimer.singleShot(200, self.poll)

    def reset(self) -> None:
        self.pill.set_state("-", "idle")
        self.meta.setText("launch a box to see live resources")
        for metric in self.metrics.values():
            metric["value"].setText("-")
            metric["bar"].setValue(0)
            metric["spark"].reset()
            metric["detail"].setText("waiting for box…")

    # ------------------------------------------------------------------ sample

    def poll(self) -> None:
        if not self.ssh_ok or self._inflight or not self.alias:
            return
        if not self.isVisible():
            return
        self._inflight = True
        alias = self.alias

        def sample(_signals=None):
            # Never raise inside the worker: a dead box would otherwise dump a
            # full traceback into the console every few seconds.
            try:
                return vitals.sample(alias)
            except Exception as error:  # noqa: BLE001 - turned into STALE below
                return {"__error__": str(error) or error.__class__.__name__}

        def done(payload) -> None:
            self._inflight = False
            if not isinstance(payload, dict):
                fail("The box returned an unreadable vitals sample.")
                return
            if payload.get("__error__"):
                fail(str(payload["__error__"]))
                return
            if self._fails:
                self._fails = 0
                self._lost_announced = False
            self._set_interval(6000)
            self._apply(payload)

        def fail(message: str) -> None:
            self._inflight = False
            self._fails += 1
            self.pill.set_state("STALE" if self._fails < 3 else "LOST", "warn")
            self.meta.setText(message[:100])
            # Back off so a stopped box is not polled every six seconds.
            self._set_interval(min(60000, 6000 * (2 ** min(self._fails, 4))))
            if self._fails >= 3 and not self._lost_announced:
                self._lost_announced = True
                self.lost.emit()

        if self._runner is None:
            payload = sample()
            if payload.get("__error__"):
                fail(str(payload["__error__"]))
            else:
                done(payload)
            return
        self._runner(sample, done, fail)

    def _set_interval(self, milliseconds: int) -> None:
        if self.timer.interval() != milliseconds:
            self.timer.setInterval(milliseconds)

    def _apply(self, payload: dict) -> None:
        cpu = payload.get("cpu") or {}
        memory = payload.get("memory") or {}
        disk = payload.get("disk") or {}
        gpus = payload.get("gpu") or []

        cpu_pct = float(cpu.get("percent") or 0)
        cores = int(cpu.get("cores") or 1)
        load = float(cpu.get("load1") or 0)
        self._set("cpu", cpu_pct, f"{cpu_pct:.1f}%")
        self._detail(
            "cpu",
            f"{cores} logical cores · load {load:.2f} · per-core {cpu_pct / max(1, cores):.1f}%",
        )

        ram_total = float(memory.get("total") or 0)
        ram_used = float(memory.get("used") or 0)
        ram_pct = float(memory.get("percent") or 0)
        ram_free = max(0.0, ram_total - ram_used)
        self._set("ram", ram_pct, f"{ram_pct:.0f}%")
        self._detail(
            "ram",
            f"{human_bytes(ram_used)} used of {human_bytes(ram_total)} · {human_bytes(ram_free)} free",
        )

        if gpus:
            gpu = gpus[0]
            util = float(gpu.get("util") or 0)
            mem_used = float(gpu.get("mem_used") or 0)
            mem_total = float(gpu.get("mem_total") or 0)
            temp = gpu.get("temp")
            name = str(gpu.get("name") or "GPU").strip()
            extra = f" · +{len(gpus) - 1} more" if len(gpus) > 1 else ""
            self._set("gpu", util, f"{util:.0f}%")
            vram_pct = (mem_used / mem_total * 100.0) if mem_total else 0.0
            detail = (
                f"{name}{extra} · VRAM {human_bytes(mem_used)} / {human_bytes(mem_total)}"
                f" ({vram_pct:.0f}%)"
            )
            if temp not in (None, ""):
                detail += f" · {temp}°C"
            self._detail("gpu", detail)
        else:
            self._set("gpu", 0, "-")
            self._detail("gpu", "No NVIDIA GPU attached - CPU-only box (0 GPU hours used)")

        disk_total = float(disk.get("total") or 0)
        disk_used = float(disk.get("used") or 0)
        disk_pct = float(disk.get("percent") or 0)
        disk_free = max(0.0, disk_total - disk_used)
        self._set("disk", disk_pct, f"{disk_pct:.0f}%")
        self._detail(
            "disk",
            f"{human_bytes(disk_free)} free of {human_bytes(disk_total)} · {human_bytes(disk_used)} used in /kaggle/working",
        )

        self.meta.setText(
            f"up {vitals.human_uptime(payload.get('uptime') or 0)} · "
            f"load {load:.2f} on {cores} cores · sampled live over SSH"
        )
        self.pill.set_state("LIVE", "ok")

    def _set(self, key: str, value: float, text: str) -> None:
        metric = self.metrics.get(key)
        if not metric:
            return
        metric["value"].setText(text)
        metric["value"].setToolTip(text)
        metric["bar"].setValue(int(max(0, min(100, round(float(value))))))
        metric["spark"].push(value)

    def _detail(self, key: str, text: str) -> None:
        metric = self.metrics.get(key)
        if not metric:
            return
        metric["detail"].setText(text)
        metric["detail"].setToolTip(text)
        metric["tile"].setToolTip(f"{metric['tile'].name.text()} - {text}")
