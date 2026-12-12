---
area: context
owns: [app/src/main/java/fi/otsonip/agentic/app/ops/, app/src/main/java/fi/otsonip/agentic/app/web/ContextController.java, app/src/main/resources/templates/context]
---

# context

## 4.13 A prompt that cannot grow without a limit

A session's message list grows for as long as the session lives, and until now every turn sent all of
it. Nothing fails when that happens — the model starts forgetting the middle, and quality drops in a
way no test notices. `agentic.context-budget` (default 6000 tokens, roughly 24 000 characters) makes
the drop controlled:

- the **system prompt is always kept whole** — summarising the rules is the definition of a wrong trade;
- the **oldest turns are replaced by a digest** that is *built*, not generated: how many messages were
  dropped, what the user asked (first five, clipped), which tools ran, how many failed. Asking a model
  to summarise its own history costs a call and can invent facts; counting cannot;
- the **newest turns are kept verbatim**, because that is what the turn is working on;
- the digest is **visible in the chat** as a collapsed block — the model did not see the older turns,
  and the user can read exactly what it saw instead;
- the session keeps everything anyway — the budget decides what the model *sees*, not what exists, so
  the transcript, the UI and a report still have the whole conversation.

- **Proof:** `ContextBudgetTest` (short stays untouched; 80 messages fit with digest and tail; the
  digest counts instead of inventing) and `ContextBudgetWiringTest` (a 200-message session sends a
  prompt inside the budget, with `vanha kysymys 0` present in the digest, and the session unchanged).

## 4.23 The context, observed

Every model call writes one line to `data/context.log` and appears on `/context`: session, agent, **model**,
budget, prompt tokens, messages in/out, whether compaction ran, the digest size and the latency. `GET
/api/context?limit=` is the same rows as JSON.

- **Compaction is measurable, not asserted.** `compaction 0×` in the summary is the honest answer for a
  short session; when a long one crosses the budget, the count moves and the digest size appears on the row.
