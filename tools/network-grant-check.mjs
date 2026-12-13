#!/usr/bin/env node
/**
 * Drives the approve button on /network in a real browser over CDP and asserts the row changed.
 *
 *   node tools/network-grant-check.mjs http://127.0.0.1:8099 <host-to-approve>
 *
 * Exit 0 with a JSON summary; exit 1 on any failed check. Same pattern as trace-click-check.mjs:
 * a fresh user-data-dir, no npm dependencies, and the report comes from the DOM, not from stdout text.
 */
import { spawn } from 'node:child_process';
import { mkdtempSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

const CHROME = 'C:/Program Files/Google/Chrome/Application/chrome.exe';
const base = process.argv[2] || 'http://127.0.0.1:8099';
const host = process.argv[3] || 'pypi.org';
const port = 9333;
const profile = mkdtempSync(join(tmpdir(), 'ngc-'));
const checks = [];
const check = (name, ok, detail) => checks.push({ name, ok, detail });

const chrome = spawn(CHROME, [
  '--headless=new', '--disable-gpu', '--no-first-run', '--no-default-browser-check',
  `--remote-debugging-port=${port}`, `--user-data-dir=${profile}`,
  `${base}/network?limit=20`
], { stdio: 'ignore' });

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

async function target() {
  for (let i = 0; i < 40; i++) {
    try {
      const list = await (await fetch(`http://127.0.0.1:${port}/json/list`)).json();
      const page = list.find((t) => t.type === 'page' && t.url.includes('/network'));
      if (page) return page;
    } catch { /* chrome not up yet */ }
    await sleep(250);
  }
  throw new Error('no page target');
}

function connect(url) {
  return new Promise((resolve, reject) => {
    const ws = new WebSocket(url);
    ws.onopen = () => resolve(ws);
    ws.onerror = (e) => reject(new Error('ws error ' + e.message));
  });
}

let id = 0;
const pending = new Map();
function send(ws, method, params = {}) {
  const msgId = ++id;
  ws.send(JSON.stringify({ id: msgId, method, params }));
  return new Promise((resolve) => pending.set(msgId, resolve));
}

async function evaluate(ws, expression) {
  const res = await send(ws, 'Runtime.evaluate', { expression, awaitPromise: true, returnByValue: true });
  return res?.result?.result?.value;
}

try {
  const page = await target();
  const ws = await connect(page.webSocketDebuggerUrl);
  ws.onmessage = (e) => {
    const msg = JSON.parse(e.data);
    if (msg.id && pending.has(msg.id)) {
      pending.get(msg.id)(msg);
      pending.delete(msg.id);
    }
  };
  await send(ws, 'Runtime.enable');
  await sleep(1200);

  const buttons = await evaluate(ws, `document.querySelectorAll('[data-grant-host]').length`);
  check('the page offers at least one approve button', buttons > 0, `${buttons} button(s)`);

  const before = await evaluate(ws, `(() => {
    const b = document.querySelector('[data-grant-host="${host}"]');
    if (!b) return null;
    b.scrollIntoView({block:'center'});
    b.click();
    return b.textContent.trim();
  })()`);
  check('the button for the denied host exists and was clicked', before !== null, String(before));

  let after = '';
  for (let i = 0; i < 30; i++) {
    await sleep(200);
    after = await evaluate(ws, `(() => {
      const b = document.querySelector('[data-grant-host="${host}"]');
      return b ? b.textContent.trim() + ' | ' + b.className + ' | disabled=' + b.disabled : 'gone';
    })()`);
    if (after.includes('ok')) break;
  }
  check('the button reports a granted window', /ok/.test(after), after);
  check('the button is marked granted', /granted/.test(after), after);

  // Read the server state from inside the page: the cookie belongs to that document, not to node.
  const grantsJson = await evaluate(ws, "fetch('/api/egress/grants').then(r => r.json()).then(d => JSON.stringify(d))");
  let listed = false;
  try {
    const grants = JSON.parse(grantsJson || '{}');
    listed = (grants.items || []).some((g) => g.host === host && g.active);
  } catch { /* reported below as not listed */ }
  check('the grant is on the server and active', listed, String(grantsJson).slice(0, 220));

  console.log(JSON.stringify({ ok: checks.every((c) => c.ok), checks }, null, 2));
  process.exitCode = checks.every((c) => c.ok) ? 0 : 1;
} catch (err) {
  console.log(JSON.stringify({ ok: false, error: String(err), checks }, null, 2));
  process.exitCode = 1;
} finally {
  chrome.kill();
  try { rmSync(profile, { recursive: true, force: true }); } catch { /* windows lock */ }
}
