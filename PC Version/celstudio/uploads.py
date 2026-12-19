"""The ``/Uploads/`` drop zone that lives in the CelStudio sidebar.

It is deliberately tiny: a dashed glass tile that accepts files *and* folders,
shows a live progress bar while the tar stream flies to the box, and reports
how many entries now sit in ``/kaggle/working/Uploads`` on Kaggle.
"""

from __future__ import annotations

from PySide6.QtCore import Qt, QTimer, Signal
from PySide6.QtGui import QDragEnterEvent, QDragLeaveEvent, QDragMoveEvent, QDropEvent, QMouseEvent
from PySide6.QtWidgets import (
    QFrame,
    QHBoxLayout,
    QLabel,
    QMenu,
    QProgressBar,
    QPushButton,
    QVBoxLayout,
)

from .widgets import repolish


def human_bytes(count: float) -> str:
    value = float(count)
    for unit in ("B", "KB", "MB", "GB"):
        if value < 1024:
            return f"{value:.0f} {unit}" if unit == "B" else f"{value:.1f} {unit}"
        value /= 1024
    return f"{value:.2f} TB"


class DropZone(QFrame):
    """Drag-and-drop uploader for ``/kaggle/working/Uploads`` on the box."""

    paths_dropped = Signal(list)
    browse_files = Signal()
    browse_folder = Signal()
    paste_requested = Signal()

    IDLE_HINT = "drag & drop · files or folders"

    def __init__(self, parent=None) -> None:
        super().__init__(parent)
        self.setObjectName("dropzone")
        self.setAcceptDrops(True)
        self.setCursor(Qt.PointingHandCursor)
        self.setMinimumHeight(88)
        self.setToolTip(
            "Drop files or folders here to push them to /kaggle/working/Uploads "
            "on the box - OpenCode sees them immediately. Ctrl+V pastes the "
            "clipboard (screenshot or text) here too."
        )
        self._busy = False
        self._hot = False
        self._reset = QTimer(self)
        self._reset.setSingleShot(True)
        self._reset.timeout.connect(self._finish_bar)

        body = QVBoxLayout(self)
        body.setContentsMargins(12, 8, 12, 10)
        body.setSpacing(4)

        head = QHBoxLayout()
        head.setSpacing(6)
        self.title = QLabel("↑  /Uploads/")
        self.title.setObjectName("dropTitle")
        head.addWidget(self.title)
        head.addStretch(1)
        self.plus = QPushButton("+")
        self.plus.setObjectName("dropPlus")
        self.plus.setCursor(Qt.PointingHandCursor)
        self.plus.setFixedSize(22, 22)
        self.plus.setToolTip("Choose files or a folder to upload")
        menu = QMenu(self.plus)
        menu.addAction("Paste clipboard", lambda: self.paste_requested.emit())
        menu.addSeparator()
        menu.addAction("Files…", lambda: self.browse_files.emit())
        menu.addAction("Folder…", lambda: self.browse_folder.emit())
        self.plus.setMenu(menu)
        head.addWidget(self.plus)
        body.addLayout(head)

        self.hint = QLabel(self.IDLE_HINT)
        self.hint.setObjectName("dropHint")
        self.hint.setWordWrap(True)
        body.addWidget(self.hint)

        self.bar = QProgressBar()
        self.bar.setObjectName("upload")
        self.bar.setRange(0, 100)
        self.bar.setValue(0)
        self.bar.setTextVisible(False)
        self.bar.setFixedHeight(6)
        self.bar.hide()
        body.addWidget(self.bar)

        self.status = QLabel("")
        self.status.setObjectName("dropStatus")
        self.status.setWordWrap(True)
        self.status.hide()
        body.addWidget(self.status)

    # --------------------------------------------------------------- state api

    def set_hint(self, text: str) -> None:
        self.hint.setText(text)

    def set_box(self, live: bool, ssh_ok: bool) -> None:
        if self._busy:
            return
        if not live:
            self.set_hint("launch a box, then drop files here")
        elif not ssh_ok:
            self.set_hint("browser mode can’t take drops")
        else:
            self.set_hint(self.IDLE_HINT)

    def set_busy(self, text: str) -> None:
        self._busy = True
        self._reset.stop()
        self.status.hide()
        self.hint.setText(text)
        self.bar.setRange(0, 100)
        self.bar.setValue(0)
        self.bar.show()

    def set_progress(self, name: str, sent: int, total: int) -> None:
        if not self._busy:
            self.set_busy(f"uploading {name}…")
        ratio = 0.0 if total <= 0 else min(1.0, sent / total)
        self.bar.setValue(int(ratio * 100))
        self.hint.setText(f"{name}  ·  {human_bytes(sent)} / {human_bytes(total)}")

    def set_done(self, text: str) -> None:
        self._busy = False
        self.bar.setRange(0, 100)
        self.bar.setValue(100)
        self.bar.show()
        self.set_hint(self.IDLE_HINT)
        self._set_status(text, "ok")
        self._reset.start(5000)

    def set_error(self, message: str) -> None:
        self._busy = False
        self.bar.hide()
        self.set_hint(self.IDLE_HINT)
        self._set_status(message, "error")
        self._reset.start(7000)

    def set_idle(self) -> None:
        self._busy = False
        self.bar.hide()
        self.set_hint(self.IDLE_HINT)
        self.status.hide()

    def _set_status(self, text: str, tone: str) -> None:
        self.status.setText(text)
        self.status.setProperty("tone", tone)
        repolish(self.status)
        self.status.show()

    def _finish_bar(self) -> None:
        if self._busy:
            return
        self.bar.hide()
        self.status.hide()

    # ------------------------------------------------------------------ events

    def set_hot(self, hot: bool) -> None:
        self._set_hot(bool(hot))

    def _set_hot(self, hot: bool) -> None:
        if self._hot == hot:
            return
        self._hot = hot
        self.setProperty("hot", "true" if hot else "false")
        repolish(self)

    def _local_paths(self, event) -> list[str]:
        data = event.mimeData()
        if data is None or not data.hasUrls():
            return []
        paths: list[str] = []
        for url in data.urls():
            if url.isLocalFile():
                local = url.toLocalFile()
                if local:
                    paths.append(local)
        return paths

    def dragEnterEvent(self, event: QDragEnterEvent) -> None:  # noqa: N802
        if self._local_paths(event):
            event.acceptProposedAction()
            self._set_hot(True)
        else:
            event.ignore()

    def dragMoveEvent(self, event: QDragMoveEvent) -> None:  # noqa: N802
        if self._local_paths(event):
            event.acceptProposedAction()
        else:
            event.ignore()

    def dragLeaveEvent(self, event: QDragLeaveEvent) -> None:  # noqa: N802
        self._set_hot(False)
        super().dragLeaveEvent(event)

    def dropEvent(self, event: QDropEvent) -> None:  # noqa: N802
        paths = self._local_paths(event)
        self._set_hot(False)
        if not paths:
            event.ignore()
            return
        event.acceptProposedAction()
        self.paths_dropped.emit(paths)

    def mouseReleaseEvent(self, event: QMouseEvent) -> None:  # noqa: N802
        if event.button() == Qt.LeftButton and self.rect().contains(event.position().toPoint()):
            self.browse_files.emit()
            return
        super().mouseReleaseEvent(event)
