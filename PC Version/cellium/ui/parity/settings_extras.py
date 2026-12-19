"""Parity settings tab: prompt templates + full JSON backup/restore."""

from __future__ import annotations

import json
import os
from pathlib import Path

from PySide6.QtCore import Qt
from PySide6.QtWidgets import (
    QCheckBox,
    QFileDialog,
    QHBoxLayout,
    QLabel,
    QLineEdit,
    QListWidget,
    QListWidgetItem,
    QMessageBox,
    QPushButton,
    QTextEdit,
    QVBoxLayout,
    QWidget,
)

from cellium.core import backup, templates
from cellium.ui.parity.styles import INPUT_STYLE, make_sub, make_title, style_button


class ParitySettingsTab(QWidget):
    def __init__(self, mw, parent=None):
        super().__init__(parent)
        self.mw = mw
        self._current_template_id: str | None = None
        self._build_ui()
        self._reload_templates()

    def _build_ui(self) -> None:
        self.setStyleSheet("background: transparent;" + INPUT_STYLE)
        root = QVBoxLayout(self)
        root.setContentsMargins(16, 12, 16, 12)
        root.setSpacing(12)

        root.addWidget(make_title("🧩 Prompt Templates", 16))
        root.addWidget(make_sub(
            "Custom slash commands appear in the chat '/' popup. Built-ins include /compact, /summarize, /review, /explain, /polish, /ideas. "
            "Click a template to edit it, or use the buttons below."
        ))

        body = QHBoxLayout()
        body.setSpacing(12)
        self.template_list = QListWidget()
        self.template_list.setMinimumWidth(230)
        self.template_list.setMaximumWidth(290)
        self.template_list.setStyleSheet(
            "QListWidget { background: rgba(8,10,22,0.72); color: #F0E6FF; border: 1px solid rgba(147,51,234,0.35); border-radius: 10px; padding: 4px; }"
            "QListWidget::item { padding: 7px 8px; border-radius: 7px; }"
            "QListWidget::item:selected { background: rgba(147,51,234,0.45); color: white; }"
        )
        self.template_list.currentItemChanged.connect(self._on_template_selected)
        body.addWidget(self.template_list)

        editor = QVBoxLayout()
        editor.setSpacing(6)
        self.edit_slash = QLineEdit()
        self.edit_slash.setPlaceholderText("/trigger")
        editor.addWidget(QLabel("Slash trigger:"))
        editor.addWidget(self.edit_slash)
        self.edit_title = QLineEdit()
        self.edit_title.setPlaceholderText("Template title")
        editor.addWidget(QLabel("Title:"))
        editor.addWidget(self.edit_title)
        self.edit_prompt = QTextEdit()
        self.edit_prompt.setPlaceholderText("Prompt body inserted into the input box…")
        self.edit_prompt.setMinimumHeight(110)
        editor.addWidget(QLabel("Prompt body:"))
        editor.addWidget(self.edit_prompt, stretch=1)
        tpl_btns = QHBoxLayout()
        tpl_btns.setSpacing(6)
        btn_new = style_button(QPushButton("＋ New"), "ghost")
        btn_new.clicked.connect(self._new_template)
        tpl_btns.addWidget(btn_new)
        btn_save = style_button(QPushButton("💾 Save Template"), "primary")
        btn_save.clicked.connect(self._save_template)
        tpl_btns.addWidget(btn_save)
        btn_del = style_button(QPushButton("🗑 Delete"), "danger")
        btn_del.clicked.connect(self._delete_template)
        tpl_btns.addWidget(btn_del)
        btn_reset = style_button(QPushButton("↺ Reset Defaults"), "ghost")
        btn_reset.clicked.connect(self._reset_templates)
        tpl_btns.addWidget(btn_reset)
        tpl_btns.addStretch(1)
        editor.addLayout(tpl_btns)
        body.addLayout(editor, stretch=1)
        root.addLayout(body, stretch=1)

        root.addWidget(make_title("💾 Full Backup & Restore", 16))
        root.addWidget(make_sub(
            "Exports a portable JSON with settings, chats, identities, templates, analytics and Illume gallery metadata. "
            "API keys are optional and off by default."
        ))
        b_row = QHBoxLayout()
        b_row.setSpacing(8)
        self.chk_include_keys = QCheckBox("Include API keys in backup (sensitive)")
        b_row.addWidget(self.chk_include_keys)
        b_row.addStretch(1)
        btn_export = style_button(QPushButton("⬇ Export Backup JSON"), "success")
        btn_export.clicked.connect(self._export_backup)
        b_row.addWidget(btn_export)
        btn_import = style_button(QPushButton("⬆ Import Backup JSON"), "ghost")
        btn_import.clicked.connect(self._import_backup)
        b_row.addWidget(btn_import)
        root.addLayout(b_row)
        self.backup_status = QLabel("Backups are stored wherever you choose; nothing leaves this PC.")
        self.backup_status.setWordWrap(True)
        self.backup_status.setStyleSheet("color: #9BB0D4; font-size: 11px;")
        root.addWidget(self.backup_status)
        root.addStretch(0)

    # ------------------------------------------------------------------ templates

    def _reload_templates(self, select_id: str | None = None) -> None:
        self.template_list.blockSignals(True)
        self.template_list.clear()
        entries = templates.load_templates()
        selected_row = -1
        for index, item in enumerate(entries):
            label = f"{item['slash']}  ·  {item['title']}" + ("  (built-in)" if item.get("builtin") else "")
            li = QListWidgetItem(label)
            li.setData(Qt.ItemDataRole.UserRole, item["id"])
            self.template_list.addItem(li)
            if select_id and item["id"] == select_id:
                selected_row = index
        self.template_list.blockSignals(False)
        if selected_row >= 0:
            self.template_list.setCurrentRow(selected_row)
        elif entries:
            self.template_list.setCurrentRow(0)
        self._notify_slash_refresh()

    def _notify_slash_refresh(self) -> None:
        try:
            fn = getattr(self.mw, "_refresh_parity_slash_commands", None)
            if callable(fn):
                fn()
        except Exception:
            pass

    def _on_template_selected(self, current, _previous=None) -> None:
        if current is None:
            return
        tid = current.data(Qt.ItemDataRole.UserRole)
        for item in templates.load_templates():
            if item["id"] == tid:
                self._current_template_id = tid
                self.edit_slash.setText(item["slash"])
                self.edit_title.setText(item["title"])
                self.edit_prompt.setPlainText(item["prompt"])
                return

    def _new_template(self) -> None:
        self._current_template_id = None
        self.template_list.clearSelection()
        self.edit_slash.setText("/")
        self.edit_title.clear()
        self.edit_prompt.clear()
        self.edit_slash.setFocus()
        self.edit_slash.selectAll()

    def _save_template(self) -> None:
        slash = self.edit_slash.text().strip()
        title = self.edit_title.text().strip() or slash
        prompt = self.edit_prompt.toPlainText()
        if not slash or slash == "/":
            self.backup_status.setText("Enter a slash trigger like /summarize.")
            return
        if not prompt.strip():
            self.backup_status.setText("Prompt body cannot be empty.")
            return
        try:
            entry = templates.upsert_template(slash, title, prompt, template_id=self._current_template_id)
        except Exception as exc:
            self.backup_status.setText(f"Template error: {exc}")
            return
        self._current_template_id = entry["id"]
        self._reload_templates(entry["id"])
        self.backup_status.setText(f"Saved template {entry['slash']}.")
        try:
            self.mw.show_toast(f"Template {entry['slash']} saved", icon="🧩")
        except Exception:
            pass

    def _delete_template(self) -> None:
        if not self._current_template_id:
            self.backup_status.setText("Select a template to delete.")
            return
        templates.delete_template(self._current_template_id)
        self._current_template_id = None
        self._reload_templates()
        self._new_template()
        self.backup_status.setText("Template deleted.")

    def _reset_templates(self) -> None:
        templates.reset_default_templates()
        self._current_template_id = None
        self._reload_templates()
        self.backup_status.setText("Templates reset to defaults.")

    # ------------------------------------------------------------------ backup

    def _export_backup(self) -> None:
        include_keys = bool(self.chk_include_keys.isChecked())
        path, _ = QFileDialog.getSaveFileName(
            self,
            "Export Cellium Backup",
            f"cellium-backup-v2612.19.0-{os.path.basename(str(getattr(self.mw, 'current_sid', '') or 'data'))}.json",
            "JSON Files (*.json)",
        )
        if not path:
            return
        try:
            payload = backup.export_backup(
                dict(getattr(self.mw, "settings", {}) or {}),
                dict(getattr(self.mw, "sessions", {}) or {}),
                include_api_keys=include_keys,
            )
            backup.save_backup_file(path, payload)
            self.backup_status.setText(
                f"Exported backup to {path} · keys included: {'YES' if include_keys else 'no'} · "
                f"{len(payload.get('sessions') or {})} chats, {len(payload.get('templates') or [])} templates, "
                f"{len(payload.get('illumeArtworks') or [])} artworks."
            )
        except Exception as exc:
            self.backup_status.setText(f"Export failed: {exc}")

    def _import_backup(self) -> None:
        path, _ = QFileDialog.getOpenFileName(self, "Import Cellium Backup", "", "JSON Files (*.json)")
        if not path:
            return
        try:
            payload = backup.load_backup_file(path)
            result = backup.import_backup(payload, write_to_disk=True)
            summary = result.get("summary") or {}
            mw = self.mw
            mw.settings = dict(result.get("settings") or mw.settings)
            if hasattr(mw, "apply_imported_backup_state"):
                mw.apply_imported_backup_state(result)
            else:
                mw.sessions = dict(result.get("sessions") or mw.sessions)
                try:
                    mw.rebuild_available_models()
                    mw.refresh_history_list()
                except Exception:
                    pass
            try:
                self.settings = dict(mw.settings)
            except Exception:
                pass
            self._reload_templates()
            self.backup_status.setText(
                "Imported backup: "
                f"{summary.get('sessionsRestored', 0)} chats, "
                f"{summary.get('arenaSessionsRestored', 0)} arenas, "
                f"{summary.get('templatesRestored', 0)} templates, "
                f"{summary.get('memoriesRestored', 0)} memories, "
                f"{summary.get('artworksRestored', 0)} artworks."
            )
            try:
                mw.show_toast("Backup imported and applied ✨", icon="💾")
            except Exception:
                pass
        except Exception as exc:
            self.backup_status.setText(f"Import failed: {exc}")


