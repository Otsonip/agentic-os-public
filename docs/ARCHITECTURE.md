# ARCHITECTURE — the architectural frame

**Date:** 2026-12-05 · **State:** in force; a change needs an ADR
**Product:** [`PRODUCT.md`](PRODUCT.md) · **Development model:** [`DEVELOPMENT.md`](DEVELOPMENT.md)
**Decisions:** `ADR-0002` (3D), `ADR-0003` (coordination), `ADR-0004` (layers), `ADR-0005` (3D runtime),
`ADR-0009` (egress), `ADR-0011` (capture), `ADR-0012` (tool retrieval)

This document does not describe every class. It describes **the rules no class may break** and the
boundaries that need a decision to cross. If the code and this document disagree, one of them is wrong — and
that is settled with an ADR, not with a comment.

---

## 1. Invariants

| # | Rule | What breaking it looks like |
|---|---|---|
| **A1** | The model produces **data**, not code. A surface is `{root, components{id:{type,props,children}}}`, the type comes from the registry. | an unknown type renders / `eval` / raw HTML in props |
| **A2** | **Numbers do not come from the model.** A `$` binding is resolved at render time from the simulator, the trace or a test run. | a number whose origin cannot be traced |
| **A3** | **Text comes from a document or from i18n**, not from the model inventing view content (the trace view). | hardcoded Finnish / "Sample text" |
| **A4** | **A validation error returns to the model**, not to the user. The whole surface is rejected or repaired. | a half-rendered view |
| **A5** | **Determinism is a feature.** Seeded simulation, `StrictMath`, fixed ordering, bit-stable rendering. | "same seed, different result" |
| **A6** | **One IR, two doors.** JSON ops and Lua produce the same `Surface` and pass the same validator. | a second UI tree or a second renderer |
| **A7** | **Versions and rendering are properties of the protocol**, not of the producer. An event bumps `revision`, never `version`. | every slider move is a version |
| **A8** | **The UI is generated, not written.** The exception is the shell (chat, version bar, dock), which is hand-written HTML — and even it carries no data. | a new hardcoded page per domain |
| **A9** | **A new runtime needs an ADR.** No new browser library, build step or renderer without a decision. | two truths about the same data |

## 2. Module map and direction of dependency

```
core/                        plain Java: no Spring, no I/O except paths passed in
├─ protocol/   Surface, Component, Patch            ← everything passes through here
├─ registry/   ComponentRegistry + UiValidator       ← the library and the gate
├─ graph/      ProcessGraph, GraphValidator, layout
├─ sim/        deterministic Monte Carlo             ← the numbers
├─ scene/      Scene model, projection, tessellation
├─ version/    UiVersion, UiVersionManager, DiffEntry
├─ trace/      TraceModel, TraceCompiler, slices
├─ coord/      leases, fencing, message bus
├─ egress/     host+port allowlist, default deny
├─ sandbox/    container runner, workspace, dependency lock
├─ tool/       catalog index for progressive disclosure
├─ skill/      SKILL.md library
├─ memory/     threads and artifacts (the table is the store; these files are the pre-2026-12-08 export)
├─ schedule/   cron slots and missed-slot policy
├─ telemetry/  events the ledger is built from
└─ policy/     roles, areas, risk, budgets

app/                         Spring Boot; may depend on core, never the reverse
├─ agent/      AgentService, Tools, AgentSession
├─ render/     UiRenderer, Bindings, SurfaceFactory, SceneRenderer, Svg, Html
├─ llm/        client, router, deterministic stub
├─ web/        controllers and page composition
├─ state/      SQLite ledger + the twin's memory, view state, versions
├─ coord/      Coordinator, ClaimRegistry, AgentRunner
├─ ops/        efficiency, alerts, proposals
├─ report/     request store and lifecycle
├─ auth/       users, sessions, dev auto-login
├─ integration/ broker and per-service tools
└─ i18n/       Messages, Languages, bundle wiring
```

**Rules:**

- `core` imports neither Spring nor any `app` package. That is tested and stays tested.
- HTML is produced **only** in `render/`. A `<div` string elsewhere is a bug — `web/PageViews` is the known
  exception, listed under weaknesses.
- Numbers are carried **only** by `Bindings`. A literal number in `SurfaceFactory` or a template is a bug.
- `web/` holds no business logic: it is a thin JSON view over services (`VersionController` is the model).

## 3. Extension points and their price

