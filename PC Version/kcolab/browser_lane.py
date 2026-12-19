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
READY_RE = re.compile(r"KCOLAB_READY host=(\S+)")
ALIVE_RE = re.compile(r"KCOLAB_ALIVE seconds_left=(\d+)")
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

#: How long the editor may take before its notebook UI is usable.
EDITOR_WAIT = 60
#: How long to wait for the editor to create/list an interactive session.
SESSION_WAIT = 120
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


# ---------------------------------------------------------------- session RPC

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


def _click_run_all(page, on_log: Callable[[str], None], cancel=None) -> None:
    deadline = time.monotonic() + 90
    last_note = 0.0
    while time.monotonic() < deadline:
        if cancel is not None and cancel.is_set():
            raise KcolabError("Fast lane cancelled.", "Kaggle may have started the session anyway.")
        _host, _left, blob = _scrape(page)
        if _stuck_editor(blob):
            raise KcolabError(
                "Kaggle's editor is stuck in an error state.",
                "Press “Restart box” in CelStudio to clear it and launch fresh.",
            )
        if _run_all_enabled(page):
            page.click('button[aria-label="Run All"]', timeout=15000)
            on_log("Run All sent - the box boot cell is starting.")
            return
        if time.monotonic() - last_note > 20:
            last_note = time.monotonic()
            on_log("Run All is still disabled - checking the Kaggle editor for errors…")
        page.wait_for_timeout(2000)
    raise KcolabError(
        "Run All stayed disabled in the editor.",
        "Open the box tab and press Run All once, then retry.",
    )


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
    hosts = READY_RE.findall(blob)
    alive = ALIVE_RE.findall(blob)
    return (hosts[-1] if hosts else "", int(alive[-1]) if alive else 0, blob)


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
) -> tuple[str, int]:
    baseline = baseline or set()
    deadline = time.monotonic() + timeout
    last_note = 0.0
    last_scroll = 0.0
    uploading_since: float | None = None
    dns_since: dict[str, float] = {}
    while time.monotonic() < deadline:
        if cancel is not None and cancel.is_set():
            raise KcolabError(
                "Fast lane cancelled.",
                "The Kaggle editor may still be starting the session.",
            )
        host, seconds_left, blob = _scrape(page)
        text = blob or ""
        if _stuck_editor(text):
            raise KcolabError(
                "Kaggle's editor is stuck in an error state.",
                "Press “Restart box” in CelStudio to clear it and launch fresh.",
            )
        if "Waiting for previous session to upload results" in text:
            if uploading_since is None:
                uploading_since = time.monotonic()
                on_log("Kaggle is waiting for the previous session to finish uploading…")
            elif time.monotonic() - uploading_since > 90:
                raise KcolabError(
                    "Kaggle stayed stuck waiting for the previous session to upload.",
                    "Press “Restart box” in CelStudio to cancel it and start fresh.",
                )
        else:
            uploading_since = None
        if host and host not in baseline:
            if _tunnel_resolves(host):
                return host, seconds_left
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
                return host, seconds_left
            if time.monotonic() - last_note > 30:
                last_note = time.monotonic()
                on_log(f"Tunnel found ({host}); waiting for DNS…")
        if host and baseline and host in baseline and time.monotonic() - last_note > 30:
            last_note = time.monotonic()
            on_log("Old console output is still visible; waiting for the new tunnel…")
        if time.monotonic() - last_scroll > 20:
            last_scroll = time.monotonic()
            _scroll_output(page)
        if time.monotonic() - last_note > 30:
            last_note = time.monotonic()
            on_log(f"Waiting for the box to print its tunnel ({label})…")
        page.wait_for_timeout(3000)
    raise KcolabError(
        "The editor never printed a reachable tunnel hostname.",
        "Open the box tab, read the console, and try again.",
    )


def _best_ready(page) -> tuple[str, int, str]:
    host, seconds_left, blob = _scrape(page)
    if not host:
        _scroll_output(page)
        page.wait_for_timeout(1200)
        host, seconds_left, blob = _scrape(page)
    return host, seconds_left, blob


# ------------------------------------------------------------------- public api


def start(
    cfg,
    *,
    slug: str,
    kernel_id: int,
    on_log: Callable[[str], None],
    cancel=None,
) -> LaneSession:
    """Start - or adopt - the notebook's CPU interactive session."""
    ensure_browser(on_log)
    playwright = _playwright()
    with playwright() as p:
        _browser, context = _connect(p)
        page = _open_editor(context, slug, create=True)
        page.set_default_timeout(25000)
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
            host, _left, blob = _best_ready(page)
            if host and _tunnel_resolves(host):
                on_log(f"Interactive session {run_id} is live - adopting it.")
                return LaneSession(
                    host=host,
                    run_id=run_id,
                    started_at=started or time.time(),
                    adopted=True,
                )
            if ALIVE_RE.search(blob or ""):
                on_log(f"Session {run_id} is running; reading its tunnel…")
                host, _left = _wait_ready(
                    page,
                    timeout=300,
                    on_log=on_log,
                    cancel=cancel,
                    label="live session",
                )
                return LaneSession(
                    host=host,
                    run_id=run_id,
                    started_at=started or time.time(),
                    adopted=True,
                )
            # A draft session exists but its cell never ran (fresh tab).
            on_log("The draft session is idle; pressing Run All to boot the box.")
            baseline = set(READY_RE.findall(blob or ""))
            _click_run_all(page, on_log, cancel)
            sessions = _wait_sessions(page, kernel_id, 120, cancel) or sessions
            run_id = int(sessions[0].get("kernelRunId") or 0)
            started = _stamp(sessions[0].get("dateCreated"))
            host, _left = _wait_ready(
                page,
                timeout=READY_TIMEOUT,
                on_log=on_log,
                cancel=cancel,
                baseline=baseline,
                label="new session",
            )
            return LaneSession(
                host=host,
                run_id=run_id,
                started_at=started or time.time(),
                adopted=False,
            )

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

        baseline_host, _left, baseline_blob = _best_ready(page)
        baseline = set(READY_RE.findall(baseline_blob))
        _click_run_all(page, on_log, cancel)
        sessions = _wait_sessions(page, kernel_id, 180, cancel)
        if not sessions:
            raise KcolabError(
                "Kaggle did not create an interactive session.",
                "Open the box tab and check the Session panel.",
            )
        run_id = int(sessions[0].get("kernelRunId") or 0)
        started = _stamp(sessions[0].get("dateCreated"))

        host, seconds_left = _wait_ready(
            page,
            timeout=READY_TIMEOUT,
            on_log=on_log,
            cancel=cancel,
            baseline=baseline,
            label="new session",
        )
        return LaneSession(
            host=host,
            run_id=run_id,
            started_at=started or time.time(),
            adopted=False,
        )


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
            host, _seconds, _blob = _best_ready(page)
            if not host or not _tunnel_resolves(host):
                return None
            return LaneSession(
                host=host,
                run_id=run_id,
                started_at=started or time.time(),
                adopted=True,
            )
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
            for item in _interactive(sessions):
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
            if editor is not None:
                try:
                    editor.reload(wait_until="domcontentloaded", timeout=90000)
                    _wait_editor(editor, timeout=60, on_log=log)
                    reloaded = True
                    log("Kaggle editor refreshed for a clean restart.")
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
        return {"browser": True, "cancelled": cancelled, "reloaded": reloaded}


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
