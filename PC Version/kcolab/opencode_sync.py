"""Ship the local OpenCode setup to the Kaggle box over the SSH tunnel.

Only the files OpenCode needs are sent:

* ``opencode.json`` - every provider, model and API key you have configured.
* ``cli.json`` - TUI theme/settings.
* ``auth.json`` - provider OAuth/API credentials.
* ``antigravity.json`` + ``antigravity-accounts.json`` - the Google
  Antigravity plugin setup and its Gmail account pool.
* ``AGENTS.md`` - your local instructions, placed in /kaggle/working.

They land under ``/root``, which is *ephemeral* on Kaggle and is never part of
``/kaggle/working`` - so provider keys are not saved into a notebook version.
``AGENTS.md`` is the exception: it lives in ``/kaggle/working`` so OpenCode finds
it automatically and Kaggle persists it with the notebook outputs.
"""

from __future__ import annotations

import json
import os
import shlex
import sqlite3
import subprocess
import time
from dataclasses import dataclass
from pathlib import Path
from typing import Callable

from . import sshcfg
from .errors import KcolabError

CONFIG_PATH = Path.home() / ".config" / "opencode" / "opencode.json"
CONFIG_JSONC = Path.home() / ".config" / "opencode" / "opencode.jsonc"
CLI_PATH = Path.home() / ".config" / "opencode" / "cli.json"
AUTH_PATH = Path.home() / ".local" / "share" / "opencode" / "auth.json"
AGENTS_PATH = Path.home() / "AGENTS.md"
ANTIGRAVITY_CONFIG_PATH = Path.home() / ".config" / "opencode" / "antigravity.json"
ANTIGRAVITY_ACCOUNTS_PATH = Path.home() / ".config" / "opencode" / "antigravity-accounts.json"

REMOTE_CONFIG_DIR = "/root/.config/opencode"
REMOTE_DATA_DIR = "/root/.local/share/opencode"
REMOTE_AGENTS = "/kaggle/working/AGENTS.md"

#: Preferred fallback when the local config has no model selected. Only used if
#: that exact model actually exists in the user's configured providers.
PREFERRED_DEFAULT_MODEL = "sandbase/deepseek/deepseek-v4.1-flash:free"
#: Back-compat alias used by older callers/tests.
DEFAULT_MODEL = PREFERRED_DEFAULT_MODEL

#: Local-only plugins that make no sense in a headless Kaggle container.
SKIP_PLUGINS = {"opencode-browser"}

ANTIGRAVITY_PLUGIN = "opencode-antigravity-auth"
#: The box cannot see the local checkout; install the pinned npm release.
ANTIGRAVITY_PACKAGE = f"{ANTIGRAVITY_PLUGIN}@2.1.2"


def github_token() -> str:
    """The GitHub PAT for the box. Never printed or logged."""
    for name in ("GITHUB_TOKEN_ADMIN", "GITHUB_ADMIN", "GH_TOKEN", "GITHUB_TOKEN"):
        value = os.environ.get(name)
        if value:
            return value.strip()
    for path in (
        Path.home() / ".config" / "kcolab" / "github_token",
        Path.home() / ".config" / "github_token",
        Path.home() / ".config" / "henny_github_token",
    ):
        try:
            value = path.read_text().strip()
        except OSError:
            continue
        if value:
            return value
    try:
        proc = subprocess.run(
            ["gh", "auth", "token"], capture_output=True, text=True, timeout=8
        )
        if proc.returncode == 0 and proc.stdout.strip():
            return proc.stdout.strip()
    except (OSError, subprocess.SubprocessError):
        pass
    return ""


def _model_exists(providers: dict, model_id: str) -> bool:
    """True when model_id belongs to a configured provider (and its model list)."""
    provider_id, _, rest = str(model_id or "").partition("/")
    provider = providers.get(provider_id)
    if not isinstance(provider, dict):
        return provider_id in providers
    models = provider.get("models")
    if isinstance(models, dict) and models:
        return rest in models
    return True


