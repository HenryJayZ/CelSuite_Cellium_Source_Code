"""The Chats tab: OpenCode conversations on the Kaggle box and on this PC.

Reads the SQLite store on the box (``kcolab.chats``) or this PC's local
OpenCode database, renders a transcript as HTML, exports Markdown and can
push/pull a whole chat between the two machines using OpenCode's native JSON
export/import (zero model tokens — only compressed bytes cross SSH). Pushing
from the PC defaults to a compact real session: every turn and full thinking
are kept, giant tool blobs and image payloads are trimmed, then the slim JSON
is xz/LZMA-compressed so a 44 MB PC chat reaches the box in ~2 MB instead of
~46 MB.
"""

from __future__ import annotations

import html
import time
from pathlib import Path

from PySide6.QtCore import QSize, Qt, QTimer
from PySide6.QtGui import QKeySequence, QShortcut
from PySide6.QtWidgets import (
    QApplication,
    QButtonGroup,
    QCheckBox,
    QFileDialog,
    QHBoxLayout,
    QLabel,
    QLineEdit,
    QListWidget,
    QListWidgetItem,
    QProgressBar,
    QPushButton,
    QSizePolicy,
    QSplitter,
    QTextBrowser,
    QVBoxLayout,
    QWidget,
)

from kcolab import chat_sync, chats

from . import theme
from .widgets import GlassCard, StatusPill, ToggleSwitch

ROLE_COLORS = {
    "user": theme.PINK,
    "assistant": theme.MINT,
    "system": theme.AMBER,
}


def _mb(value: int) -> str:
    mb = max(0, int(value or 0)) / 1_000_000
    return f"{mb:.3f} MB" if mb < 0.1 else f"{mb:.2f} MB"


class _ChatRow(QWidget):
    """List row: title/metadata left, raw full size + estimated wire MB right."""

    def __init__(self, session: dict, parent=None) -> None:
        super().__init__(parent)
        self.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents, True)
        self.setStyleSheet("background: transparent;")
        layout = QHBoxLayout(self)
        layout.setContentsMargins(8, 5, 10, 5)
        layout.setSpacing(10)
        left = QVBoxLayout()
        left.setSpacing(1)
        title = QLabel(session.get("title") or "(untitled)")
        title.setStyleSheet(
            f"color: {theme.TEXT}; font-weight: 700; font-size: 9.5pt;"
            " background: transparent;"
        )
        title.setSizePolicy(QSizePolicy.Policy.Ignored, QSizePolicy.Policy.Preferred)
        sub = QLabel(chats.summary_line(session))
        sub.setStyleSheet(
            f"color: {theme.DIM}; font-size: 8.2pt; background: transparent;"
        )
        sub.setSizePolicy(QSizePolicy.Policy.Ignored, QSizePolicy.Policy.Preferred)
        left.addWidget(title)
        left.addWidget(sub)
        layout.addLayout(left, 1)

        raw_bytes = int(session.get("bytes") or 0)
        wire = chat_sync.estimated_wire_bytes(raw_bytes)
        right = QVBoxLayout()
        right.setSpacing(0)
        raw = QLabel("≈ " + _mb(raw_bytes))
        raw.setAlignment(Qt.AlignmentFlag.AlignRight | Qt.AlignmentFlag.AlignVCenter)
        raw.setStyleSheet(
            f"color: {theme.ACCENT}; font-family: 'DejaVu Sans Mono';"
            " font-size: 8.5pt; font-weight: 700; background: transparent;"
        )
        est = QLabel("full wire ~" + _mb(wire))
        est.setAlignment(Qt.AlignmentFlag.AlignRight | Qt.AlignmentFlag.AlignVCenter)
        est.setStyleSheet(
            f"color: {theme.DIM}; font-family: 'DejaVu Sans Mono';"
            " font-size: 7.8pt; background: transparent;"
        )
        tip = (
            f"Full export ≈ {raw_bytes:,} B ({_mb(raw_bytes)})\n"
            f"Estimated full-export gzip wire ≈ {wire:,} B ({_mb(wire)})\n"
            "Default Push to box is compact + xz, usually far smaller."
        )
        raw.setToolTip(tip)
        est.setToolTip(tip)
        right.addWidget(raw)
        right.addWidget(est)
        layout.addLayout(right)


