"""CelStudio Kaggle - the application window."""

from __future__ import annotations

import argparse
import base64
import json
import shlex
import shutil
import subprocess
import sys
import threading
import time
import traceback
from dataclasses import asdict
from datetime import datetime
from pathlib import Path

from PySide6.QtCore import (
    QByteArray,
    QEasingCurve,
    QEvent,
    QObject,
    QPoint,
    QTime,
    QProcess,
    QPropertyAnimation,
    QRunnable,
    QSettings,
    QThreadPool,
    QTimer,
    QUrl,
    Qt,
    Signal,
)
from PySide6.QtGui import (
    QColor,
    QDesktopServices,
    QDragEnterEvent,
    QDragLeaveEvent,
    QDragMoveEvent,
    QDropEvent,
    QFont,
    QIcon,
    QKeySequence,
    QPalette,
    QShortcut,
    QTextCursor,
)
from PySide6.QtWidgets import (
    QApplication,
    QButtonGroup,
    QCheckBox,
    QComboBox,
    QFileDialog,
    QFrame,
    QGraphicsOpacityEffect,
    QGridLayout,
    QHBoxLayout,
    QLabel,
    QLineEdit,
    QMainWindow,
    QMenu,
    QMessageBox,
    QPlainTextEdit,
    QPushButton,
    QScrollArea,
    QSizePolicy,
    QSlider,
    QSpinBox,
    QStackedWidget,
    QStyle,
    QSystemTrayIcon,
    QTabWidget,
    QTimeEdit,
    QTextEdit,
    QVBoxLayout,
    QWidget,
)

from kcolab import auth, chats, cloudflared, config, desktop_gui, opencode_sync, paths, quota, session, sshcfg, tailscale, terminal, uploads
from kcolab.errors import KcolabError

from . import theme
from .chats_page import ChatsPage
from .files_page import FilesPage
from .git_page import GitPage
from .terminal_widget import TerminalWidget
from .uploads import DropZone, human_bytes
from .vitals_view import VitalsCard
from .wallpaper import Wallpaper
from .widgets import GlassCard, QuotaRing, StageList, StatusPill, ToggleSwitch, repolish

ATTENTION_META = {
    "rate-limit": (
        "OpenCode is rate-limited",
        "The box hit a provider rate limit or quota. Open CelStudio and check the terminal.",
        "warn",
    ),
    "auth": (
        "OpenCode needs credentials",
        "Authentication failed on the box. Open CelStudio and check the terminal.",
        "error",
    ),
    "api-error": (
        "OpenCode hit a provider error",
        "The model provider returned an error. Open CelStudio and check the terminal.",
        "error",
    ),
}

PAGE_META = (
    ("Dashboard", "Your AI runs on Kaggle's internet - this laptop only carries a tiny control stream."),
    ("Session", "Attach, detach, or fire a headless task and come back later."),
    ("Terminal", "The real OpenCode TUI, streamed from your Kaggle box."),
    ("Files", "Browse, edit, upload, download and move anything on the box."),
    ("Git", "Commit, push, branch and clone - the token is already on the box."),
    ("Chats", "OpenCode conversations on the box or this PC - read, sync, export."),
    ("Quota", "Weekly accelerator hours, straight from your Kaggle account."),
    ("Settings", "Appearance, defaults and the one-time connection details."),
)

#: Stack / nav indices, so call sites never hardcode a number again.
TERMINAL_INDEX = 2
FILES_INDEX = 3
GIT_INDEX = 4
CHATS_INDEX = 5
QUOTA_INDEX = 6
SETTINGS_INDEX = 7

OC_COMMAND = (
    "export LANG=C.UTF-8; export LC_ALL=C.UTF-8; export TERM=xterm-256color; export COLORTERM=truecolor; "
    "export PATH=/root/.opencode/bin:/usr/local/bin:$PATH; "
    "cd /kaggle/working; "
    "tmux set -ga terminal-overrides ',*:Tc' 2>/dev/null; "
    "tmux set -g default-terminal 'tmux-256color' 2>/dev/null; "
    "tmux set -g mouse on 2>/dev/null; "
    "exec tmux new-session -A -s oc opencode"
)
def _oc_command(session_id: str = "", fps: int = 0) -> str:
    """The tmux one-liner that runs (or resumes) OpenCode on the box.

    When the box has our frame filter installed, the TUI flows through it so
    spinner-only redraws become tiny cell diffs. Older boxes fall back to raw
    tmux transparently.
    """
    extra = (" --session " + shlex.quote(session_id)) if session_id else ""
    fps_arg = f" --fps={max(1, min(30, int(fps)))}" if fps else ""
    command = (
        "export LANG=C.UTF-8; export LC_ALL=C.UTF-8; export TERM=xterm-256color; export COLORTERM=truecolor; "
        "export PATH=/root/.opencode/bin:/usr/local/bin:$PATH; "
        "cd /kaggle/working; "
        "tmux set -ga terminal-overrides ',*:Tc' 2>/dev/null; "
        "tmux set -g default-terminal 'tmux-256color' 2>/dev/null; "
        "tmux set -g mouse on 2>/dev/null; "
        "if [ -f /kaggle/working/.kcolab/term_filter.py ]; then "
        "exec python3 /kaggle/working/.kcolab/term_filter.py" + fps_arg + " tmux new-session -A -s oc opencode" + extra + "; "
        "else exec tmux new-session -A -s oc opencode" + extra + "; fi"
    )
    return command


SHELL_COMMAND = (
    "export LANG=C.UTF-8; export LC_ALL=C.UTF-8; export TERM=xterm-256color; export COLORTERM=truecolor; "
    "export PATH=/root/.opencode/bin:/usr/local/bin:$PATH; "
    "cd /kaggle/working; "
    "exec bash -l"
)


class _FocusDock(QWidget):
    """Draggable, collapsible floating control bar for Fullscreen / Fill mode."""

    def __init__(self, parent, widgets: list[QWidget], collapsed: bool = False) -> None:
        super().__init__(parent)
        self.setObjectName("focusDock")
        self.setAttribute(Qt.WidgetAttribute.WA_StyledBackground, True)
        self._widgets = list(widgets)
        self.collapsed = bool(collapsed)
        self.user_positioned = False
        self._drag_offset: QPoint | None = None
        self._save_cb = None
        row = QHBoxLayout(self)
        row.setContentsMargins(6, 5, 6, 5)
        row.setSpacing(6)
        self.toggle_btn = QPushButton("")
        self.toggle_btn.setObjectName("focusDockToggle")
        self.toggle_btn.setFixedSize(28, 28)
        self.toggle_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        row.addWidget(self.toggle_btn)
        self.grip = QLabel("⠿")
        self.grip.setObjectName("focusGrip")
        self.grip.setFixedWidth(14)
        self.grip.setAlignment(Qt.AlignmentFlag.AlignCenter)
        self.grip.setCursor(Qt.CursorShape.OpenHandCursor)
        self.grip.setToolTip("Drag to move the floating Fullscreen / Fill bar")
        self.grip.installEventFilter(self)
        row.addWidget(self.grip)
        for widget in self._widgets:
            widget.setParent(self)
            row.addWidget(widget)
        self.toggle_btn.clicked.connect(self.toggle_collapsed)
        self._apply_collapsed()

    def set_save_callback(self, callback) -> None:
        self._save_cb = callback

    def _notify(self) -> None:
        if callable(self._save_cb):
            try:
                self._save_cb()
            except Exception:
                pass

    def _apply_collapsed(self) -> None:
        # Expanded: show ">" to compact. Collapsed: show "<" to expand.
        self.toggle_btn.setText("<" if self.collapsed else ">")
        self.toggle_btn.setToolTip(
            "Expand floating controls" if self.collapsed else "Compact floating controls"
        )
        self.grip.setVisible(not self.collapsed)
        for widget in self._widgets:
            widget.setVisible(not self.collapsed)
        self.adjustSize()

    def toggle_collapsed(self) -> None:
        self.collapsed = not self.collapsed
        self._apply_collapsed()
        self.clamp_to_parent()
        self._notify()

    def eventFilter(self, obj, event):
        et = event.type()
        if obj is self.grip:
            if et == QEvent.Type.MouseButtonPress and event.button() == Qt.MouseButton.LeftButton:
                self._drag_offset = event.globalPosition().toPoint() - self.frameGeometry().topLeft()
                self.grip.setCursor(Qt.CursorShape.ClosedHandCursor)
                return True
            if et == QEvent.Type.MouseMove and self._drag_offset is not None and (event.buttons() & Qt.MouseButton.LeftButton):
                target = event.globalPosition().toPoint() - self._drag_offset
                self.move(self.parentWidget().mapFromGlobal(target))
                self.user_positioned = True
                self.clamp_to_parent()
                return True
            if et == QEvent.Type.MouseButtonRelease and self._drag_offset is not None:
                self._drag_offset = None
                self.grip.setCursor(Qt.CursorShape.OpenHandCursor)
                self.clamp_to_parent()
                self._notify()
                return True
        return super().eventFilter(obj, event)

    def clamp_to_parent(self) -> None:
        parent = self.parentWidget()
        if parent is None:
            return
        max_x = max(0, parent.width() - self.width())
        max_y = max(0, parent.height() - self.height())
        self.move(max(0, min(self.x(), max_x)), max(0, min(self.y(), max_y)))

    def move_to_default(self) -> None:
        parent = self.parentWidget()
        if parent is None:
            return
        self.adjustSize()
        self.move(max(12, parent.width() - self.width() - 18), 14)


class _FocusNavButton(QPushButton):
    """Draggable floating hamburger for the Fullscreen / Fill KCT page menu."""

    def __init__(self, parent=None) -> None:
        super().__init__("☰", parent)
        self.setObjectName("focusNavBtn")
        self.setFixedSize(38, 38)
        self.setCursor(Qt.CursorShape.PointingHandCursor)
        self.setToolTip("KCT menu - Dashboard, Session, Terminal, Files, Git, Chats, Quota, Settings")
        self._menu_factory = None
        self._save_cb = None
        self._press_pos: QPoint | None = None
        self._drag_offset: QPoint | None = None
        self._moved = False
        self.user_positioned = False
        self.clicked.connect(self._open_menu)

    def set_menu_factory(self, factory) -> None:
        self._menu_factory = factory

    def set_save_callback(self, callback) -> None:
        self._save_cb = callback

    def _open_menu(self) -> None:
        if not callable(self._menu_factory):
            return
        menu = self._menu_factory(self)
        if menu is not None:
            menu.exec(self.mapToGlobal(QPoint(0, self.height() + 6)))

    def mousePressEvent(self, event):
        if event.button() == Qt.MouseButton.LeftButton:
            self._press_pos = event.globalPosition().toPoint()
            self._drag_offset = self._press_pos - self.frameGeometry().topLeft()
            self._moved = False
            event.accept()
            return
        super().mousePressEvent(event)

    def mouseMoveEvent(self, event):
        if self._drag_offset is not None and (event.buttons() & Qt.MouseButton.LeftButton):
            gp = event.globalPosition().toPoint()
            if self._press_pos is not None and (gp - self._press_pos).manhattanLength() > 5:
                self._moved = True
            if self._moved:
                self.move(self.parentWidget().mapFromGlobal(gp - self._drag_offset))
                self.user_positioned = True
                self.clamp_to_parent()
            event.accept()
            return
        super().mouseMoveEvent(event)

    def mouseReleaseEvent(self, event):
        if event.button() == Qt.MouseButton.LeftButton and self._drag_offset is not None:
            moved = self._moved
            self._press_pos = None
            self._drag_offset = None
            self._moved = False
            if moved:
                self.clamp_to_parent()
                if callable(self._save_cb):
                    try:
                        self._save_cb()
                    except Exception:
                        pass
                event.accept()
                return
            self.click()
            event.accept()
            return
        super().mouseReleaseEvent(event)

    def clamp_to_parent(self) -> None:
        parent = self.parentWidget()
        if parent is None:
            return
        max_x = max(0, parent.width() - self.width())
        max_y = max(0, parent.height() - self.height())
        self.move(max(0, min(self.x(), max_x)), max(0, min(self.y(), max_y)))


class TaskSignals(QObject):
    stage = Signal(str)
    log = Signal(str)
    progress = Signal(str, int, int)
    done = Signal(object)
    error = Signal(str)


class Task(QRunnable):
    """Run blocking Kaggle work off the GUI thread."""

    def __init__(self, fn) -> None:
        super().__init__()
        self.fn = fn
        self.signals = TaskSignals()

    def run(self) -> None:
        try:
            result = self.fn(self.signals)
        except Exception as error:  # noqa: BLE001 - surface everything to the UI
            # Expected remote/user errors (missing folder, dead tunnel) should
            # read like a product message, not a scary Python traceback.
            if isinstance(error, KcolabError):
                self._emit("log", error.pretty() if hasattr(error, "pretty") else str(error))
            else:
                self._emit("log", traceback.format_exc())
            detail = (
                error.pretty()
                if hasattr(error, "pretty")
                else (str(error) or error.__class__.__name__)
            )
            self._emit("error", detail)
        else:
            self._emit("done", result)

    def _emit(self, name: str, payload) -> None:
        # The window can close while a task is mid-flight; a deleted signal
        # source in Qt raises RuntimeError, which must not crash the worker.
        try:
            getattr(self.signals, name).emit(payload)
        except RuntimeError:
            pass


class _ClickableToastLabel(QLabel):
    """KCT's inline notification: clicking fades and slides it away smoothly."""

    clicked = Signal()

    def __init__(self, *args, **kwargs):
        super().__init__(*args, **kwargs)
        self.setCursor(Qt.CursorShape.PointingHandCursor)
        self.setToolTip("Click to dismiss")

    def mousePressEvent(self, event):  # noqa: N802
        if event is not None and event.button() == Qt.MouseButton.LeftButton:
            self.clicked.emit()
            event.accept()
            return
        super().mousePressEvent(event)


