# 07 Ui Live Mode

*Auto-exported from Cellium for Gemini review*

---

## `cellium/ui/live/__init__.py`

```python
"""CelAS Live Mode - full-screen voice companion for Cellium.

    from cellium.ui.live import LiveModeController, LiveStage

    stage = LiveStage(parent=self, gender="Female")
    self.live = LiveModeController(self, stage, hide_targets=[...])
    btn_live.clicked.connect(self.live.enter_live)

See ``CELAS_LIVE_MODE_SPEC.md`` for the state machine and the definition of done.
"""

from .talk_animation import TalkEnvelope, talking_expression
from .live_mode import LiveModeController, LiveState, LiveStage

try:  # audio needs sounddevice; Live Mode must still work without it
    from .audio import LiveAudio
except Exception:  # pragma: no cover
    LiveAudio = None

__all__ = [
    "LiveAudio",
    "LiveModeController",
    "LiveStage",
    "LiveState",
    "TalkEnvelope",
    "talking_expression",
]
```

---

## `cellium/ui/live/audio.py`

```python
"""Live Mode audio loop: mic → STT → transcript.

Captures continuously, uses the live input level for the VU meter and for
voice-activity detection, and emits a transcript when the speaker stops talking.

Reuses the existing, proven ``AudioRecordWorker`` and ``STTWorker`` - no new
capture or transcription code. Silence auto-stop is opt-in so the ordinary
push-to-talk mic button keeps its original behaviour.

Three hard rules, each learned from a real crash or a real silence:

* **Never delete a running QThread.** ``deleteLater()`` on a thread that has
  not finished makes Qt abort the entire process ("QThread: Destroyed while
  thread '' is still running"). Holding the push-to-talk key in a stutter
  created more finished-but-still-running STT workers than the old hard cap of
  four, and the cap force-deleted one mid-flight. Finished workers now wait in
  ``_retired_stt``, only *stopped* ones are ever deleted, and anything still
  winding down is parked in ``_graveyard`` until its own ``finished`` fires.
* **A bounded number of transcriptions.** Hammering push-to-talk used to spawn
  a thread per press until Qt aborted the process. Once three are alive the
  new clip is dropped with a word on screen instead of piling up more.
* **The mic closes while she answers.** With push-to-talk off the mic used to
  stay open for the whole call, so the recorder heard Cel's own voice and
  transcribed it back as your words.
"""

from __future__ import annotations

import time
import warnings
from typing import Optional

from PySide6.QtCore import QObject, QTimer, Signal

from ...core.config import stt_missing_key
from ...services.audio_stt import AudioRecordWorker, STTWorker

__all__ = ["LiveAudio"]

#: Retained finished STT workers we *aim* to keep. Only stopped ones are ever
#: evicted, so this is a target and not a cliff.
_RETIRED_SOFT_CAP = 4
#: Hard ceiling on workers alive at once (in flight + winding down + parked).
#: Past it, new audio is refused instead of piling up more threads - this is
#: the difference between a dropped word and an aborted process.
_MAX_PENDING_STT = 3


class LiveAudio(QObject):
    """Continuous mic -> transcript pipeline for CelAS Live Mode."""

    level = Signal(float)              # 0..1 live input level
    transcript = Signal(str)           # final text for this turn
    partial_transcript = Signal(str)   # interim/partial text (if supported)
    error = Signal(str)
    listening_changed = Signal(bool)
    busy = Signal(bool)                # True while transcribing
    #: (engine, provider) - the selected engine needs an API key it does not
    #: have. Raised *before* the mic opens, so a call can never record you
    #: only to hand the failure to the model as your words.
    key_required = Signal(str, str)
    #: Something worth telling the user that is *not* an error and must never
    #: reach the model ("hold to talk for longer").
    hint = Signal(str)

    def __init__(self, parent: Optional[QObject] = None,
                 settings: Optional[dict] = None,
                 silence_ms: int = 2000,
                 threshold: float = 0.012,
                 min_record_ms: int = 400,
                 min_hold_ms: int = 250):
        super().__init__(parent)
        self.settings = settings if isinstance(settings, dict) else {}
        self.silence_ms = max(200, int(silence_ms))
        self.threshold = float(threshold)
        self.min_record_ms = max(0, int(min_record_ms))
        #: A tap is not a hold. Shorter than this and the clip is thrown away
        #: instead of being transcribed into silence.
        self.min_hold_ms = max(0, int(min_hold_ms))

        self.recorder: Optional[AudioRecordWorker] = None
        self.stt: Optional[STTWorker] = None
        #: Finished-but-still-running STT workers. Their result signal is
        #: emitted from *inside* run(), so the slot that receives it runs while
        #: the thread is still live - dropping the last reference there is
        #: what aborted the process on hang-up.
        self._retired_stt: list = []
        #: Workers that were asked to stop and did not. Never deleted; their own
        #: ``finished`` signal deletes them. See the module docstring.
        self._graveyard: list = []
        self._running = False
        self._stopping = False
        self._ptt_active = False
        self._ptt_started = 0.0
        self._muted = False
        self._push_to_talk = False
        self._auto_send = True
        #: Whether the call *wants* the mic open right now. Cel thinking or
        #: speaking flips this off; see :meth:`set_capture_enabled`.
        self._capture_enabled = False

    # ── lifecycle ────────────────────────────────────────────────────────
    @property
    def running(self) -> bool:
        return self._running

    @property
    def push_to_talk(self) -> bool:
        return self._push_to_talk

    @push_to_talk.setter
    def push_to_talk(self, val: bool) -> None:
        self._push_to_talk = bool(val)
        if self._push_to_talk and self._running and not self._ptt_active:
            self.stop()
            self._stopping = False

    @property
    def auto_send(self) -> bool:
        return self._auto_send

    @auto_send.setter
    def auto_send(self, val: bool) -> None:
        self._auto_send = bool(val)

    @property
    def muted(self) -> bool:
        return self._muted

    @property
    def capture_enabled(self) -> bool:
        return self._capture_enabled

    def set_capture_enabled(self, on: bool) -> None:
        """Hold the mic closed while Cel is thinking or speaking."""
        on = bool(on)
        if on == self._capture_enabled:
            return
        self._capture_enabled = on
        if on:
            self._open_capture()
        else:
            self._close_capture()

    def set_muted(self, muted: bool) -> None:
        """Mute/unmute the microphone without leaving live mode."""
        self._muted = bool(muted)
        if self._muted and self._running:
            self.stop()
        elif not self._muted and self._push_to_talk:
            pass
        elif not self._muted and not self._running:
            self._open_capture()

    def start(self) -> bool:
        if self._running or self._muted:
            return False
        parent = self.parent()
        if parent is not None and not getattr(parent, "active", False):
            return False
        if not self._capture_enabled:
            return False
        if self._push_to_talk and not self._ptt_active:
            return False
        # ── Credential pre-flight ────────────────────────────────────────
        # Groq ships as the default engine and needs a key nobody has. The
        # old flow recorded you, transcribed into the literal string
        # "❌ No Groq API Key", and auto-sent that to the model. Ask first.
        gap = self.key_gap()
        if gap is not None:
            engine = str(self.settings.get("voice_stt_engine", ""))
            self.key_required.emit(engine, gap[0])
            self.error.emit(f"{gap[0]} needs an API key - speech input is off.")
            return False
        self._stopping = False
        rec = self._make_recorder()
        if rec is None:
            return False
        self.recorder = rec
        rec.signals.finished.connect(self._on_captured)
        rec.signals.error.connect(self._on_error)
        rec.signals.level.connect(self._on_level)
        try:
            rec.start()
        except Exception as exc:
            self.error.emit(f"Could not start microphone: {exc}")
            self.recorder = None
            self._retire(rec)
            return False
        self._running = True
        self.listening_changed.emit(True)
        return True

    def _open_capture(self) -> None:
        """Open the mic if the call wants it and nothing is in the way."""
        if self._stopping or not self._capture_enabled:
            return
        if self._muted or self._running:
            return
        parent = self.parent()
        if parent is not None and not getattr(parent, "active", False):
            return
        if self._push_to_talk and not self._ptt_active:
            return
        self.start()

    def _close_capture(self) -> None:
        """Close just the mic. Any transcription in flight is left alone."""
        if not self._running and self.recorder is None:
            return
        self._running = False
        rec = self.recorder
        self.recorder = None
        self._retire(rec)
        try:
            self.listening_changed.emit(False)
        except RuntimeError:
            pass

    def _silence_window_ms(self) -> int:
        """How long near-silence ends a turn.

        Settings win. The default is 2 s because 900 ms lands in the middle of
        ordinary sentences ("...and *then* I went...") and cuts you off.
        """
        try:
            return max(400, int(self.settings.get("live_silence_ms", 2000)))
        except (TypeError, ValueError):
            return 2000

    def _effective_threshold(self) -> float:
        """The gate that separates *you talking* from *the room being quiet*.

        A flat 0.012 only works in a silent room. Henny's own calibration
        measured a floor of 0.137 RMS (a steady fan, loudest block 0.147), so
        a 0.012 gate meant the recorder **never saw a quiet second** - the
        auto-stop could not fire, ever, and live mode looked dead. The gate now
        clears the room's own loudest background (scaled by the strength
        slider) instead of being a magic number nobody can tune.
        """
        try:
            from ...services import noise_gate
            return float(noise_gate.effective_gate(self.settings,
                                                   base=self.threshold))
        except Exception:
            return max(0.006, min(self.threshold, 0.40))

    def _make_recorder(self):
        """Build a recorder wired to the *current* silence rules."""
        try:
            silence_ms = 0 if self._push_to_talk else self._silence_window_ms()
            return AudioRecordWorker(
                auto_stop_silence_ms=silence_ms,
                silence_threshold=self._effective_threshold(),
                min_record_ms=self.min_record_ms,
            )
        except Exception as exc:
            self.error.emit(f"Microphone unavailable: {exc}")
            return None

    def stop(self) -> None:
        """Full stop - hang up. Mic, transcription and every retained worker."""
        self._stopping = True
        self._running = False
        self._ptt_active = False
        rec = self.recorder
        self.recorder = None
        self._retire(rec)
        stt = self.stt
        self.stt = None
        if stt is not None:
            self._shutdown_worker(stt)
        # Anything still winding down from earlier turns goes too.
        for old in list(self._retired_stt) + list(self._graveyard):
            self._shutdown_worker(old)
        try:
            self.listening_changed.emit(False)
        except RuntimeError:
            pass

    # ── worker lifetime ──────────────────────────────────────────────────
    def _park(self, worker) -> None:
        """Keep a still-running worker alive until its own ``finished`` fires.

        This is the whole point of the module: deleting a QThread that has not
        stopped makes Qt abort the process. Nothing here ever terminates a
        thread - ``terminate()`` on a live QThread is the same crash wearing a
        different hat.
        """
        if worker is None:
            return
        try:
            if getattr(worker, "_cellium_parked", False):
                return
            setattr(worker, "_cellium_parked", True)
            if worker not in self._graveyard:
                self._graveyard.append(worker)
            worker.finished.connect(lambda s=worker: self._forget(s))
        except RuntimeError:
            pass

    def _forget(self, worker) -> None:
        """A parked worker's thread finally ended - now it is safe to delete."""
        if worker is None:
            return
        try:
            for lst in (self._graveyard, self._retired_stt):
                if worker in lst:
                    lst.remove(worker)
            if worker.isRunning():
                self._park(worker)
                return
            worker.deleteLater()
        except RuntimeError:
            pass

    def _drop_stt(self, worker) -> None:
        """Release a worker, deleting it only once its thread has stopped."""
        if worker is None:
            return
        try:
            for lst in (self._retired_stt, self._graveyard):
                if worker in lst:
                    lst.remove(worker)
            if worker.isRunning():
                self._park(worker)
                return
            worker.deleteLater()
        except RuntimeError:
            pass

    def _release_stt(self, worker) -> None:
        """Keep a finished STT worker alive until its thread has really stopped.

        ``single_result``/``error`` are emitted from inside ``run()``, so the
        receiving slot executes *while the worker thread is still running*.
        Letting it be collected at that moment is exactly what printed
        "QThread: Destroyed while thread '' is still running" and took the app
        down on hang-up.
        """
        if worker is None:
            return
        try:
            if worker.isRunning():
                if getattr(worker, "_cellium_releasing", False):
                    return
                setattr(worker, "_cellium_releasing", True)
                self._retired_stt.append(worker)
                worker.finished.connect(lambda s=worker: self._drop_stt(s))
                self._evict_stopped()
            else:
                worker.deleteLater()
        except RuntimeError:
            pass

    def _evict_stopped(self) -> None:
        """Trim the retention list - stopped workers only, never running ones."""
        for w in list(self._retired_stt):
            if len(self._retired_stt) <= _RETIRED_SOFT_CAP:
                break
            try:
                if not w.isRunning():
                    self._retired_stt.remove(w)
                    w.deleteLater()
            except RuntimeError:
                continue

    def _shutdown_worker(self, worker) -> None:
        """Ask one worker to wind down; park it if it will not."""
        if worker is None:
            return
        try:
            if worker.isRunning():
                try:
                    worker.requestInterruption()
                except Exception:
                    pass
                if not worker.wait(1200):
                    self._park(worker)
                    return
            self._drop_stt(worker)
        except Exception:
            pass

    def _pending_workers(self) -> int:
        """STT threads alive right now: in flight, winding down or parked."""
        n = len(self._retired_stt) + len(self._graveyard)
        if self.stt is not None:
            n += 1
        return n

    def _retire(self, rec) -> None:
        """Detach *and join* a recorder before dropping it.

        Three real bugs lived here. A still-connected old recorder kept firing
        ``finished`` into this object, so a late capture hijacked the next one
        and the pipeline lost turns. Dropping a running QThread makes Python
        abort the whole process. And ``terminate()`` on a thread that is inside
        a sounddevice callback does the same thing more violently. So:
        disconnect, stop, wait briefly, and park anything still alive.
        """
        if rec is None:
            return
        try:
            for sig, slot in ((rec.signals.finished, self._on_captured),
                              (rec.signals.error, self._on_error),
                              (rec.signals.level, self._on_level)):
                try:
                    # PySide6 *warns* instead of raising when a slot was never
                    # connected; left alone that prints a RuntimeWarning per
                    # signal on every retire.
                    with warnings.catch_warnings():
                        warnings.simplefilter("ignore")
                        sig.disconnect(slot)
                except (RuntimeError, TypeError):
                    pass
            if rec.is_recording:
                rec.stop()
            if rec.isRunning():
                if not rec.wait(1500):
                    self._park(rec)
                    return
            rec.deleteLater()
        except Exception:
            pass

    def start_listening(self) -> bool:
        """Open the mic for a hold. False = nothing opened (muted/no key/busy)."""
        if self._running or self._muted or not self._push_to_talk:
            return False
        self._ptt_active = True
        self._ptt_started = time.monotonic()
        return self.start()

    def stop_listening(self) -> None:
        """Release the key: finish the clip and *transcribe it*.

        This used to call ``stop()``, which detached the recorder and threw
        the captured audio away - push-to-talk therefore could never produce a
        transcript, in any engine, ever. Finishing the recorder instead lets
        ``_on_captured`` run, which is the only path that transcribes.
        """
        if not self._ptt_active:
            return
        self._ptt_active = False
        rec = self.recorder
        held_ms = (time.monotonic() - self._ptt_started) * 1000.0
        if rec is not None and held_ms < self.min_hold_ms:
            # A tap, not a hold. Transcribing 80 ms of room tone yields an
            # empty turn, which from the outside is a button that does nothing.
            # Drop it and say why.
            self._running = False
            self.recorder = None
            self._retire(rec)
            try:
                self.listening_changed.emit(False)
            except RuntimeError:
                pass
            self.hint.emit("Hold to talk - keep holding while you speak.")
            return
        if rec is not None:
            try:
                if rec.is_recording:
                    rec.stop()      # run() packs the wav and emits finished()
                    return
            except Exception:
                pass
        self.stop()

    def dispose(self) -> None:
        self.stop()

    def toggle_mute(self) -> bool:
        self.set_muted(not self._muted)
        return self._muted

    def key_gap(self):
        """``(provider, hint)`` when the selected engine has no key, else None."""
        try:
            return stt_missing_key(
                self.settings.get("voice_stt_engine", ""), self.settings)
        except Exception:
            return None

    # ── signals ──────────────────────────────────────────────────────────
    def _on_level(self, rms: float) -> None:
        if not self._running:
            return
        self.level.emit(rms)

    def _on_error(self, msg: str) -> None:
        self.error.emit(str(msg))
        self._running = False
        try:
            self.listening_changed.emit(False)
        except RuntimeError:
            pass

    # ── capture → transcription ──────────────────────────────────────────
    def _on_captured(self, wav_bytes: bytes) -> None:
        if self._stopping:
            return
        # The recorder that produced this clip is done - hand it to Qt instead
        # of leaving it referenced (and collectable while still winding down).
        done = self.recorder
        self.recorder = None
        spoke = True
        try:
            if done is not None:
                spoke = bool(getattr(done, "has_speech", True))
                self._retire(done)
        except RuntimeError:
            pass
        if self._push_to_talk:
            self._ptt_active = False
            self._running = False
            self.listening_changed.emit(False)
        else:
            self._respawn_capture()
        if not spoke:
            # The whole point of the silence timer: two seconds of nothing is
            # not a sentence. Stay quiet instead of spending an API call to be
            # told the user said nothing.
            return
        self._begin_transcription(wav_bytes)

    def _respawn_capture(self) -> None:
        if self._stopping or not self._running or self._push_to_talk:
            return
        if not self._capture_enabled:
            return
        self._retire(self.recorder)
        self.recorder = None
        rec = self._make_recorder()
        if rec is None:
            return
        rec.signals.finished.connect(self._on_captured)
        rec.signals.error.connect(self._on_error)
        rec.signals.level.connect(self._on_level)
        self.recorder = rec
        try:
            rec.start()
        except Exception:
            self.recorder = None

    def _begin_transcription(self, wav_bytes: bytes) -> None:
        if self._stopping or not wav_bytes:
            return
        if self._pending_workers() >= _MAX_PENDING_STT:
            # Hammering push-to-talk used to spawn a thread per press until
            # Qt aborted the process. One in flight is plenty; the rest are
            # dropped with a word on screen instead of a crash.
            self.hint.emit("Still transcribing the last one - one moment.")
            return
        s = self.settings
        try:
            stt = STTWorker(
                wav_bytes,
                engine=s.get("voice_stt_engine", "Kokoro Whisper (Local)"),
                # A call needs ONE engine. Multi-engine mode reports on
                # ``multi_results`` - which nothing in Live Mode listens to,
                # so honouring it made every live turn silently vanish.
                multi_mode=False,
                groq_key=s.get("user_custom_keys", {}).get("Groq", ""),
                openai_key=s.get("user_custom_keys", {}).get("Custom (OpenAI)", ""),
                hf_key=s.get("user_custom_keys", {}).get("Hugging Face", ""),
                ggml_path=s.get("stt_ggml_path", ""),
            )
        except Exception as exc:
            self.error.emit(f"Transcription unavailable: {exc}")
            return
        # Never overwrite the in-flight worker while it is still running: the
        # old reference was its last one, so Python would collect a live
        # QThread and Qt would abort the process. This single line was the
        # crash behind "spam the push-to-talk key and the app dies".
        prev, self.stt = self.stt, None
        if prev is not None:
            self._release_stt(prev)
        self.stt = stt
        self.busy.emit(True)
        # Bound to the worker that produced it, so a late result from an
        # overtaken turn cannot clear the current turn's state.
        stt.signals.single_result.connect(
            lambda eng, txt, w=stt: self._on_transcript(eng, txt, w))
        stt.signals.error.connect(
            lambda msg, w=stt: self._on_stt_error(msg, w))
        try:
            stt.start()
        except Exception as exc:
            self.busy.emit(False)
            self._release_stt(stt)
            self.stt = None
            self.error.emit(f"Transcription failed to start: {exc}")

    def _on_transcript(self, engine: str, text: str, worker=None) -> None:
        # A superseded worker (its turn was overtaken by a newer one) still
        # hands its words over - dropping them loses what the user said - but
        # only the *current* worker may clear the in-flight state.
        if worker is None or worker is self.stt:
            self.busy.emit(False)
            stt, self.stt = self.stt, None
            self._release_stt(stt)
        else:
            self._release_stt(worker)
        cleaned = (text or "").strip()
        if cleaned:
            self.transcript.emit(cleaned)

    def _on_stt_error(self, msg: str, worker=None) -> None:
        if worker is None or worker is self.stt:
            self.busy.emit(False)
            stt, self.stt = self.stt, None
            self._release_stt(stt)
        else:
            self._release_stt(worker)
        self.error.emit(str(msg))
```

---

## `cellium/ui/live/calibration.py`

