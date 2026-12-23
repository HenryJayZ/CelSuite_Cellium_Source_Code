"""Drive Kaggle's notebook editor for the CPU interactive lane.

Kaggle's GPU queue can be thousands of runs deep while a CPU interactive
session starts in about a minute. This module uses the already signed-in Edge
tab (Chrome DevTools Protocol on port 9222) to:

* open or reuse the box notebook editor,
* make sure the draft is CPU-only with file persistence,
* click ``Run All`` and scrape ``KCOLAB_READY`` from the console,
* quick-save notebook versions as checkpoints while the box runs,
* cancel the interactive kernel on Stop.

Playwright is imported lazily so KColab still starts when it is missing.
"""

from __future__ import annotations

import os
import re
import shutil
import socket
import subprocess
import time
from dataclasses import dataclass
from datetime import datetime
from pathlib import Path
from typing import Callable
from urllib.parse import quote

import httpx

from .errors import KcolabError

CDP_URL = "http://127.0.0.1:9222"
EDGE_LAUNCHER = Path.home() / ".local" / "bin" / "launch-edge"
EDGE_PROFILE = Path.home() / ".config" / "microsoft-edge-debug"
#: Chromium-based browsers we can borrow when the personal helper is absent.
BROWSER_LAUNCHERS = (
    "microsoft-edge-stable",
    "microsoft-edge",
    "microsoft-edge-beta",
    "google-chrome-stable",
    "google-chrome",
    "chromium",
    "chromium-browser",
    "brave-browser",
    "brave",
)
MAC_BROWSERS = (
    "/Applications/Microsoft Edge.app/Contents/MacOS/Microsoft Edge",
    "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome",
    "/Applications/Chromium.app/Contents/MacOS/Chromium",
    "/Applications/Brave Browser.app/Contents/MacOS/Brave Browser",
)
READY_RE = re.compile(
    r"KCOLAB_READY (?:(?:host=(?P<host>\S+)(?:\s+port=(?P<port>\d+))?(?:\s+tunnel=(?P<tunnel>\w+))?)"
    r"|(?:url=(?P<url>\S+)\s+tunnel=(?P<url_tunnel>\w+)))"
)
TAILSCALE_AUTH_RE = re.compile(r"KCOLAB_TAILSCALE_AUTH url=(\S+)")
ALIVE_RE = re.compile(r"KCOLAB_ALIVE seconds_left=(\d+)")
#: The box prints ``KCOLAB_SESSION id=<kernelRunId>`` right before READY.
SESSION_RE = re.compile(r"KCOLAB_SESSION\s+id=(\d*)")
#: Kaggle editor states that mean the draft/kernel is already broken.
STUCK_MARKERS = (
    "Error Starting Kernel",
    "Draft Session Error",
    "Failed to fetch",
)


def _stuck_editor(text: str) -> str:
    for marker in STUCK_MARKERS:
        if marker in (text or ""):
            return marker
    return ""


#: Kaggle shows this while the previous session is still finalizing/uploading output.
UPLOAD_MARKERS = (
    "waiting for previous session to upload",
    "waiting for the previous session to upload",
)
#: Kaggle's draft autosave collides with an in-flight session with this console error.
CONCURRENCY_MARKERS = (
    "concurrencyviolation",
    "failed to save draft",
)
_TERMINAL_SESSION_HINTS = (
    "complete",
    "cancel",
    "error",
    "fail",
    "stop",
    "dead",
    "timeout",
    "abort",
)


def _upload_waiting(text: str) -> bool:
    low = (text or "").lower()
    return any(marker in low for marker in UPLOAD_MARKERS)


def _concurrency_violation(text: str) -> bool:
    low = (text or "").lower()
    return any(marker in low for marker in CONCURRENCY_MARKERS)


def _session_status(item: dict) -> str:
    for key in ("status", "state", "kernelSessionStatus", "sessionStatus"):
        value = item.get(key) if isinstance(item, dict) else None
        if value:
            return str(value)
    return ""


def _session_terminal(item: dict) -> bool:
    status = "".join(ch for ch in _session_status(item).lower() if ch.isalnum())
    if not status:
        return False
    return any(hint in status for hint in _TERMINAL_SESSION_HINTS)


#: How long the editor may take before its notebook UI is usable.
EDITOR_WAIT = 60
#: How long to wait for the editor to create/list an interactive session.
SESSION_WAIT = 120
#: How long Kaggle may take to upload/finalize the previous session's results.
UPLOAD_WAIT = 600
#: Total wait for the box to print a tunnel hostname.
READY_TIMEOUT = 900
#: Extra time granted when Kaggle shows its sign-in wall inside the browser.
LOGIN_WAIT = 300


@dataclass
class LaneSession:
    """The fruit of one editor drive."""

    host: str
    run_id: int = 0
    started_at: float = 0.0
    adopted: bool = False
    port: int = 0
    tunnel: str = "cloudflare"
    url: str = ""


# --------------------------------------------------------------------- browser


def available(timeout: float = 2.0) -> bool:
    """True when Edge is listening on the debug port."""
    try:
        response = httpx.get(CDP_URL + "/json/version", timeout=timeout)
    except httpx.HTTPError:
        return False
    return response.status_code == 200


def browser_launcher() -> Path | None:
    """A Chromium launcher: the personal helper first, then any real browser."""
    found = shutil.which("launch-edge")
    if found:
        return Path(found)
    if EDGE_LAUNCHER.exists():
        return EDGE_LAUNCHER
    for name in BROWSER_LAUNCHERS:
        found = shutil.which(name)
        if found:
            return Path(found)
    for candidate in MAC_BROWSERS:
        if Path(candidate).exists():
            return Path(candidate)
    return None


def ensure_browser(on_log: Callable[[str], None] | None = None) -> None:
    """Attach to a Chromium browser, starting it with the debug flag if needed."""
    if available():
        return
    log = on_log or (lambda _line: None)
    launcher = browser_launcher()
    if launcher is None:
        raise KcolabError(
            "No Chromium-based browser found for the fast lane.",
            "Install Microsoft Edge, Google Chrome or Chromium, or start one "
            "with --remote-debugging-port=9222 and try again.",
        )
    log(f"Starting {launcher.name} with the debug port…")
    env = os.environ.copy()
    env.setdefault("DISPLAY", ":0")
    env.setdefault("XAUTHORITY", str(Path.home() / ".Xauthority"))
    argv = [
        str(launcher),
        "--remote-debugging-port=9222",
        f"--user-data-dir={EDGE_PROFILE}",
        "--restore-last-session",
        "--no-first-run",
        "--no-default-browser-check",
        "--enable-blink-features=MiddleClickAutoscroll",
    ]
    try:
        subprocess.Popen(
            argv,
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
            stdin=subprocess.DEVNULL,
            env=env,
            start_new_session=True,
        )
    except OSError as error:
        raise KcolabError(f"Could not start Edge: {error}") from error

    deadline = time.monotonic() + 45
    while time.monotonic() < deadline:
        if available():
            time.sleep(2)  # the first page is still painting
            return
        time.sleep(1)
    raise KcolabError(
        f"{launcher.name} did not open its debug port.",
        "Close other browser windows using this profile, then retry.",
    )


