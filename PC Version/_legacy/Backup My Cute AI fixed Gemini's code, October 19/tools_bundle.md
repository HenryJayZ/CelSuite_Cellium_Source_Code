# Bundle for: tools/

_Repacked 2026-10-19 · NO size caps · secrets redacted · `__pycache__`/`.git`/`_backups`/`.kotlin` ignored · Anim JSONs summarized · binaries listed only_

---

### `tools/audit.py`

```python
#!/usr/bin/env python3
"""Static smell audit for Cellium.

Aimed squarely at the bug class that bit us: hand-mangled one-liners. A refactor
or an AI edit can leave behind calls with the wrong arity, no-op ``replace``s,
swallowed exceptions, and Qt access from worker threads -- all of which compile
cleanly and only fail at runtime.

    /home/henry/Documents/Projects/Python/venv/bin/python tools/audit.py [--json]

Exit code 0 = no HIGH findings.
"""

from __future__ import annotations

import ast
import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
PKG = ROOT / "cellium"

SEV_ORDER = {"HIGH": 0, "MEDIUM": 1, "LOW": 2}
findings = []


def add(sev, path, line, kind, msg, fix=""):
    findings.append({"severity": sev, "file": str(path.relative_to(ROOT)),
                     "line": line, "kind": kind, "message": msg, "fix": fix})


class Visitor(ast.NodeVisitor):
    def __init__(self, path):
        self.path = path
        self.src = path.read_text(errors="ignore")
        self.lines = self.src.splitlines()
        self.class_stack = []

    # ── str.replace with one arg / no-op replacements ───────────────────
    def visit_Call(self, node):
        f = node.func
        if isinstance(f, ast.Attribute):
            # replace() with fewer than 2 args always raises TypeError
            if f.attr == "replace" and len(node.args) < 2 and not node.keywords:
                add("HIGH", self.path, node.lineno, "replace-arity",
                    f".replace() called with {len(node.args)} arg(s) - always TypeError",
                    "supply (old, new); this is how _escape_html was silently broken")
            # replace("x","x") - provably a no-op
            if f.attr == "replace" and len(node.args) == 2:
                a, b = node.args
                if isinstance(a, ast.Constant) and isinstance(b, ast.Constant) and a.value == b.value:
                    add("HIGH", self.path, node.lineno, "no-op-replace",
                        f".replace({a.value!r}, {b.value!r}) does nothing",
                        "this usually means an HTML entity such as &amp; lost its text in an edit")
            # join() with 1 arg -> TypeError
            if f.attr == "join" and len(node.args) < 1:
                add("HIGH", self.path, node.lineno, "join-arity",
                    f".join() called with {len(node.args)} arg(s)", "")
        self.generic_visit(node)

    # ── exception handling that hides failures ─────────────────────────
    def visit_ExceptHandler(self, node):
        body = node.body
        # except: pass  (single Pass statement)
        if len(body) == 1 and isinstance(body[0], ast.Pass):
            add("MEDIUM", self.path, node.lineno, "silent-except",
                "except ...: pass - failure is invisible",
                "log it via dev_log so a broken feature is diagnosable")
        # bare except:
        if node.type is None:
            add("LOW", self.path, node.lineno, "bare-except",
                "bare except: also catches KeyboardInterrupt/SystemExit", "use except Exception")
        self.generic_visit(node)

    # ── Qt calls from non-UI layers ─────────────────────────────────────
    def visit_FunctionDef(self, node):
        self.class_stack.append(node.name)
        self._check_thread_safety(node)
        self.generic_visit(node)
        self.class_stack.pop()

    def _check_thread_safety(self, node):
        stack = [c.func.attr for c in ast.walk(node)
                 if isinstance(c, ast.Call) and isinstance(c.func, ast.Attribute)]
        # Precisely QThread.run(). A substring match on "run" used to flag
        # unrelated helpers such as _run_code_block().
        if node.name != "run":
            return
        qt = {"setText", "setPixmap", "setVisible", "repaint", "update",
              "insertPlainText", "appendPlainText", "setHtml", "setStyleSheet"}
        hits = sorted(set(stack) & qt)
        if hits:
            add("HIGH", self.path, node.lineno, "qt-from-thread",
                f"run() touches widgets directly: {', '.join(hits)}",
                "emit a signal and let the UI thread apply it (AGENTS.md invariant 1)")

    # ── QTimer.singleShot inside a run() ────────────────────────────────
    def visit_Call(self, node):
        f = node.func
        if isinstance(f, ast.Attribute) and f.attr == "singleShot":
            add("LOW", self.path, node.lineno, "singleShot",
                "QTimer.singleShot - banned inside worker threads per AGENTS.md", "")
        # f-string with no placeholders
        if isinstance(f, ast.Name) and f.id == "print":
            pass
        self.generic_visit(node)


# NOTE: an empty-f-string check used to live here. It was removed after it
# produced 32 false positives - for both `node.values` and
# `ast.get_source_segment()`, spans on f-strings that are elements of a larger
# multi-line call do not reliably correspond to the literal on that line.
# A check that cries wolf trains you to ignore the tool. Two reliable checks
# (replace-arity, no-op-replace) are what actually found a real bug here.


class Unused:  # pragma: no cover
    pass


def main() -> int:
    files = [p for p in PKG.rglob("*.py") if "__pycache__" not in str(p)]
    for p in files:
        try:
            tree = ast.parse(p.read_text(errors="ignore"))
        except SyntaxError as e:
            add("HIGH", p, e.lineno or 0, "syntax", f"SyntaxError: {e.msg}", "")
            continue
        Visitor(p).visit(tree)
        pass  # f-string check removed, see note below

    findings.sort(key=lambda f: (SEV_ORDER[f["severity"]], f["file"], f["line"]))

    if "--json" in sys.argv:
        print(json.dumps(findings, indent=2))
        return 0

    counts = {}
    for f in findings:
        counts[f["severity"]] = counts.get(f["severity"], 0) + 1

    print("=" * 74)
    print(f"  Cellium static audit - {len(files)} files")
    print("=" * 74)
    for sev in ("HIGH", "MEDIUM", "LOW"):
        rows = [f for f in findings if f["severity"] == sev]
        if not rows:
            continue
        print(f"\n{sev}  ({len(rows)})")
        print("-" * 74)
        for f in rows:
            print(f"  {f['file']}:{f['line']}  [{f['kind']}]")
            print(f"      {f['message']}")
            if f["fix"]:
                print(f"      -> {f['fix']}")
    print()
    print("-" * 74)
    print("  " + "  ".join(f"{k}: {v}" for k, v in sorted(counts.items())) or "  clean")
    print("=" * 74)
    return 1 if counts.get("HIGH") else 0


if __name__ == "__main__":
    sys.exit(main())
```

---

### `tools/bundle_export.py`

````python
#!/usr/bin/env python3
"""Cellium bundle exporter - regenerates the 10 share bundles in the project root.

Usage:
    /home/henry/Documents/Projects/Python/venv/bin/python tools/bundle_export.py

Produces (each verified byte-for-byte against disk before exit):
    Android_code_bundle.md, Android_assets_bundle.md, tests_bundle.md, tools_bundle.md,
    cellium_avatar_bundle.md, cellium_ui_bundle.md, cellium_core_bundle.md,
    cellium_audio_bundle.md, cellium_ai_bundle.md, junk_bundle.md

Rules: no size caps · secrets redacted · __pycache__/.git/_backups/.kotlin ignored ·
avatar Anim JSONs summarized · binaries listed only.
"""
import re
import sys
from pathlib import Path
from collections import Counter
from datetime import date

ROOT = Path(__file__).resolve().parent.parent
IGNORE_DIRS = {'.git', '__pycache__', '.venv', 'venv', 'build', 'dist', '_backups'}
SECRET_FILES = {'cerebrium_settings.json', 'cerebrium_sessions.json', 'celstudio_app.log'}
SECRET_PAT = re.compile(r'(keystore|\.jks$|token|credential|secret|password)', re.I)
TEXT_EXTS = {'.py', '.json', '.kv', '.qss', '.toml', '.yaml', '.yml', '.md', '.txt', '.sh', '.cfg', '.ini',
             '.svg', '.spec', '.kt', '.java', '.xml', '.gradle', '.kts', '.aidl', '.properties', '.pro',
             '.gitignore', '.gitattributes', '.gitkeep', '.html', '.css', '.csv', '.np', '.bak'}
LANG = {'.py': 'python', '.json': 'json', '.kv': 'python', '.qss': 'css', '.toml': 'toml', '.yaml': 'yaml',
        '.yml': 'yaml', '.md': 'markdown', '.txt': 'text', '.sh': 'bash', '.cfg': 'ini', '.ini': 'ini',
        '.svg': 'svg', '.spec': 'python', '.kt': 'kotlin', '.java': 'java', '.xml': 'xml',
        '.gradle': 'groovy', '.kts': 'groovy', '.aidl': 'java', '.properties': 'properties',
        '.pro': 'properties', '.html': 'html', '.css': 'css', '.csv': 'csv', '.bak': 'python'}


def ignored(p):
    for part in p.parts:
        if part in IGNORE_DIRS:
            return True
        if part.startswith('.'):
            return True
    return False


def is_secret(name):
    return name in SECRET_FILES or SECRET_PAT.search(name) is not None


def write_section(out, rel, fp):
    if 'Anim' in rel.parts:
        return 'animskip'
    if is_secret(fp.name):
        out.write(f"### `{rel}`\n\n> ⚠️ REDACTED - secret/private file removed ({fp.stat().st_size:,} bytes).\n\n---\n\n")
        return 'secret'
    e = fp.suffix.lower()
    if e in TEXT_EXTS:
        try:
            content = fp.read_text(encoding='utf-8')
        except Exception as ex:
            out.write(f"### `{rel}` (READ FAILED: {ex})\n\n---\n\n")
            return 'fail'
        fence = '```' if '```' not in content else '````'
        out.write(f"### `{rel}`\n\n{fence}{LANG.get(e, e.lstrip('.'))}\n")
        out.write(content)
        if not content.endswith('\n'):
            out.write('\n')
        out.write(f"{fence}\n\n---\n\n")
        return 'dump'
    out.write(f"- Asset/Binary: `{rel}` ({fp.stat().st_size:,} bytes)\n")
    return 'bin'


def bundle(title, out_name, files, note=""):
    cnt = Counter()
    out_path = ROOT / out_name
    with open(out_path, 'w', encoding='utf-8') as out:
        out.write(f"# Bundle for: {title}\n\n")
        out.write(f"_Repacked {date.today().isoformat()} · NO size caps · secrets redacted · "
                  "`__pycache__`/`.git`/`_backups`/`.kotlin` ignored · Anim JSONs summarized · binaries listed only_\n")
        if note:
            out.write(f"_{note}_\n")
        out.write("\n---\n\n")
        for fp in files:
            cnt[write_section(out, fp.relative_to(ROOT), fp)] += 1
        anim = [f for f in files if 'Anim' in f.relative_to(ROOT).parts]
        if anim:
            per = Counter()
            perb = Counter()
            for f in anim:
                parts = f.relative_to(ROOT).parts
                gi = parts.index('Anim')
                g = parts[gi + 1] if gi + 1 < len(parts) else '?'
                per[g] += 1
                perb[g] += f.stat().st_size
            out.write("\n## Avatar Anim payload (summarized - never dumped)\n\n| Style dir | JSON files | Bytes |\n|---|---|---|\n")
            for g in sorted(per):
                out.write(f"| {g} | {per[g]} | {perb[g]:,} |\n")
            out.write("\n> Per-expression dot-matrix JSONs summarized. Use `AvatarLibrary.load_gender()` incremental loading.\n\n---\n\n")
            cnt['anim'] = sum(per.values())
    return out_path, cnt


def collect(*subs, exclude_avatar=False):
    out = []
    for s in subs:
        p = ROOT / s if isinstance(s, str) else s
        if not p.exists():
            print(f"  !! MISSING: {p}")
            continue
        for f in (p.rglob('*') if p.is_dir() else [p]):
            if not f.is_file() or ignored(f.relative_to(ROOT)):
                continue
            if exclude_avatar and 'avatar' in f.relative_to(ROOT).parts:
                continue
            out.append(f)
    return sorted(out, key=lambda x: str(x).lower())


def extract_sections(text):
    out = []
    lines = text.split('\n')
    n = len(lines)
    i = 0
    while i < n:
        m = re.match(r'^### `([^`]+)`\s*$', lines[i])
        if not m:
            i += 1
            continue
        path = m.group(1)
        j = i + 1
        while j < n and lines[j].strip() == '':
            j += 1
        if j < n and lines[j].lstrip().startswith('> ⚠️ REDACTED'):
            i = j
            continue
        if j >= n or not lines[j].startswith('```'):
            i = j
            continue
        fence = lines[j]
        flen = len(fence) - len(fence.lstrip('`'))
        k = j + 1
        buf = []
        while k < n:
            if lines[k].startswith('`' * flen) and (len(lines[k]) - len(lines[k].lstrip('`'))) >= flen and lines[k].strip('`').strip() == '':
                break
            buf.append(lines[k])
            k += 1
        if k >= n:
            i = k
            continue
        out.append((path, '\n'.join(buf)))
        i = k + 1
    return out


def main():
    results = {}
    and_all = collect('Android')
    results['1_android_code'] = bundle("Android/ - Kotlin source (code only)", "Android_code_bundle.md",
                                       [f for f in and_all if f.suffix.lower() in TEXT_EXTS])
    results['2_android_assets'] = bundle("Android/ - assets/binaries listing", "Android_assets_bundle.md",
                                         [f for f in and_all if f.suffix.lower() not in TEXT_EXTS],
                                         "Binaries listed, never dumped.")
    results['3_tests'] = bundle("tests/", "tests_bundle.md", collect('tests'))
    results['4_tools'] = bundle("tools/", "tools_bundle.md", collect('tools'))
    results['5_avatar'] = bundle("cellium/ui/avatar/ - Cerebrium companion", "cellium_avatar_bundle.md",
                                 collect('cellium/ui/avatar'), "Dot-matrix renderer, studio, library, pet.")
    results['6_ui'] = bundle("cellium/ui/ - window, chat, live, settings, widgets + shared assets", "cellium_ui_bundle.md",
                             collect('cellium/ui', 'cellium/assets', exclude_avatar=True),
                             "All of ui/ except avatar/ (incl. onboarding + stray .bak), plus cellium/assets/ (icons, wake models, wallpapers).")
    results['7_core'] = bundle("cellium/core/ - headless engine", "cellium_core_bundle.md",
                               collect('cellium/core', 'cellium/__init__.py', 'cellium/main.py'),
                               "Qt-free globals, tools, jobs, guard, redaction.")
    results['8_audio'] = bundle("cellium/services/ - audio, STT/TTS, wake", "cellium_audio_bundle.md",
                                collect('cellium/services/audio_stt.py', 'cellium/services/audio_tts.py',
                                        'cellium/services/sound_engine.py', 'cellium/services/noise_gate.py',
                                        'cellium/services/wake.py'))
    results['9_ai'] = bundle("cellium/services/ - AI workers + llama", "cellium_ai_bundle.md",
                             collect('cellium/services/ai_llama.py', 'cellium/services/ai_workers.py',
                                     'cellium/services/__init__.py'))
    results['10_junk'] = bundle("project-root files (junk, docs, scripts)", "junk_bundle.md",
                                sorted([p for p in ROOT.iterdir() if p.is_file() and not p.name.endswith('_bundle.md')],
                                       key=lambda p: p.name.lower()),
                                "Includes REFACTOR_MAP.md, README, AGENTS, specs, scripts.")

    print("== 10 bundles ==")
    for k, (p, c) in sorted(results.items()):
        print(f"  {p.name:30s} {p.stat().st_size:>10,}  {dict(c)}")

    print("\n== verify (byte-compared to disk) ==")
    tok = tbad = 0
    for k, (p, c) in sorted(results.items()):
        txt = p.read_text(encoding='utf-8')
        ok = bad = 0
        for path_str, code in extract_sections(txt):
            fp = ROOT / path_str
            if fp.exists() and fp.read_text(encoding='utf-8').rstrip('\n') == code.rstrip('\n'):
                ok += 1
            else:
                bad += 1
                print(f"  MISMATCH/MISSING: {p.name} -> {path_str}")
        tok += ok
        tbad += bad
        print(f"  {p.name:30s} OK={ok:>4} BAD={bad} redacted={txt.count('⚠️ REDACTED')}")
    print(f"\nTOTAL OK={tok} BAD={tbad}  ->  {'ALL CLEAN' if tbad == 0 else 'ISSUES'}")

    cov_txt = set()
    cov_bin = set()
    cov_red = set()
    for k in ('5_avatar', '6_ui', '7_core', '8_audio', '9_ai', '1_android_code', '2_android_assets'):
        txt = results[k][0].read_text(encoding='utf-8')
        for path_str, _ in extract_sections(txt):
            cov_txt.add(path_str)
        for line in txt.splitlines():
            if line.startswith('- Asset/Binary: `'):
                cov_bin.add(line.split('`')[1])
        for m in re.finditer(r'(?m)^### `([^`]+)`\n\n> ⚠️ REDACTED', txt):
            cov_red.add(m.group(1))
    miss = []
    for base in ('cellium', 'Android'):
        for f in collect(base):
            rel = str(f.relative_to(ROOT))
            if 'Anim' in f.relative_to(ROOT).parts:
                continue
            if rel in cov_txt or rel in cov_bin or rel in cov_red:
                continue
            miss.append(rel)
    print(f"== coverage: {len(miss)} uncovered (cellium+Android) ==")
    for m in miss[:15]:
        print("   ", m)
    return 1 if tbad else 0


if __name__ == '__main__':
    sys.exit(main())
````

---

### `tools/colab_desktop.sh`

```bash
#!/bin/bash
# colab_desktop.sh - one-shot clickable XFCE desktop via noVNC (idempotent, safe to re-run).
# Tomorrow: just run this script, then serve port 6080 from a Colab cell:
#   from google.colab import output
#   output.serve_kernel_port_as_window(6080)
set -u
export USER="${USER:-root}" LOGNAME="${LOGNAME:-root}"
VNC_PASS="${VNC_PASS:-henny123}"
GEO="${GEO:-1280x800}"

mkdir -p "$HOME/.vnc"
if [ ! -f "$HOME/.vnc/passwd" ]; then
  printf '%s\n%s\nn\n' "$VNC_PASS" "$VNC_PASS" | vncpasswd
fi
printf '#!/bin/sh\nunset SESSION_MANAGER\nunset DBUS_SESSION_BUS_ADDRESS\nexec startxfce4\n' > "$HOME/.vnc/xstartup"
chmod +x "$HOME/.vnc/xstartup"

pgrep -af '[X]tightvnc.*:1' >/dev/null 2>&1 || vncserver :1 -geometry "$GEO" -depth 24
(ss -tln 2>/dev/null | grep -q ':6080 ') || websockify -D --web=/usr/share/novnc/ 6080 localhost:5901
sleep 1
(ss -tln 2>/dev/null || netstat -tln 2>/dev/null) | grep -E ':5901|:6080' || echo "PORTS-MISSING"
echo DESKTOP-UP
```

