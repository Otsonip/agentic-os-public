# ADR-0004: the layer model of a generative UI — two doors, one IR

**State:** accepted 2026-12-05 (decision D: two doors, one IR)
**Date:** 2026-12-05
**Context:** `feature plans/lua generative ui moduls/` proposes that the AI writes Lua view modules and the Java
harness supervises them. The current implementation is a pure JSON surface. The question is which model is
right — or whether both have a place, and how the layers form so that the system scales while the AI always has
a bounded and predictable set of actions.

The constraints the user set:

1. **Lua is always the lowest layer the AI can reach.** Below it is the Java harness, which the AI does not
   write.
2. **Above Lua there may be an abstraction level (the JSON tool)** for agents and cases that need only the
   basic pieces — and because it is more efficient in ordinary cases.
3. **Lua is used when something new is being designed, or when real logic is needed.**
4. **Extending Lua is controlled:** control is kept while capabilities grow.
5. The concept must be **efficient and reliable for an AI** — the model must succeed in one or two calls, and a
   failure must be cheap and invisible to the user.

---

## 1. What a "layer" is here

A layer is not an API the AI learns separately. A layer is **the distance from the rendered truth** and, at the
same time, **the amount of power it grants**. Six levels, of which the AI reaches only two:

```
L5  SHELL            bottom bar, landing, chat frame, auth       — static, no AI
L4  RENDERER         design system, UiRenderer, app.css          — Java, no AI
L3  IR / PROTOCOL    Surface {root, components{id:{type,props,children}}}, $ bindings
                     ↑ the AI produces this data, but does not define it
L2  PRODUCERS        ┌─ Door A: JSON ops (declarative, bounded)      ← default
                     └─ Door B: a Lua module (imperative, sandboxed)  ← new/logic
L1  HARNESS          validation, sandbox, budgets, versions, audit — Java, no AI
L0  PLATFORM         JVM, Spring, files, the simulator            — no AI
```

Two invariants that make this one system rather than two:

> **I1. No artefact written by the AI runs anywhere except at L2.** Java, HTML, CSS and JS are never
> generated.
>
> **I2. Both doors produce the same IR.** JSON ops are not a second runtime but **a bounded set of
> constructors into the same IR**. What cannot be expressed with JSON ops is expressed in Lua — not in a
> third language.

A design rule follows, and it is worth keeping hard: **the JSON layer is a projection of Lua's capability
space, not an independent language above it.** If JSON ops could do something Lua cannot, there would be two
semantics and two truths. That does not happen, because both produce the same IR and the same validator checks
it.

The practical difference is therefore **expressive power and price**, not safety:

| | Door A — JSON ops | Door B — Lua |
|---|---|---|
| What is written | data (a recipe + parameters + patches) | code (build + on_event) |
| Expressive power | library components + bindings | the same IR + state, branches, loops, computation |
| Tokens per call | ~0.3–1 kt | ~2–6 kt (the whole module) |
| Model success rate (estimate) | high, a narrow schema | middling, a larger surface |
| Price of failure | one retry, no visible damage | swap-on-valid: the previous view stays |
| When | 80 % of cases | a new shape, state, computation, an editor |

---

## 2. The options

Scored on the same criteria: **safety**, **expressive power**, **model reliability**, **price/latency**,
**strength of validation**, **control of extension**, **operational complexity**, **determinism**, **fit with the
existing code**.

### A. JSON-only (the current state, extended)

The model produces only validated surfaces; all logic lives in Java components.

- **+** Cheapest, fastest, safest. One validator. No sandbox. No new runtime.
- **−** The ceiling of expressive power is the number of components. Every new behaviour (a drag, a state
  machine, a computed value, a conditional structure) needs Java code and a release. After 40 components the
  library starts to bloat and the quality of the model's choice collapses.
- **Verdict:** the right *default*, not enough alone. This is Door A.

### B. Lua-only (the literal model of the feature plan)

All views are Lua modules, including "a new chat and a small side view".