def open_new_tab(url: str) -> bool:
    """Open *url* in a brand-new tab of the debug browser (never reuse a tab)."""
    if not url:
        return False
    if not available():
        try:
            ensure_browser()
        except KcolabError:
            pass
    if not available():
        try:
            import webbrowser

            return bool(webbrowser.open_new_tab(url))
        except Exception:  # noqa: BLE001
            return False
    try:
        playwright = _playwright()
        with playwright() as p:
            _browser, context = _connect(p)
            page = context.new_page()
            try:
                page.goto(url, wait_until="domcontentloaded", timeout=60000)
            except Exception:  # noqa: BLE001 - the tab still opened for the user
                pass
            return True
    except Exception:  # noqa: BLE001 - fall back to CDP's /json/new
        pass
    try:
        response = httpx.put(f"{CDP_URL}/json/new?{quote(url, safe='')}", timeout=10)
        return response.status_code == 200
    except Exception:  # noqa: BLE001
        return False


def _playwright():
    try:
        from playwright.sync_api import sync_playwright
    except ImportError as error:  # pragma: no cover - dependency present locally
        raise KcolabError(
            "Playwright is not installed in CelStudio's environment.",
            "Install it with: pip install playwright",
        ) from error
    return sync_playwright


def _connect(playwright):
    try:
        browser = playwright.chromium.connect_over_cdp(CDP_URL)
    except Exception as error:  # noqa: BLE001 - Playwright raises many types
        raise KcolabError(
            f"Could not attach to Edge's debug port: {error}",
            "Open “Edge AI” from the desktop and retry.",
        ) from error
    if not browser.contexts:
        raise KcolabError("Edge has no browser profile open.")
    return browser, browser.contexts[0]


def _find_editor(context, notebook: str):
    needle = f"/code/{notebook}/edit"
    for page in context.pages:
        if needle in (page.url or ""):
            return page
    return None


def _find_kaggle(context):
    for page in context.pages:
        if "://www.kaggle.com/" in (page.url or ""):
            return page
    return None


def _open_editor(context, notebook: str, *, create: bool):
    page = _find_editor(context, notebook)
    if page is not None:
        return page
    if not create:
        return None
    page = context.new_page()
    page.goto(
        f"https://www.kaggle.com/code/{notebook}/edit",
        wait_until="domcontentloaded",
        timeout=90000,
    )
    return page


def _wait_editor(
    page,
    timeout: float = EDITOR_WAIT,
    on_log: Callable[[str], None] | None = None,
) -> None:
    """Wait for the notebook editor, giving a first-time user time to sign in."""
    log = on_log or (lambda _line: None)
    deadline = time.monotonic() + timeout
    login_seen = False
    while time.monotonic() < deadline:
        url = page.url or ""
        if "/account/login" in url or "/account/signin" in url:
            if not login_seen:
                login_seen = True
                log(
                    "Kaggle asks you to sign in - finish it in the browser window; "
                    "the fast lane continues by itself afterwards."
                )
                deadline = max(deadline, time.monotonic() + LOGIN_WAIT)
            page.wait_for_timeout(1200)
            continue
        try:
            if page.locator("input#notebook-title-input").count():
                page.wait_for_timeout(900)
                return
        except Exception:  # noqa: BLE001 - navigation races are normal
            pass
        page.wait_for_timeout(700)
    if login_seen:
        raise KcolabError(
            "Kaggle sign-in was not finished in the browser window.",
            "Sign in there with the same account CelStudio uses, then retry.",
        )
    raise KcolabError(
        "The Kaggle editor did not finish loading.",
        "Sign in to Kaggle in the browser with the same account CelStudio uses, then retry.",
    )


def _page_text(page) -> str:
    try:
        text = page.evaluate("() => document.body ? document.body.innerText : ''")
    except Exception:  # noqa: BLE001
        return ""
    return text if isinstance(text, str) else ""


def _open_tab_in_context(page, url: str) -> bool:
    """Open *url* as a new tab using the already-attached editor context."""
    try:
        tab = page.context.new_page()
    except Exception:  # noqa: BLE001 - fall back to a separate CDP connection
        return open_new_tab(url)
    try:
        tab.goto(url, wait_until="domcontentloaded", timeout=60000)
    except Exception:  # noqa: BLE001 - the tab still opened for the user
        pass
    return True


def _ready_items(blob: str) -> list[dict]:
    items: list[dict] = []
    for match in READY_RE.finditer(blob or ""):
        host = match.group("host")
        if host:
            port = int(match.group("port") or 0)
            items.append(
                {
                    "host": host,
                    "port": port,
                    "tunnel": match.group("tunnel")
                    or ("cloudflare" if not port else "pinggy"),
                    "url": "",
                }
            )
            continue
        url = match.group("url") or ""
        if url:
            items.append(
                {
                    "host": "",
                    "port": 0,
                    "tunnel": match.group("url_tunnel") or "sshx",
                    "url": url,
                }
            )
    return items


def _ready_key(ready: dict | None) -> str:
    if not ready:
        return ""
    return str(ready.get("url") or ready.get("host") or "")


def _session_segments(text: str) -> list[tuple[str, str]]:
    """Split console text into ``(KCOLAB_SESSION id, text after it)`` chunks.

    Each bootstrap run prints ``KCOLAB_SESSION id=<run>`` immediately before
    its READY lines, so a READY only belongs to the session whose marker
    precedes it.  Saved/virtualized output from an older session therefore
    cannot masquerade as the new session's tunnel.
    """
    matches = list(SESSION_RE.finditer(text or ""))
    segments: list[tuple[str, str]] = []
    for index, match in enumerate(matches):
        end = matches[index + 1].start() if index + 1 < len(matches) else len(text or "")
        segments.append((match.group(1), (text or "")[match.end() : end]))
    return segments


def _ready_items_for_session(text: str, session_id: int | str | None) -> list[dict]:
    wanted = str(session_id or "").strip()
    if not wanted or wanted == "0":
        return _ready_items(text)
    segments = _session_segments(text)
    if not segments:
        # No session marker rendered yet (or an old notebook revision).  The
        # caller still applies its stale-READY baseline to these items.
        return _ready_items(text)
    items: list[dict] = []
    for marker_id, segment in segments:
        if marker_id == wanted:
            items.extend(_ready_items(segment))
    return items


def _ready_live(ready: dict | None) -> bool:
    if not ready:
        return False
    tunnel = str(ready.get("tunnel") or "cloudflare")
    if tunnel == "sshx":
        return bool(ready.get("url"))
    if tunnel == "tailscale":
        return bool(ready.get("host"))
    host = str(ready.get("host") or "")
    return bool(host) and _tunnel_resolves(host)


def _lane_from_ready(
    ready: dict, run_id: int, started: float, adopted: bool
) -> LaneSession:
    tunnel = str(ready.get("tunnel") or "cloudflare")
    host = str(ready.get("host") or ("sshx.io" if tunnel == "sshx" else ""))
    return LaneSession(
        host=host,
        run_id=run_id,
        started_at=started or time.time(),
        adopted=adopted,
        port=int(ready.get("port") or 0),
        tunnel=tunnel,
        url=str(ready.get("url") or ""),
    )


# ---------------------------------------------------------------- session RPC

