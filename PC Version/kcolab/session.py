"""Boot, rediscover, stop and inspect a Kaggle box.

The box is a private *script* kernel run with SAVE_AND_RUN_ALL. Its first cell
installs sshd + cloudflared, prints a ready marker, then sleeps for the chosen
number of hours. A live SSE log stream is how the hostname comes back home.

Mechanics inspired by the MIT-licensed kdev project.
"""

from __future__ import annotations

import json
import os
import re
import shutil
import subprocess
import sys
import threading
import time
from dataclasses import asdict, dataclass
from typing import Callable

from . import (
    api,
    auth,
    bootstrap,
    browser_lane,
    checkpoint,
    cloudflared,
    config,
    opencode_sync,
    paths,
    persistence,
    sshcfg,
    tailscale,
)
from .errors import KcolabError

PLACEHOLDER = bootstrap.PLACEHOLDER

STAGE_RE = re.compile(r"KCOLAB_STAGE (\w+)")
READY_RE = re.compile(
    r"KCOLAB_READY host=(\S+)(?:\s+port=(\d+))?(?:\s+tunnel=(\w+))?"
)
URL_RE = re.compile(r"KCOLAB_READY url=(\S+) tunnel=sshx")
TAILSCALE_AUTH_RE = re.compile(r"KCOLAB_TAILSCALE_AUTH url=(\S+)")
SESSION_RE = re.compile(r"KCOLAB_SESSION id=(\d+)")

STAGE_TEXT = {
    "save": "validating the notebook",
    "boot": "container starting",
    "sshd": "installing sshd",
    "env": "installing system packages",
    "tools": "installing CLI tools",
    "tunnel": "opening the tunnel",
    "sync": "syncing your config",
    "ready": "ready",
}

READY_TIMEOUT = 1800
#: Interactive sessions have the same 12 h cap as batch CPU runs.
INTERACTIVE_HOURS = 12.0
#: How long a pushed run may sit in Kaggle's scheduler before we give up.
#: Kaggle's queue is platform-wide; 12 h matches the longest free session.
QUEUE_TIMEOUT = 12 * 3600
SAVE_TIMEOUT = 240
STATE_VERSION = 1


@dataclass
class LiveSession:
    host: str
    version: str = ""
    session_id: str = ""
    started_at: float = 0.0
    hours: float = 9.0
    accelerator: str = ""
    alias: str = "kaggle-box"
    port: int = 0
    tunnel: str = "cloudflare"
    url: str = ""
    #: "interactive" for the editor CPU lane, "batch" for SAVE_AND_RUN_ALL.
    lane: str = "batch"

    @property
    def ends_at(self) -> float:
        return self.started_at + self.hours * 3600 - 120

    @property
    def seconds_left(self) -> float:
        return max(0.0, self.ends_at - time.time())

    def to_dict(self) -> dict:
        return asdict(self)


def load_state() -> LiveSession | None:
    if not paths.STATE_PATH.exists():
        return None
    try:
        raw = json.loads(paths.STATE_PATH.read_text())
        if int(raw.get("state_version") or 0) != STATE_VERSION:
            return None
        return LiveSession(**{k: v for k, v in raw.items() if k in LiveSession.__dataclass_fields__})
    except (OSError, ValueError, TypeError):
        return None