- **+** One language, maximal expressive power, no component library bloat in the same way.
- **−** A trivial view costs 4–8× the tokens and carries the chance of a runtime error. The model's reliability
  in Lua is clearly weaker than in a narrow JSON schema. Every render goes through the sandbox → the sandbox
  becomes a single point of failure for the whole UI. Determinism is harder to prove.
- **Verdict:** rejected. Right direction (all execution is Lua), wrong scope.

### C. Two parallel models (a JSON surface + Lua's narrow `ui_tree`)

The feature plan's own model: the JSON tool produces a `ui_tree` (text/metric/input/button/table), Lua produces
a different tree.

- **+** Both simple on their own.
- **−** Two vocabularies, two renderers, two validations, two documentations. A component in one is missing
  from the other. The model cannot carry its skill between the doors. This is the most expensive maintenance
  shape possible.
- **Verdict:** rejected outright. Breaks I2.

### D. Two doors, one IR ★

Door A (JSON ops) and Door B (Lua) produce the same `Surface`; one validator, one renderer, one error shape. The
AI sees one tool namespace in which the doors are different prices of the same API.

- **+** 80 % of cases cheaply and safely; 20 % with expressive power. One semantics. A new component benefits
  both doors. The error model is shared (schema + paths + a repair hint).
- **−** Two producers to maintain; a risk that the JSON door becomes "almost as powerful" and the boundary
  blurs. It needs discipline (see §5, promotion).
- **Verdict:** **recommended.**

### E. A declarative DSL with expressions but no statements

JSON ops plus `{"expr": "p90 * 1.2"}`-style expressions. No `if`, no loops.

- **+** Covers the "computed value" cases without Lua; stays analysable.
- **−** A third language (an expression language) next to the two; the determinism, typing and error paths of
  expressions must be built separately. It easily grows into a full scripting language by accident.
- **Verdict:** not for v1. If it is later measured that more than half of the Lua takes are one expression
  long, it becomes worth it — and then it is an *optimisation*, not a new layer.

### F. A browser-side runtime (JS/WASM) instead of Lua

- **+** A richer ecosystem, animations, existing libraries.
- **−** The sandbox is harder to prove; bundles become a build chain (there is none now); determinism and
  server-rendered primacy disappear; the same code drifts onto two platforms.
- **Verdict:** rejected for now. Possibly later as a *renderer* matter, not a generation one.

### G. Packages only (the AI writes typed Java components)

- **+** The safest possible: everything is compiled, tested Java.
- **−** This is not a generative UI. Every new view needs a compile and a release. Iteration in minutes, not
  seconds. It is the opposite of the product.
- **Verdict:** rejected on the main path of generation; used as an *extension mechanism* (§6).

### The comparison matrix

| | Safety | Expressive power | Model reliability | Price | Validation strength | Extension control | Ops complexity | Determinism | Fit with the code |
|---|---|---|---|---|---|---|---|---|---|
| A JSON-only | ★★★★★ | ★★ | ★★★★★ | ★★★★★ | ★★★★★ | ★★ | ★★★★★ | ★★★★★ | ★★★★★ |
| B Lua-only | ★★ | ★★★★★ | ★★ | ★★ | ★★★ | ★★ | ★★ | ★★★ | ★★ |
| C Two models | ★★ | ★★★★ | ★★ | ★★ | ★★ | ★ | ★ | ★★ | ★ |
| **D Two doors** | ★★★★ | ★★★★★ | ★★★★ | ★★★★ | ★★★★★ | ★★★★ | ★★★ | ★★★★ | ★★★★★ |
| E + expressions | ★★★★ | ★★★★ | ★★★ | ★★★★ | ★★★★ | ★★★ | ★★★ | ★★★★ | ★★★★ |
| F JS/WASM | ★★ | ★★★★★ | ★★★ | ★★★ | ★★ | ★★ | ★ | ★★ | ★ |
| G Packages only | ★★★★★ | ★ | ★★★★★ | ★★ | ★★★★★ | ★★★★★ | ★★★★ | ★★★★★ | ★★★ |