#: Collect every stream/display text currently in the Jupyter notebook model.
#: Virtualized cells may not be in the DOM yet; their model outputs still are.
_MODEL_OUTPUT_JS = r"""
() => {
  try {
    const app = window.jupyterapp || window.jupyterApp;
    if (!app || !app.shell) return "";
    const current = app.shell.currentWidget;
    const model = current && current.content && current.content.model;
    const cells = model && model.cells;
    if (!cells || cells.length === undefined) return "";
    const asText = (value) => {
      if (Array.isArray(value)) return value.join("");
      if (typeof value === "string") return value;
      return "";
    };
    const chunks = [];
    for (let i = 0; i < cells.length; i++) {
      const cell = cells.get ? cells.get(i) : cells[i];
      const outputs = cell && cell.outputs;
      if (!outputs || outputs.length === undefined) continue;
      for (let j = 0; j < outputs.length; j++) {
        const output = outputs.get ? outputs.get(j) : outputs[j];
        const data = output && (output.data || (output.model && output.model.data));
        if (data) {
          for (const key of Object.keys(data)) chunks.push(asText(data[key]));
        } else if (output && output.text) {
          chunks.push(asText(output.text));
        }
      }
    }
    return chunks.join("\n");
  } catch (error) {
    return "";
  }
}
"""


def _model_output_text(page) -> str:
    frames = getattr(page, "frames", None) or []
    for frame in frames:
        try:
            text = frame.evaluate(_MODEL_OUTPUT_JS)
        except Exception:  # noqa: BLE001 - frame may be navigating or cross-origin
            continue
        if isinstance(text, str) and text:
            return text
    return ""


def _model_ready_keys(page) -> set[str]:
    return {
        _ready_key(item)
        for item in _ready_items(_model_output_text(page))
        if _ready_key(item)
    }


_DISMISS_ERROR_JS = r"""
() => {
  const text = (document.body && document.body.innerText) || '';
  if (!/Error Starting Kernel/i.test(text)) return false;
  const buttons = [...document.querySelectorAll('button')];
  const ok = buttons.find((el) => /^ok$/i.test((el.innerText || el.textContent || '').trim()));
  if (ok) { ok.click(); return true; }
  return false;
}
"""

_SESSIONS_JS = r"""
async (kernelId) => {
  const xsrf = (document.cookie.match(/(?:^|; )XSRF-TOKEN=([^;]+)/) || [])[1] || "";
  const headers = {"content-type": "application/json", "x-xsrf-token": decodeURIComponent(xsrf)};
  const response = await fetch("/api/i/kernels.KernelsService/ListKernelSessions", {
    method: "POST", credentials: "include", headers, body: "{}"
  });
  if (!response.ok) {
    return {ok: false, status: response.status, text: (await response.text()).slice(0, 200)};
  }
  const body = await response.json();
  const wanted = String(kernelId || "");
  const sessions = (body.sessions || [])
    .filter((item) => !wanted || String(item.kernelId) === wanted)
    .sort((a, b) => String(b.dateCreated || "").localeCompare(String(a.dateCreated || "")));
  return {ok: true, sessions};
}
"""

_CANCEL_JS = r"""
async (runId) => {
  const xsrf = (document.cookie.match(/(?:^|; )XSRF-TOKEN=([^;]+)/) || [])[1] || "";
  const headers = {"content-type": "application/json", "x-xsrf-token": decodeURIComponent(xsrf)};
  const response = await fetch("/api/i/kernels.KernelsService/CancelKernelSession", {
    method: "POST", credentials: "include", headers,
    body: JSON.stringify({kernelSessionId: Number(runId)})
  });
  return {ok: response.ok, status: response.status, text: (await response.text()).slice(0, 200)};
}
"""


def _sessions(page, kernel_id: int) -> list[dict]:
    try:
        result = page.evaluate(_SESSIONS_JS, int(kernel_id or 0))
    except Exception as error:  # noqa: BLE001 - page can navigate mid-call
        raise KcolabError(f"Could not ask Kaggle for its sessions: {error}") from error
    if not isinstance(result, dict) or not result.get("ok"):
        detail = (result or {}).get("text") if isinstance(result, dict) else ""
        raise KcolabError(
            "Kaggle did not return the interactive session list.",
            str(detail or "")[:160],
        )
    items = [
        item
        for item in (result.get("sessions") or [])
        if isinstance(item, dict)
    ]
    if not kernel_id:
        # Without an id only trust our own notebook's title.
        items = [
            item
            for item in items
            if "kcolab" in str(item.get("title") or "").lower()
        ]
    return items


def _interactive(sessions: list[dict]) -> list[dict]:
    return [
        item
        for item in sessions
        if str(item.get("type") or "").upper() == "INTERACTIVE"
        and not _session_terminal(item)
    ]


def _wait_sessions(
    page,
    kernel_id: int,
    timeout: float,
    cancel=None,
) -> list[dict]:
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        if cancel is not None and cancel.is_set():
            raise KcolabError(
                "Fast lane cancelled.",
                "The Kaggle editor may still be starting the session.",
            )
        sessions = _interactive(_sessions(page, kernel_id))
        if sessions:
            return sessions
        page.wait_for_timeout(2500)
    return []


def _stamp(value) -> float:
    text = str(value or "").strip()
    if not text:
        return 0.0
    try:
        return datetime.fromisoformat(text.replace("Z", "+00:00")).timestamp()
    except ValueError:
        return 0.0


# ------------------------------------------------------------- editor controls

_SET_CPU_JS = r"""
async () => {
  const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));
  const textOf = (el) => (el.innerText || el.textContent || '').trim();
  const expand = document.querySelector('[aria-label="Expand Session options"]');
  if (expand) { expand.click(); await sleep(900); }
  const combo = document.querySelector('[role=combobox][aria-label^="Select Accelerator"]');
  if (!combo) return {ok: false, reason: 'accelerator selector not found'};
  const aria = combo.getAttribute('aria-label') || '';
  if (/None currently selected/i.test(aria)) {
    return {ok: true, changed: false, value: 'None'};
  }
  combo.dispatchEvent(new MouseEvent('mousedown', {bubbles: true, cancelable: true, view: window}));
  combo.click();
  await sleep(1000);
  const option = [...document.querySelectorAll('[role=option]')]
    .find((el) => /^None$/i.test((el.getAttribute('aria-label') || textOf(el)).trim()));
  if (!option) return {ok: false, reason: 'CPU option not found'};
  option.click();
  await sleep(1800);
  return {ok: true, changed: true, value: 'None'};
}
"""

_SET_PERSISTENCE_JS = r"""
async () => {
  const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));
  const textOf = (el) => (el.innerText || el.textContent || '').trim();
  const expand = document.querySelector('[aria-label="Expand Session options"]');
  if (expand) { expand.click(); await sleep(900); }
  const combo = document.querySelector('[role=combobox][aria-label^="Select Persistence"]');
  if (!combo) return {ok: false, reason: 'persistence selector not found'};
  const aria = combo.getAttribute('aria-label') || '';
  if (/Variables and Files currently selected/i.test(aria)) {
    return {ok: true, changed: false, value: 'Variables and Files'};
  }
  combo.dispatchEvent(new MouseEvent('mousedown', {bubbles: true, cancelable: true, view: window}));
  combo.click();
  await sleep(1000);
  const option = [...document.querySelectorAll('[role=option]')]
    .find((el) => /Variables and Files/i.test((el.getAttribute('aria-label') || textOf(el)).trim()));
  if (!option) return {ok: false, reason: 'Variables and Files option not found'};
  option.click();
  await sleep(1800);
  return {ok: true, changed: true, value: 'Variables and Files'};
}
"""

