#!/usr/bin/env python3
"""v2612.19.4+ parity + KCT regression tests (offline/mocked, temp-isolated; updated for v2612.22.1)."""

from __future__ import annotations

import base64
import io
import json
import os
import socket
import sys
import tempfile
import threading
import time
import types
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path

os.environ.setdefault("QT_QPA_PLATFORM", "offscreen")
ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT))

TMP = Path(tempfile.mkdtemp(prefix="cellium_v2612_19_tests_"))
os.environ.setdefault("KCOLAB_CONFIG_DIR", str(TMP / "kcolab_cfg"))
os.environ.setdefault("KCOLAB_DATA", str(TMP / "kcolab_data"))
os.environ.setdefault("CELLIUM_KCT_SMOKE", "1")

import cellium.core.utils as ut
ut.F_SETTINGS = TMP / "settings.json"
ut.F_SESSIONS = TMP / "sessions.json"
ut.F_PRESETS = TMP / "presets.json"
ut.F_MEMPRESETS = TMP / "mempresets.json"
ut.F_ANALYTICS = TMP / "analytics.json"
ut.F_ARENA = TMP / "arena.json"
ut.F_ILLUME = TMP / "illume.json"
ut.F_TEMPLATES = TMP / "templates.json"

PASSED = []


def ok(name):
    PASSED.append(name)
    print(f"PASS  {name}")


def expect(cond, msg):
    if not cond:
        raise AssertionError(msg)


# ─────────────────────────────── 1. provider catalog ────────────────────────
def test_provider_catalog():
    from cellium.core import provider_catalog as pc
    from cellium.core.utils import PROVIDER_DEFS

    stats = pc.catalog_stats()
    expect(stats["total"] >= 250, f"catalog too small: {stats}")
    expect(len(PROVIDER_DEFS) >= 250, f"PROVIDER_DEFS not merged: {len(PROVIDER_DEFS)}")
    expect(all(k in PROVIDER_DEFS for k in (
        "Pollinations AI (Free · No Key)", "OpenAI", "Anthropic Claude",
        "Ollama (Local / LAN)", "Custom (OpenAI)", "Google Gemini",
    )), "key providers missing after merge")
    expect(PROVIDER_DEFS["Pollinations AI (Free · No Key)"].get("requires_key") is False,
           "Pollinations must be keyless")
    expect(PROVIDER_DEFS["Anthropic Claude"].get("protocol") == "anthropic",
           "Anthropic protocol missing")
    expect(PROVIDER_DEFS["Custom (OpenAI)"].get("requires_key") is False,
           "Custom OpenAI must be keyless")
    expect(pc.catalog_name({"id": "preset_gemini", "name": "Google AI (BYOK)"}, PROVIDER_DEFS) == "Google Gemini",
           "catalog alias mapping broken")
    rows = pc.search_catalog("pollinations", "All")
    expect(any(r["id"] == "preset_pollinations_free" for r in rows), "catalog search failed")
    expect(all(r.get("category") == "Local" for r in pc.search_catalog("", "Local")), "category filter failed")
    expect(pc.search_catalog("", "Popular") and all(r.get("popular") for r in pc.search_catalog("", "Popular")),
           "popular filter failed")
    ok(f"provider catalog: {stats['total']} entries merged, aliases, keyless + filters")


# ─────────────────────────────── 2. templates ───────────────────────────────
def test_templates():
    from cellium.core import templates

    templates.reset_default_templates()
    defaults = templates.load_templates()
    expect(len(defaults) >= 6, "default templates missing")
    expect(templates.find_template("/summarize"), "default /summarize missing")
    entry = templates.upsert_template("/roast", "Roast", "Roast this gently:\n\n")
    expect(entry["slash"] == "/roast", "upsert slash normalization failed")
    expect(templates.expand_template_text("/roast hello") == "Roast this gently:\n\nhello",
           "template expansion failed")
    expect(templates.expand_template_text("/summarize") == templates.find_template("/summarize")["prompt"],
           "bare template expansion failed")
    try:
        templates.upsert_template("/summarize", "Dup", "x")
        raise AssertionError("duplicate slash allowed")
    except ValueError:
        pass
    expect(templates.delete_template(entry["id"]), "delete template failed")
    expect(templates.find_template("/roast") is None, "template still present after delete")
    templates.reset_default_templates()
    ok("templates: defaults, CRUD, expansion, duplicate protection")


