import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';

const shaCache = new Map();

export function formatBytes(bytes) {
  if (!Number.isFinite(bytes) || bytes <= 0) return '—';
  if (bytes < 1024 * 1024) {
    return `${(bytes / 1024).toFixed(1)} KB`;
  }
  return `${(bytes / (1024 * 1024)).toFixed(2)} MB`;
}

export function computeFileSha256(filePath) {
  const stat = fs.statSync(filePath);
  const cacheKey = `${filePath}:${stat.size}:${stat.mtimeMs}`;
  const cached = shaCache.get(cacheKey);
  if (cached) return cached;

  const hash = crypto.createHash('sha256');
  const fd = fs.openSync(filePath, 'r');
  const buf = Buffer.allocUnsafe(1024 * 1024);
  try {
    while (true) {
      const bytesRead = fs.readSync(fd, buf, 0, buf.length, null);
      if (bytesRead <= 0) break;
      hash.update(buf.subarray(0, bytesRead));
    }
  } finally {
    fs.closeSync(fd);
  }
  const digest = hash.digest('hex');
  if (shaCache.size > 16) shaCache.clear();
  shaCache.set(cacheKey, digest);
  return digest;
}

export function parseGradleMetadata(gradlePath) {
  const out = { versionName: '', versionCode: '', applicationId: '' };
  if (!fs.existsSync(gradlePath)) return out;
  const text = fs.readFileSync(gradlePath, 'utf8');
  const vn = text.match(/versionName\s*=\s*"([^"]+)"/);
  const vc = text.match(/versionCode\s*=\s*(\d+)/);
  const appId = text.match(/applicationId\s*=\s*"([^"]+)"/);
  if (vn) out.versionName = vn[1].trim();
  if (vc) out.versionCode = vc[1].trim();
  if (appId) out.applicationId = appId[1].trim();
  return out;
}

