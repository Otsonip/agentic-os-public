---
area: chat
owns: [app/src/main/java/fi/otsonip/agentic/app/agent/, app/src/main/java/fi/otsonip/agentic/app/web/ChatController.java, app/src/main/java/fi/otsonip/agentic/app/web/, app/src/main/resources/templates/chat]
---

# chat

## 4.11 A bounded repair loop

A tool that rejects its arguments does not end the turn. The model gets a numbered correction — the
rule that was broken, the argument names the tool accepts, and **one call that would have worked** —
and may try again. The budget is `agentic.repair-attempts` (default 4, clamped 1–5) and it is counted
separately from `max-turns`, so fixing a call does not eat the conversation.

Only an **executed call that failed** charges the budget. Guard messages ("you already rendered
that") are guidance, not failures — an earlier version charged them too, and a merely chatty turn
ended in "repair budget spent". Repeating a call that already failed charges it, because that is a
stuck model rather than a new attempt.

- **Proof:** `RepairBudgetTest` (a fail that is corrected, a budget that runs out with an honest
  message naming the tool, a success that spends nothing).

## 4.14 Too big to start

Complexity does not arrive as one large request; it arrives as a reasonable-looking request that
happens to touch twelve files in three areas. By the time that is obvious, the work is half done and
the review is a rewrite. `plan.scope` takes the measurement **before the first write**:

```json
{"files": ["server.js", "db.js", "auth.js", "routes.js", "index.html", "app.js", "style.css"]}
```

It answers with one of three verdicts and the numbers behind it:

| Verdict | When | What the agent is told |
|---|---|---|
| `ok` | within limits | do it in one pass |
| `split` | crosses more areas than allowed | propose the batches, one at a time, and let the user choose |
| `too_big` | too many files inside one area | ask which part matters first; do not start writing |

It also says which files already exist and which are new, so "change the app" and "write twenty new
files" cannot be confused. Limits are `agentic.scope-max-files` (8) and `agentic.scope-max-areas` (2).

**The verdict is advice, not a veto** — the agent may proceed if the user insists. The point is that
nobody can say afterwards that the size was invisible. A live run with nine files in one area
answered `too_big` and the model told the user which batches it would do first.

- **Proof:** `ScopeAnalysisTest` (6): small is ok; three areas become three batches; one huge area is
  `too_big` rather than a fake split; duplicates and absolute paths are cleaned rather than counted;
  the tool reports existing vs new files; an empty list is refused instead of guessed.

## 4.17 Voice

Both directions through the browser's Web Speech API: the mic writes the transcript and sends a
finished sentence; the speaker reads answers, and a second press cancels mid-sentence. Text is the
fallback — no recogniser means the button hides.

- **Code:** `static/voice.js`, `chat.html`.
- **Proof:** `tools/voice-check.mjs` (10 checks against a real Chrome with a stubbed recogniser).
- **Limit:** real microphone latency is unmeasured (no device in the build environment), and the voice
  identity is still unchosen (BRAND.md §8).

---

## 5. Mission control

| Page / endpoint | Shows | Proof |
|---|---|---|
| `/agents` | six columns per agent: id, area, owner, status, presence, last heard; alerts above the table; per-row move/retire | `AgentsPageTest` (6), live capture in the manual |
| `/api/agents` | the same numbers as JSON, from `AgentEvents` | `AgentControllerTest` |
| `/api/agents/stream` | SSE, every 2 s — presence is a function of age, so the board must not wait to be asked | `AgentEventsTest` (4) + live TTL observation |
| `/api/alerts` | three thresholds only: agent gone, over budget, run blocked/stuck | `AlertServiceTest` (6) |
| `/artifacts` | cards per artifact, versions, run/delete buttons | `ArtifactsPageTest` |
| `/coord` | claims, messages, workflow status | `CoordController` tests |
| `/shared/{token}` | read-only view for a colleague | `ShareServiceTest` (8) |

**Alerts are derived, never stored.** The same registry and supervision that draw the table produce
the alerts, so an alert and a wrong-looking row are one fact rather than two opinions. A quiet but
idle agent is not an alert — a board that shouts about idle agents is a board nobody reads.

---

## 6. Operations and governance

- **Decisions registry.** Architectural decisions are a file with hashes; `tools/decisions.py --check`
  fails the build if the registry is stale (`docs/decisions.json`).
- **Documentation gates.** `tools/docs_check.py` checks headers, links, orphans, ADR numbering, the bug
  format (R-21) and the feature register's soft limits.
- **Audit log.** Tool decisions are appended to `data/audit.log` with allow/deny and the reason.
- **i18n.** FI and EN bundles, no copy in the base bundle (`I18nBundleTest`), and no Finnish strings in
  code outside the bundles by convention (`NoHardcodedFinnishTest`, with an explicit allowlist whose
  reasons are written down).
- **Model pin.** A pinned model is one model, not a chain; the stub is labelled as a stub
  (`models.json`, `LlmRouterTest`).

---

## 7. Where the register lives

The feature register is one file: [`docs/FEATURES.md`](../../../FEATURES.md). Every row has an id, a state, the
evidence behind it — a named test or a check — and the area that owns it. This manual does not copy it: a copy
would be a second truth, and the one thing this project keeps proving is that the second copy drifts.

What a reader usually wants from a list like that is not the register but the tour; the tour is the chapter
list above, one section per thing you can click.
