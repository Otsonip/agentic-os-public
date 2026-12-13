---
area: surfaces
owns: [app/src/main/java/fi/otsonip/agentic/app/render/, app/src/main/resources/static/app.css, core/src/main/java/fi/otsonip/agentic/core/protocol/, core/src/main/java/fi/otsonip/agentic/core/registry/, core/src/main/java/fi/otsonip/agentic/core/gen/, core/src/main/java/fi/otsonip/agentic/core/graph/]
---

# surfaces

## 4.16 The 3D workspace (phase 1)

`/workspace3d` serves the head-tracked scene that was measured on the RayNeo GT glasses: WebHID reads
the IMU in the browser (~460 Hz), the yaw is computed on the page, and one WebGPU pass per eye draws
the bar in side-by-side stereo. It is reachable from the palette as "3D workspace".

Phase 1 is deliberately a *served* scene, not a rewritten one: the document, its modules and the one
GLB it loads are the files that were measured, so nothing drifts between "what worked on the glasses"
and "what the app shows". Phase 2 (scene driven by `scene.emit` instead of its own demo, shell and way
back) is open work, and needs a GPU-capable browser to verify — which is why it is not claimed here.

- **Code:** `static/workspace3d/` (index.html, scene-gpu.js, world.js, props.js, quat.js,
  art/bar_counter.glb), `Workspace3dController`.
- **Proof:** `Workspace3dTest` (route redirects; all six resources present; the scene still loads the
  GPU renderer) and a live check: html 54 968 B, GLB 322 376 B, `scene-gpu.js` 200.

## 4.28 A picture is not finished because it was drawn

`ui.judge` reads the current surface as a tree and answers with numbers: components that nothing points
at, children that do not exist, cycles, containers past the fan-out limit, chains past the depth limit,
text longer than a card should hold, and blocks that repeat identically. Findings carry `id`, `kind`,
`measured`, `want` and a sentence naming the part — a number to change, not a hunt.

- **It is the tree-level half on purpose.** Collisions and margins need laid-out boxes; that is what
  `tools/layout-check.mjs` measures in a real browser. Splitting the two keeps `ui.judge` hermetic — no
  Chrome, no network — and makes the rendered half an explicit, slower check.
- **The model gets text, not pixels.** The judge is how "looks fine" becomes something the model can act
  on in the same turn it rendered.

- **Proof:** `UiJudgeTest` (6) — a clean tree reports its shape, an orphan is named, a dangling child is a
  broken reference, depth is measured against the limit, a repeated block is caught, and an empty surface
  is a verdict rather than a crash.

## 4.35 The trace: how this screen came to be

`GET /trace` shows the view's own origin as five layers, and every line on it is a quotation from a document
or a piece of code — nothing is written by the model.

| Layer | What it is | Read from |
|---|---|---|
| process | the story the other layers prove | `docs/process/*.yaml` |
| scenario | a Gherkin scenario with a matching `@trace` tag | `spec/features/*.feature` |
| invariant | a TLA+ invariant, `assumed` unless TLC has run | `spec/tla/*.tla` |
| code | the class that implements it | `app/…` / `core/…` |
| graph | the run-time trace of the turn | `/api/state.traces` |

The chips across the top are steps (`p1`…`p3`); clicking one asks `POST /api/trace/slice` for that slice and
swaps it in place, so the page never reloads and the selection is recorded as a view revision.

Three rules the page follows:

- **A quotation, never a summary.** The title is the sentence from the document. If a document has no line for a
  slice, the page shows a *gap* — an honest absence, not a filled space.
- **A status has a source.** `passed` comes from a test run, `verified` from TLC, `assumed` means nobody has run
  the checker; a hand-marked status is never shown as proof.
- **The layer names are chrome**, so they follow the request's language (English by default, Finnish on request)
  while the quotations stay in the language they were written in.

Measured 2026-12-08 against a running instance: `/trace` 200 with five layer rows and four step chips; a
`POST /api/trace/slice` for `p3` returned the selected slice in place.

- **Proof:** `TraceTemplateTest` (7, including the language switch), `TraceLensViewTest` (2),
  `TraceSliceEventTest` (2), `TraceCompilerTest` (5), `TraceExportToolTest` (3).

**Ask it a question instead of reading everything.** `/trace?q=` takes four questions — *why is the release late*,
*why was this write refused*, *what did the model actually see*, *does this document really describe the code* — and
each one selects the layers that can answer it and the lens that decides what counts as evidence. Everything else
is dimmed rather than deleted, and a layer the question needs but the product does not render yet is named in one
sentence: *"execution, topology — the rows exist in the ledger and the workflow graph, the projection does not."*
A slice that silently drops a layer is a summary pretending to be a view.

Two of the layers are not documents at all. **Execution** is an aggregate over the ops ledger — one row per
event kind with the count and the median duration — and **topology** is the workflow graph plus the egress
verdicts. They are composed from the stores they already have, never copied, and they are shown as their own
card above the trace so a missing number cannot hide inside a document's silence.
