"""Durable /kaggle/working snapshots through a private GitHub release.

Kaggle's "Variables and Files" persistence carries a working directory across
interactive sessions, but it is not a backup: switching versions or losing a
session can start the box empty. This module snapshots the real user data
(project files, uploads, OpenCode chats) and uploads it from the box, so a
checkpoint never touches the user's metered connection.

Format v4 combines the fast core/workspace split with incremental archives:

* **core** is the small, frequently changing data: OpenCode chats, uploads,
  top-level files and a fresh git patch of the source tree. It runs every few
  minutes and is written to ``.kcolab/opencode-data`` before snapshotting.
* **workspace** is the source tree only, excluding build output, ``.git`` and
  downloadable toolchains, and is refreshed every few hours.
* Each scope has a small JSON manifest listing every path with size, mtime and
  SHA-256. A full base archive is uploaded first and after a chain of deltas;
  later snapshots upload only changed files plus deletion tombstones.
* Archives use zstd when available on the box (faster and smaller than gzip)
  with automatic gzip fallback, and an on-box cache skips re-hashing unchanged
  files.
* The box-side watch loop persists live chats before every core snapshot, so
  backups keep running while CelStudio is closed or asleep.

Legacy single-archive v1/v2 and split v3 archives are still restored as a
fallback when no v4 manifest exists.
"""

from __future__ import annotations

import json
import re
import shlex
import subprocess
from typing import Callable

from .errors import KcolabError

REPO = "HenryJayZ/kcolab-chats-backup"
TAG = "kcolab-checkpoints"
FORMAT = 4
MAX_INTERVAL_MINUTES = 10
WORKSPACE_INTERVAL_MINUTES = 360
MAX_DELTAS = 4

CORE_MANIFEST_ASSET = "kcolab-checkpoint-v4-core-manifest.json"
CORE_BASE_PREFIX = "kcolab-checkpoint-v4-core-base-"
CORE_DELTA_PREFIX = "kcolab-checkpoint-v4-core-delta-"
WORKSPACE_MANIFEST_ASSET = "kcolab-checkpoint-v4-workspace-manifest.json"
WORKSPACE_BASE_PREFIX = "kcolab-checkpoint-v4-workspace-base-"
WORKSPACE_DELTA_PREFIX = "kcolab-checkpoint-v4-workspace-delta-"
#: Older formats stay restorable when a v4 manifest does not exist.
LEGACY_CORE_ASSETS = (
    "kcolab-checkpoint-v3-core.tar.gz",
    "kcolab-checkpoint-v2.tar.gz",
    "kcolab-checkpoint.tar.gz",
)
LEGACY_WORKSPACE_ASSETS = ("kcolab-checkpoint-v3-workspace.tar.gz",)
#: Kept for imports that only need the default asset name.
ASSET = CORE_MANIFEST_ASSET
CORE_ASSET = CORE_MANIFEST_ASSET
WORKSPACE_ASSET = WORKSPACE_MANIFEST_ASSET
TOKEN = "/root/.config/kcolab/github_token"
WORK_DIR = "/kaggle/working"
SOURCE_DIR = "CelSuite_Cellium_Source_Code"
MIRROR_DB = f"{WORK_DIR}/.kcolab/opencode-data/share/opencode.db"
LOCK_PATH = "/tmp/kcolab-checkpoint-v4.lock"
HELPER_PATH = "/root/.kcolab-checkpoint-helper.py"
WATCH_SCRIPT_PATH = HELPER_PATH
WATCH_LOG = "/root/.kcolab-checkpoint.log"

#: Regenerable and huge; a core checkpoint is for user data, not caches.
CORE_EXCLUDES = (
    # Node-specific tunnel state (Tailscale node keys must never leave the box).
    ".kcolab/tunnel",
    ".kcolab/tailscale",
    # Optional cloud-desktop logs / helper: recreated on demand.
    ".kcolab/desktop",
    ".kcolab/pw-browsers",
    ".kcolab/cache",
    ".kcolab/apt",
    ".kcolab/opencode-ready",
    ".virtual_documents",
    SOURCE_DIR,
    "toolchains",
    "PC_Release",
    "__pycache__",
    ".pytest_cache",
    ".mypy_cache",
    ".ruff_cache",
    ".tox",
    ".ipynb_checkpoints",
    ".kcolab/checkpoint-cache.json",
    # Heavy, regenerable build/runtime trees at ANY depth. Agents routinely
    # create these in sibling project repos; including them made every core
    # checkpoint a 1.3 GB upload instead of a tiny changed-files delta.
    "node_modules",
    ".venv",
    "venv",
    "site-packages",
    ".cache",
    ".npm",
    ".yarn",
    ".pnpm-store",
    ".bun",
    ".deno",
    ".cargo",
    ".rustup",
    ".gradle",
    ".kotlin",
    ".next",
    ".nuxt",
    ".turbo",
    ".parcel-cache",
    ".svelte-kit",
    ".angular",
    ".expo",
    ".dart_tool",
    ".m2",
    ".pub-cache",
    "build",
    "dist",
    "out",
    "target",
    "coverage",
    "htmlcov",
    "wandb",
    "checkpoints",
    "playwright-report",
    "test-results",
)

#: Build output and git history are reproducible from GitHub.
WORKSPACE_EXCLUDES = (
    "app/build",
    "app/.cxx",
    ".gradle",
    ".git",
    ".kotlin",
    "PC Version/dist",
    "PC Version/build",
    "__pycache__",
    ".pytest_cache",
    ".mypy_cache",
    ".ruff_cache",
    ".tox",
    ".ipynb_checkpoints",
    "node_modules",
    ".venv",
    "venv",
    "site-packages",
    ".next",
    ".nuxt",
    ".turbo",
    ".parcel-cache",
    "dist",
    "build",
    "target",
    "coverage",
)

#: Kept for older imports; the core scope is the default.
EXCLUDES = CORE_EXCLUDES


def effective_interval(minutes: int | str | None) -> int:
    """Checkpoint cadence in minutes; enabled checkpoints land at least every 10 min."""
    try:
        value = int(minutes or 0)
    except (TypeError, ValueError):
        return 0
    if value <= 0:
        return 0
    return min(value, MAX_INTERVAL_MINUTES)


# ------------------------------------------------------------------ box helper