# ─────────────────────────────── 3. web tools ───────────────────────────────
def test_web_tools():
    from cellium.core import web_tools

    expect(web_tools.strip_html("<p>Hello <b>world</b></p><script>evil()</script>") == "Hello world",
           "strip_html failed")

    orig = (
        web_tools._search_google_news, web_tools._search_bing_rss,
        web_tools._search_ddg_html, web_tools._search_ddg_lite,
        web_tools._search_exa, web_tools._search_firecrawl,
        web_tools._search_parallel, web_tools._search_tavily,
        web_tools._search_tinyfish,
    )
    try:
        web_tools._search_google_news = lambda q, n: [
            {"title": "Celium v2612.19.4 released", "url": "https://example.com/a", "snippet": "[News] (2026-12-19) release notes"},
        ]
        web_tools._search_bing_rss = lambda q, n: [
            {"title": "Celium v2612.19.4 released", "url": "https://example.com/a", "snippet": "duplicate"},
            {"title": "Other result", "url": "https://example.com/b", "snippet": "something else"},
        ]
        web_tools._search_ddg_html = lambda q, n: []
        web_tools._search_ddg_lite = lambda q, n: []
        for _name in ("exa", "firecrawl", "parallel", "tavily", "tinyfish"):
            setattr(web_tools, f"_search_{_name}", lambda q, n, t=16.0: [])
        rows = web_tools.search_web("celium release", max_results=5)
        expect(len(rows) == 2, f"dedupe/ranking wrong: {rows}")
        expect(rows[0]["url"] == "https://example.com/a", "ranking failed")
        formatted = web_tools.format_search_results(rows)
        expect("1. Celium" in formatted and "https://example.com/a" in formatted, "format failed")

        # Provider response parsers (Exa markdown blocks + MCP SSE envelope).
        exa_rows = web_tools._parse_exa_text(
            "Title: Exa one\nURL: https://example.com/e1\nPublished: N/A\n"
            "Highlights:\nUseful Exa snippet.\n\n---\n\n"
            "Title: Exa two\nURL: https://example.com/e2\nText:\nSecond body.",
            5,
        )
        expect(
            len(exa_rows) == 2
            and exa_rows[0]["url"] == "https://example.com/e1"
            and exa_rows[0]["snippet"].startswith("[Exa] "),
            f"Exa parser failed: {exa_rows}",
        )

        class _SseResp:
            headers = {"Content-Type": "text/event-stream"}
            text = 'event: message\ndata: {"jsonrpc":"2.0","id":1,"result":{"content":[{"type":"text","text":"sse body"}]}}\n'

        expect(
            web_tools._mcp_text(web_tools._mcp_json(_SseResp())["result"]) == "sse body",
            "MCP SSE parser failed",
        )

        # AI-native providers (Exa/Tavily/Parallel/Firecrawl/TinyFish) merge in.
        web_tools._search_exa = lambda q, n, t=16.0: [
            {"title": "Exa Celium result", "url": "https://example.com/exa", "snippet": "[Exa] semantic hit", "source": "exa"},
        ]
        web_tools._search_tavily = lambda q, n, t=16.0: [
            {"title": "Tavily Celium result", "url": "https://example.com/tavily", "snippet": "[Tavily] research hit", "source": "tavily"},
        ]
        rows2 = web_tools.search_web("celium release", max_results=6)
        urls2 = [r.get("url") for r in rows2]
        expect("https://example.com/exa" in urls2 and "https://example.com/tavily" in urls2,
               f"AI provider results missing: {urls2}")
        expect(any("[Exa]" in r.get("snippet", "") for r in rows2), "Exa provider tag missing")
    finally:
        (
            web_tools._search_google_news, web_tools._search_bing_rss,
            web_tools._search_ddg_html, web_tools._search_ddg_lite,
            web_tools._search_exa, web_tools._search_firecrawl,
            web_tools._search_parallel, web_tools._search_tavily,
            web_tools._search_tinyfish,
        ) = orig

    # URL reader against a local HTTP server (real requests path).
    payload = "<html><head><style>x{}</style></head><body><h1>Hello Test</h1><script>bad()</script><p>Readable body.</p></body></html>"

    class Handler(BaseHTTPRequestHandler):
        def do_GET(self):
            self.send_response(200)
            self.send_header("Content-Type", "text/html; charset=utf-8")
            self.end_headers()
            self.wfile.write(payload.encode())
        def log_message(self, *_a):
            pass

    srv = HTTPServer(("127.0.0.1", 0), Handler)
    th = threading.Thread(target=srv.serve_forever, daemon=True)
    th.start()
    try:
        text = web_tools.read_url(f"http://127.0.0.1:{srv.server_address[1]}/")
        expect("Hello Test" in text and "Readable body" in text and "bad()" not in text, f"read_url failed: {text}")
    finally:
        srv.shutdown(); srv.server_close()

    # Wikimedia image result filtering via mocked requests.get.
    class FakeImgResp:
        status_code = 200
        def json(self):
            return {"query": {"pages": {
                "1": {"title": "File:Cat.jpg", "imageinfo": [{"mime": "image/jpeg", "thumburl": "https://x/cat.jpg", "descriptionurl": "https://x/cat"}]},
                "2": {"title": "File:Cat.svg", "imageinfo": [{"mime": "image/svg+xml", "url": "https://x/cat.svg"}]},
            }}}
    orig_get = web_tools.requests.get
    web_tools.requests.get = lambda *a, **k: FakeImgResp()
    try:
        imgs = web_tools.search_web_images("cat", 3)
        expect(len(imgs) == 1 and imgs[0]["image_url"] == "https://x/cat.jpg", f"image search filter: {imgs}")
    finally:
        web_tools.requests.get = orig_get
    ok("web tools: search dedupe/rank, URL reader, Wikimedia image filter, formatter")


