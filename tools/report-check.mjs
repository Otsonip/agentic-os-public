// Proves the report collector works in a real page: collects a situation, submits it, finds it back.
//
//   node tools/report-check.mjs http://localhost:8099
//
// What it asserts, and why each one matters:
//   route          — a report without the page it came from cannot be reproduced
//   trace          — without the tool call there is no evidence of what the system did
//   lastUserMessage— the shortest description of intent is the message that caused it
//
// The request is a build request on purpose: a talk turn may legitimately answer without calling a
// tool, and then "no trace" would be a true observation reported as a false failure.
//   submit + list  — the collected state must survive the round trip through the real endpoint
import { spawn } from 'node:child_process';
import { mkdtempSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

const BASE = process.argv[2] || 'http://localhost:8099';
const PORT = 9341;
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

const chrome = spawn('C:/Program Files/Google/Chrome/Application/chrome.exe',
  ['--headless=new', '--disable-gpu', '--hide-scrollbars', '--no-first-run', '--window-size=1280,900',
    `--remote-debugging-port=${PORT}`, `--user-data-dir=${mkdtempSync(join(tmpdir(), 'rpt-'))}`, 'about:blank'],
  { stdio: 'ignore' });

const report = { base: BASE, checks: {}, collected: null, submitted: null, listed: null, errors: [] };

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
    const id = ++this.id; this.ws.send(JSON.stringify({ id, method, params }));
    return new Promise((res, rej) => this.pending.set(id, { res, rej }));
  }
  on(m, f) { const a = this.handlers.get(m) || []; a.push(f); this.handlers.set(m, a); }
}

try {
  // readiness inside the script: a background shell here loses PATH, so `sleep` before node cannot be trusted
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
    const r = await cdp.send('Runtime.evaluate',
      { expression: expr, returnByValue: true, awaitPromise: true });
    if (r.exceptionDetails) {
      throw new Error(r.exceptionDetails.exception?.description || r.exceptionDetails.text);
    }
    return r.result.value;
  };
  const until = async (expr, label, tries = 120) => {
    for (let i = 0; i < tries; i++) {
      try { if (await ev(expr)) return true; } catch {}
      await sleep(500);
    }
    throw new Error(`timed out waiting for ${label}`);
  };

  await cdp.send('Page.navigate', { url: BASE + '/' });
  await until(`document.readyState === 'complete' && !!document.querySelector('form')`, 'home');
  await ev(`document.querySelector('form').requestSubmit()`);
  await until(`!!document.querySelector('#composer textarea')`, 'chat');
  await sleep(500);

  await ev(`(() => {
      const t = document.querySelector('#composer textarea');
      t.value = 'rakenna näkymä huoltajuudesta';
      t.dispatchEvent(new Event('input', { bubbles: true }));
      const btn = document.querySelector('#composer button.send');
      if (btn) btn.click(); else document.querySelector('#composer').requestSubmit();
      return true; })()`);

  // A build turn always loads a graph, so at least one trace must appear.
  await until(`document.querySelectorAll('#chat-log .trace').length > 0`, 'a tool trace');
  await until(`!!document.querySelector('#chat-log .bubble.from-agent')`, 'an agent answer');
  await sleep(1500);

  const collected = await ev(`window.agenticReport.collect()`);
  report.collected = {
    route: collected.route,
    viewport: collected.viewport,
    area: collected.area,
    traceCount: collected.trace.length,
    traceNames: collected.trace.map((t) => t.name),
    lastUserMessage: collected.run.lastUserMessage,
    surfaceId: collected.run.surfaceId,
  };
  report.checks.routeIsChat = String(collected.route).startsWith('/chat');
  report.checks.hasViewport = collected.viewport.w > 0 && collected.viewport.h > 0;
  report.checks.hasTrace = collected.trace.length > 0;
  report.checks.traceHasToolName = collected.trace.every((t) => !!t.name);
  report.checks.lastMessageCaptured = collected.run.lastUserMessage === 'rakenna näkymä huoltajuudesta';

  report.submitted = await ev(`window.agenticReport.submit({
      kind: 'bug',
      title: 'report-check: collected from the page',
      body: 'Automaattinen tarkistus: kerää tilanne ja lähettää sen.'
    })`);
  report.checks.submitOk = !!(report.submitted && report.submitted.ok && report.submitted.id);

  report.listed = await ev(`fetch('/api/reports').then(r => r.json())`);
  const ids = (report.listed.reports || []).map((r) => r.id);
  report.checks.foundInList = ids.includes(report.submitted && report.submitted.id);
  report.listed = { count: report.listed.count, ids: ids.slice(0, 3) };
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
