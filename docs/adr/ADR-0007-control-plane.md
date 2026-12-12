# ADR-0007: the control plane — one spine for three capabilities

**State:** accepted 2026-12-05 (D1–D6; CP0 first)
**Date:** 2026-12-05
**Context:** the product needs three capabilities that look separate but require the same spine: (1) a **digital
twin** — a conversational partner that builds live and delegates work onward; (2) **agent teams** — agents with
their own areas, schedules and independent background work; (3) a **mission control** — one view of the state and
areas of every agent and operation, where the actors see each other and can reach out or isolate themselves.

Built separately they produce three registries, three presence protocols and three ways to delegate — that is,
three truths about who does what and where. This ADR binds them into one **control plane**.

## Decision

**One control plane, three interfaces.** The spine has five parts, four of which already exist:

| Part | What | Now |
|---|---|---|
| **Area** | an opaque URI whose lease holder may write; lease + fencing token | ✔ `ClaimRegistry`, `ADR-0003`, a TLA+ model |
| **Registry** | agents, their state, owner, budget, lifetime | ✗ (sessions live in memory, there is no registry) |
| **Presence** | who is alive, where they work, when they were last heard | ✗ |
| **Delegation** | work moves as a workflow, not as a free process | partly ✔ `WorkflowEngine` + `AgentRunner` |
| **Audit** | one log of every write and decision | partly ✔ `AuditLog` |

### D1 — the area is the unit of authority, not a property of an agent

An agent may write only to an area it has leased. Areas already exist (`surface:<id>`, `graph:<id>`,
`workspace:<path>`), so teams and mission control use the **same** mechanism coordination uses now. Nothing new is
invented: `surface:` areas are scoped per agent (see the trap in the `generative-ui-harness` skill: a
session-scoped area makes two users enemies).

### D2 — the digital twin is a session, not a new agent type

The twin is the existing `AgentService` loop with three extra tools: `agent.delegate`, `agent.supervise`,
`mission.status`. No second runtime, no second prompt system, no second conversation memory. If the twin needs a
capability, that is a tool — not a new service.

### D3 — delegation is a workflow, not a free process

Every delegation = a `WorkflowEngine` instance with: steps, a **budget** (tokens + wall clock), a **deadline**, an
**owner** and a **kill switch**. A worker does not get new work mid-task; it returns to the twin as a result or a
blocker. That is how "independent background work" stays bounded instead of escaping.

### D4 — one event bus

Presence, state changes and view updates travel on the same SSE channel as the chat's steps (G4, `faf050d`).
Event types: `AGENT_STATE`, `AREA_STATE`, `UI_STATE`, `MESSAGE`, `ALERT`. No new channel is opened.

### D5 — a live view is not deterministic, and that is said out loud

The product's promise "same input, same result" concerns **analytical** views. Mission control is a timestamped
snapshot: every number carries `updatedAt` and the view says it is `live`. Without that distinction mission control
would break the product's only credibility claim.

### D6 — mission control is a generated view, not a new page

`/coord` remains a debug fallback and disappears when MC-1 is done. The view is produced from a template
(`ui.template mission`) so it follows the same grammar as everything else: claim first, strip, evidence.

## The authority model

| Action | Twin | Worker | Person |
|---|---|---|---|
| Read any state | ✔ | ✔ its own area, everything else read-only | ✔ |
| Write to its own area | ✔ | ✔ with a lease | ✔ |
| Write to another area | ✘ | ✘ (403, never a silent bypass) | ✔ with approval |
| Delegate | ✔ | ✘ | ✔ |
| A new agent / schedule | requests approval | ✘ | ✔ |
| Kill switch | ✔ its own work | ✘ | ✔ everything |

**Rule:** a person has one approval surface regardless of how many agents are working. The twin collects approvals
into one card (`OPERATING-MODEL.md` §4).

## Consequences

- A new `app/control/` package: `AgentRegistry`, `Scheduler`, `Presence`, `DelegationService`, `MissionSnapshot`.
  It holds no rendering and no business logic.
- `AgentSession` gains an `agentId` and a set of `areas`; a session is no longer just a conversation but an actor.
- `WorkflowService` gains a budget, a deadline and an owner; `AgentRunner` reports its state into the registry.
- The mission control view is the `mission@1` template + 4 components (`AgentCard`, `AreaMap`, `AgentRail`,
  `AlertList`) — no new pages.
- The `/coord` page is removed once MC-1 is green; until then it is the only truth and must not diverge.

## Rejected alternatives

- **Three separate systems** — three registries, three presence protocols, no single truth.
- **The twin as a separate service** — a second runtime, a second memory, a second price.
- **A free background process per agent** — it escapes, has no budget, no kill switch.
- **Mission control as a hand-written page** — another visual language and another truth.
- **The determinism promise for live views too** — impossible; an honest distinction is cheaper.

## Tests

- `AreaAuthorityTest` — a worker does not write outside its area; the failure is a 403, not silence.
- `DelegationBudgetTest` — the budget and the deadline stop the work; the result returns to the twin.
- `PresenceTest` — a heartbeat expires with the TTL; a dead agent does not show as alive.
- `MissionSnapshotTest` — every number carries `updatedAt`; the view marks itself `live`.
- `SingleApprovalSurfaceTest` — three concurrent requests produce one approval card.
- `KillSwitchTest` — all work stops, the state survives, nothing is left half-written.
