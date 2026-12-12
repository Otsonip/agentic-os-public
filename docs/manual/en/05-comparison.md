# Comparison: a classic OS, and today's agent products

Two comparisons, because "agentic·os" invites both: *isn't this an operating system?* and *isn't this
just another AI assistant?* The short answers are "no, it is a layer above one" and "no, it is a
place where agents work, not a place where you talk to one."

Everything about other products here describes **publicly documented behaviour at the time of
writing (December 2026)**. These products move; treat the columns as a reading of design intent, not
a spec sheet.

---

## 1. Against a classic OS (Windows, Linux, macOS)

An operating system manages **resources**: CPU time, memory, files, devices, users. agentic·os does
none of that. It runs *on* one (the JVM on Windows or Linux) and borrows the OS's scheduling, memory
and file system wholesale. What it adds is **semantics for work**.

| Concern | Classic OS | agentic·os |
|---|---|---|
| Unit of execution | process / thread | **agent** with id, area, owner, budget |
| Scheduling | preemptive, by the kernel | cooperative: a worker loop claims a **step** under a lease |
| Mutual exclusion | mutex, file lock, semaphore | **lease over an area** with a fence and a TTL |
| Resource limit | cgroup, ulimit, quota | `budgetMillis` / `spentMillis` per agent, `overBudget()` |
| Kill | `kill -9` | `cancelAll()` → pause; the step in flight finishes on purpose |
| Driver model | kernel module | **tool** — the only way a model may act |
| Shell | `bash` | the surface API, `/artifacts`, `/agents`, `/coord` |
| Crash safety | journal, fsync | write `.tmp` + `ATOMIC_MOVE`, one file per store |
| Multi-tenancy | users, permissions, namespaces | sessions, roles, share tokens |
| Determinism | — (programs define it) | the simulation core is deterministic and seeded |

**What this means in practice.** If you want isolation, containers, or a real scheduler, use the OS.
If you want several models doing named work with budgets, approvals and an audit trail, that is a
different layer — and it is the layer that was missing.

**Where agentic·os would be *worse* than an OS:** anything real-time, anything with hard isolation
requirements, anything needing device drivers, anything where a byte of untrusted code must run
safely. Its sandbox (`WorkspaceFs`) is a path boundary, not a security boundary.

---

## 2. Against agent products: Hermes, Claude, OpenAI

These are three different things worth separating before comparing:

- **Hermes** (Nous Research) — an agent *runtime*: a tool-using agent that runs on your machine with
  skills, persistent memory, scheduled jobs and a gateway to chat platforms. It is closest to
  agentic·os in *spirit*: local, model-agnostic, tools-as-authority.
- **Claude** (Anthropic) — a **model family plus assistant products**: chat apps, Claude Code as a
  coding agent, the API, and the Model Context Protocol for tool servers.
- **OpenAI** — a model family plus **assistant/agent APIs** (ChatGPT, the API, the Agents SDK /
  agent platform), with hosted retrieval, tools and orchestration.

| Dimension | agentic·os | Hermes | Claude (products/SDK) | OpenAI (products/SDK) |
|---|---|---|---|---|
| Primary shape | **agent platform with a generated UI** | agent runtime with tools + skills | assistant + coding agent | assistant + agent SDK |
| Where state lives | **local files, one data directory** | local (profile dirs, memory files) | provider-side conversations; local files for code | provider-side; local for code |
| Where the model runs | your provider of choice, one interface | your provider of choice | Anthropic | OpenAI |
| Extensibility unit | **tool (code) + workflow JSON** | skill (markdown + scripts) | MCP servers, tools | tools / function calling |
| Autonomy control | **`autonomy.json`: role → area, risk, gate rights; default deny** | per-task; guardian/approval flows | permission prompts in Claude Code | approval settings in the SDK |
| Coordination of *several* agents | **first-class: registry, leases, budgets, delegation, approval card, kill switch** | sub-agents/delegation | sub-agents in Claude Code; orchestration via SDK | multi-agent via SDK/Agents |
| UI | **generated from data (surfaces), plus boards** | chat surfaces in the terminal/Telegram/desktop | fixed app UI + artifacts panel + code diffs | fixed app UI + canvas artifacts |
| Determinism | **core simulation deterministic; UI from bindings** | not a claim | not a claim | not a claim |
| Audit trail | registry + artifacts + trace + decision log | transcripts + logs | transcripts | transcripts |
| Long-term memory | bounded tail of previous session + topic | memory files, skills | project memory in Claude Code | memory features in product |
| Best at | work whose *output* must be re-checkable | personal automation across channels | writing and reasoning in a chat/code context | broad assistant use and API integration |

### What that table is really saying

1. **agentic·os is narrower and more structural.** It is opinionated about *how* agent work is
   organised (areas, leases, budgets, gates, artifacts) and nearly silent about *what* the work is.
   Hermes, Claude and OpenAI are broad assistants: excellent at a conversation, less interested in
   modelling "who owns which area under which lease".
2. **The UI is the biggest divergence.** The others show you a conversation and, at most, an artifact
   panel. Here the UI is *generated*: a surface is data, the numbers are bindings, and the same data
   can be a RankList, a Tree or a 3D scene. The purpose is that the picture and the answer cannot
   disagree.
3. **Local-first is a design choice, not a feature bullet.** Moving the data directory is the whole
   backup story. There is no account, and the only outbound call is the model provider.
4. **Autonomy is a file, not a prompt.** "The model was told to be careful" is not a boundary. A role
   with no rule may not approve anything — that is enforceable, testable, and it is why a scheduled
   run stops at its gate until a human writes the rule.
5. **Maturity is not comparable.** Hermes, Claude and OpenAI are shipped products with years of
   hardening and far more surface area. agentic·os is a working, heavily-tested prototype whose
   claims are narrower on purpose. Where it is better, it is better at *bookkeeping*: naming who did
   what, under which limit, with what evidence.

### When to reach for which

- **Use agentic·os** when the deliverable is an artifact you must defend later: a graph, a
  specification, a decision with citations, and you want the tool to show its work.
- **Use Hermes** when you want one agent across your channels (chat apps, terminal), with skills and
  schedules, and you like working in prose.
- **Use Claude or OpenAI** when you want the strongest general conversation/coding assistant, or a
  hosted API to build on. They are also the most likely *model providers* for agentic·os itself —
  which is the point of the one-interface `Llm.Client`.
- **Use the OS** for everything that is an OS problem. This product would be a bad operating system.

---

## 3. What agentic·os borrows, and from whom

Honesty about lineage:

- from **operating systems**: process identity, budgets, leases, a supervisor, a kill switch;
- from **Hermes and the skill pattern**: tools-as-authority, skills as procedural memory, local state;
- from **Claude/MCP**: the idea that tools should be a declared interface with schemas, and that a
  model should be able to repair a rejected call rather than crash a page;
- from **OpenAI's function calling**: arguments as JSON, results as JSON, no prose protocol.

What is not borrowed: the generated-surface model, the binding-first rendering, the approval card,
the autonomy file, and the artifact lifecycle (versions + tombstones). Those are this project's
contribution, and each has a test named after it.
