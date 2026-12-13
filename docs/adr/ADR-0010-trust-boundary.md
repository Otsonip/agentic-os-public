# ADR-0010 — the trust boundary: two tool families, two egress paths

**State:** accepted · **Date:** 2026-12-06 · **Partly supersedes:** ADR-0009 (the "one egress point" item)

## Context

ADR-0009 decided the egress gateway is Java and part of agentic·os. It left two things open, which the architecture
owner has now decided:

1. **The tools need two file families.** The harness's own working space is on the host; the sandbox's files are
   in the container. One `fs.*` cannot mean both.
2. **The gateway serves only the sandbox.** Integrations do not travel through the gateway: the broker calls
   directly.

The first point also exposed a false claim on the product surface: `fs.write` described itself as "inside the
sandboxed workspace" and wrote to the host disk. The model read the description and believed the wrong thing.

## Decision

### 1. Two tool families; the namespace says where it runs

| Namespace | Where | State |
|---|---|---|
| `host.fs.read` / `host.fs.write` / `host.fs.list` | the harness working space, the host process | **implemented** (renamed in this ADR) |
| `sandbox.exec`, `sandbox.fs.*` | the sandbox container, the `--internal` network | W5.1–W5.2 |

- **No aliases.** `fs.write` does not survive as a parallel name: two names for one thing is a guessing game for
  the model, and a wrong guess writes to the wrong place.
- **The name is the interface.** When the container arrives, the model sees `host.fs.*` and `sandbox.fs.*` side by
  side and cannot choose the wrong one by accident.

### 2. Two egress paths, one policy and one audit

```
LLM ──(tool calls only)──► harness
                            ├─ broker ────────────► integrations (api.github.com)   [path A]
                            └─ sandbox.* ──► sandbox ──► gateway ──► internet        [path B]
```

| | Path A: broker | Path B: gateway |
|---|---|---|
| Who calls | the harness's own code (a tool) | a process running inside the sandbox |
| Where the watch is | `IntegrationBroker`, inside the process | `GatewayServer`, a separate listener |
| Token | the integration's token (`AGENTIC_GITHUB_TOKEN`), never to the model | a per-sandbox proxy token, `Proxy-Authorization` |
| Network | `java.net.http`, direct | CONNECT/HTTP proxy, from an `--internal` network |

- **The broker does not go through the gateway.** A broker call is an in-process function; routing it over a
  socket to our own proxy would add a failure point and latency with no security gain, because the broker is
  neither in the sandbox nor under the model's control. The gateway's job is to bound what is **not** harness
  code.
- **One truth survives in three ways:** the same `EgressPolicy` class (`core/egress`) in both, the same `hosts`
  section in `integrations.json`, and the same audit row shape in the same file. Two watchers can drift only if
  one of those three parts diverges — which is why they are tested, not promised.

### 3. Docker's network: dependencies pre-baked, exceptions approved separately

- **Default: the image contains the dependencies.** The build does not fetch from the network. The reasons:
  reproducibility (same source, same result), supply chain (a host-level allowlist would permit *any* artefact
  from `repo.maven.apache.org`) and speed (no timeouts, no 429s).
- **Exception: a timed approval.** When the sandbox needs a new host it gets `403`; the tool raises an approval
  card (one card = one decision, like the other gates); the approval creates a **temporary** rule: one host, one
  sandbox, a bounded window. Once the window closes, the same request needs a new decision. A permanent allowlist
  entry never appears by accident.

### 4. The audit is written by the watcher, not the caller

The row is produced in `IntegrationBroker` and `GatewayServer` — code the model cannot call. The shape is the same
in every source:

```
ts · kind(tool|egress|exec) · actor(sandbox-id|session) · target(host:port | tool) ·
verdict(allow|deny) · reason · bytes · ms
```

One file, one `/network` page (W5.3): tool calls and sandbox traffic are two sides of the same question.

## Consequences

- **The rename is done:** `fs.read|write|list` → `host.fs.*`, 11 files (including `PolicyGuard`'s write set and the
  tests). The descriptions are fixed: they now say "on this host", not "sandboxed".
- **W5.0b simplifies:** the gateway needs no broker authentication and no loopback routing; it serves only
  sandboxes.
- **W5.3 audit:** two sources, one page; each writes to the same file.
- **The price:** two watchers are two places where the policy can be forgotten. The remedy is a test that runs the
  same host/port table through both — not a document promising consistency.

## What this does not change

- The model has no direct connection to anything: the only channel is a tool's name and arguments.
- The offered tool list is a boundary, and once a surface is drawn the list closes.
- An integration's token stays in the harness; a sandbox's token is a different token with a different lifetime.
- An `--internal` network with no route out is still what makes a sandbox a sandbox.