---

## 3. The decision

**D. Two doors, one IR — plus three rules that keep it in check.**

1. **One namespace, four tools.** The AI does not choose a "language" but a *level*: `ui.template` (a recipe) →
   `ui.compose`/`ui.patch` (ops) → `ui.lua` (a module) → `packs.propose` (a new primitive). Every tool states
   its cost class and returns the same error shape
   `{ok:false, errors:[{path, expected, got, hint}]}`.
2. **The cheapest sufficient level is the default, not a preference.** The system prompt and the tool
   descriptions order the doors from cheapest to dearest, and `ui.lua` requires a `reason` field. The harness
   does not block the dearer door, but measures it (share of takes, rejection rate) and reports it.
3. **Everything that repeats is promoted.** A recurring Lua pattern becomes a component plus a recipe, and the
   Lua module is retired. That is how expressive power grows *in the library* (auditable, testable) rather than
   in generated code that rots.

---

## 4. How the layers look from the AI's point of view

To the AI the layers appear as **one staircase**, not four systems:

| Level | Tool | What the AI writes | Typical size | When |
|---|---|---|---|---|
| **T1 Recipe** | `ui.template` | parameters into a prepared surface | ~0.2–0.5 kt | "make a chat + side view", a report, a form |
| **T2 Patch** | `ui.compose` / `ui.patch` | a list of ops onto an existing surface | ~0.5–1.5 kt | changing the current view, one new card |
| **T3 Module** | `ui.lua` | Lua: `build` + `on_event` | ~2–6 kt | a new shape, a state machine, computation, an editor |
| **T4 Package** | `packs.propose` | a manifest + a component + tests | large, rare | a primitive that does not exist |

The selection rule given to the model explicitly (short, because a long rule is not followed):

```
1. Does the shape exist as a recipe?            → ui.template
2. Does a change to the existing view succeed?  → ui.compose / ui.patch
3. Is a state transition or a computed value needed? → ui.lua
4. Is the primitive missing entirely?           → packs.propose (do not fake it in Lua)
```

Rule 4 is the most important and the easiest to break: **Lua is not a place to invent components.** If Lua
starts rebuilding complex combinations of the same thing over and over, that is the signal that the missing
primitive belongs in the library.

---

## 5. Promotion: how the system scales without the generated code rotting

Three moves, each measurable:

**Promotion (Lua → a component + a recipe).** Candidate criteria the tool can compute:
- the module has been unchanged for ≥ 7 days,
- it is used in ≥ 3 views or ≥ 20 sessions,
- it does not call the `os_harness` bridge (a pure IR producer),
- its IR structure is constant across runs (the hash is stable across inputs).

When all hold, the system proposes: *"this pattern has 6 variants; promote `Timeline` to a component and replace
the modules with a recipe"*. A person accepts, then the modules are archived.

**Demotion (a component → Lua).** If a component never uses the full space of its props, or its variations are
always made with a Lua patch, that is a sign of the wrong boundary. The component is removed from the library (a
new component requires a removal) and the need is expressed in a module.

**Expiry.** A Lua module not opened for 30 days and not promoted is archived: its source and IR stay in the
history (time travel works), but it is not loaded into memory and not offered for reuse. Without this the system
quietly collects thousands of bespoke views that nobody maintains.

---

## 6. Controlled extension: four mechanisms, four gates

Lua's capability is grown only in these four ways — never by "giving a module more power".

| Mechanism | What it adds | Who may add | Gate |
|---|---|---|---|
| **1. Stdlib grant** | a pure library (`string`, `table`, `math`, `utf8`) | the envelope configuration | code review; no I/O, no clock, no randomness without a seed |
| **2. Host bridge** | an `os_harness.*` function (a tool, state, an event) | Java + an ADR | every function is explicit, validated and audited; no generic `invoke` hole without `PolicyGuard` |
| **3. Component package** | a new IR component | a person (the AI may propose) | schema + renderer + a golden test + `libraryVersion` |
| **4. Module package** | a reusable Lua library (`legal.cite`, `chart.axis`) | a person (the AI may propose) | a content hash, a manifest, static analysis, shadow replay |