BOX_HELPER_SCRIPT = r'''#!/usr/bin/env python3
# KColab incremental checkpoint helper - generated, do not edit.
import argparse
import fcntl
import hashlib
import json
import os
import pathlib
import shutil
import sqlite3
import subprocess
import sys
import tempfile
import time
import traceback

REPO = __REPO__
TAG = __TAG__
CORE_MANIFEST_ASSET = __CORE_MANIFEST_ASSET__
CORE_BASE_PREFIX = __CORE_BASE_PREFIX__
CORE_DELTA_PREFIX = __CORE_DELTA_PREFIX__
WORKSPACE_MANIFEST_ASSET = __WORKSPACE_MANIFEST_ASSET__
WORKSPACE_BASE_PREFIX = __WORKSPACE_BASE_PREFIX__
WORKSPACE_DELTA_PREFIX = __WORKSPACE_DELTA_PREFIX__
LEGACY_CORE_ASSETS = __LEGACY_CORE_ASSETS__
LEGACY_WORKSPACE_ASSETS = __LEGACY_WORKSPACE_ASSETS__
MAX_DELTAS = __MAX_DELTAS__
TOKEN = pathlib.Path(__TOKEN__)
WORK = pathlib.Path(__WORK__)
SOURCE_DIR = __SOURCE_DIR__
CORE_EXCLUDES = __CORE_EXCLUDES__
WORKSPACE_EXCLUDES = __WORKSPACE_EXCLUDES__
LOCK = pathlib.Path(__LOCK_PATH__)
WATCH_LOCK = LOCK.with_name(LOCK.name + ".watch")
CACHE = pathlib.Path("/tmp/kcolab-checkpoint-cache.json")
LOG = pathlib.Path("/root/.kcolab-checkpoint.log")
FORMAT = 4
#: Skip single files larger than this in checkpoints (model weights, VM images,
#: giant archives). They made the first snapshot take many minutes.
MAX_FILE_BYTES = 128 * 1024 * 1024


def log(message, to_stdout=True):
    line = time.strftime("%Y-%m-%d %H:%M:%S UTC", time.gmtime()) + " " + str(message)
    try:
        with LOG.open("a", encoding="utf-8") as handle:
            handle.write(line + "\n")
    except OSError:
        pass
    if to_stdout:
        print(message, flush=True)


def gh(args, env, timeout=600):
    try:
        return subprocess.run(
            ["gh"] + list(args),
            env=env,
            capture_output=True,
            text=True,
            timeout=timeout,
        )
    except (OSError, subprocess.SubprocessError) as error:
        return subprocess.CompletedProcess(["gh"] + list(args), 1, "", str(error))


def token_text(args_token=""):
    if args_token:
        return str(args_token).strip()
    try:
        return TOKEN.read_text(encoding="utf-8").strip()
    except OSError:
        return ""


def gh_env(token):
    env = os.environ.copy()
    env["GH_TOKEN"] = token
    env["GITHUB_TOKEN"] = token
    return env


def ensure_release(env):
    view = gh(["release", "view", TAG, "-R", REPO], env, timeout=60)
    if view.returncode == 0:
        return True
    made = gh(
        [
            "release", "create", TAG, "-R", REPO,
            "--title", "KColab checkpoints",
            "--notes", "Automatic /kaggle/working snapshots (incremental v4)",
        ],
        env,
        timeout=60,
    )
    if made.returncode != 0:
        detail = (made.stderr or made.stdout).strip()[:240]
        log("failed: release create: " + detail)
    return made.returncode == 0


def list_assets(env):
    proc = gh(
        ["release", "view", TAG, "-R", REPO, "--json", "assets", "--jq", ".assets[].name"],
        env,
        timeout=60,
    )
    if proc.returncode != 0:
        return set()
    return {line.strip() for line in (proc.stdout or "").splitlines() if line.strip()}


def download_asset(name, dest_dir, env):
    dest = pathlib.Path(dest_dir) / name
    try:
        dest.unlink()
    except OSError:
        pass
    proc = gh(
        ["release", "download", TAG, "-R", REPO, "-p", name, "-D", str(dest_dir), "--clobber"],
        env,
    )
    return dest if proc.returncode == 0 and dest.exists() else None


def download_assets(names, dest_dir, env):
    ordered = []
    for name in names:
        if name and name not in ordered:
            ordered.append(name)
    if not ordered:
        return {}
    cmd = ["release", "download", TAG, "-R", REPO]
    for name in ordered:
        cmd += ["-p", name]
    cmd += ["-D", str(dest_dir), "--clobber"]
    proc = gh(cmd, env)
    found = {}
    for name in ordered:
        path = pathlib.Path(dest_dir) / name
        if path.exists():
            found[name] = path
    if proc.returncode != 0 or len(found) != len(ordered):
        for name in ordered:
            if name not in found:
                path = download_asset(name, dest_dir, env)
                if path is not None:
                    found[name] = path
    return found


def upload_asset(path, env):
    proc = gh(
        ["release", "upload", TAG, str(path), "-R", REPO, "--clobber"],
        env,
        timeout=300,
    )
    if proc.returncode != 0:
        detail = (proc.stderr or proc.stdout).strip()[:240]
        log("failed: release upload: " + detail)
        return False
    return True


def delete_asset(name, env):
    gh(["release", "delete-asset", TAG, name, "-R", REPO, "-y"], env, timeout=120)


def excluded(rel, patterns):
    rel = rel.replace(os.sep, "/")
    parts = rel.split("/")
    for raw in patterns:
        pattern = str(raw or "").strip().strip("/")
        if not pattern:
            continue
        if "/" in pattern:
            if rel == pattern or rel.startswith(pattern + "/"):
                return True
        elif pattern in parts:
            return True
    return False


def sha256_file(path):
    digest = hashlib.sha256()
    with open(path, "rb") as handle:
        while True:
            block = handle.read(1 << 20)
            if not block:
                break
            digest.update(block)
    return digest.hexdigest()


def scope_config(scope):
    if scope == "workspace":
        return {
            "scope": "workspace",
            "root": WORK / SOURCE_DIR,
            "prefix": SOURCE_DIR + "/",
            "excludes": WORKSPACE_EXCLUDES,
            "manifest": WORKSPACE_MANIFEST_ASSET,
            "base_prefix": WORKSPACE_BASE_PREFIX,
            "delta_prefix": WORKSPACE_DELTA_PREFIX,
            "legacy": LEGACY_WORKSPACE_ASSETS,
        }
    return {
        "scope": "core",
        "root": WORK,
        "prefix": "",
        "excludes": CORE_EXCLUDES,
        "manifest": CORE_MANIFEST_ASSET,
        "base_prefix": CORE_BASE_PREFIX,
        "delta_prefix": CORE_DELTA_PREFIX,
        "legacy": LEGACY_CORE_ASSETS,
    }


def scan_files(root, excludes, cached_files, prefix=""):
    files = {}
    root = pathlib.Path(root)
    if not root.exists():
        return files
    for dirpath, dirnames, filenames in os.walk(root):
        rel_dir = os.path.relpath(dirpath, root).replace(os.sep, "/")
        if rel_dir == ".":
            rel_dir = ""
        dirnames[:] = sorted(
            d for d in dirnames
            if not excluded((rel_dir + "/" + d) if rel_dir else d, excludes)
        )
        for name in sorted(filenames):
            rel = (rel_dir + "/" + name) if rel_dir else name
            if excluded(rel, excludes):
                continue
            key = prefix + rel
            abs_path = pathlib.Path(dirpath) / name
            try:
                st = abs_path.lstat()
            except OSError:
                continue
            if not abs_path.is_file() or abs_path.is_symlink():
                continue
            if int(st.st_size) > MAX_FILE_BYTES and not key.startswith(".kcolab/opencode-data/"):
                # Skip huge single files (model weights, VM images, giant
                # archives), but NEVER skip the OpenCode chat mirror: chats are
                # the entire point of the backup even when the DB is 250 MB+.
                continue
            cached = cached_files.get(key) if isinstance(cached_files, dict) else None
            if (
                isinstance(cached, dict)
                and int(cached.get("s", -1)) == int(st.st_size)
                and int(cached.get("m", -1)) == int(st.st_mtime_ns)
                and cached.get("h")
            ):
                digest = str(cached["h"])
            else:
                try:
                    digest = sha256_file(abs_path)
                except OSError:
                    continue
            files[key] = {
                "s": int(st.st_size),
                "m": int(st.st_mtime_ns),
                "h": digest,
            }
    return files


def session_count(path):
    try:
        path = pathlib.Path(path)
        if not path.exists():
            return 0
        con = sqlite3.connect("file:%s?mode=ro" % path, uri=True, timeout=8)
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


def persist_chats():
    """Refresh the working OpenCode mirror and source patch before a core snapshot."""
    try:
        root = pathlib.Path("/root/.local/share/opencode")
        root_state = pathlib.Path("/root/.local/state/opencode")
        meta = WORK / ".kcolab"
        base = meta / "opencode-data"
        share = base / "share"
        state = base / "state"
        share.mkdir(parents=True, exist_ok=True)
        state.mkdir(parents=True, exist_ok=True)
        root_db = root / "opencode.db"
        if root_db.exists():
            dst_db = share / "opencode.db"
            tmp = share / ".opencode.db.watch.tmp"
            try:
                src = sqlite3.connect(str(root_db), timeout=15)
                try:
                    src.execute("PRAGMA query_only=1")
                    dst = sqlite3.connect(str(tmp), timeout=15)
                    try:
                        src.backup(dst)
                        dst.execute("PRAGMA journal_mode=DELETE")
                        # Reclaim free pages after chat pruning so every
                        # checkpoint doesn't re-upload megabytes of dead space.
                        try:
                            page = dst.execute("PRAGMA page_count").fetchone()[0]
                            free = dst.execute("PRAGMA freelist_count").fetchone()[0]
                            if page and free * 100 // max(1, page) >= 8:
                                dst.execute("VACUUM")
                        except sqlite3.Error:
                            pass
                    finally:
                        dst.close()
                finally:
                    src.close()
                live = session_count(tmp)
                mirrored = session_count(dst_db)
                if live == 0 and mirrored > 0:
                    try:
                        tmp.unlink()
                    except OSError:
                        pass
                else:
                    os.replace(tmp, dst_db)
                    for suffix in ("-wal", "-shm"):
                        try:
                            pathlib.Path(str(dst_db) + suffix).unlink()
                        except OSError:
                            pass
            except (sqlite3.Error, OSError) as error:
                log("persist db warning: %s" % error)
                try:
                    tmp.unlink()
                except OSError:
                    pass
        if root.exists():
            subprocess.run(
                ["rsync", "-a", "--exclude=auth.json", "--exclude=opencode.db",
                 "--exclude=opencode.db-wal", "--exclude=opencode.db-shm",
                 "--exclude=log", "--exclude=logs", "--exclude=tmp",
                 "--exclude=cache", "--exclude=node_modules",
                 str(root) + "/", str(share) + "/"],
                check=False,
            )
        if root_state.exists():
            subprocess.run(
                ["rsync", "-a", "--exclude=log", "--exclude=logs", "--exclude=tmp",
                 "--exclude=cache", "--exclude=node_modules",
                 str(root_state) + "/", str(state) + "/"],
                check=False,
            )
        repo = WORK / SOURCE_DIR
        if (repo / ".git").exists():
            with (meta / "source.patch").open("wb") as handle:
                subprocess.run(
                    ["git", "-C", str(repo), "diff", "--binary"],
                    stdout=handle, stderr=subprocess.DEVNULL, check=False,
                )
            with (meta / "source-status.txt").open("wb") as handle:
                subprocess.run(
                    ["git", "-C", str(repo), "status", "--porcelain"],
                    stdout=handle, stderr=subprocess.DEVNULL, check=False,
                )
    except Exception as error:
        log("persist warning: %s" % error)


def compressor():
    if shutil.which("zstd"):
        return "zst"
    return "gz"


def archive_name(cfg, kind, generation, seq, ext):
    if kind == "base":
        return "%s%d.%s" % (cfg["base_prefix"], generation, ext)
    return "%s%d-%03d.%s" % (cfg["delta_prefix"], generation, seq, ext)


def make_archive(work, rel_paths, archive_path, ext):
    if not rel_paths:
        return False
    archive_path = pathlib.Path(archive_path)
    list_path = archive_path.with_suffix(archive_path.suffix + ".files")
    payload = b"".join((p.encode("utf-8", "surrogateescape") + b"\0") for p in rel_paths)
    list_path.write_bytes(payload)
    tar_cmd = ["tar", "--null", "-C", str(work), "-T", str(list_path), "-cf", "-"]
    try:
        if ext == "zst":
            tar = subprocess.Popen(tar_cmd, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
            comp = subprocess.Popen(
                ["zstd", "-q", "-3", "-T0", "-f", "-o", str(archive_path)],
                stdin=tar.stdout,
                stdout=subprocess.DEVNULL,
                stderr=subprocess.PIPE,
            )
            tar.stdout.close()
            comp.communicate()[1]
            tar.communicate()[1]
            if tar.returncode != 0 or comp.returncode != 0:
                return False
        else:
            with open(archive_path, "wb") as out:
                tar = subprocess.Popen(tar_cmd, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
                comp = subprocess.Popen(
                    ["gzip", "-1", "-c"],
                    stdin=tar.stdout,
                    stdout=out,
                    stderr=subprocess.PIPE,
                )
                tar.stdout.close()
                comp.communicate()[1]
                tar.communicate()[1]
                if tar.returncode != 0 or comp.returncode != 0:
                    return False
    finally:
        try:
            list_path.unlink()
        except OSError:
            pass
    return archive_path.exists() and archive_path.stat().st_size > 0


def extract_archive(archive_path, target):
    archive_path = pathlib.Path(archive_path)
    target = pathlib.Path(target)
    target.mkdir(parents=True, exist_ok=True)
    name = archive_path.name.lower()
    if name.endswith(".zst") or name.endswith(".zstd"):
        if not shutil.which("zstd"):
            return False
        proc = subprocess.run(
            ["tar", "--zstd", "-xf", str(archive_path), "-C", str(target)],
            capture_output=True, text=True, timeout=1800,
        )
        if proc.returncode == 0:
            return True
        with tempfile.TemporaryDirectory() as td:
            tar_path = pathlib.Path(td) / "archive.tar"
            dec = subprocess.run(
                ["zstd", "-d", "-q", "-f", str(archive_path), "-o", str(tar_path)],
                capture_output=True, text=True, timeout=1800,
            )
            if dec.returncode != 0:
                return False
            proc = subprocess.run(
                ["tar", "-xf", str(tar_path), "-C", str(target)],
                capture_output=True, text=True, timeout=1800,
            )
            return proc.returncode == 0
    if name.endswith(".tar.gz") or name.endswith(".tgz") or name.endswith(".gz"):
        proc = subprocess.run(
            ["tar", "-xzf", str(archive_path), "-C", str(target)],
            capture_output=True, text=True, timeout=1800,
        )
        return proc.returncode == 0
    if name.endswith(".tar"):
        proc = subprocess.run(
            ["tar", "-xf", str(archive_path), "-C", str(target)],
            capture_output=True, text=True, timeout=1800,
        )
        return proc.returncode == 0
    return False


def extract_member(archive_path, target, rel):
    """Extract a single member from a checkpoint archive (gz/zst/tar)."""
    target = pathlib.Path(target)
    target.mkdir(parents=True, exist_ok=True)
    name = str(archive_path).lower()
    if name.endswith(".zst") or name.endswith(".zstd"):
        cmd = ["tar", "--zstd", "-xf", str(archive_path), "-C", str(target), "--", rel]
    elif name.endswith(".tar.gz") or name.endswith(".tgz"):
        cmd = ["tar", "-xzf", str(archive_path), "-C", str(target), "--", rel]
    else:
        cmd = ["tar", "-xf", str(archive_path), "-C", str(target), "--", rel]
    proc = subprocess.run(cmd, capture_output=True, text=True, timeout=900)
    return proc.returncode == 0 and (target / rel).exists()


def apply_deleted(target, deleted):
    root = pathlib.Path(target).resolve()
    for rel in deleted or []:
        rel = str(rel or "").replace("\\", "/")
        if not rel or rel.startswith("/") or ".." in pathlib.PurePosixPath(rel).parts:
            continue
        candidate = (root / rel).resolve()
        if root not in candidate.parents and candidate != root:
            continue
        try:
            if candidate.is_file() or candidate.is_symlink():
                candidate.unlink()
        except OSError:
            pass


def load_manifest(tmpdir, env, asset):
    if gh(["release", "view", TAG, "-R", REPO], env, timeout=60).returncode != 0:
        return None
    path = download_asset(asset, tmpdir, env)
    if path is None:
        return None
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return None
    if not isinstance(data, dict) or data.get("format") != FORMAT:
        return None
    if not isinstance(data.get("files"), dict) or not isinstance(data.get("steps"), list):
        return None
    return data


def load_cache():
    try:
        data = json.loads(CACHE.read_text(encoding="utf-8"))
        return data if isinstance(data, dict) else {}
    except (OSError, ValueError):
        return {}


def save_cache(files):
    try:
        CACHE.write_text(json.dumps(files), encoding="utf-8")
    except OSError:
        pass


def snapshot(args, scope=None):
    scope = scope or getattr(args, "scope", "core") or "core"
    if scope not in ("core", "workspace"):
        scope = "core"
    cfg = scope_config(scope)
    token = token_text(args.token)
    if not token:
        print("KCOLAB_BACKUP_NO_TOKEN", flush=True)
        return 1
    work = pathlib.Path(args.work)
    if not work.is_dir():
        print("KCOLAB_BACKUP_NO_WORK", flush=True)
        return 1
    if scope == "core":
        persist_chats()
    root = cfg["root"]
    if scope == "workspace" and not root.exists():
        print("KCOLAB_BACKUP_NO_WORKSPACE", flush=True)
        return 0
    env = gh_env(token)
    lock_handle = LOCK.open("a")
    try:
        try:
            fcntl.flock(lock_handle, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError:
            print("KCOLAB_BACKUP_BUSY", flush=True)
            return 2
        ensure_release(env)
        assets = list_assets(env)
        with tempfile.TemporaryDirectory(prefix="kcolab-ckpt-") as td:
            manifest = load_manifest(td, env, cfg["manifest"])
            prev_files = manifest.get("files", {}) if manifest else {}
            cache = load_cache()
            cache_for_scan = dict(cache)
            cache_for_scan.update(prev_files)
            files = scan_files(root, cfg["excludes"], cache_for_scan, cfg["prefix"])
            merged_cache = dict(cache)
            merged_cache.update(files)
            save_cache(merged_cache)

            if scope == "core":
                chats = session_count(WORK / ".kcolab/opencode-data/share/opencode.db")
                has_legacy = any(name in assets for name in cfg["legacy"])
                if chats <= 0 and (manifest is not None or has_legacy):
                    print("KCOLAB_BACKUP_EMPTY_SKIPPED", flush=True)
                    return 0

            prev_valid = bool(
                manifest
                and manifest.get("generation")
                and manifest.get("steps")
                and any(step.get("asset") for step in manifest.get("steps", []))
            )
            if prev_valid:
                steps = list(manifest.get("steps", []))
                prev_gen = int(manifest.get("generation") or 1)
                recent_deltas = sum(
                    1 for s in steps
                    if str(s.get("asset", "")).startswith(cfg["delta_prefix"])
                )
                base_ok = any(
                    str(s.get("asset", "")).startswith(cfg["base_prefix"])
                    for s in steps
                )
                delta_mode = (
                    base_ok
                    and recent_deltas < int(args.max_deltas)
                    and len(steps) <= int(args.max_deltas) + 1
                )
            else:
                steps = []
                prev_gen = 0
                delta_mode = False

            ext = compressor() if args.compressor == "auto" else str(args.compressor or "gz")
            changed = []
            deleted = []
            if delta_mode:
                for rel, info in files.items():
                    old = prev_files.get(rel)
                    if (
                        not old
                        or old.get("h") != info.get("h")
                        or int(old.get("s", -1)) != int(info.get("s", 0))
                    ):
                        changed.append(rel)
                deleted = sorted(set(prev_files) - set(files))
                if not changed and not deleted:
                    print("KCOLAB_BACKUP_UNCHANGED " + scope, flush=True)
                    return 0
                generation = prev_gen
                upload_bytes = 0
                if changed:
                    seq = sum(
                        1 for s in steps
                        if str(s.get("asset", "")).startswith(cfg["delta_prefix"])
                    ) + 1
                    step_asset = archive_name(cfg, "delta", generation, seq, ext)
                    archive = pathlib.Path(td) / step_asset
                    if not make_archive(work, changed, archive, ext):
                        print("KCOLAB_BACKUP_ARCHIVE_FAILED", flush=True)
                        return 1
                    if not upload_asset(archive, env):
                        return 1
                    upload_bytes = archive.stat().st_size
                    steps.append({"asset": step_asset, "deleted": deleted})
                else:
                    steps.append({"asset": "", "deleted": deleted})
                mode = "delta"
            else:
                generation = prev_gen + 1
                changed = sorted(files.keys())
                deleted = []
                mode = "full"
                step_asset = archive_name(cfg, "base", generation, 0, ext)
                archive = pathlib.Path(td) / step_asset
                if not make_archive(work, changed, archive, ext):
                    print("KCOLAB_BACKUP_ARCHIVE_FAILED", flush=True)
                    return 1
                if not upload_asset(archive, env):
                    return 1
                upload_bytes = archive.stat().st_size
                steps = [{"asset": step_asset, "deleted": []}]

            new_manifest = {
                "format": FORMAT,
                "scope": scope,
                "generation": generation,
                "steps": steps,
                "files": files,
                "created": time.time(),
                "compression": ext,
            }
            if scope == "core":
                # Lets a restore decide in one tiny manifest read whether the
                # box already has as many chats as the backup (then it pulls
                # nothing at all instead of re-downloading the whole chain).
                new_manifest["sessions"] = session_count(
                    WORK / ".kcolab/opencode-data/share/opencode.db"
                )
            manifest_path = pathlib.Path(td) / cfg["manifest"]
            manifest_path.write_text(
                json.dumps(new_manifest, separators=(",", ":")),
                encoding="utf-8",
            )
            if not upload_asset(manifest_path, env):
                return 1

            referenced = {str(s.get("asset")) for s in steps if s.get("asset")}
            has_v4_base = any(
                str(step.get("asset", "")).startswith(cfg["base_prefix"])
                for step in steps
            )
            legacy_scope = set(cfg["legacy"]) if has_v4_base else set()
            for old_name in list_assets(env):
                if old_name == cfg["manifest"] or old_name in referenced:
                    continue
                if old_name.startswith(cfg["base_prefix"]) or old_name.startswith(cfg["delta_prefix"]) or old_name in legacy_scope:
                    delete_asset(old_name, env)

            stats_line = (
                "KCOLAB_BACKUP_STATS scope=%s mode=%s generation=%d uploaded=%d changes=%d deleted=%d assets=%d"
                % (scope, mode, generation, upload_bytes, len(changed), len(deleted), len(referenced))
            )
            log(stats_line, to_stdout=False)
            print(stats_line, flush=True)
            print("KCOLAB_BACKUP_OK %d" % upload_bytes, flush=True)
            return 0
    finally:
        try:
            fcntl.flock(lock_handle, fcntl.LOCK_UN)
        except OSError:
            pass
        lock_handle.close()


def restore_scope(env, td, target, cfg, require_chats):
    manifest = load_manifest(td, env, cfg["manifest"])
    if manifest is not None:
        if require_chats:
            remote_sessions = int(manifest.get("sessions") or 0)
            local_db = target / ".kcolab/opencode-data/share/opencode.db"
            local_sessions = session_count(local_db)
            if remote_sessions > 0 and local_sessions >= remote_sessions:
                # Only skip when the local DB is at least as new/sizeable as the
                # manifest copy. A stale Kaggle-persisted DB can have the same
                # session count but older/smaller data.
                info = (manifest.get("files") or {}).get(".kcolab/opencode-data/share/opencode.db") or {}
                try:
                    st = local_db.stat()
                    local_m = int(st.st_mtime_ns)
                    local_s = int(st.st_size)
                except OSError:
                    local_m, local_s = 0, 0
                remote_m = int(info.get("m") or 0)
                remote_s = int(info.get("s") or 0)
                if local_m and remote_m and local_m >= remote_m and (remote_s <= 0 or local_s >= remote_s):
                    return "current", local_sessions
                if local_sessions > remote_sessions and (remote_m <= 0 or local_m >= remote_m):
                    return "current", local_sessions
                # Fall through: restore the newer checkpoint over the stale copy.
        steps = manifest.get("steps", [])
        names = [str(step.get("asset") or "") for step in steps]
        downloaded = download_assets(names, td, env)
        if all((not name) or name in downloaded for name in names):
            extracted_any = False
            for step in steps:
                asset = str(step.get("asset") or "")
                if asset:
                    if not extract_archive(downloaded[asset], target):
                        return "failed", None
                    extracted_any = True
                apply_deleted(target, step.get("deleted") or [])
            try:
                (target / ".kcolab/opencode-ready").unlink()
            except OSError:
                pass
            if require_chats:
                sessions = session_count(target / ".kcolab/opencode-data/share/opencode.db")
                if extracted_any and sessions > 0:
                    return "new", sessions
                return "empty", None
            if extracted_any:
                return "new", None
            return "empty", None
    for asset in cfg["legacy"]:
        path = download_asset(asset, td, env)
        if path is None:
            continue
        if not extract_archive(path, target):
            continue
        try:
            (target / ".kcolab/opencode-ready").unlink()
        except OSError:
            pass
        if require_chats:
            sessions = session_count(target / ".kcolab/opencode-data/share/opencode.db")
            if sessions > 0:
                return "legacy", sessions
            continue
        return "legacy", None
    return "none", None


def restore(args):
    token = token_text(args.token)
    if not token:
        print("KCOLAB_BACKUP_NO_TOKEN", flush=True)
        return 1
    env = gh_env(token)
    target = pathlib.Path(args.target or args.work)
    target.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="kcolab-restore-") as td:
        core_cfg = scope_config("core")
        workspace_cfg = scope_config("workspace")
        status, sessions = restore_scope(env, td, target, core_cfg, True)
        if status == "failed":
            print("KCOLAB_BACKUP_EXTRACT_FAILED", flush=True)
            return 1
        if status == "current":
            print("KCOLAB_BACKUP_CURRENT %d" % (sessions or 0), flush=True)
            return 0
        if status in ("new", "legacy") and sessions:
            print(
                "KCOLAB_BACKUP_RESTORED_%s %d core" % (status.upper(), sessions),
                flush=True,
            )
            if not args.no_workspace:
                ws_status, _ = restore_scope(env, td, target, workspace_cfg, False)
                if ws_status in ("new", "legacy"):
                    print("KCOLAB_BACKUP_WORKSPACE " + ws_status, flush=True)
            return 0
        if status == "empty":
            print("KCOLAB_BACKUP_EMPTY", flush=True)
        else:
            print("KCOLAB_BACKUP_NONE", flush=True)
        return 0


def inspect_snapshot(args):
    token = token_text(args.token)
    if not token:
        print("KCOLAB_BACKUP_NO_TOKEN", flush=True)
        return 1
    env = gh_env(token)
    with tempfile.TemporaryDirectory(prefix="kcolab-inspect-") as td:
        manifest = load_manifest(td, env, CORE_MANIFEST_ASSET)
        if manifest is None:
            print("KCOLAB_INSPECT_NONE", flush=True)
            return 1
        files = manifest.get("files", {}) if isinstance(manifest.get("files"), dict) else {}
        rows = sorted(
            ((int(info.get("s", 0) or 0), str(path)) for path, info in files.items() if isinstance(info, dict)),
            reverse=True,
        )
        payload = {
            "generation": int(manifest.get("generation") or 0),
            "created": float(manifest.get("created") or 0),
            "sessions": int(manifest.get("sessions") or 0),
            "steps": len(manifest.get("steps") or []),
            "count": len(rows),
            "total": sum(size for size, _path in rows),
            "files": [{"p": path, "s": size} for size, path in rows[:600]],
        }
        print("KCOLAB_INSPECT " + json.dumps(payload), flush=True)
    return 0


def restore_one(args):
    token = token_text(args.token)
    if not token:
        print("KCOLAB_BACKUP_NO_TOKEN", flush=True)
        return 1
    rel = str(args.path or "").strip().replace(os.sep, "/").lstrip("/")
    if not rel or ".." in pathlib.PurePosixPath(rel).parts:
        print("KCOLAB_RESTORE_ONE_BAD_PATH", flush=True)
        return 1
    target = pathlib.Path(args.target or WORK)
    env = gh_env(token)
    with tempfile.TemporaryDirectory(prefix="kcolab-one-") as td:
        manifest = load_manifest(td, env, CORE_MANIFEST_ASSET)
        if manifest is None or rel not in (manifest.get("files") or {}):
            print("KCOLAB_RESTORE_ONE_MISSING", flush=True)
            return 1
        steps = manifest.get("steps", [])
        names = [str(step.get("asset") or "") for step in steps]
        downloaded = download_assets(names, td, env)
        restored = False
        for step in steps:
            asset = str(step.get("asset") or "")
            if asset:
                archive = downloaded.get(asset)
                if archive is None:
                    print("KCOLAB_RESTORE_ONE_DOWNLOAD_FAILED", flush=True)
                    return 1
                if extract_member(archive, target, rel):
                    restored = True
            for gone in step.get("deleted") or []:
                if str(gone) == rel:
                    try:
                        (target / rel).unlink()
                    except OSError:
                        pass
                    restored = False
        print("KCOLAB_RESTORE_ONE_OK" if restored else "KCOLAB_RESTORE_ONE_ABSENT", flush=True)
        return 0 if restored else 1


def watch(args):
    watch_handle = WATCH_LOCK.open("a")
    try:
        fcntl.flock(watch_handle, fcntl.LOCK_EX | fcntl.LOCK_NB)
    except BlockingIOError:
        log("already running; exiting")
        return 0
    minutes = max(1, int(args.minutes or 1))
    workspace_minutes = max(0, int(args.workspace_minutes or 0))
    log(
        "incremental watch started core=%d min workspace=%d min"
        % (minutes, workspace_minutes)
    )
    if args.once:
        try:
            snapshot(args, "core")
        except Exception:
            log("snapshot error:\n" + traceback.format_exc()[-800:])
        return 0
    next_core = 0.0
    next_workspace = time.time() + 120
    request_path = WORK / ".kcolab" / "checkpoint-request"
    while True:
        now = time.time()
        try:
            requested = request_path.exists()
        except OSError:
            requested = False
        if requested:
            try:
                request_path.unlink()
            except OSError:
                pass
            log("manual checkpoint requested")
            now = next_core = 0.0
        if now >= next_core:
            rc = 0
            try:
                rc = snapshot(args, "core")
            except Exception:
                log("core snapshot error:\n" + traceback.format_exc()[-800:])
            # If another upload held the lock, retry in 45s instead of waiting a
            # whole interval; otherwise use the configured cadence.
            next_core = time.time() + (45 if rc == 2 else minutes * 60)
        if workspace_minutes > 0 and now >= next_workspace:
            try:
                snapshot(args, "workspace")
            except Exception:
                log("workspace snapshot error:\n" + traceback.format_exc()[-800:])
            next_workspace = time.time() + workspace_minutes * 60
        time.sleep(30)


def parse_args(argv):
    global REPO, TAG, CORE_MANIFEST_ASSET, CORE_BASE_PREFIX, CORE_DELTA_PREFIX
    global WORKSPACE_MANIFEST_ASSET, WORKSPACE_BASE_PREFIX, WORKSPACE_DELTA_PREFIX
    global LEGACY_CORE_ASSETS, LEGACY_WORKSPACE_ASSETS, MAX_DELTAS, WORK, SOURCE_DIR
    global CORE_EXCLUDES, WORKSPACE_EXCLUDES, LOCK, WATCH_LOCK
    parser = argparse.ArgumentParser(description="KColab checkpoint helper")
    parser.add_argument("--repo", default=REPO)
    parser.add_argument("--tag", default=TAG)
    parser.add_argument("--token", default="")
    parser.add_argument("--work", default=str(WORK))
    parser.add_argument("--core-manifest", default=CORE_MANIFEST_ASSET)
    parser.add_argument("--core-base-prefix", default=CORE_BASE_PREFIX)
    parser.add_argument("--core-delta-prefix", default=CORE_DELTA_PREFIX)
    parser.add_argument("--workspace-manifest", default=WORKSPACE_MANIFEST_ASSET)
    parser.add_argument("--workspace-base-prefix", default=WORKSPACE_BASE_PREFIX)
    parser.add_argument("--workspace-delta-prefix", default=WORKSPACE_DELTA_PREFIX)
    parser.add_argument("--legacy-core-assets", default="")
    parser.add_argument("--legacy-workspace-assets", default="")
    parser.add_argument("--max-deltas", type=int, default=MAX_DELTAS)
    parser.add_argument("--compressor", default="auto")
    parser.add_argument("--excludes-json", default="")
    parser.add_argument("--workspace-excludes-json", default="")
    parser.add_argument("--lock-path", default=str(LOCK))
    parser.add_argument("--source-dir", default=SOURCE_DIR)
    sub = parser.add_subparsers(dest="cmd", required=True)
    p_snap = sub.add_parser("snapshot")
    p_snap.add_argument("scope", nargs="?", default="core", choices=["core", "workspace"])
    p_rest = sub.add_parser("restore")
    p_rest.add_argument("target", nargs="?")
    p_rest.add_argument("--no-workspace", action="store_true")
    sub.add_parser("inspect")
    p_one = sub.add_parser("restore-one")
    p_one.add_argument("path")
    p_one.add_argument("--target", default="")
    p_watch = sub.add_parser("watch")
    p_watch.add_argument("minutes", type=int, nargs="?", default=10)
    p_watch.add_argument("--workspace-minutes", type=int, default=360)
    p_watch.add_argument("--once", action="store_true")
    args = parser.parse_args(argv)
    REPO = args.repo
    TAG = args.tag
    CORE_MANIFEST_ASSET = args.core_manifest
    CORE_BASE_PREFIX = args.core_base_prefix
    CORE_DELTA_PREFIX = args.core_delta_prefix
    WORKSPACE_MANIFEST_ASSET = args.workspace_manifest
    WORKSPACE_BASE_PREFIX = args.workspace_base_prefix
    WORKSPACE_DELTA_PREFIX = args.workspace_delta_prefix
    if args.legacy_core_assets:
        LEGACY_CORE_ASSETS = tuple(
            item for item in args.legacy_core_assets.split(",") if item
        )
    if args.legacy_workspace_assets:
        LEGACY_WORKSPACE_ASSETS = tuple(
            item for item in args.legacy_workspace_assets.split(",") if item
        )
    MAX_DELTAS = args.max_deltas
    SOURCE_DIR = args.source_dir
    WORK = pathlib.Path(args.work)
    if args.excludes_json:
        try:
            data = json.loads(args.excludes_json)
            if isinstance(data, list):
                CORE_EXCLUDES = tuple(str(item) for item in data)
        except ValueError:
            pass
    if args.workspace_excludes_json:
        try:
            data = json.loads(args.workspace_excludes_json)
            if isinstance(data, list):
                WORKSPACE_EXCLUDES = tuple(str(item) for item in data)
        except ValueError:
            pass
    if args.lock_path:
        LOCK = pathlib.Path(args.lock_path)
        WATCH_LOCK = LOCK.with_name(LOCK.name + ".watch")
    args.work = WORK
    if args.cmd == "snapshot":
        return snapshot(args)
    if args.cmd == "restore":
        args.target = args.target or str(WORK)
        return restore(args)
    if args.cmd == "inspect":
        return inspect_snapshot(args)
    if args.cmd == "restore-one":
        return restore_one(args)
    if args.cmd == "watch":
        return watch(args)
    return 1


if __name__ == "__main__":
    try:
        sys.exit(parse_args(sys.argv[1:]))
    except SystemExit:
        raise
    except Exception:
        traceback.print_exc()
        sys.exit(1)
'''


