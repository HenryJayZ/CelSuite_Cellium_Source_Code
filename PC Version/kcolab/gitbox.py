"""Git operations on the Kaggle box, driven over SSH.

Everything is plain ``git`` (plus ``gh`` for private clones) run with
``git -C <repo>``, so the box's own credential helper — the GitHub PAT we
attach at boot — does the authentication. Parsing happens locally on the
output, which keeps the remote side to zero dependencies.
"""

from __future__ import annotations

import shlex
import subprocess
from typing import Callable, Sequence

from .errors import KcolabError

#: Commit identity fallback when the box has none configured.
FALLBACK_NAME = "KColab"
FALLBACK_EMAIL = "kcolab@localhost"

#: Keep diffs and clone logs small enough to cross a flaky tunnel.
DIFF_LIMIT = 200_000


def _ssh(alias: str, command: str, timeout: int = 120) -> tuple[int, str, str]:
    if not alias:
        raise KcolabError("No box is attached.", "Launch a Kaggle box first.")
    try:
        proc = subprocess.run(
            [
                "ssh",
                "-o",
                "BatchMode=yes",
                "-o",
                "ConnectTimeout=15",
                "-o",
                "ServerAliveInterval=15",
                alias,
                command,
            ],
            capture_output=True,
            timeout=timeout,
        )
    except (OSError, subprocess.SubprocessError) as error:
        raise KcolabError(f"Lost the connection to the box: {error}") from error
    return (
        proc.returncode,
        (proc.stdout or b"").decode("utf-8", "replace"),
        (proc.stderr or b"").decode("utf-8", "replace"),
    )


def _git(
    alias: str,
    cwd: str,
    args: Sequence[str],
    *,
    timeout: int = 120,
    check: bool = True,
) -> str:
    command = "git -C %s %s" % (
        shlex.quote(cwd),
        " ".join(shlex.quote(str(arg)) for arg in args),
    )
    code, out, err = _ssh(alias, command, timeout)
    if check and code != 0:
        detail = (err or out).strip().splitlines()[-1:] or ["no output"]
        raise KcolabError(f"git {args[0]} failed on the box.", detail[0][-240:])
    return out


# --------------------------------------------------------------------- parsing


def _unquote(text: str) -> str:
    if len(text) >= 2 and text.startswith('"') and text.endswith('"'):
        body = text[1:-1]
        try:
            return body.encode("utf-8").decode("unicode_escape")
        except (UnicodeDecodeError, ValueError):
            return body
    return text


def parse_status(raw: str) -> dict:
    """Parse ``git status --porcelain=v1 -b`` into {"branch", "changes", …}."""
    branch = ""
    upstream = ""
    ahead = 0
    behind = 0
    changes: list[dict] = []
    for line in raw.splitlines():
        if not line:
            continue
        if line.startswith("## "):
            header = line[3:]
            if "..." in header:
                branch, _, rest = header.partition("...")
                upstream = rest.split(" ")[0]
            else:
                branch = header.split(" ")[0]
            for token, key in (("ahead ", "ahead"), ("behind ", "behind")):
                if token in header:
                    digits = header.split(token)[1].split("]")[0].split(",")[0].strip()
                    if digits.isdigit():
                        if key == "ahead":
                            ahead = int(digits)
                        else:
                            behind = int(digits)
            continue
        code = line[:2]
        path = line[3:]
        if " -> " in path:
            path = path.split(" -> ")[-1]
        changes.append({"status": code.strip() or "??", "path": _unquote(path)})
    return {
        "branch": branch or "(detached)",
        "upstream": upstream,
        "ahead": ahead,
        "behind": behind,
        "changes": changes,
    }


def parse_log(raw: str) -> list[dict]:
    rows = []
    for line in raw.splitlines():
        parts = line.split("\x1f")
        if len(parts) != 4:
            continue
        rows.append(
            {"hash": parts[0], "date": parts[1], "subject": parts[2], "author": parts[3]}
        )
    return rows


def parse_branches(raw: str) -> list[dict]:
    rows = []
    for line in raw.splitlines():
        parts = line.split()
        if not parts:
            continue
        rows.append({"name": parts[0], "current": len(parts) > 1 and parts[1] == "*"})
    return rows


# ----------------------------------------------------------------- operations


def repo_root(alias: str, cwd: str) -> str:
    out = _git(alias, cwd, ["rev-parse", "--show-toplevel"], timeout=30, check=False)
    return out.strip().splitlines()[-1] if out.strip() else ""


