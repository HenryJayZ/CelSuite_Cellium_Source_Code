"""A small but complete file manager for the Kaggle box.

Browse ``/kaggle/working`` (or anywhere the box user can read), preview and
edit text, look at images, upload by drag & drop, download, rename, move,
copy, duplicate, search recursively and delete (to a trash folder, never
straight into the void).

All remote work runs on the app's thread pool: the page only ever touches the
GUI thread.
"""

from __future__ import annotations

import base64
import json
import time
from pathlib import Path, PurePosixPath

from PySide6.QtCore import QModelIndex, QSize, QSortFilterProxyModel, Qt, QTimer, Signal
from PySide6.QtGui import (
    QDragEnterEvent,
    QDragLeaveEvent,
    QDragMoveEvent,
    QDropEvent,
    QFont,
    QKeySequence,
    QPixmap,
    QShortcut,
    QStandardItem,
    QStandardItemModel,
)
from PySide6.QtWidgets import (
    QAbstractItemView,
    QCheckBox,
    QFileDialog,
    QFileIconProvider,
    QFrame,
    QHBoxLayout,
    QHeaderView,
    QInputDialog,
    QLabel,
    QLineEdit,
    QMenu,
    QMessageBox,
    QPlainTextEdit,
    QProgressBar,
    QPushButton,
    QSplitter,
    QStackedWidget,
    QTreeView,
    QVBoxLayout,
    QWidget,
)

from kcolab import files as kfiles, paths
from kcolab.uploads import REMOTE_DIR as UPLOAD_DIR
from kcolab.errors import KcolabError

from . import theme
from .uploads import human_bytes
from .widgets import GlassCard, StatusPill, ToggleSwitch, repolish

_IS_DIR = Qt.ItemDataRole.UserRole
_PATH = Qt.ItemDataRole.UserRole + 1
_ENTRY = Qt.ItemDataRole.UserRole + 2
_SORT = Qt.ItemDataRole.UserRole + 3

IMAGE_SUFFIXES = {".png", ".jpg", ".jpeg", ".gif", ".bmp", ".webp", ".ico", ".ppm", ".tif", ".tiff"}


def _stamp(value: float) -> str:
    try:
        return time.strftime("%Y-%m-%d %H:%M", time.localtime(float(value)))
    except (TypeError, ValueError, OSError):
        return "-"


def _join(directory: str, name: str) -> str:
    base = directory.rstrip("/")
    return f"{base}/{name}" if base else f"/{name}"


class _FileView(QTreeView):
    """Tree view that also accepts local drops (into /kaggle/working/Uploads)."""

    dropped = Signal(list)

    def __init__(self, parent=None) -> None:
        super().__init__(parent)
        self.setObjectName("files")
        self.setAcceptDrops(True)
        self.setDragDropMode(QAbstractItemView.DragDropMode.DropOnly)
        self.setSelectionMode(QAbstractItemView.SelectionMode.ExtendedSelection)
        self.setSelectionBehavior(QAbstractItemView.SelectionBehavior.SelectRows)
        self.setEditTriggers(QAbstractItemView.EditTrigger.NoEditTriggers)
        self.setAlternatingRowColors(True)
        self.setUniformRowHeights(True)
        self.setSortingEnabled(True)
        self.setRootIsDecorated(False)
        self.setAllColumnsShowFocus(True)
        self.setContextMenuPolicy(Qt.ContextMenuPolicy.CustomContextMenu)

    def _local_paths(self, event) -> list[str]:
        data = event.mimeData()
        if data is None or not data.hasUrls():
            return []
        return [url.toLocalFile() for url in data.urls() if url.isLocalFile()]

    def _hot(self, flag: bool) -> None:
        self.setProperty("hot", "true" if flag else "false")
        repolish(self)

    def dragEnterEvent(self, event: QDragEnterEvent) -> None:  # noqa: N802
        if self._local_paths(event):
            event.acceptProposedAction()
            self._hot(True)
        else:
            event.ignore()

    def dragMoveEvent(self, event: QDragMoveEvent) -> None:  # noqa: N802
        if self._local_paths(event):
            event.acceptProposedAction()
        else:
            event.ignore()

    def dragLeaveEvent(self, event: QDragLeaveEvent) -> None:  # noqa: N802
        self._hot(False)
        super().dragLeaveEvent(event)

    def dropEvent(self, event: QDropEvent) -> None:  # noqa: N802
        paths = self._local_paths(event)
        self._hot(False)
        if not paths:
            event.ignore()
            return
        event.acceptProposedAction()
        self.dropped.emit(paths)


class _Proxy(QSortFilterProxyModel):
    """Name filter plus "folders always first", with numeric size/date sorts."""

    def lessThan(self, left: QModelIndex, right: QModelIndex) -> bool:  # noqa: N802
        left_dir = bool(left.siblingAtColumn(0).data(_IS_DIR))
        right_dir = bool(right.siblingAtColumn(0).data(_IS_DIR))
        if left_dir != right_dir:
            return left_dir
        if left.column() in (1, 2):
            a = left.data(_SORT)
            b = right.data(_SORT)
            if a is not None and b is not None:
                return a < b
        return super().lessThan(left, right)


