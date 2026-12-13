#!/usr/bin/env node
/** Measures the sessions page: header vs row column boxes, and the gap before the transcript. */
import { spawn } from 'node:child_process';
import { mkdtempSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

const CHROME = 'C:/Program Files/Google/Chrome/Application/chrome.exe';
const url = process.argv[2];
const port = 9341;
const profile = mkdtempSync(join(tmpdir(), 'sessm-'));
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const chrome = spawn(CHROME, ['--headless=new', '--disable-gpu', '--no-first-run',
  `--remote-debugging-port=${port}`, `--user-data-dir=${profile}`, url], { stdio: 'ignore' });

let id = 0; const pending = new Map();
const send = (ws, method, params = {}) => { const i = ++id; ws.send(JSON.stringify({ id: i, method, params }));
  return new Promise((r) => pending.set(i, r)); };

try {
  let page;
  for (let i = 0; i < 40 && !page; i++) {
    try {
      const list = await (await fetch(`http://127.0.0.1:${port}/json/list`)).json();
      page = list.find((t) => t.type === 'page' && t.url.includes('/sessions'));
    } catch { /* not up */ }
    if (!page) await sleep(250);
  }
  const ws = await new Promise((res, rej) => { const s = new WebSocket(page.webSocketDebuggerUrl);
    s.onopen = () => res(s); s.onerror = () => rej(new Error('ws')); });
  ws.onmessage = (e) => { const m = JSON.parse(e.data); if (m.id && pending.has(m.id)) { pending.get(m.id)(m); pending.delete(m.id); } };
  await send(ws, 'Runtime.enable');
  await sleep(900);
  const r = await send(ws, 'Runtime.evaluate', { returnByValue: true, expression: `(() => {
    const head = document.querySelector('.sess-head');
    const row = document.querySelector('.sess-row');
    const list = document.querySelector('.sess-list');
    const open = document.querySelector('.sess-open h2');
    const cols = (el) => [...el.children].map(c => Math.round(c.getBoundingClientRect().left));
    // The anchor is display:contents, so its spans are the row's grid items (not the anchor itself).
    const rowCols = [...row.querySelectorAll(':scope > .sess-link > span')]
      .map(c => Math.round(c.getBoundingClientRect().left));
    return {
      headCols: cols(head), rowCols,
      gap: open && list ? Math.round(open.getBoundingClientRect().top - list.getBoundingClientRect().bottom) : null
    };
  })()` });
  const v = r.result.result.value;
  const diff = v.headCols.map((c, i) => Math.abs(c - (v.rowCols[i] || 0)));
  console.log(JSON.stringify({ ok: Math.max(...diff) <= 1, maxColumnDrift: Math.max(...diff),
    headCols: v.headCols, rowCols: v.rowCols, gapBeforeTranscript: v.gap }, null, 2));
  process.exitCode = Math.max(...diff) <= 1 ? 0 : 1;
} catch (e) {
  console.log(JSON.stringify({ ok: false, error: String(e) }));
  process.exitCode = 1;
} finally { chrome.kill(); try { rmSync(profile, { recursive: true, force: true }); } catch { /* lock */ } }