# ─────────────────────────────── 4. backup ──────────────────────────────────
def test_backup():
    from cellium.core import backup

    for p in (ut.F_SETTINGS, ut.F_SESSIONS, ut.F_PRESETS, ut.F_MEMPRESETS, ut.F_ANALYTICS, ut.F_ARENA, ut.F_ILLUME, ut.F_TEMPLATES):
        if p.exists():
            p.unlink()
    ut.save_json(ut.F_SETTINGS, {"selected_model": "m1", "user_custom_keys": {"OpenAI": "sk-existing"}, "kaggle_api_key": "k-existing"})
    ut.save_json(ut.F_SESSIONS, {"s1": {"title": "Chat 1", "memory": [{"role": "user", "content": "hello"}]}})
    ut.save_json(ut.F_ARENA, {"a1": {"id": "a1", "title": "Arena 1", "messages": []}})
    ut.save_json(ut.F_PRESETS, {"Default": "prompt"})
    ut.save_json(ut.F_MEMPRESETS, {"Default": "mem"})
    ut.save_json(ut.F_ILLUME, {"version": 1, "artworks": [{"id": "art1", "path": "/tmp/x.png", "prompt": "x"}]})

    payload = backup.export_backup(dict(ut.load_json(ut.F_SETTINGS, {})), include_api_keys=False)
    expect(payload["formatVersion"] == 2 and payload["appVersion"] == "v2612.22.1", "backup metadata wrong")
    expect("user_custom_keys" not in payload["settings"], "secret leaked without option")
    expect("sessions" in payload and "s1" in payload["sessions"], "sessions not exported")
    full = backup.export_backup(dict(ut.load_json(ut.F_SETTINGS, {})), include_api_keys=True)
    expect(full["settings"]["user_custom_keys"]["OpenAI"] == "sk-existing", "keys not exported with option")

    # Import a keyless backup over existing local keys: existing secrets survive.
    incoming = {
        "formatVersion": 2,
        "appVersion": "v2612.19.4",
        "includesApiKeys": False,
        "settings": {"selected_model": "m2", "theme": "dark"},
        "sessions": {"s2": {"title": "Imported", "memory": [{"role": "user", "content": "hi"}]}},
        "arenaSessions": {"a2": {"id": "a2", "title": "Arena 2", "messages": []}},
        "personas": {"P2": "persona"},
        "memories": {"M2": "memory"},
        "templates": [{"slash": "/imported", "title": "Imported", "prompt": "Do it"}],
        "analytics": {"turns": [{"tokens": 5}]},
        "illumeArtworks": [{"id": "art2", "path": "/tmp/y.png", "prompt": "y"}],
    }
    result = backup.import_backup(incoming, write_to_disk=True)
    s = result["summary"]
    expect(s["sessionsRestored"] == 1 and s["arenaSessionsRestored"] == 1 and s["templatesRestored"] == 1, f"import summary: {s}")
    merged_settings = ut.load_json(ut.F_SETTINGS, {})
    expect(merged_settings["selected_model"] == "m2", "settings not overlaid")
    expect(merged_settings["user_custom_keys"]["OpenAI"] == "sk-existing", "existing API key wiped by keyless backup")
    expect("s1" in result["sessions"] and "s2" in result["sessions"], "sessions not merged")
    expect(any(t["slash"] == "/imported" for t in result["templates"] or []), "template not imported")
    expect(len(result["illumeArtworks"]) >= 2, "artworks not merged")
    ok("backup: export keys off/on, merge-safe import, summary counts")


