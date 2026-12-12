---
name: docs-and-gates
description: Use when writing docs, ADRs, or feature rows in agentic-os. Register and link rules.
tags: [docs, adr, features, process]
---

# Documents are part of the build

## Where things live

- `docs/FEATURES.md` — the register. Every feature in the manual has a row; `docs_check.py` fails on a
  mismatch. Rows move `planned → building → shipped` with a date and the test that proves it.
- `docs/ADR-*.md` — decisions. An ADR that nothing links to is an orphan and `docs_check` fails it: link it
  from `docs/HANDOFF.md` or `README.md`.
- `docs/manual/en/` — the user-facing truth (features, operations, stack). Update it in the same commit as
  the behaviour, not after.
- `docs/PLAN-*.md` — what is next; delete or rewrite when it stops being true.

## Writing rules

- Numbers, not adjectives. "37 tools in the catalog, 7 offered" beats "much smaller".
- A decision records what was rejected and why; an ADR without a rejected alternative is a description.
- Keep the manual honest about limits: deferred work is named as deferred (W5.0c, W5.5) with its trigger.

## Never

- A credential in a document, a test, a commit or a log line. `.env` is gitignored; logs print
  `sha256:<8 hex>` only.
- A feature marked shipped without a test name in the row.
- A doc edit that fixes the doc but leaves the behaviour wrong.

## Images: three kinds, only two belong in the manual

| Kind | Belongs in the manual | Rule |
|---|---|---|
Evidence screenshot (the running product) | yes | `assets/<area>/<fr>-<slug>.png`, generated from `scenarios.json`, with a claim and a hash in `manifest.json` |
Architecture diagram (flows) | yes | source is `docs/architecture/*.html`, PNG rendered from it, so image and text cannot drift |
Mockup / proposal (something that does not exist yet) | **no** | lives in `brand/mockups/` or next to the plan; if shown in a doc it must say `planned, not built` |

A screenshot without a claim is decoration: it looks right on the day it is wrong. Every asset names the
thing it proves (`assertText`, `waitFor` + a text assertion), and `manual-shots --verify` fails when the
hash no longer matches a fresh render.

Alt text is the claim, not the filename ("the judge names two repeated blocks", not "screenshot 3").
Images are committed, because a review that cannot see the picture cannot see the change.