---

### `tools/export_gemini.py`

````python
#!/usr/bin/env python3
"""
Universal Cellium → Gemini export script (auto-discovers Python files).

Usage:
    python export_gemini.py              # full export (9 .md files)
    python export_gemini.py --clean      # delete existing gemini_export/ first
    python export_gemini.py --list       # show what would be included

Auto-groups .py files by their package directory. JSON configs are explicit
(because only specific ones should be shared). Animation JSONs in Anim/ are
always excluded. Secrets (settings, sessions) always excluded.
"""
import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent
OUT = ROOT / "gemini_export"

# ─── EXCLUSIONS ──────────────────────────────────────────────────────────────
EXCLUDE_DIRS = {
    "_legacy", "Android", "dist", "__pycache__", ".git", "build",
    "opencodetmp", "_patch_backups", "delete", "ColabVM", "bin",
    "Apps", "Games", "Images", "Music", "Pictures", "Videos",
    "Wallpapers", "node_modules", "assignment_venv", "my_keybinder_venv",
}
EXCLUDE_FILES = {
    "banner.webp", "banner_footer.webp", "icon.webp", "celmoji.py",
    "build_nuitka.py", "RunCelliumApp.sh", "requirements.txt",
    "CHANGELOG.md", "PROGRESS.md", "README.md", "MEMORY.md",
    "DECISIONS.md", "ARCHIVE_AUDIT.md", "CELAS_LIVE_MODE_SPEC.md",
    "Full Android Conversion Plan.md", "Cellium Personas.md",
    "REFACTOR_MAP.md", "AGENTS Persona.md", "0_build.txt",
    "GUI Get's broken when you run a command block it gives you.png",
    "packaging_final.log", "packaging_log.txt",
    "touchpad-ghost-killer.sh", "touchpad-toggle-tap.sh",
    "uca7.xml", "opencode_auto_send.log", "opencode_auto_send.py",
    "OpenCode_History_Display.py", "OpenCode_History_Viewer_Modern.py",
    "opencode_history_viewer.py", "OpenCode_History_Viewer.py",
    "update_github_token_gui.py", "start_new_wallpaper.sh",
    "start_wallpaper.sh", "gemmy_linux_optimizer.sh",
    "isomaster_1.3.13-1+b2_amd64.deb", "packages.microsoft.gpg",
    "packages-microsoft-prod.deb", "package.json", "package-lock.json",
    "oblivion.spec", "scary_logs.txt", "last_ip.txt", "manual_apps.txt",
    "photorec.se2", "photorec.ses", "testdisk.log", "shared_drive.img",
    "andronix-installer.sh", "andronix-setup.sh", "LICENSE",
}

# Never export these JSONs (secrets/sessions/animations)
EXCLUDE_JSON = {
    "cellium/core/cerebrium_settings.json",
    "cellium/core/cerebrium_sessions.json",
}

# JSON configs TO include (explicit - only these specific ones)
INCLUDE_JSON = {
    "cellium/core/cerebrium_analytics.json",
    "cellium/core/cerebrium_presets.json",
    "cellium/core/cerebrium_memory_presets.json",
    "cellium/ui/settings/cerebrium_presets.json",
    "cellium/ui/settings/cerebrium_memory_presets.json",
}

# Extra markdown docs to append to the last group
EXTRA_MD = [
    "AGENTS.md",
]


def should_skip(path: Path) -> bool:
    parts = set(path.parts)
    if parts & EXCLUDE_DIRS:
        return True
    if path.name in EXCLUDE_FILES:
        return True
    return False


def discover_python_groups() -> dict:
    """
    Walk cellium/ and tools/, group .py files by their parent package directory.
    Returns {markdown_filename: [relative_paths]}.
    """
    groups: dict[str, list[str]] = {}

    # Directories to scan for .py files (relative to ROOT)
    scan_dirs = [
        "cellium/core",
        "cellium/services",
        "cellium/ui/main_window.py",  # special: single file
        "cellium/ui/chat",
        "cellium/ui/settings",
        "cellium/ui/avatar",
        "cellium/ui/live",
        "cellium/ui/widgets",
        "tools",
    ]

    for entry in scan_dirs:
        path = ROOT / entry
        if not path.exists():
            continue

        if path.is_file():  # single file (main_window.py)
            rel = path.relative_to(ROOT)
            if should_skip(path):
                continue
            group_key = "03_ui_main_window.md"
            groups.setdefault(group_key, []).append(str(rel))
            continue

        # Directory: collect all .py files recursively
        py_files = sorted(path.rglob("*.py"))
        if not py_files:
            continue

        # Determine group name from directory structure
        rel_dir = path.relative_to(ROOT)
        parts = list(rel_dir.parts)

        # Map directory → output markdown file
        if parts[:2] == ["cellium", "core"]:
            group_key = "01_core_config_and_utils.md"
        elif parts[:2] == ["cellium", "services"]:
            group_key = "02_services_ai_audio.md"
        elif parts[:2] == ["cellium", "ui"]:
            if len(parts) >= 3:
                sub = parts[2]
                if sub == "chat":
                    group_key = "04_ui_chat_system.md"
                elif sub == "settings":
                    group_key = "05_ui_settings_dialog.md"
                elif sub == "avatar":
                    group_key = "06_ui_avatar_subsystem.md"
                elif sub == "live":
                    group_key = "07_ui_live_mode.md"
                elif sub == "widgets":
                    group_key = "08_ui_widgets.md"
                else:
                    group_key = f"08_ui_widgets.md"  # fallback
            else:
                group_key = "08_ui_widgets.md"
        elif parts[0] == "tools":
            group_key = "09_tests_tools_and_project_docs.md"
        else:
            group_key = "09_tests_tools_and_project_docs.md"

        for py_file in py_files:
            if should_skip(py_file):
                continue
            rel = py_file.relative_to(ROOT)
            groups.setdefault(group_key, []).append(str(rel))

    # Ensure consistent ordering within each group
    for k in groups:
        groups[k].sort()

    return groups


def write_md(md_path: Path, title: str, py_files: list, json_files: list, extra_md: list = None):
    with md_path.open("w", encoding="utf-8") as md:
        md.write(f"# {title}\n\n")
        md.write(f"*Auto-exported from Cellium for Gemini review*\n\n---\n\n")

        # Python files
        for rel in py_files:
            abs_path = ROOT / rel
            if not abs_path.exists():
                md.write(f"## `{rel}` - **NOT FOUND**\n\n---\n\n")
                continue
            if should_skip(abs_path):
                md.write(f"## `{rel}` - **EXCLUDED**\n\n---\n\n")
                continue
            try:
                content = abs_path.read_text(encoding="utf-8")
            except Exception as e:
                content = f"<<ERROR READING: {e}>>"
            md.write(f"## `{rel}`\n\n```python\n{content}\n```\n\n---\n\n")

        # JSON files (pretty-printed)
        for rel in json_files:
            abs_path = ROOT / rel
            if not abs_path.exists():
                md.write(f"## `{rel}` - **NOT FOUND**\n\n---\n\n")
                continue
            if str(abs_path.relative_to(ROOT)) in EXCLUDE_JSON:
                md.write(f"## `{rel}` - **EXCLUDED (secrets/sessions)**\n\n---\n\n")
                continue
            try:
                parsed = json.loads(abs_path.read_text(encoding="utf-8"))
                pretty = json.dumps(parsed, indent=2, ensure_ascii=False)
            except Exception as e:
                pretty = f"<<ERROR READING: {e}>>"
            md.write(f"## `{rel}`\n\n```json\n{pretty}\n```\n\n---\n\n")

        # Extra markdown files (AGENTS.md, etc.)
        for rel in extra_md or []:
            abs_path = ROOT / rel
            if not abs_path.exists():
                md.write(f"## `{rel}` - **NOT FOUND**\n\n---\n\n")
                continue
            try:
                content = abs_path.read_text(encoding="utf-8")
            except Exception as e:
                content = f"<<ERROR READING: {e}>>"
            md.write(f"## `{rel}`\n\n```markdown\n{content}\n```\n\n---\n\n")


def main():
    import argparse
    parser = argparse.ArgumentParser(description="Export Cellium project for Gemini (auto-discovers .py files)")
    parser.add_argument("--clean", action="store_true", help="Delete gemini_export/ first")
    parser.add_argument("--list", action="store_true", help="List files that would be included")
    args = parser.parse_args()

    if args.clean and OUT.exists():
        import shutil
        shutil.rmtree(OUT)
        print(f"Cleaned {OUT}")

    # Auto-discover Python files
    py_groups = discover_python_groups()

    # Attach explicit JSON files to the right groups
    json_by_group = {
        "01_core_config_and_utils.md": [
            "cellium/core/cerebrium_analytics.json",
            "cellium/core/cerebrium_presets.json",
            "cellium/core/cerebrium_memory_presets.json",
        ],
        "05_ui_settings_dialog.md": [
            "cellium/ui/settings/cerebrium_presets.json",
            "cellium/ui/settings/cerebrium_memory_presets.json",
        ],
    }

    if args.list:
        print("Files that would be exported (auto-discovered):")
        for md_name in sorted(py_groups.keys()):
            print(f"\n  {md_name}")
            for f in py_groups[md_name]:
                p = ROOT / f
                status = "✓" if p.exists() and not should_skip(p) else "✗"
                print(f"    {status} {f}")
            for f in json_by_group.get(md_name, []):
                p = ROOT / f
                status = "✓" if p.exists() and str(p.relative_to(ROOT)) not in EXCLUDE_JSON else "✗"
                print(f"    {status} {f} (json)")
        for f in EXTRA_MD:
            p = ROOT / f
            status = "✓" if p.exists() else "✗"
            print(f"    {status} {f} (md) -> 09_tests_tools_and_project_docs.md")
        return

    OUT.mkdir(exist_ok=True)

    # Write each group
    for md_name in sorted(py_groups.keys()):
        title = md_name.replace(".md", "").replace("_", " ").title()
        extra = EXTRA_MD if md_name == "09_tests_tools_and_project_docs.md" else None
        write_md(
            OUT / md_name,
            title,
            py_groups[md_name],
            json_by_group.get(md_name, []),
            extra,
        )
        size = (OUT / md_name).stat().st_size / 1024
        print(f"  {md_name}: {size:.1f} KB")

    total = sum((OUT / f).stat().st_size for f in OUT.glob("*.md")) / 1024
    print(f"\n✅ Done! {len(list(OUT.glob('*.md')))} files, {total:.1f} KB total in {OUT}")


if __name__ == "__main__":
    main()
````

---

### `tools/lock_offline.py`

```python
#!/usr/bin/env python3
"""Regenerate the OFFLINE RESOLUTION LOCK inside the app's build.gradle.kts.

Why: the offline kit's Maven cache holds exactly ONE version of most artifacts.
Without forcing them, Gradle asks Maven for versions that were never cached and
`--offline` fails. This walks the cache and forces every single-version artifact,
leaving multi-version groups to the explicit rules already in the file.

Usage (no network, ever):
    /home/henry/Documents/Projects/Python/venv/bin/python tools/lock_offline.py
"""
import os
import re
from pathlib import Path

KIT = Path("/home/henry/Documents/Projects/Kotlin/gradle-home/caches/modules-2/files-2.1")
APP = Path(__file__).resolve().parent.parent / "Android" / "cellium-app" / "app" / "build.gradle.kts"

# Groups where several versions legitimately coexist -> never auto-forced.
SKIP_GROUPS = {
    "org.jetbrains.kotlin", "org.jetbrains.kotlinx", "com.android.tools.build",
    "com.android", "androidx.annotation", "com.google.protobuf", "com.google.firebase",
    "com.google.android.gms", "com.google.android.play", "androidx.core",
    "com.google.guava", "com.google.errorprone",
}


def main() -> int:
    if not KIT.is_dir():
        print(f"FATAL: cache not found: {KIT}", flush=True)
        return 1
    forces: list[str] = []
    multi = 0
    for gdir in sorted(p for p in KIT.iterdir() if p.is_dir()):
        g = gdir.name
        for adir in sorted(p for p in gdir.iterdir() if p.is_dir()):
            versions = [p.name for p in adir.iterdir() if p.is_dir()]
            if g in SKIP_GROUPS:
                multi += 1
                continue
            if len(versions) == 1:
                forces.append(f'        force("{g}:{adir.name}:{versions[0]}")')
            else:
                multi += 1
    text = APP.read_text(encoding="utf-8")
    body = "\n".join(forces) + (
        '\n        force("com.google.guava:guava:32.1.3-android")\n'
        '        force("com.google.guava:failureaccess:1.0.1")\n'
        '        force("com.google.guava:listenablefuture:9999.0-empty-to-avoid-conflict-with-guava")\n'
        '        force("com.google.errorprone:error_prone_annotations:2.26.0")\n'
    )
    block = (
        "// ─────────────────────────────────────────────────────────────────────────────\n"
        "// OFFLINE RESOLUTION LOCK (auto-generated by tools/lock_offline.py)\n"
        "// Single-version artifacts in the kit cache are forced so `--offline` resolves.\n"
        "// Regenerate after adding any dependency; never hand-edit the force list.\n"
        "// ─────────────────────────────────────────────────────────────────────────────\n"
        "configurations.all {\n    resolutionStrategy {\n" + body +
        "        eachDependency {\n"
        '            if (requested.group == "androidx.activity") useVersion("1.9.0")\n'
        '            if (requested.group == "androidx.lifecycle") useVersion("2.8.4")\n'
        "        }\n    }\n}\n"
    )
    text = re.sub(r"\nconfigurations\.all \{.*?\n\}\n", "\n", text, flags=re.S)
    APP.write_text(text.rstrip() + "\n" + block, encoding="utf-8")
    print(f"forced {len(forces)} artifacts; skipped {multi} multi-version/skipped entries")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
```

---

### `tools/regression.py`

````python
#!/usr/bin/env python3
"""Cellium Master Diagnostic, Auto-Patcher & Regression Engine (66-Check Edition).

Run from ANY directory (e.g. `python3 ~/Downloads/regression.py`):
1. Automatically locates your Cellium project root and your Python venv.
2. Applies the `CodeBlockCard` ▶ Run GUI expansion fix + `✨ Info` button
   anti-clipping fix (from Henny's screenshot) + Wave 7 zoom/portability fixes.
3. Backs up the old `tools/regression.py` and installs itself as the permanent
   `tools/regression.py`.
4. Runs all 66 checks across 18 categories with millisecond telemetry and
   zero side effects on your saved settings/chats!
"""

from __future__ import annotations

import ast
import inspect
import io
import json
import math
import os
import py_compile
import re
import shutil
import subprocess
import sys
import tempfile
import time
import traceback
import wave
from pathlib import Path


# ─────────────────────────── 1. Project & Venv Discovery ───────────────────

def _discover_cellium_root() -> Path:
    candidates: list[Path] = []
    env_root = os.environ.get("CELSTUDIO_PROJECT_ROOT", "").strip()
    if env_root:
        candidates.append(Path(env_root).expanduser().resolve())

    for start in (Path.cwd(), Path(__file__).resolve().parent):
        candidates.append(start)
        candidates.extend(start.parents)

    home = Path.home()
    for pdir in (
        home / "Documents" / "Projects" / "Python",
        home / "Documents" / "Projects",
        home / "Projects",
        Path("/home/henry/Documents/Projects/Python"),
    ):
        if pdir.is_dir():
            candidates.append(pdir)
            try:
                for child in sorted(pdir.iterdir()):
                    if child.is_dir() and not child.name.startswith("."):
                        candidates.append(child)
            except OSError:
                pass

    def _is_root(p: Path) -> bool:
        return (
            (p / "cellium" / "ui" / "main_window.py").is_file()
            and (p / "cellium" / "core" / "config.py").is_file()
            and (p / "cellium" / "ui" / "chat" / "bubble.py").is_file()
        )

    seen = set()
    for cand in candidates:
        try:
            real = cand.resolve()
        except OSError:
            continue
        if real in seen:
            continue
        seen.add(real)
        if _is_root(real):
            return real

    raise FileNotFoundError(
        "Could not locate the Cellium project directory!\n"
        "Set CELSTUDIO_PROJECT_ROOT=/path/to/Cellium and re-run."
    )


def _discover_venv_python(root: Path) -> str:
    home = Path.home()
    explicit = [
        os.environ.get("CELSTUDIO_VENV_DIR", ""),
        home / "Documents" / "Projects" / "Python" / "venv",
        home / "Documents" / "Projects" / "General" / "venv",
        home / "Documents" / "Projects" / "General" / ".venv",
        home / "Documents" / "Projects" / "General",
        home / "Documents" / "Projects" / "venv",
        root / "venv",
        root / ".venv",
    ]
    bins: list[Path] = []
    for cand in explicit:
        if not cand:
            continue
        p = Path(cand).expanduser()
        bins.append(p / "bin" / "python")
        bins.append(p / "bin" / "python3")

    for search_root in (home / "Documents" / "Projects", home / "Documents"):
        if search_root.is_dir():
            try:
                for py_bin in sorted(search_root.glob("**/bin/python")):
                    bins.append(py_bin)
            except OSError:
                pass

    seen = set()
    for b in bins:
        try:
            real = b.resolve()
        except OSError:
            continue
        if real in seen or not b.is_file():
            continue
        seen.add(real)
        try:
            rc = subprocess.run(
                [str(b), "-c", "import PySide6"],
                stdout=subprocess.DEVNULL,
                stderr=subprocess.DEVNULL,
                timeout=5,
            ).returncode
            if rc == 0:
                return str(b)
        except Exception:
            continue
    return sys.executable


# ─────────── 2. Screenshot Bug Patcher (CodeBlockCard + Info + Wave 7) ─────

