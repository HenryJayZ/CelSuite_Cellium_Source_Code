"""QThread workers for Arena, web tools and Illume."""

from __future__ import annotations

import threading
import time

from PySide6.QtCore import QThread, Signal

from cellium.services import chat_api, multi_imagine
from cellium.core import web_tools


class WebFetchWorker(QThread):
    """Run a keyless search or URL read off the GUI thread."""

    done = Signal(object)
    failed = Signal(str)

    def __init__(self, mode: str, target: str, max_results: int = 8, parent=None):
        super().__init__(parent)
        self.mode = mode
        self.target = target
        self.max_results = max_results

    def run(self) -> None:
        try:
            if self.mode == "search":
                rows = web_tools.search_web(self.target, max_results=self.max_results)
                self.done.emit(rows)
            elif self.mode == "url":
                text = web_tools.read_url(self.target)
                self.done.emit(text)
            else:
                self.failed.emit(f"Unknown web mode: {self.mode}")
        except Exception as exc:
            self.failed.emit(str(exc) or exc.__class__.__name__)


class ArenaTurnWorker(QThread):
    """Stream one Arena participant's turn using the shared chat client."""

    delta = Signal(str)
    done = Signal(str)
    cancelled = Signal(str)
    error = Signal(str)

    def __init__(self, settings: dict, provider: str, model: str, messages: list[dict], parent=None, temperature: float = 0.75):
        super().__init__(parent)
        self.settings = dict(settings or {})
        self.provider = provider
        self.model = model
        self.messages = messages
        self.temperature = temperature
        self.stop_event = threading.Event()
        self._partial = ""
        self._lock = threading.Lock()

    def request_stop(self) -> None:
        self.stop_event.set()

    def _on_delta(self, chunk: str) -> None:
        if not chunk:
            return
        with self._lock:
            self._partial += chunk
        self.delta.emit(chunk)

    def _partial_text(self) -> str:
        with self._lock:
            return self._partial

    def run(self) -> None:
        try:
            text = chat_api.stream_chat(
                self.settings,
                self.messages,
                self.provider,
                self.model,
                on_delta=self._on_delta,
                stop_event=self.stop_event,
                temperature=self.temperature,
                max_tokens=int(self.settings.get("arena_turn_max_tokens", 1600) or 1600),
            )
            self.done.emit((text or self._partial_text()).strip())
        except chat_api.ChatCancelled:
            self.cancelled.emit(self._partial_text().strip())
        except Exception as exc:
            self.error.emit(str(exc) or exc.__class__.__name__)


class IllumeWorker(QThread):
    """Generate 1..N remote images via multi_imagine."""

    status = Signal(str)
    done = Signal(object)
    failed = Signal(str)

    def __init__(
        self,
        settings: dict,
        provider: str,
        prompt: str,
        *,
        negative: str = "",
        width: int = 1024,
        height: int = 1024,
        seed: int = -1,
        model: str = "",
        batch: int = 1,
        parent=None,
    ):
        super().__init__(parent)
        self.settings = dict(settings or {})
        self.provider = provider
        self.prompt = prompt
        self.negative = negative
        self.width = width
        self.height = height
        self.seed = seed
        self.model = model
        self.batch = max(1, min(8, int(batch or 1)))
        self.stop_event = threading.Event()
        self._results: list[dict] = []

    def request_stop(self) -> None:
        self.stop_event.set()

    def run(self) -> None:
        try:
            for index in range(self.batch):
                if self.stop_event.is_set():
                    break
                self.status.emit(f"Generating image {index + 1}/{self.batch}…")
                seed = self.seed
                if seed is not None and int(seed) >= 0:
                    seed = int(seed) + index
                result = multi_imagine.generate_remote_image(
                    self.provider,
                    self.prompt,
                    self.settings,
                    negative=self.negative,
                    width=self.width,
                    height=self.height,
                    seed=-1 if seed is None else int(seed),
                    model=self.model,
                    on_status=self.status.emit,
                )
                self._results.append(result)
            self.done.emit(self._results)
        except Exception as exc:
            self.failed.emit(str(exc) or exc.__class__.__name__)
