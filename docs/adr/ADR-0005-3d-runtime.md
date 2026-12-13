# ADR-0005: the 3D runtime — two renderers, one truth

**State:** accepted 2026-12-05 (decision: B — client projection)
**Date:** 2026-12-05
**Context:** `ADR-0002` split 3D into three levels and left level C (WebGL) for later. Now `USE-CASES.md` requires
two things level B does not cover: UC-04's camera rotation with no model call, and V-02's movement in the space.
Also the RayNeo GT head pose arrives at 460 Hz — not every frame can be an HTTP request. The decision has to be
made before the 3D demos are built, not at the glasses.

## Why this is a decision and not a work order

The current 3D is **level B**: `SceneFromGraph` → `Scene.Model` → `Projector` (orthographic, deterministic) →
`SceneRenderer` → SVG on the server, the camera from props (`yaw`, `pitch`, `zoom`). It is screenshot-testable and
bit-stable — those are product features, not implementation details.

Camera rotation, however, needs a new projection 16–60 times a second. The three ways to do it differ in **where
the truth lives** — which is why this is an ADR and not a plan.

## The options

| | What | Cost | Deterministic | Camera rotation | Movement (V-02) | Risk |
|---|---|---|---|---|---|---|
| **A** | Fixed stereo: two `SceneRenderer` runs (± toe-in), a static SBS | 1–2 d | ✔ fully | ✘ not at all | ✘ | the demo looks like a hologram, not a space |
| **B** | Client projection: `Scene.Model` JSON to the browser, canvas 2D, the same maths as `Projector` | 3–5 d | ✔ if an equivalence test exists | ✔ 60 Hz | ✘ orthographic: zoom/pan, no walking | a second renderer → two truths without a test |
| **B+** | B + a perspective camera in the client | +2–3 d | ✔ | ✔ | ✔ (walking without a depth buffer) | the painter order fails near the camera |
| **C** | WebGL/WebGPU + a GLTF export | 1–2 w | ✘ (GPU, driver, device) | ✔ | ✔ | a new runtime, a new build chain, determinism gone |

Scored on the product's own criteria (determinism, expressiveness, cost, fit with the code):

| Criterion | A | B | B+ | C |
|---|---|---|---|---|
| Deterministic and screenshot-testable | 3 | 3 | 2 | 0 |
| Expressiveness (UC-04 + V-01) | 1 | 3 | 3 | 3 |
| Expressiveness (V-02 walking) | 0 | 1 | 3 | 3 |
| Cost (3 = cheapest) | 3 | 2 | 1 | 0 |
| Fit with the code (no new runtime) | 3 | 2 | 2 | 0 |
| **Total** | **10** | **11** | **11** | **6** |

## Decision

**B now. A remains the export and fallback path. B+ only if V-02 is scheduled. C is not done.**

The reason: A is the cheapest but dies at the first demo requirement (the camera does not move), and that
requirement is exactly what separates a 3D demo from a 2D view. C breaks two load-bearing promises of the product
(determinism, "everything is Java") and is not justified before meshes, shadows or textures are needed.

**The price is accepted deliberately:** a second renderer appears. That is allowed on one condition, which is the
core of this ADR.

## The one-truth condition (binding)

A client projection is not a new truth if it is **the same function in a different language** and that is proven:

1. `scene-view.js` implements exactly `Projector`'s maths: an orthographic projection, a
   `dot(centroid, viewDir)` painter order, the same `fit` clipping, the same `PAD`.
2. An **equivalence test** runs N scenes × M cameras: Java produces the face vertices, the browser produces its
   own, and the difference is < 0.5 px. The test runs as part of `mvn test` (headless Chrome, the same pattern as
   the other browser tests) and is **mandatory** — without it B is not merged.
3. The server-rendered SVG remains the export format and the reference: PNGs, documents and tests use it. Canvas
   is the interaction layer, not the source of truth.
4. If the difference exceeds the tolerance, the right answer is to fix the JS — not to loosen the test.

## Consequences

- `Scene3D` gains an optional `scene` prop (an embedded `Scene.Model`) and the browser fetches the model from
  `GET /api/scene/{graphId}`; SVG rendering stays as it is.
- A new static file `app/src/main/resources/static/scene-view.js`, **no build step** (the G6 rule holds).
- The RayNeo GT head pose is wired into the same camera as a `view.pose` input; SBS needs two projections of the
  same model ± toe-in — the same code, two viewports.
- `view.set {mode}` stays; the camera no longer travels through `ui.patch`.
- Determinism holds on the *rendering path*, not the *interaction path*: an interaction is never bit-stable and
  does not need to be. This is also recorded in `BRAND.md`, so nobody promises the wrong thing.

## Tests

- `SceneEquivalenceTest` — Java vs JS, N × M, < 0.5 px (a mandatory merge condition).
- `SceneViewTest` — camera rotation neither grows `revision` nor creates a version.
- `SceneStereoSbs` — two viewports, the difference only in horizontal offset (toe-in), an identical HUD.
- `SceneDeterminismTest` — the same scene + the same camera on the server → the same SVG hash (unchanged).

## Rejected alternatives

- **The camera through `ui.patch` per drag** — 150 ms per frame is not interaction.
- **WebGL now** — a new runtime without meshes or shadows; the price does not match the benefit.
- **Perspective immediately (B+)** — V-02 is not in the queue; orthographic is enough for UC-04 and V-01.
