# agentic·os

> **What this repository is.** A public export of agentic·os: one commit, no history carried over from the
> private side. Everything the README describes — the engine, the harness, the gateway — is here, because this
> export includes the source.

A domain-agnostic agentic harness: **the model writes JSON, a deterministic engine computes, and the UI is
generated from a validated schema** — never from model-written HTML.

No domain code lives in the engine. The same runtime, renderer and UI serve a custody dispute, a factory
line, or any other process: the domain is data, not code.

## Layout

```
agentic-os/
  pom.xml                 parent (Spring Boot 3.5.16, Java 21)
  core/                   plain Java — no Spring, no I/O in the model layer
    protocol/             Surface, Component, Patch/Op
    registry/             component library + JSON-Schema validation
    graph/                ProcessGraph, GraphValidator, GraphLayout
    sim/                  SplitMix64, distributions, Monte Carlo engine
    scene/                scene model, projection, tessellation
    egress/               host+port allowlist, default deny
    sandbox/              container runner, workspace, dependency lockfile
    tool/                 tool catalog index (progressive disclosure)
    skill/                SKILL.md library
    policy/               roles, areas, risk, budgets
  app/                    Spring Boot harness
    agent/                AgentService loop, Tools, AgentSession
    render/               UiRenderer (Surface → HTML), SVG, Markdown, ui.judge
    ops/                  telemetry, efficiency, alerts, proposals
    state/                SQLite ledger, view state, versions
    web/                  pages and API: chat, sessions, context, network, ops
  gateway/                separate role: the only way out of the sandbox
  spec/features/          Gherkin, executed against production code
  skills/                 the repository's own procedures
  views/                  Lua view modules
  docs/                   manual, ADRs, plans, generated inventory
```

## Documentation

| Document | Owns |
|---|---|
| [`docs/manual/en/`](docs/manual/en/README.md) | the manual: what it is, features by area, operations, stack |
| [`docs/architecture/flows.html`](docs/architecture/flows.html) | integrations → broker → egress, sandbox → gateway, dependency approval |
| [`docs/FEATURES.md`](docs/FEATURES.md) | the register: every feature row with its area, test and manual anchor |
| [`docs/INVENTORY.md`](docs/INVENTORY.md) | generated: what exists in code versus what the register names |
| [`docs/AUDIT-COVERAGE.md`](docs/AUDIT-COVERAGE.md) | what the logs can and cannot answer after the fact |
| [`docs/ASSURANCE.md`](docs/ASSURANCE.md) | what can be known about AI-written code: the seven rungs, twenty claims, and where the limits are |
| [`docs/ASSURANCE-OF-WORK.md`](docs/ASSURANCE-OF-WORK.md) | the same question one level up: a case, seven rungs for work, six effect classes, sampling, and where the system stands (2 in force, 3 specified, 2 absent) |
| [`docs/END-TO-END-TRACE.md`](docs/END-TO-END-TRACE.md) | five layers from process to topology, three lenses, and which slice a question is shown |
| [`docs/ADVERSARIES.md`](docs/ADVERSARIES.md) | whom each guardrail is tested against, and the number a failure moves |
| [`docs/BRAND.md`](docs/BRAND.md) | the wordmark rule and how the mark is rendered |
| [`docs/adr/ADR-0011-capture-model.md`](docs/adr/ADR-0011-capture-model.md) | the sandbox and the one door out |
| `docs/HANDOFF.md` | current state and handovers |

Conflict order: ADR > PRODUCT/ARCHITECTURE > PLAN-* > USE-CASES > HANDOFF.

## Run

Requires Java 21 and Maven 3.9+ on `PATH`.

```bash
mvn -B test                                   # the whole suite: JUnit + Gherkin
mvn -B package -DskipTests
java -jar app/target/agentic-app-0.1.0-SNAPSHOT.jar
# http://localhost:8088                       chat; the browser streams via /api/stream
curl -N --get --data-urlencode "message=draw the process" http://localhost:8088/api/stream
```

Without an API key the app starts with a **deterministic stub** that drives the same tool contract as a real
model (`graph.load → simulate.run → ui.template`). For a real model:

```bash
export AGENTIC_API_KEY=sk-...
export AGENTIC_MODEL=deepseek/deepseek-v4.1-flash-1017   # any OpenAI-compatible endpoint
```

Machine-specific settings — absolute tool paths, local ports, the local Docker host, WSL mounts — do not
belong in this file. They live in `LOCAL.md`, which is gitignored.

## Why it is built this way

