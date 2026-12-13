// Debug: send one message in the real UI and dump the transcript DOM.
import { spawn } from 'node:child_process';
import { existsSync, mkdtempSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
const BASE = process.argv[2] || 'http://localhost:8099';
const Q = process.argv[3] || 'what is this?';
const PORT = 9338;
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const chrome = spawn('C:/Program Files/Google/Chrome/Application/chrome.exe',
  ['--headless=new', '--disable-gpu', '--no-first-run', '--window-size=1280,900',
    `--remote-debugging-port=${PORT}`, `--user-data-dir=${mkdtempSync(join(tmpdir(), 'dbg-'))}`, 'about:blank'],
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
await waitPort();
const list = await (await fetch(`http://127.0.0.1:${PORT}/json/list`)).json();
const ws = new WebSocket(list.find((t) => t.type === 'page').webSocketDebuggerUrl);
await new Promise((res, rej) => { ws.onopen = res; ws.onerror = rej; });
const cdp = new Cdp(ws);
await cdp.send('Runtime.enable');
await cdp.send('Page.enable');
const ev = async (e) => { const r = await cdp.send('Runtime.evaluate', { expression: e, returnByValue: true });
  if (r.exceptionDetails) throw new Error(r.exceptionDetails.text + ' ' + (r.exceptionDetails.exception?.description || ''));
  return r.result.value; };
const loaded = new Promise((res) => cdp.on('Page.loadEventFired', res));
await cdp.send('Page.navigate', { url: BASE + '/chat' });
await loaded; await sleep(900);
console.log('cookie:', await ev(`document.cookie`));
console.log('before:', await ev(`document.querySelector('#history').innerText.replace(/\\s+/g,' ').slice(0,150)`));
await ev(`(() => { const t = document.querySelector('#composer textarea'); t.value = ${JSON.stringify(Q)};
  t.dispatchEvent(new Event('input', {bubbles:true})); document.querySelector('#composer').requestSubmit(); return 1; })()`);
await sleep(12000);
console.log('after:', await ev(`document.querySelector('#history').innerText.replace(/\\s+/g,' ').slice(0,900)`));
console.log('surface:', await ev(`(() => { const s = document.querySelector('#surface'); return s ? s.innerText.replace(/\\s+/g,' ').slice(0,200) : 'none'; })()`));
chrome.kill();
