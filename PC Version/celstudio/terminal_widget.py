"""An embedded PTY terminal rendered with pyte + QPainter.

This is what makes CelStudio show the real OpenCode TUI instead of opening an
external terminal. It runs `ssh -tt` against the managed Kaggle alias, feeds the
bytes through a VT100 screen, and paints cells with ANSI colours.
"""

from __future__ import annotations

import base64
import fcntl
import os
import pty
import re
import signal
import struct
import subprocess
import tempfile
import termios
import time
from pathlib import Path
from typing import Sequence

import pyte
from PySide6.QtCore import QPointF, QRect, QRectF, QSocketNotifier, Qt, QTimer, Signal
from PySide6.QtGui import (
    QColor,
    QFont,
    QFontMetrics,
    QPainter,
    QPainterPath,
    QPixmap,
    QPen,
)
from PySide6.QtWidgets import QApplication, QMenu, QWidget

DEFAULT_BG = "#070A12"
DEFAULT_FG = "#EAF2FF"
ACCENT = "#59E1FF"
SELECTION = QColor(89, 225, 255, 64)

BASE_COLORS = {
    "black": "#111827",
    "red": "#FF6B8B",
    "green": "#5CFFC4",
    "brown": "#FFC46B",
    "yellow": "#FFC46B",
    "blue": "#5AA7FF",
    "magenta": "#FF7AD9",
    "cyan": "#59E1FF",
    "white": "#EAF2FF",
}

BRIGHT_COLORS = {
    "black": "#3A4664",
    "red": "#FF9BB0",
    "green": "#8CFFDA",
    "brown": "#FFDCA0",
    "yellow": "#FFDCA0",
    "blue": "#8DC4FF",
    "magenta": "#FFA8E5",
    "cyan": "#9AEEFF",
    "white": "#FFFFFF",
}

#: A persistent error stays on screen; these keep it from spamming alerts.
ATTENTION_KIND_COOLDOWN = 90.0
#: The TUI repaints the same error with changing status counters; normalize
#: those away and suppress the exact same error signature for 30 minutes.
ATTENTION_SIGNATURE_COOLDOWN = 1800.0
ATTENTION_LINE_COOLDOWN = 300.0

_ATTENTION_NOISE_RES = (
    # "Context 432,091 tokens - 43% used", "Context 432,091 tokens 43% used"
    re.compile(r"(?i)\bcontext\s*[:\-]?\s*[\d,.]+\s*(?:tokens?|tok)?\s*[-\u2013\u00b7|]?\s*\d{1,3}\s*%\s*used\b"),
    re.compile(r"(?i)\b\d{1,3}\s*%\s*(?:used|cached)\b"),
    re.compile(r"(?i)\b\d{1,3}(?:\.\d+)?\s*%\s*cached"),
    re.compile(r"(?i)\bcached\s*\d{1,3}(?:\.\d+)?\s*%"),
    re.compile(r"[\u2800-\u28ff]"),  # braille spinner glyphs
)

_RATE_STRONG_RE = re.compile(
    r"(?i)(?:"
    r"too[\s_-]?many[\s_-]?requests|"
    r"rate[\s_-]?limited|"
    r"resource[\s_-]?exhausted|"
    r"usage[\s_-]?limit[^\n]{0,30}(?:reached|exceeded)|"
    r"(?:daily|weekly|monthly)[^\n]{0,20}limit[^\n]{0,20}(?:reached|exceeded)|"
    r"quota[^\n]{0,40}(?:exceeded|reached|exhausted)|"
    r"(?:exceeded|reached|insufficient)[^\n]{0,40}quota|"
    r"out[\s_-]?of[\s_-]?credits|"
    r"credits?[^\n]{0,30}(?:exhausted|exceeded)|"
    r"credit[\s_-]?balance[^\n]{0,30}(?:low|empty|exhausted)|"
    r"billing[^\n]{0,30}(?:limit|reached|exceeded)"
    r")"
)
_RATE_WEAK_RE = re.compile(r"(?i)rate[\s_-]?limit")
_RATE_CONTEXT_RE = re.compile(
    r"(?i)(exceeded|reached|hit|retry|retrying|blocked|429|too many|error|quota)"
)
_HTTP_429_RE = re.compile(r"(?<!\d)429(?!\d)")
_HTTP_CONTEXT_RE = re.compile(
    r"(?i)(error|retry|request|api|provider|limit|quota|rate|status)"
)
_AUTH_RE = re.compile(
    r"(?i)(?:invalid[\s_-]?api[\s_-]?key|"
    r"api[\s_-]?key[\s_-]?(?:invalid|missing|expired)|"
    r"authentication[\s_-]?(?:failed|error|required)|"
    r"unauthorized|no[\s_-]?credentials|not[\s_-]?logged[\s_-]?in)"
)
_API_ERROR_RE = re.compile(
    r"(?i)(?:AI_APICallError|APICallError|overloaded(?:_error)?|"
    r"service[\s_-]?unavailable|bad[\s_-]?gateway|"
    r"connection[\s_-]?(?:refused|reset|error|failed|closed)|"
    r"request[\s_-]?timed[\s_-]?out|timed[\s_-]?out|"
    r"provider[\s_-]?error\s*(?:[:\\(\\[]|\d{3})|"
    r"no[\s_-]?provider[^\n]{0,30}(?:available|found)|"
    r"model[^\n]{0,30}not[\s_-]?found)"
)


def _attention_kind(text: str) -> str:
    """Classify a rendered TUI line as something worth a desktop alert."""
    if _RATE_STRONG_RE.search(text):
        return "rate-limit"
    if _RATE_WEAK_RE.search(text) and _RATE_CONTEXT_RE.search(text):
        return "rate-limit"
    if _HTTP_429_RE.search(text) and _HTTP_CONTEXT_RE.search(text):
        return "rate-limit"
    if _AUTH_RE.search(text):
        return "auth"
    if _API_ERROR_RE.search(text):
        return "api-error"
    return ""


def _clean_attention_text(text: str) -> str:
    """Strip volatile TUI status counters from an alert message."""
    out = " ".join(str(text or "").split())
    for rx in _ATTENTION_NOISE_RES:
        out = rx.sub(" ", out)
    return " ".join(out.split())