def save_state(live: LiveSession) -> None:
    paths.ensure_dirs()
    payload = {"state_version": STATE_VERSION, **live.to_dict()}
    tmp = paths.STATE_PATH.with_name(paths.STATE_PATH.name + ".tmp")
    fd = os.open(tmp, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
    with os.fdopen(fd, "w", encoding="utf-8") as handle:
        json.dump(payload, handle, indent=2)
    os.chmod(tmp, 0o600)
    tmp.replace(paths.STATE_PATH)


def clear_state() -> None:
    paths.STATE_PATH.unlink(missing_ok=True)


def save_pending(
    slug: str, version: str, hours: float, accelerator: str, run_id: int = 0
) -> None:
    """Remember a pushed run before its tunnel exists.

    Without this, closing the app (or its boot timeout) loses the queue
    position and the next Launch click pushes another version.
    """
    paths.ensure_dirs()
    payload = {
        "state_version": STATE_VERSION,
        "slug": slug,
        "version": version,
        "hours": float(hours),
        "accelerator": accelerator or "",
        "run_id": int(run_id or 0),
        "requested_at": time.time(),
    }
    tmp = paths.PENDING_PATH.with_name(paths.PENDING_PATH.name + ".tmp")
    fd = os.open(tmp, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
    with os.fdopen(fd, "w", encoding="utf-8") as handle:
        json.dump(payload, handle, indent=2)
    os.chmod(tmp, 0o600)
    tmp.replace(paths.PENDING_PATH)


def load_pending() -> dict | None:
    if not paths.PENDING_PATH.exists():
        return None
    try:
        raw = json.loads(paths.PENDING_PATH.read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return None
    if not isinstance(raw, dict) or not raw.get("slug") or not raw.get("version"):
        return None
    try:
        raw["hours"] = float(raw.get("hours") or 9.0)
        raw["run_id"] = int(raw.get("run_id") or 0)
        raw["requested_at"] = float(raw.get("requested_at") or 0.0)
    except (TypeError, ValueError):
        return None
    return raw


def clear_pending() -> None:
    paths.PENDING_PATH.unlink(missing_ok=True)


def pending_run(cfg: config.Config) -> dict | None:
    """The queued/booting run this app already pushed, if any."""
    item = load_pending()
    if not item:
        return None
    if cfg.notebook and item.get("slug") != cfg.notebook:
        clear_pending()
        return None
    if not auth.signed_in(cfg.active):
        return item

    status = ""
    try:
        status = api.session_status(
            auth.creds(cfg.active), item["slug"], item["version"]
        ).get("status", "")
    except api.KaggleError:
        status = ""

    item["status"] = status or "QUEUED"
    if status in api.ENDED_STATES:
        clear_pending()
        return None
    if status and status not in api.LIVE_STATES and status != api.SAVING:
        clear_pending()
        return None
    if not status and time.time() - float(item.get("requested_at") or 0) > 900:
        clear_pending()
        return None
    return item


def _title(slug: str) -> str:
    leaf = slug.split("/")[-1].replace("-", " ").strip()
    return leaf.title() or "KColab Box"


def ensure_notebook(cfg: config.Config, creds: api.Creds) -> str:
    username = cfg.profile().username or creds.username
    if not username:
        raise KcolabError("Kaggle username is unknown.", "Sign in first.")

    if cfg.notebook:
        try:
            meta = api.get_kernel(creds, cfg.notebook)
            cfg.notebook_id = int(meta.get("id") or 0)
            return cfg.notebook
        except api.KaggleError as error:
            # Kaggle answers 403 (not 404) for a private slug that does not
            # exist yet. For our own slug that simply means "create it".
            owner = cfg.notebook.split("/", 1)[0]
            if error.status == 403 and owner.lower() != username.lower():
                raise KcolabError(
                    f"Kaggle denied access to {cfg.notebook}.",
                    "Use a notebook your signed-in account owns, or clear the field.",
                ) from error
            if error.status not in {403, 404}:
                raise
            cfg.notebook = ""

    slug = cfg.notebook or f"{username}/{config.slugify('kcolab-box')}"
    try:
        meta = api.get_kernel(creds, slug)
    except api.KaggleError as error:
        if error.status not in {403, 404}:
            raise
        meta = {}
    if not meta.get("id"):
        try:
            api.save_kernel(
                creds,
                slug=slug,
                title=_title(slug),
                source=PLACEHOLDER,
                machine_shape=None,
                timeout_seconds=600,
                run=False,
            )
        except api.KaggleError as error:
            raise KcolabError(f"Could not create {slug}: {error}") from error
        meta = api.get_kernel(creds, slug)

    cfg.notebook = slug
    cfg.notebook_id = int(meta.get("id") or 0)
    config.save(cfg)
    return slug


def _summarise(response: dict) -> str:
    """A safe one-line digest of Kaggle's SaveKernel reply (never the source)."""
    bits = []
    for key in ("versionNumber", "ref", "status", "kernelSessionId", "versionLabel"):
        value = response.get(key)
        if value not in (None, ""):
            bits.append(f"{key}={value}")
    return ", ".join(bits) or "no details"


def _wait_start(
    creds: api.Creds,
    slug: str,
    version: str,
    *,
    timeout: float = 90.0,
    on_log: Callable[[str], None] | None = None,
) -> str:
    """Return the live session state, or "" when Kaggle never created a run."""
    deadline = time.monotonic() + timeout
    seen = ""
    while time.monotonic() < deadline:
        try:
            state = api.session_status(creds, slug, version).get("status", "")
        except api.KaggleError as error:
            if error.status not in {0, 404, 429, 500, 502, 503, 504}:
                raise
            state = ""
        if state and state != seen:
            seen = state
            if on_log is not None and state in api.LIVE_STATES:
                on_log(f"session {version}: {state}")
        if state in api.LIVE_STATES:
            return state
        if state in api.ENDED_STATES:
            return ""
        time.sleep(3)
    return ""


def _wait_version(
    creds: api.Creds, slug: str, before: int, timeout: float = 45, known: int = 0
) -> str:
    if known > before:
        return f"v{known}"
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        current = api.current_version(creds, slug)
        if current > before:
            return f"v{current}"
        time.sleep(2)
    return f"v{before + 1}"


def await_ready(
    creds: api.Creds,
    slug: str,
    version: str,
    deadline: float,
    on_log: Callable[[str], None],
    on_stage: Callable[[str], None],
    *,
    queue_timeout: float | None = None,
    cancel: threading.Event | None = None,
    sid_hint: str = "",
) -> tuple[str, int, str, str, str]:
    sid = sid_hint
    started = time.monotonic()
    opened_auth: set[str] = set()
    queue_deadline = started + queue_timeout if queue_timeout else deadline
    boot_deadline = 0.0
    last_beat = 0.0
    announced = ""
    queue_hint = 0.0
    running_logged = False

    def _status() -> str:
        try:
            return api.session_status(creds, slug, version).get("status", "")
        except api.KaggleError as error:
            if error.status not in {0, 404, 429, 500, 502, 503, 504}:
                raise
            return ""

    while True:
        if cancel is not None and cancel.is_set():
            raise KcolabError(
                "Queue wait cancelled.",
                "Kaggle may still hold the run; clear it from the notebook's Sessions tab.",
            )
        now = time.monotonic()
        effective = boot_deadline or queue_deadline
        if now >= effective:
            if boot_deadline:
                raise KcolabError(
                    "Timed out waiting for the Kaggle tunnel (30 min after the VM started).",
                    f"Check the run at kaggle.com/code/{slug}.",
                )
            raise KcolabError(
                "Kaggle never allocated a machine within the queue timeout.",
                "Kaggle's free-compute queue is platform-wide and can take hours or days. "
                f"The run is still on Kaggle at kaggle.com/code/{slug}; stop it there if you "
                "want to leave the queue.",
            )
        try:
            for line in api.stream_logs(creds, slug, version, wait_seconds=30, idle=25):
                text = line.rstrip()
                if not text:
                    continue
                found = TAILSCALE_AUTH_RE.search(text)
                if found:
                    url = found.group(1)
                    if url not in opened_auth:
                        opened_auth.add(url)
                        on_log(
                            "Tailscale sign-in needed on the box - opening a new browser tab. "
                            "Approve it there and CelStudio will continue automatically."
                        )
                        opened = tailscale.open_url(url)
                        if not opened:
                            on_log(
                                "If the browser did not open, visit this Tailscale "
                                f"sign-in URL: {url}"
                            )
                    continue
                found = STAGE_RE.search(text)
                if found:
                    key = found.group(1)
                    on_stage(key)
                    if key != announced:
                        announced = key
                        on_log(f"box · {STAGE_TEXT.get(key, key)}")
                found = SESSION_RE.search(text)
                if found:
                    sid = found.group(1)
                found = URL_RE.search(text)
                if found:
                    state = _status()
                    if state in api.LIVE_STATES or state in ("", "UNKNOWN"):
                        return "", 0, sid, "sshx", found.group(1)
                    on_log(f"Browser terminal ready, but the session is {state}; still waiting…")
                    continue

                found = READY_RE.search(text)
                if found:
                    state = _status()
                    if state in api.LIVE_STATES or state in ("", "UNKNOWN"):
                        host = found.group(1)
                        port = int(found.group(2) or 0)
                        tunnel = found.group(3) or ("cloudflare" if not port else "bore")
                        return host, port, sid, tunnel, ""
                    on_log(f"Tunnel announced, but the session is {state}; still waiting…")
                else:
                    on_log(text)
        except api.KaggleError as error:
            queued = error.status == 400 and (
                "Live logs are not available" in str(error)
                or "FAILED_PRECONDITION" in str(error)
            )
            if not queued and error.status not in {0, 404, 429, 500, 502, 503, 504}:
                raise
            if not queued:
                on_log(f"log stream: {error}")

        state = _status()
        if state == "RUNNING" and not boot_deadline and queue_timeout is not None:
            boot_deadline = time.monotonic() + READY_TIMEOUT
            if not running_logged:
                running_logged = True
                on_log("Kaggle allocated a machine - the box is booting now.")
        if state in api.ENDED_STATES:
            raise KcolabError(
                f"The box ended before its tunnel was ready ({state}).",
                f"Open kaggle.com/code/{slug} and read the run log.",
            )
        if state == "QUEUED":
            when = time.monotonic()
            if not queue_hint:
                queue_hint = when + 120
            elif when >= queue_hint:
                on_log(
                    "Kaggle's queue is platform-wide and busy - your run keeps its place. "
                    "The app will attach automatically when a VM frees up; do not launch another box."
                )
                queue_hint = when + 600
        now = time.monotonic()
        beat_every = 15 if now - started < 120 else 60
        if now - last_beat >= beat_every:
            last_beat = now
            elapsed = int(now - started)
            stage = STAGE_TEXT.get(announced, announced or "no stage marker yet")
            on_log(
                f"[{elapsed // 60:02d}:{elapsed % 60:02d}] {state or 'NO SESSION'}"
                f" · {stage} · kernel id {sid or '?'}"
            )
        time.sleep(15 if state == "QUEUED" else 2)


def start(
    cfg: config.Config,
    accelerator: str,
    hours: float,
    *,
    on_stage: Callable[[str], None],
    on_log: Callable[[str], None],
    cancel: threading.Event | None = None,
) -> LiveSession:
    paths.ensure_dirs()
    _checkpoint_repo = config.resolve_checkpoint_repo(cfg)
    if _checkpoint_repo:
        checkpoint.REPO = _checkpoint_repo
    creds = auth.creds(cfg.active)
    username = cfg.profile().username or creds.username
    if not username:
        raise KcolabError("Not signed in to Kaggle.", "Use the Sign in button first.")

    slug = ensure_notebook(cfg, creds)

    existing = live(cfg)
    if existing:
        on_log("A box is already running for this notebook - connecting to it.")
        return existing

    # A tunnel host can be briefly unreachable (laptop just woke). Never burn a
    # second session when Kaggle still reports the previous one alive.
    previous = load_state()
    if previous and previous.version:
        try:
            previous_status = api.session_status(creds, slug, previous.version).get("status", "")
        except api.KaggleError:
            previous_status = ""
        if previous_status in api.LIVE_STATES:
            on_log("Kaggle still reports your previous box alive - reconnecting.")
            return previous

    # A previous push may still be waiting in Kaggle's scheduler. Reuse that
    # run instead of burning the queue position with another version.
    queued = pending_run(cfg)
    if queued and queued.get("slug") == slug:
        version = str(queued["version"])
        hours = float(queued.get("hours") or hours)
        accelerator = str(queued.get("accelerator") or accelerator)
        before = max(0, int(version.lstrip("v") or 0) - 1)
        on_stage("boot")
        on_log(
            f"Kaggle still has {version} for this notebook - resuming that run "
            "instead of pushing a new version."
        )
    else:
        on_stage("save")
        on_log(f"Preparing {slug} …")
        before = api.current_version(creds, slug)
        public_key = sshcfg.public_key_text(cfg.ssh_key)
        hold = int(max(300, min(hours * 3600 - 120, 43000)))
        source = bootstrap.render(
            ssh_public_key=public_key,
            hold_seconds=hold,
            run_by=username,
            notebook=slug,
            install_opencode=cfg.install_opencode,
            opencode_config=json.dumps(opencode_sync.full_config(model=cfg.model)),
            opencode_auth=opencode_sync.box_auth_text(cfg.skip_opencode_zen),
            opencode_cli=opencode_sync.cli_text(),
            autostart_opencode=cfg.autostart_opencode,
            browser_tools=cfg.browser_tools,
            github_token=opencode_sync.github_token(),
            long_session=hours >= 2.0,
            checkpoint_minutes=cfg.checkpoint_minutes,
            tunnel=config.normalize_tunnel(cfg.tunnel),
            tailscale_auth_key=tailscale.load_auth_key(),
            kaggle_refresh_token=auth.refresh_token(cfg.active),
            kaggle_username=username,
        )
        try:
            response = api.save_kernel(
                creds,
                slug=slug,
                title=_title(slug),
                source=source,
                machine_shape=accelerator or None,
                timeout_seconds=hold,
                run=True,
                kernel_type="script",
            )
        except api.KaggleError as error:
            text = str(error)
            if "Maximum batch CPU session count" in text:
                raise KcolabError(
                    "Kaggle's concurrent CPU session limit is full (5 at once).",
                    "Stop an old sessions on kaggle.com, or launch a GPU box instead.",
                ) from error
            raise

        reported = 0
        if isinstance(response, dict):
            try:
                reported = int(response.get("versionNumber") or 0)
            except (TypeError, ValueError):
                reported = 0
            problem = response.get("errorDescription") or response.get("error") or ""
            if problem:
                raise KcolabError(
                    f"Kaggle refused the push: {problem}", "Check the notebook on kaggle.com."
                )
            on_log("Kaggle accepted the push (%s)." % _summarise(response))

        on_stage("boot")
        version = _wait_version(creds, slug, before, known=reported)
        on_log(f"Session {version} submitted - installing SSH and the tunnel on Kaggle…")

        run_id = 0
        try:
            run_id = int(api.get_kernel(creds, slug).get("mostRecentRunId") or 0)
        except (api.KaggleError, TypeError, ValueError):
            run_id = 0
        save_pending(slug, version, hours, accelerator, run_id)

    state = _wait_start(creds, slug, version, on_log=on_log)
    sid_hint = ""
    if queued and queued.get("slug") == slug:
        sid_hint = str(queued.get("run_id") or "")
    if not state:
        clear_pending()
        raise KcolabError(
            f"Kaggle saved {version} but no run ever started (nothing after 90 s).",
            "This is normally the batch-session cap (5 CPU runs at once) or an "
            f"unverified account. Open kaggle.com/code/{slug}/sessions, stop the old "
            "runs, then launch again.",
        )
    on_log(f"Kaggle reports the run as {state}.")
    host, port, sid, tunnel, url = await_ready(
        creds,
        slug,
        version,
        time.monotonic() + READY_TIMEOUT,
        on_log,
        on_stage,
        queue_timeout=QUEUE_TIMEOUT,
        cancel=cancel,
        sid_hint=sid_hint,
    )
    clear_pending()

    if tunnel == "sshx":
        on_stage("sync")
        on_log(f"Browser terminal ready: {url}")
        on_log("Browser-terminal mode: previous files/chats are not auto-restored in this fallback.")
    else:
        on_stage("tunnel")
        _prepare_tunnel(tunnel, on_log, cancel)
        _apply_ssh(cfg, host, port, tunnel)

        on_log("Waiting for SSH to answer…")
        if _wait_ssh(cfg.ssh_alias, timeout=120, host=host, tunnel=tunnel):
            on_log("SSH is answering.")
            _require_tailscale_online(host, tunnel)
        else:
            on_log("SSH is not answering yet; the tunnel may still be registering.")

        if _box_has_state(cfg.ssh_alias):
            on_log("The box already has persisted chats - no restore needed.")
        else:
            restored = False
            try:
                checkpoint.restore(cfg.ssh_alias, on_log)
                restored = _box_has_state(cfg.ssh_alias)
            except Exception as error:  # noqa: BLE001 - the box is usable either way
                detail = error.pretty() if isinstance(error, KcolabError) else str(error)
                on_log(f"GitHub checkpoint restore skipped: {detail}")
            if not restored and before:
                try:
                    persistence.restore_previous(creds, slug, before, cfg.ssh_alias, on_log)
                except Exception as error:  # noqa: BLE001 - the box is usable either way
                    detail = error.pretty() if isinstance(error, KcolabError) else str(error)
                    on_log(f"Previous session restore skipped: {detail}")
        try:
            persistence.seed_opencode(cfg.ssh_alias, on_log)
        except Exception as error:  # noqa: BLE001
            detail = error.pretty() if isinstance(error, KcolabError) else str(error)
            on_log(f"OpenCode chat restore skipped: {detail}")

        on_stage("sync")
        try:
            opencode_sync.push(
                cfg.ssh_alias,
                model=cfg.model,
                skip_opencode=cfg.skip_opencode_zen,
                on_log=on_log,
            )
        except Exception as error:  # noqa: BLE001 - the box is usable either way
            detail = error.pretty() if isinstance(error, KcolabError) else str(error)
            on_log(f"OpenCode config sync skipped: {detail}")

    if tunnel != "sshx" and not sshcfg.reachable(cfg.ssh_alias, timeout=8):
        _raise_if_tailscale_gone(
            host, tunnel, "while CelStudio was syncing your config"
        )
        raise KcolabError(
            "The box stopped answering while CelStudio was syncing your config.",
            "Kaggle likely ended the session (idle, memory, or a session limit). "
            "Press “↻ Restart box” in CelStudio to launch a fresh one.",
        )

    live_session = LiveSession(
        host=host or "sshx.io",
        version=version,
        session_id=sid,
        started_at=time.time(),
        hours=float(hours),
        accelerator=accelerator,
        alias=cfg.ssh_alias,
        port=port,
        tunnel=tunnel,
        url=url,
    )
    save_state(live_session)
    on_stage("ready")
    if tunnel == "sshx":
        on_log(f"Box live via sshx - open: {url}")
    else:
        target = (
            f"root@{host}"
            if tunnel in {"cloudflare", "tailscale"}
            else f"root@{host}:{port}"
        )
        on_log(f"Box live via {tunnel}: {target}  (SSH alias: {cfg.ssh_alias})")
    return live_session


def _arm_persistence(alias: str) -> None:
    """Let the box mirror OpenCode data into /kaggle/working every 2 min."""
    try:
        sshcfg.run_ssh(
            alias,
            "mkdir -p /kaggle/working/.kcolab && "
            "touch /kaggle/working/.kcolab/opencode-ready",
            timeout=30,
        )
    except (OSError, subprocess.SubprocessError):
        pass


_BOX_CHAT_COUNT_SCRIPT = r'''python3 - <<'PY'
import pathlib, sqlite3


def count(path):
    p = pathlib.Path(path)
    if not p.exists():
        return 0
    try:
        con = sqlite3.connect("file:%s?mode=ro" % p, uri=True, timeout=8)
        try:
            for table in ("session_v2", "session"):
                try:
                    row = con.execute("select count(*) from " + table).fetchone()
                    return int(row[0]) if row else 0
                except sqlite3.Error:
                    continue
            return 0
        finally:
            con.close()
    except (sqlite3.Error, OSError):
        return 0


print(
    "KCOLAB_CHATS",
    count("/root/.local/share/opencode/opencode.db"),
    count("/kaggle/working/.kcolab/opencode-data/share/opencode.db"),
)
PY'''


def _parse_box_chat_counts(output: str) -> tuple[int, int]:
    found = re.search(r"KCOLAB_CHATS\s+(\d+)\s+(\d+)", output or "")
    if not found:
        return 0, 0
    return int(found.group(1)), int(found.group(2))


def _box_chat_counts(alias: str) -> tuple[int, int]:
    """(root sessions, working-mirror sessions) currently on the box."""
    try:
        proc = sshcfg.run_ssh(alias, _BOX_CHAT_COUNT_SCRIPT, timeout=30)
    except (OSError, subprocess.SubprocessError):
        return 0, 0
    output = (proc.stdout or b"").decode("utf-8", "replace")
    return _parse_box_chat_counts(output)


def _box_has_state(alias: str) -> bool:
    """True when the box already carries real persisted OpenCode chats."""
    root_chats, mirror_chats = _box_chat_counts(alias)
    return root_chats > 0 or mirror_chats > 0


def _ensure_oc(alias: str, on_log: Callable[[str], None]) -> None:
    """Start the tmux `oc` session when the bootstrap's autostart missed it."""
    remote = (
        "tmux has-session -t oc 2>/dev/null && echo KCOLAB_OC_EXISTS || "
        "(tmux new-session -d -s oc \"cd /kaggle/working && "
        "TERM=xterm-256color COLORTERM=truecolor /root/.opencode/bin/opencode\" && "
        "echo KCOLAB_OC_STARTED)"
    )
    try:
        proc = sshcfg.run_argv(
            [
                "ssh",
                "-o",
                "BatchMode=yes",
                "-o",
                "ConnectTimeout=12",
                "-o",
                "ServerAliveInterval=15",
                "-o",
                "ServerAliveCountMax=4",
                alias,
                "bash",
                "-lc",
                remote,
            ],
            timeout=60,
        )
    except (OSError, subprocess.SubprocessError):
        return
    output = (proc.stdout or b"").decode("utf-8", "replace")
    if "KCOLAB_OC_STARTED" in output:
        on_log("OpenCode started in tmux (session `oc`).")


def start_interactive(
    cfg: config.Config,
    hours: float,
    *,
    on_stage: Callable[[str], None],
    on_log: Callable[[str], None],
    cancel: threading.Event | None = None,
) -> LiveSession:
    """Fast lane: start a CPU interactive session through the Kaggle editor."""
    paths.ensure_dirs()
    _checkpoint_repo = config.resolve_checkpoint_repo(cfg)
    if _checkpoint_repo:
        checkpoint.REPO = _checkpoint_repo
    creds = auth.creds(cfg.active)
    username = cfg.profile().username or creds.username
    if not username:
        raise KcolabError("Not signed in to Kaggle.", "Use the Sign in button first.")

    slug = ensure_notebook(cfg, creds)
    if not cfg.notebook_id:
        cfg.notebook_id = api.kernel_id(creds, slug)

    # The countdown uses the requested session length. Regenerate the notebook
    # cell when hold_seconds changes instead of nesting shorter holds each launch.
    hours = float(hours or INTERACTIVE_HOURS)
    source = ""
    try:
        source = str(api.get_kernel(creds, slug).get("source") or "")
    except (api.KaggleError, TypeError, ValueError):
        pass

    existing = live(cfg)
    if existing:
        on_log("A box is already running for this notebook - connecting to it.")
        return existing

    before = api.current_version(creds, slug)

    # A fresh notebook only holds the placeholder cell, and the editor can only
    # "Run All" what is saved. Write the boot cell before driving the browser.
    public_key = sshcfg.public_key_text(cfg.ssh_key)
    key_parts = public_key.split()
    key_marker = key_parts[1] if len(key_parts) > 1 else public_key.strip()
    hold = int(max(300, min(hours * 3600 - 120, 43000)))
    wanted_tunnel = config.normalize_tunnel(cfg.tunnel)
    ts_key_saved = tailscale.has_auth_key()
    ts_key_in_source = bool(re.search(r'"tailscale_auth_key"\s*:\s*"[^"]+"', source))
    checkpoint_interval = checkpoint.effective_interval(cfg.checkpoint_minutes)
    source_saved = False
    if (
        "KCOLAB_READY" not in source
        or not key_marker
        or key_marker not in source
        or f'"bootstrap_version": {bootstrap.BOOTSTRAP_VERSION}' not in source
        or f'"tunnel": "{wanted_tunnel}"' not in source
        or f'"browser_tools": {str(bool(cfg.browser_tools)).lower()}' not in source
        or f'"checkpoint_minutes": {checkpoint_interval}' not in source
        or f'"hold_seconds": {hold}' not in source
        or (wanted_tunnel == "tailscale" and ts_key_saved and not ts_key_in_source)
    ):
        on_stage("save")
        on_log(f"Saving the box cell to {slug} …")
        cell = bootstrap.render(
            ssh_public_key=public_key,
            hold_seconds=hold,
            run_by=username,
            notebook=slug,
            install_opencode=cfg.install_opencode,
            opencode_config=json.dumps(opencode_sync.full_config(model=cfg.model)),
            opencode_auth=opencode_sync.box_auth_text(cfg.skip_opencode_zen),
            opencode_cli=opencode_sync.cli_text(),
            autostart_opencode=cfg.autostart_opencode,
            browser_tools=cfg.browser_tools,
            github_token=opencode_sync.github_token(),
            long_session=hours >= 2.0,
            checkpoint_minutes=cfg.checkpoint_minutes,
            tunnel=wanted_tunnel,
            tailscale_auth_key=tailscale.load_auth_key(),
            kaggle_refresh_token=auth.refresh_token(cfg.active),
            kaggle_username=username,
        )
        try:
            api.save_kernel(
                creds,
                slug=slug,
                title=_title(slug),
                source=cell,
                machine_shape=None,
                timeout_seconds=hold,
                run=False,
            )
        except api.KaggleError as error:
            raise KcolabError(
                "Could not save the box cell to the notebook.",
                str(error)[:200],
            ) from error
        source_saved = True

    on_stage("boot")
    on_log("Fast lane: driving the Kaggle editor for a CPU interactive box…")
    try:
        lane = browser_lane.start(
            cfg,
            slug=slug,
            kernel_id=cfg.notebook_id,
            on_log=on_log,
            cancel=cancel,
            reload_from_server=source_saved,
        )
    except KcolabError as error:
        detail = error.pretty() if hasattr(error, "pretty") else str(error)
        raise KcolabError("The CPU interactive lane failed.", detail) from error

    on_stage("tunnel")
    on_log(
        f"Interactive session {lane.run_id or '?'} is "
        + ("live - adopting it." if lane.adopted else "starting.")
    )
    lane_tunnel = lane.tunnel or "cloudflare"
    if lane_tunnel == "sshx":
        on_log(f"Browser terminal ready: {lane.url}")
        on_log(
            "Browser-terminal mode: SSH, checkpoints and auto-restore are "
            "unavailable in this fallback."
        )
        live_session = LiveSession(
            host="sshx.io",
            version="",
            session_id=str(lane.run_id or ""),
            started_at=lane.started_at or time.time(),
            hours=hours,
            accelerator="",
            alias=cfg.ssh_alias,
            port=0,
            tunnel="sshx",
            url=lane.url or "",
            lane="interactive",
        )
        save_state(live_session)
        on_stage("ready")
        return live_session
    _prepare_tunnel(lane_tunnel, on_log, cancel)
    _apply_ssh(cfg, lane.host, lane.port, lane_tunnel)
    on_log(f"Tunnel: {lane_tunnel} · waiting for SSH to answer…")
    if not _wait_ssh(
        cfg.ssh_alias, timeout=180, host=lane.host, tunnel=lane_tunnel
    ):
        raise KcolabError(
            "The editor printed a tunnel but SSH never answered.",
            f"The {lane_tunnel} tunnel did not answer from this PC. Press “↻ Restart box” "
            "in CelStudio to cancel it and start fresh, or switch the Tunnel toggle in "
            "Settings and retry.",
        )
    on_log("SSH is answering.")
    _require_tailscale_online(lane.host, lane_tunnel)

    if lane.adopted:
        _arm_persistence(cfg.ssh_alias)
        # Adopting a live box must never disturb active chats, but an empty
        # adopted box (e.g. app restarted before seed) should still recover.
        root_chats, mirror_chats = _box_chat_counts(cfg.ssh_alias)
        if root_chats > 0:
            on_log("Box already has OpenCode chats - keeping them.")
        else:
            restored = mirror_chats > 0
            if not restored:
                try:
                    checkpoint.restore(cfg.ssh_alias, on_log)
                    restored = _box_has_state(cfg.ssh_alias)
                except Exception as error:  # noqa: BLE001 - the box is usable either way
                    _raise_if_tailscale_gone(
                        lane.host, lane_tunnel, "during the checkpoint restore"
                    )
                    detail = error.pretty() if isinstance(error, KcolabError) else str(error)
                    on_log(f"GitHub checkpoint restore skipped: {detail}")
            if not restored:
                try:
                    persistence.restore_previous(creds, slug, before, cfg.ssh_alias, on_log)
                    restored = _box_has_state(cfg.ssh_alias)
                except Exception as error:  # noqa: BLE001
                    _raise_if_tailscale_gone(
                        lane.host, lane_tunnel, "during the previous-session restore"
                    )
                    detail = error.pretty() if isinstance(error, KcolabError) else str(error)
                    on_log(f"Previous session restore skipped: {detail}")
            if restored:
                try:
                    persistence.seed_opencode(cfg.ssh_alias, on_log)
                except Exception as error:  # noqa: BLE001
                    detail = error.pretty() if isinstance(error, KcolabError) else str(error)
                    on_log(f"OpenCode chat restore skipped: {detail}")
    else:
        # Kaggle's "Variables and Files" persistence keeps /kaggle/working
        # across sessions. Only fall back to a version restore when the box
        # came up empty (first interactive run after a batch session).
        if _box_has_state(cfg.ssh_alias):
            on_log("Kaggle persistence carried your chats over - no restore needed.")
        else:
            restored = False
            try:
                checkpoint.restore(cfg.ssh_alias, on_log)
                restored = _box_has_state(cfg.ssh_alias)
            except Exception as error:  # noqa: BLE001 - the box is usable either way
                _raise_if_tailscale_gone(
                    lane.host, lane_tunnel, "during the checkpoint restore"
                )
                detail = error.pretty() if isinstance(error, KcolabError) else str(error)
                on_log(f"GitHub checkpoint restore skipped: {detail}")
            if not restored:
                try:
                    persistence.restore_previous(creds, slug, before, cfg.ssh_alias, on_log)
                except Exception as error:  # noqa: BLE001
                    _raise_if_tailscale_gone(
                        lane.host, lane_tunnel, "during the previous-session restore"
                    )
                    detail = error.pretty() if isinstance(error, KcolabError) else str(error)
                    on_log(f"Previous session restore skipped: {detail}")
        try:
            persistence.seed_opencode(cfg.ssh_alias, on_log)
        except Exception as error:  # noqa: BLE001
            detail = error.pretty() if isinstance(error, KcolabError) else str(error)
            on_log(f"OpenCode chat restore skipped: {detail}")

    on_stage("sync")
    try:
        opencode_sync.push(
            cfg.ssh_alias,
            model=cfg.model,
            skip_opencode=cfg.skip_opencode_zen,
            on_log=on_log,
        )
    except Exception as error:  # noqa: BLE001 - the box is usable either way
        detail = error.pretty() if isinstance(error, KcolabError) else str(error)
        on_log(f"OpenCode config sync skipped: {detail}")

    _ensure_oc(cfg.ssh_alias, on_log)
    if not sshcfg.reachable(cfg.ssh_alias, timeout=8):
        _raise_if_tailscale_gone(
            lane.host, lane_tunnel, "while CelStudio was syncing your config"
        )
        raise KcolabError(
            "The box stopped answering while CelStudio was syncing your config.",
            "Kaggle likely ended the session (idle, memory, or a session limit). "
            "Press “↻ Restart box” in CelStudio to launch a fresh one.",
        )
    if int(getattr(cfg, "checkpoint_minutes", 0) or 0) > 0:
        try:
            checkpoint.install_watch(
                cfg.ssh_alias,
                int(cfg.checkpoint_minutes),
                on_log=on_log,
            )
        except Exception as error:  # noqa: BLE001 - the box is usable either way
            detail = error.pretty() if isinstance(error, KcolabError) else str(error)
            on_log(f"Box-side checkpoint loop skipped: {detail}")

    live_session = LiveSession(
        host=lane.host,
        version="",
        session_id=str(lane.run_id or ""),
        started_at=lane.started_at or time.time(),
        hours=hours,
        accelerator="",
        alias=cfg.ssh_alias,
        port=lane.port,
        tunnel=lane_tunnel,
        url=lane.url or "",
        lane="interactive",
    )
    save_state(live_session)
    on_stage("ready")
    on_log(
        f"CPU interactive box live at root@{lane.host} via {lane_tunnel} "
        f"(run {lane.run_id or '?'}, no GPU hours used)."
    )
    return live_session


def restart(
    cfg: config.Config,
    accelerator: str,
    hours: float,
    *,
    on_stage: Callable[[str], None],
    on_log: Callable[[str], None],
    cancel: threading.Event | None = None,
) -> LiveSession:
    """Stop any old box, clear stuck Kaggle sessions, then launch a fresh one."""
    paths.ensure_dirs()
    on_log("Restart box: clearing old or stuck Kaggle sessions…")
    on_stage("boot")
    existing = None
    try:
        existing = live(cfg)
        if existing is not None:
            on_log(request_flush(cfg))
            time.sleep(1.5)
    except Exception as error:  # noqa: BLE001 - keep restarting regardless
        detail = error.pretty() if isinstance(error, KcolabError) else str(error)
        on_log(f"Restart flush warning: {detail}")
    if existing is not None or load_state() is not None or load_pending() is not None:
        try:
            message = stop(cfg)
            on_log(f"Restart: {message}")
        except Exception as error:  # noqa: BLE001
            detail = error.pretty() if isinstance(error, KcolabError) else str(error)
            on_log(f"Restart stop warning: {detail}")
    else:
        on_log("Restart: no saved session state to stop.")
    upload_stuck = False
    try:
        result = browser_lane.reset_interactive_sessions(
            cfg, on_log=on_log, cancel=cancel
        )
        if not result.get("browser"):
            on_log("Edge debug lane is not open - no browser cleanup needed.")
        upload_stuck = bool(result.get("upload_stuck"))
    except Exception as error:  # noqa: BLE001
        detail = error.pretty() if isinstance(error, KcolabError) else str(error)
        on_log(f"Restart browser cleanup warning: {detail}")
    sshcfg.clear_block()
    clear_state()
    clear_pending()
    if upload_stuck:
        raise KcolabError(
            "Kaggle is still uploading the previous session's results.",
            "The old box is still finalizing its output. Wait for Kaggle to finish "
            "saving it, then press Restart box again.",
        )
    on_log("Restart box: launching a fresh Kaggle session…")
    if cfg.cpu_lane:
        return start_interactive(
            cfg,
            hours,
            on_stage=on_stage,
            on_log=on_log,
            cancel=cancel,
        )
    return start(
        cfg,
        accelerator,
        hours,
        on_stage=on_stage,
        on_log=on_log,
        cancel=cancel,
    )


def adopt_interactive(cfg: config.Config) -> LiveSession | None:
    """Find a live CPU editor box even when state.json was lost."""
    if not cfg.notebook:
        return None
    lane = browser_lane.adopt(cfg)
    if lane is None:
        return None
    lane_tunnel = lane.tunnel or "cloudflare"
    live_session = LiveSession(
        host=lane.host or ("sshx.io" if lane_tunnel == "sshx" else ""),
        version="",
        session_id=str(lane.run_id or ""),
        started_at=lane.started_at or time.time(),
        hours=INTERACTIVE_HOURS,
        accelerator="",
        alias=cfg.ssh_alias,
        port=lane.port or 0,
        tunnel=lane_tunnel,
        url=lane.url or "",
        lane="interactive",
    )
    if lane_tunnel == "sshx":
        save_state(live_session)
        return live_session
    try:
        _prepare_tunnel(lane_tunnel, lambda _line: None)
    except KcolabError:
        return None
    _apply_ssh(cfg, lane.host, lane.port, lane_tunnel)
    if not _wait_ssh(cfg.ssh_alias, timeout=90):
        return None
    _sync_quiet(cfg.ssh_alias)
    _arm_persistence(cfg.ssh_alias)
    save_state(live_session)
    return live_session


def discover(cfg: config.Config) -> LiveSession | None:
    """Adopt a box that was started without this app (e.g. cloud chaining)."""
    if not auth.signed_in(cfg.active) or not cfg.notebook:
        return None
    if cfg.cpu_lane:
        adopted = adopt_interactive(cfg)
        if adopted is not None:
            return adopted
    creds = auth.creds(cfg.active)
    try:
        latest = api.current_version(creds, cfg.notebook)
    except api.KaggleError:
        return None
    started = _started_at(creds, cfg.notebook)
    for number in range(latest, max(0, latest - 8), -1):
        label = f"v{number}"
        try:
            status = api.session_status(creds, cfg.notebook, label).get("status", "")
        except api.KaggleError:
            continue
        if status not in api.LIVE_STATES or status == "QUEUED":
            continue
        try:
            host, port, sid, tunnel, url = await_ready(
                creds,
                cfg.notebook,
                label,
                time.monotonic() + 75,
                lambda _line: None,
                lambda _stage: None,
            )
        except KcolabError:
            continue
        if tunnel == "sshx":
            live_session = LiveSession(
                host="sshx.io", version=label, session_id=sid,
                started_at=started or time.time(), hours=float(cfg.default_hours),
                accelerator=cfg.default_accelerator, alias=cfg.ssh_alias,
                port=0, tunnel="sshx", url=url,
            )
            save_state(live_session)
            return live_session
        try:
            _prepare_tunnel(tunnel, lambda _line: None)
        except KcolabError:
            continue
        _apply_ssh(cfg, host, port, tunnel)
        _wait_ssh(cfg.ssh_alias, timeout=90)
        _sync_quiet(cfg.ssh_alias)
        live_session = LiveSession(
            host=host, version=label, session_id=sid,
            started_at=started or time.time(), hours=float(cfg.default_hours),
            accelerator=cfg.default_accelerator, alias=cfg.ssh_alias,
            port=port, tunnel=tunnel, url=url,
        )
        save_state(live_session)
        return live_session
    return None


def _started_at(creds: api.Creds, slug: str) -> float:
    """The run start time Kaggle reports (fresh box, no local state)."""
    try:
        stamp = str(api.get_kernel(creds, slug).get("lastRunTime") or "")
    except api.KaggleError:
        return 0.0
    if not stamp:
        return 0.0
    try:
        from datetime import datetime

        return datetime.fromisoformat(stamp.replace("Z", "+00:00")).timestamp()
    except ValueError:
        return 0.0


def live(cfg: config.Config) -> LiveSession | None:
    state = load_state()
    if state and state.tunnel == "sshx":
        try:
            status = api.session_status(
                auth.creds(cfg.active), cfg.notebook, state.version
            ).get("status", "")
        except api.KaggleError:
            return None
        return state if status in api.LIVE_STATES else None
    if state and state.host and sshcfg.reachable(state.alias or cfg.ssh_alias, timeout=6):
        return state
    return None


def _prepare_tunnel(
    tunnel: str,
    on_log: Callable[[str], None],
    cancel: threading.Event | None = None,
) -> None:
    """Make the local side of *tunnel* ready before SSH tries to connect."""
    if tunnel == "tailscale":
        on_log("Preparing Tailscale on this PC (userspace, no admin rights needed)…")
        tailscale.ensure_ready(on_log=on_log, cancel=cancel)
    elif tunnel in {"cloudflare", ""}:
        if cloudflared.find() is None:
            on_log("Downloading cloudflared locally (one-time, about 20 MB)…")


def _apply_ssh(cfg: config.Config, host: str, port: int, tunnel: str) -> None:
    """Write the right ~/.ssh/config block for this tunnel flavour."""
    if tunnel == "tailscale":
        sshcfg.write_tailscale(cfg.ssh_alias, host)
        return
    if tunnel == "bore" or (port and tunnel not in {"cloudflare", ""}):
        sshcfg.write_direct(cfg.ssh_alias, host, int(port))
        return
    local = cloudflared.find()
    if local is None:
        local = cloudflared.install()
    sshcfg.write_block(cfg.ssh_alias, host, local)


def _wait_ssh(
    alias: str, timeout: float = 120, *, host: str = "", tunnel: str = ""
) -> bool:
    """Quick tunnels register a few seconds after they announce a hostname."""
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        if tunnel == "tailscale" and host and not tailscale.peer_online(host):
            # The tailnet already knows the node is offline; do not spend a
            # full SSH connect (and a ProxyCommand child) on it every 3 s.
            time.sleep(2)
            continue
        if sshcfg.reachable(alias, timeout=6):
            return True
        time.sleep(3)
    return False


def _raise_if_tailscale_gone(host: str, tunnel: str, context: str) -> None:
    """Fail fast when a Tailscale box drops off the tailnet."""
    if tunnel != "tailscale" or not host:
        return
    reason = tailscale.peer_detail(host)
    if reason:
        raise KcolabError(
            f"The Tailscale tunnel died {context}.",
            f"{reason}. Kaggle probably stopped the box (idle, memory, or a "
            "session limit). Press “↻ Restart box” in CelStudio to launch a fresh one.",
        )


def _require_tailscale_online(host: str, tunnel: str) -> None:
    _raise_if_tailscale_gone(host, tunnel, "right after the box printed its address")


def _sync_quiet(alias: str) -> None:
    """Best-effort config sync when reattaching to an existing box."""
    try:
        from . import config as _config

        opencode_sync.push(
            alias, skip_opencode=bool(_config.load().skip_opencode_zen)
        )
    except Exception:  # noqa: BLE001 - reconnect must never fail on this
        pass


def _find_session_id(creds: api.Creds, slug: str, version: str) -> str:
    try:
        for line in api.stream_logs(creds, slug, version, wait_seconds=15, idle=6):
            found = SESSION_RE.search(line)
            if found:
                return found.group(1)
    except api.KaggleError:
        pass
    return ""


def reconnect(cfg: config.Config) -> LiveSession | None:
    """Find the live box again after the app or the laptop woke up."""
    if not auth.signed_in(cfg.active) or not cfg.notebook:
        return None
    creds = auth.creds(cfg.active)

    state = load_state()
    if state is not None and getattr(state, "lane", "batch") == "interactive":
        if state.host and sshcfg.reachable(state.alias or cfg.ssh_alias, timeout=6):
            _sync_quiet(state.alias or cfg.ssh_alias)
            return state
        adopted = adopt_interactive(cfg)
        if adopted is not None:
            return adopted
        clear_state()
        sshcfg.clear_block()
        return None

    if state and state.tunnel == "sshx":
        try:
            status = api.session_status(creds, cfg.notebook, state.version).get("status", "")
        except api.KaggleError:
            status = ""
        if status in api.LIVE_STATES:
            return state
        clear_state()
        return None

    if state and state.host:
        if sshcfg.reachable(state.alias or cfg.ssh_alias, timeout=6):
            _sync_quiet(state.alias or cfg.ssh_alias)
            return state
        try:
            status = api.session_status(creds, cfg.notebook, state.version).get("status", "")
        except api.KaggleError:
            status = ""
        if status in api.LIVE_STATES:
            try:
                host, port, sid, tunnel, url = await_ready(
                    creds,
                    cfg.notebook,
                    state.version,
                    time.monotonic() + 120,
                    lambda _line: None,
                    lambda _stage: None,
                )
                if tunnel == "sshx":
                    state.host = "sshx.io"
                    state.port = 0
                    state.tunnel = "sshx"
                    state.url = url
                    state.session_id = sid or state.session_id
                    save_state(state)
                    return state
                _prepare_tunnel(tunnel, lambda _line: None)
                _apply_ssh(cfg, host, port, tunnel)
                _wait_ssh(cfg.ssh_alias, timeout=60)
                _sync_quiet(cfg.ssh_alias)
                state.host = host
                state.port = port
                state.tunnel = tunnel
                state.session_id = sid or state.session_id
                state.alias = cfg.ssh_alias
                save_state(state)
                return state
            except KcolabError:
                pass
        else:
            clear_state()
            sshcfg.clear_block()

    version_number = api.current_version(creds, cfg.notebook)
    if not version_number:
        return None
    version = f"v{version_number}"
    try:
        status = api.session_status(creds, cfg.notebook, version).get("status", "")
    except api.KaggleError:
        return None
    if status not in api.LIVE_STATES:
        return None
    if status == "QUEUED":
        # No tunnel exists yet. The app adopts the run via pending.json instead
        # of blocking startup for two minutes on a log stream that cannot exist.
        return None

    try:
        host, port, sid, tunnel, url = await_ready(
            creds,
            cfg.notebook,
            version,
            time.monotonic() + 120,
            lambda _line: None,
            lambda _stage: None,
        )
    except KcolabError:
        return None
    if tunnel == "sshx":
        live_session = LiveSession(
            host="sshx.io",
            version=version,
            session_id=sid,
            started_at=time.time(),
            hours=float(cfg.default_hours),
            accelerator=cfg.default_accelerator,
            alias=cfg.ssh_alias,
            port=0,
            tunnel="sshx",
            url=url,
        )
        save_state(live_session)
        return live_session
    try:
        _prepare_tunnel(tunnel, lambda _line: None)
    except KcolabError:
        return None
    _apply_ssh(cfg, host, port, tunnel)
    _wait_ssh(cfg.ssh_alias, timeout=60)
    _sync_quiet(cfg.ssh_alias)
    live_session = LiveSession(
        host=host,
        version=version,
        session_id=sid,
        started_at=time.time(),
        hours=float(cfg.default_hours),
        accelerator=cfg.default_accelerator,
        alias=cfg.ssh_alias,
        port=port,
        tunnel=tunnel,
    )
    save_state(live_session)
    return live_session


def request_flush(cfg: config.Config) -> str:
    """Ask the running box to snapshot OpenCode data and exit cleanly."""
    alias = cfg.ssh_alias
    try:
        proc = sshcfg.run_ssh(alias, "touch /kaggle/working/.kcolab-stop", timeout=25)
    except (OSError, subprocess.SubprocessError) as error:
        return f"flush skipped: {error}"
    if proc.returncode != 0:
        detail = (proc.stderr or b"").decode("utf-8", "replace").strip()[-240:]
        low = detail.lower()
        dead_tunnel_markers = (
            "no such host",
            "could not resolve hostname",
            "name or service not known",
            "nodename nor servname",
            "temporary failure in name resolution",
            "connection timed out",
            "operation timed out",
        )
        if any(marker in low for marker in dead_tunnel_markers):
            return "Old box tunnel already expired - no live connection to flush; continuing recycle."
        return f"flush skipped: {detail or 'no output'}"
    return "OpenCode data flushed; the box will stop cleanly."


def stop(cfg: config.Config) -> str:
    if not auth.signed_in(cfg.active):
        sshcfg.clear_block()
        clear_state()
        clear_pending()
        return "No sign-in; local state cleared."

    creds = auth.creds(cfg.active)
    state = load_state()

    if state is not None and getattr(state, "lane", "batch") == "interactive":
        cancelled = False
        detail = ""
        if state.session_id:
            try:
                browser_lane.cancel_session(cfg, int(state.session_id))
                cancelled = True
            except (KcolabError, TypeError, ValueError) as error:
                detail = error.pretty() if isinstance(error, KcolabError) else str(error)
            if not cancelled:
                try:
                    api.cancel_session(creds, int(state.session_id))
                    cancelled = True
                except (api.KaggleError, TypeError, ValueError) as error:
                    detail = detail or str(error)
        sshcfg.clear_block()
        clear_state()
        clear_pending()
        if cancelled:
            return "Interactive session stopped. Kaggle keeps the saved checkpoint."
        return (
            f"Could not cancel the interactive session ({detail or 'no editor tab'}). "
            "Open the box tab and stop it there."
        )

    # A run can be queued/booting without a tunnel, so it has no state.json
    # yet. Cancel it by the run id saved at push time instead of leaving a
    # phantom session in Kaggle's queue.
    if state is None:
        queued = load_pending()
        if queued:
            version = str(queued.get("version") or "")
            run_id = int(queued.get("run_id") or 0)
            status = ""
            try:
                if cfg.notebook:
                    status = api.session_status(creds, cfg.notebook, version).get("status", "")
            except api.KaggleError:
                status = ""
            if cfg.notebook and not run_id and version:
                try:
                    run_id = int(_find_session_id(creds, cfg.notebook, version) or 0)
                except (api.KaggleError, TypeError, ValueError):
                    run_id = 0
            cancelled = False
            if cfg.notebook and run_id and status in api.LIVE_STATES:
                try:
                    api.cancel_session(creds, run_id)
                    cancelled = True
                except api.KaggleError as error:
                    if error.status not in {400, 403, 404}:
                        raise
            clear_pending()
            sshcfg.clear_block()
            clear_state()
            if cancelled:
                return "Queued run cancelled. Kaggle frees the slot."
            return (
                "Local wait cleared. If the run is still queued on Kaggle, "
                "cancel it on the notebook page."
            )

    sid = state.session_id if state else ""
    version = state.version if state else ""

    if cfg.notebook and not sid:
        sid = _find_session_id(creds, cfg.notebook, version)

    if cfg.notebook and sid:
        try:
            api.cancel_session(creds, int(sid))
        except api.KaggleError as error:
            if error.status not in {400, 403, 404}:
                raise
        deadline = time.monotonic() + SAVE_TIMEOUT
        while time.monotonic() < deadline:
            try:
                status = api.session_status(creds, cfg.notebook, version).get("status", "")
            except api.KaggleError:
                status = ""
            if status not in api.LIVE_STATES and status != api.SAVING:
                break
            time.sleep(4)

    sshcfg.clear_block()
    clear_state()
    clear_pending()
    return "Box stopped. Kaggle saves /kaggle/working as the notebook version."


def quota(cfg: config.Config) -> dict:
    return api.quota(auth.creds(cfg.active))


def doctor(cfg: config.Config) -> list[dict]:
    checks: list[dict] = []

    def add(label: str, ok: bool, detail: str) -> None:
        checks.append({"label": label, "ok": bool(ok), "detail": detail})

    add("Python", sys.version_info >= (3, 10), sys.version.split()[0])

    try:
        proc = subprocess.run(
            [sys.executable, "-m", "kaggle", "--version"],
            capture_output=True,
            text=True,
            timeout=30,
        )
        add("Kaggle CLI", proc.returncode == 0, (proc.stdout or proc.stderr).strip()[:120])
    except (OSError, subprocess.SubprocessError) as error:
        add("Kaggle CLI", False, str(error))

    add("Kaggle sign-in", auth.signed_in(cfg.active), "OAuth token found" if auth.signed_in(cfg.active) else "not signed in")

    try:
        key = sshcfg.ensure_key(cfg.ssh_key)
        add("SSH key", key.exists(), str(key))
    except KcolabError as error:
        add("SSH key", False, str(error))

    local = cloudflared.find()
    add("cloudflared", bool(local), str(local) if local else "not installed yet (auto-downloads on first launch)")

    ts_info = tailscale.status_info()
    add(
        "Tailscale (fallback)",
        bool(ts_info.get("signed_in")),
        str(ts_info.get("summary") or "not installed yet (optional; downloads on first use)"),
    )

    ssh = shutil.which("ssh")
    add("ssh client", bool(ssh), str(ssh) if ssh else "missing")

    add("Notebook", bool(cfg.notebook), cfg.notebook or "created automatically on first launch")
    return checks
