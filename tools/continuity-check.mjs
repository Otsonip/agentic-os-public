// L-01 browser evidence: close the tab, restart the app, come back — same version, same state,
// and no new version on the timeline.
//
//   node tools/continuity-check.mjs before <snapshot.json> [url]
//   # restart the app
//   node tools/continuity-check.mjs after  <snapshot.json> [url]
//
// "before" also writes real interaction state through the view's own event channel
// (POST /api/view/<id>/events), so the comparison is about state, not an empty map.
// Exit 0 = every check passed.
import { spawn } from 'node:child_process';
import { existsSync, mkdtempSync, readFileSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

const [mode, snapPath, urlArg] = process.argv.slice(2);
const URL_ = urlArg || 'http://localhost:8088/view/scenario-huoltajuus';
const CHROME = [process.env.CHROME, 'C:/Program Files/Google/Chrome/Application/chrome.exe',
  'C:/Program Files (x86)/Google/Chrome/Application/chrome.exe'].filter(Boolean).find(p => existsSync(p));
const PORT = Number(process.env.CDP_PORT || 9335);
const profile = mkdtempSync(join(tmpdir(), 'cdp-cont-'));
const sleep = (ms) => new Promise(r => setTimeout(r, ms));
const report = { mode, url: URL_, ok: false, checks: [], errors: [] };

if (!['before', 'after'].includes(mode) || !snapPath) {
  console.log('usage: node tools/continuity-check.mjs before|after <snapshot.json> [url]');
  process.exit(2);
}
if (!CHROME) { console.log(JSON.stringify({ ...report, errors: ['chrome not found — set CHROME'] }, null, 2)); process.exit(1); }

const chrome = spawn(CHROME, ['--headless=new', '--disable-gpu', '--no-first-run',
  `--remote-debugging-port=${PORT}`, `--user-data-dir=${profile}`, 'about:blank'], { stdio: 'ignore' });

class Cdp {
  constructor(ws) {
    this.ws = ws; this.id = 0; this.pending = new Map(); this.handlers = new Map();
    ws.onmessage = (e) => {
      const m = JSON.parse(e.data);
      if (m.id && this.pending.has(m.id)) { const p = this.pending.get(m.id); this.pending.delete(m.id);
        m.error ? p.rej(new Error(JSON.stringify(m.error))) : p.res(m.result); }
      else if (m.method) (this.handlers.get(m.method) || []).forEach(f => f(m.params));
    };
  }
  send(method, params = {}) { const id = ++this.id; this.ws.send(JSON.stringify({ id, method, params }));
    return new Promise((res, rej) => this.pending.set(id, { res, rej })); }
  on(method, fn) { const a = this.handlers.get(method) || []; a.push(fn); this.handlers.set(method, a); }
}

try {
  for (let i = 0; i < 120; i++) {
    try { if ((await fetch(`http://127.0.0.1:${PORT}/json/version`)).ok) break; } catch {}
    await sleep(150);
  }
  const list = await (await fetch(`http://127.0.0.1:${PORT}/json/list`)).json();
  const ws = new WebSocket(list.find(t => t.type === 'page').webSocketDebuggerUrl);
  await new Promise((res, rej) => { ws.onopen = res; ws.onerror = rej; });
  const cdp = new Cdp(ws);
  await cdp.send('Runtime.enable'); await cdp.send('Page.enable');
  cdp.on('Runtime.exceptionThrown', p => report.errors.push('exception: ' + (p.exceptionDetails?.exception?.description || p.exceptionDetails?.text)));

  const loaded = new Promise(res => cdp.on('Page.loadEventFired', res));
  await cdp.send('Page.navigate', { url: URL_ });
  await loaded;

  const ev = async (expr, await_ = false) => {
    const r = await cdp.send('Runtime.evaluate', { expression: expr, returnByValue: true, awaitPromise: await_ });
    if (r.exceptionDetails) throw new Error(r.exceptionDetails.text + ' ' + (r.exceptionDetails.exception?.description || ''));
    return r.result.value;
  };

  const viewId = await ev(`document.querySelector('.version-bar')?.getAttribute('data-view') || ''`);
  if (!viewId) throw new Error('no .version-bar[data-view] on the page');

  // The bar syncs its chips from /versions after mount; wait for a real status line.
  let status = '';
  for (let i = 0; i < 100 && !/v\d+/.test(status); i++) { await sleep(100); status = await ev(`document.querySelector('.vb-status')?.textContent.trim() || ''`); }

  const api = (path, init) => ev(`(async () => {
    const m = document.cookie.match(/XSRF-TOKEN=([^;]+)/);
    const token = m ? decodeURIComponent(m[1]) : '';
    const r = await fetch('${path}', Object.assign({ headers: { 'Content-Type': 'application/json', 'X-XSRF-TOKEN': token } }, ${JSON.stringify(init || {})}));
    return { status: r.status, body: r.status === 200 ? await r.json() : await r.text() };
  })()`, true);

  const readVersions = async () => (await api(`/api/view/${viewId}/versions`)).body;

  if (mode === 'before') {
    // Real state, through the same channel a generated button uses.
    const write = await api(`/api/view/${viewId}/events`, {
      method: 'POST',
      body: JSON.stringify({ action: 'set', inputs: { team_n1: 3, team_n2: 0, team_n3: 2 } }),
    });
    report.checks.push({ name: 'state written through the event channel', pass: write.status === 200, got: write.status });
  }

  const versions = await readVersions();
  const surface = await ev(`(() => { const s = document.querySelector('#surface'); if (!s) return null;
    const t = s.innerText.replace(/\\s+/g, ' ').trim();
    // The view prints the render's own duration (e.g. "AJOAIKA 8.0ms"); it is measured per render,
    // so it is excluded from the stability hash and reported separately.
    const stable = t.replace(/\\d+(?:\\.\\d+)?\\s*ms/g, '<ms>');
    let h = 0; for (let i = 0; i < stable.length; i++) { h = (h * 31 + stable.charCodeAt(i)) | 0; }
    const dur = (t.match(/AJOA[^ ]*\\s*([\\d.,]+\\s*ms)/) || [])[1] || null;
    return { hash: h, length: stable.length, duration: dur, text: t.slice(0, 240) }; })()`);

  const snap = {
    url: URL_, viewId, status,
    active: versions.active, head: versions.head, revision: versions.revision,
    versions: versions.versions.length, state: versions.state, surface,
    chips: await ev(`document.querySelectorAll('.vb-chip').length`),
  };

  if (mode === 'before') {
    writeFileSync(snapPath, JSON.stringify(snap, null, 2));
    report.snapshot = snap;
    report.ok = report.checks.every(c => c.pass) && !!surface && Object.keys(snap.state || {}).length > 0;
    if (!Object.keys(snap.state || {}).length) report.errors.push('state stayed empty — the comparison would prove nothing');
  } else {
    const before = JSON.parse(readFileSync(snapPath, 'utf8'));
    const add = (name, pass, extra = {}) => report.checks.push({ name, pass, ...extra });
    add('same active version', snap.active === before.active, { before: before.active, after: snap.active });
    add('same head (no new version written)', snap.head === before.head, { before: before.head, after: snap.head });
    add('same number of versions', snap.versions === before.versions, { before: before.versions, after: snap.versions });
    add('same revision', snap.revision === before.revision, { before: before.revision, after: snap.revision });
    const canon = (o) => JSON.stringify(Object.fromEntries(Object.entries(o || {}).sort(([a], [b]) => a.localeCompare(b))));
    add('same interaction state', canon(snap.state) === canon(before.state), { before: before.state, after: snap.state });
    add('same status line in the bar', snap.status === before.status, { before: before.status, after: snap.status });
    add('same surface on screen (timing excluded)', !!snap.surface && snap.surface.hash === before.surface.hash,
      { before: before.surface?.hash, after: snap.surface?.hash, durationBefore: before.surface?.duration, durationAfter: snap.surface?.duration });
    report.before = before; report.after = snap;
    report.ok = report.checks.every(c => c.pass) && report.errors.length === 0;
  }
} catch (e) {
  report.errors.push('harness: ' + e.message);
} finally { chrome.kill(); }

console.log(JSON.stringify(report, null, 2));
process.exit(report.ok ? 0 : 1);
