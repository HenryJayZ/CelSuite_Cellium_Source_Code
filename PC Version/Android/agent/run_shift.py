"""Cellium night-shift goblin. Converts input/*.py to Kotlin, rebuilds, drops a zip.

Works in two modes:
- BUILD-ONLY (no OPENCODE_MODEL / no provider key): just assembles the committed
  skeleton in output/android and drops it. Always produces an artifact.
- CONVERT (model + key present): converts pending input files one per opencode
  call, then builds. State in storage/state.json survives across shifts.
"""
import os, sys, json, time, subprocess, zipfile, shutil, pathlib as pl, requests

ROOT = pl.Path(__file__).resolve().parent.parent
STATE = ROOT / "storage" / "state.json"
SHOTS = ROOT / "storage" / "screenshots"
INP = ROOT / "input"
OUT = ROOT / "output" / "kotlin"
ANDROID = ROOT / "output" / "android"
RELEASE = ROOT / "release"
SHIFT_MAX = int(os.environ.get("SHIFT_SECONDS", 16200))
MODEL = os.environ.get("OPENCODE_MODEL", "")
VERSION = "267.07.1"

CONVERT_BRIEF = """You are an autonomous coding goblin porting the Cellium PySide6
desktop app to native Kotlin (package com.henny.cellium, minSdk 24).
Rules: Qt does not exist on Android - PySide6 widgets become Jetpack Views,
QThread workers become coroutines/Workers, pygame audio becomes AudioTrack,
openWakeWord becomes a TFLite asset scored in WakeWordHelper, Kokoro/whisper
become on-device or network equivalents with TODOs. Preserve logic and naming.
Keep files under ~500 lines. LGPL-safe deps only. Do not ask questions.
Convert the Python file input/{f} to idiomatic Kotlin. Write it to
output/android/app/src/main/java/com/henny/cellium/port/{n}.kt
(package com.henny.cellium.port) AND copy it to output/kotlin/{n}.kt.
Fix your own syntax errors. Work fast."""


def tg(text, photo=None):
    t = os.environ.get("TELEGRAM_BOT_TOKEN", "")
    c = os.environ.get("TELEGRAM_CHAT_ID", "")
    if not t or not c:
        return
    try:
        if photo:
            requests.post(f"https://api.telegram.org/bot{t}/sendPhoto",
                          data={"chat_id": c},
                          files={"photo": open(photo, "rb")}, timeout=30)
        else:
            requests.post(f"https://api.telegram.org/bot{t}/sendMessage",
                          data={"chat_id": c, "text": text}, timeout=30)
    except Exception as e:
        print("tg fail", e)


_app = _win = _label = None


def shot(text):
    global _app, _win, _label
    try:
        os.environ["QT_QPA_PLATFORM"] = "offscreen"
        from PySide6.QtWidgets import QApplication, QWidget, QLabel, QVBoxLayout
        from PySide6.QtCore import Qt
        if _app is None:
            _app = QApplication(sys.argv[:1])
            _win = QWidget()
            _win.resize(640, 360)
            _win.setStyleSheet("background:#14141f;")
            v = QVBoxLayout(_win)
            _label = QLabel()
            v.addWidget(_label)
            _label.setStyleSheet("color:#cdd6f4;font-size:15px;")
            _label.setWordWrap(True)
            _label.setAlignment(Qt.AlignCenter)
            _win.show()
        _label.setText(text)
        _app.processEvents()
        SHOTS.mkdir(parents=True, exist_ok=True)
        p = SHOTS / f"{int(time.time())}.png"
        _win.grab().save(str(p))
        return p
    except Exception as e:
        print("shot fail", e)
        return None


def load_state():
    if STATE.exists():
        return json.loads(STATE.read_text())
    files = sorted(str(p.relative_to(INP)) for p in INP.rglob("*.py"))
    return {"status": "converting", "done": [], "failed": [],
            "pending": files, "shifts": 0, "version": VERSION}


def save_state(s):
    STATE.parent.mkdir(parents=True, exist_ok=True)
    STATE.write_text(json.dumps(s, indent=1))


def oc(prompt):
    cmd = (["opencode", "run"] + (["-m", MODEL] if MODEL else [])
           + ["--auto", prompt])
    r = subprocess.run(cmd, cwd=ROOT, capture_output=True, text=True, timeout=2400)
    print(r.stdout[-2000:] if r.stdout else "", r.stderr[-500:] if r.stderr else "")
    return r.returncode


def build_apk():
    if not ANDROID.exists():
        return None
    subprocess.run(["bash", "-c",
                    "cd output/android && (./gradlew :app:assembleDebug -q "
                    "--no-daemon || gradle :app:assembleDebug -q --no-daemon)"],
                   cwd=ROOT, capture_output=True, text=True, timeout=3000)
    c = list(ANDROID.rglob("*.apk"))
    return c[0] if c else None


def main():
    s = load_state()
    s["shifts"] += 1
    t0 = time.time()
    save_state(s)
    tg(f"💜 cellium shift #{s['shifts']} started (v{VERSION})")
    total = len(s["done"]) + len(s["pending"]) + len(s["failed"])
    if MODEL:
        while s["pending"] and time.time() - t0 < SHIFT_MAX:
            f = s["pending"][0]
            n = f.replace("/", "_").replace(".py", "")
            shot(f"⚙️ [{len(s['done'])}/{total}] converting\n{f}")
            rc = oc(CONVERT_BRIEF.format(f=f, n=n))
            port = ANDROID / "app/src/main/java/com/henny/cellium/port" / f"{n}.kt"
            if rc == 0 and port.exists():
                OUT.mkdir(parents=True, exist_ok=True)
                shutil.copy(port, OUT / f"{n}.kt")
            ok = (OUT / f"{n}.kt").exists()
            (s["done"] if ok else s["failed"]).append(f)
            s["pending"] = s["pending"][1:]
            save_state(s)
    else:
        print("no OPENCODE_MODEL - build-only shift")
        shot("📦 build-only shift\nassembling committed skeleton…")
    apk = build_apk()
    RELEASE.mkdir(exist_ok=True)
    z = RELEASE / "cellium-drop.zip"
    with zipfile.ZipFile(z, "w", zipfile.ZIP_DEFLATED) as zf:
        for p in (OUT, ANDROID, SHOTS):
            if p.exists():
                for q in p.rglob("*"):
                    if q.is_file() and ".gradle" not in str(q) and "/build/" not in str(q):
                        zf.write(q, str(q.relative_to(ROOT)))
        if apk:
            zf.write(apk, "Cellium.apk")
        if STATE.exists():
            zf.write(STATE, "state.json")
    p = shot(f"💤 shift #{s['shifts']} over\n✅ {len(s['done'])}  "
             f"⏳ {len(s['pending'])}  ❌ {len(s['failed'])}")
    tg(f"shift #{s['shifts']}: {len(s['done'])}✅ {len(s['pending'])}⏳ "
       f"{len(s['failed'])}❌" + (" APK BUILT 📦🎉" if apk else " (no apk - see logs)"),
       photo=p)
    save_state(s)


if __name__ == "__main__":
    main()
