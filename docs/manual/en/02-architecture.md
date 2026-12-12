# Architecture

> Languages, versions and the five trace layers are in [`08-stack.md`](08-stack.md); this chapter
> stays about the shape and the invariants.

The system is two Maven modules, one direction of dependency, and one rule about where truth lives.

```
core/   pure Java, no Spring, no HTTP, no clock of its own (a LongSupplier is injected)
  └── app/  Spring Boot: HTTP, sessions, tools, rendering, scheduling, wiring
```

`core` is where the claims live — graph engine, simulation, claims/leases, version store, artifact
store, autonomy policy, schedule, memory. `app` is where they meet a person. `app` may depend on
`core`; `core` never depends on `app`. That single rule is why the hard parts are testable without a
web server: 200 of the 488 tests need nothing but a JVM and a temp directory.

## 1. The path of one turn

```
browser ──POST /api/chat──▶ ChatController.chatOnce ──▶ AgentService.chat(sessionId, text)
                                                         │
                                                         ├─ LlmRouter.chat(messages, tools)
                                                         │    └─ OpenAiCompatibleLlmClient (SSE)
                                                         │       or StubLlmClient (no key)
                                                         ├─ loop: tool calls → Tools.execute(...)
                                                         │    ├─ surface.*  → SurfaceFactory / UiRenderer
                                                         │    ├─ graph.sim / whatif → SimulationEngine
                                                         │    ├─ fs.*       → WorkspaceFs (sandbox)
                                                         │    ├─ agent.delegate → DelegateService (async)
                                                         │    ├─ memory.previous → ThreadStore
                                                         │    └─ msg.*      → MessageBus
                                                         └─ AgentSession: transcript, surface, views
browser ◀── HTML bubbles + OOB surface swap ──────────────┘
```

Key point: **the model never touches the DOM, the disk or the network directly.** It emits tool
calls; `Tools.execute` validates arguments and returns JSON. Every capability is one entry in the
tool specification (`Tools.specs()`), so the authority of the agent is a list you can read.

Streaming uses Server-Sent Events. A delta is a *preview*: the final `Turn` replaces it in the
transcript. The rule "a model that has already spoken a token does not change mid-answer" is in
`LlmRouter`, so failover never produces two voices in one paragraph.

## 2. Module map

### core

| Package | Responsibility | Representative class |
|---|---|---|
| `core/graph` | process graph: nodes, edges, inputs, deterministic digests | `ProcessGraph` |
| `core/sim` | Monte-Carlo simulation, P10/50/90, what-if | `SimulationEngine` |
| `core/coord` | claims and leases over an *area*, message bus | `ClaimRegistry`, `MessageBus` |
| `core/agent` | registry: id, area, owner, status, budget, presence from heartbeat age | `AgentRegistry` |
| `core/artifact` | versioned outputs, tombstones, path sanitising | `ArtifactStore` |
| `core/policy` | what a role may decide; default deny | `AutonomyPolicy` |
| `core/schedule` | five-field cron, `jobs.json`, idempotency, missed-slot policy | `CronExpression`, `JobScheduler` |
| `core/memory` | previous-session tail (bounded), topic | `ThreadStore` |
| `core/version` | UI versions, diff, input fingerprint | `UiVersionManager` |
| `core/protocol` | the surface protocol: components, bindings, patches | `UiProtocol` |
| `core/registry` | component registry + validator (schema-level) | `ComponentRegistry`, `UiValidator` |
| `core/trace` | trace model, lenses, slicing, export | `TraceModel`, `TraceSlice` |
| `core/legal` | bundled legal library (17 sections, no network) | `LegalLibrary` |
| `core/sandbox` | workspace file system with a path boundary | `WorkspaceFs` |
| `core/scene`, `core/gen` | 2D/3D scene projections and generative helpers | `SceneRenderer` (app side) |

### app

