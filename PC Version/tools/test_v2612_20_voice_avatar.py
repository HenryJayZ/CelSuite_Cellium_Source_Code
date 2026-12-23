#!/usr/bin/env python3
"""v2612.20.0 regression tests: AI voice gate, steady-noise tracker, AudioRecordWorker plateau, avatar alignment/blinks.

Run: QT_QPA_PLATFORM=offscreen python3 tools/test_v2612_20_voice_avatar.py
"""
from __future__ import annotations

import os
import sys
import threading
import time
from pathlib import Path

os.environ.setdefault("QT_QPA_PLATFORM", "offscreen")
ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT))

import numpy as np
from PySide6.QtCore import Qt
from PySide6.QtWidgets import QApplication

app = QApplication.instance() or QApplication([])

from cellium.services import audio_stt, chat_api
from cellium.services.noise_gate import SteadyNoiseTracker
from cellium.services import voice_gate


def check(cond, msg):
    if not cond:
        raise AssertionError(msg)
    print("  ok:", msg)


def test_voice_gate_parser_and_worker():
    check(voice_gate.parse_verdict("ACCEPT") is True, "parse ACCEPT")
    check(voice_gate.parse_verdict("REJECT.") is False, "parse REJECT")
    check(voice_gate.parse_verdict("hmm") is None, "parse unknown -> fail open")
    check(voice_gate.clean_voice_text("  hi   there  ") == "hi there", "clean whitespace")

    original = chat_api.complete_chat
    got = []
    try:
        for reply, expected in (("REJECT", False), ("ACCEPT", True)):
            chat_api.complete_chat = lambda *a, reply=reply, **k: reply
            w = voice_gate.VoiceGateWorker({"network_timeout": 60}, "Groq", "llama", "test words", "user: hi")
            vals = []
            w.signals.decided.connect(lambda v: vals.append(v), Qt.ConnectionType.QueuedConnection)
            w.start(); w.wait(3000); app.processEvents()
            check(vals == [expected], f"worker decision {reply}")
            got.append(vals[0])
        def boom(*a, **k):
            raise RuntimeError("offline")
        chat_api.complete_chat = boom
        w = voice_gate.VoiceGateWorker({}, "Groq", "llama", "hello", "")
        vals = []
        w.signals.decided.connect(lambda v: vals.append(v), Qt.ConnectionType.QueuedConnection)
        w.start(); w.wait(3000); app.processEvents()
        check(vals == [True], "worker fails open when offline")
        check(w.settings.get("network_timeout") <= 6, "gate keeps short timeout")
    finally:
        chat_api.complete_chat = original


def test_steady_noise_tracker():
    t = SteadyNoiseTracker()
    states = [t.on_level(0.0036 + (0.0001 if i % 2 else -0.0001), now=i * 0.05) for i in range(60)]
    check(all(s.is_steady_noise for s in states[18:]), "steady 0.0036 plateau detected and stays stable")
    s = t.on_level(0.18, now=61 * 0.05)
    check(not s.is_steady_noise and s.is_modulated_speech, "loud speech burst breaks plateau and is modulated")
    t.reset()
    for i in range(30):
        t.on_level(0.0002, now=10 + i * 0.05)
    check(not t.is_steady_noise, "very quiet room is not classified as audible background noise")


class _FakeBlock:
    def __init__(self, mode):
        self.mode = mode
        self.idx = 0

    def read(self):
        n = 800
        t = np.arange(n) / 16000.0
        if self.mode == "steady":
            amp = 0.05
        elif self.mode == "quiet_speech_steady":
            if self.idx < 6:
                amp = 0.003
            elif self.idx < 30:
                amp = 0.30
            else:
                amp = 0.05
        elif self.mode == "speech_from_start":
            amp = 0.30 if self.idx < 24 else 0.05
        elif self.mode == "quiet_speech_loudbed":
            if self.idx < 6:
                amp = 0.003
            elif self.idx < 30:
                amp = 0.65
            else:
                amp = 0.45
        else:
            amp = 0.003
        freq = 500 if amp > 0.12 else 220
        sig = np.clip(amp * np.sin(2 * np.pi * freq * t), -1, 1)
        self.idx += 1
        return (sig * 32767).astype(np.int16).tobytes()


def _run_recorder(mode, auto_ms=1000, max_blocks=160):
    block = _FakeBlock(mode)
    w = audio_stt.AudioRecordWorker(auto_stop_silence_ms=auto_ms, silence_threshold=0.012, min_record_ms=300)
    done = []
    w.signals.finished.connect(lambda b: done.append(b))

    class Stream:
        def __enter__(self):
            def feed():
                for _ in range(max_blocks):
                    if not w.is_recording:
                        break
                    data = block.read()
                    self.cb(data, 800, None, None)
                    time.sleep(0.002)
            self.t = threading.Thread(target=feed, daemon=True)
            self.t.start()
            return self

        def __exit__(self, *a):
            self.t.join(timeout=2)
            return False

    def make_stream(**kw):
        st = Stream()
        st.cb = kw["callback"]
        return st

    class FakeSD:
        pass

    FakeSD.RawInputStream = staticmethod(make_stream)
    original = audio_stt.sd
    audio_stt.sd = FakeSD
    try:
        w.start()
        ok = w.wait(6000)
        if not ok:
            w.stop(); w.wait(3000)
        app.processEvents(); time.sleep(0.05); app.processEvents()
    finally:
        audio_stt.sd = original
    return w, done, ok


