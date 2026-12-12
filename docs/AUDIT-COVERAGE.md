# Audit coverage — what can still be answered afterwards

**Date:** 2026-12-07 · **State:** an assessment of the present, not a plan · **Related:** FR-0039, FR-0040

The question this has to answer: *when something was slow or expensive, can I find out afterwards without
anyone remembering?* Today the answer is **partly** — and the difference lies in what is recorded about each
resource.

## What is recorded now

| Source | Fields | For |
|---|---|---|
`data/audit.log` | `ts, user, session, agent, tool, decision, ok, ms, args(digest), reason` | every tool call, including the policy decision |
`data/integrations-audit.log` | `ts, provider, action, host, ok, status, ms` | a call out through the broker |
`data/egress-audit.log` | `ts, sandbox, host, port, verdict, reason, bytes` | what the gateway let out and what it stopped |
`data/context.log` | `ts, session, user, agent, model, budget, promptTokens, messages, ms, compacted` | one row per model call |
`data/ops.db` (`events`) | `kind, actor, subject, outcome, ms, refs, units` | the ledger `/ops` reads: tool results, model calls, review waits |
`data/reports/` | the request, the draft, the accepted report | where the work started |
`data/ops.db` (`memory_sessions`, `memory_turns`) | the twin's memory | what was said, per session |
`data/memory/*.json` | the pre-2026-12-08 files, imported once and kept | what was said before the move |
`data/sessions/` | the stored surface and graph | what was shown |

## Assessment per resource

| Resource | What can be answered now | What **cannot** | The event still needed |
|---|---|---|---|
| **The model** | calls, model, latency, prompt size, summaries | completion tokens, price, retries, which model failed and why | `kind=llm` + `usage.prompt/completion`, `attempts`, `status` |
| **The LLM API** | a failure shows as a failed turn | HTTP status, rate limits, queue time, provider switch | the same row, `provider`, `http`, `retryAfter` |
| **The application** | tool duration, the path of a turn | total request latency, queue depth, memory, the slowest route | `kind=request` (route, status, ms) + an `/ops` summary |
| **The person** | approvals and grants (who, when), the **wait from a request to it being opened**, and since ADR-0016 **what was approved against**: `kind=attestation` carries the package hash, the claim and the residual — so the ledger can say which evidence the approver answered for; since 2026-12-09 a refusal is a row too (`outcome=reject` with the sentence that said no), and `readingMs` records how long the gate was visible before the answer | how long the review itself took, how many rows per review, how many rejections | `kind=review` (subject, start, end, outcome) — the open is recorded, the close is not |
| **Storage** | the files exist | growth per user, transcript size, image count, retention | `kind=storage` (path, bytes), daily |
| **Gates** | the present (`docs_check` prints it) | history: how often it failed, which rule, how long it took | `kind=gate` (name, outcome, ms, reason) |
| **Features** | the row exists in the register | which request produced the row, who asked, which commits | FR-0038: `report.id` in the row + `kind=feature` |

## One shared letter

All of the above fit into one shape that can be counted:

```json
{"ts":"2026-12-07T20:45:21+02:00","kind":"tool|llm|request|gate|review|storage|feature",
 "actor":"juho|agent-5f933a|system","subject":"tools.invoke|docs_check|FR-0038",
 "outcome":"ok|deny|fail","ms":412,
 "refs":{"session":"…","report":"r-17","feature":"FR-0038","version":"3"},
 "units":{"promptTokens":812,"completionTokens":122,"bytes":2048,"usd":0.0031},
 "reason":"optional, short"}
```

The rules: **never a payload** (args only as a digest), no personal data, no keys. A row is for counting, not
for reading — reading happens in `/network`, `/context` and `/sessions`.

## What this means

With the current logs **four** of ten questions can be answered:

1. who called what, and how long it took (`audit.log`),
2. which hosts were reached and which were stopped (`egress-audit.log`),
3. which model answered and how big the prompt was (`context.log`),
4. how long a request waited before a person opened it (`events`, `kind=review`).

Still unanswerable, among others: *which feature consumed the most human time*, *what the LLM API cost per
week*, *which gate fails most often*, *whether `data/` grows without bound*, *which is the bottleneck, the
model or the review*. Those are exactly the questions that measure scaling — which is why FR-0039 and FR-0040
are in the queue before there is more than one user.

## Tool call success rate — the metric that separates the cause

Today: `audit.log` carries `ok` (true/false) and a free-text `reason`. It says **that** a call failed, not
**why** — and the why is what tells you what to fix. So the outcome must be classified by a machine:

| `outcome` | Meaning | What it reveals |
|---|---|---|
| `ok` | the tool ran and succeeded | — |
| `schema` | the arguments broke the tool's schema | **the schema or its example is bad**, not the model |
| `not_offered` | the model called a tool it was not offered | **the instructions or the offered list are wrong** |
| `repeat` | an identical call the system rejected as a repeat | **a loop: the instruction is missing or the model is stuck** |
| `policy` | `PolicyGuard` refused | an expected boundary, not a fault — but watch for misuse |
| `tool_error` | the tool crashed or its environment was missing (docker, file, network) | **the setup is broken**, not the model |
| `timeout` | the time limit was exceeded | a whole-turn timeout or a slow dependency |
| `refused` | the tool refused on purpose (e.g. too large a scope) | a design boundary |

### Derived numbers

| Number | Formula | What it tells you |
|---|---|---|
| **success rate** | `ok / all` per tool, per model, per prompt version | the quality of a tool or a model |
| **first-call hit** | `ok and repairs=0` / all | can the model use the tool without a repair |
| **repair rate** | `schema / all` | whether the schema or example is understandable |
| **instruction following** | `not_offered + repeat` / all | whether the prompt is clear |
| **setup health** | `tool_error + timeout` / all | whether the environment is sound |
| **turn efficiency** | `turn_index` at a successful end | whether the tool is too complicated |
| **price per success** | `usd / ok` | whether the model is worth it, or a cheaper one is |

### Diagnosis table — the same number, a different conclusion

| Symptom | Likely cause | What changes |
|---|---|---|
| `schema` > 10 % on one tool | its props schema or one example is unclear | the schema + the example in the error message |
| `not_offered` > 0 | the model imagines a tool, or the list closed too early | the prompt's tool rules / the `toolsClosed` condition |
| `repeat` > 5 % | the instruction does not say "do not repeat", or the model cannot stop | the `repair` message + a turn-budget warning |
| `tool_error` > 2 % | docker, a path, the network or permissions | the setup, not the prompt |
| success rate drops when the model changes | the model cannot use the tools | apply the `ModelProbe` class (TOOL_READY) |
| same success rate, more turns | the tool is too complicated | split the tool or add defaults |

### Minimum implementation

1. `Tools.execute` writes one row per call: `kind=tool.result`, `tool`, `model`, `promptVersion` (the hash of
   the system prompt), `turn`, `repair`, `outcome`, `ms`, `argsHash`.
2. A daily roll-up in `data/ops/tool-stats.jsonl`: per (tool, model, promptVersion) the counts `n, ok, schema,
   not_offered, repeat, tool_error, timeout, p50ms`.
3. `/ops` shows the tables: tools by success rate, models, and prompt versions.
4. An alert (`OpsAlerts`) when a ratio crosses a threshold on two consecutive days — never on a single spike.

Those four are part of FR-0039 and FR-0040; without a classified outcome the whole resource ledger is numbers
without a cause.
