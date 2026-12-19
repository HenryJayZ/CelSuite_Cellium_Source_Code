"""Open the user's real terminal on the box (the TUI needs a real PTY)."""

from __future__ import annotations

import shutil
import subprocess
import sys

from .errors import KcolabError


def open_terminal(alias: str) -> tuple[bool, str]:
    command = f"ssh {alias}"
    if not alias:
        raise KcolabError("No box alias yet.", "Launch a box first.")

    if sys.platform == "darwin":
        script = f'tell application "Terminal" to do script "{command}"'
        subprocess.Popen(["osascript", "-e", script])
        return True, command

    candidates = [
        ("x-terminal-emulator", ["x-terminal-emulator", "-e", "bash", "-lc", command]),
        ("gnome-terminal", ["gnome-terminal", "--", "bash", "-lc", command]),
        ("konsole", ["konsole", "-e", "bash", "-lc", command]),
        ("xfce4-terminal", ["xfce4-terminal", "-e", f"bash -lc '{command}'"]),
        ("xterm", ["xterm", "-e", "bash", "-lc", command]),
    ]
    for binary, argv in candidates:
        if shutil.which(binary):
            subprocess.Popen(argv)
            return True, command
    return False, command