Every package is **signed with a hash and versioned**, and every view binds it explicitly:
`libs: ["legal@1.2#sha256:…"]`. A view cannot silently "inherit" a newer library.

**Gates that apply to all four:**

1. **Static analysis before loading.** The manifest declares what the package needs (`requires.envelope`,
   `requires.libs`). Loading is rejected if the envelope does not cover the requirements, or if the source
   refers to a symbol that was not granted. No run-time surprise.
2. **Shadow replay.** A new package is run against recorded fixtures (samples of real views + their state) and
   the produced HTML is compared to golden files. A change that does not concern the package may not change the
   HTML by a single byte.
3. **Canary + automatic rollback.** A package is first activated for a bounded share of sessions; an error rate
   above the threshold → an automatic return to the previous version. The user always sees a working view
   (swap-on-valid applies to packages too).
4. **Kill switch.** Every package and every envelope sits behind one flag
   (`agentic.packs.<id>.enabled=false`) that works without a restart.

Also: **a package may not have more power than its caller.** If a view's envelope is P2, it cannot use a P3
package's function — even if the package is installed. Power belongs to the view, not the library.

---

## 7. The capability envelope: how "bounded actions" happen

One data object that travels with every view and is checked **twice** (statically at production and dynamically
at every event):

```json
{
  "id": "P3",
  "components": ["core@1", "graph@1"],
  "ops": ["template", "compose", "patch", "lua"],
  "lua": { "stdlib": ["string","table","math","utf8"], "bridge": [], "budgetMs": 250, "maxAllocBytes": 2097152 },
  "approval": "none",
  "determinism": "seeded",
  "versioning": "dag"
}
```

The levels nest (P4 ⊃ P3 ⊃ P2 ⊃ P1):

| Level | What it allows | Typical use | Approval |
|---|---|---|---|
| **P0 read** | static content, no actions | reports, documents, guides | no |
| **P1 basic** | core components, what-if without state | "a new chat + side view" | no |
| **P2 data** | tables, charts, the graph, bindings, simulation | a dashboard, analysis | no |
| **P3 logic** | Lua without the bridge: state, branches, computation | an editor, a form chain, a new shape | no (dev) / yes (prod) |
| **P4 host** | Lua + `os_harness` (tools, writes) | an agent that actually does things | always, per action |

Two rules make this safe:

- **Filter, do not reject:** the model does not see a tool or a component the envelope does not allow. It cannot
  fail at something it cannot call.
- **The envelope belongs to the view, not the session.** The same agent may make a P1 view for the chat and a
  P4 view for an approval card; power follows the artefact, not the agent. That prevents the whole class of
  "authority leaked from context" errors.

---

## 8. Efficiency: why this is faster for an AI than any single-layer model

| Case | Single layer (Lua-only) | Two layers (D) |
|---|---|---|
| "Make a new chat and a small side view" | ~3–6 kt of Lua + runtime risk | ~0.3 kt recipe, 1 call |
| "Add one card to this view" | the whole module again | ~0.4 kt patch, 1 call |
| "Change a threshold" | the module again | 0 calls (slider → what-if) |
| "Build an editor with a state machine" | the same | the same, but only in this case |

Three mechanisms keep the cost down:

1. **Recipes are documentation.** The model copies a working structure instead of inventing a new one. A
   recipe's token price is a fraction of a module's.
2. **Patch, not rewrite.** `ui.patch` targets stable role-based ids (`m.p50`, `cp.path`), so a change is tens of
   bytes.
3. **Partial re-render.** `on_event` returns the `dirty` ids; the harness renders only those nodes. An event
   costs tens of milliseconds with no model call.