# ─────────────────────────────── 5. chat API ────────────────────────────────
class _FakeResp:
    def __init__(self, lines=None, status=200, json_body=None, ctype="text/event-stream"):
        self.lines = lines or []
        self.status_code = status
        self._json = json_body
        self.headers = {"Content-Type": ctype}
        self.text = ""
        self.closed = False
    def iter_lines(self, decode_unicode=True):
        for x in self.lines:
            yield x
    def json(self):
        return self._json
    def close(self):
        self.closed = True


def test_chat_api():
    from cellium.services import chat_api

    r = chat_api.resolve_route({}, "Pollinations AI (Free · No Key)", "openai-fast")
    expect(r["requires_key"] is False and "pollinations" in r["base_url"], f"keyless route wrong: {r}")
    try:
        chat_api.resolve_route({}, "OpenAI", "gpt-4o")
        raise AssertionError("expected missing key error")
    except RuntimeError:
        pass
    anth = chat_api.resolve_route({"user_custom_keys": {"Anthropic Claude": "sk-ant"}}, "Anthropic Claude", "claude-sonnet-4")
    expect(anth["protocol"] == "anthropic", "anthropic protocol not resolved")

    post = chat_api.requests.post
    calls = []
    try:
        fake = _FakeResp([
            'data: {"choices":[{"delta":{"content":"Hel"}}]}',
            'data: {"choices":[{"delta":{"content":"lo"}}]}',
            'data: [DONE]',
        ])
        chat_api.requests.post = lambda *a, **k: (calls.append((a, k)), fake)[1]
        deltas = []
        text = chat_api.stream_chat({}, [{"role": "user", "content": "hi"}], "Pollinations AI (Free · No Key)", "openai-fast", on_delta=deltas.append)
        expect(text == "Hello" and deltas == ["Hel", "lo"], f"openai stream wrong: {text} {deltas}")
        expect("Authorization" not in calls[-1][1]["headers"], "keyless request sent Authorization")

        fake2 = _FakeResp([
            'event: content_block_delta',
            'data: {"type":"content_block_delta","delta":{"type":"text_delta","text":"An"}}',
            'data: {"type":"content_block_delta","delta":{"type":"text_delta","text":"thropic"}}',
        ])
        chat_api.requests.post = lambda *a, **k: fake2
        out = chat_api.stream_chat({"user_custom_keys": {"Anthropic Claude": "sk-ant"}},
                                   [{"role": "system", "content": "sys"}, {"role": "user", "content": "hi"}],
                                   "Anthropic Claude", "claude-sonnet-4")
        expect(out == "Anthropic", f"anthropic stream wrong: {out}")

        fake3 = _FakeResp(lines=[], json_body={"choices": [{"message": {"content": "JSON reply"}}]}, ctype="application/json")
        chat_api.requests.post = lambda *a, **k: fake3
        out3 = chat_api.stream_chat({}, [{"role": "user", "content": "hi"}], "Pollinations AI (Free · No Key)", "openai-fast")
        expect(out3 == "JSON reply", f"json fallback wrong: {out3}")
    finally:
        chat_api.requests.post = post
    ok("chat_api: keyless/openai SSE, anthropic SSE, JSON fallback, key checks")


