# ADR-0003: the coordination protocol — leases, messages and workflows

**State:** accepted, the core implemented
**Date:** 2026-11-08
**Context:** agentic·os will be built with itself. Then several agents write into the same system at once: one
edits a graph, another a surface, a third a file. Without a rule two agents overwrite each other, and the worst
case is invisible: both believe they succeeded.

## Decision

Three primitives, no more. Each is small, deterministic and testable on its own:

| Primitive | The question it answers | State |
|---|---|---|
| **Claim (lease + fence)** | may I write to this area right now? | implemented |
| **Message** | what do agents say to each other? | implemented |
| **Workflow** | may this step start? | implemented |

All three live in `core/coord`, without Spring and without I/O. They are pure state plus rules, so they can be
modelled in TLA+ later.

---

## 1. Areas and leases

**An area** is an opaque URI. The agreed shapes:

```
graph:<graphId>                 a process graph as a whole
graph:<graphId>/node:<nodeId>   a single node
surface:<surfaceId>             a rendered surface
surface:<surfaceId>/<compId>    a single component
file:<workspace-relative-path>  a sandbox file
doc:<slug>                      a document
```

**A lease** = `{area, owner, mode, fence, expiresAt}`. `mode` is `EXCLUSIVE` or `SHARED`.

The rules:

1. `EXCLUSIVE` is granted only if the area has no live lease held by another owner.
2. `SHARED` is granted only if the area has no live `EXCLUSIVE`.
3. A lease is live while `now < expiresAt`. Expired ones are swept on the area's next operation — a crashed
   agent cannot wedge an area.
4. The same owner may renew: **the fence stays the same**, `expiresAt` moves. A long piece of work therefore does
   not invalidate its own token.
5. `fence` is a monotone counter per area, never reset.

### Why a fence, and not just a TTL

The classic race: agent A takes a lease, freezes for 3 minutes, the lease expires, agent B takes the area and
writes, then A wakes up and writes its changes over B's. A TTL alone does not prevent this — both believed they
owned the area.

A fence settles it: a write is accepted only if it presents **the current** fence. A's token is `fence 4`, the
area is now at `fence 5`, so A's write is rejected regardless of clocks or the network. This is the same idea as
Chubby/ZooKeeper's fencing token.

### The write gate

Every mutating tool calls `Coordinator.guard(area, agent)` before touching anything: `ui.render`, `ui.patch`,
`graph.write`, `host.fs.write`. If the area is held by someone else, the tool returns

```json
{"ok": false, "errors": ["conflict: graph:huoltajuus locked by agent-9f21ab (exclusive, fence 3, 118s left)"]}
```

The model sees the conflict and can react (`msg.send` to the holder, or another area) instead of the write
vanishing quietly. **That is the whole point:** a conflict is a visible state, not a random bug.

An automatic lease (TTL 120 s) is enough for ordinary work. `claim.acquire` exists for when an agent wants to hold
an area longer or make several writes in a row.

---

## 2. Messages

```json
{"id":"m42","seq":42,"from":"agent-9f21ab","to":"agent-3c77d0","topic":"graph.change",
 "kind":"REQUEST","correlationId":"c-17","payload":"{\"area\":\"graph:huoltajuus\"}","at":1762500000000}
```

- `kind ∈ {REQUEST, RESPONSE, NOTIFY}`.
- `seq` is global and monotone → the whole conversation is readable in one order.
- `correlationId` binds a request to its response.
- `to = "*"` sends to every agent **that exists at the moment of sending**; one that joins later does not receive
  the historical broadcast (fan-out is an event, not a state).
- `msg.inbox` drains the mailbox, `coord.status` shows the log.

Messages are not a control channel: nobody can force another agent to act with a message. They are for negotiation
and notice; authority is in the lease.

---

## 3. Workflows

```java
Workflow("wf", "build", List.of(
  Step("plan",   "Planning", "architect", deps=[],            approve=false),
  Step("api",    "API",      "coder",     deps=["plan"],      approve=false),
  Step("review", "Review",   "reviewer",  deps=["api"],       approve=true ),
  Step("ship",   "Release",  "ops",       deps=["review"],    approve=false)));
```

States: `PENDING → RUNNING → (AWAITING_APPROVAL →) DONE`, or `FAILED`, and the computed `BLOCKED`.

The rules:

- a step may start only when all its dependencies are `DONE` (not "almost done");
- a step is bound to an agent — the wrong agent can neither start nor acknowledge it;
- `requiresApproval` stops the workflow: `DONE` does not arrive before `approve()`, and the next step does not
  open;
- `FAILED` poisons its dependents: they show as `BLOCKED`, not as waiting forever;
- cycles, unknown dependencies and duplicate ids are rejected in the constructor.

---

## 4. An agent's identity

Every chat session is an agent: `agent-<sessionId[0:6]>`. The same session means the same identity, so its
leases, messages and work steps stay together. Many agents = many sessions into the same coordinator.

---

## 5. How this shows to the user

- `/coord` — leases, agents and the message log on one page.
- `/api/coord` — the same as JSON.
- Every tool call is recorded in the session's `traces` list, so an `{ok:false}` conflict also shows in the chat.

---

## 6. Tests

| Test | What it guards |
|---|---|
`ClaimRegistryTest` (9) | exclusivity, shared/exclusive compatibility, expiry, fence monotonicity, zombie-write prevention, renewal, upgrade, sweep |
`WorkflowEngineTest` (9) | the ready set, dependencies opening, the approval gate, failure spreading into `BLOCKED`, ownership, cycles |
`MessageBusTest` (5) | ordering, drain/peek, broadcast semantics, correlation, the log |

---

## 7. Boundaries and next steps

**Now:** one process, in memory, no durability, no fair queue, no agent liveness detection beyond the TTL.

**Next, in this order:**

1. **Durability** — leases and messages into Postgres with the same CAS logic; the same API, a different store.
   Only once there really are several processes.
2. **Waiting** — `claim.acquire {waitMs}` keeps a request queued instead of a TTL (long poll), so an agent does
   not burn turns retrying.
3. **A workflow driver** — `workflow.next` returning the next ready step and its agent, so an orchestrator can run
   several agents in parallel.
4. **Visibility** — a live update on `/coord` (htmx poll) and a conflict timeline.
5. **TLA+** — `spec/tla/Coordination.tla`: the invariant "two live EXCLUSIVE leases on the same area are
   impossible".