class ChatsPage(QWidget):
    """Browse, read, export and sync OpenCode conversations."""

    def __init__(self, runner=None, log=None, toast=None, resume=None, parent=None) -> None:
        super().__init__(parent)
        self._runner = runner
        self._log = log or (lambda _line: None)
        self._say = toast or (lambda *_a, **_k: None)
        self._resume = resume

        self.alias = ""
        self.ssh_ok = False
        self.source = "box"
        self.sessions: list[dict] = []
        self.session: dict = {}
        self.messages: list[dict] = []
        self._loaded = {"box": False, "pc": False}
        self._loaded_at = {"box": 0.0, "pc": 0.0}
        self._token = 0
        self._busy = 0
        self._syncing = False
        self._loading_id = ""
        self._on_state = None
        self._export_dir = str(Path.home() / "Downloads")
        self._search_timer = QTimer(self)
        self._search_timer.setSingleShot(True)
        self._search_timer.timeout.connect(self.refresh)

        self._build()
        self._set_enabled()

    # ------------------------------------------------------------------ state

    def state(self) -> dict:
        return {"export_dir": self._export_dir, "source": self.source}

    def restore_state(self, data: dict | None) -> None:
        if not isinstance(data, dict):
            return
        folder = str(data.get("export_dir") or "").strip()
        if folder:
            self._export_dir = folder
        source = str(data.get("source") or "").strip()
        if source in {"box", "pc"} and source != self.source:
            self._set_source(source, refresh=False)

    def _notify_state(self) -> None:
        callback = self._on_state
        if callback is not None:
            callback()

    # ------------------------------------------------------------------ build

    def _build(self) -> None:
        root = QVBoxLayout(self)
        root.setContentsMargins(0, 0, 0, 0)
        root.setSpacing(12)

        split = QSplitter(Qt.Orientation.Horizontal)
        split.setChildrenCollapsible(False)
        split.setHandleWidth(10)

        left = GlassCard()
        left_body = left.body
        head = QHBoxLayout()
        title = QLabel("Conversations")
        title.setObjectName("h2")
        head.addWidget(title)
        head.addStretch(1)
        self.count_label = QLabel("—")
        self.count_label.setObjectName("caption")
        head.addWidget(self.count_label)
        self.refresh_btn = QPushButton("⟳")
        self.refresh_btn.setObjectName("tiny")
        self.refresh_btn.setFixedWidth(32)
        self.refresh_btn.setToolTip("Reload the chat list (Ctrl+R)")
        self.refresh_btn.clicked.connect(self.refresh)
        head.addWidget(self.refresh_btn)
        left_body.addLayout(head)

        source_row = QHBoxLayout()
        source_row.setSpacing(8)
        self.source_group = QButtonGroup(self)
        self.source_group.setExclusive(True)
        self.box_btn = QPushButton("Kaggle box")
        self.pc_btn = QPushButton("This PC")
        for button, source in ((self.box_btn, "box"), (self.pc_btn, "pc")):
            button.setObjectName("segment")
            button.setCheckable(True)
            button.setCursor(Qt.CursorShape.PointingHandCursor)
            button.clicked.connect(lambda _checked=False, s=source: self._set_source(s))
            self.source_group.addButton(button)
            source_row.addWidget(button, 1)
        self.box_btn.setChecked(True)
        self.box_btn.setToolTip("Chats saved by OpenCode on the Kaggle box")
        self.pc_btn.setToolTip("Chats saved by OpenCode on this PC")
        left_body.addLayout(source_row)

        self.search_edit = QLineEdit()
        self.search_edit.setPlaceholderText("search titles and folders…")
        self.search_edit.setClearButtonEnabled(True)
        self.search_edit.textChanged.connect(lambda _t: self._search_timer.start(350))
        left_body.addWidget(self.search_edit)

        self.sessions_view = QListWidget()
        self.sessions_view.setObjectName("git")
        self.sessions_view.setAlternatingRowColors(True)
        self.sessions_view.setUniformItemSizes(True)
        self.sessions_view.setWordWrap(False)
        self.sessions_view.setMinimumWidth(330)
        self.sessions_view.itemSelectionChanged.connect(self._selected)
        left_body.addWidget(self.sessions_view, 1)

        self.db_label = QLabel("")
        self.db_label.setObjectName("caption")
        self.db_label.setWordWrap(True)
        left_body.addWidget(self.db_label)
        split.addWidget(left)

        right = GlassCard()
        right_body = right.body
        head = QHBoxLayout()
        head.setSpacing(8)
        self.title_label = QLabel("Pick a conversation")
        self.title_label.setObjectName("h2")
        head.addWidget(self.title_label, 1)
        self.model_pill = StatusPill("—", "idle")
        head.addWidget(self.model_pill)
        self.details_box = ToggleSwitch("details")
        self.details_box.setToolTip("Show full reasoning and tool outputs")
        self.details_box.toggled.connect(lambda _on: self._rerender())
        head.addWidget(self.details_box)
        right_body.addLayout(head)

        self.meta_label = QLabel("Chats are read from the box's OpenCode database.")
        self.meta_label.setObjectName("caption")
        self.meta_label.setWordWrap(True)
        right_body.addWidget(self.meta_label)

        actions = QHBoxLayout()
        actions.setSpacing(8)
        self.sync_btn = QPushButton("Pull to PC")
        self.sync_btn.setObjectName("accentTiny")
        self.sync_btn.clicked.connect(self._sync_selected)
        actions.addWidget(self.sync_btn)
        self.resume_btn = QPushButton("Resume")
        self.resume_btn.setObjectName("tiny")
        self.resume_btn.clicked.connect(self._resume_selected)
        actions.addWidget(self.resume_btn)
        actions.addStretch(1)
        self.copy_btn = QPushButton("Copy MD")
        self.copy_btn.setObjectName("tiny")
        self.copy_btn.setToolTip("Copy the transcript as Markdown")
        self.copy_btn.clicked.connect(self._copy_markdown)
        actions.addWidget(self.copy_btn)
        self.export_btn = QPushButton("Export .md…")
        self.export_btn.setObjectName("tiny")
        self.export_btn.clicked.connect(self._export)
        actions.addWidget(self.export_btn)
        right_body.addLayout(actions)

        self.transcript_view = QTextBrowser()
        self.transcript_view.setObjectName("transcript")
        self.transcript_view.setOpenExternalLinks(False)
        self.transcript_view.document().setDocumentMargin(26)
        self.transcript_view.setMinimumHeight(220)
        right_body.addWidget(self.transcript_view, 1)

        self.footer = QLabel("")
        self.footer.setObjectName("caption")
        right_body.addWidget(self.footer)
        split.addWidget(right)
        split.setStretchFactor(0, 2)
        split.setStretchFactor(1, 3)
        split.setSizes([430, 870])
        root.addWidget(split, 1)

        status = QHBoxLayout()
        status.setSpacing(10)
        self.op_label = QLabel("")
        self.op_label.setObjectName("caption")
        status.addWidget(self.op_label, 1)
        self.progress = QProgressBar()
        self.progress.setObjectName("upload")
        self.progress.setTextVisible(False)
        self.progress.setFixedHeight(6)
        self.progress.setFixedWidth(190)
        self.progress.hide()
        status.addWidget(self.progress)
        self.pill = StatusPill("NO BOX", "idle")
        status.addWidget(self.pill)
        root.addLayout(status)

        QShortcut(QKeySequence("Ctrl+R"), self, activated=self.refresh)
        QShortcut(QKeySequence("Ctrl+F"), self, activated=self.search_edit.setFocus)

    # ------------------------------------------------------------------ target / source

    def _set_source(self, source: str, refresh: bool = True) -> None:
        if source not in {"box", "pc"}:
            return
        changed = source != self.source
        self.source = source
        self.box_btn.setChecked(source == "box")
        self.pc_btn.setChecked(source == "pc")
        if changed:
            self._token += 1
            self.session = {}
            self.messages = []
            self.sessions = []
            self.sessions_view.blockSignals(True)
            self.sessions_view.clear()
            self.sessions_view.blockSignals(False)
            self.count_label.setText("—")
            self.db_label.setText("")
            self._update_pill()
            self._placeholder("Pick a conversation.")
            self._notify_state()
        self._set_enabled()
        if refresh and self.isVisible() and (source == "pc" or self.ssh_ok):
            if changed or not self._loaded[source] or time.time() - self._loaded_at[source] > 20:
                self.refresh()

    def set_target(self, alias: str, ssh_ok: bool) -> None:
        changed = alias != self.alias or ssh_ok != self.ssh_ok
        self.alias = alias
        self.ssh_ok = ssh_ok
        if changed:
            self._loaded["box"] = False
        self._update_pill()
        if self.source == "box" and not ssh_ok:
            self._token += 1
            self.session = {}
            self.messages = []
            self.sessions = []
            self.sessions_view.blockSignals(True)
            self.sessions_view.clear()
            self.sessions_view.blockSignals(False)
            self.count_label.setText("—")
            self.db_label.setText("")
            self._placeholder("Launch a box to read its OpenCode chats.")
            self._set_enabled()
            return
        self._set_enabled()
        if self.isVisible():
            if self.source == "box" and ssh_ok and (changed or not self._loaded["box"]):
                self.refresh()
            elif self.source == "pc" and not self._loaded["pc"]:
                self.refresh()

    def maybe_refresh(self) -> None:
        if self.source == "box" and not self.ssh_ok:
            return
        if not self._loaded[self.source] or time.time() - self._loaded_at[self.source] > 20:
            self.refresh()

    def _update_pill(self) -> None:
        if self.source == "pc":
            self.pill.set_state("LOCAL", "ok")
        elif self.ssh_ok:
            self.pill.set_state("BOX", "ok")
        else:
            self.pill.set_state("NO BOX" if not self.alias else "OFFLINE", "warn")

    def _set_enabled(self) -> None:
        box_source = self.source == "box"
        can_list = (self.ssh_ok if box_source else True) and not self._syncing
        for widget in (self.search_edit, self.refresh_btn, self.sessions_view):
            widget.setEnabled(can_list)
        self.box_btn.setEnabled(not self._syncing)
        self.pc_btn.setEnabled(not self._syncing)
        has_messages = bool(self.messages)
        self.copy_btn.setEnabled(has_messages)
        self.export_btn.setEnabled(has_messages)
        has_session = bool(self.session.get("id"))
        self.sync_btn.setEnabled(
            has_session and not self._syncing and self.ssh_ok
        )
        if box_source:
            self.sync_btn.setText("Pull to PC")
            self.sync_btn.setToolTip(
                "Pull a new indexed fork to this PC — the box chat and any existing PC copy stay intact (xz over SSH)"
            )
        else:
            self.sync_btn.setText("Push to box")
            self.sync_btn.setToolTip(
                "Default: import a compact but real OpenCode chat on the Kaggle box — "
                "every turn and full thinking kept, giant tool blobs trimmed, "
                "xz/LZMA-compressed over SSH (no full sync)"
                if self.ssh_ok
                else "Launch a Kaggle box first to push chats to it"
            )
        self.resume_btn.setEnabled(
            box_source and self.ssh_ok and has_session and not self._syncing
        )
        self.resume_btn.setToolTip(
            "Resume this chat in the box terminal (restarts tmux oc on that session)"
            if box_source
            else "Resume is available for Kaggle box chats"
        )

    # ------------------------------------------------------------------ helpers

    def _run(self, job, on_done, on_error=None) -> None:
        def fail(message: str) -> None:
            self._finish_op()
            self._say(f"Chats: {message}", "error")
            self._log(f"Chats: {message}")

        handler = on_error or fail
        if self._runner is None:
            try:
                result = job(None)
            except Exception as error:  # noqa: BLE001 - standalone/test mode
                handler(str(error))
            else:
                on_done(result)
            return
        self._runner(job, on_done, handler)

    def _placeholder(self, text: str) -> None:
        self._placeholder_html(text)
        self.title_label.setText("Pick a conversation")
        self.model_pill.set_state("—", "idle")
        self.meta_label.setText(
            "Chats are read from the box's OpenCode database."
            if self.source == "box"
            else "Chats are read from this PC's OpenCode database."
        )
        self.footer.setText("")

    def _placeholder_html(self, text: str) -> None:
        self.transcript_view.setHtml(
            "<div style='color:%s; font-size:11pt; padding:30px'>%s</div>"
            % (theme.DIM, html.escape(text))
        )

    # ------------------------------------------------------------------ listing

    def refresh(self) -> None:
        source = self.source
        if source == "box" and not self.ssh_ok:
            return
        alias = self.alias
        query = self.search_edit.text().strip()
        self._token += 1
        token = self._token
        self._start_op("reading box chats…" if source == "box" else "reading PC chats…")

        def done(payload: dict) -> None:
            self._finish_op()
            if token != self._token or source != self.source:
                return
            self._apply(payload, source)

        def fail(message: str) -> None:
            self._finish_op()
            self._say(f"Chats: {message}", "error")
            self._log(f"Chats: {message}")
            if token != self._token or source != self.source:
                return
            self.sessions = []
            self.session = {}
            self.messages = []
            self.sessions_view.clear()
            self._placeholder(message)
            self._set_enabled()

        def job(_signals):
            if source == "box":
                return chats.list_chats(alias, query=query)
            return chats.list_local(query=query)

        self._run(job, done, fail)

    def _apply(self, payload: dict, source: str) -> None:
        self.sessions = payload.get("sessions") or []
        self._loaded[source] = True
        self._loaded_at[source] = time.time()
        total = payload.get("total") or 0
        messages = payload.get("messages") or 0
        db_bytes = int(payload.get("bytes") or 0)
        self.count_label.setText(f"{len(self.sessions)} shown")
        self.db_label.setText(
            f"{total} conversations · {messages:,} messages · "
            f"DB {_mb(db_bytes)} on {'the box' if source == 'box' else 'this PC'}"
        )

        keep = self.session.get("id") if self.session else None
        self.sessions_view.blockSignals(True)
        self.sessions_view.clear()
        for session in self.sessions:
            item = QListWidgetItem()
            item.setData(Qt.ItemDataRole.UserRole, session)
            item.setSizeHint(QSize(0, 56))
            raw = int(session.get("bytes") or 0)
            item.setToolTip(
                chats.summary_line(session)
                + f"\nFull export ≈ {_mb(raw)} · full gzip wire ~{_mb(chat_sync.estimated_wire_bytes(raw))}"
                + "\nDefault Push to box is compact + xz (usually far smaller)"
            )
            self.sessions_view.addItem(item)
            self.sessions_view.setItemWidget(item, _ChatRow(session))
        self.sessions_view.blockSignals(False)

        if not self.sessions:
            self.session = {}
            self.messages = []
            self._set_enabled()
            query = self.search_edit.text().strip()
            if source == "box":
                text = (
                    "No conversations matched. OpenCode only writes chats on the box, "
                    "so a fresh box starts empty until you use it."
                )
            else:
                text = (
                    "No PC chats matched that search."
                    if query
                    else "No OpenCode conversations on this PC yet."
                )
            self._placeholder(text)
            self.count_label.setText("0 shown")
            return

        index = 0
        if keep:
            for row, session in enumerate(self.sessions):
                if session.get("id") == keep:
                    index = row
                    break
        self.sessions_view.blockSignals(True)
        self.sessions_view.setCurrentRow(index)
        self.sessions_view.blockSignals(False)
        self._selected()

    def _selected(self) -> None:
        item = self.sessions_view.currentItem()
        if item is None:
            return
        if self.source == "box" and not self.ssh_ok:
            return
        session = item.data(Qt.ItemDataRole.UserRole) or {}
        if not session.get("id"):
            return
        if session.get("id") == self.session.get("id") and (
            self.messages or self._loading_id == session["id"]
        ):
            return
        self._load(session)

    def _load(self, session: dict) -> None:
        source = self.source
        alias = self.alias
        sid = session["id"]
        self.session = dict(session)
        self.messages = []
        self._loading_id = sid
        self.title_label.setText(session.get("title") or "(untitled)")
        model = (session.get("model") or {}).get("label") or "model"
        short = model.split("/")[-1] if "/" in model else model
        self.model_pill.set_state(short[:22], "ok")
        raw = int(session.get("bytes") or 0)
        self.meta_label.setText(
            f"{chats.summary_line(session)} · {chats.tokens_total(session):,} tokens · "
            f"≈ {_mb(raw)} full export · full wire ~{_mb(chat_sync.estimated_wire_bytes(raw))}"
        )
        self._placeholder_html("Loading transcript…")
        self._start_op("reading transcript…")

        def done(payload: dict) -> None:
            self._finish_op()
            if source != self.source:
                return
            if payload.get("session", {}).get("id") != self.session.get("id"):
                return
            if self._loading_id == sid:
                self._loading_id = ""
            loaded = dict(payload.get("session") or session)
            if session.get("bytes") is not None and "bytes" not in loaded:
                loaded["bytes"] = session["bytes"]
            self.session = loaded
            self.messages = payload.get("messages") or []
            self.transcript_view.setHtml(self._html(self.session, self.messages))
            self.transcript_view.verticalScrollBar().setValue(0)
            shown = payload.get("shown") or len(self.messages)
            total = payload.get("total") or shown
            note = " (older turns trimmed)" if payload.get("truncated") else ""
            self.footer.setText(
                f"{shown} of {total} messages{note} · click “Copy MD” for the whole thing"
            )
            self._set_enabled()

        def fail(message: str) -> None:
            self._finish_op()
            self._say(f"Chats: {message}", "error")
            self._log(f"Chats: {message}")
            if source == self.source and self.session.get("id") == sid and not self.messages:
                if self._loading_id == sid:
                    self._loading_id = ""
                self._placeholder(message)
                self._set_enabled()

        def job(_signals):
            if source == "box":
                return chats.transcript(alias, sid)
            return chats.transcript_local(sid)

        self._run(job, done, fail)

    # ------------------------------------------------------------------ sync / resume

    def _sync_selected(self) -> None:
        sid = self.session.get("id")
        if not sid or self._syncing:
            return
        source = self.source
        if not self.ssh_ok:
            self._say("Chats: launch a box first.", "error")
            return
        alias = self.alias
        title = self.session.get("title") or sid
        self._syncing = True
        self._set_enabled()
        self._start_op(
            "pulling new fork to PC… xz over SSH"
            if source == "box"
            else "packing compact chat for the box… xz over SSH"
        )

        def done(result: dict) -> None:
            self._syncing = False
            self._finish_op()
            raw_bytes = int(result.get("raw_bytes") or 0)
            compact_bytes = int(result.get("compact_bytes") or raw_bytes)
            full_bytes = int(result.get("full_bytes") or raw_bytes)
            wire_bytes = int(result.get("wire_bytes") or 0)
            name = result.get("title") or title
            if source == "box":
                line = (
                    f"Pulled to PC as new fork: “{name}” — {_mb(raw_bytes)} raw, "
                    f"{_mb(wire_bytes)} xz over SSH"
                )
                self._loaded["pc"] = False
            else:
                line = (
                    f"Pushed to the box: “{name}” — {_mb(compact_bytes)} compact, "
                    f"{_mb(wire_bytes)} xz over SSH"
                )
                messages = int(result.get("messages") or 0)
                if messages:
                    line += f", {messages:,} messages"
                if full_bytes and full_bytes != compact_bytes:
                    line += f" (full export {_mb(full_bytes)}, no full sync)"
                self._loaded["box"] = False
            self._set_enabled()
            self._say("Chats: " + line, "ok")
            self._log("Chats: " + line)

        def fail(message: str) -> None:
            self._syncing = False
            self._finish_op()
            self._set_enabled()
            self._say(f"Chats: {message}", "error")
            self._log(f"Chats: {message}")

        def job(signals):
            def say(line: str) -> None:
                if signals is not None and hasattr(signals, "log"):
                    signals.log.emit("Chats: " + line)
                else:
                    self._log("Chats: " + line)

            if source == "box":
                return chat_sync.pull_to_pc(alias, sid, on_log=say)
            return chat_sync.push_compact_to_box(alias, sid, on_log=say)

        self._run(job, done, fail)

    def _resume_selected(self) -> None:
        if self.source != "box" or not self.ssh_ok:
            return
        sid = self.session.get("id")
        if not sid:
            return
        if self._resume is None:
            self._say("Chats: terminal resume is not wired in this build.", "warn")
            return
        title = self.session.get("title") or sid
        try:
            ok = self._resume(sid)
        except Exception as error:  # noqa: BLE001
            self._say(f"Chats: {error}", "error")
            return
        if ok is False:
            return
        self._say(f"Chats: resuming “{title}” in the box terminal…", "info")
        self._log(f"Resuming chat {sid} ({title}) in the terminal.")

    # ------------------------------------------------------------------ render

    def _rerender(self) -> None:
        if not self.messages:
            return
        self.transcript_view.setHtml(self._html(self.session, self.messages))

    def _html(self, session: dict, messages: list[dict]) -> str:
        detailed = self.details_box.isChecked()
        esc = html.escape
        css = """
        body { color: #E4EDFF; font-family: 'Noto Sans'; font-size: 10.5pt; }
        .turn { margin-bottom: 14px; }
        .who { font-weight: 800; letter-spacing: 1px; font-size: 8.5pt; }
        .tag { color: #5C6E90; font-size: 8.5pt; }
        .body { font-size: 10.5pt; }
        .think { color: #8FA3C8; font-style: italic; font-size: 9.5pt; }
        .tool { color: #C9DBFF; font-family: 'DejaVu Sans Mono'; font-size: 8.8pt; }
        .status { color: #5CFFC4; }
        pre { background: rgba(4,8,16,0.55); color: #CFE2FF;
              font-family: 'DejaVu Sans Mono'; font-size: 8.5pt; padding: 8px; }
        .note { color: #5C6E90; font-style: italic; }
        """
        chunks = [f"<style>{css}</style>"]
        for message in messages:
            role = message.get("role") or ""
            when = chats._stamp(message.get("time") or 0)
            colour = ROLE_COLORS.get(role, theme.MUTED)
            if role == "user":
                chunks.append(
                    f"<div class='turn'><span class='who' style='color:{colour}'>YOU</span> "
                    f"<span class='tag'>{esc(when)}</span>"
                    f"<div class='body'>{esc(message.get('text') or '').replace(chr(10), '<br>')}</div>"
                )
                for name in message.get("files") or []:
                    chunks.append(f"<div class='tool'>· file {esc(name)}</div>")
                chunks.append("</div>")
            elif role == "assistant":
                model = (message.get("model") or {}).get("label") or ""
                chunks.append(
                    f"<div class='turn'><span class='who' style='color:{colour}'>ASSISTANT</span> "
                    f"<span class='tag'>{esc(model)} · {esc(when)}</span>"
                )
                for part in message.get("parts") or []:
                    kind = part.get("kind")
                    if kind == "text":
                        chunks.append(
                            f"<div class='body'>{esc(part.get('text') or '').replace(chr(10), '<br>')}</div>"
                        )
                    elif kind == "reasoning":
                        raw = part.get("text") or ""
                        if not detailed and len(raw) > 220:
                            raw = raw[:220].rstrip() + " …"
                        chunks.append(f"<div class='think'>thinking · {esc(raw)}</div>")
                    elif kind == "tool":
                        name = esc(part.get("name") or "tool")
                        status = esc(part.get("status") or "")
                        chunks.append(
                            f"<div class='tool'>● <b>{name}</b> "
                            f"<span class='status'>{status}</span></div>"
                        )
                        if part.get("input"):
                            raw_input = str(part.get("input"))
                            if not detailed and len(raw_input) > 96:
                                raw_input = raw_input[:96].rstrip() + " …"
                            chunks.append(f"<pre>{esc(raw_input)}</pre>")
                        if detailed and part.get("output"):
                            chunks.append(f"<pre>{esc(str(part.get('output')))}</pre>")
                chunks.append("</div>")
            else:
                note = message.get("text") or role
                chunks.append(f"<div class='turn note'>— {esc(note)} —</div>")
        if not messages:
            chunks.append("<div class='note'>This conversation has no readable turns.</div>")
        return "".join(chunks)

    # ------------------------------------------------------------------ export

    def _markdown(self) -> str:
        return chats.to_markdown(self.session, self.messages)

    def _copy_markdown(self) -> None:
        if not self.messages:
            return
        QApplication.clipboard().setText(self._markdown())
        self._say("Transcript copied as Markdown.", "ok")

    def _export(self) -> None:
        if not self.messages:
            return
        slug = "".join(
            char for char in (self.session.get("title") or "chat") if char.isalnum() or char in " -_"
        ).strip().replace(" ", "-")[:60] or "chat"
        target, _filter = QFileDialog.getSaveFileName(
            self,
            "Export transcript",
            str(Path(self._export_dir) / f"{slug}.md"),
            "Markdown (*.md)",
        )
        if not target:
            return
        try:
            Path(target).write_text(self._markdown(), encoding="utf-8")
        except OSError as error:
            self._say(f"Could not write {target}: {error}", "error")
            return
        self._export_dir = str(Path(target).parent)
        self._notify_state()
        self._say(f"Exported to {target}", "ok")
        self._log(f"Chat exported: {target}")

    # ------------------------------------------------------------------ ops ui

    def _start_op(self, text: str) -> None:
        self._busy += 1
        self.op_label.setText(text)
        self.progress.setRange(0, 0)
        self.progress.show()

    def _finish_op(self) -> None:
        self._busy = max(0, self._busy - 1)
        if self._busy == 0:
            self.progress.hide()
            self.op_label.setText("")




