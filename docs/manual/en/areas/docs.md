---
area: docs
owns: [docs/, README.md, LICENSE, THIRD-PARTY-LICENSES.md, docs/manual/, brand/]
---

# docs

## 4.20 Names are a decision too

A sandbox that ignores the proxy still resolves names, and a client that tunnels data in DNS labels
looks like ordinary traffic. The gateway therefore runs a **DNS relay**: a name is decided *before* it is
forwarded, and a name no rule allows is answered with `NXDOMAIN` locally — nothing is leaked to a
resolver we do not control.

- **The same policy, one more port.** A name may be resolved if the allowlist declares it for 443 or 80.
  No separate DNS allowlist, no second place to drift.
- **Only the header and the question are parsed**; answers pass through untouched. That is enough to
  decide and to log, and it means a resolver feature (EDNS, DNSSEC records) cannot break the relay.
- **Every resolution is an audit line** with `kind=dns`, the name, the verdict and the reason — so
  `/network` answers "which names did this sandbox even ask about", which is a question the connections
  alone cannot answer.

Measured with a raw UDP query against the running relay (`example.com` allowlisted, `github.com` not):

```
example.com  -> rcode 0, 2 answers, 61 bytes   audit: kind=dns verdict=allow "resolved"
github.com   -> rcode 3 (NXDOMAIN), 28 bytes   audit: kind=dns verdict=deny  "not on the allowlist"
```

- **Proof:** `DnsRelayTest` (4) — an allowlisted name is forwarded and answered with its id preserved, a
  disallowed name gets NXDOMAIN **and the upstream resolver is never asked**, a malformed packet is
  `FORMERR` rather than a crash, and the question parser refuses a response.
- **Port note:** the relay listens on 53 inside the sandbox network; on a Windows host 5353 is taken by
  mDNS, which is why the local probe used 5533. Set `--gateway.dns=<bind>:<port>` accordingly.

## 4.31 The register was written after the system, so the system is measured

`tools/inventory.py` reads what cannot forget: routes, tool specs, components, config keys, Gherkin
scenarios and test classes. It answers three questions a register alone cannot:

1. **capabilities with no FR row** — routes, tools and scenarios nothing names (140 of 159 on the first run),
2. **FR rows with no test** — the register is optimistic (16 of 37),
3. **tests that name no FR** — behaviour that exists and is unregistered.

Output: `docs/INVENTORY.md` (human) and `data/inventory.json` (the view). The premium presentation is
`views/inventory.lua` — a Lua module that reads that JSON through `ctx.state`, builds a surface and goes
through the same `UiValidator` and `UiRenderer` as any other view. Nothing is drawn from a literal: the
first run reported 37 FR rows, 86 routes, 45 tools, 56 components, 28 scenarios and 136 test classes.

- **Proof:** `InventoryLuaViewTest` — the module builds, the validator accepts it, the HTML renders and
  contains the hero, the gap alert and the gap list; the file `app/target/manual/inventory.html` is the
  same artefact that was screenshotted.

## 4.32 The diagrams

Three flows are drawn rather than described, because the order of the gates is the safety argument and
prose hides it:

- `docs/architecture/flows.html` — integrations → broker → egress, sandbox → gateway, dependency approval,
  and the seven gates in order.
- `docs/architecture/flows-ui-and-requests.html` — the two doors of generative UI, request → feature →
  manual, and the analysis loop with what is dashed.

Each is a source file rendered to PNG, so the picture and the text cannot drift apart: the HTML is the
document, the PNG is its body.
