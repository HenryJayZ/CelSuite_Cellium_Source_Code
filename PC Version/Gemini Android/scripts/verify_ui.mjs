/**
 * Autonomous Headless Playwright Verification Harness with Anti-Cheat Code Scanner
 * Designed for Google Antigravity Zero-APK Screenshot Verification Loop.
 */

import { chromium } from 'playwright';
import { spawn } from 'child_process';
import fs from 'fs';
import path from 'path';
import { fileURLToPath } from 'url';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const projectRoot = path.resolve(__dirname, '..');
const screenshotsDir = path.join(projectRoot, 'screenshots');

if (!fs.existsSync(screenshotsDir)) {
  fs.mkdirSync(screenshotsDir, { recursive: true });
}

// ── Pass 0: Automated Anti-Cheat Code Scanner ──────────────────────────────
console.log('🔍 [Pass 0] Running Anti-Cheat Code Scanner on src/...');

function scanSourceFiles(dir) {
  const files = fs.readdirSync(dir);
  for (const file of files) {
    const fullPath = path.join(dir, file);
    const stat = fs.statSync(fullPath);
    if (stat.isDirectory()) {
      scanSourceFiles(fullPath);
    } else if (file.endsWith('.ts') || file.endsWith('.tsx') || file.endsWith('.js') || file.endsWith('.jsx')) {
      const content = fs.readFileSync(fullPath, 'utf8');

      // Check forbidden patterns
      if (/console\.(error|warn)\s*=\s*\(\)\s*=>/i.test(content)) {
        throw new Error(`[ANTI-CHEAT TRIGGERED] Silencing console logs detected in ${fullPath}`);
      }
      if (/catch\s*\([^)]*\)\s*\{\s*\}/.test(content)) {
        throw new Error(`[ANTI-CHEAT TRIGGERED] Empty catch block detected in ${fullPath}`);
      }
      if (/@SuppressWarnings/i.test(content)) {
        throw new Error(`[ANTI-CHEAT TRIGGERED] @SuppressWarnings detected in ${fullPath}`);
      }
    }
  }
}

scanSourceFiles(path.join(projectRoot, 'src'));
console.log('✅ Anti-Cheat Scan Passed! Zero shortcuts, zero muted logs.');

// ── Pass 1: Launch Vite dev server ──────────────────────────────────────────
console.log('🚀 Launching Vite dev server...');
const viteProcess = spawn('npx', ['vite', '--port', '5173', '--strictPort'], {
  cwd: projectRoot,
  stdio: 'pipe',
  shell: true
});

let serverReady = false;
viteProcess.stdout.on('data', (data) => {
  const msg = data.toString();
  if (msg.includes('Local:') || msg.includes('5173')) {
    serverReady = true;
  }
});

for (let i = 0; i < 20; i++) {
  if (serverReady) break;
  await new Promise(r => setTimeout(r, 500));
}

console.log('📱 Connecting Playwright camera in Mobile Viewport (360x800, scale 2.0)...');

const browserPath = fs.existsSync('/usr/bin/brave-browser') ? '/usr/bin/brave-browser' : undefined;

const browser = await chromium.launch({
  headless: true,
  executablePath: browserPath,
  args: ['--no-sandbox', '--disable-setuid-sandbox', '--disable-gpu']
});

const context = await browser.newContext({
  viewport: { width: 360, height: 800 },
  deviceScaleFactor: 2,
  isMobile: true,
  hasTouch: true
});

const page = await context.newPage();

const testRuns = [
  { screen: 'chat', mood: 'happy', freezeTime: 1000, name: '01_main_welcome_orb.png' },
  { screen: 'chat', mood: 'happy', drawer: 'true', freezeTime: 1000, name: '02_left_drawer_open.png' },
  { screen: 'chat', mood: 'smug', editBubble: true, freezeTime: 1000, name: '03_chat_gaslight_editor.png' },
  { screen: 'chat', mood: 'baka', wakeRing: true, freezeTime: 1000, name: '04_chat_wake_ring.png' },
  { screen: 'arena', mood: 'angry', freezeTime: 1000, name: '05_arena_duel.png' },
  { screen: 'models', mood: 'thinking', freezeTime: 1000, name: '06_models_shield.png' },
  { screen: 'settings', mood: 'neutral', freezeTime: 1000, name: '07_settings.png' },
];

try {
  for (const t of testRuns) {
    let url = `http://localhost:5173/?screen=${t.screen}&mood=${t.mood}&freezeTime=${t.freezeTime}`;
    if (t.editBubble) url += '&editBubble=true';
    if (t.wakeRing) url += '&wakeRing=true';
    if (t.drawer) url += `&drawer=${t.drawer}`;

    console.log(`📸 Capturing ${t.name} -> ${url}`);
    await page.goto(url, { waitUntil: 'networkidle' });
    await page.waitForTimeout(350);

    const scrollWidth = await page.evaluate(() => document.documentElement.scrollWidth);
    if (scrollWidth > 360) {
      console.warn(`⚠️ Layout warning: document scrollWidth (${scrollWidth}) exceeds 360px viewport!`);
    }

    const outPath = path.join(screenshotsDir, t.name);
    await page.screenshot({ path: outPath });

    if (t.name === '01_main_welcome_orb.png') {
      fs.copyFileSync(outPath, path.join(screenshotsDir, 'latest.png'));
    }
  }

  console.log('🎉 All 1:1 mobile verification screenshots captured successfully!');
} finally {
  await browser.close();
  viteProcess.kill('SIGTERM');
  process.exit(0);
}
