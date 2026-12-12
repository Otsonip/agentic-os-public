# ADR-0014: design is a versioned graph, projected to three consumers

**State:** proposal — to be accepted before W1
**Date:** 2026-12-07
**Context:** World Builder (`otsonip/world-builder`) manages a world's prompt nodes on the filesystem:
`worlds/<world>/world/**/vN.txt`, images `vN-00k.jpeg`, scenes `scene.json` + `scene_spec`. It has no concept of
design: the palette is locked as a string inside the prompt, `render_depth` is a field of the scene, and
"locked, no deviation" is a comment nothing enforces. agentic·os, in turn, renders generated surfaces with one
global style (`app.css`) and does not know which brand, game or world a view belongs to.

The question: **how does design become a property of the system — inheritable, enforced, versioned and with a
computed impact — without creating a second truth, a second renderer or generated CSS?**

The constraints the owner set:

1. The whole design must be **hierarchical**: higher-level things reflect downwards, an area always belongs to
   something, and boundaries and conditions are defined.
2. The design must be a **governed architecture** whose specification and visual form are easy to inspect;
   development needs a UI that shows the whole level by level and the **ripple effects** of a change.
3. Generating something new must yield **sample versions of the chosen direction** as images, so a person can
   decide what works.
4. As with the generative UI, there is a **time machine** for moving between versions.
5. The system is built **in parts**: each step is useful and editable on its own.

---

## 1. Decision

**Design is a versioned graph that is a typed projection of the existing world tree, resolved in one place
(world-builder) and projected to three consumers (UI, image, engine).**

Six sub-decisions:

1. **The truth stays in files.** Every design node is `design.json` next to the directory it concerns; the world
   root is `design/world.json`, the brand root `otsonip/design/brand.json`. `design/graph.json` is a **generated
   index**, never edited by hand.
2. **The graph is typed and closed.** Tokens come from `DesignTokenRegistry`, rules from `DesignRuleRegistry`. An
   unknown key or predicate is an error, not a silent bypass. No expression language, no `eval`, no new runtime
   (`ADR-0004` option E stays rejected). The node type `lineage` is included and carries the source of the design
   language: `derivedFrom[{ref, borrowed, notBorrowed}]`, `negatives`, `fidelity` and `driftBudget` (see §1.1).
3. **Resolution is a pure function and content-addressed.**
   `resolve(world, binding) → ResolvedDesign {tokens, roles, rules, provenance, hash, projections{ui,image,engine}}`.
   Order: root to leaf, later wins, a lock needs an explicit `override` and a reason, otherwise resolution fails.
4. **One writer.** `world-builder` owns resolution, validation, versions and writes. agentic·os reads the resolved
   JSON through a `DesignSource` adapter (v1: HTTP + cache; it never writes to `worlds/`). Two resolver
   implementations would be two truths.
5. **A binding binds the role and the version.** A component declares its role in a `slots` manifest; a view's
   version records the `designRef` (`katto-kuutti@d4#sha256:…`). An old view does not change by itself; migration
   is a separate, reported operation.
6. **Versions are a DAG, like views.** `DesignVersion{world, version, parent, branch, delta, hash, reason}`;
   draft ≠ version; a checkout does not destroy the future; pruning 50 per world; publishing needs a reason and
   a person.

**What is a new truth here and what is not:** design brings one new truth (tokens and their inheritance) and
removes two implicit ones (the palette written into the prompt, the literals in `app.css`). It brings no new
renderer, no new language and no new execution environment.

### 1.1 The design language is part of the decision, not an add-on

A design language (atompunk, "the same language as a fighter jet", a Barragán-style beach bar) is not a mood but
**a claim of transferability**. If it is not modelled, it stays an adjective in the prompt and drifts in the first
variant. That is why `lineage` is a node type with three binding fields:

| Field | Required | Why |
|---|---|---|
| `derivedFrom[].borrowed` | yes | which invariants transfer — otherwise the loan is a pastiche |
| `derivedFrom[].notBorrowed` | yes | what is not transferred (function, scale, symbolism) |
| `negatives` | yes | the cheapest way to keep a style sharp: name what is not done |
| `fidelity`, `driftBudget` | yes | a number that separates "a reference" from "a school" |