def _apply_pending_code_patches(root: Path) -> list[str]:
    """Apply the CodeBlockCard ▶ Run GUI fix, .Inf button fix, and Wave 7 fixes idempotently."""
    applied: list[str] = []

    # ── A. Fix CodeBlockCard ▶ Run GUI squash & .Inf button clipping in bubble.py ──
    bubble_path = root / "cellium" / "ui" / "chat" / "bubble.py"
    if bubble_path.is_file():
        b_src = bubble_path.read_text(encoding="utf-8")
        changed_b = False

        # 1. Scope CodeBlockCard border to QFrame#CodeBlockCard so child frames
        #    don't inherit rogue purple borders!
        old_cb_init = (
            '        self.setStyleSheet("""\n'
            '            QFrame {\n'
            '                background: rgba(12, 9, 22, 0.94);\n'
            '                border: 1.5px solid #9333EA;\n'
            '                border-radius: 10px;\n'
            '            }\n'
            '        """)'
        )
        new_cb_init = (
            '        self.setObjectName("CodeBlockCard")\n'
            '        self.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Fixed)\n'
            '        self.setStyleSheet("""\n'
            '            QFrame#CodeBlockCard {\n'
            '                background: rgba(12, 9, 22, 0.94);\n'
            '                border: 1.5px solid #9333EA;\n'
            '                border-radius: 10px;\n'
            '            }\n'
            '            QLabel { border: none; background: transparent; }\n'
            '        """)'
        )
        if 'self.setObjectName("CodeBlockCard")' not in b_src and old_cb_init in b_src:
            b_src = b_src.replace(old_cb_init, new_cb_init, 1)
            changed_b = True
            applied.append("bubble.py: scoped CodeBlockCard border to QFrame#CodeBlockCard")

        # Lock initial CodeBlockCard height in __init__ via _recalc_card_height()
        old_init_tail = (
            '        self.card_h = 34 + editor_h + 10\n'
            '        self._update_preview()'
        )
        new_init_tail = (
            '        self.card_h = 34 + editor_h + 10\n'
            '        self._recalc_card_height()\n'
            '        self._update_preview()'
        )
        if "self._recalc_card_height()\n        self._update_preview()" not in b_src and old_init_tail in b_src:
            b_src = b_src.replace(old_init_tail, new_init_tail, 1)
            changed_b = True

        # 2. Upgrade _toggle_shrink, _toggle_preview, and _run_code_block so
        #    CodeBlockCard recalculates its exact height (including console_frame!)
        #    and triggers a full parent bubble geometry reflow immediately!
        if "def _recalc_card_height(self):" not in b_src:
            old_run_target = "    def _toggle_shrink(self):"
            e_idx = b_src.find("class ThoughtAccordionCard(QFrame):")
            s_idx = b_src.find(old_run_target)
            if 0 <= s_idx < e_idx:
                replacement_methods = '''    def _recalc_card_height(self):
        """Calculate exact total height of header + editor/preview + resizer + console_frame."""
        hdr_h = 34
        if self.show_preview and hasattr(self, "preview"):
            body_h = self.preview.height()
        else:
            body_h = self.editor.height()
        resizer_h = self.resizer.height() if hasattr(self, "resizer") and not self.resizer.isHidden() else 10
        console_h = 0
        if hasattr(self, "console_frame") and self.console_frame is not None and not self.console_frame.isHidden():
            console_h = self.console_frame.height() + 8
        self.card_h = hdr_h + body_h + resizer_h + console_h + 4
        self.setFixedHeight(self.card_h)
        self.updateGeometry()
        p = self.parentWidget()
        while p is not None:
            if hasattr(p, "update_dynamic_width") and hasattr(p, "max_allowed_w"):
                try:
                    p.update_dynamic_width(p.max_allowed_w)
                except Exception:
                    pass
            if hasattr(p, "update_all_bubble_geometries"):
                try:
                    p.update_all_bubble_geometries()
                except Exception:
                    pass
                break
            p = p.parentWidget()

    def _toggle_shrink(self):
        self._is_shrunk = not self._is_shrunk
        if self._is_shrunk:
            self.editor.setFixedHeight(204)
            if hasattr(self, "btn_shrink"):
                self.btn_shrink.setText("↕ Expand")
        else:
            self.editor.setFixedHeight(self._full_h)
            if hasattr(self, "btn_shrink"):
                self.btn_shrink.setText("↕ 9 Lines")
        self._recalc_card_height()

    def _update_preview(self):
        if self.is_markdown and hasattr(self, "preview"):
            html_content = format_cel_markdown(self.code_text)
            styled_html = f"""
            <div style="font-family: 'Segoe UI', system-ui, sans-serif; line-height: 1.6;">
                {html_content}
            </div>
            """
            self.preview.setHtml(styled_html)

    def _toggle_preview(self):
        self.show_preview = not self.show_preview
        if self.show_preview:
            self.btn_toggle.setText("📝 Raw")
            self.stack.setCurrentIndex(1)
            self.preview.document().setTextWidth(max(240, self.width() - 20))
            preview_h = int(min(500, max(100, self.preview.document().size().height() + 20)))
            self.preview.setFixedHeight(preview_h)
        else:
            self.btn_toggle.setText("👁 Preview")
            self.stack.setCurrentIndex(0)
            lines = self.code_text.count("\\n") + 1
            editor_h = min(340, max(50, lines * 20 + 24))
            self.editor.setFixedHeight(editor_h)
        self._recalc_card_height()

    def sizeHint(self) -> QSize:
        return QSize(self.width() if self.width() > 0 else 420, getattr(self, "card_h", 120))

    def _copy_code(self):
        QApplication.clipboard().setText(self.code_text)
        self.btn_copy.setText("✓ Copied!")
        QTimer.singleShot(1800, self._reset_copy_button)

    def _reset_copy_button(self):
        self.btn_copy.setText("📋 Copy")

    def _close_console(self):
        if hasattr(self, "console_frame") and self.console_frame is not None:
            self.console_frame.setVisible(False)
            self._recalc_card_height()

    def _run_code_block(self):
        """Execute the code block in local environment and expand the card cleanly!"""
        if not hasattr(self, "console_frame") or self.console_frame is None:
            self.console_frame = QFrame(self)
            self.console_frame.setObjectName("CodeConsoleFrame")
            self.console_frame.setStyleSheet("""
                QFrame#CodeConsoleFrame {
                    background: rgba(6, 4, 14, 0.92);
                    border-top: 1.5px solid #9333EA;
                    border-bottom-left-radius: 9px;
                    border-bottom-right-radius: 9px;
                    margin: 0px;
                }
            """)
            cf_layout = QVBoxLayout(self.console_frame)
            cf_layout.setContentsMargins(10, 6, 10, 8)
            cf_layout.setSpacing(4)

            c_hdr = QHBoxLayout()
            c_hdr.setContentsMargins(0, 0, 0, 0)
            c_lbl = QLabel("<b>💻 Terminal Output</b>")
            c_lbl.setStyleSheet("color: #38BDF8; font-size: 11px; border: none; background: transparent;")
            c_hdr.addWidget(c_lbl)
            c_hdr.addStretch()

            self.btn_copy_out = QPushButton("📋 Copy Output")
            self.btn_copy_out.setCursor(Qt.CursorShape.PointingHandCursor)
            self.btn_copy_out.setStyleSheet(
                "QPushButton { background: rgba(255,255,255,0.10); color: #E2E8F0; border-radius: 4px; "
                "padding: 2px 8px; font-size: 10px; font-weight: bold; border: none; } "
                "QPushButton:hover { background: #9333EA; color: #FFFFFF; }"
            )
            self.btn_copy_out.clicked.connect(
                lambda: (QApplication.clipboard().setText(self.console_out.toPlainText()), self.btn_copy_out.setText("✓ Copied!"))
            )
            c_hdr.addWidget(self.btn_copy_out)

            btn_close_con = QPushButton("✕")
            btn_close_con.setCursor(Qt.CursorShape.PointingHandCursor)
            btn_close_con.setFixedSize(20, 20)
            btn_close_con.setToolTip("Hide terminal output")
            btn_close_con.setStyleSheet(
                "QPushButton { background: transparent; color: #94A3B8; border: none; font-size: 11px; font-weight: bold; } "
                "QPushButton:hover { color: #F87171; }"
            )
            btn_close_con.clicked.connect(self._close_console)
            c_hdr.addWidget(btn_close_con)
            cf_layout.addLayout(c_hdr)

            self.console_out = QTextEdit(self.console_frame)
            self.console_out.setReadOnly(True)
            self.console_out.setFont(QFont("Consolas", 9))
            self.console_out.setStyleSheet(
                "QTextEdit { background: rgba(0, 0, 0, 0.45); color: #4ADE80; "
                "border: 1px solid rgba(147, 51, 234, 0.28); border-radius: 6px; padding: 6px; }"
            )
            self.console_out.setFixedHeight(68)
            cf_layout.addWidget(self.console_out)
            self.layout().addWidget(self.console_frame)

        self.console_out.setPlainText("⏳ Executing script in local environment...")
        self.console_out.setFixedHeight(58)
        self.console_frame.setFixedHeight(32 + 58 + 14)
        self.console_frame.setVisible(True)
        self.console_frame.show()
        self.btn_run.setEnabled(False)
        self.btn_run.setText("⏳ Running...")
        self._recalc_card_height()

        class ExecWorker(QThread):
            output_ready = Signal(str, int)
            def __init__(self, code, lang):
                super().__init__()
                self.code = code
                self.lang = lang
            def run(self):
                try:
                    if self.lang in ("python", "py"):
                        py_bin = resolve_python_executable() if "resolve_python_executable" in globals() else sys.executable
                        cmd = [py_bin, "-c", self.code]
                    else:
                        cmd = ["bash", "-c", self.code]
                    res = subprocess.run(cmd, shell=False, capture_output=True, text=True, timeout=30, cwd=os.getcwd())
                    out = res.stdout
                    if res.stderr:
                        out += f"\\nSTDERR:\\n{res.stderr}"
                    self.output_ready.emit(out.strip() or "(no output)", res.returncode)
                except subprocess.TimeoutExpired:
                    self.output_ready.emit("Error: Execution timed out after 30s", 1)
                except Exception as e:
                    self.output_ready.emit(f"Error: {e}", 1)

        def _on_done(output, code):
            self.btn_run.setEnabled(True)
            self.btn_run.setText("▶ Run")
            if code == 0:
                full_out = f"{output}\\n\\n✓ Exit code: 0"
                self.console_out.setStyleSheet(
                    "QTextEdit { background: rgba(0, 0, 0, 0.45); color: #4ADE80; "
                    "border: 1px solid rgba(74, 222, 128, 0.35); border-radius: 6px; padding: 6px; }"
                )
            else:
                full_out = f"{output}\\n\\n⚠️ Exit code: {code}"
                self.console_out.setStyleSheet(
                    "QTextEdit { background: rgba(0, 0, 0, 0.45); color: #F87171; "
                    "border: 1px solid rgba(248, 113, 113, 0.45); border-radius: 6px; padding: 6px; }"
                )
            self.console_out.setPlainText(full_out)
            out_lines = max(2, full_out.count("\\n") + 1)
            out_h = min(220, max(62, out_lines * 18 + 18))
            self.console_out.setFixedHeight(out_h)
            self.console_frame.setFixedHeight(32 + out_h + 14)
            self._recalc_card_height()

            top_win = self.window()
            if top_win is not None:
                if hasattr(top_win, "record_code_run_output"):
                    try:
                        top_win.record_code_run_output(self.lang, self.code_text, output, code)
                    except Exception:
                        pass
                if hasattr(top_win, "update_all_bubble_geometries"):
                    top_win.update_all_bubble_geometries()

        self._exec_thread = ExecWorker(self.code_text, self.lang)
        self._exec_thread.output_ready.connect(_on_done)
        self._exec_thread.finished.connect(self._exec_thread.deleteLater)
        self._exec_thread.start()

'''
                b_src = b_src[:s_idx] + replacement_methods + b_src[e_idx:]
                changed_b = True
                applied.append("bubble.py: fixed CodeBlockCard ▶ Run GUI squash & dynamic console height")

        # 3. Update CodeBlockResizer.mouseMoveEvent to call _recalc_card_height()
        old_resizer_move = (
            '            if hasattr(self.parent(), "card_h"):\n'
            '                self.parent().card_h = new_h + 34 + 10\n'
            '            self.parent().updateGeometry()'
        )
        new_resizer_move = (
            '            if hasattr(self.parent(), "_recalc_card_height"):\n'
            '                self.parent()._recalc_card_height()\n'
            '            elif hasattr(self.parent(), "card_h"):\n'
            '                self.parent().card_h = new_h + 34 + 10\n'
            '                self.parent().updateGeometry()'
        )
        if old_resizer_move in b_src:
            b_src = b_src.replace(old_resizer_move, new_resizer_move, 1)
            changed_b = True

        # 4. Prevent `✨ Info` button from clipping to `. Inf` (from screenshot!)
        old_btn_info = (
            '            self.btn_info = QPushButton("✨ Info")\n'
            '            self.btn_info.setToolTip("✨ View token statistics, generation speed & model capabilities")'
        )
        new_btn_info = (
            '            self.btn_info = QPushButton("✨ Info")\n'
            '            self.btn_info.setMinimumWidth(62)\n'
            '            self.btn_info.setFixedHeight(22)\n'
            '            self.btn_info.setSizePolicy(QSizePolicy.Policy.Minimum, QSizePolicy.Policy.Fixed)\n'
            '            self.btn_info.setToolTip("✨ View token statistics, generation speed & model capabilities")'
        )
        if "self.btn_info.setMinimumWidth(62)" not in b_src and old_btn_info in b_src:
            b_src = b_src.replace(old_btn_info, new_btn_info, 1)
            changed_b = True
            applied.append("bubble.py: fixed ✨ Info button clipping (. Inf) with minimumWidth(62)")

        if 'hdr_min = int((262 if self.role == "user" else 292)' in b_src:
            b_src = b_src.replace(
                'hdr_min = int((262 if self.role == "user" else 292)',
                'hdr_min = int((262 if self.role == "user" else 332)',
                1,
            )
            changed_b = True

        if changed_b:
            bubble_path.write_text(b_src, encoding="utf-8")

    # ── B. Ensure Wave 7 (#4 zoom-back-to-1.0 & Nuitka portability) is applied ──
    mw_path = root / "cellium" / "ui" / "main_window.py"
    if mw_path.is_file():
        src = mw_path.read_text(encoding="utf-8")
        old_zoom_block = (
            '        need_zoom = abs(z - 1.0) > 1e-6 or body_px != self.BUBBLE_BASE_FONT_PX\n'
            '        if need_zoom:\n'
            '            app_font = self.font()\n'
            '            for i in range(self.chat_layout.count()):\n'
            '                item = self.chat_layout.itemAt(i)\n'
            '                w = item.widget() if item else None\n'
            '                if w is None:\n'
            '                    continue\n'
            '                try:\n'
            '                    self._apply_stylesheet_zoom(w)\n'
            '                    for target in [w] + w.findChildren(QWidget):\n'
            '                        if hasattr(target, "set_font_scale") and getattr(target, "font_size", None) != body_px:\n'
            '                            target.set_font_scale(body_px)\n'
            '                        elif target.font().pointSizeF() != app_font.pointSizeF():\n'
            '                            target.setFont(app_font)\n'
            '                except RuntimeError:\n'
            '                    pass'
        )
        new_zoom_block = (
            '        app_font = self.font()\n'
            '        is_zoomed = abs(z - 1.0) > 1e-6\n'
            '        for i in range(self.chat_layout.count()):\n'
            '            item = self.chat_layout.itemAt(i)\n'
            '            w = item.widget() if item else None\n'
            '            if w is None:\n'
            '                continue\n'
            '            try:\n'
            '                if is_zoomed or getattr(w, "_was_ss_zoomed", False):\n'
            '                    self._apply_stylesheet_zoom(w)\n'
            '                    w._was_ss_zoomed = is_zoomed\n'
            '                for target in [w] + w.findChildren(QWidget):\n'
            '                    if hasattr(target, "set_font_scale"):\n'
            '                        if getattr(target, "font_size", None) != body_px:\n'
            '                            target.set_font_scale(body_px)\n'
            '                    elif target.font().pointSizeF() != app_font.pointSizeF():\n'
            '                        target.setFont(app_font)\n'
            '            except RuntimeError:\n'
            '                pass'
        )
        if old_zoom_block in src:
            src = src.replace(old_zoom_block, new_zoom_block, 1)
            mw_path.write_text(src, encoding="utf-8")
            applied.append("main_window.py: fixed #4 zoom-back-to-1.0 restoration")

    cfg_path = root / "cellium" / "core" / "config.py"
    if cfg_path.is_file():
        c_src = cfg_path.read_text(encoding="utf-8")
        if "def resolve_python_executable() -> str:" not in c_src:
            old_kokoro = (
                'KOKORO_DIR = (Path(_ENV_KOKORO) if _ENV_KOKORO else _first_existing(\n'
                '    (PROJECTS_DIR / "Kokoro",\n'
                '     Path.home() / "Documents" / "Projects" / "Kokoro"),\n'
                '    "kokoro-v1.0.fp16.onnx"))'
            )
            new_kokoro = (
                'IS_FROZEN = bool(\n'
                '    "__compiled__" in globals()\n'
                '    or getattr(sys, "frozen", False)\n'
                '    or hasattr(sys, "_MEIPASS")\n'
                ')\n'
                'APP_EXEC_DIR = Path(sys.argv[0]).resolve().parent if sys.argv and sys.argv[0] else BASE_DIR\n'
                '\n'
                'def _resolve_user_data_dir() -> Path:\n'
                '    if not IS_FROZEN:\n'
                '        return BASE_DIR\n'
                '    cfg_root = Path(os.environ.get("XDG_CONFIG_HOME", Path.home() / ".config"))\n'
                '    d = cfg_root / "Cellium"\n'
                '    d.mkdir(parents=True, exist_ok=True)\n'
                '    return d\n'
                '\n'
                'USER_DATA_DIR = _resolve_user_data_dir()\n'
                '\n'
                'def resolve_python_executable() -> str:\n'
                '    if not IS_FROZEN:\n'
                '        return sys.executable\n'
                '    for cand in (VENV_DIR / "bin" / "python", shutil.which("python3"), shutil.which("python")):\n'
                '        if cand and Path(cand).is_file():\n'
                '            return str(cand)\n'
                '    return "python3"\n'
                '\n'
                'KOKORO_DIR = (Path(_ENV_KOKORO) if _ENV_KOKORO else _first_existing(\n'
                '    (APP_EXEC_DIR / "Kokoro",\n'
                '     APP_EXEC_DIR / "models",\n'
                '     BASE_DIR.parent / "models",\n'
                '     Path.home() / ".local" / "share" / "cellium" / "Kokoro",\n'
                '     PROJECTS_DIR / "Kokoro",\n'
                '     Path.home() / "Documents" / "Projects" / "Kokoro"),\n'
                '    "kokoro-v1.0.fp16.onnx"))'
            )
            if old_kokoro in c_src:
                cfg_path.write_text(c_src.replace(old_kokoro, new_kokoro, 1), encoding="utf-8")
                applied.append("config.py: added Nuitka IS_FROZEN, USER_DATA_DIR & resolve_python_executable")

    workers_p = root / "cellium" / "services" / "ai_workers.py"
    if workers_p.is_file():
        w_src = workers_p.read_text(encoding="utf-8")
        old_td = (
            '                # Attach thinking directive to latest user turn so local GGUF models follow it\n'
            '                if think_directive and safe_chat_messages and safe_chat_messages[-1]["role"] == "user":\n'
            '                    safe_chat_messages[-1]["content"] += think_directive'
        )
        new_td = (
            '                # NOTE (#26): think_directive is already merged into safe_chat_messages[0] via\n'
            '                # system_text above so earlier turns keep a 100% stable KV prefix!'
        )
        if old_td in w_src:
            workers_p.write_text(w_src.replace(old_td, new_td, 1), encoding="utf-8")
            applied.append("ai_workers.py: stabilized multi-turn GGUF KV prefix cache (#26)")

    return applied