def render_box_helper(
    repo: str = REPO,
    tag: str = TAG,
    token: str = TOKEN,
    work: str = WORK_DIR,
    core_excludes: list[str] | tuple[str, ...] = CORE_EXCLUDES,
    workspace_excludes: list[str] | tuple[str, ...] = WORKSPACE_EXCLUDES,
    core_manifest_asset: str = CORE_MANIFEST_ASSET,
    core_base_prefix: str = CORE_BASE_PREFIX,
    core_delta_prefix: str = CORE_DELTA_PREFIX,
    workspace_manifest_asset: str = WORKSPACE_MANIFEST_ASSET,
    workspace_base_prefix: str = WORKSPACE_BASE_PREFIX,
    workspace_delta_prefix: str = WORKSPACE_DELTA_PREFIX,
    legacy_core_assets: list[str] | tuple[str, ...] = LEGACY_CORE_ASSETS,
    legacy_workspace_assets: list[str] | tuple[str, ...] = LEGACY_WORKSPACE_ASSETS,
    max_deltas: int = MAX_DELTAS,
    lock_path: str = LOCK_PATH,
    source_dir: str = SOURCE_DIR,
) -> str:
    replacements = {
        "__REPO__": json.dumps(repo),
        "__TAG__": json.dumps(tag),
        "__CORE_MANIFEST_ASSET__": json.dumps(core_manifest_asset),
        "__CORE_BASE_PREFIX__": json.dumps(core_base_prefix),
        "__CORE_DELTA_PREFIX__": json.dumps(core_delta_prefix),
        "__WORKSPACE_MANIFEST_ASSET__": json.dumps(workspace_manifest_asset),
        "__WORKSPACE_BASE_PREFIX__": json.dumps(workspace_base_prefix),
        "__WORKSPACE_DELTA_PREFIX__": json.dumps(workspace_delta_prefix),
        "__LEGACY_CORE_ASSETS__": json.dumps(list(legacy_core_assets)),
        "__LEGACY_WORKSPACE_ASSETS__": json.dumps(list(legacy_workspace_assets)),
        "__MAX_DELTAS__": str(int(max_deltas)),
        "__TOKEN__": json.dumps(token),
        "__WORK__": json.dumps(work),
        "__SOURCE_DIR__": json.dumps(source_dir),
        "__CORE_EXCLUDES__": json.dumps(list(core_excludes)),
        "__WORKSPACE_EXCLUDES__": json.dumps(list(workspace_excludes)),
        "__LOCK_PATH__": json.dumps(lock_path),
    }
    script = BOX_HELPER_SCRIPT
    for key, value in replacements.items():
        script = script.replace(key, value)
    compile(script, "<kcolab-checkpoint-helper>", "exec")
    return script