# ─────────────────────────────── 6. multi imagine ───────────────────────────
def test_multi_imagine():
    from cellium.services import multi_imagine as mi
    from PIL import Image

    mi.F_ILLUME = ut.F_ILLUME
    mi.GALLERY_DIR = TMP / "gallery"
    if mi.F_ILLUME.exists():
        mi.F_ILLUME.unlink()
    expect(mi.parse_size("1024x576 (16:9)") == (1024, 576), "parse_size failed")
    expect(len(mi.PROVIDERS) >= 5, "providers missing")
    keys = mi.imagine_keys({"user_custom_keys": {"OpenAI": "sk-o"}, "imagine_custom_url": "http://x/v1"})
    expect(keys["openai"] == "sk-o" and keys["custom_url"] == "http://x/v1", f"imagine keys wrong: {keys}")

    buf = io.BytesIO()
    Image.new("RGB", (48, 32), (140, 60, 220)).save(buf, "PNG")
    png = buf.getvalue()

    class FakeGet:
        status_code = 200
        content = png
        headers = {"Content-Type": "image/png"}
        def raise_for_status(self):
            return None

    orig_get = mi.requests.get
    orig_post = mi.requests.post
    try:
        mi.requests.get = lambda *a, **k: FakeGet()
        res = mi.generate_remote_image("pollinations", "violet crystal", {}, width=64, height=64, seed=7)
        expect(Path(res["path"]).is_file() and res["seed"] == 7, "pollinations remote image failed")
        art = mi.add_artwork(res["path"], prompt="violet crystal", provider="pollinations", model="flux", seed=7, width=64, height=64)
        rows = mi.load_artworks()
        expect(any(r["id"] == art["id"] for r in rows), "artwork not stored")

        # Custom endpoint b64_json path
        class FakePost:
            status_code = 200
            text = ""
            def json(self):
                return {"data": [{"b64_json": base64.b64encode(png).decode()}]}
        mi.requests.post = lambda *a, **k: FakePost()
        res2 = mi.generate_remote_image("custom", "custom cat", {"imagine_custom_url": "http://127.0.0.1:9/v1"}, width=64, height=64, seed=3)
        expect(Path(res2["path"]).is_file(), "custom image failed")

        expect(mi.delete_artwork(art["id"]), "delete artwork failed")
        expect(not any(r["id"] == art["id"] for r in mi.load_artworks()), "artwork still in store")
    finally:
        mi.requests.get = orig_get
        mi.requests.post = orig_post
    ok("multi_imagine: provider parsing/keys, Pollinations + Custom b64, gallery CRUD")