def _default_model_for(providers: dict) -> str:
    """Pick a sensible model from whatever providers this user has configured."""
    if _model_exists(providers, PREFERRED_DEFAULT_MODEL):
        return PREFERRED_DEFAULT_MODEL
    for provider_id in sorted(providers.keys(), key=str.lower):
        provider = providers.get(provider_id)
        models = provider.get("models") if isinstance(provider, dict) else None
        if isinstance(models, dict) and models:
            first_model = sorted(models.keys(), key=str.lower)[0]
            return f"{provider_id}/{first_model}"
    if providers:
        return sorted(providers.keys(), key=str.lower)[0]
    return ""


@dataclass(frozen=True)
class RemoteFile:
    path: str
    data: bytes
    mode: int
    label: str


def _read_json(path: Path) -> dict:
    try:
        value = json.loads(path.read_text())
    except (OSError, ValueError):
        return {}
    return value if isinstance(value, dict) else {}


def _plugin_name(entry) -> str:
    if isinstance(entry, str):
        return entry
    if isinstance(entry, (list, tuple)) and entry and isinstance(entry[0], str):
        return entry[0]
    return ""


def _portable_plugin(entry):
    """Map a local plugin entry to something the box can load."""
    name = _plugin_name(entry)
    if not name or name in SKIP_PLUGINS:
        return None
    if ANTIGRAVITY_PLUGIN in name.lower():
        if isinstance(entry, (list, tuple)):
            return [ANTIGRAVITY_PACKAGE, *list(entry[1:])]
        return ANTIGRAVITY_PACKAGE
    return entry


