"""Kaggle's JSON-over-HTTP RPC API.

The official `kaggle` CLI does not expose notebook *sessions*, but the service
under it does. Every call is ``POST {BASE}/{service}/{Method}`` with a
camelCase JSON body and an OAuth Bearer token.

The session mechanics here are inspired by the MIT-licensed kdev project
(github.com/kdev-cli/kdev), which independently reverse-engineered the same
endpoints. KColab keeps its own smaller client.
"""

from __future__ import annotations

import json
import threading
import time
from dataclasses import dataclass
from typing import Any, Iterator

import httpx

BASE = "https://api.kaggle.com/v1"
WEB_BASE = "https://www.kaggle.com/api/v1"
KERNELS = "kernels.KernelsApiService"

#: machine_shape values accepted by SaveKernel. None == CPU-only.
SHAPES = {
    "none": None,
    "t4": "NvidiaTeslaT4",
    "p100": "NvidiaTeslaP100",
    "tpu": "Tpu1VmV38",
    "l4": "NvidiaL4",
    "a100": "NvidiaTeslaA100",
    "h100": "NvidiaTeslaH100",
}

RETRY_STATUS = frozenset({429, 500, 502, 503, 504})
LIVE_STATES = frozenset({"RUNNING", "QUEUED"})
SAVING = "CANCEL_REQUESTED"
ENDED_STATES = frozenset({"COMPLETE", "ERROR", "CANCEL_ACKNOWLEDGED"})
NEVER_RUN = "NEVER_RUN"


class KaggleError(RuntimeError):
    """A Kaggle call failed. ``status`` is HTTP status, or 0 for transport."""

    def __init__(self, message: str, status: int = 0) -> None:
        super().__init__(message)
        self.status = status


@dataclass(frozen=True)
class Creds:
    username: str
    token: str = ""

    @property
    def headers(self) -> dict[str, str]:
        return {"Authorization": f"Bearer {self.token}"} if self.token else {}


_pool: httpx.Client | None = None
_pool_lock = threading.Lock()


def _post(url: str, **kwargs: Any) -> httpx.Response:
    """One keep-alive pool: a fresh TLS handshake per call is pure latency."""
    global _pool
    with _pool_lock:
        if _pool is None:
            _pool = httpx.Client(timeout=240.0, limits=httpx.Limits(max_keepalive_connections=8))
    return _pool.post(url, **kwargs)


def _get(url: str, **kwargs: Any) -> httpx.Response:
    """GET over the same pool (used by the legacy web status endpoint)."""
    global _pool
    with _pool_lock:
        if _pool is None:
            _pool = httpx.Client(timeout=240.0, limits=httpx.Limits(max_keepalive_connections=8))
    return _pool.get(url, **kwargs)


def _backoff(response: httpx.Response, attempt: int) -> float:
    try:
        after = float(response.headers.get("retry-after", "0"))
    except (TypeError, ValueError):
        after = 0.0
    return min(after, 30.0) if after > 0 else 2**attempt


def call(
    creds: Creds,
    method: str,
    payload: dict[str, Any] | None = None,
    service: str = KERNELS,
    attempts: int = 3,
) -> dict:
    url = f"{BASE}/{service}/{method}"
    tries = 0
    limited = 0
    while True:
        tries += 1
        last = tries >= attempts
        try:
            response = _post(url, json=payload or {}, headers=creds.headers, timeout=240.0)
        except httpx.HTTPError as error:
            if last:
                raise KaggleError(f"{method}: could not reach Kaggle ({error})") from error
            time.sleep(2 ** (tries - 1))
            continue

        if response.status_code == 429 and limited < 2:
            limited += 1
            tries -= 1
            time.sleep(_backoff(response, limited))
            continue
        if response.status_code in RETRY_STATUS and not last:
            time.sleep(_backoff(response, tries - 1))
            continue
        break

    if response.status_code == 401:
        raise KaggleError(f"{method}: Kaggle sign-in is missing or expired", 401)
    if response.status_code >= 400:
        raise KaggleError(f"{method}: {_message(response)}", response.status_code)

    try:
        body = response.json() if response.content else {}
    except ValueError as error:
        raise KaggleError(f"{method}: Kaggle sent something that is not JSON") from error
    if isinstance(body, dict) and body.get("error"):
        raise KaggleError(f"{method}: {body['error']}", response.status_code)
    return body


