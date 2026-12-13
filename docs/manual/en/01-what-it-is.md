# What agentic·os is

## One paragraph

agentic·os is a local-first **agent platform**: a program that runs language models as *workers with
names, areas, budgets and leases*, keeps everything they produce on disk as versioned data, and
renders the result as a user interface that is **generated from that data rather than written by
hand**. It is not a chat window with tools bolted on, and it is not an operating system in the kernel
sense. It is the layer where several models, a human and a set of persisted artifacts coordinate —
with the same discipline an OS applies to processes, but for agents.

## What problem it solves

A single chat with a single model has three chronic problems once the work becomes real:

1. **The answer is not the artifact.** The model writes a paragraph; the file, the number, the
   table are gone when the conversation scrolls. agentic·os makes every finished step write a
   versioned artifact to disk, so "what did it produce" has a durable answer.
2. **Nothing is decided together.** A person approves things one click at a time, and parallel work
   produces three approval prompts that are really one decision. Here, gates aggregate into one card
   and a rejection leaves no half-finished branch behind.
3. **The UI is a separate program.** Someone has to build a screen for every new kind of output.
   Here the model emits a declarative surface (components + bindings) and the server renders it; the
   numbers on screen come from the same bindings as the numbers in the answer, so they cannot drift.

## The mental model in five lines

- A **session** is a conversation with a persistent transcript.
- A **turn** is one model call; it may call tools, and every tool result is data, not prose.
- A **surface** is a JSON UI document stored with the session; the browser renders it.
- A **workflow** is a small DAG of steps, each owned by a role; workers in those roles claim steps
  under a lease.
- An **artifact** is a file a step produced, with versions; deleting it leaves a tombstone.

## A worked example

Ask: *"Show me the custody graph and how the risk moves if I change the demand."*

What happens, in order, with the file that does it:

1. The model calls `graph.view` (or `surface.patch`); the renderer turns the graph into a surface —
   `app/render/SurfaceFactory.java`, `app/render/Bindings.java`.
2. The surface carries bindings, not numbers. The browser asks for a re-projection when you move the
   slider; the server recomputes with the same Monte-Carlo engine the answer used —
   `core/sim/SimulationEngine.java`, endpoint `POST /api/whatif` in `app/web/ChatController.java`.
3. The step's output is written as an artifact under `data/artifacts/<workflow>/<step>.md/vN.md` —
   `core/artifact/ArtifactStore.java`. A second run makes `v2` and keeps `v1`.
4. If the workflow reaches a gate, the gate appears on one approval card; approving it resumes the
   run, rejecting it marks everything behind it `BLOCKED` so no branch is left standing —
   `app/coord/WorkflowService.java`.

Nothing in that sequence is a mockup: each step names code that exists and a test that exercises it.

## Why "OS"

The name is a claim about **structure**, not about hardware. A classic OS gives processes identity,
a slice of resources, a boundary they may not cross, and a supervisor that can stop them. This
product gives agents the same four things:

| Classic OS | agentic·os |
|---|---|
| Process id and owner | `AgentRegistry` entry: id, area, owner, status |
| CPU time budget | per-agent `budgetMillis` / `spentMillis`, `overBudget()` |
| File locking / mutual exclusion | `ClaimRegistry` leases (TTL, fence) over an *area* of work |
| kill / suspend | `WorkflowEngine.pause()`, `cancelAll()`, `handBack` |
| device drivers | tools (`Tools.java`) — the only way a model may act |
| the shell | the surface API and the `/artifacts`, `/agents`, `/coord` pages |

What it is **not**: a kernel, a hypervisor, a container runtime, or a replacement for Linux. It runs
on the JVM on top of Windows or Linux. Section [`05-comparison.md`](05-comparison.md) is precise about
that difference.

## Who it is for

- **One person or a small team** doing analysis or specification work where the *output* matters
  (a graph, a table, a draft) and the reasoning has to be re-checkable later.
- **A developer** who wants to see what an agent did, not only what it said: registry, leases,
  artifacts, traces and a kill switch are all visible.
- **Otsonip itself**: agentic·os is the harness the studio uses to build katy|kuutti, the game
  project. The product and its first user are the same team, which is why the feedback loop is short.

## What it deliberately does not do

- **No cloud account, no telemetry.** All state is on the machine, under one data directory.
  The only outbound call is the model provider you configure.
- **No hidden autonomy.** A role may only do what `data/autonomy.json` grants it; with no file, no
  role may approve anything.
- **No magic summarisation.** Long-term memory is a bounded tail of the previous session plus its
  topic, not a model-written summary that can quietly invent what happened.
- **No plugin marketplace.** Tools are code, added by a developer and tested like any other code.
- **No claim to be an OS.** See above.

## Status

As of 2026-12-06 the work queue is empty: 48 rows, every one either proven by a test or observed in
the running program. 488 automated tests pass. What is *not* proven is listed in
[`04-quality.md`](04-quality.md) §6 — the honest gaps (POST paths behind login, real microphone
latency, alert firing) are part of the documentation, not a footnote.
