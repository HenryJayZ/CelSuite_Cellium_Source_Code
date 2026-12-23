#!/usr/bin/env python3
"""v2612.22.1 regression checks (source + pure-python behaviour; temp-isolated)."""
from pathlib import Path
import ast, py_compile, sys

ROOT = Path(__file__).resolve().parents[1]
ANDROID = ROOT.parent / "app" / "src" / "main"
results = []

def ok(name, cond):
    results.append((name, bool(cond)))
    print(("PASS " if cond else "FAIL ") + name)

def src(path, needles):
    text = (ROOT / path).read_text(encoding="utf-8", errors="replace")
    missing = [n for n in needles if n not in text]
    ok(f"{path} contains {len(needles)} markers", not missing)
    if missing:
        print("  missing:", missing[:8])

# --- Android Kolab sensors + oauth + adapter ---
base = Path(ANDROID) / "java/CelSuite/HenryJayz/Cellium"
kstore = (base / "kolab/KolabStore.kt").read_text()
ok("KolabStore mute/sensor persistence", "loadMutedAlertKeys" in kstore and "recordSensorAlert" in kstore)
watch = (base / "kolab/KolabWatchService.kt").read_text()
ok("WatchService per-signature mute", "alertSignature" in watch and "loadMutedAlertKeys().contains" in watch)
oauth = (base / "kolab/KaggleOAuthClient.kt").read_text()
ok("OAuth fixed port 37475 with fallback", "37475" in oauth and "ServerSocket(0" in oauth)
ctl = (base / "kolab/KolabController.kt").read_text()
ok("Kolab adopts existing running box", "findReadyBridge" in ctl and "Attached to existing box" in ctl)
kscreen = (base / "kolab/KolabScreen.kt").read_text()
ok("Kolab sensors UI + bell", "toggleAlertMute" in kscreen and "NotificationsOff" in kscreen)
ok("Terminal helper IME/zoom/rotate/sticky keys", all(x in kscreen for x in ("imePadding()", "builtInZoomControls = true", "ScreenRotation", "keysExpanded", "ctrlHeld", "altHeld")))

# --- Android Arena/Live/Illume/Chat ---
arena = (base / "ui/arena/ArenaController.kt").read_text()
ok("Arena reorder next speaker + blank retry + delete", all(x in arena for x in ("validNext = reordered.firstOrNull()", "ArenaEmptyResponseException", "deleteArenaMessage")))
arena_ui = (base / "ui/arena/ArenaScreen.kt").read_text()
ok("Arena delete action UI", "arena_delete_message" in arena_ui)
prefs = (base / "core/PreferencesStore.kt").read_text()
ok("Live fog/wave prefs", "LIVE_AURORA_SMOKE" in prefs and "LIVE_BACKGROUND_WAVE" in prefs)
live = (base / "ui/live/LiveModeScreen.kt").read_text()
ok("Live toggles + fancy outro", "live_smoke_toggle" in live and "live_wave_toggle" in live and "outroAnim.animateTo(1f, tween(durationMillis = 620" in live)
ok("Live status row swipeable + toggles inside it", ".horizontalScroll(rememberScrollState())," in live and "live_smoke_toggle" in live.split("// Fog & Wave toggles live here")[-1] and "live_wave_toggle" in live.split("// Fog & Wave toggles live here")[-1])
smoke = (base / "ui/live/LiveAuroraSmoke.kt").read_text()
ok("Smoke 30fps cap + toggles", "33_000_000L" in smoke and "smokeEnabled" in smoke and "waveEnabled" in smoke)
vm = (base / "ui/chat/ChatViewModel.kt").read_text()
ok("Illume persistent offline queue", all(x in vm for x in ("persistImagineQueue", "restoreImagineQueue", "isLikelyOfflineError", "retryImagineQueueItem")))
ok("Kolab GPU image route", "tryKolabGpuImagine" in vm and "Kolab box unavailable" in vm)
rich = (base / "ui/chat/RichContentBlocks.kt").read_text()
ok("Android live visual + rich blocks", all(x in rich for x in ("splitLiveVisuals", "LiveVisualCard", "LiveVisualCanvasDialog", "LinkPreviewCard", "RichActionBlock", "shouldInterceptRequest")))
mc = (base / "ui/chat/ChatMessageComponents.kt").read_text()
ok("Chat renders live visuals", "splitLiveVisuals" in mc and "LiveVisualCard" in mc)
glass = (base / "ui/components/GlassComponents.kt").read_text()
ok("Markdown standalone link cards + rich blocks", "parseStandaloneLink" in glass and "RichActionBlock(" in glass and "LinkPreviewCard(" in glass)

# --- bootstrap filters + imagine endpoint ---
for rel in ("app/src/main/assets/kolab_bootstrap.py", "kcolab/bootstrap.py"):
    full = (ROOT.parent / rel) if rel.startswith("app/") else (ROOT / rel)
    text = full.read_text(encoding="utf-8", errors="replace")
    ok(f"{rel} embeds terminal filter", "FILTER_CODE = " in text and "install_terminal_filter" in text)
    if rel.startswith("app/"):
        ok(f"{rel} embeds imagine server + tunnel", "IMAGINE_CODE = " in text and "start_image_tunnel" in text)
    ast.parse(text)