- **The model is on the row, not on the session.** It can be switched between turns (the router reads the
  user's setting per call), so "which model answered turn seven" is only answerable per call.
- **The prompt is a number.** `768 / 6000 tok (13%)` with a bar: the distance to the budget is visible
  before it becomes a surprise.
- **Written by the loop**, in the same file/append style as the other audits, and never thrown: a turn that
  already ran must not fail because its telemetry line could not be written.

Measured with the deterministic stub, one turn:

```
calls 4 · sessions 1 · compaction 0× · max 768 tok · avg 638 tok
12-07 06:21:48  …71CC07  stub·deterministinen demo  768/6000 (13%)  8→8  NO  0 ms
```

The four calls are the four model turns of that request (tools open, then closed), and the prompt grows
509 → 597 → 680 → 768 tokens — which is exactly the thing a person cannot see from the transcript.

- **Proof:** `ContextTelemetryTest` (4) — every call is one line, newest first; the summary counts
  compactions, sessions, max and average prompt; the model is recorded per call; a broken line costs one
  row and a missing file is empty.

## 4.34 The ledger: what a resource costs

`/ops` answers one question about every resource the product spends: *how much, and who waited.* It is one table
(`events` in `data/ops.db`) with five kinds of row, each written by the code that owns the resource — not by a
caller that could forget:

| Kind | Written by | The number it carries |
|---|---|---|
| `tool.result` | `AuditLog` | how long a tool took, and whether it succeeded, was invalid or was refused by policy |
| `llm` | `ContextTelemetry` | per model: calls, average ms, prompt tokens |
| `review` | `ReviewLedger` | how long a report waited before a person opened it as work |
| `request` | `RequestLedger` | the wait until the first content reached the browser, and the whole turn |
| `storage` | `RequestLedger` | each write to disk: bytes and milliseconds |
| `proposal` | `ProposalLedger` | a draft the analysis loop produced, and how many measurements it rested on |

The page shows three of them as separate blocks — tools and models as a table, the human gate as
*Waiting for a person*, and the two last ones as *Turns and writes*:

```
2 turns · first content 5 ms median, 5 ms slowest · whole turn 53 ms median
0 view writes · 2 with nothing to store · 0 kB on disk · slowest write 0 ms
```

Three things about the numbers matter more than the numbers:

- **The first byte is the wait a person feels.** A turn that renders in 53 ms but produces its first word after
  40 s is slow in the only way that counts, and the two are reported separately.
- **A skipped write is not a write.** A turn that produced an empty surface writes nothing; counting it as a
  write would flatter the number, so it is shown as *"with nothing to store"*.
- **Waiting is not reading.** `review` measures report created → opened as work. How long a person then spent
  reading needs a second timestamp the product does not have, and the page does not claim it.

`GET /api/ops/efficiency` returns the same figures the page renders, including the alert list — an alert exists
when a tool has at least five calls a day and two days in a row under 80 % success. It names what **not** to fix
too: when a tool's failure is a validation error, the model is not the cause.

The sixth row is the one that measures a person's *inaction*: a proposal drafted and never filed is a
number on the page, not a silence. `ops.propose` writes it; filing a report is still the only way a draft
becomes work.

**What is not here:** cost in money (no price list is configured) and per-user accounting (the actor is recorded,
the sum is not). Both would need a second table, and neither is needed to answer "is this expensive or slow".

**Proof:** `RequestLedgerTest` (7), `ReviewLedgerTest` (2), `OpsAlertsTest`, `EfficiencyTest`; and the live page
read during a stub turn: *"2 turns · first content 5 ms · 2 with nothing to store"*.

## 4.37 The gate: what an approval is, and how many people must sign

An approval is not a click. It is a claim about evidence (ADR-0016): **the claim**, **the evidence** (a kind, a
reference and a hash), **the falsifier** — the sentence that would make the claim false — **what undoing it
costs**, and **the residual**: what this package did not check. A package missing any of those is refused, and
refused with every reason at once, because a person fixing a form should not submit six times to learn six
rules.

`GET /api/workflow/approve` takes those six fields plus `approvedBy`; `POST /api/workflow/cosign` adds a second
signature to a gate that has one and needs more. `GET /attention` is the page: what waits, and for anything
answered, the package it was answered against — claim, signers, hash, undo path, residual. `GET
/api/approval-policy` says the rule in force, so a reader does not have to assume it.

**How many people must sign is a setting.** `agentic.approval.signers` (or `AGENTIC_APPROVAL_SIGNERS`) defaults
to **2**, because one signature is not a second pair of eyes. Set it to **1** for a single-operator install —
someone running agentic·os for themselves cannot produce a second person at 2 a.m., and a gate nobody can open
is not a gate, it is a wall with a form on it. The setting applies to **irreversible** acts; a reversible step
still needs one signature. Values outside 1..9 stop the application at startup rather than at the first gate.

The count is of **distinct people**, not of clicks: signing twice with the same name — whatever the
capitalisation — is one signature. Every attempt lands in the ledger as `kind=attestation` with `outcome=sign`
for a gate that stays closed and `outcome=approve` for the one that opens, and each row records the `policy`
and the `signers`, because "approved" without the rule it was approved under is a fact without a standard.

**Saying no is a first-class answer.** `POST /api/workflow/reject` takes `name`, `step`, `person` and `reason`;
the reason is required, because a no without one cannot be acted on. A rejection is not an error: it fails the
gate, clears whatever half-collected signatures were waiting (a refused gate must not be openable by one more
click), and keeps the sentence that refused it.

**The two uncomfortable numbers are recorded.** `/ops` shows approvals, refusals, the **rejection rate** and the
**median reading time**. The rate is the only direct evidence that the gate is a gate: a quarter of approvals with
no refusals is a signature routine, however good the form looks. The reading time is measured from the moment the
page first rendered the gate to the moment the answer was recorded, and it is labelled for what it is — a
per-process measurement, -1 when the gate was never shown rather than 0, because an unmeasured interval is not a
fast one.

**A decision may carry its alternatives, and only from the document.** `FEATURES.md` §10.2 is the one place an
option can come from: a row per alternative with what it costs and whether it was the one taken. The generator
reads that table and nothing else, so `O1` — *step level with a skeleton* versus *draft → final*, 0 days against
1 day — renders as two lines with the chosen one marked, and `O28`, which has no rows there, renders as
*"no answer path yet — a decision needs options before it can be answered"*. The page never invents an option: an
alternative nobody weighed is worse than none, because it invites a choice between things that were never on the
table.

**Proof:** `AttestationTest` (7), `ApprovalPolicyTest` (6), `AttentionPageTest` (3); and two live runs — with
the default policy an irreversible gate answered `202 {"signed":1,"required":2}`, the same name again stayed at
1, and a second person opened it; with `AGENTIC_APPROVAL_SIGNERS=1` the same package opened with one signature.

## 4.38 Where the time went: four buckets, measured

A run is not slow; a *part* of it is. `/process` (and `GET /api/process`) splits one run's time into the four
buckets ADR-0015 names: **work** (an agent was doing the step), **wait: human** (a gate was open), **wait:
external** (waiting on something outside), and **queued** (startable, not yet started). The numbers come from the
engine's own transitions — `begin`, `complete`, `approve` — so they are measured rather than estimated.

**wait: external is drawn empty on purpose.** Nothing in this process instruments the model call apart from the
step that contains it, and a zero-length bar would claim there was no external wait. The JSON says
`"externalWaitMs": null`; a missing measurement is not a measurement of zero.

**The bars are shares of step time, not of the wall clock.** Two parallel steps each work in the same second, so
the sum of the buckets can exceed the run's elapsed time — the page says both numbers instead of shrinking a real
wait to fit a chart.

**What this gives you.** A bottleneck is now the longest bar with a number beside it. Before, "the process is slow
in review" was an opinion that could not be argued with, which is exactly the kind of claim this product exists
to stop making.

**Proof:** `ProcessTimeTest` (6) — the human wait grows while the gate is open and never shrinks when it opens;
the external bucket is null; a step behind a closed gate has worked 0 ms; an unstarted workflow has no report.
Live with the stub model: `wallMs 8746, workMs 61, humanWaitMs 6488, queuedMs 2234, externalWaitMs null`.
