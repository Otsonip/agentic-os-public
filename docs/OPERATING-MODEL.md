# OPERATING MODEL — the AI uses it, a person decides

**Date:** 2026-12-05 · **State:** in force; this is the product's first principle
**Frame:** [`PRODUCT.md`](PRODUCT.md) · [`ARCHITECTURE.md`](ARCHITECTURE.md) · [`DEVELOPMENT.md`](DEVELOPMENT.md) ·
[`FEATURES.md`](FEATURES.md)

This document defines **who does what, with which resources, and how a decision comes to exist**. Everything
else — features, gates, ADRs — is a consequence of it.

---

## 1. The core sentence

> **The AI uses the system. The person watches, steers and approves.**
> The product's job is to make the person's **decision** cheap — not their work.

A person may also build and use it directly, but that is the exception, not the default. The default is: the
AI carries the work, the person carries the responsibility.

This is not a process question. It is an **architecture question**. If the UI is generated, the *shape* of the
decision can be chosen per situation: one card, a diff, two options side by side, or a runnable prototype. A
pipeline that hands a person prose forces them to read. A pipeline that hands them an **artifact** lets them
look and decide.

This conversation is the demonstration: a person wrote the core idea imperfectly, the AI filled the gaps,
produced an implementation proposal, and the person sharpened it in one sentence. That is the loop the product
has to contain — not only the development process.

## 2. The resource asymmetry

| | Person | AI |
|---|---|---|
| Time | scarce, interrupted, expensive | abundant, but measured in a token budget |
| Attention | one thread, working memory of ~4 items | wide context, shallow deliberation |
| Strength | taste, priority, responsibility, tacit context | speed, coverage, the repository as memory, stamina |
| Weakness | reading long specs, waiting | invention, over-generalisation, pleasing |
| Consequence | **the person's decision time is the bottleneck** | the AI's throughput is not a metric |

Three rules follow directly:

- **R1 — Minimise the decision surface.** One decision, 2–3 options, a recommendation, and reversibility. If a
  decision needs 20 minutes of reading, it is a design error.
- **R2 — Do not ask a person to read what can be run.** Review the artifact (prototype, diff, screenshot,
  test report), not a description of the artifact.
- **R3 — Do not ask the AI to guess what can be measured.** Tests, simulation, trace and determinism exist so
  that nobody has to believe anything.

## 3. Roles and authority

| Task | AI | Person | Gate |
|---|---|---|---|
| Recording an idea | ✔ default | ✔ | — |
| Shaping the problem (without a solution) | ✔ proposes | ✔ confirms | `shaped` |
| Producing evidence (test, simulation, demo) | ✔ | — | `validated` |
| Writing the spec (`T1…Tn`) | ✔ | refines | `specced` |
| Building a prototype in the sandbox | ✔ | — | `prototyped` |
| Review | ✔ prepares the package | ✔ decides | `review` |
| Approval (product, architecture, brand, safety) | ✘ | **✔ alone** | `approved` |
| Implementation into production | ✔ | ✔ if they want | `planned` |
| Gate (equivalence) | ✔ runs it | ✔ signs it | `gated` |
| Updating the self-improving memory | ✔ proposes | ✔ accepts | see §5 |

**One surface is an architectural requirement.** The person does not talk to agents; a **twin** mediates:
it delegates work, collects decisions and reports on a single strip. Many agents, one interlocutor — see
`work/PLAN-DIGITAL-TWIN.md` and
[`adr/ADR-0007-control-plane.md`](adr/ADR-0007-control-plane.md).

**Prohibition:** the AI never approves its own proposal when it changes promises, an architectural boundary,
the brand or authority. It may prepare the decision down to one click.

## 4. Choosing the method is choosing the presentation

"the method best suited to the situation" means, concretely, **which presentation makes this decision
cheapest**. The generative UI exists for exactly that.

| Situation | Wrong shape | Right shape | Components |
|---|---|---|---|
| A choice between two options | a long comparative essay | two views side by side + Δ | `Split`, `KpiRail`, `ScenarioCompare` |
| Review | "read this spec" | a diff + a runnable prototype | `Table`/diff, sandbox link |
| Incident | a flood of logs | claim + timeline + source | `Hero`, `Timeline`, `Provenance` |
| A demo is needed | slides | build it live | `SurfaceState(building)` → done |
| Approval | an email | one card: the decision, 2 options, the consequence | `Card` + `Button` + `Provenance` |
| Audit | a memo | five layers, one slice | `TraceStack` (UC-05) |
| A queue of decisions (20+) | four documents | one decision at a time, the queue beside it | `DecisionCard`, `OptionRow`, `RankList` (FR-0022) |

The rule: **the presentation follows the type of decision, not the type of data.** The same data can be a
table, a chart, a state or one sentence — and the right choice depends on what the person must do next.

