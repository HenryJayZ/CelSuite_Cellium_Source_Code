"""Embedded KCT / Kolab page inside Cellium's main window."""

from __future__ import annotations

import os
import traceback

from PySide6.QtCore import Qt, Signal
from PySide6.QtWidgets import QHBoxLayout, QLabel, QPushButton, QSizePolicy, QVBoxLayout, QWidget

from cellium.core.logger import dev_log
from cellium.ui.parity.styles import GHOST_BTN, make_sub, make_title, style_button


class KolabPage(QWidget):
    """Hosts ``celstudio.app.MainWindow`` inside a normal Cellium stack page.

    KCT's own Focus (now Fullscreen) / Fill controls delegate window + Cellium
    chrome management back to this page via ``_embedded_focus_callback``.
    """

    back_requested = Signal()

    def __init__(self, main_window, parent=None):
        super().__init__(parent)
        self.mw = main_window
        self.engine = None
        self._focus_active = False
        self._host_was_maximized = False
        self._host_was_fullscreen = False
        self._build_ui()

    def _build_ui(self) -> None:
        root = QVBoxLayout(self)
        root.setContentsMargins(0, 0, 0, 0)
        root.setSpacing(6)

        self.header = QWidget()
        header_lay = QHBoxLayout(self.header)
        header_lay.setContentsMargins(2, 0, 2, 0)
        header_lay.setSpacing(8)
        back = style_button(QPushButton("← Back to Cellium Chat"), "ghost")
        back.clicked.connect(self.back_requested.emit)
        header_lay.addWidget(back)
        title = QLabel("☁ Kolab — Kaggle Box + OpenCode (KCT)")
        title.setStyleSheet("color: #EAF2FF; font-size: 13px; font-weight: 800; border: none; background: transparent;")
        header_lay.addWidget(title)
        self.header_hint = QLabel("Embedded KCT · F11 Fullscreen · draggable ☰ menu in Fullscreen/Fill")
        self.header_hint.setStyleSheet("color: #9BB0D4; font-size: 11px; border: none; background: transparent;")
        header_lay.addWidget(self.header_hint, stretch=1)
        root.addWidget(self.header)

        self.body = QVBoxLayout()
        self.body.setContentsMargins(0, 0, 0, 0)
        self.body.setSpacing(0)
        root.addLayout(self.body, stretch=1)

        self.loading = QLabel("Loading Kolab / KCT…")
        self.loading.setAlignment(Qt.AlignmentFlag.AlignCenter)
        self.loading.setStyleSheet("color: #B9A6D8; font-size: 13px; padding: 32px;")
        self.body.addWidget(self.loading)

    def ensure_loaded(self) -> bool:
        if self.engine is not None:
            return True
        try:
            from celstudio.app import MainWindow as KctMainWindow
            smoke = os.environ.get("CELLIUM_KCT_SMOKE", "").strip().lower() in ("1", "true", "yes")
            engine = KctMainWindow(smoke=smoke)
            engine.setWindowFlags(Qt.WindowType.Widget)
            engine.setParent(self)
            # KCT standalone needs 1120 px; inside Cellium's sidebar layout the
            # page must be free to shrink below that without clipping the right edge.
            try:
                engine.setMinimumSize(0, 0)
                engine.setMaximumSize(16777215, 16777215)
                # Let KCT shrink into Cellium's embedded page instead of
                # enforcing its standalone 1120 px minimum and clipping right.
                ignored = QSizePolicy(QSizePolicy.Policy.Ignored, QSizePolicy.Policy.Ignored)
                for widget in (engine, engine.wall, engine.right_panel, engine.stack):
                    widget.setSizePolicy(ignored)
                for index in range(engine.stack.count()):
                    page = engine.stack.widget(index)
                    if page is not None:
                        page.setSizePolicy(QSizePolicy(QSizePolicy.Policy.Ignored, QSizePolicy.Policy.Expanding))
                try:
                    engine.sidebar.setFixedWidth(238)
                    engine._root_layout.setContentsMargins(10, 10, 10, 10)
                    engine._root_layout.setSpacing(10)
                except Exception:
                    pass
            except Exception:
                pass
            engine._embedded_focus_callback = self._on_embedded_focus
            self.engine = engine
            try:
                self.body.removeWidget(self.loading)
                self.loading.deleteLater()
            except Exception:
                pass
            self.body.addWidget(engine, stretch=1)
            engine.show()
            engine.raise_()
            # Re-apply Cellium zoom if the user zoomed the host UI.
            try:
                if abs(getattr(self.mw, "zoom_level", 1.0) - 1.0) > 1e-6 and hasattr(self.mw, "_apply_stylesheet_zoom"):
                    self.mw._apply_stylesheet_zoom(self)
            except Exception:
                pass
            return True
        except Exception as exc:
            dev_log(f"[KCT] embed failed: {exc}\n{traceback.format_exc()}")
            self.loading.setText(
                "Could not load Kolab / KCT.\n\n"
                f"{type(exc).__name__}: {exc}\n\n"
                "Make sure the `kcolab` and `celstudio` folders exist beside `cellium/` and "
                "install KCT's requirements (httpx, pyte; optional playwright + kaggle)."
            )
            self.loading.setWordWrap(True)
            self.loading.setStyleSheet("color: #FCA5A5; font-size: 12px; padding: 32px;")
            return False

    # ------------------------------------------------------ embedded fullscreen

    def _set_cellium_chrome_visible(self, visible: bool) -> None:
        mw = self.mw
        for name in ("left_drawer", "top_bar", "right_drawer", "image_preview_bar"):
            widget = getattr(mw, name, None)
            if widget is None:
                continue
            try:
                if name == "right_drawer" and visible:
                    continue  # drawer controls its own open/closed state
                widget.setVisible(visible)
            except Exception:
                pass
        try:
            if getattr(mw, "dim_overlay", None) is not None and not visible:
                mw.dim_overlay.hide()
        except Exception:
            pass
        try:
            root = mw.wallpaper_surface.layout()
            if root is not None:
                m = 10 if visible else 0
                root.setContentsMargins(m, m, m, m)
                root.setSpacing(10 if visible else 0)
        except Exception:
            pass

    def _on_embedded_focus(self, active: bool, fullscreen: bool) -> None:
        mw = self.mw
        if active:
            if not self._focus_active:
                self._host_was_maximized = bool(mw.isMaximized())
                self._host_was_fullscreen = bool(mw.isFullScreen())
            self._focus_active = True
            try:
                self.header.hide()
            except Exception:
                pass
            # Make sure Cellium is showing this page and chrome is gone.
            try:
                mw.central_stack.setCurrentWidget(self)
            except Exception:
                pass
            self._set_cellium_chrome_visible(False)
            try:
                if bool(fullscreen):
                    mw.showFullScreen()
                else:
                    mw.showMaximized()
            except Exception:
                pass
        else:
            was_focus = self._focus_active
            self._focus_active = False
            try:
                self.header.show()
            except Exception:
                pass
            self._set_cellium_chrome_visible(True)
            if was_focus:
                try:
                    if self._host_was_maximized:
                        mw.showMaximized()
                    elif self._host_was_fullscreen:
                        mw.showFullScreen()
                    else:
                        mw.showNormal()
                except Exception:
                    pass
            try:
                if self.engine is not None:
                    self.engine._place_exit()
                    self.engine.terminal.sync_size()
            except Exception:
                pass

    def shutdown(self) -> None:
        engine = self.engine
        if engine is None:
            return
        try:
            engine.terminal.stop()
        except Exception:
            pass
        for timer_name in ("_clock", "_keepalive", "_checkpoint_timer"):
            try:
                timer = getattr(engine, timer_name, None)
                if timer is not None:
                    timer.stop()
            except Exception:
                pass
        try:
            if hasattr(engine, "_persist_settings"):
                engine._persist_settings()
        except Exception:
            pass
        try:
            engine.hide()
        except Exception:
            pass