```python
"""First-run voice calibration for the "Hey Cel" wake word.

Records three short samples of you saying the phrase, measures the *actual*
speech level on this microphone, and stores a threshold a little below the
quietest sample. A generic 0.012 either misses soft speech or fires on a
keyboard - which is exactly why the wake word has to be taught once.

Nothing leaves the machine: only RMS levels are measured, and the samples are
discarded after each read.
"""

from __future__ import annotations

import math
from typing import List, Optional

from PySide6.QtCore import Qt, QTimer
from PySide6.QtGui import QColor, QPainter, QPen
from PySide6.QtWidgets import (
    QDialog, QFrame, QHBoxLayout, QLabel, QLineEdit, QPushButton, QSlider,
    QStackedWidget, QVBoxLayout, QWidget,
)

from ...core.config import ASSETS_DIR
from ...services import noise_gate
from ...services.audio_stt import AudioRecordWorker, STTWorker
from ...services.wake import (
    WakeListener, matches_wake_phrase, normalize, wav_rms,
)

__all__ = ["HeyCelWizardDialog", "WakeCalibrationDialog", "NoiseCalibrationDialog"]

#: Below this a clip is "silence that happened to reach the auto-stop" - not
#: someone saying the phrase - so it is retried rather than counted.
_TOO_QUIET = 0.005

_STEPS = 3


class _LevelBar(QWidget):
    """Live mic level during a sample."""

    def __init__(self, parent: QWidget | None = None):
        super().__init__(parent)
        self.setFixedHeight(8)
        self._level = 0.0
        self.setStyleSheet(
            "background: rgba(255,255,255,0.10); border-radius: 4px;")

    def set_level(self, rms: float, floor: float = 0.0) -> None:
        """Show the level *above* the room floor.

        Raw RMS x12 pinned this bar at 100% for the entire calibration on any
        machine with a fan (floor 0.137 RMS) - the meter looked broken and the
        whole wizard felt dead. Subtracting the calibrated floor is what makes
        it move with your voice.
        """
        try:
            v = max(0.0, float(rms or 0.0) - max(0.0, float(floor or 0.0)))
        except (TypeError, ValueError):
            v = 0.0
        self._level = max(0.0, min(1.0, v * 12.0))
        self.update()

    def paintEvent(self, event) -> None:  # noqa: N802 - Qt naming
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing)
        p.setPen(Qt.PenStyle.NoPen)
        p.setBrush(QColor(255, 255, 255, 30))
        p.drawRoundedRect(self.rect(), 4, 4)
        w = int(self.width() * self._level)
        if w > 2:
            p.setBrush(QColor("#C084FC"))
            p.drawRoundedRect(0, 0, w, self.height(), 4, 4)
        p.end()


class _StepDots(QWidget):
    """Three progress pips - one per recorded sample."""

    def __init__(self, parent: QWidget | None = None):
        super().__init__(parent)
        self.setFixedSize(88, 14)
        self.done = 0
        self.active = 0

    def paintEvent(self, event) -> None:  # noqa: N802 - Qt naming
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing)
        p.setPen(Qt.PenStyle.NoPen)
        for i in range(_STEPS):
            x = i * 32
            if i < self.done:
                p.setBrush(QColor("#6EE7B7"))
            elif i == self.active:
                p.setBrush(QColor("#C084FC"))
            else:
                p.setBrush(QColor(255, 255, 255, 45))
            p.drawEllipse(x, 2, 12, 12)
        p.end()


_PRIMARY_QSS = """
QPushButton {
    background: rgba(147, 51, 234, 0.75); color: #F8F4FF;
    border: 1.5px solid #A855F7; border-radius: 20px;
    padding: 10px 26px; font-weight: bold; font-size: 14px;
}
QPushButton:hover { background: #9333EA; }
"""

_SECONDARY_QSS = """
QPushButton {
    background: transparent; color: rgba(233, 213, 255, 0.7);
    border: 1.5px solid rgba(192, 132, 252, 0.35); border-radius: 20px;
    padding: 10px 22px; font-size: 13px;
}
QPushButton:hover { color: #FFFFFF; border-color: #C084FC; }
"""


class WakeCalibrationDialog(QDialog):
    """Teach Cel the level of "Hey Cel" on this microphone."""

    def __init__(self, settings: Optional[dict] = None,
                 parent: QWidget | None = None):
        super().__init__(parent)
        self.settings = settings if isinstance(settings, dict) else {}
        self.samples: List[float] = []
        self._rec: Optional[AudioRecordWorker] = None
        self._retries = 0
        self._closing = False
        self._peak = 0.0

        self.setWindowTitle("Hey Cel - voice calibration")
        self.setModal(True)
        self.setMinimumSize(520, 420)
        self.setStyleSheet(
            "WakeCalibrationDialog{background: rgba(8, 4, 20, 0.97);"
            "border: 1.5px solid rgba(168, 85, 247, 0.55);}"
            "QLabel{background: transparent; border: none;}")

        root = QVBoxLayout(self)
        root.setContentsMargins(32, 26, 32, 26)
        root.setSpacing(14)

        title = QLabel("🎙  Teach Cel your voice")
        title.setStyleSheet("color: #F4F1FF; font-size: 22px; font-weight: bold;")
        root.addWidget(title)

        self.hint = QLabel(
            "Say “Hey Cel” out loud three times, the way you'd actually call "
            "me. I'll learn how loud your mic gets so the wake word fires on "
            "you - and not on the keyboard.")
        self.hint.setWordWrap(True)
        self.hint.setStyleSheet("color: rgba(233, 213, 255, 0.75); font-size: 14px;")
        root.addWidget(self.hint)

        self.prompt = QLabel("Get ready…")
        self.prompt.setAlignment(Qt.AlignmentFlag.AlignCenter)
        self.prompt.setStyleSheet(
            "color: #C084FC; font-size: 18px; font-weight: bold; margin: 12px 0 2px 0;")
        root.addWidget(self.prompt)

        self.vu = _LevelBar(self)
        root.addWidget(self.vu)

        # ── Noise cancellation ──────────────────────────────────────────
        # This wizard used to paint raw mic level behind a flat 0.006 gate,
        # so on a machine with a fan the meter sat pinned at 100% and the
        # "silence after you" it waited for never arrived. It now measures
        # against the same room profile the app subtracts everywhere else, and
        # the strength is adjustable right here.
        noise_box = QFrame(self)
        noise_box.setStyleSheet(
            "QFrame{background: rgba(110, 231, 183, 0.07);"
            "border: 1px solid rgba(110, 231, 183, 0.30); border-radius: 12px;}"
            "QLabel{background: transparent; border: none;}")
        nb = QVBoxLayout(noise_box)
        nb.setContentsMargins(12, 9, 12, 9)
        nb.setSpacing(6)
        self.lbl_noise = QLabel("")
        self.lbl_noise.setWordWrap(True)
        self.lbl_noise.setStyleSheet(
            "color: rgba(167, 243, 208, 0.9); font-size: 11px;")
        nb.addWidget(self.lbl_noise)
        nrow = QHBoxLayout()
        nrow.setSpacing(8)
        lbl_n = QLabel("Cancellation strength:")
        lbl_n.setStyleSheet(
            "color: rgba(233, 213, 255, 0.8); font-size: 12px;")
        nrow.addWidget(lbl_n)
        self.slider_noise = QSlider(Qt.Orientation.Horizontal)
        self.slider_noise.setRange(0, 100)
        # Start from the preference already saved - but 0 when there is no room
        # profile, because a quiet machine needs no cancellation at all.
        self.slider_noise.setValue(
            int(self.settings.get("noise_cancel_strength", 70))
            if self._has_profile() else 0)
        self.slider_noise.setFixedWidth(150)
        self.lbl_noise_val = QLabel(f"{self.slider_noise.value()}%")
        self.lbl_noise_val.setStyleSheet("color: #6EE7B7; font-weight: bold;")
        self.slider_noise.valueChanged.connect(self._on_strength)
        nrow.addWidget(self.slider_noise, 1)
        nrow.addWidget(self.lbl_noise_val)
        nb.addLayout(nrow)
        self.btn_room = QPushButton("🧹 Calibrate my room first")
        self.btn_room.setStyleSheet(
            _SECONDARY_QSS.replace("#C084FC", "#34D399")
                        .replace("rgba(233, 213, 255, 0.7)", "#D1FAE5"))
        self.btn_room.setToolTip(
            "Listen to a few seconds of your quiet room and store it as the "
            "profile Cel subtracts - that is what makes the meter meaningful.")
        self.btn_room.clicked.connect(self._calibrate_room)
        nb.addWidget(self.btn_room)
        root.addWidget(noise_box)
        self._sync_noise_label()

        self.dots = _StepDots(self)
        dots_row = QHBoxLayout()
        dots_row.addStretch(1)
        dots_row.addWidget(self.dots)
        dots_row.addStretch(1)
        root.addLayout(dots_row)
        root.addStretch(1)

        btn_row = QHBoxLayout()
        self.btn_skip = QPushButton("Skip for now")
        self.btn_skip.setStyleSheet(_SECONDARY_QSS)
        self.btn_skip.clicked.connect(self.reject)
        self.btn_primary = QPushButton("Start")
        self.btn_primary.setStyleSheet(_PRIMARY_QSS)
        self.btn_primary.clicked.connect(self._on_primary)
        btn_row.addWidget(self.btn_skip)
        btn_row.addStretch(1)
        btn_row.addWidget(self.btn_primary)
        root.addLayout(btn_row)

        self._started = False

    # ── noise cancellation ───────────────────────────────────────────
    def _has_profile(self) -> bool:
        try:
            return bool(noise_gate.has_profile())
        except Exception:
            return False

    def _floor(self) -> float:
        """The room floor this wizard measures against.

        The *whole* saved profile, not a strength-scaled slice of it: the
        wizard's job is "did I hear you *above* my room", so a fan that sits at
        the profile level must read as silence instead of as a half-full bar.
        """
        if not self._has_profile():
            return 0.0
        try:
            return noise_gate.profile_rms()
        except Exception:
            return 0.0

    def _gate(self) -> float:
        """Silence gate for this recorder - the same rule a live call uses."""
        try:
            return noise_gate.effective_gate(self.settings, base=0.006,
                                             cap=0.25)
        except Exception:
            return 0.006

    def _sync_noise_label(self) -> None:
        try:
            if self._has_profile():
                self.lbl_noise.setText(
                    f"✅ Using your saved room profile (floor "
                    f"{noise_gate.profile_rms():.3f}). The bar shows what is "
                    "left after cancellation.")
                self.btn_room.setText("🧹 Re-calibrate my room")
            else:
                self.lbl_noise.setText(
                    "⚠️ No room profile yet - the bar shows raw mic level, so a "
                    "noisy PC pins it at 100%. Calibrate for a meter that means "
                    "something (0% is fine on a quiet machine).")
                self.btn_room.setText("🧹 Calibrate my room first")
        except (RuntimeError, AttributeError):
            pass

    def _on_strength(self, v: int) -> None:
        try:
            self.lbl_noise_val.setText(f"{v}%")
        except RuntimeError:
            pass

    def _calibrate_room(self) -> None:
        """Run the room calibrator inline - the same dialog Settings uses."""
        try:
            dlg = NoiseCalibrationDialog(self.settings, self)
            dlg.exec()
        except Exception as exc:
            self._fail(f"Couldn't calibrate the room: {exc}")
            return
        # The calibrator wrote straight into the shared settings dict.
        try:
            self.slider_noise.blockSignals(True)
            self.slider_noise.setValue(int(self.settings.get(
                "noise_cancel_strength", self.slider_noise.value())))
            self.slider_noise.blockSignals(False)
            self._on_strength(self.slider_noise.value())
            self._sync_noise_label()
        except RuntimeError:
            pass

    def _on_level(self, rms: float) -> None:
        """Meter follows the mic with the room floor subtracted."""
        try:
            self._peak = max(self._peak, float(rms or 0.0))
            self.vu.set_level(rms, floor=self._floor())
        except Exception:
            pass

    # ── flow ─────────────────────────────────────────────────────────────
    def _on_primary(self) -> None:
        if self.samples and len(self.samples) >= _STEPS:
            self.accept()
            return
        if self._rec is not None:
            return
        self.btn_primary.setEnabled(False)
        self._begin()

    def showEvent(self, event) -> None:  # noqa: N802 - Qt naming
        super().showEvent(event)
        if not self._started:
            self._started = True
            # Let the dialog paint before the mic opens.
            QTimer.singleShot(500, self._on_primary)

    def _begin(self) -> None:
        self.prompt.setText(
            f"Say “Hey Cel”  ·  sample {len(self.samples) + 1} of {_STEPS}")
        self.hint.setText(
            "Speak normally - don't shout. I'll listen for the silence after "
            "you and move on by myself.")
        try:
            rec = AudioRecordWorker(auto_stop_silence_ms=900,
                                    silence_threshold=self._gate(),
                                    min_record_ms=400)
        except Exception as exc:
            self._fail(f"Microphone unavailable: {exc}")
            return
        self._rec = rec
        rec.signals.level.connect(self._on_level)
        rec.signals.finished.connect(self._on_sample)
        rec.signals.error.connect(self._on_error)
        try:
            rec.start()
        except Exception as exc:
            self._rec = None
            self._fail(f"Could not open the microphone: {exc}")

    def _teardown_rec(self) -> None:
        rec = self._rec
        self._rec = None
        if rec is None:
            return
        try:
            rec.signals.level.disconnect(self._on_level)
        except (RuntimeError, TypeError):
            pass
        for sig, slot in ((rec.signals.finished, self._on_sample),
                          (rec.signals.error, self._on_error)):
            try:
                sig.disconnect(slot)
            except (RuntimeError, TypeError):
                pass
        try:
            if rec.is_recording:
                rec.stop()
        except Exception:
            pass

    def _on_error(self, msg: str) -> None:
        self._teardown_rec()
        self._fail(str(msg))

    def _fail(self, msg: str) -> None:
        self.prompt.setText("Hmm - that didn't work")
        self.hint.setText(f"{msg}  You can retry, or skip and turn the wake "
                          "word on later.")
        self.btn_primary.setText("Retry")
        self.btn_primary.setEnabled(True)

    def _on_sample(self, wav_bytes: bytes) -> None:
        self._teardown_rec()
        if self._closing:
            return
        self.vu.set_level(0.0)
        level = wav_rms(wav_bytes)
        if level < _TOO_QUIET and self._retries < 2:
            self._retries += 1
            self.prompt.setText("I barely heard that…")
            self.hint.setText(
                "Try again a little closer to the mic, and say it at your "
                "normal volume.")
            QTimer.singleShot(700, self._begin)
            return
        self._retries = 0
        if level < _TOO_QUIET:
            # Three near-silent clips would bake a useless threshold - bail
            # out cleanly instead of "succeeding" with garbage.
            self._fail("I still can't hear you. Check the mic in Settings, "
                       "then retry.")
            return
        self.samples.append(level)
        self.dots.done = len(self.samples)
        self.dots.active = min(len(self.samples), _STEPS - 1)
        self.dots.update()
        if len(self.samples) < _STEPS:
            QTimer.singleShot(650, self._begin)
            return
        self._finish()

    def _finish(self) -> None:
        # Threshold sits just under the *quietest* sample: loud samples are
        # easy, the soft one is where false negatives come from.
        speech = min(self.samples)
        thr = max(0.006, min(0.045, speech * 0.55))
        self.settings["wake_threshold"] = round(thr, 4)
        self.settings["wake_calibration_done"] = True
        # Keep the cancellation strength the user just chose, and hand it to the
        # gate so the wizard, the call and the settings slider all agree.
        try:
            self.settings["noise_cancel_strength"] = int(self.slider_noise.value())
            if self._has_profile():
                self.settings["noise_cancel_enabled"] = True
            noise_gate.configure(self.settings)
        except (RuntimeError, AttributeError):
            pass

        self.dots.active = -1
        self.dots.done = _STEPS
        self.dots.update()
        self.prompt.setText("✅  Got it - I know your voice now")
        self.hint.setText(
            f"Threshold set to {thr:.3f} from {len(self.samples)} samples. "
            "Say “Hey Cel” whenever you need me.")
        self.btn_skip.setText("Back")
        self.btn_primary.setText("Done")
        self.btn_primary.setEnabled(True)
        try:
            from ...services.sound_engine import play_animalese_chirp
            play_animalese_chirp("c", True, "Classic AC")
        except Exception:
            pass

    # ── teardown ─────────────────────────────────────────────────────────
    def done(self, r: int) -> None:  # noqa: N802 - Qt naming
        self._closing = True
        self._teardown_rec()
        super().done(r)

    def closeEvent(self, event) -> None:  # noqa: N802 - Qt naming
        self._closing = True
        self._teardown_rec()
        super().closeEvent(event)


class NoiseCalibrationDialog(QDialog):
    """Teach Cel what your *room* sounds like so she can subtract it.

    Captures ~2.8 s of ambient silence through the normal
    ``AudioRecordWorker`` (so the meter shows the real mic), stores it as
    the spectral-gating profile, and lets you audition the cancellation
    strength live against that very clip before saving.
    """

    CAPTURE_MS = 2800

    def __init__(self, settings: Optional[dict] = None,
                 parent: QWidget | None = None):
        super().__init__(parent)
        self.settings = settings if isinstance(settings, dict) else {}
        self._rec: Optional[AudioRecordWorker] = None
        self._wav: Optional[bytes] = None
        self._closing = False
        self._started = False
        self._stop_timer = QTimer(self)
        self._stop_timer.setSingleShot(True)
        self._stop_timer.timeout.connect(self._stop_capture)
        self._peak = 0.0

        self.setWindowTitle("Noise cancellation - microphone calibration")
        self.setModal(True)
        self.setMinimumSize(540, 430)
        self.setStyleSheet(
            "NoiseCalibrationDialog{background: rgba(8, 4, 20, 0.97);"
            "border: 1.5px solid rgba(110, 231, 183, 0.5);}"
            "QLabel{background: transparent; border: none;}")

        root = QVBoxLayout(self)
        root.setContentsMargins(32, 26, 32, 26)
        root.setSpacing(14)

        title = QLabel("🧹  Teach me your room")
        title.setStyleSheet(
            "color: #F4F1FF; font-size: 22px; font-weight: bold;")
        root.addWidget(title)

        self.hint = QLabel(
            "Stay quiet for a few seconds - just your room as it normally "
            "is: fans, hum, hiss. I'll learn exactly what to subtract so "
            "your voice comes through crystal clear. ✨")
        self.hint.setWordWrap(True)
        self.hint.setStyleSheet(
            "color: rgba(233, 213, 255, 0.75); font-size: 14px;")
        root.addWidget(self.hint)

        self.prompt = QLabel("Get ready…")
        self.prompt.setAlignment(Qt.AlignmentFlag.AlignCenter)
        self.prompt.setStyleSheet(
            "color: #6EE7B7; font-size: 18px; font-weight: bold;"
            "margin: 10px 0 2px 0;")
        root.addWidget(self.prompt)

        self.vu = _LevelBar(self)
        root.addWidget(self.vu)

        # Result panel - hidden until a clip exists.
        self.result = QWidget(self)
        self.result.setStyleSheet(
            "QWidget{background: rgba(110, 231, 183, 0.08);"
            "border: 1px solid rgba(110, 231, 183, 0.35);"
            "border-radius: 12px;}")
        rv = QVBoxLayout(self.result)
        rv.setContentsMargins(14, 12, 14, 12)
        rv.setSpacing(8)
        self.lbl_stats = QLabel(" - ")
        self.lbl_stats.setStyleSheet(
            "color: #A7F3D0; font-size: 13px; font-weight: bold;"
            "border: none; background: transparent;")
        rv.addWidget(self.lbl_stats)
        sh = QHBoxLayout()
        lbl_s = QLabel("Cancellation strength:")
        lbl_s.setStyleSheet(
            "color: rgba(233, 213, 255, 0.8); font-size: 12px;"
            "border: none; background: transparent;")
        self.slider = QSlider(Qt.Orientation.Horizontal)
        self.slider.setRange(0, 100)
        self.slider.setValue(int(self.settings.get(
            "noise_cancel_strength", 70)))
        self.slider.setFixedWidth(190)
        self.lbl_val = QLabel(f"{self.slider.value()}%")
        self.lbl_val.setStyleSheet(
            "color: #6EE7B7; font-weight: bold; border: none;"
            "background: transparent;")
        self.slider.valueChanged.connect(self._on_strength)
        sh.addWidget(lbl_s)
        sh.addWidget(self.slider, 1)
        sh.addWidget(self.lbl_val)
        rv.addLayout(sh)
        self.result.hide()
        root.addWidget(self.result)

        root.addStretch(1)

        btn_row = QHBoxLayout()
        self.btn_skip = QPushButton("Skip")
        self.btn_skip.setStyleSheet(_SECONDARY_QSS)
        self.btn_skip.clicked.connect(self.reject)
        self.btn_primary = QPushButton("Start listening")
        # Same geometry as the wake dialog, green because this one is about
        # clean audio, not purple mic tuning.
        self.btn_primary.setStyleSheet(
            _PRIMARY_QSS.replace("#A855F7", "#6EE7B7")
                        .replace("#9333EA", "#34D399"))
        self.btn_primary.clicked.connect(self._on_primary)
        btn_row.addWidget(self.btn_skip)
        btn_row.addStretch(1)
        btn_row.addWidget(self.btn_primary)
        root.addLayout(btn_row)

    # ── flow ───────────────────────────────────────────────────────────────
    def showEvent(self, event) -> None:  # noqa: N802 - Qt naming
        super().showEvent(event)
        if not self._started:
            self._started = True
            # Let the dialog paint before the mic opens.
            QTimer.singleShot(450, self._on_primary)

    def _on_live_level(self, v: float) -> None:
        """Follow the mic and remember the loudest moment of the capture."""
        self._peak = max(self._peak, float(v or 0.0))
        self.vu.set_level(v)

    def _on_primary(self) -> None:
        if self._rec is not None:
            return
        if self._wav is not None and self.btn_primary.text().startswith("Save"):
            self._save()
            return
        self._begin()

    def _begin(self) -> None:
        self._wav = None
        self.result.hide()
        self.btn_primary.setEnabled(False)
        self.btn_primary.setText("Listening…")
        self.prompt.setText("Listening to your room… stay quiet ✨")
        self.hint.setText(
            f"Nothing but ambience for {self.CAPTURE_MS // 1000} seconds - "
            "no talking, no typing.")
        try:
            rec = AudioRecordWorker(auto_stop_silence_ms=0,
                                    silence_threshold=1.0,
                                    min_record_ms=0)
        except Exception as exc:
            self._fail(f"Microphone unavailable: {exc}")
            return
        self._rec = rec
        rec.signals.level.connect(self._on_live_level)
        rec.signals.finished.connect(self._on_captured)
        rec.signals.error.connect(self._on_error)
        try:
            rec.start()
        except Exception as exc:
            self._rec = None
            self._fail(f"Could not open the microphone: {exc}")
            return
        self._stop_timer.start(self.CAPTURE_MS)

    def _stop_capture(self) -> None:
        rec = self._rec
        if rec is not None:
            try:
                rec.stop()
            except Exception:
                pass

    def _teardown_rec(self) -> None:
        self._stop_timer.stop()
        rec = self._rec
        self._rec = None
        if rec is None:
            return
        try:
            rec.signals.level.disconnect(self._on_live_level)
        except (RuntimeError, TypeError):
            pass
        for sig, slot in ((rec.signals.finished, self._on_captured),
                          (rec.signals.error, self._on_error)):
            try:
                sig.disconnect(slot)
            except (RuntimeError, TypeError):
                pass
        try:
            if rec.is_recording:
                rec.stop()
        except Exception:
            pass

    def _on_error(self, msg: str) -> None:
        self._teardown_rec()
        self._fail(str(msg))

    def _fail(self, msg: str) -> None:
        self.vu.set_level(0.0)
        self.prompt.setText("Hmm - that didn't work")
        self.hint.setText(
            f"{msg}  You can retry, or skip and calibrate later from "
            "Settings.")
        self.btn_primary.setText("Retry")
        self.btn_primary.setEnabled(True)

    def _on_captured(self, wav_bytes: bytes) -> None:
        self._teardown_rec()
        if self._closing:
            return
        # Hold the room floor on the bar - the mic is closed, but the
        # audition below keeps the same bar alive under the slider.
        self.vu.set_level(self._peak)
        if not wav_bytes or noise_gate.measure(wav_bytes) <= 0.0:
            self._fail("I didn't get any audio. Check the mic in Settings, "
                       "then retry.")
            return
        self._wav = wav_bytes
        self.result.show()
        self.prompt.setText("✅  Room captured - tune it below")
        self.hint.setText(
            "The bar is what's left after cancellation - slide the "
            "strength and watch it shrink, then save. Re-run this "
            "anytime from Settings.")
        self.btn_primary.setText("Save profile")
        self.btn_primary.setEnabled(True)
        self._on_strength(self.slider.value())

    @staticmethod
    def _db(rms: float) -> str:
        return f"{20.0 * math.log10(max(1e-7, float(rms or 0.0))):.0f} dB"

    def _on_strength(self, v: int) -> None:
        self.lbl_val.setText(f"{v}%")
        if not self._wav:
            return
        try:
            # Audition against the *just-captured* clip (it is not the saved
            # profile yet) so the dB numbers move with the slider.
            before, after = noise_gate.estimate_reduction(
                self._wav, v / 100.0, profile_wav=self._wav)
            self.lbl_stats.setText(
                f"Room floor {self._db(before)} → {self._db(after)} "
                f"at {v}%")
            # Same bar, same units as the live mic feed: show what
            # cancellation lets through at this strength (0% = full floor,
            # 95% = nearly silent). This is the drag preview.
            self.vu.set_level(after)
        except Exception:
            self.lbl_stats.setText(f"Cancellation strength: {v}%")

    def _save(self) -> None:
        if not self._wav:
            return
        try:
            noise_gate.save_profile(self._wav)
        except Exception as exc:
            self._fail(f"Couldn't store the profile: {exc}")
            return
        self.settings["noise_cancel_strength"] = int(self.slider.value())
        self.settings["noise_cancel_enabled"] = True
        self.settings["noise_calibration_done"] = True
        noise_gate.configure(self.settings)
        try:
            from ...services.sound_engine import play_ui_sound
            play_ui_sound("send", 0.5)
        except Exception:
            pass
        self.accept()

    # ── teardown ───────────────────────────────────────────────────────────
    def done(self, r: int) -> None:  # noqa: N802 - Qt naming
        self._closing = True
        self._teardown_rec()
        super().done(r)

    def closeEvent(self, event) -> None:  # noqa: N802 - Qt naming
        self._closing = True
        self._teardown_rec()
        super().closeEvent(event)


#: Guided "Hey Cel" setup: explainer -> enrolled samples -> live self-test.
_WIZ_SAMPLES = 10
#: A sample nobody ends gets cut here - Start/End is the normal path.
_WIZ_MAX_CLIP_MS = 8000


class HeyCelWizardDialog(QDialog):
    """Stepped "Hey Cel" setup wizard.

    Page 0 says what the wake word does and what never leaves the machine.
    Page 1 enrolls the phrase: press Start, say it once, press End - ten
    accepted samples. Every sample is transcribed locally; only clips that
    actually contain the phrase count, and distinct hearings are kept as
    pronunciation variants. Page 2 proves it live with the real listener,
    so nobody leaves wondering whether it hears them.
    """

    def __init__(self, settings: Optional[dict] = None,
                 parent: QWidget | None = None):
        super().__init__(parent)
        self.settings = settings if isinstance(settings, dict) else {}
        try:
            phrase = str(self.settings.get("live_wake_phrase", "")
                         or "Okay Cel").strip()
            self._phrase = phrase or "Okay Cel"
        except Exception:
            self._phrase = "Okay Cel"
        self._peaks: List[float] = []
        self._variants: List[str] = []
        self._rec: Optional[AudioRecordWorker] = None
        self._stt: Optional[STTWorker] = None
        self._pending_peak = 0.0
        self._closing = False
        self._recording = False
        self._safety: Optional[QTimer] = None
        self._test = None
        self._test_ok = False
        self._learn_candidate = ""

        self.setWindowTitle("Hey Cel - setup wizard")
        self.setModal(True)
        self.setMinimumSize(560, 500)
        self.setStyleSheet(
            "HeyCelWizardDialog{background: rgba(8, 4, 20, 0.97);"
            "border: 1.5px solid rgba(168, 85, 247, 0.55);}"
            "QLabel{background: transparent; border: none;}"
            "QLineEdit{background: rgba(255,255,255,0.06); color: #F4F1FF;"
            "border: 1px solid rgba(192,132,252,0.4); border-radius: 10px;"
            "padding: 8px 12px; font-size: 14px;}")

        root = QVBoxLayout(self)
        root.setContentsMargins(32, 26, 32, 26)
        root.setSpacing(12)

        self.stack = QStackedWidget(self)
        root.addWidget(self.stack, 1)
        self.stack.addWidget(self._build_about())
        self.stack.addWidget(self._build_enroll())
        self.stack.addWidget(self._build_test())

        nav = QHBoxLayout()
        self.btn_back = QPushButton("← Back")
        self.btn_back.setStyleSheet(_SECONDARY_QSS)
        self.btn_back.clicked.connect(self._on_back)
        self.btn_skip = QPushButton("Skip for now")
        self.btn_skip.setStyleSheet(_SECONDARY_QSS)
        self.btn_skip.clicked.connect(self.reject)
        self.btn_go = QPushButton("Next →")
        self.btn_go.setStyleSheet(_PRIMARY_QSS)
        self.btn_go.clicked.connect(self._on_go)
        nav.addWidget(self.btn_back)
        nav.addWidget(self.btn_skip)
        nav.addStretch(1)
        nav.addWidget(self.btn_go)
        root.addLayout(nav)
        self._sync_nav()

    # ── pages ────────────────────────────────────────────────────────────
    def _build_about(self) -> QWidget:
        page = QWidget(self)
        v = QVBoxLayout(page)
        v.setContentsMargins(4, 4, 4, 4)
        v.setSpacing(12)
        title = QLabel("👋  Meet your wake word")
        title.setStyleSheet(
            "color: #F4F1FF; font-size: 22px; font-weight: bold;")
        v.addWidget(title)
        body = QLabel(
            f"Say “{self._phrase}” any time and Cel opens Live Mode - "
            "no hands needed.\n\n"
            "• The mic only listens on this machine. Clips are transcribed "
            "by the local ggml model and thrown away - your voice is never "
            "uploaded.\n\n"
            "• Next you'll say the phrase 10 times: press Start, say it "
            "once, press End. Only clips that actually contain the phrase "
            "count.\n\n"
            "• Then we test it live together, so you leave knowing it "
            "hears you.")
        body.setWordWrap(True)
        body.setStyleSheet(
            "color: rgba(233, 213, 255, 0.8); font-size: 14px;")
        v.addWidget(body)
        v.addStretch(1)
        return page

    def _build_enroll(self) -> QWidget:
        page = QWidget(self)
        v = QVBoxLayout(page)
        v.setContentsMargins(4, 4, 4, 4)
        v.setSpacing(10)
        title = QLabel("🎙  Teach me how you say it")
        title.setStyleSheet(
            "color: #F4F1FF; font-size: 22px; font-weight: bold;")
        v.addWidget(title)
        prow = QHBoxLayout()
        plab = QLabel("Phrase:")
        plab.setStyleSheet(
            "color: rgba(233, 213, 255, 0.8); font-size: 13px;")
        prow.addWidget(plab)
        self.edit_phrase = QLineEdit(self._phrase, self)
        try:
            self.edit_phrase.textChanged.connect(self._on_phrase_changed)
        except Exception:
            pass
        prow.addWidget(self.edit_phrase, 1)
        v.addLayout(prow)
        self.lbl_count = QLabel(f"Sample 1 of {_WIZ_SAMPLES}")
        self.lbl_count.setAlignment(Qt.AlignmentFlag.AlignCenter)
        self.lbl_count.setStyleSheet(
            "color: #C084FC; font-size: 18px; font-weight: bold;")
        v.addWidget(self.lbl_count)
        self.lbl_dots = QLabel("○" * _WIZ_SAMPLES)
        self.lbl_dots.setAlignment(Qt.AlignmentFlag.AlignCenter)
        self.lbl_dots.setStyleSheet(
            "color: #C084FC; font-size: 15px; letter-spacing: 2px;")
        v.addWidget(self.lbl_dots)
        self.vu = _LevelBar(self)
        v.addWidget(self.vu)
        self.lbl_status = QLabel(
            "Press Start, say the phrase once, press End.")
        self.lbl_status.setWordWrap(True)
        self.lbl_status.setStyleSheet(
            "color: rgba(233, 213, 255, 0.75); font-size: 13px;")
        v.addWidget(self.lbl_status)
        brow = QHBoxLayout()
        self.btn_start = QPushButton("🔴 Start recording")
        self.btn_start.setStyleSheet(_PRIMARY_QSS)
        self.btn_start.clicked.connect(self._on_start)
        self.btn_end = QPushButton("⏹ End sample")
        self.btn_end.setStyleSheet(_SECONDARY_QSS)
        self.btn_end.clicked.connect(self._on_end)
        brow.addWidget(self.btn_start)
        brow.addWidget(self.btn_end)
        v.addLayout(brow)
        v.addStretch(1)
        self._sync_rec_buttons()
        return page

    def _build_test(self) -> QWidget:
        page = QWidget(self)
        v = QVBoxLayout(page)
        v.setContentsMargins(4, 4, 4, 4)
        v.setSpacing(12)
        title = QLabel("🎧  Let's prove it")
        title.setStyleSheet(
            "color: #F4F1FF; font-size: 22px; font-weight: bold;")
        v.addWidget(title)
        self.lbl_test_info = QLabel("")
        self.lbl_test_info.setWordWrap(True)
        self.lbl_test_info.setStyleSheet(
            "color: rgba(233, 213, 255, 0.8); font-size: 14px;")
        v.addWidget(self.lbl_test_info)
        self.lbl_heard = QLabel("…")
        self.lbl_heard.setAlignment(Qt.AlignmentFlag.AlignCenter)
        self.lbl_heard.setWordWrap(True)
        self.lbl_heard.setStyleSheet(
            "color: #6EE7B7; font-size: 16px; font-weight: bold;")
        v.addWidget(self.lbl_heard)
        self.btn_learn = QPushButton("")
        self.btn_learn.setStyleSheet(_SECONDARY_QSS)
        self.btn_learn.clicked.connect(self._on_learn)
        self.btn_learn.setVisible(False)
        v.addWidget(self.btn_learn)
        self.lbl_test = QLabel("Listening…")
        self.lbl_test.setWordWrap(True)
        self.lbl_test.setAlignment(Qt.AlignmentFlag.AlignCenter)
        self.lbl_test.setStyleSheet(
            "color: #C084FC; font-size: 14px;")
        v.addWidget(self.lbl_test)
        v.addStretch(1)
        return page

    # ── navigation ─────────────────────────────────────────────────────
    def _sync_nav(self) -> None:
        i = self.stack.currentIndex()
        try:
            self.btn_back.setVisible(i > 0)
            self.btn_go.setVisible(i != 1)
            if i == 0:
                self.btn_go.setText("Next →")
            elif i == 2:
                self.btn_go.setText("✅ Done - turn Hey Cel on")
        except RuntimeError:
            pass

    def _on_back(self) -> None:
        self._goto(max(0, self.stack.currentIndex() - 1))

    def _on_go(self) -> None:
        i = self.stack.currentIndex()
        if i == 0:
            self._goto(1)
        elif i == 2:
            self._finish()

    def _goto(self, i: int) -> None:
        cur = self.stack.currentIndex()
        if i == cur:
            return
        if cur == 1:
            self._stop_enrollment()
        if cur == 2:
            self._stop_test()
        self.stack.setCurrentIndex(i)
        if i == 1:
            self._sync_rec_buttons()
        if i == 2:
            try:
                self.lbl_test_info.setText(
                    "I'm listening with your new settings right now - "
                    f"just say “{self._phrase}”.")
            except RuntimeError:
                pass
            self._start_test()
        self._sync_nav()

    # ── enrollment ─────────────────────────────────────────────────────
    def _rec_gate(self) -> float:
        try:
            return noise_gate.effective_gate(self.settings, base=0.006,
                                             cap=0.25)
        except Exception:
            return 0.006

    def _floor(self) -> float:
        try:
            if noise_gate.has_profile():
                return noise_gate.profile_rms()
        except Exception:
            pass
        return 0.0

    def _status(self, msg: str) -> None:
        try:
            self.lbl_status.setText(msg)
        except RuntimeError:
            pass

    def _sync_rec_buttons(self) -> None:
        busy = (self._recording or self._rec is not None
                or self._stt is not None)
        done = len(self._peaks) >= _WIZ_SAMPLES
        on_page = self.stack.currentIndex() == 1
        try:
            self.btn_start.setEnabled(on_page and not busy and not done)
            self.btn_end.setEnabled(on_page and bool(self._recording))
        except RuntimeError:
            pass

    def _on_phrase_changed(self) -> None:
        try:
            new = self.edit_phrase.text().strip() or "Okay Cel"
        except RuntimeError:
            return
        if new == self._phrase:
            return
        self._phrase = new
        if self._peaks or self._variants:
            self._peaks = []
            self._variants = []
            try:
                self.lbl_count.setText(f"Sample 1 of {_WIZ_SAMPLES}")
                self.lbl_dots.setText("○" * _WIZ_SAMPLES)
            except RuntimeError:
                pass
            self._status("Phrase changed - count restarted so every "
                         "sample matches it.")

    def _on_level(self, rms: float) -> None:
        try:
            self.vu.set_level(rms, floor=self._floor())
        except Exception:
            pass

    def _on_start(self) -> None:
        if (self._recording or self._rec is not None
                or self.stack.currentIndex() != 1):
            return
        try:
            self._phrase = self.edit_phrase.text().strip() or "Okay Cel"
        except RuntimeError:
            pass
        try:
            rec = AudioRecordWorker(auto_stop_silence_ms=0,
                                    silence_threshold=self._rec_gate(),
                                    min_record_ms=300)
        except Exception as exc:
            self._status(f"Microphone unavailable: {exc}")
            return
        self._rec = rec
        try:
            rec.signals.level.connect(self._on_level)
            rec.signals.finished.connect(self._on_sample)
            rec.signals.error.connect(self._on_rec_error)
        except Exception:
            pass
        try:
            rec.start()
        except Exception as exc:
            self._teardown_rec()
            self._status(f"Could not open the microphone: {exc}")
            self._sync_rec_buttons()
            return
        self._recording = True
        self._sync_rec_buttons()
        self._status(f"Listening… say “{self._phrase}” once, then press End.")
        try:
            self._stop_safety()
            self._safety = QTimer(self)
            self._safety.setSingleShot(True)
            self._safety.timeout.connect(self._on_end)
            self._safety.start(_WIZ_MAX_CLIP_MS)
        except Exception:
            pass

    def _on_end(self) -> None:
        if not self._recording or self._rec is None:
            return
        self._stop_safety()
        self._recording = False
        self._sync_rec_buttons()
        self._status("Checking what I heard…")
        try:
            self._rec.stop()
        except Exception:
            pass
        # finished → _on_sample packs the clip

    def _on_sample(self, wav_bytes: bytes) -> None:
        rec = self._rec
        peak = 0.0
        try:
            peak = float(getattr(rec, "peak_rms", 0.0) or 0.0)
        except Exception:
            pass
        self._teardown_rec()
        if self._closing:
            return
        if peak < _TOO_QUIET:
            self._status(
                f"I barely heard that (peak {peak:.3f}) - a touch closer, "
                "normal voice, then Start again.")
            self._sync_rec_buttons()
            return
        self._transcribe_sample(wav_bytes, peak)

    def _on_rec_error(self, msg: str) -> None:
        self._teardown_rec()
        if self._closing:
            return
        self._status(f"Microphone hiccup: {msg} - press Start to retry.")
        self._sync_rec_buttons()

    def _transcribe_sample(self, wav_bytes: bytes, peak: float) -> None:
        try:
            ggml = str(self.settings.get("stt_ggml_path", "") or "")
        except Exception:
            ggml = ""
        try:
            stt = STTWorker(wav_bytes, engine="ggml Whisper (Local)",
                            ggml_path=ggml)
        except Exception as exc:
            self._status(f"Transcriber unavailable: {exc}")
            self._sync_rec_buttons()
            return
        self._stt = stt
        self._pending_peak = peak
        try:
            stt.signals.single_result.connect(self._on_sample_text)
            stt.signals.error.connect(self._on_sample_stt_error)
        except Exception:
            pass
        self._status("Heard you - checking the words…")
        self._sync_rec_buttons()
        try:
            stt.start()
        except Exception as exc:
            self._teardown_stt()
            self._status(f"Couldn't transcribe: {exc}")
            self._sync_rec_buttons()

    def _on_sample_text(self, engine: str, text: str) -> None:
        self._teardown_stt()
        if self._closing:
            return
        heard = str(text or "").strip()
        if matches_wake_phrase(heard, [self._phrase]):
            self._accept_sample(self._pending_peak, normalize(heard))
        else:
            shown = heard if heard else "(nothing)"
            self._status(f"I heard “{shown}” - no “{self._phrase}” in "
                         "there. Same phrase, a touch slower.")
            self._sync_rec_buttons()
        self._pending_peak = 0.0

    def _on_sample_stt_error(self, msg: str) -> None:
        self._teardown_stt()
        if self._closing:
            return
        m = str(msg or "")
        if ("pywhispercpp" in m or "sounddevice" in m or "Missing" in m):
            self._status("I can't transcribe here: the local ggml voice "
                         "model isn't set (Settings → Voice Input). Set the "
                         "model path, then come back.")
        else:
            self._status(f"Couldn't make out that one ({m}) - press Start "
                         "and try again.")
        self._sync_rec_buttons()

    def _accept_sample(self, peak: float, norm_text: str) -> None:
        self._peaks.append(float(peak))
        try:
            base_len = len(normalize(self._phrase))
            if (norm_text and norm_text not in self._variants
                    and len(norm_text) <= base_len + 6):
                self._variants.append(norm_text)
        except Exception:
            pass
        n = len(self._peaks)
        try:
            self.lbl_count.setText(
                f"Sample {min(n + 1, _WIZ_SAMPLES)} of {_WIZ_SAMPLES}")
            self.lbl_dots.setText("●" * n + "○" * (_WIZ_SAMPLES - n))
        except RuntimeError:
            pass
        if n >= _WIZ_SAMPLES:
            self._status("All 10 locked in - taking you to the live test…")
            self._sync_rec_buttons()
            QTimer.singleShot(900, self._maybe_advance_to_test)
        else:
            self._status(f"✅ Sample {n} of {_WIZ_SAMPLES} kept. "
                         "Press Start for the next one.")
            self._sync_rec_buttons()

    def _maybe_advance_to_test(self) -> None:
        if self._closing or self.stack.currentIndex() != 1:
            return
        if len(self._peaks) >= _WIZ_SAMPLES:
            self._goto(2)

    def _stop_enrollment(self) -> None:
        self._stop_safety()
        self._teardown_rec()
        self._teardown_stt()
        self._recording = False

    # ── live self-test ───────────────────────────────────────────────
    def _candidate_threshold(self) -> float:
        if not self._peaks:
            try:
                return float(self.settings.get("wake_threshold", 0.012))
            except (TypeError, ValueError):
                return 0.012
        # Threshold sits just under the *quietest* sample: loud samples are
        # easy, the soft one is where false negatives come from.
        return max(0.006, min(0.045, min(self._peaks) * 0.55))

    def _start_test(self) -> None:
        self._stop_test()
        if self._closing:
            return
        test_settings = dict(self.settings)
        test_settings["wake_threshold"] = self._candidate_threshold()
        test_settings["live_wake_phrase"] = self._phrase
        test_settings["wake_phrase_variants"] = list(self._variants)
        try:
            lst = WakeListener(self, settings=test_settings)
        except Exception as exc:
            self._test_label(f"Couldn't start the listener: {exc}")
            return
        try:
            lst.woken.connect(self._on_test_woke)
            lst.heard.connect(self._on_test_heard)
            lst.error.connect(self._on_test_error)
        except Exception:
            pass
        self._test = lst
        self._test_ok = False
        self._learn_candidate = ""
        try:
            self.btn_learn.setVisible(False)
        except RuntimeError:
            pass
        try:
            if not lst.start():
                self._test_label("Microphone wouldn't open - check "
                                 "Settings → Audio, then go Back and return.")
                self._test = None
                return
        except Exception as exc:
            self._test_label(f"Microphone wouldn't open: {exc}")
            self._test = None
            return
        self._test_label(f"Listening… say “{self._phrase}”.")
        try:
            self.lbl_heard.setText("…")
        except RuntimeError:
            pass

    def _stop_test(self) -> None:
        lst = self._test
        self._test = None
        if lst is None:
            return
        try:
            lst.stop()
        except Exception:
            pass

    def _test_label(self, msg: str) -> None:
        try:
            self.lbl_test.setText(msg)
        except RuntimeError:
            pass

    def _on_test_heard(self, text: str) -> None:
        t = str(text or "").strip()
        if not t:
            return
        try:
            self.lbl_heard.setText(f"I heard: “{t}”")
        except RuntimeError:
            return
        nt = normalize(t)
        try:
            base_len = len(normalize(self._phrase))
        except Exception:
            base_len = 7
        if (nt and nt not in self._variants and nt != normalize(self._phrase)
                and len(nt) <= base_len + 6):
            self._learn_candidate = nt
            try:
                self.btn_learn.setText(f"🔖 “{t}” is how I say it - learn it")
                self.btn_learn.setVisible(True)
            except RuntimeError:
                pass
        else:
            try:
                self.btn_learn.setVisible(False)
            except RuntimeError:
                pass
        self._test_label(f"Not a match - say “{self._phrase}”.")

    def _on_learn(self) -> None:
        if self._learn_candidate and \
                self._learn_candidate not in self._variants:
            self._variants.append(self._learn_candidate)
        self._learn_candidate = ""
        try:
            self.btn_learn.setVisible(False)
        except RuntimeError:
            pass
        self._test_label(f"Learned it - say “{self._phrase}” again.")
        # Re-listen with the new variant so the retry proves it.
        self._start_test()

    def _on_test_woke(self, phrase: str) -> None:
        self._test_ok = True
        self._stop_test()
        try:
            self.lbl_heard.setText(f"Matched: “{phrase}”")
        except RuntimeError:
            pass
        self._test_label("✅ She heard you - that's exactly what the "
                         "app does.")
        try:
            self.btn_learn.setVisible(False)
            self.btn_go.setText("✅ Done - turn Hey Cel on")
        except RuntimeError:
            pass
        try:
            from ...services.sound_engine import play_animalese_chirp
            play_animalese_chirp("c", True, "Classic AC")
        except Exception:
            pass

    def _on_test_error(self, msg: str) -> None:
        # The listener respawns itself - this is a hiccup, not a death.
        self._test_label(f"Listener hiccup: {msg} - still listening…")

    # ── finish ─────────────────────────────────────────────────────
    def _finish(self) -> None:
        thr = self._candidate_threshold()
        self.settings["live_wake_phrase"] = self._phrase
        self.settings["wake_threshold"] = round(thr, 4)
        self.settings["wake_calibration_done"] = True
        try:
            base = normalize(self._phrase)
            base_nospace = base.replace(" ", "")
        except Exception:
            base, base_nospace = "hey cel", "heycel"
        seen = []
        try:
            for v in self._variants:
                nv = normalize(v)
                if nv and nv != base and nv.replace(" ", "") != base_nospace \
                        and nv not in seen:
                    seen.append(nv)
        except Exception:
            pass
        self.settings["wake_phrase_variants"] = seen
        self.accept()

    # ── teardown ─────────────────────────────────────────────────────
    def _stop_safety(self) -> None:
        t = self._safety
        self._safety = None
        if t is not None:
            try:
                t.stop()
            except Exception:
                pass

    def _teardown_rec(self, wait: bool = False) -> None:
        rec = self._rec
        self._rec = None
        self._recording = False
        if rec is None:
            return
        for sig, slot in ((rec.signals.level, self._on_level),
                          (rec.signals.finished, self._on_sample),
                          (rec.signals.error, self._on_rec_error)):
            try:
                sig.disconnect(slot)
            except (RuntimeError, TypeError):
                pass
        try:
            if rec.is_recording:
                rec.stop()
        except Exception:
            pass
        if wait:
            try:
                if rec.isRunning():
                    rec.wait(2000)
            except Exception:
                pass

    def _teardown_stt(self, wait: bool = False) -> None:
        stt = self._stt
        self._stt = None
        if stt is None:
            return
        for sig, slot in ((stt.signals.single_result, self._on_sample_text),
                          (stt.signals.error, self._on_sample_stt_error)):
            try:
                sig.disconnect(slot)
            except (RuntimeError, TypeError):
                pass
        if wait:
            try:
                if stt.isRunning():
                    stt.wait(2000)
            except Exception:
                pass

    def done(self, r: int) -> None:  # noqa: N802 - Qt naming
        self._closing = True
        self._stop_safety()
        self._stop_test()
        self._teardown_rec(wait=True)
        self._teardown_stt(wait=True)
        super().done(r)

    def closeEvent(self, event) -> None:  # noqa: N802 - Qt naming
        self._closing = True
        self._stop_safety()
        self._stop_test()
        self._teardown_rec(wait=True)
        self._teardown_stt(wait=True)
        super().closeEvent(event)

```

