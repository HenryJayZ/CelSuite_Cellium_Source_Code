"""Checkpoint browser - inspect the private backup and restore a single file.

The periodic checkpoint chain can be many GB, so this dialog never pulls the
archives just to look: it reads the small JSON manifest and lists the files with
their sizes. Restoring one file asks the box helper to extract only that member
from the archive chain, which keeps the transfer tiny and the rest of the
workspace untouched.
"""

from __future__ import annotations

import time

from PySide6.QtCore import Qt
from PySide6.QtWidgets import (
    QDialog,
    QHBoxLayout,
    QLabel,
    QLineEdit,
    QListWidget,
    QListWidgetItem,
    QMessageBox,
    QPushButton,
    QVBoxLayout,
)

from kcolab import checkpoint


class CheckpointBrowserDialog(QDialog):
    def __init__(self, main_window, alias: str, parent=None):
        super().__init__(parent or main_window)
        self.mw = main_window
        self.alias = alias
        self._info: dict = {}
        self._rows: list[tuple[str, int]] = []
        self.setWindowTitle("Checkpoint browser")
        self.resize(780, 560)

        root = QVBoxLayout(self)
        root.setContentsMargins(14, 12, 14, 12)
        root.setSpacing(8)

        self.summary = QLabel("Reading the checkpoint manifest…")
        self.summary.setWordWrap(True)
        self.summary.setStyleSheet("color: #C9B8E8; font-size: 12px;")
        root.addWidget(self.summary)

        search_row = QHBoxLayout()
        self.search = QLineEdit()
        self.search.setPlaceholderText("Filter by path (e.g. Uploads, opencode.db, source.patch)…")
        self.search.textChanged.connect(self._fill)
        search_row.addWidget(self.search, 1)
        self.reload_btn = QPushButton("↻ Reload")
        self.reload_btn.clicked.connect(self._load)
        search_row.addWidget(self.reload_btn)
        root.addLayout(search_row)

        self.list = QListWidget()
        self.list.setStyleSheet(
            "QListWidget { background: rgba(8,6,18,0.75); border: 1px solid rgba(147,51,234,0.3);"
            " border-radius: 10px; color: #F4ECFF; padding: 4px; }"
            "QListWidget::item { padding: 5px 6px; border-radius: 6px; }"
            "QListWidget::item:selected { background: rgba(147,51,234,0.45); color: white; }"
        )
        self.list.itemDoubleClicked.connect(lambda _item: self._restore())
        root.addWidget(self.list, 1)

        hint = QLabel(
            "Listing comes from the manifest only (no archive download). "
            "Restoring one file extracts just that member from the chain."
        )
        hint.setWordWrap(True)
        hint.setStyleSheet("color: #8E82A8; font-size: 11px;")
        root.addWidget(hint)

        buttons = QHBoxLayout()
        buttons.addStretch(1)
        self.restore_btn = QPushButton("⟲ Restore selected file")
        self.restore_btn.setEnabled(False)
        self.restore_btn.clicked.connect(self._restore)
        buttons.addWidget(self.restore_btn)
        close_btn = QPushButton("Close")
        close_btn.clicked.connect(self.reject)
        buttons.addWidget(close_btn)
        root.addLayout(buttons)

        self.list.currentItemChanged.connect(
            lambda item, _prev: self.restore_btn.setEnabled(item is not None)
        )
        self._load()

    # ------------------------------------------------------------------ data

    def _load(self) -> None:
        self.summary.setText("Reading the checkpoint manifest…")
        self.list.clear()
        self._rows = []
        self.restore_btn.setEnabled(False)

        def job(signals):
            return checkpoint.inspect(self.alias, signals.log.emit)

        self.mw._run(job, self._loaded, self._failed)

    def _loaded(self, info) -> None:
        self._info = info if isinstance(info, dict) else {}
        if not self._info:
            self.summary.setText(
                "No v4 checkpoint manifest found for this box (legacy backup or no checkpoint yet)."
            )
            return
        created = float(self._info.get("created") or 0)
        stamp = time.strftime("%Y-%m-%d %H:%M", time.localtime(created)) if created else "unknown time"
        total_mb = float(self._info.get("total") or 0) / 1_000_000
        self.summary.setText(
            f"Generation {self._info.get('generation')} · {stamp} · "
            f"{self._info.get('count')} files · {total_mb:.1f} MB · "
            f"{self._info.get('sessions')} chats · {self._info.get('steps')} archive step(s)"
        )
        self._rows = [
            (str(row.get("p")), int(row.get("s") or 0))
            for row in (self._info.get("files") or [])
            if isinstance(row, dict) and row.get("p")
        ]
        self._fill()

    def _failed(self, message: str) -> None:
        self.summary.setText(f"Checkpoint read failed: {str(message)[:180]}")

    def _fill(self) -> None:
        needle = self.search.text().strip().lower()
        self.list.clear()
        for path, size in self._rows:
            if needle and needle not in path.lower():
                continue
            item = QListWidgetItem(f"{size / 1024:,.0f} KB   {path}")
            item.setData(Qt.ItemDataRole.UserRole, path)
            self.list.addItem(item)

    # ------------------------------------------------------------------ restore

    def _restore(self) -> None:
        item = self.list.currentItem()
        if item is None:
            return
        path = str(item.data(Qt.ItemDataRole.UserRole) or "")
        if not path:
            return
        answer = QMessageBox.question(
            self,
            "Restore this file?",
            f"Overwrite the box copy of:\n\n{path}\n\n"
            "Only this file is restored from the checkpoint chain - everything else stays as it is.",
            QMessageBox.StandardButton.Yes | QMessageBox.StandardButton.No,
            QMessageBox.StandardButton.No,
        )
        if answer != QMessageBox.StandardButton.Yes:
            return
        self.restore_btn.setEnabled(False)
        self.summary.setText(f"Restoring {path} …")

        def job(signals):
            return checkpoint.restore_file(self.alias, path, signals.log.emit)

        def done(ok) -> None:
            self.restore_btn.setEnabled(True)
            self.summary.setText(("Restored " if ok else "Could not restore ") + path)
            self.mw._toast(
                ("Restored " if ok else "Restore failed: ") + path.split("/")[-1],
                "ok" if ok else "error",
            )

        def failed(message: str) -> None:
            self.restore_btn.setEnabled(True)
            self.summary.setText(f"Restore failed: {str(message)[:180]}")

        self.mw._run(job, done, failed)
