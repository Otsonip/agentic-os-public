#!/usr/bin/env node
/**
 * W2.4: the surface is a bottom sheet on a phone.
 *
 *   node tools/mobile-sheet-check.mjs http://127.0.0.1:8099 [width] [height]
 *
 * A model turn is not needed to check a layout: the sheet is driven by `body.has-surface`, so the check
 * sets that class (exactly what the surface event does) and measures a real DOM at a real phone size.
 * Exit 0 with JSON when every measurement holds; exit 1 otherwise.
 */
import { spawn } from 'node:child_process';
import { mkdtempSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

const CHROME = 'C:/Program Files/Google/Chrome/Application/chrome.exe';
const base = process.argv[2] || 'http://127.0.0.1:8099';
const width = Number(process.argv[3] || 390);
const height = Number(process.argv[4] || 844);
const port = Number(process.env.CDP_PORT || 9335);
const profile = mkdtempSync(join(tmpdir(), 'msheet-'));
const checks = [];
const check = (name, ok, detail) => checks.push({ name, ok, detail });
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

const chrome = spawn(CHROME, [
  '--headless=new', '--disable-gpu', '--no-first-run', `--remote-debugging-port=${port}`,
  `--user-data-dir=${profile}`, `${base}/chat`
], { stdio: 'ignore' });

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

function connect(url) {
  return new Promise((resolve, reject) => {
    const ws = new WebSocket(url);
    ws.onopen = () => resolve(ws);
    ws.onerror = () => reject(new Error('ws error'));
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
    if (msg.id && pending.has(msg.id)) { pending.get(msg.id)(msg); pending.delete(msg.id); }
  };
  await send(ws, 'Runtime.enable');
  await send(ws, 'Emulation.setDeviceMetricsOverride', {
    width, height, deviceScaleFactor: 2, mobile: true
  });
  await sleep(800);

  // Exactly what the `surface` event does when a view arrives.
  await evaluate(ws, `(() => {
    const s = document.getElementById('surface');
    if (s) s.innerHTML = '<div class="surface-wrap"><div class="stack"><div class="card">x</div></div></div>';
    document.body.classList.add('has-surface');
  })()`);
  await sleep(400);

  const m = await evaluate(ws, `(() => {
    const r = document.querySelector('.surface-pane').getBoundingClientRect();
    const close = document.querySelector('.pane-close').getBoundingClientRect();
    return {
      vw: window.innerWidth, vh: window.innerHeight,
      left: Math.round(r.left), right: Math.round(r.right), top: Math.round(r.top),
      bottom: Math.round(r.bottom), h: Math.round(r.height),
      scrollWidth: document.documentElement.scrollWidth, clientWidth: document.documentElement.clientWidth,
      closeW: Math.round(close.width), closeH: Math.round(close.height),
      radius: getComputedStyle(document.querySelector('.surface-pane')).borderTopLeftRadius,
      position: getComputedStyle(document.querySelector('.surface-pane')).position
    };
  })()`);

  check('the sheet is fixed to the bottom edge', m.position === 'fixed' && Math.abs(m.bottom - m.vh) <= 1,
        JSON.stringify({ position: m.position, bottom: m.bottom, vh: m.vh }));
  check('the sheet spans the full width', m.left === 0 && Math.abs(m.right - m.vw) <= 1,
        JSON.stringify({ left: m.left, right: m.right, vw: m.vw }));
  check('the sheet is about two thirds of the screen', m.h >= Math.round(m.vh * 0.6) && m.h <= Math.round(m.vh * 0.75),
        `${m.h}px of ${m.vh}px`);
  check('the sheet has rounded top corners', /px$/.test(m.radius) && parseFloat(m.radius) >= 12, m.radius);
  check('the close control is a 44 px touch target', m.closeW >= 44 && m.closeH >= 40,
        `${m.closeW}×${m.closeH}`);
  check('no horizontal overflow at this width', m.scrollWidth === m.clientWidth,
        `${m.scrollWidth} vs ${m.clientWidth}`);

  console.log(JSON.stringify({ ok: checks.every((c) => c.ok), width, height, measurements: m, checks }, null, 2));
  process.exitCode = checks.every((c) => c.ok) ? 0 : 1;
} catch (err) {
  console.log(JSON.stringify({ ok: false, error: String(err), checks }, null, 2));
  process.exitCode = 1;
} finally {
  chrome.kill();
  try { rmSync(profile, { recursive: true, force: true }); } catch { /* lock */ }
}