`lineage` **owns no values**: it derives them into tokens and rules, and every derived value carries a `source`.
Otherwise two truths appear — a word in the prompt and a colour in a token.

Boundary: the **blending** of lineages (0.3 × A + 0.7 × B) is allowed only for tokens and motifs. Rules and
invariants are not interpolated; a hybrid is a new `lineage` with its own boundaries. This is written down so an
"averaged rule" never appears by accident.

---

## 2. Options (scored)

Criteria: **one truth**, **inheritance and power**, **enforcement**, **impact**, **cost**, **determinism**, **fit
with the code**, **safety**, **UI integrity**. Scale 1–5.

### A. A theme file per world (`worlds/<w>/theme.css`)

The current idea, extended: every world has its own CSS, agentic·os loads it.

- **+** Trivial to implement; no new concepts; familiar to a person.
- **−** Two truths: CSS is invisible to the image prompt and to Godot. No rules, no locks, no impact analysis.
  A design version = a git commit. agentic·os would have to run generated CSS, which breaks I1.

### B. A flat token file (Style Dictionary-like)

`design/tokens.json`: name → value, exported as CSS, as a prompt and as a Godot theme.

- **+** Machine-readable, cheap, existing tools.
- **−** **Flat**: no parent, no scope, no "who may change what". "Locked" is impossible without a tree, because a
  lock needs an owner. Impact cannot be computed, because there is no edge between a token and a scene. It scales
  to one world, not to three brands.

### C. ★ A design graph as a projection of the world tree, three projections

- **+** Inheritance and power are explicit; locks and `waive` are possible; impact is computed from the existing
  `contributors` edges (128 edges already); one resolver; a deterministic hash; no generated CSS (the UI gets
  variables, not rules); design versions on the same machine as view versions.
- **−** New vocabulary (spine/binding/projection) to learn; world-builder becomes a service agentic·os depends on
  over the network; the resolver must stay fast, or every render costs.

### D. Design only inside agentic·os (`data/design/`), worlds import it

- **+** One UI, one code path; no network dependency.
- **−** Wrong owner: a world's files are under world-builder and git, and design concerns them (the palette is in
  the prompt). A two-writer model over the same content is a known defect class. World Builder's own UI would
  also stay ignorant of design.

### E. An external design tool (Figma/tokens studio) as the truth

- **+** The best visual judgement; designers know it.
- **−** An external service cannot be an audit truth or a deterministic resolution; every generated surface
  lives its own life and drift is constant. Valid as an **import** (W8), not as the truth.

### F. Generated CSS from the design (per world or per request)

- **+** Full expressive power; no limits in the token model.
- **−** Breaks I1 (an AI artefact runs nowhere but L2) and A8; determinism and caching disappear; CSS becomes code
  nobody supervises. **Rejected outright.**

### The comparison matrix

| | One truth | Inheritance | Enforcement | Impact | Cost | Determinism | Fit | Safety | UI |
|---|---|---|---|---|---|---|---|---|---|
| A theme CSS | 2 | 3 | 1 | 1 | 5 | 3 | 4 | 2 | 2 |
| B token file | 4 | 1 | 1 | 2 | 5 | 5 | 4 | 5 | 3 |
| **C graph** | **5** | **5** | **5** | **5** | **3** | **5** | **4** | **5** | **5** |
| D agentic·os only | 2 | 4 | 4 | 4 | 3 | 5 | 3 | 5 | 4 |
| E Figma | 2 | 4 | 1 | 2 | 2 | 1 | 2 | 4 | 5 |
| F generated CSS | 1 | 4 | 2 | 3 | 3 | 1 | 2 | 1 | 4 |

---

## 3. Consequences

**Positive**

- Design becomes one resolution consumed by the UI, image generation and the game engine — not three lists that
  resemble each other.
- A change produces a measured impact report; the `contributors` edges make that cheap from day one.
- Design versions and the time machine come with the same principles as view versions (`UiVersionManager`), so the
  implementation can be copied rather than re-invented.
