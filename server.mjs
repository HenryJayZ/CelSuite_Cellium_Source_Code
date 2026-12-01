import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';

const ROOT = process.cwd();
const APK_DIR = path.join(ROOT, 'apk');
const PORT = Number(process.env.PORT || 3000);

function readLatestRelease() {
  const metaPath = path.join(APK_DIR, 'LATEST_RELEASE.txt');
  const info = {
    filename: '',
    versionName: 'v2612.1.0',
    versionCode: '12',
    applicationId: 'CelSuite.HenryJayz.Cellium',
    sizeBytes: 0,
    sha256: '',
  };

  if (fs.existsSync(metaPath)) {
    const lines = fs.readFileSync(metaPath, 'utf8').split(/\r?\n/).map((l) => l.trim()).filter(Boolean);
    if (lines.length > 0 && !lines[0].includes('=')) {
      info.filename = lines[0];
    }
    for (const line of lines) {
      const idx = line.indexOf('=');
      if (idx > 0) {
        const key = line.slice(0, idx).trim();
        const val = line.slice(idx + 1).trim();
        if (key === 'versionName') info.versionName = val;
        if (key === 'versionCode') info.versionCode = val;
        if (key === 'applicationId') info.applicationId = val;
        if (key === 'sizeBytes') info.sizeBytes = Number(val) || 0;
        if (key === 'sha256') info.sha256 = val;
      }
    }
  }

  if (!info.filename && fs.existsSync(APK_DIR)) {
    const apks = fs.readdirSync(APK_DIR).filter((f) => f.endsWith('.apk')).sort();
    if (apks.length > 0) info.filename = apks[apks.length - 1];
  }

  if (info.filename) {
    const full = path.join(APK_DIR, info.filename);
    if (fs.existsSync(full) && !info.sizeBytes) {
      info.sizeBytes = fs.statSync(full).size;
    }
  }

  return info;
}

function formatBytes(bytes) {
  if (!bytes || bytes <= 0) return '—';
  const mb = bytes / (1024 * 1024);
  return `${mb.toFixed(2)} MB`;
}

function escapeHtml(str) {
  return String(str)
    .replaceAll('&', '&amp;')
    .replaceAll('<', '&lt;')
    .replaceAll('>', '&gt;')
    .replaceAll('"', '&quot;');
}

