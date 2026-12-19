"""Push local files into ``/kaggle/working/Uploads`` on the live box.

The transfer is a tar stream piped straight into ``ssh``'s stdin: folders,
permissions and multi-GB files travel in one pass, and the GUI gets real byte
progress while it happens.

Everything lands in ``/kaggle/working/Uploads``:

* ``/kaggle/working`` is the working directory of the OpenCode session on the
  box, so the agent can read a dropped file the moment the transfer ends.
* Kaggle saves ``/kaggle/working`` as the notebook version output, so uploads
  also come back with the next session's restore.
"""

from __future__ import annotations

import os
import shlex
import subprocess
import threading
import time
from pathlib import Path
from typing import Callable, Sequence

from .errors import KcolabError

#: Where every drop lands. Kept inside /kaggle/working so it is persisted.
REMOTE_DIR = "/kaggle/working/Uploads"

#: Read size for the tar -> ssh pipe (also the cancel granularity).
CHUNK = 1 << 20

#: Do not spam the GUI thread more than this often.
PROGRESS_INTERVAL = 0.18

ProgressFn = Callable[[str, int, int], None]
LogFn = Callable[[str], None]


class UploadCancelled(KcolabError):
    def __init__(self) -> None:
        super().__init__(
            "Upload cancelled.",
            "Nothing is half-written on the box; drop the files again whenever you like.",
        )


def human_bytes(count: float) -> str:
    value = float(count)
    for unit in ("B", "KB", "MB", "GB"):
        if value < 1024:
            return f"{value:.0f} {unit}" if unit == "B" else f"{value:.1f} {unit}"
        value /= 1024
    return f"{value:.2f} TB"


def _total_bytes(paths: Sequence[Path]) -> int:
    total = 0
    for path in paths:
        if path.is_file() or path.is_symlink():
            try:
                total += path.stat().st_size
            except OSError:
                pass
            continue
        for root, _dirs, files in os.walk(path):
            for name in files:
                try:
                    total += os.path.getsize(os.path.join(root, name))
                except OSError:
                    pass
    return total


def _ssh_argv(alias: str, command: str) -> list[str]:
    return [
        "ssh",
        "-o",
        "BatchMode=yes",
        "-o",
        "ConnectTimeout=15",
        "-o",
        "ServerAliveInterval=15",
        alias,
        command,
    ]


def _tail(proc: subprocess.Popen | None) -> str:
    if proc is None or proc.stderr is None:
        return ""
    try:
        data = proc.stderr.read()
    except (OSError, ValueError):
        return ""
    return (data or b"").decode("utf-8", "replace").strip()[-240:]


def _shut(proc: subprocess.Popen | None) -> None:
    if proc is None:
        return
    try:
        if proc.stdin is not None and not proc.stdin.closed:
            proc.stdin.close()
    except (OSError, ValueError):
        pass
    if proc.poll() is None:
        try:
            proc.kill()
        except OSError:
            pass


