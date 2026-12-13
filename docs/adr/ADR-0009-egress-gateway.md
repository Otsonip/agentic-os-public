# ADR-0009 — the egress gateway is part of agentic·os (Java), not a sidecar

**State:** accepted 2026-12-06 · **Supersedes:** the "spike" shape of W5.0 (a Node proxy in `tools/`)

## Context

W5.0 proved the boundary with a throwaway Node proxy: an `--internal` Docker network has no route out, a gateway
attached to two networks can allow one host and deny another, and every attempt is logged. The proof worked, and
it also produced two facts that decide the architecture:

1. **A proxy on the host is not reachable from an internal bridge.** Measured on this machine:
   `host.docker.internal:3128` answered nothing for every request (Windows firewall + Docker Desktop
   networking). The working shape was a *container* attached to both the internal network and a network with
   egress.
2. **The policy, the credentials and the audit all belong to the same trust domain as the agent.** The
   integration broker (W4) already holds the only tokens, the only allowlist and the only audit log. A second,
   non-Java gateway would duplicate that domain and immediately drift from it.

The requirement is therefore: the gateway is **a Java application that is part of agentic·os**, all sandbox
traffic is routed through it, and it is the proxy — not a third-party process next to it.

## Decision

**One gateway, written in Java, in this repository, with two deployment roles and two network shapes.**

The network shape depends on where Docker runs, and that difference is measured, not assumed:

| Where Docker runs | Where the gateway must listen | Why |
|---|---|---|
| **Native Linux** (Docker Engine on the same kernel) | the host, bound to the sandbox bridge address (e.g. `172.19.0.1:3128`) — **measured** in Debian 13.5 + Docker 26.1.5 (WSL2, same kernel): direct `000`, via the host gateway `200`, a non-allowlisted host `000` + `DENY` in the log | the host *is* on the bridge, so an `--internal` container reaches it as an on-link address; no port has to be exposed anywhere else |
| **Docker Desktop (Windows/macOS)** | a container on both networks | the "host" is a VM, not the machine; measured in W5.0: `host.docker.internal:3128` answered `000` for every request |

So the *code* is one Java module; the *placement* is a deployment decision:
`agentic.gateway.mode=host` (Linux, the default there) or `agentic.gateway.mode=container` (Desktop).

On Linux the trade is a narrow ingress rule (`--internal` bridge subnet → host:3128) and a bind to the bridge
interface only, never `0.0.0.0`. That is smaller than it sounds: the bridge address is not routable from outside
the host, and the per-sandbox proxy token still applies.

```
           ┌──────────────────────────── agentic·os ────────────────────────────┐
           │  app role: web UI, agent loop, tools, IntegrationBroker            │
           │      │ (tool calls to integrations)                                │
           │      ▼                                                             │
           │  gateway role: CONNECT/HTTP proxy · policy · token injection · audit│
           └───────────────┬───────────────────────────────────┬───────────────┘
                           │ docker network "agentic-egress"   │ internet
                           │ (gateway ⇄ sandbox only)          │ (allowlisted hosts)
        ┌──────────────────┴──────────┐
        │ docker network "agentic-sbx"│  internal: no route out
        │  ┌────────────┐  ┌────────┐ │
        │  │ sandbox A  │  │sandbox │ │  https_proxy=http://gateway:3128
        │  │ (agent job)│  │   B    │ │  Proxy-Authorization: *** token>
        │  └────────────┘  └────────┘ │
        └─────────────────────────────┘
```

- **Module:** a new Maven module `gateway` (depends on `core`, no Spring MVC). It runs either inside the app
  process (loopback only, for tests and single-machine dev) or as its own container built from the same repository
  (`--agentic.role=gateway`). Same code, same policy file, same audit format.
- **Why a container for the gateway role:** a host process cannot be reached from an `--internal` network without
  a firewall change, and a firewall rule that pokes a hole from the Docker bridge to the host is exactly the hole
  the gateway exists to close. Running the gateway as a container on `agentic-egress` keeps the topology honest
  and needs no host exception.
- **One policy file.** `integrations.json` gains a `hosts` section used by both enforcers: the `IntegrationBroker`
  (in-process tool calls) and the gateway (sandbox traffic). One file, one place to review what may be reached.
  ~~The broker's outbound calls also go through the gateway's loopback listener, so there is exactly **one egress
  point and one audit log**.~~ **Changed 2026-12-06 ([ADR-0010](ADR-0010-trust-boundary.md)):** the broker calls
  directly and does not go through the gateway, and the gateway serves only the sandbox. One policy file and one
  audit file remain, but there are two egress points — two watchers, the same `EgressPolicy`.
- **Authentication per sandbox.** Each sandbox container gets a short-lived proxy token
  (`Proxy-Authorization: Basic ***`) issued by the app when the sandbox starts. An open proxy port on a Docker
  network is an open proxy for every container on it.
- **Phase 1 is host+port filtering (no decryption).** CONNECT is allowed only to declared hosts and ports; the
  gateway cannot see inside TLS. **Phase 2** adds TLS interception *for declared hosts only*, with a
  per-installation CA (BouncyCastle), the CA injected into the sandbox trust store, and the same policy applied to
  method and path.
- **Fail closed.** No policy file → nothing passes. Gateway down → the sandbox has no egress, and the job is
  marked `BLOCKED`, not "failed mysteriously".
- **The SSRF guard is part of the gateway, not the caller:** private ranges, link-local, `169.254.169.254` and
  non-declared ports are refused even if a host resolves to them.

## Consequences

**Good**

