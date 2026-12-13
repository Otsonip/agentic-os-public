# ADR-0015: a request for attention is a process stage, and its wait is measured

**State:** in force 2026-12-08 — accepted by Juho
**Date:** 2026-12-08
**Context:** `brand/mockups/decision-walkthrough.html` and `brand/mockups/genui-analysis.html`
**Relation:** `docs/FEATURES.md` §10 (the decision queue) · `docs/ADR-0007-control-plane.md` (gates) ·
`docs/ADR-0003-coordination-protocol.md` (leases) · `docs/AUDIT-COVERAGE.md`

Four places in the product already stop and wait for a person, and each one has its own shape:

| Queue | Where it lives now | What a person sees |
|---|---|---|
| Decisions (`O1…O30`, `ADR-*`, `D1…`) | `ui.template {name:"decision"}` → `DecisionFactory` | hero + three KPIs + a ranked list |
| Work orders (bug / feature requests) | `/reports`, `ReportStore` | a table with an "open" action |
| Sandbox dependencies | `/sandbox/deps`, `DepsQueue` | a list with an approve button |
| Workflow approvals | `ApprovalGate`, `/api/approve` | a card inside the surface |

The same question is asked four times in four layouts: **"one human decision is waiting here — will you take
it, and what is the answer?"** And none of the four answers the second question: *how long did it wait, and
was that wait the reason the process is slow?*

The mockups ask for more than a restyle. `decision-walkthrough.html` shows the decision queue as a page with a
filter, an option row per alternative with its cost, a recommended alternative, and a footer that promises
"no model call". `genui-analysis.html` shows the process as a measured object: critical path with durations,
a distribution, a bottleneck ranking by share of variance, and a what-if that recomputes from the simulator.

The question this ADR settles: **how do we build one attention UI that serves decisions and every later
"a human must look at this" queue, and how does the time spent waiting become a measured part of the process
rather than a number in a slide?**

## D1. One protocol, several adapters — not one page per queue

A request for attention is data, not a screen:

```json
{
  "id": "O1",
  "kind": "decision",              // decision | approval | review | question | link | dep
  "title": "Show 'builds live' step by step, or as a draft→final version?",
  "detail": "The current implementation streams steps and shows a skeleton…",
  "status": "open",                // open | blocked | done | skipped | expired
  "blocking": false,               // does the process stop here?
  "options": [
    {"key": "a", "label": "Step level + skeleton", "detail": "No new work…", "cost": "0 d", "recommended": false},
    {"key": "b", "label": "Draft → final", "detail": "…", "cost": "+1 d", "recommended": true}
  ],
  "recommendation": "b",
  "unlocks": ["UC-01", "UC-05"],
  "source": {"path": "docs/FEATURES.md", "anchor": "10"},
  "stage": "gate:decision",        // the process stage this item holds
  "waitingSince": "2026-12-08T19:40:00Z"
}
```

An adapter reads one existing store and answers `list()`, `get(id)`, `record(id, choice, note, who)`:

| Adapter | Store (unchanged) | Renders as |
|---|---|---|
| `DecisionAdapter` | `Decisions` registry + `DecisionLog` | decision, options if the register carries them |
| `ReportAdapter` | `ReportStore` (JSON files) | work order: open / link |
| `DepsAdapter` | `DepsQueue` | dependency: approve / deny |
| `ApprovalAdapter` | `WorkflowService` gate | approval: accept / reject |
| `QuestionAdapter` | `AgentSession` open question | a question: answer |

`AttentionFactory` renders the union with the same components. A new queue costs an adapter, not a page.

**What this refuses:** the attention page never calls the model. A decision is a human act with a written
outcome; a model round-trip in that path would make the answer the model's, not the person's — and would make
"no model call" in the footer false.

## D2. One write path, and it writes twice

`POST /api/attention/{id}` with `{choice, note}`:

1. the adapter records the outcome in its own store (`DecisionLog.record` appends a table row, `ReportStore`
   moves a state, `DepsQueue` flips an approval);
2. the same call appends an **event** to the ledger (`state/Db.events`): `kind=attention.answered`,
   `subject=<id>`, `outcome=<choice>`, `ms=<time since waitingSince>`, `refs={kind,stage,run}`.

The second write is what makes the wait measurable. It reuses the table the ops ledger already has — no new
database.

## D3. Process time has four buckets, and only one of them is work

A stage's elapsed time is not one number:

| Bucket | Written by | A high value means |
|---|---|---|
| **work** | the agent/tool run in the stage | capacity: the stage itself is slow |
| **wait: human** | `attention.*` events | decision load: a person is the constraint |
| **wait: external** | `sandbox.deps.*`, egress waits, network | dependency: we are waiting on someone else |
| **queued** | `stage.blocked` (upstream not finished) | structure: the path is wrong, not the stage |

Calling a stage a *bottleneck* is a claim about one of those four. A page that shows only "share of variance"
(simulated) is a design statement; a page that shows observed wait times is a measurement. The product will
not present the first as the second.

