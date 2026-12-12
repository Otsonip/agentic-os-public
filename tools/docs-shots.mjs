// Capture the screenshots used by docs/manual/en/07-manual.md from the running app.
//
// Headless Chrome over CDP, same machinery as tools/trace-click-check.mjs. The app must be running
// with --agentic.auth.mode=dev (auto-login) because a manual screenshot should not show a password
// form, and the person taking it should not have to type one.
//
//   node tools/docs-shots.mjs http://localhost:8099 docs/manual/en/assets
import { spawn } from 'node:child_process';
import { existsSync, mkdtempSync, mkdirSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

const BASE = process.argv[2] || 'http://localhost:8099';
const OUT = process.argv[3] || 'docs/manual/en/assets';
const CHROME = [
  process.env.CHROME,
  'C:/Program Files/Google/Chrome/Application/chrome.exe',
  'C:/Program Files (x86)/Google/Chrome/Application/chrome.exe',
].filter(Boolean).find((p) => existsSync(p));
const PORT = Number(process.env.CDP_PORT || 9336);
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const report = { base: BASE, shots: [], errors: [] };

if (!CHROME) {
  console.log(JSON.stringify({ ...report, errors: ['chrome not found'] }, null, 2));
  process.exit(1);
}
mkdirSync(OUT, { recursive: true });

const profile = mkdtempSync(join(tmpdir(), 'cdp-shots-'));
const chrome = spawn(CHROME, ['--headless=new', '--disable-gpu', '--hide-scrollbars', '--no-first-run',
  '--window-size=1280,900', `--remote-debugging-port=${PORT}`, `--user-data-dir=${profile}`, 'about:blank'],
  { stdio: 'ignore' });

async function waitPort() {
  for (let i = 0; i < 120; i++) {
    try { if ((await fetch(`http://127.0.0.1:${PORT}/json/version`)).ok) return; } catch {}
    await sleep(150);
  }
  throw new Error('chrome did not open the debug port');
}

class Cdp {
  constructor(ws) {
    this.ws = ws; this.id = 0; this.pending = new Map(); this.handlers = new Map();
    ws.onmessage = (e) => {
      const m = JSON.parse(e.data);
      if (m.id && this.pending.has(m.id)) {
        const p = this.pending.get(m.id); this.pending.delete(m.id);
        m.error ? p.rej(new Error(JSON.stringify(m.error))) : p.res(m.result);
      } else if (m.method) (this.handlers.get(m.method) || []).forEach((f) => f(m.params));
    };
  }
  send(method, params = {}) {
    const id = ++this.id;
    this.ws.send(JSON.stringify({ id, method, params }));
    return new Promise((res, rej) => this.pending.set(id, { res, rej }));
  }
  on(method, fn) { const a = this.handlers.get(method) || []; a.push(fn); this.handlers.set(method, a); }
}

try {
  await waitPort();
  const list = await (await fetch(`http://127.0.0.1:${PORT}/json/list`)).json();
  const ws = new WebSocket(list.find((t) => t.type === 'page').webSocketDebuggerUrl);
  await new Promise((res, rej) => { ws.onopen = res; ws.onerror = rej; });
  const cdp = new Cdp(ws);
  await cdp.send('Runtime.enable');
  await cdp.send('Page.enable');
  await cdp.send('Emulation.setDeviceMetricsOverride',
    { width: 1280, height: 900, deviceScaleFactor: 1, mobile: false });
  cdp.on('Runtime.exceptionThrown', (p) => report.errors.push('exception: '
    + (p.exceptionDetails?.exception?.description || p.exceptionDetails?.text)));

  const ev = async (expr, awaitPromise = false) => {
    const r = await cdp.send('Runtime.evaluate', { expression: expr, returnByValue: true, awaitPromise });
    if (r.exceptionDetails) throw new Error(r.exceptionDetails.text + ' ' + (r.exceptionDetails.exception?.description || ''));
    return r.result.value;
  };
  const goto = async (path) => {
    const loaded = new Promise((res) => cdp.on('Page.loadEventFired', res));
    await cdp.send('Page.navigate', { url: BASE + path });
    await loaded;
    await sleep(700);
  };
  const shot = async (name, full = false) => {
    let params = { format: 'png' };
    if (full) {
      const m = await cdp.send('Page.getLayoutMetrics');
      const h = Math.min(Math.ceil(m.cssContentSize.height), 2400);
      params = { format: 'png', captureBeyondViewport: true,
        clip: { x: 0, y: 0, width: 1280, height: h, scale: 1 } };
    }
    const r = await cdp.send('Page.captureScreenshot', params);
    writeFileSync(join(OUT, name), Buffer.from(r.data, 'base64'));
    report.shots.push(name);
  };

  // 0. dev auto-login gives a session on the first request; the CSRF cookie comes with it.
  await goto('/');
  const csrf = await ev(`(document.cookie.match(/(?:^|;\\s*)XSRF-TOKEN=([^;]+)/)||[])[1] || ''`);

  // 1. A real workflow run, so the artifact and agent pages have something true to show.
  const run = await ev(`fetch('/api/workflow/run?name=agentic-os-build', {method:'POST',
      headers:{'X-XSRF-TOKEN': decodeURIComponent('${csrf}')}}).then(r => r.status + ' ' + '')`, true);
  report.run = run;
  await sleep(500);

  // 2. The chat: home, then the conversation the home form opens.
  await goto('/');
  await shot('01-home.png');
  const arrived = new Promise((res) => cdp.on('Page.loadEventFired', res));
  await ev(`document.querySelector('form').requestSubmit()`);
  await arrived;
  await sleep(900);
  report.chatUrl = await ev('location.pathname');
  await shot('02-chat-empty.png');
  await ev(`(() => { const t = document.querySelector('#composer textarea');
      t.value = 'Näytä huoltajuusgraafi ja kerro missä pullonkaula on.';
      t.dispatchEvent(new Event('input', {bubbles:true}));
      document.querySelector('#composer').requestSubmit(); return true; })()`);
  for (let i = 0; i < 60; i++) {
    if (await ev(`document.querySelectorAll('#history .bubble.from-agent').length > 0`)) break;
    await sleep(500);
  }
  await sleep(1200);
  await shot('03-answer.png', true);

  // 3. The pages that are the platform rather than the conversation.
  await goto('/artifacts');
  await shot('04-artifacts.png', true);
  await goto('/agents');
  await shot('05-agents.png');
  await goto('/coord');
  await shot('06-coord.png');
  await goto('/docs');
  await shot('07-docs.png');

  // 4. A share link, created through the API and opened the way a colleague would.
  const share = await ev(`fetch('/api/view/share', {method:'POST',
      headers:{'X-XSRF-TOKEN': decodeURIComponent('${csrf}')}}).then(r => r.json())`, true);
  report.share = share;
  if (share && share.url) {
    await goto(share.url);
    await shot('08-shared.png');
  }
} catch (e) {
  report.errors.push(String(e && e.message ? e.message : e));
} finally {
  chrome.kill();
}

console.log(JSON.stringify(report, null, 2));
process.exit(report.errors.length ? 1 : 0);
