# Bundle for: cellium/services/ - audio, STT/TTS, wake

_Repacked 2026-10-18 · NO size caps · secrets redacted · `__pycache__`/`.git`/`_backups`/`.kotlin` ignored · Anim JSONs summarized · binaries listed only_

---

### `cellium/services/audio_stt.py`

```python
#!/usr/bin/env python3
"""
CelStudio Cerebrium - Native PySide6 Desktop Application
Liquid Glass UI, Neon Glow Saturation & Dynamic Color-Shifting Wallpaper Engine
100% LGPL PySide6 Standard | Central Venv | Strict Signals
Telegram-Style Glass Input | Inbuilt Emoji Picker | Multi-Engine STT | 100% Inbuilt Views
Animal Crossing / Scratchin Melodi Musical Cel Voice | Cozy Sound System | Zero Popups
"""

import sys
import os
import io
import json
import time
import tempfile
import uuid
import base64
import hashlib
import threading
import requests
import urllib.request
import urllib.error
import subprocess
import math
import gc
import wave
import struct
import ctypes
import re
import shutil
import html
import queue
from pathlib import Path
from datetime import datetime
import numpy as np

# ============================================================
# GLOBAL REAL-TIME LOGGING SYSTEM - Immediate stdout/stderr flush
# ============================================================
_original_print = print

# --- CROSS IMPORTS ---
from cellium.core.logger import *
from cellium.core.config import *
from cellium.core.utils import *
from cellium.core.tools import *

# --- KOKORO LOCAL STT IMPORTS ---
HAS_KOKORO_STT = False
try:
    from pywhispercpp.model import Model
    import sounddevice as sd
    HAS_KOKORO_STT = True
except Exception:
    HAS_KOKORO_STT = False

# ggml (whisper.cpp) model resolution: settings override → KOKORO_MODELS_DIR
# → the directories that actually exist on this machine. The old default
# pointed at ~/Documents/Projects/Python/Kokoro, which does not exist here  - 
# the real file is one level up - so every recording answered
# "❌ Missing ggml-base.en-q5_1.bin at .../Projects/Python/Kokoro".
GGML_MODEL_NAME = "ggml-base.en-q5_1.bin"
_GGML_DIRS = tuple(Path(p) for p in dict.fromkeys(filter(None, [
    os.environ.get("KOKORO_MODELS_DIR", "").strip(),
    str(globals().get("APP_EXEC_DIR", BASE_DIR) / "Kokoro"),
    str(globals().get("APP_EXEC_DIR", BASE_DIR) / "models"),
    str(BASE_DIR.parent / "models"),
    str(Path.home() / ".local" / "share" / "cellium" / "Kokoro"),
    str(Path.home() / "Documents" / "Projects" / "Kokoro"),
    str(Path.home() / "Documents" / "Projects" / "Python" / "Kokoro"),
])))


def resolve_ggml_path(custom="") -> Path:
    """Settings file → env → first directory that really has the model.

    A configured path always wins outright: if it is wrong, the error must
    name *your* path, not a fallback you did not choose.
    """
    c = str(custom or "").strip()
    if c:
        return Path(os.path.expanduser(c))
    for d in _GGML_DIRS:
        p = d / GGML_MODEL_NAME
        try:
            if p.is_file():
                return p
        except OSError:
            continue
    return _GGML_DIRS[0] / GGML_MODEL_NAME


KOKORO_PROJECT_DIR = resolve_ggml_path().parent
KOKORO_WHISPER_PATH = resolve_ggml_path()

# Kokoro STT tuning constants
KOKORO_SR = 16000
KOKORO_SPEECH_RMS = 0.015
KOKORO_SILENCE_RMS = 0.007
KOKORO_SILENT_BLOCKS = 8
KOKORO_PRE_ROLL = 4
KOKORO_METER_SCALE = 400.0


def stt_text_is_error(text) -> bool:
    """True when a transcription result is a *failure notice*, not speech.

    The engine helpers above report problems as ordinary strings ("❌ No Groq
    API Key", "HTTP 401: …", "Kokoro Err: …"). Those used to travel out of
    ``single_result``, so the app typed the error into the chat box and, worse,
    *sent it to the model as if you had said it* during a Live call. Callers
    now get failures on ``signals.error`` and can never mistake them for words.
    """
    t = str(text or "").strip()
    if not t:
        return True
    if t.startswith("❌"):
        return True
    low = t.lower()
    return low.startswith(("err:", "error", "http ", "kokoro err", "groq err",
                           "hf err", "google err", "failed", "*("))


_WHISPER_MODEL_CACHE: dict = {}
_WHISPER_LOCK = threading.Lock()


class STTSignals(QObject):
    single_result = Signal(str, str)
    multi_results = Signal(dict)
    error = Signal(str)
    rms_update = Signal(float)
    status_update = Signal(str)


class STTWorker(QThread):
    def __init__(self, wav_bytes, engine="ggml Whisper (Local)", multi_mode=False, groq_key="", openai_key="", hf_key="", parent=None, ggml_path=""):
        super().__init__(parent)
        self.wav_bytes = wav_bytes
        self.engine = engine
        self.multi_mode = multi_mode
        self.groq_key = groq_key
        self.openai_key = openai_key
        self.hf_key = hf_key
        # Settings-driven ggml path ("" = auto-resolve on this machine).
        self.ggml_path = ggml_path
        self.signals = STTSignals()
        # Named so Qt's "Destroyed while thread '' is still running" abort
        # names the culprit instead of an empty string.
        self.setObjectName("cellium-stt")

    def run(self):
        results = {}

        # Calibrated noise cancellation: strip the recorded room floor before
        # any engine sees the clip. Passthrough by default (no profile yet or
        # library missing), and never raises - STT must not break because of
        # an optional DSP step.
        try:
            from .noise_gate import denoise
            self.wav_bytes = denoise(self.wav_bytes)
        except Exception:
            pass

        def _transcribe_kokoro_local():
            if not HAS_KOKORO_STT:
                return "❌ pywhispercpp or sounddevice not installed"
            model_path = resolve_ggml_path(getattr(self, "ggml_path", ""))
            if not model_path.is_file():
                return (f"❌ Missing {model_path.name} at {model_path.parent}"
                        f" - set the path in Settings → Voice Input")
            try:
                with io.BytesIO(self.wav_bytes) as bio:
                    with wave.open(bio, 'rb') as wf:
                        frames = wf.readframes(wf.getnframes())
                        audio = np.frombuffer(frames, dtype=np.int16).astype(np.float32) / 32768.0
                        nch = wf.getnchannels()
                        fr = wf.getframerate()
                if nch > 1:
                    audio = audio.reshape(-1, nch).mean(axis=1)
                if fr != KOKORO_SR:
                    import scipy.signal
                    audio = np.asarray(scipy.signal.resample(audio, int(len(audio) * KOKORO_SR / fr)), dtype=np.float32)
                with _WHISPER_LOCK:
                    key = str(model_path)
                    model = _WHISPER_MODEL_CACHE.get(key)
                    if model is None:
                        model = Model(key, n_threads=max(2, min(4, os.cpu_count() or 2)),
                                      print_realtime=False, print_progress=False)
                        _WHISPER_MODEL_CACHE[key] = model
                    text = _transcribe_kokoro(model, audio)
                return text
            except Exception as e:
                return f"Kokoro Err: {str(e)[:60]}"

        def _transcribe_kokoro(model, clip: np.ndarray) -> str:
            try:
                segs = model.transcribe(clip, language="en", initial_prompt="Okay Cel, Hey Cel, Hi Cel.")
            except TypeError:
                segs = model.transcribe(clip, language="en")
            raw_txt = " ".join(s.text for s in segs).strip()
            # Strip Whisper fan-noise hallucinations: (crowd cheering), [music], *sighs*
            raw_txt = re.sub(r"\([^)]*\)|\[[^\]]*\]|\*[^*]*\*", "", raw_txt).strip()
            return raw_txt

        def _transcribe_groq():
            if not self.groq_key:
                return "❌ No Groq API Key (Set in Settings)"
            try:
                files = {'file': ('speech.wav', self.wav_bytes, 'audio/wav')}
                data = {'model': 'whisper-large-v3-turbo', 'response_format': 'json'}
                headers = {'Authorization': f'Bearer {self.groq_key}'}
                r = requests.post("https://api.groq.com/openai/v1/audio/transcriptions",
                                  headers=headers, files=files, data=data, timeout=12)
                if r.status_code == 200:
                    return r.json().get("text", "").strip()
                return f"HTTP {r.status_code}: {r.text[:80]}"
            except Exception as e:
                return f"Groq Err: {str(e)[:60]}"

        def _transcribe_google():
            if not HAS_SR:
                return "❌ speech_recognition not installed"
            try:
                r = sr.Recognizer()
                with sr.AudioFile(io.BytesIO(self.wav_bytes)) as source:
                    audio = r.record(source)
                return r.recognize_google(audio).strip()
            except sr.UnknownValueError:
                return "*(incomprehensible speech)*"
            except Exception as e:
                return f"Google Err: {str(e)[:60]}"

        def _transcribe_hf():
            if not self.hf_key:
                return "❌ No Hugging Face Token"
            try:
                headers = {"Authorization": f"Bearer {self.hf_key}"}
                r = requests.post("https://api-inference.huggingface.co/models/openai/whisper-large-v3",
                                  headers=headers, data=self.wav_bytes, timeout=15)
                if r.status_code == 200:
                    return r.json().get("text", "").strip()
                return f"HF {r.status_code}: {r.text[:60]}"
            except Exception as e:
                return f"HF Err: {str(e)[:60]}"

        def _transcribe_openai():
            if not self.openai_key:
                return "❌ No OpenAI Key"
            try:
                files = {'file': ('speech.wav', self.wav_bytes, 'audio/wav')}
                data = {'model': 'whisper-1'}
                headers = {'Authorization': f'Bearer {self.openai_key}'}
                r = requests.post("https://api.openai.com/v1/audio/transcriptions",
                                  headers=headers, files=files, data=data, timeout=15)
                if r.status_code == 200:
                    return r.json().get("text", "").strip()
                return f"HTTP {r.status_code}"
            except Exception as e:
                return f"Err: {str(e)[:60]}"

        if self.multi_mode:
            res_lock = threading.Lock()
            threads = []

            def run_kokoro():
                txt = _transcribe_kokoro_local()
                with res_lock: results["ggml Whisper (Local)"] = txt

            def run_groq():
                txt = _transcribe_groq()
                with res_lock: results["Groq Whisper (Fast)"] = txt

            def run_google():
                txt = _transcribe_google()
                with res_lock: results["Google Speech (Free)"] = txt

            def run_hf():
                if self.hf_key:
                    txt = _transcribe_hf()
                    with res_lock: results["Hugging Face Whisper"] = txt

            threads.append(threading.Thread(target=run_kokoro))
            threads.append(threading.Thread(target=run_groq))
            threads.append(threading.Thread(target=run_google))
            if self.hf_key:
                threads.append(threading.Thread(target=run_hf))

            for t in threads: t.start()
            for t in threads: t.join()

            self.signals.multi_results.emit(results)
        else:
            if ("kokoro" in self.engine.lower()
                    or "ggml" in self.engine.lower()):
                out = _transcribe_kokoro_local()
            elif "groq" in self.engine.lower():
                out = _transcribe_groq()
            elif "google" in self.engine.lower():
                out = _transcribe_google()
            elif "hugging" in self.engine.lower():
                out = _transcribe_hf()
            else:
                out = _transcribe_openai()
            if stt_text_is_error(out):
                # Fail loudly on the error channel - never as a "transcript".
                # Pure silence transcribes to "" - say so instead of toasting
                # an empty bubble.
                msg = str(out).strip() or "*(no speech detected)*"
                self.signals.error.emit(msg)
            else:
                self.signals.single_result.emit(self.engine, out)

class AudioRecordSignals(QObject):
    finished = Signal(bytes)
    error = Signal(str)
    #: Live input level for a VU meter / voice-activity detection. This was
    #: declared on STTSignals but nothing ever emitted it, so no caller could
    #: show a live mic level. Emitted from the capture callback below.
    level = Signal(float)


class AudioRecordWorker(QThread):
    def __init__(self, parent=None, auto_stop_silence_ms: int = 0,
                 silence_threshold: float = 0.012,
                 min_record_ms: int = 300,
                 max_record_ms: int = 0):
        super().__init__(parent)
        self.setObjectName("cellium-rec")
        self.signals = AudioRecordSignals()
        self.is_recording = False
        self.sample_rate = 16000
        self.frames = []
        # 0 disables auto-stop, preserving the original push-to-talk behaviour.
        self.auto_stop_silence_ms = max(0, int(auto_stop_silence_ms))
        self.silence_threshold = float(silence_threshold)
        self.min_record_ms = max(0, int(min_record_ms))
        self.max_record_ms = max(0, int(max_record_ms))
        self._elapsed_ms = 0
        self._last_loud_ms = 0
        self._first_loud_ms = 0
        self._speech_detected = False
        self._ambient_floor = None
        self._tick = 0
        #: Loudest block seen in the current clip - the "did anyone actually
        #: speak?" evidence the VAD needs to skip empty turns.
        self.peak_rms = 0.0

    @property
    def has_speech(self) -> bool:
        """Did this clip ever rise above the gate?"""
        return bool(self._speech_detected or self.peak_rms >= self.silence_threshold)

    def run(self):
        if not HAS_SOUNDDEVICE:
            self.signals.error.emit("sounddevice is not installed in the python environment.")
            return
        self.is_recording = True
        self.frames = []
        self._elapsed_ms = 0
        self._last_loud_ms = 0
        self._first_loud_ms = 0
        self._speech_detected = False
        self._ambient_floor = None
        self._tick = 0
        self.peak_rms = 0.0
        chunk_ms = 0
        try:
            sample_rate = self.sample_rate
            block = int(sample_rate * 0.05)   # 50 ms per block

            def callback(indata, frames, time_info, status):
                if not self.is_recording:
                    return
                self.frames.append(bytes(indata))
                self._tick += 1
                chunk_ms = max(1, int(frames / sample_rate * 1000))
                self._elapsed_ms += chunk_ms
                # Measure vocal-band RMS (1st-order high-pass strips steady <200Hz fan hum)
                try:
                    arr = np.frombuffer(bytes(indata), dtype=np.int16).astype(np.float32) / 32768.0
                    if arr.size > 2:
                        hp = arr[1:] - 0.94 * arr[:-1]
                        rms = float(np.sqrt(np.mean(hp * hp)))
                    else:
                        rms = 0.0
                except Exception:
                    rms = 0.0
                if rms > self.peak_rms:
                    self.peak_rms = rms
                try:
                    self.signals.level.emit(rms)
                except Exception:
                    pass
                # Symmetric ambient floor tracking + 2-block speech burst confirmation
                if self.silence_threshold >= 0.99:
                    dyn_thr = self.silence_threshold
                else:
                    if self._ambient_floor is None:
                        self._ambient_floor = rms
                    elif not self._speech_detected:
                        self._ambient_floor = 0.90 * self._ambient_floor + 0.10 * rms
                    else:
                        self._ambient_floor = min(self._ambient_floor, 0.97 * self._ambient_floor + 0.03 * rms)
                    # Warmup first 3 blocks (150ms) so initial mic pop/fan doesn't false-trigger
                    if self._tick <= 3:
                        dyn_thr = 9.9
                    else:
                        dyn_thr = max(
                            self.silence_threshold * 0.85,
                            min(0.38, self._ambient_floor * 1.65 + 0.014),
                        )
                if rms >= dyn_thr:
                    self._loud_streak = getattr(self, "_loud_streak", 0) + 1
                    if not self._speech_detected and self._loud_streak >= 2:
                        self._speech_detected = True
                        self._first_loud_ms = self._elapsed_ms
                    if self._speech_detected:
                        self._last_loud_ms = self._elapsed_ms
                else:
                    self._loud_streak = 0
                if self.auto_stop_silence_ms:
                    if not self._speech_detected:
                        # Keep a rolling ~700ms pre-roll until speech starts
                        if len(self.frames) > 14:
                            del self.frames[:-14]
                        if self.max_record_ms and self._elapsed_ms >= self.max_record_ms * 3:
                            self.is_recording = False
                    else:
                        quiet_ms = self._elapsed_ms - self._last_loud_ms
                        spoken_ms = self._elapsed_ms - self._first_loud_ms
                        if (quiet_ms >= self.auto_stop_silence_ms
                                and spoken_ms >= self.min_record_ms):
                            self.is_recording = False
                        elif self.max_record_ms and spoken_ms >= self.max_record_ms:
                            self.is_recording = False

            with sd.RawInputStream(samplerate=self.sample_rate, channels=1,
                                   dtype='int16', callback=callback):
                while self.is_recording:
                    time.sleep(0.02)
        except Exception as e:
            self.signals.error.emit(f"Audio device error: {str(e)[:100]}")
            return

        if not self.frames:
            self.signals.error.emit("No audio recorded.")
            return

        buf = io.BytesIO()
        with wave.open(buf, 'wb') as wf:
            wf.setnchannels(1)
            wf.setsampwidth(2)
            wf.setframerate(self.sample_rate)
            wf.writeframes(b"".join(self.frames))
        self.signals.finished.emit(buf.getvalue())

    def stop(self):
        self.is_recording = False

# ------------------------------------------------------------------ Generation Worker
```

