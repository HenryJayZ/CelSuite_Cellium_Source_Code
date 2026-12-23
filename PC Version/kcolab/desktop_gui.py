"""Optional on-demand Linux desktop inside the Kaggle box (noVNC).

The box is a headless container, but it is a real Ubuntu root filesystem, so a
lightweight desktop can be installed *only when asked for*:

* Xvfb virtual display + openbox window manager + xterm/pcmanfm/lxpanel
* x11vnc bound to 127.0.0.1 + noVNC/websockify on 127.0.0.1:6080
* KCT forwards the web port over its existing SSH tunnel and opens the browser

Nothing is installed at boot - a fresh box stays fast. The whole install runs
in a tmux session (``kcdesk``) on the box so it survives a terminal detach.
"""

from __future__ import annotations

import json
import shlex
from typing import Callable

from . import sshcfg

DESKTOP_DIR = "/kaggle/working/.kcolab/desktop"
MANAGER_PATH = DESKTOP_DIR + "/kcdesk.py"
WEB_PORT = 6080
LOCAL_PORT = 16080
TMUX = "kcdesk"

BOX_SCRIPT = r'''#!/usr/bin/env python3
# KColab cloud desktop manager - generated, do not edit.
import json
import os
import pathlib
import shutil
import subprocess
import sys
import time

WORK = pathlib.Path("/kaggle/working/.kcolab/desktop")
WORK.mkdir(parents=True, exist_ok=True)
DISPLAY = ":99"
PACKAGES = (
    "xvfb x11vnc novnc websockify openbox xterm pcmanfm lxpanel dbus-x11 "
    "fonts-dejavu-core"
).split()
RUN_SH = WORK / "run.sh"
LOG = WORK / "desktop.log"


def log(message):
    line = time.strftime("%H:%M:%S") + " " + str(message)
    with LOG.open("a", encoding="utf-8") as handle:
        handle.write(line + "\n")
    print(message, flush=True)


def run(cmd, timeout=None):
    log("$ " + " ".join(cmd))
    return subprocess.run(cmd, timeout=timeout)


def installed():
    return all(shutil.which(binary) for binary in ("Xvfb", "x11vnc", "websockify", "openbox", "xterm"))


def install():
    if installed():
        log("desktop packages already installed")
        return 0
    env = dict(os.environ)
    env["DEBIAN_FRONTEND"] = "noninteractive"
    log("apt-get update…")
    if subprocess.run(["apt-get", "update"], env=env).returncode != 0:
        return 1
    log("installing a lightweight desktop (first time only, ~250 MB)…")
    return subprocess.run(
        ["apt-get", "install", "-y", "--no-install-recommends"] + PACKAGES,
        env=env,
    ).returncode


def running():
    try:
        if subprocess.run(["tmux", "has-session", "-t", "kcdesk"],
                          stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL).returncode != 0:
            return False
    except OSError:
        return False
    import socket
    try:
        with socket.create_connection(("127.0.0.1", 6080), timeout=2):
            return True
    except OSError:
        return False


def start():
    if not installed():
        log("desktop packages are not installed yet")
        return 2
    RUN_SH.write_text(r"""#!/bin/bash
cd /kaggle/working/.kcolab/desktop
export DISPLAY=:99
pkill -f 'Xvfb :9[9]' 2>/dev/null
pkill -f 'x11vnc .*590[0]' 2>/dev/null
pkill -f 'websockify .*608[0]' 2>/dev/null
sleep 0.3
Xvfb :99 -screen 0 1440x900x24 -nolisten tcp &
sleep 1
openbox &
xterm -geometry 110x30+70+70 -title "KCT Cloud Desktop" &
pcmanfm &
lxpanel &
x11vnc -display :99 -rfbport 5900 -forever -shared -localhost -nopw -quiet &
websockify --web=/usr/share/novnc 6080 127.0.0.1:5900 &
wait
""", encoding="utf-8")
    RUN_SH.chmod(0o755)
    subprocess.run(["tmux", "kill-session", "-t", "kcdesk"],
                   stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    subprocess.run(["tmux", "new-session", "-d", "-s", "kcdesk", "bash", str(RUN_SH)],
                   check=False)
    for _ in range(20):
        time.sleep(0.5)
        if running():
            log("desktop is running")
            return 0
    log("desktop started, but the web port is not answering yet (check logs)")
    return 3


def stop():
    subprocess.run(["tmux", "kill-session", "-t", "kcdesk"],
                   stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    for pattern in ("Xvfb :9[9]", "x11vnc .*590[0]", "websockify .*608[0]", "openbox", "lxpanel"):
        subprocess.run(["pkill", "-f", pattern], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    log("desktop stopped")
    return 0


def status():
    print("KCODESK_STATUS " + json.dumps({
        "installed": installed(),
        "running": running(),
        "url": "http://127.0.0.1:6080/vnc.html?autoconnect=1&resize=scale",
    }), flush=True)
    return 0


if __name__ == "__main__":
    action = (sys.argv[1] if len(sys.argv) > 1 else "status").lower()
    if action == "install":
        sys.exit(install())
    if action == "start":
        sys.exit(start())
    if action == "stop":
        sys.exit(stop())
    sys.exit(status())
'''


def _install_manager(alias: str) -> None:
    result = sshcfg.run_ssh(
        alias,
        f"mkdir -p {shlex.quote(DESKTOP_DIR)} && cat > {shlex.quote(MANAGER_PATH)}",
        timeout=60,
        data=BOX_SCRIPT.encode("utf-8"),
    )
    if result.returncode != 0:
        detail = (result.stderr or b"").decode("utf-8", "replace")[-240:]
        from .errors import KcolabError
        raise KcolabError("Could not install the cloud desktop helper.", detail)


def _run_manager(alias: str, action: str, timeout: float = 60) -> str:
    _install_manager(alias)
    result = sshcfg.run_ssh(
        alias,
        f"python3 {shlex.quote(MANAGER_PATH)} {shlex.quote(action)}",
        timeout=timeout,
    )
    out = (result.stdout or b"").decode("utf-8", "replace")
    err = (result.stderr or b"").decode("utf-8", "replace")
    return (out + "\n" + err).strip()


def status(alias: str) -> dict:
    text = _run_manager(alias, "status", timeout=90)
    for line in text.splitlines():
        if line.startswith("KCODESK_STATUS "):
            try:
                data = json.loads(line.split(" ", 1)[1])
                if isinstance(data, dict):
                    return data
            except ValueError:
                pass
    return {"installed": False, "running": False, "url": "", "raw": text[-400:]}


def install(alias: str, on_log: Callable[[str], None] | None = None) -> bool:
    say = on_log or (lambda _message: None)
    say("Installing the optional cloud desktop on the box (first time only)…")
    text = _run_manager(alias, "install", timeout=1800)
    for line in text.splitlines()[-40:]:
        say(line)
    return status(alias).get("installed", False)


def start(alias: str, on_log: Callable[[str], None] | None = None) -> bool:
    say = on_log or (lambda _message: None)
    text = _run_manager(alias, "start", timeout=180)
    for line in text.splitlines()[-20:]:
        say(line)
    return bool(status(alias).get("running"))


def stop(alias: str, on_log: Callable[[str], None] | None = None) -> bool:
    say = on_log or (lambda _message: None)
    text = _run_manager(alias, "stop", timeout=90)
    for line in text.splitlines()[-10:]:
        say(line)
    return not status(alias).get("running")
