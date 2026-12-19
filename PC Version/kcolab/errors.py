"""The one error users are expected to read."""

from __future__ import annotations


class KcolabError(RuntimeError):
    """A failure with a short message and an optional next step."""

    def __init__(self, message: str, hint: str = "") -> None:
        super().__init__(message)
        self.hint = hint

    def pretty(self) -> str:
        return f"{self} — {self.hint}" if self.hint else str(self)