---

## `cellium/ui/live/call_transition.py`

```python
"""Call transition - the curtain that closes when you start a Live call.

Clicking **Live** used to snap the GUI away instantly, which felt like a window
disappearing rather than a call connecting. This paints a black curtain over the
whole window with a glowing ring that expands from the centre, holds while the
host proves the model is actually reachable, and then lifts to reveal Live Mode
underneath.

Three phases, all purely visual and interrupt-free:

* :meth:`CallTransition.play_in` - curtain closes (``covered`` fires at full
  opacity, which is when the host starts its connectivity check *behind* it).
* :meth:`CallTransition.fail` - the ring turns red and a floating error bubble
  explains why; 5 s (or ✕) later the curtain lifts back to chat without ever
  entering the call, and ``dismissed`` fires so the host can restore the wake
  listener and toast the reason.
* :meth:`CallTransition.play_out` - curtain lifts, revealing Cel (or chat).

The widget is parented to the host window and covers its full geometry, so it
also swallows clicks while it is up - no stray keystrokes reach the chat input
during the animation.
"""

from __future__ import annotations

import math
from typing import Callable, Optional

from PySide6.QtCore import (
    QEasingCurve, QPropertyAnimation, Qt, QTimer, Property, Signal,
)
from PySide6.QtGui import QBrush, QColor, QFont, QPainter, QPen, QRadialGradient
from PySide6.QtWidgets import (
    QFrame, QHBoxLayout, QLabel, QPushButton, QVBoxLayout, QWidget,
)

#: Ink black with a hint of Cel's purple, not pure #000.
_BACKDROP = QColor(4, 2, 14)
_RING = QColor(192, 132, 252)
_RING_SOFT = QColor(147, 51, 234)
#: Failure palette - the same geometry, dialled to alarm red.
_RING_FAIL = QColor(248, 113, 113)
_RING_FAIL_SOFT = QColor(190, 40, 60)

#: How long the red state + error bubble stay up before lifting by itself.
_FAIL_HOLD_MS = 5000


class CallTransition(QWidget):
    """Full-window curtain used for entering and leaving Live Mode."""

    covered = Signal()
    #: A failed connect finished lifting - the host is back in the chat.
    dismissed = Signal()

    def __init__(self, parent: Optional[QWidget] = None):
        super().__init__(parent)
        self.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents, False)
        self.setFocusPolicy(Qt.FocusPolicy.NoFocus)
        self._progress = 0.0
        self._pulse = 0.0
        self._caption = "Connecting to Cel…"
        self._on_covered: Optional[Callable[[], None]] = None
        self._closing = False
        #: True once fail() flipped the ring red (until fully lifted).
        self._failed = False
        #: True while the host owns the caption (connect-check cycler).
        self._hold_caption = False
        self._fail_done_pending = False
        self._err: Optional[QFrame] = None

        self._anim = QPropertyAnimation(self, b"progress", self)
        self._anim.setDuration(520)
        self._anim.setStartValue(0.0)
        self._anim.setEndValue(1.0)
        self._anim.setEasingCurve(QEasingCurve.Type.InOutCubic)
        self._anim.valueChanged.connect(self._on_value)
        self._anim.finished.connect(self._on_finished)

        self._pulse_timer = QTimer(self)
        self._pulse_timer.setInterval(33)
        self._pulse_timer.timeout.connect(self._on_pulse)

        self._fail_timer = QTimer(self)
        self._fail_timer.setSingleShot(True)
        self._fail_timer.setInterval(_FAIL_HOLD_MS)
        self._fail_timer.timeout.connect(self.dismiss)

    # ── animated property ─────────────────────────────────────────────────
    def _get_progress(self) -> float:
        return self._progress

    def _set_progress(self, value: float) -> None:
        self._progress = float(value)
        self.update()

    progress = Property(float, _get_progress, _set_progress)

    # ── lifecycle ─────────────────────────────────────────────────────────
    def play_in(self, on_covered: Optional[Callable[[], None]] = None) -> None:
        """Close the curtain, then call ``on_covered`` at full opacity."""
        self._on_covered = on_covered
        self._closing = True
        self._failed = False
        self._hold_caption = False
        self._fail_done_pending = False
        self._fail_timer.stop()
        self._hide_error()
        self._caption = "Connecting to Cel…"
        self.setGeometry(self.parentWidget().rect())
        self.show()
        self.raise_()
        self._pulse_timer.start()
        self._anim.stop()
        self._anim.setDuration(520)
        self._anim.setStartValue(self._progress)
        self._anim.setEndValue(1.0)
        self._anim.start()

    def play_out(self, on_done: Optional[Callable[[], None]] = None) -> None:
        """Lift the curtain to reveal whatever is underneath."""
        self._closing = False
        self._on_covered = on_done
        if not self._failed:
            self._caption = "Connected"
        self._fail_timer.stop()
        self._pulse_timer.start()
        self._anim.stop()
        self._anim.setDuration(460)
        self._anim.setStartValue(self._progress)
        self._anim.setEndValue(0.0)
        self._anim.start()

    def set_caption(self, text: str) -> None:
        """Let the host own the caption while the ring keeps breathing."""
        self._caption = str(text or "")
        self._hold_caption = True
        self.update()

    def fail(self, message: str) -> None:
        """Flip the ring red and float the reason for 5 s (✕ dismisses sooner).

        The curtain stays fully closed - the chat behind it was never hidden,
        so lifting after the hold drops the user right back into it.
        """
        self._failed = True
        self._hold_caption = True
        self._caption = "Couldn’t connect"
        self._show_error(str(message))
        self._pulse_timer.start()
        self._fail_timer.stop()
        self._fail_timer.start()
        self.update()

    def dismiss(self) -> None:
        """Leave the red state: lift the curtain, then emit ``dismissed``."""
        if not self._failed:
            return
        self._fail_timer.stop()
        self._fail_done_pending = True
        self.play_out()

    def _on_value(self, value: float) -> None:
        # Lift the caption in on the way out so it reads while still visible.
        self.update()

    def _on_pulse(self) -> None:
        self._pulse = (self._pulse + 0.055) % 1.0
        if self.isVisible():
            self.update()

    def _on_finished(self) -> None:
        cb, self._on_covered = self._on_covered, None
        if self._closing and self._progress >= 0.999:
            # Host may be holding the caption for its connect-check cycler  - 
            # do not stomp "Ringing…" with a premature "Connected".
            if not self._hold_caption:
                self._caption = "Connected"
            self.update()
            self.covered.emit()
            if cb is not None:
                # Must NOT restart an animation from inside its own finished
                # handler - Qt drops the start() and the curtain sticks fully
                # black for seconds. Defer to the next event loop tick.
                QTimer.singleShot(0, cb)
            return
        self._pulse_timer.stop()
        self.hide()
        if self._fail_done_pending:
            self._fail_done_pending = False
            self._failed = False
            self._hide_error()
            self.dismissed.emit()
        if cb is not None:
            cb()

    # ── error bubble ──────────────────────────────────────────────────────
    def _show_error(self, message: str) -> None:
        if self._err is None:
            fr = QFrame(self)
            fr.setStyleSheet(
                "QFrame{background: rgba(127, 29, 29, 0.6);"
                "border: 1.5px solid #F87171; border-radius: 14px;}"
                "QLabel{color: #FEE2E2; background: transparent;"
                " border: none; font-size: 13px; font-weight: 600;}"
                "QPushButton{background: rgba(248, 113, 113, 0.3);"
                " color: #FFF1F2; border: none; border-radius: 12px;"
                " padding: 5px 14px; font-weight: bold; font-size: 12px;}"
                "QPushButton:hover{background: #EF4444;}")
            lay = QVBoxLayout(fr)
            lay.setContentsMargins(18, 14, 18, 14)
            lay.setSpacing(8)
            lbl = QLabel(message)
            lbl.setWordWrap(True)
            lay.addWidget(lbl)
            row = QHBoxLayout()
            row.addStretch(1)
            x = QPushButton("✕  Back to chat")
            x.setCursor(Qt.CursorShape.PointingHandCursor)
            x.clicked.connect(self.dismiss)
            row.addWidget(x)
            lay.addLayout(row)
            self._err = fr
            self._err_lbl = lbl
        else:
            try:
                self._err_lbl.setText(message)
            except RuntimeError:
                return
        avail = max(280, self.width() - 80)
        self._err.setFixedWidth(min(520, avail))
        self._err.adjustSize()
        w, h = self._err.width(), self._err.height()
        x = max(8, (self.width() - w) // 2)
        y = int(self.height() * 0.5 + 130)
        y = max(8, min(self.height() - h - 16, y))
        self._err.setGeometry(x, y, w, h)
        self._err.show()
        self._err.raise_()

    def _hide_error(self) -> None:
        if self._err is not None:
            try:
                self._err.hide()
            except RuntimeError:
                self._err = None

    # ── paint ─────────────────────────────────────────────────────────────
    def paintEvent(self, event) -> None:  # noqa: N802 - Qt naming
        p = max(0.0, min(1.0, self._progress))
        ring = _RING_FAIL if self._failed else _RING
        soft = _RING_FAIL_SOFT if self._failed else _RING_SOFT
        painter = QPainter(self)
        painter.setRenderHint(QPainter.RenderHint.Antialiasing, True)

        # Curtain. Ease the alpha a touch slower than the ring so the ring
        # appears to lead the wipe.
        alpha = int(255 * min(1.0, p * 1.15))
        painter.fillRect(self.rect(), QColor(_BACKDROP.red(), _BACKDROP.green(),
                                             _BACKDROP.blue(), alpha))

        if p <= 0.001:
            painter.end()
            return

        cx, cy = self.width() / 2.0, self.height() / 2.0
        max_r = math.hypot(self.width(), self.height()) / 2.0

        # Expanding glow disc.
        r = max_r * p
        glow = QRadialGradient(cx, cy, max(1.0, r))
        glow.setColorAt(0.0, QColor(soft.red(), soft.green(), soft.blue(), 0))
        glow.setColorAt(0.82, QColor(soft.red(), soft.green(), soft.blue(),
                                     int(70 * p)))
        glow.setColorAt(1.0, QColor(ring.red(), ring.green(), ring.blue(),
                                    int(190 * p)))
        painter.setPen(QPen(Qt.PenStyle.NoPen))
        painter.setBrush(QBrush(glow))
        painter.drawEllipse(int(cx - r), int(cy - r), int(r * 2), int(r * 2))

        # Breathing ring while "connecting" - the call is alive, not frozen.
        breathe = 0.5 + 0.5 * math.sin(self._pulse * math.tau)
        ring_r = max(24.0, min(96.0, self.width() * 0.075)) * (1.0 + 0.06 * breathe)
        pen = QPen(ring, max(2.0, 3.0 * p))
        pen.setCapStyle(Qt.PenCapStyle.RoundCap)
        painter.setPen(pen)
        painter.setBrush(Qt.BrushStyle.NoBrush)
        painter.drawEllipse(int(cx - ring_r), int(cy - ring_r),
                            int(ring_r * 2), int(ring_r * 2))

        # Three orbiting dots, like a dialling tone made visual.
        for i in range(3):
            ang = (self._pulse * math.tau) + (i * math.tau / 3.0)
            dx = math.cos(ang) * ring_r * 0.62
            dy = math.sin(ang) * ring_r * 0.62
            dot = 5.0 * p + 2.0
            painter.setPen(QPen(Qt.PenStyle.NoPen))
            painter.setBrush(QBrush(QColor(ring.red(), ring.green(),
                                           ring.blue(), int(230 * p))))
            painter.drawEllipse(int(cx + dx - dot), int(cy + dy - dot),
                                int(dot * 2), int(dot * 2))

        # Outward particle streaks - they fly out as the curtain closes, so the
        # wipe feels like the call pulling you in rather than a sheet sliding.
        if p < 0.995:
            for i in range(28):
                seed = (i * 2654435761) % 1000 / 1000.0
                ang = seed * math.tau + self._pulse * 0.6
                dist = max_r * (0.25 + 0.85 * ((seed + p) % 1.0))
                px = cx + math.cos(ang) * dist
                py = cy + math.sin(ang) * dist
                fade = int(200 * p * (1.0 - ((seed + p) % 1.0)))
                if fade <= 4:
                    continue
                streak = max(2.0, 26.0 * p)
                painter.setPen(Qt.PenStyle.NoPen)
                painter.setBrush(QBrush(QColor(ring.red(), ring.green(),
                                               ring.blue(), fade)))
                painter.drawEllipse(int(px - 1.5), int(py - 1.5), 3, 3)
                painter.setPen(QPen(QColor(ring.red(), ring.green(),
                                           ring.blue(), int(fade * 0.45)),
                                    max(1.0, 2.0 * p)))
                painter.drawLine(int(px), int(py),
                                 int(px - math.cos(ang) * streak),
                                 int(py - math.sin(ang) * streak))

        # Radar sweep - a rotating wedge, like a dial trying to lock on.
        sweep = self._pulse * math.tau
        painter.setPen(Qt.PenStyle.NoPen)
        for k in range(5):
            f = k / 5.0
            a2 = sweep - f * 0.9
            rr = ring_r * (1.35 + 0.5 * f)
            painter.setBrush(QBrush(QColor(ring.red(), ring.green(),
                                           ring.blue(),
                                           int(70 * p * (1.0 - f)))))
            px = cx + math.cos(a2) * rr
            py = cy + math.sin(a2) * rr
            d = max(2.0, 9.0 * p * (1.0 - f * 0.6))
            painter.drawEllipse(int(px - d), int(py - d), int(d * 2), int(d * 2))

        # Caption.
        if p > 0.35:
            font = QFont(self.font())
            font.setPointSize(13)
            font.setBold(True)
            painter.setFont(font)
            cap_a = int(255 * (p - 0.35) / 0.65)
            cap_color = QColor(254, 205, 220, cap_a) if self._failed \
                else QColor(233, 213, 255, cap_a)
            painter.setPen(QPen(cap_color))
            text = self._caption
            painter.drawText(self.rect().adjusted(0, int(ring_r * 1.9), 0, 0),
                             Qt.AlignmentFlag.AlignHCenter
                             | Qt.AlignmentFlag.AlignTop, text)

        painter.end()

```