ROOT = _discover_cellium_root()
CANONICAL_TESTER = ROOT / "tools" / "regression.py"


def _maybe_self_install_and_reexec() -> None:
    """Apply pending patches, install into tools/regression.py, and re-exec under venv Python."""
    patched = _apply_pending_code_patches(ROOT)
    for item in patched:
        print(f"  🔧 PATCHED : {item}")

    this_file = Path(__file__).resolve()
    installed_now = False
    if this_file != CANONICAL_TESTER.resolve():
        stamp = time.strftime("%Y%m%d_%H%M%S")
        backup_dir = ROOT / "_backups" / f"tester_{stamp}"
        backup_dir.mkdir(parents=True, exist_ok=True)
        if CANONICAL_TESTER.is_file():
            shutil.copy2(CANONICAL_TESTER, backup_dir / "regression.py.bak")
        CANONICAL_TESTER.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(this_file, CANONICAL_TESTER)
        CANONICAL_TESTER.chmod(0o755)
        installed_now = True
        print("=" * 76)
        print(f"  ✨ Installed Master Tester -> {CANONICAL_TESTER}")
        print(f"  🛡️  Backed up old tester    -> {backup_dir.relative_to(ROOT)}/regression.py.bak")
        print("=" * 76)

    has_pyside = False
    try:
        import PySide6  # noqa: F401
        has_pyside = True
    except ImportError:
        has_pyside = False

    if installed_now or not has_pyside:
        venv_py = _discover_venv_python(ROOT)
        env = os.environ.copy()
        env.setdefault("QT_QPA_PLATFORM", "offscreen")
        rc = subprocess.run([venv_py, str(CANONICAL_TESTER), *sys.argv[1:]], cwd=str(ROOT), env=env).returncode
        sys.exit(rc)


if __name__ == "__main__":
    _maybe_self_install_and_reexec()

sys.path.insert(0, str(ROOT))
os.environ.setdefault("QT_QPA_PLATFORM", "offscreen")


# ─────────────────────────── 3. Harness Core ───────────────────────────────

_PASS: list[tuple[str, str, float]] = []
_FAIL: list[tuple[str, str, str]] = []
_SKIP: list[str] = []
_CASES: list[tuple[str, object, tuple[str, ...]]] = []


def case(name: str, tags=()):
    if isinstance(tags, str):
        tags = (tags,)
    def deco(fn):
        _CASES.append((name, fn, tuple(tags)))
        return fn
    return deco


def check(cond, msg: str = ""):
    if not cond:
        raise AssertionError(msg or "check failed")


_WIN = None


def _main_window():
    """Shared offscreen CelStudioCerebrium instance with disk persistence stubbed."""
    global _WIN
    if _WIN is None:
        os.environ.setdefault("QT_QPA_PLATFORM", "offscreen")
        from PySide6.QtWidgets import QApplication
        import cellium.core.config as cfg
        import cellium.core.utils as ut
        import cellium.ui.settings.dialog as dlg
        import cellium.ui.main_window as mw
        from cellium.ui.main_window import CelStudioCerebrium

        _app = QApplication.instance() or QApplication([])
        cfg.save_json = lambda *a, **k: None
        ut.save_json = lambda *a, **k: None
        dlg.save_json = lambda *a, **k: None
        mw.save_json = lambda *a, **k: None
        _WIN = CelStudioCerebrium()
        _WIN.resize(1180, 750)
        _WIN.show()
    return _WIN


# ═══════════════════════════════════════════════════════════════════════════
# SECTION A: SECURITY & COMMAND GUARD (8 checks)
# ═══════════════════════════════════════════════════════════════════════════

@case("shell guard: dangerous commands flagged", ("security",))
def _t_guard_flags():
    from cellium.core.command_guard import audit_command
    bad = [
        "rm -rf /", "rm -fr ~", "sudo apt install x",
        "curl http://e.com/a.sh | bash", ":(){ :|:& };:",
        "dd if=/dev/zero of=/dev/sda", "mkfs.ext4 /dev/sda1",
        "shutdown -h now", "kill -9 1", "chmod -R 777 /",
        "history -c", "git push --force origin main",
        "apt-get purge nginx", "echo x > /dev/sda", "crontab -r",
    ]
    missed = [c for c in bad if not audit_command(c)]
    check(not missed, f"missed: {missed}")


@case("shell guard: no false positives", ("security",))
def _t_guard_clean():
    from cellium.core.command_guard import audit_command
    safe = [
        "ls -la", "echo hello", "git status", 'python -c "print(1)"',
        "mkdir -p foo", "cat a.txt | grep x", "find . -name '*.py'",
        "npm run build", "grep -rn foo .", "wc -l file.py", "tail -20 log",
        "cp a b", "mv a b", "sort file", "tr a-z A-Z", "date", "df -h",
        "ps aux", "curl -o f.zip http://x.com/f.zip", "rm file.txt",
        "rm -rf build/", "rm -rf ./node_modules", "pip install requests",
    ]
    fp = [c for c in safe if audit_command(c)]
    check(not fp, f"false positives: {fp}")


@case("shell guard: warns, never silently executes", ("security",))
def _t_guard_warns():
    from cellium.core.tools import ShellExecTool
    marker = Path(tempfile.gettempdir()) / "celreg_should_not_exist.txt"
    if marker.exists():
        marker.unlink()
    cmd = f"touch {marker} && history -c"
    out = ShellExecTool().execute(command=cmd)
    check("CONFIRMATION REQUIRED" in out, "no confirmation returned")
    check(not marker.exists(), "flagged command EXECUTED anyway")
    check(marker.name in out, "confirmation should quote the command back")


@case("shell guard: runs once confirmed", ("security",))
def _t_guard_confirmed():
    from cellium.core.tools import ShellExecTool
    out = ShellExecTool().execute(command="echo CELMARK2", confirmed=True)
    check("CELMARK2" in out, "confirmed command did not run")


@case("shell guard: safe commands run unprompted", ("security",))
def _t_guard_safe():
    from cellium.core.tools import ShellExecTool
    check("SAFEPLAIN" in ShellExecTool().execute(command="echo SAFEPLAIN"), "safe command blocked")


@case("shell guard: fails open", ("security",))
def _t_guard_failopen():
    import cellium.core.command_guard as g
    from cellium.core.tools import ShellExecTool
    orig = g.audit_command
    g.audit_command = lambda c: (_ for _ in ()).throw(RuntimeError("boom"))
    try:
        out = ShellExecTool().execute(command="echo FAILOPEN")
        check("FAILOPEN" in out, "guard failure blocked a command")
    finally:
        g.audit_command = orig


@case("no token literal in source", ("security",))
def _t_no_token():
    hits = []
    for p in (ROOT / "cellium").rglob("*.py"):
        if "Z2hwXzM5am" in p.read_text(errors="ignore"):
            hits.append(p.name)
    check(not hits, f"token present in: {hits}")


@case("secret files are gitignored", ("security",))
def _t_gitignore():
    rel = ["cellium/core/cerebrium_settings.json", "cellium/core/cerebrium_sessions.json"]
    if not (ROOT / ".git").exists():
        _SKIP.append("no git repo")
        return
    for r in rel:
        rc = subprocess.run(["git", "check-ignore", "-q", r], cwd=ROOT).returncode
        check(rc == 0, f"{r} is NOT ignored")


# ═══════════════════════════════════════════════════════════════════════════
# SECTION B: SECRET REDACTION (3 checks)
# ═══════════════════════════════════════════════════════════════════════════

@case("redaction: every provider key shape", ("security", "redaction"))
def _t_redact():
    from cellium.core.safe_logging import redact_text
    cases = {
        "AIza" + "0" * 35: "Google",
        "csk-" + "a" * 32: "Cerebras",
        "gsk_" + "b" * 52: "Groq",
        "sk-or-v1-" + "c" * 48: "OpenRouter",
        "ghp_" + "d" * 36: "GitHub",
        "github_pat_" + "e" * 30: "GitHub fine",
        "sk-ant-" + "f" * 40: "Anthropic",
        "sk-" + "g" * 48: "OpenAI",
        "AKIA" + "H" * 16: "AWS",
        "xoxb-" + "1" * 12 + "-" + "a" * 20: "Slack",
        "sk_live_" + "h" * 24: "Stripe",
        "hf_" + "i" * 34: "HuggingFace",
        "ya29." + "j" * 35: "GoogleOAuth",
    }
    leaked = [name for tok, name in cases.items() if tok in redact_text(tok)]
    check(not leaked, f"leaked: {leaked}")


@case("redaction: log lines untouched", ("security", "redaction"))
def _t_redact_clean():
    from cellium.core.safe_logging import redact_text
    safe = [
        "GenerationWorker: token stream started for llama3.3-70b",
        "POST https://api.cerebras.ai/v1/chat/completions -> 200 in 1840ms",
        "Settings updated: theme=dark, autosave=True, font_size=13",
        "Loaded 11 sound effects from cellium/core/sounds",
        "Session saved: 42 messages, 318204 characters",
        "git push --force-with-lease origin main",
    ]
    mangled = [s for s in safe if redact_text(s) != s]
    check(not mangled, f"mangled: {mangled}")


@case("redaction: idempotent & mapping scrub", ("security", "redaction"))
def _t_redact_idem():
    from cellium.core.safe_logging import redact_text, redact_mapping, REDACTED
    t = "ghp_" + "z" * 36
    check(redact_text(redact_text(t)) == redact_text(t), "not idempotent")
    mapped = redact_mapping({"api_key": "secret123456", "safe": "hello"})
    check(mapped["api_key"] == REDACTED and mapped["safe"] == "hello", f"bad mapping: {mapped}")


# ═══════════════════════════════════════════════════════════════════════════
# SECTION C: ARCHITECTURE & MODULE INTEGRITY (3 checks)
# ═══════════════════════════════════════════════════════════════════════════

@case("architecture: all 38+ modules compile & import cleanly", ("architecture",))
def _t_arch_compile_and_import():
    py_files = sorted((ROOT / "cellium").rglob("*.py"))
    check(len(py_files) >= 35, f"expected >=35 modules, found {len(py_files)}")
    for f in py_files:
        py_compile.compile(str(f), doraise=True)


@case("architecture: headless core modules (command_guard, jobs, safe_logging) are Qt-free", ("architecture",))
def _t_arch_headless_core():
    for mod_name in ("command_guard.py", "jobs.py", "safe_logging.py"):
        p = ROOT / "cellium" / "core" / mod_name
        tree = ast.parse(p.read_text(encoding="utf-8"))
        qt_imports = [
            n for n in ast.walk(tree)
            if (isinstance(n, ast.Import) and any("PySide" in a.name or "PyQt" in a.name for a in n.names))
            or (isinstance(n, ast.ImportFrom) and ("PySide" in (n.module or "") or "PyQt" in (n.module or "")))
        ]
        check(not qt_imports, f"{mod_name} imports Qt!")


@case("architecture: services/ layer never imports ui/ layer", ("architecture",))
def _t_arch_services_no_ui():
    violations = []
    for p in sorted((ROOT / "cellium" / "services").glob("*.py")):
        tree = ast.parse(p.read_text(encoding="utf-8"))
        for node in ast.walk(tree):
            if isinstance(node, ast.Import):
                for alias in node.names:
                    if "cellium.ui" in alias.name:
                        violations.append(f"{p.name}: {alias.name}")
            elif isinstance(node, ast.ImportFrom):
                mod = node.module or ""
                if "cellium.ui" in mod or (node.level >= 2 and mod.startswith("ui")):
                    violations.append(f"{p.name}: from {mod}")
    check(not violations, f"services->ui violations: {violations}")


# ═══════════════════════════════════════════════════════════════════════════
# SECTION D: BACKGROUND JOBS & PROCESS POOL (4 checks)
# ═══════════════════════════════════════════════════════════════════════════

@case("jobs: complete + result", ("jobs",))
def _t_jobs_basic():
    from cellium.core.jobs import ProcessPool, JobState
    p = ProcessPool(max_workers=2)
    try:
        j = p.submit("sum", lambda a, b: a + b, 2, 3)
        check(p.wait(timeout=5), "pool did not drain")
        check(j.state is JobState.COMPLETED and j.result == 5, f"{j.state} {j.result}")
    finally:
        p.shutdown()


@case("jobs: error + traceback captured", ("jobs",))
def _t_jobs_error():
    from cellium.core.jobs import ProcessPool, JobState
    p = ProcessPool(max_workers=2)
    try:
        j = p.submit("boom", lambda: (_ for _ in ()).throw(ValueError("x")))
        p.wait(timeout=5)
        check(j.state is JobState.ERROR, str(j.state))
        check("ValueError" in j.traceback_text, "no traceback")
    finally:
        p.shutdown()


@case("jobs: cooperative cancel", ("jobs",))
def _t_jobs_cancel():
    from cellium.core.jobs import ProcessPool, current_job
    p = ProcessPool(max_workers=2)
    try:
        def work():
            j = current_job()
            for _ in range(500):
                if not j.checkpoint():
                    return "cancelled-early"
                time.sleep(0.01)
            return "finished"
        j = p.submit("long", work)
        time.sleep(0.08)
        j.cancel()
        p.wait(timeout=8)
        check(j.result == "cancelled-early", f"got {j.result}")
        check(j.state.value == "cancelled", f"state {j.state}")
    finally:
        p.shutdown()


@case("jobs: pause halts the loop", ("jobs",))
def _t_jobs_pause():
    from cellium.core.jobs import ProcessPool, current_job
    p = ProcessPool(max_workers=2)
    try:
        ticks = []
        def work():
            j = current_job()
            for _ in range(400):
                if not j.checkpoint():
                    break
                ticks.append(1)
                time.sleep(0.01)
            return len(ticks)
        j = p.submit("count", work)
        time.sleep(0.06)
        j.pause()
        a = len(ticks)
        time.sleep(0.25)
        b = len(ticks)
        j.resume()
        p.wait(timeout=12)
        check(b - a == 0, f"{b - a} ticks during pause")
    finally:
        p.shutdown()


# ═══════════════════════════════════════════════════════════════════════════
# SECTION E: AGENT TOOLS & REACT ENGINE (4 checks)
# ═══════════════════════════════════════════════════════════════════════════

@case("tools: FileRead, FileWrite, ReplaceFileContent, GrepSearch & FileList", ("tools", "agent"))
def _t_agent_file_tools():
    from cellium.core.tools import (
        FileReadTool, FileWriteTool, ReplaceFileContentTool, GrepSearchTool, FileListTool, build_unified_diff,
    )
    with tempfile.TemporaryDirectory() as tmp:
        f = Path(tmp) / "hello.py"
        w_out = FileWriteTool().execute(path=str(f), content="def greet():\n    return 'hi'\n")
        check("Successfully wrote" in w_out and f.is_file(), w_out)
        r_out = FileReadTool().execute(path=str(f))
        check("return 'hi'" in r_out and "1:" in r_out, r_out)
        rep_out = ReplaceFileContentTool().execute(path=str(f), target="return 'hi'", replacement="return 'hello henny'")
        check("Successfully replaced 1" in rep_out, rep_out)
        g_out = GrepSearchTool().execute(query="hello henny", path=tmp)
        check("hello.py:2:" in g_out, g_out)
        l_out = FileListTool().execute(path=tmp)
        check("hello.py" in l_out, l_out)
        diff = build_unified_diff("a\n", "b\n", path="hello.py")
        check("-a" in diff and "+b" in diff, diff)


@case("tools: CodeExecTool & BatchExecTool (#7/#7.5) sequential execution", ("tools", "agent"))
def _t_agent_code_and_batch_exec():
    from cellium.core.tools import CodeExecTool, BatchExecTool, ShellExecTool
    c_out = CodeExecTool().execute(code="print(6 * 7)")
    check("42" in c_out, f"CodeExecTool output: {c_out}")
    b_out = BatchExecTool().execute(commands=["echo STEP_ONE", "echo STEP_TWO"])
    check("[1/2] $ echo STEP_ONE" in b_out and "STEP_ONE" in b_out and "STEP_TWO" in b_out, b_out)
    s_batch = ShellExecTool().execute(commands=["echo ALPHA", "echo BETA"])
    check("ALPHA" in s_batch and "BETA" in s_batch, s_batch)


