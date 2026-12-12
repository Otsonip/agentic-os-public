#!/usr/bin/env node
/**
 * Screenshots for the manual, with a claim attached to each one.
 *
 *   node tools/manual-shots.mjs --list                 # validate scenarios, print the plan
 *   node tools/manual-shots.mjs --base http://127.0.0.1:8099            # take them
 *   node tools/manual-shots.mjs --base ... --verify     # fail if a claim no longer holds
 *
 * A picture without a claim is decoration: it looks right on the day it is wrong. Each scenario names a
 * string that must appear in the page text; if it does not, the shot is not taken and the run fails.
 */
import { spawnSync } from 'node:child_process';
import { mkdirSync, readFileSync, writeFileSync, existsSync } from 'node:fs';
import { createHash } from 'node:crypto';
import { dirname, join } from 'node:path';

const CHROME = process.env.CHROME_PATH
  || 'C:/Program Files/Google/Chrome/Application/chrome.exe';
const ROOT = join(process.cwd(), 'docs', 'manual', 'en');
const SCEN = join(ROOT, 'assets', 'scenarios.json');
const MANIFEST = join(ROOT, 'assets', 'manifest.json');

const args = process.argv.slice(2);
const val = (k, d) => { const i = args.indexOf(k); return i >= 0 ? args[i + 1] : d; };
const base = val('--base', '');
const verify = args.includes('--verify');

const { scenarios } = JSON.parse(readFileSync(SCEN, 'utf8'));
const problems = [];
for (const s of scenarios) {
  for (const k of ['fr', 'area', 'url', 'expect', 'file']) if (!s[k]) problems.push(`${s.fr || '?'}: missing ${k}`);
  if (!/^FR-\d{4}$/.test(s.fr || '')) problems.push(`${s.fr}: not a feature id`);
}
if (problems.length) { console.error(problems.join('\n')); process.exit(1); }
console.log(`${scenarios.length} scenarios, ${new Set(scenarios.map(s => s.area)).size} areas`);
if (!base) {
  for (const s of scenarios) console.log(`  ${s.fr}  ${s.url.padEnd(16)} -> assets/${s.file}  (expect "${s.expect}")`);
  console.log('\nno --base given: nothing fetched');
  process.exit(0);
}

const out = existsSync(MANIFEST) ? JSON.parse(readFileSync(MANIFEST, 'utf8')) : {};
let failed = 0;
for (const s of scenarios) {
  const url = base + s.url;
  const [w, h] = s.viewport || [1400, 900];
  const dom = spawnSync(CHROME, ['--headless=new', '--disable-gpu', '--dump-dom', `--window-size=${w},${h}`, url],
    { encoding: 'utf8', timeout: 60000 });
  const text = (dom.stdout || '').replace(/<[^>]+>/g, ' ');
  if (!text.toLowerCase().includes(s.expect.toLowerCase())) {
    console.error(`FAIL ${s.fr} ${s.url}: "${s.expect}" not in the page — no screenshot taken`);
    failed++;
    continue;
  }
  const target = join(ROOT, 'assets', s.file);
  mkdirSync(dirname(target), { recursive: true });
  const shot = spawnSync(CHROME, ['--headless=new', '--disable-gpu', '--hide-scrollbars',
    `--window-size=${w},${h}`, `--screenshot=${target}`, url], { timeout: 60000 });
  if (shot.status !== 0 || !existsSync(target)) { console.error(`FAIL ${s.fr}: screenshot failed`); failed++; continue; }
  const bytes = readFileSync(target);
  out[s.file] = { fr: s.fr, area: s.area, sha256: createHash('sha256').update(bytes).digest('hex'),
                  bytes: bytes.length, expect: s.expect, takenAt: new Date().toISOString() };
  console.log(`ok   ${s.fr}  assets/${s.file}  (${bytes.length} bytes)`);
}
writeFileSync(MANIFEST, JSON.stringify(out, null, 1) + '\n');
console.log(failed ? `${failed} failed` : 'all claims held');
process.exit(failed ? 1 : 0);
