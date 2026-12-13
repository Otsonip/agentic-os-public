# FEATURES — from an idea to something buildable

**Date:** 2026-12-05 · **State:** in force
**Frame:** [`PRODUCT.md`](PRODUCT.md) · [`ARCHITECTURE.md`](ARCHITECTURE.md) · [`DEVELOPMENT.md`](DEVELOPMENT.md)
(the loop and the gate)
**Evidence:** [`USE-CASES.md`](USE-CASES.md) · **Decisions:** `ADR-000N`

This document defines **how an idea becomes a spec that can be built**: what the stages are, what the gate of
each stage is, who decides, what may happen to an idea on the way, and how the lifecycle ends. Without it an
idea stays in a chat and the spec appears only when someone is already coding.

---

## 1. Four artefacts, four owners

| Artefact | Answers | Owner | Where |
|---|---|---|---|
| **Feature request (FR)** | "what can the user not do?" | anyone records it | this file, the table |
| **Feature** | "what was decided, and why that?" | the product owner | `docs/features/F-xxxx.md` (only from `specced`) |
| **Spec / work package** | "in what order, with which tests?" | the technical owner | `work/PLAN-*.md` + the handoff |
| **ADR** | "what is permanent, and what was rejected?" | the architecture owner | `adr/ADR-000N` |

**One fact, one home.** A claim and its priority: `PRODUCT.md`. An acceptance criterion: `USE-CASES.md`. The
order: `work/PLAN-*.md`. A decision: `adr/ADR-*.md`. State: this file. The same thing may not live in two
places in two versions — that is where drift starts.

## 2. The lifecycle

```
raw → triaged → shaped → validated → specced ─┬→ [prototyped → review] → approved
                                              │        → planned → building → gated → shipped
                                              └→ parked / rejected / merged / superseded
```

The branch in brackets is optional: a small, unambiguous piece of work goes straight from `specced` to
`approved`; unclear work, or work that adds a new capability, is first built in the sandbox
(`OPERATING-MODEL.md` §6), so the decision is made from an artifact rather than a description.

| State | What exists | The gate to the next one (all yes) |
|---|---|---|
| **raw** | one sentence, no solution | — (anyone, one line) |
| **triaged** | type, audience, rough size | is this really an FR, and not a bug, a test or a document? |
| **shaped** | the problem, claims 1–5, a non-goal, a signal | is the problem described without a solution? |
| **validated** | evidence: a user need, a gap in a demo, or a failing test | is there evidence, not an opinion? |
| **specced** | acceptance criteria `T1…Tn`, dependencies, risks | is every criterion measurable? |
| **prototyped** | a runnable prototype in the sandbox + `manifest.md` | is it runnable and bounded (no authority, no second protocol)? |
| **review** | a review package: claim, run, difference from production, evidence, decision | does it fit one screen in under 2 minutes? |
| **approved** | the decision + the reason (who, when) | is the decision written, not remembered? |
| **planned** | `work/PLAN-*.md` + a handoff, steps and commit boundaries | does it fit in 3–7 days? If not, split it |
| **building** | commits, tests | is every step green? |
| **gated** | a gate report (`DEVELOPMENT.md` §5) | did it pass the eight questions? |
| **shipped** | the case marked done, the handoff updated | can it be seen in a demo? |

**Main rules:**

- **A stage is not skipped upwards.** No spec before the problem is described without a solution; no skipping
  `approved` when the work touches an `ARCHITECTURE.md` §5 boundary.
- **Downwards is allowed.** A feature may return to `shaped` when the spec reveals the wrong problem. The
  return is recorded, not blurred.
- **State is a log, not a snapshot.** A feature file carries `2026-12-05 shaped → user X`. History is not
  tidied; it is the document that shows why something did not move.
- **One WIP per state.** At most 3 features in `specced` and 1 in `building`.
- **A prototype skips no stages.** The sandbox opens only after `shaped` + `validated`, and a prototype
  expires in 14 days. At most 2 at a time.

## 3. Kinds of decision, and who makes them

| Decision | Question | Decides | Shape |
|---|---|---|---|
| **Product** | do we build this, and before what? | Juho | a row in this document |
| **Architecture** | is this allowed? | Juho, with an ADR | `ADR-000N`, frozen |
| **Brand / design** | does this still look like the same product? | Juho | an update to `BRAND.md` |
| **Safety / policy** | what may the model do? | Juho (`PolicyGuard` limits) | an ADR or configuration |
| **Demo** | is this shown, and to whom? | Juho | the order in `USE-CASES.md` |
| **Technical execution** | how is it done? | the implementer | `work/PLAN-*.md` |

**Something waiting for approval blocks only the work that needs it.** The rest continues.

## 4. Mutations — what may happen to an idea on the way

These are allowed, and each is recorded. Without mutations a backlog becomes a graveyard.