def status(alias: str, cwd: str = "/kaggle/working") -> dict:
    root = repo_root(alias, cwd)
    if not root:
        return {"repo": False, "cwd": cwd, "changes": [], "commits": [], "branch": ""}
    raw = _git(alias, root, ["status", "--porcelain=v1", "-b", "--untracked-files=all"])
    parsed = parse_status(raw)
    log = _git(
        alias,
        root,
        ["log", "-n", "15", "--date=short", "--pretty=format:%h%x1f%ad%x1f%s%x1f%an"],
        check=False,
    )
    remotes = _git(alias, root, ["remote", "-v"], check=False)
    branches = _git(
        alias, root, ["branch", "--list", "--format=%(refname:short) %(HEAD)"], check=False
    )
    parsed.update(
        {
            "repo": True,
            "cwd": cwd,
            "root": root,
            "commits": parse_log(log),
            "branches": parse_branches(branches),
            "remotes": [
                line.split()[0]
                for line in remotes.splitlines()
                if line.strip() and len(line.split()) >= 2
            ],
            "remote_url": next(
                (line.split()[1] for line in remotes.splitlines() if line.strip()),
                "",
            ),
        }
    )
    return parsed


def identity(alias: str, root: str) -> tuple[str, str]:
    name = _git(alias, root, ["config", "user.name"], timeout=30, check=False).strip()
    email = _git(alias, root, ["config", "user.email"], timeout=30, check=False).strip()
    return name or FALLBACK_NAME, email or FALLBACK_EMAIL


def commit(
    alias: str,
    cwd: str,
    message: str,
    *,
    paths: Sequence[str] | None = None,
) -> dict:
    message = (message or "").strip()
    if not message:
        raise KcolabError("Write a commit message first.", "One short line is enough.")
    root = repo_root(alias, cwd)
    if not root:
        raise KcolabError("That folder is not a git repository.")
    if paths:
        _git(alias, root, ["add", "-A", "--", *paths])
    else:
        _git(alias, root, ["add", "-A"])
    name, email = identity(alias, root)
    output = _git(
        alias,
        root,
        [
            "-c",
            f"user.name={name}",
            "-c",
            f"user.email={email}",
            "commit",
            "-m",
            message,
        ],
        timeout=180,
    )
    summary = output.strip().splitlines()[0] if output.strip() else "committed"
    return {"ok": True, "summary": summary, "root": root}


def push(alias: str, cwd: str, *, branch: str = "", set_upstream: bool = False) -> str:
    root = repo_root(alias, cwd)
    if not root:
        raise KcolabError("That folder is not a git repository.")
    args = ["push"]
    if set_upstream and branch:
        args += ["-u", "origin", branch]
    _git(alias, root, args, timeout=600)
    return "pushed"


def fetch(alias: str, cwd: str) -> str:
    root = repo_root(alias, cwd)
    if not root:
        raise KcolabError("That folder is not a git repository.")
    _git(alias, root, ["fetch", "--all", "--prune"], timeout=180)
    return "fetched"


def pull(alias: str, cwd: str) -> str:
    root = repo_root(alias, cwd)
    if not root:
        raise KcolabError("That folder is not a git repository.")
    _git(alias, root, ["pull", "--ff-only"], timeout=600)
    return "pulled"


def checkout(alias: str, cwd: str, branch: str) -> str:
    root = repo_root(alias, cwd)
    if not root:
        raise KcolabError("That folder is not a git repository.")
    _git(alias, root, ["checkout", branch], timeout=180)
    return f"switched to {branch}"


def diff(alias: str, cwd: str, path: str, *, staged: bool = False) -> str:
    root = repo_root(alias, cwd)
    if not root:
        raise KcolabError("That folder is not a git repository.")
    args = ["diff", "--no-color"]
    if staged:
        args.append("--cached")
    args += ["--", path]
    out = _git(alias, root, args, timeout=120, check=False)
    if len(out) > DIFF_LIMIT:
        return out[:DIFF_LIMIT] + "\n\n… diff truncated …"
    return out or "(no text diff — new or binary file)"


def clone(alias: str, url: str, destination: str) -> str:
    url = (url or "").strip()
    if not url:
        raise KcolabError("Paste a repository URL first.")
    code, out, err = _ssh(
        alias,
        "test -e %s && echo KCOLAB_EXISTS; git clone %s %s"
        % (shlex.quote(destination), shlex.quote(url), shlex.quote(destination)),
        timeout=900,
    )
    text = out + err
    if "KCOLAB_EXISTS" in out:
        raise KcolabError(
            "That folder already exists.", "Pick a new name or delete it in Files."
        )
    if code != 0:
        raise KcolabError(
            "Clone failed on the box.", text.strip().splitlines()[-1][-240:] if text.strip() else ""
        )
    return text.strip().splitlines()[-1] if text.strip() else "cloned"


def is_repo(alias: str, cwd: str) -> bool:
    return bool(repo_root(alias, cwd))


def human_diff_stat(raw: str) -> str:
    """Compact "3 files changed" line from ``git diff --shortstat`` output."""
    return raw.strip() or ""
