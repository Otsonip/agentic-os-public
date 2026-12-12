# ADR-0002: a 3D generative library — one model, two projections

**State:** accepted, level B implemented
**Date:** 2026-11-08
**Context:** the user wants a 3D generation library with its own tool set, the LLM may choose a 2D or a 3D
view, and some views need both versions of the same thing.

## Decision

**No second protocol for 3D.** One model, two projections.

Instead of a parallel "3D UI protocol", every component has *projections*: `[2d]`, `[3d]` or `[2d|3d]`. The same
data, the same binding (`$metrics.p50`), a different renderer. The LLM picks the viewing mode with `view.set`;
the user can switch it with a button. Neither rewrites the view.

This settles the original requirement ("2d and 3d partly compatible") directly: they are not *partly*
compatible, they are **the same object with two projections** wherever a projection makes sense, and the
remaining components state explicitly that they have no 3D counterpart.

## The model

```
Scene.Model
  ├─ SceneNode(id, geometry, position, rotation, scale, material, label, weight)
  │    geometry ∈ {Box, Plane, Cylinder, Sphere, Polyline, Mesh}
  └─ Camera(yaw, pitch, zoom)
```

`SceneFromGraph` derives the scene from a process graph: layer → x, row → z, **criticality → height**. Height is
the dimension a 2D chart cannot show without a mess — it is the whole justification for 3D in this product, not
an effect.

## Three rendering levels

| Level | What | State | Dependencies |
|---|---|---|---|
| **A** 2D | SVG plates, tables, charts | done | none |
| **B** projected 3D | `Projector` + `SceneRenderer` → SVG, backface culling + painter order + flat shading | **done** | none |
| **C** WebGL | a GLTF export + a three-library viewer | later | a 3D library in the browser |

Level B is a deliberate choice: it is deterministic, screenshot-testable, works without a network and fits the
same "everything is Java" boundary. Level C arrives only when interaction is needed (orbit with a mouse,
selection, animation) or real meshes.

The camera is already parameterised (`yaw`, `pitch`, `zoom` as props), so level C is *a renderer swap*, not a
model change.

## Compatibility matrix

| Component | 2D | 3D | Reason |
|---|---|---|---|
| `GraphCanvas` | ✅ | ✅ | The same graph, a different projection. In 3D, depth and criticality height |
| `Scene3D` | — | ✅ | Explicitly 3D-only |
| `CriticalPath` | ✅ | ✅ | The same path, emphasised in 3D |
| `MetricCard`, `Stat` | ✅ | — | A number is a number; a 3D bar would distort it |
| `Table`, `KeyValue` | ✅ | — | A table belongs on a screen |
| `ChartLine`, `ChartBar`, `Histogram` | ✅ | — | **A 3D chart is a statistical lie.** Not done |
| `Slider`, `NumberField`, `Select` | ✅ | — | A form is not a spatial object |
| `Markdown`, `Code`, `Alert` | ✅ | — | Text |
| `ToolCall`, `ApprovalGate` | ✅ | — | The agent's controls |
| Layouts (`Stack`, `Row`, `Grid`, `Card`) | ✅ | — | 2D composition |

**Rule:** 3D is used when *place or depth* carries information. Otherwise 2D.

## Tools (available to the LLM)

| Tool | Meaning |
|---|---|
| `view.set {mode: 2d\|3d}` | switches the projection of the current surface, no model call |
| `ui.render` / `ui.patch` | building the surface (unchanged) |
| `ui.template {name}` | a prepared template |
| `ui.describe_components` | returns each type's `projections` field |
| *(planned)* `scene.emit` | the LLM authors a scene directly (3D-only views) |
| *(planned)* `mesh.generate` | GLTF/GLB from a recipe — reuses `otsonip/world-builder`'s `MeshGenerator` |

The tools state the interface: the model is not given the ability to write SVG, because that would break both
security and determinism.

## Determinism

- There is no time, randomness or GPU in the projection: the same scene + camera → byte-identical SVG.
- The painter order is decided by `dot(centroid, toCamera)`; ties break with a stable sort.
- Background furniture (floor, grid) is always drawn first: otherwise the centroid of a large plane could land
  nearer than the box standing on it and paint over it.

## Tests

`SceneProjectionTest` (6): a box has 6 outward faces, one face is visible head-on and three isometrically, the
projection is deterministic, everything fits the viewport, and the scene's topology matches the graph (the same
nodes, the same edges, the critical node higher).

## Boundaries (honestly)

- Level B supports no mouse orbit, no selection and no animation — the camera comes from props.
- No textures, no shadows, no transparency ordering (opacity works, real alpha sorting does not).
- `Mesh` geometry is skipped at the SVG level; it is a level C feature.
- Embedding 2D panels into a 3D view as "billboards" is designed but not implemented.

## Next steps

1. The `scene.emit` tool: the LLM can build a scene directly (a factory layout, for instance).
2. Camera interaction: drag → `yaw/pitch` (one line of JS, posts to `/api/view`).
3. Level C: a GLTF export of `Scene.Model` to a file, and an optional 3D viewer.
4. `mesh.generate`: the `otsonip/world-builder` integration (the same `MeshGenerator`, the same GLB validation).