- Design patterns (a theme catalogue) become instantiable: a new world is born from a pattern with ready tokens,
  rules and a skeleton.

**Negative, and their price**

| Consequence | Price | Remedy |
|---|---|---|
| world-builder becomes a run-time dependency for agentic·os | one network hop + a new failure point | a cache (`data/design-cache/<world>/<hash>.json`) + the last known resolution offline; ETag, no polling |
| the resolver is on the critical path | slowness shows in every render | resolve only when the graph hash changes; precompute at start-up; a < 50 ms target |
| new vocabulary | learning, risk of misuse (spine vs binding) | two words the UI shows in different places; §2.1 of this document is the only source |
| two write paths to the files if agentic·os ever writes | corruption | **no write access** for agentic·os; a lease in world-builder |
| the number of design versions grows | disk and pruning | 50 per world, non-ancestors dropped, a snapshot rather than a graph copy |

**Wire format changes (additive, non-breaking):**

| Target | Change | Compatibility |
|---|---|---|
| `ComponentRegistry` | `slots: string[]` on a component | old surfaces work; a missing slot = no design |
| `UiVersion` | a new field `designRef` (nullable) | old versions without the field = `null` = the current style |
| `app.css` | literals → `var(--d-*, fallback)` | the fallback is the current value, so `d1` is bit-identical |
| `scene.json` | an optional `designRef` | current scenes work as they are |

---

## 4. Tests

1. **`DesignGraphTest`** — the scan produces the same graph as `design/graph.json`; an orphan `source.prompt` and a
   cycle are rejected; every one of 80 nodes and 27 scenes is found.
2. **`DesignResolverTest`** — 100 runs on the same input → the same hash; a locked token without an `override`
   fails; an `override` + reason is logged; a subset violation is rejected.
3. **`DesignProjectionTest`** — the same resolution produces `ui` variables, an `image` fragment and `engine`
   parameters; every key in a projection comes from a token (no constants in code).
4. **`DesignImpactTest`** — 50 random patches: the report's binding set == the set of bindings whose rendered hash
   changed.
4b. **`LineageTest`** — a `notBorrowed` item cannot appear in the resolution (thatch, say, in a Costa modern);
   `fidelity < 0.5` allows a deviation but marks it; blending changes no rule.
5. **`DesignVersionTest`** — a parent link, a checkout does not destroy the future, a diff at node/field level,
   pruning, a restart returns the same DAG.
6. **`DesignIsolationTest`** — world A does not see B's design; agentic·os's cache does not mix worlds.
7. **`DesignToUiTest`** — `d1` renders the current view bit-identically (an image hash); a token changed through
   roles shows in the view without regenerating the view.

---

## 5. Rejected

| Rejected | Why |
|---|---|
| Generated CSS from the design | breaks I1 and A8; determinism and caching disappear |
| An expression language for rules | `ADR-0004` E: a third language nobody supervises; a predicate registry is enough |
| Design in a database | the file is already the truth, git is the audit log, hand editing works |
| A design editor inside world-builder's UI | a second UI over the same data; agentic·os is already a view platform |
| Automatic approval of a design change | identity is the one thing that cannot be restored unnoticed |
| A design version for every token write | version bloat in 30 seconds (the same as G3 for views) |
| An external design tool as the truth | neither deterministic nor auditable; an import later |

---

## 6. Acceptance criteria for this decision

1. The same world resolves through the CLI and over HTTP to **the same hash** (test `DesignApiTest`).
2. `d1` produces the current look bit-identically; not one new CSS literal passes the gate.
3. A locked palette (8 colours) blocks a change without an `override`, and a blocked change names the node, the
   version and the options.
4. `impact` for a palette change lists 19 scenes and 3 plates in the katto-kuutti world, and the set matches the
   difference in rendering.
5. A checkout of `d3` renders the same hash as `design/versions/v003.json`, also after a restart.
6. A variant that breaks the `palette.locked` rule is not published as a version without a `waive`.
