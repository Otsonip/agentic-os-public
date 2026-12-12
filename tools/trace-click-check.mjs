// T2 evidence: does the trace view work in a real browser?
// Clicks a step chip and a lens chip, and asserts: the surface changes, the selection
// moves, the lens filters the rows, no full page reload, every POST answers 200,
// and the console stays clean. Chrome is driven over CDP; no npm dependencies.
//
//   node tools/trace-click-check.mjs                 # http://localhost:8088/trace
//   node tools/trace-click-check.mjs http://localhost:8099/trace
//
// Exit 0 = every check passed. The JSON report prints to stdout either way.
// This exists because HTTP-level tests cannot see a click: the version bar's JS died
// once while curl saw 200 everywhere.
import { spawn } from 'node:child_process';
import { existsSync, mkdtempSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

const URL_ = process.argv[2] || 'http://localhost:8088/trace';
const CANDIDATES = [
  process.env.CHROME,
  'C:/Program Files/Google/Chrome/Application/chrome.exe',
  'C:/Program Files (x86)/Google/Chrome/Application/chrome.exe',
  process.env.LOCALAPPDATA && join(process.env.LOCALAPPDATA, 'Google/Chrome/Application/chrome.exe'),
].filter(Boolean);
const CHROME = CANDIDATES.find(p => existsSync(p));
const PORT = Number(process.env.CDP_PORT || 9333);
const profile = mkdtempSync(join(tmpdir(), 'cdp-'));
const sleep = (ms) => new Promise(r => setTimeout(r, ms));

const report = { url: URL_, ok: false, checks: [], errors: [], requests: [] };

if (!CHROME) {
  console.log(JSON.stringify({ ...report, errors: ['chrome not found — set CHROME'] }, null, 2));
  process.exit(1);
}

const chrome = spawn(CHROME, ['--headless=new', '--disable-gpu', '--hide-scrollbars', '--no-first-run',
  `--remote-debugging-port=${PORT}`, `--user-data-dir=${profile}`, 'about:blank'], { stdio: 'ignore' });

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
      } else if (m.method) (this.handlers.get(m.method) || []).forEach(f => f(m.params));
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
  const ws = new WebSocket(list.find(t => t.type === 'page').webSocketDebuggerUrl);
  await new Promise((res, rej) => { ws.onopen = res; ws.onerror = rej; });
  const cdp = new Cdp(ws);
  await cdp.send('Runtime.enable'); await cdp.send('Page.enable'); await cdp.send('Network.enable');
  cdp.on('Runtime.exceptionThrown', p => report.errors.push('exception: ' + (p.exceptionDetails?.exception?.description || p.exceptionDetails?.text)));
  cdp.on('Runtime.consoleAPICalled', p => { if (p.type === 'error') report.errors.push('console: ' + p.args.map(a => a.value ?? a.description).join(' ')); });
  cdp.on('Network.responseReceived', p => { if (p.response.url.includes('/api/trace/slice')) report.requests.push(p.response.status + ' ' + p.response.url.replace(/^https?:\/\/[^/]+/, '')); });

  const loaded = new Promise(res => cdp.on('Page.loadEventFired', res));
  await cdp.send('Page.navigate', { url: URL_ });
  await loaded; await sleep(900);

  const ev = async (expr, await_ = false) => {
    const r = await cdp.send('Runtime.evaluate', { expression: expr, returnByValue: true, awaitPromise: await_ });
    if (r.exceptionDetails) throw new Error(r.exceptionDetails.text + ' ' + (r.exceptionDetails.exception?.description || ''));
    return r.result.value;
  };
  const snap = () => ev(`(() => { const s = document.querySelector('#surface');
    return { has: !!s, text: s ? s.innerText.replace(/\\s+/g,' ').trim() : '',
      pressed: [...document.querySelectorAll('.tr-step')].map(e => e.dataset.step + ':' + e.getAttribute('aria-pressed')),
      lensPressed: [...document.querySelectorAll('.tr-lens')].map(e => e.dataset.lens + ':' + e.getAttribute('aria-pressed')),
      rows: s ? [...s.querySelectorAll('.tr-row')].map(e => e.innerText.replace(/\\s+/g,' ').trim().slice(0,60)) : [] }; })()`);

  const before = await snap();
  if (!before.has) throw new Error('no #surface on ' + URL_ + ' — is the app running, and is the trace view served?');
  await ev('window.__noReload = 1; true');
  const add = (name, pass, extra = {}) => report.checks.push({ name, pass, ...extra });
  add('three step chips', before.pressed.length === 3, { got: before.pressed });
  add('three lens chips', before.lensPressed.length === 3, { got: before.lensPressed });
  const rowsData = before.rows.length;

  async function click(sel) {
    const prev = await snap();
    const hit = await ev(`(() => { const el = document.querySelector('${sel}'); if (!el) return null; return el.getAttribute('hx-post'); })()`);
    // Measure click → first DOM mutation inside the page, not the time to poll it.
    const ms = await ev(`new Promise(res => { const s = document.querySelector('#surface'); const t0 = performance.now();
      const mo = new MutationObserver(() => { mo.disconnect(); res(Math.round(performance.now() - t0)); });
      mo.observe(s, { childList: true, subtree: true, characterData: true });
      document.querySelector('${sel}').click();
      setTimeout(() => { mo.disconnect(); res(-1); }, 5000); })`, true);
    let now = prev;
    for (let i = 0; i < 60 && JSON.stringify(now) === JSON.stringify(prev); i++) { await sleep(50); now = await snap(); }
    return { prev, now, hit, ms };
  }

  const s2 = await click('.tr-step[data-step="p2"]');
  add('step click posts the clicked step', /step=p2/.test(s2.hit || ''), { hit: s2.hit });
  add('click swaps the slice fast', s2.ms >= 0 && s2.ms < 250, { ms: s2.ms });
  add('step chip moves the selection', s2.now.pressed.includes('p2:true') && !s2.now.pressed.includes('p1:true'), { after: s2.now.pressed });
  add('detail pane shows the clicked step', /Fence/.test(s2.now.text) && JSON.stringify(s2.now) !== JSON.stringify(s2.prev));
  add('no page reload', (await ev('window.__noReload === 1')) === true);

  const s3 = await click('.tr-step[data-step="p3"]');
  add('third chip selects p3', s3.now.pressed.includes('p3:true'), { after: s3.now.pressed });
  add('detail pane follows to p3', /Refuse/.test(s3.now.text));

  const h = await click('.tr-lens[data-lens="health"]');
  add('lens click carries the selected step', /lens=health/.test(h.hit || '') && /step=p3/.test(h.hit || ''), { hit: h.hit });
  add('lens chip moves the selection', h.now.lensPressed.includes('health:true') && !h.now.lensPressed.includes('data:true'), { after: h.now.lensPressed });
  add('health lens changes the rows', h.now.rows.length !== rowsData || JSON.stringify(h.now.rows) !== JSON.stringify(h.prev.rows), { rowsData, rowsHealth: h.now.rows });

  const d = await click('.tr-lens[data-lens="data"]');
  add('returning to data restores the rows of the same step', JSON.stringify(d.now.rows) === JSON.stringify(s3.now.rows), { rows: d.now.rows.length });
  const back1 = await click('.tr-step[data-step="p1"]');
  add('back to the first step restores the first slice', JSON.stringify(back1.now.rows) === JSON.stringify(before.rows), { rows: back1.now.rows.length, was: rowsData });
  add('still no reload', (await ev('window.__noReload === 1')) === true);
  add('every post answered 200', report.requests.length >= 4 && report.requests.every(r => r.startsWith('200')), { got: report.requests });
  report.ok = report.checks.every(c => c.pass) && report.errors.length === 0;
} catch (e) {
  report.errors.push('harness: ' + e.message);
} finally {
  chrome.kill();
}

console.log(JSON.stringify(report, null, 2));
process.exit(report.ok ? 0 : 1);