def _pipe(
    tar_cmd: Sequence[str],
    sink_cmd: Sequence[str],
    total: int,
    on_chunk: Callable[[int], None] | None,
    cancel: threading.Event | None,
) -> int:
    """Stream ``tar_cmd`` stdout into ``sink_cmd`` stdin; return bytes moved."""
    proc_tar: subprocess.Popen | None = None
    proc_sink: subprocess.Popen | None = None
    sent = 0
    last = 0.0
    try:
        proc_tar = subprocess.Popen(tar_cmd, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
        proc_sink = subprocess.Popen(
            list(sink_cmd),
            stdin=subprocess.PIPE,
            stdout=subprocess.DEVNULL,
            stderr=subprocess.PIPE,
        )
        buffer = bytearray(CHUNK)
        view = memoryview(buffer)
        while True:
            if cancel is not None and cancel.is_set():
                raise UploadCancelled()
            read = proc_tar.stdout.readinto(buffer)  # type: ignore[union-attr]
            if not read:
                break
            try:
                proc_sink.stdin.write(view[:read])  # type: ignore[union-attr]
                proc_sink.stdin.flush()  # type: ignore[union-attr]
            except (BrokenPipeError, ValueError) as error:
                raise KcolabError(
                    "The box stopped accepting the upload.",
                    _tail(proc_sink) or str(error),
                ) from error
            sent += read
            now = time.monotonic()
            if on_chunk is not None and now - last >= PROGRESS_INTERVAL:
                last = now
                on_chunk(sent)

        try:
            proc_sink.stdin.close()  # type: ignore[union-attr]
        except (OSError, ValueError):
            pass

        sink_error = _tail(proc_sink)
        tar_error = _tail(proc_tar)
        sink_code = proc_sink.wait(timeout=600)
        tar_code = proc_tar.wait(timeout=60)

        if sink_code != 0:
            raise KcolabError(
                "The box refused the upload.",
                sink_error or f"ssh exited with {sink_code}",
            )
        if tar_code != 0:
            raise KcolabError(
                "A local file could not be read.",
                tar_error or f"tar exited with {tar_code}",
            )
        if on_chunk is not None:
            on_chunk(sent)
        del total  # kept in the signature for symmetry with the callers
        return sent
    finally:
        _shut(proc_sink)
        _shut(proc_tar)


def count_remote(alias: str, dest: str = REMOTE_DIR, timeout: int = 25) -> int:
    """How many entries sit in ``dest`` right now."""
    command = f"ls -1A {shlex.quote(dest)} 2>/dev/null | wc -l"
    try:
        proc = subprocess.run(
            _ssh_argv(alias, command), capture_output=True, timeout=timeout
        )
    except (OSError, subprocess.SubprocessError):
        return 0
    text = (proc.stdout or b"").decode("utf-8", "replace").strip()
    return int(text) if text.isdigit() else 0


def push(
    alias: str,
    paths: Sequence[str | Path],
    *,
    dest: str = REMOTE_DIR,
    on_progress: ProgressFn | None = None,
    on_log: LogFn | None = None,
    cancel: threading.Event | None = None,
) -> dict:
    """Upload ``paths`` into ``dest`` on ``alias`` (defaults to ``/Uploads/``).

    Returns ``{"items", "bytes", "remote", "names"}``. A single tar stream per
    top-level item keeps directory structure intact and skips the ``scp``
    round-trips that make big folders crawl.
    """
    if not alias:
        raise KcolabError(
            "No box is attached.",
            "Launch a box, then drop files onto /Uploads/.",
        )

    target = dest.rstrip("/") or "/"
    items = [Path(str(path)).expanduser() for path in paths]
    items = [path for path in items if path.exists()]
    if not items:
        raise KcolabError(
            "Nothing to upload.",
            "Those paths do not exist any more.",
        )

    say = on_log or (lambda _line: None)
    total = _total_bytes(items)
    say(f"Uploading {len(items)} item(s) → {target} ({human_bytes(total)})…")

    remote_cmd = (
        f"mkdir -p {target} && "
        f"exec tar -xf - -C {target} --no-same-owner --overwrite"
    )
    sink = _ssh_argv(alias, remote_cmd)

    sent_total = 0
    for path in items:
        if cancel is not None and cancel.is_set():
            raise UploadCancelled()
        base = sent_total
        name = path.name or str(path)
        item_bytes = _total_bytes([path])

        def chunk(
            sent: int,
            _base: int = base,
            _name: str = name,
            _cap: int = item_bytes,
        ) -> None:
            if on_progress is not None:
                # tar adds headers/padding, so clamp to the payload size: the
                # bar then lands on 100% exactly once the tar stream closes.
                on_progress(_name, _base + min(sent, _cap), total)

        tar_cmd = ["tar", "-cf", "-", "-C", str(path.parent), "--", path.name]
        say(f"→ {name} …")
        sent_total += _pipe(tar_cmd, sink, total, chunk, cancel)

    remote = count_remote(alias, target)
    say(
        f"Done: {len(items)} item(s), {human_bytes(sent_total)} in "
        f"{target} ({remote} entries on the box)."
    )
    return {
        "items": len(items),
        "bytes": sent_total,
        "remote": remote,
        "names": [path.name or str(path) for path in items],
    }
