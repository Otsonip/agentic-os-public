# TRACE — the document contract

**State:** in force 2026-12-05 (`TraceCompiler` implemented, T0 tests green)
**Date:** 2026-12-05
**Relation:** implementation `work/PLAN-TRACE.md` · the layer model `ADR-0004` · 3D `ADR-0002` · grammar
`BRAND.md` §6.1

This document defines **when a document is acceptable as a trace source**. The compiler does not guess: if one of
the six fields is missing, the document is not part of the model but a `gap`. That is why this is a contract and
not a guide.

---

## 1. The six fields

Every artefact must have:

| # | Field | Meaning | Required |
|---|---|---|---|
| 1 | `id` | a durable identifier, not a sequence number (e.g. `coord.claim`) | ✔ |
| 2 | `layer` | `process` \| `gherkin` \| `tla` \| `dag` \| `arch` | ✔ |
| 3 | `steps` | which slice it belongs to, 1–N (e.g. `p1`, `p3`) | ✔ |
| 4 | `source` | path + line where the text comes from (`spec/tla/Coordinator.tla:44`) | ✔ |
| 5 | `title` | the text that reaches the screen, not a summary | ✔ |
| 6 | `status` | `passed` \| `active` \| `violated` \| `unreached` \| `verified` | ✔ |

Plus an optional `data` (free key-values, e.g. `later`: `14 ms`) and `refs` (which other artefacts this relates to
in the same slice).

**The rules:**

- **T1** `id` is durable. Renaming is breaking; the old id stays in a `deprecated` list.
- **T2** `source` is checkable: the file exists and the line number lands within ±5 lines.
- **T3** `title` is a quotation from a document, not model-written. The compiler does not summarise.
- **T4** `status` comes from a source (a test run, TLC, the trace), never guessed by hand. A hand-marked status is
  `assumed` and shows as such.
- **T5** The same `id` may not appear in two layers.

---

## 2. Linking, per format

The link is written **into the document itself**. There is no central `links.yaml`: it drifts on the first day and
takes the ground from under the trust claim.

### 2.1 Gherkin (`spec/features/*.feature`)

A tag above the scenario. One scenario = one artefact.

```gherkin
  @trace.id:coord.claim @trace.layer:gherkin @trace.step:p1 @trace.status:passed
  Scenario: Two agents cannot hold the same exclusive lease
```

- `status` comes from the Cucumber run, not from the tag; the tag is only the default when there is no run.
- A scenario without `@trace.*` tags **is not** a trace artefact. It is an ordinary test.

### 2.2 TLA+ (`spec/tla/*.tla`)

A comment block before the definition. The compiler reads **only this block**, not the TLA+ language.

```tla
\* @trace id=coord.mutex layer=tla steps=p1,p3 status=verified
\* @trace ref=spec/features/coordination.feature:12
\* @trace invariant=MutualExclusion
```

- `status=verified` is allowed only if `run-tlc.sh` has been run and its result stored (`spec/tla/last-run.json`);
  otherwise `assumed`.
- The invariant's name comes from the block, not from a parser. This is a deliberate boundary: the *validity* of
  invariants is not validated from the document, only their existence.

### 2.3 Process (`docs/process/*.yaml`)

```yaml
trace: trace@1
id: coordination
title: Two agents, one view
steps:
  - id: p1
    title: Claim — an agent asks for a lease
    status: active
    refs: [coord.claim]
  - id: p2
    title: Fence — the token is granted
```

The process layer is the only one that cannot be derived from code. That is why it is hand-written and marked as
such: `trace: trace@1` says the file follows this contract.

### 2.4 A process graph / DAG (`*.json`)

The node itself is the artefact: `id` = the node's id, `title` = `label`, `status` computed from the run.

```json
{ "id": "t2", "type": "Process.Linear", "label": "Assembly",
  "trace": { "layer": "process", "steps": ["s2"], "status": "active" } }
```

In the DAG layer `steps` comes from the run-time trace: `/api/state.traces[]` gives the tool calls, their durations
and their order. A hand-written DAG is `assumed`.

### 2.5 Architecture (`docs/architecture/topology.yaml`)

```yaml
trace: trace@1
services:
  - id: arch.coordinator
    title: Coordinator — lease state and fencing
    source: app/src/main/java/fi/otsonip/agentic/app/coord/Coordinator.java:41
    steps: [p1, p2]
    status: active
```

### 2.6 Summary

| Layer | Format | Link | Status comes from |
|---|---|---|---|
| process | YAML | `steps[]` | by hand → `assumed` |
| gherkin | `.feature` | `@trace.*` tags | a Cucumber run |
| tla | `.tla` | a `\* @trace` block | a TLC run, or `assumed` |
| dag | JSON / trace | `trace.steps` | the run-time trace |
| arch | YAML | `steps[]` | by hand → `assumed` |

---

## 3. Gap vs error

| Situation | Result |
|---|---|
| An artefact refers to an unknown slice | **error** (the build fails): the link is broken |
| A slice has no artefact in some layer | **gap**: shows in the Health lens, fails nothing |
| `source` is not found | **error** |
| Two artefacts with the same `id` | **error** |
| A scenario without `@trace` tags | not an artefact, not a gap |
| A TLA+ block without `status` | an artefact, status `assumed` |

A gap is a product feature: it is the only honest way to show "this has not been tested". An error is the
developer's problem, not the user's.

---

## 4. Versioning

`trace: trace@1` at the top of a file. Adding a field is `trace@1.1` (backwards compatible); changing a field's
meaning is `trace@2` and needs a migration. The compiler rejects an unknown major version; it does not guess.

---

## 5. What this does not bend to

- **It does not replace code with prose.** `title` is one line; a long explanation belongs in the document
  `source` points at.
- **No numbers.** Numbers come from a `$` binding (the simulator, the trace, a test run). If an artefact contains a
  number, it sits in the `data` field, marked with its source.
- **No free form.** The compiler does not read structure out of Markdown; Markdown is the document `source` refers
  to, not a trace source.
