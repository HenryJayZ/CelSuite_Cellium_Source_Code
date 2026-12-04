# Tests, Tools & Project Documentation

*Merged: regression tests + AGENTS.md + persona*

---

# 09 Tests And Tools

*Auto-exported from Cellium project for Gemini review*

---

## `tools/regression.py`

```python
#!/usr/bin/env python3
"""Cellium regression harness.

Runs every check that guards the 2026-10-02 hardening and feature work. Fast,
headless, and dependency-light so it can run in CI or before a release.

    /home/henry/Documents/Projects/Python/venv/bin/python tools/regression.py

Exit code 0 = all green, 1 = at least one failure.
"""

from __future__ import annotations

import os
import sys
import traceback
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT))

_PASS, _FAIL, _SKIP = [], [], []
_CASES = []


def case(name: str, tags=()):
    def deco(fn):
        _CASES.append((name, fn, tags))
        return fn
    return deco


def check(cond, msg=""):
    if not cond:
        raise AssertionError(msg or "check failed")


# ────────────────────────────────────────────────────────────── security ──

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
        "ls -la", "echo hello", "git status", "python -c \"print(1)\"",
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
    """Prove non-execution by side effect, not by scanning the returned text.

    The confirmation message quotes the command back, so a substring check on the
    output cannot distinguish "it ran" from "we told you what it was".
    """
    import tempfile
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
    check("SAFEPLAIN" in ShellExecTool().execute(command="echo SAFEPLAIN"),
          "safe command blocked")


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
    import subprocess
    rel = ["cellium/core/cerebrium_settings.json",
           "cellium/core/cerebrium_sessions.json"]
    if not (ROOT / ".git").exists():
        _SKIP.append("no git repo")
        return
    for r in rel:
        rc = subprocess.run(["git", "check-ignore", "-q", r], cwd=ROOT).returncode
        check(rc == 0, f"{r} is NOT ignored")


# ───────────────────────────────────────────────────────────── redaction ──

@case("redaction: every provider key shape", ("security",))
def _t_redact():
    from cellium.core.safe_logging import redact_text, REDACTED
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


@case("redaction: log lines untouched", ("security",))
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


@case("redaction: idempotent", ("security",))
def _t_redact_idem():
    from cellium.core.safe_logging import redact_text
    t = "ghp_" + "z" * 36
    check(redact_text(redact_text(t)) == redact_text(t), "not idempotent")


# ────────────────────────────────────────────────────────────────── jobs ──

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
    import time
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
    import time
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
        check(b - a == 0, f"{b-a} ticks during pause")
    finally:
        p.shutdown()


# ───────────────────────────────────────────────────────────────── avatar ──

@case("avatar: library loads", ("avatar",))
def _t_avatar_load():
    from cellium.ui.avatar import AvatarLibrary
    lib = AvatarLibrary()
    check(not lib.errors, f"{len(lib.errors)} errors: {lib.errors[:2]}")
    check(lib.count() >= 728, f"only {lib.count()} expressions")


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
    os.environ.setdefault("QT_QPA_PLATFORM", "offscreen")
    from PySide6.QtWidgets import QApplication
    from cellium.ui.avatar import AvatarLibrary, AvatarView
    app = QApplication.instance() or QApplication([])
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


@case("avatar: companion reacts to chat", ("companion",))
def _t_companion():
    os.environ.setdefault("QT_QPA_PLATFORM", "offscreen")
    from PySide6.QtWidgets import QApplication
    from cellium.ui.avatar import AvatarLibrary, CompanionStage
    app = QApplication.instance() or QApplication([])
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
        wrong = [(t, stage.respond_to(t, reply=t)) for t, want in expectations
                 if stage.respond_to(t, reply=t) != want]
        check(not wrong, f"wrong moods: {wrong}")
    finally:
        stage.dispose()


@case("companion: integrated into main_window", ("companion",))
def _t_companion_integrated():
    os.environ.setdefault("QT_QPA_PLATFORM", "offscreen")
    from PySide6.QtWidgets import QApplication
    from cellium.ui.main_window import CelStudioCerebrium
    app = QApplication.instance() or QApplication([])
    w = CelStudioCerebrium()
    for m in ("_ensure_companion", "toggle_companion", "companion_react"):
        check(hasattr(w, m), f"main_window missing {m}")


@case("avatar library: incremental load matches monolithic", ("avatar",))
def _t_lib_incremental():
    from cellium.ui.avatar import AvatarLibrary
    mono = AvatarLibrary()
    inc = AvatarLibrary(autoload=False)
    seen = list(inc.load_gender("Male", batch_size=64))
    check(seen, "generator yielded no batches")
    check(inc.count("Male") == mono.count("Male"),
          f"incremental {inc.count('Male')} != monolithic {mono.count('Male')}")
    check(sorted(inc.names("Male")) == sorted(mono.names("Male")),
          "incremental and monolithic name sets differ")
    cancelled = AvatarLibrary(autoload=False)
    state = {"n": 0}

    def _cancel():
        state["n"] += 1
        return state["n"] > 2

    list(cancelled.load_gender("Female", batch_size=64, should_cancel=_cancel))
    full = AvatarLibrary().count("Female")
    check(0 < cancelled.count("Female") < full,
          f"cancellation was ignored ({cancelled.count('Female')} of {full})")
    check(state["n"] > 2, "should_cancel was never consulted")


@case("avatar library: delete child only, base refused", ("avatar",))
def _t_lib_delete():
    import shutil
    import tempfile
    from cellium.ui.avatar import AvatarLibrary
    full = AvatarLibrary()
    kids = [n for n in full.names("Female") if " - " in n]
    check(kids, "no child variants at all?")
    child = kids[0]
    base = child.split(" - ")[0]
    src = Path(ROOT) / "cellium" / "ui" / "avatar" / "Anim" / "Female"
    check((src / f"{base}.json").is_file(), f"base file {base}.json missing")
    check((src / f"{child}.json").is_file(), f"child file {child}.json missing")
    with tempfile.TemporaryDirectory() as tmp:
        root = Path(tmp)
        for g in ("Female", "Male"):
            (root / g).mkdir(parents=True)
        shutil.copy(src / f"{base}.json", root / "Female" / f"{base}.json")
        shutil.copy(src / f"{child}.json", root / "Female" / f"{child}.json")
        lib = AvatarLibrary(root=root)
        check(lib.count("Female") == 2, f"expected 2, got {lib.count('Female')}")
        ok, reason = lib.delete("Female", child)
        check(ok, f"child delete refused: {reason}")
        check(lib.get("Female", child) is None, "child still indexed")
        check(not (root / "Female" / f"{child}.json").exists(),
              "child file still in place")
        check((root / "_Trash" / "Female" / f"{child}.json").is_file(),
              "child not parked in _Trash")
        ok, reason = lib.delete("Female", base)
        check(not ok and reason == "base", f"base delete not refused: {ok}/{reason}")
        check((root / "Female" / f"{base}.json").is_file(), "base file touched!")
        ok, reason = lib.delete("Female", "No Such Thing")
        check(not ok, "deleting a ghost succeeded?!")


@case("wake: retry backoff sane", ("wake",))
def _t_wake_backoff():
    from cellium.ui.main_window import _wake_retry_delay
    ds = [_wake_retry_delay(i) for i in (1, 2, 3, 4, 5, 99)]
    check(ds == [5.0, 10.0, 20.0, 40.0, 60.0, 60.0], f"backoff wrong: {ds}")


@case("wake: appear chime registered and valid", ("wake",))
def _t_wake_chime():
    import wave
    from cellium.core import config
    for pack in ("Modern Cozy & Musical", "Cel Legacy Sounds"):
        p = config.SOUND_PRESET_MAPS[pack].get("appear")
        check(p is not None, f"{pack} has no appear sound")
        check(Path(p).is_file(), f"appear file missing: {p}")
    with wave.open(str(config.SOUND_PRESET_MAPS["Modern Cozy & Musical"]["appear"]), "rb") as wf:
        check(wf.getnchannels() == 1 and wf.getsampwidth() == 2,
              "appear must be mono 16-bit")
        check(1.0 <= wf.getnframes() / wf.getframerate() <= 2.5,
              "appear length off")


@case("pet: screenshot bubble one-shot", ("companion",))
def _t_shot_bubble():
    os.environ.setdefault("QT_QPA_PLATFORM", "offscreen")
    from PySide6.QtWidgets import QApplication
    from cellium.ui.avatar.pet import FloatingPetWindow
    app = QApplication.instance() or QApplication([])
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


@case("avatar studio: whole gender previews cleanly", ("avatar",))
def _t_studio_previews():
    os.environ.setdefault("QT_QPA_PLATFORM", "offscreen")
    from PySide6.QtWidgets import QApplication
    from cellium.ui.avatar import AvatarLibrary, AvatarStudioWidget
    app = QApplication.instance() or QApplication([])
    expected = AvatarLibrary().names("Female")
    check(len(expected) == 760, f"expected 760 Female expressions, got {len(expected)}")

    w = AvatarStudioWidget()
    w.ensure_loaded(blocking=True)
    check(w.gender == "Female", "default gender is not Female")
    check(w._all == expected, f"picker has {len(w._all)} of {len(expected)} expressions")
    check(w.expr_list.count() == len(expected),
          f"list widget shows {w.expr_list.count()} of {len(expected)}")

    bad = []
    for name in expected:
        expr = w._lib.get("Female", name)
        if expr is None:
            bad.append((name, "not indexed"))
            continue
        w.preview.set_expression(expr)
        if w.preview.expression() is not expr:
            bad.append((name, "preview rejected it"))
    check(not bad, f"{len(bad)} expressions failed, first 3: {bad[:3]}")
    check(w.preview.expression() is not None, "preview left empty")
    w.dispose()


@case("avatar studio: every modifier chip resolves", ("avatar",))
def _t_studio_modifiers():
    os.environ.setdefault("QT_QPA_PLATFORM", "offscreen")
    from PySide6.QtWidgets import QApplication
    from cellium.ui.avatar import STYLE_MODIFIERS, AvatarStudioWidget
    app = QApplication.instance() or QApplication([])
    w = AvatarStudioWidget()
    w.ensure_loaded(blocking=True)

    base = w._lib.base_names("Female")[0]
    w._select(base)
    for mod in STYLE_MODIFIERS:
        w._on_modifier_clicked(mod)
        target = f"{base} - {mod}"
        check(w._current == target, f"chip '{mod}' selected {w._current!r}")
        check(w._lib.get("Female", target) is not None,
              f"chip '{mod}' produced no expression")
    check(sum(1 for b in w._chip_buttons if b.isChecked()) == 1,
          "chip checked-state is out of sync")
    w._on_modifier_clicked(None)
    check(w._current == base, "the Base chip did not return to the base expression")
    check(len(w._chip_buttons) == len(STYLE_MODIFIERS) + 1,
          f"expected {len(STYLE_MODIFIERS) + 1} chips, got {len(w._chip_buttons)}")
    w.dispose()


@case("avatar studio: filter, gender swap and playback", ("avatar",))
def _t_studio_nav():
    os.environ.setdefault("QT_QPA_PLATFORM", "offscreen")
    from PySide6.QtWidgets import QApplication
    from cellium.ui.avatar import AvatarStudioWidget
    app = QApplication.instance() or QApplication([])
    w = AvatarStudioWidget()
    w.ensure_loaded(blocking=True)
    total = len(w._all)

    needle = w._all[0][:5].lower()
    w.search.setText(needle)
    check(w._filtered, "filter matched nothing at all")
    check(all(needle in n.lower() for n in w._filtered), "filter leaked non-matches")
    w.search.clear()
    check(len(w._filtered) == total, "clearing the filter did not restore the list")

    w.combo_gender.setCurrentIndex(1)
    w.ensure_loaded(blocking=True)
    check(w.gender == "Male", f"gender swap failed: {w.gender}")
    check(len(w._all) == total, f"Male has {len(w._all)} of {total} expressions")
    check(w.preview.expression() is not None, "preview lost its expression on swap")

    before = w._current
    w._step(1)
    check(w._current != before, "next did not advance")
    w._toggle_rotate()
    check(w._rotate_timer.isActive(), "auto-play did not start")
    w._toggle_rotate()
    check(not w._rotate_timer.isActive(), "auto-play did not stop")
    w.dispose()


@case("avatar studio: page wired into main_window", ("avatar", "companion"))
def _t_studio_wired():
    os.environ.setdefault("QT_QPA_PLATFORM", "offscreen")
    from PySide6.QtWidgets import QApplication
    from cellium.ui.main_window import CelStudioCerebrium
    app = QApplication.instance() or QApplication([])
    w = CelStudioCerebrium()
    check(hasattr(w, "avatar_view"), "main_window has no avatar_view")
    check(hasattr(w, "open_avatar_view"), "main_window cannot open the studio")
    check(hasattr(w, "_on_avatar_companion_request"), "no companion bridge")
    idx = w.central_stack.indexOf(w.avatar_view)
    check(idx >= 0, "avatar_view is not in the central stack")
    check(idx >= 5, f"studio landed on slot {idx}, expected the sixth page")
    w.open_avatar_view()
    check(w.central_stack.currentIndex() == idx,
          "open_avatar_view did not switch to the studio")
    w.show_chat_view()
    check(w.central_stack.currentIndex() == 0, "back to chat failed")


_WIN = None


def _main_window():
    """One shared offscreen CelStudioCerebrium - booting it is expensive."""
    global _WIN
    if _WIN is None:
        os.environ.setdefault("QT_QPA_PLATFORM", "offscreen")
        from PySide6.QtWidgets import QApplication
        import cellium.ui.main_window as mw
        from cellium.ui.main_window import CelStudioCerebrium
        app = QApplication.instance() or QApplication([])
        # Never let the suite write to the user's real cerebrium_settings.json.
        # set_zoom()/save_preferences() both persist the WHOLE settings dict, so
        # a test that tweaked one key would quietly rewrite the others (this
        # actually happened: a zoom test reset glass_blur from 62 to 16).
        mw.save_json = lambda *a, **k: None
        _WIN = CelStudioCerebrium()
        _WIN.show()
    return _WIN


@case("#2 sidebar New Chat returns to the chat page", ("nav",))
def _t_nav_new_chat():
    w = _main_window()
    before = w.current_sid
    for opener in ("open_settings_view", "open_model_hub_view",
                   "open_analytics_view", "open_notes_view", "open_avatar_view"):
        getattr(w, opener)()
        check(w.central_stack.currentIndex() != 0,
              f"{opener} did not leave the chat page")
        w.nav_new_chat()
        check(w.central_stack.currentIndex() == 0,
              f"New Chat did not return to chat after {opener}")
        check(w.current_sid != before, "New Chat did not start a new session")
        before = w.current_sid


@case("#3 glass_blur reaches every GlassPanel", ("glass",))
def _t_glass_blur():
    w = _main_window()
    from cellium.ui.chat.glass import GlassPanel
    w.settings["glass_blur"] = 32
    w._apply_glass_blur()
    panels = w.findChildren(GlassPanel)
    check(len(panels) >= 4, f"expected several glass panels, found {len(panels)}")
    wrong = [p for p in panels if p.blur_radius != 32]
    check(not wrong,
          f"{len(wrong)} panels ignored glass_blur: "
          f"{[p.blur_radius for p in wrong][:5]}")
    w.settings["glass_blur"] = 0
    w._apply_glass_blur()
    check(all(p.blur_radius == 0 for p in w.findChildren(GlassPanel)),
          "glass_blur=0 did not propagate")
    w.settings["glass_blur"] = 16
    w._apply_glass_blur()

    surface = w.wallpaper_surface
    surface.resize(200, 150)
    sharp = surface.frost_pixmap(0)
    frosted = surface.frost_pixmap(48)
    check(sharp is not None and not sharp.isNull(), "no frost snapshot produced")
    check(frosted is not None and not frosted.isNull(), "no blurred snapshot")
    check(sharp.toImage() != frosted.toImage(),
          "glass_blur had no visible effect on the backdrop")

    # End-to-end: a real panel must paint differently at blur 0 vs blur 48.
    # grab() runs paintEvent, so this also proves the paint path does not throw.
    panel = w.left_drawer
    panel.resize(200, 400)
    panel.set_blur(0)
    flat = panel.grab().toImage()
    panel.set_blur(48)
    frosty = panel.grab().toImage()
    check(not flat.isNull() and not frosty.isNull(), "panel grab produced nothing")
    check(flat != frosty,
          "a real GlassPanel looks identical at blur 0 and blur 48")
    panel.set_blur(int(w.settings.get("glass_blur", 16)))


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

    w.settings["disable_chat_wheel"] = False
    w._apply_wheel_locks()
    check(not w._wheel_locked, "wheel should be live when the setting is off")
    before = spin()
    for _ in range(6):
        ev = QWheelEvent(QPoint(30, 30), QPoint(30, 30), QPoint(30, 28),
                         QPoint(30, 28), Qt.MouseButton.NoButton,
                         Qt.KeyboardModifier.NoModifier, Qt.ScrollPhase.NoScrollPhase,
                         False)
        app.sendEvent(viewport, ev)
    moved = y.value() != before
    w.settings["disable_chat_wheel"] = True
    w._apply_wheel_locks()
    check(w._wheel_locked, "wheel lock did not engage")
    blocked_at = spin()
    for _ in range(6):
        ev = QWheelEvent(QPoint(30, 30), QPoint(30, 30), QPoint(30, 28),
                         QPoint(30, 28), Qt.MouseButton.NoButton,
                         Qt.KeyboardModifier.NoModifier, Qt.ScrollPhase.NoScrollPhase,
                         False)
        app.sendEvent(viewport, ev)
    check(y.value() == blocked_at,
          f"scroll bar moved {blocked_at}->{y.value()} while locked")
    w.settings["disable_chat_wheel"] = False
    w._apply_wheel_locks()
    return moved  # informational only


@case("#4 zoom rescales bubble body copy", ("zoom",))
def _t_zoom_body():
    w = _main_window()
    from PySide6.QtWidgets import QApplication, QWidget
    app = QApplication.instance()
    sid = w.current_sid
    w.sessions[sid] = {"title": "ZoomProbe", "created": "2026-10-02", "memory": [
        {"role": "user", "content": "hello there friend", "time": "1", "model": ""},
        {"role": "assistant", "content": "**hi** back at you", "time": "1",
         "model": "m"},
    ]}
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

    import PySide6.QtWidgets as _qw
    globals()["QWidget"] = _qw.QWidget
    w.set_zoom(2.0)
    for _ in range(12):
        app.processEvents()
    bs = bodies()
    check(bs, "no bubble body widget exposes font_size")
    sizes = {b.font_size for b in bs}
    check(28 in sizes,
          f"zoom 2.0 should give 28px bodies, got {sorted(sizes)}")
    w.set_zoom(1.0)
    for _ in range(12):
        app.processEvents()
    check(14 in {b.font_size for b in bodies()},
          "zoom back to 1.0 did not restore 14px bodies")


@case("#1 chat switching renders progressively", ("perf",))
def _t_progressive_open():
    w = _main_window()
    from PySide6.QtWidgets import QApplication
    from cellium.ui.main_window import RENDER_CHUNK_SIZE
    app = QApplication.instance()
    w.show_chat_view()
    sid = w.current_sid
    mem = []
    for i in range(80):
        mem.append({"role": "user", "content": f"q{i} " + "word " * 20,
                    "time": "1", "model": ""})
        mem.append({"role": "assistant", "content": f"a{i} " + "reply " * 20,
                    "time": "1", "model": "m"})
    w.sessions[sid] = {"title": "PerfProbe", "created": "2026-10-02",
                       "memory": mem}
    w.switch_session(sid)
    rendered = sum(1 for i in range(w.chat_layout.count())
                   if w.chat_layout.itemAt(i)
                   and w.chat_layout.itemAt(i).widget())
    check(rendered <= RENDER_CHUNK_SIZE + 2,
          f"{rendered} bubbles drawn synchronously; chunking is not working")
    check(w._render_queue, "the rest of the tail was not queued")
    for _ in range(400):
        app.processEvents()
        if not w._render_queue:
            break
    check(not w._render_queue, "progressive render never drained")
    final = sum(1 for i in range(w.chat_layout.count())
                if w.chat_layout.itemAt(i)
                and w.chat_layout.itemAt(i).widget())
    check(final >= 40, f"only {final} bubbles after draining")


@case("#11 analytics records turns and aggregates", ("analytics",))
def _t_analytics():
    w = _main_window()
    import cellium.ui.main_window as mw
    real_save = mw.save_json
    mw.save_json = lambda *a, **k: None
    try:
        w.analytics_data = {}
        w._pending_meta = {"turn_tokens": 120, "think_time": 2.5, "model": "alpha"}
        w._record_analytics("hello" * 40)
        w._pending_meta = {"turn_tokens": 80, "think_time": 1.5, "model": "beta"}
        w._record_analytics("yo" * 10)
        w._pending_meta = {"turn_tokens": 200, "think_time": 4.0, "model": "alpha"}
        w._record_analytics("!")
    finally:
        mw.save_json = real_save
    rows = w.analytics_data.get("turns")
    check(isinstance(rows, list) and len(rows) == 3,
          f"expected 3 recorded turns, got {rows and len(rows)}")
    check(sum(r["tokens"] for r in rows) == 400, "token totals are wrong")

    view = w.analytics_view
    view.set_data(w.analytics_data)
    s = view._stats()
    check(s["turns"] == 3, "dashboard turn count wrong")
    check(s["tokens"] == 400, "dashboard token count wrong")
    check(abs(s["avg_s"] - (2.5 + 1.5 + 4.0) / 3) < 0.01, "avg latency wrong")
    check(s["tps"] > 0, "chars/sec not derived")
    by_model = dict(view._by_model())
    check(set(by_model) == {"alpha", "beta"}, f"model split wrong: {by_model}")
    check(by_model["alpha"]["tokens"] == 320, "alpha token split wrong")
    check(len(view._daily(14)) == 14, "daily buckets wrong")
    check(view.kpi_labels["tokens"].text() == "400",
          f"KPI tile shows {view.kpi_labels['tokens'].text()!r}")
    w.analytics_data = {}


@case("#9 preset saving is nameable", ("presets",))
def _t_preset_naming():
    import inspect
    from cellium.ui.settings.dialog import SettingsWidget
    check(hasattr(SettingsWidget, "_prompt_preset_name"),
          "SettingsWidget has no _prompt_preset_name helper")
    for meth in ("_save_persona_preset", "_save_mem_preset"):
        fn = getattr(SettingsWidget, meth, None)
        check(fn is not None, f"SettingsWidget lost {meth}")
        body = inspect.getsource(fn)
        check("_prompt_preset_name" in body,
              f"{meth} never asks the user for a name")
        check("Custom Persona" not in body and "Custom Memory" not in body,
              f"{meth} still falls back to an unnamed 'Custom ...' label")
    src = inspect.getsource(SettingsWidget._prompt_preset_name)
    check("QInputDialog" in src, "_prompt_preset_name does not prompt")


# ─────────────────────────────────────────────────────────── portability ──

@case("no hardcoded /home/henry in cellium/", ("portability",))
def _t_no_hardcoded():
    hits = []
    for p in (ROOT / "cellium").rglob("*.py"):
        for i, line in enumerate(p.read_text(errors="ignore").splitlines(), 1):
            if "/home/henry" in line and not line.lstrip().startswith("#"):
                hits.append(f"{p.name}:{i}")
    check(not hits, f"hardcoded: {hits[:4]}")


@case("all 10 UI sounds resolve", ("portability",))
def _t_sounds():
    from cellium.core.config import LEGACY_DIR
    needed = ["cerebrium_click", "cerebrium_send", "cerebrium_recv",
              "cerebrium_open", "cerebrium_close", "cerebrium_type",
              "cerebrium_scroll", "cerebrium_keypress",
              "cerebrium_right_click", "cerebrium_middle_click"]
    missing = [n for n in needed if not (LEGACY_DIR / f"{n}.wav").exists()]
    check(not missing, f"missing: {missing}")


@case("requirements cover real imports", ("portability",))
def _t_requirements():
    # Only the requirement lines count; comments may legitimately mention a
    # package name while explaining why it is not used.
    req = "\n".join(
        line.split("#")[0].strip().lower()
        for line in (ROOT / "requirements.txt").read_text().splitlines()
    )
    need = ["pyside6", "requests", "openai", "numpy", "mistune", "emoji",
            "pygame", "sounddevice", "soundfile", "kokoro", "edge-tts",
            "pywhispercpp", "onnxruntime"]
    missing = [n for n in need if n not in req]
    check(not missing, f"missing: {missing}")
    check("openai-whisper" not in req, "still lists openai-whisper (pulls torch)")


# ────────────────────────────────────────────────────────────────── tier1 ──

@case("typewriter reveals streamed text", ("tier1",))
def _t_typewriter():
    os.environ.setdefault("QT_QPA_PLATFORM", "offscreen")
    from PySide6.QtWidgets import QApplication
    from cellium.ui.chat.typewriter import TypewriterEdit
    app = QApplication.instance() or QApplication([])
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
    os.environ.setdefault("QT_QPA_PLATFORM", "offscreen")
    from PySide6.QtWidgets import QApplication
    from cellium.ui.widgets.focus_clock import FocusClock, FocusSettings
    app = QApplication.instance() or QApplication([])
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
    os.environ.setdefault("QT_QPA_PLATFORM", "offscreen")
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


# ─────────────────────────────────────────────────────────────────── run ──

def main() -> int:
    print("=" * 68)
    print("  Cellium regression suite")
    print("=" * 68)
    only = set(sys.argv[1:])
    for name, fn, tags in _CASES:
        if only and not (only & set(tags)) and name not in only:
            continue
        try:
            fn()
            print(f"  PASS  {name}")
            _PASS.append(name)
        except AssertionError as e:
            print(f"  FAIL  {name}\n          {e}")
            _FAIL.append(name)
        except Exception:
            print(f"  ERROR {name}")
            print("        " + traceback.format_exc().replace("\n", "\n        ")[:900])
            _FAIL.append(name)
    print("-" * 68)
    print(f"  {len(_PASS)} passed, {len(_FAIL)} failed" +
          (f", {len(_SKIP)} skipped" if _SKIP else ""))
    if _FAIL:
        print("  failing: " + ", ".join(_FAIL))
    print("=" * 68)
    return 1 if _FAIL else 0


if __name__ == "__main__":
    _code = main()
    # Flush and exit directly: the shared window may still hold live threads
    # (Kokoro preload) and Python teardown would destroy them mid-run (exit 134).
    sys.stdout.flush()
    sys.stderr.flush()
    os._exit(_code)
```

