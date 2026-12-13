# ADR-0011 — The capture model: close first, then open only what can be watched

**State:** accepted · **Date:** 2026-12-06 · **Completes:** ADR-0009, ADR-0010

## Context

The sandbox network was `--network=none` and the gateway existed, but two things were sentences rather than
rules:

1. "Deny everything, open only what can be watched" was neither written down nor tested.
2. The `hosts` list in `integrations.json` was **shared** by the broker and the gateway, so the sandbox would
   have been given `api.github.com` without a single decision the moment it was connected to the gateway.

## Decision

### 1. The zero state is closed, and it is tested

The sandbox's default network is `none`; the container has neither `NET_ADMIN` nor `CAP_NET_RAW`, so it cannot
add routes of its own. The gateway has its own allowlist that **starts empty**. The first permitted destination
is a line a person wrote or an approved request — never a default.

### 2. A destination is opened only if its path can be watched

| Level | Path | What is seen | Allowed |
|---|---|---|---|
| **T1** | HTTP/1.1 through the gateway (or with TLS terminated) | host, method, path, status, bytes | yes, permanently on the allowlist |
| **T2** | A TLS tunnel without termination (CONNECT) | host, port, bytes | a named host only, with a **timed approval** (W5.4) |
| **T3** | Raw TCP/UDP, no SNI and no `Host` | nothing | **never**; no route |

The rule is testable: `EgressPolicy` denies everything not declared, and `ProxyTest` proves that a denied
destination never opens a socket at all.

### 3. The `for` field separates two watchers in one file

A `hosts` row carries `"for": "broker" | "sandbox" | "both"` (the default is `both` for programmatic rules, but
**in the shipped file github is `broker`**). The broker sees `broker` + `both`, the gateway sees `sandbox` +
`both`. The sandbox's view of the shipped file is therefore **empty** — and that is a test
(`theShippedFileGivesTheSandboxNothing`), not a comment.

### 4. DNS and UDP

- **DNS is directed to the gateway** (`--dns`): `DnsRelay` decides the name *before* forwarding — a name that
  is not allowed gets a local `NXDOMAIN`, so the name does not leak to the upstream resolver. Implemented
  2026-12-06 (`DnsRelayTest` 4 + a live UDP probe). **Open:** UDP is otherwise blocked by iptables only in
  transparent mode; today `--network=none` makes sure a QUIC attempt never leaves.

## Consequences

- Opening the sandbox is always a separate act: a `"for": "sandbox"` row or an approved request. Neither
  happens by accident.
- The broker's integrations work as before; nothing existing changes, because github was marked `broker`.
- W5.4 (a timed approval) is now the only way to open a T2 destination at run time.
- W5.5 (TLS termination) turns T2 destinations into T1 ones; it is an improvement in visibility, not a
  precondition for allowing them.

## What this does not settle

- Content capture: logging bodies is a privacy decision, and the default is a hash plus a size.
- Transparent mode (iptables) and DNS relay are still to be done; this ADR locks the principle and the fact
  that opening is always explicit.