def _ssh(
    alias: str,
    command: str,
    timeout: int = 300,
    *,
    data: bytes | None = None,
) -> str:
    try:
        proc = subprocess.run(
            ["ssh", "-o", "BatchMode=yes", "-o", "ConnectTimeout=15", alias, command],
            input=data,
            capture_output=True,
            timeout=timeout,
        )
    except (OSError, subprocess.SubprocessError) as error:
        raise KcolabError(f"Checkpoint connection failed: {error}") from error
    output = (proc.stdout or b"").decode("utf-8", "replace")
    if proc.returncode != 0:
        detail = (proc.stderr or b"").decode("utf-8", "replace").strip()[-300:]
        raise KcolabError("Checkpoint command failed.", detail or output[-300:])
    return output


def _install_helper(alias: str) -> None:
    path = shlex.quote(HELPER_PATH)
    _ssh(
        alias,
        f"cat > {path} && chmod 700 {path}",
        timeout=60,
        data=render_box_helper().encode("utf-8"),
    )


def _snapshot_result(
    alias: str,
    scope: str,
    on_log: Callable[[str], None] | None = None,
) -> dict:
    say = on_log or (lambda _message: None)
    label = "workspace" if scope == "workspace" else "core"
    _install_helper(alias)
    output = _ssh(
        alias,
        f"python3 {shlex.quote(HELPER_PATH)} snapshot {scope}",
        timeout=1800,
    )
    if "KCOLAB_BACKUP_NO_TOKEN" in output:
        raise KcolabError("The box has no GitHub token, so the checkpoint was skipped.")
    if "KCOLAB_BACKUP_BUSY" in output:
        reason = "another checkpoint upload is still running"
        say("Checkpoint skipped: another box-side upload is still running.")
        return {"ok": True, "skipped": True, "bytes": 0, "reason": reason, "asset": label}
    if "KCOLAB_BACKUP_NO_CHATS" in output or "KCOLAB_BACKUP_EMPTY_SKIPPED" in output:
        reason = "no OpenCode chats on the box yet"
        say("Checkpoint skipped: no OpenCode chats yet (existing backup kept).")
        return {"ok": True, "skipped": True, "bytes": 0, "reason": reason, "asset": label}
    if "KCOLAB_BACKUP_NO_WORKSPACE" in output:
        reason = "the source workspace is not on this box"
        say("Workspace checkpoint skipped: the source tree is not on this box.")
        return {"ok": True, "skipped": True, "bytes": 0, "reason": reason, "asset": label}
    if "KCOLAB_BACKUP_NO_WORK" in output:
        raise KcolabError("The box working directory is missing, so the checkpoint was skipped.")
    if "KCOLAB_BACKUP_UNCHANGED" in output:
        reason = "nothing changed since the last snapshot"
        say(f"{label.capitalize()} checkpoint is already up to date ({reason}).")
        return {
            "ok": True,
            "skipped": True,
            "unchanged": True,
            "bytes": 0,
            "reason": reason,
            "asset": label,
        }
    if "KCOLAB_BACKUP_ARCHIVE_FAILED" in output:
        raise KcolabError(f"The {label} checkpoint archive could not be created.", output[-300:])
    match = re.search(r"KCOLAB_BACKUP_OK (\d+)", output)
    if not match:
        raise KcolabError(f"The {label} checkpoint upload did not finish.", output[-300:])
    size = int(match.group(1))
    stats = re.search(
        r"KCOLAB_BACKUP_STATS scope=(\w+) mode=(\w+) generation=(\d+) uploaded=(\d+) changes=(\d+) deleted=(\d+) assets=(\d+)",
        output,
    )
    if stats:
        mode, gen, uploaded, changes, deleted, assets = (
            stats.group(2), int(stats.group(3)), int(stats.group(4)),
            int(stats.group(5)), int(stats.group(6)), int(stats.group(7)),
        )
        say(
            f"{label.capitalize()} checkpoint uploaded from the box "
            f"({uploaded / 1_000_000:.1f} MB, {mode} gen {gen}: "
            f"{changes} changed, {deleted} deleted, {assets} asset step(s)) - zero metered traffic."
        )
    else:
        say(
            f"{label.capitalize()} checkpoint uploaded from the box ({size / 1_000_000:.1f} MB) "
            "- zero metered traffic."
        )
    return {"ok": True, "bytes": size, "asset": label}