---


---

# 10 Project Structure And Docs

*Auto-exported from Cellium project for Gemini review*

---

## `AGENTS.md`

```python
# AI Navigation Map

This document guides AI agents working on the `Cellium` package.

> **Corrected 2026-10-02.** The original map described classes that never existed
> (`SwitchControl`, `TranslucentOverlay`) or files that are empty shims. This map
> now matches the code. Do not document a class here before it exists.
> **Extended 2026-10-02** with the security, jobs, logging, Tier-1 widget and
> avatar subsystems.

## Directory Structure

- `cellium/core/` - headless utilities and globals. Must not import each other at top level.
  - `config.py` - **all global state, path resolvers, palettes, voice tables**
  - `utils.py` - helpers, provider definitions, JSON persistence paths
  - `tools.py` - `AgentTool` base, `FileReadTool`, `FileWriteTool`, `ShellExecTool`, …
  - `logger.py` - central dev logger (`dev_log`)
  - `command_guard.py` - dangerous-command auditing for `shell_exec` (warn, never block)
  - `jobs.py` - `ManagedJob`, `ProcessPool`, `current_job()` for background work
  - `safe_logging.py` - `redact_text`, `redact_mapping`, `RedactingFormatter`
- `cellium/services/` - background QThread workers (import `core/`, never `ui/`).
  - `ai_workers.py` - `GenerationWorker`, `AgentWorker`, `ModelPingWorker`, `ModelFetchWorker`
  - `ai_llama.py` - offline GGUF management
  - `audio_stt.py` - STT workers, Kokoro/whisper.cpp paths
  - `audio_tts.py` - Kokoro & Edge TTS streaming workers
  - `sound_engine.py` - pygame sound engine
- `cellium/ui/` - PySide6 views (may import both `services/` and `core/`).
  - `main_window.py` - the QMainWindow (~3,450 lines, largest file)
  - `chat/bubble.py` - `MessageBubble` (custom-painted, ~2,730 lines)
  - `chat/glass.py` - `GlassPanel`, `GlassToast`, `ChatInputEdit`
  - `chat/typewriter.py` - `TypewriterEdit` streaming reveal
  - `settings/dialog.py` - settings UI, `SettingsWidgetNew`, `ModelManagerWidget`
  - `settings/models.py` - **re-export hub only**
  - `widgets/wallpaper.py` - `WallpaperWidget`
  - `widgets/emoji.py` - `EmojiPickerWidgetNew`
  - `widgets/toggle.py` - **intentionally empty** (kept; three modules star-import it)
  - `widgets/command_palette.py` - `CommandRegistry`, `CommandPaletteDialog` (Ctrl+K)
  - `widgets/focus_clock.py` - pomodoro clock
  - `widgets/particles.py` - `ParticleCanvas` ambient background
  - `avatar/` - **the Cerebellium companion**. `schema.py` (point/expression model),
    `variants.py` (9 style-modifier transforms), `library.py` (`AvatarLibrary`,
    matrix completion), `widget.py` (`AvatarView` Qt renderer), `pet.py`
    (`CompanionStage`, `FloatingPetWindow`, `PetGrip`, `SpeechBubble`, `MOODS`),
    `studio.py` (**`AvatarStudioWidget` - the Avatar Studio page**, wired as
    `central_stack[5]` / `open_avatar_view()`), and `Anim/<Gender>/*.json`  - 
    **1,520 expression files**.
- The **Avatar Studio** is the visible surface for the whole avatar subsystem:
  gradient stage, live preview, gender switch, search over 760 expressions per
  gender, `Base` + 9 modifier chips, auto-play, blink, scale, clipboard export,
  companion toggle, and matrix-coverage readout. It loads the library
  **incrementally** (`AvatarLibrary.load_gender`) from a QTimer so 14 MB of JSON
  never blocks the UI - never call the monolithic `load()` from a widget.
- Glass panels frost over the wallpaper via `WallpaperWidget.frost_pixmap()`.
  Qt has no `backdrop-filter`, so panels sample that blurred snapshot and clip it
  to their own rounded rect. **When editing it, keep using `_paint_backdrop()` and
  not `QWidget.render()`** - the panels are *children* of the wallpaper widget, so
  `render()` repaints them, each of which asks for a snapshot again, and it
  recurses until the process dies.
- Chat opening renders in slices of `RENDER_CHUNK_SIZE` (8) bubbles off a
  zero-delay QTimer instead of one blocking pass. Keep it that way: 40 bubbles in
  a single pass measured **784 ms** of frozen UI.

## Tools

- `tools/regression.py` - 41 checks covering security, redaction, jobs, avatar,
  companion, analytics, navigation, glass, zoom, scroll-wheel, chat-switch
  performance, persona presets, portability and Tier 1. Run it before any release:

  ```bash
  QT_QPA_PLATFORM=offscreen \
    /home/henry/Documents/Projects/Python/venv/bin/python tools/regression.py
  ```

  Filter by tag: `... regression.py security avatar`. Exit 0 = all green.

## Desktop companion

Toggled from the main context menu (**🐾 Desktop Companion**) or via
`CelStudioCerebrium.toggle_companion()`. `_ensure_companion()` builds it lazily and
is fully guarded, so Cellium still starts if the avatar data is missing.
`companion_react()` is called from `on_done()`, so the pet reacts to every finished
reply. `CompanionStage.respond_to()` infers a mood from the reply text via a small
keyword heuristic; pass your own `detector=` to override it.

## Important Invariants

1. **Cross-thread updates**: `QTimer.singleShot` is banned inside worker threads.
   Custom Qt signals must be used, with matching C++ type signatures.
2. **Circular imports**: `ui/` → `services/` → `core/`. Files in `core/` must **not**
   import each other at top level. All globals live in `core.config`.
   `core/` is also **Qt-free** - `jobs.py` and `safe_logging.py` deliberately use
   plain callbacks rather than Qt signals so they stay headless-testable.
3. **Assets & sounds**: `cellium/core/assets` and `cellium/core/sounds`. The 10
   `cerebrium_*.wav` UI sounds are bundled there - do **not** reintroduce a
   hardcoded external path.
4. **Never hardcode `/home/<user>/`.** Use `PROJECTS_DIR`, `KOKORO_DIR`,
   `OFFICIAL_WALLPAPERS_DIR`, `VENV_DIR`, `ASSETS_DIR`, `SOUNDS_DIR` from
   `config.py`, or the matching env vars (`CELSTUDIO_PROJECTS_DIR`,
   `KOKORO_MODELS_DIR`, `CELSTUDIO_WALLPAPER_DIR`, `CELSTUDIO_VENV_DIR`).
5. **Never hardcode secrets.** `cerebrium_settings.json` holds real API keys and is
   gitignored. GitHub access reads `CELSTUDIO_GITHUB_TOKEN` from the environment.
   Log through `core.safe_logging` so credentials are masked.
6. **Shell commands are gated, not blocked.** `ShellExecTool` returns a
   confirmation request for dangerous commands; the agent must re-issue the same
   call with `confirmed=True` only after the user approves. The guard **fails open**.
7. **PySide6 only**, never PyQt6 (LGPL).

## Background work

Long tasks go through `core.jobs.ProcessPool`, not the UI thread:

```python
from cellium.core.jobs import get_pool, current_job

def my_task(n):
    for i in range(n):
        job = current_job()
        if not job.checkpoint():        # False once cancelled or paused
            return "cancelled"
        job.set_progress(i / n, f"step {i}")
    return "done"

get_pool().submit("My task", my_task, 100)
```

`checkpoint()` blocks while paused, so a paused job costs no CPU.

## Avatar subsystem

> ### ⚠️ The face is a DOT MATRIX, never a polyline
> The archive's `Cerebellium.py:853` blits **one small filled square per data
> point** (`self.size = random.randint(5, 9)`, line 678). It does *not* join
> points into paths. Getting this wrong is what made the faces look like
> scribbles with pink blobs, and **every regression check still passed**  - 
> the tests only asserted "did not raise", never "does it look right".
>
> Concretely, from the real data:
> - `eyelid` on *Happy* is **ten samples of one arc** (`x` steps of 10, `y` the
>   curve height). Connecting them in file order is a zigzag.
> - `blush` / `perm_blush` is **literally a filled grid**  - 
>   `range(150, 210, 20) × range(270, 290, 10)` (see `Cerebellium.py:872`) - so
>   the two cheeks must be drawn as separate dot clusters, never as one blob.
> - Blink is **not** a squash: eyelid dots slide **down** by the per-side
>   `depth` and fade as they pass the eye (`Cerebellium.py:814, 832`).
>
> `widget.py` reproduces this, using a `zlib.crc32` hash of
> (expression, kind, side, index, x, y) for dot size and tint - the archive's
> per-process `random` made faces shimmer on every repaint.

```python
from cellium.ui.avatar import AvatarLibrary, AvatarView

lib = AvatarLibrary()                      # loads Anim/<Gender>/*.json
lib.matrix_report("Female")               # coverage of the base x modifier grid
lib.complete_matrix(write=False)          # generate the missing style variants

view = AvatarView(expression=lib.get("Female", "Happy"))
view.blink_now()
```

- Points are `[x, y, kind, left]`; 12 kinds (`eyelid`, `eyebrow`, `icon`, `stem`,
  `bottom_bar`, `mid_bar`, `exclamation`, `blush`, `perm_blush`, `tear`,
  `cartoon_sweat`, `dust`).
- Validation mirrors the archived Opus rules exactly (bounds `-500..1100` × `-500..900`,
  kind `[A-Za-z_]{1,32}`, 1–2048 points), so anything that loaded there loads here.
- 76 base expressions × 9 style modifiers = a 684-variant grid per gender.
  The 728 recovered expressions cover only 32 bases' variants; `complete_matrix()`
  fills the rest procedurally, giving 760 files per gender.

## Known Rough Edges

- `main_window.py` (~3,700 lines) and `chat/bubble.py` (~2,730) are far over the
  500-line soft limit in `DECISIONS.md`. Next refactor targets.
- The Tier-1 widgets (`command_palette`, `focus_clock`, `particles`) are still
  **built and tested but not wired into `main_window.py`** - additive and safe to
  attach. The avatar studio *is* wired now.
- `cerebrium_presets.json` / `cerebrium_memory_presets.json` are read from two
  locations; `_delete_mem_preset` mirrors writes to both.
- **Never let a test call anything that persists.** `set_zoom()` and
  `save_preferences()` write the *entire* settings dict, so a test that tweaks one
  key silently rewrites the others. `tools/regression.py` therefore stubs
  `main_window.save_json` in `_main_window()`; do the same in any new check.
- `tools/regression.py` has screenshot drivers for the new pages: pass
  `--auto-screenshot <path>` plus `--avatar`, `--analytics`, `--settings`,
  `--hub`, or `--chat-sample` (see `core/utils.py:main`).
```

---

## `AGENTS Persona.md` - **NOT FOUND**

