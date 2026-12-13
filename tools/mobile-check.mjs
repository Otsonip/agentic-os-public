// Is the page wider than the phone? Measure it, do not guess.
//
//   node tools/mobile-check.mjs http://localhost:8099
//
// For each width: horizontal overflow, the elements that cause it, whether the primary action is
// fully visible, and whether the nav targets are big enough to tap. A layout that "looks fine" at
// 1280 can be broken at 390 and nobody notices until a phone does.
import { spawn } from 'node:child_process';
import { mkdtempSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

const BASE = process.argv[2] || 'http://localhost:8099';
const PORT = 9344;
const WIDTHS = [
  { w: 360, h: 640, name: 'small' },
  { w: 390, h: 844, name: 'iphone' },
  { w: 768, h: 1024, name: 'tablet' },
];
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

const chrome = spawn('C:/Program Files/Google/Chrome/Application/chrome.exe',
  ['--headless=new', '--disable-gpu', '--hide-scrollbars', '--no-first-run', '--window-size=390,844',
    `--remote-debugging-port=${PORT}`, `--user-data-dir=${mkdtempSync(join(tmpdir(), 'mob-'))}`, 'about:blank'],
  { stdio: 'ignore' });

const report = { base: BASE, widths: [], checks: {}, errors: [] };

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
    const r = await cdp.send('Runtime.evaluate', { expression: expr, returnByValue: true, awaitPromise: true });
    if (r.exceptionDetails) throw new Error(r.exceptionDetails.exception?.description || r.exceptionDetails.text);
    return r.result.value;
  };

  for (const size of WIDTHS) {
    await cdp.send('Emulation.setDeviceMetricsOverride',
      { width: size.w, height: size.h, deviceScaleFactor: 2, mobile: true });
    await cdp.send('Page.navigate', { url: BASE + '/' });
    for (let i = 0; i < 60; i++) {
      try { if (await ev(`document.readyState === 'complete' && !!document.querySelector('.home-ask')`)) break; } catch {}
      await sleep(250);
    }
    await sleep(400);

    const m = await ev(`(() => {
      const doc = document.documentElement;
      const vw = window.innerWidth;
      const offenders = [];
      document.querySelectorAll('body *').forEach((el) => {
        const r = el.getBoundingClientRect();
        if (r.width === 0 && r.height === 0) return;
        if (r.right > vw + 1 || r.left < -1) {
          const cls = (el.className && typeof el.className === 'string')
            ? el.className.split(' ').filter(Boolean).slice(0, 2).join('.') : el.tagName.toLowerCase();
          offenders.push({ el: el.tagName.toLowerCase() + (cls ? '.' + cls : ''),
            right: Math.round(r.right), width: Math.round(r.width) });
        }
      });
      const btn = document.querySelector('.home-ask button');
      const b = btn ? btn.getBoundingClientRect() : null;
      const ta = document.querySelector('.home-ask textarea');
      const t = ta ? ta.getBoundingClientRect() : null;
      // Primary controls (navigation, search, account) need 40px; the language switch is a secondary
      // toggle and may be 32 — a rule, not a fudge: both are stated here so a regression is visible.
      const navs = [...document.querySelectorAll('.osbar a, .osbar button')]
        .filter((n) => n.offsetParent !== null)   // Stop lives only while streaming; hidden is not small
        .map((n) => {
          const r = n.getBoundingClientRect();
          const secondary = !!n.closest('.langswitch');
          return { y: Math.round(r.height), w: Math.round(r.width),
                   min: secondary ? 32 : 40,
                   text: (n.textContent || '').trim().slice(0, 12) };
        });
      return {
        scrollWidth: doc.scrollWidth,
        clientWidth: doc.clientWidth,
        viewport: vw,
        offenders: offenders.slice(0, 6),
        button: b ? { left: Math.round(b.left), right: Math.round(b.right), h: Math.round(b.height) } : null,
        textarea: t ? { left: Math.round(t.left), right: Math.round(t.right), w: Math.round(t.width) } : null,
        navTargets: navs
      };
    })()`);

    // The chat frame is the other screen a phone opens first; it gets the same measurement.
    await cdp.send('Page.navigate', { url: BASE + '/chat' });
    for (let i = 0; i < 60; i++) {
      try { if (await ev(`document.readyState === 'complete' && !!document.querySelector('#composer')`)) break; } catch {}
      await sleep(250);
    }
    await sleep(300);
    const chat = await ev(`(() => {
      const doc = document.documentElement;
      const vw = window.innerWidth;
      const wide = [...document.querySelectorAll('body *')].filter((el) => {
        const r = el.getBoundingClientRect();
        return (r.width || r.height) && (r.right > vw + 1 || r.left < -1);
      }).map((el) => el.tagName.toLowerCase() + (el.className ? '.' + String(el.className).split(' ')[0] : ''));
      return { scrollWidth: doc.scrollWidth, clientWidth: doc.clientWidth, wide: wide.slice(0, 4) };
    })()`);
    m.chat = chat;

    const noOverflow = m.scrollWidth <= m.clientWidth + 1 && chat.scrollWidth <= chat.clientWidth + 1;
    const buttonInside = !!m.button && m.button.right <= size.w && m.button.left >= 0;
    const textareaInside = !!m.textarea && m.textarea.right <= size.w;
    const navTappable = m.navTargets.every((n) => n.y >= n.min);

    const shots = process.argv.find((a) => a.startsWith('--shots='));
    if (shots) {
      const png = await cdp.send('Page.captureScreenshot', { format: 'png' });
      writeFileSync(shots.split('=')[1] + '/' + size.name + '.png', Buffer.from(png.data, 'base64'));
    }

    report.widths.push({ size: size.name, ...m, noOverflow, buttonInside, textareaInside, navTappable });
    report.checks[`${size.name}:noOverflow`] = noOverflow;
    report.checks[`${size.name}:buttonInside`] = buttonInside;
    report.checks[`${size.name}:textareaInside`] = textareaInside;
    report.checks[`${size.name}:navTappable`] = navTappable;
    report.checks[`${size.name}:chatFits`] = chat.scrollWidth <= chat.clientWidth + 1;
  }

  await cdp.send('Emulation.clearDeviceMetricsOverride');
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