_QUICK_SAVE_JS = r"""
async () => {
  const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));
  const textOf = (el) => (el.innerText || el.textContent || '').trim();
  const trigger = [...document.querySelectorAll('button, [role=button]')]
    .find((el) => textOf(el) === 'Save Version');
  if (!trigger) return {ok: false, reason: 'Save Version button not found'};
  trigger.click();
  let combo = null;
  for (let i = 0; i < 40; i++) {
    await sleep(250);
    combo = [...document.querySelectorAll('[role=combobox]')]
      .find((el) => /version type/i.test(el.getAttribute('aria-label') || ''));
    if (combo) break;
  }
  if (!combo) { cancel(); return {ok: false, reason: 'Version Type selector not found'}; }
  combo.scrollIntoView({block: 'center'});
  combo.dispatchEvent(new MouseEvent('mousedown', {bubbles: true, cancelable: true, view: window}));
  combo.click();
  let option = null;
  for (let i = 0; i < 24; i++) {
    await sleep(250);
    option = [...document.querySelectorAll('[role=option]')]
      .find((el) => /quick save/i.test(el.getAttribute('aria-label') || textOf(el)));
    if (option) break;
  }
  if (!option) { cancel(); return {ok: false, reason: 'Quick Save option not found'}; }
  option.click();
  await sleep(900);
  let save = null;
  for (let i = 0; i < 20; i++) {
    await sleep(250);
    save = [...document.querySelectorAll('button, [role=button]')]
      .filter((el) => !el.disabled && /^save$/i.test(textOf(el)))
      .find((el) => {
        let node = el.parentElement;
        for (let j = 0; j < 8 && node; j++) {
          if ((node.innerText || '').includes('Version Type')) return true;
          node = node.parentElement;
        }
        return false;
      });
    if (save) break;
  }
  if (!save) { cancel(); return {ok: false, reason: 'Save button not found'}; }
  save.click();
  for (let i = 0; i < 600; i++) {
    await sleep(500);
    if (!document.body.innerText.includes('Version Type')) return {ok: true};
  }
  return {ok: false, reason: 'save did not finish'};

  function cancel() {
    const box = [...document.querySelectorAll('[role=presentation]')]
      .find((el) => (el.innerText || '').includes('Version Type'));
    const button = box && [...box.querySelectorAll('button, [role=button]')]
      .find((el) => /^cancel$/i.test(textOf(el)));
    if (button) button.click();
  }
}
"""


_KEEPALIVE_JS = r"""
async () => {
  const w = window;
  const state = w.__kcolabKeep || (w.__kcolabKeep = {ws: null, timer: 0, kernel: "", pings: 0, base: ""});
  const app = w.jupyterapp || w.jupyterApp || null;
  let base = "";
  let wsRoot = "";
  try {
    const settings = app.serviceManager.serverSettings;
    base = String(settings.baseUrl || "").replace(/\/+$/, "");
    wsRoot = String(settings.wsUrl || "").replace(/\/+$/, "");
  } catch (error) {}
  if (!base) base = state.base || "";
  if (!base) return {ok: false, reason: "no proxy base"};
  if (!wsRoot) wsRoot = base.replace(/^http/, "ws");
  if (state.ws && state.base === base && state.ws.readyState <= 1) {
    return {ok: true, reused: true, kernel: state.kernel, pings: state.pings || 0};
  }
  if (state.ws && state.base !== base) {
    try { state.ws.close(); } catch (error) {}
    state.ws = null;
  }
  state.base = base;
  let kernel = "";
  try {
    const response = await fetch(base + "/api/sessions", {credentials: "include"});
    if (response.ok) {
      const sessions = await response.json();
      const live = (sessions || []).find((item) => item && item.kernel && item.kernel.id);
      if (live) kernel = live.kernel.id;
    }
  } catch (error) {}
  if (!kernel) {
    try {
      const response = await fetch(base + "/api/kernels", {credentials: "include"});
      if (response.ok) {
        const kernels = await response.json();
        if (kernels && kernels.length) kernel = kernels[0].id;
      }
    } catch (error) {}
  }
  if (!kernel) kernel = state.kernel || "";
  if (!kernel) return {ok: false, reason: "no kernel"};
  state.kernel = kernel;
  const ping = () => {
    const socket = state.ws;
    if (!socket || socket.readyState !== 1) return;
    state.pings = (state.pings || 0) + 1;
    socket.send(JSON.stringify({
      header: {
        msg_id: crypto.randomUUID(),
        username: "kcolab",
        session: "kcolab",
        msg_type: "kernel_info_request",
        version: "5.3"
      },
      parent_header: {},
      metadata: {},
      content: {},
      channel: "shell"
    }));
  };
  try {
    const socket = new WebSocket(
      wsRoot + "/api/kernels/" + encodeURIComponent(kernel) +
      "/channels?session_id=" + crypto.randomUUID()
    );
    state.ws = socket;
    socket.onopen = ping;
    socket.onmessage = () => { state.last = Date.now(); };
    socket.onclose = () => { if (state.ws === socket) state.ws = null; };
    socket.onerror = () => {};
  } catch (error) {
    state.ws = null;
    return {ok: false, reason: "ws failed"};
  }
  if (state.timer) clearInterval(state.timer);
  state.timer = setInterval(ping, 60000);
  return {ok: true, reused: false, kernel: kernel, base: base.slice(-18)};
}
"""

_ANSWER_PROMPT_JS = r"""
() => {
  const needle = /still (there|working)|are you (still )?there|continue working|keep (the |your )?session|session is about to/i;
  const body = document.body ? document.body.innerText : "";
  if (!needle.test(body)) return {clicked: false};
  const boxes = [...document.querySelectorAll('[role=dialog], .jp-Dialog, [class*="modal"], [class*="Dialog"]')];
  for (const box of boxes) {
    const label = box.innerText || "";
    if (!needle.test(label)) continue;
    const button = [...box.querySelectorAll('button, [role=button]')]
      .find((el) => /^(yes|continue|keep|stay|i'?m here|still here)/i.test((el.innerText || "").trim()));
    if (button) {
      button.click();
      return {clicked: true, label: label.replace(/\s+/g, " ").slice(0, 100)};
    }
  }
  return {clicked: false};
}
"""


def _set_cpu(page) -> dict:
    return page.evaluate(_SET_CPU_JS)


def _set_persistence(page) -> dict:
    return page.evaluate(_SET_PERSISTENCE_JS)


def _run_all_enabled(page) -> bool:
    try:
        state = page.evaluate(
            """() => {
              const button = document.querySelector('button[aria-label="Run All"]');
              return button ? {found: true, disabled: button.disabled} : {found: false};
            }"""
        )
    except Exception:  # noqa: BLE001
        return False
    return bool(state.get("found") and not state.get("disabled"))


def _dismiss_popovers(page) -> None:
    """Close stray MUI dropdown/popover backdrops before clicking toolbar buttons."""
    try:
        has_backdrop = page.evaluate(
            """() => !!document.querySelector(
              '.MuiPopover-root .MuiBackdrop-root, .MuiMenu-root .MuiBackdrop-root'
            )"""
        )
    except Exception:  # noqa: BLE001
        return
    if not has_backdrop:
        return
    try:
        page.keyboard.press("Escape")
    except Exception:  # noqa: BLE001
        pass
    try:
        page.wait_for_timeout(200)
        page.evaluate(
            """() => {
              const drops = [...document.querySelectorAll(
                '.MuiPopover-root .MuiBackdrop-root, .MuiMenu-root .MuiBackdrop-root'
              )];
              for (const drop of drops) drop.click();
            }"""
        )
    except Exception:  # noqa: BLE001
        pass
    try:
        page.wait_for_timeout(200)
    except Exception:  # noqa: BLE001
        pass


