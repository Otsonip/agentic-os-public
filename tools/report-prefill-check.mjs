#!/usr/bin/env node
/**
 * W1.4 UI: the report dialog arrives prefilled with the agent's draft.
 *
 *   node tools/report-prefill-check.mjs http://127.0.0.1:8099
 *
 * The server half is covered by ReportDraftEndpointTest; this checks the browser half — that opening the
 * dialog really uses /api/reports/draft, fills the fields, and says who filled them. The draft response
 * is stubbed in the page, because producing a real one needs a model turn.
 */
import { spawn } from 'node:child_process';
import { mkdtempSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

const CHROME = 'C:/Program Files/Google/Chrome/Application/chrome.exe';
const base = process.argv[2] || 'http://127.0.0.1:8099';
const port = Number(process.env.CDP_PORT || 9337);
const profile = mkdtempSync(join(tmpdir(), 'rpf-'));
const checks = [];
const check = (n, ok, d) => checks.push({ name: n, ok, detail: d });
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

const chrome = spawn(CHROME, ['--headless=new', '--disable-gpu', '--no-first-run',
  `--remote-debugging-port=${port}`, `--user-data-dir=${profile}`, `${base}/chat`], { stdio: 'ignore' });

async function target() {
  for (let i = 0; i < 40; i++) {
    try {
      const list = await (await fetch(`http://127.0.0.1:${port}/json/list`)).json();
      const page = list.find((t) => t.type === 'page' && t.url.includes('/chat'));
      if (page) return page;
    } catch { /* not up */ }
    await sleep(250);
  }
  throw new Error('no page target');
}

let id = 0;
const pending = new Map();
function send(ws, method, params = {}) {
  const msgId = ++id;
  ws.send(JSON.stringify({ id: msgId, method, params }));
  return new Promise((r) => pending.set(msgId, r));
}
async function evaluate(ws, expression) {
  const res = await send(ws, 'Runtime.evaluate', { expression, awaitPromise: true, returnByValue: true });
  return res?.result?.result?.value;
}

try {
  const page = await target();
  const ws = await new Promise((resolve, reject) => {
    const socket = new WebSocket(page.webSocketDebuggerUrl);
    socket.onopen = () => resolve(socket);
    socket.onerror = () => reject(new Error('ws error'));
  });
  ws.onmessage = (e) => {
    const msg = JSON.parse(e.data);
    if (msg.id && pending.has(msg.id)) { pending.get(msg.id)(msg); pending.delete(msg.id); }
  };
  await send(ws, 'Runtime.enable');
  await sleep(800);

  await evaluate(ws, `(() => {
    const real = window.fetch;
    window.fetch = function (url, opts) {
      if (String(url).indexOf('/api/reports/draft') === 0) {
        return Promise.resolve(new Response(JSON.stringify({
          kind: 'feature', title: 'export a trace as PDF', body: 'from the trace view',
          area: 'trace', source: 'agent', saved: false
        }), { status: 200, headers: { 'Content-Type': 'application/json' } }));
      }
      return real.apply(this, arguments);
    };
  })()`);

  const opened = await evaluate(ws, `(() => {
    if (typeof window.openReportDialog !== 'function') return 'no dialog api';
    window.openReportDialog('bug');
    return 'opened';
  })()`);
  check('the dialog opens', opened === 'opened', String(opened));
  await sleep(700);

  const state = await evaluate(ws, `(() => ({
    title: (document.getElementById('report-title') || {}).value,
    body: (document.getElementById('report-body') || {}).value,
    kind: (document.getElementById('report-kind') || {}).value,
    status: (document.getElementById('report-status') || {}).textContent,
    overlayHidden: (document.getElementById('report-overlay') || {}).hidden
  }))()`);

  check('the title is prefilled from the draft', state.title === 'export a trace as PDF', String(state.title));
  check('the body is prefilled', state.body === 'from the trace view', String(state.body));
  check('the kind follows the draft', state.kind === 'feature', String(state.kind));
  check('the form says who filled it', /agent/i.test(state.status || ''), String(state.status));
  check('the dialog is visible', state.overlayHidden === false, String(state.overlayHidden));

  // And with no draft the form stays empty, which is the ordinary path.
  await evaluate(ws, `(() => {
    window.fetch = function (url) {
      if (String(url).indexOf('/api/reports/draft') === 0) {
        return Promise.resolve(new Response('', { status: 204 }));
      }
      return Promise.resolve(new Response('{}', { status: 200 }));
    };
    document.getElementById('report-overlay').hidden = true;
    window.openReportDialog('bug');
  })()`);
  await sleep(500);
  const empty = await evaluate(ws, `(document.getElementById('report-title') || {}).value`);
  check('without a draft the form is empty', empty === '', String(empty));

  console.log(JSON.stringify({ ok: checks.every((c) => c.ok), checks }, null, 2));
  process.exitCode = checks.every((c) => c.ok) ? 0 : 1;
} catch (err) {
  console.log(JSON.stringify({ ok: false, error: String(err), checks }, null, 2));
  process.exitCode = 1;
} finally {
  chrome.kill();
  try { rmSync(profile, { recursive: true, force: true }); } catch { /* lock */ }
}
