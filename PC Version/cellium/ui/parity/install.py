"""Wire v2612.19.0 parity pages into CelStudioCerebrium without disturbing core patches."""

from __future__ import annotations

from PySide6.QtCore import Qt
from PySide6.QtWidgets import QPushButton

from cellium.core import templates
from cellium.core.logger import dev_log


def _make_sidebar_button(label: str, tooltip: str, callback):
    btn = QPushButton(label)
    btn.setToolTip(tooltip)
    btn.setCursor(Qt.CursorShape.PointingHandCursor)
    btn.setStyleSheet(
        "QPushButton { background: transparent; color: #F8F4FF; text-align: left; padding: 10px 14px; "
        "border-radius: 12px; font-size: 13px; font-weight: bold; border: none; }"
        "QPushButton:hover { background: rgba(168, 85, 247, 0.18); color: #FFFFFF; }"
    )
    btn.clicked.connect(callback)
    return btn


def install_parity(cls) -> None:
    if getattr(cls, "_parity_installed", False):
        return
    cls._parity_installed = True
    cls._parity_base_slash_commands = list(getattr(cls, "_SLASH_COMMANDS", []))

    # ------------------------------------------------------------------ init hook

    orig_init = cls.__init__

    def _patched_init(self, *args, **kwargs):
        orig_init(self, *args, **kwargs)
        try:
            _after_init(self)
        except Exception as exc:
            dev_log(f"[parity] post-init wiring failed: {exc}")

    cls.__init__ = _patched_init

    def _after_init(self):
        from cellium.core.config import APP_VERSION
        self.app_version = APP_VERSION
        try:
            lay = self.left_drawer.layout()
            if lay is not None and lay.count() > 1:
                sub = lay.itemAt(1).widget()
                if sub is not None and hasattr(sub, "setText"):
                    sub.setText(f"A Made Easy LLM Bridge · {APP_VERSION}")
        except Exception:
            pass
        self._parity_pages = {}
        self._parity_web_workers = []
        _insert_nav_buttons(self)
        _refresh_slash_commands(self)
        try:
            reg = getattr(self, "_command_registry", None)
            if reg is not None:
                reg.register("Open Arena (Multi-AI group chat)", self.open_arena_view,
                             category="Navigate", keywords="debate group chat arena")
                reg.register("Open Illume Studio (Image gallery)", self.open_illume_view,
                             category="Navigate", keywords="imagine art image gallery pollinations kaggle")
                reg.register("Open Kaggle Box (Kolab / KCT)", self.open_kolab_view,
                             category="Navigate", keywords="kaggle kcolab kct opencode cloud box")
        except Exception:
            pass
        try:
            self._refresh_parity_slash_commands = lambda: _refresh_slash_commands(self)
        except Exception:
            pass

    # ------------------------------------------------------------------ nav buttons

    def _insert_nav_buttons(self):
        try:
            lay = self.left_drawer.layout()
            if lay is None:
                return
            anchor = getattr(self, "btn_notes", None)
            idx = lay.indexOf(anchor) if anchor is not None else -1
            if idx < 0:
                # fallback: insert before the stretch / status labels
                idx = max(0, lay.count() - 5)
            entries = [
                ("  🎭 Arena", "Multi-AI group chat - 2 to 8 models debate, pause, resume, inject, export",
                 self.open_arena_view),
                ("  🎨 Illume Studio", "Multi-provider image generation + local gallery (Pollinations, AI Horde, HuggingFace, OpenAI, Kaggle GPU)",
                 self.open_illume_view),
                ("  ☁ Kaggle Box (KCT)", "Embedded Kolab / KCT - Kaggle box launch, terminal, files, git, chats, quota & live vitals",
                 self.open_kolab_view),
            ]
            for offset, (label, tip, cb) in enumerate(entries):
                btn = _make_sidebar_button(label, tip, cb)
                lay.insertWidget(idx + 1 + offset, btn)
                if "Arena" in label:
                    self._parity_nav_arena = btn
                elif "Illume" in label:
                    self._parity_nav_illume = btn
                else:
                    self._parity_nav_kolab = btn
        except Exception as exc:
            dev_log(f"[parity] nav buttons skipped: {exc}")

    # ------------------------------------------------------------------ page opener

    def _open_parity_page(self, key: str):
        try:
            from cellium.services.sound_engine import play_ui_sound
            play_ui_sound("click", 0.5)
        except Exception:
            pass
        pages = getattr(self, "_parity_pages", None)
        if pages is None:
            pages = {}
            self._parity_pages = pages
        page = pages.get(key)
        if page is None:
            if key == "arena":
                from cellium.ui.parity.arena_page import ArenaPage
                page = ArenaPage(self)
            elif key == "illume":
                from cellium.ui.parity.illume_page import IllumePage
                page = IllumePage(self)
            elif key == "kolab":
                from cellium.ui.parity.kolab_page import KolabPage
                page = KolabPage(self)
            else:
                return
            try:
                page.back_requested.connect(self.show_chat_view)
            except Exception:
                pass
            self.central_stack.addWidget(page)
            pages[key] = page
        if key == "kolab":
            try:
                page.ensure_loaded()
            except Exception as exc:
                dev_log(f"[KCT] ensure_loaded failed: {exc}")
        self.central_stack.setCurrentWidget(page)
        if key == "illume":
            try:
                page.refresh_gallery()
            except Exception:
                pass

    cls._open_parity_page = _open_parity_page
    cls.open_arena_view = lambda self: self._open_parity_page("arena")
    cls.open_illume_view = lambda self: self._open_parity_page("illume")
    cls.open_kolab_view = lambda self: self._open_parity_page("kolab")

    # ------------------------------------------------------------------ slash commands

    def _refresh_slash_commands(self):
        base = list(getattr(cls, "_parity_base_slash_commands", []) or [])
        existing = {c for c, _d in base}
        extras = [
            ("/compact", "📦 Compact this conversation (save context tokens)"),
            ("/web", "🌐 Search the live web (Exa, Tavily, Parallel, Firecrawl, TinyFish + news/Bing/DDG)"),
            ("/url", "🔗 Read a URL and ask Cel about its content"),
        ]
        for cmd, desc in extras:
            if cmd not in existing:
                base.append((cmd, desc))
                existing.add(cmd)
        try:
            entries = templates.load_templates()
        except Exception:
            entries = []
        for item in entries:
            cmd = str(item.get("slash") or "").strip()
            if cmd and cmd not in existing:
                base.append((cmd, f"🧩 {item.get('title') or cmd}"))
                existing.add(cmd)
        cls._SLASH_COMMANDS = list(base)
        try:
            self._slash_commands = list(base)
        except Exception:
            pass

    # ------------------------------------------------------------------ slash pick

    orig_pick = getattr(cls, "_pick_slash_command", None)

    def _pick_slash_command(self, row: int):
        fr = getattr(self, "_slash_popup", None)
        if fr is None or row < 0 or getattr(self, "_slash_committing", False):
            return orig_pick(self, row) if orig_pick else None
        try:
            item = fr._list.item(row)
            cmd = item.data(Qt.ItemDataRole.UserRole) if item is not None else None
        except Exception:
            cmd = None
        if cmd == "/compact":
            try:
                self._hide_slash_popup()
            except Exception:
                pass
            self._slash_committing = True
            try:
                self.edit_input.clear()
                self.compact_current_session()
            finally:
                self._slash_committing = False
            return
        if cmd in ("/web", "/url"):
            try:
                self._hide_slash_popup()
            except Exception:
                pass
            self._slash_committing = True
            try:
                self.edit_input.clear()
                self.edit_input.setPlainText(cmd + " ")
                self.edit_input.setFocus()
            finally:
                self._slash_committing = False
            return
        tpl = templates.find_template(cmd) if isinstance(cmd, str) and cmd.startswith("/") else None
        if tpl is not None:
            try:
                self._hide_slash_popup()
            except Exception:
                pass
            self._slash_committing = True
            try:
                self.edit_input.clear()
                self.edit_input.setPlainText(str(tpl.get("prompt") or ""))
                self.edit_input.setFocus()
            finally:
                self._slash_committing = False
            return
        if orig_pick:
            return orig_pick(self, row)
        return None

    cls._pick_slash_command = _pick_slash_command

    # ------------------------------------------------------------------ send intercept

    def _parity_pre_send(self) -> bool:
        raw = ""
        try:
            raw = self.edit_input.text().strip()
        except Exception:
            raw = ""
        low = raw.lower()
        if low == "/compact" or low.startswith("/compact "):
            self.edit_input.clear()
            self.compact_current_session()
            return True
        if low == "/web" or low.startswith("/web "):
            query = raw[4:].strip()
            self.edit_input.clear()
            if not query:
                self.edit_input.setPlainText("/web ")
                self.edit_input.setFocus()
                return True
            _handle_web_command(self, "search", query)
            return True
        if low == "/url" or low.startswith("/url "):
            target = raw[4:].strip()
            self.edit_input.clear()
            if not target:
                self.edit_input.setPlainText("/url ")
                self.edit_input.setFocus()
                return True
            _handle_web_command(self, "url", target)
            return True
        expanded = templates.expand_template_text(raw) if raw.startswith("/") else None
        if expanded is not None:
            self.edit_input.setPlainText(expanded)
        return False

    cls._parity_pre_send = _parity_pre_send

    def _handle_web_command(self, mode: str, target: str):
        try:
            from cellium.ui.parity.workers import WebFetchWorker
            worker = WebFetchWorker(mode, target, 8, self)
            workers = getattr(self, "_parity_web_workers", None)
            if workers is None:
                workers = []
                self._parity_web_workers = workers
            workers.append(worker)

            def _cleanup(_w=worker):
                try:
                    if worker in workers:
                        workers.remove(worker)
                except Exception:
                    pass

            def _done(result, _mode=mode, _target=target):
                try:
                    from cellium.core import web_tools
                    if _mode == "search":
                        rows = result if isinstance(result, list) else []
                        formatted = web_tools.format_search_results(rows[:8])
                        if len(formatted) > 4200:
                            formatted = formatted[:4200] + "\n…"
                        prompt = (
                            f"[Live web search results for: {_target}]\n{formatted}\n\n"
                            f"Use these live results to answer the query accurately. Cite sources when useful.\n\n"
                            f"Query: {_target}"
                        )
                    else:
                        text = str(result or "").strip()
                        if len(text) > 5000:
                            text = text[:5000] + "\n…"
                        prompt = (
                            f"[Content from {_target}]\n{text}\n\n"
                            "Summarize the key points and answer any likely question from this page."
                        )
                    self.edit_input.setPlainText(prompt)
                    self.send_message()
                except Exception as exc:
                    try:
                        self.show_toast(f"Web command failed: {exc}", icon="⚠️")
                    except Exception:
                        pass
                finally:
                    _cleanup()

            def _failed(message, _mode=mode, _target=target):
                try:
                    self.show_toast(f"{'Web search' if _mode == 'search' else 'URL read'} failed: {message}", icon="⚠️")
                finally:
                    _cleanup()

            worker.done.connect(_done)
            worker.failed.connect(_failed)
            worker.finished.connect(worker.deleteLater)
            worker.start()
            try:
                self.show_toast(
                    f"🔎 Searching the web for “{target}”…" if mode == "search"
                    else f"🔗 Reading {target}…",
                    icon="🌐",
                )
            except Exception:
                pass
        except Exception as exc:
            try:
                self.show_toast(f"Web command failed: {exc}", icon="⚠️")
            except Exception:
                pass

    cls._handle_web_command = _handle_web_command
    cls._refresh_parity_slash_commands = _refresh_slash_commands

    # ------------------------------------------------------------------ settings hook

    orig_open_settings = cls.open_settings_view

    def _open_settings_view(self, *args, **kwargs):
        result = orig_open_settings(self, *args, **kwargs)
        try:
            from cellium.ui.parity.settings_extras import attach_parity_settings
            attach_parity_settings(getattr(self, "settings_view", None), self)
        except Exception as exc:
            dev_log(f"[parity] settings tab attach failed: {exc}")
        return result

    cls.open_settings_view = _open_settings_view

    # ------------------------------------------------------------------ backup apply hook

    def _apply_imported_backup_state(self, result: dict):
        from cellium.core.utils import F_PRESETS, F_MEMPRESETS, load_json
        self.settings = dict(result.get("settings") or getattr(self, "settings", {}) or {})
        self.sessions = dict(result.get("sessions") or getattr(self, "sessions", {}) or {})
        try:
            self.presets = dict(result.get("personas") or load_json(F_PRESETS, getattr(self, "presets", {})))
            self.mem_presets = dict(result.get("memories") or load_json(F_MEMPRESETS, getattr(self, "mem_presets", {})))
        except Exception:
            pass
        if result.get("analytics") is not None:
            self.analytics_data = result.get("analytics")
        try:
            self.rebuild_available_models()
        except Exception:
            pass
        try:
            self.refresh_history_list(getattr(self, "search_history", None).text() if getattr(self, "search_history", None) is not None else "")
        except Exception:
            pass
        for fn_name in ("_sync_more_menu", "_refresh_system_prompt_memory"):
            try:
                fn = getattr(self, fn_name, None)
                if callable(fn):
                    fn()
            except Exception:
                pass
        try:
            if getattr(self, "analytics_view", None) is not None:
                self.analytics_view.set_data(self.analytics_data)
        except Exception:
            pass
        try:
            sv = getattr(self, "settings_view", None)
            if sv is not None:
                sv.settings = dict(self.settings)
        except Exception:
            pass
        pages = getattr(self, "_parity_pages", {}) or {}
        try:
            illume = pages.get("illume")
            if illume is not None:
                illume.refresh_gallery()
        except Exception:
            pass
        try:
            arena = pages.get("arena")
            if arena is not None:
                arena._sessions = arena._load_sessions()
                arena._select_latest_session()
        except Exception:
            pass
        try:
            self._refresh_parity_slash_commands()
        except Exception:
            pass

    cls.apply_imported_backup_state = _apply_imported_backup_state

    # ------------------------------------------------------------------ close hook

    orig_close = cls.closeEvent

    def _close_event(self, event):
        for key, page in (getattr(self, "_parity_pages", {}) or {}).items():
            try:
                if hasattr(page, "shutdown"):
                    page.shutdown()
            except Exception:
                pass
        for worker in list(getattr(self, "_parity_web_workers", []) or []):
            try:
                if worker.isRunning():
                    worker.requestInterruption()
                    worker.quit()
                    worker.wait(800)
            except Exception:
                pass
        return orig_close(self, event)

    cls.closeEvent = _close_event