def _attention_signature(text: str) -> str:
    """Stable key for the same underlying error regardless of redraw/glyphs/numbers."""
    cleaned = _clean_attention_text(text).lower()
    cleaned = re.sub(r"\d+", "#", cleaned)
    cleaned = re.sub(r"[^a-z#:/\- ]+", " ", cleaned)
    return " ".join(cleaned.split())[:180]


def _hex_color(name: str, default: str) -> QColor:
    if not name or name == "default":
        return QColor(default)
    text = str(name)
    if text.startswith("#"):
        return QColor(text)
    if len(text) == 6 and all(char in "0123456789abcdefABCDEF" for char in text):
        return QColor("#" + text)
    lowered = text.lower()
    if lowered in BASE_COLORS:
        return QColor(BASE_COLORS[lowered])
    if lowered.startswith("bright") and lowered[6:] in BRIGHT_COLORS:
        return QColor(BRIGHT_COLORS[lowered[6:]])
    if lowered.startswith("color"):
        digits = lowered[5:]
        if digits.isdigit():
            return _xterm_color(int(digits))
    return QColor(default)


def _xterm_color(index: int) -> QColor:
    palette = [
        "#111827", "#FF6B8B", "#5CFFC4", "#FFC46B",
        "#5AA7FF", "#FF7AD9", "#59E1FF", "#EAF2FF",
        "#3A4664", "#FF9BB0", "#8CFFDA", "#FFDCA0",
        "#8DC4FF", "#FFA8E5", "#9AEEFF", "#FFFFFF",
    ]
    if 0 <= index < 16:
        return QColor(palette[index])
    if 16 <= index < 232:
        value = index - 16
        red = value // 36
        green = (value % 36) // 6
        blue = value % 6
        steps = (0, 95, 135, 175, 215, 255)
        return QColor(steps[red], steps[green], steps[blue])
    if 232 <= index <= 255:
        gray = 8 + (index - 232) * 10
        return QColor(gray, gray, gray)
    return QColor(DEFAULT_FG)