class FilesPage(QWidget):
    """The Files tab: browse, edit and move files on the box."""

    def __init__(self, runner=None, log=None, toast=None, parent=None) -> None:
        super().__init__(parent)
        self._runner = runner
        self._log = log or (lambda _line: None)
        self._say = toast or (lambda *_args, **_kwargs: None)

        self.alias = ""
        self.ssh_ok = False
        self.path = ""
        self.parent_path = "/"
        self.entries: list[dict] = []
        self.roots: list[str] = []
        self.free = 0
        self._loaded = False
        self._loaded_at = 0.0
        self._token = 0
        self._busy = 0
        self._searching = False
        self._editor_path = ""
        self._editor_dirty = False
        self._pixmap: QPixmap | None = None
        self._dir_cache: dict[str, tuple[float, dict]] = {}
        self._cache_alias = ""
        self._icons = QFileIconProvider()
        self._cancel = None
        self._on_state = None
        self._upload_dir = ""
        self._download_dir = ""

        self._build()
        self._set_enabled(False)

    # ------------------------------------------------------------------ state

    def state(self) -> dict:
        return {
            "path": self.path,
            "upload_dir": self._upload_dir,
            "download_dir": self._download_dir,
        }

    def restore_state(self, data: dict | None) -> None:
        if not isinstance(data, dict):
            return
        path = str(data.get("path") or "")
        if path.startswith("/"):
            self.path = path
        self._upload_dir = str(data.get("upload_dir") or "")
        self._download_dir = str(data.get("download_dir") or "")

    def _notify_state(self) -> None:
        callback = self._on_state
        if callback is not None:
            callback()

    # ------------------------------------------------------------------ build

    def _build(self) -> None:
        layout = QVBoxLayout(self)
        layout.setContentsMargins(0, 0, 0, 0)
        layout.setSpacing(12)

        toolbar = GlassCard()
        body = toolbar.body
        body.setSpacing(9)

        top = QHBoxLayout()
        top.setSpacing(7)
        self.up_btn = QPushButton("↑")
        self.up_btn.setObjectName("tiny")
        self.up_btn.setFixedWidth(34)
        self.up_btn.setToolTip("Parent folder (Backspace)")
        self.up_btn.clicked.connect(self._up)
        top.addWidget(self.up_btn)

        self.home_btn = QPushButton("⌂")
        self.home_btn.setObjectName("tiny")
        self.home_btn.setFixedWidth(34)
        self.home_btn.setToolTip("Back to /kaggle/working")
        self.home_btn.clicked.connect(self._home)
        top.addWidget(self.home_btn)

        self.crumbs_host = QWidget()
        self.crumbs = QHBoxLayout(self.crumbs_host)
        self.crumbs.setContentsMargins(0, 0, 0, 0)
        self.crumbs.setSpacing(2)
        top.addWidget(self.crumbs_host, 1)

        self.refresh_btn = QPushButton("⟳")
        self.refresh_btn.setObjectName("tiny")
        self.refresh_btn.setFixedWidth(34)
        self.refresh_btn.setToolTip("Refresh (Ctrl+R) — clear cache and fetch fresh cloud listing")
        self.refresh_btn.clicked.connect(lambda: self.refresh())
        top.addWidget(self.refresh_btn)

        self.search_edit = QLineEdit()
        self.search_edit.setPlaceholderText("filter this folder…")
        self.search_edit.setClearButtonEnabled(True)
        self.search_edit.setFixedWidth(210)
        self.search_edit.textChanged.connect(self._on_filter)
        top.addWidget(self.search_edit)
        self.deep_box = ToggleSwitch("deep")
        self.deep_box.setToolTip("Search every subfolder on the box (slower)")
        self.deep_box.toggled.connect(lambda _on: self._on_filter(self.search_edit.text()))
        top.addWidget(self.deep_box)
        body.addLayout(top)

        actions = QHBoxLayout()
        actions.setSpacing(7)
        self.new_btn = QPushButton("＋  New folder")
        self.new_btn.setToolTip("Create a folder here (Ctrl+N)")
        self.new_btn.clicked.connect(self._new_folder)
        actions.addWidget(self.new_btn)

        self.upload_btn = QPushButton("⇪  Upload")
        self.upload_btn.setToolTip("Upload files or a folder to /kaggle/working/Uploads (Ctrl+U)")
        self.upload_btn.clicked.connect(self._upload_here)
        actions.addWidget(self.upload_btn)

        self.download_btn = QPushButton("⇩  Download")
        self.download_btn.setToolTip("Copy the selection to this laptop")
        self.download_btn.clicked.connect(self._download)
        actions.addWidget(self.download_btn)

        self.rename_btn = QPushButton("✎  Rename")
        self.rename_btn.setToolTip("Rename the selected item (F2)")
        self.rename_btn.clicked.connect(self._rename)
        actions.addWidget(self.rename_btn)

        self.move_btn = QPushButton("➜  Move")
        self.move_btn.setToolTip("Move the selection to another path on the box")
        self.move_btn.clicked.connect(self._move)
        actions.addWidget(self.move_btn)

        self.copy_btn = QPushButton("⧉  Copy")
        self.copy_btn.setToolTip("Copy the selected item to another path")
        self.copy_btn.clicked.connect(self._copy)
        actions.addWidget(self.copy_btn)

        self.delete_btn = QPushButton("⌫  Delete")
        self.delete_btn.setToolTip("Move the selection to the trash folder (Del)")
        self.delete_btn.clicked.connect(self._delete)
        actions.addWidget(self.delete_btn)

        self.props_btn = QPushButton("ⓘ  Info")
        self.props_btn.setToolTip("Size, mode, timestamps and access")
        self.props_btn.clicked.connect(self._properties)
        actions.addWidget(self.props_btn)

        for button in (
            self.new_btn,
            self.upload_btn,
            self.download_btn,
            self.rename_btn,
            self.move_btn,
            self.copy_btn,
            self.delete_btn,
            self.props_btn,
        ):
            button.setObjectName(button.objectName() if button is self.delete_btn else "ghost")
            button.setCursor(Qt.CursorShape.PointingHandCursor)

        actions.addStretch(1)
        self.meta = QLabel("Not connected")
        self.meta.setObjectName("caption")
        actions.addWidget(self.meta)
        body.addLayout(actions)

        splitter = QSplitter(Qt.Orientation.Horizontal)
        splitter.setChildrenCollapsible(False)
        splitter.setHandleWidth(10)

        self.model = QStandardItemModel(0, 4, self)
        self.model.setHorizontalHeaderLabels(["Name", "Size", "Modified", "Mode"])
        self.proxy = _Proxy(self)
        self.proxy.setSourceModel(self.model)
        self.proxy.setFilterCaseSensitivity(Qt.CaseSensitivity.CaseInsensitive)
        self.proxy.setFilterKeyColumn(0)
        self.proxy.setDynamicSortFilter(True)

        self.tree = _FileView()
        self.tree.setModel(self.proxy)
        self.tree.setMinimumHeight(140)
        self.tree.sortByColumn(0, Qt.SortOrder.AscendingOrder)
        header = self.tree.header()
        header.setSectionResizeMode(0, QHeaderView.ResizeMode.Stretch)
        header.setSectionResizeMode(1, QHeaderView.ResizeMode.ResizeToContents)
        header.setSectionResizeMode(2, QHeaderView.ResizeMode.ResizeToContents)
        header.setSectionResizeMode(3, QHeaderView.ResizeMode.ResizeToContents)
        self.tree.doubleClicked.connect(self._activated)
        self.tree.activated.connect(self._activated)
        self.tree.customContextMenuRequested.connect(self._context_menu)
        self.tree.dropped.connect(self._ingest_paths)
        self.tree.selectionModel().selectionChanged.connect(lambda *_a: self._sync_buttons())
        self.tree.setIconSize(QSize(18, 18))

        left = QWidget()
        left_layout = QVBoxLayout(left)
        left_layout.setContentsMargins(0, 0, 0, 0)
        left_layout.setSpacing(5)
        left_layout.addWidget(self.tree, 1)
        keys_hint = QLabel(
            "Enter opens · F2 renames · Del trashes · Ctrl+F filters · drops go to /kaggle/working/Uploads"
        )
        keys_hint.setObjectName("caption")
        keys_hint.setContentsMargins(6, 0, 0, 0)
        left_layout.addWidget(keys_hint)
        splitter.addWidget(left)

        splitter.addWidget(self._preview_card())
        splitter.setStretchFactor(0, 3)
        splitter.setStretchFactor(1, 2)
        splitter.setSizes([760, 470])
        layout.addWidget(toolbar)
        layout.addWidget(splitter, 1)

        status = QHBoxLayout()
        status.setSpacing(10)
        self.op_label = QLabel("")
        self.op_label.setObjectName("caption")
        status.addWidget(self.op_label, 1)
        self.progress = QProgressBar()
        self.progress.setObjectName("upload")
        self.progress.setRange(0, 100)
        self.progress.setTextVisible(False)
        self.progress.setFixedHeight(6)
        self.progress.setFixedWidth(190)
        self.progress.hide()
        status.addWidget(self.progress)
        self.pill = StatusPill("NO BOX", "idle")
        status.addWidget(self.pill)
        layout.addLayout(status)

        QShortcut(QKeySequence("F2"), self.tree, activated=self._rename)
        QShortcut(QKeySequence("Delete"), self.tree, activated=self._delete)
        QShortcut(QKeySequence("Backspace"), self.tree, activated=self._up)
        QShortcut(QKeySequence("Ctrl+R"), self.tree, activated=lambda: self.refresh())
        QShortcut(QKeySequence("Ctrl+F"), self.tree, activated=self._focus_search)

    def _preview_card(self) -> QWidget:
        card = GlassCard()
        body = card.body
        head = QHBoxLayout()
        head.setSpacing(8)
        self.file_title = QLabel("Nothing selected")
        self.file_title.setObjectName("h2")
        head.addWidget(self.file_title, 1)
        self.kind_pill = StatusPill("-", "idle")
        head.addWidget(self.kind_pill)
        self.save_btn = QPushButton("Save")
        self.save_btn.setObjectName("tiny")
        self.save_btn.clicked.connect(self._save_editor)
        head.addWidget(self.save_btn)
        self.reload_btn = QPushButton("Reload")
        self.reload_btn.setObjectName("tiny")
        self.reload_btn.clicked.connect(self._reload_editor)
        head.addWidget(self.reload_btn)
        body.addLayout(head)

        self.file_meta = QLabel("Pick a file to preview it, or drop files here to upload.")
        self.file_meta.setObjectName("caption")
        self.file_meta.setWordWrap(True)
        body.addWidget(self.file_meta)

        self.preview = QStackedWidget()
        self.image_label = QLabel()
        self.image_label.setAlignment(Qt.AlignmentFlag.AlignCenter)
        self.image_label.setMinimumHeight(160)
        self.preview.addWidget(self.image_label)

        self.editor = QPlainTextEdit()
        self.editor.setObjectName("editor")
        self.editor.setFont(QFont("DejaVu Sans Mono", 9))
        self.editor.setMinimumHeight(110)
        self.editor.setLineWrapMode(QPlainTextEdit.LineWrapMode.NoWrap)
        self.editor.textChanged.connect(self._editor_changed)
        self.preview.addWidget(self.editor)

        self.notice = QLabel("")
        self.notice.setObjectName("notice")
        self.notice.setWordWrap(True)
        self.notice.setAlignment(Qt.AlignmentFlag.AlignCenter)
        self.preview.addWidget(self.notice)
        self.preview.setCurrentWidget(self.notice)
        body.addWidget(self.preview, 1)

        QShortcut(QKeySequence("Ctrl+S"), self.editor, activated=self._save_editor)
        return card

    # ------------------------------------------------------------------ target

    def set_target(self, alias: str, ssh_ok: bool) -> None:
        if alias != getattr(self, "alias", "") or alias != self._cache_alias:
            self._dir_cache.clear()
            self._cache_alias = alias or ""
            self._dir_cache.update(self._load_disk_cache())
        changed = (alias != self.alias) or (ssh_ok != self.ssh_ok)
        self.alias = alias
        self.ssh_ok = ssh_ok
        if not ssh_ok:
            self._loaded = False
            self.path = "/kaggle/working"
            self.parent_path = "/"
            self.pill.set_state("NO BOX" if not alias else "BROWSER", "warn")
            self._set_enabled(False)
            self.model.removeRows(0, self.model.rowCount())
            self.entries = []
            self._clear_crumbs()
            self._notice("Launch a box (Cloudflare mode) to browse its files.")
            return
        self.pill.set_state("BOX", "ok")
        self._set_enabled(True)
        if changed:
            self._loaded = False
            self.path = "/kaggle/working"
            self.parent_path = "/"
        if not self._loaded and self.isVisible():
            self._navigate(self.path or "/kaggle/working", force=True)

    def maybe_refresh(self) -> None:
        if not self.ssh_ok:
            return
        if not self._loaded or time.time() - self._loaded_at > 5:
            self._navigate(self.path or "/kaggle/working", force=True)

    # ------------------------------------------------------------------ helpers

    def _set_enabled(self, enabled: bool) -> None:
        for widget in (
            self.up_btn,
            self.home_btn,
            self.refresh_btn,
            self.search_edit,
            self.deep_box,
            self.new_btn,
            self.upload_btn,
            self.tree,
            self.editor,
        ):
            widget.setEnabled(enabled)
        self._sync_buttons()
        if not enabled:
            self.save_btn.setEnabled(False)
            self.reload_btn.setEnabled(False)

    def _sync_buttons(self) -> None:
        entries = self._selection()
        single = len(entries) == 1
        any_sel = bool(entries)
        self.download_btn.setEnabled(self.ssh_ok and any_sel)
        self.rename_btn.setEnabled(self.ssh_ok and single)
        self.move_btn.setEnabled(self.ssh_ok and any_sel)
        self.copy_btn.setEnabled(self.ssh_ok and single)
        self.props_btn.setEnabled(self.ssh_ok and single)
        self.delete_btn.setEnabled(self.ssh_ok and any_sel)
        self.save_btn.setEnabled(self.ssh_ok and bool(self._editor_path) and self._editor_dirty)
        self.reload_btn.setEnabled(self.ssh_ok and bool(self._editor_path))

    # ------------------------------------------------------ persistent cache

    def _cache_file(self) -> Path | None:
        alias = (self._cache_alias or self.alias or "").strip()
        if not alias:
            return None
        safe = "".join(ch if ch.isalnum() or ch in "-_." else "_" for ch in alias)
        return paths.CONFIG_DIR / "files-cache" / f"{safe}.json"

    def _load_disk_cache(self) -> dict[str, tuple[float, dict]]:
        """Restore the last listing for this box so browsing is instant after a restart."""
        path = self._cache_file()
        if path is None or not path.exists():
            return {}
        try:
            raw = json.loads(path.read_text(encoding="utf-8"))
        except (OSError, ValueError):
            return {}
        if not isinstance(raw, dict):
            return {}
        now = time.time()
        out: dict[str, tuple[float, dict]] = {}
        entries = raw.get("entries") if isinstance(raw.get("entries"), dict) else {}
        for key, value in entries.items():
            if not isinstance(value, dict):
                continue
            stamp = float(value.get("t") or 0)
            payload = value.get("payload")
            if not isinstance(payload, dict):
                continue
            # Seven days is plenty; stale cloud listings self-heal on Refresh.
            if now - stamp > 7 * 86400:
                continue
            out[str(key)] = (stamp, payload)
        return out

    def _save_disk_cache(self) -> None:
        path = self._cache_file()
        if path is None:
            return
        try:
            path.parent.mkdir(parents=True, exist_ok=True)
            # Keep the newest 200 folders; a listing is a few KB each.
            newest = sorted(self._dir_cache.items(), key=lambda item: item[1][0], reverse=True)[:200]
            payload = {
                "alias": self._cache_alias,
                "saved": time.time(),
                "entries": {key: {"t": stamp, "payload": data} for key, (stamp, data) in newest},
            }
            tmp = path.with_suffix(".tmp")
            tmp.write_text(json.dumps(payload, separators=(",", ":")), encoding="utf-8")
            tmp.replace(path)
        except (OSError, ValueError, TypeError):
            pass

    def _notice(self, text: str) -> None:
        self.notice.setText(text)
        self.preview.setCurrentWidget(self.notice)

    def _set_kind(self, text: str, tone: str = "idle") -> None:
        self.kind_pill.set_state(text, tone)

    def _focus_search(self) -> None:
        self.search_edit.setFocus()
        self.search_edit.selectAll()

    def _selection(self) -> list[dict]:
        rows = self.tree.selectionModel().selectedRows() if self.tree.selectionModel() else []
        out: list[dict] = []
        for index in rows:
            source = self.proxy.mapToSource(index)
            item = self.model.item(source.row(), 0)
            if item is None:
                continue
            entry = item.data(_ENTRY)
            if entry:
                out.append(entry)
        return out

    def _run(self, job, on_done, on_error=None, on_progress=None) -> None:
        def fail(message: str) -> None:
            self._finish_op()
            detail = message
            self._say(f"File manager: {detail}", "error")
            self._log(f"File manager: {detail}")

        handler = on_error or fail
        if self._runner is None:
            try:
                result = job(None)
            except Exception as error:  # noqa: BLE001 - test / standalone mode
                handler(str(error))
            else:
                on_done(result)
            return
        self._runner(job, on_done, handler, on_progress=on_progress)

    # ------------------------------------------------------------------ listing

    def refresh(self, path: str | None = None) -> None:
        if not self.ssh_ok:
            return
        self._dir_cache.clear()
        self._save_disk_cache()
        self._navigate(path or self.path or "/kaggle/working", force=True)

    def _navigate(self, path: str, force: bool = False) -> None:
        if not self.ssh_ok:
            return
        if not force and path == self.path:
            return
        if not force:
            cached = self._dir_cache.get(path)
            if cached is not None:
                self._apply(cached[1])
                self._notice(f"Cached listing for {path} · press ⟳ to fetch fresh")
                return
        alias = self.alias
        self._token += 1
        token = self._token
        self._start_op("listing…")
        self.meta.setText(f"Reading {path} …")

        def done(payload: dict) -> None:
            if token != self._token:
                return
            self._finish_op()
            self._dir_cache[path] = (time.time(), payload)
            self._save_disk_cache()
            self._apply(payload)

        def fail(message: str) -> None:
            if token != self._token:
                return
            self._finish_op()
            low = str(message or "").lower()
            # A recycled/replaced box may not have a folder that existed in the
            # previous notebook version. Fall back home instead of leaving the
            # file manager stuck on a stale path.
            if "not a folder" in low and path.rstrip("/") != "/kaggle/working":
                self._say(f"Folder not found on this box - opened /kaggle/working", "info")
                self.path = "/kaggle/working"
                self.parent_path = "/"
                self._navigate("/kaggle/working", force=True)
                return
            self._say(f"File manager: {message}", "error")
            self._log(f"File manager: {message}")

        def job(_signals):
            return kfiles.listing(alias, path)

        self._run(job, done, fail)

    def _apply(self, payload: dict) -> None:
        self.path = payload.get("path") or self.path
        self.parent_path = payload.get("parent") or "/"
        self.roots = payload.get("roots") or []
        self.free = int(payload.get("free") or 0)
        self.entries = payload.get("entries") or []
        self._loaded = True
        self._loaded_at = time.time()
        self._searching = False
        self._populate(self.entries)
        self._render_crumbs(self.path)
        total = int(payload.get("size") or 0)
        self.meta.setText(
            f"{len(self.entries)} items · {payload.get('folders', 0)} folders · "
            f"{human_bytes(total)} · {human_bytes(self.free)} free"
        )
        self.up_btn.setEnabled(self.path not in {"/", ""})
        if not self.entries:
            self._set_kind("empty", "idle")
            self._notice(
                "This folder is empty - drop files onto the list, or press “＋ New folder”."
            )
        self._notify_state()

    def _populate(self, entries: list[dict]) -> None:
        self.model.removeRows(0, self.model.rowCount())
        for entry in entries:
            name_item = QStandardItem(
                self._icons.icon(
                    QFileIconProvider.IconType.Folder
                    if entry.get("dir")
                    else QFileIconProvider.IconType.File
                ),
                entry.get("name") or "?",
            )
            name_item.setData(bool(entry.get("dir")), _IS_DIR)
            name_item.setData(entry.get("path") or "", _PATH)
            name_item.setData(entry, _ENTRY)
            name_item.setToolTip(entry.get("path") or "")
            if entry.get("link"):
                name_item.setText(f"{entry.get('name')} → {entry.get('target')}")

            if entry.get("dir"):
                folder_size = int(entry.get("size") or 0)
                size_item = QStandardItem(human_bytes(folder_size) if folder_size > 0 else "0 B")
                size_item.setData(folder_size, _SORT)
            else:
                size_item = QStandardItem(human_bytes(entry.get("size") or 0))
                size_item.setData(int(entry.get("size") or 0), _SORT)
            size_item.setTextAlignment(Qt.AlignmentFlag.AlignRight | Qt.AlignmentFlag.AlignVCenter)

            stamp_item = QStandardItem(_stamp(entry.get("mtime") or 0))
            stamp_item.setData(float(entry.get("mtime") or 0), _SORT)

            mode_item = QStandardItem(entry.get("mode") or "-")

            for item in (size_item, stamp_item, mode_item):
                item.setEditable(False)
            self.model.appendRow([name_item, size_item, stamp_item, mode_item])

    def _render_crumbs(self, path: str) -> None:
        self._clear_crumbs()
        # Filter out both "/" and the POSIX "//" root token, then rebuild each
        # target with exactly one slash. The old string concatenation produced
        # //kaggle/working/projects, which os.path.normpath keeps verbatim.
        parts = [part for part in PurePosixPath(path).parts if part.strip("/")]
        walked = ""
        if not parts:
            root = QPushButton("/")
            root.setObjectName("crumbLast")
            root.setCursor(Qt.CursorShape.PointingHandCursor)
            root.setFlat(True)
            root.clicked.connect(lambda _checked=False: self._navigate("/"))
            self.crumbs.addWidget(root)
            self.crumbs.addStretch(1)
            return
        for index, part in enumerate(parts):
            walked = f"/{part}" if not walked else f"{walked}/{part}"
            target = walked
            last = index == len(parts) - 1
            button = QPushButton(part)
            button.setObjectName("crumbLast" if last else "crumb")
            button.setCursor(Qt.CursorShape.PointingHandCursor)
            button.setFlat(True)
            button.clicked.connect(lambda _checked=False, p=target: self._navigate(p))
            self.crumbs.addWidget(button)
            if not last:
                sep = QLabel("›")
                sep.setObjectName("crumbSep")
                self.crumbs.addWidget(sep)
        self.crumbs.addStretch(1)

    def _clear_crumbs(self) -> None:
        while self.crumbs.count():
            item = self.crumbs.takeAt(0)
            widget = item.widget()
            if widget is not None:
                widget.deleteLater()

    def _up(self) -> None:
        if self.ssh_ok and self.path not in {"/", ""}:
            self._navigate(self.parent_path)

    def _home(self) -> None:
        self._navigate("/kaggle/working")

    def _on_filter(self, text: str) -> None:
        text = (text or "").strip()
        if not text:
            self.proxy.setFilterFixedString("")
            if self._searching:
                self.refresh(self.path or "/kaggle/working")
            return
        if not self.deep_box.isChecked():
            self.proxy.setFilterFixedString(text)
            return
        QTimer.singleShot(450, lambda: self._deep_search(text))

    def _deep_search(self, text: str) -> None:
        if not self.ssh_ok or not text:
            return
        if (self.search_edit.text() or "").strip() != text:
            return
        alias = self.alias
        root = self.path or "/kaggle/working"
        self._token += 1
        token = self._token
        self._start_op(f"searching for “{text}” …")

        def done(payload: dict) -> None:
            if token != self._token:
                return
            self._finish_op()
            self.entries = payload.get("entries") or []
            self._searching = True
            self._populate(self.entries)
            self.meta.setText(
                f"{len(self.entries)} matches for “{payload.get('query')}” under {payload.get('root')}"
            )

        def job(_signals):
            return kfiles.search(alias, root, text)

        self._run(job, done)

    # ------------------------------------------------------------------ preview

    def _activated(self, index: QModelIndex) -> None:
        entry = self.model.item(self.proxy.mapToSource(index).row(), 0).data(_ENTRY)
        if not entry:
            return
        if entry.get("dir"):
            self._navigate(entry["path"])
        else:
            self._load_file(entry)

    def _load_file(self, entry: dict) -> None:
        if not self.ssh_ok:
            return
        if not self._confirm_discard():
            return
        alias = self.alias
        path = entry["path"]
        self._start_op(f"opening {entry['name']} …")
        self.file_title.setText(entry["name"])
        self._set_kind("…", "busy")
        self.file_meta.setText(f"{human_bytes(entry.get('size') or 0)} · {_stamp(entry.get('mtime'))}")

        def done(payload: dict) -> None:
            self._finish_op()
            self._editor_path = path
            self._editor_dirty = False
            self._sync_buttons()
            suffix = Path(path).suffix.lower()
            notice = ""
            if payload.get("truncated"):
                notice = " (showing the first 2 MB)"
            if not payload.get("binary") and suffix in IMAGE_SUFFIXES:
                pixmap = QPixmap()
                if pixmap.loadFromData(payload.get("bytes") or b""):
                    self._pixmap = pixmap
                    self._show_pixmap()
                    self.file_meta.setText(
                        f"image · {human_bytes(payload.get('size') or 0)} · "
                        f"{_stamp(payload.get('mtime'))}"
                    )
                    self._notice("")
                    self._set_kind("image", "busy")
                    self.preview.setCurrentWidget(self.image_label)
                    return
            if payload.get("binary"):
                self._set_kind("binary", "warn")
                self._notice(
                    "Binary file - use Download, or the Terminal/Shell tab to work with it."
                )
                self.file_meta.setText(
                    f"binary · {human_bytes(payload.get('size') or 0)} · "
                    f"{_stamp(payload.get('mtime'))}{notice}"
                )
                return
            text = (payload.get("bytes") or b"").decode("utf-8", "replace")
            self.editor.blockSignals(True)
            self.editor.setPlainText(text)
            self.editor.blockSignals(False)
            self._pixmap = None
            self._set_kind("text", "ok")
            self.file_meta.setText(
                f"text · {human_bytes(payload.get('size') or 0)} · "
                f"{_stamp(payload.get('mtime'))} · Ctrl+S saves{notice}"
            )
            self.preview.setCurrentWidget(self.editor)
            self._editor_dirty = False
            self._sync_buttons()

        def job(_signals):
            return kfiles.read(alias, path)

        self._run(job, done)

    def _show_pixmap(self) -> None:
        if self._pixmap is None:
            return
        area = self.image_label.size()
        scaled = self._pixmap.scaled(
            max(64, area.width() - 8),
            max(64, area.height() - 8),
            Qt.AspectRatioMode.KeepAspectRatio,
            Qt.TransformationMode.SmoothTransformation,
        )
        self.image_label.setPixmap(scaled)

    def resizeEvent(self, event) -> None:  # noqa: N802
        super().resizeEvent(event)
        self._show_pixmap()

    def _editor_changed(self) -> None:
        if not self._editor_path:
            return
        if not self._editor_dirty:
            self._editor_dirty = True
            self._sync_buttons()
            self.file_meta.setText(self.file_meta.text().replace(" • unsaved", "") + " • unsaved")

    def _confirm_discard(self) -> bool:
        if not self._editor_path or not self._editor_dirty:
            return True
        choice = QMessageBox.question(
            self,
            "Unsaved changes",
            f"Save {Path(self._editor_path).name} before leaving it?",
            QMessageBox.StandardButton.Save
            | QMessageBox.StandardButton.Discard
            | QMessageBox.StandardButton.Cancel,
            QMessageBox.StandardButton.Save,
        )
        if choice == QMessageBox.StandardButton.Cancel:
            return False
        if choice == QMessageBox.StandardButton.Save:
            self._save_editor()
        return True

    def _reload_editor(self) -> None:
        if not self._editor_path or not self.ssh_ok:
            return
        path = self._editor_path
        self._load_file({"path": path, "name": Path(path).name, "size": 0, "mtime": 0})

    def _save_editor(self) -> None:
        if not self._editor_path or not self.ssh_ok:
            return
        alias = self.alias
        path = self._editor_path
        data = self.editor.toPlainText().encode("utf-8")
        self._start_op(f"saving {Path(path).name} …")

        def done(_payload: dict) -> None:
            self._finish_op()
            self._editor_dirty = False
            self._sync_buttons()
            self._say(f"Saved {Path(path).name} on the box.", "ok")
            self._log(f"Saved {path} ({human_bytes(len(data))}) on the box.")
            self.refresh(self.path or "/kaggle/working")

        def job(_signals):
            return kfiles.write(alias, path, data)

        self._run(job, done)

    # ------------------------------------------------------------------ actions

    def _ingest_paths(self, paths: list[str]) -> None:
        if not self.ssh_ok:
            self._say("Launch a box first.", "error")
            return
        if not paths:
            return
        self._upload(paths)

    def _upload_here(self) -> None:
        if not self.ssh_ok:
            self._say("Launch a box first.", "error")
            return
        chosen, _filter = QFileDialog.getOpenFileNames(
            self, "Upload to /kaggle/working/Uploads", self._upload_dir or str(Path.home())
        )
        if chosen:
            self._upload_dir = str(Path(chosen[0]).parent)
            self._notify_state()
            self._upload(list(chosen))

    def _upload(self, paths: list[str]) -> None:
        alias = self.alias
        dest = UPLOAD_DIR
        names = ", ".join(Path(path).name for path in paths[:3])
        self._start_op(f"uploading {names} …")
        self._log(f"Uploading {len(paths)} item(s) → {dest}")

        def done(result: dict) -> None:
            self._finish_op()
            self._say(
                f"{len(result.get('names') or [])} item(s) uploaded to {dest}.",
                "ok",
            )
            self.refresh(dest)

        def job(signals):
            return kfiles.upload(
                alias,
                paths,
                dest,
                on_progress=lambda name, sent, total: signals.progress.emit(name, sent, total),
                on_log=signals.log.emit,
            )

        self._run(job, done, on_progress=self._on_progress)

    def _download(self) -> None:
        entries = self._selection()
        if not entries or not self.ssh_ok:
            return
        local = QFileDialog.getExistingDirectory(
            self, "Download into…", self._download_dir or str(Path.home() / "Downloads")
        )
        if not local:
            return
        self._download_dir = local
        self._notify_state()
        alias = self.alias
        self._start_op(f"downloading {len(entries)} item(s) …")
        self._log(f"Downloading {len(entries)} item(s) → {local}")

        def job(signals):
            saved = []
            for entry in entries:
                saved.append(
                    kfiles.download(
                        alias,
                        entry["path"],
                        local,
                        total=int(entry.get("size") or 0),
                        on_progress=lambda name, sent, total: signals.progress.emit(name, sent, total),
                    )
                )
            return saved

        def done(saved: list[Path]) -> None:
            self._finish_op()
            self._say(f"Downloaded {len(saved)} item(s) to {local}.", "ok")
            self._log("Downloaded: " + ", ".join(str(path) for path in saved))

        self._run(job, done, on_progress=self._on_progress)

    def _new_folder(self) -> None:
        if not self.ssh_ok:
            return
        name, ok = QInputDialog.getText(self, "New folder", "Folder name:")
        name = (name or "").strip()
        if not ok or not name:
            return
        if "/" in name:
            self._say("Folder names cannot contain “/”.", "error")
            return
        alias = self.alias
        target = _join(self.path, name)
        self._start_op(f"creating {name} …")

        def done(_payload: dict) -> None:
            self._finish_op()
            self._say(f"Created {name}.", "ok")
            self.refresh(self.path)
            self._log(f"Created folder {target}")

        def job(_signals):
            return kfiles.mkdir(alias, target)

        self._run(job, done)

    def _rename(self) -> None:
        entries = self._selection()
        if len(entries) != 1 or not self.ssh_ok:
            return
        entry = entries[0]
        name, ok = QInputDialog.getText(
            self, "Rename", "New name:", text=entry["name"]
        )
        name = (name or "").strip()
        if not ok or not name or name == entry["name"]:
            return
        if "/" in name:
            self._say("Names cannot contain “/”.", "error")
            return
        alias = self.alias
        target = _join(str(PurePosixPath(entry["path"]).parent), name)
        self._start_op(f"renaming {entry['name']} …")

        def done(_payload: dict) -> None:
            self._finish_op()
            self._say(f"Renamed to {name}.", "ok")
            self.refresh(self.path)
            self._log(f"Renamed {entry['path']} → {target}")

        def job(_signals):
            return kfiles.rename(alias, entry["path"], target)

        self._run(job, done)

    def _move(self) -> None:
        entries = self._selection()
        if not entries or not self.ssh_ok:
            return
        only = entries[0]
        default = _join(self.path, only["name"]) if len(entries) == 1 else self.path
        target, ok = QInputDialog.getText(
            self,
            "Move to…",
            "Destination path on the box (folder or new name):",
            text=default,
        )
        target = (target or "").strip()
        if not ok or not target:
            return
        alias = self.alias
        self._start_op(f"moving {len(entries)} item(s) …")

        def done(_payload: dict) -> None:
            self._finish_op()
            self._say(f"Moved {len(entries)} item(s).", "ok")
            self.refresh(self.path)

        def job(_signals):
            for entry in entries:
                kfiles.rename(alias, entry["path"], target if len(entries) == 1 else target)
            return True

        self._run(job, done)

    def _copy(self) -> None:
        entries = self._selection()
        if len(entries) != 1 or not self.ssh_ok:
            return
        entry = entries[0]
        default = _join(self.path, f"{entry['name']} copy")
        target, ok = QInputDialog.getText(
            self, "Copy to…", "Destination path on the box:", text=default
        )
        target = (target or "").strip()
        if not ok or not target:
            return
        alias = self.alias
        self._start_op(f"copying {entry['name']} …")

        def done(_payload: dict) -> None:
            self._finish_op()
            self._say("Copied.", "ok")
            self.refresh(self.path)

        def job(_signals):
            return kfiles.copy(alias, entry["path"], target)

        self._run(job, done)

    def _delete(self) -> None:
        entries = self._selection()
        if not entries or not self.ssh_ok:
            return
        names = ", ".join(entry["name"] for entry in entries[:4])
        if len(entries) > 4:
            names += f" +{len(entries) - 4}"
        choice = QMessageBox.question(
            self,
            "Move to trash",
            f"Move {names} to /kaggle/working/.kcolab/trash?\n\n"
            "Nothing is destroyed - you can restore it from the Files tab.",
            QMessageBox.StandardButton.Yes | QMessageBox.StandardButton.No,
            QMessageBox.StandardButton.No,
        )
        if choice != QMessageBox.StandardButton.Yes:
            return
        alias = self.alias
        self._start_op(f"deleting {len(entries)} item(s) …")

        def done(payload: dict) -> None:
            self._finish_op()
            self._say(f"Moved {len(payload.get('trashed') or [])} item(s) to trash.", "ok")
            self._log(f"Trash: {payload.get('trash')}")
            self.refresh(self.path)

        def job(_signals):
            return kfiles.delete(alias, [entry["path"] for entry in entries])

        self._run(job, done)

    def _properties(self) -> None:
        entries = self._selection()
        if len(entries) != 1 or not self.ssh_ok:
            return
        entry = entries[0]
        alias = self.alias
        self._start_op("reading properties…")

        def done(payload: dict) -> None:
            self._finish_op()
            lines = [
                f"Path: {payload.get('path')}",
                f"Kind: {'folder' if payload.get('dir') else 'file'}"
                + (" (symlink)" if payload.get("link") else ""),
                f"Size: {human_bytes(payload.get('size') or 0)}",
                f"Modified: {_stamp(payload.get('mtime'))}",
                f"Mode: {payload.get('mode')}",
            ]
            if payload.get("link"):
                lines.append(f"Points to: {payload.get('target')}")
            if payload.get("dir"):
                lines.append(f"Entries: {payload.get('children', 0)}")
            lines.append(
                "Access: "
                + " ".join(
                    flag
                    for flag, ok in (
                        ("read", payload.get("readable")),
                        ("write", payload.get("writable")),
                        ("exec", payload.get("executable")),
                    )
                    if ok
                )
            )
            QMessageBox.information(self, entry["name"], "\n".join(lines))

        def job(_signals):
            return kfiles.stat(alias, entry["path"])

        self._run(job, done)

    # ------------------------------------------------------------------ context

    def _context_menu(self, point) -> None:
        index = self.tree.indexAt(point)
        menu = QMenu(self)
        if index.isValid() and index not in self.tree.selectionModel().selectedRows():
            self.tree.setCurrentIndex(index)
        entries = self._selection()
        single = len(entries) == 1
        if entries:
            menu.addAction("Open", lambda: self._activated(self.tree.currentIndex()))
            if single and not entries[0].get("dir"):
                menu.addAction("Edit", lambda: self._load_file(entries[0]))
            menu.addAction("Download…", self._download)
            menu.addSeparator()
            if single:
                menu.addAction("Rename…", self._rename)
            menu.addAction("Move to…", self._move)
            if single:
                menu.addAction("Copy to…", self._copy)
            if single:
                menu.addAction("Duplicate", self._duplicate)
            menu.addSeparator()
            menu.addAction("Copy path", lambda: self._copy_path(entries))
            if single:
                menu.addAction("Properties", self._properties)
            menu.addSeparator()
            menu.addAction("Move to trash", self._delete)
            menu.addSeparator()
        menu.addAction("New folder…", self._new_folder)
        menu.addAction("Upload to /Uploads…", self._upload_here)
        menu.addAction("Refresh", lambda: self.refresh())
        menu.exec(self.tree.viewport().mapToGlobal(point))

    def _copy_path(self, entries: list[dict]) -> None:
        from PySide6.QtWidgets import QApplication

        QApplication.clipboard().setText("\n".join(entry["path"] for entry in entries))
        self._say("Path copied.", "info")

    def _duplicate(self) -> None:
        entries = self._selection()
        if len(entries) != 1 or not self.ssh_ok:
            return
        entry = entries[0]
        alias = self.alias
        target = _join(self.path, f"{entry['name']} copy")
        self._start_op("duplicating…")

        def done(_payload: dict) -> None:
            self._finish_op()
            self._say("Duplicated.", "ok")
            self.refresh(self.path)

        def job(_signals):
            return kfiles.copy(alias, entry["path"], target)

        self._run(job, done)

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

    def _on_progress(self, name: str, sent: int, total: int) -> None:
        if total > 0:
            self.progress.setRange(0, 100)
            self.progress.setValue(min(100, int(sent * 100 / total)))
            self.op_label.setText(f"{name} · {human_bytes(sent)} / {human_bytes(total)}")
        else:
            self.progress.setRange(0, 0)
            self.op_label.setText(f"{name} · {human_bytes(sent)}")
