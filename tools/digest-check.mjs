// Does the chat actually show the digest when the budget forces one?
//
//   node tools/digest-check.mjs http://localhost:8099
//
// Run the app with a small --agentic.context-budget so the first turn already exceeds it; then the
// chat must show a collapsed "Earlier messages were summarised" block whose content is the digest the
// model received. The block is the honesty half of the budget: a silent truncation is what this
// replaces.
import { spawn } from 'node:child_process';
import { mkdtempSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

const BASE = process.argv[2] || 'http://localhost:8099';
const PORT = 9345;
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

const chrome = spawn('C:/Program Files/Google/Chrome/Application/chrome.exe',
  ['--headless=new', '--disable-gpu', '--no-first-run', '--window-size=1280,900',
    `--remote-debugging-port=${PORT}`, `--user-data-dir=${mkdtempSync(join(tmpdir(), 'dg-'))}`, 'about:blank'],
  { stdio: 'ignore' });

const report = { base: BASE, checks: {}, digest: null, errors: [] };

class Cdp {
  constructor(ws) {
    this.ws = ws; this.id = 0; this.p = new Map();
    ws.onmessage = (e) => {
      const m = JSON.parse(e.data);
      if (m.id && this.p.has(m.id)) {
        const x = this.p.get(m.id); this.p.delete(m.id);
        m.error ? x.rej(new Error(JSON.stringify(m.error))) : x.res(m.result);
      }
    };
  }
  send(method, params = {}) {
    const id = ++this.id; this.ws.send(JSON.stringify({ id, method, params }));
    return new Promise((res, rej) => this.p.set(id, { res, rej }));
  }
}

try {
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

  await cdp.send('Page.navigate', { url: BASE + '/' });
  for (let i = 0; i < 60; i++) {
    try { if (await ev(`document.readyState === 'complete' && !!document.querySelector('form')`)) break; } catch {}
    await sleep(250);
  }
  await ev(`document.querySelector('form').requestSubmit()`);
  for (let i = 0; i < 60; i++) {
    try { if (await ev(`!!document.querySelector('#composer textarea')`)) break; } catch {}
    await sleep(250);
  }

  const send = async (message) => {
    await ev("(() => { const t = document.querySelector('#composer textarea'); t.value = "
      + JSON.stringify(message)
      + "; t.dispatchEvent(new Event('input', {bubbles:true}));"
      + " const b = document.querySelector('#composer button.send');"
      + " if (b) b.click(); else document.querySelector('#composer').requestSubmit(); return true; })()");
    const before = await ev("document.querySelectorAll('#chat-log .bubble.from-agent').length");
    for (let i = 0; i < 120; i++) {
      const now = await ev("document.querySelectorAll('#chat-log .bubble.from-agent').length");
      if (now > before) break;
      await sleep(500);
    }
    await sleep(1200);
  };

  await send('moi');
  await send('ja toinen kysymys');

  for (let i = 0; i < 120; i++) {
    if (await ev(`!!document.querySelector('#chat-log .digest')`)) break;
    await sleep(500);
  }

  const digest = await ev(`(() => { const d = document.querySelector('#chat-log .digest');
      return d ? { summary: d.querySelector('summary').textContent,
                   text: d.querySelector('pre').textContent.slice(0, 200) } : null; })()`);
  report.digest = digest;
  report.checks.blockShown = !!digest;
  report.checks.summaryExplains = !!digest && /summar|tiivist/i.test(digest.summary);
  report.checks.textIsTheDigest = !!digest && digest.text.includes('[session digest]');
  report.checks.collapsedByDefault = await ev(`(() => { const d = document.querySelector('#chat-log .digest');
      return !!d && !d.open; })()`);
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