---

## `cellium/ui/live/controls.py`

```python
"""Circular control bar for Live Mode - model, agent, STT engine, voice, history.

Rectangular buttons down the side of a full-screen call UI look like a settings
dialog that crashed into a phone call. These are round, glassy and quiet: an
icon in the middle, a whisper-quiet caption underneath, and a popup of choices
that only exists while you are actually choosing.

The circles *feel* alive: they idle-bob on a shared sine (staggered phase per
circle), lift when a menu opens, and the model circle's state dot pulses green
whenever Cel is thinking. The 🎙 engine circle swaps the input engine
(offline whisper ↔ online APIs) for the very next utterance.

Selection is kept deliberately **separate from chat**: a call is its own
context. Picking "Hyper Kawaii" for the call writes ``live_voice`` and leaves
``voice_host`` / ``ac_voice_variant`` (what chat and the desktop pet use) alone,
so the two never fight.
"""

from __future__ import annotations

import math
from typing import Dict, List, Optional

from PySide6.QtCore import QEvent, QObject, QPoint, Qt, QSize, QTimer, Signal
from PySide6.QtGui import QAction, QActionGroup, QColor, QIcon, QPainter, QPen
from PySide6.QtWidgets import (
    QGridLayout, QHBoxLayout, QLabel, QMenu, QToolButton, QVBoxLayout, QWidget,
)

from ...core.config import ASSETS_DIR, CEL_VOICE_VARIANTS

#: Cel's own voices, offered alongside the real TTS hosts.
CEL_VOICE_CHOICES: List[str] = list(CEL_VOICE_VARIANTS.keys())

#: Actual speech hosts.
TTS_HOST_CHOICES: List[str] = ["Kokoro (Offline)", "Edge TTS (Online)"]

#: Everything the voice button can offer.
VOICE_CHOICES: List[str] = TTS_HOST_CHOICES + CEL_VOICE_CHOICES

#: Input engines for the 🎙 circle - offline first (no key, no quota), then
#: the online APIs. Names must match ``STTWorker``'s engine branches and the
#: settings dialog's combo so one key drives both.
STT_ENGINE_OFFLINE = "ggml Whisper (Local)"
STT_ENGINE_CHOICES: List[str] = [
    "ggml Whisper (Local)",
    "Groq Whisper (Fastest)",
    "Google Speech (Free)",
    "Hugging Face Whisper",
    "OpenAI Whisper",
]

_MENU_QSS = """
QMenu {
    background: rgba(14, 8, 30, 0.96);
    border: 1px solid rgba(192, 132, 252, 0.45);
    border-radius: 14px;
    padding: 8px;
}
QMenu::item {
    padding: 8px 16px;
    border-radius: 10px;
    color: #E9D5FF;
    font-size: 13px;
}
QMenu::item:selected {
    background: rgba(147, 51, 234, 0.55);
    color: #FFFFFF;
}
QMenu::separator {
    height: 1px;
    background: rgba(192, 132, 252, 0.25);
    margin: 6px 10px;
}
"""

_BTN_QSS = """
QToolButton {
    background: rgba(255, 255, 255, 0.07);
    border: 1.5px solid rgba(192, 132, 252, 0.45);
    border-radius: 27px;
}
QToolButton:hover {
    background: rgba(147, 51, 234, 0.45);
    border-color: #E879F9;
}
QToolButton:pressed {
    background: rgba(147, 51, 234, 0.7);
}
QToolButton::menu-indicator { image: none; }
"""


class _Dot(QWidget):
    """The little state dot under a control - solid when on, softly *pulsing*
    when the state is live (Cel thinking), pinned to a colour when the state is
    a warning (a red 🎙 dot means the selected engine cannot hear you at all)."""

    def __init__(self, parent=None):
        super().__init__(parent)
        self.setFixedSize(6, 6)
        self._on = False
        self._pulse = False
        self._color = None
        self._ph = 0.0
        self._timer = QTimer(self)
        self._timer.setInterval(90)
        self._timer.timeout.connect(self._pulse_tick)

    def set_on(self, on: bool) -> None:
        self._on = bool(on)
        self._sync()
        self.update()

    def set_pulse(self, on: bool) -> None:
        """Breathe the green while the state behind the dot is active."""
        self._pulse = bool(on)
        self._sync()
        self.update()

    def set_color(self, color) -> None:
        """Pin the dot to an explicit colour (``None`` returns to green/dim)."""
        self._color = QColor(color) if color is not None else None
        self.update()

    def _sync(self) -> None:
        if self._on and self._pulse:
            if not self._timer.isActive():
                self._timer.start()
        else:
            self._timer.stop()
            self._ph = 0.0

    def _pulse_tick(self) -> None:
        self._ph = (self._ph + 0.55) % math.tau
        self.update()

    def paintEvent(self, event) -> None:  # noqa: N802 - Qt naming
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        p.setPen(QPen(Qt.PenStyle.NoPen))
        if self._color is not None:
            p.setBrush(QColor(self._color))
        elif self._on:
            if self._pulse:
                a = int(115 + 140 * (0.5 + 0.5 * math.sin(self._ph)))
                p.setBrush(QColor(110, 231, 183, max(60, min(255, a))))
            else:
                p.setBrush(QColor("#6EE7B7"))
        else:
            p.setBrush(QColor(120, 100, 160, 160))
        p.drawEllipse(0, 0, 6, 6)
        p.end()


class CircularChoice(QWidget):
    """One round icon button + caption + state dot."""

    changed = Signal(str)

    def __init__(self, icon_name: str, caption: str, parent=None,
                 diameter: int = 54, cycle: bool = False):
        super().__init__(parent)
        self._diameter = diameter
        # Tap-to-cycle mode (model circle): one clean click steps to the next
        # choice; press-and-hold still opens the full menu.
        self._cycle_mode = bool(cycle)
        self._options: List[str] = []
        self._current: Optional[str] = None
        #: One choice at a time. Without this the STT menu happily showed two
        #: ticks at once (Groq *and* Google) while only one was ever used  - 
        #: ``QAction.setCheckable`` alone is a multi-select checkbox.
        self._group = QActionGroup(self)
        self._group.setExclusive(True)
        # Idle-bob / click-pop state - driven by LiveControlBar's shared timer.
        self._bob_base: Optional[tuple] = None
        self._bob_phase = 0.0
        self._pop = 0.0
        col = QVBoxLayout(self)
        col.setContentsMargins(0, 0, 0, 0)
        col.setSpacing(5)
        col.setAlignment(Qt.AlignmentFlag.AlignHCenter)

        self.button = QToolButton(self)
        self.button.setIcon(QIcon(str(ASSETS_DIR / "icons" / f"{icon_name}.svg")))
        self.button.setIconSize(QSize(22, 22))
        self.button.setFixedSize(diameter, diameter)
        if self._cycle_mode:
            # DelayedPopup: a clean click cycles; only a press-and-hold
            # (or the hover popup on the voice circle) opens the menu.
            self.button.setPopupMode(
                QToolButton.ToolButtonPopupMode.DelayedPopup)
            self.button.clicked.connect(self._cycle_next)
        else:
            self.button.setPopupMode(
                QToolButton.ToolButtonPopupMode.InstantPopup)
        self.button.setStyleSheet(_BTN_QSS)
        self.button.setCursor(Qt.CursorShape.PointingHandCursor)
        self.menu = QMenu(self.button)
        # Without setMenu the popup modes have nothing to show - the menus
        # were built, styled and tested but never actually opened on click.
        self.button.setMenu(self.menu)
        self.menu.setStyleSheet(_MENU_QSS)
        # Opening a menu is a *choice* - lift the circle for a beat.
        self.menu.aboutToShow.connect(self._pop_now)

        self.caption = QLabel(caption, self)
        self.caption.setAlignment(Qt.AlignmentFlag.AlignCenter)
        self.caption.setFixedWidth(96)
        # Model ids are long ("...er-2-preview"); elide rather than spill.
        self.caption.setTextInteractionFlags(Qt.TextInteractionFlag.NoTextInteraction)
        self.caption.setStyleSheet(
            "color: rgba(233,213,255,0.62); font-size: 10px; background: transparent;")

        self.dot = _Dot(self)
        holder = QWidget(self)
        hl = QHBoxLayout(holder)
        # Headroom for the bob/pop animation - flush against the holder, the
        # 54px button lost its bottom edge every time the sine dipped down.
        hl.setContentsMargins(0, 7, 0, 7)
        hl.addStretch(1)
        hl.addWidget(self.button)
        hl.addStretch(1)

        col.addWidget(holder)
        col.addWidget(self.caption, 0, Qt.AlignmentFlag.AlignHCenter)
        col.addWidget(self.dot, 0, Qt.AlignmentFlag.AlignHCenter)

    def _pop_now(self) -> None:
        self._pop = 1.0

    # ── population ────────────────────────────────────────────────────────
    def set_options(self, options: List[str], current: Optional[str],
                    separator_after: Optional[int] = None) -> None:
        self._options = [str(o) for o in options]
        self._current = str(current) if current is not None else None
        self.set_caption(current or " - ")
        self.menu.clear()
        for i, opt in enumerate(options):
            if separator_after is not None and i == separator_after:
                self.menu.addSeparator()
            act = QAction(opt, self.menu)
            act.setCheckable(True)
            act.setChecked(opt == current)
            self._group.addAction(act)
            act.triggered.connect(
                lambda _checked=False, o=opt: self._pick(o))
            self.menu.addAction(act)
    def set_hierarchical_options(self, hierarchy: dict, current: Optional[str]) -> None:
        """Create structured hierarchical submenus with exclusive radio state."""
        self._current = str(current) if current is not None else None
        self._options = []
        self.menu.clear()
        matched_label = None
        for cat, items in hierarchy.items():
            sub = self.menu.addMenu(cat)
            sub.setStyleSheet("""
                QMenu {
                    background: rgba(18, 12, 32, 0.96);
                    border: 1.5px solid #A855F7;
                    border-radius: 10px;
                    color: #F0E6FF;
                    padding: 6px;
                }
                QMenu::item:selected {
                    background: rgba(147, 51, 234, 0.45);
                    color: #FFFFFF;
                }
            """)
            for item in items:
                self._options.append(str(item))
                act = QAction(item, sub)
                act.setCheckable(True)
                is_match = (item == current)
                act.setChecked(is_match)
                if is_match:
                    matched_label = item
                self._group.addAction(act)
                act.triggered.connect(lambda _c=False, o=item: self._pick(o))
                sub.addAction(act)
        shown = matched_label or current or " - "
        if " • " in str(shown):
            shown = str(shown).split(" • ", 1)[0].strip()
        self.set_caption(shown)

    def _pick(self, opt: str) -> None:
        """One selection path for menu picks *and* tap-cycles: caption,
        stored current and signal always move together."""
        self._current = str(opt)
        try:
            for act in self._group.actions():
                act.setChecked(act.text() == str(opt))
        except RuntimeError:
            pass
        shown = str(opt)
        if " • " in shown:
            shown = shown.split(" • ", 1)[0].strip()
        self.set_caption(shown)
        self.changed.emit(str(opt))

    def _cycle_next(self) -> None:
        """Tap-to-cycle (item 11): one click steps to the next option."""
        if not self._options:
            return
        try:
            i = self._options.index(self._current)
        except ValueError:
            i = -1
        self._pick(self._options[(i + 1) % len(self._options)])
        self._pop = 1.0

    def set_caption(self, text: str) -> None:
        shown = str(text or " - ")
        metrics = self.caption.fontMetrics()
        self.caption.setText(metrics.elidedText(shown, Qt.TextElideMode.ElideRight, 92))

    def set_toggle(self, on: bool) -> None:
        self.dot.set_on(on)


class RoundActionButton(QWidget):
    """A round icon button that *does* something (no menu) - the 🕘 history."""

    clicked = Signal()

    def __init__(self, icon_name: str, caption: str, parent=None,
                 diameter: int = 54):
        super().__init__(parent)
        self._bob_base: Optional[tuple] = None
        self._bob_phase = 0.0
        self._pop = 0.0
        col = QVBoxLayout(self)
        col.setContentsMargins(0, 0, 0, 0)
        col.setSpacing(5)
        col.setAlignment(Qt.AlignmentFlag.AlignHCenter)

        self.button = QToolButton(self)
        icon_path = ASSETS_DIR / "icons" / f"{icon_name}.svg"
        if icon_path.exists():
            self.button.setIcon(QIcon(str(icon_path)))
            self.button.setIconSize(QSize(22, 22))
        else:
            self.button.setText(icon_name)
        self.button.setFixedSize(diameter, diameter)
        self.button.setStyleSheet(_BTN_QSS)
        self.button.setCursor(Qt.CursorShape.PointingHandCursor)
        self.button.clicked.connect(self.clicked.emit)

        self.caption = QLabel(caption, self)
        self.caption.setAlignment(Qt.AlignmentFlag.AlignCenter)
        self.caption.setFixedWidth(96)
        self.caption.setStyleSheet(
            "color: rgba(233,213,255,0.62); font-size: 10px; background: transparent;")

        self.dot = _Dot(self)
        holder = QWidget(self)
        hl = QHBoxLayout(holder)
        # Headroom for the bob/pop animation - flush against the holder, the
        # 54px button lost its bottom edge every time the sine dipped down.
        hl.setContentsMargins(0, 7, 0, 7)
        hl.addStretch(1)
        hl.addWidget(self.button)
        hl.addStretch(1)

        col.addWidget(holder)
        col.addWidget(self.caption, 0, Qt.AlignmentFlag.AlignHCenter)
        col.addWidget(self.dot, 0, Qt.AlignmentFlag.AlignHCenter)

    def set_toggle(self, on: bool) -> None:
        self.dot.set_on(on)

    def is_toggled(self) -> bool:
        return self.dot._on

    def set_caption(self, text: str) -> None:
        self.caption.setText(text)


class _HoverPopup(QObject):
    """Open a circle's menu on hover instead of click, after a short dwell.

    The dwell is the whole point: a menu that pops the instant the pointer
    crosses the circle turns every pass-by into an accidental modal. Still
    under the cursor ~180 ms later means intent, not traffic - and no menu
    ever opens on top of another one.
    """

    def __init__(self, choice, siblings, delay_ms: int = 180):
        super().__init__(choice)
        self._choice = choice
        self._siblings = siblings          # callable -> list[QMenu]
        self._timer = QTimer(self)
        self._timer.setSingleShot(True)
        self._timer.setInterval(delay_ms)
        self._timer.timeout.connect(self._show)

    def eventFilter(self, obj, ev):  # noqa: N802 - Qt naming
        t = ev.type()
        if t == QEvent.Type.Enter:
            self._timer.start()
        elif t in (QEvent.Type.Leave, QEvent.Type.Hide):
            self._timer.stop()
        return False

    def _show(self) -> None:
        try:
            btn = self._choice.button
            if not (btn.isVisible() and btn.underMouse()):
                return
            menu = getattr(self._choice, "menu", None)
            if menu is None or menu.isVisible():
                return
            for m in self._siblings():
                if m is not None and m.isVisible():
                    return
            # QMenu::popup directly: QToolButton::showMenu() detours through
            # the button's internal timer and its C++ underMouse check, which
            # flaps when the input is synthetic - popup() is the same call
            # Qt ends up making anyway, minus the detour.
            menu.popup(btn.mapToGlobal(QPoint(0, btn.height())))
        except RuntimeError:
            pass


class LiveControlBar(QWidget):
    """The round controls shown during a call - 2-column grid, bottom-left."""

    #: 🎙 circle states - green = hearing you, dim = muted,
    #: red = the selected engine has no key and the call is deaf.
    ENGINE_OK = "ok"
    ENGINE_MUTED = "muted"
    ENGINE_ERROR = "error"

    model_changed = Signal(str)
    agent_toggled = Signal(bool)
    voice_changed = Signal(str)
    engine_changed = Signal(str)
    history_toggled = Signal(bool)
    mute_toggled = Signal(bool)

    def __init__(self, parent=None):
        super().__init__(parent)
        self.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents, False)
        lay = QGridLayout(self)
        lay.setContentsMargins(0, 0, 0, 0)
        lay.setHorizontalSpacing(18)
        lay.setVerticalSpacing(18)

        self.model = CircularChoice("ui_model", "model", self, cycle=True)
        self.agent = CircularChoice("ui_agent", "agent off", self)
        _icons = ASSETS_DIR / "icons"
        _eng_icon = next(
            (n for n in ("ui_mic", "ui_voice", "ui_model")
             if (_icons / f"{n}.svg").exists()), "ui_model")
        self.engine = CircularChoice(_eng_icon, "engine", self)
        self.voice = CircularChoice("ui_voice", "voice", self)
        self.hist = RoundActionButton("ui_history", "History", self)
        self._hist_open = False
        self._muted = False
        self._engine_state = self.ENGINE_OK
        _mic_icon = next(
            (n for n in ("ui_mic_mute", "ui_mic_off", "ui_mic")
             if (_icons / f"{n}.svg").exists()), _eng_icon)
        self.mute = RoundActionButton(_mic_icon, "Mute Mic", self)
        _pet_icon = next(
            (n for n in ("ui_pet", "ui_companion", "ui_avatar")
             if (_icons / f"{n}.svg").exists()), _eng_icon)
        self.pet = RoundActionButton(_pet_icon, "Companion", self)
        self._apply_mute_look()

        self._circles = [
            self.model, self.agent,
            self.engine, self.voice,
            self.hist, self.mute,
            self.pet,
        ]
        for i, w in enumerate(self._circles):
            w._bob_phase = i * 1.15
            row = i // 2
            col = i % 2
            lay.addWidget(w, row, col)

        self.agent.changed.connect(self._on_agent)
        self.model.changed.connect(self.model_changed)
        self.voice.changed.connect(self.voice_changed)
        self.engine.changed.connect(self.engine_changed)
        self.hist.clicked.connect(self._on_history)
        self.mute.clicked.connect(self._on_mute)
        # Voice circle (item 11): hovering opens its choice menu - dwell
        # gated, and never while any sibling menu is already up.
        self._voice_hover = _HoverPopup(
            self.voice, lambda: [getattr(c, "menu", None)
                                 for c in self._circles])
        self.voice.installEventFilter(self._voice_hover)
        self.voice.button.installEventFilter(self._voice_hover)
        # Model circle (item 2): a tap still cycles the favourites, but holding
        # the pointer for 1.11 s opens the full list - the long dwell means
        # "I am choosing", never "I was passing by".
        self._model_hover = _HoverPopup(
            self.model, lambda: [getattr(c, "menu", None)
                                 for c in self._circles],
            delay_ms=1110)
        self.model.installEventFilter(self._model_hover)
        self.model.button.installEventFilter(self._model_hover)

        self._bob_t = 0.0
        self._bob_timer = QTimer(self)
        self._bob_timer.setInterval(40)
        self._bob_timer.timeout.connect(self._bob_tick)

    # ── idle-bob animation ────────────────────────────────────────────────
    def showEvent(self, event) -> None:  # noqa: N802 - Qt naming
        super().showEvent(event)
        for w in self._circles:
            w._bob_base = None
        self._bob_timer.start()

    def hideEvent(self, event) -> None:  # noqa: N802 - Qt naming
        self._bob_timer.stop()
        super().hideEvent(event)

    def resizeEvent(self, event) -> None:  # noqa: N802 - Qt naming
        super().resizeEvent(event)
        # The layout re-placed the buttons - re-capture their rest position.
        for w in self._circles:
            w._bob_base = None

    def _bob_tick(self) -> None:
        self._bob_t += 0.085
        for w in self._circles:
            btn = getattr(w, "button", None)
            if btn is None:
                continue
            try:
                if w._bob_base is None:
                    w._bob_base = (btn.x(), btn.y())
                if w._pop > 0.0:
                    w._pop = max(0.0, w._pop - 0.09)
                lift = round(math.sin(self._bob_t + w._bob_phase) * 2.0
                             - w._pop * 5.0)
                y = w._bob_base[1] + lift
                holder = btn.parentWidget()
                if holder is not None:
                    # Never let a stale base or a big pop push the circle
                    # outside the holder - a clipped circle looks broken.
                    y = max(0, min(y, max(0, holder.height() - btn.height())))
                btn.move(w._bob_base[0], y)
            except RuntimeError:
                continue

    # ── wiring ────────────────────────────────────────────────────────────
    def _apply_mute_look(self) -> None:
        """Caption + icon for the mute circle, in one place.

        Three copies of ``"muted" if muted else "mic"`` is three chances for
        the drawing and the label to disagree.
        """
        self.mute.set_caption("Muted" if self._muted else "Mute Mic")
        icon = "ui_mic_mute" if self._muted else "ui_mic"
        try:
            path = ASSETS_DIR / "icons" / f"{icon}.svg"
            if path.exists():
                self.mute.button.setIcon(QIcon(str(path)))
        except RuntimeError:
            pass
        self.mute.set_toggle(self._muted)

    def _on_agent(self, value: str) -> None:
        on = value.strip().lower() in ("on", "enabled", "true", "yes")
        self.agent.set_toggle(on)
        self.agent.set_caption("Agent on" if on else "Agent off")
        self.agent_toggled.emit(on)

    def _on_history(self) -> None:
        """Toggle the session-history sidebar (state dot mirrors it)."""
        self._hist_open = not self._hist_open
        self.hist.set_toggle(self._hist_open)
        self.hist._pop = 1.0
        self.history_toggled.emit(self._hist_open)

    def _on_mute(self) -> None:
        """Toggle microphone mute state."""
        self._muted = not self._muted
        self._apply_mute_look()
        # Visual feedback: flash the mute icon
        self.mute._pop = 1.0
        self.mute_toggled.emit(self._muted)
        if self._engine_state != self.ENGINE_ERROR:
            self.set_engine_status(
                self.ENGINE_MUTED if self._muted else self.ENGINE_OK)

    def set_muted(self, muted: bool) -> None:
        """External control of mute state (e.g. from controller settings)."""
        self._muted = bool(muted)
        self._apply_mute_look()
        self.mute_toggled.emit(self._muted)
        if self._engine_state != self.ENGINE_ERROR:
            self.set_engine_status(
                self.ENGINE_MUTED if self._muted else self.ENGINE_OK)

    def set_engine_status(self, state: str) -> None:
        """Paint the 🎙 dot: green listening, dim muted, red no-key."""
        state = str(state or self.ENGINE_OK)
        self._engine_state = state
        try:
            if state == self.ENGINE_ERROR:
                self.engine.dot.set_color("#F87171")
                self.engine.dot.set_on(True)
            else:
                self.engine.dot.set_color(None)
                self.engine.dot.set_on(state == self.ENGINE_OK)
        except RuntimeError:
            pass

    def populate(self, models: Dict, current_model: str,
                 agent_on: bool, voice: str,
                 apply_model=None,
                 stt_engine: Optional[str] = None,
                 favorites: Optional[List[str]] = None) -> None:
        """Fill every menu from live app state.

        ``apply_model`` is stashed (not re-connected per call): this ran on
        every call connect, so the old code stacked one more connection each
        time and a single pick fired ``set_active_model`` N times.

        ``favorites`` restricts the model circle to the user's shortlist. It
        matters: with 99+ models loaded, tapping the circle used to step
        through the entire catalogue to reach the one you wanted.
        """
        names = sorted(models.keys()) if isinstance(models, dict) else list(models or [])
        if favorites is not None:
            have = set(models.keys()) if isinstance(models, dict) else set(models or [])
            pool = [str(f) for f in favorites if str(f) in have]
            # Never hand the circle an empty list - a blank caption with an
            # inert tap is worse than one entry.
            names = pool or ([str(current_model)] if current_model else [])
        self._apply_model = apply_model
        if not getattr(self, "_model_wired", False):
            self._model_wired = True
            self.model.changed.connect(self._on_model_pick)
        self.model.set_options(names, current_model)

        self.agent.set_options(["off", "on"],
                               "on" if agent_on else "off")
        self.agent.set_toggle(agent_on)
        self.agent.set_caption("Agent on" if agent_on else "Agent off")

        self.engine.set_options(
            STT_ENGINE_CHOICES,
            stt_engine or STT_ENGINE_OFFLINE,
            separator_after=1)

        # Bug 0: Structured voice submenus
        from cellium.core.utils import KOKORO_VOICES, EDGE_VOICES
        from cellium.core.config import CEL_VOICE_VARIANTS
        voice_hierarchy = {
            "Kokoro (Offline)": [f"{v[0]}" for v in KOKORO_VOICES],
            "Edge TTS (Online)": [f"{v[0]}" for v in EDGE_VOICES],
            "Melody Voices": list(CEL_VOICE_VARIANTS.keys())
        }
        self.voice.set_hierarchical_options(voice_hierarchy, voice)

    def _on_model_pick(self, name: str) -> None:
        fn = getattr(self, "_apply_model", None)
        if callable(fn):
            try:
                fn(name)
            except Exception:
                pass

```

