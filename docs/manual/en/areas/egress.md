---
area: egress
owns: [app/src/main/java/fi/otsonip/agentic/app/integration/, app/src/main/resources/templates/network, core/src/main/java/fi/otsonip/agentic/core/egress/, gateway/]
---

# egress

## 4.15 Integrations: the token stays in the harness

The agent can read from and write to an external service without ever holding its credentials, and
without being able to choose a URL.

- **The registry is data.** `integrations.json` declares each provider (host, token environment
  variable) and each action (method, path template, the parameter names that may be substituted, and
  the response fields that may come back). `data/integrations.json` can add or override actions
  without a rebuild.
- **The model chooses a name, not a destination.** `int.read {provider, action, params}` — the URL is
  assembled by the broker from the declaration. An undeclared parameter is refused, and the assembled
  URL must still start with the declared host (defence in depth, because data can be edited badly).
- **The token never leaves.** It is attached to the outbound request only: not to the tool result, not
  to the audit line, not to an error message.
- **The destination is on an allowlist, checked before the token.** The `hosts` array in
  `integrations.json` names every host and port the deployment may reach; a declared provider pointing
  at a host nobody allowed is refused with 403 *before* the token is read. Wildcards are refused when
  the policy loads, and lookalikes (`api.github.com.evil.com`, a scheme in the host field, a wrong
  port) are denied rather than repaired.
- **Only declared fields come back.** An integration response can contain other people's names and the
  whole shape of an account; the model receives the fields the action promised.
- **Every call is recorded** in `data/integrations-audit.log`: provider, action, status, size, duration
  — no body, no token.
- **Read is conversation, write is a decision.** `int.read` (GET only) is offered on talk turns too;
  `int.write` (POST/PATCH only) is not, and the tool layer refuses a read/write mismatch before the
  broker is even asked.

Declared today: `github.repo.get`, `github.issues.list`, `github.issue.create`.

- **Proof:** `EgressPolicyTest` (13) and `IntegrationBrokerEgressTest` (4) — the allowlist itself:
  a suffix lookalike is not the host, the port is part of the destination, a scheme or path in the host
  field is refused, CR/LF is refused, a wildcard rule will not load, and a refused call never reaches
  the transport (the fake records zero sends). Plus `IntegrationBrokerTest` (8) and `IntegrationToolTest` (6): an allowed action becomes one
  exact URL; undeclared fields are dropped; an unknown action never reaches the network; an extra
  parameter is refused rather than ignored; a missing token says which variable to set; the audit line
  has no secret; a 422 is reported with its code; and the read tool cannot write. Live: the agent
  called `int.read`, invented an action name, and was told the three that exist.

## 4.19 One list: what left the machine

Three components write an audit line when they act — the tool loop, the integration broker and the
gateway — and `/network` shows them as one list, newest first, with the actor, the target, the verdict,
the size and **the reason**. A denied row is tinted; a reason is never truncated (it wraps).

- **The enforcer writes the line, not the caller.** A model that could write its own audit could lie
  about it; the writer sits inside the component that made the decision.
- **Three files, one view** — `data/audit.log` (tools, JSON), `data/integrations-audit.log` (broker),
  `data/egress-audit.log` (gateway, `kind=egress`). The reader is the only place that knows all three
  shapes; a line it cannot parse costs one row, never the page.
- **`GET /api/network?limit=` returns the same rows as JSON**, so a report or a script can read the
  same truth the page shows.
- **Read-only.** There is no write path from the browser to an audit file; an audit surface that can be
  edited is not an audit.

Measured on the running app: the page rendered 12 rows across three kinds with a denied egress row
(`github.com:443`, reason "not on the allowlist (example.com:443)") and a denied tool row
(`ui.render`, "alue ei ole agentin"), and the screenshot was reviewed column by column.

- **Proof:** `NetworkLogTest` (6) — three shapes in one list and in time order, a denial keeps its
  reason, a tool `DENY` is a denial, a garbage line costs one row, missing files are an empty list, and
  the limit keeps the newest.

## 4.33 A declaration is documentation, not permission

`integrations.json` may declare a write action and still not offer it. The rule in code: **GET and HEAD are
on by default; anything else needs `"enabled": true`**. The shipped `issue.create` therefore stays in the
file as documentation of the API shape, and out of the catalog until a separate decision turns it on.

- **Why in code and not only in the file**: a JSON key can be lost in a merge, and the default would then
  silently flip to "writes allowed". The default lives where it cannot be forgotten.
- **Proof:** `IntegrationBrokerTest#theRegistryIsReadableAsACatalogForTheModel` fails if a POST appears in
  the catalog without `enabled: true`.