# ─────────────────────────────── 7. KCT fixes ───────────────────────────────
def test_kct_fixes():
    from PySide6.QtWidgets import QApplication
    app = QApplication.instance() or QApplication([])
    from celstudio.app import MainWindow as KctMainWindow
    from celstudio.widgets import ToggleSwitch
    from kcolab import session as ksession

    w = KctMainWindow(smoke=True)
    w.resize(1280, 820)
    w.show()
    app.processEvents()
    toggles = w.findChildren(ToggleSwitch)
    expect(len(toggles) >= 10, f"expected >=10 toggle switches, got {len(toggles)}")
    # breadcrumb double slash bug
    w.files_page._render_crumbs("//kaggle/working/projects")
    labels = []
    for i in range(w.files_page.crumbs.count()):
        it = w.files_page.crumbs.itemAt(i)
        wd = it.widget() if it else None
        if wd is not None and hasattr(wd, "text"):
            labels.append(wd.text())
    expect(labels[:3] == ["kaggle", "›", "working"] and "//" not in "".join(labels), f"crumb bug: {labels}")
    # toggle / fullscreen rename / dock collapse
    expect(w.focus_btn.text().endswith("Fullscreen"), f"Focus not renamed: {w.focus_btn.text()}")
    w._toggle_focus(True, True)
    app.processEvents()
    expect(w._focus_mode and w.focus_dock.isVisible() and w.focus_nav_btn.isVisible(), "focus dock/nav not visible")
    expect(w.focus_dock.toggle_btn.text() == ">", "expanded toggle should show >")
    w.focus_dock.toggle_collapsed(); app.processEvents()
    expect(w.focus_dock.collapsed and w.focus_dock.toggle_btn.text() == "<" and not w.exit_focus.isVisible(),
           "collapsed dock state wrong")
    w.focus_dock.toggle_collapsed(); app.processEvents()
    # zoom shortcuts / methods
    w._zoom_terminal(0.1); app.processEvents()
    expect(abs(w.terminal.font_zoom() - 1.1) < 0.001, "terminal zoom in failed")
    w._zoom_terminal(0.0); app.processEvents()
    expect(abs(w.terminal.font_zoom() - 1.0) < 0.001, "terminal zoom reset failed")
    w._toggle_focus(False, True); app.processEvents()
    # vertical vitals
    w.vitals._apply({
        "cpu": {"percent": 42.5, "cores": 8, "load1": 1.2},
        "memory": {"total": 16 * 1024**3, "used": 6 * 1024**3, "percent": 37.5},
        "disk": {"total": 20 * 1024**3, "used": 4 * 1024**3, "percent": 20.0},
        "gpu": [{"name": "Tesla T4", "util": 66.0, "mem_used": 2 * 1024**3, "mem_total": 16 * 1024**3, "temp": 61}],
        "uptime": 5400,
    })
    expect("Tesla T4" in w.vitals.metrics["gpu"]["detail"].text() and "61°C" in w.vitals.metrics["gpu"]["detail"].text(),
           "vitals detail missing")
    expect(w.vitals.metrics["ram"]["bar"].value() == 38, "vitals bar progress wrong")
    w.hide(); w.deleteLater(); app.processEvents()

    # friendly expired tunnel flush message
    orig_run = ksession.subprocess.run
    try:
        ksession.subprocess.run = lambda *a, **k: types.SimpleNamespace(
            returncode=255, stderr=b"ssh: Could not resolve hostname x.trycloudflare.com: no such host", stdout=b""
        )
        cfg = types.SimpleNamespace(ssh_alias="kaggle-box")
        msg = ksession.request_flush(cfg)
        expect("Old box tunnel already expired" in msg, f"unfriendly flush message: {msg}")
    finally:
        ksession.subprocess.run = orig_run

    # files download: worker progress must travel through Task signals, never
    # touch QWidgets from the worker thread (that segfaulted on every download).
    from PySide6.QtWidgets import QFileDialog
    from PySide6.QtCore import QThreadPool
    from celstudio.files_page import FilesPage
    from celstudio import files_page as fp
    from celstudio.app import Task

    dl_dir = TMP / "download_thread_safe"
    dl_dir.mkdir(parents=True, exist_ok=True)
    page = FilesPage()
    page.alias = "box"
    page.ssh_ok = True
    page._download_dir = str(dl_dir)
    page._selection = lambda: [
        {"name": "a.txt", "path": "/kaggle/working/a.txt", "size": 30},
        {"name": "b.bin", "path": "/kaggle/working/b.bin", "size": 20},
    ]
    dl_logs, dl_toasts = [], []
    page._log = dl_logs.append
    page._say = lambda text, tone="ok": dl_toasts.append((text, tone))
    page._notify_state = lambda: None

    orig_dialog = QFileDialog.getExistingDirectory
    orig_download = fp.kfiles.download
    worker_threads = []

    def fake_dialog(*_a, **_k):
        return str(dl_dir)

    def fake_download(_alias, path, local, *, total=0, on_progress=None, cancel=None):
        worker_threads.append(threading.get_ident())
        for i in range(1, 4):
            if on_progress is not None:
                on_progress(Path(path).name, i * 10, 30)
            time.sleep(0.01)
        target = Path(local) / Path(path).name
        target.write_text("downloaded " + Path(path).name)
        return target

    kept_tasks = []

    def runner(job, done, error, on_progress=None):
        task = Task(job)
        if on_progress is not None:
            task.signals.progress.connect(on_progress)
        task.signals.done.connect(done)
        task.signals.error.connect(error)
        kept_tasks.append(task)
        QThreadPool.globalInstance().start(task)

    QFileDialog.getExistingDirectory = staticmethod(fake_dialog)
    fp.kfiles.download = fake_download
    try:
        page._runner = runner
        main_tid = threading.get_ident()
        page._download()
        deadline = time.time() + 5
        while time.time() < deadline and not any("Downloaded:" in line for line in dl_logs):
            app.processEvents()
            time.sleep(0.01)
        app.processEvents()
        expect(worker_threads and all(tid != main_tid for tid in worker_threads),
               "download did not run off the GUI thread")
        expect((dl_dir / "a.txt").read_text() == "downloaded a.txt", "download file a missing")
        expect((dl_dir / "b.bin").read_text() == "downloaded b.bin", "download file b missing")
        expect(any("Downloaded 2 item(s)" in text for text, _tone in dl_toasts),
               f"download toast missing: {dl_toasts}")
        expect(page.progress.isHidden(), "download progress still visible after finish")
    finally:
        QFileDialog.getExistingDirectory = orig_dialog
        fp.kfiles.download = orig_download
    page.deleteLater()
    app.processEvents()
    ok("KCT: toggle switches, crumb fix, Fullscreen dock/hamburger, zoom, vertical vitals, dead-tunnel handler, thread-safe file download")


