// Ask the running app two questions through its own UI and print what came back.
//   node tools/ask-two.mjs http://localhost:8099 "what is this?" "show me the architecture"
import { spawn } from 'node:child_process';
import { existsSync, mkdtempSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

const BASE = process.argv[2] || 'http://localhost:8099';
const QUESTIONS = process.argv.slice(3);
const CHROME = ['C:/Program Files/Google/Chrome/Application/chrome.exe']
  .find((p) => existsSync(p));
const PORT = 9337;
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const out = { base: BASE, turns: [], errors: [] };

const chrome = spawn(CHROME, ['--headless=new', '--disable-gpu', '--no-first-run', '--window-size=1280,900',
  `--remote-debugging-port=${PORT}`, `--user-data-dir=${mkdtempSync(join(tmpdir(), 'ask-'))}`, 'about:blank'],
{ stdio: 'ignore' });

async function waitPort() {
  for (let i = 0; i < 120; i++) {
    try { if ((await fetch(`http://127.0.0.1:${PORT}/json/version`)).ok) return; } catch {}
    await sleep(150);
  }
  throw new Error('no debug port');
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
  const ev = async (expr) => {
    const r = await cdp.send('Runtime.evaluate', { expression: expr, returnByValue: true });
    if (r.exceptionDetails) throw new Error(r.exceptionDetails.text);
    return r.result.value;
  };
  const loaded = new Promise((res) => cdp.on('Page.loadEventFired', res));
  await cdp.send('Page.navigate', { url: BASE + '/chat' });
  await loaded;
  await sleep(800);

  for (const question of QUESTIONS) {
    const before = await ev(`document.querySelectorAll('#history .bubble.from-agent').length`);
    await ev(`(() => { const t = document.querySelector('#composer textarea');
        t.value = ${JSON.stringify(question)};
        t.dispatchEvent(new Event('input', {bubbles:true}));
        document.querySelector('#composer').requestSubmit(); return true; })()`);
    for (let i = 0; i < 90; i++) {
      const now = await ev(`document.querySelectorAll('#history .bubble.from-agent').length`);
      if (now > before) break;
      await sleep(500);
    }
    await sleep(1500);
    out.turns.push({
      question,
      answer: await ev(`(() => { const b = [...document.querySelectorAll('#history .bubble.from-agent')];
          return b.length ? b[b.length - 1].innerText.replace(/\\s+/g, ' ').slice(0, 700) : ''; })()`),
      tools: await ev(`(() => [...document.querySelectorAll('.tool-call, .trace, .tool')].slice(-6)
          .map(e => e.innerText.replace(/\\s+/g, ' ')).join(' | '))()`),
      surface: await ev(`(() => { const s = document.querySelector('#surface');
          return s ? s.innerText.replace(/\\s+/g, ' ').slice(0, 300) : '(no surface)'; })()`),
    });
  }
} catch (e) {
  out.errors.push(String(e && e.message ? e.message : e));
} finally {
  chrome.kill();
}
console.log(JSON.stringify(out, null, 2));