def request_snapshot(alias: str, on_log: Callable[[str], None] | None = None) -> bool:
    """Ask the box watch loop for an immediate checkpoint (no lock collision).

    Returns False when no box-side loop is armed, so the caller can fall back
    to a direct snapshot.
    """
    say = on_log or (lambda _message: None)
    command = (
        "mkdir -p /kaggle/working/.kcolab; "
        "if tmux has-session -t kcbackup 2>/dev/null; then "
        "touch /kaggle/working/.kcolab/checkpoint-request; echo KCOLAB_REQUEST_OK; "
        "else echo KCOLAB_NO_WATCH; fi"
    )
    output = _ssh(alias, command, timeout=60)
    ok = "KCOLAB_REQUEST_OK" in output
    say("Checkpoint requested from the box watch loop." if ok else "Box checkpoint loop is not running.")
    return ok


def snapshot(alias: str, on_log: Callable[[str], None] | None = None) -> dict:
    """Incrementally snapshot the small core data (chats + user files) on the box."""
    return _snapshot_result(alias, "core", on_log)


def snapshot_workspace(alias: str, on_log: Callable[[str], None] | None = None) -> dict:
    """Incrementally snapshot the source workspace (without build output/toolchains)."""
    return _snapshot_result(alias, "workspace", on_log)