The trade-off: two doors mean two ways to fail. That is why both return **the same error shape** and the same
validator is the only gate to the renderer — the model does not have to learn two error languages.

---

## 9. Reliability: what each door demands

| | Door A (JSON ops) | Door B (Lua) |
|---|---|---|
| Before the run | a JSON Schema per component, a `ui.validate` dry run | a syntax check, forbidden globals, envelope coverage, a smoke test of `build(ctx)` |
| During the run | no execution — only data | a step/time budget (250 ms), a memory limit, no clock or randomness without a seed |
| After the run | `UiValidator` (all errors at once) | `UiValidator` + an IR hash against golden tests |
| On failure | an error to the model, one retry | **swap-on-valid**: the old version stays active, an error to the model |
| Determinism | trivial (data + `$` bindings) | `ctx.seed`, `StrictMath`, `os.time`/`math.random` forbidden |
| Testability | golden HTML | golden HTML + `LuaSandboxTest` + fuzz |

The rule the user sees is the same in both doors: **a half-rendered view is never shown.** The difference is
only which version stays visible when generation fails.

---

## 10. Relation to the existing code

| Layer | Current | Change |
|---|---|---|
| IR | `core/protocol/UiProtocol` | none — this is the anchor of the whole concept |
| Library | `core/registry/ComponentRegistry` + `UiValidator` | more components, no structural change |
| Renderer | `app/render/UiRenderer` | more `case` branches, no structural change |
| Door A | `Tools` (`ui.render`, `ui.patch`, `ui.template`) | `ui.compose` + `ui.validate`; an ops-to-IR transformation |
| Door B | — | `core/gen/lua`: LuaJ, a sandbox, `build`/`on_event`, an IR adapter |
| Envelope | — | `core/capability`: P0–P4 profiles, filtering into `Tools.specs()` |
| Versions | `ViewStateStore` (a single snapshot) | `core/version`: the DAG, checkout, diff |
| Packages | — | `core/pack`: a manifest, a hash, static analysis, shadow replay |
| Audit | — | `PolicyGuard` + JSONL, the same row as tools |

An important note: **none of this requires changing the current rendering path.** The surface, the validator and
the renderer stay as they are; the new layers produce input for them and supervise it.

---

## 11. Open decisions

| # | Question | Proposal |
|---|---|---|
| O1 | Is a chat side view P1 or P2 by default? | **P1**: cheapest and fastest; P2 only when data is asked for |
| O2 | Does P3 (pure Lua) need approval? | dev: no, prod: yes once per view type |
| O3 | May the AI propose packages directly? | yes, but activation is always a person's (or `PolicyGuard`'s) |
| O4 | An expression language (option E) now? | **no**; first measure how many Lua takes are one expression long |
| O5 | Where do packages live? | `packs/<id>/` on the filesystem; a database only when there are dozens |
| O6 | Library versioning: semver or a hash? | a **hash** in the view's binding, semver in conversation |

---

## 12. What this does not mean

- Not that Lua replaces JSON ops. On the contrary: the better Door A is, the more rarely Door B opens.
- Not that every view must be versioned by hand. A version arises automatically from generation.
- No dynamic Java, no class loading, no AI-written HTML or CSS.
- No new renderer, no new protocol, no new component vocabulary.

---

## 13. Acceptance criteria for this decision

1. The same view is expressible both through Door A and Door B, and the result is **the same IR** (test: two
   producers, the same `Surface` hash for a given input).
2. Envelope P1 blocks a P3 component and P3 Lua in a view, even if the packages are installed (test:
   `CapabilityEnvelopeTest` + the `Tools.specs()` filter).
3. A broken Lua does not change the visible view (test: `HotReloadTest`).
4. A patch call produces a new version and the diff lists the changes at component level (test:
   `VersionDiffTest`).
5. A view made from a recipe is cheaper than the equivalent Lua module measured in tokens and latency (test:
   `tools/eval_views.sh`, 10 tasks, two routes).
