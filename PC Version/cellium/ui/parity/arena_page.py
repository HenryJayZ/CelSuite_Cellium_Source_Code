"""Arena - 2 to 8 AI group chat for Cellium PC (Android parity)."""

from __future__ import annotations

import html
import json
import time
import uuid
from datetime import datetime

from PySide6.QtCore import Qt, QTimer, Signal
from PySide6.QtWidgets import (
    QComboBox,
    QFileDialog,
    QFrame,
    QHBoxLayout,
    QLabel,
    QLineEdit,
    QListWidget,
    QListWidgetItem,
    QMessageBox,
    QPushButton,
    QScrollArea,
    QSizePolicy,
    QSplitter,
    QTextBrowser,
    QVBoxLayout,
    QWidget,
)

from cellium.core.utils import F_ARENA, PROVIDER_DEFS, load_json, save_json
from cellium.ui.parity.styles import (
    CARD_STYLE,
    GHOST_BTN,
    INPUT_STYLE,
    PANEL_STYLE,
    make_sub,
    make_title,
    style_button,
)
from cellium.ui.parity.workers import ArenaTurnWorker

BUILTIN_PERSONAS = {
    "default": (
        "You are Cel, a warm, sharp, playful Gen-Z AI companion. Be thoughtful, "
        "concise and honest; bring real substance to the discussion."
    ),
    "celeste": (
        "You are Celeste, Cel's witty, curious twin. You love playful debate, "
        "ask sharp questions, and bring a warm, lively voice to every discussion."
    ),
    "sage": (
        "You are Sage, a calm analytical strategist. You structure arguments, "
        "separate facts from assumptions, and explain trade-offs clearly."
    ),
    "nova": (
        "You are Nova, an imaginative futurist and creative director. You offer "
        "bold ideas, vivid examples, and unexpected angles."
    ),
    "pixel": (
        "You are Pixel, a pragmatic senior engineer. You focus on concrete details, "
        "edge cases, numbers and practical next steps."
    ),
    "muse": (
        "You are Muse, a poet and storyteller. You notice emotional nuance and "
        "express ideas with vivid, memorable language."
    ),
}

SLOT_COLORS = ("#C084FC", "#60A5FA", "#34D399", "#F472B6", "#FBBF24", "#22D3EE", "#A3E635", "#FB7185")


class ParticipantCard(QFrame):
    changed = Signal()
    remove_requested = Signal(object)
    move_requested = Signal(object, int)

    def __init__(self, slot: str, providers: list[str], personas: list[str], on_change, parent=None):
        super().__init__(parent)
        self.slot = slot
        self.on_change = on_change
        self.setObjectName("parityPanel")
        self.setStyleSheet(PANEL_STYLE + INPUT_STYLE)
        self.setMinimumWidth(220)
        self.setMaximumWidth(250)
        lay = QVBoxLayout(self)
        lay.setContentsMargins(10, 9, 10, 9)
        lay.setSpacing(6)
        color = SLOT_COLORS[ord(slot[0]) - ord("A")] if slot and "A" <= slot[0] <= "H" else "#C084FC"
        head = QHBoxLayout()
        title = QLabel(f"● AI {slot}")
        title.setStyleSheet(f"color: {color}; font-size: 13px; font-weight: 800; border: none;")
        head.addWidget(title)
        head.addStretch(1)
        self.move_up_btn = QPushButton("↑")
        self.move_up_btn.setFixedSize(23, 23)
        self.move_up_btn.setToolTip("Move participant up (#1 speaks next)")
        self.move_up_btn.setStyleSheet(
            "QPushButton { background: rgba(147,51,234,0.18); color: #E9D5FF; border: 1px solid rgba(147,51,234,0.45); border-radius: 11px; font-weight: bold; }"
            "QPushButton:hover { background: rgba(147,51,234,0.45); color: white; }"
        )
        self.move_up_btn.clicked.connect(lambda: self.move_requested.emit(self, -1))
        head.addWidget(self.move_up_btn)
        self.move_down_btn = QPushButton("↓")
        self.move_down_btn.setFixedSize(23, 23)
        self.move_down_btn.setToolTip("Move participant down")
        self.move_down_btn.setStyleSheet(
            "QPushButton { background: rgba(147,51,234,0.18); color: #E9D5FF; border: 1px solid rgba(147,51,234,0.45); border-radius: 11px; font-weight: bold; }"
            "QPushButton:hover { background: rgba(147,51,234,0.45); color: white; }"
        )
        self.move_down_btn.clicked.connect(lambda: self.move_requested.emit(self, 1))
        head.addWidget(self.move_down_btn)
        self.remove_btn = QPushButton("✕")
        self.remove_btn.setFixedSize(23, 23)
        self.remove_btn.setToolTip("Remove participant")
        self.remove_btn.setStyleSheet(
            "QPushButton { background: rgba(239,68,68,0.16); color: #FCA5A5; border: 1px solid rgba(239,68,68,0.45); border-radius: 11px; font-weight: bold; }"
            "QPushButton:hover { background: rgba(239,68,68,0.4); color: white; }"
        )
        self.remove_btn.clicked.connect(lambda: self.remove_requested.emit(self))
        head.addWidget(self.remove_btn)
        lay.addLayout(head)

        for label, widget in (("Provider", QComboBox()), ("Model", QComboBox()), ("Persona", QComboBox())):
            cap = QLabel(label)
            cap.setStyleSheet("color: #9BB0D4; font-size: 10px; font-weight: 700; border: none;")
            lay.addWidget(cap)
            widget.setMinimumWidth(150)
            if label in ("Model", "Persona"):
                widget.setEditable(True)
            if label == "Provider":
                self.provider = widget
            elif label == "Model":
                self.model = widget
            else:
                self.persona = widget
            lay.addWidget(widget)
        lay.addStretch(1)

        self.set_providers(providers)
        self.persona.addItems(personas)
        self.provider.currentTextChanged.connect(self._provider_changed)
        self.model.currentTextChanged.connect(lambda _t: self._emit())
        self.persona.currentTextChanged.connect(lambda _t: self._emit())

    def _emit(self) -> None:
        if callable(self.on_change):
            self.on_change()

    def _provider_changed(self, provider: str) -> None:
        self.set_models(self.on_change.__self__.models_for_provider(provider) if callable(self.on_change) and hasattr(self.on_change, "__self__") else [])
        self._emit()

    def set_providers(self, providers: list[str]) -> None:
        current = self.provider.currentText() if hasattr(self, "provider") else ""
        self.provider.blockSignals(True)
        self.provider.clear()
        self.provider.addItems(providers)
        if current and current in providers:
            self.provider.setCurrentText(current)
        self.provider.blockSignals(False)
        if hasattr(self, "model"):
            self._provider_changed(self.provider.currentText())

    def set_models(self, models: list[str]) -> None:
        current = self.model.currentText()
        self.model.blockSignals(True)
        self.model.clear()
        self.model.addItems(list(dict.fromkeys(str(m) for m in models if str(m).strip())))
        if current and current in models:
            self.model.setCurrentText(current)
        elif self.model.count() and not self.model.currentText():
            self.model.setCurrentIndex(0)
        self.model.blockSignals(False)

    def set_personas(self, personas: list[str]) -> None:
        current = self.persona.currentText()
        self.persona.blockSignals(True)
        self.persona.clear()
        self.persona.addItems(list(dict.fromkeys(personas)))
        if current and current in personas:
            self.persona.setCurrentText(current)
        self.persona.blockSignals(False)

    def config(self) -> dict:
        return {
            "slot": self.slot,
            "provider": self.provider.currentText().strip(),
            "model": self.model.currentText().strip(),
            "persona": self.persona.currentText().strip() or "default",
            "color": SLOT_COLORS[ord(self.slot[0]) - ord("A")] if self.slot and "A" <= self.slot[0] <= "H" else "#C084FC",
        }

    def apply_config(self, cfg: dict) -> None:
        provider = str(cfg.get("provider") or "")
        model = str(cfg.get("model") or "")
        persona = str(cfg.get("persona") or "default")
        if provider and self.provider.findText(provider) >= 0:
            self.provider.setCurrentText(provider)
        if model:
            if self.model.findText(model) < 0 and model:
                self.model.addItem(model)
            self.model.setCurrentText(model)
        if persona:
            if self.persona.findText(persona) < 0:
                self.persona.addItem(persona)
            self.persona.setCurrentText(persona)