---

## `cellium/ui/live/live_mode.py`

```python
"""CelAS Live Mode - full-screen voice companion shell.

Pressing **Live** beside send clears the entire GUI and leaves nothing but Cel,
full screen, talking. Hanging up restores every panel exactly as it was.

Design notes (see ``CELAS_LIVE_MODE_SPEC.md``):

* The host GUI is **hidden and shown, never rebuilt** - rebuilding loses scroll
  position and re-pays layout cost, which is exactly bug #1 ("switching chats is
  slow"). Visibility of every chrome widget is recorded on entry and restored.
* ``enter``/``exit`` are idempotent and re-entrant, so a double-click cannot
  half-hide the UI.
* No worker thread ever touches a widget. Audio workers only emit signals.
* Audio is optional: with no microphone or no TTS engine the shell still runs,
  so Live Mode is never the thing that breaks the app.
"""

from __future__ import annotations

import math
import random
import re
import time
from enum import Enum
from typing import Callable, Dict, List, Optional

from PySide6.QtCore import QElapsedTimer, QObject, QSize, Qt, QTimer, Signal
from PySide6.QtGui import QColor, QIcon, QPainter, QLinearGradient
from PySide6.QtWidgets import (
    QApplication, QHBoxLayout, QLabel, QLineEdit, QPushButton, QTextEdit,
    QVBoxLayout, QWidget,
)

from ..avatar.library import AvatarLibrary
from ...core.config import ASSETS_DIR, stt_missing_key
from ..avatar.pet import MOODS, CompanionStage
from ..avatar.studio import AvatarStage
from ..avatar.widget import AvatarView
from .talk_animation import TalkEnvelope, talking_expression
from .controls import LiveControlBar

__all__ = ["LiveState", "LiveCaptions", "LiveStage", "LiveModeController",
           "LIVE_RULES", "extract_mood"]

#: Appended to the system prompt for the duration of one live turn. A call is
#: spoken, not read: a wall of markdown read aloud is unusable, and it is why
#: replies used to run long enough that you talked over her.
LIVE_RULES = (
    "\n[LIVE CALL RULES: This is a spoken phone call, not a document. Keep every "
    "reply SHORT and concise - two or three sentences by default. No markdown, "
    "no bullet lists, no headings, no code blocks, no restating the question. "
    "Only write long when the speaker explicitly asks you to explain, expand or "
    "elaborate.]\n"
)

#: Base expressions that must never be used as a live/idle face: they are
#: literally empty, or they depict a crash. This is the trap that made Live
#: Mode look like a blank screen - ``MOODS["idle"]`` fell through to "Blank".
_UNUSABLE = frozenset({
    "blank", "none", "dead", "deadpan", "api crash", "net crash",
    "error 404", "dizzy", "hypnotized",
})

#: Words that mark a face as a *reaction*, never an idle rotation.
_NOT_IDLE = ("scared", "terrified", "fearful", "crying", "sobbing", "doomer",
             "menacing", "yandere", "gremlin", "rage", "angry", "annoyed",
             "disgusted", "flustered", "heavy", "dizzy", "error", "crash",
             "sick", "hypnotized", "relieved")

#: Real base names, most-welcoming first - the face Cel greets you with.
#: Happy / Excited / Laughing rank last *on purpose*: their JSON carries no
#: mouth points at all (eyebrows + eyes + blush only), so on a full-screen
#: call they read as a face with the lower half missing.
_PREFERRED_LIVE_FACES = (
    "Kawaii", "Chibi Joy", "UwU", "Relieved", "Side Eye",
    "Winking", "Sparkle Hype", "Happy", "Excited", "Laughing",
)

#: Kinds that make up a mouth - same set ``variants.py`` uses.
_MOUTH_KINDS = frozenset({"stem", "bottom_bar", "mid_bar"})


def _has_mouth(expr) -> bool:
    """True when the expression actually draws a lower half."""
    if expr is None:
        return False
    try:
        groups = expr.by_kind()
    except Exception:
        return False
    return any(k in _MOUTH_KINDS for k in groups)


class LiveState(str, Enum):
    IDLE = "idle"
    LISTENING = "listening"
    THINKING = "thinking"
    SPEAKING = "speaking"


STATE_LABEL = {
    LiveState.IDLE: "",
    LiveState.LISTENING: "Listening…",
    LiveState.THINKING: "Cel is thinking…",
    LiveState.SPEAKING: "",
}

_EMOJI_MOOD_MAP = {
    "😄": "happy", "😊": "warm", "🥰": "love", "💅": "sassy",
    "😴": "sleepy", "🥺": "pleading", "😤": "proud", "🤔": "thinking",
    "😳": "confused", "😍": "love", "😢": "sad", "😱": "shocked",
    "🔥": "excited", "✨": "playful", "❤️": "love", "💖": "love",
    "💃": "excited", "🎉": "excited", "😏": "playful", "🛠️": "working"
}

_MOOD_LINE = re.compile(
    r"(?i)\b(?:[*_]{1,2})?[ \t]*(?:mood|emotions?)[ \t]*:[ \t]*(?:[*_]{1,2})?[ \t]*([a-zA-Z_,\s\U00010000-\U0010ffff\u2600-\u27bf]+)(?:[.!?\n]|$)"
)


def extract_mood(text: str) -> "tuple[str, Optional[str]]":
    """Split a reply into ``(display_text, mood_key)``.

    First-line mood contract: the FIRST full mood line wins (it arrives in
    the first streamed chunk, so the face reacts instantly), every mood line
    is stripped from display/TTS, and the value is validated against MOODS  - 
    garbage parses to None instead of a stuck face. Supports compound
    comma-separated moods (up to 3, played in sequence).
    """
    from cellium.core.utils import split_mood_first
    text = str(text or "")
    cleaned, raw = split_mood_first(text)
    if not raw:
        return cleaned, None

    # Check for emojis
    for emo, key in _EMOJI_MOOD_MAP.items():
        if emo in raw:
            return cleaned, key

    # Handle compound comma-separated moods (e.g. "excited, warm")
    mood_tokens = [m.strip() for m in raw.split(",") if m.strip()]
    valid_tokens = [m for m in mood_tokens if m in MOODS]
    if valid_tokens:
        # Return comma-separated valid moods for sequential playback
        return cleaned, ",".join(valid_tokens[:3])
    return cleaned, None


class LiveCaptions(QWidget):
    """Bottom caption bar: status line, live word text, and a mic VU meter."""

    #: Hold-to-talk pill - only ever shown when PTT is enabled in settings.
    ptt_pressed = Signal()
    ptt_released = Signal()

    #: Captions are a glance, not the transcript - the bubble column on the
    #: right keeps the full text. Long enough for two or three sentences.
    _MAX_CAPTION = 420
    #: …and never taller than this many lines. A word-wrapped QLabel whose
    #: height comes from its own sizeHint gets *shorter* the moment the column
    #: narrows, so a three-line reply was drawn through a two-line box and
    #: clipped at both ends. Height is therefore fixed and the text elided.
    _MAX_CAPTION_LINES = 3

    def __init__(self, parent: QWidget | None = None):
        super().__init__(parent)
        # Deliberately NOT transparent-for-mouse: that attribute covers the
        # widget *and its children*, so with it on the hold-to-talk pill was a
        # button nobody could press - QApplication.widgetAt() over its centre
        # returned the avatar behind it, and every click did nothing. Only the
        # decorative labels opt out, one by one.
        lay = QVBoxLayout(self)
        lay.setContentsMargins(24, 10, 24, 18)
        lay.setSpacing(8)

        self.status = QLabel("")
        self.status.setAlignment(Qt.AlignCenter)
        self.status.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents,
                                 True)
        self.status.setStyleSheet(
            "color:#C084FC; font-size:13px; font-weight:600; background:transparent;")

        # ── Hold to talk ──────────────────────────────────────────────
        # With push-to-talk off the mic is *always* open, so a hold button
        # would be a lie. With it on, the only way to talk is a key that is
        # not labelled anywhere on screen - so the button sits directly above
        # the "Listening…" line, and only then.
        self.ptt = QPushButton("Hold to talk", self)
        # A drawn mic, not an emoji: 🎙 in a button renders as a colour blob
        # that fights the theme and breaks at other font sizes.
        self.ptt.setIcon(QIcon(str(ASSETS_DIR / "icons" / "ui_mic.svg")))
        self.ptt.setIconSize(QSize(15, 15))
        self._ptt_idle_text = "Hold to talk"
        self._ptt_live_text = "Listening - release to send"
        self._transcribing = False
        self._content_w = 0
        self.ptt.setCursor(Qt.CursorShape.PointingHandCursor)
        self.ptt.setFocusPolicy(Qt.FocusPolicy.NoFocus)
        self.ptt.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents,
                              False)
        self.ptt.setToolTip(
            "Push to talk - hold to let Cel hear you, release to send. "
            "(Space works too.)")
        self.ptt.setStyleSheet("""
            QPushButton {
                background: rgba(20, 12, 40, 0.78);
                color: #E9D5FF;
                border: 1.5px solid rgba(192, 132, 252, 0.55);
                /* Must stay under half the button's height (36px -> 18):
                   Qt silently drops an over-large radius and draws a hard
                   rectangle, which is how the pill looked like a text box. */
                border-radius: 16px;
                padding: 7px 22px;
                font-size: 13px;
                font-weight: 700;
            }
            QPushButton:hover {
                background: rgba(147, 51, 234, 0.55);
                border-color: #E879F9;
            }
            QPushButton:pressed {
                background: rgba(16, 185, 129, 0.65);
                border-color: #6EE7B7;
                color: #FFFFFF;
            }
        """)
        self.ptt.pressed.connect(self.ptt_pressed)
        self.ptt.released.connect(self.ptt_released)
        self._ptt_row = QWidget(self)
        self._ptt_row.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents,
                                   False)
        _pl = QHBoxLayout(self._ptt_row)
        _pl.setContentsMargins(0, 0, 0, 6)
        _pl.setSpacing(0)
        _pl.addStretch(1)
        _pl.addWidget(self.ptt)
        _pl.addStretch(1)
        self._ptt_row.setVisible(False)

        self.caption = QLabel("")
        self.caption.setAlignment(Qt.AlignCenter)
        self.caption.setWordWrap(True)
        self.caption.setAttribute(
            Qt.WidgetAttribute.WA_TransparentForMouseEvents, True)
        self.caption.setStyleSheet(
            "color:#F4F1FF; font-size:19px; background:transparent;")

        self.vu = _VuMeter()
        self.vu.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents,
                             True)
        self.vu.setFixedHeight(4)
        # A full-width level bar reads as a stray divider line; a short
        # centred track reads as the meter it is.
        self.vu.setFixedWidth(260)

        lay.addStretch(1)
        # AlignHCenter on every row: each label keeps its *natural* width up to
        # set_content_width(), so a short line sits centred instead of being
        # stretched across the whole stage - which is exactly what let it run
        # its text straight under the floating control circles on the left.
        lay.addWidget(self._ptt_row, 0, Qt.AlignHCenter)
        lay.addWidget(self.status, 0, Qt.AlignHCenter)
        lay.addWidget(self.caption, 0, Qt.AlignHCenter)
        lay.addWidget(self.vu, 0, Qt.AlignHCenter)

    def set_content_width(self, width: int) -> None:
        """Bound the caption/status column to the free space on screen.

        The gap between the round controls (bottom-left) and the transcript
        column (right). Without this the labels were laid out across the entire
        stage, so one line of reply was measured against the full window width
        and ran underneath the buttons.
        """
        try:
            w = max(240, int(width))
            self._content_w = w
            for wdg in (self.status, self.caption):
                wdg.setMaximumWidth(w)
            self._fix_caption_height()
            self.set_caption(self.caption.text())
        except (RuntimeError, TypeError, ValueError):
            pass

    def _fix_caption_height(self) -> None:
        """Pin the caption to exactly the lines it is allowed to use."""
        if not self._content_w:
            return
        try:
            fm = self.caption.fontMetrics()
            self.caption.setFixedHeight(fm.height() * self._MAX_CAPTION_LINES)
            self.status.setFixedHeight(fm.height())
            self._ptt_row.setFixedHeight(self.ptt.sizeHint().height() + 6)
        except RuntimeError:
            pass

    def set_state(self, state: LiveState) -> None:
        if state is LiveState.LISTENING and self._ptt_row.isVisible():
            if getattr(self, "_transcribing", False):
                self.status.setText("Transcribing…")
            elif getattr(self, "_ptt_on", False):
                self.status.setText("Listening - release to send")
            else:
                self.status.setText("Waiting… (Hold [SPACE])")
        else:
            self.status.setText(STATE_LABEL.get(state, ""))

    def set_ptt_active(self, on: bool) -> None:
        """Prove the press registered.

        A hold-to-talk button that gives no feedback reads as a broken button,
        so the label itself reports the state and flips the icon colour.
        """
        self._ptt_on = bool(on)
        self._refresh_ptt()

    def set_transcribing(self, on: bool) -> None:
        """Show that the clip is being turned into words.

        The recording has stopped but nothing has happened on screen for the
        second or two a transcription takes, which reads as a dead button.
        """
        self._transcribing = bool(on)
        self._refresh_ptt()

    def _refresh_ptt(self) -> None:
        """One place decides the pill's text + icon, so the three states
        (idle / listening / transcribing) can never contradict each other."""
        if self._transcribing:
            text = "Transcribing…"
            icon = "ui_transcribe.svg"
            if hasattr(self, "lbl_status"):
                self.lbl_status.setText("Transcribing…")
        elif getattr(self, "_ptt_on", False):
            text = self._ptt_live_text
            icon = "ui_mic_live.svg"
            if hasattr(self, "lbl_status"):
                self.lbl_status.setText("Listening…")
        else:
            text = getattr(self, "_ptt_idle_text", "Hold to talk")
            icon = "ui_mic.svg"
            if hasattr(self, "lbl_status"):
                self.lbl_status.setText("Waiting… (Hold [SPACE])")
        try:
            self.ptt.setText(text)
            path = ASSETS_DIR / "icons" / icon
            # The transcribing glyph is optional; never lose the state text
            # over a missing file.
            if not path.exists() and icon != "ui_mic.svg":
                path = ASSETS_DIR / "icons" / "ui_mic.svg"
            self.ptt.setIcon(QIcon(str(path)))
        except RuntimeError:
            pass

    def set_push_to_talk(self, on: bool) -> None:
        """Show the hold-to-talk pill only when PTT is actually enabled."""
        try:
            self._ptt_row.setVisible(bool(on))
        except RuntimeError:
            pass

    def push_to_talk_visible(self) -> bool:
        # isHidden(), not isVisible(): a caption bar whose window is not on
        # screen yet must still report the *setting* it was given.
        try:
            return not self._ptt_row.isHidden()
        except RuntimeError:
            return False

    def set_caption(self, text: str) -> None:
        t = str(text or "")
        if len(t) > self._MAX_CAPTION:
            cut = t[:self._MAX_CAPTION].rsplit(" ", 1)[0].rstrip()
            t = (cut or t[:self._MAX_CAPTION]) + "…"
        if self._content_w and t:
            # Elide to the lines we actually have room for, so the text can
            # never outgrow its own box.
            try:
                t = self.caption.fontMetrics().elidedText(
                    t, Qt.TextElideMode.ElideRight, self._content_w,
                    self._MAX_CAPTION_LINES)
            except (RuntimeError, TypeError):
                pass
        self.caption.setText(t)

    def set_level(self, rms: float) -> None:
        self.vu.set_level(rms)


class _VuMeter(QWidget):
    """Slim level bar. Audio VU meter + thinking progress bar + status color shifts."""

    def __init__(self, parent: QWidget | None = None):
        super().__init__(parent)
        self.setAttribute(Qt.WA_TransparentForMouseEvents, True)
        self._level = 0.0
        self._target = 0.0
        self._phase = 0.0
        self._mode = "listening"  # "listening", "thinking", "done"
        self._flash_green = 0.0
        self._timer = QTimer(self)
        self._timer.setInterval(33)
        self._timer.timeout.connect(self._tick)
        self._timer.start()

    def set_mode(self, mode: str) -> None:
        if mode == "done":
            self._flash_green = 1.0
            self._mode = "listening"
        else:
            self._mode = mode
        self.update()

    def set_level(self, rms: float) -> None:
        try:
            v = max(0.0, min(1.0, float(rms) * 12.0))
        except (TypeError, ValueError):
            v = 0.0
        self._target = v

    def _tick(self) -> None:
        cur, tgt = self._level, self._target
        if abs(tgt - cur) > 0.0005:
            self._level = cur + (tgt - cur) * (0.45 if tgt > cur else 0.10)
        self._phase = (self._phase + 0.12) % (math.tau)
        if self._flash_green > 0.0:
            self._flash_green = max(0.0, self._flash_green - 0.05)
        self.update()

    def dispose(self) -> None:
        self._timer.stop()

    def paintEvent(self, event) -> None:
        p = QPainter(self)
        r = self.rect()
        p.setRenderHint(QPainter.Antialiasing)
        p.setPen(Qt.NoPen)
        p.setBrush(QColor(255, 255, 255, 26))
        p.drawRoundedRect(r, 2, 2)

        if self._flash_green > 0.0:
            # Flash vibrant emerald green on finish
            p.setBrush(QColor(16, 185, 129, int(255 * self._flash_green)))
            p.drawRoundedRect(r, 2, 2)
        elif self._mode == "thinking":
            # Oscillating red/coral progress bar while thinking
            osc = 0.5 + 0.5 * math.sin(self._phase * 4)
            bar_w = r.width() * 0.35
            x = (r.width() - bar_w) * osc
            p.setBrush(QColor("#EF4444"))
            p.drawRoundedRect(x, 0, bar_w, r.height(), 2, 2)
        elif self._level > 0.01:
            pulse = 0.94 + 0.06 * math.sin(self._phase * 2)
            w = max(3.0, r.width() * self._level * pulse)
            p.setBrush(QColor("#C084FC"))
            p.drawRoundedRect(0, 0, w, r.height(), 2, 2)
        p.end()


class LiveInput(QWidget):
    """Bottom text field - a call still needs a keyboard.

    The chat input is hidden while Live Mode owns the screen, so typing to Cel
    during a call was impossible. This pill sits above End call and submits
    through the exact same path as a spoken transcript.
    """

    submitted = Signal(str)

    def __init__(self, parent: QWidget | None = None):
        super().__init__(parent)
        self.setFixedHeight(46)
        # A plain QWidget needs this or the stylesheet background never paints.
        self.setAttribute(Qt.WidgetAttribute.WA_StyledBackground, True)
        # No selector: a bare declaration is what actually paints on a plain
        # QWidget subclass (a `LiveInput{...}` rule silently matched nothing).
        self.setStyleSheet(
            "background: rgba(10, 6, 24, 0.80);"
            "border: 1.5px solid rgba(192, 132, 252, 0.55);"
            "border-radius: 23px;")
        lay = QHBoxLayout(self)
        lay.setContentsMargins(14, 4, 5, 4)
        lay.setSpacing(4)

        self.edit = QLineEdit(self)
        self.edit.setPlaceholderText("Type to Cel…   ⏎ sends")
        self.edit.setStyleSheet(
            "QLineEdit{background: transparent; border: none; color: #F4F1FF;"
            "font-size: 15px;"
            "selection-background-color: rgba(147, 51, 234, 0.55);}")
        self.edit.returnPressed.connect(self._send)

        self.btn = QPushButton(self)
        self.btn.setIcon(QIcon(str(ASSETS_DIR / "icons" / "ui_send.svg")))
        self.btn.setIconSize(QSize(18, 18))
        self.btn.setFixedSize(36, 36)
        self.btn.setCursor(Qt.PointingHandCursor)
        self.btn.setToolTip("Send to Cel")
        self.btn.setStyleSheet(
            "QPushButton{background: rgba(147, 51, 234, 0.75); border: none;"
            "border-radius: 18px;}"
            "QPushButton:hover{background: #9333EA;}")
        self.btn.clicked.connect(self._send)

        lay.addWidget(self.edit, 1)
        lay.addWidget(self.btn)

    def _send(self) -> None:
        text = self.edit.text().strip()
        if not text:
            return
        self.edit.clear()
        self.submitted.emit(text)

    def focus_edit(self) -> None:
        self.edit.setFocus(Qt.FocusReason.OtherFocusReason)


from .transcript import LiveHistoryPanel, LiveTranscript


class _FadeCurtain(QWidget):
    """Solid veil that fades the whole stage out.

    A full-stage ``QGraphicsOpacityEffect`` re-renders every child (glass
    backdrop snapshots included) on each opacity tick - measured 0.4–1 s paint
    stalls under software rendering, enough to swallow the entire outro window.
    One fill-rect veil costs ~nothing per tick.
    """

    def __init__(self, parent: QWidget) -> None:
        super().__init__(parent)
        self._alpha = 0.0
        self.setAttribute(Qt.WA_TransparentForMouseEvents, True)
        self.setAttribute(Qt.WA_NoSystemBackground, True)
        self.setGeometry(parent.rect())

    def set_alpha(self, a: float) -> None:
        self._alpha = max(0.0, min(1.0, a))
        self.update()

    def paintEvent(self, ev) -> None:
        if self._alpha <= 0.0:
            return
        p = QPainter(self)
        p.fillRect(self.rect(), QColor(0, 0, 0, int(round(self._alpha * 255))))


class LiveStage(QWidget):
    """Full-screen Cel. Gradient backdrop, large avatar, captions, hang-up."""

    end_requested = Signal()
    #: User typed into the call's text box.
    text_submitted = Signal(str)

    def __init__(self, parent: QWidget | None = None, gender: str = "Female"):
        super().__init__(parent)
        self.gender = gender
        self.library: Optional[AvatarLibrary] = None
        # The stage itself must be able to take the keyboard: push-to-talk is
        # a held key, and if the text box owns focus at call entry the key goes
        # to the line edit and the mic never opens. Escape hands focus back.
        self.setFocusPolicy(Qt.FocusPolicy.StrongFocus)

        self.backdrop = AvatarStage(self)

        # The scrim dims the *backdrop* so Live Mode reads as a call screen  - 
        # and it is deliberately created BEFORE the avatar: Qt paints children
        # in creation order, so a scrim above Cel is exactly what put her
        # behind purple glass and drained the colour out of every dot.
        self._scrim = QWidget(self)
        self._scrim.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents, True)
        self._scrim.setStyleSheet("background: rgba(3, 1, 12, 0.52);")

        self.avatar = AvatarView(parent=self, scale=1.0)
        # No face plate on a call: the 600x400 box has ~70u of empty padding
        # around the face, and a filled plate would park that padding on top
        # of the captions and text box. The scrim already gives the dots
        # all the contrast they need.
        self.avatar.set_plate(False)

        # Round model / agent / voice controls - the call's only chrome.
        self.controls = LiveControlBar(self)

        # Idle rotation: without it Live Mode froze on one face and looked
        # "blank" - the archive cycled expressions continuously.
        self._rng = random.Random(0xCE11)
        self._idle_names: list = []
        self._current_expr_name = None
        self._manual_until = 0.0
        self._attentive = False
        self._idle_timer = QTimer(self)
        self._idle_timer.setInterval(6500)
        self._idle_timer.timeout.connect(self._rotate_idle)

        # Warm the expression library in the background. Parsing all 1,520
        # expressions takes ~1.5s and used to happen *behind* the curtain, so
        # clicking Live sat on a black screen before Cel appeared.
        QTimer.singleShot(900, self.load_library)
        self.captions = LiveCaptions(self)
        # Type-to-Cel: the chat box is hidden during a call, so without this
        # there was no way to type while she speaks.
        self.input = LiveInput(self)
        self.input.submitted.connect(self.text_submitted.emit)

        # Fading conversation column + slide-in session sidebar (F2).
        self.transcript = LiveTranscript(self)
        self.history = LiveHistoryPanel(self)

        btn = QPushButton("End call")
        btn.setIcon(QIcon(str(ASSETS_DIR / "icons" / "ui_phone_off.svg")))
        btn.setIconSize(QSize(16, 16))
        btn.setCursor(Qt.PointingHandCursor)
        btn.setStyleSheet(
            # 18, not 22: the pill is ~39px tall and Qt discards a radius
            # larger than half the height, leaving a square red box.
            "QPushButton{background:rgba(239,68,68,0.85);color:#fff;border:none;"
            "border-radius:18px;padding:11px 26px;font-size:14px;font-weight:700;}"
            "QPushButton:hover{background:#ef4444;}")
        btn.clicked.connect(self.end_requested.emit)

        root = QVBoxLayout(self)
        root.setContentsMargins(0, 0, 0, 0)
        root.setSpacing(0)
        root.addWidget(self.captions, stretch=1)
        # Layout-managed, not floating: the text box used to be absolutely
        # positioned and sat on top of the caption bar's VU meter. The
        # invisible side spacers keep it clear of the round controls (left)
        # and the transcript column (right) at every window width.
        self._in_sp_l = QWidget(self)
        self._in_sp_r = QWidget(self)
        self._in_sp_l.setFixedWidth(0)
        self._in_sp_r.setFixedWidth(0)
        input_row = QHBoxLayout()
        input_row.setContentsMargins(0, 0, 0, 0)
        input_row.setSpacing(0)
        input_row.addWidget(self._in_sp_l)
        input_row.addWidget(self.input, 1, Qt.AlignHCenter)
        input_row.addWidget(self._in_sp_r)
        root.addLayout(input_row)

        btn_row = QHBoxLayout()
        btn_row.setContentsMargins(0, 0, 0, 40)
        btn_row.addStretch(1)
        btn_row.addWidget(btn)
        btn_row.addStretch(1)
        root.addLayout(btn_row)

        self._t = QTimer(self)
        self._t.setInterval(33)

    # ── avatar ───────────────────────────────────────────────────────────
    def load_library(self, blocking: bool = False) -> None:
        """Load the expression library off the UI path (non-blocking default)."""
        if self.library is not None:
            return
        try:
            self.library = AvatarLibrary()
        except Exception:
            self.library = None

    def set_library(self, library) -> None:
        """Adopt an already-parsed library.

        Parsing all 1,520 expressions blocks the event loop for ~1.5s. The
        desktop companion has already paid that cost by the time anyone can
        click Live, so reuse its instance instead of freezing the call screen.
        """
        if library is not None:
            self.library = library

    def _first_expression(self):
        """Pick a *good* base face - never a modifier, blank or crash face.

        Prefers the welcoming set *and* a real mouth: Cel opening a call with
        eyebrows, eyes and no mouth looks half-rendered.
        """
        if self.library is None:
            return None
        by_name = {n: self.library.get(self.gender, n)
                   for n in self.library.names(self.gender)}
        for with_mouth in (True, False):
            for cand in _PREFERRED_LIVE_FACES:
                e = by_name.get(cand)
                if e is not None and (not with_mouth or _has_mouth(e)):
                    return e
        for n, e in by_name.items():
            if (e is not None and e.modifier is None
                    and n.lower() not in _UNUSABLE and _has_mouth(e)):
                return e
        return next(iter(by_name.values()), None)

    def hold_rotation(self, seconds: float = 3.0) -> None:
        """Freeze idle rotation while the controller drives the face."""
        self._manual_until = time.monotonic() + max(0.0, seconds)

    def _idle_pool(self) -> list:
        """Base expressions worth rotating through - the archive's face set.

        Mouth-less bases (Happy, Excited, Laughing …) are dropped when any
        mouth-ed face exists: a rotating face that loses its lower half reads
        as a rendering bug, not as an expression.
        """
        if self.library is None:
            return []
        if self._idle_names:
            return self._idle_names
        usable, full = [], []
        for n in self.library.names(self.gender):
            e = self.library.get(self.gender, n)
            if e is None or e.modifier is not None:
                continue
            if n.lower() in _UNUSABLE:
                continue
            # Reaction faces are for replies, not idle ambience - rotating into
            # "Scared" two seconds after "Happy" reads as broken.
            if any(w in n.lower() for w in _NOT_IDLE):
                continue
            usable.append(n)
            if _has_mouth(e):
                full.append(n)
        out = full or usable
        self._idle_names = out
        return out

    def _rotate_idle(self) -> None:
        """State machine for avatar fatigue & sleep (Bug 17.5)."""
        if self._attentive:
            return
        now = time.monotonic()
        if now < self._manual_until:
            return
        stage = getattr(self, "_fatigue_stage", "idle")
        last_t = getattr(self, "_fatigue_time", now)
        elapsed = now - last_t

        if stage == "reaction" and elapsed > 20.0:
            # Reaction hold completed -> transition to idle
            self._fatigue_stage = "idle"
            self._fatigue_time = now
            self.show_expression("idle")
        elif stage == "idle" and elapsed > 15.0:
            # 15s idle -> transition to tired
            self._fatigue_stage = "tired"
            self._fatigue_time = now
            self.show_expression("tired")
        elif stage == "tired" and elapsed > 10.0:
            # 10s tired -> transition to sleepy with floating Z particles
            self._fatigue_stage = "sleepy"
            self._fatigue_time = now
            self.show_expression("sleepy")

    def wake_avatar(self) -> None:
        """Wake up Cel on mouse hover: 3 quick blinks sequence and restore idle."""
        self._fatigue_stage = "idle"
        self._fatigue_time = time.monotonic()
        self.show_expression("idle")
        if hasattr(self.avatar, "blink_now"):
            for delay in (100, 350, 600):
                QTimer.singleShot(delay, self.avatar.blink_now)

    def mouseMoveEvent(self, event) -> None:
        if getattr(self, "_fatigue_stage", "idle") in ("tired", "sleepy"):
            self.wake_avatar()
        super().mouseMoveEvent(event)

    def _resolve_expression(self, name: str):
        """Resolve an exact expression title OR a lowercase mood key."""
        if self.library is None or not name:
            return None
        expr = self.library.get(self.gender, name)
        if expr is not None:
            return expr
        low = name.strip().lower()
        if low == "idle":
            pool = [n for n in self._idle_pool() if n != self._current_expr_name]
            if pool:
                return self.library.get(self.gender, self._rng.choice(pool))
            return self._first_expression()
        for cand in MOODS.get(low, ()):
            expr = self.library.get(self.gender, cand)
            if expr is not None:
                return expr
        return None

    def show_expression(self, name: str) -> bool:
        if self.library is None:
            return False
        expr = self._resolve_expression(name)
        if expr is None:
            return False
        low = str(name or "").strip().lower()
        if low in ("idle", "tired", "sleepy"):
            self._fatigue_stage = low
        else:
            # Hold reaction emotion for 15-35s before transitioning to idle
            self.hold_rotation(random.uniform(15.0, 35.0))
            self._fatigue_stage = "reaction"
        self._fatigue_time = time.monotonic()
        self._current_expr_name = expr.name
        self.avatar.set_expression(expr)
        self.update()
        return True

    def resizeEvent(self, event) -> None:
        super().resizeEvent(event)
        self._relayout()

    def showEvent(self, event) -> None:
        super().showEvent(event)
        self._relayout()
        if not self._attentive:
            self._idle_timer.start()

    def set_attentive(self, on: bool) -> None:
        """Hold the face still while Cel is meant to be hearing you.

        Rotating random expressions mid-turn is what made Live Mode read as
        "she can't hear me" - a listening companion watches you instead.
        """
        self._attentive = bool(on)
        if self._attentive:
            self._idle_timer.stop()
        elif self.isVisible():
            self._idle_timer.start()

    def hideEvent(self, event) -> None:
        self._idle_timer.stop()
        super().hideEvent(event)

    def _relayout(self) -> None:
        w, h = self.width(), self.height()
        if w <= 0 or h <= 0:
            return
        self.backdrop.setGeometry(0, 0, w, h)
        self._scrim.setGeometry(0, 0, w, h)

        # Bottom band the face must stay clear of: captions + text box +
        # End call. She is sized against what is *left*, so a short window
        # shrinks her instead of letting the caption bar eat her chin.
        top, band = 16, 250
        avail_h = max(180, h - band - top)

        # Measured dot bounds are x 80..560 (480u) and y 29..359 (330u) of the
        # canonical 600x400 box - scale off the *face*, not the padded box.
        s = min(w * 0.86 / 480.0, avail_h * 0.95 / 330.0, 3.2)
        s = max(0.35, s)
        self.avatar.set_scale(s)

        # The avatar centres the full 600x400 box inside its own rect, so the
        # rect must be exactly 600s x 400s. The old 540x370 size shifted every
        # dot up-left by 30s x 15s - that was the "off-centre face" bug.
        bw, bh = int(600 * s), int(400 * s)
        self.avatar.setGeometry((w - bw) // 2,
                                top + max(0, (avail_h - bh) // 2), bw, bh)

        # The bar must be exactly as tall as its own hint: 3 rows of
        # (54px circle + caption + dot) need ~330px, and the old hard-coded
        # 96 squeezed every row to a 20px cell with a 4px holder - the
        # circles were sliced down to their top arc and the captions to a
        # 3px sliver.
        bs = self.controls.sizeHint()
        cw = max(240, bs.width())
        ch = max(96, bs.height())
        wide = w >= 1000
        if wide:
            # Bottom-left stack, sitting clear of the text pill and End call.
            self.controls.setGeometry(24, max(12, h - ch - 132), cw, ch)
            left_pad = 24 + cw + 36
        else:
            # Narrow window: move them out of the text box's way entirely.
            self.controls.setGeometry(16, 16, cw, ch)
            left_pad = 20

        # Conversation column (F2) - right edge, clear of the face.
        tw = min(330, max(260, int(w * 0.24)))
        right_pad = tw + 40

        # The caption/status column lives in the gap between the two, and is
        # never wider than that gap: this is what stops a reply from running
        # its text under the floating controls.
        self.captions.set_content_width(
            max(260, w - left_pad - right_pad - 28))

        # The pill lives between the spacers, so it can never slide under
        # the round controls or the transcript column at any window size.
        self._in_sp_l.setFixedWidth(left_pad if wide else 0)
        self._in_sp_r.setFixedWidth(right_pad)
        iw = max(220, min(640, w - left_pad - right_pad - 24))
        self.input.setFixedWidth(iw)

        self.transcript.setGeometry(w - tw - 18, 54, tw,
                                    max(150, h - 340))
        # History sidebar (F2) - parked off-screen until toggled.
        hw = min(360, max(280, int(w * 0.30)))
        hx = (w - hw) if self.history.is_open else w
        self.history.setGeometry(hx, 0, hw, h)

        # Paint order: scrim -> Cel -> chrome (raise_ is cheap and makes the
        # stacking explicit instead of relying on creation order).
        self.avatar.raise_()
        self.captions.raise_()
        self.input.raise_()
        self.transcript.raise_()
        self.controls.raise_()
        if self.history.is_open:
            self.history.raise_()

    def dispose(self) -> None:
        self._t.stop()
        try:
            self.backdrop.dispose()
        except Exception:
            pass
        try:
            self.avatar.dispose()
        except Exception:
            pass
        try:
            self.captions.vu.dispose()
        except Exception:
            pass


class LiveModeController(QObject):
    """Drives Live Mode and hides/restores the host GUI."""

    state_changed = Signal(str)
    ended = Signal()
    #: (engine, provider) - the selected speech engine needs an API key it does
    #: not have, so the call cannot hear anything yet. The host owns the prompt;
    #: the call itself only reports the gap.
    stt_key_required = Signal(str, str)

    def __init__(self, host: QWidget, stage: LiveStage,
                 hide_targets: Optional[List[QWidget]] = None,
                 silence_ms: int = 2000,
                 detector: Optional[Callable[[str], str]] = None,
                 settings: Optional[dict] = None):
        super().__init__(host)
        self.host = host
        self.stage = stage
        self.stage.end_requested.connect(self.exit_live)
        self.stage.text_submitted.connect(self._on_user_text)
        self._hide_targets = list(hide_targets or [])
        self._saved: Dict[QWidget, bool] = {}
        self.active = False
        self.state = LiveState.IDLE
        self.gender = "Female"
        self._exiting = False
        if isinstance(settings, dict):
            self.settings = settings
        else:
            # The host owns the live settings dict - *sharing* it is what
            # makes the STT engine pick, noise floor and strength actually
            # apply mid-call instead of falling back to hardcoded defaults.
            host_settings = getattr(host, "settings", None)
            self.settings = (host_settings if isinstance(host_settings, dict)
                             else {})

        self.silence_ms = max(200, int(silence_ms))
        try:
            self.silence_ms = max(
                400, int(self.settings.get("live_silence_ms", self.silence_ms)))
        except (TypeError, ValueError):
            pass
        self._silence_elapsed = 0.0
        self._level = 0.0
        self._barge_threshold = 0.020
        self._detector = detector
        #: Cel's reply as it streams in, and when the caption last repainted.
        self._stream_buf = ""
        self._stream_paint = 0.0

        self.audio = None
        try:
            from .audio import LiveAudio
            self.audio = LiveAudio(parent=self, settings=self.settings,
                                   silence_ms=self.silence_ms)
            self.audio.level.connect(self._on_audio_level)
            self.audio.transcript.connect(self._on_transcript)
            self.audio.error.connect(self._on_audio_error)
            self.audio.key_required.connect(self._on_key_required)
            self.audio.hint.connect(self._on_audio_hint)
            self.audio.busy.connect(self._on_audio_busy)
            # Wire PTT / auto-send / mute from settings
            self.audio.push_to_talk = bool(
                self.settings.get("live_push_to_talk", False))
            self.audio.auto_send = bool(
                self.settings.get("live_auto_send", True))
            self.audio.set_muted(bool(
                self.settings.get("live_mic_muted", False)))
        except Exception:
            self.audio = None  # audio is optional; Live Mode still runs

        # Hold-to-talk pill: shown only when the setting asks for it.
        try:
            self.stage.captions.ptt_pressed.connect(self._ptt_pressed)
            self.stage.captions.ptt_released.connect(self._ptt_released)
        except (AttributeError, RuntimeError):
            pass

        self.envelope = TalkEnvelope(hz=12.0)
        self._base_expression = None
        self._tick = QTimer(self)
        self._tick.setInterval(33)
        self._tick.timeout.connect(self._on_tick)
        self._tick.start()

        # PTT key handling (Space by default)
        self._ptt_shortcut = None

    def ptt_binding(self) -> str:
        """The push-to-talk binding as Qt's portable text.

        ``"Space"``, ``"K"``, ``"Ctrl+Shift+M"``. An empty result means the
        user cleared the binding, which we treat as Space rather than as a
        dead key - the mic must never become unreachable.
        """
        from PySide6.QtGui import QKeySequence
        raw = str(self.settings.get("live_ptt_key", "Space") or "").strip()
        if not raw:
            return ""
        try:
            seq = QKeySequence(raw)
            if not seq.count():
                return ""
            # QKeySequence[i] is a QKeyCombination, not an int - converting it
            # naively raises, which silently pinned the key to Space.
            combined = int(seq[0].toCombined())
            return QKeySequence(combined).toString(
                QKeySequence.SequenceFormat.PortableText)
        except Exception:
            return ""

    # ── audio plumbing ───────────────────────────────────────────────────
    def _on_audio_level(self, rms: float) -> None:
        self.set_level(rms)
        try:
            if hasattr(self.stage, "backdrop") and hasattr(self.stage.backdrop, "set_audio_level"):
                self.stage.backdrop.set_audio_level(rms)
        except Exception:
            pass
        # Barge-in: the user started talking over Cel.
        if (self.active and self.state is LiveState.SPEAKING
                and rms >= self._barge_threshold):
            self._on_barge_in()

    def _on_barge_in(self) -> None:
        host = self.host
        for name in ("stop_current_tts",):
            fn = getattr(host, name, None)
            if callable(fn):
                try:
                    fn()
                except Exception:
                    pass
        self._set_state(LiveState.LISTENING)
        self.show_transcript("")

    def _on_transcript(self, text: str) -> None:
        if not self.active:
            return
        # Respect auto_send: if off, show transcript but don't auto-send.
        if self.audio and self.audio.auto_send:
            self._on_user_text(text)
        else:
            # Just show the transcript, wait for user to confirm.
            self.show_transcript(text)
            try:
                self.stage.transcript.add_user(text)
            except Exception:
                pass

    def _on_user_text(self, text: str) -> None:
        """One entry point for *any* utterance - mic transcript or typed."""
        text = str(text or "").strip()
        if not text or not self.active:
            return
        self.show_transcript(text)
        try:
            self.stage.transcript.add_user(text)
            self.stage.history.add_turn("user", text)
        except Exception:
            pass
        self.begin_thinking()
        send = getattr(self.host, "_live_send_transcript", None)
        if callable(send):
            # A spoken turn is not a typed one: the call's rules (keep it short,
            # no markdown) ride along with this one send and nothing else.
            try:
                self.host._live_prompt_extra = LIVE_RULES
            except Exception:
                pass
            try:
                send(text)
            except Exception:
                pass
            finally:
                try:
                    self.host._live_prompt_extra = ""
                except Exception:
                    pass

    # ── streaming ────────────────────────────────────────────────────────
    def stream_delta(self, token: str) -> None:
        """Show Cel's reply while she is still writing it."""
        if not self.active or not token:
            return
        self._stream_buf += str(token)
        # Real-time mood detection: switch face early as soon as mood tag appears in stream
        _, early_mood = extract_mood(self._stream_buf)
        if early_mood and getattr(self, "_last_stream_mood", None) != early_mood:
            self._last_stream_mood = early_mood
            self._apply_mood(early_mood)
        now = time.monotonic()
        if now - self._stream_paint < 0.06:
            return
        self._stream_paint = now
        self.show_transcript(self._stream_buf)

    def _on_audio_error(self, msg: str) -> None:
        text = str(msg or "")
        low = text.lower()
        gap = self.stt_key_gap()
        if gap is not None and ("key" in low or text.startswith("❌")):
            self._on_key_required(
                str(self.settings.get("voice_stt_engine", "")), gap[0])
        toast = getattr(self.host, "show_toast", None)
        if callable(toast):
            try:
                toast(f"🎙 {msg}", icon="⚠️")
            except Exception:
                pass

    # ── push-to-talk ─────────────────────────────────────────────────────
    def _ptt_pressed(self) -> None:
        """The on-screen hold-to-talk button (the bound key does the same)."""
        if not self.active or self.audio is None:
            return
        if not self.audio.start_listening():
            return
        try:
            self.stage.captions.set_ptt_active(True)
        except RuntimeError:
            pass
        self._set_state(LiveState.LISTENING)

    def _ptt_released(self) -> None:
        if not self.active or self.audio is None:
            return
        try:
            self.stage.captions.set_ptt_active(False)
        except RuntimeError:
            pass
        self.audio.stop_listening()

    def _on_audio_hint(self, text: str) -> None:
        """A caption-only note. Never a transcript - nothing here is speech."""
        if self.active:
            self.show_transcript(str(text or ""))

    def set_transcribing(self, on: bool) -> None:
        """Forward transcribing status to the captions widget without crashing."""
        try:
            if self.stage and hasattr(self.stage, "captions"):
                self.stage.captions.set_transcribing(bool(on))
        except (AttributeError, RuntimeError):
            pass

    def _on_audio_busy(self, busy: bool) -> None:
        """Transcribing state on the hold-to-talk pill."""
        if not self.active:
            return
        self.set_transcribing(bool(busy))

    # ── speech-engine credential ─────────────────────────────────────────
    def stt_key_gap(self):
        """``(provider, hint)`` when the selected STT engine has no key."""
        try:
            return stt_missing_key(
                self.settings.get("voice_stt_engine", ""), self.settings)
        except Exception:
            return None

    def _on_key_required(self, engine: str, provider: str) -> None:
        """Report the gap to the host and paint the 🎙 circle red."""
        try:
            self.stage.controls.set_engine_status(LiveControlBar.ENGINE_ERROR)
        except RuntimeError:
            pass
        try:
            self.stt_key_required.emit(str(engine), str(provider))
        except RuntimeError:
            pass

    def _on_engine_pick(self, choice: str) -> None:
        """A new engine is only allowed to stay if it can actually hear you."""
        self.settings["voice_stt_engine"] = str(choice)
        gap = self.stt_key_gap()
        try:
            if gap is not None:
                self.stage.controls.set_engine_status(LiveControlBar.ENGINE_ERROR)
            elif self.audio is not None and self.audio.muted:
                self.stage.controls.set_engine_status(LiveControlBar.ENGINE_MUTED)
            else:
                self.stage.controls.set_engine_status(LiveControlBar.ENGINE_OK)
        except RuntimeError:
            pass
        if gap is not None:
            self._on_key_required(str(choice), gap[0])

    # ── hide / restore ───────────────────────────────────────────────────
    @staticmethod
    def _self_hidden(w: QWidget) -> bool:
        """True when the widget hides *itself* (user collapse / never shown).

        An ancestor being hidden (e.g. the never-selected chat_substack page)
        does NOT count - those widgets must come back after the call even
        though isHidden() was True while the curtain was closed, otherwise a
        live chat that flips the stack to the bubble page re-hides chat_scroll
        and the conversation vanishes.
        """
        if not w.isHidden():
            return False
        p = w.parentWidget()
        while p is not None:
            if p.isHidden():
                return False
            p = p.parentWidget()
        return True

    def enter_live(self, gender: Optional[str] = None) -> bool:
        if self.active:
            return False
        if gender:
            self.gender = gender

        # Re-read live settings from host at entry time (settings may have
        # changed since controller construction) - then open the stage.
        # NOTE: sync_settings() itself must NEVER show the stage: Settings →
        # Save Preferences calls it on every save, and that used to teleport
        # the user straight into a call (mic hot, library loaded, RAM up).
        self.sync_settings()
        self._open_stage()
        return True

    def sync_settings(self) -> None:
        """Re-apply updated settings (PTT, mute, autosend) without opening
        the call. Between calls this only stages values for next time - the
        stage stays hidden, the mic stays off, no library load."""
        if hasattr(self.host, "settings"):
            self.settings = self.host.settings
        if self.audio is not None:
            self.audio.settings = self.settings
            was_ptt = getattr(self.audio, "push_to_talk", False)
            now_ptt = bool(self.settings.get("live_push_to_talk", False))
            self.audio.push_to_talk = now_ptt
            self.audio.auto_send = bool(self.settings.get("live_auto_send", True))
            self.audio.set_muted(bool(self.settings.get("live_mic_muted", False)))
            if self.stage and hasattr(self.stage, "captions"):
                self.stage.captions.set_push_to_talk(now_ptt)
            if now_ptt and not getattr(self.audio, "_ptt_active", False):
                self.audio.stop()
            if now_ptt != was_ptt and self.active:
                if now_ptt and getattr(self, "_ptt_filter", None) is None:
                    self._ptt_filter = self._PTTFilter(
                        self.audio, self.stage,
                        self.ptt_binding() or "Space",
                        guarded=(self.stage.input.edit,))
                    self.stage.installEventFilter(self._ptt_filter)
                elif not now_ptt and getattr(self, "_ptt_filter", None) is not None:
                    try:
                        self.stage.removeEventFilter(self._ptt_filter)
                    except Exception:
                        pass
                    self._ptt_filter = None
                    if not self.audio.muted and self.active:
                        self.audio._open_capture()

        if not self.active:
            # Between calls there is nothing visible to refresh - and this
            # is exactly where Save Preferences lands.
            return
        # Mid-call refresh: control-bar mute + engine dot only. Never
        # re-hide targets or re-show the stage (that would clobber _saved).
        try:
            bar = self.stage.controls
            bar.set_muted(self.audio.muted if self.audio else False)
            if self.stt_key_gap() is not None:
                bar.set_engine_status(LiveControlBar.ENGINE_ERROR)
            elif self.audio is not None and self.audio.muted:
                bar.set_engine_status(LiveControlBar.ENGINE_MUTED)
            else:
                bar.set_engine_status(LiveControlBar.ENGINE_OK)
        except (AttributeError, RuntimeError):
            pass

    def _open_stage(self) -> None:
        """Show the call screen - entry only, via enter_live()."""
        self._saved = {}
        for w in self._hide_targets:
            try:
                self._saved[w] = self._self_hidden(w)
                w.setVisible(False)
            except RuntimeError:
                continue
        host = self.stage.parentWidget()
        if host is not None:
            self.stage.setGeometry(host.rect())
        self.stage.setVisible(True)
        self.stage.raise_()
        self.stage.load_library()
        self._base_expression = self.stage._first_expression()
        if self._base_expression is not None:
            self.stage.avatar.set_expression(self._base_expression)
            self.stage._current_expr_name = self._base_expression.name
        self.stage.hold_rotation(2.5)
        self.stage.captions.set_caption("")
        self.stage.captions.set_level(0.0)
        self.stage.input.edit.clear()
        self._exiting = False
        self.active = True

        # PTT handling - the bound key, watched on the stage *and* on the call's
        # text box (a release bubbles up from there, so it has to be filtered
        # too or every typed space ends a phantom turn).
        self._ptt_filter = None
        if self.audio and self.audio.push_to_talk:
            self._ptt_filter = self._PTTFilter(
                self.audio, self.stage,
                self.ptt_binding() or "Space",
                guarded=(self.stage.input.edit,))
            self.stage.installEventFilter(self._ptt_filter)
            try:
                self.stage.input.installEventFilter(self._ptt_filter)
            except (AttributeError, RuntimeError):
                pass
        # The on-screen pill only exists in push-to-talk mode; with the mic
        # always open there is nothing to hold.
        self.stage.captions.set_push_to_talk(
            bool(self.audio is not None and self.audio.push_to_talk))

        # Sync mute state with control bar. Connected ONCE - this runs on every
        # call, so re-connecting here stacked one more handler each time.
        bar = self.stage.controls
        bar.set_muted(self.audio.muted if self.audio else False)
        if not getattr(self, "_bar_wired", False):
            self._bar_wired = True
            bar.mute_toggled.connect(
                lambda m: self.audio.set_muted(m) if self.audio else None)
            bar.engine_changed.connect(self._on_engine_pick)

        # The 🎙 dot: green while she hears you, dim when muted, red when the
        # chosen engine has no key and the call is deaf.
        if self.stt_key_gap() is not None:
            bar.set_engine_status(LiveControlBar.ENGINE_ERROR)
        elif self.audio is not None and self.audio.muted:
            bar.set_engine_status(LiveControlBar.ENGINE_MUTED)
        else:
            bar.set_engine_status(LiveControlBar.ENGINE_OK)

        self._set_state(LiveState.LISTENING)
        # Focus the *stage*, not the text box: a call starts with the
        # push-to-talk key live, and a line edit holding focus swallows it.
        # Clicking the box still types; Escape comes back out.
        try:
            self.stage.activateWindow()
            self.stage.setFocus(Qt.FocusReason.OtherFocusReason)
        except (AttributeError, RuntimeError):
            self.stage.input.focus_edit()
        try:
            from ...services.sound_engine import play_ui_sound
            play_ui_sound("open", 0.45)
        except Exception:
            pass
        if self.audio is not None:
            try:
                if not self.audio.muted:
                    self.audio.start()
            except Exception:
                pass
        # Ask for the missing credential *before* the first turn, so a deaf
        # call explains itself instead of looking like a broken microphone.
        gap = self.stt_key_gap()
        if gap is not None:
            self._on_key_required(
                str(self.settings.get("voice_stt_engine", "")), gap[0])
        return True

    class _PTTFilter(QObject):
        """Hold a key to talk - the key the user bound in Settings.

        Two things it must never do. It must not fire while the call's text box
        has focus (a KeyRelease from the line edit bubbles up to the stage, so
        Space in a typed sentence used to fire a phantom "stop listening"), and
        it must not fire on auto-repeat (one press, one turn).
        """

        def __init__(self, audio, stage, binding, guarded=()):
            super().__init__(stage)
            self.audio = audio
            self.stage = stage
            self.binding = str(binding or "")
            self.guarded = tuple(guarded or ())
            self._bound = None
            try:
                from PySide6.QtGui import QKeySequence
                seq = QKeySequence(self.binding)
                if seq.count() == 1:
                    self._bound = seq[0]
            except Exception:
                self._bound = None

        def _matches(self, event) -> bool:
            """Compare whole key+modifier combinations.

            Qt delivers a key event as *key plus modifiers*; a binding is a
            single combined sequence. Comparing plain key codes only ever
            matched unmodified keys - ``Ctrl+Shift+M`` silently did nothing.
            (``int(Qt.KeyboardModifier.X)`` raises in PySide6, which is why
            this compares Qt's own objects instead of packing bits by hand.)
            """
            if self._bound is None:
                return False
            from PySide6.QtCore import QKeyCombination
            try:
                # event.key() arrives as a plain int and the combination
                # constructor wants a real Qt.Key in the *second* slot  - 
                # getting either detail wrong raises inside the filter and
                # silently turns push-to-talk into a dead key.
                combo = QKeyCombination(event.modifiers(), Qt.Key(event.key()))
            except Exception:
                return False
            return combo == self._bound

        def _typing(self) -> bool:
            focus = QApplication.focusWidget()
            if focus is None:
                return False
            if any(focus is g for g in self.guarded):
                return True
            return isinstance(focus, (QLineEdit, QTextEdit))

        def eventFilter(self, obj, event):
            if event.type() not in (event.Type.KeyPress, event.Type.KeyRelease):
                return super().eventFilter(obj, event)
            # Escape is the way out of the text box and back to keying the
            # call - the binding itself is never Escape (Settings refuses it).
            if (event.type() == event.Type.KeyPress
                    and event.key() == Qt.Key.Key_Escape and self._typing()):
                try:
                    self.stage.setFocus(Qt.FocusReason.OtherFocusReason)
                except RuntimeError:
                    pass
                return True
            if not self._matches(event):
                return super().eventFilter(obj, event)
            if event.isAutoRepeat():
                return True
            if self._typing():
                return super().eventFilter(obj, event)
            if event.type() == event.Type.KeyPress:
                self.audio.start_listening()
                try:
                    self.stage.captions.set_ptt_active(True)
                except RuntimeError:
                    pass
            else:
                try:
                    self.stage.captions.set_ptt_active(False)
                except RuntimeError:
                    pass
                self.audio.stop_listening()
            return True

    def exit_live(self) -> bool:
        """Hang up with a real outro: goodbye face, fade, close sound.

        Teardown itself runs in :meth:`_finish_exit` *after* the fade so the
        call dissolves instead of vanishing; dispose() still tears down
        instantly when the app is closing.
        """
        if not self.active or self._exiting:
            return False
        self._exiting = True
        try:
            from ...services.sound_engine import play_ui_sound
            play_ui_sound("close", 0.45)
        except Exception:
            pass
        self._apply_mood("warm")   # a soft goodbye face while she fades
        try:
            self._fade_curtain = _FadeCurtain(self.stage)
            self._fade_curtain.raise_()
            self._fade_curtain.show()
            self._fade_clock = QElapsedTimer()
            self._fade_clock.start()
            self._fade_timer = QTimer(self.stage)
            self._fade_timer.setInterval(16)
            self._fade_timer.timeout.connect(self._fade_step)
            self._fade_timer.start()
            QTimer.singleShot(1400, self._fade_watchdog)
            return True
        except Exception:
            self._finish_exit()
            return True

    def _on_outro_done(self) -> None:
        self._finish_exit()

    def _fade_step(self) -> None:
        """16 ms wall-clock outro fade (QPropertyAnimation's timeline could
        stall mid-run under a manual event pump, stranding the shell)."""
        if not self._exiting or getattr(self, "_fade_curtain", None) is None:
            self._stop_fade()
            return
        p = min(1.0, self._fade_clock.elapsed() / 560.0)
        eased = p * p * (3.0 - 2.0 * p)
        self._fade_curtain.set_alpha(eased)
        if p >= 1.0:
            self._stop_fade()
            self._on_outro_done()

    def _fade_watchdog(self) -> None:
        """Hard cap: never strand the shell mid-fade if a tick is missed."""
        if self._exiting:
            self._on_outro_done()

    def _stop_fade(self) -> None:
        t = getattr(self, "_fade_timer", None)
        if t is not None:
            try:
                t.stop()
            except RuntimeError:
                pass

    def _finish_exit(self) -> None:
        """The original instant teardown, now only run once the fade is done."""
        self._stop_fade()
        c = getattr(self, "_fade_curtain", None)
        if c is not None:
            self._fade_curtain = None
            try:
                c.hide()
                c.setParent(None)
                c.deleteLater()
            except RuntimeError:
                pass
        # Clean up PTT event filter
        if getattr(self, "_ptt_filter", None) is not None:
            try:
                self.stage.removeEventFilter(self._ptt_filter)
                self.stage.input.removeEventFilter(self._ptt_filter)
            except (AttributeError, RuntimeError):
                pass
            self._ptt_filter = None
        if not self.active:
            return
        self.stage.setVisible(False)
        try:
            self.stage.transcript.clear()
            self.stage.history.set_open(False)
        except Exception:
            pass
        for w, self_hidden in self._saved.items():
            try:
                # Stack pages (welcome vs bubbles) belong to the stack: the
                # in-call send may have flipped chat_substack to the bubble
                # page, so the stack - not our saved flag - decides visibility.
                parent = w.parentWidget()
                if parent is not None and hasattr(parent, "currentWidget") \
                        and hasattr(parent, "indexOf") and parent.indexOf(w) >= 0:
                    w.setVisible(parent.currentWidget() is w)
                    continue
                w.setVisible(not self_hidden)
            except RuntimeError:
                continue
        self._saved.clear()
        self.stage.captions.set_caption("")
        self.stage.captions.set_level(0.0)
        self.stage.captions.set_push_to_talk(False)
        try:
            self.stage.captions.set_ptt_active(False)
        except RuntimeError:
            pass
        self.stage.input.edit.clear()
        self.active = False
        self._exiting = False
        self._set_state(LiveState.IDLE)
        if self.audio is not None:
            try:
                self.audio.stop()
            except Exception:
                pass
        self.ended.emit()

    def toggle(self, gender: Optional[str] = None) -> bool:
        return self.exit_live() if self.active else self.enter_live(gender)

    def set_hide_targets(self, targets: List[QWidget]) -> None:
        """Replace the chrome list.

        Resolved lazily by the host at click time, because some of the host's
        widgets are constructed *after* the controller is created.
        """
        self._hide_targets = [w for w in (targets or []) if w is not None]

    def dispose(self) -> None:
        self._tick.stop()
        if self.active:
            # App is closing - tear down immediately, no outro fade.
            try:
                self._finish_exit()
            except Exception:
                self.active = False
        try:
            self.stage.dispose()
        except Exception:
            pass

    # ── state ────────────────────────────────────────────────────────────
    def _set_state(self, state: LiveState) -> None:
        self.state = state
        # The mic closes while she is mid-turn. With push-to-talk off it used
        # to stay open for the whole call, so the recorder heard Cel's own
        # voice and handed it back as your words.
        try:
            if self.audio is not None and not self.audio.push_to_talk:
                busy = state in (LiveState.THINKING, LiveState.SPEAKING)
                self.audio.set_capture_enabled(not busy)
        except Exception:
            pass
        # The desktop pet follows the call: it looks up while she thinks and
        # settles back to listening when she is done.
        hook = getattr(self.host, "companion_state", None)
        if callable(hook):
            try:
                hook(state.value)
            except Exception:
                pass
        try:
            self.stage.captions.set_state(state)
            # Anything but IDLE means Cel is mid-turn: freeze idle face
            # rotation and settle back onto the mood face, instead of leaving
            # whatever random expression the rotation last picked on screen.
            self.stage.set_attentive(state is not LiveState.IDLE)
            if state is LiveState.LISTENING and self._base_expression is not None:
                self.stage.avatar.set_expression(self._base_expression)
                self.stage._current_expr_name = self._base_expression.name
            # The 🟢 under the model circle: pulses green while Cel thinks,
            # goes dark the moment she is idle again.
            thinking = state is LiveState.THINKING
            bar = self.stage.controls
            bar.model.set_toggle(thinking)
            bar.model.dot.set_pulse(thinking)
            # The 🎙 circle: green while Cel is hearing you, dim when muted,
            # red when the selected engine has no key and cannot hear at all.
            if self.stt_key_gap() is None:
                if self.audio is not None and self.audio.muted:
                    bar.set_engine_status(LiveControlBar.ENGINE_MUTED)
                elif state is LiveState.LISTENING:
                    bar.set_engine_status(LiveControlBar.ENGINE_OK)
        except RuntimeError:
            pass
        if state in (LiveState.THINKING, LiveState.SPEAKING):
            try:
                self.stage.avatar.blink_now()
            except Exception:
                pass
        self.state_changed.emit(state.value)

    def set_level(self, rms: float) -> None:
        self._level = float(rms or 0.0)
        # Gate the *meter* the way the STT clip is gated: everything at or
        # below the calibrated room floor (scaled by the strength slider) is
        # silence - so a PC fan no longer makes the bar dance.
        shown = self._level
        try:
            if self.settings.get("noise_cancel_enabled", True):
                from ...services import noise_gate
                if noise_gate.has_profile():
                    floor = noise_gate.profile_rms()
                    strength = max(0.0, min(1.0, float(
                        self.settings.get("noise_cancel_strength", 70)) / 100.0))
                    shown = max(0.0, self._level - floor * strength)
        except Exception:
            shown = self._level
        try:
            self.stage.captions.set_level(shown)
        except RuntimeError:
            pass

    def show_transcript(self, text: str) -> None:
        try:
            self.stage.captions.set_caption(text)
        except RuntimeError:
            pass

    def begin_thinking(self) -> None:
        self._silence_elapsed = 0.0
        self._stream_buf = ""
        self._stream_paint = 0.0
        self._apply_mood("thinking")
        self._set_state(LiveState.THINKING)

    def speak(self, text: str, mood: Optional[str] = None) -> None:
        """Start a spoken turn: caption it, pick the mood, move the mouth."""
        if text:
            try:
                text = extract_mood(text)[0]
            except Exception:
                pass
            self.show_transcript(text)
            try:
                self.stage.transcript.add_cel(text)
                self.stage.history.add_turn("cel", text)
            except Exception:
                pass
        # The stream buffer has done its job - the finished reply is the truth.
        self._stream_buf = ""
        mood_str = str(mood or "").strip().lower()

        # Bug 38: Multi-mood sequential playback (up to 3 moods, 2.5s each)
        if "," in mood_str:
            tokens = [m.strip() for m in mood_str.split(",") if m.strip()]
            if tokens:
                self._apply_mood(tokens[0])
                if len(tokens) > 1:
                    QTimer.singleShot(2500, lambda t=tokens[1]: self._apply_mood(t))
                if len(tokens) > 2:
                    QTimer.singleShot(5000, lambda t=tokens[2]: self._apply_mood(t))
        else:
            key = mood_str if mood_str in MOODS else (self._detector or CompanionStage._guess_mood)(text or "")
            self._apply_mood(key)
        self._set_state(LiveState.SPEAKING)

    def finish_speaking(self) -> None:
        if self.active and self.state is LiveState.SPEAKING:
            # Settle onto the *warm* face, not the neutral idle set - a
            # reply that ends on a default smile reads as "done talking",
            # which is exactly the flat after-thinking look (item 7).
            self._apply_mood("warm")
            self._set_state(LiveState.LISTENING)

    # ── expression + mouth ───────────────────────────────────────────────
    def _apply_mood(self, mood: str) -> None:
        if self.stage.library is None:
            return
        for candidate in MOODS.get(mood, MOODS["idle"]):
            expr = self.stage.library.get(self.gender, candidate)
            if expr is not None:
                self._base_expression = expr
                self.stage.avatar.set_expression(expr)
                self.stage._current_expr_name = expr.name
                # A mood reaction owns the face for a beat - don't let idle
                # rotation stomp on it mid-reaction.
                self.stage.hold_rotation(3.0)
                self.stage.update()
                return

    def _on_tick(self) -> None:
        if not self.active or self._base_expression is None:
            return
        speaking = self.state is LiveState.SPEAKING
        openness = self.envelope.step(1.0 / 30.0, progress=1.0, active=speaking)
        if speaking:
            try:
                self.stage.avatar.set_expression(
                    talking_expression(self._base_expression, openness))
            except RuntimeError:
                pass
```