def restore(
    alias: str,
    on_log: Callable[[str], None] | None = None,
    target: str = WORK_DIR,
    with_workspace: bool = True,
) -> int:
    """Download and extract the newest checkpoint if it has real chats.

    Returns 1 only when the extracted archive contains at least one OpenCode
    session; an empty/stale archive never counts as a successful restore.
    """
    say = on_log or (lambda _message: None)
    _install_helper(alias)
    workspace_flag = "" if with_workspace else " --no-workspace"
    if with_workspace:
        # The workspace checkpoint is only for a box that lost its files.
        # Restoring it over an existing source tree is how a live session's
        # uncommitted work got reverted - so check first and never overwrite.
        probe = _ssh(
            alias,
            "if [ -d /kaggle/working/CelSuite_Cellium_Source_Code ] && "
            "[ -n \"$(ls -A /kaggle/working/CelSuite_Cellium_Source_Code 2>/dev/null | head -1)\" ]; "
            "then echo KCOLAB_WORKSPACE_PRESENT; else echo KCOLAB_WORKSPACE_MISSING; fi",
            timeout=60,
        )
        if "KCOLAB_WORKSPACE_PRESENT" in probe:
            workspace_flag = " --no-workspace"
            say("Workspace already on the box - skipping the workspace archive download.")
    output = _ssh(
        alias,
        f"python3 {shlex.quote(HELPER_PATH)} restore {shlex.quote(target)}{workspace_flag}",
        timeout=1800,
    )
    if "KCOLAB_BACKUP_NO_TOKEN" in output:
        raise KcolabError("The box has no GitHub token, so the checkpoint was skipped.")
    if "KCOLAB_BACKUP_NONE" in output:
        say("No GitHub checkpoint exists yet.")
        return 0
    if "KCOLAB_BACKUP_BUSY" in output:
        say("Checkpoint restore skipped: a box-side upload is busy.")
        return 0
    current = re.search(r"KCOLAB_BACKUP_CURRENT\s+(\d+)", output)
    if current:
        say(f"Chats are already up to date with the newest GitHub checkpoint ({int(current.group(1))} chats).")
        return 1
    match = re.search(r"KCOLAB_BACKUP_RESTORED_(?:NEW|LEGACY)\s+(\d+)", output)
    if not match:
        if "KCOLAB_BACKUP_EMPTY" in output:
            say("The GitHub checkpoint downloaded but contained no OpenCode chats.")
        else:
            say("The GitHub checkpoint downloaded but contained no OpenCode data.")
        return 0
    sessions = int(match.group(1))
    say(
        f"Restored the newest GitHub checkpoint into {target} "
        f"({sessions} chat{'s' if sessions != 1 else ''})."
    )
    if "KCOLAB_BACKUP_WORKSPACE" in output:
        say("Source workspace restored too (build output and toolchains stay regenerable).")
    return 1