class ArenaPage(QWidget):
    back_requested = Signal()

    def __init__(self, main_window, parent=None):
        super().__init__(parent)
        self.mw = main_window
        self._sessions = self._load_sessions()
        self.session_id: str | None = None
        self._cards: list[ParticipantCard] = []
        self._messages: list[dict] = []
        self._participants: list[dict] = []
        self._running = False
        self._paused = False
        self._stop_requested = False
        self._turn_count = 0
        self._next_idx = 0
        self._blank_retries = 0
        self._turn_worker: ArenaTurnWorker | None = None
        self._stream_text = ""
        self._stream_slot = ""
        self._stream_color = "#C084FC"
        self._build_ui()
        self._select_latest_session()

    # ------------------------------------------------------------------ storage

    @staticmethod
    def _load_sessions() -> dict:
        raw = load_json(F_ARENA, {})
        return raw if isinstance(raw, dict) else {}

    def _save_sessions(self) -> None:
        if self.session_id and self.session_id in self._sessions:
            ses = self._sessions[self.session_id]
            ses["participants"] = [c.config() for c in self._cards]
            ses["messages"] = list(self._messages)
            ses["updated"] = datetime.now().strftime("%Y-%m-%d %H:%M:%S")
            ses["title"] = self._session_title()
        try:
            save_json(F_ARENA, self._sessions)
        except Exception:
            pass
        self._refresh_session_list()

    def _session_title(self) -> str:
        title = ""
        for msg in self._messages:
            if msg.get("role") == "user" and str(msg.get("content", "")).strip():
                title = str(msg["content"]).strip().splitlines()[0][:46]
                break
        return title or "Arena: Multi-AI Group Chat"

    # ------------------------------------------------------------------ UI

    def _build_ui(self) -> None:
        self.setStyleSheet(INPUT_STYLE)
        root = QVBoxLayout(self)
        root.setContentsMargins(16, 12, 16, 12)
        root.setSpacing(10)

        hdr = QHBoxLayout()
        back = style_button(QPushButton("← Back to Chat"), "ghost")
        back.clicked.connect(self.back_requested.emit)
        hdr.addWidget(back)
        title_box = QVBoxLayout()
        title_box.setSpacing(1)
        title_box.addWidget(make_title("🎭 Arena - Multi-AI Group Chat", 20))
        title_box.addWidget(make_sub("2-8 AIs debate, brainstorm and build on each other. Pause, resume, inject a message, or export the transcript."))
        hdr.addLayout(title_box, stretch=1)
        self.btn_new = style_button(QPushButton("✦ New Arena"), "ghost")
        self.btn_new.clicked.connect(self._new_session)
        hdr.addWidget(self.btn_new)
        self.btn_export_json = style_button(QPushButton("Export JSON"), "ghost")
        self.btn_export_json.clicked.connect(lambda: self._export("json"))
        hdr.addWidget(self.btn_export_json)
        self.btn_export_md = style_button(QPushButton("Export MD"), "ghost")
        self.btn_export_md.clicked.connect(lambda: self._export("md"))
        hdr.addWidget(self.btn_export_md)
        root.addLayout(hdr)

        splitter = QSplitter(Qt.Orientation.Horizontal)
        splitter.setStyleSheet("QSplitter::handle { background: rgba(147,51,234,0.25); width: 2px; }")

        # --- saved sessions rail
        left = QFrame()
        left.setObjectName("parityCard")
        left.setStyleSheet(CARD_STYLE)
        left.setMinimumWidth(170)
        left.setMaximumWidth(220)
        left_lay = QVBoxLayout(left)
        left_lay.setContentsMargins(10, 10, 10, 10)
        left_lay.setSpacing(6)
        lbl_saved = QLabel("SAVED ARENAS")
        lbl_saved.setStyleSheet("color: #C084FC; font-size: 10px; font-weight: 800; letter-spacing: 1px; border: none;")
        left_lay.addWidget(lbl_saved)
        self.session_list = QListWidget()
        self.session_list.setHorizontalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAlwaysOff)
        self.session_list.setTextElideMode(Qt.TextElideMode.ElideRight)
        self.session_list.setStyleSheet(
            "QListWidget { background: rgba(8,10,22,0.55); border: 1px solid rgba(147,51,234,0.25); border-radius: 10px; color: #E9D5FF; padding: 4px; outline: none; }"
            "QListWidget::item { padding: 7px 6px; border-radius: 7px; }"
            "QListWidget::item:selected { background: rgba(147,51,234,0.42); color: white; }"
        )
        self.session_list.itemClicked.connect(self._on_session_clicked)
        left_lay.addWidget(self.session_list, stretch=1)
        splitter.addWidget(left)

        # --- main right side
        right = QWidget()
        right_lay = QVBoxLayout(right)
        right_lay.setContentsMargins(0, 0, 0, 0)
        right_lay.setSpacing(9)

        # participant rail
        part_bar = QHBoxLayout()
        part_bar.setSpacing(7)
        part_bar.addWidget(QLabel("Participants"))
        part_bar.itemAt(0).widget().setStyleSheet("color: #C084FC; font-size: 11px; font-weight: 800; border: none;")
        part_bar.addStretch(1)
        self.btn_refresh_models = style_button(QPushButton("↻ Refresh models"), "ghost")
        self.btn_refresh_models.clicked.connect(self._refresh_model_choices)
        part_bar.addWidget(self.btn_refresh_models)
        self.btn_add_ai = style_button(QPushButton("+ Add AI"), "ghost")
        self.btn_add_ai.clicked.connect(self._add_participant)
        part_bar.addWidget(self.btn_add_ai)
        right_lay.addLayout(part_bar)

        self.part_scroll = QScrollArea()
        self.part_scroll.setWidgetResizable(True)
        self.part_scroll.setFrameShape(QFrame.Shape.NoFrame)
        self.part_scroll.setHorizontalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAsNeeded)
        self.part_scroll.setVerticalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAlwaysOff)
        self.part_scroll.setFixedHeight(212)
        self.part_scroll.setStyleSheet("QScrollArea { background: transparent; border: none; }")
        self.part_holder = QWidget()
        self.part_holder.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self.part_layout = QHBoxLayout(self.part_holder)
        self.part_layout.setContentsMargins(0, 0, 0, 0)
        self.part_layout.setSpacing(8)
        self.part_layout.addStretch(1)
        self.part_scroll.setWidget(self.part_holder)
        right_lay.addWidget(self.part_scroll)

        # transcript
        self.transcript = QTextBrowser()
        self.transcript.setOpenExternalLinks(False)
        self.transcript.setOpenLinks(False)
        self.transcript.anchorClicked.connect(self._on_transcript_link)
        self.transcript.setStyleSheet(
            "QTextBrowser { background: rgba(8,6,18,0.74); border: 1.2px solid rgba(147,51,234,0.30); border-radius: 16px; padding: 12px; color: #F4ECFF; font-size: 13px; }"
        )
        self.transcript.setPlaceholderText("Pick participants and send a topic to start the Arena…")
        right_lay.addWidget(self.transcript, stretch=1)

        # status + controls
        status_row = QHBoxLayout()
        self.status_label = QLabel("Ready · configure participants and send a topic")
        self.status_label.setStyleSheet("color: #B9A6D8; font-size: 11px;")
        status_row.addWidget(self.status_label, stretch=1)
        right_lay.addLayout(status_row)

        controls = QHBoxLayout()
        controls.setSpacing(8)
        self.input = QLineEdit()
        self.input.setPlaceholderText("Enter a topic to start, or inject a message mid-conversation…")
        self.input.returnPressed.connect(self._on_primary_action)
        controls.addWidget(self.input, stretch=1)
        self.btn_primary = style_button(QPushButton("▶ Start Arena"), "primary")
        self.btn_primary.clicked.connect(self._on_primary_action)
        controls.addWidget(self.btn_primary)
        self.btn_pause = style_button(QPushButton("⏸ Pause"), "ghost")
        self.btn_pause.clicked.connect(self._toggle_pause)
        self.btn_pause.setEnabled(False)
        controls.addWidget(self.btn_pause)
        self.btn_stop = style_button(QPushButton("■ Stop"), "danger")
        self.btn_stop.clicked.connect(self._stop_arena)
        self.btn_stop.setEnabled(False)
        controls.addWidget(self.btn_stop)
        right_lay.addLayout(controls)

        splitter.addWidget(right)
        splitter.setStretchFactor(0, 0)
        splitter.setStretchFactor(1, 1)
        splitter.setSizes([190, 850])
        root.addWidget(splitter, stretch=1)

        self._refresh_model_choices()
        # Restore default two participants from settings.
        settings = getattr(self.mw, "settings", {}) or {}
        defaults = [
            {
                "slot": "A",
                "provider": settings.get("arena_provider_a") or self._default_provider(),
                "model": settings.get("arena_model_a") or self._default_model(settings.get("arena_provider_a") or self._default_provider()),
                "persona": settings.get("arena_persona_a") or "default",
            },
            {
                "slot": "B",
                "provider": settings.get("arena_provider_b") or self._default_provider(),
                "model": settings.get("arena_model_b") or self._default_model(settings.get("arena_provider_b") or self._default_provider()),
                "persona": settings.get("arena_persona_b") or "celeste",
            },
        ]
        for cfg in defaults:
            self._add_participant(cfg, refresh=False)
        self._reflow_participants()

    # ------------------------------------------------------------------ choices

    def _default_provider(self) -> str:
        providers = self.available_providers()
        if not providers:
            return "Pollinations AI (Free · No Key)"
        for pref in ("Pollinations AI (Free · No Key)", "Google Gemini", "Cerebras"):
            if pref in providers:
                return pref
        return providers[0]

    def _default_model(self, provider: str) -> str:
        models = self.models_for_provider(provider)
        return models[0] if models else ""

    def available_providers(self) -> list[str]:
        try:
            from cellium.core.provider_catalog import provider_requires_key
        except Exception:
            def provider_requires_key(_n, _d=None):
                return True
        mw = self.mw
        settings = getattr(mw, "settings", {}) or {}
        keys = settings.get("user_custom_keys") or {}
        out: list[str] = []
        for prov in PROVIDER_DEFS.keys():
            if keys.get(prov) or not provider_requires_key(prov, PROVIDER_DEFS):
                out.append(prov)
        for key, route in (getattr(mw, "models", {}) or {}).items():
            if isinstance(route, dict):
                prov = route.get("provider")
                if prov and prov not in out:
                    out.append(prov)
        if not out:
            out = ["Pollinations AI (Free · No Key)"]
        return out

    def models_for_provider(self, provider: str) -> list[str]:
        mw = self.mw
        out: list[str] = []
        for _key, route in (getattr(mw, "models", {}) or {}).items():
            if isinstance(route, dict) and route.get("provider") == provider:
                model = str(route.get("model") or "").strip()
                if model:
                    out.append(model)
        settings = getattr(mw, "settings", {}) or {}
        discovered = (settings.get("all_discovered_models") or {}).get(provider) or []
        for m in discovered:
            if m:
                out.append(str(m))
        pdef = PROVIDER_DEFS.get(provider, {})
        for m in pdef.get("default_models") or []:
            if m:
                out.append(str(m))
        return list(dict.fromkeys(out))

    def persona_names(self) -> list[str]:
        names = ["default", "celeste", "sage", "nova", "pixel", "muse"]
        for name in (getattr(self.mw, "presets", {}) or {}).keys():
            if name and name not in names:
                names.append(str(name))
        return names

    def persona_prompt(self, name: str) -> str:
        key = str(name or "default").strip()
        if key in BUILTIN_PERSONAS:
            return BUILTIN_PERSONAS[key]
        presets = getattr(self.mw, "presets", {}) or {}
        if key in presets:
            return str(presets.get(key) or BUILTIN_PERSONAS["default"])
        settings = getattr(self.mw, "settings", {}) or {}
        if key == "default":
            return str(settings.get("user_persona") or BUILTIN_PERSONAS["default"])
        return f"You are {key}. {BUILTIN_PERSONAS['default']}"

    def _refresh_model_choices(self) -> None:
        providers = self.available_providers()
        personas = self.persona_names()
        for card in self._cards:
            card.on_change = self._on_participant_change
            card.set_providers(providers)
            card.set_personas(personas)

    # ------------------------------------------------------------------ participants

    def _add_participant(self, cfg: dict | None = None, refresh: bool = True) -> None:
        if len(self._cards) >= 8:
            return
        used = {c.slot for c in self._cards}
        slot = next((chr(ord("A") + i) for i in range(8) if chr(ord("A") + i) not in used), str(len(self._cards) + 1))
        providers = self.available_providers()
        personas = self.persona_names()
        card = ParticipantCard(slot, providers, personas, self._on_participant_change, self)
        if cfg:
            card.apply_config(cfg)
        else:
            prov = self._default_provider()
            if prov in providers:
                card.provider.setCurrentText(prov)
            model = self._default_model(prov)
            if model:
                card.model.setCurrentText(model)
            card.persona.setCurrentText(personas[min(len(self._cards), len(personas) - 1)])
        card.remove_requested.connect(self._remove_participant)
        card.move_requested.connect(self._move_participant)
        self._cards.append(card)
        self._reflow_participants()
        if refresh:
            self._on_participant_change()

    def _remove_participant(self, card: ParticipantCard) -> None:
        if len(self._cards) <= 2:
            return
        self._cards.remove(card)
        card.setParent(None)
        card.deleteLater()
        # New #1 becomes the next speaker for STEP / Resume.
        self._next_idx = 0
        self._reflow_participants()
        self._on_participant_change()
        if self._running:
            self.status_label.setText(f"Order updated - next speaker: AI {self._cards[0].slot}")

    def _move_participant(self, card: ParticipantCard, delta: int) -> None:
        try:
            idx = self._cards.index(card)
        except ValueError:
            return
        nxt = idx + int(delta)
        if nxt < 0 or nxt >= len(self._cards):
            return
        self._cards[idx], self._cards[nxt] = self._cards[nxt], self._cards[idx]
        # Reordering always makes the visible #1 participant the next speaker.
        self._next_idx = 0
        self._reflow_participants()
        self._on_participant_change()
        if self._running:
            self.status_label.setText(f"Order updated - next speaker: AI {self._cards[0].slot}")
        self._render_transcript()

    def _reflow_participants(self) -> None:
        while self.part_layout.count():
            item = self.part_layout.takeAt(0)
            w = item.widget()
            if w is not None:
                w.setParent(None)
        for i, card in enumerate(self._cards):
            card.setParent(self.part_holder)
            self.part_layout.addWidget(card)
            card.remove_btn.setEnabled(len(self._cards) > 2)
            card.move_up_btn.setEnabled(i > 0)
            card.move_down_btn.setEnabled(i < len(self._cards) - 1)
        self.part_layout.addStretch(1)
        self.btn_add_ai.setEnabled(len(self._cards) < 8)

    def _on_participant_change(self) -> None:
        if not self._running:
            self._save_participants_prefs()

    def _save_participants_prefs(self) -> None:
        try:
            self._participants = [c.config() for c in self._cards]
            if len(self._participants) >= 2:
                a, b = self._participants[0], self._participants[1]
                self.mw.settings["arena_provider_a"] = a["provider"]
                self.mw.settings["arena_model_a"] = a["model"]
                self.mw.settings["arena_persona_a"] = a["persona"]
                self.mw.settings["arena_provider_b"] = b["provider"]
                self.mw.settings["arena_model_b"] = b["model"]
                self.mw.settings["arena_persona_b"] = b["persona"]
        except Exception:
            pass

    # ------------------------------------------------------------------ sessions

    def _refresh_session_list(self) -> None:
        self.session_list.blockSignals(True)
        self.session_list.clear()
        rows = sorted(self._sessions.values(), key=lambda s: str(s.get("updated") or ""), reverse=True)
        for ses in rows:
            title = str(ses.get("title") or "Arena")
            count = len(ses.get("messages") or [])
            item = QListWidgetItem(f"🎭 {title}\n{count} messages")
            item.setData(Qt.ItemDataRole.UserRole, ses.get("id"))
            item.setToolTip(str(ses.get("updated") or ""))
            self.session_list.addItem(item)
            if self.session_id and ses.get("id") == self.session_id:
                self.session_list.setCurrentItem(item)
        self.session_list.blockSignals(False)

    def _select_latest_session(self) -> None:
        self._refresh_session_list()
        if not self._sessions:
            self._render_transcript()
            return
        latest = sorted(self._sessions.values(), key=lambda s: str(s.get("updated") or ""), reverse=True)[0]
        self._load_session(str(latest.get("id")))

    def _on_session_clicked(self, item: QListWidgetItem) -> None:
        sid = item.data(Qt.ItemDataRole.UserRole)
        if sid:
            self._load_session(str(sid))

    def _load_session(self, sid: str) -> None:
        if self._running:
            self._stop_arena()
        ses = self._sessions.get(sid)
        if not isinstance(ses, dict):
            return
        self.session_id = sid
        self._messages = list(ses.get("messages") or [])
        participants = list(ses.get("participants") or [])
        for card in self._cards:
            card.setParent(None)
            card.deleteLater()
        self._cards = []
        providers = self.available_providers()
        personas = self.persona_names()
        for cfg in participants:
            card = ParticipantCard(str(cfg.get("slot") or "A"), providers, personas, self._on_participant_change, self)
            card.apply_config(cfg)
            card.remove_requested.connect(self._remove_participant)
            self._cards.append(card)
        if len(self._cards) < 2:
            self._add_participant(refresh=False)
            self._add_participant(refresh=False)
        self._reflow_participants()
        self._participants = [c.config() for c in self._cards]
        self._paused = False
        self._stop_requested = False
        self._turn_count = 0
        self._next_idx = 0
        self._update_controls()
        self._render_transcript()
        self._refresh_session_list()

    def _new_session(self) -> None:
        if self._running:
            self._stop_arena()
        self.session_id = None
        self._messages = []
        self._paused = False
        self._stop_requested = False
        self._next_idx = 0
        self._turn_count = 0
        self._stream_text = ""
        self._update_controls()
        self._render_transcript()
        self._refresh_session_list()
        self.status_label.setText("New Arena ready · send a topic to begin")

    def _ensure_session(self, seed_title: str) -> None:
        if self.session_id and self.session_id in self._sessions:
            return
        sid = f"arena_{int(time.time() * 1000)}_{uuid.uuid4().hex[:5]}"
        now = datetime.now().strftime("%Y-%m-%d %H:%M:%S")
        self.session_id = sid
        self._sessions[sid] = {
            "id": sid,
            "title": seed_title[:50] or "Arena: Multi-AI Group Chat",
            "created": now,
            "updated": now,
            "participants": [c.config() for c in self._cards],
            "messages": [],
        }

    # ------------------------------------------------------------------ transcript

    def _speaker_name(self, msg: dict) -> str:
        if msg.get("role") == "user":
            return "You"
        return str(msg.get("speaker") or f"AI {msg.get('slot', '?')}")

    @staticmethod
    def _linkify_html(escaped_text: str) -> str:
        import re
        url_re = re.compile(r"(https?://[^\s<>&quot;]+)")
        return url_re.sub(
            lambda m: f"<a href=\"{m.group(1)}\" style=\"color:#7DD3FC;\">{m.group(1)}</a>",
            escaped_text,
        )

    def _on_transcript_link(self, url) -> None:
        target = url.toString() if hasattr(url, "toString") else str(url)
        if target.startswith("arena-del:"):
            try:
                index = int(target.split(":", 1)[1])
            except Exception:
                return
            if 0 <= index < len(self._messages):
                removed = self._messages.pop(index)
                self._save_sessions()
                self.status_label.setText(f"Deleted message from {self._speaker_name(removed)}")
                self._render_transcript()
            return
        try:
            from PySide6.QtGui import QDesktopServices
            from PySide6.QtCore import QUrl
            QDesktopServices.openUrl(QUrl(target))
        except Exception:
            pass

    def _render_transcript(self) -> None:
        chunks = []
        if not self._messages and not self._stream_text:
            chunks.append(
                "<div style='color:#9B8AB8; text-align:center; padding:34px 12px;'>"
                "🎭 <b>Welcome to Arena</b><br>"
                "Add 2-8 AIs above, then send a topic to start the group chat.<br>"
                "You can pause/resume, inject a message mid-conversation, or export JSON/Markdown."
                "</div>"
            )
        for msg_index, msg in enumerate(self._messages):
            role = msg.get("role")
            color = msg.get("color") or (("#60A5FA" if role == "user" else "#C084FC"))
            speaker = html.escape(self._speaker_name(msg))
            meta_bits = []
            if role != "user":
                if msg.get("model"):
                    meta_bits.append(str(msg["model"]))
                if msg.get("persona"):
                    meta_bits.append(str(msg["persona"]))
            meta = (" · " + html.escape(" · ".join(meta_bits))) if meta_bits else ""
            body = self._linkify_html(html.escape(str(msg.get("content") or "")).replace("\n", "<br>"))
            if msg.get("role") == "error":
                color = "#F87171"
            chunks.append(
                f"<div style='margin:8px 0 12px 0; padding:9px 12px; border-left:3px solid {color}; "
                f"background:rgba(255,255,255,0.035); border-radius:0 10px 10px 0;'>"
                f"<div style='color:{color}; font-weight:800; font-size:12px;'>{speaker}"
                f"<span style='color:#8E82A8; font-weight:400;'>{meta}</span>"
                f"<a href='arena-del:{msg_index}' style='color:#F87171; font-weight:600; text-decoration:none; float:right;'>🗑 delete</a></div>"
                f"<div style='color:#F4ECFF; margin-top:4px; line-height:1.45;'>{body}</div></div>"
            )
        if self._stream_text:
            color = self._stream_color or "#C084FC"
            speaker = html.escape(self._stream_slot or "AI")
            body = html.escape(self._stream_text).replace("\n", "<br>")
            chunks.append(
                f"<div style='margin:8px 0 12px 0; padding:9px 12px; border-left:3px solid {color}; "
                f"background:rgba(255,255,255,0.045); border-radius:0 10px 10px 0;'>"
                f"<div style='color:{color}; font-weight:800; font-size:12px;'>{speaker} "
                f"<span style='color:#9B8AB8; font-weight:400;'>· typing…</span></div>"
                f"<div style='color:#F4ECFF; margin-top:4px; line-height:1.45;'>{body}</div></div>"
            )
        self.transcript.setHtml("".join(chunks))
        try:
            bar = self.transcript.verticalScrollBar()
            bar.setValue(bar.maximum())
        except Exception:
            pass

    # ------------------------------------------------------------------ loop

    def _on_primary_action(self) -> None:
        text = self.input.text().strip()
        if self._running:
            if text:
                self._inject_message(text)
            return
        if text:
            self._ensure_session(text)
            self._append_message({"role": "user", "speaker": "You", "content": text, "color": "#60A5FA"})
            self.input.clear()
        if not self._messages:
            self.status_label.setText("Type a topic or opening message first.")
            self.input.setFocus()
            return
        if len(self._cards) < 2:
            self.status_label.setText("Add at least two AI participants.")
            return
        self._paused = False
        self._stop_requested = False
        self._turn_count = 0
        self._running = True
        self._update_controls()
        self._save_sessions()
        self._schedule_next_turn(50)

    def _inject_message(self, text: str) -> None:
        self._append_message({"role": "user", "speaker": "You", "content": text, "color": "#60A5FA"})
        self.input.clear()
        self._save_sessions()
        self.status_label.setText("Message injected - AIs will respond next.")

    def _append_message(self, msg: dict) -> None:
        msg.setdefault("ts", int(time.time() * 1000))
        self._messages.append(msg)
        self._render_transcript()

    def _toggle_pause(self) -> None:
        if not self._running:
            return
        self._paused = not self._paused
        if self._paused:
            self.btn_pause.setText("▶ Resume")
            self.status_label.setText("Arena paused - current stream finishes, then waits.")
        else:
            self.btn_pause.setText("⏸ Pause")
            self.status_label.setText("Arena resumed.")
            if self._turn_worker is None or not self._turn_worker.isRunning():
                self._schedule_next_turn(100)

    def _stop_arena(self) -> None:
        self._stop_requested = True
        self._paused = False
        self._blank_retries = 0
        worker = self._turn_worker
        if worker is not None and worker.isRunning():
            worker.request_stop()
            self.status_label.setText("Stopping Arena…")
        else:
            self._finish_running("Arena stopped.")
        self._update_controls()

    def _finish_running(self, message: str = "") -> None:
        self._running = False
        self._paused = False
        self._stream_text = ""
        self._stream_slot = ""
        self._turn_worker = None
        self._update_controls()
        if message:
            self.status_label.setText(message)
        self._render_transcript()

    def _update_controls(self) -> None:
        self.btn_primary.setText("✉ Inject" if self._running else "▶ Start / Continue")
        self.btn_pause.setEnabled(self._running)
        self.btn_stop.setEnabled(self._running)
        self.btn_pause.setText("▶ Resume" if self._paused else "⏸ Pause")
        self.input.setPlaceholderText(
            "Inject a message into the running debate…" if self._running
            else "Enter a topic to start, or continue this Arena…"
        )

    def _schedule_next_turn(self, delay_ms: int = 650) -> None:
        QTimer.singleShot(max(0, int(delay_ms)), self._run_next_turn)

    def _run_next_turn(self) -> None:
        if not self._running or self._stop_requested:
            return
        if self._paused:
            return
        if not self._messages:
            self._finish_running("Nothing to send.")
            return
        max_turns = int((getattr(self.mw, "settings", {}) or {}).get("arena_max_turns", 16) or 16)
        if self._turn_count >= max_turns:
            self._finish_running(f"Arena paused after {max_turns} AI turns - press Start / Continue or inject a message.")
            return
        if not self._cards:
            self._finish_running("No participants.")
            return
        card = self._cards[self._next_idx % len(self._cards)]
        cfg = card.config()
        if not cfg.get("provider") or not cfg.get("model"):
            self._append_message({"role": "error", "speaker": f"AI {cfg.get('slot')} setup", "content": "Pick a provider and model for this participant.", "color": "#F87171"})
            self._finish_running("Participant setup incomplete.")
            return
        speaker = f"AI {cfg['slot']} · {cfg['model']}"
        self._stream_slot = speaker
        self._stream_text = ""
        self._stream_color = cfg.get("color") or "#C084FC"
        self.status_label.setText(f"{speaker} is thinking…")
        self._render_transcript()
        payload = self._build_llm_messages(cfg)
        worker = ArenaTurnWorker(getattr(self.mw, "settings", {}) or {}, cfg["provider"], cfg["model"], payload, self)
        self._turn_worker = worker
        worker.delta.connect(self._on_turn_delta)
        worker.done.connect(lambda text, _cfg=cfg, _speaker=speaker: self._on_turn_done(text, _cfg, _speaker))
        worker.cancelled.connect(lambda text, _cfg=cfg, _speaker=speaker: self._on_turn_cancelled(text, _cfg, _speaker))
        worker.error.connect(lambda msg, _cfg=cfg, _speaker=speaker: self._on_turn_error(msg, _cfg, _speaker))
        worker.finished.connect(worker.deleteLater)
        worker.start()

    def _build_llm_messages(self, cfg: dict) -> list[dict]:
        slot = cfg["slot"]
        speaker = f"AI {slot}"
        others = [
            f"AI {c.slot} ({c.config().get('persona')})"
            for c in self._cards if c.slot != slot
        ]
        system = (
            f"You are {speaker}, one participant in Cellium Arena - a multi-AI group chat. "
            f"Other participants: {', '.join(others) or 'none'}.\n"
            f"Your persona: {self.persona_prompt(cfg.get('persona', 'default'))}\n"
            "Style: conversational, insightful, concise (2-4 short paragraphs). "
            "Address other AIs by their slot name when replying to them. "
            "Do not prefix your answer with your own name. Keep the discussion moving and avoid repeating what was already said."
        )
        messages: list[dict] = [{"role": "system", "content": system}]
        history = self._messages[-28:]
        for msg in history:
            if msg.get("role") == "user":
                content = f"[User / topic]: {msg.get('content', '')}"
                messages.append({"role": "user", "content": content})
            elif msg.get("role") == "assistant":
                if msg.get("slot") == slot:
                    messages.append({"role": "assistant", "content": str(msg.get("content", ""))})
                else:
                    messages.append({
                        "role": "user",
                        "content": f"[{msg.get('speaker') or ('AI ' + str(msg.get('slot')))}]: {msg.get('content', '')}",
                    })
        if not messages or messages[-1]["role"] != "user":
            messages.append({
                "role": "user",
                "content": f"Continue the discussion as {speaker}. Respond to the latest points in 2-4 concise paragraphs.",
            })
        return messages

    def _on_turn_delta(self, chunk: str) -> None:
        if not self._running:
            return
        self._stream_text += chunk or ""
        # Light throttle: repaint at most every ~40ms via immediate for simplicity
        self._render_transcript()

    def _on_turn_done(self, text: str, cfg: dict, speaker: str) -> None:
        if not self._running and not text:
            return
        full = (text or self._stream_text or "").strip()
        self._stream_text = ""
        is_blank = (not full) or full.lower() in ("(no response)", "(no response)", "(empty response)", "(empty)")
        if is_blank and not self._stop_requested:
            # Auto-retry empty / "(No Response)" turns without advancing the speaker.
            if self._blank_retries < 2:
                self._blank_retries += 1
                self._turn_worker = None
                self.status_label.setText(f"Empty response from {speaker} - retrying ({self._blank_retries}/2)…")
                self._render_transcript()
                self._schedule_next_turn(650)
                return
            self._blank_retries = 0
            self._append_message({
                "role": "error", "slot": cfg["slot"], "speaker": f"{speaker} empty",
                "content": "(No Response) - retried twice and still empty.", "color": "#F87171",
            })
            self._turn_worker = None
            self._save_sessions()
            self._finish_running("Empty response - stopped after 2 retries.")
            return
        self._blank_retries = 0
        if self._stop_requested:
            if full:
                self._append_message({
                    "role": "assistant", "slot": cfg["slot"], "speaker": speaker,
                    "content": full + "\n\n*(stopped)*", "color": cfg.get("color"),
                    "provider": cfg.get("provider"), "model": cfg.get("model"), "persona": cfg.get("persona"),
                })
            self._turn_worker = None
            self._save_sessions()
            self._finish_running("Arena stopped.")
            return
        if full:
            self._append_message({
                "role": "assistant", "slot": cfg["slot"], "speaker": speaker,
                "content": full, "color": cfg.get("color"),
                "provider": cfg.get("provider"), "model": cfg.get("model"), "persona": cfg.get("persona"),
            })
        self._turn_worker = None
        self._turn_count += 1
        self._next_idx = (self._next_idx + 1) % max(1, len(self._cards))
        self._save_sessions()
        if self._paused:
            self.status_label.setText("Arena paused - press Resume to continue.")
            self._render_transcript()
            return
        if self._stop_requested:
            self._finish_running("Arena stopped.")
            return
        self.status_label.setText(f"Turn {self._turn_count} done - next: AI {self._cards[self._next_idx].slot}")
        self._schedule_next_turn(700)

    def _on_turn_cancelled(self, text: str, cfg: dict, speaker: str) -> None:
        full = (text or self._stream_text or "").strip()
        self._stream_text = ""
        if full:
            self._append_message({
                "role": "assistant", "slot": cfg["slot"], "speaker": speaker,
                "content": full + "\n\n*(stopped)*", "color": cfg.get("color"),
                "provider": cfg.get("provider"), "model": cfg.get("model"), "persona": cfg.get("persona"),
            })
        self._turn_worker = None
        self._save_sessions()
        self._finish_running("Arena stopped.")

    def _on_turn_error(self, message: str, cfg: dict, speaker: str) -> None:
        self._stream_text = ""
        self._turn_worker = None
        self._append_message({
            "role": "error", "slot": cfg["slot"], "speaker": f"{speaker} error",
            "content": str(message or "Unknown error"), "color": "#F87171",
        })
        self._save_sessions()
        self._finish_running(f"Arena stopped: {str(message)[:140]}")

    # ------------------------------------------------------------------ export

    def _export(self, kind: str) -> None:
        if not self._messages:
            self.status_label.setText("Nothing to export yet.")
            return
        safe = "".join(ch if ch.isalnum() or ch in "-_ " else "_" for ch in self._session_title())[:40].strip() or "arena"
        default_name = f"{safe}.{ 'json' if kind == 'json' else 'md'}"
        path, _ = QFileDialog.getSaveFileName(self, f"Export Arena {kind.upper()}", default_name)
        if not path:
            return
        try:
            if kind == "json":
                data = {
                    "format": "cellium_arena_v2",
                    "exportedAtMs": int(time.time() * 1000),
                    "sessionId": self.session_id or "",
                    "title": self._session_title(),
                    "participants": [c.config() for c in self._cards],
                    "messages": self._messages,
                }
                with open(path, "w", encoding="utf-8") as fh:
                    json.dump(data, fh, ensure_ascii=False, indent=2)
            else:
                lines = [f"# {self._session_title()}", "", "_Exported from Cellium Arena_", ""]
                for msg in self._messages:
                    lines.append(f"### {self._speaker_name(msg)}")
                    if msg.get("model"):
                        lines.append(f"*{msg.get('provider', '')} · {msg.get('model', '')} · persona: {msg.get('persona', '')}*")
                    lines.append("")
                    lines.append(str(msg.get("content") or ""))
                    lines.append("")
                with open(path, "w", encoding="utf-8") as fh:
                    fh.write("\n".join(lines))
            self.status_label.setText(f"Exported Arena → {path}")
        except Exception as exc:
            self.status_label.setText(f"Export failed: {exc}")

    def shutdown(self) -> None:
        try:
            self._stop_requested = True
            if self._turn_worker is not None and self._turn_worker.isRunning():
                self._turn_worker.request_stop()
                self._turn_worker.wait(1500)
        except Exception:
            pass
