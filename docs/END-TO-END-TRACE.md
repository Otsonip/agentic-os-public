# END-TO-END TRACE — five layers, three lenses, one slice

**State:** specification — the view is not built yet (`/trace` today shows the document chain only)
**Date:** 2026-12-08
**Relation:** `docs/TRACE.md` (the document contract) · `ADR-0004` (generative UI layers) ·
`ADR-0007` (control plane) · `ADR-0015` (attention and process time) · source study:
`feature plans/lua generative ui moduls/end_to_end_trace_architecture.html`
**Mock:** `brand/mockups/trace-e2e-en.html`

A system that answers "why is this slow" and "why is this wrong" needs one object that holds both questions:
the same work seen from the business, from the contract, from the formal model, from the run and from the
machine. This document defines that object, its five layers, the three lenses over them, and the rule that
decides which slice a person is shown.

---

## 1. The five layers

Each layer is a **projection of the same trace**, not a separate document. Each one can be checked against
something that exists in the repository or in the ledger — that is the test for whether a layer is real.

| # | Layer | What it answers | The artefact it reads | Its metric |
|---|---|---|---|---|
| 1 | **Process** | *why* the work happens; stages, roles, gates, SLAs | `ProcessGraph` (`graph.load`, demo graphs, `agentic-os-build`) | stage duration, wait for a person |
| 2 | **Contracts** | *what* must be true; acceptance, refusal | `spec/features/*.feature` + `FR-xxxx` rows in `docs/FEATURES.md` | passed / active / violated / unreached |
| 3 | **Formal** | *what is permissible*; invariants and transitions | `spec/tla/Coordinator.tla` + the coordination protocol (`ADR-0003`) | invariant checked, states explored |
| 4 | **Execution** | *how* one transition actually ran | the turn's tool calls, leases, artifacts, `events` rows | ms per step, outcome class |
| 5 | **Topology** | *where* it ran and *who owns the state* | app / gateway / sandbox / egress policy / SQLite / `data/artifacts` | allow / deny, store, version |

A layer that cannot name its artefact is not a layer: it is a picture. The view renders **`not recorded`**
rather than an empty box.

## 2. What connects them

Connections run only between **adjacent** layers, and every connection carries an **id that both ends
already have**. A beam without a shared id is a drawing, not a trace.

| Connection | Relation | Concrete join |
|---|---|---|
| Process ↔ Contracts | *specifies* | stage `review` → `coordination.feature` scenarios + `FR-0019`; the stage badge counts its scenarios |
| Contracts ↔ Formal | *formalises* | `Given` → precondition (`ENABLED`), `When` → `Next` action, `Then` → postcondition / invariant `FenceUnique` |
| Formal ↔ Execution | *implements* | one TLA transition = one execution slice: `Acquire` → `claim.acquire` + its ledger row |
| Execution ↔ Topology | *deploys to* | each DAG node names its anchor: `host.*` tool → app, `sandbox.*` tool → container, egress → gateway |
| Formal ↔ Topology | *owns state* | `leases` → claim registry (memory) · `views` → `ViewStateStore` · `artifacts` → `data/artifacts/vN.md` |

## 3. The three lenses

Lenses are **projections across all five layers**, never extra layers. Exactly one is active; the others keep
their layout and lose their emphasis.

| Lens | What it highlights | Where the data comes from |
|---|---|---|
| **Data lineage** | payload schemas, `$metrics` bindings, who reads and who mutates which store; stale reads (a view opened from v2 while v3 is current) | Surface JSON, `Bindings`, `ViewStateStore`, artifact index |
| **Guardrail** | leases and fences, the tool-offer boundary, approval gates (HITL), the egress allowlist, budgets | `ClaimRegistry`, `Tools` offer set, `ApprovalGate`, `EgressPolicy`, `AutonomyPolicy` |
| **Health** | *design*: a stage with no scenario, an FR with no test, a transition with no DAG path. *runtime*: P50/P90 per stage, error rate, and the wait buckets from `ADR-0015` | `docs_check`, `inventory`, `events` |

A gap is rendered as a gap — a stage without a scenario shows "no scenario" in the Health lens and a solid
border when the lens is off. The view never fills a gap with a plausible example.

## 4. Which slice is rendered

Showing five layers and three lenses at once exceeds working memory, so the view is **generated per question**:

| Question | Slice |
|---|---|
| "Why is the release late?" | Process + Contracts + **Health** (waits and gaps) |
| "Why was this write refused?" | Formal + Execution + Topology + **Guardrail** |
| "What did the model actually see?" | Contracts + Execution + **Data** |
| "Does this document really describe the code?" | all five + **Health** in design mode |

Two modes over the same data:

- **Design** — audits the whole graph for completeness: uncovered stages, unformalised rules, unexecuted
  transitions. The metric is coverage, not time.
- **Runtime** — isolates one execution slice, dims every inactive branch, and lights the exact path from the
  business trigger to the store. The metric is time and outcome.

**Counterfactual replay** re-runs the slice with one value changed (`simulate.run` with a new parameter, no
model call) and shows the same five layers under the new numbers, marked *counterfactual*.

## 5. What the view refuses

1. **No second truth.** Every layer reads the store it already has. The view composes; it does not copy.
2. **No beam without an id.** A visual connection must name the two ids it joins.
3. **No gap papered over.** "Not recorded" is a rendered state, and the Health lens counts it.
4. **No model call to draw the trace.** The page is generated from documents and the ledger; a model may be
   asked to *summarise* a slice, but its summary is labelled as prose, never as a layer.

## 6. What exists, and what is missing

| Piece | Today |
|---|---|
| Document chain (process → scenario → invariant → code → graph) | `TraceCompiler` + `/trace`, five layers, four step chips |
| The request slice (intent → evidence) | designed in `ADR-0015`; not built — the four question slices are not the same thing |
| Execution rows with ms | a **layer** since 2026-12-09: `TraceLayers.execution` aggregates `events` into one row per kind with count and median, shown on `/trace` as a card |
| Leases and fences per node | `ClaimRegistry` + `claim.*` tools |
| Egress verdicts per node | `EgressAudit` + `/network`, and one **topology** row on `/trace` (allowed / refused) since 2026-12-09 |
| Stage time in four buckets | specified in `ADR-0015` (P2), not built |
| Lenses as projections | built 2026-12-09: `/trace?lens=` applies a lens to the model, and `/trace?q=` adds the four question slices of §4 — each selects its layers and its lens, and names the layers it cannot show |

The order is therefore: `ADR-0015` P2 (process time) → the execution and topology layers (they read the
ledger and the policy) → the lenses → the intent presets. Building the view before P2 would give it two layers
of real data and three of decoration.