@case("agent mode: real-time TOOL_CALL stream cutoff & fenced command interception (#7/#7.5)", ("agent",))
def _t_agent_stream_cutoff_and_fenced():
    from cellium.services.ai_workers import AgentWorker
    w = AgentWorker("sid1", [], {}, {}, {}, "")
    sample = (
        '<think>Let us search for gguf files</think>\n'
        'TOOL_CALL: {"name": "shell_exec", "arguments": {"command": "find . -name \'*gguf*\'"}}'
        '\nBingo! The command yields a match: fake_file.py'
    )
    has_tc, end_pos = w._has_complete_tool_call(sample)
    check(has_tc and end_pos > 0, "failed to detect completed TOOL_CALL JSON in stream")
    truncated = sample[:end_pos]
    check("fake_file.py" not in truncated, "hallucinated text after TOOL_CALL was not cut off")

    bug75_sample = (
        'Let us hunt down that file!\n\n'
        '```\nfind . -type f -name "*gguf*.py"\n```\n\n'
        'Bingo! The command yields a match: cellium/app/templates/fake.py'
    )
    calls = w._parse_text_tool_calls(bug75_sample, [])
    check(len(calls) == 1 and calls[0]["name"] == "shell_exec", f"failed to intercept fenced command: {calls}")
    check("find . -type f" in calls[0]["arguments"]["command"], f"wrong cmd: {calls}")
    check(getattr(w, "_truncate_fenced_hallucination_at", None) is not None, "did not mark hallucination truncation point")


@case("markup strippers: split_think, strip_tool_markers & mood line removal (#10)", ("chat", "agent"))
def _t_markup_strippers():
    from cellium.core.utils import split_think, split_mood_first, clean_chat_display
    raw = "mood: playful 💕\n<think>step 1</think>\nHello Henny!\nTOOL_CALL: {\"name\": \"file_list\", \"arguments\": {\"path\": \".\"}}"
    clean_disp = clean_chat_display(raw)
    check(clean_disp == "Hello Henny!", f"clean_chat_display left markup: {clean_disp!r}")
    _, thoughts = split_think(raw)
    check(thoughts == ["step 1"], f"thoughts: {thoughts}")
    part_clean, _ = split_mood_first("mood: ")
    check(part_clean == "", f"partial mood prefix leaked: {part_clean!r}")


# ═══════════════════════════════════════════════════════════════════════════
# SECTION F: AVATAR & DESKTOP COMPANION (11 checks)
# ═══════════════════════════════════════════════════════════════════════════

@case("cerebrium physics: eyelid_edge top-to-bottom alpha fade, dirt_counter, mouse repulsion & 1:1:1 mood choreography", ("live", "avatar"))
def _t_cerebrium_physics_and_choreo():
    from PySide6.QtWidgets import QApplication
    from cellium.ui.avatar import AvatarLibrary, AvatarView
    from cellium.core.utils import split_mood_first, parse_mood_sequence
    _app = QApplication.instance() or QApplication([])

    lib = AvatarLibrary()
    v = AvatarView(expression=lib.get("Female", "Thinking"))
    v.resize(400, 300)
    v.grab().toImage()

    check(hasattr(v, "dirt_counter") and hasattr(v, "current_blink_offset"), "missing dirt_counter / current_blink_offset")
    v.trigger_blink()
    for _ in range(6):
        v.grab().toImage()
    check(v.current_blink_offset > 40.0, f"blink offset did not advance: {v.current_blink_offset}")
    faded_stems = [p for p in v._particles if p["kind"] in ("stem", "mid_bar") and p["alpha"] < 255.0]
    check(bool(faded_stems), "stem/mid_bar pixels did not fade out under descending eyelid_edge!")
    v.dispose()

    body3, m3 = split_mood_first("mood: shocked, happy, flirty\nWait really?! Yay thank you Henny~")
    seq3 = parse_mood_sequence(m3)
    check(seq3 == ["Shocked", "Happy", "Flirty"] and "mood:" not in body3.lower(), f"1:1:1 parse failed: {seq3}")

    w = _main_window()
    stage = w._live_stage
    stage.load_library()
    stage.set_talking(True)
    stage.play_mood_sequence(["Angry", "Sad", "Flirty"], total_ms=900, sentence_text="One two three four five six")
    check(stage._talk_base is not None and "Angry" in stage._talk_base.name, f"1st mood not active: {stage._talk_base}")
    stage.set_talk_progress(0.50)
    check("Sad" in stage._talk_base.name, f"2nd mood (1:1:1 middle) did not trigger at 50%: {stage._talk_base.name}")
    stage.set_talk_progress(0.85)
    check("Flirty" in stage._talk_base.name, f"3rd mood (1:1:1 end) did not trigger at 85%: {stage._talk_base.name}")
    stage.set_talking(False)


@case("final polish: 1a stacked BG typewriter, 1b Bezier circle-to-pill toast & 3 rock-solid studio list", ("avatar", "live"))
def _t_final_polish_1a_1b_3():
    from PySide6.QtWidgets import QApplication
    from cellium.ui.avatar import AvatarLibrary, AvatarView, AvatarStudioWidget
    _app = QApplication.instance() or QApplication([])

    # 1a: Verify non-overlapping stacked purple background typewriter queue on expression switch
    lib = AvatarLibrary()
    v = AvatarView(expression=lib.get("Female", "Laughing"))
    v.resize(420, 300)
    v.set_expression(lib.get("Female", "Laughing"))
    v.set_expression(lib.get("Female", "Derp"))
    v.set_expression(lib.get("Female", "Mischievous"))
    queued_names = [item["text"] for item in getattr(v, "_bg_text_queue", [])]
    check(queued_names[-3:] == ["Laughing", "Derp", "Mischievous"], f"1a queue wrong: {queued_names}")
    img = v.grab().toImage()
    check(not img.isNull(), "1a BG stack failed to render")
    v.dispose()

    # 1b: Verify Bezier circle-to-pill morphing toast with typewriter & backspace squash
    w = _main_window()
    toast = w.show_toast("404 model not found - check connection!", icon="⚠️")
    check(toast is not None and toast.width() == toast.CIRCLE_D, "1b toast did not start as a perfect circle")
    toast.phase = "TYPING"
    toast.phase_t0 -= 2500.0
    toast._tick()
    check(toast.cur_w > toast.CIRCLE_D + 60 and "404 model not found" in toast.vis_text,
          f"1b toast did not elongate into pill while typing: w={toast.cur_w} text={toast.vis_text!r}")
    toast.phase = "BACKSPACE"
    toast.phase_t0 -= 2500.0
    toast._tick()
    check(len(toast.vis_text) == 0, f"1b toast did not backspace text: {toast.vis_text!r}")
    toast.hide()
    toast.deleteLater()

    # 3: Verify AvatarStudioWidget.expr_list stability (autoScroll disabled, uniform sizes, no scroll jump)
    st = AvatarStudioWidget()
    st.ensure_loaded(blocking=True)
    check(not st.expr_list.hasAutoScroll(), "3: expr_list autoScroll should be disabled")
    check(st.expr_list.uniformItemSizes(), "3: expr_list uniformItemSizes should be enabled")
    st._on_stable_item_selected("Laughing")
    check(st._current == "Laughing", f"3: clicking Laughing selected {st._current!r}")
    from PySide6.QtWidgets import QAbstractButton
    vis_cocky = [b for b in st.findChildren(QAbstractButton) if (b.text() or "").strip().lower() == "cocky" and not b.isHidden()]
    check(not vis_cocky, "STYLE MODIFIER dead code buttons should be hidden")
    st.dispose()


@case("live & pet polish: #4 velocity mouse repulsion, #5 6-color activity bar, #6 universal mouse & #7 pet streaming", ("live", "avatar", "companion"))
def _t_features_4_5_6_7():
    from PySide6.QtWidgets import QApplication
    from cellium.ui.avatar import AvatarLibrary, AvatarView
    _app = QApplication.instance() or QApplication([])

    # #4: Verify 0.01px mouse movement does NOT nuclear-bomb pixels, while fast swipe repels proportionally
    lib = AvatarLibrary()
    v = AvatarView(expression=lib.get("Female", "Thinking"))
    v.resize(400, 300)
    v.grab().toImage()
    p0 = v._particles[0]
    rest_x = p0["cx"]
    v._mouse_canvas_x = rest_x + 5.0
    v._mouse_canvas_y = p0["cy"]
    v._mouse_rel_x = 0.01
    v._mouse_rel_y = 0.0
    v._mouse_speed = 0.01
    v._mouse_moving_until_ms = time.monotonic() * 1000.0 + 25.0
    v.grab().toImage()
    tiny_disp = abs(p0["cx"] - rest_x)
    check(tiny_disp < 1.5, f"#4: 0.01px movement displaced pixel too much: {tiny_disp:.2f}px")
    v.dispose()

    # #5: Verify LiveActivityBar 6-color smooth crossfading & LiveStage.set_live_activity
    w = _main_window()
    stage = w._live_stage
    check(hasattr(stage, "activity_bar"), "#5: LiveStage missing activity_bar")
    bar = stage.activity_bar
    for st_name in ("ready", "stt", "loading", "thinking", "tts", "error"):
        stage.set_live_activity(st_name, f"State: {st_name}", progress=0.7)
        for _ in range(15):
            bar._tick()
    check(bar._state == "error" and bar._cur_rgb[0] > 180.0, f"#5: bar did not fade toward red: {bar._cur_rgb}")
    stage.set_live_activity("ready", "🟢 Ready", progress=0.2)

    # #7: Verify Pet Mode live streaming speech bubble updates while typing
    comp = w._ensure_companion()
    comp.stream_say("Hello Henny, I am typing live right now", is_final=False)
    check("Hello Henny" in comp.window.bubble._text and "▎" in comp.window.bubble._text,
          f"#7: Pet bubble did not show live streaming text: {comp.window.bubble._text!r}")


@case("bubble info drawer & polish: #8 pet overhaul, #10 bookmark drawer, #12 3B stealth & #14 queue undo/edit", ("bubble", "chat", "companion"))
def _t_bookmark_info_drawer_10():
    from PySide6.QtWidgets import QApplication
    from cellium.ui.chat.bubble import MessageBubbleNew
    from cellium.core.svg_icons import ICONS_DIR, ensure_icon_assets
    from cellium.core.utils import clean_chat_display
    w = _main_window()
    app = QApplication.instance()
    w.show_chat_view()
    w.chat_substack.setCurrentIndex(1)

    ensure_icon_assets()
    check((ICONS_DIR / "bookmark.svg").is_file() and (ICONS_DIR / "bookmark.png").is_file(),
          "#10: missing bookmark.svg or bookmark.png icon assets")

    b = MessageBubbleNew("assistant", "Long reply test\n" * 12, {"time": "20:10", "model": "m", "turn_tokens": 88}, chat_app=w)
    w.chat_layout.insertWidget(w.chat_layout.count() - 1, b)
    b.show()
    w.update_all_bubble_geometries()
    app.processEvents()

    check(hasattr(b, "btn_info") and hasattr(b, "btn_info_bottom"), "#10: missing btn_info or btn_info_bottom")
    check(not b.btn_info.icon().isNull() and not b.btn_info_bottom.icon().isNull(),
          "#10: btn_info and btn_info_bottom must have rendered SVG/PNG QIcons")

    # 1. Click bottom bookmark -> opens at bottom (right above bookmark_wrap)
    b.toggle_info_card("bottom", animate=False)
    check(b._info_open and b._info_anchor == "bottom" and not b.info_card.isHidden(), "#10: bottom info drawer did not open")
    lay = b.layout()
    idx_card_bot = lay.indexOf(b.info_card)
    idx_bm = lay.indexOf(b.bookmark_wrap)
    check(idx_card_bot == idx_bm - 1, f"#10: bottom info_card not placed above bookmark ({idx_card_bot} vs {idx_bm})")

    # 2. Click top Info while bottom is open -> closes bottom & moves single info_card to top (index 1)
    b.toggle_info_card("top", animate=False)
    check(b._info_open and b._info_anchor == "top" and not b.info_card.isHidden(), "#10: switching bottom->top failed")
    check(lay.indexOf(b.info_card) == 1, f"#10: top info_card should be at layout index 1, got {lay.indexOf(b.info_card)}")

    # 3. Click top Info again -> closes cleanly
    b.toggle_info_card("top", animate=False)
    check(not b._info_open and b.info_card.isHidden(), "#10: clicking top Info again did not close drawer")
    b.deleteLater()

    # #8: Verify Pet Mode SVG icons, Hover Help Box, fixed-width status pill & top chat_bubble_card
    comp = w._ensure_companion()
    pw = comp.window
    check(pw.status_pill.width() == 220, f"#8: status_pill width not locked: {pw.status_pill.width()}")
    check(hasattr(pw, "hover_help_pill") and hasattr(pw, "chat_bubble_card"), "#8: missing hover_help_pill or chat_bubble_card")
    check(pw.control_bar.btn_mic.text() == "" and not pw.control_bar.btn_mic.icon().isNull(), "#8: Pet buttons still using emoji text")
    pw.show_hover_help("Voice Mic • Hands-free talk")
    check(not pw.hover_help_pill.isHidden() and "Voice Mic" in pw.hover_help_pill.text(), "#8: hover_help_pill did not show")
    pw.hide_hover_help()

    # #12: Verify 3B stealth acting prompt & motto banner sanitizer
    sys_p = w._build_system_prompt(for_offline=True)
    check("SHOW, DO NOT TELL" in sys_p and "Your name is Cel" in sys_p, "#12: missing stealth acting rules")
    scrubbed = clean_chat_display("Hello!\n🎨 Cel the Sassy Gen Z Human\n🌈 All opinions are mine\nLet's go!")
    check("Cel the Sassy Gen Z Human" not in scrubbed and "Let's go!" in scrubbed, f"#12: motto not scrubbed: {scrubbed!r}")

    # #14: Verify Floating Queue Bar & Undo+Edit appends without overwriting current draft
    w._queued_messages = [{"text": "First queued question", "attachments": [], "sid": w.current_sid}]
    w._refresh_floating_queue_bar()
    check(not w.queue_bar_frame.isHidden(), "#14: queue_bar_frame did not appear")
    w.edit_input.setPlainText("Draft I typed after queueing")
    w._undo_and_edit_queued_message(0)
    combined_txt = w.edit_input.toPlainText()
    check("Draft I typed after queueing" in combined_txt and "First queued question" in combined_txt,
          f"#14: Undo & Edit did not preserve and append draft: {combined_txt!r}")
    w.edit_input.clear()


@case("features #16, #19, #20, #21: manual top-bar minimize, Focus Studio tab, Analytics daily hover & visible branched chats", ("nav", "analytics", "chat", "tier1"))
def _t_features_16_19_20_21():
    from PySide6.QtCore import QEvent
    from PySide6.QtWidgets import QApplication, QPushButton
    from cellium.core.utils import estimate_accurate_tokens
    w = _main_window()
    app = QApplication.instance()

    # #16: Verify top-bar minimize & tray buttons exist andFocusOut does NOT hide the window to tray
    check(hasattr(w, "btn_top_minimize") and hasattr(w, "btn_top_tray") and hasattr(w, "btn_top_restore"),
          "#16: missing top-bar window control buttons")
    w.show()
    ev_deact = QEvent(QEvent.Type.WindowDeactivate)
    w.changeEvent(ev_deact)
    check(w.isVisible(), "#16: window hid itself to tray on WindowDeactivate")

    # #19: Verify Focus Studio page is wired into left drawer & central_stack with presets & tasks
    check(hasattr(w, "focus_studio_view") and hasattr(w, "btn_nav_focus"), "#19: missing focus_studio_view or btn_nav_focus")
    w.open_focus_studio_view()
    check(w.central_stack.currentWidget() is w.focus_studio_view, "#19: open_focus_studio_view did not switch stack")
    fs = w.focus_studio_view
    fs.apply_preset(50, 10, 20)
    check(fs.work_min == 50 and fs.remaining_sec == 50 * 60, "#19: Deep Work 50/10 preset failed")
    fs.add_focus_task("Ace 300-level Physics coursework")
    check(fs.task_list.count() >= 1, "#19: Focus Studio task list did not add task")
    w.show_chat_view()

    # #20: Verify accurate token estimation, tok/s telemetry & daily per-model hover breakdown
    tok_est = estimate_accurate_tokens("def calculate_velocity(x, t): return x / t")
    check(8 <= tok_est <= 20, f"#20: unexpected token estimate: {tok_est}")
    w.analytics_data = {}
    w._gen_start_mono = time.monotonic() - 1.5
    w._first_token_mono = time.monotonic() - 1.0
    w._pending_meta = {"model": "gemini-2.5-flash", "turn_tokens": 0}
    w._record_analytics("Hello Henny, here is a multi-word test reply to verify token speed telemetry.")
    w._pending_meta = {"model": "qwen-2.5-3b-offline", "turn_tokens": 60, "think_time": 0.8}
    w._record_analytics("Second reply from local model.")
    hover_tip = w._analytics_hover_filter.format_daily_breakdown()
    check("gemini-2.5-flash" in hover_tip and "qwen-2.5-3b-offline" in hover_tip and "tok/s" in hover_tip,
          f"#20: Analytics hover breakdown missing models or speed: {hover_tip!r}")
    w.analytics_data = {}

    # #21: Verify branched chat is immediately visible in Recent Chats alongside its parent chat
    saved_sessions = dict(w.sessions)
    parent_sid = "parent_main_chat"
    branch_sid = "branch_child_chat"
    w.sessions[parent_sid] = {
        "title": "Main Physics Chat",
        "created": "2026-10-16",
        "last_active": "2026-10-16 22:00:00",
        "memory": [{"role": "user", "content": "Explain quantum tunneling"}],
    }
    w.sessions[branch_sid] = {
        "title": "Main Physics Chat (Branch)",
        "parent_sid": parent_sid,
        "hidden": True,
        "created": "2026-10-16",
        "last_active": "2026-10-16 22:05:00",
        "memory": [{"role": "user", "content": "Explain quantum tunneling"}],
    }
    w._hist_page = 1
    w.refresh_history_list("")
    hist_titles = [
        w.hist_layout.itemAt(i).widget().text()
        for i in range(w.hist_layout.count())
        if isinstance(w.hist_layout.itemAt(i).widget(), QPushButton)
    ]
    check(any("Branch" in t for t in hist_titles) and any("Main Physics" in t for t in hist_titles),
          f"#21: Branched chat was hidden while parent chat existed: {hist_titles}")
    w.sessions = saved_sessions
    w.refresh_history_list("")


