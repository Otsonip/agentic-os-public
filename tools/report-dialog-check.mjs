// Drives the Ctrl+K report dialog end to end in a real browser: open → fill → attach picture →
// drag a box → send → read the stored report back.
//
//   node tools/report-dialog-check.mjs http://localhost:8099
//
// The region is the interesting part: it is drawn in screen pixels and must be stored in image
// pixels, so the check compares the two after a real drag instead of trusting the arithmetic.
import { spawn } from 'node:child_process';
import { mkdtempSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

const BASE = process.argv[2] || 'http://localhost:8099';
const PORT = 9343;
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

// An 800x600 image, built in the page: big enough that the canvas is *scaled* (640 px wide), which is
// the case that actually tests the coordinate maths. A 2x2 image would pass with scale === 1 and
// prove nothing about the conversion the dialog performs.
const IMG_W = 800;
const IMG_H = 600;

const chrome = spawn('C:/Program Files/Google/Chrome/Application/chrome.exe',
  ['--headless=new', '--disable-gpu', '--hide-scrollbars', '--no-first-run', '--window-size=1280,900',
    `--remote-debugging-port=${PORT}`, `--user-data-dir=${mkdtempSync(join(tmpdir(), 'dlg-'))}`, 'about:blank'],
  { stdio: 'ignore' });

const report = { base: BASE, checks: {}, id: null, stored: null, errors: [] };

class Cdp {
  constructor(ws) {
    this.ws = ws; this.id = 0; this.p = new Map(); this.h = new Map();
    ws.onmessage = (e) => {
      const m = JSON.parse(e.data);
      if (m.id && this.p.has(m.id)) {
        const x = this.p.get(m.id); this.p.delete(m.id);
        m.error ? x.rej(new Error(JSON.stringify(m.error))) : x.res(m.result);
      } else if (m.method) (this.h.get(m.method) || []).forEach((f) => f(m.params));
    };
  }
  send(method, params = {}) {
    const id = ++this.id; this.ws.send(JSON.stringify({ id, method, params }));
    return new Promise((res, rej) => this.p.set(id, { res, rej }));
  }
}

try {
  let ready = false;
  for (let i = 0; i < 120; i++) {
    try { if ((await fetch(BASE + '/')).ok) { ready = true; break; } } catch {}
    await sleep(500);
  }
  if (!ready) throw new Error(`${BASE} did not answer`);

  for (let i = 0; i < 120; i++) {
    try { if ((await fetch(`http://127.0.0.1:${PORT}/json/version`)).ok) break; } catch {}
    await sleep(150);
  }
  const list = await (await fetch(`http://127.0.0.1:${PORT}/json/list`)).json();
  const ws = new WebSocket(list.find((t) => t.type === 'page').webSocketDebuggerUrl);
  await new Promise((res, rej) => { ws.onopen = res; ws.onerror = rej; });
  const cdp = new Cdp(ws);
  await cdp.send('Runtime.enable');
  await cdp.send('Page.enable');

  const ev = async (expr) => {
    const r = await cdp.send('Runtime.evaluate', { expression: expr, returnByValue: true, awaitPromise: true });
    if (r.exceptionDetails) throw new Error(r.exceptionDetails.exception?.description || r.exceptionDetails.text);
    return r.result.value;
  };
  const until = async (expr, label, tries = 120) => {
    for (let i = 0; i < tries; i++) {
      try { if (await ev(expr)) return true; } catch {}
      await sleep(300);
    }
    throw new Error('timed out waiting for ' + label);
  };

  await cdp.send('Page.navigate', { url: BASE + '/' });
  await until(`document.readyState === 'complete' && !!window.openReportDialog`, 'scripts');
  await sleep(300);

  // 1. open from the palette, the way a person would
  await ev(`(() => { window.openPalette(); return true; })()`);
  await until(`!document.getElementById('palette').hidden`, 'palette open');
  await ev(`(() => { const i = document.getElementById('palette-input');
      i.value = 'report'; i.dispatchEvent(new Event('input', { bubbles: true }));
      const li = document.querySelector('#palette-list li[data-action="bug"]'); if (li) li.click();
      return true; })()`);
  await until(`!document.getElementById('report-overlay').hidden`, 'dialog open');
  report.checks.openedFromPalette = true;

  // 2. fill the two fields a person has to fill
  await ev(`(() => {
      document.getElementById('report-title').value = 'report-dialog-check: nappi kateissa';
      document.getElementById('report-body').value = 'Automaattinen tarkistus dialogille.';
      return true; })()`);

  // 3. attach a picture through the file input, as if the user picked one
  await ev(`(async () => {
      const c = document.createElement('canvas');
      c.width = ${IMG_W}; c.height = ${IMG_H};
      const ctx = c.getContext('2d');
      ctx.fillStyle = '#1d1d24'; ctx.fillRect(0, 0, ${IMG_W}, ${IMG_H});
      ctx.fillStyle = '#e11d48'; ctx.fillRect(40, 40, 300, 160);
      const blob = await new Promise((res) => c.toBlob(res, 'image/png'));
      const dt = new DataTransfer();
      dt.items.add(new File([blob], 'shot.png', { type: 'image/png' }));
      const input = document.getElementById('report-file');
      input.files = dt.files;
      input.dispatchEvent(new Event('change', { bubbles: true }));
      return true; })()`);
  await until(`document.getElementById('report-canvas').dataset.ready === '1'`, 'image on canvas');
  report.checks.imageAttached = true;

  // 4. drag a box, then read back both numbers: canvas pixels and stored image pixels
  const drag = await ev(`(() => {
      const c = document.getElementById('report-canvas');
      const r = c.getBoundingClientRect();
      const x0 = r.left + 5, y0 = r.top + 5, x1 = r.left + 65, y1 = r.top + 45;
      function fire(type, x, y) {
        c.dispatchEvent(new MouseEvent(type, { bubbles: true, clientX: x, clientY: y }));
      }
      fire('mousedown', x0, y0); fire('mousemove', x1, y1); fire('mouseup', x1, y1);
      return { canvasW: c.width, canvasH: c.height }; })()`);
  report.drag = drag;

  // Optional: a picture of the dialog itself, for review and for the manual.
  const shotArg = process.argv.find((a) => a.startsWith('--shot='));
  if (shotArg) {
    const png = await cdp.send('Page.captureScreenshot', { format: 'png' });
    writeFileSync(shotArg.split('=')[1], Buffer.from(png.data, 'base64'));
  }

  // 5. send it
  await ev(`document.getElementById('report-send').click()`);
  await until(`/Saved as rpt-/.test(document.getElementById('report-status').textContent)`, 'saved');
  const status = await ev(`document.getElementById('report-status').textContent`);
  report.id = (status.match(/rpt-[0-9-]+/) || [null])[0];
  report.checks.submitted = !!report.id;

  // 6. read it back through the API: the picture and the rectangle must have survived
  report.stored = await ev(`fetch('/api/reports/${report.id}').then(r => r.json())`);
  report.checks.hasShot = !!report.stored.shot;
  const region = report.stored.region;
  report.checks.hasRegion = !!region && region.w > 0 && region.h > 0;
  // Dragged 60x40 screen px on a 640-wide canvas holding an 800-wide image: scale = 0.8, so the
  // stored rectangle must be 75x50 image px. This is the one number that proves the conversion.
  const scale = Math.min(1, 640 / IMG_W);
  report.expected = { scale: scale, w: Math.round(60 / scale), h: Math.round(40 / scale) };
  report.checks.regionScaled = !!region
      && Math.abs(region.w - report.expected.w) <= 2
      && Math.abs(region.h - report.expected.h) <= 2;
  report.checks.titleStored = report.stored.title === 'report-dialog-check: nappi kateissa';
  report.checks.stateAttached = !!report.stored.run && report.stored.viewport.w > 0;
} catch (e) {
  report.errors.push(String(e && e.message ? e.message : e));
} finally {
  chrome.kill();
}
console.log(JSON.stringify(report, null, 2));
const failed = Object.entries(report.checks).filter(([, v]) => !v).map(([k]) => k);
if (failed.length || report.errors.length) {
  console.error('FAILED: ' + failed.join(', '));
  process.exit(1);
}