def _click_run_all(page, on_log: Callable[[str], None], cancel=None) -> set[str]:
    """Press Run All once the draft is ready.

    Returns the set of READY keys already on screen right before the click so
    the caller can ignore stale saved outputs from a previous run.
    """
    deadline = time.monotonic() + 90
    last_note = 0.0
    attempts = 0
    baseline: set[str] = set()
    while True:
        if cancel is not None and cancel.is_set():
            raise KcolabError("Fast lane cancelled.", "Kaggle may have started the session anyway.")
        _host, _left, blob = _scrape(page)
        if _upload_waiting(blob):
            if not _wait_upload_clear(
                page, timeout=UPLOAD_WAIT, on_log=on_log, cancel=cancel
            ):
                raise KcolabError(
                    "Kaggle is still uploading the previous session's results.",
                    "The old box is still finalizing its output. Wait a minute and launch "
                    "again, or stop the old session on kaggle.com.",
                )
            deadline = time.monotonic() + 90
            last_note = 0.0
            continue
        if _stuck_editor(blob):
            raise KcolabError(
                "Kaggle's editor is stuck in an error state.",
                "Press “Restart box” in CelStudio to clear it and launch fresh.",
            )
        if _run_all_enabled(page):
            # Load any virtualized old output first so its READY markers are
            # recorded as baseline and never mistaken for the new session.
            _scroll_output(page)
            page.wait_for_timeout(700)
            _pre_host, _pre_left, pre = _scrape(page)
            if _upload_waiting(pre):
                continue
            baseline |= {
                _ready_key(item)
                for item in _ready_items(pre)
                if _ready_key(item)
            }
            baseline |= _model_ready_keys(page)
            had_violation = _concurrency_violation(pre)
            _dismiss_popovers(page)
            try:
                page.click('button[aria-label="Run All"]', timeout=15000)
            except Exception as click_error:  # noqa: BLE001 - retry after closing overlay
                if "intercepts pointer events" not in str(click_error):
                    raise
                _dismiss_popovers(page)
                page.evaluate(
                    """() => {
                      const button = document.querySelector('button[aria-label="Run All"]');
                      if (button && !button.disabled) button.click();
                    }"""
                )
            attempts += 1
            on_log("Run All sent - the box boot cell is starting.")
            if attempts >= 3:
                return baseline
            confirmed = False
            for _ in range(12):
                page.wait_for_timeout(1500)
                _h, _l, after = _scrape(page)
                after_keys = {
                    _ready_key(item)
                    for item in _ready_items(after)
                    if _ready_key(item)
                }
                if _upload_waiting(after):
                    # The previous session is still finalizing, so any READY
                    # currently visible belongs to it.
                    baseline |= after_keys
                    confirmed = True
                    break
                if _concurrency_violation(after) and not had_violation:
                    confirmed = True
                    break
                if "Session is starting" in after:
                    return baseline
                if after_keys - baseline:
                    return baseline
            if not confirmed:
                return baseline
            if attempts >= 3:
                raise KcolabError(
                    "Kaggle keeps refusing Run All with a ConcurrencyViolation.",
                    "The previous session is still finalizing its results. Wait a minute and "
                    "press Restart box again.",
                )
            on_log(
                "Kaggle refused Run All while the previous session was still finishing "
                "(ConcurrencyViolation) - waiting for the upload, then retrying…"
            )
            if not _wait_upload_clear(
                page, timeout=UPLOAD_WAIT, on_log=on_log, cancel=cancel
            ):
                raise KcolabError(
                    "Kaggle is still uploading the previous session's results.",
                    "The old box is still finalizing its output. Wait a minute and launch "
                    "again, or stop the old session on kaggle.com.",
                )
            page.wait_for_timeout(2500)
            deadline = time.monotonic() + 90
            last_note = 0.0
            continue
        if time.monotonic() > deadline:
            raise KcolabError(
                "Run All stayed disabled in the editor.",
                "Kaggle's draft is still finishing the previous session. Wait a moment and retry."
                if _concurrency_violation(blob)
                else "Open the box tab and press Run All once, then retry.",
            )
        if time.monotonic() - last_note > 20:
            last_note = time.monotonic()
            on_log("Run All is still disabled - checking the Kaggle editor for errors…")
        page.wait_for_timeout(2000)


# ---------------------------------------------------------------- console read


def _scrape(page) -> tuple[str, int, str]:
    """The newest READY host, the newest ALIVE seconds, and all visible text."""
    chunks: list[str] = []
    for frame in page.frames:
        try:
            text = frame.evaluate("() => document.body ? document.body.innerText : ''")
        except Exception:  # noqa: BLE001 - a frame may be navigating
            continue
        if isinstance(text, str) and text:
            chunks.append(text)
    blob = "\n".join(chunks)
    readies = _ready_items(blob)
    alive = ALIVE_RE.findall(blob)
    ready = readies[-1] if readies else None
    host = str(ready.get("host") or "") if ready else ""
    return (host, int(alive[-1]) if alive else 0, blob)


def _wait_upload_clear(
    page,
    *,
    timeout: float,
    on_log: Callable[[str], None],
    cancel=None,
    refresh_after: float = 60.0,
) -> bool:
    """Wait until Kaggle finishes uploading the previous session's results.

    The banner can be genuinely slow (several minutes for big outputs) or can
    stay stale after the upload finished. Refresh the editor only occasionally
    and require the banner to stay gone across two reads (~3 s apart), since a
    reload briefly shows an empty page before the draft status renders again.

    Returns True when the banner is gone (or was never shown) and False on timeout.
    """
    deadline = time.monotonic() + timeout
    started: float | None = None
    last_note = 0.0
    last_refresh = time.monotonic()
    refreshes = 0
    quiet_checks = 0
    while time.monotonic() < deadline:
        if cancel is not None and cancel.is_set():
            raise KcolabError(
                "Fast lane cancelled.",
                "Kaggle may still be finishing the previous session.",
            )
        _host, _left, blob = _scrape(page)
        if not _upload_waiting(blob):
            if started is None:
                return True
            quiet_checks += 1
            if quiet_checks >= 2:
                on_log("Kaggle finished finalizing the previous session - continuing.")
                return True
            page.wait_for_timeout(3000)
            continue
        quiet_checks = 0
        now = time.monotonic()
        if started is None:
            started = now
            last_note = now
            on_log(
                "Kaggle is still uploading the previous session's results - "
                "waiting for it to finish before starting the box…"
            )
        elif now - last_note > 30:
            last_note = now
            on_log(
                "Still waiting for Kaggle to finish the previous session's "
                f"upload ({int(now - started)}s)…"
            )
        if (
            refreshes < 3
            and now - last_refresh > refresh_after
            and hasattr(page, "reload")
        ):
            refreshes += 1
            last_refresh = now
            quiet_checks = 0
            on_log(
                "Kaggle's draft still says it is waiting for the previous session - "
                "refreshing the editor to pick up the finished upload…"
            )
            try:
                page.reload(wait_until="domcontentloaded", timeout=90000)
                _wait_editor(page, timeout=60, on_log=on_log)
                # Let the draft status re-render before judging it.
                page.wait_for_timeout(5000)
            except Exception as error:  # noqa: BLE001 - keep waiting for the banner
                on_log(
                    f"Editor refresh while waiting failed ({str(error)[:100]}); "
                    "still waiting…"
                )
                page.wait_for_timeout(3000)
            continue
        page.wait_for_timeout(3000)
    if started is not None:
        on_log(
            "Kaggle is still finalizing the previous session after "
            f"{int(timeout)}s - giving up waiting for now."
        )
    return False