- The allowlist, the tokens and the audit stay in one trust domain, written once in one language.
- The audit becomes a single artefact: agent tool calls *and* sandbox egress in one log, one page.
- Policy changes are code-reviewed in this repository, with tests, not a config file next to a third-party binary.
- The MITM phase can reuse the same policy engine and the same audit as phase 1.

**Costs, stated plainly**

- **The app grows a network-facing component.** A proxy is attack surface: it must bind only to the Docker
  networks, require the per-sandbox token, refuse absolute-URI requests to anything not declared, and have a hard
  timeout. This is not optional hardening; it is the price of the design.
- **W5 gets bigger**: 12–15 d becomes ~18–22 d (a Java proxy + a policy engine + per-sandbox auth + the gateway
  container + CA/MITM + tests). W4.4/W4.5 shrink, because the audit page and the allowlist are now shared with W5
  instead of duplicated.
- **One more deployment unit** for anyone running this in production: the gateway container. Only the app's dev
  mode can run it in-process.
- **BouncyCastle** becomes a dependency for the CA work (phase 2). ~5 MB.

**Rejected alternatives**

| Alternative | Why not |
|---|---|
| A Node/mitmproxy sidecar as in the spike | a second policy engine in a second language, drifting from `integrations.json`; tokens would live in two places |
| A proxy on the host + a firewall rule | measured to fail from an internal bridge, and the fix is a hole from Docker to the host |
| Containers with `network=host` | no isolation at all; the boundary is the point |
| A third-party egress gateway (Envoy, squid) | excellent proxies, but then the policy, tokens and audit live outside the product and outside its tests |

## Work breakdown (replaces W5.0–W5.5)

| # | Work | Done when |
|---|---|---|
| **W5.0a — done 2026-12-06** | `core/egress/EgressPolicy`: a normalised exact host + port, default deny, wildcards refused at load, a `hosts` section in `integrations.json`, checked by the broker before the token | `EgressPolicyTest` (13) + `IntegrationBrokerEgressTest` (4). **Method and path stay out of the policy on purpose**: without TLS interception (W5.5) a gateway cannot see them, and the broker already restricts both by declaration — adding them now would be a field nothing enforces. |
| **W5.0b — done 2026-12-06** | the `gateway` module: `ProxyServer` (CONNECT + absolute-form), `ProxyTokens` (a per-sandbox secret, constant time), `SsrfGuard` (resolve once, refuse private/loopback/metadata), `EgressAudit`, `GatewayMain` | `ProxyTest` (9) over real sockets + a live spike in Debian: allowlisted `200` / 8 343 bytes, not listed `403` and never dialled, no token `407`. The broker does **not** go through the gateway ([ADR-0010](ADR-0010-trust-boundary.md)). |
| W5.0c | a gateway container image from the same repo (`--agentic.role=gateway`) | `tools/egress-spike.sh` passes against the **Java** gateway instead of the Node one |
| W5.1 | a sandbox container per job: an internal network, a workspace mount, no socket, CPU/mem/disk/time limits | a job runs, cannot reach anything, and dies at the limit |
| W5.2 | `sandbox.exec` / `sandbox.fs.*` tools, replacing direct `fs.*` when a sandbox is present | tests: commands run inside; `fs.*` cannot write to the host |
| **W5.3 — done 2026-12-06 (as one view, not one file)** | `/network` shows tool calls, integration calls and sandbox egress in one list, newest first, with actor, target, verdict, bytes and the full reason; `GET /api/network` is the same rows as JSON | `NetworkLogTest` (6) + a live screenshot review. **Not merged into one file**: three writers with three formats, one reader that knows all three. Merging the formats is a change to each writer's contract and buys nothing the view does not already give. |
| **W5.4 — done 2026-12-06 (the backend + the button on `/network`)** | `core/egress/EgressGrants` (one host, one sandbox, one window, capped at 240 min, an atomic file) + `PolicySource` in the gateway (merged per decision) + `POST /api/egress/grant` | `EgressGrantsTest` (5), `EgressControllerTest` (3), `ProxyTest` (11): the same gateway process refuses before the grant and tunnels after it, without a restart. A grant is `scope=sandbox`, so an approval never widens a tool's door. The button lives on a denied egress row and is driven in a browser by `tools/network-grant-check.mjs`. |
| W5.5 | TLS interception for declared hosts (a CA, a trust store, method/path policy) | `GET /repos/...` passes inspection; a POST to a non-declared path is refused |

## What does *not* change

- The agent still never holds a credential and never chooses a URL (W4.1–W4.2 stand).
- The sandbox network stays `--internal`; only the gateway has a second interface.
- `tools/egress-spike.sh` remains the acceptance test — retargeted at the Java gateway, it is the cheapest proof
  that the whole shape still works.

## Decision 2026-12-06: production shape is host mode, the container stays optional

W5.0c (the gateway container) and W5.5 (TLS termination) are **deliberately left undone for now**. The reasons are
measured, not preferences:

- **Host mode is measured to work in exactly the environment where this runs**: Debian 13.5 + Docker 26.1.5, a
  host process at `172.19.0.1:3128`, an `--internal` container gets `200`, a direct connection gets `000`. A
  container would add a second deployment unit and duplicate secrets without fixing any measured problem.
- **A container is needed only off this machine** (Docker Desktop, where the "host" is a VM). Then
  `agentic.gateway.mode=container` is an existing plan, not new work.
- **W5.5 (TLS termination) opens only when a build inside the sandbox fetches from the network.** Until then
  pre-baking is both more deterministic and a smaller supply-chain risk, and a host+port allowlist is enough.

**What reopens them:** (a) the gateway must run on Docker Desktop or another machine → W5.0c; (b) the sandbox must
fetch dependencies from the network, or a method/path-level boundary is needed → W5.5. Neither is true now, and
both are one decision away.
