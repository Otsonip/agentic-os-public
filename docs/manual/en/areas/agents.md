---
area: agents
owns: [app/src/main/java/fi/otsonip/agentic/app/delegate/, app/src/main/java/fi/otsonip/agentic/app/coord/, app/src/main/resources/templates/agents]
---

# agents

## 4.1 Registry: agents with identity, area and budget

Six fields per agent: id, area, owner, status, task, and time since last heartbeat. Presence
(LIVE/STALE/GONE) is **computed from age on every read**, so an agent cannot claim to be alive.

- **Code:** `core/agent/AgentRegistry`.
- **Proof:** `AgentRegistryTest`, `AgentPresenceTest`, live TTL observation in the manual §7.

## 4.2 Workflows: a DAG of steps with roles

A workflow file lists steps (`id`, `title`, `agent`, `dependsOn`, `requiresApproval`). Workers in a
role claim steps under a lease, execute, and the engine advances. Approval gates stop the run rather
than silently advancing. A workflow whose every step says `any` gets one general worker instead of
stalling with `{pending=1}`.

- **Code:** `core/coord/WorkflowEngine`, `app/coord/AgentRunner`, `WorkflowService`,
  `resources/workflows/agentic-os-build.json`.
- **Proof:** `AgentRunnerTest`, `RestartKeepsTheDagTest`, `TakeOverTest`.

## 4.3 Leases and the message bus

Mutual exclusion is by **area**, not by file: `ClaimRegistry.claim(area, owner, EXCLUSIVE, ttl)`
increments a fence, so a stale holder cannot renew. Agents can message each other with a `seq`, a
topic and a correlation id (`MessageBus`).

- **Proof:** `ClaimRegistry` tests (conflict, fence, TTL expiry), `MessageBusTest`.

## 4.4 Schedules

Five-field cron, a `jobs.json` a human can edit, and three promises: a slot fires once, a restart does
not duplicate it (the slot that ran is on disk), and a missed slot is recorded rather than vanishing.
`RUN_LATEST` fires only the newest missed slot; `SKIP` fires none.

- **Code:** `core/schedule` (CronExpression, JobStore, JobScheduler), `app/schedule/JobTicker`.
- **Proof:** `JobSchedulerTest` (8), `JobTickerTest` (4) and a live firing recorded in the manual.

## 4.5 Autonomy

`data/autonomy.json` grants, per role: areas, a maximum risk, and whether it may approve gates.
**No file means no extra rights** — which is why a scheduled run stops at its gate until someone says
otherwise.

- **Code:** `core/policy/AutonomyPolicy`, `WorkflowService.applyPolicy`.
- **Proof:** `AutonomyPolicyTest` (8), `JobTickerTest` (both directions: stops without a rule, finishes
  with one).

## 4.7 Delegation

`agent.delegate(role, task)` returns a handle immediately and runs the work on a four-thread pool;
`agent.delegations` lists the states. The answer is also written as an artifact. Delegation is
deliberately powerless: no tools, no gates, no delegating further.

- **Code:** `app/delegate/DelegateService`, tool specs in `Tools`.
- **Proof:** `DelegateServiceTest` (return < 2 s measured; peak concurrency exactly 3; failure is a
  state, not an empty answer).

## 4.8 One approval card

Three parallel branches produce three gates; a human should answer once. `approvalCard()` lists them,
`approveCard`/`rejectCard` decide all at once, and a rejection marks everything behind the gates
`BLOCKED` so no branch is left half-standing.

- **Proof:** `ApprovalCardTest` (4).

## 4.9 Takeover and the kill switch

`pause()` stops new steps (the step in flight finishes — a model call has no safe cut point),
`takeOver` shows `haltuun otettu`, `handBack` resumes from the same graph. `cancelAll()` holds every
unfinished run and spares finished ones.

- **Proof:** `TakeOverTest` (4), `SupervisionTest` (3).

## 4.12 The system describing itself

Three pieces, all driven by one file (`resources/self/agentic-os.json`) instead of prompt prose that
drifts from the product:

- **Talk profile facts.** Every conversation carries a short brief: one line of what this is, three
  claims that are always true here, and the sentences it must not claim ("not an operating system",
  "the sandbox is a path boundary").
- **`self.describe`** returns the claims, capabilities, limits and the **visuals it can offer**, each
  with the exact call that draws it. It reports live numbers from the running system; the file holds
  only claims that are true by design.
- **`self.view {which: architecture|lifecycle}`** loads one of the system's own graphs and renders it
  as a **structure map** (`SurfaceFactory.map`): nodes and connections, with no percentile cards, no
  histogram and no sliders. A map is not a scenario, and dressing it in the scenario template is what
  made the product look like it was reusing the custody demo with new labels.

A conversation is offered exactly two tools — `self.status` and `self.describe` — and nothing that
builds. The offer is enforced by the loop, so "I cannot draw this turn" is a fact rather than a
request.

- **Proof:** `SelfKnowledgeTest` (facts present, talk offers only the two read tools, `self.view`
  draws a map with a `GraphCanvas` and *no* `Histogram`/`Slider`/`MetricCard`, and "show me the
  architecture" is classified as a build request).

## 4.21 An approval that ends by itself

When a sandbox needs a host nobody declared, the answer is a **time-boxed grant**: one host, one sandbox,
one window, capped at 240 minutes. It is written to `data/egress-grants.json`, the gateway re-reads that
file **per decision**, and when the window closes the rule is simply gone — nobody has to remember to
revoke it.

```
POST /api/egress/grant  {"host":"github.com","port":443,"sandbox":"sbx-1","minutes":5,"reason":"…"}
GET  /api/egress/grants                      → the list, with `active` computed at read time
```

- **A grant without an expiry is not a grant.** A file entry with no `expiresAt` (or one in the past) is
  ignored; the reader refuses to turn a leftover into permission.
- **A broken grants file opens nothing.** The reader keeps the last known good set rather than falling
  back to "allow".
- **A grant never widens the other enforcer.** Grants are `scope=sandbox`: an approval for a container
  does not open an integration tool's door.
- **No restart.** The gateway stats the file and merges unexpired grants on each decision, so a decision
  is in force on the next connection.

Measured end to end against the running app and gateway:

```
before approval   github.com -> 403 (CONNECT refused)
POST /api/egress/grant  {"host":"github.com","minutes":5,…}  -> {"ok":true,"expiresAt":"…21:32:48Z"}
after approval, same gateway process   github.com -> 200, 25 424 bytes tunnelled
audit: … target=github.com:443 verdict=deny  "not on the allowlist"
       … target=github.com:443 verdict=allow "tunnelled" bytes=25424
```

- **Proof:** `EgressGrantsTest` (5) — a grant becomes a sandbox rule and survives a re-read, an expired
  one is not in force, one without an expiry is refused, a broken file opens nothing, and a grant does
  not become a broker permission; `ProxyTest` (11) — the same gateway process refuses before the grant
  and tunnels after it; `EgressControllerTest` (3) — the window is capped and a grant without a host is
  refused.
- **Approvals are visible and reversible.** `/network` shows an **Open grants** block above the log
  (host:port, sandbox, minutes left) with a **Revoke** action; `POST /api/egress/revoke` removes every
  grant for that destination and the gateway stops allowing it on the next connection. An approval you
  cannot see or take back is a mistake with a timestamp.
- **The button is on the page.** A denied egress row carries an **Approve 15 min** action; it posts the
  same endpoint with the host, the port and the sandbox id taken from the row, and turns into
  `ok · 15 min` without a reload. Only denied *egress* rows get it — a denied tool call is not a network
  decision.
- **Proof of the click:** `tools/network-grant-check.mjs` drives it in a real browser over CDP —
  the button is found, clicked, and then the page's own `GET /api/egress/grants` must show the grant
  `active`. Measured: `ok · 15 min | net-grant granted | disabled=true`, and the server listed
  `{"host":"pypi.org","active":true,"reason":"approved from /network"}`.