---

### `cellium/services/audio_tts.py`

```python
#!/usr/bin/env python3
"""
CelStudio Cerebrium - Native PySide6 Desktop Application
Liquid Glass UI, Neon Glow Saturation & Dynamic Color-Shifting Wallpaper Engine
100% LGPL PySide6 Standard | Central Venv | Strict Signals
Telegram-Style Glass Input | Inbuilt Emoji Picker | Multi-Engine STT | 100% Inbuilt Views
Animal Crossing / Scratchin Melodi Musical Cel Voice | Cozy Sound System | Zero Popups
"""

import sys
import os
import io
import json
import time
import tempfile
import uuid
import base64
import hashlib
import threading
import requests
import urllib.request
import urllib.error
import subprocess
import math
import gc
import wave
import struct
import ctypes
import re
import shutil
import html
import queue
from pathlib import Path
from datetime import datetime
import numpy as np

# ============================================================
# GLOBAL REAL-TIME LOGGING SYSTEM - Immediate stdout/stderr flush
# ============================================================
_original_print = print

# --- CROSS IMPORTS ---
from cellium.core.logger import *
from cellium.core.config import *
from cellium.core.utils import *
from cellium.core.tools import *

def tts_gain_from_settings(settings) -> float:
    """Cel voice loudness: settings ``tts_volume`` 10–200, default 100.

    Over-100% uses a soft saturate (see :func:`apply_tts_gain`) so 200%
    is loud, not crunchy.
    """
    try:
        pct = float((settings or {}).get("tts_volume", 100))
    except (TypeError, ValueError):
        pct = 100.0
    return max(0.1, min(2.5, pct / 100.0))


def apply_tts_gain(samples, gain: float):
    """Multiply float32 mono samples by ``gain`` with soft saturation."""
    out = np.asarray(samples, dtype=np.float32) * float(gain)
    if float(gain) > 1.0:
        out = np.tanh(out)
    return np.clip(out, -1.0, 1.0).astype(np.float32)


class StreamPlayer:
    def __init__(self, sample_rate: int = 24000) -> None:
        self._sr = int(sample_rate)
        self._killed = False
        self._wrote = False
        self._extra_flags = True
        self._proc = self._spawn(self._extra_flags)
        self.ok = self._proc is not None

    def _cmd(self, extra: bool):
        if shutil.which("paplay"):
            cmd = ["paplay", "--raw", f"--rate={self._sr}", "--channels=1", "--format=s16le"]
            if extra:
                cmd += ["--latency-msec=300"]
            return cmd
        if shutil.which("aplay"):
            cmd = ["aplay", "-q", "-t", "raw", "-r", str(self._sr), "-c", "1", "-f", "S16_LE"]
            if extra:
                cmd += ["--buffer-size=131072", "--period-size=8192"]
            return cmd
        return None

    def _spawn(self, extra: bool):
        cmd = self._cmd(extra)
        if cmd is None:
            return None
        try:
            return subprocess.Popen(
                cmd, stdin=subprocess.PIPE,
                stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
                start_new_session=True,  # isolate process group
            )
        except OSError:
            return None

    def write(self, data: bytes) -> None:
        if self._proc is None or self._killed:
            return
        if not self._wrote and self._proc.poll() is not None and self._extra_flags:
            self._extra_flags = False
            self._proc = self._spawn(False)
            if self._proc is None:
                self.ok = False
                return
        try:
            self._proc.stdin.write(data)
            self._proc.stdin.flush()
            self._wrote = True
        except Exception:
            self.ok = False

    def close(self) -> None:
        if self._proc is None:
            return
        try:
            self._proc.stdin.close()
        except Exception:
            pass
        try:
            # Allow audio server (paplay/aplay) to finish draining audio buffer cleanly
            self._proc.wait(timeout=4.0)
        except Exception:
            try:
                self._proc.terminate()
            except Exception:
                self.kill()

    def kill(self) -> None:
        self._killed = True
        self.ok = False
        if self._proc is not None:
            try:
                self._proc.kill()
            except OSError:
                pass

class KokoroStreamingWorker(QObject):
    chunk_played = Signal(int, int)
    finished = Signal()
    error = Signal(str)

    def __init__(self, text: str, voice: str = "af_heart", speed: float = 1.0,
                 threads: int | None = None, volume: float = 1.0, parent=None):
        super().__init__(parent)
        self.text = text
        self.voice = voice
        self.speed = speed
        self.threads = threads
        self.volume = float(volume or 1.0)
        self._stop = threading.Event()
        self._player = None

    def stop(self):
        self._stop.set()
        if self._player:
            self._player.kill()

    def _put(self, q: queue.Queue, item) -> bool:
        while not self._stop.is_set():
            try:
                q.put(item, timeout=0.2)
                return True
            except queue.Full:
                continue
        return False

    def _writer(self, q: queue.Queue):
        self._player = StreamPlayer(24000)
        while not self._stop.is_set():
            try:
                item = q.get(timeout=0.2)
            except queue.Empty:
                continue
            if item is None:
                break
            sr, samples = item
            pcm = to_pcm(samples)
            if self._player and self._player.ok:
                self._player.write(pcm)
        if self._player:
            if self._stop.is_set():
                self._player.kill()
            else:
                self._player.close()

    def run(self):
        kokoro = get_kokoro(self.threads)
        if not kokoro:
            self.error.emit("Kokoro model files not found on disk!")
            self.finished.emit()
            return

        segments = segment_text(self.text)
        chunks = []
        for seg in segments:
            chunks.extend(chunk_text(seg))

        if not chunks:
            self.finished.emit()
            return

        audio_q = queue.Queue(maxsize=2)
        writer_thread = threading.Thread(target=self._writer, args=(audio_q,), daemon=True)
        writer_thread.start()

        try:
            total = len(chunks)
            for idx, ch in enumerate(chunks):
                if self._stop.is_set():
                    break
                samples, rate = kokoro.create(
                    ch, voice=self.voice, speed=self.speed, lang="en-us",
                    trim=True, sentence_pause=0.25, clause_pause=0.1
                )
                if samples is None or len(samples) == 0:
                    continue
                samples = np.asarray(samples, dtype=np.float32)
                sr = int(rate)
                samples = fade_edges(samples, sr)
                samples = apply_tts_gain(samples, self.volume)
                if idx < total - 1:
                    samples = np.concatenate(
                        [samples, np.zeros(int(sr * INTER_CHUNK_SILENCE_S), dtype=np.float32)]
                    )
                if not self._put(audio_q, (sr, samples)):
                    break
                self.chunk_played.emit(idx + 1, total)

            if not self._stop.is_set():
                self._put(audio_q, None)
            writer_thread.join(timeout=5)
        except Exception as e:
            self.stop()
            self.error.emit(str(e))
        finally:
            self.finished.emit()

class EdgeTTSStreamingWorker(QObject):
    finished = Signal()
    error = Signal(str)

    def __init__(self, text: str, voice: str = "en-US-JennyNeural", speed: float = 1.0, volume: float = 1.0, parent=None):
        super().__init__(parent)
        self.text = text
        self.voice = voice
        self.speed = speed
        self.volume = float(volume or 1.0)
        self._stop = threading.Event()
        self._proc = None

    def stop(self):
        self._stop.set()
        if self._proc:
            try:
                self._proc.kill()
            except OSError:
                pass

    def run(self):
        try:
            import edge_tts
            import asyncio
            import soundfile as sf
            import io

            rate_str = "+0%"
            if self.speed != 1.0:
                pct = int((self.speed - 1.0) * 100)
                rate_str = f"{pct:+d}%"

            async def _fetch():
                comm = edge_tts.Communicate(self.text, self.voice, rate=rate_str)
                audio_bytes = bytearray()
                try:
                    async for chunk in comm.stream():
                        if self._stop.is_set():
                            break
                        if chunk["type"] == "audio":
                            audio_bytes.extend(chunk["data"])
                finally:
                    # Properly close the internal aiohttp session to prevent
                    # "Unclosed client session" and "Event loop is closed" errors
                    try:
                        if hasattr(comm, 'session') and comm.session:
                            await comm.session.close()
                    except Exception:
                        pass
                    try:
                        if hasattr(comm, '_session') and comm._session:
                            await comm._session.close()
                    except Exception:
                        pass
                return audio_bytes

            # Always create a fresh event loop - asyncio.run() properly cleans
            # up the loop, pending tasks, and async generators on exit, which
            # prevents the "Task was destroyed but is pending" and
            # "RuntimeError: Event loop is closed" tracebacks.
            audio_data = asyncio.run(_fetch())
            if self._stop.is_set() or not audio_data:
                self.finished.emit()
                return

            data, sr = sf.read(io.BytesIO(audio_data), dtype="int16")
            if len(data.shape) > 1:
                data = data[:, 0]
            _f = np.asarray(data, dtype=np.float32) / 32768.0
            _f = apply_tts_gain(_f, self.volume)
            data = (_f * 32767.0).astype(np.int16)
            raw_bytes = data.tobytes()

            player = StreamPlayer(sr)
            self._proc = player._proc
            if player.ok and not self._stop.is_set():
                chunk_size = 4096
                for i in range(0, len(raw_bytes), chunk_size):
                    if self._stop.is_set():
                        break
                    player.write(raw_bytes[i:i+chunk_size])
                if not self._stop.is_set():
                    player.close()
                else:
                    player.kill()
        except Exception as e:
            self.error.emit(str(e))
        finally:
            self.finished.emit()

```