def inspect(alias: str, on_log: Callable[[str], None] | None = None) -> dict:
    """Read the checkpoint manifest and return the summary + largest files."""
    _install_helper(alias)
    output = _ssh(alias, f"python3 {shlex.quote(HELPER_PATH)} inspect", timeout=240)
    for line in output.splitlines():
        if line.startswith("KCOLAB_INSPECT "):
            try:
                data = json.loads(line.split(" ", 1)[1])
                return data if isinstance(data, dict) else {}
            except ValueError:
                return {}
    return {}


def restore_file(
    alias: str,
    rel_path: str,
    on_log: Callable[[str], None] | None = None,
    target: str = WORK_DIR,
) -> bool:
    """Restore exactly one file from the checkpoint chain (no full archive apply)."""
    _install_helper(alias)
    output = _ssh(
        alias,
        f"python3 {shlex.quote(HELPER_PATH)} restore-one {shlex.quote(rel_path)} "
        f"--target {shlex.quote(target)}",
        timeout=1800,
    )
    return "KCOLAB_RESTORE_ONE_OK" in output


def render_watch_script(
    minutes: int = 30,
    workspace_minutes: int = WORKSPACE_INTERVAL_MINUTES,
) -> str:
    """Render the standalone box-side incremental checkpoint helper."""
    if effective_interval(minutes) <= 0:
        raise KcolabError("Checkpoints are turned off (set a positive interval first).")
    return render_box_helper()


