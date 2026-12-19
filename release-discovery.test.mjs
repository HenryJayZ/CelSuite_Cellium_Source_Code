import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import {
  discoverLatestRelease,
  extractVersionFromFilename,
  formatBytes,
  parseLatestReleaseTxt,
  resolveDownloadableApk,
} from './release-discovery.mjs';

function makeTempProject() {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'cellium-hub-test-'));
  fs.mkdirSync(path.join(dir, 'apk'), { recursive: true });
  fs.mkdirSync(path.join(dir, 'app'), { recursive: true });
  return dir;
}

test('parses Key: Value LATEST_RELEASE.txt without misreading App line as filename', () => {
  const root = makeTempProject();
  const metaPath = path.join(root, 'apk', 'LATEST_RELEASE.txt');
  fs.writeFileSync(
    metaPath,
    [
      'App: Cel.Cellium',
      'Version: v2612.3.0 (versionCode 14)',
      'Package: CelSuite.HenryJayz.Cellium',
      'APK: Cel.Cellium-v2612.3.0-release.apk',
    ].join('\n'),
  );

  const parsed = parseLatestReleaseTxt(metaPath);
  assert.equal(parsed.filename, 'Cel.Cellium-v2612.3.0-release.apk');
  assert.equal(parsed.versionName, 'v2612.3.0');
  assert.equal(parsed.versionCode, '14');
  assert.equal(parsed.applicationId, 'CelSuite.HenryJayz.Cellium');
  fs.rmSync(root, { recursive: true, force: true });
});

test('discovers newest APK by mtime even if LATEST_RELEASE.txt is missing or outdated', () => {
  const root = makeTempProject();
  const oldApk = path.join(root, 'apk', 'Cel.Cellium-v2612.1.0-release.apk');
  const newApk = path.join(root, 'apk', 'Cel.Cellium-v2612.4.0-release.apk');
  fs.writeFileSync(oldApk, Buffer.from('PK\x03\x04old'));
  fs.writeFileSync(newApk, Buffer.from('PK\x03\x04newer-apk-content'));
  const now = Date.now() / 1000;
  fs.utimesSync(oldApk, now - 60, now - 60);
  fs.utimesSync(newApk, now, now);

  fs.writeFileSync(
    path.join(root, 'app', 'build.gradle.kts'),
    `defaultConfig {\n  applicationId = "CelSuite.HenryJayz.Cellium"\n  versionCode = 15\n  versionName = "v2612.4.0"\n}`,
  );

  const rel = discoverLatestRelease(root);
  assert.equal(rel.hasApk, true);
  assert.equal(rel.filename, 'Cel.Cellium-v2612.4.0-release.apk');
  assert.equal(rel.versionName, 'v2612.4.0');
  assert.equal(rel.versionCode, '15');
  assert.equal(rel.applicationId, 'CelSuite.HenryJayz.Cellium');
  assert.ok(rel.sizeBytes > 0);
  assert.equal(rel.sha256.length, 64);
  fs.rmSync(root, { recursive: true, force: true });
});

test('blocks directory traversal on /apk/ download routes and resolves /download', () => {
  const root = makeTempProject();
  const apkPath = path.join(root, 'apk', 'Cel.Cellium-v2612.3.0-release.apk');
  fs.writeFileSync(apkPath, Buffer.from('PK\x03\x04test-binary'));

  assert.equal(resolveDownloadableApk(root, '/apk/../../etc/passwd'), null);
  assert.equal(resolveDownloadableApk(root, '/apk/not-an-apk.txt'), null);
  const direct = resolveDownloadableApk(root, '/download');
  assert.ok(direct);
  assert.equal(direct.filename, 'Cel.Cellium-v2612.3.0-release.apk');
  const byName = resolveDownloadableApk(root, '/apk/Cel.Cellium-v2612.3.0-release.apk');
  assert.ok(byName);
  assert.equal(byName.fullPath, apkPath);
  fs.rmSync(root, { recursive: true, force: true });
});

test('extractVersionFromFilename and formatBytes handle edge cases cleanly', () => {
  assert.equal(extractVersionFromFilename('Cel.Cellium-v2612.3.0-release.apk'), 'v2612.3.0');
  assert.equal(extractVersionFromFilename('app-release.apk'), '');
  assert.equal(formatBytes(0), '-');
  assert.equal(formatBytes(NaN), '-');
  assert.equal(formatBytes(32505856), '31.00 MB');
});