---

## `cellium/ui/live/talk_animation.py`

```python
"""Mouth movement while Cel speaks.

The expression library is a set of **static point sets**, so "talking" has to be
synthesised. We modulate only the mouth primitives (``stem``, ``bottom_bar``,
``mid_bar``) and leave every other point untouched - which keeps blinking, brows
and blushes exactly as the chosen expression defined them.

Nothing here mutates a cached :class:`AvatarExpression`: `talking_expression`
builds a fresh one, so scrubbing the library, undoing a mood change, or switching
gender can never leave a half-open mouth behind in a shared object.
"""

from __future__ import annotations

import math

from ..avatar.schema import AvatarExpression, AvatarPoint

__all__ = ["MOUTH_KINDS", "talking_expression", "TalkEnvelope"]

MOUTH_KINDS = ("stem", "bottom_bar", "mid_bar")

# Vertical travel per primitive, in stored face units.
_LIFT = {"stem": 7.0, "bottom_bar": 5.0, "mid_bar": 4.0}


def talking_expression(base: AvatarExpression, openness: float) -> AvatarExpression:
    """Return ``base`` with the mouth opened to ``openness`` (0.0 .. 1.0).

    Only the right-hand (non-``left``) mouth primitives move, matching how the
    expressions are authored - the left flag marks the mirrored half.
    """
    if not base or base.points is None:
        return base
    amount = max(0.0, min(1.0, float(openness)))
    if amount <= 0.001:
        return base
    out = []
    for p in base.points:
        lift = _LIFT.get(p.kind) if not p.left else None
        if lift:
            out.append(AvatarPoint(p.x, p.y + lift * amount, p.kind, p.left))
        else:
            out.append(p)
    return base.with_points(out)


class TalkEnvelope:
    """Smoothed pseudo-random mouth envelope.

    Real amplitude is not exposed by the TTS workers, so we synthesise one. It is
    deliberately band-limited (a slow carrier plus a faster wobble) because a
    random-per-tick value reads as visual static rather than speech.

    Feed it ``progress`` (0..1) as well: between audio chunks the mouth would
    otherwise freeze, so progress keeps it moving through the gaps.
    """

    def __init__(self, hz: float = 12.0, seed: float = 0.0):
        self.hz = max(1.0, float(hz))
        self._phase = seed
        self._value = 0.0

    @property
    def value(self) -> float:
        return self._value

    def step(self, dt: float = 1.0 / 12.0, progress: float = 1.0, active: bool = True) -> float:
        if not active:
            # Ease closed rather than snapping, or every pause looks like a glitch.
            self._value += (0.0 - self._value) * min(1.0, dt * 10.0)
            return self._value
        self._phase += dt * self.hz * 0.55
        carrier = 0.5 + 0.5 * math.sin(self._phase * 0.9)
        wobble = 0.5 + 0.5 * math.sin(self._phase * 2.7 + 1.3)
        target = max(0.0, min(1.0, 0.18 + 0.72 * (0.65 * carrier + 0.35 * wobble)))
        # Progress nudges it upward near the end of a chunk so the mouth is open
        # when the audio is actually sounding.
        target *= 0.72 + 0.28 * max(0.0, min(1.0, progress))
        self._value += (target - self._value) * min(1.0, dt * 18.0)
        return self._value
```