## 5. A self-improving AI, steered by a person

The system has to learn: every session produces evidence about what worked. Learning is **recorded procedure
and memory**, not weight updates — and it is accepted with the same discipline as everything else.

**Loop:** observation → candidate → evidence → proposal → approval → use → measurement → pruning.

| What is learned | Where it goes | May it be adopted automatically? |
|---|---|---|
| A command that worked | a skill / the handoff | ✔ if repeated at least twice and tested |
| A failure and its cause | the skill's "traps" section | ✔ if there is a test for it |
| A new claim or priority | `PRODUCT.md` | **✘ — always a person** |
| An architectural exception | an ADR | **✘** |
| A brand exception | `BRAND.md` | **✘** |
| A model capability estimate | a `MEASURED` profile | ✔ only from measurement, never from impression |

**The levers a person keeps:** goals and non-goals (`PRODUCT.md`), forbidden categories ("no new components
this month"), budgets, and the kill switch. Without them, "self-improving" means "unsteered".

**Pruning:** every third cycle the memory and the skills are reviewed. An outdated lesson is more dangerous
than a missing one, because it is confident.

## 6. Sandbox: ready before approval

The default is not "write a spec, wait for permission, build" but **"build the proposal, let a person look"**.
That is allowed only under a tight boundary, because otherwise code appears without a case.

**The path:**

```
shaped → validated → specced ──► prototyped (sandbox) ──► review ──► approved ──► planned → building
                                        │
                                        └─ rejected → park / reject (the prototype remains as evidence)
```

**The sandbox contract (binding):**

1. **No authority.** No production tools, no user data, no network, no writes to `data/`. Only its own
   scratch space and deterministic fixtures.
2. **No second protocol.** The prototype uses the same `Surface` IR and the same validator. If it needs a new
   component, it proposes one — it does not route around the registry.
3. **A deadline.** A prototype expires in 14 days. An expired prototype is deleted; it does not linger as
   "almost done".
4. **A manifest.** Every prototype has a `manifest.md`: what it proves, how to run it, what it would touch in
   production, what is missing, and **what is lost if it is not adopted**.
5. **The same gate.** Adoption needs the same tests as any other work: schema ↔ renderer ↔ CSS ↔ test. The
   sandbox is not a shortcut; it is an earlier review.

**The review package for a person** (per R2) — at most one screen:

| Section | Content |
|---|---|
| Claim | one sentence + one number |
| Run it | a link or command that opens the prototype |
| Difference from production | what would change, how many of the three extension points |
| Evidence | test report + screenshot + determinism result |
| Decision | adopt / change (what) / reject — and the consequence of each |

**The cost guard:** at most **2 prototypes** at a time. A third means review is the bottleneck, not building —
and then you add review, not prototypes.

## 7. What this changes in the other documents

| Document | Change |
|---|---|
| `PRODUCT.md` | first principle: the AI uses it, a person decides; "decision time" is the product's metric |
| `FEATURES.md` | the lifecycle gains `prototyped` and `review`; the sandbox path is allowed from `specced` |
| `DEVELOPMENT.md` | the loop gains "prototype before approval"; the gate reviews an artifact |
| `ARCHITECTURE.md` | the sandbox's boundaries and adoption path: what may live there, what may not |

## 8. Tensions accepted on purpose

| Tension | Resolution |
|---|---|
| "no code without a case" vs. a finished prototype | a prototype is allowed only after `shaped` + `validated`; it is evidence, not a product |
| review capacity is the real bottleneck | max 2 prototypes, a decision card is mandatory, rejection is cheap |
| self-learning can learn the wrong lesson | evidence requirement + pruning + the kill switch |
| a person can bypass the process | allowed, but recorded: the bypass shows in the handoff and at the gate |
| the AI can "help" too much (pleasing) | C-02 (the truth boundary, `USE-CASES.md`) exists exactly for this |

## 9. Metrics

| Metric | What it tells you | Target |
|---|---|---|
| **decision time** (median) | whether the product exists | < 2 min per decision |
| decisions per week | whether there is a rhythm | 3–8 |
| % of decisions that had a recommendation | the quality of preparation | 100 % |
| prototype → adoption | whether the proposal lands | 30–60 % (too high means too little experimentation) |
| returns (`approved → shaped`) | whether the problem was understood | < 10 % |
| lines a person writes / lines the AI writes | whether the asymmetry holds | < 5 % |
| gates bypassed | the amount of discipline | 0 without a record |

## 10. Non-goals

- Not "the AI decides for you". Decision power stays with the person whenever a promise, money, safety or the
  brand is at stake.
- Not autonomous self-rewriting: the AI does not change its own rules without approval.
- Not a process that asks a person to read more than before. If a change increases reading, it is worse than
  the previous one.
- No prototypes without a manifest, and no eternal prototypes.
