"""The CelStudio wallpaper: cover-fit image + adjustable dark veil + glows."""

from __future__ import annotations

from PySide6.QtCore import QPointF, QRectF, Qt
from PySide6.QtGui import QColor, QLinearGradient, QPainter, QPixmap, QRadialGradient
from PySide6.QtWidgets import QWidget


class Wallpaper(QWidget):
    def __init__(self, path: str = "", overlay: float = 0.74, parent=None) -> None:
        super().__init__(parent)
        self._source = QPixmap()
        self._scaled = QPixmap()
        self._overlay = max(0.0, min(0.95, float(overlay)))
        if path:
            self.set_wallpaper(path)

    def set_wallpaper(self, path: str) -> None:
        pixmap = QPixmap(path) if path else QPixmap()
        self._source = pixmap
        self._rebuild()
        self.update()

    def set_overlay(self, value: float) -> None:
        self._overlay = max(0.0, min(0.95, float(value)))
        self.update()

    def _rebuild(self) -> None:
        if self._source.isNull() or self.width() <= 0 or self.height() <= 0:
            self._scaled = QPixmap()
            return
        self._scaled = self._source.scaled(
            self.size(), Qt.KeepAspectRatioByExpanding, Qt.SmoothTransformation
        )

    def resizeEvent(self, event) -> None:  # noqa: N802 (Qt name)
        super().resizeEvent(event)
        self._rebuild()

    def paintEvent(self, event) -> None:  # noqa: N802 (Qt name)
        painter = QPainter(self)
        painter.setRenderHint(QPainter.Antialiasing)
        painter.setRenderHint(QPainter.SmoothPixmapTransform)
        rect = self.rect()

        if not self._scaled.isNull():
            x = (self.width() - self._scaled.width()) // 2
            y = (self.height() - self._scaled.height()) // 2
            painter.drawPixmap(x, y, self._scaled)
        else:
            painter.fillRect(rect, QColor("#070A12"))

        painter.fillRect(rect, QColor(7, 10, 18, int(self._overlay * 255)))

        cyan = QRadialGradient(QPointF(self.width() * 0.16, self.height() * 0.08), self.width() * 0.55)
        cyan.setColorAt(0.0, QColor(89, 225, 255, 34))
        cyan.setColorAt(1.0, QColor(0, 0, 0, 0))
        painter.fillRect(rect, cyan)

        pink = QRadialGradient(QPointF(self.width() * 0.92, self.height() * 0.92), self.width() * 0.5)
        pink.setColorAt(0.0, QColor(255, 122, 217, 26))
        pink.setColorAt(1.0, QColor(0, 0, 0, 0))
        painter.fillRect(rect, pink)

        top = QLinearGradient(0, 0, 0, self.height())
        top.setColorAt(0.0, QColor(7, 10, 18, 90))
        top.setColorAt(0.35, QColor(7, 10, 18, 0))
        top.setColorAt(1.0, QColor(4, 6, 12, 130))
        painter.fillRect(rect, top)

        vignette = QRadialGradient(
            QPointF(self.width() / 2, self.height() / 2), max(self.width(), self.height()) * 0.78
        )
        vignette.setColorAt(0.55, QColor(0, 0, 0, 0))
        vignette.setColorAt(1.0, QColor(2, 4, 9, 120))
        painter.fillRect(rect, vignette)