class TerminalWidget(QWidget):
    """A small VT100/xterm screen with a real PTY behind it."""

    started = Signal()
    finished = Signal(int)
    traffic = Signal(int, int)
    image_paste = Signal(str)
    paused_changed = Signal(bool)
    attention = Signal(str, str)

    def __init__(self, parent=None) -> None:
        super().__init__(parent)
        self.setFocusPolicy(Qt.StrongFocus)
        self.setAttribute(Qt.WA_OpaquePaintEvent, True)
        self.setMinimumSize(480, 280)
        # Normal arrow cursor for TUI mouse interaction; I-beam only while
        # holding Shift for local text selection.
        self.setCursor(Qt.CursorShape.ArrowCursor)
        self._out_queue = bytearray()
        self._write_timer = QTimer(self)
        self._write_timer.setInterval(8)
        self._write_timer.timeout.connect(self._flush_out_queue)
        self._write_timer.start()

        self._base_font_pt = 10.0
        self._font_zoom = 1.0
        self.font = QFont("DejaVu Sans Mono", 10)
        self.font.setStyleHint(QFont.Monospace)
        self.bold_font = QFont(self.font)
        self.bold_font.setBold(True)
        self.italic_font = QFont(self.font)
        self.italic_font.setItalic(True)
        self.metrics = QFontMetrics(self.font)
        self.cell_w = max(6, self.metrics.horizontalAdvance("M"))
        self.cell_h = max(11, self.metrics.height())
        self.pad_x = 9
        self.pad_y = 7

        self.screen = pyte.Screen(self._columns(), self._lines())
        self.stream = pyte.ByteStream(self.screen)
        self.master_fd: int | None = None
        self.process: subprocess.Popen | None = None
        self.notifier: QSocketNotifier | None = None
        self.running = False
        self._paused = False
        self._resume_argv: list[str] | None = None
        self._reconnect_on_pause = False
        self._attention_at: dict[str, float] = {}
        self._attention_lines: dict[str, float] = {}
        self._attention_signatures: dict[str, float] = {}
        self._line_cache: dict[int, QPixmap] = {}
        self._dirty_rows: set[int] = set(range(self.screen.lines))
        self._cache_sel_rows: set[int] = set()
        self._cursor_on = True
        self._cursor_timer = QTimer(self)
        self._cursor_timer.setInterval(530)
        self._cursor_timer.timeout.connect(self._blink_cursor)
        self._cursor_timer.start()

        self.rx_bytes = 0
        self.tx_bytes = 0
        self.started_at = 0.0
        self._traffic_timer = QTimer(self)
        self._traffic_timer.setInterval(1000)
        self._traffic_timer.timeout.connect(self._emit_traffic)
        self._traffic_timer.start()

        # Mouse reporting (modes 1000/1002/1003 + SGR 1006), tracked with a
        # rolling byte tail so a sequence split across reads is still caught.
        self.mouse_enabled = False
        self.mouse_motion = False
        self.mouse_sgr = False
        self._modes = {1000: False, 1002: False, 1003: False, 1006: False, 2004: False}
        self._mouse_tail = b""
        self._pressed_button = 0
        self.bracketed_paste = False
        self._osc_buf = b""

        # Local text selection. A click without a drag is still forwarded to
        # the TUI; a drag becomes a selection (like a normal terminal).
        self._pending: dict | None = None
        self._dragging = False
        self._sel_anchor: tuple[int, int] | None = None
        self._sel_end: tuple[int, int] | None = None

        self._resize_timer = QTimer(self)
        self._resize_timer.setSingleShot(True)
        self._resize_timer.setInterval(120)
        self._resize_timer.timeout.connect(self._push_size)

    # ------------------------------------------------------------------ setup

    def _columns(self) -> int:
        return max(20, (self.width() - self.pad_x * 2) // self.cell_w)

    def _lines(self) -> int:
        return max(5, (self.height() - self.pad_y * 2) // self.cell_h)

    def _rebuild_screen(self) -> None:
        self.screen = pyte.Screen(self._columns(), self._lines())
        self.stream = pyte.ByteStream(self.screen)
        self._line_cache = {}
        self._dirty_rows = set(range(self.screen.lines))
        self._cache_sel_rows = set()

    def _set_winsize(self, fd: int) -> None:
        rows = self.screen.lines
        cols = self.screen.columns
        try:
            fcntl.ioctl(fd, termios.TIOCSWINSZ, struct.pack("HHHH", rows, cols, 0, 0))
        except OSError:
            pass

    def _push_size(self) -> None:
        """Copy the screen size into the PTY *and* wake ssh with SIGWINCH.

        ssh is started with ``start_new_session=True``, so the PTY has no
        foreground process group and the kernel never delivers SIGWINCH after
        TIOCSWINSZ. Signalling ssh directly makes it re-read the size and send
        a window-change to the remote PTY (tmux then resizes the pane).
        """
        if self.master_fd is None or self._paused:
            return
        self._set_winsize(self.master_fd)
        if self.process is not None and self.process.poll() is None:
            try:
                os.kill(self.process.pid, signal.SIGWINCH)
            except OSError:
                pass

    def start_ssh(
        self,
        alias: str,
        remote_command: str,
        *,
        reconnect_on_pause: bool = False,
    ) -> None:
        self.start_argv(
            [
                "ssh",
                "-tt",
                "-C",
                "-o",
                "ServerAliveInterval=30",
                "-o",
                "ServerAliveCountMax=240",
                alias,
                remote_command,
            ],
            reconnect_on_pause=reconnect_on_pause,
        )

    def start_argv(
        self,
        argv: Sequence[str],
        *,
        reconnect_on_pause: bool = False,
    ) -> None:
        self.stop()
        self._spawn(
            list(argv),
            reconnect_on_pause=reconnect_on_pause,
            reset_stats=True,
        )

    def _spawn(
        self,
        argv: list[str],
        *,
        reconnect_on_pause: bool = False,
        reset_stats: bool = True,
    ) -> bool:
        self._resume_argv = list(argv)
        self._reconnect_on_pause = bool(reconnect_on_pause)
        if reset_stats:
            self.rx_bytes = 0
            self.tx_bytes = 0
            self.started_at = time.time()
        elif not self.started_at:
            self.started_at = time.time()
        self._rebuild_screen()
        self.mouse_enabled = False
        self.mouse_motion = False
        self.mouse_sgr = False
        self._modes = {1000: False, 1002: False, 1003: False, 1006: False, 2004: False}
        self._mouse_tail = b""
        self._pressed_button = 0
        self.bracketed_paste = False
        self._osc_buf = b""
        self._pending = None
        self._dragging = False
        self._sel_anchor = None
        self._sel_end = None

        master, slave = pty.openpty()
        self._set_winsize(slave)
        env = os.environ.copy()
        env["TERM"] = "xterm-256color"
        env["COLORTERM"] = "truecolor"
        # The box gets LANG/LC_* through SendEnv. Local LANG can be a locale
        # Kaggle doesn't have (en_NG) which makes tmux downgrade UTF-8 box
        # drawing to ASCII `x`/`_` glyphs. Force a locale both sides know.
        env["LANG"] = "C.UTF-8"
        env["LC_ALL"] = "C.UTF-8"

        try:
            self.process = subprocess.Popen(
                list(argv),
                stdin=slave,
                stdout=slave,
                stderr=slave,
                env=env,
                start_new_session=True,
                close_fds=True,
            )
        except OSError:
            os.close(master)
            os.close(slave)
            self.process = None
            self.update()
            return False

        os.close(slave)
        os.set_blocking(master, False)
        self.master_fd = master
        self.notifier = QSocketNotifier(master, QSocketNotifier.Type.Read, self)
        self.notifier.activated.connect(self._on_readable)
        self.running = True
        self._paused = False
        self._cursor_on = True
        if not self._cursor_timer.isActive():
            self._cursor_timer.start()
        self.started.emit()
        self.setFocus(Qt.OtherFocusReason)
        self.update()
        # The TUI draws a loading skeleton before it learns the real size;
        # a late SIGWINCH forces a clean full redraw.
        QTimer.singleShot(300, self.sync_size)
        QTimer.singleShot(800, self._nudge_redraw)
        QTimer.singleShot(2200, self._nudge_redraw)
        return True

    # ------------------------------------------------------------------ io

    def _on_readable(self, *_args) -> None:
        if self.master_fd is None or self._paused:
            return
        changed = False
        attention_rows: set[int] = set()
        # Drain what is ready in bounded batches; each batch becomes one paint.
        for _ in range(8):
            try:
                data = os.read(self.master_fd, 65536)
            except BlockingIOError:
                break
            except OSError:
                self._finish()
                return
            if not data:
                self._finish()
                return
            self.rx_bytes += len(data)
            self._track_mouse(data)
            payload = self._filter_osc52(data)
            old_cursor = (
                self.screen.cursor.x,
                self.screen.cursor.y,
                self.screen.cursor.hidden,
            )
            try:
                self.stream.feed(payload)
            except Exception:
                self._finish()
                return
            if self.screen.dirty:
                dirty = set(self.screen.dirty)
                self._dirty_rows.update(dirty)
                attention_rows.update(dirty)
                self.screen.dirty.clear()
                changed = True
            new_cursor = (
                self.screen.cursor.x,
                self.screen.cursor.y,
                self.screen.cursor.hidden,
            )
            if old_cursor != new_cursor:
                self.update(
                    self._cursor_rect_at(old_cursor[0], old_cursor[1]).united(
                        self._cursor_rect_at(new_cursor[0], new_cursor[1])
                    )
                )
        if attention_rows:
            self._scan_attention_rows(attention_rows)
        if changed:
            self.update()

    def _row_text(self, row: int) -> str:
        if row < 0 or row >= self.screen.lines:
            return ""
        line = self.screen.buffer[row]
        default = self.screen.default_char
        return "".join(
            line.get(col, default).data for col in range(self.screen.columns)
        ).strip()

    def report_attention_text(self, line: str) -> bool:
        """Classify a line captured out-of-band (paused watcher) and alert."""
        kind = _attention_kind(line)
        if not kind:
            return False
        return self._emit_attention(kind, line)

    def _emit_attention(self, kind: str, message: str) -> bool:
        text = _clean_attention_text(message)[:220]
        if not text:
            return False
        now = time.monotonic()
        signature = _attention_signature(text)
        if not signature:
            return False
        if now - self._attention_signatures.get(signature, 0.0) < ATTENTION_SIGNATURE_COOLDOWN:
            return False
        if now - self._attention_at.get(kind, 0.0) < ATTENTION_KIND_COOLDOWN:
            return False
        self._attention_at[kind] = now
        self._attention_signatures[signature] = now
        # Keep the signature cache bounded.
        if len(self._attention_signatures) > 400:
            cutoff = now - ATTENTION_SIGNATURE_COOLDOWN
            for key, stamp in list(self._attention_signatures.items()):
                if stamp < cutoff:
                    self._attention_signatures.pop(key, None)
        self.attention.emit(kind, text)
        return True

    def _scan_attention_rows(self, rows: set[int]) -> None:
        """Look for rate limits/provider errors in freshly painted rows.

        This rides the bytes already streaming into the PTY, so it costs zero
        extra network traffic.
        """
        if not rows:
            return
        for row in sorted(rows):
            if row < 0 or row >= self.screen.lines:
                continue
            window = [
                self._row_text(r)
                for r in (row - 1, row, row + 1)
                if 0 <= r < self.screen.lines
            ]
            text = " ".join(part for part in window if part)
            if not text:
                continue
            kind = _attention_kind(text)
            if not kind:
                continue
            self._emit_attention(kind, text)

    def _track_mouse(self, data: bytes) -> None:
        window = self._mouse_tail + data
        for mode in (1000, 1002, 1003, 1006, 2004):
            on = window.rfind(f"\x1b[?{mode}h".encode())
            off = window.rfind(f"\x1b[?{mode}l".encode())
            if on >= 0 or off >= 0:
                self._modes[mode] = on > off
        self._mouse_tail = window[-48:]
        self.mouse_enabled = any(self._modes[mode] for mode in (1000, 1002, 1003))
        self.mouse_motion = self._modes[1002] or self._modes[1003]
        self.mouse_sgr = self._modes[1006]
        self.bracketed_paste = self._modes[2004]

    # ------------------------------------------------------------------ osc52

    def _filter_osc52(self, data: bytes) -> bytes:
        """Consume OSC 52 clipboard sequences before pyte sees them.

        OpenCode runs on a headless box, so it can only *write* the clipboard
        through the terminal (OSC 52). We honour that and also answer read
        queries with the real PC clipboard, which pyte would otherwise ignore.
        """
        buffer = self._osc_buf + data
        out = bytearray()
        index = 0
        while True:
            start = buffer.find(b"\x1b]52;", index)
            if start < 0:
                out += buffer[index:]
                self._osc_buf = b""
                return bytes(out)
            out += buffer[index:start]
            bel = buffer.find(b"\x07", start)
            st = buffer.find(b"\x1b\\", start)
            ends = [pos for pos in (bel, st) if pos >= 0]
            if not ends:
                # The sequence is split across reads; keep it for the next one.
                self._osc_buf = buffer[start:]
                if len(self._osc_buf) > 2_000_000:
                    self._osc_buf = b""
                return bytes(out)
            end = min(ends)
            width = 1 if end == bel else 2
            self._apply_osc52(buffer[start:end + width])
            index = end + width

    def _apply_osc52(self, sequence: bytes) -> None:
        body = sequence[:-1] if sequence.endswith(b"\x07") else sequence[:-2]
        body = body[len(b"\x1b]52;"):]
        selection, _, payload = body.partition(b";")
        if payload == b"?":
            text = QApplication.clipboard().text() or ""
            encoded = base64.b64encode(text.encode("utf-8"))
            self._write(b"\x1b]52;" + (selection or b"c") + b";" + encoded + b"\x07")
            return
        if not payload:
            QApplication.clipboard().clear()
            return
        if len(payload) > 2_000_000:
            return
        try:
            raw = base64.b64decode(payload, validate=False)
        except Exception:
            return
        text = raw.decode("utf-8", "replace")
        if len(text) <= 1_000_000:
            QApplication.clipboard().setText(text)

    def _nudge_redraw(self) -> None:
        if not self.is_running() or self.process is None or self._paused:
            return
        rows = self.screen.lines
        cols = self.screen.columns
        if cols > 21:
            # A real 1-column resize makes the TUI repaint cleanly; a
            # same-size SIGWINCH is ignored by some frameworks.
            self.screen.resize(rows, cols - 1)
            self._invalidate_all_rows()
            self._push_size()
            QTimer.singleShot(150, self._restore_redraw)
            return
        self._push_size()
        try:
            os.killpg(os.getpgid(self.process.pid), signal.SIGWINCH)
        except OSError:
            pass

    def _restore_redraw(self) -> None:
        if not self.is_running() or self.process is None or self._paused:
            return
        self.screen.resize(self._lines(), self._columns())
        self._invalidate_all_rows()
        self._push_size()

    def _write(self, data: bytes) -> None:
        if not data:
            return
        # Queue writes instead of a single blocking os.write: large pastes
        # (tens/hundreds of KB) used to hit BlockingIOError and disappear.
        self._out_queue.extend(data)
        self._flush_out_queue()

    def _flush_out_queue(self) -> None:
        if not self._out_queue:
            return
        if self.master_fd is None or self._paused:
            self._out_queue.clear()
            return
        while self._out_queue:
            try:
                chunk = bytes(self._out_queue[:65536])
                written = os.write(self.master_fd, chunk)
                if written <= 0:
                    break
                del self._out_queue[:written]
                self.tx_bytes += written
            except (BlockingIOError, InterruptedError):
                break
            except OSError:
                self._out_queue.clear()
                break

    def _finish(self) -> None:
        code = self.process.poll() if self.process else -1
        self.stop()
        self.finished.emit(0 if code is None else int(code))

    def _suspend_transport(self) -> None:
        """Close the local SSH/PTY without clearing the logical session."""
        self._out_queue.clear()
        if self.notifier is not None:
            self.notifier.setEnabled(False)
            self.notifier.deleteLater()
            self.notifier = None
        if self.master_fd is not None:
            try:
                os.close(self.master_fd)
            except OSError:
                pass
            self.master_fd = None
        if self.process is not None:
            try:
                if self.process.poll() is None:
                    self.process.terminate()
                    try:
                        self.process.wait(timeout=1)
                    except subprocess.TimeoutExpired:
                        self.process.kill()
                        try:
                            self.process.wait(timeout=1)
                        except subprocess.TimeoutExpired:
                            pass
            except (OSError, subprocess.SubprocessError):
                pass
            self.process = None

    def stop(self) -> None:
        was_paused = self._paused
        self._paused = False
        self._out_queue.clear()
        self._resume_argv = None
        self._reconnect_on_pause = False
        self._suspend_transport()
        self.running = False
        if not self._cursor_timer.isActive():
            self._cursor_timer.start()
        self._line_cache.clear()
        self._dirty_rows.clear()
        if was_paused:
            self.paused_changed.emit(False)
        self.update()

    def is_running(self) -> bool:
        return self.running

    def is_paused(self) -> bool:
        return self._paused

    def is_detached(self) -> bool:
        """True while a tmux-backed SSH session is paused with transport closed."""
        return bool(
            self._paused
            and self.running
            and self._resume_argv
            and self.master_fd is None
        )

    def pause_stream(self) -> None:
        """Pause the stream; tmux-backed OpenCode pauses by detaching SSH.

        A soft pause (only disabling PTY reads) lets TCP/SSH/PTY buffers pile
        up hundreds of KB and dump them instantly on resume. Closing the local
        SSH transport instead leaves OpenCode running in tmux on the box and
        drops live traffic to zero until Resume reattaches.
        """
        if not self.is_running() or self._paused:
            return
        self._paused = True
        self._out_queue.clear()
        # ALWAYS close the transport on pause. A soft pause leaves SSH/PTY
        # buffers piling up and dumps several MB at 4x replay speed on resume.
        if self._resume_argv:
            self._suspend_transport()
        elif self.notifier is not None:
            self.notifier.setEnabled(False)
        self._cursor_timer.stop()
        self.paused_changed.emit(True)
        self.update()

    def resume_stream(self) -> None:
        """Resume reads, reattaching the tmux session after a detached pause."""
        if not self._paused:
            return
        if self._resume_argv and self.master_fd is None:
            argv = list(self._resume_argv)
            self._cursor_timer.stop()
            if not self._spawn(argv, reconnect_on_pause=self._reconnect_on_pause, reset_stats=False):
                self.paused_changed.emit(True)
                return
            self.paused_changed.emit(False)
            self.update()
            return
        self._paused = False
        self._cursor_on = True
        if self.notifier is not None:
            self.notifier.setEnabled(True)
        if not self._cursor_timer.isActive():
            self._cursor_timer.start()
        if self.is_running():
            self._fit_screen()
            self._push_size()
        self.paused_changed.emit(False)
        self.update()

    def toggle_pause(self) -> bool:
        if self._paused:
            self.resume_stream()
        else:
            self.pause_stream()
        return self._paused

    def _emit_traffic(self) -> None:
        if self.running and not self._paused:
            self.traffic.emit(self.rx_bytes, self.tx_bytes)

    def _cursor_rect_at(self, x: int, y: int) -> QRect:
        if (
            x < 0
            or y < 0
            or x >= self.screen.columns
            or y >= self.screen.lines
        ):
            return QRect()
        left = self.pad_x + x * self.cell_w
        top = self.pad_y + y * self.cell_h
        return QRect(
            left - 1, top - 1, self.cell_w + 3, self.cell_h + 2
        ).intersected(self.rect())

    def _blink_cursor(self) -> None:
        if not self.running or self._paused:
            return
        self._cursor_on = not self._cursor_on
        cursor = self.screen.cursor
        if not cursor.hidden:
            self.update(self._cursor_rect_at(cursor.x, cursor.y))
        else:
            self.update()

    # ------------------------------------------------------------------ layout

    def font_zoom(self) -> float:
        return float(getattr(self, "_font_zoom", 1.0))

    def set_font_zoom(self, scale: float) -> None:
        """Zoom OpenCode's terminal text without touching the remote PTY."""
        scale = max(0.65, min(2.0, float(scale)))
        if abs(scale - getattr(self, "_font_zoom", 1.0)) < 1e-4:
            return
        self._font_zoom = scale
        point = max(6.0, self._base_font_pt * scale)
        self.font.setPointSizeF(point)
        self.bold_font.setPointSizeF(point)
        self.italic_font.setPointSizeF(point)
        self.metrics = QFontMetrics(self.font)
        self.cell_w = max(6, self.metrics.horizontalAdvance("M"))
        self.cell_h = max(11, self.metrics.height())
        self._line_cache = {}
        self._dirty_rows = set(range(self.screen.lines))
        self._fit_screen()
        self._push_size()
        self.update()

    def zoom_by(self, step: float) -> float:
        self.set_font_zoom(self.font_zoom() + float(step))
        return self.font_zoom()

    def reset_zoom(self) -> None:
        self.set_font_zoom(1.0)

    def _fit_screen(self) -> bool:
        rows = self._lines()
        cols = self._columns()
        if (rows, cols) == (self.screen.lines, self.screen.columns):
            return False
        self.screen.resize(rows, cols)
        self._clamp_selection()
        self._invalidate_all_rows()
        self.update()
        return True

    def sync_size(self) -> None:
        """Re-check the widget size; push rows/cols to ssh (debounced)."""
        self._fit_screen()
        self._resize_timer.start()

    def size_snapshot(self) -> str:
        return (
            f"widget={self.width()}x{self.height()} "
            f"screen={self.screen.columns}x{self.screen.lines} "
            f"rows={self._lines()} cols={self._columns()}"
        )

    def _debug_size(self, tag: str) -> None:
        if not os.environ.get("KCOLAB_DEBUG_SIZE"):
            return
        try:
            with open("/tmp/opencode/kcolab_term_size.log", "a", encoding="utf-8") as handle:
                handle.write(f"{time.strftime('%H:%M:%S')} {tag} {self.size_snapshot()}\n")
        except OSError:
            pass

    def resizeEvent(self, event) -> None:  # noqa: N802
        super().resizeEvent(event)
        self._fit_screen()
        self._debug_size("resize")

    def _clamp_selection(self) -> None:
        def clamp(cell):
            if cell is None:
                return None
            return (
                max(0, min(self.screen.columns - 1, cell[0])),
                max(0, min(self.screen.lines - 1, cell[1])),
            )

        self._sel_anchor = clamp(self._sel_anchor)
        self._sel_end = clamp(self._sel_end)

    def _current_sel_rows(self) -> set[int]:
        selection = self._selection_range()
        if selection is None:
            return set()
        _first_col, first_row, _last_col, last_row = selection
        return set(range(first_row, last_row + 1))

    def _invalidate_all_rows(self) -> None:
        self._line_cache.clear()
        self._dirty_rows = set(range(self.screen.lines))
        self._cache_sel_rows = self._current_sel_rows()

    def _selection_dirty(self) -> None:
        rows = set(self._cache_sel_rows) | self._current_sel_rows()
        self._cache_sel_rows = self._current_sel_rows()
        for y in rows:
            self._line_cache.pop(y, None)
            self._dirty_rows.add(y)
        self.update()

    # ------------------------------------------------------------------ paint

    def _render_row(self, y: int, cols: int) -> QPixmap:
        """Render one terminal line once into a cached pixmap."""
        dpr = max(1.0, float(self.devicePixelRatioF()))
        width = max(1, cols * self.cell_w)
        pixmap = QPixmap(
            max(1, int(round(width * dpr))),
            max(1, int(round(self.cell_h * dpr))),
        )
        pixmap.setDevicePixelRatio(dpr)
        pixmap.fill(Qt.GlobalColor.transparent)
        painter = QPainter(pixmap)
        painter.setRenderHint(QPainter.TextAntialiasing, True)
        line = self.screen.buffer[y]
        default_bg = QColor(DEFAULT_BG)
        default_fg = QColor(DEFAULT_FG)
        baseline = self.metrics.ascent()
        cells = []
        for x in range(cols):
            cell = line[x]
            fg = _hex_color(cell.fg, DEFAULT_FG)
            bg = _hex_color(cell.bg, DEFAULT_BG)
            if cell.bold and cell.fg in BASE_COLORS:
                fg = _hex_color("bright" + cell.fg, DEFAULT_FG)
            if cell.reverse:
                fg, bg = bg, fg
            left = x * self.cell_w
            if bg != default_bg:
                painter.fillRect(QRectF(left, 0, self.cell_w, self.cell_h), bg)
            if self._selected(x, y):
                painter.fillRect(QRectF(left, 0, self.cell_w, self.cell_h), SELECTION)
            cells.append((cell, left, fg))
        # Glyphs after every background fill, so a wide colour emoji is not
        # sliced by the background of its spacer cell.
        for cell, left, fg in cells:
            data = cell.data
            if data and data != " ":
                painter.setPen(fg if fg.isValid() else default_fg)
                if cell.bold:
                    painter.setFont(self.bold_font)
                elif cell.italics:
                    painter.setFont(self.italic_font)
                else:
                    painter.setFont(self.font)
                painter.drawText(QPointF(left, baseline), str(data))
            if cell.underscore:
                painter.setPen(QPen(fg, 1))
                painter.drawLine(
                    QPointF(left, self.cell_h - 2),
                    QPointF(left + self.cell_w, self.cell_h - 2),
                )
        painter.end()
        return pixmap

    def paintEvent(self, event) -> None:  # noqa: N802
        painter = QPainter(self)
        painter.fillRect(self.rect(), QColor(DEFAULT_BG))

        clip = QPainterPath()
        clip.addRoundedRect(QRectF(self.rect()).adjusted(1, 1, -1, -1), 14, 14)
        painter.setClipPath(clip)

        rows = self.screen.lines
        cols = self.screen.columns
        for y in range(rows):
            pixmap = self._line_cache.get(y)
            if pixmap is None or y in self._dirty_rows:
                pixmap = self._render_row(y, cols)
                self._line_cache[y] = pixmap
                self._dirty_rows.discard(y)
            painter.drawPixmap(self.pad_x, self.pad_y + y * self.cell_h, pixmap)
        if self._dirty_rows:
            for stale in [row for row in self._dirty_rows if row >= rows]:
                self._dirty_rows.discard(stale)

        cursor = self.screen.cursor
        if (
            self.running
            and not self._paused
            and self._cursor_on
            and not cursor.hidden
        ):
            cx = self.pad_x + cursor.x * self.cell_w
            cy = self.pad_y + cursor.y * self.cell_h
            painter.fillRect(QRectF(cx, cy, 2, self.cell_h), QColor(ACCENT))

        if self._paused and self.running:
            painter.fillRect(self.rect(), QColor(7, 10, 18, 185))
            painter.setPen(QColor("#FFDCA0"))
            title_font = QFont("DejaVu Sans", 13)
            title_font.setBold(True)
            painter.setFont(title_font)
            painter.drawText(
                QRectF(self.rect()).adjusted(0, -18, 0, -18),
                Qt.AlignCenter,
                "⏸  STREAM PAUSED",
            )
            painter.setPen(QColor("#C9DBFF"))
            painter.setFont(QFont("Noto Sans", 10))
            painter.drawText(
                QRectF(self.rect()).adjusted(0, 22, 0, 22),
                Qt.AlignCenter,
                "No TUI data is downloading - click Resume stream to continue.",
            )

        if not self.running:
            painter.setPen(QColor("#5C6E90"))
            painter.setFont(QFont("Noto Sans", 11))
            painter.drawText(
                self.rect(),
                Qt.AlignCenter,
                "No terminal attached.\nClick “Attach OpenCode” to stream the TUI here.",
            )
        painter.end()

    # ------------------------------------------------------------------ selection

    def _cell_at(self, position) -> tuple[int, int]:
        x = int((position.x() - self.pad_x) // self.cell_w)
        y = int((position.y() - self.pad_y) // self.cell_h)
        return (
            max(0, min(self.screen.columns - 1, x)),
            max(0, min(self.screen.lines - 1, y)),
        )

    def _selection_range(self) -> tuple[int, int, int, int] | None:
        if self._sel_anchor is None or self._sel_end is None:
            return None
        first, last = self._sel_anchor, self._sel_end
        if (first[1], first[0]) > (last[1], last[0]):
            first, last = last, first
        if first == last:
            return None
        return first[0], first[1], last[0], last[1]

    def _selected(self, x: int, y: int) -> bool:
        selection = self._selection_range()
        if selection is None:
            return False
        first_col, first_row, last_col, last_row = selection
        if y < first_row or y > last_row:
            return False
        if y == first_row and x < first_col:
            return False
        if y == last_row and x > last_col:
            return False
        return True

    def selection_text(self) -> str:
        selection = self._selection_range()
        if selection is None:
            return ""
        first_col, first_row, last_col, last_row = selection
        lines: list[str] = []
        for y in range(first_row, last_row + 1):
            start = first_col if y == first_row else 0
            end = last_col if y == last_row else self.screen.columns - 1
            row = self.screen.buffer[y]
            lines.append(
                "".join(row[x].data for x in range(start, end + 1)).rstrip()
            )
        return "\n".join(lines).strip("\n")

    def clear_selection(self) -> None:
        if self._sel_anchor is None and self._sel_end is None:
            return
        self._sel_anchor = None
        self._sel_end = None
        self._selection_dirty()

    def select_all(self) -> None:
        self._sel_anchor = (0, 0)
        self._sel_end = (self.screen.columns - 1, self.screen.lines - 1)
        self._selection_dirty()

    def _select_word(self, cell: tuple[int, int]) -> None:
        x, y = cell
        row = self.screen.buffer[y]
        text = "".join(row[i].data for i in range(self.screen.columns))
        if not text:
            return
        x = min(x, len(text) - 1)
        start = x
        while start > 0 and not text[start - 1].isspace():
            start -= 1
        end = x
        while end + 1 < len(text) and not text[end + 1].isspace():
            end += 1
        if start == end:
            return
        self._sel_anchor = (start, y)
        self._sel_end = (end, y)
        self._selection_dirty()

    def _show_menu(self, position) -> None:
        menu = QMenu(self)
        copy = menu.addAction("Copy")
        copy.setEnabled(bool(self.selection_text()))
        copy.triggered.connect(self.copy)
        menu.addAction("Select all", self.select_all)
        menu.addAction("Clear selection", self.clear_selection)
        menu.addSeparator()
        paste = menu.addAction("Paste")
        paste.triggered.connect(self.paste)
        menu.exec(self.mapToGlobal(position))

    # ------------------------------------------------------------------ input

    def keyPressEvent(self, event) -> None:  # noqa: N802
        modifiers = event.modifiers()
        key = event.key()
        text = event.text()

        if key == Qt.Key_V and modifiers == Qt.ControlModifier:
            self.paste()
            event.accept()
            return
        if key == Qt.Key_Insert and modifiers == Qt.ShiftModifier:
            self.paste()
            event.accept()
            return

        if modifiers & Qt.ControlModifier and modifiers & Qt.ShiftModifier:
            if key == Qt.Key_C:
                self.copy()
                return
            if key == Qt.Key_V:
                self.paste()
                return

        if modifiers & Qt.ControlModifier:
            if Qt.Key_A <= key <= Qt.Key_Z:
                self._write(bytes([key - Qt.Key_A + 1]))
                event.accept()
                return
            if key == Qt.Key_Space or key == Qt.Key_At:
                self._write(b"\x00")
                event.accept()
                return
            if key == Qt.Key_Backslash:
                self._write(b"\x1c")
                event.accept()
                return

        special = {
            Qt.Key_Return: b"\r",
            Qt.Key_Enter: b"\r",
            Qt.Key_Backspace: b"\x7f",
            Qt.Key_Tab: b"\t",
            Qt.Key_Escape: b"\x1b",
            Qt.Key_Up: b"\x1b[A",
            Qt.Key_Down: b"\x1b[B",
            Qt.Key_Right: b"\x1b[C",
            Qt.Key_Left: b"\x1b[D",
            Qt.Key_Home: b"\x1b[H",
            Qt.Key_End: b"\x1b[F",
            Qt.Key_Insert: b"\x1b[2~",
            Qt.Key_Delete: b"\x1b[3~",
            Qt.Key_PageUp: b"\x1b[5~",
            Qt.Key_PageDown: b"\x1b[6~",
            Qt.Key_F1: b"\x1bOP",
            Qt.Key_F2: b"\x1bOQ",
            Qt.Key_F3: b"\x1bOR",
            Qt.Key_F4: b"\x1bOS",
            Qt.Key_F5: b"\x1b[15~",
            Qt.Key_F6: b"\x1b[17~",
            Qt.Key_F7: b"\x1b[18~",
            Qt.Key_F8: b"\x1b[19~",
            Qt.Key_F9: b"\x1b[20~",
            Qt.Key_F10: b"\x1b[21~",
            Qt.Key_F11: b"\x1b[23~",
            Qt.Key_F12: b"\x1b[24~",
        }
        if key == Qt.Key_Tab and modifiers & Qt.ShiftModifier:
            self._write(b"\x1b[Z")
            event.accept()
            return
        if key in special:
            self._write(special[key])
            event.accept()
            return

        if modifiers & Qt.AltModifier and text:
            self._write(b"\x1b" + text.encode("utf-8"))
            event.accept()
            return
        if text:
            self._write(text.encode("utf-8"))
            event.accept()
            return
        super().keyPressEvent(event)

    def mousePressEvent(self, event) -> None:  # noqa: N802
        self.setFocus(Qt.MouseFocusReason)
        cell = self._cell_at(event.position())
        if event.button() == Qt.MouseButton.LeftButton:
            self._pending = {
                "cell": cell,
                "position": event.position(),
                "modifiers": event.modifiers(),
            }
            self._dragging = False
            if event.modifiers() & Qt.ShiftModifier:
                self._dragging = True
                self._sel_anchor = cell
                self._sel_end = cell
                self._selection_dirty()
            event.accept()
            return
        if event.button() == Qt.MouseButton.RightButton:
            self._show_menu(event.position().toPoint())
            event.accept()
            return
        if self.mouse_enabled:
            self._send_mouse(event, pressed=True)
            event.accept()
            return
        super().mousePressEvent(event)

    def mouseDoubleClickEvent(self, event) -> None:  # noqa: N802
        if event.button() == Qt.MouseButton.LeftButton:
            self._pending = None
            self._dragging = False
            self._select_word(self._cell_at(event.position()))
            event.accept()
            return
        super().mouseDoubleClickEvent(event)

    def enterEvent(self, event) -> None:  # noqa: N802
        self.setCursor(Qt.CursorShape.ArrowCursor)
        super().enterEvent(event)

    def mouseMoveEvent(self, event) -> None:  # noqa: N802
        self.setCursor(Qt.CursorShape.IBeamCursor if (event.modifiers() & Qt.ShiftModifier) else Qt.CursorShape.ArrowCursor)
        if self._pending is not None and event.buttons() & Qt.MouseButton.LeftButton:
            if not self._dragging:
                start = self._pending["position"]
                now = event.position()
                if abs(now.x() - start.x()) + abs(now.y() - start.y()) >= 3:
                    self._dragging = True
                    self._sel_anchor = self._pending["cell"]
                    self._sel_end = self._cell_at(now)
                    self._selection_dirty()
            else:
                self._sel_end = self._cell_at(event.position())
                self._selection_dirty()
            event.accept()
            return
        if (
            self.mouse_motion
            and self.mouse_enabled
            and not (event.modifiers() & Qt.ShiftModifier)
        ):
            self._send_motion(event)
            event.accept()
            return
        super().mouseMoveEvent(event)

    def mouseReleaseEvent(self, event) -> None:  # noqa: N802
        if event.button() == Qt.MouseButton.LeftButton and self._pending is not None:
            pending = self._pending
            self._pending = None
            if self._dragging:
                self._sel_end = self._cell_at(event.position())
                self._dragging = False
                self._selection_dirty()
                event.accept()
                return
            if self.mouse_enabled and not (pending["modifiers"] & Qt.ShiftModifier):
                self._send_click(pending["cell"], pending["modifiers"])
            else:
                self.clear_selection()
            event.accept()
            return
        if self.mouse_enabled and self._pressed_button:
            self._send_mouse(event, pressed=False)
            self._pressed_button = 0
            event.accept()
            return
        super().mouseReleaseEvent(event)

    def _modifier_code(self, modifiers) -> int:
        code = 0
        if modifiers & Qt.ShiftModifier:
            code += 4
        if modifiers & Qt.AltModifier:
            code += 8
        if modifiers & Qt.ControlModifier:
            code += 16
        return code

    def _click_sequences(
        self, x: int, y: int, code: int, pressed: bool
    ) -> bytes:
        if self.mouse_sgr:
            suffix = "M" if pressed else "m"
            return f"\x1b[<{code};{x};{y}{suffix}".encode()
        release = code if pressed else 3
        return ("\x1b[M" + chr(32 + release) + chr(32 + x) + chr(32 + y)).encode()

    def _send_click(self, cell: tuple[int, int], modifiers) -> None:
        x = cell[0] + 1
        y = cell[1] + 1
        code = self._modifier_code(modifiers)
        self._write(self._click_sequences(x, y, code, True))
        self._write(self._click_sequences(x, y, code, False))

    def _send_motion(self, event) -> None:
        cell = self._cell_at(event.position())
        x = cell[0] + 1
        y = cell[1] + 1
        code = 32 + self._modifier_code(event.modifiers())
        if self.mouse_sgr:
            self._write(f"\x1b[<{code};{x};{y}M".encode())
        else:
            self._write(("\x1b[M" + chr(32 + code) + chr(32 + x) + chr(32 + y)).encode())

    def _send_mouse(self, event, pressed: bool) -> None:
        position = event.position().toPoint()
        x = int((position.x() - self.pad_x) // self.cell_w) + 1
        y = int((position.y() - self.pad_y) // self.cell_h) + 1
        x = max(1, min(self.screen.columns, x))
        y = max(1, min(self.screen.lines, y))
        button = event.button()
        code = {
            Qt.MouseButton.LeftButton: 0,
            Qt.MouseButton.MiddleButton: 1,
            Qt.MouseButton.RightButton: 2,
        }.get(button, 0)
        code += self._modifier_code(event.modifiers())
        if pressed:
            self._pressed_button = code
        else:
            code = self._pressed_button if self.mouse_sgr else 3
        if self.mouse_sgr:
            suffix = "M" if pressed else "m"
            sequence = f"\x1b[<{code};{x};{y}{suffix}"
        else:
            sequence = "\x1b[M" + chr(32 + code) + chr(32 + x) + chr(32 + y)
        self._write(sequence.encode())

    def wheelEvent(self, event) -> None:  # noqa: N802
        delta = event.angleDelta().y()
        if not delta:
            event.accept()
            return
        if self.mouse_enabled:
            position = event.position().toPoint()
            x = max(1, min(self.screen.columns, int((position.x() - self.pad_x) // self.cell_w) + 1))
            y = max(1, min(self.screen.lines, int((position.y() - self.pad_y) // self.cell_h) + 1))
            code = 64 if delta > 0 else 65
            if self.mouse_sgr:
                self._write(f"\x1b[<{code};{x};{y}M".encode())
            else:
                self._write(("\x1b[M" + chr(32 + code) + chr(32 + x) + chr(32 + y)).encode())
        else:
            self._write(b"\x1b[A" if delta > 0 else b"\x1b[B")
        event.accept()

    def focusInEvent(self, event) -> None:  # noqa: N802
        self._cursor_on = True
        super().focusInEvent(event)

    # ------------------------------------------------------------------ clipboard

    def copy(self) -> None:
        text = self.selection_text()
        if not text:
            text = "\n".join(self.screen.display).rstrip("\n")
        if text:
            QApplication.clipboard().setText(text)

    def paste_text(self, text: str) -> None:
        """Paste text as if it came from the local clipboard."""
        if not text:
            return
        text = text.replace("\r\n", "\n").replace("\r", "\n")
        if self.bracketed_paste:
            self._write(b"\x1b[200~" + text.encode("utf-8") + b"\x1b[201~")
        else:
            self._write(text.replace("\n", "\r").encode("utf-8"))

    def paste(self) -> None:
        """Paste the PC clipboard.

        OpenCode's own paste reads the *box's* clipboard, which does not exist
        on Kaggle, so CelStudio does the paste itself: text goes straight into
        the PTY as a bracketed paste, images are handed to the app to upload.
        """
        clipboard = QApplication.clipboard()
        mime = clipboard.mimeData()
        if mime is not None and mime.hasImage():
            image = clipboard.image()
            if not image.isNull():
                path = Path(tempfile.gettempdir()) / (
                    f"kcolab-paste-{int(time.time() * 1000)}.png"
                )
                if image.save(str(path), "PNG"):
                    self.image_paste.emit(str(path))
                    return
        text = clipboard.text()
        if text:
            self.paste_text(text)