def _scroll_output(page) -> None:
    """Jupyter virtualizes long outputs; nudging scrollTop loads older rows."""
    script = """() => {
      for (const el of document.querySelectorAll('*')) {
        try {
          if (el.scrollHeight > el.clientHeight + 40 && el.clientHeight > 0) {
            const keep = el.scrollTop;
            el.scrollTop = el.scrollHeight;
            el.scrollTop = 0;
            el.scrollTop = keep;
          }
        } catch (error) {}
      }
    }"""
    for frame in page.frames:
        try:
            frame.evaluate(script)
        except Exception:  # noqa: BLE001
            pass


def _resolves(host: str) -> bool:
    try:
        socket.getaddrinfo(host, 443, proto=socket.IPPROTO_TCP)
        return True
    except OSError:
        return False


def _doh_resolves(host: str) -> bool:
    """Ask Cloudflare's DNS-over-HTTPS resolver directly.

    Local stub resolvers can keep a stale NXDOMAIN cached for a fresh
    ``*.trycloudflare.com`` quick tunnel for many minutes, while Cloudflare's
    own resolver already knows the name. ``cloudflared access ssh`` resolves
    through Cloudflare too, so this matches the path SSH really uses.
    """
    try:
        response = httpx.get(
            "https://cloudflare-dns.com/dns-query",
            params={"name": host, "type": "A"},
            headers={"accept": "application/dns-json"},
            timeout=6.0,
        )
        if response.status_code != 200:
            return False
        payload = response.json()
    except Exception:  # noqa: BLE001 - DNS probing must never raise
        return False
    answers = payload.get("Answer") if isinstance(payload, dict) else None
    if not isinstance(answers, list):
        return False
    return any(str(item.get("type")) == "1" for item in answers if isinstance(item, dict))


def _tunnel_resolves(host: str) -> bool:
    """True when the quick tunnel has a public A record somewhere sane."""
    return _resolves(host) or _doh_resolves(host)


def _wait_ready(
    page,
    *,
    timeout: float,
    on_log: Callable[[str], None],
    cancel=None,
    baseline: set[str] | None = None,
    label: str = "session",
    session_id: int | str | None = None,
) -> tuple[dict, int]:
    baseline = baseline or set()
    deadline = time.monotonic() + timeout
    last_note = 0.0
    last_scroll = 0.0
    uploading_since: float | None = None
    draft_off_since: float | None = None
    dns_since: dict[str, float] = {}
    opened_auth: set[str] = set()
    while time.monotonic() < deadline:
        if cancel is not None and cancel.is_set():
            raise KcolabError(
                "Fast lane cancelled.",
                "The Kaggle editor may still be starting the session.",
            )
        _host, seconds_left, blob = _scrape(page)
        text = blob or ""
        if _stuck_editor(text):
            raise KcolabError(
                "Kaggle's editor is stuck in an error state.",
                "Press “Restart box” in CelStudio to clear it and launch fresh.",
            )
        if opened_auth or "KCOLAB_STAGE" in text:
            top_text = _page_text(page).lower()
            # Kaggle script editors can leave "off (run a cell to start)" visible
            # while a cell is actively executing; only treat it as stopped when
            # "Cancel Run" is gone too.
            if "off (run a cell to start)" in top_text and "cancel run" not in top_text:
                if draft_off_since is None:
                    draft_off_since = time.monotonic()
                elif time.monotonic() - draft_off_since > 12:
                    raise KcolabError(
                        "Kaggle's Draft Session stopped before the tunnel came up.",
                        "Press “Restart box” in CelStudio (or switch the Tunnel toggle "
                        "to Cloudflare if Tailscale drops the session).",
                    )
            else:
                draft_off_since = None
        for url in TAILSCALE_AUTH_RE.findall(text):
            if url in opened_auth:
                continue
            opened_auth.add(url)
            on_log(
                "Tailscale sign-in needed on the box - opened the sign-in page in a "
                "new browser tab. Approve it there and CelStudio continues automatically."
            )
            if not _open_tab_in_context(page, url):
                on_log(
                    f"If the browser did not open, visit this Tailscale sign-in URL: {url}"
                )
        if _upload_waiting(text):
            if uploading_since is None:
                uploading_since = time.monotonic()
                on_log("Kaggle is waiting for the previous session to finish uploading…")
            elif time.monotonic() - uploading_since > UPLOAD_WAIT:
                raise KcolabError(
                    "Kaggle stayed stuck waiting for the previous session to upload.",
                    "The old session is still finalizing its output. Wait a minute and "
                    "press “Restart box”, or stop old sessions on kaggle.com.",
                )
        else:
            uploading_since = None
        readies = _ready_items(text)
        scoped = _ready_items_for_session(text, session_id)
        ready = None
        for item in scoped:
            key = _ready_key(item)
            if key and key not in baseline:
                ready = item
        key = _ready_key(ready)
        if ready and key and key not in baseline:
            tunnel = str(ready.get("tunnel") or "cloudflare")
            host = str(ready.get("host") or "")
            if tunnel in {"sshx", "tailscale"}:
                return ready, seconds_left
            if host and _tunnel_resolves(host):
                return ready, seconds_left
            if host:
                first_seen = dns_since.setdefault(host, time.monotonic())
                if time.monotonic() - first_seen > 60:
                    # Quick tunnels can take a long time to show up in the local
                    # resolver even when the tunnel itself is healthy. SSH over
                    # `cloudflared access` resolves through Cloudflare directly, so
                    # let it decide instead of blocking the launch on DNS.
                    on_log(
                        f"{host} is still missing from public DNS - handing the host "
                        "to SSH so it can answer directly."
                    )
                    return ready, seconds_left
                if time.monotonic() - last_note > 30:
                    last_note = time.monotonic()
                    on_log(f"Tunnel found ({host}); waiting for DNS…")
        if readies and ready is None and (session_id or baseline):
            if time.monotonic() - last_note > 30:
                last_note = time.monotonic()
                on_log("Old console output is still visible; waiting for the new tunnel…")
        if time.monotonic() - last_scroll > 20:
            last_scroll = time.monotonic()
            _scroll_output(page)
        if time.monotonic() - last_note > 30:
            last_note = time.monotonic()
            if uploading_since is not None and not ready:
                on_log("Still waiting for Kaggle to finish uploading the previous session…")
            elif opened_auth and not ready:
                on_log("Waiting for Tailscale sign-in to finish in the browser…")
            else:
                on_log(f"Waiting for the box to print its tunnel ({label})…")
        page.wait_for_timeout(3000)
    raise KcolabError(
        "The editor never printed a reachable tunnel hostname.",
        "Open the box tab, read the console, and try again.",
    )


def _best_ready(
    page, session_id: int | str | None = None
) -> tuple[dict | None, int, str]:
    _host, seconds_left, blob = _scrape(page)
    readies = _ready_items_for_session(blob, session_id)
    if not readies:
        _scroll_output(page)
        page.wait_for_timeout(1200)
        _host, seconds_left, blob = _scrape(page)
        readies = _ready_items_for_session(blob, session_id)
    return (readies[-1] if readies else None), seconds_left, blob


# ------------------------------------------------------------------- public api


