# ADR-0013: the sandbox is a transparent playground, and the gateway is its only way out

**State:** accepted (2026-12-07) · **Completes:** ADR-0009 (the gateway), ADR-0011 (the capture model)
**Affects:** `core/sandbox`, `gateway`, `docker/Dockerfile.sandbox`, `tools/egress-*`

## Decision

The Docker container is a **completely free playground**: you may build a Java application in it, run Python,
install packages during a build and break things freely. The container is isolated, and **the only way out is
our own Java gateway**, an improved MITM proxy: it sees and records everything that leaves the container.

Two things make this different from "a proxy whose address you tell the application":

1. **Transparency.** Inside the container there are no `HTTP_PROXY` variables and no proxy settings. A program
   opens a socket and makes a request as if there were a network. It knows nothing about the gateway and does
   not need to: `maven`, `pip`, `git`, `curl` and its own Java code all work without configuration.
2. **All traffic is readable.** Because traffic is routed to the gateway instead of being negotiated with it,
   the gateway can terminate TLS (its own CA in the container's trust store) and log the method, path, status
   and bytes — not just the host and port.

Allowed calls are forwarded and the response is returned to the container as it is; the container sees a normal
HTTP response. Denied ones break before they leave, and leave an audit row.

## How it is done

```
container (netns)
  ├─ default route → the gateway (no host default route)
  ├─ iptables OUTPUT: tcp:80,443 -> REDIRECT 3128   (transparent, no proxy setting)
  ├─ /etc/ssl/certs/agentic-ca.pem installed        (TLS can be terminated)
  └─ DNS → the gateway relay (names resolved before the connection)

gateway (outside the container)
  ├─ SNI/host + ALPN → a decision from the allowlist (host+port, for=sandbox|both)
  ├─ TLS termination with our own CA → sees the method and the path
  ├─ an upstream connection to real TLS, the response back
  └─ audit: ts, sandbox, host, method, path, status, bytes, ms, verdict
```

The container has **no** `NET_ADMIN` and no `CAP_NET_RAW`: routing and the redirect are set up outside it at
start-up, so the rules cannot be changed from inside.

## Boundaries that remain

- **UDP and raw TCP without a host** (a custom protocol, say) → never. Only HTTP/HTTPS, which the gateway can
  read. DNS is the only UDP exception, and it too goes through the relay.
- **Certificate pinning** breaks the connection. That is an accepted and **visible** consequence: the audit row
  reports the failed handshake, and the system does not try to route around it.
- **No direct route**: if the gateway dies, nothing leaves the container at all. That is a feature.
- **The payload is not logged** by default: the method, path, status and bytes are enough for efficiency and
  security questions. Content is touched only when separately decided (debugging a failure, for instance).

## Why so

The rejected alternative was "tell the application the proxy address". It works for `curl` and badly for
everything else: Maven, pip and many runtime libraries honour the settings differently, and every exception is
a new hole. A transparent redirect makes the real route the only route instead of a courtesy the program is
asked to grant.

The second rejected alternative was "allow only what the image needs at build time". That would stop the agent
from doing anything new — and doing something new is the sandbox's purpose. So the boundary is the **gateway's
allowlist**, not an inability.

## Current state and the work

Today: the gateway is an **explicit** CONNECT/HTTP proxy, the allowlist is host+port, and TLS is not terminated
(W5.5 moved out). This ADR binds the goal and splits the work into rows:

| Step | What | FR |
|---|---|---|
| 1 | transparent routing + the redirect in the container | FR-0049 |
| 2 | our own CA + trust store + TLS termination | FR-0050 (W5.5) |
| 3 | method/path/status in the audit + `/ops/efficiency` | FR-0040 |
| 4 | making certificate pinning and failed handshakes visible | FR-0050 |

Once step 2 is done, ADR-0011's "T2: a tunnel without termination" disappears entirely: everything is T1, that
is, readable. That is the outcome of this decision.