| Mutation | When | What is recorded | Example |
|---|---|---|---|
| **Split** | one FR holds two claims or two judgements | new ids, the original `superseded` | "3D demo" → "the space exists" + "the glasses" |
| **Merge** | two FRs are solved by one change | the other `duplicate`, with the reason | H4 and UC-03's RankList |
| **Defer / park** | not now, but not never | **a wake-up date and a condition** | Finlex waits for G2+G6 |
| **Demote to test** | the request is really a test | a case in `USE-CASES.md`, no code | C-02 |
| **Demote to doc** | the request is a documentation error | the fix + a link | the README's 35 → 47 types |
| **Promote to ADR** | the request crosses an architectural boundary | an ADR before the work | O5 → ADR-0005 |
| **Reject** | it does not fit the product | the reason, and what would change the decision | "WebGL now" |
| **Downgrade** | the estimated size was wrong | the new size and why | 5 d → 1 d, because the interface already existed |

**Prohibitions:** an FR is never deleted quietly (only `rejected`/`superseded`), and nothing sits in `parked`
without a wake-up date. Otherwise the same idea returns every month as new.

## 5. Identifiers and files

- `FR-0001…` runs forward and is never reused. A feature keeps the number of the FR it came from.
- **An FR is a table row** until it is `specced`. After that it becomes `docs/features/F-0001-<slug>.md`,
  which carries the log and the decisions. That avoids forty empty files.
- `REJECTED` and `parked` rows stay in the table — they are the cheapest memory there is.

## 6. Templates

**An FR row (in the table):**

```markdown
| FR-0007 | the user cannot see why the number changed | H3 | feature | truths | 1–2 d | specced |
```

Columns: id · signal (the action the user is blocked from) · short name · type · claim 1–5 · size · state.

**A feature file (`docs/features/F-xxxx.md`):**

```markdown
# F-0007 — input diff
state: specced · claim: 2 (numbers come from the system) · owner: …
## Signal (original, unchanging)
## The problem, without a solution
## Non-goal
## Acceptance criteria (refer to USE-CASES.md, do not copy)
## Decisions and dependencies (ADR / H-number)
## Log
- 2026-12-05 raw → triaged: …
- 2026-12-05 triaged → shaped: …
```

**A request for a decision (a line in the handoff or the chat):**

```markdown
DECISION NEEDED: FR-0009 / ADR-0005
Question: do we accept option B (client-side projection)?
Impact: 3D demo 8 d, a second renderer + an equivalence test
If no: A (fixed stereo) → UC-04 does not happen, V-01 does
```

## 7. How this connects to the other documents

| Stage | Document | Who updates it |
|---|---|---|
| shaped | `PRODUCT.md` (a claim) — only if it is a new claim | the product owner |
| validated | `USE-CASES.md` (a new case, or a sharper existing one) | the product owner |
| specced | `USE-CASES.md` `T1…Tn` | the product owner + the technical owner |
| approved | an ADR if a boundary is crossed, otherwise a row in this table | Juho |
| planned | `work/PLAN-*.md` + the handoff | the technical owner |
| gated | the gate report | someone other than the implementer |
| shipped | the handoff, the case marked done | the implementer |

## 8. Metrics (not decoration — they are used to decide)

| Metric | Why | Alarm |
|---|---|---|
| time `raw → shaped` | an idea is marinating | > 14 days → cut it or reject it |
| time `specced → approved` | the decision is stuck | > 7 days → raise it |
| length of the `specced` queue | too much in flight | > 3 → no new specs |
| rejection rate | whether junk is recorded | < 10 % → triage is too loose |
| returns (`specced → shaped`) | was the wrong problem specced | > 20 % → the shape stage is too fast |

## 9. The backlog now

