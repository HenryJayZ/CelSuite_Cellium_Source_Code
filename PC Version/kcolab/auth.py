"""Kaggle OAuth, one credential set per profile.

Kaggle's legacy username+key credentials are rejected by the session and quota
endpoints. The official CLI's browser flow is used once; its refresh token is
then kept in ~/.config/kcolab/creds and traded for 12-hour access tokens.

The refresh mechanics mirror the MIT-licensed kdev project.
"""

from __future__ import annotations

import json
import os
import subprocess
import sys
import threading
from datetime import UTC, datetime, timedelta
from pathlib import Path

from . import api, paths
from .errors import KcolabError

KAGGLE_CREDENTIALS = Path.home() / ".kaggle" / "credentials.json"
ACCOUNTS = "users.AccountService"
TOKEN_LIFETIME = timedelta(hours=12)
REFRESH_MARGIN = timedelta(hours=1)

_cache: dict[str, tuple[str, datetime]] = {}
_lock = threading.Lock()


def creds_path(profile: str) -> Path:
    return paths.CREDS_DIR / f"{profile}.json"


def signed_in(profile: str) -> bool:
    return creds_path(profile).exists()


def login(profile: str = "main") -> str:
    """Run the browser OAuth flow and file the result under this profile."""
    paths.ensure_dirs()
    before = KAGGLE_CREDENTIALS.read_text() if KAGGLE_CREDENTIALS.exists() else None
    try:
        proc = subprocess.run(
            [sys.executable, "-m", "kaggle", "auth", "login", "--force"],
            capture_output=True,
            text=True,
            timeout=300,
        )
    except subprocess.TimeoutExpired as error:
        raise KcolabError("Kaggle sign-in timed out.", "Try again from Settings.") from error
    except OSError as error:
        raise KcolabError(f"Could not start the Kaggle CLI: {error}") from error

    if proc.returncode != 0:
        detail = (proc.stderr or proc.stdout or "").strip()[-500:]
        raise KcolabError("Kaggle sign-in did not complete.", detail or "Check the browser window.")
    if not KAGGLE_CREDENTIALS.exists():
        raise KcolabError("Kaggle reported success but wrote no credentials.")

    data = json.loads(KAGGLE_CREDENTIALS.read_text())
    if not data.get("refresh_token"):
        raise KcolabError("Kaggle credentials have no refresh token.")
    _write_private(creds_path(profile), data)

    # Leave the user's own CLI login exactly as it was.
    if before is not None:
        KAGGLE_CREDENTIALS.write_text(before)
    elif KAGGLE_CREDENTIALS.exists():
        KAGGLE_CREDENTIALS.unlink(missing_ok=True)

    with _lock:
        _cache.pop(str(creds_path(profile)), None)
    return str(data.get("username") or "")


def _write_private(path: Path, data: dict) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    tmp = path.with_name(f".{path.name}.{os.getpid()}.tmp")
    fd = os.open(tmp, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
    with os.fdopen(fd, "w", encoding="utf-8") as handle:
        json.dump(data, handle, indent=2)
    os.chmod(tmp, 0o600)
    tmp.replace(path)


def _expiry(value: object) -> datetime | None:
    if not value or not isinstance(value, str):
        return None
    try:
        when = datetime.fromisoformat(value)
    except ValueError:
        return None
    return when if when.tzinfo else when.replace(tzinfo=UTC)


def _fresh(when: datetime) -> bool:
    return when - datetime.now(UTC) > REFRESH_MARGIN


def _mint(profile: str, refresh_token: str) -> tuple[str, datetime]:
    payload = {
        "refreshToken": refresh_token,
        "apiVersion": "API_VERSION_V1",
        "expirationDuration": f"{int(TOKEN_LIFETIME.total_seconds())}s",
    }
    try:
        response = api.call(api.Creds(""), "GenerateAccessToken", payload, service=ACCOUNTS)
    except api.KaggleError as error:
        if error.status in (400, 401, 403, 404):
            raise KcolabError(
                f"Kaggle no longer accepts {profile}'s sign-in.",
                "Sign in again from Settings.",
            ) from error
        raise KcolabError(f"Could not refresh {profile}'s sign-in ({error}).") from error

    token = str(response.get("token") or "")
    if not token:
        raise KcolabError("Kaggle sent no access token.")
    try:
        seconds = int(response.get("expiresIn") or 0)
    except (TypeError, ValueError):
        seconds = 0
    lifetime = timedelta(seconds=seconds) if seconds > 0 else TOKEN_LIFETIME
    return token, datetime.now(UTC) + lifetime


def access_token(profile: str = "main") -> str:
    path = creds_path(profile)
    key = str(path)
    with _lock:
        if not path.exists():
            raise KcolabError(f"{profile} is not signed in.", "Sign in from Settings.")
        cached = _cache.get(key)
        if cached and _fresh(cached[1]):
            return cached[0]

        try:
            data = json.loads(path.read_text())
        except (OSError, ValueError) as error:
            raise KcolabError(f"Could not read credentials for {profile!r}: {error}") from error
        if not isinstance(data, dict) or not data.get("refresh_token"):
            raise KcolabError(f"{profile}'s credentials have no refresh token.", "Sign in again.")

        token = str(data.get("access_token") or "")
        expires = _expiry(data.get("access_token_expiration"))
        if not token or expires is None or not _fresh(expires):
            token, expires = _mint(profile, str(data["refresh_token"]))
            data["access_token"] = token
            data["access_token_expiration"] = expires.isoformat()
            try:
                _write_private(path, data)
            except OSError:
                pass  # the token in memory is still valid

        _cache[key] = (token, expires)
        return token


def refresh_token(profile: str = "main") -> str:
    """The stored OAuth refresh token (used by the box-side keepalive)."""
    try:
        data = json.loads(creds_path(profile).read_text())
    except (OSError, ValueError):
        return ""
    return str(data.get("refresh_token") or "") if isinstance(data, dict) else ""


def creds(profile: str = "main") -> api.Creds:
    path = creds_path(profile)
    name = profile
    if path.exists():
        try:
            name = str(json.loads(path.read_text()).get("username") or profile)
        except (OSError, ValueError):
            pass
    return api.Creds(name, access_token(profile))


def forget(profile: str = "main") -> None:
    creds_path(profile).unlink(missing_ok=True)
    with _lock:
        _cache.pop(str(creds_path(profile)), None)