def _message(response: httpx.Response) -> str:
    try:
        body = response.json()
    except ValueError:
        body = None
    error = body.get("error") if isinstance(body, dict) else None
    if isinstance(error, dict) and error.get("message"):
        return f"{error['message']} (HTTP {response.status_code})"
    return f"HTTP {response.status_code}: {response.text[:200]}"


def save_kernel(
    creds: Creds,
    *,
    slug: str,
    title: str,
    source: str,
    machine_shape: str | None,
    timeout_seconds: int,
    run: bool = True,
    kernel_type: str = "script",
) -> dict:
    """Create-or-update the private box notebook and (optionally) run it.

    ``SAVE_AND_RUN_ALL`` is the magic: the top cell blocks, the container stays
    alive for ``sessionTimeoutSeconds``, and the tunnel stays reachable.
    """
    # Match kdev: omit machineShape entirely for CPU-only runs (a shape field
    # is what requests an accelerator; "None" is not sent over the wire).
    payload: dict[str, Any] = {
        "slug": slug,
        "newTitle": title,
        "text": source,
        "language": "python",
        "kernelType": kernel_type,
        "isPrivate": True,
        "enableInternet": True,
        "kernelExecutionType": "SAVE_AND_RUN_ALL" if run else "QUICK_SAVE",
        "sessionTimeoutSeconds": timeout_seconds,
        "kernelDataSources": [],
        "datasetDataSources": [],
    }
    if machine_shape:
        payload["machineShape"] = machine_shape
    existing = kernel_id(creds, slug)
    if existing:
        payload["id"] = existing
    return call(creds, "SaveKernel", payload, attempts=1)


def get_kernel(creds: Creds, slug: str, version: str = "") -> dict:
    """The notebook metadata plus the saved source from Kaggle's ``blob``.

    ``GetKernel`` returns ``metadata`` (id, currentVersionNumber, ...) and a
    separate ``blob`` object holding ``source``.  The source used to be
    dropped here, which made callers believe every notebook was still the
    placeholder and save a brand-new version on every launch.
    """
    user, _, kernel_slug = slug.partition("/")
    payload: dict[str, Any] = {"userName": user, "kernelSlug": kernel_slug}
    if version:
        payload["versionLabel"] = version
    body = call(creds, "GetKernel", payload)
    metadata = dict(body.get("metadata") or {})
    blob = body.get("blob")
    if isinstance(blob, dict):
        for key, value in blob.items():
            metadata.setdefault(key, value)
    return metadata


def kernel_id(creds: Creds, slug: str) -> int:
    try:
        return int(get_kernel(creds, slug).get("id") or 0)
    except (KaggleError, TypeError, ValueError):
        return 0


def current_version(creds: Creds, slug: str) -> int:
    try:
        return int(get_kernel(creds, slug).get("currentVersionNumber") or 0)
    except (KaggleError, TypeError, ValueError):
        return 0


def session_output(
    creds: Creds,
    slug: str,
    version: str = "",
    *,
    page_size: int = 500,
) -> list[dict]:
    """Every file a saved version left in /kaggle/working, with signed URLs."""
    user, _, kernel_slug = slug.partition("/")
    files: list[dict] = []
    token: str | None = None
    while True:
        payload: dict[str, Any] = {
            "userName": user,
            "kernelSlug": kernel_slug,
            "pageSize": page_size,
        }
        if version:
            payload["versionLabel"] = version
        if token:
            payload["pageToken"] = token
        response = call(creds, "ListKernelSessionOutput", payload)
        for item in response.get("files") or []:
            name = item.get("fileName")
            url = item.get("url")
            if name and url:
                files.append({"name": str(name), "url": str(url)})
        token = response.get("nextPageToken")
        if not token:
            return files


def session_status(creds: Creds, slug: str, version: str = "") -> dict:
    user, _, kernel_slug = slug.partition("/")
    payload: dict[str, Any] = {"userName": user, "kernelSlug": kernel_slug}
    if version:
        payload["versionLabel"] = version
    try:
        body = call(creds, "GetKernelSessionStatus", payload)
    except KaggleError as error:
        if error.status == 404:
            return {"status": "UNKNOWN" if version else NEVER_RUN}
        raise
    if isinstance(body, dict) and body.get("status"):
        return body
    fallback = _web_status(creds, slug, version)
    if fallback:
        return fallback
    return body if isinstance(body, dict) else {}


