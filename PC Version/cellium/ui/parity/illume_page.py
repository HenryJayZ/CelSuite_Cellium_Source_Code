"""Illume Studio - multi-provider image generation + local gallery (Android parity)."""

from __future__ import annotations

import html
import json
import os
import time
from datetime import datetime

from PySide6.QtCore import Qt, QThread, QTimer, Signal
from PySide6.QtGui import QPixmap
from PySide6.QtWidgets import (
    QComboBox,
    QFileDialog,
    QFrame,
    QGridLayout,
    QHBoxLayout,
    QLabel,
    QLineEdit,
    QMessageBox,
    QPushButton,
    QScrollArea,
    QSizePolicy,
    QSpinBox,
    QSplitter,
    QTextEdit,
    QVBoxLayout,
    QWidget,
)

from cellium.services import multi_imagine
from cellium.services.kaggle_image import MODEL_PRESETS, enhance_prompt
from cellium.ui.parity.styles import (
    CARD_STYLE,
    INPUT_STYLE,
    PANEL_STYLE,
    make_sub,
    make_title,
    style_button,
)
from cellium.ui.parity.workers import IllumeWorker


class IllumePage(QWidget):
    back_requested = Signal()

    def __init__(self, main_window, parent=None):
        super().__init__(parent)
        self.mw = main_window
        self._worker = None
        self._kaggle_worker = None
        self._generating = False
        self._artworks: list[dict] = []
        self._active_spec: dict | None = None
        self._kolab_worker = None
        self._build_ui()
        self._load_from_settings()
        self.refresh_gallery()
        self._queue_timer = QTimer(self)
        self._queue_timer.setInterval(20000)
        self._queue_timer.timeout.connect(self._drain_offline_queue)
        self._queue_timer.start()
        QTimer.singleShot(4000, self._drain_offline_queue)

    # ------------------------------------------------------------------ offline queue

    @staticmethod
    def _offline_queue_path():
        return multi_imagine.GALLERY_DIR.parent / "illume_offline_queue.json"

    def _load_offline_queue(self) -> list[dict]:
        try:
            path = self._offline_queue_path()
            if not path.exists():
                return []
            data = json.loads(path.read_text(encoding="utf-8"))
            return data if isinstance(data, list) else []
        except Exception:
            return []

    def _save_offline_queue(self, queue: list[dict]) -> None:
        try:
            path = self._offline_queue_path()
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(json.dumps(queue[-50:], ensure_ascii=False, indent=2), encoding="utf-8")
        except Exception:
            pass

    def _enqueue_offline(self, spec: dict) -> None:
        queue = self._load_offline_queue()
        queue.append(spec)
        self._save_offline_queue(queue)

    @staticmethod
    def _is_offline_error(message: str) -> bool:
        low = str(message or "").lower()
        return any(token in low for token in (
            "unable to resolve", "getaddrinfo", "failed to resolve", "name or service not known",
            "connection error", "connection refused", "connection reset", "max retries exceeded",
            "network is unreachable", "offline", "timed out", "timeout", "no internet",
            "nodename nor servname", "temporary failure in name resolution",
        ))

    def _snapshot_spec(self) -> dict:
        return {
            "provider": self._current_provider_id(),
            "prompt": self.edit_prompt.toPlainText(),
            "sticky": self.edit_sticky.text(),
            "negative": self.edit_negative.text(),
            "size": self.size_combo.currentText(),
            "seed": self.edit_seed.text(),
            "model": self.model_combo.currentText().strip(),
            "batch": int(self.batch_spin.value()),
        }

    def _apply_spec(self, spec: dict) -> None:
        pid = str(spec.get("provider") or "pollinations")
        idx = self.provider_combo.findData(pid)
        if idx >= 0:
            self.provider_combo.blockSignals(True)
            self.provider_combo.setCurrentIndex(idx)
            self.provider_combo.blockSignals(False)
            self._provider_changed()
        self.edit_prompt.setPlainText(str(spec.get("prompt") or ""))
        self.edit_sticky.setText(str(spec.get("sticky") or ""))
        self.edit_negative.setText(str(spec.get("negative") or ""))
        size = str(spec.get("size") or "")
        if size and self.size_combo.findText(size) >= 0:
            self.size_combo.setCurrentText(size)
        self.edit_seed.setText(str(spec.get("seed") or ""))
        model = str(spec.get("model") or "")
        if model:
            if self.model_combo.findText(model) < 0:
                self.model_combo.addItem(model)
            self.model_combo.setCurrentText(model)
        try:
            self.batch_spin.setValue(max(1, min(8, int(spec.get("batch") or 1))))
        except Exception:
            pass

    def _drain_offline_queue(self) -> None:
        if self._generating:
            return
        queue = self._load_offline_queue()
        if not queue:
            return
        spec = queue.pop(0)
        self._save_offline_queue(queue)
        self._apply_spec(spec)
        self.status_label.setText("Retrying queued Illume job…")
        self._generate()

    def _settings(self) -> dict:
        settings = getattr(self.mw, "settings", None)
        if not isinstance(settings, dict):
            self.mw.settings = {}
            settings = self.mw.settings
        return settings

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
        tbox = QVBoxLayout()
        tbox.setSpacing(1)
        tbox.addWidget(make_title("🎨 Illume Studio", 20))
        tbox.addWidget(make_sub("Kaggle 30h/wk GPU · Pollinations · AI Horde · HuggingFace · OpenAI · Custom - every render lands in your local gallery."))
        hdr.addLayout(tbox, stretch=1)
        btn_kcfg = style_button(QPushButton("⚙ Kaggle Settings"), "ghost")
        btn_kcfg.clicked.connect(self._open_kaggle_settings)
        hdr.addWidget(btn_kcfg)
        root.addLayout(hdr)

        splitter = QSplitter(Qt.Orientation.Horizontal)
        splitter.setStyleSheet("QSplitter::handle { background: rgba(147,51,234,0.25); width: 2px; }")

        # ---------------- left controls ----------------
        left_scroll = QScrollArea()
        left_scroll.setWidgetResizable(True)
        left_scroll.setFrameShape(QFrame.Shape.NoFrame)
        left_scroll.setHorizontalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAlwaysOff)
        left_scroll.setStyleSheet("QScrollArea { background: transparent; border: none; }")
        left_card = QFrame()
        left_card.setObjectName("parityCard")
        left_card.setStyleSheet(CARD_STYLE)
        left_card.setMinimumWidth(390)
        left_card.setMaximumWidth(470)
        form = QVBoxLayout(left_card)
        form.setContentsMargins(14, 12, 14, 12)
        form.setSpacing(7)

        def cap(text: str) -> QLabel:
            lbl = QLabel(text)
            lbl.setStyleSheet("color: #B9A6D8; font-size: 10px; font-weight: 800; letter-spacing: 0.8px; border: none;")
            return lbl

        form.addWidget(cap("PROVIDER"))
        self.provider_combo = QComboBox()
        for opt in multi_imagine.PROVIDERS:
            self.provider_combo.addItem(opt["label"], opt["id"])
        self.provider_combo.currentIndexChanged.connect(self._provider_changed)
        form.addWidget(self.provider_combo)

        form.addWidget(cap("MODEL / PRESET"))
        self.model_combo = QComboBox()
        self.model_combo.setEditable(True)
        form.addWidget(self.model_combo)

        # provider-specific credential rows
        self.kaggle_hint = QLabel(
            "Uses Settings → Image Generation credentials and the Kaggle GPU preset selected above. "
            "Import kaggle.json or set username + legacy API key there."
        )
        self.kaggle_hint.setWordWrap(True)
        self.kaggle_hint.setStyleSheet("color: #9BB0D4; font-size: 11px; border: none;")
        form.addWidget(self.kaggle_hint)

        self.lbl_poll_key = cap("POLLINATIONS API KEY (OPTIONAL)")
        self.edit_poll_key = QLineEdit()
        self.edit_poll_key.setEchoMode(QLineEdit.EchoMode.Password)
        self.edit_poll_key.setPlaceholderText("Leave empty for free open-access models")
        form.addWidget(self.lbl_poll_key)
        form.addWidget(self.edit_poll_key)

        self.lbl_hf_key = cap("HUGGINGFACE API TOKEN")
        self.edit_hf_key = QLineEdit()
        self.edit_hf_key.setEchoMode(QLineEdit.EchoMode.Password)
        self.edit_hf_key.setPlaceholderText("hf_…")
        form.addWidget(self.lbl_hf_key)
        form.addWidget(self.edit_hf_key)

        self.lbl_oai_key = cap("OPENAI API KEY")
        self.edit_oai_key = QLineEdit()
        self.edit_oai_key.setEchoMode(QLineEdit.EchoMode.Password)
        self.edit_oai_key.setPlaceholderText("sk-…")
        form.addWidget(self.lbl_oai_key)
        form.addWidget(self.edit_oai_key)

        self.lbl_custom_url = cap("CUSTOM /images/generations BASE URL")
        self.edit_custom_url = QLineEdit()
        self.edit_custom_url.setPlaceholderText("http://localhost:8000/v1")
        form.addWidget(self.lbl_custom_url)
        form.addWidget(self.edit_custom_url)
        self.lbl_custom_key = cap("CUSTOM ENDPOINT KEY (OPTIONAL)")
        self.edit_custom_key = QLineEdit()
        self.edit_custom_key.setEchoMode(QLineEdit.EchoMode.Password)
        form.addWidget(self.lbl_custom_key)
        form.addWidget(self.edit_custom_key)

        form.addWidget(cap("PROMPT"))
        self.edit_prompt = QTextEdit()
        self.edit_prompt.setPlaceholderText("Neon violet crystal cathedral floating in deep space, cinematic lighting…")
        self.edit_prompt.setMinimumHeight(86)
        self.edit_prompt.setMaximumHeight(130)
        form.addWidget(self.edit_prompt)

        style_row = QHBoxLayout()
        style_row.setSpacing(6)
        self.btn_enhance = style_button(QPushButton("✨ Enhance"), "ghost")
        self.btn_enhance.clicked.connect(self._enhance_prompt)
        style_row.addWidget(self.btn_enhance)
        self.btn_clear_prompt = style_button(QPushButton("Clear"), "ghost")
        self.btn_clear_prompt.clicked.connect(self.edit_prompt.clear)
        style_row.addWidget(self.btn_clear_prompt)
        style_row.addStretch(1)
        form.addLayout(style_row)

        form.addWidget(cap("STICKY STYLE / CHARACTER SUFFIX"))
        self.edit_sticky = QLineEdit()
        self.edit_sticky.setPlaceholderText("Persistent tags auto-appended to every render…")
        form.addWidget(self.edit_sticky)
        chips_row = QHBoxLayout()
        chips_row.setSpacing(4)
        for name, tags in multi_imagine.QUICK_STYLES:
            chip = QPushButton(name)
            chip.setCursor(Qt.CursorShape.PointingHandCursor)
            chip.setStyleSheet(
                "QPushButton { background: rgba(147,51,234,0.16); color: #E9D5FF; border: 1px solid rgba(192,132,252,0.36); border-radius: 10px; padding: 3px 7px; font-size: 10px; }"
                "QPushButton:hover { background: rgba(147,51,234,0.42); color: white; }"
            )
            chip.clicked.connect(lambda _c=False, t=tags: self._append_sticky(t))
            chips_row.addWidget(chip)
        form.addLayout(chips_row)

        form.addWidget(cap("NEGATIVE PROMPT (OPTIONAL)"))
        self.edit_negative = QLineEdit()
        self.edit_negative.setPlaceholderText("worst quality, blurry, watermark…")
        form.addWidget(self.edit_negative)

        opts = QHBoxLayout()
        opts.setSpacing(8)
        left_opts = QVBoxLayout()
        left_opts.setSpacing(3)
        left_opts.addWidget(cap("SIZE"))
        self.size_combo = QComboBox()
        self.size_combo.addItems(list(multi_imagine.SIZE_PRESETS))
        left_opts.addWidget(self.size_combo)
        opts.addLayout(left_opts, stretch=2)
        mid_opts = QVBoxLayout()
        mid_opts.setSpacing(3)
        mid_opts.addWidget(cap("BATCH"))
        self.batch_spin = QSpinBox()
        self.batch_spin.setRange(1, 8)
        self.batch_spin.setValue(1)
        mid_opts.addWidget(self.batch_spin)
        opts.addLayout(mid_opts, stretch=1)
        seed_opts = QVBoxLayout()
        seed_opts.setSpacing(3)
        seed_opts.addWidget(cap("SEED"))
        self.edit_seed = QLineEdit()
        self.edit_seed.setPlaceholderText("random")
        seed_opts.addWidget(self.edit_seed)
        opts.addLayout(seed_opts, stretch=1)
        form.addLayout(opts)

        action_row = QHBoxLayout()
        action_row.setSpacing(8)
        self.btn_generate = style_button(QPushButton("✨ Generate"), "primary")
        self.btn_generate.setMinimumHeight(42)
        self.btn_generate.clicked.connect(self._generate)
        action_row.addWidget(self.btn_generate, stretch=1)
        self.btn_stop = style_button(QPushButton("■ Stop"), "danger")
        self.btn_stop.setEnabled(False)
        self.btn_stop.clicked.connect(self._stop_generation)
        action_row.addWidget(self.btn_stop)
        form.addLayout(action_row)

        self.status_label = QLabel("Ready.")
        self.status_label.setWordWrap(True)
        self.status_label.setStyleSheet("color: #B9A6D8; font-size: 11px;")
        form.addWidget(self.status_label)
        form.addStretch(1)
        left_scroll.setWidget(left_card)
        splitter.addWidget(left_scroll)

        # ---------------- right gallery ----------------
        right_card = QFrame()
        right_card.setObjectName("parityCard")
        right_card.setStyleSheet(CARD_STYLE)
        right_lay = QVBoxLayout(right_card)
        right_lay.setContentsMargins(14, 12, 14, 12)
        right_lay.setSpacing(8)
        ghead = QHBoxLayout()
        self.gallery_title = make_title("🖼 Local Gallery (0)", 15)
        ghead.addWidget(self.gallery_title)
        ghead.addStretch(1)
        btn_refresh = style_button(QPushButton("↻ Refresh"), "ghost")
        btn_refresh.clicked.connect(self.refresh_gallery)
        ghead.addWidget(btn_refresh)
        btn_open_dir = style_button(QPushButton("📂 Gallery Folder"), "ghost")
        btn_open_dir.clicked.connect(self._open_gallery_folder)
        ghead.addWidget(btn_open_dir)
        right_lay.addLayout(ghead)
        right_lay.addWidget(make_sub("Generated art is saved locally. Send any piece to chat, copy its path, or delete it. Kaggle renders are also copied here."))

        self.gallery_scroll = QScrollArea()
        self.gallery_scroll.setWidgetResizable(True)
        self.gallery_scroll.setFrameShape(QFrame.Shape.NoFrame)
        self.gallery_scroll.setHorizontalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAlwaysOff)
        self.gallery_scroll.setStyleSheet("QScrollArea { background: transparent; border: none; }")
        self.gallery_holder = QWidget()
        self.gallery_holder.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self.gallery_grid = QGridLayout(self.gallery_holder)
        self.gallery_grid.setContentsMargins(0, 0, 4, 0)
        self.gallery_grid.setHorizontalSpacing(10)
        self.gallery_grid.setVerticalSpacing(10)
        self.gallery_grid.setAlignment(Qt.AlignmentFlag.AlignTop | Qt.AlignmentFlag.AlignLeft)
        self.gallery_scroll.setWidget(self.gallery_holder)
        right_lay.addWidget(self.gallery_scroll, stretch=1)
        splitter.addWidget(right_card)

        splitter.setStretchFactor(0, 0)
        splitter.setStretchFactor(1, 1)
        splitter.setSizes([430, 720])
        root.addWidget(splitter, stretch=1)

    # ------------------------------------------------------------------ settings load/save

    def _load_from_settings(self) -> None:
        settings = self._settings()
        provider_id = str(settings.get("imagine_provider", "pollinations") or "pollinations")
        idx = self.provider_combo.findData(provider_id)
        self.provider_combo.blockSignals(True)
        self.provider_combo.setCurrentIndex(idx if idx >= 0 else 0)
        self.provider_combo.blockSignals(False)
        self.edit_poll_key.setText(str(settings.get("imagine_pollinations_key", "") or ""))
        self.edit_hf_key.setText(str(settings.get("kaggle_hf_token", "") or ""))
        self.edit_oai_key.setText(str(settings.get("imagine_openai_key", "") or ""))
        self.edit_custom_url.setText(str(settings.get("imagine_custom_url", "") or ""))
        self.edit_custom_key.setText(str(settings.get("imagine_custom_key", "") or ""))
        self.edit_prompt.setPlainText(str(settings.get("kaggle_prompt", "") or ""))
        self.edit_sticky.setText(str(settings.get("imagine_sticky_prompt", "") or ""))
        self.edit_negative.setText(str(settings.get("imagine_negative_prompt", "") or ""))
        size = str(settings.get("imagine_size", multi_imagine.SIZE_PRESETS[0]) or "")
        if self.size_combo.findText(size) >= 0:
            self.size_combo.setCurrentText(size)
        self.batch_spin.setValue(max(1, min(8, int(settings.get("imagine_batch", 1) or 1))))
        seed = str(settings.get("imagine_seed", "") or "")
        self.edit_seed.setText(seed)
        self._provider_changed()

    def _sync_settings_from_ui(self) -> None:
        settings = self._settings()
        pid = self._current_provider_id()
        settings["imagine_provider"] = pid
        settings["imagine_model"] = self.model_combo.currentText().strip()
        settings["imagine_size"] = self.size_combo.currentText()
        settings["imagine_batch"] = int(self.batch_spin.value())
        settings["imagine_negative_prompt"] = self.edit_negative.text().strip()
        settings["imagine_sticky_prompt"] = self.edit_sticky.text().strip()
        settings["imagine_seed"] = self.edit_seed.text().strip()
        settings["imagine_pollinations_key"] = self.edit_poll_key.text().strip()
        settings["kaggle_hf_token"] = self.edit_hf_key.text().strip()
        settings["imagine_openai_key"] = self.edit_oai_key.text().strip()
        settings["imagine_custom_url"] = self.edit_custom_url.text().strip()
        settings["imagine_custom_key"] = self.edit_custom_key.text().strip()
        if pid == "kaggle":
            settings["kaggle_preset"] = self.model_combo.currentText().strip()
        elif self.edit_prompt.toPlainText().strip():
            settings["kaggle_prompt"] = self.edit_prompt.toPlainText().strip()
        try:
            self.mw.save_settings()
        except Exception:
            pass

    def _current_provider_id(self) -> str:
        return str(self.provider_combo.currentData() or "pollinations")

    def _provider_changed(self, *_args) -> None:
        pid = self._current_provider_id()
        self._populate_models(pid)
        self.kaggle_hint.setVisible(pid == "kaggle")
        for w in (self.lbl_poll_key, self.edit_poll_key):
            w.setVisible(pid == "pollinations")
        for w in (self.lbl_hf_key, self.edit_hf_key):
            w.setVisible(pid == "huggingface")
        for w in (self.lbl_oai_key, self.edit_oai_key):
            w.setVisible(pid == "openai")
        for w in (self.lbl_custom_url, self.edit_custom_url, self.lbl_custom_key, self.edit_custom_key):
            w.setVisible(pid == "custom")

    def _populate_models(self, pid: str) -> None:
        current = self.model_combo.currentText().strip()
        self.model_combo.blockSignals(True)
        self.model_combo.clear()
        if pid == "kaggle":
            names = [p["name"] for p in MODEL_PRESETS]
            self.model_combo.addItems(names)
            saved = str(self._settings().get("kaggle_preset", "") or "")
            if saved in names:
                self.model_combo.setCurrentText(saved)
            elif self.model_combo.count():
                self.model_combo.setCurrentIndex(0)
        else:
            opt = multi_imagine.provider_by_id(pid)
            models = list(opt.get("models") or [])
            self.model_combo.addItems(models)
            saved = str(self._settings().get("imagine_model", "") or "")
            candidate = saved or current
            if candidate and candidate in models:
                self.model_combo.setCurrentText(candidate)
            elif candidate and current and pid != "kaggle":
                self.model_combo.setCurrentText(candidate)
            elif models:
                self.model_combo.setCurrentIndex(0)
        self.model_combo.blockSignals(False)

    def _append_sticky(self, tags: str) -> None:
        cur = self.edit_sticky.text().strip().strip(",")
        self.edit_sticky.setText(f"{cur}, {tags}" if cur else tags)

    def _enhance_prompt(self) -> None:
        raw = self.edit_prompt.toPlainText().strip()
        if not raw:
            return
        try:
            self.edit_prompt.setPlainText(enhance_prompt(raw))
            self.status_label.setText("Prompt enhanced locally - add details or Generate.")
        except Exception as exc:
            self.status_label.setText(f"Enhance failed: {exc}")

    def _open_kaggle_settings(self) -> None:
        try:
            self.mw.open_settings_view()
            if hasattr(self.mw, "_goto_settings_tab"):
                self.mw._goto_settings_tab("Image")
        except Exception:
            pass

    def _open_gallery_folder(self) -> None:
        multi_imagine.GALLERY_DIR.mkdir(parents=True, exist_ok=True)
        try:
            from PySide6.QtGui import QDesktopServices
            from PySide6.QtCore import QUrl
            QDesktopServices.openUrl(QUrl.fromLocalFile(str(multi_imagine.GALLERY_DIR)))
        except Exception:
            self.status_label.setText(str(multi_imagine.GALLERY_DIR))

    # ------------------------------------------------------------------ generation

    def _parse_seed(self) -> int:
        raw = self.edit_seed.text().strip()
        if not raw:
            return -1
        try:
            return max(0, int(raw))
        except ValueError:
            return -1

    def _generate(self) -> None:
        if self._generating:
            return
        prompt = self.edit_prompt.toPlainText().strip()
        if not prompt:
            self.status_label.setText("Write an image prompt first.")
            self.edit_prompt.setFocus()
            return
        sticky = self.edit_sticky.text().strip().strip(",")
        full_prompt = f"{prompt}, {sticky}" if sticky else prompt
        pid = self._current_provider_id()
        self._sync_settings_from_ui()
        self._active_spec = self._snapshot_spec()
        self._generating = True
        self.btn_generate.setEnabled(False)
        self.btn_stop.setEnabled(True)
        self.status_label.setText("Starting render…")
        if pid == "kaggle":
            self._generate_kaggle(full_prompt)
            return
        width, height = multi_imagine.parse_size(self.size_combo.currentText())
        worker = IllumeWorker(
            dict(self._settings()),
            pid,
            full_prompt,
            negative=self.edit_negative.text().strip(),
            width=width,
            height=height,
            seed=self._parse_seed(),
            model=self.model_combo.currentText().strip(),
            batch=int(self.batch_spin.value()),
            parent=self,
        )
        self._worker = worker
        worker.status.connect(self._on_status)
        worker.done.connect(self._on_remote_done)
        worker.failed.connect(self._on_worker_error)
        worker.finished.connect(worker.deleteLater)
        worker.start()

    def _generate_kaggle(self, full_prompt: str) -> None:
        preset = self.model_combo.currentText().strip() or str(self._settings().get("kaggle_preset", ""))
        settings = self._settings()
        image_url = str(settings.get("kolab_image_url") or "").strip()
        accel = str(settings.get("kolab_accelerator") or "GPU").lower()
        gpu_on = bool(settings.get("kolab_gpu_enabled", True)) and not ("cpu" in accel and "gpu" not in accel)
        if image_url and gpu_on:
            width, height = multi_imagine.parse_size(self.size_combo.currentText(), (832, 1216))
            seed = self._parse_seed()
            batch = int(self.batch_spin.value())
            preset_obj = next((p for p in MODEL_PRESETS if p.get("name") == preset), None) or {}
            steps = int(preset_obj.get("steps", settings.get("kaggle_steps", 8)) or 8)
            guidance = float(preset_obj.get("guidance", settings.get("kaggle_guidance", 2.0)) or 0.0)
            outer = self

            class _KolabGpuWorker(QThread):
                done = Signal(object)
                failed = Signal(str)

                def run(self):
                    try:
                        results = multi_imagine.generate_kolab_gpu(
                            settings, full_prompt,
                            negative=outer.edit_negative.text().strip(),
                            width=width, height=height, seed=seed,
                            steps=steps, guidance=guidance, batch=batch,
                        )
                        self.done.emit(results)
                    except Exception as exc:
                        self.failed.emit(str(exc))

            self._kolab_worker = _KolabGpuWorker(outer)
            self._kolab_worker.done.connect(self._on_remote_done)
            # Fall back to the classic/Kaggle backend if the Kolab box is unreachable.
            self._kolab_worker.failed.connect(lambda msg: self._fallback_kaggle_backend(preset, full_prompt, f"Kolab GPU unavailable ({msg[:80]}) - using Kaggle backend…"))
            self._kolab_worker.finished.connect(self._kolab_worker.deleteLater)
            self._kolab_worker.start()
            return
        self._fallback_kaggle_backend(preset, full_prompt)

    def _fallback_kaggle_backend(self, preset: str, full_prompt: str, notice: str = "") -> None:
        if notice:
            self.status_label.setText(notice)
        try:
            backend = self.mw._build_kaggle_backend(preset)
        except Exception as exc:
            backend = None
            self.status_label.setText(f"Kaggle setup error: {exc}")
        if not backend:
            self._generation_finished("❌ Kaggle is not configured - open Kaggle Settings and add your kaggle.json / legacy API key.", error=True)
            return
        width, height = multi_imagine.parse_size(self.size_combo.currentText(), (832, 1216))
        seed = self._parse_seed()
        batch = int(self.batch_spin.value())
        preset_obj = next((p for p in MODEL_PRESETS if p.get("name") == preset), None) or {}
        steps = int(preset_obj.get("steps", self._settings().get("kaggle_steps", 28)) or 28)
        guidance = float(preset_obj.get("guidance", self._settings().get("kaggle_guidance", 6.5)) or 6.5)
        try:
            from cellium.services.kaggle_image import KaggleImageWorker
            kw = KaggleImageWorker(
                backend, full_prompt, self.edit_negative.text().strip(), steps,
                width, height, seed, guidance, batch=batch,
            )
        except Exception as exc:
            self._generation_finished(f"❌ Could not start Kaggle worker: {exc}", error=True)
            return
        self._kaggle_worker = kw
        kw.worker.progress.connect(self._on_status)
        kw.worker.generation_done.connect(self._on_kaggle_done)
        kw.worker.error.connect(lambda msg: self._on_worker_error(msg))
        kw.worker.finished.connect(kw.worker.deleteLater)
        kw.start()

    def _on_status(self, stage: str, detail: str = "") -> None:
        # IllumeWorker.status emits one string; Kaggle emits (stage, detail)
        text = f"{stage} {detail}".strip() if detail else str(stage)
        self.status_label.setText(text[:240])

    def _on_remote_done(self, results: list) -> None:
        added = 0
        for result in results or []:
            if not isinstance(result, dict) or not result.get("path"):
                continue
            multi_imagine.add_artwork(
                result["path"],
                prompt=result.get("prompt", ""),
                provider=result.get("provider", ""),
                model=result.get("model", ""),
                seed=result.get("seed", -1),
                negative=result.get("negative", ""),
                width=result.get("width", 0),
                height=result.get("height", 0),
            )
            added += 1
        self._generation_finished(f"✅ Rendered {added} image(s) - saved to Local Gallery.")
        self.refresh_gallery()

    def _on_kaggle_done(self, result) -> None:
        paths = list(getattr(result, "paths", None) or [])
        if not paths and getattr(result, "image_path", None):
            paths = [result.image_path]
        seeds = list(getattr(result, "seeds", None) or [getattr(result, "seed", -1)])
        prompt_text = self.edit_prompt.toPlainText().strip()
        sticky = self.edit_sticky.text().strip().strip(",")
        if sticky:
            prompt_text = f"{prompt_text}, {sticky}"
        width, height = multi_imagine.parse_size(self.size_combo.currentText(), (832, 1216))
        added = 0
        for index, src in enumerate(paths):
            try:
                copied = multi_imagine.copy_into_gallery(src, "kaggle")
                multi_imagine.add_artwork(
                    str(copied),
                    prompt=prompt_text,
                    provider="kaggle",
                    model=self.model_combo.currentText().strip(),
                    seed=seeds[index] if index < len(seeds) else (seeds[0] if seeds else -1),
                    negative=self.edit_negative.text().strip(),
                    width=width,
                    height=height,
                )
                added += 1
            except Exception:
                continue
        self._generation_finished(f"✅ Kaggle rendered {added} image(s) in {getattr(result, 'elapsed_seconds', 0):.0f}s - copied to Local Gallery.")
        self.refresh_gallery()

    def _on_worker_error(self, message: str) -> None:
        self._generation_finished(f"❌ {str(message)[:260]}", error=True)

    def _generation_finished(self, message: str, error: bool = False) -> None:
        if error and self._is_offline_error(message) and self._active_spec:
            self._enqueue_offline(self._active_spec)
            self._active_spec = None
            message = "📥 Offline - job saved to the Illume queue and will retry automatically when internet returns."
            error = False
        elif not error:
            self._active_spec = None
        self._generating = False
        self._worker = None
        self._kaggle_worker = None
        self._kolab_worker = None
        self.btn_generate.setEnabled(True)
        self.btn_stop.setEnabled(False)
        self.status_label.setText(message)
        if error:
            self.status_label.setStyleSheet("color: #FCA5A5; font-size: 11px;")
        else:
            self.status_label.setStyleSheet("color: #B9A6D8; font-size: 11px;")

    def _stop_generation(self) -> None:
        if not self._generating:
            return
        try:
            if self._worker is not None:
                self._worker.request_stop()
            if self._kaggle_worker is not None:
                backend = getattr(self._kaggle_worker, "_backend", None)
                if backend is not None and hasattr(backend, "cancel_current"):
                    backend.cancel_current()
            if self._kolab_worker is not None and self._kolab_worker.isRunning():
                self._kolab_worker.terminate()
                self._kolab_worker.wait(1500)
        except Exception:
            pass
        self.status_label.setText("Stopping render…")

    # ------------------------------------------------------------------ gallery

    def refresh_gallery(self) -> None:
        # Drop stale records whose files were removed manually.
        self._artworks = [a for a in multi_imagine.load_artworks() if os.path.isfile(str(a.get("path") or ""))]
        self.gallery_title.setText(f"🖼 Local Gallery ({len(self._artworks)})")
        while self.gallery_grid.count():
            item = self.gallery_grid.takeAt(0)
            w = item.widget()
            if w is not None:
                w.setParent(None)
                w.deleteLater()
        if not self._artworks:
            empty = QLabel(
                "No artwork yet.\n\nTry the free Pollinations or AI Horde providers with zero API key, "
                "or connect Kaggle GPU for full SDXL / Civitai renders."
            )
            empty.setAlignment(Qt.AlignmentFlag.AlignCenter)
            empty.setWordWrap(True)
            empty.setStyleSheet("color: #9B8AB8; font-size: 12px; padding: 40px 20px; border: none;")
            self.gallery_grid.addWidget(empty, 0, 0)
            return
        for index, entry in enumerate(self._artworks[:60]):
            card = self._make_art_card(entry)
            self.gallery_grid.addWidget(card, index // 2, index % 2)

    def _make_art_card(self, entry: dict) -> QFrame:
        card = QFrame()
        card.setObjectName("parityPanel")
        card.setStyleSheet(PANEL_STYLE)
        card.setFixedWidth(310)
        lay = QVBoxLayout(card)
        lay.setContentsMargins(9, 9, 9, 9)
        lay.setSpacing(6)
        thumb = QLabel()
        thumb.setFixedSize(290, 200)
        thumb.setAlignment(Qt.AlignmentFlag.AlignCenter)
        thumb.setStyleSheet("background: rgba(5,7,16,0.8); border: 1px solid rgba(147,51,234,0.25); border-radius: 10px; border: none;")
        pix = QPixmap(str(entry.get("path") or ""))
        if not pix.isNull():
            thumb.setPixmap(pix.scaled(288, 198, Qt.AspectRatioMode.KeepAspectRatio, Qt.TransformationMode.SmoothTransformation))
        else:
            thumb.setText("image missing")
        lay.addWidget(thumb)
        prompt_text = str(entry.get("prompt") or "Untitled render")
        prompt_lbl = QLabel(prompt_text if len(prompt_text) <= 145 else prompt_text[:142] + "…")
        prompt_lbl.setWordWrap(True)
        prompt_lbl.setToolTip(prompt_text)
        prompt_lbl.setStyleSheet("color: #F4ECFF; font-size: 11px; border: none;")
        lay.addWidget(prompt_lbl)
        meta = f"{entry.get('provider') or 'unknown'}"
        if entry.get("model"):
            meta += f" · {entry.get('model')}"
        if entry.get("seed") not in (None, "", -1):
            meta += f" · seed {entry.get('seed')}"
        meta_lbl = QLabel(meta)
        meta_lbl.setStyleSheet("color: #9B8AB8; font-size: 10px; border: none;")
        meta_lbl.setWordWrap(True)
        lay.addWidget(meta_lbl)
        row = QHBoxLayout()
        row.setSpacing(4)
        btn_open = style_button(QPushButton("Open"), "ghost")
        btn_open.clicked.connect(lambda _c=False, p=str(entry.get("path") or ""): self._open_artwork(p))
        row.addWidget(btn_open)
        btn_chat = style_button(QPushButton("To Chat"), "primary")
        btn_chat.clicked.connect(lambda _c=False, e=entry: self._send_to_chat(e))
        row.addWidget(btn_chat)
        btn_copy = style_button(QPushButton("Copy Path"), "ghost")
        btn_copy.clicked.connect(lambda _c=False, p=str(entry.get("path") or ""): self._copy_path(p))
        row.addWidget(btn_copy)
        btn_del = style_button(QPushButton("✕"), "danger")
        btn_del.setFixedWidth(30)
        btn_del.setToolTip("Delete artwork")
        btn_del.clicked.connect(lambda _c=False, eid=str(entry.get("id") or ""): self._delete_artwork(eid))
        row.addWidget(btn_del)
        lay.addLayout(row)
        return card

    def _open_artwork(self, path: str) -> None:
        try:
            from PySide6.QtGui import QDesktopServices
            from PySide6.QtCore import QUrl
            QDesktopServices.openUrl(QUrl.fromLocalFile(path))
        except Exception:
            self.status_label.setText(path)

    def _copy_path(self, path: str) -> None:
        try:
            from PySide6.QtWidgets import QApplication
            QApplication.clipboard().setText(path)
            self.status_label.setText("Copied image path to clipboard.")
        except Exception:
            pass

    def _delete_artwork(self, entry_id: str) -> None:
        if not entry_id:
            return
        multi_imagine.delete_artwork(entry_id)
        self.refresh_gallery()

    def _send_to_chat(self, entry: dict) -> None:
        path = str(entry.get("path") or "")
        if not path or not os.path.isfile(path):
            self.status_label.setText("Image file is missing.")
            return
        try:
            prompt_text = str(entry.get("prompt") or "Generated image")
            mw = self.mw
            if getattr(mw, "current_sid", None) is None:
                try:
                    mw.new_session()
                except Exception:
                    pass
            if hasattr(mw, "_ensure_session"):
                mw._ensure_session(f"🎨 {prompt_text[:15]}")
            if hasattr(mw, "_send_generated_images"):
                mw._send_generated_images([path], prompt_text, [entry.get("seed", -1)], 0.0)
            mw.show_chat_view()
        except Exception as exc:
            self.status_label.setText(f"Could not send to chat: {exc}")

    def shutdown(self) -> None:
        try:
            if self._worker is not None and self._worker.isRunning():
                self._worker.request_stop()
                self._worker.wait(1500)
            if self._kaggle_worker is not None:
                backend = getattr(self._kaggle_worker, "_backend", None)
                if backend is not None and hasattr(backend, "cancel_current"):
                    backend.cancel_current()
        except Exception:
            pass
