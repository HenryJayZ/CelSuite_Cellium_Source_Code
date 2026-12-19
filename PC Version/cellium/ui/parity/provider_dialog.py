"""Searchable 252-provider catalog browser for the PC Model Hub."""

from __future__ import annotations

from PySide6.QtCore import Qt
from PySide6.QtWidgets import (
    QComboBox,
    QDialog,
    QHBoxLayout,
    QLabel,
    QLineEdit,
    QListWidget,
    QListWidgetItem,
    QPushButton,
    QVBoxLayout,
)

from cellium.core.provider_catalog import (
    CATEGORIES,
    PROVIDER_CATALOG,
    catalog_name,
    catalog_stats,
    search_catalog,
)
from cellium.ui.parity.styles import GHOST_BTN, INPUT_STYLE, PRIMARY_BTN, make_sub, make_title, style_button


class ProviderCatalogDialog(QDialog):
    def __init__(self, existing_defs: dict | None = None, parent=None):
        super().__init__(parent)
        self.setWindowTitle("Provider Catalog - 252 providers")
        self.setModal(True)
        self.resize(820, 640)
        self.setStyleSheet(
            "QDialog { background: #0B0716; } QLabel { color: #F8F4FF; border: none; }"
            + INPUT_STYLE
            + "QListWidget { background: rgba(8,10,22,0.78); color: #F0E6FF; border: 1px solid rgba(147,51,234,0.35); border-radius: 12px; padding: 4px; outline: none; }"
            "QListWidget::item { padding: 8px 10px; border-radius: 8px; }"
            "QListWidget::item:hover { background: rgba(147,51,234,0.20); }"
            "QListWidget::item:selected { background: rgba(147,51,234,0.46); color: white; }"
        )
        self.existing_defs = dict(existing_defs or {})
        self._entries: list[dict] = []
        self._selected_entry: dict | None = None

        root = QVBoxLayout(self)
        root.setContentsMargins(20, 18, 20, 18)
        root.setSpacing(10)
        root.addWidget(make_title("🌐 Provider Catalog", 20))
        stats = catalog_stats()
        root.addWidget(make_sub(
            f"{stats['total']} providers across {len(stats['categories'])} categories. "
            "Keyless providers (Pollinations, AI Horde, local servers) work immediately; keyed providers are key-first and fetch live models."
        ))

        filters = QHBoxLayout()
        filters.setSpacing(8)
        self.search = QLineEdit()
        self.search.setPlaceholderText("Search providers by name, URL, model, category…")
        self.search.textChanged.connect(self._refresh)
        filters.addWidget(self.search, stretch=1)
        self.category = QComboBox()
        self.category.addItems(CATEGORIES)
        self.category.currentTextChanged.connect(self._refresh)
        self.category.setMinimumWidth(150)
        filters.addWidget(self.category)
        root.addLayout(filters)

        self.count_label = QLabel("")
        self.count_label.setStyleSheet("color: #B9A6D8; font-size: 11px;")
        root.addWidget(self.count_label)

        self.list = QListWidget()
        self.list.itemDoubleClicked.connect(lambda _item: self._accept_selected())
        self.list.currentItemChanged.connect(self._on_sel)
        root.addWidget(self.list, stretch=1)

        btns = QHBoxLayout()
        self.detail = QLabel("Select a provider to see its endpoint.")
        self.detail.setWordWrap(True)
        self.detail.setStyleSheet("color: #C9B8E8; font-size: 11px;")
        btns.addWidget(self.detail, stretch=1)
        cancel = style_button(QPushButton("Cancel"), "ghost")
        cancel.clicked.connect(self.reject)
        btns.addWidget(cancel)
        self.choose_btn = style_button(QPushButton("Use Provider"), "primary")
        self.choose_btn.clicked.connect(self._accept_selected)
        btns.addWidget(self.choose_btn)
        root.addLayout(btns)

        self._refresh()
        self.search.setFocus()

    def _refresh(self, *_args) -> None:
        rows = search_catalog(self.search.text(), self.category.currentText())
        self._entries = rows
        self.list.clear()
        for entry in rows:
            name = catalog_name(entry, self.existing_defs)
            req = "no key" if not entry.get("requires_key", True) else "BYOK"
            proto = "" if (entry.get("protocol") or "openai") == "openai" else f" · {entry.get('protocol')}"
            label = f"{entry.get('name', name)}   ·   {entry.get('category', '')}   ·   {req}{proto}\n{entry.get('base_url', '')}"
            item = QListWidgetItem(label)
            item.setData(Qt.ItemDataRole.UserRole, entry)
            self.list.addItem(item)
        self.count_label.setText(f"Showing {len(rows)} of {len(PROVIDER_CATALOG)} providers")
        if rows:
            self.list.setCurrentRow(0)
        else:
            self.detail.setText("No providers match that search.")

    def _on_sel(self, current, _previous=None) -> None:
        if current is None:
            return
        entry = current.data(Qt.ItemDataRole.UserRole) or {}
        self._selected_entry = entry
        pc_name = catalog_name(entry, self.existing_defs)
        self.detail.setText(
            f"PC provider name: {pc_name}  ·  endpoint: {entry.get('base_url', '')}"
            + ("  ·  keyless" if not entry.get("requires_key", True) else "  ·  API key required")
        )
        self.choose_btn.setEnabled(entry.get("id") != "preset_on_device")

    def _accept_selected(self) -> None:
        item = self.list.currentItem()
        if item is None:
            return
        entry = item.data(Qt.ItemDataRole.UserRole) or {}
        if entry.get("id") == "preset_on_device":
            return
        self._selected_entry = entry
        self.accept()

    def selected_entry(self) -> dict | None:
        return self._selected_entry

    def selected_provider_name(self) -> str:
        if not self._selected_entry:
            return ""
        return catalog_name(self._selected_entry, self.existing_defs)