def start(
    cfg,
    *,
    slug: str,
    kernel_id: int,
    on_log: Callable[[str], None],
    cancel=None,
    reload_from_server: bool = False,
) -> LaneSession:
    """Start - or adopt - the notebook's CPU interactive session."""
    ensure_browser(on_log)
    playwright = _playwright()
    with playwright() as p:
        _browser, context = _connect(p)
        existing = _find_editor(context, slug)
        page = _open_editor(context, slug, create=True)
        page.set_default_timeout(25000)
        if reload_from_server and existing is not None:
            try:
                page.reload(wait_until="domcontentloaded", timeout=90000)
                on_log("Reloaded the Kaggle editor to pick up the saved box cell.")
            except Exception as error:  # noqa: BLE001 - reopen below if reload fails
                on_log(f"Editor reload after save failed ({str(error)[:120]}); reopening tab.")
                try:
                    existing.close()
                except Exception:  # noqa: BLE001
                    pass
                page = context.new_page()
                page.set_default_timeout(25000)
                page.goto(
                    f"https://www.kaggle.com/code/{slug}/edit",
                    wait_until="domcontentloaded",
                    timeout=90000,
                )
        _wait_editor(page, on_log=on_log)
        on_log("Kaggle editor is open. Looking for an interactive session…")

        sessions = _wait_sessions(page, kernel_id, 20, cancel)
        text = _page_text(page)
        if (
            not sessions
            and "Session is starting" in text
            and "off (run a cell to start)" not in text
        ):
            on_log("The editor is already starting a draft session - waiting for it…")
            sessions = _wait_sessions(page, kernel_id, SESSION_WAIT, cancel)

        if sessions:
            run_id = int(sessions[0].get("kernelRunId") or 0)
            started = _stamp(sessions[0].get("dateCreated"))
            ready, _left, blob = _best_ready(page, run_id)
            if ready and _ready_live(ready):
                on_log(f"Interactive session {run_id} is live - adopting it.")
                return _lane_from_ready(ready, run_id, started, True)
            if ALIVE_RE.search(blob or ""):
                on_log(f"Session {run_id} is running; reading its tunnel…")
                ready, _left = _wait_ready(
                    page,
                    timeout=300,
                    on_log=on_log,
                    cancel=cancel,
                    label="live session",
                    session_id=run_id,
                )
                return _lane_from_ready(ready, run_id, started, True)
            # A draft session exists but its cell never ran (fresh tab).
            on_log("The draft session is idle; pressing Run All to boot the box.")
            baseline = {
                _ready_key(item)
                for item in _ready_items(blob or "")
                if _ready_key(item)
            }
            baseline |= _click_run_all(page, on_log, cancel)
            sessions = _wait_sessions(page, kernel_id, 120, cancel) or sessions
            run_id = int(sessions[0].get("kernelRunId") or 0)
            started = _stamp(sessions[0].get("dateCreated"))
            ready, _left = _wait_ready(
                page,
                timeout=READY_TIMEOUT,
                on_log=on_log,
                cancel=cancel,
                baseline=baseline,
                label="new session",
                session_id=run_id,
            )
            return _lane_from_ready(ready, run_id, started, False)

        cpu = _set_cpu(page)
        if cpu.get("ok"):
            on_log(
                "Accelerator → None (CPU only)."
                if cpu.get("changed")
                else "Accelerator is already CPU only."
            )
        else:
            on_log(f"Could not verify the accelerator: {cpu.get('reason')}")

        persistence = _set_persistence(page)
        if persistence.get("ok"):
            on_log(
                "Kaggle persistence → Variables and Files."
                if persistence.get("changed")
                else "Kaggle persistence is already on."
            )
        else:
            on_log(f"Could not enable Kaggle persistence: {persistence.get('reason')}")

        baseline_ready, _left, baseline_blob = _best_ready(page)
        baseline = {_ready_key(item) for item in _ready_items(baseline_blob)}
        baseline |= _click_run_all(page, on_log, cancel)
        sessions = _wait_sessions(page, kernel_id, 180, cancel)
        if not sessions:
            raise KcolabError(
                "Kaggle did not create an interactive session.",
                "Open the box tab and check the Session panel.",
            )
        run_id = int(sessions[0].get("kernelRunId") or 0)
        started = _stamp(sessions[0].get("dateCreated"))

        ready, seconds_left = _wait_ready(
            page,
            timeout=READY_TIMEOUT,
            on_log=on_log,
            cancel=cancel,
            baseline=baseline,
            label="new session",
            session_id=run_id,
        )
        return _lane_from_ready(ready, run_id, started, False)


def adopt(cfg) -> LaneSession | None:
    """Adopt a live interactive session from an already open editor tab.

    Passive: never starts Edge, never opens a tab, never clicks Run All.
    """
    if not cfg.notebook or not available():
        return None
    playwright = _playwright()
    try:
        with playwright() as p:
            _browser, context = _connect(p)
            page = _open_editor(context, cfg.notebook, create=False)
            if page is None:
                return None
            sessions = _interactive(_sessions(page, cfg.notebook_id))
            if not sessions:
                return None
            run_id = int(sessions[0].get("kernelRunId") or 0)
            started = _stamp(sessions[0].get("dateCreated"))
            ready, _seconds, _blob = _best_ready(page, run_id)
            if not _ready_live(ready):
                return None
            return _lane_from_ready(ready, run_id, started, True)
    except Exception:  # noqa: BLE001 - adoption is a bonus, never a blocker
        return None


def quick_save(cfg, on_log: Callable[[str], None]) -> dict:
    """Save the current notebook + output as a version (no execution)."""
    if not cfg.notebook:
        raise KcolabError("No box notebook is configured.")
    if not available():
        raise KcolabError(
            "The Kaggle editor tab is not reachable.",
            "Open “Edge AI” with the box tab, then retry.",
        )
    playwright = _playwright()
    with playwright() as p:
        _browser, context = _connect(p)
        # Self-heal: a closed tab would silently disable every checkpoint.
        page = _open_editor(context, cfg.notebook, create=True)
        if page is None:
            raise KcolabError(
                "The box editor tab could not be opened.",
                "Open the box notebook in Edge so Quick Save can run.",
            )
        result = page.evaluate(_QUICK_SAVE_JS)
        if not isinstance(result, dict) or not result.get("ok"):
            reason = (result or {}).get("reason") if isinstance(result, dict) else ""
            raise KcolabError(f"Quick Save did not run: {reason or 'unknown reason'}")
    on_log("Checkpoint saved as a Kaggle notebook version.")
    return result


def _wake(page) -> None:
    """Tell Chromium the tab is active so it is not frozen or discarded."""
    try:
        cdp = page.context.new_cdp_session(page)
    except Exception:  # noqa: BLE001 - CDP hints are a bonus, never a blocker
        return
    for method, params in (
        ("Page.setWebLifecycleState", {"state": "active"}),
        ("Emulation.setIdleOverride", {"isUserActive": True, "isScreenUnlocked": True}),
    ):
        try:
            cdp.send(method, params)
        except Exception:  # noqa: BLE001
            pass
    try:
        cdp.detach()
    except Exception:  # noqa: BLE001
        pass