| Package | Responsibility | Representative class |
|---|---|---|
| `app/web` | HTTP: chat, coord, artifacts, agents, share, docs pages | `ChatController`, `AgentController` |
| `app/agent` | the turn loop, session state, tools, self-knowledge | `AgentService`, `Tools`, `AgentSession`, `SelfKnowledge` |
| `app/llm` | provider-neutral client, router, stub | `Llm`, `LlmRouter`, `OpenAiCompatibleLlmClient` |
| `app/render` | surface → HTML/SVG, markdown, bindings | `SurfaceFactory`, `UiRenderer`, `Md` |
| `app/coord` | workflows, runner, service, leases in practice | `AgentRunner`, `WorkflowService` |
| `app/state` | persisted sessions, views, versions | `ViewStateStore`, `VersionStore` |
| `app/artifact`-side | artifact wiring (store is in core) | `AgenticConfig` |
| `app/schedule` | the Spring timer that calls the scheduler | `JobTicker` |
| `app/delegate` | asynchronous delegation pool | `DelegateService` |
| `app/ops` | presence snapshots, alerts, agent organisation | `AgentEvents`, `AlertService`, `AgentOps` |
| `app/access` | share links and the read/write boundary | `ShareService` |
| `app/auth` | login, signup, CSRF, dev auto-login | `SecurityConfig` |
| `app/docs` | serves `docs/*.md` from disk at `/docs` | `DocsService` |
| `app/governance`, `app/decision` | tool governance and the decision registry | `Governance`, `DecisionLog` |

## 3. State on disk

Everything that must survive a restart is a file under one directory (default `./data`, override
with `--agentic.data-dir`). No database, no message queue, no second source of truth.

| Path | Written by | Contains |
|---|---|---|
| `sessions/` | `ViewStateStore` | transcript, surface, view mode per session |
| `views/` | `ViewStateStore` | saved views, versions |
| `artifacts/<workflow>/<name>/vN.md` | `ArtifactStore` | step outputs; `index.json` beside them |
| `memory/<user>.json` | `ThreadStore` | last session's topic + 12 turns |
| `jobs.json` | `JobStore` | schedule, `lastScheduledAt`, skipped count |
| `autonomy.json` | `AutonomyPolicy` | per-role grants; empty = no extra rights |
| `shares.json` | `ShareService` | tokens; revocation is a deletion |
| `users.json` | `UserStore` | bcrypt hashes (12 rounds), roles |
| `audit.log` | `DecisionLog` | tool decisions, append-only |
| `models.json` | settings | model choice and pin |

Every one of these writers uses the same discipline: write a `.tmp` sibling, then `Files.move` with
`ATOMIC_MOVE`. A crash leaves either the old file or the new one, never half of both. `docs/` and
the code both point at this, because a store that is *nearly* atomic is a store that corrupts on the
one night it matters.

## 4. Invariants

These are the sentences the code is written to keep. Each has a test named after it.

1. **Numbers on screen come from bindings, not from prose.**
   `RenderedNumbersComeFromBindingsTest` substitutes a sentinel into the bindings and fails if the
   rendered number does not change.
2. **A run fires once per slot, and a restart does not duplicate it.**
   The slot that ran is on disk (`lastScheduledAt`); `JobSchedulerTest` and `JobTickerTest`.
3. **Presence is derived, never reported.**
   `AgentRegistry.presence` computes LIVE/STALE/GONE from heartbeat age. An agent cannot claim to be
   alive. `AgentPresenceTest`, and observed live in `07-manual.md` §7.
4. **A role decides only what it was named for.**
   `AutonomyPolicy` with no file means no gate approvals; `AutonomyPolicyTest`.
5. **A rejection leaves no half-work.**
   `rejectCard` rejects the whole card; the engine marks everything behind it `BLOCKED`, so
   `resume()` runs nothing. `ApprovalCardTest`.
6. **A second run versions, it does not overwrite.**
   `ArtifactStoreTest`.
7. **Deleting an artifact keeps a tombstone.**
   "Removed by a human" must not look like "never happened".
8. **The kill switch is a brake.**
   `cancelAll()` pauses unfinished runs; `handBack` resumes from the same graph. `SupervisionTest`.
