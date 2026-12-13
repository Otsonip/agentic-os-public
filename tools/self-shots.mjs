// Screenshot the self-description conversation: "what is this?" → "yes", and the map it draws.
//
// Readiness is polled here rather than slept for: a background shell on this host loses PATH, so
// `sleep 35; node ...` runs node immediately, against an app that is still starting — which looks
// exactly like a broken page ("Cannot read properties of null (reading 'requestSubmit')").
//
// The path matters: the home form creates the session, and the composer only submits on /chat.
// The transcript lives under #chat-log; reading #history returns only the server-rendered history,
// which is how a first version reported the intro bubble as the answer while the screenshot was right.
// Navigating straight to /chat leaves the page without the state its submit handler needs (learned
// the hard way: the transcript stayed empty and nothing was logged as an error).
//
//   node tools/self-shots.mjs http://localhost:8099 docs/manual/en/assets
import { spawn } from 'node:child_process';
import { existsSync, mkdtempSync, mkdirSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

const BASE = process.argv[2] || 'http://localhost:8099';
const OUT = process.argv[3] || 'docs/manual/en/assets';
const PORT = 9339;
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const report = { base: BASE, shots: [], turns: [], errors: [] };
mkdirSync(OUT, { recursive: true });

// Wait for the app to answer before starting a browser: --wait-for=<seconds>, default 120.
const waitArg = process.argv.find((a) => a.startsWith('--wait-for='));
const waitFor = waitArg ? Number(waitArg.split('=')[1]) : 120;
let ready = false;
const startedAt = Date.now();
for (let i = 0; i < waitFor * 2; i++) {
  try {
    const r = await fetch(BASE + '/', { redirect: 'follow' });
    if (r.ok) { ready = true; break; }
  } catch { /* not up yet */ }
  await sleep(500);
}
report.readyAfterMs = ready ? Date.now() - startedAt : null;
if (!ready) {
  console.log(JSON.stringify({ ...report, errors: [`${BASE} did not answer within ${waitFor}s`] }, null, 2));
  process.exit(2);
}

const chrome = spawn('C:/Program Files/Google/Chrome/Application/chrome.exe',
  ['--headless=new', '--disable-gpu', '--hide-scrollbars', '--no-first-run', '--window-size=1280,980',
    `--remote-debugging-port=${PORT}`, `--user-data-dir=${mkdtempSync(join(tmpdir(), 'self-'))}`, 'about:blank'],
  { stdio: 'ignore' });

const waitPort = async () => { for (let i = 0; i < 120; i++) { try { if ((await fetch(`http://127.0.0.1:${PORT}/json/version`)).ok) return; } catch {} await sleep(150); } };
class Cdp {
  constructor(ws) { this.ws = ws; this.id = 0; this.pending = new Map(); this.h = new Map();
    ws.onmessage = (e) => { const m = JSON.parse(e.data);
      if (m.id && this.pending.has(m.id)) { const p = this.pending.get(m.id); this.pending.delete(m.id);
        m.error ? p.rej(new Error(JSON.stringify(m.error))) : p.res(m.result); }
      else if (m.method) (this.h.get(m.method) || []).forEach((f) => f(m.params)); }; }
  send(method, params = {}) { const id = ++this.id; this.ws.send(JSON.stringify({ id, method, params }));
    return new Promise((res, rej) => this.pending.set(id, { res, rej })); }
  on(m, f) { const a = this.h.get(m) || []; a.push(f); this.h.set(m, a); }
}

try {
  await waitPort();
  const list = await (await fetch(`http://127.0.0.1:${PORT}/json/list`)).json();
  const ws = new WebSocket(list.find((t) => t.type === 'page').webSocketDebuggerUrl);
  await new Promise((res, rej) => { ws.onopen = res; ws.onerror = rej; });
  const cdp = new Cdp(ws);
  await cdp.send('Runtime.enable');
  await cdp.send('Page.enable');
  await cdp.send('Emulation.setDeviceMetricsOverride', { width: 1280, height: 980, deviceScaleFactor: 1, mobile: false });
  cdp.on('Runtime.exceptionThrown', (p) => report.errors.push('exception: '
    + (p.exceptionDetails?.exception?.description || p.exceptionDetails?.text)));

  const ev = async (e) => { const r = await cdp.send('Runtime.evaluate', { expression: e, returnByValue: true });
    if (r.exceptionDetails) throw new Error(r.exceptionDetails.text + ' ' + (r.exceptionDetails.exception?.description || ''));
    return r.result.value; };
  const shot = async (name) => {
    const r = await cdp.send('Page.captureScreenshot', { format: 'png' });
    writeFileSync(join(OUT, name), Buffer.from(r.data, 'base64'));
    report.shots.push(name);
  };

  await cdp.send('Page.navigate', { url: BASE + '/' });
  // Poll for the page rather than trusting one load event: navigating from about:blank can fire the
  // event for the blank document, and then 'form' is null and the whole run reports a phantom error.
  for (let n = 0; n < 60; n++) {
    const ready = await ev(`document.readyState === 'complete' && !!document.querySelector('form')`)
      .catch(() => false);
    if (ready) break;
    await sleep(250);
  }
  await sleep(400);
  await ev(`document.querySelector('form').requestSubmit()`);
  for (let n = 0; n < 60; n++) {
    const ok = await ev(`!!document.querySelector('#composer textarea')`).catch(() => false);
    if (ok) break;
    await sleep(250);
  }
  await sleep(600);

  const plan = [
    ['what is this?', '09-self-answer.png'],
    ['yes', '10-self-map.png'],
    ['show me the life of one request', '11-self-lifecycle.png'],
  ];
  for (const [question, shotName] of plan) {
    const before = await ev(`document.querySelectorAll('#chat-log .bubble.from-agent').length`);
    await ev(`(() => { const t = document.querySelector('#composer textarea');
        t.value = ${JSON.stringify(question)};
        t.dispatchEvent(new Event('input', {bubbles:true}));
        const btn = document.querySelector('#composer button.send');
        if (btn) { btn.click(); } else { document.querySelector('#composer').requestSubmit(); }
        return true; })()`);
    for (let n = 0; n < 200; n++) {   // a real model turn took 39 s in practice
      if (await ev(`document.querySelectorAll('#chat-log .bubble.from-agent').length`) > before) break;
      await sleep(500);
    }
    // Wait for the surface pane to actually hold the map: a bubble can arrive before the OOB swap,
    // and a screenshot of a chat with no map is a screenshot of the wrong claim.
    for (let n = 0; n < 40; n++) {
      const has = await ev(`(() => { const s = document.querySelector('#surface');
          return !!(s && s.querySelector('svg, .graph-canvas, [class*=graph]')); })()`);
      if (has) break;
      await sleep(500);
    }
    await sleep(1200);
    report.turns.push({
      question,
      answer: await ev(`(() => { const b = [...document.querySelectorAll('#chat-log .bubble.from-agent')];
          return b.length ? b[b.length - 1].innerText.replace(/\\s+/g, ' ').slice(0, 400) : ''; })()`),
      surfaceHas: await ev(`(() => { const s = document.querySelector('#surface');
          return s ? ['Parametrit','Kestojakauma','KRIITTINEN POLKU','AJOAIKA']
            .filter(w => s.innerText.includes(w)) : ['(no surface)']; })()`),
    });
    await shot(shotName);
  }
} catch (e) {
  report.errors.push(String(e && e.message ? e.message : e));
} finally {
  chrome.kill();
}
console.log(JSON.stringify(report, null, 2));