| ID | Signal | Name | Type | Claim | Size | State |
|---|---|---|---|---|---|---|
| FR-0001 | the user cannot find an old view after a restart | Session durability (L-01/02) | feature | 3 | 2–3 d | shipped 2026-12-05 (L-01: `ContinuityTest` + `tools/continuity-check.mjs`; L-02 = work queue F2) |
| FR-0002 | an answer arrives whole, not as writing | Token streaming | feature | 1 | 1–2 d | shipped 2026-12-06 (`delta` from the loop to SSE, SSE parsing in the client, a preview bubble the final `text` replaces; rule: a model that has already spoken does not change mid-answer — `StreamingDeltasTest`, `OpenAiCompatibleLlmClientStreamTest`, `LlmRouterTest`) |
| FR-0003 | the chat renders no lists or tables | Markdown extension | feature | 1 | 0.5 d | shipped 2026-12-05 (ordered lists + GFM tables, `MdTest` 10 tests) |
| FR-0004 | the model cannot browse history | `ui.time_travel` (H1) | feature | 3 | 0.5 d | shipped 2026-12-05 |
| FR-0005 | "why did the number change" cannot be answered | `InputFingerprint` (H3) | feature | 2 | 1–1.5 d | shipped 2026-12-05 |
| FR-0006 | the model cannot show bottlenecks as bindings | `$bottlenecks` (H4) | feature | 2 | 0.5 d | shipped 2026-12-05 |
| FR-0007 | the comparison table colours the wrong way | `ScenarioCompare` verdict (H5) | bug/fix | 2 | 0.5 h | shipped 2026-12-05 (`UiRendererTest`: rising throughput `num good`, rising duration `num bad`) |
| FR-0008 | a technical buyer does not believe the UI comes from documents | The trace slice (UC-05) | feature | 5 | 10 d | shipped 2026-12-08 [area: surfaces] — `TraceTemplateTest` (7), `TraceLensViewTest` (2), `TraceSliceEventTest` (2), `TraceExportToolTest` (3); live: `/trace` 200 with five layer rows and four step chips, `POST /api/trace/slice` for `p3` returned the slice in place. The layer names were a constant `FI` in the factory — now the request's language manual: areas/surfaces.md#435-the-trace-how-this-screen-came-to-be |
| FR-0009 | 3D looks like a translated chart | The space exists (UC-04) | feature | 4 | 8 d | shipped 2026-12-05 (3D0–3D3: stored scene, client projection at 0.5 px, camera, `fromGraph`; 3D5 optional = work queue C6) |
| FR-0010 | nothing can be shown on the glasses | Stereo SBS (V-01) | feature | 4 | 2 d | parked (wakes when the RayNeo GT is in hand — the device check is the only step left) |
| FR-0011 | the domain proof is missing | Finlex `legal@1` (D-01) | feature | 1 | 8–10 d | shipped 2026-12-05 (G6: 17 statutes, 6 formats, `legal.search`; the real Finlex integration is a separate decision) |
| FR-0012 | two people cannot look at the same thing | Sharing and rights (E-01) | feature | 3 | 3–4 d | shipped 2026-12-06 (`ShareServiceTest`: the token is the boundary, not the view id; a viewer cannot write) |
| FR-0013 | the model can write code | The Lua producer (G3) | feature | 1 | 5–7 d | shipped 2026-12-05 (G3 `ui.lua` + G4 events) |
| FR-0014 | the demo breaks with a bad model | Pin the model, label the stub | chore | 1 | 0.5 d | shipped 2026-12-05 (a pinned model means only that model; AUTO = the free chain; the stub shows in `osb-provider` and `/api/state`) |
| FR-0015 | — | WebGL/GLTF | — | — | — | rejected (ADR-0005) |
| FR-0016 | a person cannot talk and build at the same time | **Conversation mode / digital twin** | feature | 1, 3 | 12–15 d | shipped 2026-12-06 (DT0–DT5: `ThreadStoreTest`, `DelegateServiceTest`, `ArtifactStoreTest`, `JobTickerTest`) |
| FR-0017 | work stops when the person is away | **Agent teams**: areas, schedules, autonomy | feature | 3 | 9–10 d | shipped 2026-12-06 (AT0–AT4: `AgentRunnerTest`, `JobSchedulerTest`, `AutonomyPolicyTest`, `ApprovalCardTest`, `TakeOverTest`) |
| FR-0018 | nobody can see what all the agents are doing | **Mission control** | feature | 3 | 6–7 d | shipped 2026-12-06 (MC0–MC3: `AgentsPageTest`, `AlertServiceTest`, `AgentOpsTest`, `AgentEventsTest`) |
| FR-0019 | approval requests arrive in different places | One approval card | feature | 2 | 1 d | shipped 2026-12-06 (`ApprovalCardTest`: three gates, one decision; a rejection chains `BLOCKED`) |
| FR-0020 | the result of background work is a log line, not an artifact | The result as an artifact (`runId`) | chore | 2 | 1.5 d | shipped 2026-12-06 (`ArtifactStoreTest`, `AgentRunnerTest`: versions survive) |
| FR-0024 | a fault or an idea is lost because it cannot be recorded with its situation | **Reporting** (a person and an agent, one schema) | feature | 1–3 | 5 d | shipped 2026-12-06 (W1.1–W1.3, W1.5–W1.6: the store, the collector, the Ctrl+K dialog, `report.file`, `/reports` + Open as work; 20 tests + 15 browser checks). W1.4 done: `report.draft` + pre-filled dialog + `tools/report-prefill-check.mjs` |
| FR-0023 | conversation mode has no voice | **Voice**: STT/TTS + transcription on the live button | feature | 1, 3 | 3–4 d | shipped 2026-12-06 (`tools/voice-check.mjs` 10/10; a real microphone is not measured) |
| FR-0053 | the distribution has no third-party licence notices | [area: docs] **`THIRD-PARTY-LICENSES.md`**: Spring, Jackson, Thymeleaf, LuaJ, htmx, Inter (only what ships) | feature | 3 | 30 min | shipped 2026-12-07 (`LicenceFilesTest`) |
| FR-0054 | the splash PNGs did not follow the wordmark rule (`os` raised, dot attached) | **The rule in the renderer** — and now the vector drawn at its final size: `brand/vector_mark.py` rasters `mark/wordmark.svg` per lockup size, so no rescale can flatten the raise | feature | 1 | 2 h | shipped 2026-12-08 [area: docs] — `BrandVectorTest` (3) locks the path data, the two raised glyphs and the renderer; `compose_lockup.wordmark()` draws the paths, not the font: ink 589×119, `os` bottom 76 px vs `agentic` 118 px, and the vector matches the reference raster 4.94 vs 4.92 aspect (0.4 %). The credit line stays text in Inter (OFL, licence shipped) dev: docs/BRAND.md |
| FR-0055 | the licence decision was made but the files did not exist | [area: docs] **`LICENSE` + `docs/LICENSE-DOCS.md` + a README row** — the whole work is now CC0 1.0 | feature | 3 | 30 min | shipped 2026-12-07 (`LicenceFilesTest`; changed to CC0 on 2026-12-08) |
| FR-0056 | the code allowed a GitHub write although the decision says "read now, write separately" | [area: egress] **Writes need `enabled: true`**: `isEnabled()` allows only GET/HEAD by default; `issue.create` is out of the catalog · manual: areas/egress.md#433-a-declaration-is-documentation-not-permission | feature | 3 | 30 min | shipped 2026-12-07 (`IntegrationBrokerTest#theRegistryIsReadableAsACatalogForTheModel`) |
| FR-0051 | the tool list is a static choice: all of it or a small set, never by use | **A dynamic tool set**: an undroppable core (`search.tools` and friends) + grants on use; the hit count scales · manual: areas/tools.md#427-the-tool-list-is-a-handle-not-an-inventory | feature | 3 | 1 d | planned |
| FR-0052 | state lives in JSON files: no queries, no transactions, no concurrency | **SQLite storage (phase 2/3 done)**: `Db` + the `events` ledger, and now the twin's memory — `memory_sessions` + `memory_turns` behind the `Memory` interface | feature | 3 | 2 d | shipped 2026-12-08 [area: sessions] — `SqlMemoryTest` (8: append, tail trim, previous, two writers, migration once, restart, blank input); live: `memory: imported 24 turn(s)`, `11 sessions, 26 turns` after a turn, the same after a restart, and a fresh session started from 12 messages manual: areas/sessions.md#436-the-memory-is-a-table-now |
| FR-0049 | sandbox traffic needs proxy settings; maven and pip do not work unconfigured | **Transparent routing**: a default route in the container + redirect 80/443 → 3128, no proxy env | feature | 3 | 1 d | planned |
| FR-0050 | TLS is not terminated, so the method and path are invisible to the audit (W5.5) | **An own CA + termination**: a trust store in the container, an SNI-based allowlist, the method/path/status in the log | feature | 3 | 2–3 d | planned |
| FR-0048 | nobody forms a regular picture of the system's efficiency, nor proposes improvements from it | **The analysis loop**: ledger → `/ops/efficiency` → an `ops.propose` draft → a person decides | feature | 3 | 2 d | shipped 2026-12-08 [area: ops] — `ProposalTest` (3), `ProposalLedgerTest` (4), `EfficiencyTest` (2); `ops.propose` now writes `kind=proposal` with its evidence count, `/ops` shows *"N proposal(s) drafted · the last one rested on M measurement(s)"*, and `ops.propose` is in the offered set (`ContextSmokeTest`). A draft becomes work only when a person files it as a report manual: areas/context.md#434-the-ledger-what-a-resource-costs |
| FR-0038 | a request leaves no link to the row: you cannot ask where an FR came from and who asked | [area: reports] **Traceability**: `report.id` + `requestedBy` in the row, `/reports/{id}` shows the rows produced | feature | 3 | 0.5 d | shipped 2026-12-07 (`ReportLinksTest` 5, `report.link`, `/reports/{id}`) |
| FR-0039 | gate results and tool-call success leave no statistics | **Gate and tool metrics**: `kind=gate` + `kind=tool.result` with a classified outcome (ok/schema/policy/not_offered/repeat/tool_error/timeout) | feature | 3 | 1.5 d | planned |
| FR-0040 | resource efficiency (model, app, LLM API, person, storage) cannot be analysed after the fact | **The resource ledger**: one shared event letter + the `/ops` report | feature | 3 | 2 d | shipped 2026-12-08 [area: ops] — five writers, five resources: `tool.result` (`AuditLog`), `llm` (`ContextTelemetry`), `review` (`ReviewLedger`), `request` and `storage` (`RequestLedger`); `RequestLedgerTest` 7, `ViewStateStoreTest` 8; live: `/ops` read `2 turns · first content 5 ms · 2 with nothing to store` manual: areas/context.md#434-the-ledger-what-a-resource-costs |
| FR-0041 | the manual is nine growing pages and no areas; a change touches too many | [area: docs] **Areas**: `areas/README.md` + the `owns` map + `area.py` (map + 33 sections into 10 areas ✅) | feature | 1 | 3–4 h | shipped 2026-12-07 (`area.py` owns it, `split_manual.py` split 33 → 10) |
| FR-0042 | a manual screenshot is taken by hand and goes stale quietly | [area: docs] **The picture pipeline**: `scenarios.json` (10 scenarios, 8 areas) + `manual-shots.mjs` (a claim + a hash) | feature | 1, 3 | 4 h | shipped 2026-12-07 (`AssetManifestTest` 2: 10 images, a claim + sha256) |
| FR-0043 | "shipped" is a claim nobody checks | **Register gates (phase 2/3)**: a test ratchet + `[area: …]` mandatory after the gate date; the anchor and the image follow FR-0041/0042 — a shipped row names an existing test, the debt of 11 rows only falls | feature | 3 | 2 h | shipped 2026-12-08 [area: docs] — three gates, all proven by breaking them: a test ratchet (`FeatureRegisterTest` 4), `[area: …]` since 2026-12-07, and **where it is read** since 2026-12-08 — `manual: areas/<page>.md#<slug>` validated against the heading, or `dev: <path>` validated against the file. All seven rows shipped today carry one; removing one fails the build. The image requirement lives in FR-0042 (`scenarios.json` + `tools/manual-shots.mjs`, 10/10 claims) dev: docs/ENFORCEMENT.md |
| FR-0044 | `ui.judge` sees only the tree, not margins or collisions | **A rendered judgement**: `ui.judge {rendered:true}` measured over CDP | feature | 3 | 3 h | planned |
| FR-0045 | a view cannot be had as a PNG for a report or a share card | **`ui.see`**: a deterministic PNG of a surface (same input → same hash) | feature | 1 | 4 h | planned |
| FR-0046 | many edits = many model turns; no version history in use | **`ui.apply` + `ui.revert`**: 20 ops = one call, and a return to an earlier version | feature | 3 | 4 h | planned |
| FR-0047 | a diagram makes the model compute coordinates itself | **Relation-based diagram props**: `nodes/edges/lanes/after`, the layout decides | feature | 1 | 1 d | planned |
| FR-0037 | the register covers a fraction of the system and cannot be fixed from memory | [area: docs] **Inventory + a premium view**: `tools/inventory.py` reads the code, `views/inventory.lua` shows the gap · manual: areas/docs.md#431-the-register-was-written-after-the-system-so-the-system-is-measured | feature | 3 | 1 d | shipped 2026-12-07 (`InventoryLuaViewTest`; 140/159 capabilities without a row) |
| FR-0036 | the repository's own practices are in nobody's context and cannot be found | [area: tools] **`skills/` + `search.skills` + `skill.load`**: frontmatter in the index, the body only when asked · manual: areas/tools.md#430-the-repository-s-own-procedures-on-disk-and-off-the-prompt | feature | 3 | 1 d | shipped 2026-12-07 (`SkillLibraryTest` 6) |
| FR-0034 | a model-rendered view can be broken and the model cannot see it | [area: surfaces] **`ui.judge`**: the tree as numbers (orphans, broken references, cycles, depth, repeats) · manual: areas/surfaces.md#428-a-picture-is-not-finished-because-it-was-drawn | feature | 3 | 1 d | shipped 2026-12-07 (`UiJudgeTest` 6) |
| FR-0035 | knowledge from earlier sessions is on disk and out of the model's reach | [area: tools] **`search.memory`**: verbatim quotes + a session id, per user · manual: areas/sessions.md#429-memory-is-on-disk-search-is-how-you-reach-it | feature | 3 | 0.5 d | shipped 2026-12-07 (`MemorySearchTest` 3) |
| FR-0033 | the tool list grows linearly in the prompt and fills the context | [area: tools] **A progressive tool list**: `search.tools` + a lexical index; 36 in the catalog, 7 offered | feature | 3 | 2 d | shipped 2026-12-07 (`ToolIndexTest` 6, `ToolSearchTest` 5, the boot log) |
| FR-0032 | afterwards you cannot see what happened in a session, or with which model | [area: tools] **The sessions view**: the transcript and the model calls in one list, openable | feature | 1, 3 | 1.5 d | shipped 2026-12-07 (`SessionIndexTest` 4; CDP: `maxColumnDrift: 0`) |
| FR-0031 | the dependencies of the pre-baked sandbox image rest on a person's memory | [area: tools] **A dependency request**: the agent asks, a person approves, `deps.lock` + a build script | feature | 1, 4 | 2 d | shipped 2026-12-07 (`SandboxDepsTest` 6, `SandboxToolsTest` 7: a request never writes the lock file) |
| FR-0030 | a restart cuts the conversation from the model's point of view, although the transcript is on disk | [area: tools] **Session rehydration**: a new session inherits a bounded tail of the previous one | feature | 1, 3 | 1 d | shipped 2026-12-07 (`SessionMemoryTest` 5; live: `messagesIn` 2 → 4 after a restart) |
| FR-0029 | the size of the context and the summaries are invisible afterwards, as is which model answered | [area: tools] **Context telemetry**: a row per model call (`data/context.log`) + `/context` + `/api/context` | feature | 1, 4 | 2 d | shipped 2026-12-07 (`ContextTelemetryTest` 4; live: `calls 4 · sessions 1 · compaction 0× · max 768 tok`, prompt 509→768) |
| FR-0025 | the agent cannot run code without being handed the whole machine | **Sandbox**: one container per command, `--network=none`, `--cap-drop ALL`, `--read-only`, only `/work` | feature | 1, 4 | 6 d | shipped 2026-12-06 (`DockerSandboxTest` 8, `SandboxToolsTest` 6; a live Debian run: `exit=124 after 3099 ms`, `wget` blocked, `/etc/passwd` read-only) |
| FR-0026 | sandbox traffic is neither watched nor are names decided | **The Java egress gateway**: CONNECT/HTTP, a per-sandbox token, an SSRF guard, DNS relay | feature | 1, 4 | 8 d | shipped 2026-12-06 (`ProxyTest` 11, `DnsRelayTest` 4; live: allow 200 / deny 403 not dialled / 407 without a token; DNS: NXDOMAIN locally) |
| FR-0027 | what the system did to the outside world is invisible | **`/network`**: tools + integrations + egress in one list, with the reason visible | feature | 1, 3 | 2 d | shipped 2026-12-06 (`NetworkLogTest` 6, a screenshot checked column by column, `/api/network` JSON) |
| FR-0028 | opening a new host is either nothing or a permanent hole | **A timed grant**: 1 host · 1 sandbox · a window (max 240 min), visible and revocable | feature | 1, 4 | 3 d | shipped 2026-12-06 (`EgressGrantsTest` 6, `EgressControllerTest` 4, `ProxyTest` 11, `tools/network-grant-check.mjs` 6/6 in a browser) |
| FR-0021 | the system cannot develop itself without a person's hands in the files | **Self-development SD0–SD5** | feature | 1–5 | preconditions 5–6 d + an experiment | shaped (S-01) |
| FR-0022 | 22 decisions require reading four documents | **A decision round** (a guided walk-through) | feature | 2, 3 | 5 d | shipped 2026-12-05 (DR0–DR4: the registry, the card, `decide.record`, the list box, an empty queue as a state) — `work/PLAN-DECISION-REVIEW.md` |
| FR-0057 | a distribution is assembled by hand, so it cannot be reproducible, and nobody has run one | **`tools/release.sh` + `tools/install-check.sh`**: the package from the gates, the test count from the reports, the install run from outside the repository with a receipt | feature | 4 | 1 d | shipped 2026-12-08 [area: ops] — `PackagingTest` (3); `dist/agentic-os-0.1.0` built, `--images` records both image ids in `IMAGES.txt`; install check PASS (200, `lang="en"`, `/ops` 200, state under the working directory); a tag and a Linux run stay open dev: docs/RELEASE.md |
| FR-0058 | the gateway existed as a class but never as a container, so 'the sandbox has no route out' was a drawing | **`docker/Dockerfile.gateway` + `docker/Dockerfile.sandbox` + `tools/egress-smoke.sh`**: two images and five checks on real Docker | feature | 1, 4 | 1 d | shipped 2026-12-08 [area: egress] — `PackagingTest` (3), `egress smoke: PASS` (direct egress impossible; allowlisted host 200; `github.com` 403 and no tunnel; the audit records both verdicts) dev: docker/README.md |
| FR-0059 | the documentation page grouped its files in Finnish while the product spoke English | **`DocsService` in English** — General / Decisions / Plans / Other, and the size notice translated | feature | 3 | 15 min | shipped 2026-12-08 [area: docs] — `NoHardcodedFinnishTest` (3) with the file's exemption removed; `/api/docs` answered `"section":"General"` × 1, `"Other"` × 24 dev: docs/I18N.md |
| FR-0060 | the sandbox image existed as a Dockerfile and nothing had ever run inside it | **`SandboxDockerTest` + the image wired into the app**: four checks against the real container, and the catalog grows 42 → 46 when `agentic.sandbox.image` is set | feature | 1, 4 | 1 d | shipped 2026-12-08 [area: sandbox] — `SandboxDockerTest` (4, tagged `docker`): echo, no route, `/work`, timeout kills; app startup logged `sandbox: image=agentic-os/sandbox:0.1.0 network=none` and `46 in the catalog` manual: areas/sandbox.md#418-a-sandbox-and-the-one-door-out |
| FR-0061 | the gateway image could not be built from a clean checkout, so the egress proof rested on a directory somebody had made by hand | **`copy-dependencies` bound to `package` + `tools/gateway-image.sh`**: the `COPY gateway/target/lib` the Dockerfile needs is now produced by the build | fix | 1, 4 | 30 min | shipped 2026-12-08 [area: egress] — `PackagingTest#theGatewayImageCopiesWhatTheBuildActuallyProduces`; `egress smoke: PASS` after `rm -rf gateway/target` dev: docker/README.md#build |
| FR-0062 | every queue that waits for a person has its own layout, and none of them says what the answer cost | **The attention surface** (ADR-0015): one `AttentionItem` protocol, one page, adapters for decisions, work orders, sandbox dependencies and workflow gates | feature | 1, 3 | 2 d | shipped 2026-12-09 [area: context] — `/attention` renders live gates with what answering unlocks, a refusal form with its reason, pending signatures, the package behind every answer, the rejection rate and the median reading time; decisions show their alternatives from `FEATURES.md` §10.2 with the chosen one marked, or say they have none (options are data, never invented). `RejectionTest` (5), `AttentionPageTest` (6) manual: areas/context.md#437-the-gate-what-an-approval-is-and-how-many-people-must-sign dev: ADR-0015 |
| FR-0063 | the process view is simulated only, so it cannot say where the real time went and a bottleneck is a design opinion | **Process time in four buckets** (ADR-0015): `work`, `wait: human`, `wait: external`, `queued`, from the `events` ledger; observed and simulated numbers never mixed | feature | 1, 3 | 3 d | shipped 2026-12-09 [area: context] — `ProcessTimeTest` (6); `/process` + `/api/process` measure any run in four buckets from the engine's transitions, and `wait: external` is null rather than zero. Scope: workflow runs; the release pipeline itself is not instrumented yet — that is what `process-time-en` argues for and it stays open under FR-0064's neighbour work manual: areas/context.md#438-where-the-time-went-four-buckets-measured dev: ADR-0015 |
| FR-0064 | a person cannot say why a release was late without reading five documents — the trace shows the documents a view came from, not the run that produced it | **UC-05 sharpened** (`docs/END-TO-END-TRACE.md`): execution and topology layers, three lenses, intent-driven slices | feature | 1, 3 | 3 d | shipped 2026-12-09 [area: surfaces] — `TraceQuestionTest` (5); `/trace?q=` answers four questions, each selecting its layers and lens and naming the layers it cannot show; the runtime line reads the same report as `/process` manual: areas/surfaces.md#435-the-trace-how-this-screen-came-to-be dev: docs/END-TO-END-TRACE.md |
| FR-0065 | an approval records who and when, never what they were shown, so the responsibility attaches to a memory | **Attestation** (`ADR-0016`): claim, evidence, falsifier, reversibility, residual — frozen and hashed; the gate refuses without it; **`ApprovalPolicy`** decides how many distinct people must sign (`agentic.approval.signers`, default 2, 1 for a single operator) | feature | 2, 4 | 1.5 d | shipped 2026-12-09 [area: context] — `AttestationTest` (7), `ApprovalPolicyTest` (6), `AttentionPageTest` (3), `EfficiencyTest#anApprovalLeavesARowThePageCanCount`; live: irreversible gate `202 {signed:1,required:2}`, second person opens it, `AGENTIC_APPROVAL_SIGNERS=1` opens it with one manual: areas/context.md#437-the-gate-what-an-approval-is-and-how-many-people-must-sign dev: ADR-0016 §How many people sign |
| FR-0066 | no rule in the enforcement registry names who tries to break it, so a guardrail is a claim about intent | **Five adversaries** (`docs/ADVERSARIES.md`): oracle, noise, confabulator, deceiver, poisoned channel × five authorities, each with a number | feature | 4 | 2 d | shipped 2026-12-09 [area: surfaces] — all 25 cells name a mechanism and the test that holds it: 12 with a dedicated scenario (`spec/features/adversaries.feature`, `WriteEvidenceTest`, `EvidenceRuleTest`), 13 on a mechanism shared across their column (the spend gate, the irreversible rule, the provenance rule). The document tabulates them one row per cell, so the count is read rather than remembered manual: areas/surfaces.md#435-the-trace-how-this-screen-came-to-be dev: docs/ADVERSARIES.md |
| FR-0067 | the trace cannot show the run that produced the view — execution and topology are a ledger and a workflow graph, not layers | **Layers from the stores**: execution from `events` (tool, llm, review, request, storage rows with ms), topology from the workflow graph and the egress verdicts | feature | 2, 5 | 2 d | shipped 2026-12-09 [area: surfaces] — `TraceLayers` composes execution from `events` (one row per kind, count + median) and topology from the workflow graph and the egress verdicts; `/trace` shows them in their own card, and the question slices now include both layers. `TraceLayersTest` (5), `TraceQuestionTest` (5) manual: areas/surfaces.md#435-the-trace-how-this-screen-came-to-be |
| FR-0068 | the attention queue only serves workflow gates and the decision register; a work order and a request have no queue of their own | **One adapter per queue**: `AttentionItem` sources for proposals, sandbox dependencies and requests, each with its own fields | feature | 2 | 1 d | parked (wakes when a second queue exists to adapt — adapting a queue that does not exist is speculation) |