---

### `cellium/services/noise_gate.py`

```python
"""Calibrated noise cancellation for captured voice.

First-run calibration records a few seconds of your *quiet room* and stores
it as a spectral-gating profile. Every clip captured afterwards is cleaned
with `noisereduce <https://github.com/timsainb/noisereduce>`_ (stationary
spectral gating) before any STT engine sees it - the settings slider maps
straight onto noisereduce's ``prop_decrease`` (0 = off, 100 = full gate).

Why this library: it needs no model download (metered-connection friendly),
runs on the already-installed numpy/scipy, and its noise-profile workflow is
exactly what mic calibration produces. If the import ever fails, clips pass
through untouched so transcription never breaks.
"""

from __future__ import annotations

import io
import wave
from pathlib import Path
from typing import Optional, Tuple

import numpy as np

from ..core.config import BASE_DIR

#: Sibling of cerebrium_settings.json - same persisted-state directory.
PROFILE_FILE: Path = BASE_DIR / "cel_noise_profile.npz"

_settings = {"enabled": True, "strength": 0.7}
_profile: Optional[np.ndarray] = None
_profile_sr = 16000
_profile_loaded = False
_nr = "unloaded"          # lazy noisereduce module | None | "unloaded"

__all__ = [
    "configure", "has_profile", "save_profile", "clear_profile", "profile_rms",
    "denoise", "measure", "estimate_reduction", "profile_gate",
    "effective_gate", "PROFILE_FILE",
]


# ── settings bridge ────────────────────────────────────────────────────────
def configure(settings) -> None:
    """Mirror the app settings dict (cheap; called on boot and on save)."""
    if not isinstance(settings, dict):
        return
    try:
        _settings["enabled"] = bool(settings.get("noise_cancel_enabled", True))
        s = float(settings.get("noise_cancel_strength", 70))
        _settings["strength"] = max(0.0, min(1.0, s / 100.0))
    except (TypeError, ValueError):
        pass


def set_enabled(on: bool) -> None:
    _settings["enabled"] = bool(on)


def set_strength(percent) -> None:
    try:
        _settings["strength"] = max(0.0, min(1.0, float(percent) / 100.0))
    except (TypeError, ValueError):
        pass


# ── wav helpers ────────────────────────────────────────────────────────────
def _decode_wav(wav_bytes: bytes) -> Tuple[np.ndarray, int]:
    """16-bit PCM wav bytes → float32 mono [-1, 1] + sample rate."""
    with wave.open(io.BytesIO(wav_bytes), "rb") as wf:
        if wf.getsampwidth() != 2:
            raise ValueError("only 16-bit PCM is supported")
        sr = wf.getframerate()
        ch = wf.getnchannels()
        raw = wf.readframes(wf.getnframes())
    y = np.frombuffer(raw, dtype=np.int16).astype(np.float32) / 32768.0
    if ch > 1:
        y = y.reshape(-1, ch).mean(axis=1)
    return y, sr


def _encode_wav(y: np.ndarray, sr: int) -> bytes:
    pcm = np.clip(np.asarray(y, dtype=np.float32), -1.0, 1.0)
    pcm = (pcm * 32767.0).astype(np.int16)
    bio = io.BytesIO()
    with wave.open(bio, "wb") as wf:
        wf.setnchannels(1)
        wf.setsampwidth(2)
        wf.setframerate(int(sr))
        wf.writeframes(pcm.tobytes())
    return bio.getvalue()


def measure(wav_bytes: bytes) -> float:
    """RMS of a clip (0..1) - the number the visualizer displays."""
    try:
        y, _ = _decode_wav(wav_bytes)
        if y.size == 0:
            return 0.0
        return float(np.sqrt(np.mean(np.square(y))))
    except Exception:
        return 0.0


# ── profile persistence ────────────────────────────────────────────────────
def has_profile() -> bool:
    global _profile, _profile_sr, _profile_loaded
    if not _profile_loaded:
        _profile_loaded = True
        _profile = None
        if PROFILE_FILE.is_file():
            try:
                data = np.load(str(PROFILE_FILE))
                _profile = np.asarray(data["noise"], dtype=np.float32)
                _profile_sr = int(data["sr"]) if "sr" in data else 16000
            except Exception:
                _profile = None
    return _profile is not None


def save_profile(wav_bytes: bytes) -> dict:
    """Persist a captured noise-floor clip. Returns measured stats."""
    global _profile, _profile_sr, _profile_loaded
    y, sr = _decode_wav(wav_bytes)
    if y.size < int(sr * 0.25):
        raise ValueError("noise sample too short")
    max_n = int(sr * 5.0)
    if y.size > max_n:
        y = y[:max_n].copy()
    _profile = y.astype(np.float32)
    _profile_sr = int(sr)
    _profile_loaded = True
    np.savez(str(PROFILE_FILE), noise=_profile, sr=np.int32(_profile_sr))
    rms = float(np.sqrt(np.mean(np.square(_profile))))
    return {"rms": rms, "seconds": round(_profile.size / max(1, sr), 2),
            "sr": _profile_sr}


def profile_rms() -> float:
    """RMS of the saved room floor (0.0 when no profile).

    The live VU meter subtracts ``profile_rms() * strength`` so the bar
    shows what the gate actually lets through - a quiet PC fan stops
    making the meter dance while you speak.
    """
    if not has_profile() or _profile is None or _profile.size == 0:
        return 0.0
    try:
        return float(np.sqrt(np.mean(np.square(_profile))))
    except Exception:
        return 0.0


def profile_gate(margin: float = 1.6, percentile: float = 95.0) -> float:
    """A silence gate that actually clears *this* room.

    ``profile_rms()`` is the mean of the calibration clip, which is the wrong
    number for silence detection. A steady fan can sit at 0.14 RMS while speech
    peaks at 0.3: with a flat 0.012 gate the recorder never sees a quiet
    second, the auto-stop never fires, and live mode looks completely dead.
    What matters is the loudest *background* block, so take a high percentile
    of 50 ms block RMS and clear it by ``margin``.
    """
    if not has_profile() or _profile is None or _profile.size == 0:
        return 0.0
    try:
        block = max(1, int(_profile_sr * 0.05))
        n = _profile.size // block
        if n < 1:
            return float(np.sqrt(np.mean(np.square(_profile)))) * float(margin)
        blocks = _profile[: n * block].reshape(n, block)
        rms = np.sqrt(np.mean(np.square(blocks), axis=1))
        return float(np.percentile(rms, percentile)) * float(margin)
    except Exception:
        return 0.0


def effective_gate(settings=None, base: float = 0.012,
                   cap: float = 0.40) -> float:
    """The silence gate to hand a recorder on *this* machine.

    One rule for every caller - live calls, the “Hey Cel” wizard, anything
    else that has to tell speech from a quiet room:

    * start from ``base``,
    * and if cancellation is on and a profile exists, raise it until it clears
      the room's own loudest background, scaled by the strength slider,
    * bounded at both ends - never so high that ordinary speech cannot cross
      it, never so low that a noisy room never reads as silence.

    user's floor is 0.137 RMS (fan, loudest block 0.147), so a flat 0.006 in
    the wizard meant the "silence" it waited for never happened.
    """
    try:
        gate = float(base)
    except (TypeError, ValueError):
        gate = 0.012
    try:
        if (isinstance(settings, dict)
                and settings.get("noise_cancel_enabled", True)
                and has_profile()):
            try:
                strength = max(0.0, min(1.0, float(
                    settings.get("noise_cancel_strength", 70)) / 100.0))
            except (TypeError, ValueError):
                strength = 0.7
            gate = max(gate, profile_gate(margin=1.15 + 0.85 * strength))
    except Exception:
        pass
    try:
        return max(0.006, min(gate, cap))
    except TypeError:
        return 0.012


def clear_profile() -> None:
    global _profile, _profile_loaded
    _profile = None
    _profile_loaded = True
    try:
        if PROFILE_FILE.is_file():
            PROFILE_FILE.unlink()
    except OSError:
        pass


def _resample(y: np.ndarray, sr_from: int, sr_to: int) -> np.ndarray:
    """Polyphase resample - profile captured at one rate, clip at another."""
    import scipy.signal
    g = np.gcd(int(sr_to), int(sr_from))
    if g <= 0:
        return y
    up, down = int(sr_to) // g, int(sr_from) // g
    return scipy.signal.resample_poly(y, up, down).astype(np.float32)


def _profile_for(sr: int) -> Optional[np.ndarray]:
    p = _profile
    if p is None or p.size < 64:
        return None
    if sr == _profile_sr:
        return p
    try:
        return _resample(p, _profile_sr, sr)
    except Exception:
        return p


# ── the actual gate ────────────────────────────────────────────────────────
def _nr_module():
    global _nr
    if _nr == "unloaded":
        try:
            import noisereduce as _mod
            _nr = _mod
        except Exception:
            _nr = None
    return None if _nr == "unloaded" else _nr


def _spectral_denoise_numpy(y: np.ndarray, sr: int, noise_ref: Optional[np.ndarray], strength: float) -> np.ndarray:
    """Built-in STFT spectral subtraction + 110Hz fan-rumble high-pass + speech normalization."""
    import scipy.signal
    if y.size < 512:
        return y
    # 1. 110Hz 2nd-order Butterworth high-pass filter to kill PC fan rumble & DC offset
    try:
        sos = scipy.signal.butter(2, 110.0 / (0.5 * sr), btype="highpass", output="sos")
        y = scipy.signal.sosfilt(sos, y).astype(np.float32)
    except Exception:
        y = np.append(y[0], y[1:] - 0.95 * y[:-1]).astype(np.float32)

    # 2. Short-Time Fourier Transform (STFT) spectral gating
    nperseg = 512
    noverlap = 384
    _f, _t, Zxx = scipy.signal.stft(y, fs=sr, nperseg=nperseg, noverlap=noverlap)
    mag = np.abs(Zxx)
    phase = np.angle(Zxx)

    # Estimate noise spectrum from the quietest 20% of frames in this clip (tracks live fan RPM!)
    frame_energy = np.mean(mag, axis=0)
    n_quiet = max(1, int(frame_energy.size * 0.22))
    quiet_idx = np.argsort(frame_energy)[:n_quiet]
    live_noise_spec = np.median(mag[:, quiet_idx], axis=1, keepdims=True)

    # Blend with calibrated room profile if present
    if noise_ref is not None and noise_ref.size >= 512:
        try:
            if 'sos' in locals():
                noise_ref = scipy.signal.sosfilt(sos, noise_ref).astype(np.float32)
            _, _, Znoise = scipy.signal.stft(noise_ref, fs=sr, nperseg=nperseg, noverlap=noverlap)
            prof_spec = np.median(np.abs(Znoise), axis=1, keepdims=True)
            noise_spec = np.maximum(live_noise_spec, prof_spec * 0.85)
        except Exception:
            noise_spec = live_noise_spec
    else:
        noise_spec = live_noise_spec

    # Soft spectral gate: subtract fan spectrum scaled by user's strength slider
    over_sub = 1.0 + 1.8 * float(strength)
    floor_gain = max(0.02, 1.0 - 0.92 * float(strength))
    gain = np.clip((mag - over_sub * noise_spec) / np.maximum(mag, 1e-7), floor_gain, 1.0)
    # Smooth gain slightly across time & frequency to prevent "musical noise" artifacts
    if gain.shape[1] >= 3:
        gain = 0.25 * np.roll(gain, 1, axis=1) + 0.50 * gain + 0.25 * np.roll(gain, -1, axis=1)

    _, cleaned = scipy.signal.istft(gain * mag * np.exp(1j * phase), fs=sr, nperseg=nperseg, noverlap=noverlap)
    cleaned = np.asarray(cleaned[:y.size], dtype=np.float32)

    # 3. Normalize speech peak so Whisper hears crystal-clear syllables
    peak = float(np.max(np.abs(cleaned))) if cleaned.size else 0.0
    if 0.015 < peak < 0.65:
        cleaned = cleaned * min(3.2, 0.72 / peak)
    return np.clip(cleaned, -1.0, 1.0)


def denoise(wav_bytes: bytes, strength: Optional[float] = None) -> bytes:
    """Spectral-gate a clip against the calibrated room profile + live stationary fan floor."""
    if not wav_bytes or not _settings["enabled"]:
        return wav_bytes
    s = _settings["strength"] if strength is None else max(0.0, min(1.0, float(strength)))
    if s <= 0.001:
        return wav_bytes
    try:
        y, sr = _decode_wav(wav_bytes)
        if y.size < 512:
            return wav_bytes
        noise = _profile_for(sr) if has_profile() else None
        cleaned = _spectral_denoise_numpy(y, sr, noise, s)
        if cleaned.size == 0:
            return wav_bytes
        return _encode_wav(cleaned, sr)
    except Exception:
        return wav_bytes


def estimate_reduction(wav_bytes: bytes, strength: float,
                       profile_wav: Optional[bytes] = None) -> Tuple[float, float]:
    """(rms_before, rms_after) at a candidate strength - for the preview.

    ``profile_wav`` lets the calibration dialog audition the *just-captured*
    room clip before it has been saved as the official profile.
    """
    before = measure(wav_bytes)
    after = before
    try:
        s = max(0.0, min(1.0, float(strength)))
        if s <= 0.001:
            return before, after
        mod = _nr_module()
        if mod is None:
            return before, after
        y, sr = _decode_wav(wav_bytes)
        if y.size < 512:
            return before, after
        if profile_wav is not None:
            noise, _nsr = _decode_wav(profile_wav)
            if noise.size < 64:
                return before, after
            if _nsr != sr:
                noise = _resample(noise, _nsr, sr)
        else:
            noise = _profile_for(sr)
        if noise is None:
            return before, after
        cleaned = mod.reduce_noise(y=y, sr=sr, y_noise=noise,
                                   prop_decrease=s, stationary=True)
        after = float(np.sqrt(np.mean(np.square(
            np.asarray(cleaned, dtype=np.float32)))))
    except Exception:
        after = before
    return before, after
```

---

### `cellium/services/sound_engine.py`

```python
#!/usr/bin/env python3
"""
CelStudio Cerebrium - Native PySide6 Desktop Application
Liquid Glass UI, Neon Glow Saturation & Dynamic Color-Shifting Wallpaper Engine
100% LGPL PySide6 Standard | Central Venv | Strict Signals
Telegram-Style Glass Input | Inbuilt Emoji Picker | Multi-Engine STT | 100% Inbuilt Views
Animal Crossing / Scratchin Melodi Musical Cel Voice | Cozy Sound System | Zero Popups
"""

import sys
import os
import io
import json
import time
import tempfile
import uuid
import base64
import hashlib
import threading
import requests
import urllib.request
import urllib.error
import subprocess
import math
import gc
import wave
import struct
import ctypes
import re
import shutil
import html
import queue
from pathlib import Path
from datetime import datetime
import numpy as np

# --- Sound dependencies ---
try:
    import pygame
except Exception:
    pygame = None
try:
    from PySide6.QtMultimedia import QSoundEffect
    from PySide6.QtCore import QUrl
except Exception:
    QSoundEffect = None
    QUrl = None

# ============================================================
# GLOBAL REAL-TIME LOGGING SYSTEM - Immediate stdout/stderr flush
# ============================================================
_original_print = print

# --- CROSS IMPORTS ---
from cellium.core.logger import *
from cellium.core import config
from cellium.core.utils import *
from cellium.core.tools import *

_BOOSTED_SOUND_CACHE: dict = {}
_BASE_SOUND_GAIN = 1.35
_LAST_SOUND_TS: dict = {}


def _get_boosted_pygame_sound(path_str: str, gain: float):
    """Return a pygame Sound with PCM samples amplified by `gain` (supports >100% up to 250%+)."""
    q_gain = round(max(0.0, min(6.5, float(gain))), 2)
    key = (path_str, q_gain)
    cached = _BOOSTED_SOUND_CACHE.get(key)
    if cached is not None:
        return cached
    try:
        snd = pygame.mixer.Sound(path_str)
        if q_gain <= 1.0:
            snd.set_volume(q_gain)
        else:
            arr = pygame.sndarray.array(snd).astype(np.float32) / 32768.0
            peak = float(np.max(np.abs(arr))) if arr.size else 0.0
            norm = (0.85 / peak) if (0.005 < peak < 0.45) else 1.0
            boosted = np.tanh(arr * norm * (q_gain * 0.65))
            pcm = (np.clip(boosted, -1.0, 1.0) * 32767.0).astype(np.int16)
            snd = pygame.sndarray.make_sound(pcm)
            snd.set_volume(1.0)
        if len(_BOOSTED_SOUND_CACHE) > 96:
            _BOOSTED_SOUND_CACHE.pop(next(iter(_BOOSTED_SOUND_CACHE)), None)
        _BOOSTED_SOUND_CACHE[key] = snd
        return snd
    except Exception:
        snd = pygame.mixer.Sound(path_str)
        snd.set_volume(max(0.0, min(1.0, q_gain)))
        return snd


def play_animalese_chirp(seed_char="a", enabled=True, variant=None, volume_pct: float | None = None):
    """Play a cute melodious Animal Crossing / Scratchin Melodi style musical chirp."""
    if not enabled or not config.HAS_PYGAME:
        return
    if not variant:
        variant = get_ac_voice_variant()
    sounds = None
    if variant:
        sounds = config.CEL_VOICE_SOUND_OBJECTS.get(variant)
    if not sounds:
        sounds = config._AC_SOUND_OBJECTS
    if not sounds:
        return
    now = time.time()
    if now - config._LAST_AC_CHIRP < 0.065:
        return
    config._LAST_AC_CHIRP = now
    try:
        pct = float(volume_pct) if volume_pct is not None else float(
            (getattr(config, "SOUND_VOLUMES", {}) or {}).get("type", 100)
        )
        pct = max(0.0, min(250.0, pct))
        note_idx = (ord(seed_char) * 7 + int(now * 10)) % len(sounds)
        vdef = config.CEL_VOICE_VARIANTS.get(variant or "Classic AC", {})
        prefix = vdef.get("prefix", "ac_note_")
        note_p = config.SOUNDS_DIR / f"{prefix}{note_idx}.wav"
        if note_p.is_file():
            snd = _get_boosted_pygame_sound(str(note_p), (pct / 100.0) * 1.65)
            snd.play()
        else:
            snd = sounds[note_idx]
            snd.set_volume(min(1.0, (pct / 100.0) * 0.75))
            snd.play()
    except Exception:
        pass


def play_ui_sound(sound_name: str, volume: float = 0.5):
    """Play UI sound non-blocking using current sound pack preset (up to 250% volume)."""
    if config.CURRENT_SOUND_PACK == "Muted":
        return
    now = time.monotonic()
    min_gap = 0.018 if sound_name in ("type", "keypress", "scroll") else 0.038
    if now - _LAST_SOUND_TS.get(sound_name, 0.0) < min_gap:
        return
    if sound_name == "click" and (now - _LAST_SOUND_TS.get("_any_action", 0.0) < 0.045):
        return
    _LAST_SOUND_TS[sound_name] = now
    if sound_name not in ("click", "scroll", "type", "keypress"):
        _LAST_SOUND_TS["_any_action"] = now
    pct = 100
    try:
        raw_pct = (getattr(config, "SOUND_VOLUMES", {}) or {}).get(sound_name)
        if raw_pct is not None:
            pct = max(0, min(250, int(raw_pct)))
        eff_gain = float(volume) * (pct / 100.0) * _BASE_SOUND_GAIN
        if eff_gain <= 0.001 or pct == 0:
            return
    except (TypeError, ValueError):
        eff_gain = float(volume) * _BASE_SOUND_GAIN
    custom = (getattr(config, "CUSTOM_SOUNDS", {}) or {}).get(sound_name)
    path = custom if custom and Path(custom).exists() else None
    if not path:
        pack = config.SOUND_PRESET_MAPS.get(config.CURRENT_SOUND_PACK, config.SOUND_PRESET_MAPS["Modern Cozy & Musical"])
        path = pack.get(sound_name)
        if not path or not Path(path).exists():
            fallback = config.SOUND_PRESET_MAPS["Modern Cozy & Musical"].get(sound_name)
            if fallback and Path(fallback).exists():
                path = fallback
            else:
                return
    try:
        if config.HAS_PYGAME:
            snd = _get_boosted_pygame_sound(str(path), eff_gain)
            snd.play()
        elif config.HAS_QT_MULTIMEDIA:
            effect = QSoundEffect()
            effect.setSource(QUrl.fromLocalFile(str(path)))
            effect.setVolume(max(0.0, min(1.0, volume)))
            effect.play()
            # LRU cache for QSoundEffect to prevent unbounded growth
            if not hasattr(play_ui_sound, "_effects"):
                play_ui_sound._effects = []
            play_ui_sound._effects.append(effect)
            if len(play_ui_sound._effects) > 15:
                old = play_ui_sound._effects.pop(0)
                try:
                    old.deleteLater()
                except Exception:
                    pass
    except Exception as e:
        dev_log(f"Sound play failed: {e}")

```

---

### `cellium/services/wake.py`

```python
"""Always-on "Hey Cel" wake-word listener.