## D4. Two sources, never mixed in one number

- **Simulated** — `ProcessGraph` + Monte Carlo (`sim/`), already implemented: P50/P90, critical path,
  criticality per node, sensitivity per parameter. Every simulated number carries `seed`, `runs` and the word
  *simulated*.
- **Observed** — the `events` table, filtered by `refs.run` and `refs.stage`. Every observed number carries
  `n` and, below `n = 5`, the words *too few runs* instead of a figure.

The analysis page may show both side by side; it may never average them together, and a test asserts that a
surface with both sources labels both.

## D5. Decisions are a stage of the process, not a separate world

The registry gains one field per row: `stage` (which process stage the decision holds) and, where the register
carries them, `options` with a `cost`. A decision's waiting time then appears in the process statistics as
`wait: human` on that stage — which is the missing piece that lets a report answer "why was the delivery
three weeks late" with *"the gate waited for a person 11 days"* rather than a guess.

`docs/FEATURES.md` §10 therefore grows two columns (`Options`, `Stage`); `tools/decisions.py` projects them;
`DecisionsTest` keeps them honest. Without that data the option rows render as "no alternatives recorded" —
an honest empty state, not a fabricated one.

## D6. The pages

| Page | What it is | Source |
|---|---|---|
| `/attention` | every open request, filterable by kind and by "blocks work" | adapters |
| `/attention/{id}` | one item: options, costs, recommendation, unlocks, source | adapter + `unlocks` |
| `/process/{graphId}` | hero + KPIs + flow with durations + distribution + bottlenecks + what-if | `ProcessStats` (observed) + `sim/` (simulated) |
| `/api/process/{graphId}` | the same numbers as JSON | the same service |

`/process/{graphId}` is the analysis mockup with its data sources named; `/attention` is the decision mockup
generalised.

## D7. Components — three new, three extended

| Change | Component | Why |
|---|---|---|
| new | `OptionRow` (`key`, `label`, `detail`, `cost`, `recommended`) | the visual core of a decision; no existing component is this shape |
| new | `AttentionQueue` (`items[]`: id, title, state, waiting) | the aside in both mockups; `RankList` cannot show state and waiting together |
| new | `StageBar` (`segments[]`: bucket, share) | "where the time went" as one bar per stage; nothing renders a segmented bar |
| extend | `RankList` (+ `detail`, `share`) | the bottleneck ranking shows a sub-line and a percentage |
| extend | `Sparkline` (accept a series already) | the mockups put a sparkline in every KPI — `Sparkline` exists; it needs to sit inside `MetricCard` |
| extend | `GraphCanvas` (+ `durations`, critical edges) | the flow already draws nodes and heat; durations and critical edges are missing |

All six are Surface components, so they are available to the model through `ui.render` too — the palette and
the analysis page are the same library, which is the product's whole claim.

## D8. What this costs, and in what order

| Phase | Deliverable | Acceptance |
|---|---|---|
| P0 | `AttentionItem`, `DecisionAdapter`, `/attention` page, `OptionRow`, `AttentionQueue` | the decisions queue renders on its own page; filters by state; **no write path yet** |
| P1 | `POST /api/attention/{id}`, `DecisionLog` write, ledger event | a click records a decision, `/ops` shows the row, a test replays the event |
| P2 | `ProcessStats` (SQL over `events`), `/process/{id}` with observed numbers | one real run of a workflow shows per-stage work and wait buckets |
| P3 | analysis page: flow with durations, distribution, bottleneck ranking, what-if bound to `sim/` | the mockup's content, each number labelled observed or simulated |
| P4 | `stage`/`options` columns in §10 + `decisions.py` projection | a decision's wait appears in the process stats |

Roughly one day per phase for P0–P1, and two for P2–P3, because P2 is where the ledger has to be fed by real
runs rather than by tests.

## D9. Risks that are real

1. **Observed data requires runs.** The demo graphs are simulated; the only process that actually runs today
   is the repository's own workflow (`agentic-os-build`) and the report queue. P2 must start from those, and
   the page must say "no observed runs yet" rather than borrow a simulated number.
2. **The register has no options for open decisions.** 39 rows in `decisions.json`: 30 decided with a reason,
   8 proposals with options (private, `docs/work/`), 1 open with `blocks`. The mockup's option rows need
   *written* alternatives; the UI can only be as rich as the register.
3. **Two clocks.** "Waiting since" is per item; a process stage may wait on several items. The statistics must
   attribute a wait to exactly one bucket or it will double count — a test with three overlapping waits is the
   way to keep that honest.
4. **A page that invites clicking must be reachable only by a person.** The attention page is a gate; it is
   behind the same authentication as the rest, and its write path is CSRF-protected like every other POST.

## D10. What is explicitly out of scope

- No second renderer: everything is `Surface` components, no hand-written HTML in a controller.
- No new database: the ledger is `events`.
- No model in the loop of a decision.
- No "AI summary of the bottleneck". The page states the measurement; the person draws the conclusion.