| Decision | Reason |
|---|---|
| The model never writes HTML, only a JSON spec | security, validability, no XSS vector |
| Numbers come from bindings (`$metrics.p90`), never from prose | the model cannot hallucinate a figure the user sees |
| One validator behind every door (`ui.render`, `ui.lua`) | a second door must not become a second truth |
| Own SplitMix64 + `StrictMath` | same seed → bit-identical result, independent of JDK version |
| Server-side rendering + htmx | the whole stack is Java: no JS build, no client state, no two truths |
| Simulation is max-plus DP over a DAG | a real process model (critical path), not an invented scalar |
| Sliders never call the model | what-if is milliseconds; the model is used only when structure changes |
| Validation failures return to the model | `{ok:false, errors:[...]}` → it repairs; the user never sees a broken view |
| The offered tool list is a boundary | a tool that is not offered cannot be called, whatever the model says |
| Writes require `enabled: true` | a declaration is documentation, not permission |

## 2D and 3D are the same model

A component declares its **projections**: `[2d]`, `[3d]` or `[2d|3d]`. Same data, different renderer — no
second protocol, no re-authoring. The model switches with `view.set`; the user with a button.
See `docs/adr/ADR-0002-3d-dual-projection.md`.

```
core/scene/     scene model, Vec3, geometry, tessellation, projection
app/render/     SceneRenderer (projected SVG: backface culling, painter, flat shading)
```

The projection is a closed form: no GPU, no time, no randomness — the same scene and camera produce a
bit-identical SVG. In a process graph, **height is criticality** and depth is rows.

Histograms and bar charts are deliberately **not** 3D: it would distort the data. That rule lives in the
component registry, not only in a document.

## What is proven

- **760 tests green**: unit, integration and Gherkin scenarios running against production code.
  760 of them run by default; four more (`SandboxDockerTest`) are tagged `docker` because they start a
  container, and one eval (`SmallTalkEvalTest`) runs only when asked.
- End to end: the stub drives `graph.load → simulate.run → ui.template` into a rendered surface.
- What-if: `n2.team 1 → 3` moved P50 from 77.7 to 60.0 days without a model call.
- Two domains on the same code (a custody dispute and an assembly line).
- The register is gated: a shipped row must name an existing test, an area, and — since 2026-12-08 —
  where a person reads it (`manual: areas/<page>.md#<slug>` validated against the heading, or
  `dev: <path>` validated against the file). Screenshots carry a claim and a hash.

## Quality gates

```bash
mvn -B test                      # must be green before any commit
python tools/docs_check.py       # document contract: register, links, anchors
python tools/decisions.py        # regenerate decisions.json after touching FEATURES.md
python tools/inventory.py        # regenerate INVENTORY.md from the code
python tools/area.py --changed   # which manual area a change touches
```

## API (excerpt)

| Route | Meaning |
|---|---|
| `GET /` · `GET /chat` | conversation; the surface appears when the agent has built something |
| `GET /api/stream` | one SSE turn: `delta`, `text`, `tool`, `surface`, `limit`, `error` |
| `GET /sessions` · `/context` · `/network` | history, what the model was sent, what left the machine |
| `GET /ops` | efficiency: tools by outcome class, models, waits for a person |
| `POST /api/reports/{id}/open` | a person takes a request as work — this is the gate |
| `POST /api/reports/{id}/links` | the feature a request produced |
| `POST /api/sandbox/deps/{id}/approve` | approve one dependency; the image must be rebuilt |
| `GET /api/view/{id}/versions` · `.../checkout` · `.../diff` | versions, time travel, diff |

Tools are offered, not dumped: `search.tools`, `search.skills` and `search.memory` are always present, the
rest arrive when searched for. A tool outside the offered list cannot be called.

## Coordination in one paragraph

Two agents cannot write to the same area by accident. Every mutating tool takes a lease
(`graph:<id>`, `file:<path>`, `surface:<agent>/<id>`) and returns `{"ok":false,"errors":["conflict: ..."]}`
when someone else holds it. A lease carries a **fencing token**: the holder of an expired lease cannot
write, whatever its clock says. See `docs/adr/ADR-0003-coordination-protocol.md`.

## Licence

Everything — code, Lua views and documentation — is **CC0 1.0**: public domain, use it for anything, no
attribution required. The names `agentic·os` and `Otsonip`, the wordmark and the splash renders stay with the
author, because CC0 waives copyright and not trademark. Third-party components keep their own licences.

See [`LICENSE`](LICENSE), [`docs/LICENSE-DOCS.md`](docs/LICENSE-DOCS.md) and
[`THIRD-PARTY-LICENSES.md`](THIRD-PARTY-LICENSES.md).