> **FR-0021 breakdown** — all of it in [`SELF-DEVELOPMENT.md`](SELF-DEVELOPMENT.md); the evidence in
> [`USE-CASES.md`](USE-CASES.md) S-01.
>
> | Part | Content | State |
> |---|---|---|
> | SD0 | the documents and the rules check themselves | ✔ (`docs_check` + the hook) |
> | SD1 | a bug is fixed with a reproduction test | ✘ (no bug format yet) |
> | SD2 | a feature from spec through the sandbox to the gate | ✘ (P1–P4 missing) |
> | SD3 | its own proposals from telemetry | ✘ |
> | SD4 | changing its own process (the rules) | the protocol ✔, not used |
> | SD5 | changing its own verifiers | forbidden without two keys |
> | P1–P4 | manifest, repro, runnable repo, self-verification | partial |
>
> **The experiment, later:** once SD2's preconditions are done, Hermes does not write files — it uses
> agentic·os the way a person would, and we see whether the level is enough. The first target is
> deliberately small (H5).

> **FR-0016…0018 are one control plane**, not three systems: [`adr/ADR-0007-control-plane.md`](adr/ADR-0007-control-plane.md).
> Breakdowns: `work/PLAN-DIGITAL-TWIN.md`,
> `work/PLAN-AGENT-TEAMS.md`, `work/PLAN-MISSION-CONTROL.md`.
> Their shared precondition **CP0** (registry + presence + events) is missing and must come first; it is ~2 d
> and blocks all three.