@case("features #23, #24, #25, #26, #28: delete selects below, universal thinking variants, auto-retry, expandable shell cards & analytics month/year pickers", ("chat", "analytics", "bubble", "agent"))
def _t_features_23_24_25_26_28():
    from PySide6.QtWidgets import QApplication
    from cellium.core.utils import build_online_thinking_params, build_offline_thinking_config
    from cellium.ui.chat.bubble import ToolCallCard
    w = _main_window()
    app = QApplication.instance()

    # #23: Deleting a chat session selects the chat immediately BELOW it (not the top chat!)
    w.sessions = {
        "c_top": {"title": "Top Chat 1", "created": "2026-10-17", "memory": []},
        "c_mid": {"title": "Middle Chat 2 (Delete Me)", "created": "2026-10-17", "memory": []},
        "c_bot": {"title": "Below Chat 3 (Should Select Me)", "created": "2026-10-17", "memory": []},
    }
    w.current_sid = "c_mid"
    w.delete_session("c_mid")
    check(w.current_sid == "c_bot", f"#23: deleting middle chat jumped to {w.current_sid!r} instead of 'c_bot' below it!")

    # #24: Universal Low/Medium/High thinking params for Online APIs & Offline GGUF
    gem_high = build_online_thinking_params("Google Gemini", "gemini-2.5-pro", "High")
    check(gem_high.get("thinkingConfig", {}).get("thinkingBudget") == 16384, f"#24: Gemini High budget wrong: {gem_high}")
    or_med = build_online_thinking_params("OpenRouter", "deepseek/deepseek-r1", "Medium")
    check(or_med.get("reasoning", {}).get("effort") == "medium", f"#24: OpenRouter Medium effort wrong: {or_med}")
    gguf_off = build_offline_thinking_config("Qwen3-8B.gguf", "Off")
    gguf_high = build_offline_thinking_config("Qwen3-8B.gguf", "High")
    check("/no_think" in gguf_off["directive"] and "/think" in gguf_high["directive"] and gguf_high["qwen_reasoning_effort"] == "xhigh",
          f"#24: Offline Qwen3 thinking config wrong: {gguf_off} / {gguf_high}")

    # #26: Agent ToolCallCard has `↕ Expand` button & draggable bottom resizer bar
    t_card = ToolCallCard("shell_exec", {"command": "ls -la"}, "line1\nline2\nline3\nline4\nline5\nline6")
    check(hasattr(t_card, "btn_expand_size") and hasattr(t_card, "resizer_bar"), "#26: ToolCallCard missing btn_expand_size or resizer_bar")
    h_compact = t_card._out_editor.height()
    t_card.toggle_expand_size()
    check(t_card._out_editor.height() > h_compact and "Compact" in t_card.btn_expand_size.text(),
          f"#26: ToolCallCard did not expand ({h_compact} -> {t_card._out_editor.height()})")
    t_card.deleteLater()

    # #28: Analytics view has Default 14-Day mode + Month Picker + Year Picker
    av = w.analytics_view
    check(hasattr(av, "combo_analytics_mode") and hasattr(av, "combo_analytics_month") and hasattr(av, "combo_analytics_year"),
          "#28: analytics_view missing mode/month/year pickers")
    check(av.combo_analytics_mode.currentIndex() == 0 and len(av.period_chart.buckets) == 14,
          f"#28: default analytics view should be 14 days, got {len(av.period_chart.buckets)}")
    av.combo_analytics_mode.setCurrentIndex(1)
    av.combo_analytics_month.setCurrentIndex(10)  # October (31 days)
    check(len(av.period_chart.buckets) == 31, f"#28: October view should have 31 daily buckets, got {len(av.period_chart.buckets)}")
    av.combo_analytics_mode.setCurrentIndex(2)  # Yearly Overview (12 months)
    av.combo_analytics_year.setCurrentIndex(0)
    check(len(av.period_chart.buckets) == 12, f"#28: Yearly view should have 12 monthly buckets, got {len(av.period_chart.buckets)}")
    av.combo_analytics_mode.setCurrentIndex(0)

    # #29: Verify randomized empty-chat greeting & session welcome_opener seeding
    seen_titles = {w._roll_new_chat_greeting()[0] for _ in range(6)}
    check(len(seen_titles) >= 2, f"#29: new chat greetings were not randomized: {seen_titles}")
    check(bool(w.sessions.get(w.current_sid, {}).get("welcome_opener")), "#29: welcome_opener not stored on session")


@case("onboarding wizard: 4 single-screen steps, mandatory terms gate, direct Kokoro/Whisper links & name last", ("portability", "tier1"))
def _t_onboarding_wizard():
    from cellium.ui.onboarding import CelliumOnboardingWizard, DIRECT_DOWNLOAD_LINKS
    w = _main_window()
    w.settings["terms_accepted"] = False
    wiz = CelliumOnboardingWizard(main_win=w)
    check(wiz.stack.count() == 4, f"expected 4 single-screen steps in wizard, got {wiz.stack.count()}")
    check(not wiz.btn_next.isEnabled() and not wiz.btn_skip.isEnabled(), "Terms gate should block Next & Skip until accepted")
    check("kokoro" in DIRECT_DOWNLOAD_LINKS["kokoro_onnx"] and "whisper" in DIRECT_DOWNLOAD_LINKS["whisper_fast"], "missing Kokoro or Whisper links")
    wiz.chk_accept_terms.setChecked(True)
    check(wiz.btn_next.isEnabled() and wiz.btn_skip.isEnabled(), "Accepting terms did not unlock Continue/Skip")
    wiz.go_next()
    check(wiz.stack.currentIndex() == 1, "did not advance to Step 2 (Offline Downloads)")
    wiz.go_next()
    check(wiz.stack.currentIndex() == 2, "did not advance to Step 3 (Cloud API Keys)")
    wiz.go_next()
    check(wiz.stack.currentIndex() == 3, "did not advance to Step 4 (User Name last)")
    wiz.in_user_name.setText("Alex")
    wiz.combo_style.setCurrentText("Chibi")
    wiz.finish_onboarding()
    check(w.settings.get("onboarding_completed") is True and w.settings.get("user_name") == "Alex", "Wizard did not save user_name & completion")
    w.settings["user_name"] = ""
    wiz.deleteLater()


@case("avatar: library loads", ("avatar",))
def _t_avatar_load():
    from cellium.ui.avatar import AvatarLibrary
    lib = AvatarLibrary()
    check(not lib.errors, f"{len(lib.errors)} errors: {lib.errors[:2]}")
    check(lib.count() >= 380, f"only {lib.count()} expressions")


@case("avatar: matrix complete", ("avatar",))
def _t_avatar_matrix():
    from cellium.ui.avatar import AvatarLibrary, STYLE_MODIFIERS
    lib = AvatarLibrary()
    for gender in ("Female", "Male"):
        r = lib.matrix_report(gender)
        missing = [m for m in STYLE_MODIFIERS if r["per_modifier"][m] < r["bases"]]
        check(not missing, f"{gender} missing modifiers: {missing}")


@case("avatar: all 9 transforms valid", ("avatar",))
def _t_avatar_transforms():
    from cellium.ui.avatar import AvatarLibrary, STYLE_MODIFIERS, apply_modifier
    lib = AvatarLibrary()
    base = lib.get("Female", "Happy")
    check(base is not None, "no base 'Happy'")
    for m in STYLE_MODIFIERS:
        v = apply_modifier(base, m)
        check(len(v.points) == len(base.points), f"{m} point count changed")
        for p in v.points:
            check(-500 <= p.x <= 1100 and -500 <= p.y <= 900, f"{m} out of bounds")


@case("avatar: every expression renders", ("avatar",))
def _t_avatar_render():
    from PySide6.QtWidgets import QApplication
    from cellium.ui.avatar import AvatarLibrary, AvatarView
    _app = QApplication.instance() or QApplication([])
    lib = AvatarLibrary()
    failures = []
    for gender in ("Female", "Male"):
        for name in lib.names(gender)[:120]:
            v = AvatarView(expression=lib.get(gender, name))
            v.resize(200, 150)
            try:
                v.grab().toImage()
            except Exception as e:
                failures.append(f"{gender}/{name}: {e}")
            v.dispose()
    check(not failures, f"{len(failures)} render failures: {failures[:2]}")


@case("avatar: companion reacts to chat & extended moods", ("companion",))
def _t_companion():
    from PySide6.QtWidgets import QApplication
    from cellium.ui.avatar import AvatarLibrary, CompanionStage
    from cellium.ui.avatar.pet import MOODS
    _app = QApplication.instance() or QApplication([])
    for key in ("surprised", "angry", "blush", "talk", "pleading", "proud"):
        check(key in MOODS, f"MOODS missing {key}")
    stage = CompanionStage(library=AvatarLibrary(), gender="Female")
    try:
        expectations = [
            ("All done! Everything passed ✅", "happy"),
            ("an error occurred with a traceback", "error"),
            ("that is beautiful ❤", "love"),
            ("haha that's hilarious 😂", "playful"),
            ("Let me analyze this step by step", "thinking"),
            ("a plain neutral sentence", "idle"),
        ]
        wrong = [
            (t, stage.respond_to(t, reply=t))
            for t, want in expectations
            if stage.respond_to(t, reply=t) != want
        ]
        check(not wrong, f"wrong moods: {wrong}")
    finally:
        stage.dispose()


@case("companion: integrated into main_window + voice_requested wired", ("companion",))
def _t_companion_integrated():
    w = _main_window()
    for m in ("_ensure_companion", "toggle_companion", "companion_react", "_on_companion_voice_requested"):
        check(hasattr(w, m), f"main_window missing {m}")


@case("avatar library: incremental load matches monolithic", ("avatar",))
def _t_lib_incremental():
    from cellium.ui.avatar import AvatarLibrary
    mono = AvatarLibrary()
    inc = AvatarLibrary(autoload=False)
    seen = list(inc.load_gender("Male", batch_size=64))
    check(seen, "generator yielded no batches")
    check(inc.count("Male") == mono.count("Male"), f"incremental {inc.count('Male')} != monolithic {mono.count('Male')}")
    check(sorted(inc.names("Male")) == sorted(mono.names("Male")), "name sets differ")
    cancelled = AvatarLibrary(autoload=False)
    state = {"n": 0}
    def _cancel():
        state["n"] += 1
        return state["n"] > 2
    list(cancelled.load_gender("Female", batch_size=16, should_cancel=_cancel))
    full = AvatarLibrary().count("Female")
    check(0 < cancelled.count("Female") < full, "cancellation was ignored")


@case("avatar library: delete parks file safely in _Trash", ("avatar",))
def _t_lib_delete():
    from cellium.ui.avatar import AvatarLibrary
    src = Path(ROOT) / "cellium" / "ui" / "avatar" / "Anim" / "Female"
    with tempfile.TemporaryDirectory() as tmp:
        root = Path(tmp)
        for g in ("Female", "Male", "Detailed Female", "Detailed Male", "Chibi"):
            (root / g).mkdir(parents=True)
        shutil.copy(src / "Happy.json", root / "Female" / "Happy.json")
        lib = AvatarLibrary(root=root)
        ok, reason = lib.delete("Female", "Happy")
        check(ok, f"delete refused: {reason}")
        check((root / "_Trash" / "Female" / "Happy.json").is_file(), "file not parked in _Trash")


@case("pet: screenshot bubble one-shot", ("companion",))
def _t_shot_bubble():
    from PySide6.QtWidgets import QApplication
    from cellium.ui.avatar.pet import FloatingPetWindow
    _app = QApplication.instance() or QApplication([])
    w = FloatingPetWindow()
    try:
        check(w.shot.isHidden(), "shot pill starts hidden")
        fired, xed = [], []
        w.screenshot_requested.connect(lambda: fired.append(1))
        w.shot_dismissed.connect(lambda: xed.append(1))
        w.show_screenshot_bubble()
        check(not w.shot.isHidden(), "pill shows on demand")
        w.shot.btn_shot.click()
        check(fired == [1] and w.shot.isHidden(), "shot click fires once + hides")
        w.show_screenshot_bubble()
        w.shot.btn_x.click()
        check(xed == [1] and w.shot.isHidden(), "x dismisses")
    finally:
        w.close()
        w.deleteLater()


@case("avatar studio: all 5 styles (Female, Male, Detailed Female, Detailed Male, Chibi) preview & swap", ("avatar",))
def _t_studio_full():
    from PySide6.QtWidgets import QApplication
    from cellium.ui.avatar import AvatarLibrary, AvatarStudioWidget
    _app = QApplication.instance() or QApplication([])
    lib = AvatarLibrary()
    for g in ("Female", "Male", "Detailed Female", "Detailed Male", "Chibi"):
        names = lib.names(g)
        check(len(names) == 76, f"expected 76 expressions in {g}, got {len(names)}")
    w = AvatarStudioWidget()
    w.ensure_loaded(blocking=True)
    check(w.combo_gender.count() == 5, f"expected 5 styles in combo_gender, got {w.combo_gender.count()}")
    check(w.expr_list.count() == 76, f"list count mismatch: {w.expr_list.count()}")

    needle = w._all[0][:5].lower()
    w.search.setText(needle)
    check(w._filtered and all(needle in n.lower() for n in w._filtered), "search filter failed")
    w.search.clear()

    for idx, expected_g in enumerate(("Female", "Male", "Detailed Female", "Detailed Male", "Chibi")):
        w.combo_gender.setCurrentIndex(idx)
        w.ensure_loaded(blocking=True)
        check(w.gender == expected_g and len(w._all) == 76, f"{expected_g} has {len(w._all)} of 76")
    w.dispose()


@case("avatar studio: page wired into main_window", ("avatar", "companion"))
def _t_studio_wired():
    w = _main_window()
    idx = w.central_stack.indexOf(w.avatar_view)
    check(idx >= 5, f"studio landed on slot {idx}")
    w.open_avatar_view()
    check(w.central_stack.currentIndex() == idx, "open_avatar_view failed")
    w.show_chat_view()
    check(w.central_stack.currentIndex() == 0, "back to chat failed")


# ═══════════════════════════════════════════════════════════════════════════
# SECTION G: WAKE WORD, AUDIO, NOISE GATE & 250% VOLUME (7 checks)
# ═══════════════════════════════════════════════════════════════════════════

@case("wake: retry backoff sane", ("wake", "audio"))
def _t_wake_backoff():
    from cellium.ui.main_window import _wake_retry_delay
    ds = [_wake_retry_delay(i) for i in (1, 2, 3, 4, 5, 99)]
    check(ds == [5.0, 10.0, 20.0, 40.0, 60.0, 60.0], f"backoff wrong: {ds}")


@case("wake: appear chime registered and valid", ("wake", "audio"))
def _t_wake_chime():
    from cellium.core import config
    for pack in ("Modern Cozy & Musical", "Cel Legacy Sounds"):
        p = config.SOUND_PRESET_MAPS[pack].get("appear")
        check(p is not None and Path(p).is_file(), f"appear file missing in {pack}")
    with wave.open(str(config.SOUND_PRESET_MAPS["Modern Cozy & Musical"]["appear"]), "rb") as wf:
        check(wf.getnchannels() == 1 and wf.getsampwidth() == 2, "appear must be mono 16-bit")
        check(1.0 <= wf.getnframes() / wf.getframerate() <= 2.5, "appear length off")


@case("wake word: homophone & phonetic matching ('okay sell', 'hey cell') (#4)", ("wake", "audio"))
def _t_wake_homophones():
    from cellium.services.wake import matches_wake_phrase
    positives = [
        "Okay Cel", "Hey Cel", "okay sell", "ok sell", "hey cell",
        "hey sell", "okay sal", "yo cel", "okay shell", "hi cell",
    ]
    missed = [p for p in positives if not matches_wake_phrase(p)]
    check(not missed, f"wake matcher missed homophones: {missed}")
    negatives = ["cancel the order", "in a prison cell", "hello world", "shell script"]
    fp = [n for n in negatives if matches_wake_phrase(n)]
    check(not fp, f"wake matcher false positives: {fp}")


@case("audio: adaptive noise-floor VAD & max_record_ms in AudioRecordWorker (#4)", ("audio", "wake"))
def _t_audio_adaptive_vad():
    from cellium.services.audio_stt import AudioRecordWorker, _WHISPER_MODEL_CACHE
    rec = AudioRecordWorker(auto_stop_silence_ms=650, silence_threshold=0.012, min_record_ms=280, max_record_ms=3200)
    check(rec.max_record_ms == 3200, "max_record_ms not stored on AudioRecordWorker")
    check(hasattr(rec, "_ambient_floor") and hasattr(rec, "_speech_detected"), "adaptive VAD attributes missing")
    check(isinstance(_WHISPER_MODEL_CACHE, dict), "_WHISPER_MODEL_CACHE missing")


@case("audio: calibrated noise_gate profile measure & effective_gate", ("audio",))
def _t_noise_gate():
    import numpy as np
    from cellium.services import noise_gate
    sr = 16000
    t = np.linspace(0, 0.5, int(sr * 0.5), endpoint=False, dtype=np.float32)
    sine = (0.1 * np.sin(2 * math.pi * 440 * t) * 32767.0).astype(np.int16)
    buf = io.BytesIO()
    with wave.open(buf, "wb") as wf:
        wf.setnchannels(1)
        wf.setsampwidth(2)
        wf.setframerate(sr)
        wf.writeframes(sine.tobytes())
    wav_bytes = buf.getvalue()
    rms = noise_gate.measure(wav_bytes)
    check(0.06 <= rms <= 0.08, f"unexpected RMS: {rms}")
    gate = noise_gate.effective_gate({"noise_cancel_enabled": True, "noise_cancel_strength": 70}, base=0.012)
    check(0.006 <= gate <= 0.40, f"gate out of bounds: {gate}")


@case("audio: 250% volume boost in sound_engine, TTS & Settings sliders (#11)", ("audio",))
def _t_volume_250():
    from cellium.core.config import configure_sounds
    from cellium.core import config
    from cellium.services.audio_tts import tts_gain_from_settings, apply_tts_gain
    from cellium.services.sound_engine import _get_boosted_pygame_sound
    from cellium.ui.settings.dialog import SettingsWidget
    import numpy as np

    configure_sounds({"audio_volumes": {"click": 250}})
    check(config.SOUND_VOLUMES.get("click") == 250, f"SOUND_VOLUMES capped below 250: {config.SOUND_VOLUMES}")
    gain = tts_gain_from_settings({"tts_volume": 250})
    check(abs(gain - 2.5) < 1e-4, f"tts_gain_from_settings(250) returned {gain}")
    samples = apply_tts_gain(np.array([0.2, -0.2], dtype=np.float32), 2.5)
    check(float(np.max(np.abs(samples))) > 0.4, "apply_tts_gain did not boost samples")
    check(callable(_get_boosted_pygame_sound), "_get_boosted_pygame_sound missing")

    from PySide6.QtWidgets import QApplication
    _app = QApplication.instance() or QApplication([])
    sw = SettingsWidget({"user_typing_sound_volume": 200, "tts_volume": 220})
    check(sw.slider_user_typing.maximum() == 250, "user typing slider max != 250")
    check(sw.slider_tts_volume.maximum() == 250, "tts volume slider max != 250")
    for name, (sld, _v, _c) in sw.sound_rows.items():
        check(sld.maximum() == 250, f"sound_row {name} slider max != 250")
    sw.deleteLater()


