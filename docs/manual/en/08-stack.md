# The stack, the languages, and the five layers

The other chapters describe what the product does. This one answers two questions they assume away:
**what is it built from**, and **what documents does it keep about itself**. Everything below is counted
from the repository at commit `47a9419`, and §5 gives the commands that recount it, because a number in
prose is a claim.

## 1. Languages, and what each one is for

| Language | Where | Tracked size | Why this one, here |
|---|---|---|---|
| **Java 21** | `core/`, `app/`, `gateway/` | 286 files, 37 983 lines (main + test) | The loop, the policy, the renderer and the validator are rules that must hold, not features that should look right. A rule needs a type system, a test runner and a place to be refused — this is that place. |
| **JavaScript** (no build step) | `static/*.js`, `tools/*.mjs` | 16 `.js` + 15 `.mjs`, 3 240 lines | Two jobs: browser behaviour (the chat composer, the version bar, the report dialog, the 3D projection) and the chromium drivers under `tools/`, which run in Node with no npm dependencies. Nothing here is transpiled or bundled; what ships is what is read. |
| **Lua 5.3** (LuaJ 3.0.1) | `core/gen/lua`, `ui.lua` modules | sandboxed, model-authored | A view the model *authors* rather than assembles from JSON. `os`, `io`, `luajava`, `package`, `require`, `debug` are nil, and an instruction budget stops `while true do end`; a failed module never touches the session. |
| **Thymeleaf + HTML + CSS** | `templates/`, `static/app.css` | 25 `.html`, 961 CSS lines | Server-rendered pages. The *generated* view is not a template: it is HTML built by a Java renderer from a `Surface` (see `02-architecture.md` §6). |
| **Python** | `tools/` | 20 files, 3 239 lines | The gates, not the product: `docs_check.py`, `decisions.py`, `criteria_check.py`, `egress-proxy.py`, `check_homoglyphs.py`. Python was chosen so a gate can be read and changed without a build. |
| **Bash** | `run.sh`, `tools/*.sh` | 8 files | Starting the jar, the egress spikes, the pre-commit hook installer. |
| **Gherkin** | `spec/features/` | 4 features, 155 lines | Acceptance text a non-programmer can read and a test runner executes (Cucumber 7.20.1). |
| **TLA+** | `spec/tla/Coordinator.tla` | 114 lines + `.cfg` | One invariant about coordination, model-checked by TLC — the only place a *design* is checked rather than an implementation. |
| **JSON Schema** | `core/registry` (generated in Java) | 57 component types | What the model may emit. Declared as data so an invalid view is refused before it is rendered. |

## 2. Technologies, with the version that actually runs

| Technology | Version | Role |
|---|---|---|
| Spring Boot (Web, Security, Actuator, Thymeleaf) | 3.5.16 | HTTP, sessions, the security filter chain, SSE turns, the pages |
| Java | 21 | Language and runtime; the jar is ~31 MB |
| Maven | 3.9.9 | Two-module reactor: `core` then `app` |
| Jackson | via Boot | JSON everywhere: `Surface`, settings, reports, registry files |
| networknt json-schema-validator | 1.5.9 | Validates a `Surface` against the 57 declared component schemas |
| LuaJ | 3.0.1 | The Lua door (`ui.lua`), ~370 KB in the jar |
| JUnit 5 + Surefire | via Boot | 698 tests in the default run; `@Tag("eval")` is excluded and run separately |
| Cucumber | 7.20.1 | Runs `spec/features/*.feature` against the JUnit platform |
| htmx | 2.0.4, vendored (`htmx.min.js`, 51 KB) | Page fragments without a JS framework or a build step |
| SSE (`text/event-stream`) | — | One turn streams as `delta`/`text`/`surface`/`digest` events |
| `java.net.http` | JDK | Model calls and the integration broker; no third-party HTTP client |
| Node | 20 (Debian) / 26 (Windows) | Drives headless Chrome over CDP for the browser checks |
| Chrome (headless) | installed | Screenshots, DOM measurement, the phone-size checks |
| Docker Engine | 26.1.5 (Debian 13.5, WSL2) | The agent sandbox: `--internal` network, one egress point |
| Python 3 | installed | Gates and the phase-1 egress proxy |

Deliberately absent, and why it matters: **no database** (state is JSON under `data/`, written by atomic
rename, which is enough for one machine and honest about its limits), **no front-end framework**, **no
message broker**, **no ORM**. Each absence is a decision recorded in `docs/ARCHITECTURE.md`, not a gap.

## 3. Architecture in one screen

Three modules, and the split is the architecture:

```
core/   pure Java, no Spring            app/   Spring, HTTP, disk
├─ graph     process graphs            ├─ web      controllers, SSE, pages
├─ sim       deterministic runs        ├─ render   Surface -> HTML, the only place
├─ registry  57 component schemas      ├─ llm      clients, router, probe, catalog
├─ render    Surface -> HTML           ├─ agent    AgentService, Tools (33 names)
├─ validation schema + reference check ├─ auth     KeyVault, security config
├─ trace     the five layers, compiled ├─ report   ReportStore, work queue
├─ policy    autonomy, default deny    ├─ integration registry + broker
├─ artifact  versioned outputs         ├─ state    versions, views, sessions
├─ schedule  jobs.json, one slot once  ├─ coord    registry, events, delegation
├─ agent     registry, runner          ├─ access   share tokens
├─ legal     17 statute sections       ├─ i18n     fi/en bundles
├─ scene     authored 3D scenes        ├─ config   properties, wiring
├─ version   history, diffs            └─ ops      telemetry, alerts
├─ egress    what may be reached
├─ sandbox   one container per command
├─ memory / protocol / telemetry
└─ gen/lua   the Lua door
```

19 packages in `core`, 19 in `app`, and one module that is only a door: `gateway` (7 classes, no
Spring, no web server — it exists to refuse). The rule that keeps it a system rather than a pile: **`core` may not
import Spring or touch the disk**, so everything that decides (policy, validation, simulation, rendering)
is testable without a container, and `app` is the only layer that knows about HTTP, users and files.
`02-architecture.md` §1 follows one turn through both.

Three invariants worth naming here, because they are what the languages are arranged to protect:

1. **The renderer is the only place HTML is produced.** A component that is not in the registry cannot be
   drawn, and every value passes through one escape function.
2. **The model chooses names, never addresses.** It names a tool, a provider and an action; the URL, the
   token and the host are assembled and checked by code it cannot reach — `EgressPolicy` refuses a
   destination that no `hosts` entry declares, before the token is read.
3. **A write is a tool call.** There is no second path to `data/`, which is why the audit log can answer
   "what did it do" at all.

## 4. The five layers, and what each one can prove

The trace layer is the product's account of its own making: every artifact declares what it is, where it
came from (`path:line`), and which step of which document it belongs to. There are five layers, and they
deliberately overlap rather than nest.

| Layer | Artifact | Lives in | What it can prove | What it cannot |
|---|---|---|---|---|
| **Process** | `coordination.yaml` | `docs/process/` | Who acts, in what order, with which inputs and exits | That the code follows it — that is the next layer's job |
| **Gherkin** | 4 feature files | `spec/features/` | The accepted behaviour in sentences a person can disagree with | Anything about timing or concurrency |
| **TLA+** | `Coordinator.tla` + `.cfg` | `spec/tla/` (TLC via `spec/run-tlc.sh`) | That a coordination invariant holds for *all* interleavings the model covers | That the Java matches the model; it is a design proof, not a code proof |
| **DAG** | the run's own `ProcessGraph` | `data/` + the running session | What actually executed, in what order, with which numbers | Anything that did not run |
| **Architecture** | `topology.yaml` | `docs/architecture/` | The intended shape of the system | That it is the real one — this file is hand-maintained, so the trace calls it `assumed`, never "derived from Spring" |

How the layers are joined: **links live inside the documents**, not in a central index. A Gherkin scenario
carries `@trace.*` tags on its own line, a TLA+ definition carries a `\* @trace` block above it, and the
YAML files carry a `trace@1` header. `TraceCompiler` (`core/trace`) reads them and emits a `TraceModel`;
`TraceSlice.of(model, stepId)` selects one step across all five layers. `ui.template trace` renders it and
`POST /api/trace/slice` moves the selection.

Two rules make the layer honest, and both are enforced in code:

- **A gap is not an error.** A document that is not yet a trace source is reported as a gap and the build
  stays green. A *citation* that points nowhere (missing file, missing line, a line past the end) throws,
  because an unverifiable provenance claim looks like evidence and is worse than no claim.
- **A title is a quotation.** The artifact's title is copied verbatim, never summarised, and the tests
  assert the escaped title appears in the rendered view.

The five layers are what `07-manual.md` §2 shows when a turn is opened up: the trace slice is the same
screen, filtered to one step. A step chip is a real htmx button — the renderer writes
`hx-post="/api/trace/slice?viewId=…"` plus `data-step` — so the selection moves without a reload, and
`tools/trace-click-check.mjs` drives that click in headless Chrome and asserts the surface actually
changed. `trace.export` writes the same model as JSON or Markdown when the trace has to leave the screen
(a report, a review, a ticket).

## 5. Recounting these numbers

Every figure above is one command away; run them before quoting this chapter.

```bash
git ls-files | wc -l                                  # tracked files
git ls-files '*.java' | wc -l                         # 286
git ls-files '*.java' | xargs wc -l | tail -1         # 37 983 lines
grep -c 'case "' app/src/main/java/fi/otsonip/agentic/app/render/UiRenderer.java      # 57 components
grep -cE '^\s+case "[a-z_]+\.[a-z_.]+"' app/src/main/java/fi/otsonip/agentic/app/agent/Tools.java   # 38 tool names
grep -h "Tests run" */target/surefire-reports/*.txt | awk -F'[:,]' '{t+=$2; f+=$4} END {print t, f}'
grep -E "spring-boot-starter-parent|luaj-jse|json-schema-validator" -A1 pom.xml core/pom.xml
```

A stale count is the failure mode this chapter is written against: the README once said 35 tools and 47
components while the dispatcher had 33 and the registry 57. If a number here disagrees with the command,
the command wins and this paragraph is the bug.