_WEB_STATUS = {
    "queued": "QUEUED",
    "newscript": "QUEUED",
    "running": "RUNNING",
    "complete": "COMPLETE",
    "error": "ERROR",
    "cancelrequested": "CANCEL_REQUESTED",
    "cancelacknowledged": "CANCEL_ACKNOWLEDGED",
    "cancelled": "CANCEL_ACKNOWLEDGED",
    "canceled": "CANCEL_ACKNOWLEDGED",
}


def _normalise_status(value: Any) -> str:
    text = str(value or "").strip()
    if not text:
        return ""
    key = "".join(ch for ch in text.lower() if ch.isalnum())
    return _WEB_STATUS.get(key, text.upper())


def _web_status(creds: Creds, slug: str, version: str = "") -> dict:
    """Fallback for runs whose RPC status is empty (queued/running on web)."""
    user, _, kernel_slug = slug.partition("/")
    params: dict[str, Any] = {"userName": user, "kernelSlug": kernel_slug}
    if version:
        params["versionLabel"] = version
    try:
        response = _get(
            f"{WEB_BASE}/kernels/status",
            params=params,
            headers=creds.headers,
            timeout=30.0,
        )
    except httpx.HTTPError:
        return {}
    if response.status_code >= 400:
        return {}
    try:
        body = response.json()
    except ValueError:
        return {}
    if not isinstance(body, dict):
        return {}
    status = _normalise_status(body.get("status"))
    if not status:
        return {}
    result: dict[str, Any] = {"status": status}
    message = body.get("failureMessage") or body.get("failure_message")
    if message:
        result["failureMessage"] = str(message)
    return result


def cancel_session(creds: Creds, kernel_session_id: int) -> dict:
    return call(creds, "CancelKernelSession", {"kernelSessionId": kernel_session_id})


def quota(creds: Creds) -> dict:
    return call(creds, "GetAcceleratorQuotaStatistics", {})


def stream_logs(
    creds: Creds,
    slug: str,
    version: str = "",
    *,
    wait_seconds: int = 30,
    idle: float | None = 30,
) -> Iterator[str]:
    """Yield live log lines (SSE) or the persisted JSON log after a run ends."""
    user, _, kernel_slug = slug.partition("/")
    payload: dict[str, Any] = {
        "userName": user,
        "kernelSlug": kernel_slug,
        "waitForLogsUrlSeconds": min(wait_seconds, 300),
    }
    if version:
        payload["versionLabel"] = version

    url = f"{BASE}/{KERNELS}/GetKernelSessionLogsStream"
    try:
        with httpx.stream(
            "POST",
            url,
            json=payload,
            headers=creds.headers,
            timeout=httpx.Timeout(30.0, read=idle),
        ) as response:
            if response.status_code >= 400:
                response.read()
                raise KaggleError(
                    f"logs: HTTP {response.status_code}: {response.text[:300]}",
                    response.status_code,
                )
            if "text/event-stream" in response.headers.get("content-type", ""):
                for line in response.iter_lines():
                    if line.startswith("data:"):
                        data = line[5:].strip()
                        if data == "END_OF_LOG":
                            return
                        yield _log_text(data)
            else:
                try:
                    entries = json.loads(response.read() or b"[]")
                except ValueError as error:
                    raise KaggleError(
                        "logs: Kaggle sent something that is not JSON",
                        response.status_code,
                    ) from error
                if not isinstance(entries, list):
                    entries = [entries]
                for entry in entries:
                    yield _log_text(entry)
    except httpx.TimeoutException:
        # Kaggle's log stream stalls routinely; an empty poll is not a failure.
        return


def _log_text(entry: Any) -> str:
    if isinstance(entry, str):
        try:
            entry = json.loads(entry)
        except json.JSONDecodeError:
            return entry
    if isinstance(entry, dict):
        return str(entry.get("data", entry.get("text", entry)))
    return str(entry)
