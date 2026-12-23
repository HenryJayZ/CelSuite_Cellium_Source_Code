"""Background-AI voice transcript gate for the desktop app.

The microphone keeps listening and the STT engine keeps transcribing, but a
short one-word classification call checks the candidate against recent chat
context before any words appear in the composer or get sent. Fails open when
the active model is offline/unreachable so speech input never dies.
"""

from __future__ import annotations

import re

from PySide6.QtCore import QObject, QThread, Signal

from . import chat_api


class VoiceGateSignals(QObject):
    decided = Signal(bool)


def clean_voice_text(text) -> str:
    cleaned = re.sub(r"\s+", " ", str(text or "")).strip()
    return cleaned.strip('"').strip("'")


def parse_verdict(raw) -> bool | None:
    verdict = str(raw or "").strip().upper()
    if verdict.startswith("ACCEPT"):
        return True
    if verdict.startswith("REJECT"):
        return False
    if "REJECT" in verdict and "ACCEPT" not in verdict:
        return False
    if "ACCEPT" in verdict and "REJECT" not in verdict:
        return True
    return None


class VoiceGateWorker(QThread):
    """One background classification request; emits True only when safe."""

    def __init__(self, settings, provider, model, transcript, context="", parent=None):
        super().__init__(parent)
        self.setObjectName("cellium-voice-gate")
        self.signals = VoiceGateSignals()
        self.settings = dict(settings or {})
        try:
            timeout = int(self.settings.get("network_timeout", 6) or 6)
        except (TypeError, ValueError):
            timeout = 6
        # Keep the gate snappy; the mic stays responsive even on slow links.
        self.settings["network_timeout"] = max(2, min(timeout, 6))
        self.settings["network_max_retries"] = 1
        self.provider = str(provider or "").strip()
        self.model = str(model or "").strip()
        self.transcript = clean_voice_text(transcript)
        self.context = str(context or "").strip()

    def run(self):
        approved = True
        try:
            if not self.transcript:
                approved = False
            elif not self.provider or not self.model:
                approved = True
            else:
                prompt = (
                    "You are a strict microphone noise gate for a private AI chat app. "
                    "Decide if CANDIDATE is meaningful speech from the user intended for the assistant, "
                    "or background noise/music/TV/lyrics/random text that does not make sense. "
                    "Use CONTEXT only to judge whether the candidate is a plausible user reply. "
                    "Accept short valid replies such as yes, no, stop, continue, names, numbers, or questions. "
                    "Reject song lyrics, TV dialogue, repeated gibberish, and transcript fragments that make no sense.\n"
                )
                if self.context:
                    prompt += "CONTEXT:\n" + self.context[:900] + "\n"
                prompt += (
                    "CANDIDATE: \"" + self.transcript[:500].replace('"', "'") + "\"\n"
                    "Reply with exactly one word: ACCEPT or REJECT."
                )
                raw = chat_api.complete_chat(
                    self.settings,
                    [{"role": "user", "content": prompt}],
                    self.provider,
                    self.model,
                    temperature=0.0,
                    max_tokens=8,
                )
                verdict = parse_verdict(raw)
                approved = True if verdict is None else bool(verdict)
                print(f"[VoiceGate] {self.provider}/{self.model}: "
                      f"{'ACCEPT' if approved else 'REJECT'} {self.transcript[:60]!r}")
        except Exception as exc:
            print(f"[VoiceGate] unavailable ({type(exc).__name__}: {exc}); accepting fail-open")
            approved = True
        try:
            self.signals.decided.emit(bool(approved))
        except RuntimeError:
            pass