pc_boot = (ROOT / "kcolab/bootstrap.py").read_text()
ok("PC bootstrap version bumped", "BOOTSTRAP_VERSION = 13" in pc_boot)
ckpt = (ROOT / "kcolab/checkpoint.py").read_text()
ok("Checkpoint dedupe/skip heavy trees + file cap + delta cap", all(x in ckpt for x in ('"node_modules"', "MAX_FILE_BYTES = 128", "MAX_DELTAS = 4", "return 2", "45 if rc == 2")))
ok("Restore pulls only when needed (chat count + no workspace overwrite)", all(x in ckpt for x in ('new_manifest["sessions"] = session_count', 'return "current", local_sessions', 'KCOLAB_WORKSPACE_PRESENT', 'Workspace already on the box')))
ok("Chromium cache excluded from checkpoints and restores", '".kcolab/pw-browsers"' in ckpt and '".kcolab/pw-browsers/"' in (ROOT / "kcolab/persistence.py").read_text())
ok("Terminal filter sets raw stdin + no repeated mode spam", "tty.setraw(0)" in pc_boot and "self.sent_modes" in pc_boot)
ok("Terminal filter coalesces bursts to the newest frame", "Burst coalescing" in pc_boot and "drained < 12" in pc_boot)
ok("Terminal idle-animation throttle + blank-seeded full redraw", all(x in pc_boot for x in ("Adaptive idle throttle", "small_streak", "max(FRAME_DT, 0.5) if self.throttled", "blank_key = cell_key(self.screen.default_char)")))
ok("Optional cloud desktop (lazy, SSH-forwarded noVNC)", all(x in (ROOT / "kcolab/desktop_gui.py").read_text() for x in ("BOX_SCRIPT", "websockify", "LOCAL_PORT = 16080", "tmux", "install(alias")))
ok("Cloud desktop is never in checkpoints", '".kcolab/desktop"' in (ROOT / "kcolab/checkpoint.py").read_text())
ok("Tailscale auto-auth key + background poll in KCT", "ts_key_btn" in (ROOT / "celstudio/app.py").read_text() and "_poll_tailscale_status" in (ROOT / "celstudio/app.py").read_text())
ok("Terminal FPS option 1-30 wired to the filter", "--fps=" in (ROOT / "celstudio/app.py").read_text() and "terminal_fps_spin" in (ROOT / "celstudio/app.py").read_text() and "terminal_fps: int = 12" in (ROOT / "kcolab/config.py").read_text() and "FPS = 12.0" in pc_boot and '_arg.startswith("--fps=")' in pc_boot)
app = (ROOT / "celstudio/app.py").read_text()
ok("PC terminal multi-viewer + settings external reload", all(x in app for x in ("QTabWidget", "_add_terminal_viewer", "_check_external_settings", "_settings_watch_timer")))
ok("PC oc command uses terminal filter", "term_filter.py" in app and "exec python3 /kaggle/working/.kcolab/term_filter.py" in app)
ok("PC auto checkpoint timer disabled (box watch loop owns it)", "Automatic checkpoints are owned by the box-side watch loop" in app)
tw = (ROOT / "celstudio/terminal_widget.py").read_text()
ok("PC terminal arrow cursor + write queue + hard pause", all(x in tw for x in ("ArrowCursor", "IBeamCursor", "_flush_out_queue", "_resume_argv = list(argv)")))
files_py = (ROOT / "kcolab/files.py").read_text()
ok("Cloud folder sizes", "def dir_size(" in files_py and 'row["size"] = dir_size' in files_py)
fpage = (ROOT / "celstudio/files_page.py").read_text()
ok("Files cache + refresh", "_dir_cache" in fpage and "self._dir_cache.clear()" in fpage and "human_bytes(folder_size)" in fpage)

# --- PC parity ---
arena_pc = (ROOT / "cellium/ui/parity/arena_page.py").read_text()
ok("PC Arena reorder/delete/retry/stop", all(x in arena_pc for x in ("move_requested", "arena-del:", "_blank_retries", "retry")))
ill_pc = (ROOT / "cellium/ui/parity/illume_page.py").read_text()
ok("PC Illume offline queue + Kolab route", all(x in ill_pc for x in ("_enqueue_offline", "_drain_offline_queue", "_is_offline_error", "generate_kolab_gpu", "_fallback_kaggle_backend")))
mi = (ROOT / "cellium/services/multi_imagine.py").read_text()
ok("PC multi_imagine kolab gpu", "def generate_kolab_gpu" in mi)
sm = (ROOT / "cellium/ui/live/smoke.py").read_text()
st = (ROOT / "cellium/ui/avatar/studio.py").read_text()
lm = (ROOT / "cellium/ui/live/live_mode.py").read_text()
ok("PC Live fog/wave toggles + fancy outro", all(x in sm for x in ("set_enabled", "_enabled")) and "smoke_enabled" in st and "wave_enabled" in st and "btn_fog" in lm and "btn_wave" in lm and "flash = min(1.0, a * (1.0 - a) * 4.2)" in lm)
bub = (ROOT / "cellium/ui/chat/bubble.py").read_text()
ok("PC chat live visuals + links + rich cards", all(x in bub for x in ("class LiveVisualCard", "<live_visual", "_prepare_links", "_add_rich_action_card", "LiveVisualCard(chunk[1]")))
cfg = (ROOT / "cellium/core/config.py").read_text()
ok("PC version bumped", 'APP_VERSION = "v2612.22.1"' in cfg)
gradle = (ROOT.parent / "app/build.gradle.kts").read_text()
ok("Android version bumped", "versionCode = 26" in gradle and 'versionName = "v2612.22.1"' in gradle)

failed = [n for n, passed in results if not passed]
print(f"\n{len(results) - len(failed)}/{len(results)} checks passed")
sys.exit(1 if failed else 0)
