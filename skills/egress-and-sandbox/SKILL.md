---
name: egress-and-sandbox
description: Use when touching network egress, gateway, sandbox, or integrations. Allowlist rules.
tags: [egress, docker, security, gateway]
---

# Egress, gateway, sandbox

## The one rule

A broker rule is not a sandbox permission. `hosts[].for` is `broker`, `sandbox` or `both`; the shipped
`api.github.com` rule is `broker`, so the sandbox sees zero destinations. Adding a sandbox destination is
a policy change, not a config tweak (ADR-0011).

## Allowlist

- Exact host and exact port. Default DENY. A wildcard rule refuses to load.
- Normalise (case, one trailing dot, IPv6 brackets, unicode→punycode) but never "repair" a scheme, a path,
  CR/LF or a lookalike host: refuse it.
- Check the policy **before** reading a token, so the error is `403 egress denied`, not `no token`.
- Method and path are deliberately absent until TLS interception exists; a field nobody enforces is a lie.

## Sandbox

- Default network `none`. No `NET_ADMIN`, no `CAP_NET_RAW`. One container per command, timeout enforced.
- Dependencies are pre-baked. A new one goes through `sandbox.deps.request` → human approval → one line in
  `sandbox/deps.lock` → rebuild. The tool can never reach the third step.
- `tools/sandbox-build.sh` fails if the build changed the lockfile.

## Measurement discipline

A gateway claim is a measurement: direct `000`, via gateway `200`, denied host `000` + `DENY` in the log.
If you cannot show those three lines, the feature is not done.

