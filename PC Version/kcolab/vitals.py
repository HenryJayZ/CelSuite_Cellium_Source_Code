"""Live resource sampling for the Kaggle box.

One SSH call runs a tiny script that reads ``/proc`` (CPU delta, memory, uptime),
``shutil.disk_usage`` for the working directory and ``nvidia-smi`` when a GPU is
present. It returns a single JSON sample the UI can sparkline.
"""

from __future__ import annotations

import base64
import json
import shlex
import subprocess

from .errors import KcolabError

_SCRIPT = r'''
import json, os, shutil, subprocess, time


def read(path):
    try:
        with open(path) as handle:
            return handle.read()
    except OSError:
        return ""


def cpu_times():
    line = read("/proc/stat").splitlines()
    if not line:
        return 0, 1
    values = [int(value) for value in line[0].split()[1:9]]
    idle = values[3] + (values[4] if len(values) > 4 else 0)
    return idle, sum(values)


def cpu_percent():
    idle1, total1 = cpu_times()
    time.sleep(0.25)
    idle2, total2 = cpu_times()
    delta = total2 - total1
    if delta <= 0:
        return 0.0
    busy = 1 - (idle2 - idle1) / delta
    return round(max(0.0, min(100.0, busy * 100)), 1)


def memory():
    info = {}
    for line in read("/proc/meminfo").splitlines():
        key, _, rest = line.partition(":")
        parts = rest.strip().split()
        if parts:
            info[key] = int(parts[0])
    total = info.get("MemTotal", 0) * 1024
    available = info.get("MemAvailable", info.get("MemFree", 0)) * 1024
    used = max(0, total - available)
    return {
        "total": total,
        "used": used,
        "percent": round(used * 100 / total, 1) if total else 0.0,
    }


def disk(path):
    try:
        usage = shutil.disk_usage(path)
    except OSError:
        return {"total": 0, "used": 0, "percent": 0.0}
    return {
        "total": usage.total,
        "used": usage.used,
        "percent": round(usage.used * 100 / usage.total, 1) if usage.total else 0.0,
    }


def gpu():
    try:
        proc = subprocess.run(
            [
                "nvidia-smi",
                "--query-gpu=name,utilization.gpu,memory.used,memory.total,temperature.gpu",
                "--format=csv,noheader,nounits",
            ],
            capture_output=True,
            timeout=6,
        )
    except (OSError, subprocess.SubprocessError):
        return []
    rows = []
    for line in proc.stdout.decode("utf-8", "replace").splitlines():
        parts = [part.strip() for part in line.split(",")]
        if len(parts) < 5:
            continue
        try:
            rows.append(
                {
                    "name": parts[0],
                    "util": float(parts[1]),
                    "mem_used": int(float(parts[2])) * 1048576,
                    "mem_total": int(float(parts[3])) * 1048576,
                    "temp": int(float(parts[4])),
                }
            )
        except ValueError:
            continue
    return rows


load = read("/proc/loadavg").split()
up = read("/proc/uptime").split()
print(
    json.dumps(
        {
            "ok": True,
            "time": time.time(),
            "cpu": {
                "percent": cpu_percent(),
                "cores": os.cpu_count() or 1,
                "load1": float(load[0]) if load else 0.0,
            },
            "memory": memory(),
            "disk": disk(os.environ.get("KCOLAB_VITALS_DISK") or "/kaggle/working"),
            "gpu": gpu(),
            "uptime": float(up[0]) if up else 0.0,
        }
    )
)
'''

_SCRIPT_B64 = base64.b64encode(_SCRIPT.encode("utf-8")).decode("ascii")


def sample(alias: str, timeout: int = 45) -> dict:
    """One resource sample from the box."""
    if not alias:
        raise KcolabError("No box is attached.", "Launch a Kaggle box first.")
    code = "import base64;exec(base64.b64decode('%s'))" % _SCRIPT_B64
    try:
        proc = subprocess.run(
            [
                "ssh",
                "-o",
                "BatchMode=yes",
                "-o",
                "ConnectTimeout=10",
                "-o",
                "ServerAliveInterval=15",
                alias,
                "python3 -c " + shlex.quote(code),
            ],
            capture_output=True,
            timeout=timeout,
        )
    except (OSError, subprocess.SubprocessError) as error:
        raise KcolabError(f"Lost the connection to the box: {error}") from error
    raw = (proc.stdout or b"").decode("utf-8", "replace").strip()
    if not raw:
        detail = (proc.stderr or b"").decode("utf-8", "replace").strip()[-240:]
        raise KcolabError("The box did not answer the vitals request.", detail)
    try:
        payload = json.loads(raw.splitlines()[-1])
    except ValueError as error:
        raise KcolabError("The box sent unreadable vitals.", raw[-200:]) from error
    if not payload.get("ok"):
        raise KcolabError(payload.get("error") or "The vitals sample failed.")
    return payload


def human_rate(value: float) -> str:
    return f"{value:.1f}%"


def human_uptime(seconds: float) -> str:
    seconds = max(0, int(seconds))
    days, rest = divmod(seconds, 86400)
    hours, rest = divmod(rest, 3600)
    minutes = rest // 60
    if days:
        return f"{days}d {hours}h"
    if hours:
        return f"{hours}h {minutes}m"
    return f"{minutes}m"