| What you add | Where you touch | The test you write | Price |
|---|---|---|---|
| A component | `ComponentRegistry` (schema) + `UiRenderer` (case) + `app.css` (block) + i18n when it has text | `UiRendererTest`: escaping, props, children | 0.5–1 d |
| A tool for the model | `Tools.specs()` + `Tools.execute` + one test (+ capability filtering) | a tool turn, and an error the model can repair | 0.5 d |
| A template | a `SurfaceFactory`-style builder + i18n | rendered HTML without a model | 1 d |
| A domain package | its own `@library` (types + tools + data), no new pages | same input → same shape | 1–2 w |
| A trace layer | compiler + 4 components + tags | gaps, determinism, no literals | see `work/PLAN-TRACE.md` |
| The 3D path | `Scene` model + projection + renderer | `SceneEquivalenceTest` | see `adr/ADR-0005-3d-runtime.md` |

**Rule:** if an extension needs more than three places in existing code, it was designed wrong. Three places
is the price the architecture promises.

## 4. Where the truth lives (and where it does not)

| Thing | Truth | Never |
|---|---|---|
| Numbers | simulator / trace / test run, through `$` bindings | model prose, a template, CSS |
| View structure | `Surface` (model or template) | a hand-written page |
| Text | a document (trace) or the i18n bundle | the model's own prose inside a view |
| History | `UiVersion` + the version store | session memory |
| Interaction state | `ViewStateStore` (what the user typed) | inside a version |
| Identity | `BRAND.md` | each view's own styling |
| Links between documents | the document itself | a central map |

## 4.5 Sandbox — where unfinished work is allowed to live

The sandbox is the only place where code may exist before it is accepted. It is a **zone, not an exception**
to the rules: invariants A1–A9 hold there too.

| Allowed | Forbidden |
|---|---|
| its own scratch space (`sandbox/…`), deterministic fixtures | writes to `data/`, the user's data, the network |
| the same `Surface` IR and the same validator | its own protocol, its own renderer, `eval` |
| a new component **as a proposal** (schema + case + test) | a new component straight into the registry |
| screenshots and a test report for review | production tools, bypassing `PolicyGuard` |
| a 14-day lifetime and a `manifest.md` | an eternal prototype with no owner |

**Adoption path:** prototype → review (`OPERATING-MODEL.md` §6) → approval → the same work as anywhere else:
registry + renderer + CSS + test + i18n. A prototype shortens the review, not the work. If it needs to cross
a §5 boundary, it stops at an ADR like everything else.

## 5. Boundaries that need an ADR

These are not settled in a plan or in code:

1. A new execution environment (WebGL, a browser library, a build step).
2. A new producer (Lua, a DSL, generated code) — see `adr/ADR-0004-generative-ui-layers.md`.
3. A persistence model (session durability, multi-node, an external store).
4. An authority model (who may change what, sharing, roles).
5. A breaking change to a wire format (`Surface`, `Scene`, `UiVersion`).
6. Model capability limits that block features (`MEASURED` profiles).

An ADR has a fixed shape: `State / Date / Context / Decision / Options (scored) / Consequences / Tests /
Rejected`. An accepted ADR is frozen; a new decision is a new number, never an edit.

## 6. Checklists

**Before starting** (architecture):

- [ ] Does the change cross a §5 boundary? → ADR first.
- [ ] How many §3 extension points does it touch? More than three → split it.
- [ ] Does it create a new truth (a second source for numbers, text or history)? Then no.
- [ ] Is it testable without a human eye? If not, define the measurable part anyway.

**Before merging:**

- [ ] `core` gained no Spring dependency.
- [ ] No HTML is produced outside `render/`.
- [ ] No new number is a literal.
- [ ] A new component has all four: schema ↔ renderer case ↔ CSS ↔ test.
- [ ] `mvn test` is green, and the new tests fail if the feature is removed — otherwise they test nothing.

## 7. Known weaknesses (honestly)

| Weakness | Effect | When it is fixed |
|---|---|---|
| Two 3D renderers (SVG and canvas) | risk of divergence | `SceneEquivalenceTest` keeps them equal; replaced only by WebGL |
| Sessions in memory | a restart loses the in-flight session object; the transcript survives in SQLite | L-01/L-02 done 2026-12-08; only the live object is in memory |
| Free-model quality | 14 turns, schema drift | pinned model in the demo; `MEASURED` profiles later |
| Trace relies on a hand-maintained `topology.yaml` | drift | a `source` check in the build; generation only if it becomes a burden |
| `ScenarioCompare` was sign-based | wrong colour | fixed in H5, see `work/PLAN-VERSION-GAPS.md` |
| `web/PageViews` builds HTML outside `render/` | breaks rule A8's letter | when those pages move into templates |
| No test booted the Spring context until 2026-12-08 | a compile-clean, unstartable app shipped once | `ContextSmokeTest` now covers it |

A weakness that is not listed is probably not yet found — which is not a proof that it does not exist.
