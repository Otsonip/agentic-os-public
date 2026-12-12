// DT1 evidence: does the voice wiring work in a real browser?
//
// A headless Chrome has no microphone, so the recogniser is stubbed before the page loads — the same
// interface, no device. What this proves is the wiring the acceptance criteria are about: a
// transcript lands in the composer, a finished sentence is sent, a cancelled one is not, and the
// speaker calls speechSynthesis with the answer's text. What it cannot prove is latency on real
// hardware, and the report says so instead of pretending.
//
//   node tools/voice-check.mjs                  # http://localhost:8099/chat
//   node tools/voice-check.mjs http://localhost:8099/chat
//
// Exit 0 = every check passed.
import { spawn } from 'node:child_process';
import { existsSync, mkdtempSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

const URL_ = process.argv[2] || 'http://localhost:8099/chat';
const CANDIDATES = [
  process.env.CHROME,
  'C:/Program Files/Google/Chrome/Application/chrome.exe',
  'C:/Program Files (x86)/Google/Chrome/Application/chrome.exe',
  process.env.LOCALAPPDATA && join(process.env.LOCALAPPDATA, 'Google/Chrome/Application/chrome.exe'),
].filter(Boolean);
const CHROME = CANDIDATES.find(p => existsSync(p));
const PORT = Number(process.env.CDP_PORT || 9334);
const profile = mkdtempSync(join(tmpdir(), 'cdp-'));
const sleep = (ms) => new Promise(r => setTimeout(r, ms));

const report = { url: URL_, ok: false, checks: [], errors: [], caveat: 'no real microphone: the recogniser is stubbed' };
const ok = (name, pass, detail = '') => {
  report.checks.push({ name, pass, ...(detail ? { detail } : {}) });
  if (!pass) report.ok = false;
};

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

report.ok = true;
try {
  await waitPort();
  const list = await (await fetch(`http://127.0.0.1:${PORT}/json/list`)).json();
  const ws = new WebSocket(list.find(t => t.type === 'page').webSocketDebuggerUrl);
  await new Promise((res, rej) => { ws.onopen = res; ws.onerror = rej; });
  const cdp = new Cdp(ws);
  await cdp.send('Runtime.enable');
  await cdp.send('Page.enable');
  cdp.on('Runtime.exceptionThrown', p => report.errors.push('exception: '
    + (p.exceptionDetails?.exception?.description || p.exceptionDetails?.text)));

  // The stub is installed before any page script runs, so voice.js sees it as the real thing.
  await cdp.send('Page.addScriptToEvaluateOnNewDocument', {
    source: `window.__voice = { instances: [], spoken: [], cancelled: 0, submits: 0 };
      class FakeRec {
        constructor() { window.__voice.instances.push(this); }
        start() { this.onstart && this.onstart(); }
        stop() { this.onend && this.onend(); }
      }
      window.webkitSpeechRecognition = FakeRec;
      window.SpeechRecognition = undefined;
      // The native utterance stays: Chrome's speechSynthesis rejects anything else, and a stub
      // that breaks the contract tests the stub.
      // window.speechSynthesis is a getter with no setter, so a plain assignment silently does
      // nothing (which once made two checks fail with an empty list and no error).
      Object.defineProperty(window, 'speechSynthesis', { configurable: true, value: {
        speak(u) { window.__voice.spoken.push(u.text); },
        cancel() { window.__voice.cancelled++; }
      } });
      document.addEventListener('DOMContentLoaded', function () {
        var f = document.getElementById('composer');
        if (f) { var orig = f.requestSubmit.bind(f);
          f.requestSubmit = function () { window.__voice.submits++; }; }
      });`
  });

  const loaded = new Promise(res => cdp.on('Page.loadEventFired', res));
  await cdp.send('Page.navigate', { url: URL_ });
  await loaded;
  await sleep(700);

  const ev = async (expr) => {
    const r = await cdp.send('Runtime.evaluate', { expression: expr, returnByValue: true });
    if (r.exceptionDetails) throw new Error(r.exceptionDetails.text + ' ' + (r.exceptionDetails.exception?.description || ''));
    return r.result.value;
  };

  ok('mic and speaker are on the page', await ev(`!!document.getElementById('mic') && !!document.getElementById('speak')`));
  ok('recogniser was constructed by voice.js',
    await ev(`(window.__voice.instances || []).length === 1`),
    String(await ev(`(window.__voice.instances || []).length`)));

  // Speak: press the mic, let the stub deliver a sentence, finish.
  await ev(`document.getElementById('mic').click()`);
  ok('mic shows it is listening', await ev(`document.getElementById('mic').getAttribute('aria-pressed') === 'true'`));
  await ev(`(() => { const r = window.__voice.instances[0];
    r.onresult({ results: [[{ transcript: 'näytä huoltajuus' }]], resultIndex: 0 }); })()`);
  ok('the transcript is in the composer',
    (await ev(`document.querySelector('#composer textarea').value`)) === 'näytä huoltajuus',
    String(await ev(`document.querySelector('#composer textarea').value`)));
  await ev(`window.__voice.instances[0].stop()`);
  ok('a finished sentence is sent', (await ev(`window.__voice.submits`)) === 1);
  ok('mic is no longer listening', await ev(`document.getElementById('mic').getAttribute('aria-pressed') === 'false'`));

  // Interrupt: start again, cancel, and nothing is sent.
  await ev(`document.querySelector('#composer textarea').value = ''`);
  await ev(`document.getElementById('mic').click()`);
  await ev(`(() => { const r = window.__voice.instances[0];
    r.onresult({ results: [[{ transcript: 'ei lähetetä' }]], resultIndex: 0 }); })()`);
  const submitsBefore = await ev(`window.__voice.submits`);
  await ev(`document.getElementById('mic').click()`);   // stop while listening
  ok('a cancelled sentence is not sent', (await ev(`window.__voice.submits`)) === submitsBefore,
    `${submitsBefore} before, ${await ev(`window.__voice.submits`)} after`);
  ok('and the cancellation is what stopped it', (await ev(`window.__voice.instances[0].__cancelled`)) === true);

  // Speak the answer.
  await ev(`document.getElementById('speak').click()`);
  await ev(`(() => { const h = document.getElementById('history');
    const b = document.createElement('div'); b.className = 'bubble from-agent'; b.textContent = 'Vastaus ääneen.';
    h.appendChild(b); })()`);
  await sleep(120);
  ok('the answer is passed to speechSynthesis',
    (await ev(`(window.__voice.spoken || []).join(' | ')`)).includes('Vastaus ääneen.'),
    String(await ev(`(window.__voice.spoken || []).join(' | ')`)));
  await ev(`document.getElementById('speak').click()`);
  ok('pressing the speaker again cancels speech', (await ev(`window.__voice.cancelled`)) >= 1);
} catch (e) {
  report.ok = false;
  report.errors.push(String(e && e.message ? e.message : e));
} finally {
  chrome.kill();
}

console.log(JSON.stringify(report, null, 2));
process.exit(report.ok ? 0 : 1);