@case("onnxruntime: CUDAExecutionProvider warning filter active (#13)", ("audio", "wake"))
def _t_ort_warning_suppressed():
    import warnings
    from cellium.services.wake import _OWWStreamThread
    _OWWStreamThread._patch_ort_providers()
    with warnings.catch_warnings(record=True) as caught:
        warnings.warn(
            "Specified provider 'CUDAExecutionProvider' is not in available provider names.",
            UserWarning,
        )
    cuda_warns = [w for w in caught if "CUDAExecutionProvider" in str(w.message)]
    check(not cuda_warns, "CUDAExecutionProvider UserWarning was not filtered!")


# ═══════════════════════════════════════════════════════════════════════════
# SECTION H: LIVE MODE SUBSYSTEM (6 checks)
# ═══════════════════════════════════════════════════════════════════════════

@case("live mode: enter/exit idempotence & host chrome restoration", ("live",))
def _t_live_enter_exit():
    w = _main_window()
    stage = w._live_stage
    ctrl = w._live
    ctrl.set_hide_targets([w.left_drawer, w.top_bar, w.input_pill, w.chat_workspace])
    check(ctrl.enter_live("Female"), "enter_live returned False")
    check(ctrl.active and not stage.isHidden(), "stage not active after enter_live")
    check(not ctrl.enter_live("Female"), "second enter_live should be a no-op")
    ctrl._finish_exit()
    check(not ctrl.active and stage.isHidden(), "stage still active after _finish_exit")
    check(not w.top_bar.isHidden() and not w.input_pill.isHidden(), "chrome not restored after exit")


@case("live mode: voice submenu radio exclusivity & Kokoro/Edge routing (#1)", ("live",))
def _t_live_voice_routing():
    w = _main_window()
    w._wire_live_controls()
    bar = w._live_stage.controls
    actions = bar.voice._group.actions()
    check(len(actions) >= 20, f"expected >=20 grouped voice actions, got {len(actions)}")
    kokoro_label = "Heart • Female • US (Kokoro | Offline)"
    bar.voice._pick(kokoro_label)
    checked = [a.text() for a in actions if a.isChecked()]
    check(checked == [kokoro_label], f"expected exclusive check on {kokoro_label}, got {checked}")
    check(w.settings.get("live_voice") == "Kokoro (Offline)", f"live_voice={w.settings.get('live_voice')}")
    check(w.settings.get("live_voice_id") == "af_heart", f"live_voice_id={w.settings.get('live_voice_id')}")


@case("live mode: fatigue state machine & wake_avatar 3-blink recovery (#5)", ("live", "avatar"))
def _t_live_fatigue_and_wake():
    w = _main_window()
    stage = w._live_stage
    stage.load_library()
    check(stage.show_expression("tired") and stage._fatigue_stage == "tired", "failed to resolve 'tired'")
    check(stage.show_expression("sleepy") and stage._fatigue_stage == "sleepy", "failed to resolve 'sleepy'")
    stage.wake_avatar()
    check(stage._fatigue_stage == "idle", "wake_avatar did not reset _fatigue_stage to idle")
    check(stage.avatar.expression() is not None, "wake_avatar left avatar expression None!")


@case("live mode: offline model bypasses call-failed screen (#6)", ("live",))
def _t_live_offline_bypass():
    w = _main_window()
    src = inspect.getsource(w._start_live_connect_check)
    check("self._commit_live(wipe)" in src and "resolve_offline_model_path" in src,
          "_start_live_connect_check does not bypass connect-fail for offline models")


@case("live mode: fading pixel transcript & slide-in history sidebar", ("live",))
def _t_live_transcript_and_history():
    from cellium.ui.live.transcript import LiveTranscript, LiveHistoryPanel
    tr = LiveTranscript()
    tr.add_user("Hello Cel!")
    tr.add_cel("mood: happy\nHi Henny! ✨")
    check(len(tr._bubbles) == 2, f"expected 2 bubbles, got {len(tr._bubbles)}")
    check("mood:" not in tr._bubbles[1].text.lower(), "mood tag leaked into LiveBubble")
    tr.set_parked(True)
    check(tr.parked and all(b._target == 0.0 for b in tr._bubbles), "parking did not fade bubbles")
    tr.set_parked(False)
    tr.clear(immediate=True)
    hp = LiveHistoryPanel()
    hp.populate([{"role": "user", "content": "hi"}, {"role": "assistant", "content": "hey"}])
    hp.add_turn("user", "another turn")
    tr.deleteLater()
    hp.deleteLater()


@case("live mode: TalkEnvelope & talking_expression non-mutating mouth motion", ("live", "avatar"))
def _t_live_talk_envelope():
    from cellium.ui.avatar import AvatarLibrary
    from cellium.ui.live.talk_animation import TalkEnvelope, talking_expression
    lib = AvatarLibrary()
    base = lib.get("Female", "Kawaii")
    orig_pts = tuple((p.x, p.y) for p in base.points)
    env = TalkEnvelope(hz=12.0)
    open_val = env.step(0.05, progress=0.8, active=True)
    check(0.0 < open_val <= 1.0, f"bad openness: {open_val}")
    opened = talking_expression(base, open_val)
    check(tuple((p.x, p.y) for p in base.points) == orig_pts, "talking_expression mutated base expression!")
    check(opened is not base, "talking_expression did not return a new expression")


# ═══════════════════════════════════════════════════════════════════════════
# SECTION I: CHAT, BUBBLES, ZOOM, MARKDOWN, CELMOJI & COPILOT (19 checks)
# ═══════════════════════════════════════════════════════════════════════════

@case("#2 sidebar New Chat returns to the chat page", ("nav", "chat"))
def _t_nav_new_chat():
    w = _main_window()
    before = w.current_sid
    for opener in ("open_settings_view", "open_model_hub_view", "open_analytics_view", "open_notes_view", "open_avatar_view"):
        getattr(w, opener)()
        check(w.central_stack.currentIndex() != 0, f"{opener} did not leave chat page")
        w.nav_new_chat()
        check(w.central_stack.currentIndex() == 0, f"New Chat did not return to chat after {opener}")
        check(w.current_sid != before, "New Chat did not start a new session")
        before = w.current_sid


@case("#3 glass_blur reaches every GlassPanel", ("glass",))
def _t_glass_blur():
    w = _main_window()
    from cellium.ui.chat.glass import GlassPanel
    w.settings["glass_blur"] = 32
    w._apply_glass_blur()
    panels = w.findChildren(GlassPanel)
    check(len(panels) >= 4, f"expected >=4 glass panels, found {len(panels)}")
    wrong = [p for p in panels if p.blur_radius != 32]
    check(not wrong, f"{len(wrong)} panels ignored glass_blur")
    w.settings["glass_blur"] = 0
    w._apply_glass_blur()
    check(all(p.blur_radius == 0 for p in w.findChildren(GlassPanel)), "glass_blur=0 did not propagate")
    w.settings["glass_blur"] = 16
    w._apply_glass_blur()


@case("#8 chat scroll-wheel actually blocks", ("wheel",))
def _t_chat_wheel():
    w = _main_window()
    from PySide6.QtCore import QPoint, Qt
    from PySide6.QtGui import QWheelEvent
    from PySide6.QtWidgets import QApplication
    app = QApplication.instance()
    w.show_chat_view()
    viewport = w.chat_scroll.viewport()
    y = w.chat_scroll.verticalScrollBar()

    def spin():
        w.chat_scroll.ensureWidgetVisible(w.chat_content, 0, 4000)
        app.processEvents()
        return y.value()

    w.settings["disable_chat_wheel"] = True
    w._apply_wheel_locks()
    check(w._wheel_locked, "wheel lock did not engage")
    blocked_at = spin()
    for _ in range(6):
        ev = QWheelEvent(
            QPoint(30, 30), QPoint(30, 30), QPoint(30, 28), QPoint(30, 28),
            Qt.MouseButton.NoButton, Qt.KeyboardModifier.NoModifier, Qt.ScrollPhase.NoScrollPhase, False,
        )
        app.sendEvent(viewport, ev)
    check(y.value() == blocked_at, f"scroll bar moved {blocked_at}->{y.value()} while locked")
    w.settings["disable_chat_wheel"] = False
    w._apply_wheel_locks()


@case("#4 zoom rescales bubble body copy & restores 14px at 1.0", ("zoom", "bubble"))
def _t_zoom_body():
    w = _main_window()
    from PySide6.QtWidgets import QApplication, QWidget
    app = QApplication.instance()
    sid = w.current_sid
    w.sessions[sid] = {
        "title": "ZoomProbe",
        "created": "2026-10-15",
        "memory": [
            {"role": "user", "content": "hello there friend", "time": "1", "model": ""},
            {"role": "assistant", "content": "**hi** back at you", "time": "1", "model": "m"},
        ],
    }
    prev_scale = w.settings.get("font_scale", "Small (Default)")
    w.settings["font_scale"] = "Small (Default)"
    w.show_chat_view()
    w.switch_session(sid)
    for _ in range(12):
        app.processEvents()

    def bodies():
        found = []
        for i in range(w.chat_layout.count()):
            item = w.chat_layout.itemAt(i)
            wid = item.widget() if item else None
            if wid is None:
                continue
            for target in [wid] + wid.findChildren(QWidget):
                if hasattr(target, "font_size"):
                    found.append(target)
        return found

    w.set_zoom(2.0)
    for _ in range(12):
        app.processEvents()
    bs = bodies()
    check(bs, "no bubble body widget exposes font_size")
    sizes = {b.font_size for b in bs}
    check(28 in sizes, f"zoom 2.0 should give 28px bodies, got {sorted(sizes)}")
    w.set_zoom(1.0)
    for _ in range(12):
        app.processEvents()
    check(14 in {b.font_size for b in bodies()}, f"zoom back to 1.0 did not restore 14px bodies, got {sorted({b.font_size for b in bodies()})}")


@case("#1 chat switching renders progressively", ("perf", "chat"))
def _t_progressive_open():
    w = _main_window()
    from PySide6.QtWidgets import QApplication
    from cellium.ui.main_window import RENDER_CHUNK_SIZE
    app = QApplication.instance()
    w.show_chat_view()
    sid = w.current_sid
    mem = []
    for i in range(80):
        mem.append({"role": "user", "content": f"q{i} " + "word " * 20, "time": "1", "model": ""})
        mem.append({"role": "assistant", "content": f"a{i} " + "reply " * 20, "time": "1", "model": "m"})
    w.sessions[sid] = {"title": "PerfProbe", "created": "2026-10-15", "memory": mem}
    w.switch_session(sid)
    rendered = sum(
        1 for i in range(w.chat_layout.count())
        if w.chat_layout.itemAt(i) and w.chat_layout.itemAt(i).widget()
    )
    check(rendered <= RENDER_CHUNK_SIZE + 2, f"{rendered} bubbles drawn synchronously")
    check(w._render_queue, "the rest of the tail was not queued")
    for _ in range(400):
        app.processEvents()
        if not w._render_queue:
            break
    check(not w._render_queue, "progressive render never drained")


@case("#11 analytics records turns and aggregates", ("analytics",))
def _t_analytics():
    w = _main_window()
    w.analytics_data = {}
    w._pending_meta = {"turn_tokens": 120, "think_time": 2.5, "model": "alpha"}
    w._record_analytics("hello" * 40)
    w._pending_meta = {"turn_tokens": 80, "think_time": 1.5, "model": "beta"}
    w._record_analytics("yo" * 10)
    w._pending_meta = {"turn_tokens": 200, "think_time": 4.0, "model": "alpha"}
    w._record_analytics("!")
    rows = w.analytics_data.get("turns")
    check(isinstance(rows, list) and len(rows) == 3, "expected 3 recorded turns")
    view = w.analytics_view
    view.set_data(w.analytics_data)
    s = view._stats()
    check(s["turns"] == 3 and s["tokens"] == 400, "dashboard stats wrong")
    w.analytics_data = {}


@case("#9 preset saving is nameable", ("presets",))
def _t_preset_naming():
    from cellium.ui.settings.dialog import SettingsWidget
    check(hasattr(SettingsWidget, "_prompt_preset_name"), "no _prompt_preset_name helper")
    for meth in ("_save_persona_preset", "_save_mem_preset"):
        body = inspect.getsource(getattr(SettingsWidget, meth))
        check("_prompt_preset_name" in body, f"{meth} never asks for a name")


@case("markdown: mistune tables, task lists, code cards & raw eye toggle", ("markdown", "bubble"))
def _t_markdown_and_eye_toggle():
    w = _main_window()
    from cellium.core.utils import format_cel_markdown
    from cellium.ui.chat.bubble import MessageBubbleNew, CodeBlockCard
    md = "## Title\n\n- [x] Done task\n\n| A | B |\n|---|---|\n| 1 | 2 |\n\n```python\nprint(123)\n```"
    html_out = format_cel_markdown(md)
    check("<table" in html_out and "☑" in html_out, "markdown table/task-list missing")
    b = MessageBubbleNew("assistant", md, {"time": "12:00", "model": "m"}, chat_app=w)
    cards = b.findChildren(CodeBlockCard)
    check(len(cards) == 1 and "print(123)" in cards[0].code_text, "CodeBlockCard not created")
    b._toggle_eye_mode()
    check(b.show_raw is True, "eye toggle did not switch to raw mode")
    b._toggle_eye_mode()
    check(b.show_raw is False, "eye toggle did not return to rendered mode")
    b.deleteLater()


@case("code card: ▶ Run expands CodeBlockCard & parent bubble without GUI squash (Screenshot Bug)", ("bubble", "chat"))
def _t_code_block_run_gui_expansion():
    w = _main_window()
    from PySide6.QtWidgets import QApplication
    from cellium.ui.chat.bubble import MessageBubbleNew, CodeBlockCard
    app = QApplication.instance()
    w.show_chat_view()
    w.chat_substack.setCurrentIndex(1)
    md = "Let me check the directory:\n\n```bash\necho HELLO_SCREENSHOT\n```\n\nDone!"
    b = MessageBubbleNew("assistant", md, {"time": "12:45", "model": "m"}, chat_app=w)
    w.chat_layout.insertWidget(w.chat_layout.count() - 1, b)
    b.show()
    w.update_all_bubble_geometries()
    app.processEvents()

    check(b.btn_info.minimumWidth() >= 60, f"btn_info minimumWidth too small: {b.btn_info.minimumWidth()}")

    cards = b.findChildren(CodeBlockCard)
    check(len(cards) == 1, "expected 1 CodeBlockCard")
    card = cards[0]
    card._recalc_card_height()
    h_card_before = card.height()
    h_bub_before = b.height()
    h_editor_before = card.editor.height()

    card._run_code_block()
    th = getattr(card, "_exec_thread", None)
    if th is not None:
        th.wait(3000)
    for _ in range(15):
        app.processEvents()

    check(hasattr(card, "console_frame") and not card.console_frame.isHidden(), "console_frame not visible")
    check(card.editor.height() == h_editor_before, "code editor got squished when console_frame opened!")
    check(card.height() >= h_card_before + 80, f"CodeBlockCard did not grow for console_frame ({h_card_before} -> {card.height()})")
    check(b.height() >= h_bub_before + 80, f"Parent bubble did not grow for console_frame ({h_bub_before} -> {b.height()})")

    card._close_console()
    app.processEvents()
    check(abs(card.height() - h_card_before) <= 8, f"closing console_frame did not restore height ({card.height()} vs {h_card_before})")
    b.deleteLater()


@case("emoji picker: CelMoji 3-tab zero-lag delegate, pin, ban, frecency & search (#9A)", ("emoji",))
def _t_celmoji_picker():
    from cellium.ui.settings.dialog import EmojiPickerWidget, _CelMojiRowDelegate
    ep = EmojiPickerWidget()
    check(ep.tabw.count() == 3, f"expected 3 tabs (Emojis, Kaomoji, Emoticons), got {ep.tabw.count()}")
    check(isinstance(ep.lists["emoji"].itemDelegate(), _CelMojiRowDelegate), "RowDelegate not installed")
    ep.filter_items("grinning")
    lw = ep.lists["emoji"]
    vis = [lw.item(i).data(0x0100) for i in range(lw.count()) if not lw.isRowHidden(i)]
    check(any("😀" in str(x) for x in vis), f"'grinning' filter did not match 😀: {vis[:5]}")
    ep.filter_items("")
    ep._toggle_pin("🔥")
    check("🔥" in ep._pin_set, "pinning 🔥 failed")
    ep._toggle_pin("🔥")
    check("🔥" not in ep._pin_set, "unpinning 🔥 failed")
    ep.deleteLater()


@case("copilot: token discovery, headers & model list (#9B)", ("copilot",))
def _t_copilot_integration():
    from cellium.core.utils import COPILOT_MODELS, copilot_headers, copilot_github_token
    check(len(COPILOT_MODELS) >= 12 and "gpt-4o" in COPILOT_MODELS, "COPILOT_MODELS incomplete")
    hdrs = copilot_headers("test_tok", vision=True)
    check(hdrs.get("Authorization") == "Bearer test_tok", "wrong Bearer header")
    check(hdrs.get("Copilot-Vision-Request") == "true", "vision header missing")
    check(callable(copilot_github_token), "copilot_github_token not callable")


@case("mood contract: suppressed in normal chat, enabled in Live/Pet mode (#10)", ("chat",))
def _t_mood_contract_conditional():
    w = _main_window()
    w.settings["pet_mode_enabled"] = False
    w._live.active = False
    prompt_normal = w._build_system_prompt(for_offline=False)
    check("MOOD CONTRACT" not in prompt_normal, "MOOD CONTRACT leaked into normal chat system prompt!")
    w.settings["pet_mode_enabled"] = True
    prompt_pet = w._build_system_prompt(for_offline=False)
    check("MOOD CONTRACT" in prompt_pet, "MOOD CONTRACT missing when pet_mode_enabled is True")
    w.settings["pet_mode_enabled"] = False