def test_audio_recorder_steady_plateau():
    w, done, ok = _run_recorder("steady", 1000)
    check(not w.has_speech and bool(done) and not w.is_recording, "steady-only bed times out silently and has_speech=False")
    w, done, ok = _run_recorder("quiet_speech_steady", 800)
    check(w.has_speech and w._speech_detected and bool(done) and not w.is_recording, "speech then steady bed finishes with speech kept")
    w, done, ok = _run_recorder("speech_from_start", 800)
    check(w.has_speech and w._speech_detected and bool(done), "speech starting on the first block is still detected")
    w, done, ok = _run_recorder("quiet_speech_loudbed", 800)
    check(w.has_speech and w._speech_detected and bool(done) and w._steady_noise_seen, "loud steady bed after speech is detected and finalized")
    w, done, ok = _run_recorder("quiet", 800)
    ok_quiet = not w.has_speech
    if w.is_recording:
        w.stop(); w.wait(2000)
    check(ok_quiet, "quiet room has no speech")


def test_avatar_alignment_and_blinks():
    from cellium.ui.avatar import AvatarLibrary, AvatarView, widget as W
    lib = AvatarLibrary()
    check(lib.count() == 380 and not lib.errors, "all 380 expressions load")
    for gender in ["Female", "Male", "Chibi", "Detailed Female", "Detailed Male"]:
        geo_bad = []
        blink_bad = []
        for name in lib.names(gender):
            expr = lib.get(gender, name)
            by = {}
            for p in expr.points:
                by.setdefault((p.kind, p.left), []).append((p.x, p.y))
            lids_l = by.get(("eyelid", True), [])
            lids_r = by.get(("eyelid", False), [])
            if lids_l and lids_r:
                cl = (min(x for x, _ in lids_l) + max(x for x, _ in lids_l)) / 2
                cr = (min(x for x, _ in lids_r) + max(x for x, _ in lids_r)) / 2
                if abs((cl + cr) / 2 - 300.0) > 0.2:
                    geo_bad.append((name, "center", (cl + cr) / 2))
            for left in (True, False):
                lids = by.get(("eyelid", left), [])
                brows = by.get(("eyebrow", left), [])
                if lids and brows:
                    lc = (min(x for x, _ in lids) + max(x for x, _ in lids)) / 2
                    bc = (min(x for x, _ in brows) + max(x for x, _ in brows)) / 2
                    if abs(lc - bc) > 0.2:
                        geo_bad.append((name, "brow", left, lc - bc))
            v = AvatarView(expression=expr); v.resize(400, 300)
            W._ensure_cerebrium_state(v)
            base = (getattr(expr, "base_name", "") or getattr(expr, "name", "") or "").strip().lower()
            can_blink = bool(getattr(expr, "blink_enabled", True)) and base not in W._NO_BLINK_EXPRESSIONS
            if can_blink:
                v._blink_active = True
                v._blink_hold_until_ms = time.monotonic() * 1000.0 + 999999.0
                for _ in range(12):
                    W._step_cerebrium_physics_v2(v)
                geom = W._blink_geometry(expr)
                for left in (True, False):
                    if not (expr.blink_left if left else expr.blink_right):
                        continue
                    lid_bottom, gap = geom[left]
                    if gap > 0.5:
                        faded = [
                            p for p in v._particles
                            if p["kind"] in ("stem", "mid_bar", "bottom_bar")
                            and p["left"] == left
                            and p["ty"] <= lid_bottom + gap + 0.6
                            and p["alpha"] < 120
                        ]
                        if not faded:
                            blink_bad.append((name, "nofade", left, round(gap, 1), round(v.current_blink_offset, 1)))
            v.dispose()
        check(not geo_bad, f"{gender}: face/brow geometry aligned ({len(geo_bad)} issues)")
        check(not blink_bad, f"{gender}: blink closure starts cleanly ({len(blink_bad)} issues)")


if __name__ == "__main__":
    print("== voice gate =="); test_voice_gate_parser_and_worker()
    print("== steady noise tracker =="); test_steady_noise_tracker()
    print("== audio recorder plateau =="); test_audio_recorder_steady_plateau()
    print("== avatar alignment / blinks =="); test_avatar_alignment_and_blinks()
    print("ALL_V2612_20_TESTS_PASSED")