def attach_parity_settings(settings_view, mw) -> None:
    """Append the Templates & Backup tab once to a fresh SettingsWidgetNew."""
    if settings_view is None or getattr(settings_view, "_parity_tab_added", False):
        return
    try:
        tab, _content, _layout = settings_view._make_tab("🧩 Templates & Backup")
        widget = ParitySettingsTab(mw, tab)
        _layout.addWidget(widget, stretch=1)
    except Exception:
        # Fallback simple container if the host's _make_tab signature changes.
        tab = QWidget()
        lay = QVBoxLayout(tab)
        widget = ParitySettingsTab(mw, tab)
        lay.addWidget(widget)
    settings_view.tab_widget.addTab(tab, "🧩 Templates & Backup")
    settings_view._parity_tab_added = True
    # Add the matching wrapping pill button to the existing tab nav flow.
    try:
        idx = settings_view.tab_widget.count() - 1
        btn = QPushButton("🧩 Templates && Backup")
        btn.setObjectName("SettingsTabPill")
        btn.setCheckable(True)
        btn.setAutoExclusive(True)
        btn.setCursor(Qt.CursorShape.PointingHandCursor)
        btn.clicked.connect(lambda _checked=False, i=idx: settings_view.tab_widget.setCurrentIndex(i))
        flow = settings_view._tab_buttons[0].parentWidget().layout()
        flow.addWidget(btn)
        settings_view._tab_buttons.append(btn)
        settings_view._sync_tab_nav(settings_view.tab_widget.currentIndex())
    except Exception:
        pass