---

## `cellium/ui/live/transcript.py`

```python
"""Live-call transcript: fading pixel bubbles + slide-in history sidebar.

During a call the chat is hidden, so every used-to-be utterance evaporated
into the caption bar and the conversation was *gone* by hang-up. This keeps
it visible: your words on the right, Cel's on the left, as frosted bubbles
that materialise and dissolve **one pixel-cell at a time** - never a hard
pop - plus a right-side session sidebar (the 🕘 circle in the control bar).

Nothing here touches persistence: the chat already owns the session memory;
the host reads it back through ``_live_session_messages()`` on connect.
"""

from __future__ import annotations

import html
import json
import math
import re
from collections import deque
from typing import Iterable, Optional

from PySide6.QtCore import (
    QEasingCurve, QPropertyAnimation, Qt, QTimer, Property, QSize, QRectF,
    Signal,
)
from PySide6.QtGui import (
    QBrush, QColor, QFont, QPainter, QPainterPath, QPen,
    QTextCharFormat, QTextCursor, QTextDocument,
)
from PySide6.QtWidgets import (
    QFrame, QHBoxLayout, QLabel, QPushButton, QScrollArea, QVBoxLayout,
    QWidget,
)

__all__ = ["LiveBubble", "LiveTranscript", "LiveHistoryPanel"]

#: Newest N bubbles kept on screen; the oldest dissolves out beyond this.
_MAX_BUBBLES = 5
#: Pixel-dissolve cell size - small enough to read as a dissolve, big
#: enough that one paint pass stays cheap.
_CELL = 7
_TICK_MS = 30
#: Live bubbles are a glanceable summary; the chat owns the full text.
#: Live bubbles are a glanceable summary; the chat owns the full text.


#: Same tag shape the chat bubble parses (bubble.py) - kept in sync so the
#: history panel never shows raw markup.
_AGENT_TAG_RE = re.compile(
    r'<agent_action tool="([^"]+)" args="([^"]+)" status="([^"]+)"'
    r'(?: diff="([^"]*)")?>(.*?)</agent_action>', re.DOTALL)


def _display_text(content: str) -> str:
    """Readable history text: prose + one line per tool call.

    Raw memory embeds ``<agent_action>`` tags whose args are HTML-escaped
    JSON (so the tag stays parseable) - rendered literally that reads as
    ``args="&quot;command&quot;..."``. Collapse each tag to a summary line
    and unescape the prose.
    """
    def _one(m: "re.Match") -> str:
        tool = html.unescape(m.group(1) or "").strip() or "tool"
        status = html.unescape(m.group(3) or "").strip() or "done"
        low = status.lower()
        mark = "✓" if ("complet" in low or "done" in low or "success" in low) else "•"
        return f"\n🔧 {tool} - {mark} {status}"
    text = _AGENT_TAG_RE.sub(_one, str(content or ""))
    text = html.unescape(text)
    return re.sub(r'\n{3,}', '\n\n', text).strip()


class LiveBubble(QWidget):
    """One transcript line that materialises/dissolves pixel by pixel."""

    def __init__(self, role: str, text: str, parent: Optional[QWidget] = None):
        super().__init__(parent)
        self.role = "user" if role == "user" else "cel"
        self.text = _display_text(text)
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self.setAttribute(
            Qt.WidgetAttribute.WA_TransparentForMouseEvents, True)
        self._reveal = 0.0
        self._target = 1.0
        self._dying = False

        self._doc = QTextDocument(self)
        self._doc.setDefaultFont(QFont("Google Sans", 11))
        cap = 300
        try:
            pw = parent.width() if parent is not None else 0
            if pw > 48:
                cap = max(120, min(300, pw - 10))
        except Exception:
            pass
        try:
            self._doc.setMarkdown(self.text)
        except Exception:
            self._doc.setPlainText(self.text)
        self._doc.setTextWidth(-1)
        natural = self._doc.size().width()
        self._w = int(max(72, min(cap, natural + 26)))
        self._doc.setTextWidth(self._w - 24)
        fmt = QTextCharFormat()
        fmt.setForeground(QBrush(QColor("#F6F1FF") if self.role == "user"
                                 else QColor("#E4D7FF")))
        cur = QTextCursor(self._doc)
        cur.select(QTextCursor.SelectionType.Document)
        cur.mergeCharFormat(fmt)

        self._timer = QTimer(self)
        self._timer.setInterval(_TICK_MS)
        self._timer.timeout.connect(self._tick)
        self._timer.start()

    # ── geometry ───────────────────────────────────────────────────────────
    def sizeHint(self) -> QSize:  # noqa: N802 - Qt naming
        h = int(math.ceil(self._doc.size().height())) + 24
        return QSize(getattr(self, "_w", 256), max(38, h))

    def minimumSizeHint(self) -> QSize:  # noqa: N802 - Qt naming
        h = int(math.ceil(self._doc.size().height())) + 24
        return QSize(getattr(self, "_w", 256), max(38, h))

    def resizeEvent(self, event) -> None:  # noqa: N802 - Qt naming
        super().resizeEvent(event)
        try:
            w = max(72, int(self.width()))
            if abs(w - getattr(self, "_w", 0)) > 2:
                self._w = w
                self._doc.setTextWidth(w - 24)
                self.updateGeometry()
        except (RuntimeError, AttributeError):
            pass

    # ── lifecycle ──────────────────────────────────────────────────────────
    def dissolve_out(self) -> None:
        """Come apart pixel by pixel, then delete."""
        self._dying = True
        self._target = 0.0
        if not self._timer.isActive():
            self._timer.start()

    def park(self) -> None:
        """Dissolve to invisible but stay alive - the history sidebar owns
        this screen space while open. ``unpark`` brings the same bubble back,
        so the two never overlap."""
        self._dying = False
        self._target = 0.0
        if not self._timer.isActive():
            self._timer.start()

    def unpark(self) -> None:
        """Re-materialise a parked bubble (no-op if it is dying for real)."""
        if self._dying:
            return
        self._target = 1.0
        if not self._timer.isActive():
            self._timer.start()

    def _tick(self) -> None:
        step = 0.13
        if self._reveal < self._target:
            self._reveal = min(self._target, self._reveal + step)
        elif self._reveal > self._target:
            self._reveal = max(self._target, self._reveal - step * 1.25)
        else:
            # Settled: stop burning frames on a static bubble…
            if not self._dying:
                self._timer.stop()
                self.update()
                return
        self.update()
        if self._dying and self._reveal <= 0.001:
            self._timer.stop()
            self.deleteLater()

    # ── paint ──────────────────────────────────────────────────────────────
    @staticmethod
    def _cell_frac(gx: int, gy: int) -> float:
        """Stable pseudo-random 0..1 per cell (same pattern every frame)."""
        n = (int(gx) * 73856093) ^ (int(gy) * 19349663) ^ 0x9E3779B9
        n = ((n ^ (n >> 15)) * 0x2C1B3C6D) & 0xFFFFFFFF
        n ^= n >> 16
        return (n & 0xFFFF) / 65535.0

    def paintEvent(self, event) -> None:  # noqa: N802 - Qt naming
        reveal = max(0.0, min(1.0, self._reveal))
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing)
        if reveal <= 0.002:
            p.end()
            return
        r = QRectF(self.rect()).adjusted(1.5, 1.5, -1.5, -1.5)
        path = QPainterPath()
        path.addRoundedRect(r, 14.0, 14.0)
        if self.role == "user":
            bg = QColor(48, 30, 74, int(195 * reveal))
            border = QColor(192, 132, 252, int(95 * reveal))
        else:
            bg = QColor(18, 12, 34, int(185 * reveal))
            border = QColor(192, 132, 252, int(72 * reveal))
        p.setBrush(QBrush(bg))
        p.setPen(QPen(border, 1.0))
        p.drawPath(path)

        # Text, clipped to the plate.
        p.save()
        p.setClipPath(path)
        p.translate(12.0, 8.0)
        self._doc.drawContents(p)
        p.restore()

        # Pixel dissolve: erase every cell that has not been revealed yet.
        if reveal < 0.999:
            p.setCompositionMode(
                QPainter.CompositionMode.CompositionMode_DestinationOut)
            p.setPen(Qt.PenStyle.NoPen)
            p.setBrush(QColor(0, 0, 0, 255))
            w, h = self.width(), self.height()
            for gy in range(0, h + _CELL, _CELL):
                for gx in range(0, w + _CELL, _CELL):
                    if self._cell_frac(gx, gy) > reveal:
                        p.fillRect(gx, gy, _CELL, _CELL, QColor(0, 0, 0, 255))
            p.setCompositionMode(
                QPainter.CompositionMode.CompositionMode_SourceOver)
        p.end()


def _strip_mood_line(text: str) -> str:
    """Drop the ``mood: <key>`` contract line for on-screen bubbles.

    The floating transcript is a glanceable mirror - the mood key already did
    its job on Cel's face. The history sidebar keeps the raw session text, so
    the mood stays visible there.
    """
    try:
        from .live_mode import extract_mood
    except Exception:
        return str(text or "")
    try:
        cleaned, _ = extract_mood(text)
    except Exception:
        return str(text or "")
    try:
        from cellium.core.utils import strip_inline_mood_display
        return strip_inline_mood_display(cleaned)
    except Exception:
        return cleaned


class LiveTranscript(QWidget):
    """Right-hand column of bubbles - newest at the bottom, max five.

    Purely decorative for input (``WA_TransparentForMouseEvents``): clicks
    pass straight through to Cel behind it.

    Can be *parked*: every bubble dissolves away (and new arrivals wait
    invisible) while the history sidebar covers this column, then all of
    them dissolve back when it closes - nothing is deleted, so closing the
    panel restores exactly what was on screen.
    """

    def __init__(self, parent: Optional[QWidget] = None):
        super().__init__(parent)
        self.setAttribute(
            Qt.WidgetAttribute.WA_TransparentForMouseEvents, True)
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self._col = QVBoxLayout(self)
        self._col.setContentsMargins(0, 0, 0, 0)
        self._col.setSpacing(8)
        self._col.addStretch(1)
        self._bubbles: "deque[LiveBubble]" = deque()
        self._parked = False

    # ── parking (history sidebar owns the screen) ──────────────────────────
    def set_parked(self, on: bool) -> None:
        """Dissolve every bubble out (True) or bring them all back (False)."""
        self._parked = bool(on)
        for b in list(self._bubbles):
            try:
                (b.park if self._parked else b.unpark)()
            except RuntimeError:
                continue

    @property
    def parked(self) -> bool:
        return self._parked

    # ── content ────────────────────────────────────────────────────────────
    def add_user(self, text: str) -> None:
        self._add("user", text)

    def add_cel(self, text: str) -> None:
        self._add("cel", _strip_mood_line(text))

    def _add(self, role: str, text: str) -> None:
        if not str(text or "").strip():
            return
        try:
            b = LiveBubble(role, str(text), self)
        except RuntimeError:
            return
        if self._parked:
            # Sidebar is up: arrive invisible, join the others on unpark
            # instead of popping under the panel.
            b.park()
        self._bubbles.append(b)
        align = (Qt.AlignmentFlag.AlignRight if role == "user"
                 else Qt.AlignmentFlag.AlignLeft)
        self._col.addWidget(b, 0, align)
        while len(self._bubbles) > _MAX_BUBBLES:
            old = self._bubbles.popleft()
            try:
                self._col.removeWidget(old)
            except RuntimeError:
                continue
            old.dissolve_out()

    def clear(self, immediate: bool = False) -> None:
        """Drop every bubble - animated by default, instantly on (re)entry."""
        while self._bubbles:
            b = self._bubbles.popleft()
            try:
                self._col.removeWidget(b)
            except RuntimeError:
                continue
            if immediate:
                b.deleteLater()
            else:
                b.dissolve_out()

    def populate(self, messages: Iterable[dict]) -> None:
        """Reset to the session so far when a call connects."""
        self.clear(immediate=True)
        for m in messages or []:
            if not isinstance(m, dict):
                continue
            role = m.get("role")
            if role == "user":
                self.add_user(m.get("content"))
            elif role == "assistant":
                self.add_cel(m.get("content"))


class LiveHistoryPanel(QWidget):
    """Right-side slide-in sidebar with the whole session, read-only."""

    closed = Signal()

    def __init__(self, parent: Optional[QWidget] = None):
        super().__init__(parent)
        self.is_open = False
        self._anim: Optional[QPropertyAnimation] = None
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self.setStyleSheet(
            "LiveHistoryPanel{background: rgba(9, 5, 22, 0.94);"
            "border-left: 1.5px solid rgba(168, 85, 247, 0.55);}")

        root = QVBoxLayout(self)
        root.setContentsMargins(16, 16, 14, 16)
        root.setSpacing(10)

        head = QHBoxLayout()
        title = QLabel("🕘  Session history")
        title.setStyleSheet(
            "color: #F4F1FF; font-size: 15px; font-weight: bold;"
            "border: none; background: transparent;")
        head.addWidget(title)
        head.addStretch(1)
        self._btn_close = QPushButton("✕")
        self._btn_close.setFixedSize(28, 28)
        self._btn_close.setCursor(Qt.CursorShape.PointingHandCursor)
        self._btn_close.setStyleSheet(
            "QPushButton{background: rgba(239, 68, 68, 0.22); color: #FECACA;"
            "border: 1px solid rgba(248, 113, 113, 0.5); border-radius: 14px;"
            "font-weight: bold; font-size: 12px;}"
            "QPushButton:hover{background: rgba(239, 68, 68, 0.55);}")
        self._btn_close.clicked.connect(self.closed)
        head.addWidget(self._btn_close)
        root.addLayout(head)

        self._scroll = QScrollArea()
        self._scroll.setWidgetResizable(True)
        self._scroll.setFrameShape(QFrame.Shape.NoFrame)
        self._scroll.setStyleSheet(
            "QScrollArea{background: transparent; border: none;}"
            "QScrollBar:vertical{background: rgba(255,255,255,0.06);"
            " width: 8px; border-radius: 4px; margin: 0;}"
            "QScrollBar::handle:vertical{background: rgba(192,132,252,0.55);"
            " border-radius: 4px; min-height: 24px;}"
            "QScrollBar::add-line:vertical, QScrollBar::sub-line:vertical{"
            " height: 0; width: 0;}")
        self._rows = QWidget()
        self._rows.setStyleSheet("background: transparent;")
        self._col = QVBoxLayout(self._rows)
        self._col.setContentsMargins(0, 0, 4, 0)
        self._col.setSpacing(8)
        self._col.addStretch(1)
        self._scroll.setWidget(self._rows)
        root.addWidget(self._scroll, 1)

        self.hide()

    # ── slide property ─────────────────────────────────────────────────────
    @Property(float)
    def slideX(self) -> float:
        return float(self.x())

    @slideX.setter
    def slideX(self, x) -> None:
        self.move(int(x), 0)

    # ── content ────────────────────────────────────────────────────────────
    def populate(self, messages: Iterable[dict]) -> None:
        while self._col.count() > 1:
            item = self._col.takeAt(0)
            w = item.widget()
            if w is not None:
                w.deleteLater()
        added = 0
        insert_at = self._col.count() - 1
        for m in messages or []:
            if not isinstance(m, dict):
                continue
            role = m.get("role")
            if role not in ("user", "assistant"):
                continue
            content = str(m.get("content") or "").strip()
            if not content:
                continue
            content = _display_text(content)
            if not content:
                continue
            self._col.insertWidget(insert_at, self._make_row(role, content))
            added += 1
        if not added:
            empty = QLabel("No messages yet - everything you say on this call "
                           "lands in the chat when you hang up. 💬")
            empty.setWordWrap(True)
            empty.setStyleSheet(
                "color: rgba(233, 213, 255, 0.55); font-size: 12px;"
                "border: none; background: transparent;")
            self._col.insertWidget(insert_at, empty)

    def add_turn(self, role: str, content: str) -> None:
        """Dynamically append a new turn so the open history panel stays live."""
        content = _display_text(content)
        if not content:
            return
        insert_at = max(0, self._col.count() - 1)
        self._col.insertWidget(insert_at, self._make_row(role, content))
        QTimer.singleShot(40, lambda: self._scroll.verticalScrollBar().setValue(
            self._scroll.verticalScrollBar().maximum()
        ))

    def _make_row(self, role: str, content: str) -> QFrame:
        fr = QFrame()
        fr.setStyleSheet(
            "QFrame{background: rgba(255, 255, 255, 0.05);"
            "border: 1px solid rgba(168, 85, 247, 0.28); border-radius: 10px;}"
            "QLabel{background: transparent; border: none;}")
        v = QVBoxLayout(fr)
        v.setContentsMargins(10, 8, 10, 8)
        v.setSpacing(4)
        who = QLabel("YOU" if role == "user" else "CEL")
        who.setStyleSheet(
            "color: #C084FC; font-size: 9px; font-weight: bold;"
            "letter-spacing: 1px; border: none; background: transparent;"
            if role == "user" else
            "color: #6EE7B7; font-size: 9px; font-weight: bold;"
            "letter-spacing: 1px; border: none; background: transparent;")
        v.addWidget(who)
        txt = QLabel(content)
        txt.setWordWrap(True)
        txt.setTextInteractionFlags(Qt.TextInteractionFlag.TextSelectableByMouse)
        txt.setStyleSheet(
            "color: rgba(233, 213, 255, 0.88); font-size: 12px;"
            "border: none; background: transparent;")
        v.addWidget(txt)
        return fr

    # ── open / close ───────────────────────────────────────────────────────
    def set_open(self, on: bool) -> None:
        on = bool(on)
        if on == self.is_open:
            return
        parent = self.parentWidget()
        self.is_open = on
        if parent is None:
            self.setVisible(on)
            return
        pw = parent.width()
        target = float((pw - self.width()) if on else pw)
        if on:
            self.move(pw, 0)
            self.show()
            self.raise_()
        self._anim = QPropertyAnimation(self, b"slideX", self)
        self._anim.setDuration(240)
        self._anim.setEasingCurve(QEasingCurve.Type.OutCubic)
        self._anim.setStartValue(float(self.x()))
        self._anim.setEndValue(target)
        self._anim.finished.connect(self._on_slide_done)
        self._anim.start()

    def _on_slide_done(self) -> None:
        if not self.is_open:
            self.hide()

```

---