def _install_keepalive(page) -> dict:
    """Install (or reuse) a 60 s kernel websocket inside the editor iframe."""
    for frame in page.frames:
        is_proxy = "jupyter-proxy" in (frame.url or "")
        if not is_proxy:
            try:
                host = str(frame.evaluate("() => location.hostname") or "")
            except Exception:  # noqa: BLE001 - frame can be navigating
                continue
            is_proxy = "jupyter-proxy" in host
        if not is_proxy:
            continue
        try:
            result = frame.evaluate(_KEEPALIVE_JS)
        except Exception as error:  # noqa: BLE001 - the frame can be navigating
            return {"ok": False, "reason": str(error)[:120]}
        return result if isinstance(result, dict) else {"ok": False, "reason": "bad result"}
    return {"ok": False, "reason": "no editor frame"}


def _answer_prompt(page) -> dict:
    """Click through Kaggle's 'Are you still there?' idle prompt if shown."""
    for frame in page.frames:
        try:
            result = frame.evaluate(_ANSWER_PROMPT_JS)
        except Exception:  # noqa: BLE001
            continue
        if isinstance(result, dict) and result.get("clicked"):
            return result
    return {"clicked": False}


def nudge(cfg) -> dict:
    """Keep the editor session out of Kaggle's 20-minute idle stop.

    Kaggle counts notebook UI activity, not kernel stdout, so a box that
    prints heartbeats all day still dies. A nudge sends trusted input, marks
    the tab active in Chromium, asks Kaggle for its session list and makes
    sure the persistent kernel websocket is installed.
    """
    if not cfg.notebook:
        return {"ok": False, "reason": "no notebook configured"}
    if not available():
        return {"ok": False, "reason": "browser"}
    playwright = _playwright()
    with playwright() as p:
        _browser, context = _connect(p)
        # Reopen a closed editor tab: without one Kaggle sees no activity and
        # idle-stops the box even while this keepalive keeps ticking.
        page = _open_editor(context, cfg.notebook, create=True)
        if page is None:
            return {"ok": False, "reason": "tab"}
        _wake(page)
        try:
            page.mouse.move(300, 220)
            page.mouse.move(304, 226)
        except Exception:  # noqa: BLE001 - input is only a hint
            pass
        try:
            sessions = _interactive(_sessions(page, cfg.notebook_id))
        except KcolabError as error:
            return {"ok": False, "reason": str(error)[:120]}
        keep = _install_keepalive(page)
        prompt = _answer_prompt(page)
        result = {
            "ok": bool(sessions),
            "sessions": len(sessions),
            "run_id": int(sessions[0].get("kernelRunId") or 0) if sessions else 0,
            "kernel": bool(keep.get("ok")),
            "ws": "reused" if keep.get("reused") else ("open" if keep.get("ok") else ""),
            "prompt": bool(prompt.get("clicked")),
        }
        if not sessions:
            result["reason"] = "no session"
        elif not keep.get("ok"):
            result["reason"] = f"kernel: {keep.get('reason') or 'unavailable'}"
        return result


def reset_interactive_sessions(
    cfg,
    on_log: Callable[[str], None] | None = None,
    cancel=None,
) -> dict:
    """Clear stuck/queued Kaggle editor sessions and refresh the notebook tab.

    Used by Restart box: dismisses "Error Starting Kernel", cancels every
    interactive session belonging to this notebook (including drafts that never
    printed a tunnel) and reloads the editor so the next Run All starts clean.
    """
    log = on_log or (lambda _line: None)
    if not available():
        return {"browser": False, "cancelled": 0, "reloaded": False}
    notebook = str(getattr(cfg, "notebook", "") or "")
    kernel_id = int(getattr(cfg, "notebook_id", 0) or 0)
    playwright = _playwright()
    with playwright() as p:
        _browser, context = _connect(p)
        editor = _find_editor(context, notebook) if notebook else None
        page = editor or _find_kaggle(context)
        opened = False
        if page is None:
            page = context.new_page()
            try:
                page.goto(
                    "https://www.kaggle.com/",
                    wait_until="domcontentloaded",
                    timeout=60000,
                )
            except Exception as error:  # noqa: BLE001
                try:
                    page.close()
                except Exception:  # noqa: BLE001
                    pass
                raise KcolabError(
                    f"Could not open Kaggle to reset sessions: {error}"
                ) from error
            opened = True
        cancelled = 0
        reloaded = False
        try:
            try:
                if page.evaluate(_DISMISS_ERROR_JS):
                    log("Dismissed Kaggle's “Error Starting Kernel” popup.")
            except Exception:  # noqa: BLE001 - no popup or page navigating
                pass
            try:
                sessions = _sessions(page, kernel_id)
            except KcolabError as error:
                detail = error.pretty() if hasattr(error, "pretty") else str(error)
                log(f"Could not list Kaggle sessions for restart: {detail}")
                sessions = []
            seen: set[int] = set()
            for item in sessions:
                if _session_terminal(item):
                    continue
                try:
                    run_id = int(item.get("kernelRunId") or 0)
                except (TypeError, ValueError):
                    run_id = 0
                if not run_id or run_id in seen:
                    continue
                seen.add(run_id)
                try:
                    result = page.evaluate(_CANCEL_JS, run_id)
                except Exception as error:  # noqa: BLE001
                    log(f"Could not cancel stuck session {run_id}: {str(error)[:120]}")
                    continue
                if isinstance(result, dict) and result.get("ok"):
                    cancelled += 1
                    log(f"Cancelled stuck Kaggle session {run_id}.")
                else:
                    detail = (result or {}).get("text") if isinstance(result, dict) else ""
                    log(
                        f"Kaggle did not cancel session {run_id}: "
                        f"{str(detail or '')[:120]}"
                    )
            if cancelled:
                try:
                    page.wait_for_timeout(1500)
                except Exception:  # noqa: BLE001
                    pass
            upload_stuck = False
            if editor is not None:
                try:
                    editor.reload(wait_until="domcontentloaded", timeout=90000)
                    _wait_editor(editor, timeout=60, on_log=log)
                    reloaded = True
                    log("Kaggle editor refreshed for a clean restart.")
                    upload_stuck = not _wait_upload_clear(
                        editor,
                        timeout=UPLOAD_WAIT,
                        on_log=log,
                        cancel=cancel,
                    )
                except KcolabError:
                    raise
                except Exception as error:  # noqa: BLE001
                    log(f"Editor refresh failed ({str(error)[:120]}); opening a fresh tab.")
                    try:
                        editor.close()
                    except Exception:  # noqa: BLE001
                        pass
        finally:
            if opened:
                try:
                    page.close()
                except Exception:  # noqa: BLE001
                    pass
        return {
            "browser": True,
            "cancelled": cancelled,
            "reloaded": reloaded,
            "upload_stuck": upload_stuck,
        }


def cancel_session(cfg, run_id: int) -> dict:
    """Cancel an interactive kernel via Kaggle's authenticated web RPC."""
    run = int(run_id or 0)
    if not run:
        raise KcolabError("No interactive run id to cancel.")
    if not available():
        raise KcolabError(
            "Edge's debug port is closed.",
            "Open “Edge AI” and the box tab, then retry.",
        )
    playwright = _playwright()
    with playwright() as p:
        _browser, context = _connect(p)
        page = _find_kaggle(context)
        opened = False
        if page is None:
            page = context.new_page()
            page.goto("https://www.kaggle.com/", wait_until="domcontentloaded", timeout=60000)
            opened = True
        try:
            result = page.evaluate(_CANCEL_JS, run)
        finally:
            if opened:
                page.close()
    if not isinstance(result, dict) or not result.get("ok"):
        detail = (result or {}).get("text") if isinstance(result, dict) else ""
        raise KcolabError(
            f"Kaggle refused to cancel run {run}.",
            str(detail or "")[:160],
        )
    return result