9. **A model that has spoken does not hand over mid-answer.**
   `LlmRouterTest`.
10. **A share token is the boundary; a session id is not.**
    `ShareServiceTest`.

## 5. Concurrency

- **Steps are claimed under a lease.** `ClaimRegistry.claim(area, owner, EXCLUSIVE, ttl)` increments a
  fence; a stale holder cannot renew. A conflict is retried after 40 ms inside the worker loop
  (`AgentRunner.workLoop`), and the conflict count is reported in the run report.
- **A step is atomic; a model call inside it is not.** This is why takeover (`pause()`) stops between
  steps: there is no safe way to cut a provider call in half, and half a step's side effects are
  worse than one more completed step.
- **`WorkflowService.run` is `synchronized`.** One workflow runs at a time per service. That is a
  deliberate simplification, not an accident — it is written down because "the kill switch stops all
  runs" then means "all unfinished runs", which is what `SupervisionTest` asserts.
- **Delegation is asynchronous and bounded.** `DelegateService` uses a four-thread pool and returns
  a handle immediately (measured < 2 s in `DelegateServiceTest`); a delegation cannot delegate, call
  tools or approve gates.

## 6. Rendering

A surface is data:

```json
{"components": [{"id": "graph", "type": "GraphView", "bindings": {"$nodes": "graph.nodes"}}]}
```

`SurfaceFactory` provides the **templates** a surface usually starts from, and `UiRenderer` turns the
result into HTML/SVG. There are four, and the difference between them matters:

| Template | Shows | Needs a simulation? |
|---|---|---|
| `scenario` | percentile cards, graph, critical path, histogram, parameter sliders | yes |
| `map` | the graph and its connections, nothing else | no |
| `trace` | the three-stage trace slice with lenses | no |
| `decision` | the decision view for a legal answer | no |

A structure map rendered with the scenario template is how the product used to look like it was
reusing the custody demo with new labels — percentile cards for a picture that is not a scenario.
`map` exists so that "show me the architecture" produces a map and nothing more. `UiValidator` checks shape before anything
is stored, so a broken surface is rejected at the tool boundary with `{"ok":false,"errors":[…]}` and
the model can repair it in the next turn instead of the user seeing a half-drawn screen.

Markdown is rendered by `Md` (a 214-line subset: headings, lists with `start`, GFM tables, fenced
code, and **escaping before any markup**). This is what makes it safe to render model output on the
artifacts page: the text is escaped first, then marked up.

## 7. What the product knows about itself

`resources/self/agentic-os.json` is the only place the product describes itself: one line, three
claims that are always true, the limits it must not overstate, and the visuals it can offer. It feeds
three readers — the talk profile's brief, the `self.describe` tool, and the manual — so the answer to
"what is this?" cannot drift from the product.

Numbers that change are deliberately absent. `self.describe` reports live counts (tools, component
types, workflows, model) from the running system; the file holds only claims that are true by design.

## 8. Where the seams are

Three places where the design is a decision rather than a consequence:

- **The model provider is one interface.** `Llm.Client` has two implementations (HTTP + stub) and a
  router that pins, falls back and streams. Swapping providers is a config change.
- **The surface protocol is versioned.** `core/protocol` carries the schema; the browser is given
  finished HTML rather than a component tree, so a protocol change does not need a client release.
- **Work is described by a workflow file.** `app/src/main/resources/workflows/*.json` is a DAG of
  steps with roles and `requiresApproval`. Adding a workflow is adding a file, not a class.

## 9. Test layout

```
core/src/test/java/...   — engines, stores, policies: no Spring
app/src/test/java/...    — loops, controllers, rendering: Spring only where the web layer is the point
tools/*.mjs              — browser checks (CDP): clicks, continuity, voice wiring
tools/*.py               — repo gates (docs, decisions, criteria)
```

488 tests at the time of writing; the browser scripts are separate because an HTTP test cannot see a
click, and a unit test cannot see a page that renders as white text on white.
