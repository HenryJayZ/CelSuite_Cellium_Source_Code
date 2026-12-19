"""The Git tab: status, commit, push, branches and private clones.

All git work happens on the box through ``kcolab.gitbox``; this page owns only
layout and state. Every call runs on the app's thread pool.
"""

from __future__ import annotations

import time
from pathlib import PurePosixPath

from PySide6.QtCore import Qt
from PySide6.QtGui import QColor, QFont, QKeySequence, QShortcut
from PySide6.QtWidgets import (
    QComboBox,
    QHBoxLayout,
    QLabel,
    QLineEdit,
    QListWidget,
    QListWidgetItem,
    QPlainTextEdit,
    QProgressBar,
    QPushButton,
    QSplitter,
    QVBoxLayout,
    QWidget,
)

from kcolab import gitbox
from kcolab.errors import KcolabError

from . import theme
from .widgets import GlassCard, StatusPill

STATUS_COLORS = {
    "M": theme.AMBER,
    "A": theme.MINT,
    "D": theme.DANGER,
    "R": theme.ACCENT2,
    "C": theme.ACCENT2,
    "U": theme.DANGER,
    "?": theme.DIM,
    "!": theme.DANGER,
}


class GitPage(QWidget):
    """Browse a repository on the box and get the work out of it."""

    def __init__(self, runner=None, log=None, toast=None, parent=None) -> None:
        super().__init__(parent)
        self._runner = runner
        self._log = log or (lambda _line: None)
        self._say = toast or (lambda *_a, **_k: None)

        self.alias = ""
        self.ssh_ok = False
        self.repo_path = "/kaggle/working"
        self.data: dict = {}
        self._loaded = False
        self._loaded_at = 0.0
        self._busy = 0
        self._token = 0
        self._switching = False
        self._on_state = None

        self._build()
        self._set_enabled(False)

    # ------------------------------------------------------------------ state

    def state(self) -> dict:
        return {"repo_path": self.repo_path}

    def restore_state(self, data: dict | None) -> None:
        if not isinstance(data, dict):
            return
        path = str(data.get("repo_path") or "").strip()
        if path.startswith("/"):
            self.repo_path = path
            self.path_edit.setText(path)

    def _notify_state(self) -> None:
        callback = self._on_state
        if callback is not None:
            callback()

    # ------------------------------------------------------------------ build

    def _build(self) -> None:
        root = QVBoxLayout(self)
        root.setContentsMargins(0, 0, 0, 0)
        root.setSpacing(12)

        top = GlassCard()
        bar = QHBoxLayout()
        bar.setSpacing(8)
        label = QLabel("REPOSITORY")
        label.setObjectName("caption")
        bar.addWidget(label)
        self.path_edit = QLineEdit(self.repo_path)
        self.path_edit.setPlaceholderText("/kaggle/working or a cloned repo path")
        self.path_edit.returnPressed.connect(self.refresh)
        bar.addWidget(self.path_edit, 1)
        self.refresh_btn = QPushButton("⟳  Refresh")
        self.refresh_btn.setObjectName("ghost")
        self.refresh_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        self.refresh_btn.clicked.connect(self.refresh)
        bar.addWidget(self.refresh_btn)
        self.branch_pill = StatusPill("NO REPO", "idle")
        bar.addWidget(self.branch_pill)
        self.sync_label = QLabel("")
        self.sync_label.setObjectName("caption")
        bar.addWidget(self.sync_label)
        top.body.addLayout(bar)
        root.addWidget(top)

        split = QSplitter(Qt.Orientation.Horizontal)
        split.setChildrenCollapsible(False)
        split.setHandleWidth(10)

        left = GlassCard()
        left_body = left.body
        head = QHBoxLayout()
        title = QLabel("Working tree")
        title.setObjectName("h2")
        head.addWidget(title)
        head.addStretch(1)
        self.count_label = QLabel("—")
        self.count_label.setObjectName("caption")
        head.addWidget(self.count_label)
        left_body.addLayout(head)

        self.changes = QListWidget()
        self.changes.setObjectName("git")
        self.changes.setAlternatingRowColors(True)
        self.changes.setMinimumHeight(140)
        self.changes.itemSelectionChanged.connect(self._show_diff)
        left_body.addWidget(self.changes, 1)

        self.diff_view = QPlainTextEdit()
        self.diff_view.setObjectName("editor")
        self.diff_view.setReadOnly(True)
        self.diff_view.setFont(QFont("DejaVu Sans Mono", 8.5))
        self.diff_view.setPlaceholderText("Select a changed file to see its diff.")
        self.diff_view.setMinimumHeight(120)
        left_body.addWidget(self.diff_view, 1)

        self.message = QPlainTextEdit()
        self.message.setObjectName("editor")
        self.message.setFont(QFont("DejaVu Sans Mono", 9))
        self.message.setPlaceholderText("Commit message…  (Ctrl+Enter commits + pushes)")
        self.message.setFixedHeight(74)
        left_body.addWidget(self.message)

        buttons = QHBoxLayout()
        buttons.setSpacing(8)
        self.commit_push_btn = QPushButton("Commit && push")
        self.commit_push_btn.setObjectName("primary")
        self.commit_push_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        self.commit_push_btn.clicked.connect(lambda: self._commit(push=True))
        buttons.addWidget(self.commit_push_btn, 2)
        self.commit_btn = QPushButton("Commit")
        self.commit_btn.setObjectName("ghost")
        self.commit_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        self.commit_btn.clicked.connect(lambda: self._commit(push=False))
        buttons.addWidget(self.commit_btn, 1)
        self.fetch_btn = QPushButton("Fetch")
        self.fetch_btn.setObjectName("ghost")
        self.fetch_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        self.fetch_btn.clicked.connect(self._fetch)
        buttons.addWidget(self.fetch_btn, 1)
        self.pull_btn = QPushButton("Pull")
        self.pull_btn.setObjectName("ghost")
        self.pull_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        self.pull_btn.clicked.connect(self._pull)
        buttons.addWidget(self.pull_btn, 1)
        left_body.addLayout(buttons)

        branch_row = QHBoxLayout()
        branch_label = QLabel("BRANCH")
        branch_label.setObjectName("caption")
        branch_row.addWidget(branch_label)
        self.branches = QComboBox()
        self.branches.setMinimumWidth(180)
        self.branches.currentIndexChanged.connect(self._branch_picked)
        branch_row.addWidget(self.branches, 1)
        left_body.addLayout(branch_row)
        split.addWidget(left)

        right = QWidget()
        right_layout = QVBoxLayout(right)
        right_layout.setContentsMargins(0, 0, 0, 0)
        right_layout.setSpacing(12)

        commits_card = GlassCard()
        commits_body = commits_card.body
        head = QHBoxLayout()
        title = QLabel("Recent commits")
        title.setObjectName("h2")
        head.addWidget(title)
        head.addStretch(1)
        self.remote_label = QLabel("")
        self.remote_label.setObjectName("caption")
        head.addWidget(self.remote_label)
        commits_body.addLayout(head)
        self.commits = QListWidget()
        self.commits.setObjectName("git")
        self.commits.setAlternatingRowColors(True)
        self.commits.setFont(QFont("DejaVu Sans Mono", 8.5))
        self.commits.setMinimumHeight(150)
        commits_body.addWidget(self.commits, 1)
        right_layout.addWidget(commits_card, 1)

        clone_card = GlassCard()
        clone_body = clone_card.body
        title = QLabel("Clone a repo")
        title.setObjectName("h2")
        clone_body.addWidget(title)
        hint = QLabel(
            "Private repos work: the box already has the GitHub token and `gh`."
        )
        hint.setObjectName("caption")
        hint.setWordWrap(True)
        clone_body.addWidget(hint)

        self.clone_url = QLineEdit()
        self.clone_url.setPlaceholderText("https://github.com/owner/repo.git")
        self.clone_url.textChanged.connect(self._clone_destination)
        clone_body.addWidget(self.clone_url)

        row = QHBoxLayout()
        row.setSpacing(8)
        self.clone_dest = QLineEdit()
        self.clone_dest.setPlaceholderText("/kaggle/working/repo-name")
        row.addWidget(self.clone_dest, 1)
        self.clone_btn = QPushButton("Clone")
        self.clone_btn.setObjectName("primary")
        self.clone_btn.setMinimumWidth(104)
        self.clone_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        self.clone_btn.clicked.connect(self._clone)
        row.addWidget(self.clone_btn)
        clone_body.addLayout(row)
        right_layout.addWidget(clone_card)
        split.addWidget(right)
        split.setStretchFactor(0, 3)
        split.setStretchFactor(1, 2)
        split.setSizes([720, 480])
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

        QShortcut(QKeySequence("Ctrl+Return"), self.message, activated=lambda: self._commit(push=True))
        QShortcut(QKeySequence("Ctrl+R"), self, activated=self.refresh)

    # ------------------------------------------------------------------ target

    def set_target(self, alias: str, ssh_ok: bool) -> None:
        changed = alias != self.alias or ssh_ok != self.ssh_ok
        self.alias = alias
        self.ssh_ok = ssh_ok
        if not ssh_ok:
            self._loaded = False
            self.pill.set_state("NO BOX" if not alias else "BROWSER", "warn")
            self._set_enabled(False)
            self.branch_pill.set_state("NO REPO", "idle")
            self.changes.clear()
            self.commits.clear()
            self.branches.clear()
            self.count_label.setText("—")
            return
        self.pill.set_state("BOX", "ok")
        self._set_enabled(True)
        if changed:
            self._loaded = False
        if not self._loaded and self.isVisible():
            self.refresh()

    def maybe_refresh(self) -> None:
        if not self.ssh_ok:
            return
        if not self._loaded or time.time() - self._loaded_at > 10:
            self.refresh()

    def _set_enabled(self, enabled: bool) -> None:
        for widget in (
            self.path_edit,
            self.refresh_btn,
            self.changes,
            self.commits,
            self.message,
            self.branches,
            self.clone_url,
            self.clone_dest,
            self.clone_btn,
        ):
            widget.setEnabled(enabled)
        has_repo = bool(self.data.get("repo")) and enabled
        for widget in (self.commit_btn, self.commit_push_btn, self.fetch_btn, self.pull_btn):
            widget.setEnabled(has_repo)

    # ------------------------------------------------------------------ helpers

    def _run(self, job, on_done, on_error=None) -> None:
        def fail(message: str) -> None:
            self._finish_op()
            self._say(f"Git: {message}", "error")
            self._log(f"Git: {message}")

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

    # ------------------------------------------------------------------ refresh

    def refresh(self) -> None:
        if not self.ssh_ok:
            return
        alias = self.alias
        new_path = self.path_edit.text().strip() or "/kaggle/working"
        if new_path != self.repo_path:
            self.repo_path = new_path
            self._notify_state()
        self.path_edit.setText(self.repo_path)
        self._token += 1
        token = self._token
        self._start_op("reading repository…")

        def done(payload: dict) -> None:
            if token != self._token:
                return
            self._finish_op()
            self._apply(payload)

        def job(_signals):
            return gitbox.status(alias, self.repo_path)

        self._run(job, done)

    def _apply(self, payload: dict) -> None:
        self.data = payload
        self._loaded = True
        self._loaded_at = time.time()
        self._set_enabled(self.ssh_ok)

        if not payload.get("repo"):
            self.branch_pill.set_state("NO REPO", "warn")
            self.sync_label.setText("")
            self.count_label.setText("no repository here")
            self.remote_label.setText("")
            self.changes.clear()
            self.commits.clear()
            self.branches.blockSignals(True)
            self.branches.clear()
            self.branches.blockSignals(False)
            self.diff_view.setPlainText(
                "This folder is not a git repository.\n\n"
                "Clone one on the right, or run `git init` in the Terminal tab."
            )
            return

        branch = payload.get("branch") or "(detached)"
        self.branch_pill.set_state(branch[:22], "ok")
        ahead = int(payload.get("ahead") or 0)
        behind = int(payload.get("behind") or 0)
        sync = []
        if ahead:
            sync.append(f"↑{ahead}")
        if behind:
            sync.append(f"↓{behind}")
        self.sync_label.setText("  ".join(sync) or "in sync")
        changes = payload.get("changes") or []
        self.count_label.setText(f"{len(changes)} changed")

        self.changes.clear()
        for entry in changes:
            code = str(entry.get("status") or "??")
            item = QListWidgetItem(f"{code:<2}  {entry.get('path')}")
            colour = STATUS_COLORS.get(code[:1], theme.MUTED)
            item.setForeground(QColor(colour))
            item.setToolTip(entry.get("path") or "")
            item.setData(Qt.ItemDataRole.UserRole, entry)
            self.changes.addItem(item)

        self.commits.clear()
        for commit in payload.get("commits") or []:
            item = QListWidgetItem(
                f"{commit.get('hash')}  {commit.get('date')}  {commit.get('subject')}"
            )
            item.setToolTip(f"{commit.get('subject')} — {commit.get('author')}")
            self.commits.addItem(item)

        self.remote_label.setText(
            f"{payload.get('remote_url') or 'no remote'}"[:48]
        )

        self.branches.blockSignals(True)
        self.branches.clear()
        for branch_info in payload.get("branches") or []:
            self.branches.addItem(branch_info["name"])
            if branch_info.get("current"):
                self.branches.setCurrentIndex(self.branches.count() - 1)
        self.branches.blockSignals(False)

        if not changes:
            self.diff_view.setPlainText("Working tree clean — nothing to commit.")

    def _show_diff(self) -> None:
        item = self.changes.currentItem()
        if item is None or not self.ssh_ok:
            return
        entry = item.data(Qt.ItemDataRole.UserRole) or {}
        path = entry.get("path") or ""
        if not path:
            return
        alias = self.alias
        root = self.repo_path

        def done(text: str) -> None:
            self.diff_view.setPlainText(text)

        def job(_signals):
            return gitbox.diff(alias, root, path)

        self._run(job, done)

    # ------------------------------------------------------------------ actions

    def _commit(self, push: bool) -> None:
        if not self.ssh_ok:
            return
        message = self.message.toPlainText().strip()
        if not message:
            self._say("Write a commit message first.", "error")
            self.message.setFocus()
            return
        alias = self.alias
        root = self.repo_path
        self._start_op("committing…")

        def finish(result) -> None:
            self._finish_op()
            summary = result.get("summary") if isinstance(result, dict) else str(result)
            self.message.clear()
            self._say(f"Committed: {summary}", "ok")
            self._log(f"git commit: {summary}")
            self.refresh()

        def job(_signals):
            committed = gitbox.commit(alias, root, message)
            if push:
                gitbox.push(alias, root)
                committed["summary"] = f"{committed['summary']} · pushed"
            return committed

        self._run(job, finish)

    def _fetch(self) -> None:
        self._simple("fetching…", lambda: gitbox.fetch(self.alias, self.repo_path), "Fetched.")

    def _pull(self) -> None:
        self._simple("pulling…", lambda: gitbox.pull(self.alias, self.repo_path), "Pulled (fast-forward only).")

    def _simple(self, busy_text: str, call, done_text: str) -> None:
        if not self.ssh_ok:
            return
        self._start_op(busy_text)

        def done(_result) -> None:
            self._finish_op()
            self._say(done_text, "ok")
            self.refresh()

        self._run(call, done)

    def _branch_picked(self, index: int) -> None:
        if self._switching or index < 0 or not self.ssh_ok:
            return
        name = self.branches.itemText(index)
        if not name or name == self.data.get("branch"):
            return
        self._switching = True
        alias = self.alias
        root = self.repo_path
        self._start_op(f"switching to {name}…")

        def done(_result) -> None:
            self._finish_op()
            self._switching = False
            self._say(f"Switched to {name}.", "ok")
            self.refresh()

        def fail(message: str) -> None:
            self._finish_op()
            self._switching = False
            self._say(f"Git: {message}", "error")
            self.refresh()

        self._run(lambda _s: gitbox.checkout(alias, root, name), done, fail)

    def _clone_destination(self, text: str) -> None:
        if self.clone_dest.text().strip():
            return
        name = text.strip().rstrip("/").split("/")[-1]
        if name.endswith(".git"):
            name = name[:-4]
        if name:
            self.clone_dest.setText(f"/kaggle/working/{name}")

    def _clone(self) -> None:
        if not self.ssh_ok:
            return
        url = self.clone_url.text().strip()
        dest = self.clone_dest.text().strip()
        if not url or not dest:
            self._say("Paste a URL and a destination folder.", "error")
            return
        alias = self.alias
        self._start_op("cloning…")

        def done(message: str) -> None:
            self._finish_op()
            self._say("Cloned into the box.", "ok")
            self._log(f"git clone: {message}")
            self.clone_url.clear()
            self.clone_dest.clear()
            self.repo_path = dest
            self.path_edit.setText(dest)
            self._notify_state()
            self._loaded = False
            self.refresh()

        self._run(lambda _s: gitbox.clone(alias, url, dest), done)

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
