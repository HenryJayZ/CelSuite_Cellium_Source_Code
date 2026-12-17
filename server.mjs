import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';
import {
  discoverLatestRelease,
  resolveDownloadableApk,
} from './release-discovery.mjs';

const ROOT = process.cwd();
const PORT = 3000;

function escapeHtml(str) {
  return String(str)
    .replaceAll('&', '&amp;')
    .replaceAll('<', '&lt;')
    .replaceAll('>', '&gt;')
    .replaceAll('"', '&quot;');
}

function parseByteRange(rangeHeader, fileSize) {
  if (!rangeHeader || !rangeHeader.startsWith('bytes=')) return null;
  const spec = rangeHeader.slice('bytes='.length).split(',')[0].trim();
  const [startStr, endStr] = spec.split('-');
  let start = startStr === '' ? fileSize - Number(endStr) : Number(startStr);
  let end = endStr === '' ? fileSize - 1 : Number(endStr);
  if (!Number.isFinite(start) || !Number.isFinite(end)) return null;
  start = Math.max(0, start);
  end = Math.min(fileSize - 1, end);
  if (start > end || start >= fileSize) return null;
  return { start, end };
}

function renderHtml(release) {
  const hasApk = release.hasApk;
  const downloadHref = hasApk ? `/apk/${encodeURIComponent(release.filename)}` : '#';
  const hasIcon = fs.existsSync(path.join(ROOT, 'icon.png'));
  const shortSha = release.sha256 ? `${release.sha256.slice(0, 16)}…${release.sha256.slice(-12)}` : '';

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
      --card: rgba(20, 14, 36, 0.82);
      --border: rgba(168, 85, 247, 0.30);
      --accent: #a855f7;
      --accent-2: #7c3aed;
      --emerald: #34d399;
      --text: #f5f3ff;
      --muted: #a79ec4;
    }
    * { box-sizing: border-box; }
    body {
      margin: 0;
      min-height: 100vh;
      font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, Inter, sans-serif;
      background:
        radial-gradient(900px 520px at 50% -10%, rgba(168, 85, 247, 0.24), transparent 65%),
        radial-gradient(640px 420px at 85% 100%, rgba(56, 189, 248, 0.14), transparent 60%),
        var(--bg);
      color: var(--text);
      display: grid;
      place-items: center;
      padding: 24px;
    }
    .card {
      width: 100%;
      max-width: 540px;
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
      margin-bottom: 20px;
    }
    .icon {
      width: 60px;
      height: 60px;
      border-radius: 16px;
      object-fit: cover;
      border: 1px solid rgba(255, 255, 255, 0.14);
      background: #120b24;
      flex-shrink: 0;
    }
    .title-wrap { flex: 1; min-width: 0; }
    .title-row {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 10px;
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
    .refresh-btn {
      appearance: none;
      background: rgba(255, 255, 255, 0.05);
      border: 1px solid rgba(255, 255, 255, 0.12);
      color: var(--muted);
      border-radius: 10px;
      padding: 6px 10px;
      font-size: 12px;
      font-weight: 500;
      cursor: pointer;
      transition: border-color 0.15s ease, color 0.15s ease;
    }
    .refresh-btn:hover { color: var(--text); border-color: var(--border); }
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
      border: 1px solid rgba(255, 255, 255, 0.08);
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
      gap: 8px;
      width: 100%;
      padding: 15px 18px;
      border-radius: 14px;
      border: none;
      background: linear-gradient(135deg, var(--accent-2), var(--accent));
      color: #fff;
      font-weight: 600;
      font-size: 15px;
      text-decoration: none;
      cursor: pointer;
      transition: transform 0.12s ease, opacity 0.12s ease;
    }
    .btn:hover { opacity: 0.94; transform: translateY(-1px); }
    .btn:active { transform: translateY(0); }
    .btn[aria-busy="true"] { opacity: 0.85; cursor: progress; }
    .progress-wrap {
      display: none;
      margin-top: 10px;
      background: rgba(255, 255, 255, 0.06);
      border-radius: 99px;
      height: 6px;
      overflow: hidden;
    }
    .progress-wrap.visible { display: block; }
    .progress-bar {
      height: 100%;
      width: 0%;
      background: linear-gradient(90deg, var(--accent), var(--emerald));
      transition: width 0.12s linear;
    }
    .actions-secondary {
      display: flex;
      justify-content: center;
      gap: 16px;
      margin-top: 12px;
      flex-wrap: wrap;
    }
    .link-btn {
      background: none;
      border: none;
      padding: 4px 2px;
      color: #c4b5fd;
      font-size: 12.5px;
      text-decoration: none;
      cursor: pointer;
    }
    .link-btn:hover { text-decoration: underline; color: #fff; }
    .status {
      margin: 10px 0 0;
      min-height: 18px;
      font-size: 12.5px;
      text-align: center;
      color: var(--emerald);
    }
    .status.error { color: #f87171; }
    .note {
      margin: 12px 0 0;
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
      <div class="title-wrap">
        <div class="title-row">
          <h1 id="release-title">Cel.Cellium ${escapeHtml(release.versionName)}</h1>
          <button id="refresh-btn" class="refresh-btn" type="button" aria-label="Check latest APK">Refresh</button>
        </div>
        <p class="sub">Signed Native Android Release (arm64-v8a)</p>
      </div>
    </div>

    <div class="meta">
      <div class="tile">
        <div class="label">Version Code</div>
        <div class="val" id="meta-version-code">${escapeHtml(release.versionCode)}</div>
      </div>
      <div class="tile">
        <div class="label">Package Size</div>
        <div class="val" id="meta-size">${escapeHtml(release.sizeFormatted)}</div>
      </div>
      <div class="tile full">
        <div class="label">Application ID</div>
        <div class="val" id="meta-app-id">${escapeHtml(release.applicationId)}</div>
      </div>
      ${release.sha256 ? `<div class="tile full"><div class="label">SHA-256</div><div class="val" id="meta-sha" title="${escapeHtml(release.sha256)}">${escapeHtml(shortSha)}</div></div>` : ''}
    </div>

    <div id="download-area">
      ${hasApk
        ? `<a id="download-btn" class="btn" href="${downloadHref}" download="${escapeHtml(release.filename)}">Download ${escapeHtml(release.filename)}</a>
           <div id="progress-wrap" class="progress-wrap" role="progressbar" aria-valuemin="0" aria-valuemax="100" aria-valuenow="0">
             <div id="progress-bar" class="progress-bar"></div>
           </div>
           <div class="actions-secondary">
             <a id="direct-link" class="link-btn" href="/download" download="${escapeHtml(release.filename)}">Direct /download link</a>
             <button id="copy-link-btn" class="link-btn" type="button">Copy download URL</button>
           </div>
           <p id="download-status" class="status" aria-live="polite"></p>`
        : `<p class="note">No APK found in /apk yet.</p>`}
    </div>

    <p class="note">Install directly on Android 8.0+ (API 26–36). Signed with APK Signature Scheme v2.</p>
  </main>

  <script>
    (function () {
      let currentFilename = ${JSON.stringify(release.filename)};
      let currentHref = ${JSON.stringify(downloadHref)};
      let downloading = false;

      const btn = document.getElementById('download-btn');
      const progressWrap = document.getElementById('progress-wrap');
      const progressBar = document.getElementById('progress-bar');
      const statusEl = document.getElementById('download-status');
      const copyBtn = document.getElementById('copy-link-btn');
      const refreshBtn = document.getElementById('refresh-btn');

      function setStatus(msg, isError) {
        if (!statusEl) return;
        statusEl.textContent = msg || '';
        statusEl.className = isError ? 'status error' : 'status';
      }

      async function syncLatestMetadata() {
        try {
          const resp = await fetch('/api/release', { cache: 'no-store' });
          if (!resp.ok) return;
          const rel = await resp.json();
          if (!rel.hasApk) return;
          currentFilename = rel.filename;
          currentHref = '/apk/' + encodeURIComponent(rel.filename);
          const titleEl = document.getElementById('release-title');
          const vcEl = document.getElementById('meta-version-code');
          const sizeEl = document.getElementById('meta-size');
          const appEl = document.getElementById('meta-app-id');
          const shaEl = document.getElementById('meta-sha');
          if (titleEl) titleEl.textContent = 'Cel.Cellium ' + rel.versionName;
          if (vcEl) vcEl.textContent = rel.versionCode;
          if (sizeEl) sizeEl.textContent = rel.sizeFormatted;
          if (appEl) appEl.textContent = rel.applicationId;
          if (shaEl && rel.sha256) {
            shaEl.textContent = rel.sha256.slice(0, 16) + '…' + rel.sha256.slice(-12);
            shaEl.title = rel.sha256;
          }
          if (btn && !downloading) {
            btn.href = currentHref;
            btn.setAttribute('download', currentFilename);
            btn.textContent = 'Download ' + currentFilename;
          }
          const direct = document.getElementById('direct-link');
          if (direct) direct.setAttribute('download', currentFilename);
        } catch (_) {}
      }

      if (refreshBtn) {
        refreshBtn.addEventListener('click', async () => {
          refreshBtn.textContent = 'Checking…';
          await syncLatestMetadata();
          refreshBtn.textContent = 'Refresh';
          setStatus('Synced with latest build in /apk.', false);
        });
      }

      if (copyBtn) {
        copyBtn.addEventListener('click', async () => {
          const fullUrl = new URL('/download', window.location.origin).toString();
          try {
            await navigator.clipboard.writeText(fullUrl);
            setStatus('Copied direct APK link to clipboard.', false);
          } catch (_) {
            setStatus(fullUrl, false);
          }
        });
      }

      if (btn) {
        btn.addEventListener('click', async (event) => {
          event.preventDefault();
          if (downloading) return;
          downloading = true;
          btn.setAttribute('aria-busy', 'true');
          const originalLabel = 'Download ' + currentFilename;
          btn.textContent = 'Downloading 0%…';
          if (progressWrap) progressWrap.classList.add('visible');
          if (progressBar) progressBar.style.width = '0%';
          setStatus('Fetching signed APK…', false);

          try {
            const resp = await fetch(currentHref + '?t=' + Date.now(), { cache: 'no-store' });
            if (!resp.ok) throw new Error('HTTP ' + resp.status);
            const total = Number(resp.headers.get('content-length') || 0);
            const reader = resp.body && resp.body.getReader ? resp.body.getReader() : null;
            const chunks = [];
            let loaded = 0;

            if (reader) {
              while (true) {
                const { done, value } = await reader.read();
                if (done) break;
                chunks.push(value);
                loaded += value.byteLength;
                if (total > 0) {
                  const pct = Math.min(100, Math.round((loaded / total) * 100));
                  btn.textContent = 'Downloading ' + pct + '%…';
                  if (progressBar) progressBar.style.width = pct + '%';
                  if (progressWrap) progressWrap.setAttribute('aria-valuenow', String(pct));
                }
              }
            } else {
              const buf = await resp.arrayBuffer();
              chunks.push(buf);
              loaded = buf.byteLength;
            }

            const blob = new Blob(chunks, { type: 'application/vnd.android.package-archive' });
            const blobUrl = URL.createObjectURL(blob);
            const a = document.createElement('a');
            a.href = blobUrl;
            a.download = currentFilename;
            a.style.display = 'none';
            document.body.appendChild(a);
            a.click();
            a.remove();
            setTimeout(() => URL.revokeObjectURL(blobUrl), 60000);

            if (progressBar) progressBar.style.width = '100%';
            btn.textContent = 'Downloaded ' + currentFilename;
            setStatus('APK ready (' + (loaded / (1024 * 1024)).toFixed(2) + ' MB). Check your browser downloads!', false);
            setTimeout(() => {
              btn.textContent = originalLabel;
            }, 3500);
          } catch (err) {
            setStatus('Streamed download blocked; trying direct download…', true);
            window.location.assign(currentHref);
            btn.textContent = originalLabel;
          } finally {
            downloading = false;
            btn.removeAttribute('aria-busy');
          }
        });
      }
    })();
  </script>
</body>
</html>`;
}

function sendApkResponse(req, res, fileInfo) {
  const stat = fs.statSync(fileInfo.fullPath);
  const totalSize = stat.size;
  const encodedName = encodeURIComponent(fileInfo.filename);
  const commonHeaders = {
    'Content-Type': 'application/vnd.android.package-archive',
    'Content-Disposition': `attachment; filename="${fileInfo.filename}"; filename*=UTF-8''${encodedName}`,
    'Accept-Ranges': 'bytes',
    'Cache-Control': 'no-store',
    'X-Content-Type-Options': 'nosniff',
  };

  if (req.method === 'HEAD') {
    res.writeHead(200, { ...commonHeaders, 'Content-Length': totalSize });
    res.end();
    return;
  }

  const range = parseByteRange(req.headers.range, totalSize);
  if (range) {
    const chunkSize = range.end - range.start + 1;
    res.writeHead(206, {
      ...commonHeaders,
      'Content-Range': `bytes ${range.start}-${range.end}/${totalSize}`,
      'Content-Length': chunkSize,
    });
    fs.createReadStream(fileInfo.fullPath, { start: range.start, end: range.end }).pipe(res);
    return;
  }

  res.writeHead(200, { ...commonHeaders, 'Content-Length': totalSize });
  fs.createReadStream(fileInfo.fullPath).pipe(res);
}

const server = http.createServer((req, res) => {
  const rawUrl = (req.url || '/').split('?')[0];
  let urlPath = '/';
  try {
    urlPath = decodeURIComponent(rawUrl);
  } catch {
    res.writeHead(400, { 'Content-Type': 'text/plain' });
    res.end('Bad Request');
    return;
  }

  if (urlPath === '/health' || urlPath === '/api/release') {
    const rel = discoverLatestRelease(ROOT);
    const payload = {
      ok: true,
      hasApk: rel.hasApk,
      filename: rel.filename,
      versionName: rel.versionName,
      versionCode: rel.versionCode,
      applicationId: rel.applicationId,
      sizeBytes: rel.sizeBytes,
      sizeFormatted: rel.sizeFormatted,
      sha256: rel.sha256,
      updatedAtIso: rel.updatedAtIso,
      downloadUrl: rel.hasApk ? `/apk/${encodeURIComponent(rel.filename)}` : null,
    };
    res.writeHead(200, {
      'Content-Type': 'application/json; charset=utf-8',
      'Cache-Control': 'no-store',
    });
    res.end(JSON.stringify(payload));
    return;
  }

  if (urlPath === '/icon.png') {
    const iconPath = path.join(ROOT, 'icon.png');
    if (fs.existsSync(iconPath)) {
      res.writeHead(200, {
        'Content-Type': 'image/png',
        'Cache-Control': 'public, max-age=3600',
      });
      if (req.method === 'HEAD') {
        res.end();
      } else {
        fs.createReadStream(iconPath).pipe(res);
      }
      return;
    }
  }

  if (urlPath === '/download' || urlPath.startsWith('/apk/')) {
    const resolved = resolveDownloadableApk(ROOT, urlPath);
    if (resolved) {
      sendApkResponse(req, res, resolved);
      return;
    }
    res.writeHead(404, { 'Content-Type': 'text/plain; charset=utf-8' });
    res.end('APK not found');
    return;
  }

  const html = renderHtml(discoverLatestRelease(ROOT));
  res.writeHead(200, {
    'Content-Type': 'text/html; charset=utf-8',
    'Cache-Control': 'no-store',
  });
  if (req.method === 'HEAD') {
    res.end();
  } else {
    res.end(html);
  }
});

server.listen(PORT, '0.0.0.0', () => {
  console.log(`Cellium Android release server running at http://0.0.0.0:${PORT}`);
});