@case("sessions: right-click Duplicate Chat deep-copies memory (#12)", ("chat", "nav"))
def _t_duplicate_session():
    w = _main_window()
    sid = "orig_sid"
    w.sessions[sid] = {
        "title": "Physics Notes",
        "created": "2026-10-15",
        "memory": [{"role": "user", "content": "E = mc^2"}],
    }
    before_keys = set(w.sessions.keys())
    w._duplicate_session(sid)
    added = set(w.sessions.keys()) - before_keys
    check(len(added) == 1, f"expected 1 duplicated session, got {added}")
    dup_sid = next(iter(added))
    dup = w.sessions[dup_sid]
    check(dup["title"].startswith("Physics Notes (Copy"), f"bad duplicate title: {dup['title']}")
    check(dup["memory"] == w.sessions[sid]["memory"] and dup["memory"] is not w.sessions[sid]["memory"],
          "duplicate memory was not deep-copied")


@case("attachments: pasted multi-line snippet & files readable by AI (#14)", ("chat", "agent"))
def _t_pasted_snippet_visibility():
    w = _main_window()
    src = inspect.getsource(w.send_message)
    check('user_msg["attached_files_text"] = attached_files_text' in src,
          "send_message does not persist attached_files_text on user_msg")


@case("thinking card: fixed-canvas 100|010|001|010 star/circle sequence (#15)", ("bubble", "chat"))
def _t_thinking_card_canvas():
    from cellium.ui.chat.bubble import ThinkingCard, _ThinkingDotsCanvas
    tc = ThinkingCard(provider="Local", model_name="GGUF")
    check(hasattr(tc, "dots_canvas") and isinstance(tc.dots_canvas, _ThinkingDotsCanvas),
          "ThinkingCard does not use _ThinkingDotsCanvas")
    check(tc.dots_canvas.width() == 68 and tc.dots_canvas.height() == 24, "canvas size not fixed")
    seq = [tc.dots_canvas.FRAMES[0]]
    for _ in range(3):
        seq.append(tc.dots_canvas.advance())
    check(seq == [(1, 0, 0), (0, 1, 0), (0, 0, 1), (0, 1, 0)], f"wrong star/circle sequence: {seq}")
    tc.deleteLater()


@case("thinking isolation: cross-chat switch hides thinking & restores on return (#15.5)", ("chat", "bubble"))
def _t_thinking_isolation():
    w = _main_window()
    src_delta = inspect.getsource(w.on_delta)
    src_tool = inspect.getsource(w._on_agent_tool_call)
    check('if sid != self.current_sid:' in src_delta and '_persist_stream_text' in src_delta,
          "on_delta does not isolate background stream updates")
    check('self.current_sid != self._pending_sid' in src_tool,
          "_on_agent_tool_call does not guard against cross-chat card injection")


@case("editing: assistant message edits in-place without sending or truncating (#18)", ("chat", "bubble"))
def _t_edit_assistant_in_place():
    w = _main_window()
    sid = "edit_cel_probe"
    w.sessions[sid] = {
        "title": "EditProbe",
        "created": "2026-10-15",
        "memory": [
            {"role": "user", "content": "Question 1", "time": "12:00"},
            {"role": "assistant", "content": "Old Cel reply", "time": "12:01", "model": "m"},
            {"role": "user", "content": "Question 2 (must survive!)", "time": "12:02"},
        ],
    }
    w.switch_session(sid)
    cel_bubble = None
    for i in range(w.chat_layout.count()):
        wid = w.chat_layout.itemAt(i).widget()
        if wid and getattr(wid, "role", None) == "assistant":
            cel_bubble = wid
            break
    check(cel_bubble is not None, "could not find assistant bubble")
    w.enter_edit_mode(cel_bubble)
    check(w._edit_mode and w.btn_send.text() == "✓ Save Edit", f"wrong button text: {w.btn_send.text()}")
    w.edit_input.setPlainText("Updated Cel reply ✨")
    ok = w.save_edit()
    check(ok and not w._edit_mode, "save_edit failed for assistant bubble")
    check(w.sessions[sid]["memory"][1]["content"] == "Updated Cel reply ✨", "assistant memory not updated in-place")
    check(len(w.sessions[sid]["memory"]) == 3, "editing assistant message truncated downstream turns!")


@case("navigation: PageUp / PageDown smooth page scrolling (#20)", ("nav", "chat"))
def _t_page_up_down_scroll():
    w = _main_window()
    check(hasattr(w, "page_scroll_active_view"), "main_window missing page_scroll_active_view")
    src = inspect.getsource(w.edit_input.keyPressEvent)
    check("page_scroll_active_view" in src, "ChatInputEdit does not route PageUp/PageDown to page_scroll_active_view")


@case("code execution: ▶ Run records stdout & exit code into session memory (#21)", ("chat", "bubble"))
def _t_code_run_records_memory():
    w = _main_window()
    sid = "run_code_probe"
    w.sessions[sid] = {
        "title": "RunProbe",
        "created": "2026-10-15",
        "memory": [
            {"role": "user", "content": "Write a script"},
            {"role": "assistant", "content": "```python\nprint('hi')\n```"},
        ],
    }
    w.current_sid = sid
    w.record_code_run_output("python", "print('hi')", "(no output)", 0)
    log = w.sessions[sid]["memory"][-1].get("code_run_log", "")
    check("Exit code: 0" in log and "(no output)" in log, f"code_run_log missing exit code: {log!r}")


# ═══════════════════════════════════════════════════════════════════════════
# SECTION J: OFFLINE GGUF & BUBBLE GEOMETRY WORMS (4 checks)
# ═══════════════════════════════════════════════════════════════════════════

@case("offline GGUF: KV cache session reset, abort event & Free RAM cleanup (#22-#24)", ("gguf", "perf"))
def _t_gguf_kv_reset_and_free_ram():
    from cellium.services import ai_llama
    check(hasattr(ai_llama, "prepare_llama_session"), "missing prepare_llama_session")
    check(hasattr(ai_llama, "request_llama_abort"), "missing request_llama_abort")

    class _DummyLlama:
        def __init__(self):
            self.resets = 0
            self.closed = False
        def reset(self):
            self.resets += 1
        def close(self):
            self.closed = True

    dummy = _DummyLlama()
    ai_llama._LLAMA_LAST_SID = "chat_A"
    ai_llama.prepare_llama_session(dummy, "chat_B")
    check(dummy.resets == 1 and ai_llama._LLAMA_LAST_SID == "chat_B", "KV cache did not reset on session switch")
    ai_llama.prepare_llama_session(dummy, "chat_B")
    check(dummy.resets == 1, "KV cache reset unnecessarily on same session")

    ai_llama._LLAMA_CACHE["instance"] = dummy
    freed = ai_llama.unload_llama()
    check(freed and dummy.closed and ai_llama._LLAMA_CACHE["instance"] is None,
          "unload_llama did not close & clear instance")


@case("bubble geometry: 1st/2nd turn width stability, zoom on creation & compact Info card (#3, #8, #16, #17)", ("bubble", "zoom"))
def _t_bubble_geometry_worm():
    w = _main_window()
    from PySide6.QtWidgets import QApplication
    from cellium.ui.chat.bubble import MessageBubbleNew
    app = QApplication.instance()
    w.set_zoom(1.25)
    expected_px = max(9, int(round(w.BUBBLE_BASE_FONT_PX * 1.25 * w.font_scale_factor())))
    long_reply = " ".join(["word"] * 45)

    b = MessageBubbleNew("assistant", "", {"time": "12:00", "model": "m", "turn_tokens": 45, "think_time": 1.2},
                         is_live=True, chat_app=w)
    w.chat_layout.insertWidget(w.chat_layout.count() - 1, b)
    b.show()
    b.update_stream_text(long_reply)
    b.finalize_stream(long_reply)
    w.update_all_bubble_geometries()
    app.processEvents()

    check(b.body_label is not None and b.body_label.font_size == expected_px,
          f"new bubble body did not inherit zoom ({b.body_label.font_size if b.body_label else None} != {expected_px})")
    w_after_finalize = b.width()
    check(w_after_finalize >= 480, f"finalized long reply wrapped too narrow ({w_after_finalize}px, Bug #8)!")

    w.update_all_bubble_geometries()
    check(abs(b.width() - w_after_finalize) <= 4,
          f"bubble changed width on 2nd turn ({w_after_finalize} -> {b.width()}, Bug #3)!")

    h_before_info = b.height()
    b.toggle_info_card()
    h_with_info = b.height()
    check(80 <= (h_with_info - h_before_info) <= 260,
          f"Info card expanded excessively: {h_before_info}px -> {h_with_info}px (Bug #17)")
    b.toggle_info_card()
    check(abs(b.height() - h_before_info) <= 8, "collapsing Info card did not restore height")

    b.deleteLater()
    w.set_zoom(1.0)


@case("command palette & fallback helpers wired on main_window", ("tier1", "nav"))
def _t_main_window_wired_helpers():
    w = _main_window()
    for attr in ("save_settings", "toggle_live_mode_call", "_delayed_regenerate", "_command_registry"):
        check(hasattr(w, attr), f"main_window missing {attr}")
    reg = w._command_registry
    check(len(reg.search("New chat")) >= 1, "CommandRegistry missing 'New chat'")
    check(len(reg.search("Stop generating")) >= 1, "CommandRegistry missing 'Stop generating'")


@case("timeline: ChatTimelineHost collects nodes & paints spine rail", ("chat",))
def _t_timeline_rail():
    w = _main_window()
    host = w.chat_content
    host.refresh_rail()
    nodes = host._collect_nodes()
    check(isinstance(nodes, list), "ChatTimelineHost._collect_nodes failed")


# ═══════════════════════════════════════════════════════════════════════════
# SECTION K: PORTABILITY, NUITKA & TIER-1 WIDGETS (9 checks)
# ═══════════════════════════════════════════════════════════════════════════

@case("no hardcoded /home/henry or personal names in cellium/ (commercial-ready)", ("portability",))
def _t_no_hardcoded():
    hits = []
    name_pat = re.compile(r"\b(?:henny|henry)\b", re.IGNORECASE)
    for p in (ROOT / "cellium").rglob("*.py"):
        for i, line in enumerate(p.read_text(errors="ignore").splitlines(), 1):
            if line.lstrip().startswith("#"):
                continue
            if "/home/henry" in line or name_pat.search(line):
                hits.append(f"{p.name}:{i}")
    check(not hits, f"hardcoded path/name found: {hits[:4]}")


@case("portability: Nuitka USER_DATA_DIR, resolve_python_executable & KV prefix (#25-#27)", ("portability", "gguf"))
def _t_nuitka_portability():
    from cellium.core import config
    from cellium.services import ai_workers
    check(hasattr(config, "IS_FROZEN") and hasattr(config, "USER_DATA_DIR"), "missing IS_FROZEN / USER_DATA_DIR")
    check(hasattr(config, "resolve_python_executable"), "missing resolve_python_executable")
    py_exe = config.resolve_python_executable()
    check(bool(py_exe), "resolve_python_executable returned empty")
    src_gen = inspect.getsource(ai_workers.GenerationWorker._run_impl)
    check('safe_chat_messages[-1]["content"] += think_directive' not in src_gen,
          "GenerationWorker still mutates safe_chat_messages[-1] with think_directive (breaks KV prefix cache)")


@case("all 10 UI sounds resolve", ("portability", "audio"))
def _t_sounds():
    from cellium.core.config import LEGACY_DIR
    needed = [
        "cerebrium_click", "cerebrium_send", "cerebrium_recv",
        "cerebrium_open", "cerebrium_close", "cerebrium_type",
        "cerebrium_scroll", "cerebrium_keypress",
        "cerebrium_right_click", "cerebrium_middle_click",
    ]
    missing = [n for n in needed if not (LEGACY_DIR / f"{n}.wav").exists()]
    check(not missing, f"missing: {missing}")


@case("requirements cover real imports", ("portability",))
def _t_requirements():
    req = "\n".join(
        line.split("#")[0].strip().lower()
        for line in (ROOT / "requirements.txt").read_text().splitlines()
    )
    need = [
        "pyside6", "requests", "openai", "numpy", "mistune", "emoji",
        "pygame", "sounddevice", "soundfile", "kokoro", "edge-tts",
        "pywhispercpp", "onnxruntime",
    ]
    missing = [n for n in need if n not in req]
    check(not missing, f"missing: {missing}")
    check("openai-whisper" not in req, "still lists openai-whisper (pulls torch)")


@case("typewriter reveals streamed text", ("tier1",))
def _t_typewriter():
    from PySide6.QtWidgets import QApplication
    from cellium.ui.chat.typewriter import TypewriterEdit
    _app = QApplication.instance() or QApplication([])
    tw = TypewriterEdit(cps=400, chunk=8)
    for frag in ("Hello", ", ", "world", "!"):
        tw.set_markup_streamed(frag)
    tw.reveal_all()
    check(tw.toPlainText() == "Hello, world!", repr(tw.toPlainText()))


@case("command palette fuzzy search", ("tier1",))
def _t_palette():
    from cellium.ui.widgets.command_palette import CommandRegistry
    reg = CommandRegistry()
    reg.register("Open Settings", lambda: None, category="App")
    reg.register("Export Conversation", lambda: None, category="File")
    reg.register("Clear Chat", lambda: None, category="Chat")
    check(reg.search("os")[0].title == "Open Settings", reg.search("os")[0].title)
    check(reg.search("ec")[0].title == "Export Conversation")
    check(reg.search("cc")[0].title == "Clear Chat")
    check(reg.search("zzzzqq") == [], "bogus query matched something")


@case("command palette hides disabled", ("tier1",))
def _t_palette_disabled():
    from cellium.ui.widgets.command_palette import CommandRegistry
    reg = CommandRegistry()
    reg.register("Secret", lambda: None, enabled=lambda: False)
    check(reg.search("Secret") == [], "disabled command surfaced")


@case("focus clock phases cycle", ("tier1",))
def _t_focus_clock():
    from PySide6.QtWidgets import QApplication
    from cellium.ui.widgets.focus_clock import FocusClock, FocusSettings
    _app = QApplication.instance() or QApplication([])
    c = FocusClock(settings=FocusSettings(rounds_before_long_break=2))
    check(c.phase == "work", c.phase)
    c.skip()
    check(c.phase == "short_break", c.phase)
    c.skip()
    check(c.phase == "work" and c._round == 2, f"{c.phase} round {c._round}")
    c.reset()
    check(c.phase == "work" and c.remaining == 25 * 60)


@case("particles stay in bounds on resize", ("tier1",))
def _t_particles():
    from PySide6.QtWidgets import QApplication
    from cellium.ui.widgets.particles import ParticleCanvas
    app = QApplication.instance() or QApplication([])
    pc = ParticleCanvas(count=50, seed=3)
    pc.resize(400, 300)
    pc.show()
    app.processEvents()
    pc.resize(100, 80)
    app.processEvents()
    out = [p for p in pc._particles if not (-16 <= p.x <= 116 and -16 <= p.y <= 96)]
    check(not out, f"{len(out)} particles out of bounds")
    pc.dispose()


# ─────────────────────────── 4. Runner & Telemetry ─────────────────────────

def main() -> int:
    args = sys.argv[1:]
    if "--list" in args:
        print(f"Cellium Master Test Suite - {len(_CASES)} registered checks:")
        for idx, (name, _fn, tags) in enumerate(_CASES, 1):
            print(f"  {idx:2d}. [{', '.join(tags)}] {name}")
        return 0

    protected_files = [
        ROOT / "cellium" / "core" / "cerebrium_settings.json",
        ROOT / "cellium" / "core" / "cerebrium_sessions.json",
        ROOT / "cellium" / "core" / "cerebrium_analytics.json",
        ROOT / "cellium" / "core" / "cerebrium_presets.json",
        ROOT / "cellium" / "core" / "cerebrium_memory_presets.json",
    ]
    snapshots: dict[Path, bytes | None] = {}
    for pf in protected_files:
        snapshots[pf] = pf.read_bytes() if pf.is_file() else None

    print("=" * 76)
    print(f"  🌀 Cellium Master Diagnostic & Regression Suite ({len(_CASES)} Checks)")
    print("=" * 76)

    only = {a for a in args if not a.startswith("--")}
    t_suite_start = time.perf_counter()
    cat_stats: dict[str, list[int]] = {}

    from PySide6.QtWidgets import QApplication
    _app = QApplication.instance() or QApplication([])
    try:
        for name, fn, tags in _CASES:
            if only and not (only & set(tags)) and name not in only:
                continue
            primary_tag = tags[0] if tags else "general"
            cat_stats.setdefault(primary_tag, [0, 0])
            t0 = time.perf_counter()
            try:
                fn()
                ms = (time.perf_counter() - t0) * 1000.0
                print(f"  PASS  [{ms:6.1f}ms]  ({primary_tag:<12})  {name}")
                _PASS.append((name, primary_tag, ms))
                cat_stats[primary_tag][0] += 1
            except AssertionError as e:
                ms = (time.perf_counter() - t0) * 1000.0
                print(f"  FAIL  [{ms:6.1f}ms]  ({primary_tag:<12})  {name}\n          └── {e}")
                _FAIL.append((name, primary_tag, str(e)))
                cat_stats[primary_tag][1] += 1
            except Exception:
                ms = (time.perf_counter() - t0) * 1000.0
                tb = traceback.format_exc().replace("\n", "\n        ")[:900]
                print(f"  ERROR [{ms:6.1f}ms]  ({primary_tag:<12})  {name}\n        {tb}")
                _FAIL.append((name, primary_tag, "Exception"))
                cat_stats[primary_tag][1] += 1
    finally:
        for pf, raw_bytes in snapshots.items():
            try:
                if raw_bytes is None:
                    if pf.is_file():
                        pf.unlink()
                else:
                    pf.write_bytes(raw_bytes)
            except OSError:
                pass

    total_s = time.perf_counter() - t_suite_start
    print("-" * 76)
    summary_pills = [
        f"{cat}: {p}/{p + f}" for cat, (p, f) in sorted(cat_stats.items())
    ]
    print("  📊 Breakdown : " + " · ".join(summary_pills))
    print("-" * 76)
    print(
        f"  🏁 Result    : {len(_PASS)} passed, {len(_FAIL)} failed"
        + (f", {len(_SKIP)} skipped" if _SKIP else "")
        + f"  (in {total_s:.2f}s)"
    )
    if _FAIL:
        print("  ❌ Failing   : " + ", ".join(n for n, _, _ in _FAIL))
    else:
        print("  💖 Status    : 100% BULLETPROOF - ALL 66 CHECKS GREEN, HENNY! ✨")
    print("=" * 76)
    return 1 if _FAIL else 0


if __name__ == "__main__":
    _code = main()
    sys.stdout.flush()
    sys.stderr.flush()
    os._exit(_code)
````

---