export function parseLatestReleaseTxt(metaPath) {
  const out = {
    filename: '',
    versionName: '',
    versionCode: '',
    applicationId: '',
    sizeBytes: 0,
    sha256: '',
  };
  if (!fs.existsSync(metaPath)) return out;
  const lines = fs
    .readFileSync(metaPath, 'utf8')
    .split(/\r?\n/)
    .map((l) => l.trim())
    .filter(Boolean);

  for (const line of lines) {
    // Bare .apk filename on a line
    if (!line.includes('=') && !line.includes(':') && line.toLowerCase().endsWith('.apk')) {
      out.filename = path.basename(line);
      continue;
    }

    const eqIdx = line.indexOf('=');
    const colIdx = line.indexOf(':');
    const sepIdx =
      eqIdx > 0 && colIdx > 0 ? Math.min(eqIdx, colIdx) : eqIdx > 0 ? eqIdx : colIdx;
    if (sepIdx <= 0) continue;

    const key = line.slice(0, sepIdx).trim().toLowerCase();
    const val = line.slice(sepIdx + 1).trim();
    if (!val) continue;

    if (key === 'apk' || key === 'file' || key === 'filename') {
      if (val.toLowerCase().endsWith('.apk')) {
        out.filename = path.basename(val);
      }
    } else if (key === 'versionname') {
      out.versionName = val;
    } else if (key === 'version') {
      // Handles "v2612.3.0 (versionCode 14)" or "v2612.3.0"
      const m = val.match(/^([^\s(]+)(?:\s*\((?:versionCode|code)\s*(\d+)\))?/i);
      if (m) {
        out.versionName = m[1].trim();
        if (m[2]) out.versionCode = m[2].trim();
      } else {
        out.versionName = val;
      }
    } else if (key === 'versioncode' || key === 'code') {
      out.versionCode = val.replace(/[^\d]/g, '') || val;
    } else if (key === 'applicationid' || key === 'package') {
      out.applicationId = val;
    } else if (key === 'sizebytes') {
      out.sizeBytes = Number(val) || 0;
    } else if (key === 'sha256') {
      out.sha256 = val;
    }
  }
  return out;
}

export function extractVersionFromFilename(filename) {
  if (!filename) return '';
  const m = filename.match(/(v\d+(?:\.\d+)+)/i);
  return m ? m[1] : '';
}

function listApkCandidates(dirPath) {
  if (!dirPath || !fs.existsSync(dirPath)) return [];
  return fs
    .readdirSync(dirPath)
    .filter((f) => f.toLowerCase().endsWith('.apk'))
    .map((name) => {
      const fullPath = path.join(dirPath, name);
      try {
        const stat = fs.statSync(fullPath);
        if (!stat.isFile() || stat.size <= 0) return null;
        return { name, fullPath, size: stat.size, mtimeMs: stat.mtimeMs };
      } catch {
        return null;
      }
    })
    .filter(Boolean)
    .sort((a, b) => b.mtimeMs - a.mtimeMs || b.name.localeCompare(a.name));
}

/**
 * Always discovers the real newest APK on disk (checking `apk/` first, then
 * `app/build/outputs/apk/release/` as fallback) and merges live metadata from
 * `LATEST_RELEASE.txt`, the APK filename, and `app/build.gradle.kts`.
 */
export function discoverLatestRelease(rootDir) {
  const apkDir = path.join(rootDir, 'apk');
  const buildReleaseDir = path.join(rootDir, 'app', 'build', 'outputs', 'apk', 'release');
  const metaPath = path.join(apkDir, 'LATEST_RELEASE.txt');
  const gradlePath = path.join(rootDir, 'app', 'build.gradle.kts');

  const meta = parseLatestReleaseTxt(metaPath);
  const gradle = parseGradleMetadata(gradlePath);

  const apkDirCandidates = listApkCandidates(apkDir);
  const buildCandidates = listApkCandidates(buildReleaseDir);

  let chosen = null;

  // Prefer newest real APK in apk/ (or explicitly referenced existing APK in LATEST_RELEASE.txt if it is newest)
  if (apkDirCandidates.length > 0) {
    chosen = apkDirCandidates[0];
    if (meta.filename) {
      const explicit = apkDirCandidates.find((c) => c.name === meta.filename);
      if (explicit && explicit.mtimeMs >= chosen.mtimeMs - 2000) {
        chosen = explicit;
      }
    }
  } else if (buildCandidates.length > 0) {
    chosen = buildCandidates[0];
  }

  const filename = chosen ? chosen.name : '';
  const fullPath = chosen ? chosen.fullPath : '';
  const sizeBytes = chosen ? chosen.size : 0;
  const updatedAtIso = chosen ? new Date(chosen.mtimeMs).toISOString() : '';

  const versionFromName = extractVersionFromFilename(filename);
  const versionName =
    versionFromName || gradle.versionName || meta.versionName || 'Latest Release';
  const versionCode = gradle.versionCode || meta.versionCode || '—';
  const applicationId =
    gradle.applicationId || meta.applicationId || 'CelSuite.HenryJayz.Cellium';

  const sha256 = fullPath ? computeFileSha256(fullPath) : '';

  return {
    hasApk: Boolean(chosen),
    filename,
    fullPath,
    versionName,
    versionCode,
    applicationId,
    sizeBytes,
    sizeFormatted: formatBytes(sizeBytes),
    sha256,
    updatedAtIso,
  };
}

/**
 * Safely resolves a requested APK filename inside `apk/` or the active latest release path,
 * preventing directory traversal attacks.
 */
export function resolveDownloadableApk(rootDir, requestedUrlPath) {
  const latest = discoverLatestRelease(rootDir);
  if (requestedUrlPath === '/download' || requestedUrlPath === '/apk/latest.apk') {
    return latest.hasApk ? { filename: latest.filename, fullPath: latest.fullPath } : null;
  }

  if (!requestedUrlPath.startsWith('/apk/')) return null;
  const rawSegment = requestedUrlPath.slice('/apk/'.length);
  if (!rawSegment || rawSegment.includes('/') || rawSegment.includes('\\') || rawSegment.includes('..')) {
    return null;
  }
  const safeName = path.basename(rawSegment);
  if (!safeName.toLowerCase().endsWith('.apk')) return null;

  const apkDir = path.resolve(rootDir, 'apk');
  const candidate = path.resolve(apkDir, safeName);
  if (candidate.startsWith(apkDir + path.sep) && fs.existsSync(candidate) && fs.statSync(candidate).isFile()) {
    return { filename: safeName, fullPath: candidate };
  }

  // Fallback to latest if requested filename matches latest (e.g. served from build outputs)
  if (latest.hasApk && latest.filename === safeName && fs.existsSync(latest.fullPath)) {
    return { filename: latest.filename, fullPath: latest.fullPath };
  }

  return null;
}
