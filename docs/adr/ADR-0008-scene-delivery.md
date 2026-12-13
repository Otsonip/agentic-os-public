# ADR-0008 — delivering a scene to the renderer

**Date:** 2026-12-05 · **State:** accepted 2026-12-05 · **Owner:** Juho · **Related:** ADR-0005, O29, 3D0c

## The situation

`scene.emit` stores a model and `GET /api/scene/{id}` serves it (3D0b, done). What is missing is how the `Scene3D`
component gets the model for rendering. Three routes are open, and the choice decides both `UiRenderer`'s
dependencies and who owns the projection.

A background constraint: **ADR-0005** decided the projection happens in the client (`scene-view.js`) and that
`SceneEquivalenceTest` requires a difference < 0.5 px. The server-rendered SVG is therefore already a temporary
presentation, not the final one.

## The options

| # | Route | How | Good | Bad |
|---|---|---|---|---|
| **A** | A `$scene.<id>` binding | scenes are added to `Bindings`; the renderer resolves them like any other `$` value | one mechanism for all live data; no new interface | needs the three `Bindings` call sites in `AgentService`; the scene must be bound to a session although it is a file |
| **B** | A `SceneSource` in the context | `UiRenderer.Context` gains a `SceneSource` (id → Model), empty by default | the renderer stays clean; tests supply their own source | a new interface into the renderer; `AgentService` constructs the Context — the same touch as A |
| **C** | A client fetch | the server renders a **mount point** from `Scene3D` (`data-scene="<id>"`); `scene-view.js` fetches the model from the endpoint and projects it | no `AgentService` change; no I/O in render; the same path as ADR-0005's projection; the endpoint already exists | the server's SVG does not show the authored space before JS loads — needs its own test |

## Decision

**C.** An authored scene is delivered to the client; the server does not project it at all.

The reasons:

1. **It is already decided.** ADR-0005 chose a client projection. If the server projected an authored scene there
   would be two projection paths for the same data — exactly what ADR-0005 avoided.
2. **It does not touch a shared file.** A and B need a change in `AgentService.java`; C does not.
3. **The endpoint already exists and is tested.** The work is in the renderer (the mount point) and in
   `scene-view.js` (fetch + project), not in the data model.
4. **The failure shows correctly.** If the scene is missing, the client gets a 404 and can render
   `SurfaceState(error)` instead of an empty box — the server does not lie by showing a graph-derived space under
   the wrong id.

## Consequences

- `Scene3D` gains the prop `sceneId` (a slug) **or** `graphId`; both in one component are not allowed (validation
  rejects it).
- The `graphId` path stays as it is: a derived scene is projected on the server, as today.
- The `sceneId` path produces `<div class="scene3d" data-scene="<id>">` and, after loading, the same SVG the
  server projection would have produced — this is the extension of 3D1's `SceneEquivalenceTest`: **the same model,
  two projections, a difference < 0.5 px**.
- O29 is void in this respect: the `$scene.<id>` binding is not needed. If a scene is later wanted as part of
  another binding, that is a new decision.
- Testable: the mount point arises with the right id; `sceneId` + `graphId` together → a validation error; an
  unknown id → the client's 404 path (a JS test in 3D1).

## Resolution

C was implemented on 2026-12-05 (O30). `Scene3D.sceneId` renders the mount point; `graphId` and `sceneId` are
mutually exclusive (the schema's `not`, 4 tests). If A is wanted later, that is a new ADR — a binding is no longer
the default.
