# ADR-0012: tools are indexed, not embedded in the prompt

**State:** accepted (2026-12-07) · **Affects:** `Tools`, `AgentService`, `agentic.tools`

## Decision

Not every tool appears in the prompt any more. The prompt carries a small set of **handles**, through which
the rest are found:

```
always:  search.tools · plan.scope · ui.render · report.draft · self.status · self.describe · self.view
rest:    search.tools {query} → hits → a grant for this session → visible on the next turn
```

Measured: **36 tools in the catalog, 7 offered** (`agentic.tools=core`), so the tool schema's share of the
prompt drops to roughly a fifth.

## Why

The offered list is a **security boundary** (ADR-0004, `ToolsCloseAfterRenderTest`), and a boundary the model
reads in full on every turn is also a cost. At forty tools the list was already the largest single block in
the prompt, and most of it was irrelevant to any given request. Adding tools grew the prompt linearly — a
scale that ends.

The search is **lexical and deterministic** (BM25-like: term frequency, weighted by position, name > tags >
description, damped by rarity). No embedding model, no network call: the path that decides what an agent may
do must not depend on a model or on the network. `ToolIndex` is an interface an embedding provider may
implement later — a swap is a new implementation, not a rewrite.

## Boundaries that remain

1. **Search opens nothing.** `search.tools` may only return names already in `specs()` — that is, those the
   configuration permits. There is no sandbox, so `sandbox.exec` is not found and no grant is created.
2. **A grant is per session**, not global: the session dies, the grant dies.
3. **The same gate.** A found tool goes through the same schema and policy checks as before; search does not
   bypass `PolicyGuard`.
4. **The default is `all`.** The progressive mode is opt-in (`agentic.tools=core`) until there is more evidence
   than one measurement.

## What this enables next

The same index serves `search.skills` and `search.memory`, because their shape is identical: `name`, `summary`,
`tags`, `always`. Skills are `.md` files, memory is rows — both fit the same search without growing the prompt.

## Tests

`ToolIndexTest` (6): the right tool is found with a natural question, the name beats the description, an empty
query lists nothing, the result is identical on every run, a plural finds the singular, and every hit says
which words matched. `ToolSearchTest` (5): the catalog is 36 with ≤ 8 offered, search grants and the tool
appears on the next turn, a grant does not exceed the configuration, `agentic.tools=all` changes nothing, and
an empty query is refused.