def install_watch(
    alias: str,
    minutes: int = 30,
    workspace_minutes: int = WORKSPACE_INTERVAL_MINUTES,
    on_log: Callable[[str], None] | None = None,
) -> dict:
    """Deploy/restart the standalone box-side incremental checkpoint loop."""
    interval = effective_interval(minutes)
    if interval <= 0:
        raise KcolabError("Checkpoints are turned off (checkpoint_minutes is 0).")
    try:
        workspace = max(0, int(workspace_minutes or 0))
    except (TypeError, ValueError):
        workspace = 0
    _install_helper(alias)
    path = shlex.quote(HELPER_PATH)
    output = _ssh(
        alias,
        "set -e\n"
        "if tmux has-session -t kcbackup 2>/dev/null; then\n"
        "  tmux kill-session -t kcbackup\n"
        "  sleep 0.2\n"
        "fi\n"
        f"tmux new-session -d -s kcbackup \"python3 {HELPER_PATH} watch {interval} --workspace-minutes {workspace}\"\n"
        "echo KCOLAB_WATCH_STARTED\n",
        timeout=60,
    )
    if "KCOLAB_WATCH_STARTED" not in output:
        raise KcolabError("Could not start the box-side checkpoint loop.", output[-240:])
    say = on_log or (lambda _message: None)
    say(
        f"Box-side incremental checkpoint loop armed: core every {interval} min, "
        f"workspace every {workspace} min (zero metered traffic)."
    )
    return {
        "ok": True,
        "interval": interval,
        "workspace_interval": workspace,
        "script": WATCH_SCRIPT_PATH,
    }