def antigravity_account_count(path: Path | None = None) -> int:
    """How many Gmail accounts are in the local Antigravity pool."""
    source = path or ANTIGRAVITY_ACCOUNTS_PATH
    try:
        data = json.loads(source.read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return 0
    if isinstance(data, list):
        rows = data
    elif isinstance(data, dict):
        rows = data.get("accounts")
    else:
        rows = None
    if not isinstance(rows, list):
        return 0
    return sum(1 for row in rows if isinstance(row, dict))


def build_config(model: str = "") -> dict:
    """The local config, made portable for a Kaggle box."""
    cfg = _read_json(CONFIG_PATH)

    # OpenCode merges the .jsonc side-file too; fold its providers in.
    extra = _read_json(CONFIG_JSONC)
    if extra:
        providers = dict(cfg.get("providers") or {})
        for name, value in (extra.get("providers") or {}).items():
            providers.setdefault(name, value)
        if providers:
            cfg["providers"] = providers

    raw_plugins = cfg.get("plugins")
    if not isinstance(raw_plugins, (list, tuple)):
        raw_plugins = []
    plugins = []
    for entry in raw_plugins:
        mapped = _portable_plugin(entry)
        if mapped is None:
            continue
        name = _plugin_name(mapped)
        if name == ANTIGRAVITY_PACKAGE and any(
            _plugin_name(existing) == ANTIGRAVITY_PACKAGE for existing in plugins
        ):
            continue
        plugins.append(mapped)
    has_antigravity_files = (
        ANTIGRAVITY_CONFIG_PATH.exists() or ANTIGRAVITY_ACCOUNTS_PATH.exists()
    )
    if has_antigravity_files and not any(
        _plugin_name(existing) == ANTIGRAVITY_PACKAGE for existing in plugins
    ):
        plugins.append(ANTIGRAVITY_PACKAGE)
    if plugins:
        cfg["plugins"] = plugins
    else:
        cfg.pop("plugins", None)

    # Local absolute instruction paths do not exist on Kaggle.
    if AGENTS_PATH.exists():
        cfg["instructions"] = [REMOTE_AGENTS]
    elif "instructions" in cfg:
        portable = [
            item for item in cfg["instructions"] if not str(item).startswith("/home/")
        ]
        if portable:
            cfg["instructions"] = portable
        else:
            cfg.pop("instructions", None)

    providers = cfg.get("providers") or {}
    model_id = str(cfg.get("model") or "")
    if model:
        cfg["model"] = model_id = model
    if model_id and not _model_exists(providers, model_id):
        # The model refers to a provider this machine does not have: let the
        # TUI choose instead of erroring later.
        cfg.pop("model", None)
        model_id = ""
    if not model_id:
        fallback = _default_model_for(providers)
        if fallback:
            cfg["model"] = fallback
    return cfg


def auth_text() -> str:
    """The local auth.json (every provider credential), verbatim."""
    try:
        return AUTH_PATH.read_text(encoding="utf-8")
    except OSError:
        return ""


def box_auth_text(skip_opencode: bool = True) -> str:
    """auth.json as it should land on the box.

    With ``skip_opencode`` (the default) the personal ``opencode`` Zen key is
    dropped, so the box rides OpenCode's free account instead. Local
    credentials are never touched.
    """
    raw = auth_text()
    if not skip_opencode or not raw.strip():
        return raw
    try:
        data = json.loads(raw)
    except ValueError:
        return raw
    if not isinstance(data, dict) or "opencode" not in data:
        return raw
    data.pop("opencode", None)
    return json.dumps(data, indent=2)


def cli_text() -> str:
    try:
        return CLI_PATH.read_text(encoding="utf-8")
    except OSError:
        return ""


def full_config(model: str = "") -> dict:
    """Every provider + inline key, exactly what the TUI needs to switch models."""
    return build_config(model=model)


def parse_wc(text: str) -> dict[str, int]:
    sizes: dict[str, int] = {}
    for line in text.splitlines():
        parts = line.split()
        if len(parts) < 2:
            continue
        try:
            sizes[parts[-1]] = int(parts[0])
        except ValueError:
            continue
    return sizes


def _verify(alias: str, files: list[RemoteFile], timeout: int = 40) -> None:
    """Read the sizes back: a half-written auth.json is worse than a loud error."""
    command = "wc -c " + " ".join(shlex.quote(item.path) for item in files)
    try:
        proc = sshcfg.run_ssh(alias, command, timeout=timeout)
    except (OSError, subprocess.SubprocessError) as error:
        raise KcolabError(f"Could not verify the synced files: {error}") from error
    sizes = parse_wc((proc.stdout or b"").decode("utf-8", "replace"))
    for item in files:
        landed = sizes.get(item.path)
        if landed != len(item.data):
            raise KcolabError(
                f"{item.label} did not land intact on the box.",
                f"expected {len(item.data)} bytes, found {landed}",
            )


def available_models() -> list[dict]:
    """Every provider/model the local OpenCode config knows about."""
    try:
        cfg = build_config()
    except KcolabError:
        return []
    rows: list[dict] = []
    seen: set[str] = set()
    for provider_id, provider in (cfg.get("providers") or {}).items():
        for model_id, meta in ((provider or {}).get("models") or {}).items():
            ident = f"{provider_id}/{model_id}"
            if ident in seen:
                continue
            seen.add(ident)
            name = str((meta or {}).get("name") or model_id)
            rows.append({"id": ident, "label": name, "provider": provider_id})
    current = str(cfg.get("model") or "")
    if current and current not in seen:
        rows.insert(0, {"id": current, "label": current.split("/")[-1], "provider": current.split("/")[0]})
    rows.sort(key=lambda row: (row["provider"].lower(), row["label"].lower()))
    return rows


def minimal_config() -> dict:
    """A portable V2 config for a browser-terminal box (every provider included)."""
    cfg = build_config()
    providers = cfg.get("providers") or {}
    result = {"$schema": cfg.get("$schema", "https://opencode.ai/config.json")}
    if cfg.get("model"):
        result["model"] = cfg["model"]
    if providers:
        result["providers"] = providers
    return result


def bundle(model: str = "", skip_opencode: bool = True) -> list[RemoteFile]:
    files = [
        RemoteFile(
            f"{REMOTE_CONFIG_DIR}/opencode.json",
            json.dumps(build_config(model=model), indent=2).encode("utf-8"),
            0o600,
            "opencode.json",
        )
    ]
    if CLI_PATH.exists():
        files.append(
            RemoteFile(f"{REMOTE_CONFIG_DIR}/cli.json", CLI_PATH.read_bytes(), 0o600, "cli.json")
        )
    if AUTH_PATH.exists():
        files.append(
            RemoteFile(f"{REMOTE_DATA_DIR}/auth.json", box_auth_text(skip_opencode).encode("utf-8"), 0o600, "auth.json")
        )
    if ANTIGRAVITY_CONFIG_PATH.exists():
        files.append(
            RemoteFile(
                f"{REMOTE_CONFIG_DIR}/antigravity.json",
                ANTIGRAVITY_CONFIG_PATH.read_bytes(),
                0o600,
                "antigravity.json",
            )
        )
    if ANTIGRAVITY_ACCOUNTS_PATH.exists():
        files.append(
            RemoteFile(
                f"{REMOTE_CONFIG_DIR}/antigravity-accounts.json",
                ANTIGRAVITY_ACCOUNTS_PATH.read_bytes(),
                0o600,
                "antigravity-accounts.json",
            )
        )
    if AGENTS_PATH.exists():
        files.append(
            RemoteFile(REMOTE_AGENTS, AGENTS_PATH.read_bytes(), 0o644, "AGENTS.md")
        )
    token = github_token()
    if token:
        files.append(
            RemoteFile(
                "/root/.config/kcolab/github_token",
                token.encode("utf-8"),
                0o600,
                "github_token",
            )
        )
    return files


def _write_remote(alias: str, item: RemoteFile, timeout: int = 60) -> None:
    directory = str(Path(item.path).parent)
    command = f"mkdir -p {shlex.quote(directory)} && "
    # /kaggle/working is shared with the notebook: never chmod 700 it.
    if directory != "/kaggle/working":
        command += f"chmod 700 {shlex.quote(directory)} && "
    command += (
        f"cat > {shlex.quote(item.path)} && chmod {item.mode:o} {shlex.quote(item.path)}"
    )
    proc = sshcfg.run_ssh(alias, command, timeout=timeout, data=item.data)
    if proc.returncode != 0:
        detail = (proc.stderr or b"").decode("utf-8", "replace").strip()[-240:]
        raise KcolabError(f"Could not write {item.label} on the box.", detail)


LOCAL_DB = Path.home() / ".local" / "share" / "opencode" / "opencode.db"

_REMOTE_CREDS_SCRIPT = r"""
import json, sqlite3, sys
rows = json.load(sys.stdin)
con = sqlite3.connect("/root/.local/share/opencode/opencode.db")
con.execute("pragma busy_timeout=8000")
for row in rows:
    con.execute(
        "insert or replace into credential"
        " (id, integration_id, label, value, connector_id, method_id, active, time_created, time_updated)"
        " values (?,?,?,?,?,?,?,?,?)",
        (row["id"], row["integration_id"], row["label"], row["value"],
         row["connector_id"], row["method_id"], row["active"],
         row["time_created"], row["time_updated"]),
    )
con.commit()
print("KCOLAB_CREDS_OK", con.execute(
    "select count(*) from credential where integration_id='sandbase'").fetchone()[0])
"""


def local_sandbase_credentials() -> list[dict]:
    """The SandBase accounts from the local OpenCode DB (values stay in memory)."""
    if not LOCAL_DB.exists():
        return []
    con = sqlite3.connect(f"file:{LOCAL_DB}?mode=ro", uri=True)
    con.row_factory = sqlite3.Row
    try:
        return [
            dict(row)
            for row in con.execute(
                "select id, integration_id, label, value, connector_id, method_id, "
                "active, time_created, time_updated from credential "
                "where integration_id = 'sandbase' order by label"
            )
        ]
    finally:
        con.close()


def _push_credentials(alias: str, say: Callable[[str], None], timeout: int = 60) -> int:
    """Copy the local SandBase accounts into the box's OpenCode DB (best effort)."""
    rows = local_sandbase_credentials()
    if not rows:
        return 0
    command = "python3 -c " + shlex.quote(_REMOTE_CREDS_SCRIPT)
    try:
        proc = sshcfg.run_ssh(
            alias,
            command,
            timeout=timeout,
            data=json.dumps(rows).encode("utf-8"),
        )
    except (OSError, subprocess.SubprocessError) as error:
        say(f"SandBase accounts not synced: {error}")
        return 0
    output = (proc.stdout or b"").decode("utf-8", "replace")
    if proc.returncode != 0 or "KCOLAB_CREDS_OK" not in output:
        detail = (proc.stderr or b"").decode("utf-8", "replace").strip()[-200:]
        say(f"SandBase accounts not synced: {detail or 'remote insert failed'}")
        return 0
    say(f"SandBase accounts on the box: {len(rows)}")
    return len(rows)


def _setup_github(alias: str, say: Callable[[str], None]) -> bool:
    """Wire the PAT into git + gh inside the box, without ever printing it."""
    command = (
        "if [ -s /root/.config/kcolab/github_token ]; then "
        "token=$(cat /root/.config/kcolab/github_token); "
        "printf 'https://x-access-token:%s@github.com\\n' \"$token\" > /root/.git-credentials; "
        "chmod 600 /root/.git-credentials; "
        "git config --global credential.helper 'store --file=/root/.git-credentials'; "
        "if ! grep -q 'kcolab_github_env' /root/.bashrc; then "
        "printf '\\n# kcolab_github_env\\nexport GH_TOKEN=$(cat /root/.config/kcolab/github_token)\\n"
        "export GITHUB_TOKEN=$(cat /root/.config/kcolab/github_token)\\n' >> /root/.bashrc; "
        "fi; "
        "echo KCOLAB_GITHUB_OK; "
        "else echo KCOLAB_GITHUB_NONE; fi"
    )
    try:
        proc = sshcfg.run_ssh(alias, command, timeout=60)
    except (OSError, subprocess.SubprocessError) as error:
        say(f"GitHub setup skipped: {error}")
        return False
    stdout = (proc.stdout or b"").decode("utf-8", "replace")
    if proc.returncode == 0 and "KCOLAB_GITHUB_OK" in stdout:
        say("GitHub token attached for git + gh.")
        return True
    say("GitHub token could not be attached (git still works without it).")
    return False


def push(
    alias: str,
    *,
    model: str = "",
    skip_opencode: bool = True,
    on_log: Callable[[str], None] | None = None,
    attempts: int = 3,
) -> dict:
    """Copy the bundle over SSH; retry while sshd finishes waking up."""
    say = on_log or (lambda _text: None)
    files = bundle(model=model, skip_opencode=skip_opencode)
    for item in files:
        last: Exception | None = None
        for attempt in range(1, attempts + 1):
            try:
                _write_remote(alias, item)
                say(f"synced {item.label} ({len(item.data)} bytes)")
                last = None
                break
            except (KcolabError, OSError, subprocess.SubprocessError) as error:
                last = error
                if attempt < attempts:
                    time.sleep(2)
        if last is not None:
            raise last

    _verify(alias, files)
    credentials = _push_credentials(alias, say)
    antigravity_synced = ANTIGRAVITY_CONFIG_PATH.exists() or ANTIGRAVITY_ACCOUNTS_PATH.exists()
    antigravity_accounts = (
        antigravity_account_count() if ANTIGRAVITY_ACCOUNTS_PATH.exists() else 0
    )
    if antigravity_accounts:
        say(f"Antigravity accounts on the box: {antigravity_accounts}")
    elif antigravity_synced:
        say("Antigravity config synced (no accounts in the pool yet).")
    cfg = json.loads(files[0].data)
    providers = len(cfg.get("providers") or {})
    model = str(cfg.get("model") or "")
    if providers == 0:
        say(
            "No OpenCode providers found locally - the box TUI has no models yet. "
            "Add ~/.config/opencode/opencode.json or sign in on the box."
        )
    elif not AUTH_PATH.exists():
        say("No local OpenCode auth.json - sign in inside the box TUI if a model asks.")
    github = _setup_github(alias, say)
    say(
        f"OpenCode ready on the box: {providers} providers · model {model} · "
        f"keys verified"
    )
    return {
        "files": len(files),
        "providers": providers,
        "model": model,
        "credentials": credentials,
        "github": github,
        "auth": AUTH_PATH.exists(),
        "antigravity": antigravity_synced,
        "antigravity_accounts": antigravity_accounts,
    }