## 10. Waiting for a decision

| Thing | Question | Impact | Who |
|---|---|---|---|
| O28 | the voice identity of the twin — chosen later, its limits recorded | DT1; `BRAND.md` §8 (state: not chosen) | Juho |

### 10.1 Decision log (append-only)

| Date | ID | Choice | Reason | Who |
|---|---|---|---|---|
| 2026-12-05 | ADR-0006 | accepted (D1/D3/D4) | a link in the document, the first topic is the turn, the TLA+ block | Juho |
| 2026-12-05 | ADR-0007 | accepted | area = authority, twin = session, delegation = workflow, live ≠ deterministic | Juho |
| 2026-12-05 | O1 | b — draft → final | the cheapest way to keep the promise; opens UC-05 | Juho |
| 2026-12-05 | O2 | b — fallback with a visible mark | the demo does not break with a bad model, and does not lie | Juho |
| 2026-12-05 | O3 | b — a `ui.propose` primitive | the boundary has to be communicated constructively | Juho |
| 2026-12-05 | O4 | a — `ui.time_travel` as a tool | the model and the person speak one language; H1 was specced that way | Juho |
| 2026-12-05 | O7 | a — boundary cases are shown | honesty is content, explained in advance | Juho |
| 2026-12-05 | O8 | a — six geometries | enough for UC-04; extend only from need | Juho |
| 2026-12-05 | O9 | b — an independent session | works at a fair without a warm-up; the pipeline is allowed | Juho |
| 2026-12-05 | O10 | a — the owner of UI rendering | the same person as the projector | Juho |
| 2026-12-05 | O20 | H5 as the first target | the point is to prove the loop, not performance | Juho |
| 2026-12-05 | O21 | a — a fresh session without write access | the gate cannot grade its own work | Juho |
| 2026-12-05 | O22 | a — it may propose, a person accepts | the SD4 protocol holds | Juho |
| 2026-12-08 | ADR-0015 | accepted | attention is a process stage and its wait is measured; work / wait: human / wait: external / queued | Juho |
| 2026-12-08 | ADR-0016 | accepted | an approval is a claim about evidence: claim, evidence, falsifier, reversibility, residual — frozen and hashed | Juho |
| 2026-12-08 | O31 | five adversaries, not three | the three vary only intent; oracle measures cost, noise containment, confabulator is the human case, deceiver forges evidence, poisoned channel breaks a perfect model | Juho |
| 2026-12-08 | O32 | irreversible actions are refused until two approvers exist | the safest default costs nothing today; a second approver is a rule, not a feature | Juho |
| 2026-12-08 | O33 | instrument `agentic-os-build`, not the demo graphs | it is the only process that really runs; a simulated number may not pose as observed | Juho |
| 2026-12-08 | O34 | the public mirror is refreshed now, the tag waits | documents are the product's face; a tag should point at a package built from the same tree | Juho |
| 2026-12-08 | O35 | `trace-e2e-en` is canonical, `/trace` is extended | two pages about one thing drift; the intent→evidence sketch stays a possible lens | Juho |
| 2026-12-05 | O23 | 14 days | a short life keeps the sandbox clean | Juho |
| 2026-12-05 | O24 | b — an append-only log | history survives, the queue stays short | Juho |
| 2026-12-05 | O25 | a — the model may explain | the card's text still never comes from the model | Juho |
| 2026-12-05 | O26 | b — a chat mode | it is a conversation with one view | Juho |
| 2026-12-05 | O14 | a — an owner is mandatory | an ownerless autonomous agent is irresponsible | Juho |
| 2026-12-05 | O15 | a — `data/agents/<id>/memory.json`, a 50 KB cap | "why did you do this" survives a restart | Juho |
| 2026-12-05 | O16 | a — 4 agents | review is the bottleneck, not the machine | Juho |
| 2026-12-05 | O17 | a — `/mission`, a generated surface | a place to go that links onward | Juho |
| 2026-12-05 | O11 | the twin's long memory; artifact first, speech primary | the twin always continues from the last thing; no chat needed when speaking | Juho |
| 2026-12-05 | O6 | glasses metadata as data; a default density + 2D/3D | size is not the boundary — the default and the user's preference decide | Juho |
| 2026-12-05 | O12 | no permanent strip by default; when work starts by itself the live button changes and the strip opens | the default stays one column, but a start is never silent | Juho |
| 2026-12-05 | O13 | b — it may start, within the authority cap | a worker inherits the twin's limits, it does not add to them | Juho |
| 2026-12-05 | O27 | local STT first, the browser as fallback | the fallback is marked "browser speech, sends audio out" | Juho |
| 2026-12-05 | O18 | b — own agents with one click, others with a confirmation | stopping is a pause; speed decides in an incident | Juho |
| 2026-12-05 | O19 | a — v1 shows your own; `owner` + `mission.scope` are prepared | a shared room needs an access model (E-01) | Juho |
| 2026-12-05 | O29 | a — a `$scene.<id>` binding | as a technical decision: the renderer gains no dependency; the scene is stored before rendering | the implementer |
| 2026-12-05 | O30 | c — client-side lookup | ADR-0008: no `AgentService` touch, no second projection path; a mount point + an endpoint | recommendation accepted |

Resolved 2026-12-05: **28** decisions. The queue holds only **O28 (voice)**, deliberately deferred.

### 10.2 Options, where they were recorded

A decision may carry the alternatives it was actually weighing. They are written here, by hand, and only here:
the generator reads this table and nothing else, so a decision without a row below is a yes/no question and its
card says so. Nothing is invented for a decision that does not have options — an option nobody weighed is worse
than no option, because it invites a choice between things that were never on the table.

| ID | Option | What it costs | Recommended |
|---|---|---|---|
| O1 | a — step level, with a skeleton | 0 days; the skeleton is thrown away when the real view lands | |
| O1 | b — draft → final version | 1 day; one pass, and the first draft is not the shape | chosen |

O1 was decided on 2026-12-05 and the alternatives are recorded after the fact, because they were on the table and
the log kept only the answer. A decision that never had alternatives gets no rows here.

