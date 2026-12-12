# Manual areas

One file per area, owned by one set of paths. The rule: **a change touches the page of the area it lands
in, and no others** — `tools/area.py --for <path>` says which.

| Area | Page | Owns |
|---|---|---|
chat | `chat.md` | the agent loop, chat surface, composer, SSE |
surfaces | `surfaces.md` | Surface protocol, components, validator, renderer, ui.judge |
context | `context.md` | telemetry, budget, compaction |
sessions | `sessions.md` | transcript, rehydration, `/sessions` |
egress | `egress.md` | integrations, broker, policy, gateway |
sandbox | `sandbox.md` | container, deps, lockfile |
tools | `tools.md` | tool catalog, skills, progressive discovery |
agents | `agents.md` | registry, presence, delegation, coordination |
reports | `reports.md` | report store, work queue, links to features |
docs | `docs.md` | manual, diagrams, brand, gates |

The pages fill in as their areas are touched. This file is the contract; `area.py` fails loudly when a
change lands in no area at all, because a hole in the split is a page nobody will remember to update.