function renderHtml(release) {
  const hasApk = Boolean(release.filename && fs.existsSync(path.join(APK_DIR, release.filename)));
  const downloadHref = hasApk ? `/apk/${encodeURIComponent(release.filename)}` : '#';
  const hasIcon = fs.existsSync(path.join(ROOT, 'icon.png'));

  return `<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1" />
  <title>Cel.Cellium ${escapeHtml(release.versionName)} — Android Release</title>
  <style>
    :root {
      color-scheme: dark;
      --bg: #07050f;
      --card: rgba(20, 14, 36, 0.78);
      --border: rgba(168, 85, 247, 0.28);
      --accent: #a855f7;
      --accent-soft: rgba(168, 85, 247, 0.16);
      --text: #f5f3ff;
      --muted: #a79ec4;
    }
    * { box-sizing: border-box; }
    body {
      margin: 0;
      min-height: 100vh;
      font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, Inter, sans-serif;
      background:
        radial-gradient(900px 520px at 50% -10%, rgba(168, 85, 247, 0.22), transparent 65%),
        radial-gradient(640px 420px at 85% 100%, rgba(56, 189, 248, 0.12), transparent 60%),
        var(--bg);
      color: var(--text);
      display: grid;
      place-items: center;
      padding: 24px;
    }
    .card {
      width: 100%;
      max-width: 520px;
      background: var(--card);
      border: 1px solid var(--border);
      border-radius: 24px;
      padding: 28px;
      backdrop-filter: blur(18px);
      box-shadow: 0 24px 64px rgba(0, 0, 0, 0.55);
    }
    .header {
      display: flex;
      align-items: center;
      gap: 16px;
      margin-bottom: 22px;
    }
    .icon {
      width: 60px;
      height: 60px;
      border-radius: 16px;
      object-fit: cover;
      border: 1px solid rgba(255, 255, 255, 0.12);
      background: #140d26;
      flex-shrink: 0;
    }
    h1 {
      margin: 0 0 4px;
      font-size: 22px;
      font-weight: 700;
      letter-spacing: -0.02em;
    }
    .sub {
      margin: 0;
      font-size: 13px;
      color: var(--muted);
    }
    .meta {
      display: grid;
      grid-template-columns: 1fr 1fr;
      gap: 10px;
      margin: 18px 0 22px;
    }
    .tile {
      padding: 12px 14px;
      border-radius: 14px;
      background: rgba(255, 255, 255, 0.03);
      border: 1px solid rgba(255, 255, 255, 0.07);
    }
    .tile.full { grid-column: 1 / -1; }
    .label {
      font-size: 11px;
      text-transform: uppercase;
      letter-spacing: 0.08em;
      color: var(--muted);
      margin-bottom: 4px;
    }
    .val {
      font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
      font-size: 13px;
      color: var(--text);
      word-break: break-all;
    }
    .btn {
      display: flex;
      align-items: center;
      justify-content: center;
      width: 100%;
      padding: 14px 18px;
      border-radius: 14px;
      background: linear-gradient(135deg, #9333ea, #a855f7);
      color: #fff;
      font-weight: 600;
      font-size: 15px;
      text-decoration: none;
      transition: transform 0.12s ease, opacity 0.12s ease;
    }
    .btn:hover { opacity: 0.94; transform: translateY(-1px); }
    .btn:active { transform: translateY(0); }
    .note {
      margin: 14px 0 0;
      font-size: 12px;
      color: var(--muted);
      text-align: center;
      line-height: 1.5;
    }
  </style>
</head>
<body>
  <main class="card">
    <div class="header">
      ${hasIcon ? '<img class="icon" src="/icon.png" alt="Cel.Cellium" />' : ''}
      <div>
        <h1>Cel.Cellium ${escapeHtml(release.versionName)}</h1>
        <p class="sub">Signed Native Android Release (arm64-v8a)</p>
      </div>
    </div>

    <div class="meta">
      <div class="tile">
        <div class="label">Version Code</div>
        <div class="val">${escapeHtml(release.versionCode)}</div>
      </div>
      <div class="tile">
        <div class="label">Package Size</div>
        <div class="val">${escapeHtml(formatBytes(release.sizeBytes))}</div>
      </div>
      <div class="tile full">
        <div class="label">Application ID</div>
        <div class="val">${escapeHtml(release.applicationId)}</div>
      </div>
      ${release.sha256 ? `<div class="tile full"><div class="label">SHA-256</div><div class="val">${escapeHtml(release.sha256)}</div></div>` : ''}
    </div>

    ${hasApk
      ? `<a class="btn" href="${downloadHref}" download>Download ${escapeHtml(release.filename)}</a>`
      : `<p class="note">No APK found in /apk yet.</p>`}
    <p class="note">Install directly on Android 8.0+ (API 26–36). Signed with APK Signature Scheme v2.</p>
  </main>
</body>
</html>`;
}

const server = http.createServer((req, res) => {
  const urlPath = decodeURIComponent((req.url || '/').split('?')[0]);

  if (urlPath === '/health') {
    res.writeHead(200, { 'Content-Type': 'application/json' });
    res.end(JSON.stringify({ ok: true, release: readLatestRelease() }));
    return;
  }

  if (urlPath === '/icon.png') {
    const iconPath = path.join(ROOT, 'icon.png');
    if (fs.existsSync(iconPath)) {
      res.writeHead(200, { 'Content-Type': 'image/png', 'Cache-Control': 'public, max-age=3600' });
      fs.createReadStream(iconPath).pipe(res);
      return;
    }
  }

  if (urlPath === '/download' || urlPath.startsWith('/apk/')) {
    const release = readLatestRelease();
    const requested = urlPath === '/download' ? release.filename : path.basename(urlPath);
    const safePath = path.join(APK_DIR, requested);
    if (requested && requested.endsWith('.apk') && fs.existsSync(safePath)) {
      const stat = fs.statSync(safePath);
      res.writeHead(200, {
        'Content-Type': 'application/vnd.android.package-archive',
        'Content-Disposition': `attachment; filename="${requested}"`,
        'Content-Length': stat.size,
      });
      fs.createReadStream(safePath).pipe(res);
      return;
    }
    res.writeHead(404, { 'Content-Type': 'text/plain' });
    res.end('APK not found');
    return;
  }

  const html = renderHtml(readLatestRelease());
  res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8', 'Cache-Control': 'no-cache' });
  res.end(html);
});

server.listen(PORT, '0.0.0.0', () => {
  console.log(`Cellium Android release server running at http://0.0.0.0:${PORT}`);
});