# ─────────────────────────────── 8. embedded PC UI ──────────────────────────
def test_pc_ui_parity():
    from PySide6.QtWidgets import QApplication
    app = QApplication.instance() or QApplication([])
    import cellium.services.chat_api as chat_api
    from cellium.ui.main_window import CelStudioCerebrium
    from cellium.ui.parity.provider_dialog import ProviderCatalogDialog
    from cellium.core.utils import PROVIDER_DEFS
    from cellium.core import backup
    from cellium.core import templates

    # prepare stable files in temp
    ut.save_json(ut.F_SETTINGS, {"selected_model": "", "user_custom_keys": {}})
    ut.save_json(ut.F_SESSIONS, {})
    ut.save_json(ut.F_ARENA, {})
    ut.save_json(ut.F_ILLUME, {"version": 1, "artworks": []})
    templates.reset_default_templates()

    dlgd = ProviderCatalogDialog(PROVIDER_DEFS)
    expect(dlgd.list.count() == len(__import__("cellium.core.provider_catalog", fromlist=["PROVIDER_CATALOG"]).PROVIDER_CATALOG), f"catalog dialog rows: {dlgd.list.count()}")
    dlgd.deleteLater()

    calls = []
    orig_stream = chat_api.stream_chat
    def fake_stream(settings, messages, provider, model, **kw):
        calls.append((provider, model, len(messages)))
        text = f"Reply from {provider}/{model}."
        if kw.get("on_delta"):
            kw["on_delta"](text[:8]); kw["on_delta"](text[8:])
        return text
    chat_api.stream_chat = fake_stream
    w = None
    try:
        w = CelStudioCerebrium()
        w.resize(1280, 800); w.show(); app.processEvents()
        expect(getattr(w, "app_version", "") == "v2612.22.1", "PC version constant not applied")
        expect(all(hasattr(w, a) for a in ("_parity_nav_arena", "_parity_nav_illume", "_parity_nav_kolab")),
               "sidebar parity buttons missing")
        cmds = [c for c, _d in w._SLASH_COMMANDS]
        expect(all(c in cmds for c in ("/compact", "/web", "/url", "/summarize")), f"slash commands missing: {cmds}")

        # model hub catalog + keyless provider list
        w.open_model_hub_view(); app.processEvents()
        mh = w.model_hub_view
        expect(hasattr(mh, "btn_browse_catalog") and mh.combo_prov.count() >= 250, "model hub catalog wiring failed")
        expect(mh.combo_prov.findText("Pollinations AI (Free · No Key)") >= 0, "Pollinations missing in model hub")

        # settings tab + nav button
        w.open_settings_view(); app.processEvents()
        sv = w.settings_view
        expect(sv.tab_widget.count() >= 9 and any("Templates" in sv.tab_widget.tabText(i) for i in range(sv.tab_widget.count())),
               "Templates & Backup tab missing")
        expect(len(getattr(sv, "_tab_buttons", [])) >= 9, "settings nav pill missing")

        # Arena flow with mocked streaming API
        w.open_arena_view(); app.processEvents()
        arena = w._parity_pages["arena"]
        expect(len(arena._cards) == 2, "arena default participants missing")
        arena.input.setText("Tabs versus spaces")
        arena._on_primary_action()
        t0 = time.time()
        while time.time() - t0 < 2.4 and len(arena._messages) < 2:
            app.processEvents(); time.sleep(0.02)
        expect(len(arena._messages) >= 2 and calls, f"arena loop failed: {arena._messages}")
        arena._stop_arena(); app.processEvents(); time.sleep(0.15); app.processEvents()
        expect(not arena._running, "arena did not stop")

        # Illume remote result + gallery (real save_json in temp)
        w.open_illume_view(); app.processEvents()
        ill = w._parity_pages["illume"]
        img_path = TMP / "fake_art.png"
        from PIL import Image
        Image.new("RGB", (32, 32), (90, 40, 180)).save(img_path)
        before = len(ill._artworks)
        ill._on_remote_done([{"path": str(img_path), "prompt": "test prompt", "provider": "pollinations",
                              "model": "flux", "seed": 123, "negative": "", "width": 1024, "height": 1024}])
        app.processEvents()
        expect(len(ill._artworks) == before + 1, f"illume gallery add failed: {len(ill._artworks)} vs {before}")

        # embedded KCT page
        w.open_kolab_view(); app.processEvents()
        kol = w._parity_pages["kolab"]
        expect(kol.engine is not None, "KCT engine failed to embed")
        expect(len(kol.engine.findChildren(__import__("celstudio.widgets", fromlist=["ToggleSwitch"]).ToggleSwitch)) >= 10,
               "KCT toggles missing in embedded page")
        kol.engine._toggle_focus(True, False); app.processEvents()
        expect(kol._focus_active and not w.left_drawer.isVisible() and not kol.header.isVisible(),
               "embedded Fullscreen did not hide Cellium chrome")
        kol.engine._toggle_focus(False, False); app.processEvents()
        expect(not kol._focus_active and w.left_drawer.isVisible() and kol.header.isVisible(),
               "embedded Fullscreen did not restore Cellium chrome")
        w.show_chat_view(); app.processEvents()
    finally:
        chat_api.stream_chat = orig_stream
        if w is not None:
            try:
                w.close()
                app.processEvents()
            except Exception:
                pass
    ok("PC UI: v2612.22.1, sidebar, slash cmds, Model Hub full catalog, Settings tab, Arena, Illume gallery, embedded KCT")


def main():
    tests = [
        test_provider_catalog, test_templates, test_web_tools, test_backup,
        test_chat_api, test_multi_imagine, test_kct_fixes, test_pc_ui_parity,
    ]
    for fn in tests:
        fn()
    print(f"\nALL_PARITY_TESTS_OK ({len(PASSED)} test groups)")


if __name__ == "__main__":
    main()