class MainWindow(QMainWindow):
    def __init__(self, smoke: bool = False) -> None:
        super().__init__()
        self.cfg = config.load()
        try:
            from kcolab import checkpoint as _checkpoint_repo_sync
            _resolved_repo = config.resolve_checkpoint_repo(self.cfg)
            if _resolved_repo:
                _checkpoint_repo_sync.REPO = _resolved_repo
        except Exception:
            pass
        self._ui_settings = config.load_settings()
        config.apply_settings(self.cfg, self._ui_settings)
        self.pool = QThreadPool.globalInstance()
        self.pool.setMaxThreadCount(6)
        self._tasks: set[Task] = set()
        self._procs: set[QProcess] = set()
        self.live = session.load_state()
        self.quota_data: dict | None = None
        self.busy = False
        self._waiting_queue = False
        self._queue_cancelled = False
        self._queue_event = threading.Event()
        self.smoke = smoke
        self._upload_cancel: threading.Event | None = None
        self._focus_mode = False
        self._focus_fullscreen = True
        self._focus_dragging = False
        self._tray: QSystemTrayIcon | None = None
        self._alert_proc: QProcess | None = None
        self._alert_buf = ""
        self._alert_started_at = 0.0
        self._cycle_busy = False
        self._restarting = False
        self._restart_pending = False
        self._launch_active = False
        self._launch_recovery = 0
        self._focus_restore: tuple[int, bool] | None = None
        self._save_ready = False
        self.settings = QSettings("CelStudio", "KaggleBox")
        self._save_timer = QTimer(self)
        self._save_timer.setSingleShot(True)
        self._save_timer.timeout.connect(self._autosave)
        self._lane_fail = 0
        self._lane_note_at = 0.0
        self._lane_reason = ""
        self._tunnel_fail = 0
        self._no_session_fail = 0
        self._keepalive = QTimer(self)
        self._keepalive.setInterval(120000)
        self._keepalive.timeout.connect(self._lane_keepalive)
        self._checkpoint_at = 0.0
        self._checkpoint_host = ""
        self._checkpoint_busy = False
        self._checkpoint_manual = False
        self._checkpoint_note = 0.0
        self._desktop_forward: QProcess | None = None
        self._desktop_info: dict = {}
        self._checkpoint_timer = QTimer(self)
        self._checkpoint_timer.setInterval(60000)
        self._checkpoint_timer.timeout.connect(self._checkpoint_tick)
        self._ts_poll = QTimer(self)
        self._ts_poll.setInterval(4000)
        self._ts_poll.timeout.connect(self._poll_tailscale_status)
        self._ts_signed_in = False
        # Embedded Cellium page sets this to drive Fullscreen/Fill on the host.
        self._embedded_focus_callback = None

        self.setWindowTitle("CelStudio Kaggle - KColab")
        self.resize(1380, 880)
        self.setMinimumSize(1120, 720)

        logo = paths.WALLPAPER_DIR / "Cel Logo Circle.png"
        if logo.exists():
            self.setWindowIcon(QIcon(str(logo)))

        self._build_ui()
        self._apply_theme()
        self._load_settings_ui()
        self._settings_sig = self._settings_files_signature()
        self._settings_watch_timer = QTimer(self)
        self._settings_watch_timer.setInterval(1600)
        self._settings_watch_timer.timeout.connect(self._check_external_settings)
        self._settings_watch_timer.start()
        self._update_account_ui()
        self._update_session_ui()
        self._restore_geometry()
        self._restore_page()

        self._clock = QTimer(self)
        self._clock.timeout.connect(self._tick)
        self._clock.start(1000)
        self._keepalive.start()
        self._checkpoint_timer.start()
        self._ts_poll.start()

        if not smoke:
            QTimer.singleShot(600, self._initial_probe)

    # ------------------------------------------------------------------ build

    def _build_ui(self) -> None:
        self.wall = Wallpaper(self.cfg.wallpaper, self.cfg.overlay)
        self.setCentralWidget(self.wall)
        self.setAcceptDrops(True)

        root = QHBoxLayout(self.wall)
        root.setContentsMargins(22, 22, 22, 22)
        root.setSpacing(18)
        self._root_layout = root
        self.sidebar = self._build_sidebar()
        root.addWidget(self.sidebar)

        right = QWidget()
        self.right_panel = right
        right_layout = QVBoxLayout(right)
        right_layout.setContentsMargins(0, 0, 0, 0)
        right_layout.setSpacing(14)

        self.header_widget = QWidget()
        self.header_widget.setMinimumHeight(74)
        header = QHBoxLayout(self.header_widget)
        header.setContentsMargins(0, 0, 0, 0)
        header.setSpacing(12)
        titles = QVBoxLayout()
        titles.setSpacing(2)
        self.page_title = QLabel("Dashboard")
        self.page_title.setObjectName("h1")
        self.page_sub = QLabel(PAGE_META[0][1])
        self.page_sub.setObjectName("sub")
        self.page_sub.setWordWrap(True)
        titles.addWidget(self.page_title)
        titles.addWidget(self.page_sub)
        header.addLayout(titles, 1)
        self.restart_btn = QPushButton("↻  Restart box")
        self.restart_btn.setObjectName("ghost")
        self.restart_btn.setCursor(Qt.PointingHandCursor)
        self.restart_btn.setToolTip(
            "Cancel any stuck/queued Kaggle session, clear the error popup, "
            "and launch a fresh box"
        )
        self.restart_btn.clicked.connect(self._restart)
        header.addWidget(self.restart_btn, 0, Qt.AlignVCenter)
        self.header_pill = StatusPill("OFFLINE", "idle")
        header.addWidget(self.header_pill, 0, Qt.AlignVCenter)
        right_layout.addWidget(self.header_widget)

        self.stack = QStackedWidget()
        self.dash = self._page_dashboard()
        self.sess = self._page_session()
        self.term_page = self._page_terminal()
        self.files_page = FilesPage(runner=self._run, log=self._log, toast=self._toast)
        self.git_page = GitPage(runner=self._run, log=self._log, toast=self._toast)
        self.chats_page = ChatsPage(
            runner=self._run, log=self._log, toast=self._toast, resume=self._resume_chat
        )
        for page in (self.files_page, self.git_page, self.chats_page):
            page._on_state = self._schedule_save
        self.quota_page = self._page_quota()
        self.settings_page = self._page_settings()
        for page in (
            self.dash,
            self.sess,
            self.term_page,
            self.files_page,
            self.git_page,
            self.chats_page,
            self.quota_page,
            self.settings_page,
        ):
            self.stack.addWidget(page)
        right_layout.addWidget(self.stack, 1)

        for index in range(len(PAGE_META)):
            shortcut = QShortcut(QKeySequence(f"Ctrl+{index + 1}"), self)
            shortcut.activated.connect(lambda i=index: self._goto(i))
        terminal_shortcut = QShortcut(QKeySequence("Ctrl+T"), self)
        terminal_shortcut.activated.connect(self._connect)
        upload_shortcut = QShortcut(QKeySequence("Ctrl+U"), self)
        upload_shortcut.activated.connect(self._pick_upload_files)
        paste_shortcut = QShortcut(QKeySequence("Ctrl+Shift+U"), self)
        paste_shortcut.activated.connect(self._paste_clipboard)
        for sequence in ("F11", "Ctrl+Shift+F"):
            focus_shortcut = QShortcut(QKeySequence(sequence), self)
            focus_shortcut.activated.connect(self._toggle_focus)

        root.addWidget(right, 1)

        self.exit_focus = QPushButton("⤡   Exit Fullscreen  ·  F11", self.wall)
        self.exit_focus.setObjectName("exitFocus")
        self.exit_focus.setCursor(Qt.PointingHandCursor)
        self.exit_focus.clicked.connect(lambda: self._toggle_focus(False))
        self.exit_focus.hide()

        self.fill_net = QLabel("SSH stream ↓ 0 B · ↑ 0 B", self.wall)
        self.fill_net.setObjectName("fillNet")
        self.fill_net.setAttribute(Qt.WA_TransparentForMouseEvents, True)
        self.fill_net.hide()

        self.fill_pause = QPushButton("⏸  Pause stream", self.wall)
        self.fill_pause.setObjectName("fillPause")
        self.fill_pause.setCursor(Qt.PointingHandCursor)
        self.fill_pause.setToolTip(
            "Detach the OpenCode stream while it keeps running in tmux on the box - "
            "zero TUI traffic while paused; Resume reattaches. "
            "An idle box-side watcher alerts on rate limits/errors."
        )
        self.fill_pause.setEnabled(False)
        self.fill_pause.clicked.connect(self._toggle_stream_pause)
        self.fill_pause.hide()

        self.focus_drop = DropZone(self.wall)
        self.focus_drop.setAcceptDrops(False)
        self.focus_drop.setFixedWidth(380)
        self.focus_drop.setToolTip(
            "Drop files or folders here to push them to /kaggle/working/Uploads "
            "on the box - OpenCode sees them immediately."
        )
        self.focus_drop.paths_dropped.connect(self._upload_paths)
        self.focus_drop.browse_files.connect(self._pick_upload_files)
        self.focus_drop.browse_folder.connect(self._pick_upload_folder)
        self.focus_drop.paste_requested.connect(self._paste_clipboard)
        self.focus_drop.hide()

        self.toast = _ClickableToastLabel(self.wall)
        self.toast.setObjectName("toast")
        self.toast.setWordWrap(True)
        self.toast.setMaximumWidth(720)
        self.toast.hide()
        self._toast_effect = QGraphicsOpacityEffect(self.toast)
        self._toast_effect.setOpacity(0.0)
        self.toast.setGraphicsEffect(self._toast_effect)
        self._toast_anim: QPropertyAnimation | None = None
        self._toast_move_anim: QPropertyAnimation | None = None
        self._toast_timer = QTimer(self)
        self._toast_timer.setSingleShot(True)
        self._toast_timer.timeout.connect(self._hide_toast)
        self.toast.clicked.connect(self._dismiss_toast_clicked)
        self._build_focus_helpers()

    # ------------------------------------------------------ floating focus UI

    def _build_focus_helpers(self) -> None:
        """Floating Fullscreen/Fill controls + draggable KCT hamburger."""
        saved = self._ui_settings or {}
        collapsed = bool(saved.get("focus_dock_collapsed", False))
        self.focus_dock = _FocusDock(
            self.wall,
            [self.exit_focus, self.fill_pause, self.fill_net],
            collapsed=collapsed,
        )
        self.focus_dock.set_save_callback(self._save_focus_positions)
        self.focus_dock.hide()
        self.focus_nav_btn = _FocusNavButton(self.wall)
        self.focus_nav_btn.set_menu_factory(self._build_focus_nav_menu)
        self.focus_nav_btn.set_save_callback(self._save_focus_positions)
        self.focus_nav_btn.hide()
        self._focus_zoom_scale = self.terminal.font_zoom()
        self._terminal_zoom_shortcuts: list[QShortcut] = []
        for sequence, step in (
            ("Ctrl+=", 0.1),
            ("Ctrl++", 0.1),
            ("Ctrl+Shift+=", 0.1),
            ("Ctrl+-", -0.1),
            ("Ctrl+_", -0.1),
            ("Ctrl+Shift+-", -0.1),
            ("Ctrl+0", 0.0),
        ):
            shortcut = QShortcut(QKeySequence(sequence), self)
            shortcut.setContext(Qt.ShortcutContext.WindowShortcut)
            shortcut.activated.connect(lambda delta=step: self._zoom_terminal(delta))
            self._terminal_zoom_shortcuts.append(shortcut)
        self._restore_focus_positions()

    def _restore_focus_positions(self) -> None:
        saved = self._ui_settings or {}
        pos = saved.get("focus_dock_pos")
        if isinstance(pos, (list, tuple)) and len(pos) == 2:
            try:
                self.focus_dock.move(int(pos[0]), int(pos[1]))
                self.focus_dock.user_positioned = True
            except Exception:
                pass
        pos = saved.get("focus_nav_pos")
        if isinstance(pos, (list, tuple)) and len(pos) == 2:
            try:
                self.focus_nav_btn.move(int(pos[0]), int(pos[1]))
                self.focus_nav_btn.user_positioned = True
            except Exception:
                pass

    def _save_focus_positions(self) -> None:
        try:
            dock = getattr(self, "focus_dock", None)
            nav = getattr(self, "focus_nav_btn", None)
            if dock is not None:
                self._ui_settings["focus_dock_collapsed"] = bool(dock.collapsed)
                self._ui_settings["focus_dock_pos"] = [int(dock.x()), int(dock.y())]
            if nav is not None:
                self._ui_settings["focus_nav_pos"] = [int(nav.x()), int(nav.y())]
            self._schedule_save()
        except Exception:
            pass

    def _build_focus_nav_menu(self, parent=None):
        menu = QMenu(parent or self)
        labels = (
            "◈   Dashboard", "▣   Session", ">_   Terminal", "▤   Files",
            "⋔   Git", "“   Chats", "◔   Quota", "⚙   Settings",
        )
        for index in range(min(len(PAGE_META), self.stack.count())):
            action = menu.addAction(labels[index] if index < len(labels) else PAGE_META[index][0])
            action.triggered.connect(lambda _checked=False, i=index: self._focus_goto(i))
        menu.addSeparator()
        exit_action = menu.addAction("⤡   Exit Fullscreen / Fill")
        exit_action.triggered.connect(lambda: self._toggle_focus(False))
        return menu

    def _focus_goto(self, index: int) -> None:
        self._goto(index)
        if hasattr(self, "focus_dock"):
            self.focus_dock.raise_()
        if hasattr(self, "focus_nav_btn"):
            self.focus_nav_btn.raise_()

    def _zoom_terminal(self, delta: float) -> None:
        if not hasattr(self, "terminal"):
            return
        if not self._focus_mode and self.stack.currentIndex() != TERMINAL_INDEX:
            return
        if abs(delta) < 1e-9:
            self.terminal.reset_zoom()
            zoom = 1.0
        else:
            zoom = self.terminal.zoom_by(delta)
        self._focus_zoom_scale = zoom
        self._toast(f"Terminal zoom {int(round(zoom * 100))}%  ·  Ctrl+0 resets", "info")

    def _place_focus_nav(self) -> None:
        button = getattr(self, "focus_nav_btn", None)
        if button is None:
            return
        if not getattr(button, "user_positioned", False):
            button.move(14, 14)
        button.clamp_to_parent()

    def _build_sidebar(self) -> QWidget:
        card = GlassCard()
        card.setFixedWidth(238)

        inner = QWidget()
        body = QVBoxLayout(inner)
        body.setContentsMargins(0, 0, 0, 0)
        body.setSpacing(8)
        scroll = QScrollArea()
        scroll.setWidgetResizable(True)
        scroll.setFrameShape(QFrame.Shape.NoFrame)
        scroll.setHorizontalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAlwaysOff)
        scroll.setVerticalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAlwaysOff)
        scroll.setWidget(inner)
        card.body.addWidget(scroll, 1)

        brand = QHBoxLayout()
        brand.setSpacing(12)
        logo_path = paths.WALLPAPER_DIR / "Cel Logo Circle.png"
        icon = QLabel()
        if logo_path.exists():
            icon.setPixmap(
                QIcon(str(logo_path)).pixmap(46, 46)
            )
        icon.setFixedSize(46, 46)
        brand.addWidget(icon)

        names = QVBoxLayout()
        names.setSpacing(0)
        title = QLabel("CelStudio")
        title.setObjectName("brand")
        subtitle = QLabel("KAGGLE  ·  KCOLAB")
        subtitle.setObjectName("brandSub")
        names.addWidget(title)
        names.addWidget(subtitle)
        brand.addLayout(names, 1)
        body.addLayout(brand)

        divider = QFrame()
        divider.setObjectName("divider")
        divider.setFixedHeight(1)
        body.addWidget(divider)

        self.nav_group = QButtonGroup(self)
        self.nav_group.setExclusive(True)
        self.nav_buttons: list[QPushButton] = []
        for index, (label, glyph) in enumerate(
            (
                ("Dashboard", "◈"),
                ("Session", "▣"),
                ("Terminal", ">_"),
                ("Files", "▤"),
                ("Git", "⋔"),
                ("Chats", "“"),
                ("Quota", "◔"),
                ("Settings", "⚙"),
            )
        ):
            button = QPushButton(f"{glyph}   {label}")
            button.setObjectName("nav")
            button.setCheckable(True)
            button.setCursor(Qt.PointingHandCursor)
            self.nav_group.addButton(button, index)
            self.nav_buttons.append(button)
            body.addWidget(button)
        self.nav_group.idClicked.connect(self._goto)
        self.nav_buttons[0].setChecked(True)

        self.drop = DropZone()
        self.drop.paths_dropped.connect(self._upload_paths)
        self.drop.browse_files.connect(self._pick_upload_files)
        self.drop.browse_folder.connect(self._pick_upload_folder)
        self.drop.paste_requested.connect(self._paste_clipboard)
        body.addWidget(self.drop)

        body.addStretch(1)

        account = QFrame()
        account.setObjectName("soft")
        account_layout = QVBoxLayout(account)
        account_layout.setContentsMargins(14, 10, 14, 10)
        account_layout.setSpacing(6)
        self.side_user = QLabel("Not signed in")
        self.side_user.setObjectName("sub")
        self.side_pill = StatusPill("NO LOGIN", "warn")
        account_layout.addWidget(self.side_user)
        account_layout.addWidget(self.side_pill, 0, Qt.AlignLeft)
        self.login_btn = QPushButton("Sign in to Kaggle")
        self.login_btn.setObjectName("ghost")
        self.login_btn.setCursor(Qt.PointingHandCursor)
        self.login_btn.clicked.connect(self._login)
        account_layout.addWidget(self.login_btn)
        body.addWidget(account)
        return card

    def _page_dashboard(self) -> QWidget:
        page = QWidget()
        outer = QVBoxLayout(page)
        outer.setContentsMargins(0, 0, 0, 0)
        outer.setSpacing(0)
        scroll = QScrollArea()
        scroll.setWidgetResizable(True)
        scroll.setFrameShape(QFrame.Shape.NoFrame)
        inner = QWidget()
        layout = QVBoxLayout(inner)
        layout.setContentsMargins(0, 0, 8, 0)
        layout.setSpacing(14)

        self.console = QPlainTextEdit()
        self.console.setObjectName("console")
        self.console.setReadOnly(True)
        self.console.setMaximumBlockCount(6000)
        self.console.setMinimumHeight(200)

        row = QHBoxLayout()
        row.setSpacing(14)

        left = QVBoxLayout()
        left.setSpacing(14)
        left.addWidget(self._launch_card())
        left.addWidget(self._console_card("Live console", self.console), 1)
        row.addLayout(left, 3)

        side = QVBoxLayout()
        side.setSpacing(14)
        side.addWidget(self._quota_card())
        side.addWidget(self._session_glance_card())
        side.addWidget(self._tips_card())
        side.addStretch(1)
        row.addLayout(side, 2)
        layout.addLayout(row)
        layout.addStretch(1)
        scroll.setWidget(inner)
        outer.addWidget(scroll)
        return page

    def _launch_card(self) -> QWidget:
        card = GlassCard()
        body = card.body

        head = QHBoxLayout()
        title = QLabel("Launch a Kaggle box")
        title.setObjectName("h2")
        head.addWidget(title)
        head.addStretch(1)
        head.addWidget(StatusPill("12 H CAP", "idle"))
        body.addLayout(head)

        caption = QLabel(
            "A private notebook runs Save & Run All, installs SSH + cloudflared, "
            "and stays alive until the timer ends."
        )
        caption.setObjectName("sub")
        caption.setWordWrap(True)
        body.addWidget(caption)

        label = QLabel("ACCELERATOR")
        label.setObjectName("caption")
        body.addWidget(label)

        row = QHBoxLayout()
        row.setSpacing(8)
        self.acc_group = QButtonGroup(self)
        self.acc_group.setExclusive(True)
        self.acc_buttons: list[QPushButton] = []
        for index, (_key, name, description) in enumerate(config.ACCELERATORS):
            button = QPushButton(name)
            button.setObjectName("segment")
            button.setCheckable(True)
            button.setCursor(Qt.PointingHandCursor)
            button.setToolTip(description)
            self.acc_group.addButton(button, index)
            self.acc_buttons.append(button)
            row.addWidget(button)
        self.acc_group.idClicked.connect(self._accelerator_clicked)
        body.addLayout(row)

        hours_head = QHBoxLayout()
        hours_label = QLabel("SESSION LENGTH")
        hours_label.setObjectName("caption")
        hours_head.addWidget(hours_label)
        hours_head.addStretch(1)
        self.hours_value = QLabel(f"{int(self.cfg.default_hours)} h")
        self.hours_value.setObjectName("sub")
        hours_head.addWidget(self.hours_value)
        body.addLayout(hours_head)

        self.hours_slider = QSlider(Qt.Horizontal)
        self.hours_slider.setRange(1, 12)
        self.hours_slider.setValue(int(self.cfg.default_hours))
        self.hours_slider.setCursor(Qt.PointingHandCursor)
        self.hours_slider.valueChanged.connect(self._hours_changed)
        body.addWidget(self.hours_slider)

        hint = QLabel(
            "12 h max and 30 h GPU/week. Quota only ticks while the box is alive; "
            "CPU-only sessions leave the GPU quota untouched."
        )
        hint.setObjectName("caption")
        hint.setWordWrap(True)
        body.addWidget(hint)

        self.stages = StageList()
        self.stages.setVisible(False)
        body.addWidget(self.stages)

        self.launch_btn = QPushButton("Launch on Kaggle")
        self.launch_btn.setObjectName("primary")
        self.launch_btn.setCursor(Qt.PointingHandCursor)
        self.launch_btn.setMinimumHeight(50)
        self.launch_btn.clicked.connect(self._launch_clicked)
        body.addWidget(self.launch_btn)

        self.login_hint = QLabel("Sign in to Kaggle first - one browser popup, then it is remembered.")
        self.login_hint.setObjectName("caption")
        self.login_hint.setWordWrap(True)
        body.addWidget(self.login_hint)
        return card

    def _quota_card(self) -> QWidget:
        card = GlassCard()
        body = card.body
        head = QHBoxLayout()
        title = QLabel("This week")
        title.setObjectName("h2")
        head.addWidget(title)
        head.addStretch(1)
        refresh = QPushButton("Sync")
        refresh.setObjectName("tiny")
        refresh.setCursor(Qt.PointingHandCursor)
        refresh.clicked.connect(self._refresh_quota)
        head.addWidget(refresh)
        body.addLayout(head)

        rings = QHBoxLayout()
        rings.setSpacing(6)
        gpu_col = QVBoxLayout()
        self.gpu_ring = QuotaRing()
        gpu_col.addWidget(self.gpu_ring, 0, Qt.AlignHCenter)
        gpu_label = QLabel("GPU")
        gpu_label.setObjectName("caption")
        gpu_label.setAlignment(Qt.AlignCenter)
        gpu_col.addWidget(gpu_label)
        rings.addLayout(gpu_col, 1)

        tpu_col = QVBoxLayout()
        self.tpu_ring = QuotaRing(theme.PINK, theme.AMBER)
        tpu_col.addWidget(self.tpu_ring, 0, Qt.AlignHCenter)
        tpu_label = QLabel("TPU")
        tpu_label.setObjectName("caption")
        tpu_label.setAlignment(Qt.AlignCenter)
        tpu_col.addWidget(tpu_label)
        rings.addLayout(tpu_col, 1)
        body.addLayout(rings)

        self.quota_note = QLabel("Sign in to read your weekly quota.")
        self.quota_note.setObjectName("caption")
        self.quota_note.setWordWrap(True)
        body.addWidget(self.quota_note)
        return card

    def _session_glance_card(self) -> QWidget:
        card = GlassCard()
        body = card.body

        head = QHBoxLayout()
        title = QLabel("Session")
        title.setObjectName("h2")
        head.addWidget(title)
        head.addStretch(1)
        self.dash_pill = StatusPill("NO BOX", "idle")
        head.addWidget(self.dash_pill)
        body.addLayout(head)

        self.dash_timer = QLabel("00:00:00")
        self.dash_timer.setObjectName("dashTimer")
        body.addWidget(self.dash_timer)

        self.dash_meta = QLabel("Launch a box to start the clock.")
        self.dash_meta.setObjectName("caption")
        self.dash_meta.setWordWrap(True)
        body.addWidget(self.dash_meta)

        row = QHBoxLayout()
        row.setSpacing(8)
        self.dash_open = QPushButton("Open terminal")
        self.dash_open.setObjectName("ghost")
        self.dash_open.setCursor(Qt.PointingHandCursor)
        self.dash_open.clicked.connect(self._connect)
        row.addWidget(self.dash_open, 1)
        self.dash_files = QPushButton("Files")
        self.dash_files.setObjectName("ghost")
        self.dash_files.setCursor(Qt.PointingHandCursor)
        self.dash_files.clicked.connect(lambda: self._goto(FILES_INDEX))
        row.addWidget(self.dash_files, 1)
        body.addLayout(row)
        return card

    def _tips_card(self) -> QWidget:
        card = GlassCard()
        body = card.body
        title = QLabel("Where the work happens")
        title.setObjectName("h2")
        body.addWidget(title)
        text = QLabel(
            "OpenCode runs on Kaggle, so the model traffic never crosses your link.\n\n"
            "• Close the lid - tmux keeps `oc` alive.\n"
            "• Come back - attach with one click.\n"
            "• F11 hides everything but OpenCode.\n"
            "• Files tab browses, edits and downloads anything on the box.\n"
            "• Drop files on /Uploads/ and the AI sees them instantly."
        )
        text.setObjectName("sub")
        text.setWordWrap(True)
        body.addWidget(text)
        return card

    def _console_card(self, title_text: str, console: QPlainTextEdit) -> QWidget:
        card = GlassCard()
        body = card.body
        head = QHBoxLayout()
        title = QLabel(title_text)
        title.setObjectName("h2")
        head.addWidget(title)
        head.addStretch(1)
        copy = QPushButton("Copy")
        copy.setObjectName("ghost")
        copy.setCursor(Qt.PointingHandCursor)
        copy.setToolTip("Copy the whole console text to the clipboard")
        copy.clicked.connect(lambda _checked=False, c=console: self._copy_console(c))
        head.addWidget(copy)
        clear = QPushButton("Clear")
        clear.setObjectName("ghost")
        clear.setCursor(Qt.PointingHandCursor)
        clear.clicked.connect(console.clear)
        head.addWidget(clear)
        body.addLayout(head)
        body.addWidget(console, 1)
        return card

    def _copy_console(self, console: QPlainTextEdit) -> None:
        text = console.toPlainText()
        if not text.strip():
            self._toast("Console is empty - nothing to copy.", "info")
            return
        QApplication.clipboard().setText(text)
        self._toast(f"Copied {len(text)} characters to the clipboard.", "info")

    def _page_session(self) -> QWidget:
        page = QWidget()
        outer = QVBoxLayout(page)
        outer.setContentsMargins(0, 0, 0, 0)
        outer.setSpacing(0)
        scroll = QScrollArea()
        scroll.setWidgetResizable(True)
        scroll.setFrameShape(QFrame.Shape.NoFrame)
        inner = QWidget()
        layout = QVBoxLayout(inner)
        layout.setContentsMargins(0, 0, 8, 0)
        layout.setSpacing(14)

        card = GlassCard()
        body = card.body
        head = QHBoxLayout()
        title = QLabel("Session")
        title.setObjectName("h2")
        head.addWidget(title)
        head.addStretch(1)
        self.session_pill = StatusPill("NO BOX", "idle")
        head.addWidget(self.session_pill)
        body.addLayout(head)

        self.host_label = QLabel("No box yet")
        self.host_label.setObjectName("mono")
        self.host_label.setWordWrap(True)
        body.addWidget(self.host_label)

        timer_row = QHBoxLayout()
        self.timer_label = QLabel("00:00:00")
        self.timer_label.setObjectName("bigTimer")
        timer_row.addWidget(self.timer_label)
        timer_text = QVBoxLayout()
        timer_text.setSpacing(1)
        timer_title = QLabel("until Kaggle stops the box")
        timer_title.setObjectName("sub")
        self.timer_caption = QLabel("Launch a box to start the clock.")
        self.timer_caption.setObjectName("caption")
        timer_text.addWidget(timer_title)
        timer_text.addWidget(self.timer_caption)
        timer_row.addLayout(timer_text, 1)
        body.addLayout(timer_row)

        grid = QGridLayout()
        grid.setHorizontalSpacing(26)
        grid.setVerticalSpacing(6)
        self.acc_value = QLabel("-")
        self.sid_value = QLabel("-")
        self.ver_value = QLabel("-")
        self.started_value = QLabel("-")
        for column, (label_text, value) in enumerate(
            (
                ("Accelerator", self.acc_value),
                ("Session id", self.sid_value),
                ("Version", self.ver_value),
                ("Started", self.started_value),
            )
        ):
            label = QLabel(label_text.upper())
            label.setObjectName("caption")
            value.setObjectName("mono")
            row = column // 2
            col = (column % 2) * 2
            grid.addWidget(label, row, col)
            grid.addWidget(value, row, col + 1)
        grid.setColumnStretch(1, 1)
        grid.setColumnStretch(3, 1)
        body.addLayout(grid)

        model_row = QHBoxLayout()
        model_label = QLabel("MODEL")
        model_label.setObjectName("caption")
        model_row.addWidget(model_label)
        self.model_combo = QComboBox()
        self.model_combo.setMinimumWidth(320)
        for item in opencode_sync.available_models():
            self.model_combo.addItem(item["label"], item["id"])
        current_model = self.cfg.model or opencode_sync.DEFAULT_MODEL
        index = self.model_combo.findData(current_model)
        if index < 0 and self.model_combo.count():
            index = 0
        self.model_combo.setCurrentIndex(max(0, index))
        self.model_combo.setToolTip(
            "Default model pushed to the box's opencode.json (applies to the next `oc` launch)"
        )
        self.model_combo.currentIndexChanged.connect(self._model_changed)
        model_row.addWidget(self.model_combo, 1)
        body.addLayout(model_row)

        cycle_row = QHBoxLayout()
        cycle_row.setSpacing(8)
        self.unlimited_box = ToggleSwitch("Auto-restart (unlimited)")
        self.unlimited_box.setToolTip(
            "CPU sessions have no weekly cap: stop early, save, and start a fresh "
            "12 h box automatically."
        )
        self.unlimited_box.toggled.connect(lambda _on: self._cycle_settings_changed())
        cycle_row.addWidget(self.unlimited_box)
        self.unlimited_lead = QSpinBox()
        self.unlimited_lead.setRange(5, 180)
        self.unlimited_lead.setSuffix(" min before")
        self.unlimited_lead.setFixedWidth(130)
        self.unlimited_lead.valueChanged.connect(lambda _v: self._cycle_settings_changed())
        cycle_row.addWidget(self.unlimited_lead)
        cycle_row.addStretch(1)
        body.addLayout(cycle_row)
        cycle_note = QLabel(
            "Saves /kaggle/working and OpenCode chats, stops the box, then starts a new "
            "one that restores them. CPU only - GPU hours are weekly-capped."
        )
        cycle_note.setObjectName("caption")
        cycle_note.setWordWrap(True)
        body.addWidget(cycle_note)

        buttons = QHBoxLayout()
        buttons.setSpacing(9)
        self.connect_btn = QPushButton("Open terminal")
        self.connect_btn.setObjectName("primary")
        self.connect_btn.setCursor(Qt.PointingHandCursor)
        self.connect_btn.clicked.connect(self._connect)
        buttons.addWidget(self.connect_btn, 2)

        self.copy_btn = QPushButton("Copy SSH")
        self.copy_btn.setObjectName("ghost")
        self.copy_btn.setCursor(Qt.PointingHandCursor)
        self.copy_btn.clicked.connect(self._copy_ssh)
        buttons.addWidget(self.copy_btn, 1)

        self.sync_btn = QPushButton("Sync keys")
        self.sync_btn.setObjectName("ghost")
        self.sync_btn.setCursor(Qt.PointingHandCursor)
        self.sync_btn.clicked.connect(self._sync_opencode)
        buttons.addWidget(self.sync_btn, 1)

        self.zen_box = ToggleSwitch("Don't sync Zen key")
        self.zen_box.setToolTip(
            "Keep your personal OpenCode Zen credential off the box - it uses "
            "its own free account instead."
        )
        self.zen_box.setChecked(bool(getattr(self.cfg, "skip_opencode_zen", True)))
        self.zen_box.toggled.connect(self._zen_changed)
        buttons.addWidget(self.zen_box)

        self.stop_btn = QPushButton("Stop box")
        self.stop_btn.setObjectName("danger")
        self.stop_btn.setCursor(Qt.PointingHandCursor)
        self.stop_btn.clicked.connect(self._stop)
        buttons.addWidget(self.stop_btn, 1)
        body.addLayout(buttons)

        checkpoint_row = QHBoxLayout()
        checkpoint_row.setSpacing(9)
        self.checkpoint_now_btn = QPushButton("Checkpoint now")
        self.checkpoint_now_btn.setObjectName("ghost")
        self.checkpoint_now_btn.setCursor(Qt.PointingHandCursor)
        self.checkpoint_now_btn.setToolTip(
            "Upload a box-side snapshot of files + chats right now "
            "(uses the box connection, zero metered traffic)."
        )
        self.checkpoint_now_btn.clicked.connect(self._checkpoint_now)
        checkpoint_row.addWidget(self.checkpoint_now_btn)
        checkpoint_hint = QLabel(
            "Snapshot files + chats to the private GitHub backup right now · 0 metered traffic"
        )
        checkpoint_hint.setObjectName("caption")
        checkpoint_hint.setWordWrap(True)
        checkpoint_row.addWidget(checkpoint_hint, 1)
        fps_label = QLabel("Terminal")
        fps_label.setObjectName("sub")
        checkpoint_row.addWidget(fps_label)
        self.terminal_fps_spin = QSpinBox()
        self.terminal_fps_spin.setRange(1, 30)
        self.terminal_fps_spin.setSuffix(" fps")
        self.terminal_fps_spin.setToolTip(
            "How many terminal frames per second KCT draws. Lower = far less data on a "
            "metered connection (1 fps is fine for reading; typing still responds instantly)."
        )
        self.terminal_fps_spin.valueChanged.connect(lambda _v: self._schedule_save())
        checkpoint_row.addWidget(self.terminal_fps_spin)
        self.checkpoint_browse_btn = QPushButton("Browse…")
        self.checkpoint_browse_btn.setObjectName("ghost")
        self.checkpoint_browse_btn.setCursor(Qt.PointingHandCursor)
        self.checkpoint_browse_btn.setToolTip(
            "Inspect the checkpoint manifest (files, sizes, generation) and restore a single file."
        )
        self.checkpoint_browse_btn.clicked.connect(self._checkpoint_browse)
        checkpoint_row.addWidget(self.checkpoint_browse_btn)
        body.addLayout(checkpoint_row)

        desktop_row = QHBoxLayout()
        desktop_row.setSpacing(8)
        desktop_label = QLabel("Cloud desktop")
        desktop_label.setObjectName("sub")
        desktop_row.addWidget(desktop_label)
        self.desktop_status = QLabel("Launch a box first · optional")
        self.desktop_status.setObjectName("caption")
        self.desktop_status.setToolTip(
            "Optional full Linux desktop inside the Kaggle box (noVNC over the SSH tunnel). "
            "Nothing is installed at boot - it only installs when you click the button."
        )
        self.desktop_status.setWordWrap(True)
        desktop_row.addWidget(self.desktop_status, 1)
        self.desktop_install_btn = QPushButton("Install & start")
        self.desktop_install_btn.setObjectName("ghost")
        self.desktop_install_btn.setCursor(Qt.PointingHandCursor)
        self.desktop_install_btn.setToolTip("Install a lightweight desktop on the box (first time ~250 MB, box-side) and start it.")
        self.desktop_install_btn.clicked.connect(self._desktop_install)
        desktop_row.addWidget(self.desktop_install_btn)
        self.desktop_open_btn = QPushButton("Open desktop")
        self.desktop_open_btn.setObjectName("ghost")
        self.desktop_open_btn.setCursor(Qt.PointingHandCursor)
        self.desktop_open_btn.setToolTip("Open noVNC in your browser through a private SSH port-forward (nothing public).")
        self.desktop_open_btn.clicked.connect(self._desktop_open)
        self.desktop_open_btn.setEnabled(False)
        desktop_row.addWidget(self.desktop_open_btn)
        self.desktop_stop_btn = QPushButton("Stop")
        self.desktop_stop_btn.setObjectName("ghost")
        self.desktop_stop_btn.setCursor(Qt.PointingHandCursor)
        self.desktop_stop_btn.clicked.connect(self._desktop_stop)
        self.desktop_stop_btn.setEnabled(False)
        desktop_row.addWidget(self.desktop_stop_btn)
        body.addLayout(desktop_row)

        self.session_note = QLabel(
            "The terminal opens a real PTY on Kaggle. Start `oc` there - it lives inside tmux, "
            "so closing the laptop only detaches; `oc` (or this button) attaches again."
        )
        self.session_note.setObjectName("caption")
        self.session_note.setWordWrap(True)
        body.addWidget(self.session_note)
        self.vitals = VitalsCard(runner=self._run, log=self._log)
        self.vitals.lost.connect(self._vitals_lost)
        top = QHBoxLayout()
        top.setSpacing(14)
        top.addWidget(card, 3)
        top.addWidget(self.vitals, 2)
        layout.addLayout(top)

        task_card = GlassCard()
        task_body = task_card.body
        task_head = QHBoxLayout()
        task_title = QLabel("Headless task")
        task_title.setObjectName("h2")
        task_head.addWidget(task_title)
        task_head.addStretch(1)
        task_head.addWidget(StatusPill("SURVIVES DISCONNECT", "ok"))
        task_body.addLayout(task_head)

        task_caption = QLabel(
            "Runs `opencode run \"…\"` inside tmux on the box. Close the laptop; "
            "the log keeps growing in /kaggle/working/.kcolab/tasks."
        )
        task_caption.setObjectName("sub")
        task_caption.setWordWrap(True)
        task_body.addWidget(task_caption)

        task_row = QHBoxLayout()
        task_row.setSpacing(9)
        self.task_input = QLineEdit()
        self.task_input.setPlaceholderText("e.g. refactor src/auth.py and run the tests")
        self.task_input.returnPressed.connect(self._run_task)
        task_row.addWidget(self.task_input, 1)
        self.task_btn = QPushButton("Run task")
        self.task_btn.setObjectName("primary")
        self.task_btn.setCursor(Qt.PointingHandCursor)
        self.task_btn.clicked.connect(self._run_task)
        task_row.addWidget(self.task_btn)
        task_body.addLayout(task_row)
        self.task_hint = QLabel("")
        self.task_hint.setObjectName("caption")
        self.task_hint.setWordWrap(True)
        task_body.addWidget(self.task_hint)
        layout.addWidget(task_card)

        self.session_console = QPlainTextEdit()
        self.session_console.setObjectName("console")
        self.session_console.setReadOnly(True)
        self.session_console.setMaximumBlockCount(6000)
        self.session_console.setMinimumHeight(210)
        layout.addWidget(self._console_card("Session console", self.session_console))
        layout.addStretch(1)
        scroll.setWidget(inner)
        outer.addWidget(scroll)
        return page

    def _page_terminal(self) -> QWidget:
        page = QWidget()
        layout = QVBoxLayout(page)
        layout.setContentsMargins(0, 0, 0, 0)
        layout.setSpacing(14)

        card = GlassCard()
        body = card.body
        self.term_card = card
        self._term_margins = (20, 18, 20, 18)

        self.term_chrome = QWidget()
        chrome = QVBoxLayout(self.term_chrome)
        chrome.setContentsMargins(0, 0, 0, 0)
        chrome.setSpacing(9)

        head = QHBoxLayout()
        title = QLabel("Terminal")
        title.setObjectName("h2")
        head.addWidget(title)
        head.addStretch(1)
        self.terminal_pill = StatusPill("DISCONNECTED", "idle")
        head.addWidget(self.terminal_pill)
        self.traffic_label = QLabel("SSH stream ↓ 0 B · ↑ 0 B")
        self.traffic_label.setObjectName("caption")
        self.traffic_label.setToolTip(self._traffic_tooltip())
        head.addWidget(self.traffic_label)
        chrome.addLayout(head)

        toolbar = QHBoxLayout()
        toolbar.setSpacing(9)
        self.attach_btn = QPushButton("Attach OpenCode")
        self.attach_btn.setObjectName("primary")
        self.attach_btn.setCursor(Qt.PointingHandCursor)
        self.attach_btn.clicked.connect(self._attach_oc)
        toolbar.addWidget(self.attach_btn, 2)

        self.new_viewer_btn = QPushButton("＋ Viewer")
        self.new_viewer_btn.setObjectName("ghost")
        self.new_viewer_btn.setCursor(Qt.PointingHandCursor)
        self.new_viewer_btn.setToolTip("Open another OpenCode terminal viewer in its own tab")
        self.new_viewer_btn.clicked.connect(self._attach_oc)
        toolbar.addWidget(self.new_viewer_btn, 1)

        self.pause_btn = QPushButton("⏸  Pause stream")
        self.pause_btn.setObjectName("ghost")
        self.pause_btn.setCursor(Qt.PointingHandCursor)
        self.pause_btn.setToolTip(
            "Detach the OpenCode stream while it keeps running in tmux on the box - "
            "zero TUI traffic while paused; Resume reattaches. "
            "An idle box-side watcher alerts on rate limits/errors."
        )
        self.pause_btn.setEnabled(False)
        self.pause_btn.clicked.connect(self._toggle_stream_pause)
        toolbar.addWidget(self.pause_btn, 1)

        self.shell_btn = QPushButton("Shell")
        self.shell_btn.setObjectName("ghost")
        self.shell_btn.setCursor(Qt.PointingHandCursor)
        self.shell_btn.clicked.connect(self._attach_shell)
        toolbar.addWidget(self.shell_btn, 1)

        self.disconnect_btn = QPushButton("Disconnect")
        self.disconnect_btn.setObjectName("ghost")
        self.disconnect_btn.setCursor(Qt.PointingHandCursor)
        self.disconnect_btn.clicked.connect(self._disconnect_terminal)
        toolbar.addWidget(self.disconnect_btn, 1)

        self.focus_btn = QPushButton("⛶  Fullscreen")
        self.focus_btn.setObjectName("ghost")
        self.focus_btn.setCursor(Qt.PointingHandCursor)
        self.focus_btn.setToolTip("Fullscreen, OpenCode only - F11")
        # clicked(bool) would land in force= and cancel the toggle; drop it.
        self.focus_btn.clicked.connect(lambda: self._toggle_focus())
        toolbar.addWidget(self.focus_btn, 1)

        self.fill_btn = QPushButton("⤢  Fill")
        self.fill_btn.setObjectName("ghost")
        self.fill_btn.setCursor(Qt.PointingHandCursor)
        self.fill_btn.setToolTip(
            "Fill the window (chrome hidden) without going fullscreen"
            " - Alt-Tab keeps working"
        )
        self.fill_btn.clicked.connect(lambda: self._toggle_focus(fullscreen=False))
        toolbar.addWidget(self.fill_btn, 1)

        self.term_stop_btn = QPushButton("Stop box")
        self.term_stop_btn.setObjectName("danger")
        self.term_stop_btn.setCursor(Qt.PointingHandCursor)
        self.term_stop_btn.clicked.connect(self._stop)
        toolbar.addWidget(self.term_stop_btn, 1)
        chrome.addLayout(toolbar)
        body.addWidget(self.term_chrome)

        self._terminal_views: list[TerminalWidget] = []
        self.terminal_tabs = QTabWidget(card)
        self.terminal_tabs.setTabsClosable(True)
        self.terminal_tabs.setDocumentMode(True)
        self.terminal_tabs.tabCloseRequested.connect(self._close_terminal_tab)
        self.terminal_tabs.currentChanged.connect(self._terminal_tab_changed)
        body.addWidget(self.terminal_tabs, 1)
        self.terminal = self._make_terminal_view("Terminal 1")
        self.terminal_tabs.addTab(self.terminal, "Terminal 1")
        self._terminal_views.append(self.terminal)

        self.terminal_hint = QLabel(
            "Real PTY on Kaggle · `oc` runs inside tmux, so closing the lid only detaches. "
            "Drag to select · Ctrl+Shift+C copies · Ctrl+V or Ctrl+Shift+V pastes · "
            "Ctrl+= / Ctrl+- zoom · Ctrl+0 resets zoom · F11 fullscreen. "
            "Rate limits/errors pop a desktop alert."
        )
        self.terminal_hint.setObjectName("caption")
        self.terminal_hint.setWordWrap(True)
        body.addWidget(self.terminal_hint)

        layout.addWidget(card, 1)
        return page

    def _wire_terminal_view(self, view: TerminalWidget) -> None:
        view.started.connect(self._terminal_started)
        view.finished.connect(self._terminal_finished)
        view.traffic.connect(self._update_traffic)
        view.paused_changed.connect(self._stream_paused_changed)
        view.image_paste.connect(self._terminal_image_paste)
        view.attention.connect(self._terminal_attention)

    def _make_terminal_view(self, title: str = "") -> TerminalWidget:
        view = TerminalWidget(self.terminal_tabs)
        self._wire_terminal_view(view)
        return view

    def _add_terminal_viewer(self, title: str = "") -> TerminalWidget:
        n = len(self._terminal_views) + 1
        label = title or f"Viewer {n}"
        view = self._make_terminal_view(label)
        self._terminal_views.append(view)
        index = self.terminal_tabs.addTab(view, label)
        self.terminal_tabs.setCurrentIndex(index)
        self.terminal = view
        return view

    def _terminal_tab_changed(self, index: int) -> None:
        view = self.terminal_tabs.widget(index) if hasattr(self, "terminal_tabs") else None
        if isinstance(view, TerminalWidget):
            self.terminal = view
            self._sync_terminal_chrome()

    def _close_terminal_tab(self, index: int) -> None:
        if not hasattr(self, "terminal_tabs"):
            return
        if self.terminal_tabs.count() <= 1:
            # keep one viewer tab alive; Disconnect stops it
            view = self.terminal_tabs.widget(0)
            if isinstance(view, TerminalWidget):
                view.stop()
            return
        view = self.terminal_tabs.widget(index)
        self.terminal_tabs.removeTab(index)
        if isinstance(view, TerminalWidget):
            view.stop()
            if view in self._terminal_views:
                self._terminal_views.remove(view)
            view.deleteLater()
        self._terminal_tab_changed(self.terminal_tabs.currentIndex())

    def _sync_terminal_chrome(self) -> None:
        if not hasattr(self, "terminal") or not hasattr(self, "terminal_pill"):
            return
        paused = self.terminal.is_paused()
        running = self.terminal.is_running()
        self.terminal_pill.set_state(
            "PAUSED" if paused else ("CONNECTED" if running else "DISCONNECTED"),
            "warn" if paused else ("ok" if running else "idle"),
        )
        for button in (getattr(self, "pause_btn", None), getattr(self, "fill_pause", None)):
            if button is not None:
                button.setText("▶  Resume stream" if paused else "⏸  Pause stream")
                button.setEnabled(running)
        if hasattr(self, "disconnect_btn"):
            self.disconnect_btn.setEnabled(running)
        if running and not paused:
            elapsed = max(1.0, time.time() - (self.terminal.started_at or time.time()))
            self._apply_traffic_text(self._traffic_text(self.terminal.rx_bytes, self.terminal.tx_bytes, elapsed))

    def _settings_files_signature(self):
        result = []
        for path in (paths.CONFIG_PATH, paths.SETTINGS_PATH):
            try:
                st = path.stat()
                result.append((str(path), st.st_mtime_ns, st.st_size))
            except OSError:
                result.append((str(path), 0, 0))
        return tuple(result)

    def _check_external_settings(self) -> None:
        """Pick up settings edited outside this window (files/terminal/scripts)."""
        if not getattr(self, "_save_ready", False):
            return
        current = self._settings_files_signature()
        if current == getattr(self, "_settings_sig", None):
            return
        try:
            fresh_cfg = config.load()
            ui_settings = config.load_settings()
            config.apply_settings(fresh_cfg, ui_settings)
            self.cfg = fresh_cfg
            self._ui_settings = ui_settings
            self._save_ready = False
            self._load_settings_ui()
            self._apply_theme()
            if hasattr(self, "wall"):
                self.wall.set_wallpaper(self.cfg.wallpaper or "")
            self._save_ready = True
            self._settings_sig = self._settings_files_signature()
            self._log("Reloaded externally edited settings.")
        except Exception as error:  # noqa: BLE001
            self._log(f"Could not reload external settings: {error}")

    # ------------------------------------------------------- cloud desktop

    def _desktop_alias(self) -> str:
        if not self.live:
            return ""
        return self.live.alias or self.cfg.ssh_alias

    def _desktop_refresh(self) -> None:
        alias = self._desktop_alias()
        if not hasattr(self, "desktop_status"):
            return
        if not alias:
            self.desktop_status.setText("Launch a box first · optional")
            self.desktop_install_btn.setEnabled(False)
            self.desktop_open_btn.setEnabled(False)
            self.desktop_stop_btn.setEnabled(False)
            return
        self.desktop_install_btn.setEnabled(False)
        self.desktop_status.setText("Checking the box desktop…")

        def job(signals: TaskSignals):
            return desktop_gui.status(alias)

        self._run(job, self._desktop_status_done, self._desktop_check_failed)

    def _desktop_check_failed(self, message: str) -> None:
        self.desktop_install_btn.setEnabled(True)
        self.desktop_status.setText("Desktop status unavailable")
        self._log(f"Cloud desktop check failed: {message[:140]}")

    def _desktop_status_done(self, info) -> None:
        info = info if isinstance(info, dict) else {}
        self._desktop_info = info
        installed = bool(info.get("installed"))
        running = bool(info.get("running"))
        if running:
            text = "Running · noVNC ready"
        elif installed:
            text = "Installed · start it when you want"
        else:
            text = "Not installed · installs only when you ask"
        self.desktop_status.setText(text)
        self.desktop_install_btn.setText("Restart" if running else ("Start" if installed else "Install & start"))
        self.desktop_install_btn.setEnabled(True)
        self.desktop_open_btn.setEnabled(running)
        self.desktop_stop_btn.setEnabled(installed or running)

    def _desktop_install(self) -> None:
        alias = self._desktop_alias()
        if not alias:
            self._toast("Launch a box first - the desktop lives on the box.", "warn")
            return
        info = self._desktop_info or {}
        if not info.get("installed"):
            answer = QMessageBox.question(
                self,
                "Install the optional cloud desktop?",
                "This installs a small Linux desktop on the Kaggle box ONLY when you ask - "
                "nothing is added at boot, so box startup stays fast.\n\n"
                "• Xvfb + openbox + xterm + file manager + panel\n"
                "• x11vnc + noVNC web viewer (private, through your SSH tunnel)\n\n"
                "First install is ~250 MB on the BOX (its internet, not your metered laptop link) "
                "and can take a few minutes.\n\nInstall and start it now?",
                QMessageBox.StandardButton.Yes | QMessageBox.StandardButton.No,
                QMessageBox.StandardButton.Yes,
            )
            if answer != QMessageBox.StandardButton.Yes:
                return
        self.desktop_install_btn.setEnabled(False)
        self.desktop_status.setText("Working on the box… watch the log")
        self._log("Cloud desktop: preparing on the box…")

        def job(signals: TaskSignals):
            ok = desktop_gui.install(alias, signals.log.emit) if not info.get("installed") else True
            if ok:
                desktop_gui.start(alias, signals.log.emit)
            return desktop_gui.status(alias)

        self._run(job, self._desktop_started, self._desktop_failed)

    def _desktop_started(self, info) -> None:
        self._desktop_status_done(info)
        if isinstance(info, dict) and info.get("running"):
            self._toast("Cloud desktop is ready 🎀", "ok")
            self._log("Cloud desktop is running - opening noVNC.")
            self._desktop_open()
        else:
            self._toast("Desktop installed but not running yet - check the log.", "warn")

    def _desktop_failed(self, message: str) -> None:
        self.desktop_install_btn.setEnabled(True)
        self.desktop_status.setText("Desktop setup failed")
        self._toast(f"Cloud desktop failed: {message[:120]}", "error")
        self._log(f"Cloud desktop failed: {message[:300]}")

    def _desktop_open(self) -> None:
        alias = self._desktop_alias()
        if not alias:
            return
        if self._desktop_forward is None or self._desktop_forward.state() != QProcess.ProcessState.Running:
            self._desktop_forward = QProcess(self)
            self._desktop_forward.setProgram("ssh")
            self._desktop_forward.setArguments([
                "-N", "-o", "BatchMode=yes", "-o", "ServerAliveInterval=20",
                "-o", "ServerAliveCountMax=3",
                "-L", f"{desktop_gui.LOCAL_PORT}:127.0.0.1:{desktop_gui.WEB_PORT}",
                alias,
            ])
            self._desktop_forward.start()
            self._log(
                f"SSH port-forward for the cloud desktop: "
                f"127.0.0.1:{desktop_gui.LOCAL_PORT} → box {desktop_gui.WEB_PORT}"
            )
        QTimer.singleShot(
            900,
            lambda: QDesktopServices.openUrl(QUrl(
                f"http://127.0.0.1:{desktop_gui.LOCAL_PORT}/vnc.html?autoconnect=1&resize=scale"
            )),
        )

    def _desktop_forward_stop(self) -> None:
        proc = self._desktop_forward
        self._desktop_forward = None
        if proc is None:
            return
        try:
            proc.terminate()
            proc.waitForFinished(1500)
        except Exception:
            pass

    def _desktop_stop(self) -> None:
        alias = self._desktop_alias()
        if not alias:
            return
        self._desktop_forward_stop()
        self.desktop_stop_btn.setEnabled(False)

        def job(signals: TaskSignals):
            desktop_gui.stop(alias, signals.log.emit)
            return desktop_gui.status(alias)

        self._run(job, self._desktop_status_done, lambda m: self._toast(f"Desktop stop failed: {m[:100]}", "error"))

    def _page_quota(self) -> QWidget:
        page = QWidget()
        layout = QVBoxLayout(page)
        layout.setContentsMargins(0, 0, 0, 0)
        layout.setSpacing(14)

        card = GlassCard()
        body = card.body
        head = QHBoxLayout()
        title = QLabel("Weekly accelerator quota")
        title.setObjectName("h2")
        head.addWidget(title)
        head.addStretch(1)
        refresh = QPushButton("Refresh")
        refresh.setObjectName("ghost")
        refresh.setCursor(Qt.PointingHandCursor)
        refresh.clicked.connect(self._refresh_quota)
        head.addWidget(refresh)
        body.addLayout(head)

        rings = QHBoxLayout()
        rings.setSpacing(30)
        for attr, accent, accent2, name in (
            ("big_gpu", theme.ACCENT, theme.ACCENT2, "GPU"),
            ("big_tpu", theme.PINK, theme.AMBER, "TPU"),
        ):
            column = QVBoxLayout()
            ring = QuotaRing(accent, accent2)
            ring.setFixedSize(232, 232)
            setattr(self, attr, ring)
            column.addWidget(ring, 0, Qt.AlignHCenter)
            label = QLabel(name)
            label.setObjectName("sub")
            label.setAlignment(Qt.AlignCenter)
            column.addWidget(label)
            rings.addLayout(column, 1)
        body.addLayout(rings)

        self.quota_details = QLabel("Sign in to read your quota.")
        self.quota_details.setObjectName("caption")
        self.quota_details.setWordWrap(True)
        body.addWidget(self.quota_details)

        self.raw_toggle = QPushButton("Show raw JSON")
        self.raw_toggle.setObjectName("ghost")
        self.raw_toggle.setCursor(Qt.PointingHandCursor)
        self.raw_toggle.clicked.connect(self._toggle_raw)
        body.addWidget(self.raw_toggle, 0, Qt.AlignLeft)

        self.raw_quota = QPlainTextEdit()
        self.raw_quota.setObjectName("console")
        self.raw_quota.setReadOnly(True)
        self.raw_quota.setVisible(False)
        self.raw_quota.setMinimumHeight(240)
        body.addWidget(self.raw_quota)

        note = QLabel(
            "Quota is per Kaggle account and resets every Saturday at 00:00 UTC. "
            "Dual T4 still deducts one hour per hour. A TPU session caps at 9 h."
        )
        note.setObjectName("caption")
        note.setWordWrap(True)
        body.addWidget(note)
        body.addStretch(1)
        layout.addWidget(card, 1)
        return page

    def _page_settings(self) -> QWidget:
        page = QWidget()
        outer = QVBoxLayout(page)
        outer.setContentsMargins(0, 0, 0, 0)
        outer.setSpacing(12)

        scroll = QScrollArea()
        scroll.setWidgetResizable(True)
        inner = QWidget()
        form = QVBoxLayout(inner)
        form.setContentsMargins(0, 0, 10, 0)
        form.setSpacing(14)

        appearance = GlassCard()
        body = appearance.body
        title = QLabel("Appearance")
        title.setObjectName("h2")
        body.addWidget(title)

        wallpaper_row = QHBoxLayout()
        wallpaper_label = QLabel("Wallpaper")
        wallpaper_label.setObjectName("sub")
        wallpaper_row.addWidget(wallpaper_label, 1)
        self.wall_combo = QComboBox()
        self.wall_combo.setMinimumWidth(280)
        self.wall_combo.currentIndexChanged.connect(self._preview_wallpaper)
        wallpaper_row.addWidget(self.wall_combo, 2)
        body.addLayout(wallpaper_row)

        body.addLayout(self._slider_row("Dark veil", 20, 95, int(self.cfg.overlay * 100), "_overlay_slider", "_overlay_value"))
        body.addLayout(self._slider_row("Glass opacity", 20, 92, int(self.cfg.glass * 100), "_glass_slider", "_glass_value"))
        form.addWidget(appearance)

        defaults = GlassCard()
        body = defaults.body
        title = QLabel("Compute defaults")
        title.setObjectName("h2")
        body.addWidget(title)

        acc_row = QHBoxLayout()
        acc_label = QLabel("Default accelerator")
        acc_label.setObjectName("sub")
        acc_row.addWidget(acc_label, 1)
        self.default_acc_combo = QComboBox()
        for key, name, _description in config.ACCELERATORS:
            self.default_acc_combo.addItem(name, key)
        acc_row.addWidget(self.default_acc_combo, 2)
        body.addLayout(acc_row)

        body.addLayout(self._slider_row("Default session hours", 1, 12, int(self.cfg.default_hours), "_hours_slider", "_hours_value"))

        schedule_row = QHBoxLayout()
        self.auto_box = ToggleSwitch("Auto-launch a box")
        self.auto_box.toggled.connect(lambda _on: self._schedule_save())
        schedule_row.addWidget(self.auto_box)
        self.auto_time = QTimeEdit()
        self.auto_time.setDisplayFormat("HH:mm")
        self.auto_time.timeChanged.connect(lambda _time: self._schedule_save())
        schedule_row.addWidget(self.auto_time)
        schedule_row.addStretch(1)
        body.addLayout(schedule_row)
        schedule_note = QLabel(
            "Every day while CelStudio is open, using the accelerator and hours above."
        )
        schedule_note.setObjectName("caption")
        schedule_note.setWordWrap(True)
        body.addWidget(schedule_note)

        chain_row = QHBoxLayout()
        self.chain_box = ToggleSwitch("Cloud chain (survive shutdown)")
        self.chain_box.setToolTip(
            "Box-side chain ships in the next build and needs one live box to validate."
        )
        self.chain_box.setEnabled(False)
        self.chain_box.toggled.connect(lambda _on: self._schedule_save())
        chain_row.addWidget(self.chain_box)
        self.chain_max = QSpinBox()
        self.chain_max.setRange(0, 20)
        self.chain_max.setSuffix(" cycles")
        self.chain_max.setSpecialValueText("unlimited")
        self.chain_max.setFixedWidth(120)
        self.chain_max.valueChanged.connect(lambda _v: self._schedule_save())
        chain_row.addWidget(self.chain_max)
        chain_row.addStretch(1)
        body.addLayout(chain_row)
        chain_note = QLabel(
            "Next build: the box uploads state, starts its own next version and runs "
            "with your PC off. Staged here so the wiring is ready - currently disabled."
        )
        chain_note.setObjectName("caption")
        chain_note.setWordWrap(True)
        body.addWidget(chain_note)
        form.addWidget(defaults)

        connection = GlassCard()
        body = connection.body
        title = QLabel("Connection")
        title.setObjectName("h2")
        body.addWidget(title)

        notebook_row = QHBoxLayout()
        notebook_label = QLabel("Notebook (owner/slug)")
        notebook_label.setObjectName("sub")
        notebook_row.addWidget(notebook_label, 1)
        self.notebook_edit = QLineEdit(self.cfg.notebook)
        self.notebook_edit.setPlaceholderText("leave empty to create one automatically")
        notebook_row.addWidget(self.notebook_edit, 2)
        body.addLayout(notebook_row)

        repo_row = QHBoxLayout()
        repo_label = QLabel("Checkpoint repo (owner/repo)")
        repo_label.setObjectName("sub")
        repo_row.addWidget(repo_label, 1)
        self.checkpoint_repo_edit = QLineEdit(getattr(self.cfg, "checkpoint_repo", "") or "")
        self.checkpoint_repo_edit.setPlaceholderText("empty = auto-detect from your GitHub login")
        repo_row.addWidget(self.checkpoint_repo_edit, 2)
        body.addLayout(repo_row)

        alias_row = QHBoxLayout()
        alias_label = QLabel("SSH alias")
        alias_label.setObjectName("sub")
        alias_row.addWidget(alias_label, 1)
        self.alias_edit = QLineEdit(self.cfg.ssh_alias)
        alias_row.addWidget(self.alias_edit, 2)
        body.addLayout(alias_row)

        tools_row = QHBoxLayout()
        tools_row.setSpacing(14)
        self.install_oc_box = ToggleSwitch("Install OpenCode")
        self.install_oc_box.setToolTip("Install OpenCode V2 on the box during boot.")
        self.install_oc_box.toggled.connect(lambda _on: self._schedule_save())
        tools_row.addWidget(self.install_oc_box)
        self.autostart_box = ToggleSwitch("Auto-start OpenCode")
        self.autostart_box.setToolTip("Start `oc` inside tmux as soon as the box is restored.")
        self.autostart_box.toggled.connect(lambda _on: self._schedule_save())
        tools_row.addWidget(self.autostart_box)
        self.browser_box = ToggleSwitch("Browser tools")
        self.browser_box.setToolTip("Install Playwright + Chromium + Xvfb on the box in the background.")
        self.browser_box.toggled.connect(lambda _on: self._schedule_save())
        tools_row.addWidget(self.browser_box)
        self.cpu_lane_box = ToggleSwitch("CPU interactive lane")
        self.cpu_lane_box.setToolTip(
            "Fast lane: drive the Kaggle editor for a CPU interactive session "
            "(~1 min, no GPU hours). Untick to wait in the GPU batch queue."
        )
        self.cpu_lane_box.toggled.connect(lambda _on: self._schedule_save())
        tools_row.addWidget(self.cpu_lane_box)
        tools_row.addStretch(1)
        body.addLayout(tools_row)

        checkpoint_row = QHBoxLayout()
        checkpoint_row.setSpacing(10)
        checkpoint_label = QLabel("Checkpoint every")
        checkpoint_label.setObjectName("sub")
        checkpoint_row.addWidget(checkpoint_label)
        self.checkpoint_spin = QSpinBox()
        self.checkpoint_spin.setRange(0, 180)
        self.checkpoint_spin.setSingleStep(5)
        self.checkpoint_spin.setSuffix(" min")
        self.checkpoint_spin.setToolTip(
            "Box-side snapshot of /kaggle/working to the private GitHub backup while "
            "enabled (at least every 10 min, 0 metered traffic). 0 turns checkpoints off."
        )
        self.checkpoint_spin.valueChanged.connect(lambda _v: self._schedule_save())
        checkpoint_row.addWidget(self.checkpoint_spin)
        checkpoint_hint = QLabel("Box-side snapshot · 0 metered traffic")
        checkpoint_hint.setObjectName("caption")
        checkpoint_hint.setToolTip(
            "The box uploads files + chats to the private GitHub backup while "
            "running (at least every 10 min; 0 = off)."
        )
        checkpoint_row.addWidget(checkpoint_hint, 1)
        body.addLayout(checkpoint_row)

        tunnel_row = QHBoxLayout()
        tunnel_label = QLabel("Tunnel")
        tunnel_label.setObjectName("sub")
        tunnel_row.addWidget(tunnel_label)
        self.tunnel_cloud_btn = QPushButton("Cloudflare")
        self.tunnel_cloud_btn.setObjectName("segment")
        self.tunnel_cloud_btn.setCheckable(True)
        self.tunnel_cloud_btn.setCursor(Qt.PointingHandCursor)
        self.tunnel_cloud_btn.setToolTip(
            "Cloudflare Quick Tunnel first - automatically falls back to Tailscale "
            "if Cloudflare cannot carry SSH."
        )
        self.tunnel_tail_btn = QPushButton("Tailscale")
        self.tunnel_tail_btn.setObjectName("segment")
        self.tunnel_tail_btn.setCheckable(True)
        self.tunnel_tail_btn.setCursor(Qt.PointingHandCursor)
        self.tunnel_tail_btn.setToolTip(
            "Private Tailscale tailnet first (userspace, no admin) - falls back to "
            "Cloudflare if Tailscale is not signed in or unavailable."
        )
        self.tunnel_group = QButtonGroup(self)
        self.tunnel_group.setExclusive(True)
        self.tunnel_group.addButton(self.tunnel_cloud_btn)
        self.tunnel_group.addButton(self.tunnel_tail_btn)
        self.tunnel_cloud_btn.clicked.connect(lambda _checked=False: self._schedule_save())
        self.tunnel_tail_btn.clicked.connect(lambda _checked=False: self._schedule_save())
        tunnel_row.addWidget(self.tunnel_cloud_btn)
        tunnel_row.addWidget(self.tunnel_tail_btn)
        tunnel_note = QLabel("Cloudflare needs no account · Tailscale is private + survives throttling")
        tunnel_note.setObjectName("caption")
        tunnel_row.addWidget(tunnel_note, 1)
        body.addLayout(tunnel_row)

        self.cf_status = QLabel("cloudflared: checking…")
        self.cf_status.setObjectName("caption")
        self.cf_status.setWordWrap(True)
        self.ts_status = QLabel("Tailscale: checking…")
        self.ts_status.setObjectName("caption")
        self.ts_status.setWordWrap(True)
        self.key_status = QLabel("SSH key: checking…")
        self.key_status.setObjectName("caption")
        self.key_status.setWordWrap(True)
        body.addWidget(self.cf_status)
        body.addWidget(self.ts_status)
        body.addWidget(self.key_status)

        button_row = QHBoxLayout()
        install = QPushButton("Install cloudflared")
        install.setObjectName("ghost")
        install.setCursor(Qt.PointingHandCursor)
        install.clicked.connect(self._install_cloudflared)
        button_row.addWidget(install)
        self.ts_signin_btn = QPushButton("Sign in to Tailscale")
        self.ts_signin_btn.setObjectName("ghost")
        self.ts_signin_btn.setCursor(Qt.PointingHandCursor)
        self.ts_signin_btn.setToolTip(
            "Downloads userspace Tailscale (~42 MB, resumable one time), starts it "
            "without admin rights, and opens the sign-in page in a new browser tab."
        )
        self.ts_signin_btn.clicked.connect(self._tailscale_signin)
        button_row.addWidget(self.ts_signin_btn)
        self.ts_key_btn = QPushButton("Set auto-auth key")
        self.ts_key_btn.setObjectName("ghost")
        self.ts_key_btn.setCursor(Qt.PointingHandCursor)
        self.ts_key_btn.setToolTip(
            "Save one Reusable + Ephemeral Tailscale auth key so future Kaggle boxes "
            "connect silently without browser login popups (mode 0600)."
        )
        self.ts_key_btn.clicked.connect(self._configure_tailscale_key)
        button_row.addWidget(self.ts_key_btn)
        doctor = QPushButton("Run doctor")
        doctor.setObjectName("ghost")
        doctor.setCursor(Qt.PointingHandCursor)
        doctor.clicked.connect(self._doctor)
        button_row.addWidget(doctor)
        button_row.addStretch(1)
        body.addLayout(button_row)
        form.addWidget(connection)

        account = GlassCard()
        body = account.body
        title = QLabel("Kaggle account")
        title.setObjectName("h2")
        body.addWidget(title)
        account_row = QHBoxLayout()
        self.settings_user = QLabel("Not signed in")
        self.settings_user.setObjectName("sub")
        account_row.addWidget(self.settings_user, 1)
        self.settings_login_btn = QPushButton("Sign in")
        self.settings_login_btn.setObjectName("ghost")
        self.settings_login_btn.setCursor(Qt.PointingHandCursor)
        self.settings_login_btn.clicked.connect(self._login)
        account_row.addWidget(self.settings_login_btn)
        body.addLayout(account_row)
        account_note = QLabel(
            "Uses Kaggle's official OAuth flow (`kaggle auth login`). The refresh token is kept "
            "locally at ~/.config/kcolab/creds, mode 0600. Nothing is sent to Kaggle except the tunnel's SSH public key."
        )
        account_note.setObjectName("caption")
        account_note.setWordWrap(True)
        body.addWidget(account_note)
        form.addWidget(account)

        rules = GlassCard(soft=True)
        body = rules.body
        title = QLabel("Know the rules")
        title.setObjectName("h2")
        body.addWidget(title)
        warning = QLabel(
            "Kaggle allows personal, non-commercial ML use and prohibits server farming, proxies, "
            "crypto mining and activity unrelated to ML. SSH tunnelling sits in a tolerated gray area, "
            "but accounts have been banned for abusing it. Keep this box private, keep a key on SSH, "
            "and do not run public services from it."
        )
        warning.setObjectName("caption")
        warning.setWordWrap(True)
        body.addWidget(warning)
        form.addWidget(rules)

        form.addStretch(1)
        scroll.setWidget(inner)
        outer.addWidget(scroll, 1)

        actions = QHBoxLayout()
        save = QPushButton("Save settings")
        save.setObjectName("primary")
        save.setCursor(Qt.PointingHandCursor)
        save.clicked.connect(self._save_settings)
        actions.addWidget(save, 2)
        folder = QPushButton("Open config folder")
        folder.setObjectName("ghost")
        folder.setCursor(Qt.PointingHandCursor)
        folder.clicked.connect(
            lambda: QDesktopServices.openUrl(QUrl.fromLocalFile(str(paths.CONFIG_DIR)))
        )
        actions.addWidget(folder, 1)
        outer.addLayout(actions)
        return page

    def _slider_row(
        self,
        title: str,
        minimum: int,
        maximum: int,
        value: int,
        slider_attr: str,
        value_attr: str,
    ) -> QHBoxLayout:
        row = QHBoxLayout()
        label = QLabel(title)
        label.setObjectName("sub")
        row.addWidget(label, 1)
        slider = QSlider(Qt.Horizontal)
        slider.setRange(minimum, maximum)
        slider.setValue(value)
        slider.setCursor(Qt.PointingHandCursor)
        setattr(self, slider_attr, slider)
        value_label = QLabel(f"{value}")
        value_label.setObjectName("caption")
        value_label.setFixedWidth(46)
        value_label.setAlignment(Qt.AlignRight | Qt.AlignVCenter)
        setattr(self, value_attr, value_label)
        row.addWidget(slider, 2)
        row.addWidget(value_label)
        return row

    # ------------------------------------------------------------------ theme

    def _apply_theme(self) -> None:
        self.setStyleSheet(theme.build_qss(self.cfg.glass))
        if hasattr(self, "wall"):
            self.wall.set_overlay(self.cfg.overlay)

    def _load_settings_ui(self) -> None:
        self.wall_combo.clear()
        self.wall_combo.addItem("None - solid dark", "")
        for path in sorted(paths.WALLPAPER_DIR.glob("CelWeave*")):
            if path.suffix.lower() in {".png", ".jpg", ".jpeg", ".webp"}:
                self.wall_combo.addItem(path.stem, str(path))
        index = self.wall_combo.findData(self.cfg.wallpaper)
        self.wall_combo.setCurrentIndex(max(0, index))

        self._overlay_slider.setValue(int(self.cfg.overlay * 100))
        self._overlay_value.setText(f"{int(self.cfg.overlay * 100)}%")
        self._overlay_slider.valueChanged.connect(self._preview_overlay)

        self._glass_slider.setValue(int(self.cfg.glass * 100))
        self._glass_value.setText(f"{int(self.cfg.glass * 100)}%")
        self._glass_slider.valueChanged.connect(self._preview_glass)

        self._hours_slider.setValue(int(self.cfg.default_hours))
        self._hours_value.setText(f"{int(self.cfg.default_hours)} h")
        self._hours_slider.valueChanged.connect(self._settings_hours_changed)

        acc_index = self.default_acc_combo.findData(self.cfg.default_accelerator)
        self.default_acc_combo.setCurrentIndex(max(0, acc_index))
        self.default_acc_combo.currentIndexChanged.connect(self._acc_default_changed)
        self._select_accelerator(self.cfg.default_accelerator)

        self.notebook_edit.setText(self.cfg.notebook)
        self.alias_edit.setText(self.cfg.ssh_alias)
        self.notebook_edit.textChanged.connect(lambda _t: self._schedule_save())
        if hasattr(self, "checkpoint_repo_edit"):
            self.checkpoint_repo_edit.setText(getattr(self.cfg, "checkpoint_repo", "") or "")
            self.checkpoint_repo_edit.textChanged.connect(lambda _t: self._schedule_save())
        self.alias_edit.textChanged.connect(lambda _t: self._schedule_save())
        if hasattr(self, "unlimited_box"):
            self.unlimited_box.blockSignals(True)
            self.unlimited_lead.blockSignals(True)
            self.unlimited_lead.setValue(int(self.cfg.unlimited_lead or 60))
            self.unlimited_box.setChecked(bool(self.cfg.unlimited))
            self.unlimited_box.blockSignals(False)
            self.unlimited_lead.blockSignals(False)
        if hasattr(self, "chain_box"):
            self.chain_box.blockSignals(True)
            self.chain_max.blockSignals(True)
            cycles = self.cfg.cloud_chain_max
            self.chain_max.setValue(int(3 if cycles is None else cycles))
            self.chain_box.setChecked(bool(self.cfg.cloud_chain))
            self.chain_box.blockSignals(False)
            self.chain_max.blockSignals(False)
        if hasattr(self, "auto_box"):
            self.auto_box.setChecked(bool(self.cfg.auto_launch))
            stamp = QTime.fromString(self.cfg.auto_launch_at or "09:00", "HH:mm")
            self.auto_time.setTime(stamp if stamp.isValid() else QTime(9, 0))
        if hasattr(self, "zen_box"):
            self.zen_box.blockSignals(True)
            self.zen_box.setChecked(bool(self.cfg.skip_opencode_zen))
            self.zen_box.blockSignals(False)
        for attr, value in (
            ("install_oc_box", self.cfg.install_opencode),
            ("autostart_box", self.cfg.autostart_opencode),
            ("browser_box", self.cfg.browser_tools),
            ("cpu_lane_box", self.cfg.cpu_lane),
        ):
            box = getattr(self, attr, None)
            if box is not None:
                box.blockSignals(True)
                box.setChecked(bool(value))
                box.blockSignals(False)
        if hasattr(self, "checkpoint_spin"):
            self.checkpoint_spin.blockSignals(True)
            self.checkpoint_spin.setValue(int(self.cfg.checkpoint_minutes or 0))
            self.checkpoint_spin.blockSignals(False)
        if hasattr(self, "terminal_fps_spin"):
            self.terminal_fps_spin.blockSignals(True)
            self.terminal_fps_spin.setValue(int(getattr(self.cfg, "terminal_fps", 12) or 12))
            self.terminal_fps_spin.blockSignals(False)
        if hasattr(self, "tunnel_cloud_btn") and hasattr(self, "tunnel_tail_btn"):
            chosen = config.normalize_tunnel(self.cfg.tunnel)
            self.tunnel_cloud_btn.blockSignals(True)
            self.tunnel_tail_btn.blockSignals(True)
            self.tunnel_cloud_btn.setChecked(chosen == "cloudflare")
            self.tunnel_tail_btn.setChecked(chosen == "tailscale")
            self.tunnel_cloud_btn.blockSignals(False)
            self.tunnel_tail_btn.blockSignals(False)
        if hasattr(self, "model_combo"):
            target = self.cfg.model or opencode_sync.DEFAULT_MODEL
            index = self.model_combo.findData(target)
            if index >= 0:
                self.model_combo.blockSignals(True)
                self.model_combo.setCurrentIndex(index)
                self.model_combo.blockSignals(False)
        last_paths = self._ui_settings.get("last_paths") or {}
        if isinstance(last_paths, dict):
            for key, page in (
                ("files", getattr(self, "files_page", None)),
                ("git", getattr(self, "git_page", None)),
                ("chats", getattr(self, "chats_page", None)),
            ):
                if page is not None:
                    page.restore_state(last_paths.get(key))
        self._update_connection_status()
        self._save_ready = True

    # ------------------------------------------------------------------ saving

    def _hours_changed(self, value: int) -> None:
        """Launch-card slider: drives the default, the settings slider and disk."""
        self.hours_value.setText(f"{value} h")
        self.cfg.default_hours = float(value)
        if hasattr(self, "_hours_slider") and self._hours_slider.value() != value:
            self._hours_slider.blockSignals(True)
            self._hours_slider.setValue(value)
            self._hours_slider.blockSignals(False)
            self._hours_value.setText(f"{value} h")
        self._schedule_save()

    def _settings_hours_changed(self, value: int) -> None:
        self._hours_value.setText(f"{value} h")
        if hasattr(self, "hours_slider") and self.hours_slider.value() != value:
            self.hours_slider.setValue(value)
        else:
            self.cfg.default_hours = float(value)
            self._schedule_save()

    def _acc_default_changed(self, _index: int) -> None:
        data = self.default_acc_combo.currentData()
        key = "NvidiaTeslaT4" if data is None else str(data)
        self.cfg.default_accelerator = key
        self._select_accelerator(key)
        self._schedule_save()

    def _schedule_save(self) -> None:
        """Debounced persistence - every tweak survives a restart."""
        if not getattr(self, "_save_ready", False):
            return
        self._save_timer.start(650)

    def _sync_cfg_from_ui(self) -> None:
        """Copy every visible control into ``self.cfg`` (invalid text is ignored)."""
        self.cfg.wallpaper = self.wall_combo.currentData() or ""
        self.cfg.overlay = self._overlay_slider.value() / 100
        self.cfg.glass = self._glass_slider.value() / 100
        data = self.default_acc_combo.currentData()
        if data is not None:
            self.cfg.default_accelerator = str(data)
        self.cfg.default_hours = float(self.hours_slider.value())
        if hasattr(self, "model_combo"):
            model = self.model_combo.currentData()
            if model is not None:
                self.cfg.model = str(model)
        if hasattr(self, "zen_box"):
            self.cfg.skip_opencode_zen = self.zen_box.isChecked()
        if hasattr(self, "auto_box"):
            self.cfg.auto_launch = self.auto_box.isChecked()
            self.cfg.auto_launch_at = self.auto_time.time().toString("HH:mm")
        if hasattr(self, "unlimited_box"):
            self.cfg.unlimited = self.unlimited_box.isChecked()
            self.cfg.unlimited_lead = int(self.unlimited_lead.value())
        if hasattr(self, "chain_box"):
            self.cfg.cloud_chain = self.chain_box.isChecked()
            self.cfg.cloud_chain_max = int(self.chain_max.value())
        if hasattr(self, "browser_box"):
            self.cfg.browser_tools = self.browser_box.isChecked()
            self.cfg.autostart_opencode = self.autostart_box.isChecked()
            self.cfg.install_opencode = self.install_oc_box.isChecked()
        if hasattr(self, "cpu_lane_box"):
            self.cfg.cpu_lane = self.cpu_lane_box.isChecked()
        if hasattr(self, "checkpoint_spin"):
            self.cfg.checkpoint_minutes = int(self.checkpoint_spin.value())
        if hasattr(self, "terminal_fps_spin"):
            self.cfg.terminal_fps = max(1, min(30, int(self.terminal_fps_spin.value())))
        if hasattr(self, "tunnel_tail_btn") and hasattr(self, "tunnel_cloud_btn"):
            self.cfg.tunnel = "tailscale" if self.tunnel_tail_btn.isChecked() else "cloudflare"
        notebook = self.notebook_edit.text().strip()
        if not notebook or config.NOTEBOOK_RE.match(notebook):
            if notebook != self.cfg.notebook:
                self.cfg.notebook = notebook
                self.cfg.notebook_id = 0
        if hasattr(self, "checkpoint_repo_edit"):
            repo_text = self.checkpoint_repo_edit.text().strip()
            if not repo_text or "/" in repo_text:
                self.cfg.checkpoint_repo = repo_text
                try:
                    from kcolab import checkpoint as _checkpoint_sync
                    resolved_repo = config.resolve_checkpoint_repo(self.cfg)
                    if resolved_repo:
                        _checkpoint_sync.REPO = resolved_repo
                except Exception:
                    pass
        alias = self.alias_edit.text().strip()
        if config.ALIAS_RE.match(alias):
            self.cfg.ssh_alias = alias

    def _settings_payload(self) -> dict:
        payload = asdict(self.cfg)
        payload["schema"] = 1
        payload["page_index"] = int(self.stack.currentIndex())
        try:
            geometry = bytes(self.saveGeometry().toBase64()).decode("ascii")
            window_state = bytes(self.saveState().toBase64()).decode("ascii")
        except Exception:  # noqa: BLE001 - geometry is best-effort
            geometry, window_state = "", ""
        payload["window"] = {
            "geometry": geometry,
            "state": window_state,
            "maximized": bool(self.isMaximized()),
        }
        last_paths = {}
        for key, page in (
            ("files", getattr(self, "files_page", None)),
            ("git", getattr(self, "git_page", None)),
            ("chats", getattr(self, "chats_page", None)),
        ):
            if page is not None and hasattr(page, "state"):
                last_paths[key] = page.state()
        payload["last_paths"] = last_paths
        for key in ("focus_dock_collapsed", "focus_dock_pos", "focus_nav_pos"):
            if key in getattr(self, "_ui_settings", {}):
                payload[key] = self._ui_settings[key]
        # Keep unknown/custom keys written outside Settings instead of
        # clobbering them with a partial payload.
        try:
            for key, value in config.load_settings().items():
                if key not in payload:
                    payload[key] = value
        except Exception:
            pass
        return payload

    def _persist_settings(self) -> None:
        """Write both config.json (compat) and the explicit settings.json."""
        config.save(self.cfg)
        config.save_settings(self._settings_payload())
        self._settings_sig = self._settings_files_signature()

    def _autosave(self) -> None:
        try:
            self._check_external_settings()
            self._sync_cfg_from_ui()
            self._persist_settings()
        except (OSError, ValueError) as error:  # noqa: BLE001 - never crash on save
            self._log(f"Settings autosave failed: {error}")

    def _preview_wallpaper(self, _index: int | None = None) -> None:
        self.wall.set_wallpaper(self.wall_combo.currentData() or "")
        self._schedule_save()

    def _preview_overlay(self, value: int) -> None:
        self.cfg.overlay = value / 100
        self._overlay_value.setText(f"{value}%")
        self.wall.set_overlay(self.cfg.overlay)
        self._schedule_save()

    def _preview_glass(self, value: int) -> None:
        self.cfg.glass = value / 100
        self._glass_value.setText(f"{value}%")
        self._apply_theme()
        self._schedule_save()

    def _select_accelerator(self, key: str) -> None:
        for index, (candidate, _name, _description) in enumerate(config.ACCELERATORS):
            if candidate == key:
                self.acc_buttons[index].setChecked(True)
                if candidate == "Tpu1VmV38" and self.hours_slider.value() > 9:
                    self.hours_slider.setValue(9)
                break

    def _accelerator_clicked(self, index: int) -> None:
        key = config.ACCELERATORS[index][0]
        if key == "Tpu1VmV38" and self.hours_slider.value() > 9:
            self.hours_slider.setValue(9)
            self.hours_value.setText("9 h")
        self.cfg.default_accelerator = key
        if hasattr(self, "default_acc_combo"):
            combo_index = self.default_acc_combo.findData(key)
            if combo_index >= 0 and self.default_acc_combo.currentIndex() != combo_index:
                self.default_acc_combo.blockSignals(True)
                self.default_acc_combo.setCurrentIndex(combo_index)
                self.default_acc_combo.blockSignals(False)
        self._schedule_save()

    def _selected_accelerator(self) -> str:
        for index, button in enumerate(self.acc_buttons):
            if button.isChecked():
                return config.ACCELERATORS[index][0]
        return "NvidiaTeslaT4"

    # ------------------------------------------------------------------ tasks

    def _run(self, fn, on_done, on_error, on_progress=None) -> Task:
        task = Task(fn)
        task.signals.log.connect(self._task_log)
        task.signals.stage.connect(self._on_stage)
        if on_progress is not None:
            task.signals.progress.connect(on_progress)
        task.signals.done.connect(on_done)
        task.signals.error.connect(on_error)
        task.signals.done.connect(lambda _result, t=task: self._tasks.discard(t))
        task.signals.error.connect(lambda _message, t=task: self._tasks.discard(t))
        self._tasks.add(task)
        self.pool.start(task)
        return task

    def _on_stage(self, key: str) -> None:
        if hasattr(self, "stages"):
            self.stages.mark(key)
        if key in {"save", "boot", "sshd", "env", "tools", "tunnel", "sync"}:
            self.header_pill.set_state(
                "QUEUED" if self._waiting_queue else "BOOTING", "busy"
            )
        elif key == "ready":
            self.header_pill.set_state("LIVE", "ok")

    # ------------------------------------------------------------------ logging

    def _append(self, console: QPlainTextEdit, text: str) -> None:
        if not text:
            return
        cursor = console.textCursor()
        cursor.movePosition(QTextCursor.End)
        console.setTextCursor(cursor)
        console.insertPlainText(text)
        bar = console.verticalScrollBar()
        bar.setValue(bar.maximum())

    def _task_log(self, text: str) -> None:
        """Task log line; also flips the pill when a queued run actually starts."""
        if self._waiting_queue and "allocated a machine" in text:
            self._waiting_queue = False
            self.header_pill.set_state("BOOTING", "busy")
        self._log(text)

    def _log(self, text: str) -> None:
        if not text:
            return
        stamp = time.strftime("[%H:%M:%S] ")
        payload = stamp + text.rstrip("\n") + "\n"
        self._append(self.console, payload)
        self._append(self.session_console, payload)

    # ------------------------------------------------------------------ uploads

    def keyPressEvent(self, event) -> None:  # noqa: N802
        """Ctrl+V anywhere that is not a text box pastes the clipboard to the box."""
        if event.matches(QKeySequence.StandardKey.Paste) and not self._focus_takes_paste():
            if self._paste_clipboard():
                event.accept()
                return
        super().keyPressEvent(event)

    def _focus_takes_paste(self) -> bool:
        widget = QApplication.focusWidget()
        return isinstance(widget, (QLineEdit, QPlainTextEdit, QTextEdit, TerminalWidget))

    def _paste_clipboard(self) -> bool:
        """Paste into the live TUI, or upload to /kaggle/working/Uploads."""
        if not self.live or self.live.tunnel == "sshx":
            self._toast("Launch a box first - pasted items land on the box.", "error")
            return False
        terminal = getattr(self, "terminal", None)
        stack = getattr(self, "stack", None)
        focused = QApplication.focusWidget()
        if (
            terminal is not None
            and terminal.is_running()
            and (
                (stack is not None and stack.currentIndex() == TERMINAL_INDEX)
                or isinstance(focused, TerminalWidget)
            )
        ):
            # OpenCode cannot read the box clipboard, so paste locally instead.
            terminal.paste()
            return True
        clipboard = QApplication.clipboard()
        mime = clipboard.mimeData()
        stamp = datetime.now().strftime("%Y-%m-%d-%H%M%S")
        target_dir = paths.SHARE_DIR / "clipboard"
        try:
            target_dir.mkdir(parents=True, exist_ok=True)
        except OSError as error:
            self._toast(f"Could not prepare the clipboard folder: {error}", "error")
            return False

        if mime is not None and mime.hasImage():
            image = clipboard.image()
            if image.isNull():
                self._toast("That clipboard image is empty.", "error")
                return False
            path = target_dir / f"paste-{stamp}.png"
            if not image.save(str(path), "PNG"):
                self._toast("Could not save the clipboard image.", "error")
                return False
            size = human_bytes(path.stat().st_size)
            self._log(f"Pasted screenshot ({size}) → {uploads.REMOTE_DIR}")
            self._toast(f"Screenshot pasted → /Uploads/ ({size})", "info")
        elif mime is not None and mime.hasUrls():
            files = [url.toLocalFile() for url in mime.urls() if url.isLocalFile()]
            files = [item for item in files if Path(item).exists()]
            if not files:
                self._toast("Those clipboard files no longer exist.", "error")
                return False
            self._toast(f"Pasting {len(files)} file(s) → /Uploads/", "info")
            self._upload_paths(files)
            return True
        elif mime is not None and mime.hasText():
            text = clipboard.text()
            if not text.strip():
                self._toast("Clipboard is empty.", "info")
                return False
            path = target_dir / f"paste-{stamp}.md"
            try:
                path.write_text(text, encoding="utf-8")
            except OSError as error:
                self._toast(f"Could not write the pasted text: {error}", "error")
                return False
            self._log(f"Pasted {len(text)} characters → {uploads.REMOTE_DIR}")
            self._toast(f"Pasted text → /Uploads/ ({len(text)} chars)", "info")
        else:
            self._toast("Clipboard is empty - copy a screenshot or text first.", "info")
            return False

        self._prune_clipboard(target_dir)
        self._upload_paths([str(path)])
        return True

    def _terminal_image_paste(self, path: str) -> None:
        """Ctrl+V over the TUI: the box has no clipboard, so upload and stage it."""
        if not self._upload_ready():
            self._toast("Launch a box first - pasted images land on the box.", "error")
            return
        if getattr(self, "_upload_cancel", None) is not None:
            self._toast("An upload is already running - one at a time.", "info")
            return
        name = Path(path).name
        remote = f"{uploads.REMOTE_DIR}/{name}"
        self._upload_paste_remote = remote
        self._log(f"Pasted screenshot \u2192 {remote}")
        self._toast(
            f"Screenshot \u2192 /Uploads/{name} - its path lands in the prompt", "info"
        )
        self._upload_paths([path])

    def _prune_clipboard(self, directory: Path, keep: int = 40) -> None:
        try:
            pastes = sorted(
                directory.glob("paste-*"),
                key=lambda item: item.stat().st_mtime,
                reverse=True,
            )
        except OSError:
            return
        for stale in pastes[keep:]:
            try:
                stale.unlink()
            except OSError:
                pass

    def _upload_ready(self) -> bool:
        if not self.live:
            self._toast("Launch a box first - drops land on the Kaggle box.", "error")
            return False
        if self.live.tunnel == "sshx":
            self._toast(
                "Browser-terminal mode can’t take drops yet - launch a Cloudflare box.",
                "error",
            )
            self._log(
                "Upload skipped: sshx browser mode has no SSH alias to push through."
            )
            return False
        return True

    def _pick_upload_files(self) -> None:
        if not self._upload_ready():
            return
        files, _filter = QFileDialog.getOpenFileNames(
            self, "Upload to /Uploads/", str(Path.home())
        )
        if files:
            self._upload_paths(files)

    def _pick_upload_folder(self) -> None:
        if not self._upload_ready():
            return
        folder = QFileDialog.getExistingDirectory(
            self, "Upload a folder to /Uploads/", str(Path.home())
        )
        if folder:
            self._upload_paths([folder])

    def _upload_paths(self, paths: list[str]) -> None:
        if not self._upload_ready():
            return
        if self._upload_cancel is not None:
            self._toast("An upload is already running - one at a time.", "info")
            return
        clean = [path for path in paths if path and Path(path).exists()]
        if not clean:
            self._toast("Those paths no longer exist.", "error")
            return

        alias = self.live.alias or self.cfg.ssh_alias
        cancel = threading.Event()
        self._upload_cancel = cancel
        preview = ", ".join(Path(path).name or path for path in clean[:3])
        if len(clean) > 3:
            preview += f" +{len(clean) - 3}"
        for zone in self._drop_widgets():
            zone.set_busy(f"uploading {preview}…")
        self._log(
            f"Uploading {len(clean)} item(s) → {uploads.REMOTE_DIR}: {preview}"
        )

        def job(signals: TaskSignals):
            return uploads.push(
                alias,
                clean,
                on_progress=lambda name, sent, total: signals.progress.emit(
                    name, sent, total
                ),
                on_log=signals.log.emit,
                cancel=cancel,
            )

        self._run(job, self._upload_done, self._upload_failed, on_progress=self._upload_progress)

    def _upload_progress(self, name: str, sent: int, total: int) -> None:
        for zone in self._drop_widgets():
            zone.set_progress(name, sent, total)

    def _upload_done(self, result: dict) -> None:
        self._upload_cancel = None
        staged = getattr(self, "_upload_paste_remote", None)
        self._upload_paste_remote = None
        if staged:
            self.terminal.paste_text(staged + " ")
            self.terminal.setFocus()
        names = result.get("names") or []
        size = uploads.human_bytes(result.get("bytes", 0))
        remote = result.get("remote", 0)
        for zone in self._drop_widgets():
            zone.set_done(f"{len(names)} item(s) · {size} · {remote} on box")
        self._toast(
            f"{', '.join(names[:3])} is on the box - your AI sees /kaggle/working/Uploads.",
            "ok",
        )
        self._log(
            f"Upload complete: {len(names)} item(s), {size} in {uploads.REMOTE_DIR} "
            f"({remote} entries on the box)."
        )
        self._schedule_focus_drop_hide(4500)

    def _upload_failed(self, message: str) -> None:
        self._upload_cancel = None
        self._upload_paste_remote = None
        for zone in self._drop_widgets():
            zone.set_error(message)
        self._toast(f"Upload failed: {message}", "error")
        self._schedule_focus_drop_hide(5200)

    # ------------------------------------------------------------------ focus drag & drop

    def _drop_widgets(self) -> tuple[DropZone, ...]:
        zones: list[DropZone] = []
        if hasattr(self, "drop"):
            zones.append(self.drop)
        focus = getattr(self, "focus_drop", None)
        if focus is not None and focus not in zones:
            zones.append(focus)
        return tuple(zones)

    def _place_focus_drop(self) -> None:
        if not hasattr(self, "focus_drop"):
            return
        width = max(240, min(380, self.wall.width() - 36))
        self.focus_drop.setFixedWidth(width)
        self.focus_drop.adjustSize()
        top = 18
        cluster = [
            widget
            for widget in (
                getattr(self, "fill_pause", None),
                getattr(self, "fill_net", None),
                getattr(self, "exit_focus", None),
            )
            if widget is not None and widget.isVisible() and widget.width() > 0
        ]
        if cluster:
            cluster_left = min(widget.x() for widget in cluster)
            if 18 + width + 12 > cluster_left:
                top = max(widget.geometry().bottom() for widget in cluster) + 12
        self.focus_drop.move(18, top)

    def _show_focus_drop(self) -> None:
        if not hasattr(self, "focus_drop"):
            return
        self._place_focus_drop()
        self.focus_drop.show()
        self.focus_drop.raise_()

    def _hide_focus_drop_if_idle(self) -> None:
        if not hasattr(self, "focus_drop"):
            return
        if self._focus_dragging or self._upload_cancel is not None:
            return
        self.focus_drop.set_hot(False)
        self.focus_drop.hide()

    def _schedule_focus_drop_hide(self, delay: int = 4500) -> None:
        QTimer.singleShot(delay, self._hide_focus_drop_if_idle)

    def _focus_drop_paths(self, event) -> list[str]:
        if not self._focus_mode:
            return []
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

    def _focus_drag_enter(self, event) -> bool:
        paths = self._focus_drop_paths(event)
        if not paths:
            return False
        event.acceptProposedAction()
        self._focus_dragging = True
        if hasattr(self, "focus_drop"):
            if not self.focus_drop.isVisible():
                self._show_focus_drop()
            self.focus_drop.set_hot(True)
        return True

    def dragEnterEvent(self, event: QDragEnterEvent) -> None:  # noqa: N802
        if self._focus_drag_enter(event):
            return
        super().dragEnterEvent(event)

    def dragMoveEvent(self, event: QDragMoveEvent) -> None:  # noqa: N802
        if self._focus_drag_enter(event):
            return
        super().dragMoveEvent(event)

    def dragLeaveEvent(self, event: QDragLeaveEvent) -> None:  # noqa: N802
        if self._focus_mode:
            self._focus_dragging = False
            if hasattr(self, "focus_drop"):
                self.focus_drop.set_hot(False)
            self._hide_focus_drop_if_idle()
        super().dragLeaveEvent(event)

    def dropEvent(self, event: QDropEvent) -> None:  # noqa: N802
        paths = self._focus_drop_paths(event)
        if not paths:
            super().dropEvent(event)
            return
        event.acceptProposedAction()
        self._focus_dragging = False
        if hasattr(self, "focus_drop"):
            self.focus_drop.set_hot(False)
            self._place_focus_drop()
        self._upload_paths(paths)
        if hasattr(self, "focus_drop") and self._upload_cancel is None:
            self.focus_drop.hide()

    # ------------------------------------------------------------------ account

    def _update_account_ui(self) -> None:
        signed = auth.signed_in(self.cfg.active)
        username = self.cfg.profile().username or ("Signed in" if signed else "Not signed in")
        self.side_user.setText(username)
        self.side_pill.set_state("SIGNED IN" if signed else "NO LOGIN", "ok" if signed else "warn")
        self.login_btn.setText("Re-login" if signed else "Sign in to Kaggle")
        self.settings_login_btn.setText("Re-login" if signed else "Sign in")
        self.settings_user.setText(username)
        self.login_hint.setVisible(not signed)
        if not self.live and not self.busy:
            self.header_pill.set_state("READY" if signed else "NO LOGIN", "ok" if signed else "warn")
        self.launch_btn.setEnabled(signed and not self.busy and not self.live)
        self.restart_btn.setEnabled(self._restart_available())

    def _login(self) -> None:
        if self.busy:
            return
        self._set_busy(True, "SIGNING IN")
        self._toast("Opening Kaggle sign-in in your browser…", "info")
        self._log("Starting the official Kaggle OAuth flow (one browser popup)…")

        def job(signals: TaskSignals):
            signals.stage.emit("login")
            return auth.login(self.cfg.active)

        self._run(job, self._login_done, self._login_failed)

    def _login_done(self, username: str) -> None:
        if username:
            self.cfg.profile().username = username
            config.save(self.cfg)
        self._set_busy(False, "READY")
        self._update_account_ui()
        self._toast(f"Signed in as {username}" if username else "Signed in to Kaggle", "ok")
        self._refresh_quota()
        QTimer.singleShot(700, self._initial_probe)

    def _login_failed(self, message: str) -> None:
        self._set_busy(False, "NO LOGIN")
        self._toast(f"Sign-in failed: {message}", "error")
        self._log(f"Sign-in failed: {message}")

    # ------------------------------------------------------------------ probe

    def _initial_probe(self) -> None:
        if self.smoke or self.busy:
            return
        if not auth.signed_in(self.cfg.active):
            self._log("Not signed in. Use “Sign in to Kaggle” to start the one-time browser login.")
            self.header_pill.set_state("NO LOGIN", "warn")
            return
        self.header_pill.set_state("CHECKING", "busy")
        self._log("Looking for a live Kaggle box…")

        def job(signals: TaskSignals):
            live = session.reconnect(self.cfg)
            if live:
                return "live", live
            queued = session.pending_run(self.cfg)
            if queued:
                return "queued", queued
            live = session.discover(self.cfg)
            if live:
                return "live", live
            return "none", None

        self._run(job, self._probe_done, self._probe_failed)

    def _probe_done(self, result) -> None:
        if self.busy:
            # A launch/login already took over while the probe was in flight.
            return
        if isinstance(result, tuple) and len(result) == 2:
            kind, live = result
        else:
            kind, live = "live", result
        if kind == "queued" and live:
            self._resume_queued(live)
            return
        if not live and self.live is not None:
            # state.json survived a dead session; never leave Start disabled.
            self._box_lost("the saved session is no longer reachable")
            return
        self.live = live
        if live:
            self._toast("Reconnected to your running box 🎀", "ok")
            self._log(f"Live: root@{live.host}  ({live.version})")
            self.header_pill.set_state("LIVE", "ok")
            if live.tunnel != "sshx" and not self.terminal.is_running():
                QTimer.singleShot(700, lambda: self._attach_oc(skip_nav=True))
            self._lane_fail = 0
            self._lane_reason = ""
            QTimer.singleShot(2500, self._lane_keepalive)
        else:
            self._log("No live box. Ready when you are.")
            self.header_pill.set_state("READY", "ok")
        self._update_session_ui()
        self._update_account_ui()
        self._refresh_quota()

    def _probe_failed(self, message: str) -> None:
        self._log(f"Could not check for a live box: {message}")
        self.header_pill.set_state("OFFLINE", "warn")

    def _resume_queued(self, item: dict) -> None:
        """Keep waiting on a run Kaggle already has, instead of pushing again."""
        if self.busy or self.live:
            return
        version = str(item.get("version") or "?")
        status = str(item.get("status") or "QUEUED")
        hours = float(item.get("hours") or self.cfg.default_hours)
        accelerator = str(item.get("accelerator") or "")
        self.live = None
        self._queue_cancelled = False
        self._queue_event.clear()
        self._launch_active = True
        self._restarting = False
        self._restart_pending = False
        # Show the accelerator/hours of the run actually waiting in the queue.
        self._select_accelerator(accelerator)
        self.hours_slider.setValue(int(max(1, min(hours, 12))))
        self._log(
            f"Kaggle still has {version} ({status.lower()}) - resuming that run, "
            "not pushing a new version."
        )
        self._toast("Your Kaggle run is queued - waiting for a free machine.", "info")
        self._set_busy(True, "QUEUED")
        self.stages.setVisible(True)
        self.stages.reset()
        self.stages.mark("boot")
        self._update_session_ui()

        def job(signals: TaskSignals):
            return session.start(
                self.cfg,
                accelerator,
                hours,
                on_stage=signals.stage.emit,
                on_log=signals.log.emit,
                cancel=self._queue_event,
            )

        self._run(job, self._start_done, self._start_failed)

    # ------------------------------------------------------------------ launch

    def _launch_clicked(self) -> None:
        if self.live:
            self._connect()
            return
        self._start()

    def _start(self) -> None:
        if self.busy:
            return
        if not auth.signed_in(self.cfg.active):
            self._toast("Sign in to Kaggle first.", "error")
            self._goto(SETTINGS_INDEX)
            return
        if self.live:
            self._toast("A box is already live - open the terminal.", "info")
            return

        fast = bool(getattr(self.cfg, "cpu_lane", True))
        accelerator = self._selected_accelerator()
        hours = float(self.hours_slider.value())
        if accelerator == "Tpu1VmV38":
            hours = min(hours, 9.0)
        if fast:
            hours = float(session.INTERACTIVE_HOURS)

        self._queue_cancelled = False
        self._launch_active = True
        self._restarting = False
        self._restart_pending = False
        self._launch_recovery = 0
        self._set_busy(True, "BOOTING")
        self.stages.setVisible(True)
        self.stages.reset()
        self.stages.mark("boot" if fast else "save")
        # Keep both consoles intact across launches/restarts; Clear is manual.
        self._queue_event.clear()
        queued = None if fast else session.load_pending()
        if queued and (not self.cfg.notebook or queued.get("slug") == self.cfg.notebook):
            self._set_busy(True, "QUEUED")
            self._update_session_ui()
            self._log(
                f"Resuming {queued.get('version')} - Kaggle already has this run queued; "
                "no new version will be pushed."
            )
        else:
            if fast:
                self._log("Fast CPU lane: driving the Kaggle editor - no GPU queue, no GPU hours.")
                self._log("Kaggle persistence stays on, so files and chats survive the 12 h end.")
            else:
                self._log("Launching a private Kaggle box…")
                self._log(
                    f"Accelerator: {config.accelerator_label(accelerator)} · "
                    f"session {hours:.0f} h"
                )

        def job(signals: TaskSignals):
            if fast:
                return session.start_interactive(
                    self.cfg,
                    hours,
                    on_stage=signals.stage.emit,
                    on_log=signals.log.emit,
                    cancel=self._queue_event,
                )
            return session.start(
                self.cfg,
                accelerator,
                hours,
                on_stage=signals.stage.emit,
                on_log=signals.log.emit,
                cancel=self._queue_event,
            )

        self._run(job, self._start_done, self._start_failed)

    def _restart_available(self) -> bool:
        if not auth.signed_in(self.cfg.active) or getattr(self, "_restarting", False):
            return False
        return not self.busy or getattr(self, "_launch_active", False)

    def _restart(self) -> None:
        """One-click recovery: cancel stuck launches, clear sessions, relaunch."""
        if not auth.signed_in(self.cfg.active):
            self._toast("Sign in to Kaggle first.", "error")
            self._goto(SETTINGS_INDEX)
            return
        self._launch_recovery = 0
        if self.busy and getattr(self, "_launch_active", False):
            if self._restarting:
                return
            self._restart_pending = True
            self._queue_cancelled = True
            self._queue_event.set()
            self._toast("Cancelling the stuck launch - restarting fresh…", "info")
            self._log("Restart box: cancelling current launch…")
            return
        if self.busy:
            return
        self._begin_restart()

    def _begin_restart(self) -> None:
        fast = bool(getattr(self.cfg, "cpu_lane", True))
        accelerator = self._selected_accelerator()
        hours = float(self.hours_slider.value())
        if fast:
            hours = float(session.INTERACTIVE_HOURS)
        elif accelerator == "Tpu1VmV38":
            hours = min(hours, 9.0)
        self._queue_cancelled = False
        self._restart_pending = False
        self._restarting = True
        self._launch_active = True
        self._set_busy(True, "RESTARTING")
        self.stages.setVisible(True)
        self.stages.reset()
        self.stages.mark("boot" if fast else "save")
        # Keep both consoles intact across launches/restarts; Clear is manual.
        self._queue_event.clear()
        self._log("Restart box: clearing old or stuck Kaggle sessions…")
        cfg = self.cfg
        cancel = self._queue_event

        def job(signals: TaskSignals):
            return session.restart(
                cfg,
                accelerator,
                hours,
                on_stage=signals.stage.emit,
                on_log=signals.log.emit,
                cancel=cancel,
            )

        self._run(job, self._start_done, self._start_failed)

    def _start_done(self, live) -> None:
        pending_restart = self._restart_pending
        self._queue_cancelled = False
        self._restart_pending = False
        self._restarting = False
        self._launch_active = False
        self._queue_event.clear()
        self.live = live
        self.terminal.stop()
        self._set_busy(False, "LIVE")
        self._update_session_ui()
        self._update_account_ui()
        self.stages.mark("ready")
        self._toast("Kaggle box is live - Open terminal now streams `oc` right here 🎀", "ok")
        self._refresh_quota()
        self._lane_fail = 0
        self._lane_reason = ""
        QTimer.singleShot(2500, self._lane_keepalive)
        self._goto(1)
        if pending_restart:
            QTimer.singleShot(0, self._begin_restart)

    def _auto_recover(self, message: str) -> bool:
        """One automatic recovery for a broken Kaggle draft/kernel state."""
        if self._launch_recovery >= 1:
            return False
        key = message.lower()
        markers = (
            "draft session error",
            "failed to fetch",
            "error starting kernel",
            "run all stayed disabled",
            "previous session",
            "stuck in an error state",
            "could not start the kernel",
            "editor never printed a reachable tunnel",
            "ssh never answered",
            "run all stayed disabled",
        )
        if not any(marker in key for marker in markers):
            return False
        self._launch_recovery += 1
        self._log(f"Detected a stuck Kaggle editor - auto-restarting once: {message}")
        self._toast("Kaggle's editor session is stuck - auto-restarting once…", "info")
        self._begin_restart()
        return True

    def _start_failed(self, message: str) -> None:
        pending_restart = self._restart_pending
        self._restart_pending = False
        self._restarting = False
        self._launch_active = False
        self._queue_event.clear()
        if getattr(self, "_queue_cancelled", False):
            self._queue_cancelled = False
            self._set_busy(False, "READY")
            self._log(f"Queue wait ended: {message}")
            if pending_restart:
                self._begin_restart()
            return
        if not pending_restart and self._auto_recover(message):
            return
        self._set_busy(False, "ERROR")
        if hasattr(self, "stages"):
            self.stages.fail()
        self._toast(message[:180], "error")
        self._log(f"ERROR: {message}")
        if pending_restart:
            self._begin_restart()

    def _stop(self) -> None:
        confirm = QMessageBox.question(
            self,
            "Stop the Kaggle box",
            "Stop this box now?\n\nKaggle saves /kaggle/working as the notebook version "
            "when the run ends, but anything still writing will be cut off.",
            QMessageBox.StandardButton.Yes | QMessageBox.StandardButton.No,
            QMessageBox.StandardButton.No,
        )
        if confirm != QMessageBox.StandardButton.Yes:
            return
        if self._waiting_queue:
            self._queue_cancelled = True
            self._queue_event.set()
        self._set_busy(True, "STOPPING")
        if self._upload_cancel is not None:
            self._upload_cancel.set()
            for zone in self._drop_widgets():
                zone.set_idle()
        self._log("Stopping the box…")

        def job(signals: TaskSignals):
            return session.stop(self.cfg)

        self._run(job, self._stop_done, self._stop_failed)

    def _stop_done(self, message: str) -> None:
        self.live = None
        self._lane_fail = 0
        self._lane_reason = ""
        self.terminal.stop()
        self._set_busy(False, "READY")
        self._update_session_ui()
        self._update_account_ui()
        self._toast(message, "ok")
        self._log(message)
        self._refresh_quota()

    def _stop_failed(self, message: str) -> None:
        self._set_busy(False, "ERROR")
        self._toast(f"Could not stop: {message}", "error")
        self._log(f"Stop failed: {message}")

    # ------------------------------------------------------------ lane keepalive

    def _vitals_lost(self) -> None:
        """The box stopped answering vitals: slow down, keep the lane alive."""
        if not self.live:
            return
        self._log(
            "Box vitals stopped answering - the poller is backing off. "
            "The interactive lane keepalive keeps running."
        )
        if not self.busy:
            self.header_pill.set_state("STALE", "warn")

    def _lane_keepalive(self) -> None:
        """Keep a CPU interactive session out of Kaggle's 20-minute idle stop.

        Kaggle counts notebook UI activity, not kernel stdout, so a running
        cell alone still gets stopped. Every two minutes the editor receives
        trusted input, an "I am active" hint, and a persistent Jupyter kernel
        websocket (installed once, heartbeat every 60 s).
        """
        if self.smoke or self.busy or not self.live:
            return
        if self._checkpoint_busy:
            return
        if getattr(self.live, "lane", "batch") != "interactive":
            return
        # Any interactive session is subject to Kaggle's ~20 min idle stop, not
        # only the CPU lane - GPU interactive boxes get the same browser nudge.
        if session.load_state() is None:
            return

        def job(signals: TaskSignals):
            from kcolab import browser_lane, sshcfg

            live = self.live
            host = live.host if live is not None else ""
            alias = (live.alias if live is not None else "") or self.cfg.ssh_alias
            tunnel = True
            if live is not None:
                try:
                    tunnel = sshcfg.reachable(alias, timeout=6)
                except Exception:  # noqa: BLE001 - a dead tunnel must still clear state
                    tunnel = False
            if live is not None and not tunnel:
                # Do not poke a dead editor; the app clears the stale LIVE state
                # after three consecutive misses.
                return {"ok": False, "reason": "tunnel", "host": host, "tunnel": False}
            try:
                result = browser_lane.nudge(self.cfg)
                if not result.get("ok") and result.get("reason") in {"browser", "tab"}:
                    # The debug browser or editor tab vanished: without this the
                    # box idles out even though the keepalive timer keeps ticking.
                    browser_lane.ensure_browser()
                    result = browser_lane.nudge(self.cfg)
            except Exception as error:  # noqa: BLE001 - keepalive must never crash
                result = {"ok": False, "reason": str(error) or error.__class__.__name__}
            if not isinstance(result, dict):
                result = {"ok": False, "reason": "unexpected nudge result"}
            result["host"] = host
            result["tunnel"] = tunnel
            return result

        self._run(job, self._lane_nudge_done, self._lane_nudge_failed)

    def _lane_nudge_done(self, result) -> None:
        result = result if isinstance(result, dict) else {}
        host = str(result.get("host") or "")
        if host and self.live is not None and self.live.host and host != self.live.host:
            return  # a stale result from the previous box
        if result.get("tunnel") is False:
            self._tunnel_fail += 1
            if self._tunnel_fail >= 3:
                self._box_lost("the tunnel stopped answering")
                return
            if self._tunnel_fail == 1:
                self._log("The box tunnel missed a health check - rechecking next cycle.")
            return
        self._tunnel_fail = 0
        if result.get("ok"):
            self._no_session_fail = 0
            if self._lane_fail:
                self._lane_fail = 0
                self._lane_reason = ""
                self._log("Lane keepalive is healthy again.")
            return
        self._lane_fail += 1
        reason = str(result.get("reason") or "unknown reason")
        if reason == "no session":
            self._no_session_fail += 1
            if self._no_session_fail >= 2:
                self._box_lost("Kaggle reports the interactive session ended")
            elif self._no_session_fail == 1:
                self._log(
                    "Kaggle shows no interactive session - rechecking once "
                    "before clearing the LIVE state."
                )
            return
        if reason != self._lane_reason or time.time() - self._lane_note_at > 600:
            self._lane_reason = reason
            self._lane_note_at = time.time()
            self._log(f"Lane keepalive skipped: {reason}.")

    def _lane_nudge_failed(self, message: str) -> None:
        if time.time() - self._lane_note_at > 600:
            self._lane_note_at = time.time()
            self._log(f"Lane keepalive failed: {message[:160]}")

    # ------------------------------------------------------------- checkpoints

    def _sync_checkpoint_button(self) -> None:
        button = getattr(self, "checkpoint_now_btn", None)
        if button is None:
            return
        ssh_mode = bool(
            self.live and getattr(self.live, "tunnel", "cloudflare") != "sshx"
        )
        button.setEnabled(not self.busy and not self._checkpoint_busy and ssh_mode)
        button.setToolTip(
            "Uploading a checkpoint from the box…"
            if self._checkpoint_busy
            else "Upload a fast box-side snapshot of chats + user files now "
            "(the source workspace backs up every 6 h; zero metered traffic)."
        )

    def _sync_checkpoint_repo(self):
        from kcolab import checkpoint
        resolved = config.resolve_checkpoint_repo(self.cfg)
        if resolved:
            checkpoint.REPO = resolved
        return checkpoint.REPO

    def _begin_checkpoint(self, host: str, alias: str) -> None:
        self._checkpoint_busy = True
        self._sync_checkpoint_button()

        def job(signals: TaskSignals):
            from kcolab import checkpoint

            try:
                result = checkpoint.snapshot(alias, signals.log.emit)
                if isinstance(result, dict):
                    result["host"] = host
            except Exception as error:  # noqa: BLE001 - checkpoints must never crash
                result = {
                    "ok": False,
                    "reason": str(error) or error.__class__.__name__,
                    "host": host,
                }
            return result

        self._run(job, self._checkpoint_done, self._checkpoint_failed)

    def _checkpoint_now(self) -> None:
        """Manual checkpoint - queued on the box loop so the two never collide."""
        if self._checkpoint_busy:
            return
        if self.busy:
            self._toast("Wait for the current task to finish first.", "info")
            return
        if not self.live:
            self._toast("Launch a box first - checkpoints upload from the live box.", "warn")
            return
        if getattr(self.live, "tunnel", "cloudflare") == "sshx":
            self._toast(
                "Checkpoints need the SSH tunnel - browser-terminal mode can't upload.",
                "warn",
            )
            return
        alias = self.live.alias or self.cfg.ssh_alias
        host = self.live.host
        self._sync_checkpoint_repo()
        # Claim the checkpoint lock BEFORE the async request so a second
        # click in the same second can never start a parallel upload.
        self._checkpoint_manual = True
        self._checkpoint_busy = True
        self._sync_checkpoint_button()
        self._log("Checkpoint now: requesting a snapshot from the box watch loop…")

        def job(signals: TaskSignals):
            from kcolab import checkpoint
            queued = checkpoint.request_snapshot(alias, signals.log.emit)
            return {"queued": queued, "host": host, "alias": alias}

        def done(result) -> None:
            if isinstance(result, dict) and result.get("queued"):
                self._toast("Checkpoint queued on the box loop - it runs within 30s ✨", "ok")
                self._log("Checkpoint queued on the box watch loop (zero lock collisions).")
                self._checkpoint_manual = False
                self._checkpoint_busy = False
                self._sync_checkpoint_button()
            else:
                self._log("Box loop not armed - uploading directly instead.")
                self._begin_checkpoint(host, alias)

        def failed(message: str) -> None:
            self._log(f"Checkpoint request failed ({message}) - uploading directly instead.")
            self._begin_checkpoint(host, alias)

        self._run(job, done, failed)

    def _checkpoint_browse(self) -> None:
        alias = self._desktop_alias()
        if not alias:
            self._toast("Launch a box first - checkpoints live on the box.", "warn")
            return
        self._sync_checkpoint_repo()
        from .checkpoint_page import CheckpointBrowserDialog

        CheckpointBrowserDialog(self, alias).exec()

    def _checkpoint_tick(self) -> None:
        """Automatic checkpoints are owned by the box-side watch loop.

        The bootstrap starts `tmux` session `kcbackup` running the incremental
        helper every N minutes. Firing a second SSH snapshot from the PC timer
        caused lock collisions ("another box-side upload is still running" /
        "another checkpoint is already running") and duplicated uploads, so
        this timer is intentionally a no-op; the manual "Checkpoint now" button
        still triggers an upload from this side.
        """
        return
        if self.smoke or self.busy or not self.live or self._checkpoint_busy:
            return
        if getattr(self.live, "lane", "batch") != "interactive":
            return
        minutes = int(getattr(self.cfg, "checkpoint_minutes", 0) or 0)
        if minutes <= 0:
            return
        now = time.time()
        if not self._checkpoint_at or self.live.host != self._checkpoint_host:
            # New box: the first checkpoint lands one full interval after boot.
            self._checkpoint_host = self.live.host
            self._checkpoint_at = now
            return
        if now - self._checkpoint_at < minutes * 60:
            return
        self._log("Checkpoint: saving chats and user files from the box…")
        self._checkpoint_manual = False
        self._begin_checkpoint(
            self.live.host, self.live.alias or self.cfg.ssh_alias
        )

    def _checkpoint_done(self, result) -> None:
        manual = self._checkpoint_manual
        self._checkpoint_manual = False
        result = result if isinstance(result, dict) else {}
        if not result.get("ok"):
            self._checkpoint_failed(result.get("reason") or "unknown reason", manual=manual)
            return
        self._checkpoint_busy = False
        self._checkpoint_at = time.time()
        self._sync_checkpoint_button()
        if self.live and result.get("host") and result.get("host") != self.live.host:
            return  # a stale checkpoint from the previous box
        if result.get("skipped"):
            reason = result.get("reason") or "nothing to back up yet"
            self._log(f"Checkpoint skipped: {reason}.")
            if manual:
                self._toast(f"Checkpoint skipped: {reason}.", "info")
            return
        self._log("Checkpoint saved - chats and user files are in the private GitHub release.")
        if manual:
            self._toast("Checkpoint saved to the private GitHub backup ✨", "ok")

    def _checkpoint_failed(self, message: str, manual: bool = False) -> None:
        self._checkpoint_manual = False
        self._checkpoint_busy = False
        self._checkpoint_at = time.time()
        self._sync_checkpoint_button()
        if manual:
            self._checkpoint_note = time.time()
            self._log(f"Checkpoint failed: {str(message)[:180]}")
            self._toast(f"Checkpoint failed: {str(message)[:160]}", "error")
            return
        if time.time() - self._checkpoint_note < 1800:
            return
        self._checkpoint_note = time.time()
        self._log(f"Checkpoint failed (will retry next interval): {str(message)[:180]}")

    def _box_lost(self, reason: str) -> None:
        """The box is gone (idle stop, dead tunnel): make Start usable again."""
        if not self.live:
            return
        self._log(f"Box lost: {reason}. Clearing the stale LIVE state so Start works.")
        self.live = None
        self._checkpoint_at = 0.0
        self._checkpoint_host = ""
        self._checkpoint_busy = False
        self._checkpoint_manual = False
        try:
            session.clear_state()
        except Exception:  # noqa: BLE001 - the UI must recover regardless
            pass
        try:
            if hasattr(self, "terminal") and self.terminal.is_running():
                self.terminal.stop()
        except Exception:  # noqa: BLE001
            pass
        if hasattr(self, "terminal_pill"):
            self.terminal_pill.set_state("DISCONNECTED", "idle")
        if hasattr(self, "session_pill"):
            self.session_pill.set_state("STALE", "warn")
        self._update_session_ui()
        self._toast("The box ended - Start is available again.", "warn")

    # ------------------------------------------------------------------ session ui

    def _update_session_ui(self) -> None:
        if self.live:
            target = f"root@{self.live.host}"
            if self.live.port and self.live.tunnel != "cloudflare":
                target += f":{self.live.port}"
            self.host_label.setText(f"{target}  ·  {self.live.tunnel}")
            self.acc_value.setText(config.accelerator_label(self.live.accelerator))
            self.sid_value.setText(self.live.session_id or "-")
            self.ver_value.setText(self.live.version or "-")
            self.started_value.setText(
                datetime.fromtimestamp(self.live.started_at).strftime("%Y-%m-%d %H:%M")
                if self.live.started_at
                else "-"
            )
            self.session_pill.set_state("LIVE", "ok")
            if not self.busy:
                self.header_pill.set_state("LIVE", "ok")
        else:
            self.host_label.setText("No box yet")
            self.acc_value.setText("-")
            self.sid_value.setText("-")
            self.ver_value.setText("-")
            self.started_value.setText("-")
            self.timer_label.setText("00:00:00")
            self.timer_caption.setText("Launch a box to start the clock.")
            self.session_pill.set_state("NO BOX", "idle")

        enabled = bool(self.live)
        stop_enabled = enabled or bool(getattr(self, "_waiting_queue", False))
        ssh_mode = bool(self.live and self.live.tunnel != "sshx")
        self._sync_checkpoint_button()
        if hasattr(self, "drop"):
            for zone in self._drop_widgets():
                zone.set_box(enabled, ssh_mode)
        self.connect_btn.setEnabled(enabled)
        self.stop_btn.setEnabled(stop_enabled)
        self.copy_btn.setEnabled(enabled)
        self.sync_btn.setEnabled(ssh_mode)
        self.task_btn.setEnabled(ssh_mode)
        self.task_input.setEnabled(ssh_mode)
        self.attach_btn.setEnabled(ssh_mode)
        self.shell_btn.setEnabled(ssh_mode)
        self.term_stop_btn.setEnabled(stop_enabled)
        if hasattr(self, "files_page"):
            self.files_page.set_target(
                (self.live.alias or self.cfg.ssh_alias) if ssh_mode else "", ssh_mode
            )
        if hasattr(self, "git_page"):
            self.git_page.set_target(
                (self.live.alias or self.cfg.ssh_alias) if ssh_mode else "", ssh_mode
            )
        if hasattr(self, "chats_page"):
            self.chats_page.set_target(
                (self.live.alias or self.cfg.ssh_alias) if ssh_mode else "", ssh_mode
            )
        if hasattr(self, "vitals"):
            self.vitals.set_target(
                (self.live.alias or self.cfg.ssh_alias) if ssh_mode else "", ssh_mode
            )
        self.disconnect_btn.setEnabled(ssh_mode and self.terminal.is_running())
        for button in (
            getattr(self, "pause_btn", None),
            getattr(self, "fill_pause", None),
        ):
            if button is not None:
                button.setEnabled(ssh_mode and self.terminal.is_running())
                button.setText(
                    "▶  Resume stream" if self.terminal.is_paused() else "⏸  Pause stream"
                )
        self.connect_btn.setText(
            "Open browser terminal"
            if self.live and self.live.tunnel == "sshx"
            else "Open terminal"
        )
        self.copy_btn.setText(
            "Copy URL" if self.live and self.live.tunnel == "sshx" else "Copy SSH"
        )
        if not enabled:
            self.terminal.stop()
            self.terminal_pill.set_state("DISCONNECTED", "idle")
        if hasattr(self, "session_note"):
            if self.live and self.live.tunnel == "sshx":
                self.session_note.setText(
                    "Browser terminal via sshx - closing the tab or laptop does not stop the "
                    "shell. Reopen the same URL and run `oc`."
                )
            else:
                self.session_note.setText(
                    "Open terminal streams the OpenCode TUI inside CelStudio. It runs in tmux, "
                    "so closing the lid only detaches; Attach OpenCode resumes it."
                )
        self.launch_btn.setEnabled(
            not self.busy and (bool(self.live) or auth.signed_in(self.cfg.active))
        )
        self.restart_btn.setEnabled(self._restart_available())
        self.launch_btn.setText(
            "Box is live - open the terminal"
            if self.live
            else "Launch on Kaggle"
        )
        if self.live and self.live.tunnel == "sshx":
            self.terminal_pill.set_state("BROWSER", "ok")
            self.terminal_hint.setText(
                "This 9-hour box uses a sshx browser terminal (no 60-minute cap). "
                "Open browser terminal to stream the TUI; run `oc` there."
            )
        elif not self.live:
            self.terminal_hint.setText(
                "The embedded terminal streams the real OpenCode TUI from your Kaggle box."
            )
        if hasattr(self, "dash_pill"):
            if self.live:
                self.dash_pill.set_state("LIVE", "ok")
                self.dash_meta.setText(
                    f"{config.accelerator_label(self.live.accelerator)} · "
                    f"{int(self.live.hours)} h · {self.live.host}"
                )
                self.dash_open.setEnabled(True)
                self.dash_files.setEnabled(ssh_mode)
            else:
                self.dash_pill.set_state("NO BOX", "idle")
                self.dash_timer.setText("00:00:00")
                self.dash_meta.setText("Launch a box to start the clock.")
                self.dash_open.setEnabled(False)
                self.dash_files.setEnabled(False)

    def _tick(self) -> None:
        self._maybe_auto_launch()
        self._maybe_cycle()
        if not self.live:
            return
        seconds = int(self.live.seconds_left)
        hours, remainder = divmod(max(0, seconds), 3600)
        minutes, secs = divmod(remainder, 60)
        self.timer_label.setText(f"{hours:02d}:{minutes:02d}:{secs:02d}")
        if hasattr(self, "dash_timer"):
            self.dash_timer.setText(f"{hours:02d}:{minutes:02d}:{secs:02d}")
        if seconds <= 0:
            self.timer_caption.setText("The box reached its timer - it is saving now.")
        else:
            self.timer_caption.setText(
                f"ends around {datetime.fromtimestamp(self.live.ends_at).strftime('%H:%M')}"
            )

    def _zen_changed(self, checked: bool) -> None:
        self.cfg.skip_opencode_zen = bool(checked)
        self._schedule_save()
        self._toast(
            "Zen key stays local - boxes use their free account."
            if checked
            else "Zen key will be synced to the box.",
            "info",
        )

    def _model_changed(self, _index: int) -> None:
        data = self.model_combo.currentData()
        if data is None:
            return
        self.cfg.model = str(data)
        self._schedule_save()
        short = self.cfg.model.split("/")[-1]
        self._toast(f"Default model → {short}. It applies to the next `oc` launch.", "info")
        self._log(f"Default model set to {self.cfg.model}")

    def _maybe_auto_launch(self) -> None:
        if self.smoke or self.live or self.busy:
            return
        if not self.cfg.auto_launch or not auth.signed_in(self.cfg.active):
            return
        now = datetime.now()
        if not config.auto_launch_due(self.cfg.auto_launch_at, now):
            return
        stamp = now.strftime("%Y-%m-%d %H:%M")
        if getattr(self, "_auto_stamp", "") == stamp:
            return
        self._auto_stamp = stamp
        self._log(f"Auto-launch at {self.cfg.auto_launch_at} - starting a box.")
        self._toast("Scheduled launch - starting your box.", "info")
        self._start()

    def _cycle_settings_changed(self) -> None:
        self.cfg.unlimited = self.unlimited_box.isChecked()
        self.cfg.unlimited_lead = int(self.unlimited_lead.value())
        self._schedule_save()
        if self.live and self.cfg.unlimited:
            left = max(0, int(self.live.seconds_left) - self.cfg.unlimited_lead * 60)
            when = time.strftime("%H:%M", time.localtime(time.time() + left))
            self._toast(f"Unlimited mode on - next recycle around {when}.", "info")

    def _maybe_cycle(self) -> None:
        """Unlimited mode: save, stop and chain a fresh box before the cap."""
        if self.smoke or not self.cfg.unlimited or self._cycle_busy:
            return
        if not self.live or self.busy:
            return
        lead = max(5, int(self.cfg.unlimited_lead or 60)) * 60
        if self.live.seconds_left > lead:
            return

        self._cycle_busy = True
        accelerator = self.live.accelerator or ""
        hours = float(self.live.hours or self.cfg.default_hours)
        lane = getattr(self.live, "lane", "batch")
        self._log(
            f"Unlimited mode: {int(self.live.seconds_left // 60)} min left - saving and recycling."
        )
        self._toast("Unlimited mode - saving and restarting your box…", "info")
        self._set_busy(True, "RECYCLING")
        cfg = self.cfg

        def job(signals: TaskSignals):
            signals.log.emit(session.request_flush(cfg))
            time.sleep(2)
            signals.log.emit(session.stop(cfg))
            time.sleep(4)
            if lane == "interactive":
                return session.start_interactive(
                    cfg,
                    hours,
                    on_stage=signals.stage.emit,
                    on_log=signals.log.emit,
                )
            return session.start(
                cfg,
                accelerator,
                hours,
                on_stage=signals.stage.emit,
                on_log=signals.log.emit,
            )

        self._run(job, self._cycle_done, self._cycle_failed)

    def _cycle_done(self, live: session.LiveSession) -> None:
        self._cycle_busy = False
        self.live = live
        self._set_busy(False, "LIVE")
        self.terminal.stop()
        self._update_session_ui()
        self._refresh_quota()
        QTimer.singleShot(900, lambda: self._attach_oc(skip_nav=True))
        self._lane_fail = 0
        self._lane_reason = ""
        QTimer.singleShot(2500, self._lane_keepalive)
        self._toast("New box is live - unlimited mode chained the session.", "ok")
        self._log("Unlimited mode: new box is live; files and chats restore from the last version.")

    def _cycle_failed(self, message: str) -> None:
        self._cycle_busy = False
        self._set_busy(False, "ERROR")
        self.cfg.unlimited = False
        if hasattr(self, "unlimited_box"):
            self.unlimited_box.setChecked(False)
        self._log(f"Unlimited mode stopped: {message}")
        self._toast(f"Auto-restart failed: {message} - mode switched off.", "error")

    def _connect(self) -> None:
        if not self.live:
            self._toast("Launch a box first.", "error")
            return
        if self.live.tunnel == "sshx":
            self._open_browser_terminal()
            return
        self._attach_oc()

    def _attach_oc(self, skip_nav: bool = False) -> None:
        if not self.live:
            self._toast("Launch a box first.", "error")
            return
        if self.live.tunnel == "sshx":
            self._open_browser_terminal()
            return
        if not skip_nav:
            self._goto(TERMINAL_INDEX)
        alias = self.live.alias or self.cfg.ssh_alias
        # Multiple viewers: reuse an idle tab, otherwise open a fresh tab so
        # switching OpenCode chats never kills the existing view.
        if self.terminal.is_running():
            view = self._add_terminal_viewer()
            title = f"Viewer {len(self._terminal_views)}"
            self.terminal_tabs.setTabText(self.terminal_tabs.indexOf(view), title)
        else:
            view = self.terminal
        self._apply_traffic_text(self._traffic_text(0, 0))
        self.terminal_pill.set_state("CONNECTING", "busy")
        session_id = self._last_chat_id(alias)
        if session_id:
            self.terminal_hint.setText(f"Resuming OpenCode session {session_id}…")
            self._log(f"Resuming OpenCode session {session_id}")
        else:
            self.terminal_hint.setText("Attaching OpenCode inside tmux on Kaggle…")
        view.start_ssh(
            alias,
            _oc_command(session_id, fps=int(getattr(self.cfg, "terminal_fps", 12) or 12)),
            reconnect_on_pause=True,
        )
        view.setFocus()

    def _last_chat_id(self, alias: str) -> str:
        try:
            payload = chats.list_chats(alias, limit=1)
        except Exception:  # noqa: BLE001 - resuming is a bonus, never a blocker
            return ""
        sessions = payload.get("sessions") or []
        return str(sessions[0].get("id") or "") if sessions else ""

    def _resume_chat(self, session_id: str) -> bool:
        """Restart the box's tmux `oc` on a specific chat and attach the terminal."""
        if not self.live:
            self._toast("Launch a box first.", "error")
            return False
        if self.live.tunnel == "sshx":
            self._open_browser_terminal()
            return False
        alias = self.live.alias or self.cfg.ssh_alias
        self._goto(TERMINAL_INDEX)
        view = self._terminal_views[0] if len(self._terminal_views) == 1 and not self.terminal.is_running() else self._add_terminal_viewer(f"Chat {session_id[:6]}")
        self._apply_traffic_text(self._traffic_text(0, 0))
        self.terminal_pill.set_state("CONNECTING", "busy")
        self.terminal_hint.setText(f"Resuming OpenCode chat {session_id}…")
        self._log(f"Resuming OpenCode chat {session_id} in the terminal")
        command = "tmux kill-session -t oc 2>/dev/null || true; " + _oc_command(
            session_id, fps=int(getattr(self.cfg, "terminal_fps", 12) or 12)
        )
        view.start_ssh(alias, command, reconnect_on_pause=True)
        view.setFocus()
        return True

    def _attach_shell(self) -> None:
        if not self.live:
            self._toast("Launch a box first.", "error")
            return
        if self.live.tunnel == "sshx":
            self._open_browser_terminal()
            return
        alias = self.live.alias or self.cfg.ssh_alias
        self._goto(TERMINAL_INDEX)
        view = self._add_terminal_viewer() if self.terminal.is_running() else self.terminal
        self.terminal_pill.set_state("CONNECTING", "busy")
        self.terminal_hint.setText("Opening a bash shell on the box…")
        view.start_ssh(alias, SHELL_COMMAND)
        view.setFocus()

    def _disconnect_terminal(self) -> None:
        self.terminal.stop()
        self.terminal_pill.set_state("DISCONNECTED", "idle")
        self.disconnect_btn.setEnabled(False)
        for button in (
            getattr(self, "pause_btn", None),
            getattr(self, "fill_pause", None),
        ):
            if button is not None:
                button.setText("⏸  Pause stream")
                button.setEnabled(False)
        self.terminal_hint.setText(
            "View closed. The remote tmux session and OpenCode keep running; Attach OpenCode resumes."
        )

    # ------------------------------------------------------------------ focus

    def _toggle_focus(self, force: bool | None = None, fullscreen: bool = True) -> None:
        """Edge-to-edge, terminal only: nothing but OpenCode on screen.

        ``fullscreen=True`` (F11) is a real fullscreen window; ``fullscreen=False``
        (the Fill button) maximises a normal window instead, so Alt-Tab, the
        taskbar and every other window stay reachable.
        """
        fullscreen = bool(fullscreen)
        want = (not self._focus_mode) if force is None else bool(force)
        if want == self._focus_mode:
            if not want or self._focus_fullscreen == fullscreen:
                return
            # Already edge-to-edge: just swap fullscreen <-> maximised.
            self._focus_fullscreen = fullscreen
            if callable(getattr(self, "_embedded_focus_callback", None)):
                self._embedded_focus_callback(True, fullscreen)
            elif fullscreen:
                self.showFullScreen()
            else:
                self.showMaximized()
            if fullscreen:
                self.exit_focus.setText("\u2921   Exit Fullscreen  \u00b7  F11")
                self._toast("Now real fullscreen - F11 to come back.", "info")
            else:
                self.exit_focus.setText("\u2921   Exit Fullscreen  \u00b7  Alt-Tab works")
                self._toast("Fill mode - maximized, not fullscreen.", "info")
            self.exit_focus.show()
            self.exit_focus.raise_()
            self._place_exit()
            self.terminal.sync_size()
            QTimer.singleShot(250, self.terminal.sync_size)
            return
        self._focus_mode = want

        if want:
            self._focus_fullscreen = fullscreen
            self._focus_restore = (self.stack.currentIndex(), self.isMaximized())
            if self.live and self.live.tunnel != "sshx" and not self.terminal.is_running():
                self._attach_oc(skip_nav=True)
            self._goto(TERMINAL_INDEX)
            self._set_chrome(False)
            if callable(getattr(self, "_embedded_focus_callback", None)):
                self._embedded_focus_callback(True, fullscreen)
            elif fullscreen:
                self.showFullScreen()
            else:
                self.showMaximized()
            if fullscreen:
                self.exit_focus.setText("\u2921   Exit Fullscreen  \u00b7  F11")
                self._toast("Fullscreen mode - F11 or the button brings the rest back.", "info")
            else:
                self.exit_focus.setText("\u2921   Exit Fullscreen  \u00b7  Alt-Tab works")
                self._toast("Fill mode - maximized, not fullscreen. Alt-Tab still works.", "info")
            self.exit_focus.show()
            self.exit_focus.raise_()
            self._place_exit()
            self.terminal.setFocus()
            self.terminal.sync_size()
            QTimer.singleShot(250, self.terminal.sync_size)
            return

        self._set_chrome(True)
        self.exit_focus.hide()
        self.exit_focus.setText("\u2921   Exit Fullscreen  \u00b7  F11")
        restore = self._focus_restore
        self._focus_restore = None
        if callable(getattr(self, "_embedded_focus_callback", None)):
            self._embedded_focus_callback(False, False)
        elif restore and restore[1]:
            self.showMaximized()
        else:
            self.showNormal()
        if restore:
            self._goto(restore[0])
        QTimer.singleShot(250, self.terminal.sync_size)

    def _set_chrome(self, visible: bool) -> None:
        self.sidebar.setVisible(visible)
        self.header_widget.setVisible(visible)
        if hasattr(self, "focus_dock"):
            self.focus_dock.setVisible(not visible)
            if not visible:
                self.focus_dock.raise_()
                self._place_exit()
            if hasattr(self, "focus_nav_btn"):
                self.focus_nav_btn.setVisible(not visible)
                if not visible:
                    self.focus_nav_btn.raise_()
                    self._place_focus_nav()
        else:
            if hasattr(self, "fill_net"):
                self.fill_net.setVisible(not visible)
            if hasattr(self, "fill_pause"):
                self.fill_pause.setVisible(not visible)
        if hasattr(self, "focus_drop"):
            self._focus_dragging = False
            self.focus_drop.set_hot(False)
            self.focus_drop.hide()
        if not visible and hasattr(self, "fill_net") and not hasattr(self, "focus_dock"):
            self.fill_net.raise_()
            if hasattr(self, "fill_pause"):
                self.fill_pause.raise_()
            self._place_fill_net()
        if hasattr(self, "term_chrome"):
            self.term_chrome.setVisible(visible)
            self.terminal_hint.setVisible(visible)
        margins = (22, 22, 22, 22) if visible else (0, 0, 0, 0)
        self._root_layout.setContentsMargins(*margins)
        self._root_layout.setSpacing(18 if visible else 0)
        if hasattr(self, "term_card"):
            if visible:
                self.term_card.setObjectName("glass")
                self.term_card.body.setContentsMargins(*self._term_margins)
            else:
                self.term_card.setObjectName("focus")
                self.term_card.body.setContentsMargins(0, 0, 0, 0)
            repolish(self.term_card)

    def _place_exit(self) -> None:
        if hasattr(self, "focus_dock") and self.focus_dock is not None:
            self.focus_dock.adjustSize()
            if not getattr(self.focus_dock, "user_positioned", False):
                self.focus_dock.move_to_default()
            else:
                self.focus_dock.clamp_to_parent()
            self._place_focus_nav()
            return
        if not hasattr(self, "exit_focus"):
            return
        self.exit_focus.adjustSize()
        x = max(12, self.wall.width() - self.exit_focus.width() - 18)
        self.exit_focus.move(x, 16)
        self._place_fill_net()

    def _place_fill_net(self) -> None:
        """Keep the network badge top-right, left of the exit pill."""
        if hasattr(self, "focus_dock") and self.focus_dock is not None:
            if self.focus_dock.isVisible():
                self.focus_dock.clamp_to_parent()
            return
        if not hasattr(self, "fill_net"):
            return
        self.fill_net.adjustSize()
        top = 16
        x = self.wall.width() - self.fill_net.width() - 18
        if self.exit_focus.isVisible():
            x = self.exit_focus.x() - self.fill_net.width() - 10
            top = self.exit_focus.y() + max(0, (self.exit_focus.height() - self.fill_net.height()) // 2)
        if x < 12:
            x = max(12, self.wall.width() - self.fill_net.width() - 18)
            top = 16 + self.exit_focus.height() + 8 if self.exit_focus.isVisible() else 16
        self.fill_net.move(x, top)
        if hasattr(self, "fill_pause"):
            self.fill_pause.adjustSize()
            px = x - self.fill_pause.width() - 10
            ptop = top + max(0, (self.fill_net.height() - self.fill_pause.height()) // 2)
            if px < 12:
                px = max(12, x)
                ptop = top + self.fill_net.height() + 8
            self.fill_pause.move(px, ptop)

    def _terminal_started(self) -> None:
        self._stop_alert_watcher()
        self.terminal_pill.set_state("CONNECTED", "ok")
        self.terminal_hint.setText(
            "Streaming the Kaggle terminal. `oc` lives in tmux; Disconnect only closes this view. Rate limits/errors pop a desktop alert."
        )
        self.disconnect_btn.setEnabled(True)
        for button in (
            getattr(self, "pause_btn", None),
            getattr(self, "fill_pause", None),
        ):
            if button is not None:
                button.setText("⏸  Pause stream")
                button.setEnabled(True)

    @staticmethod
    def _traffic_tooltip() -> str:
        return (
            "Bytes of decompressed TUI stream carried by the embedded SSH terminal since "
            "this attach (SSH -C compresses the wire; model/tool traffic stays on Kaggle). "
            "Pause detaches OpenCode: zero TUI traffic until Resume reattaches."
        )

    @staticmethod
    def _traffic_size(count: int) -> str:
        value = max(0.0, float(count))
        for unit in ("B", "KB", "MB", "GB"):
            if value < 1024:
                return f"{value:.0f} {unit}" if unit == "B" else f"{value:.1f} {unit}"
            value /= 1024
        return f"{value:.1f} TB"

    @classmethod
    def _traffic_text(
        cls, rx: int, tx: int, elapsed: float = 0.0, paused: bool = False
    ) -> str:
        text = f"SSH stream ↓ {cls._traffic_size(rx)} · ↑ {cls._traffic_size(tx)}"
        if elapsed and elapsed > 0:
            mbh = (rx + tx) / 1048576 / (elapsed / 3600)
            text += f" · avg {mbh:.1f} MB/h"
        if paused:
            text += " · paused"
        return text

    def _apply_traffic_text(self, text: str) -> None:
        if hasattr(self, "traffic_label"):
            self.traffic_label.setText(text)
        if hasattr(self, "fill_net"):
            self.fill_net.setText(text)
            if self.fill_net.isVisible():
                self._place_fill_net()

    def _toggle_stream_pause(self, *_args) -> None:
        self.terminal.toggle_pause()

    def _stream_paused_changed(self, paused: bool) -> None:
        label = "▶  Resume stream" if paused else "⏸  Pause stream"
        tip = (
            "Reattach the OpenCode stream over SSH and repaint its current screen"
            if paused
            else (
                "Detach the OpenCode stream while it keeps running in tmux on the box - "
                "zero TUI traffic while paused; Resume reattaches. "
                "An idle box-side watcher alerts on rate limits/errors."
            )
        )
        for button in (
            getattr(self, "pause_btn", None),
            getattr(self, "fill_pause", None),
        ):
            if button is not None:
                button.setText(label)
                button.setToolTip(tip)
                button.setEnabled(self.terminal.is_running())
        if hasattr(self, "terminal_hint"):
            if paused:
                if getattr(self.terminal, "is_detached", lambda: False)():
                    self.terminal_hint.setText(
                        "Stream paused - TUI SSH detached, so zero TUI bytes cross the link. "
                        "OpenCode keeps running in tmux; Resume reattaches. The box-side "
                        "watcher stays idle and only sends on rate limits/errors."
                    )
                else:
                    self.terminal_hint.setText(
                        "Stream paused - no TUI reads; clicking Resume stream continues."
                    )
            elif self.terminal.is_running():
                self.terminal_hint.setText(
                    "Streaming the Kaggle terminal. `oc` lives in tmux; Disconnect only closes this view. Rate limits/errors pop a desktop alert."
                )
        if hasattr(self, "terminal_pill"):
            if paused:
                self.terminal_pill.set_state("PAUSED", "warn")
            elif self.terminal.is_running():
                self.terminal_pill.set_state("CONNECTED", "ok")
            else:
                self.terminal_pill.set_state("DISCONNECTED", "idle")
        elapsed = 0.0
        if self.terminal.started_at:
            elapsed = max(1.0, time.time() - self.terminal.started_at)
        self._apply_traffic_text(
            self._traffic_text(
                self.terminal.rx_bytes,
                self.terminal.tx_bytes,
                elapsed,
                paused=paused or self.terminal.is_paused(),
            )
        )
        if paused and getattr(self.terminal, "is_detached", lambda: False)():
            self._start_alert_watcher()
        else:
            self._stop_alert_watcher()

    def _update_traffic(self, rx: int, tx: int) -> None:
        if not hasattr(self, "traffic_label"):
            return
        if self.terminal.is_paused():
            return
        elapsed = max(1.0, time.time() - self.terminal.started_at)
        self._apply_traffic_text(self._traffic_text(rx, tx, elapsed))

    def _terminal_finished(self, _code: int) -> None:
        self._stop_alert_watcher()
        self.terminal_pill.set_state("DISCONNECTED", "idle")
        self.disconnect_btn.setEnabled(False)
        for button in (
            getattr(self, "pause_btn", None),
            getattr(self, "fill_pause", None),
        ):
            if button is not None:
                button.setText("⏸  Pause stream")
                button.setEnabled(False)
        self.terminal_hint.setText(
            "Terminal closed. The remote tmux session (and OpenCode) keeps running; Attach OpenCode resumes."
        )

    # ------------------------------------------------------------------ alerts

    def _terminal_attention(self, kind: str, message: str) -> None:
        """Rate limit / auth / provider errors surfaced by the PTY scanner."""
        title, advice, tone = ATTENTION_META.get(
            kind,
            (
                "OpenCode needs attention",
                "Open CelStudio and check the terminal.",
                "warn",
            ),
        )
        detail = " ".join(str(message or "").split())
        if len(detail) > 180:
            detail = detail[:177].rstrip() + "…"
        self._log(f"Attention · {title}: {detail or 'no details'}")
        self._toast(f"{title} - {detail}" if detail else title, tone)
        QApplication.alert(self, 7000)
        self._notify_desktop(title, f"{detail}\n\n{advice}" if detail else advice)

    def _notify_desktop(self, title: str, body: str) -> None:
        """Best-effort native notification: notify-send, osascript, or tray."""
        if sys.platform.startswith("linux"):
            sender = shutil.which("notify-send")
            if sender:
                try:
                    subprocess.Popen(
                        [
                            sender,
                            "--app-name=CelStudio",
                            "--urgency=normal",
                            "--expire-time=12000",
                            "--icon=dialog-warning",
                            title,
                            body,
                        ],
                        stdout=subprocess.DEVNULL,
                        stderr=subprocess.DEVNULL,
                        start_new_session=True,
                    )
                    return
                except OSError:
                    pass
        elif sys.platform == "darwin":
            osascript = shutil.which("osascript")
            if osascript:
                script = (
                    f"display notification {json.dumps(body)} "
                    f"with title {json.dumps(title)} sound name \"Glass\""
                )
                try:
                    subprocess.Popen(
                        [osascript, "-e", script],
                        stdout=subprocess.DEVNULL,
                        stderr=subprocess.DEVNULL,
                        start_new_session=True,
                    )
                    return
                except OSError:
                    pass
        tray = self._ensure_tray()
        if tray is not None:
            tray.showMessage(
                title,
                body,
                QSystemTrayIcon.MessageIcon.Warning,
                15000,
            )

    def _ensure_tray(self) -> QSystemTrayIcon | None:
        if self._tray is not None:
            return self._tray
        if not QSystemTrayIcon.isSystemTrayAvailable():
            return None
        icon = self.windowIcon()
        if icon.isNull():
            icon = self.style().standardIcon(
                QStyle.StandardPixmap.SP_MessageBoxWarning
            )
        tray = QSystemTrayIcon(icon, self)
        tray.setToolTip("CelStudio Kaggle - KColab")
        tray.messageClicked.connect(self._open_alert_from_notification)
        tray.activated.connect(self._tray_activated)
        tray.show()
        self._tray = tray
        return tray

    def _tray_activated(self, reason) -> None:
        if reason in (
            QSystemTrayIcon.ActivationReason.Trigger,
            QSystemTrayIcon.ActivationReason.DoubleClick,
        ):
            self._focus_from_notification()

    def _focus_from_notification(self) -> None:
        self.showNormal()
        self.raise_()
        self.activateWindow()
        if hasattr(self, "stack"):
            self._goto(TERMINAL_INDEX)
        if hasattr(self, "terminal"):
            self.terminal.setFocus(Qt.OtherFocusReason)

    def _open_alert_from_notification(self) -> None:
        if hasattr(self, "terminal") and self.terminal.is_paused():
            self.terminal.resume_stream()
        self._focus_from_notification()

    # ------------------------------------------------------------------ paused alert watcher

    def _alert_script(self) -> str:
        """Remote loop: inspect the local tmux pane and emit only on matches.

        It prints nothing while OpenCode is quiet, so a paused session costs
        zero payload (just the SSH keepalive) until a rate limit/error appears.
        """
        return (
            "trap 'exit 0' HUP TERM INT; "
            "export LANG=C.UTF-8; export LC_ALL=C.UTF-8; "
            'export PATH="$PATH:/usr/local/bin:/usr/bin:/bin"; '
            "last=''; cooldown=0; "
            "while true; do "
            'if [ "$cooldown" -le 0 ]; then '
            "line=$(tmux capture-pane -p -t oc 2>/dev/null | "
            "grep -aiE 'rate.?limit|too many requests|429|quota|credits?|"
            "overloaded|service unavailable|bad gateway|AI_APICallError|"
            "APICallError|invalid.?api.?key|authentication|unauthorized|401|"
            "timed.?out|connection (refused|reset|closed)|no provider|"
            "model not found|billing|resource.?exhausted|usage limit' | "
            "tail -n 1); "
            'if [ -n "$line" ]; then '
            'if [ "$line" != "$last" ]; then '
            "printf 'KCOLAB_ALERT %s\\n' \"$line\"; "
            'last="$line"; cooldown=8; '
            "fi; "
            "else last=''; fi; "
            "fi; "
            'if [ "$cooldown" -gt 0 ]; then cooldown=$((cooldown - 1)); fi; '
            "sleep 2; "
            "done"
        )

    def _alert_ssh_argv(self, alias: str) -> list[str]:
        encoded = base64.b64encode(self._alert_script().encode("utf-8")).decode("ascii")
        return [
            shutil.which("ssh") or "ssh",
            "-tt",
            "-o",
            "BatchMode=yes",
            "-o",
            "ConnectTimeout=10",
            "-o",
            "ServerAliveInterval=60",
            "-o",
            "ServerAliveCountMax=3",
            alias,
            f"printf %s {encoded} | base64 -d | sh",
        ]

    def _start_alert_watcher(self) -> None:
        live = getattr(self, "live", None)
        if live is None or getattr(live, "tunnel", "") == "sshx":
            return
        alias = getattr(live, "alias", "") or self.cfg.ssh_alias
        if not alias or getattr(self, "_alert_proc", None) is not None:
            return
        proc = QProcess(self)
        self._alert_proc = proc
        self._alert_buf = ""
        self._alert_started_at = time.time()
        argv = self._alert_ssh_argv(alias)
        proc.setProgram(argv[0])
        proc.setArguments(argv[1:])
        proc.setStandardErrorFile(QProcess.nullDevice())
        proc.setStandardInputFile(QProcess.nullDevice())
        proc.readyReadStandardOutput.connect(self._alert_ready)
        proc.finished.connect(self._alert_finished)
        proc.errorOccurred.connect(self._alert_error)
        proc.start()

    def _alert_ready(self) -> None:
        proc = getattr(self, "_alert_proc", None)
        if proc is None:
            return
        chunk = bytes(proc.readAllStandardOutput()).decode("utf-8", "replace")
        if chunk:
            self._consume_alert_output(chunk)

    def _consume_alert_output(self, chunk: str) -> None:
        self._alert_buf = (getattr(self, "_alert_buf", "") + chunk)[-32768:]
        marker = "KCOLAB_ALERT "
        while "\n" in self._alert_buf:
            line, self._alert_buf = self._alert_buf.split("\n", 1)
            line = line.strip()
            if line.startswith(marker):
                message = line[len(marker):].strip()
                if message and hasattr(self, "terminal"):
                    self.terminal.report_attention_text(message)

    def _alert_finished(self, *_args) -> None:
        proc = getattr(self, "_alert_proc", None)
        if proc is None:
            return
        try:
            chunk = bytes(proc.readAllStandardOutput()).decode("utf-8", "replace")
        except RuntimeError:
            chunk = ""
        if chunk:
            self._consume_alert_output(chunk)
        self._alert_proc = None
        self._alert_buf = ""
        try:
            proc.deleteLater()
        except RuntimeError:
            pass
        if (
            hasattr(self, "terminal")
            and self.terminal.is_paused()
            and getattr(self.terminal, "is_detached", lambda: False)()
        ):
            delay = 2000 if time.time() - self._alert_started_at > 5 else 15000
            QTimer.singleShot(delay, self._ensure_alert_watcher)

    def _ensure_alert_watcher(self) -> None:
        if (
            hasattr(self, "terminal")
            and self.terminal.is_paused()
            and getattr(self.terminal, "is_detached", lambda: False)()
            and getattr(self, "live", None) is not None
        ):
            self._start_alert_watcher()

    def _alert_error(self, error) -> None:
        if error != QProcess.ProcessError.FailedToStart:
            return
        proc = getattr(self, "_alert_proc", None)
        if proc is None:
            return
        self._alert_proc = None
        self._alert_buf = ""
        try:
            proc.deleteLater()
        except RuntimeError:
            pass
        QTimer.singleShot(15000, self._ensure_alert_watcher)

    def _stop_alert_watcher(self) -> None:
        proc = getattr(self, "_alert_proc", None)
        self._alert_proc = None
        self._alert_buf = ""
        if proc is None:
            return
        for signal_obj, slot in (
            (proc.readyReadStandardOutput, self._alert_ready),
            (proc.finished, self._alert_finished),
            (proc.errorOccurred, self._alert_error),
        ):
            try:
                signal_obj.disconnect(slot)
            except (RuntimeError, TypeError):
                pass
        try:
            if proc.state() != QProcess.ProcessState.NotRunning:
                proc.terminate()
                if not proc.waitForFinished(250):
                    proc.kill()
                    proc.waitForFinished(250)
            proc.deleteLater()
        except RuntimeError:
            pass

    def _open_browser_terminal(self) -> None:
        url = getattr(self.live, "url", "") if self.live else ""
        if url:
            QDesktopServices.openUrl(QUrl(url))
            self._toast("Browser terminal opened.", "ok")
        else:
            self._toast("No browser terminal URL for this box.", "error")

    def _copy_ssh(self) -> None:
        if not self.live:
            return
        if self.live.tunnel == "sshx" and getattr(self.live, "url", ""):
            QApplication.clipboard().setText(self.live.url)
            self._toast("Browser terminal URL copied.", "info")
            return
        command = f"ssh {self.live.alias or self.cfg.ssh_alias}"
        QApplication.clipboard().setText(command)
        self._toast("SSH command copied.", "info")

    def _sync_opencode(self) -> None:
        if not self.live:
            self._toast("Launch a box first.", "error")
            return
        if self.live.tunnel == "sshx":
            self._toast("The config is baked into this browser-terminal box.", "info")
            return
        alias = self.live.alias or self.cfg.ssh_alias
        self._log("Syncing OpenCode config to the box…")

        def job(signals: TaskSignals):
            signals.stage.emit("sync")
            return opencode_sync.push(
                alias,
                model=self.cfg.model,
                skip_opencode=self.cfg.skip_opencode_zen,
                on_log=signals.log.emit,
            )

        self._run(job, self._sync_done, self._sync_failed)

    def _sync_done(self, result: dict) -> None:
        github = " · GitHub attached" if result.get("github") else ""
        keys = " · keys verified" if result.get("auth") else ""
        accounts = result.get("credentials") or 0
        creds = f" · {accounts} SandBase accounts" if accounts else ""
        antigravity = result.get("antigravity_accounts") or 0
        if antigravity:
            plural = "account" if antigravity == 1 else "accounts"
            antigravity_text = f" · {antigravity} Antigravity {plural}"
        elif result.get("antigravity"):
            antigravity_text = " · Antigravity ready"
        else:
            antigravity_text = ""
        self._toast(
            f"OpenCode synced - {result.get('providers', 0)} providers, "
            f"{result.get('model', 'default model')}{keys}{creds}{antigravity_text}{github}",
            "ok",
        )
        self._update_session_ui()

    def _sync_failed(self, message: str) -> None:
        self._toast(f"Config sync failed: {message}", "error")
        self._log(f"Config sync failed: {message}")

    def _run_task(self) -> None:
        if not self.live:
            self._toast("Launch a box first.", "error")
            return
        if self.live.tunnel == "sshx":
            self._toast("Headless tasks need SSH; run `opencode run` in the browser terminal.", "info")
            return
        task = self.task_input.text().strip()
        if not task:
            self._toast("Type a task first.", "error")
            return
        encoded = base64.b64encode(task.encode("utf-8")).decode("ascii")
        remote = (
            f"echo {encoded} | base64 -d > /kaggle/working/.kcolab/task.txt && "
            'oct "$(cat /kaggle/working/.kcolab/task.txt)"'
        )
        self._run_remote(remote, "task")
        self.task_input.clear()
        self.task_hint.setText("Task queued in tmux. The log path appears in the console below.")
        self._log("Headless task queued: " + task[:160])

    def _run_remote(self, remote_command: str, label: str) -> None:
        if not self.live:
            return
        process = QProcess(self)
        process.setProcessChannelMode(QProcess.ProcessChannelMode.MergedChannels)
        process.readyReadStandardOutput.connect(lambda p=process: self._read_process(p))
        process.finished.connect(
            lambda code, _status, p=process, name=label: self._process_done(p, name, code)
        )
        self._procs.add(process)
        alias = self.live.alias or self.cfg.ssh_alias
        process.start("ssh", [alias, "bash", "-lc", remote_command])

    def _read_process(self, process: QProcess) -> None:
        raw = bytes(process.readAllStandardOutput())
        if raw:
            text = raw.decode("utf-8", "replace")
            self._append(self.session_console, text)
            self._append(self.console, text)

    def _process_done(self, process: QProcess, label: str, code: int) -> None:
        self._procs.discard(process)
        self._append(self.session_console, f"\n[{label}] exited {code}\n")

    # ------------------------------------------------------------------ quota

    def _refresh_quota(self) -> None:
        if not auth.signed_in(self.cfg.active):
            self.quota_note.setText("Sign in to read your weekly quota.")
            return

        def job(signals: TaskSignals):
            return session.quota(self.cfg)

        self._run(job, self._quota_done, self._quota_failed)

    def _quota_done(self, data: dict) -> None:
        self.quota_data = data
        summary = quota.summarize(data)
        gpu = summary["gpu"]
        tpu = summary["tpu"]

        self.gpu_ring.set_data(gpu["used"], gpu["total"])
        self.tpu_ring.set_data(tpu["used"], tpu["total"])
        self.big_gpu.set_data(gpu["used"], gpu["total"])
        self.big_tpu.set_data(tpu["used"], tpu["total"])

        parts = []
        if gpu["total"]:
            parts.append(f"GPU {gpu['used'] or 0:.1f} / {gpu['total']:.0f} h")
        else:
            parts.append("GPU quota: see raw JSON")
        if tpu["total"]:
            parts.append(f"TPU {tpu['used'] or 0:.1f} / {tpu['total']:.0f} h")
        else:
            parts.append("TPU quota: see raw JSON")
        text = " · ".join(parts)
        self.quota_note.setText(text)
        self.quota_details.setText(text + "\nResets Saturday 00:00 UTC. Quota is charged per account.")
        self.raw_quota.setPlainText(json.dumps(data, indent=2)[:40000])

    def _quota_failed(self, message: str) -> None:
        self.quota_note.setText(f"Quota unavailable: {message[:90]}")
        self._log(f"Quota unavailable: {message}")

    def _toggle_raw(self) -> None:
        visible = not self.raw_quota.isVisible()
        self.raw_quota.setVisible(visible)
        self.raw_toggle.setText("Hide raw JSON" if visible else "Show raw JSON")

    # ------------------------------------------------------------------ settings

    def _apply_tailscale_info(self, info: dict) -> None:
        if not hasattr(self, "ts_status") or not hasattr(self, "ts_signin_btn"):
            return
        summary = str(info.get("summary") or "Tailscale: checking…")
        if info.get("signed_in"):
            summary += " · private tailnet ready"
        if info.get("has_auth_key"):
            summary += " · auto-auth key saved"
        self.ts_status.setText(summary)
        partial = bool(info.get("partial_bytes"))
        if not info.get("installed"):
            self.ts_signin_btn.setText("Resume Tailscale download" if partial else "Install Tailscale")
        elif not info.get("signed_in"):
            self.ts_signin_btn.setText("Sign in to Tailscale")
        else:
            self.ts_signin_btn.setText("Recheck Tailscale")
        if hasattr(self, "ts_key_btn"):
            self.ts_key_btn.setText(
                "Update auto-auth key" if info.get("has_auth_key") else "Set auto-auth key"
            )
        self.ts_signin_btn.setEnabled(True)
        self._ts_signed_in = bool(info.get("signed_in"))

    def _poll_tailscale_status(self) -> None:
        """Detect a browser Tailscale sign-in even after the task timed out."""
        if not hasattr(self, "ts_status") or self.smoke:
            return
        was_signed_in = bool(getattr(self, "_ts_signed_in", False))
        info = tailscale.status_info(timeout=1.0)
        self._apply_tailscale_info(info)
        ip = str(info.get("ip") or "")
        if info.get("signed_in") and not was_signed_in and ip and not self.busy:
            self._log(f"Tailscale signed in automatically · {ip}")
            self._toast(f"Tailscale signed in · {ip} 🎀", "ok")

    def _update_connection_status(self) -> None:
        found = cloudflared.find()
        self.cf_status.setText(
            f"cloudflared: {found}" if found else "cloudflared: not installed yet (downloads on first launch)"
        )
        if hasattr(self, "ts_status") and hasattr(self, "ts_signin_btn"):
            info = tailscale.status_info(timeout=1.5)
            self._apply_tailscale_info(info)
        key = sshcfg.key_path(self.cfg.ssh_key)
        self.key_status.setText(
            f"SSH key: {key}" if key.exists() else "SSH key: will be generated on first launch"
        )

    def _install_cloudflared(self) -> None:
        if self.busy:
            return
        self._set_busy(True, "DOWNLOADING")
        self._log("Downloading cloudflared…")

        def job(signals: TaskSignals):
            signals.stage.emit("cloudflared")
            return str(cloudflared.install())

        self._run(job, self._cloudflared_done, self._cloudflared_failed)

    def _cloudflared_done(self, path: str) -> None:
        self._set_busy(False, "READY")
        self._update_connection_status()
        self._toast("cloudflared installed.", "ok")
        self._log(f"cloudflared ready: {path}")

    def _cloudflared_failed(self, message: str) -> None:
        self._set_busy(False, "ERROR")
        self._toast(f"cloudflared download failed: {message}", "error")
        self._log(f"cloudflared failed: {message}")

    def _tailscale_signin(self) -> None:
        if self.busy:
            return
        self._set_busy(True, "TAILSCALE")
        self._log("Preparing Tailscale on this PC (userspace, no admin required)…")

        def job(signals: TaskSignals):
            def on_login_url(url: str) -> bool:
                opened = tailscale.open_url(url)
                if opened:
                    signals.log.emit(
                        "Tailscale sign-in page opened in a new browser tab - approve "
                        "this PC there (not just the admin Machines page); CelStudio "
                        "detects sign-in automatically."
                    )
                return opened

            return tailscale.ensure_ready(
                on_log=signals.log.emit,
                on_login_url=on_login_url,
            )

        self._run(job, self._tailscale_done, self._tailscale_failed)

    def _tailscale_done(self, ip: str) -> None:
        self._set_busy(False, "READY")
        self._update_connection_status()
        self._toast(f"Tailscale signed in · {ip} 🎀", "ok")
        self._log(f"Tailscale ready on this PC: {ip}")

    def _tailscale_failed(self, message: str) -> None:
        self._set_busy(False, "ERROR")
        self._update_connection_status()
        self._toast(f"Tailscale sign-in failed: {message}", "error")
        self._log(f"Tailscale failed: {message}")

    def _configure_tailscale_key(self) -> None:
        """Open Tailscale's keys page and save one reusable box auth key (0600)."""
        tailscale.open_url(tailscale.KEYS_URL)
        from PySide6.QtWidgets import QInputDialog, QLineEdit

        key, ok = QInputDialog.getText(
            self,
            "Tailscale box auto-auth key",
            "In the Tailscale tab that just opened:\n"
            "1. Click Generate auth key\n"
            "2. Turn ON Reusable + Ephemeral\n"
            "3. Paste the tskey-… key here once (saved locally, mode 0600):\n\n"
            "Leave empty and press OK to clear the saved key.",
            QLineEdit.EchoMode.Password,
        )
        if not ok:
            return
        cleaned = key.strip()
        if not cleaned:
            tailscale.clear_auth_key()
            self._update_connection_status()
            self._log("Tailscale auto-auth key cleared.")
            self._toast("Tailscale auto-auth key cleared.", "info")
            return
        try:
            tailscale.save_auth_key(cleaned)
        except KcolabError as error:
            self._toast(error.pretty(), "error")
            self._log(f"Tailscale auto-auth key rejected: {error.pretty()}")
            return
        self._update_connection_status()
        self._log("Tailscale auto-auth key saved locally (mode 0600) - boxes sign in silently now.")
        self._toast("Tailscale auto-auth key saved 🎀", "ok")

    def _doctor(self) -> None:
        def job(signals: TaskSignals):
            return session.doctor(self.cfg)

        self._run(job, self._doctor_done, self._doctor_failed)

    def _doctor_done(self, checks: list[dict]) -> None:
        lines = []
        for check in checks:
            mark = "✓" if check["ok"] else "✗"
            lines.append(f"{mark}  {check['label']}: {check['detail']}")
        box = QMessageBox(self)
        box.setWindowTitle("KColab doctor")
        box.setText("Environment check")
        box.setInformativeText("\n".join(lines))
        box.setDetailedText("\n".join(lines))
        box.exec()

    def _doctor_failed(self, message: str) -> None:
        self._toast(f"Doctor failed: {message}", "error")

    def _save_settings(self) -> None:
        notebook = self.notebook_edit.text().strip()
        alias = self.alias_edit.text().strip()
        if notebook and not config.NOTEBOOK_RE.match(notebook):
            self._toast("Notebook must look like owner/notebook-slug.", "error")
            return
        if not config.ALIAS_RE.match(alias):
            self._toast("SSH alias may use letters, digits, dots, dashes and underscores.", "error")
            return

        self._check_external_settings()
        self._sync_cfg_from_ui()
        self._save_ready = True
        self._persist_settings()

        self._apply_theme()
        self._select_accelerator(self.cfg.default_accelerator)
        self.hours_slider.setValue(int(self.cfg.default_hours))
        self.hours_value.setText(f"{int(self.cfg.default_hours)} h")
        self._update_connection_status()
        if hasattr(self, "files_page") and self.live and self.live.tunnel != "sshx":
            self.files_page.set_target(self.live.alias or self.cfg.ssh_alias, True)

        if self.live and self.live.alias != alias:
            try:
                self.live.alias = alias
                if self.live.tunnel == "sshx":
                    sshcfg.clear_block()
                else:
                    session._apply_ssh(
                        self.cfg, self.live.host, self.live.port, self.live.tunnel
                    )
                session.save_state(self.live)
            except Exception as error:  # noqa: BLE001
                self._log(f"Could not rewrite SSH config: {error}")

        self._toast("Settings saved 🎀", "ok")

    # ------------------------------------------------------------------ frame

    def _set_busy(self, busy: bool, status: str = "") -> None:
        self.busy = busy
        if busy and status == "QUEUED":
            self._waiting_queue = True
        elif not busy:
            self._waiting_queue = False
        self.launch_btn.setEnabled(
            not busy and (bool(self.live) or auth.signed_in(self.cfg.active))
        )
        if hasattr(self, "restart_btn"):
            self.restart_btn.setEnabled(self._restart_available())
        self.login_btn.setEnabled(not busy)
        self.settings_login_btn.setEnabled(not busy)
        self._sync_checkpoint_button()
        if status:
            tones = {
                "LIVE": "ok",
                "READY": "ok",
                "BOOTING": "busy",
                "QUEUED": "busy",
                "RESTARTING": "busy",
                "SIGNING IN": "busy",
                "STOPPING": "busy",
                "RECYCLING": "busy",
                "DOWNLOADING": "busy",
                "ERROR": "error",
                "NO LOGIN": "warn",
                "OFFLINE": "warn",
            }
            self.header_pill.set_state(status, tones.get(status, "idle"))

    def _goto(self, index: int) -> None:
        if 0 <= index < self.stack.count():
            self.stack.setCurrentIndex(index)
            self.nav_buttons[index].setChecked(True)
            self.page_title.setText(PAGE_META[index][0])
            self.page_sub.setText(PAGE_META[index][1])
            if index == SETTINGS_INDEX and hasattr(self, "desktop_status"):
                QTimer.singleShot(250, self._desktop_refresh)
            if (
                index == TERMINAL_INDEX
                and self.live
                and self.live.tunnel != "sshx"
                and not self.terminal.is_running()
            ):
                QTimer.singleShot(60, lambda: self._attach_oc(skip_nav=True))
            if index == FILES_INDEX and hasattr(self, "files_page"):
                self.files_page.maybe_refresh()
            if index == GIT_INDEX and hasattr(self, "git_page"):
                self.git_page.maybe_refresh()
            if index == CHATS_INDEX and hasattr(self, "chats_page"):
                self.chats_page.maybe_refresh()
            self._schedule_save()

    def _restore_page(self) -> None:
        try:
            index = int(self._ui_settings.get("page_index", 0))
        except (TypeError, ValueError):
            index = 0
        if 0 <= index < self.stack.count():
            self.stack.setCurrentIndex(index)
            self.nav_buttons[index].setChecked(True)
            self.page_title.setText(PAGE_META[index][0])
            self.page_sub.setText(PAGE_META[index][1])
            if index == FILES_INDEX and hasattr(self, "files_page"):
                self.files_page.maybe_refresh()
            elif index == GIT_INDEX and hasattr(self, "git_page"):
                self.git_page.maybe_refresh()
            elif index == CHATS_INDEX and hasattr(self, "chats_page"):
                self.chats_page.maybe_refresh()

    def _toast(self, text: str, tone: str = "ok") -> None:
        if not hasattr(self, "toast"):
            return
        for anim in (getattr(self, "_toast_anim", None), getattr(self, "_toast_move_anim", None)):
            try:
                if anim is not None:
                    anim.stop()
            except Exception:
                pass
        self.toast.setText(text)
        self.toast.setProperty("tone", tone)
        repolish(self.toast)
        self.toast.adjustSize()
        self._place_toast()
        self._toast_effect.setOpacity(0.0)
        self.toast.show()
        self.toast.raise_()
        self._fade_toast(0.0, 1.0, 180)
        self._toast_timer.start(4200)

    def _hide_toast(self) -> None:
        if hasattr(self, "toast") and self.toast.isVisible():
            self._animate_toast_out(260)

    def _dismiss_toast_clicked(self) -> None:
        """Click = immediate but animated fade + gentle downward slide."""
        if not hasattr(self, "toast"):
            return
        self._toast_timer.stop()
        if self.toast.isVisible():
            self._animate_toast_out(220)

    def _animate_toast_out(self, duration: int = 260) -> None:
        if not hasattr(self, "toast") or not self.toast.isVisible():
            return
        try:
            start_pos = self.toast.pos()
            end_pos = QPoint(start_pos.x(), start_pos.y() + 26)
            move = QPropertyAnimation(self.toast, b"pos", self)
            move.setDuration(duration)
            move.setStartValue(start_pos)
            move.setEndValue(end_pos)
            move.setEasingCurve(QEasingCurve.Type.InCubic)
            self._toast_move_anim = move
            move.start()
        except Exception:
            pass
        self._fade_toast(self._toast_effect.opacity(), 0.0, duration, hide=True)

    def _fade_toast(self, start: float, end: float, duration: int, hide: bool = False) -> None:
        animation = QPropertyAnimation(self._toast_effect, b"opacity", self)
        animation.setDuration(duration)
        animation.setStartValue(start)
        animation.setEndValue(end)
        animation.setEasingCurve(QEasingCurve.OutCubic)
        if hide:
            def _finish():
                try:
                    self.toast.hide()
                    self._place_toast()
                except Exception:
                    pass
            animation.finished.connect(_finish)
        self._toast_anim = animation
        animation.start()

    def _place_toast(self) -> None:
        if not hasattr(self, "toast"):
            return
        self.toast.adjustSize()
        x = max(20, (self.wall.width() - self.toast.width()) // 2)
        y = max(20, self.wall.height() - self.toast.height() - 28)
        self.toast.move(x, y)

    def resizeEvent(self, event) -> None:  # noqa: N802
        super().resizeEvent(event)
        QTimer.singleShot(0, self._place_toast)
        self._place_exit()
        self._place_fill_net()
        self._place_focus_drop()
        if hasattr(self, "terminal"):
            self.terminal.sync_size()
            self.terminal._debug_size("window")

    def _restore_geometry(self) -> None:
        window = self._ui_settings.get("window")
        if not isinstance(window, dict):
            window = {}
        geometry = None
        encoded = str(window.get("geometry") or "")
        if encoded:
            try:
                geometry = QByteArray.fromBase64(encoded.encode("ascii"))
            except (ValueError, TypeError):
                geometry = None
        if not geometry:
            geometry = self.settings.value("geometry")
        if geometry:
            self.restoreGeometry(geometry)
        window_state = str(window.get("state") or "")
        if window_state:
            try:
                self.restoreState(QByteArray.fromBase64(window_state.encode("ascii")))
            except (ValueError, TypeError):
                pass
        screen = self.screen()
        if screen is None:
            return
        available = screen.availableGeometry()
        width = min(self.width(), available.width() - 24)
        height = min(self.height(), available.height() - 56)
        if (width, height) != (self.width(), self.height()):
            self.resize(width, height)
        frame = self.frameGeometry()
        if not available.contains(frame.center()):
            self.move(
                available.left() + max(0, (available.width() - self.width()) // 2),
                available.top() + max(0, (available.height() - self.height()) // 2),
            )

    def closeEvent(self, event) -> None:  # noqa: N802
        if self._upload_cancel is not None:
            self._upload_cancel.set()
        try:
            self._ts_poll.stop()
        except Exception:
            pass
        self._desktop_forward_stop()
        self._stop_alert_watcher()
        for view in list(getattr(self, "_terminal_views", [])):
            try:
                view.stop()
            except Exception:
                pass
        self.settings.setValue("geometry", self.saveGeometry())
        try:
            self._sync_cfg_from_ui()
            self._persist_settings()
        except (OSError, ValueError) as error:
            self._log(f"Could not save settings on exit: {error}")
        super().closeEvent(event)


def _dark_palette() -> QPalette:
    palette = QPalette()
    palette.setColor(QPalette.ColorRole.Window, QColor("#070A12"))
    palette.setColor(QPalette.ColorRole.WindowText, QColor(theme.TEXT))
    palette.setColor(QPalette.ColorRole.Base, QColor("#0B1220"))
    palette.setColor(QPalette.ColorRole.AlternateBase, QColor("#0E1628"))
    palette.setColor(QPalette.ColorRole.Text, QColor(theme.TEXT))
    palette.setColor(QPalette.ColorRole.Button, QColor("#0E1628"))
    palette.setColor(QPalette.ColorRole.ButtonText, QColor(theme.TEXT))
    palette.setColor(QPalette.ColorRole.Highlight, QColor(theme.ACCENT))
    palette.setColor(QPalette.ColorRole.HighlightedText, QColor("#06101C"))
    palette.setColor(QPalette.ColorRole.ToolTipBase, QColor("#0E1628"))
    palette.setColor(QPalette.ColorRole.ToolTipText, QColor(theme.TEXT))
    return palette


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="celstudio-kaggle", add_help=True)
    parser.add_argument("--smoke", action="store_true", help="show the window briefly and exit")
    args = parser.parse_args(argv)

    QApplication.setApplicationName("CelStudio Kaggle")
    QApplication.setOrganizationName("CelStudio")
    app = QApplication(sys.argv[:1])
    app.setStyle("Fusion")
    app.setPalette(_dark_palette())
    app.setFont(QFont("Noto Sans", 10))

    window = MainWindow(smoke=args.smoke)
    window.show()

    if args.smoke:
        QTimer.singleShot(3500, app.quit)
    return app.exec()