Battery- and quota-friendly by construction:

* The mic runs through the proven :class:`AudioRecordWorker`. A clip only
  reaches the speech model if it actually contains sound - silence is scored
  with a cheap RMS pass first, so an idle listener never spins Whisper.
* Transcription is forced to the **local** Kokoro Whisper engine: a wake word
  must not burn API quota.
* A cooldown stops one utterance from waking her twice, and ``stop()`` fully
  releases the microphone so Live Mode / push-to-talk can take it.

Toggle it from the 🎧 quick switch in the top bar; off means the mic is free.
"""

from __future__ import annotations

import array
import io
import re
import threading
import time
import wave
from pathlib import Path
from typing import Optional

from PySide6.QtCore import QObject, QThread, Signal

from .audio_stt import AudioRecordWorker, STTWorker

__all__ = ["WakeListener", "WAKE_PHRASES", "wav_rms", "matches_wake_phrase",
           "normalize", "resolve_oww_model"]

#: What Cel answers to. Whisper hears the phrase a few different ways, and a
#: wake word lives or dies on false negatives - bare "cel" is excluded on
#: purpose because it matches "cancel" / "cell".
WAKE_PHRASES = (
    "hey cel", "heycel", "hi cel", "hey cell", "hay cel",
    "okay cel", "ok cel", "yo cel", "aye cel",
    "okay cell", "ok cell", "okay sell", "ok sell",
    "hey sell", "hi cell", "hi sell", "yo cell", "yo sell",
    "okay sal", "ok sal", "hey sal", "okay shell", "hey shell",
    "okay self", "hey self", "okay cels", "hey cels",
    "okay phil", "hey phil", "o kay cel", "o k cel",
    "kay cel", "k cel", "okay seal", "hey seal",
    "okay so", "ok so", "i can sell", "i can say", "i can t sell",
    "i can t say", "acconsail", "and console", "a console",
    "okay sir", "hey sir", "okay still", "hey still",
)

_WAKE_PREFIXES = frozenset({
    "hey", "hi", "okay", "ok", "yo", "hay", "aye", "kay", "k", "oh",
})
_WAKE_TARGETS = frozenset({
    "cel", "cell", "sell", "sal", "shell", "self", "sells", "cells",
    "cels", "seul", "seal", "sil", "sol", "cal", "kal", "phil",
    "fell", "tell", "bell", "chelle", "selle", "so", "sir", "still",
    "console", "sail", "sale",
})


def normalize(text: str) -> str:
    """Lower-case, strip punctuation, collapse whitespace."""
    t = re.sub(r"[^a-z0-9 ]+", " ", str(text or "").lower())
    return re.sub(r"\s+", " ", t).strip()


def matches_wake_phrase(text: str, extra=None) -> bool:
    """True when ``text`` contains a wake phrase or close Whisper homophone."""
    t = normalize(text)
    if not t:
        return False
    phrases = list(WAKE_PHRASES)
    if extra:
        for raw in extra:
            n = normalize(raw)
            if n and n not in phrases:
                phrases.append(n)
                phrases.append(n.replace(" ", ""))
    if any(p in t for p in phrases):
        return True
    tokens = t.split()
    for i in range(len(tokens) - 1):
        if tokens[i] in _WAKE_PREFIXES and tokens[i + 1] in _WAKE_TARGETS:
            return True
    return False


def wav_rms(wav_bytes: bytes) -> float:
    """Normalised 0..1 RMS of a 16-bit PCM WAV - used as the cheap energy gate
    so silence never reaches the speech model."""
    try:
        with wave.open(io.BytesIO(wav_bytes), "rb") as wf:
            raw = wf.readframes(wf.getnframes())
        a = array.array("h")
        a.frombytes(raw)
        if not a:
            return 0.0
        acc = 0
        for v in a:
            acc += v * v
        return (acc / len(a)) ** 0.5 / 32768.0
    except Exception:
        return 0.0


class WakeListener(QObject):
    """Continuous mic -> (energy gate) -> local STT -> wake phrase."""

    heard = Signal(str)            # any transcribed utterance
    woken = Signal(str)            # the wake phrase matched
    error = Signal(str)
    listening_changed = Signal(bool)

    def __init__(self, parent: Optional[QObject] = None,
                 settings: Optional[dict] = None):
        super().__init__(parent)
        self.settings = settings if isinstance(settings, dict) else {}
        self.recorder: Optional[AudioRecordWorker] = None
        self.stt: Optional[STTWorker] = None
        self._retired_stt: list = []
        self._running = False
        self._stopping = False
        self._last_wake = 0.0
        self._oww = None
        self._engine = "whisper"

    # ── lifecycle ────────────────────────────────────────────────────────
    @property
    def running(self) -> bool:
        return self._running

    @property
    def engine_in_use(self) -> str:
        """Which backend is actually listening: openwakeword or whisper."""
        return self._engine if self._running else "off"

    def start(self) -> bool:
        if self._running:
            return False
        self._stopping = False
        # A previous scorer can still be winding down (stop() only waits 3 s).
        # Starting a second InputStream against the same mic fails, so reap
        # the old thread first instead of orphaning it.
        old = self._oww
        if old is not None:
            self._oww = None
            try:
                if old.isRunning():
                    old.wait(2000)
            except Exception:
                pass
        eng = _wake_engine(self.settings)
        if eng == "openwakeword":
            if self._spawn_oww():
                self._engine = "openwakeword"
            else:
                self._spawn_capture()
                if self.recorder is None:
                    return False
                self._engine = "whisper"
        else:
            self._spawn_capture()
            if self.recorder is None:
                return False
            self._engine = "whisper"
        self._running = True
        try:
            self.listening_changed.emit(True)
        except RuntimeError:
            pass
        return True

    def stop(self) -> None:
        """Stop capture and release the device. Safe to call repeatedly."""
        self._stopping = True
        self._running = False
        oww = self._oww
        self._oww = None
        if oww is not None:
            try:
                oww.request_stop()
            except Exception:
                pass
            try:
                if oww.isRunning():
                    oww.wait(3000)
            except Exception:
                pass
        rec = self.recorder
        self.recorder = None
        if rec is not None:
            self._disconnect(rec)
            try:
                if rec.is_recording:
                    rec.stop()
            except Exception:
                pass
            try:
                if rec.isRunning():
                    rec.wait(1500)
            except Exception:
                pass
        stt = self.stt
        self.stt = None
        for worker in ([stt] if stt is not None else []) + list(self._retired_stt):
            try:
                if worker is not None and worker.isRunning():
                    worker.requestInterruption()
                    worker.wait(3000)
            except Exception:
                pass
        self._retired_stt.clear()
        try:
            self.listening_changed.emit(False)
        except RuntimeError:
            pass

    def dispose(self) -> None:
        self.stop()

    # ── capture ──────────────────────────────────────────────────────────
    def _spawn_capture(self) -> None:
        base_thr = float(self.settings.get("wake_threshold", 0.012) or 0.012)
        try:
            from . import noise_gate
            thr = float(noise_gate.effective_gate(self.settings, base=base_thr, cap=0.28))
        except Exception:
            thr = max(0.006, base_thr)
        try:
            rec = AudioRecordWorker(
                auto_stop_silence_ms=650,
                silence_threshold=max(0.006, thr),
                min_record_ms=280,
                max_record_ms=3200,
            )
        except Exception as exc:
            self.error.emit(f"Mic unavailable: {exc}")
            return
        rec.signals.finished.connect(self._on_captured)
        rec.signals.error.connect(self._on_error)
        self.recorder = rec
        try:
            rec.start()
        except Exception as exc:
            self.recorder = None
            self.error.emit(f"Mic could not start: {exc}")

    def _disconnect(self, rec: AudioRecordWorker) -> None:
        try:
            rec.signals.finished.disconnect(self._on_captured)
            rec.signals.error.disconnect(self._on_error)
        except (RuntimeError, TypeError):
            pass

    def _respawn(self) -> None:
        if self._stopping or not self._running:
            return
        old = self.recorder
        self.recorder = None
        if old is not None:
            try:
                if old.isRunning():
                    old.wait(1500)
            except Exception:
                pass
        self._spawn_capture()

    def _on_error(self, msg: str) -> None:
        # A dead mic must not leave the listener believing it is still up.
        self._running = False
        try:
            self.error.emit(str(msg))
            self.listening_changed.emit(False)
        except RuntimeError:
            pass

    # ── energy gate -> STT -> wake ───────────────────────────────────────
    def _custom_phrases(self):
        """The user's own wake phrase ("Hey Cel" unless they named another).

        Plus anything the setup wizard learned: distinct ways the user's own
        mouth renders the phrase ("hey chell"), so accents stop being false
        negatives.
        """
        try:
            raw = self.settings.get("live_wake_phrase", "") or ""
        except Exception:
            return []
        out = []
        n = normalize(raw)
        if n:
            out.append(n)
        try:
            extra = self.settings.get("wake_phrase_variants") or []
            for v in extra:
                nv = normalize(v)
                if nv and nv not in out:
                    out.append(nv)
        except Exception:
            pass
        return out

    @staticmethod
    def _clip_has_voice_burst(wav_bytes: bytes) -> bool:
        """True only when the clip contains a modulated speech burst above steady fan noise.

        Steady fan noise has a flat envelope (p95 / p25 < 1.45), whereas
        speaking 'Okay Cel' creates a distinct syllable crest >= 1.55x.
        Checking this in 0.1ms prevents Whisper from EVER running on idle fan noise!
        """
        try:
            import numpy as np
            with wave.open(io.BytesIO(wav_bytes), "rb") as wf:
                raw = wf.readframes(wf.getnframes())
            y = np.frombuffer(raw, dtype=np.int16).astype(np.float32) / 32768.0
            if y.size < 1600:
                return False
            hp = y[1:] - 0.94 * y[:-1]
            block = 800  # 50ms at 16kHz
            n = hp.size // block
            if n < 4:
                return True
            rms = np.sqrt(np.mean(hp[:n * block].reshape(n, block) ** 2, axis=1))
            p25 = float(np.percentile(rms, 25))
            p95 = float(np.percentile(rms, 95))
            if p95 < 0.006:
                return False
            return (p95 / max(p25, 0.0015)) >= 1.52
        except Exception:
            return True

    def _on_captured(self, wav_bytes: bytes) -> None:
        if self._stopping:
            return
        rec = self.recorder
        spoke = bool(getattr(rec, "has_speech", True)) if rec is not None else True
        if not spoke or not wav_bytes or not self._clip_has_voice_burst(wav_bytes):
            if self._engine == "whisper":
                self._respawn()
            return
        self._begin_transcription(wav_bytes)
        if self._engine == "whisper":
            self._respawn()

    def _release_stt(self, worker) -> None:
        if worker is None:
            return
        try:
            if worker.isRunning():
                if worker not in self._retired_stt:
                    self._retired_stt.append(worker)
                worker.finished.connect(lambda w=worker: self._drop_stt(w))
            else:
                worker.deleteLater()
        except RuntimeError:
            pass

    def _drop_stt(self, worker) -> None:
        try:
            if worker in self._retired_stt:
                self._retired_stt.remove(worker)
            worker.deleteLater()
        except RuntimeError:
            pass

    def _begin_transcription(self, wav_bytes: bytes) -> None:
        if self._stopping or not wav_bytes:
            return
        # Never stack overlapping Whisper threads - if one is still transcribing,
        # let it finish cleanly so QThread is never destroyed mid-flight!
        if self.stt is not None and self.stt.isRunning():
            return
        self._retired_stt = [w for w in self._retired_stt if w.isRunning()]
        if self._retired_stt:
            return
        try:
            # Forced local: the wake word must not spend API quota.
            stt = STTWorker(wav_bytes, engine="Kokoro Whisper (Local)",
                            multi_mode=False,
                            ggml_path=self.settings.get("stt_ggml_path", ""))
        except Exception as exc:
            self.error.emit(f"Wake transcription unavailable: {exc}")
            return
        prev, self.stt = self.stt, stt
        if prev is not None:
            self._release_stt(prev)
        stt.signals.single_result.connect(self._on_transcript)
        stt.signals.error.connect(self._on_stt_error)
        try:
            stt.start()
        except Exception as exc:
            self._release_stt(stt)
            self.stt = None
            self.error.emit(f"Wake transcription failed: {exc}")

    def _on_stt_error(self, msg: str) -> None:
        prev, self.stt = self.stt, None
        self._release_stt(prev)
        # Ignore silent clips; only forward real configuration errors.
        m = str(msg or "")
        if "no speech" not in m.lower() and "incomprehensible" not in m.lower():
            try:
                self.error.emit(m)
            except RuntimeError:
                pass

    def _on_transcript(self, sid: str, text: str) -> None:
        prev, self.stt = self.stt, None
        self._release_stt(prev)
        cleaned = (text or "").strip()
        if not cleaned:
            return
        try:
            from ..core.logger import dev_log
            dev_log(f"[Wake] Heard: {cleaned!r}")
        except Exception:
            pass
        try:
            self.heard.emit(cleaned)
        except RuntimeError:
            return
        if not matches_wake_phrase(cleaned, self._custom_phrases()):
            return
        now = time.monotonic()
        if now - self._last_wake < 4.5:
            return
        self._last_wake = now
        try:
            self.woken.emit(cleaned)
        except RuntimeError:
            pass

    # ── openWakeWord backend ─────────────────────────────────────────
    def _spawn_oww(self) -> bool:
        """Start the streaming scorer. False = fall back to Whisper."""
        model_path = resolve_oww_model(self.settings)
        if not model_path:
            return False
        try:
            import openwakeword  # noqa: F401
        except Exception:
            return False
        try:
            thr = float(self.settings.get("wake_oww_threshold", 0.4))
        except (TypeError, ValueError):
            thr = 0.4
        thr = max(0.05, min(0.95, thr))
        try:
            t = _OWWStreamThread(model_path, threshold=thr, parent=self)
        except Exception as exc:
            try:
                self.error.emit(f"Wake listener unavailable: {exc}")
            except RuntimeError:
                pass
            return False
        t.detected.connect(self._on_oww_detected)
        t.clip_captured.connect(self._on_captured)
        t.error.connect(self._on_oww_error)
        self._oww = t
        try:
            t.start()
        except Exception as exc:
            self._oww = None
            try:
                self.error.emit(f"Wake listener failed to start: {exc}")
            except RuntimeError:
                pass
            return False
        return True

    def _on_oww_detected(self, score: float) -> None:
        if self._stopping or not self._running:
            return
        now = time.monotonic()
        if now - self._last_wake < 4.5:
            return
        self._last_wake = now
        try:
            phrase = str(self.settings.get("live_wake_phrase", "")
                         or "Okay Cel")
        except Exception:
            phrase = "Okay Cel"
        for sig in (self.heard, self.woken):
            try:
                sig.emit(phrase)
            except RuntimeError:
                pass

    def _on_oww_error(self, msg: str) -> None:
        """If openWakeWord fails at runtime, seamlessly fall back to Whisper!"""
        self._oww = None
        if self._stopping:
            return
        try:
            from ..core.logger import dev_log
            dev_log(f"[Wake] OWW fallback to Whisper ({msg})")
        except Exception:
            pass
        self._spawn_capture()
        if self.recorder is not None:
            self._engine = "whisper"
            self._running = True
            try:
                self.listening_changed.emit(True)
            except RuntimeError:
                pass
            return
        self._running = False
        try:
            self.error.emit(str(msg))
            self.listening_changed.emit(False)
        except RuntimeError:
            pass


def _wake_models_dir() -> Path:
    """Folder the app looks in for wake-word .onnx models (created on demand)."""
    try:
        from ..core.config import ASSETS_DIR
        base = Path(ASSETS_DIR) / "wake"
    except Exception:
        base = (Path(__file__).resolve().parent.parent
                / "core" / "assets" / "wake")
    try:
        base.mkdir(parents=True, exist_ok=True)
    except Exception:
        pass
    return base


def resolve_oww_model(settings) -> str:
    """Path to the openWakeWord .onnx model, or "" when none is configured.

    Explicit ``wake_oww_model`` wins; otherwise ``<phrase-slug>.onnx`` and
    then any ``*.onnx`` inside the wake-models folder.
    """
    try:
        explicit = str((settings or {}).get("wake_oww_model", "")
                       or "").strip()
    except Exception:
        explicit = ""
    if explicit:
        p = Path(explicit).expanduser()
        if p.is_file() and p.suffix.lower() == ".onnx":
            return str(p)
    try:
        base = _wake_models_dir()
    except Exception:
        return ""
    try:
        phrase = str((settings or {}).get("live_wake_phrase", "") or "Okay Cel")
        slug = re.sub(r"[^a-z0-9]+", "_", phrase.strip().lower()).strip("_")
        slug = slug or "hey_cel"
    except Exception:
        slug = "hey_cel"
    try:
        cand = base / f"{slug}.onnx"
        if cand.is_file():
            return str(cand)
        onnxes = sorted(base.glob("*.onnx"))
        if onnxes:
            return str(onnxes[0])
    except Exception:
        pass
    return ""


def _wake_engine(settings) -> str:
    """Which backend should listen: "openwakeword" or "whisper"."""
    try:
        eng = str((settings or {}).get("wake_engine", "") or "auto")
        eng = eng.strip().lower()
    except Exception:
        eng = "auto"
    if "openwake" in eng:
        return "openwakeword"
    if "whisper" in eng or "legacy" in eng:
        return "whisper"
    try:
        if resolve_oww_model(settings):
            return "openwakeword"
    except Exception:
        pass
    return "whisper"


class _OWWStreamThread(QThread):
    """Always-on mic -> openWakeWord scores + hybrid VAD clip fallback."""

    detected = Signal(float)
    clip_captured = Signal(bytes)
    error = Signal(str)

    def __init__(self, model_path, threshold: float = 0.5,
                 cooldown_s: float = 3.0, parent=None):
        super().__init__(parent)
        self.setObjectName("cellium-oww")
        self.model_path = str(model_path)
        self.threshold = float(threshold)
        self.cooldown_s = float(cooldown_s)
        self._stop_flag = threading.Event()

    def request_stop(self) -> None:
        self._stop_flag.set()

    @staticmethod
    def _patch_ort_providers() -> None:
        import warnings
        warnings.filterwarnings("ignore", message=r".*CUDAExecutionProvider.*", category=UserWarning)
        try:
            import onnxruntime as ort
            if not getattr(ort, "_cellium_provider_patched", False):
                _orig_init = ort.InferenceSession.__init__
                _avail = set(ort.get_available_providers())

                def _safe_init(self, path_or_bytes, sess_options=None, providers=None, **kw):
                    if providers:
                        filtered = [
                            p for p in providers
                            if (p[0] if isinstance(p, tuple) else p) in _avail
                        ] or ["CPUExecutionProvider"]
                        providers = filtered
                    else:
                        providers = ["CPUExecutionProvider"]
                    return _orig_init(self, path_or_bytes, sess_options=sess_options, providers=providers, **kw)

                ort.InferenceSession.__init__ = _safe_init
                ort._cellium_provider_patched = True
        except Exception:
            pass

    @staticmethod
    def _load_oww_model(OWWModel, path: str):
        _OWWStreamThread._patch_ort_providers()
        for kwargs in (
            {"wakeword_models": [path], "inference_framework": "onnx"},
            {"wakeword_model_paths": [path], "inference_framework": "onnx"},
            {"wakeword_models": [path]},
            {"wakeword_model_paths": [path]},
        ):
            try:
                return OWWModel(**kwargs)
            except TypeError:
                continue
        return OWWModel(wakeword_model_paths=[path])

    def run(self) -> None:
        try:
            from openwakeword.model import Model as OWWModel
        except Exception as exc:
            try:
                self.error.emit(f"openWakeWord not installed: {exc}")
            except RuntimeError:
                pass
            return
        try:
            import sounddevice as sd
        except Exception as exc:
            try:
                self.error.emit(f"Microphone unavailable: {exc}")
            except RuntimeError:
                pass
            return
        try:
            model = self._load_oww_model(OWWModel, self.model_path)
            key = next(iter(model.models.keys()))
        except Exception as exc:
            try:
                self.error.emit(f"Wake model failed to load: {exc}")
            except RuntimeError:
                pass
            return
        import queue
        frames: "queue.Queue[bytes]" = queue.Queue(maxsize=64)

        def _cb(indata, nframes, time_info, status):
            try:
                frames.put_nowait(bytes(indata))
            except queue.Full:
                pass

        try:
            stream = sd.InputStream(samplerate=16000, channels=1,
                                    dtype="int16", blocksize=1280,
                                    callback=_cb)
            stream.start()
        except Exception as exc:
            try:
                self.error.emit(f"Microphone unavailable: {exc}")
            except RuntimeError:
                pass
            return
        import numpy as np
        cooling = 0.0
        ambient_floor = None
        pre_roll: list[bytes] = []
        speech_frames: list[bytes] = []
        speaking = False
        silent_frames = 0
        try:
            while not self._stop_flag.is_set():
                try:
                    raw = frames.get(timeout=0.2)
                except queue.Empty:
                    continue
                chunk = np.frombuffer(raw, dtype=np.int16)
                if len(chunk) != 1280:
                    continue
                now = time.monotonic()
                oww_fired = False
                try:
                    scores = model.predict(chunk)
                    score = float(scores.get(key, 0.0))
                    if score >= self.threshold and now >= cooling:
                        cooling = now + self.cooldown_s
                        oww_fired = True
                        speaking = False
                        speech_frames.clear()
                        try:
                            self.detected.emit(score)
                        except RuntimeError:
                            pass
                except Exception:
                    pass
                if oww_fired or now < cooling:
                    continue
                # Hybrid adaptive VAD: if OWW missed a spoken phrase,
                # ship the short burst to local Whisper!
                rms = float(np.sqrt(np.mean(chunk.astype(np.float32) ** 2))) / 32768.0
                if ambient_floor is None:
                    ambient_floor = rms
                elif rms < ambient_floor:
                    ambient_floor = 0.75 * ambient_floor + 0.25 * rms
                elif not speaking:
                    ambient_floor = 0.95 * ambient_floor + 0.05 * rms
                dyn_thr = max(0.010, min(0.35, ambient_floor * 1.38 + 0.008))
                if rms >= dyn_thr:
                    if not speaking:
                        speaking = True
                        speech_frames = list(pre_roll)
                    speech_frames.append(raw)
                    silent_frames = 0
                    if len(speech_frames) >= 42:  # ~3.3s cap
                        speaking = False
                        self._emit_wav(speech_frames)
                        speech_frames = []
                else:
                    if speaking:
                        speech_frames.append(raw)
                        silent_frames += 1
                        if silent_frames >= 8:  # ~640ms pause
                            speaking = False
                            if len(speech_frames) >= 10:
                                self._emit_wav(speech_frames)
                            speech_frames = []
                            silent_frames = 0
                    else:
                        pre_roll.append(raw)
                        if len(pre_roll) > 8:
                            del pre_roll[:-8]
        finally:
            try:
                stream.stop()
            except Exception:
                pass
            try:
                stream.close()
            except Exception:
                pass

    def _emit_wav(self, pcm_frames: list[bytes]) -> None:
        try:
            buf = io.BytesIO()
            with wave.open(buf, "wb") as wf:
                wf.setnchannels(1)
                wf.setsampwidth(2)
                wf.setframerate(16000)
                wf.writeframes(b"".join(pcm_frames))
            self.clip_captured.emit(buf.getvalue())
        except Exception:
            pass
```

---

