---
area: tools
owns: [app/src/main/java/fi/otsonip/agentic/app/agent/Tools.java, core/src/main/java/fi/otsonip/agentic/core/tool/, core/src/main/java/fi/otsonip/agentic/core/skill/, skills/]
---

# tools

## 4.27 The tool list is a handle, not an inventory

Every tool used to be inlined into the prompt. At forty it was the largest single block and most of it
was irrelevant to any given request, so the catalog now grows while the prompt does not:

```
always:  search.tools · plan.scope · ui.render · report.draft · self.status · self.describe · self.view
rest:    search.tools {query} → matching names → a grant for this session → offered next turn
```

Measured at boot: **37 tools in the catalog (9 252 chars, ~2 313 tokens), 7 offered (2 013 chars, ~503
tokens)** with `agentic.tools=core` — 78 % of the tool schema leaves the prompt.

- **Retrieval is lexical and deterministic** (BM25-shaped: term frequency weighted by where it appears,
  damped by rarity). No embedding model and no network call: the path that decides what the agent may do
  must not depend on either. `ToolIndex` is the interface an embedding provider would implement later.
- **A search cannot reach past the configuration**: it only names tools already in `specs()`, so with no
  sandbox configured `sandbox.exec` is never found and never granted.
- **A grant is per session**, and the tool still passes the same schema and policy gates.
- **Default is `all`** — progressive disclosure is opt-in until there is more evidence than one
  measurement.

- **Proof:** `ToolIndexTest` (6) and `ToolSearchTest` (5); boot log line `tools: 36 in the catalog, 7
  offered by default`.

## 4.30 The repository's own procedures, on disk and off the prompt

`skills/<name>/SKILL.md` holds a procedure: YAML frontmatter (`name`, `description`, `tags`) and a markdown
body. `search.skills {query}` searches the descriptions; `skill.load {name}` returns one body, capped at
8 000 characters.

- **Same rule as the tool catalog, for the same reason:** the folder may grow to hundreds of skills and the
  prompt does not grow at all, because only a description is indexed.
- **Written for a reader, not a parser:** frontmatter is read line by line, an unknown key is ignored, and a
  broken file is skipped rather than emptying the library.
- **The four shipped skills** are this repository's own operating knowledge: the test/commit gate, the
  egress and sandbox rules, the surface/validator rules, and the document register rules.

- **Proof:** `SkillLibraryTest` (6) — frontmatter and body are read, a question finds the procedure by name
  and words, search returns descriptions rather than bodies, an empty query returns nothing, a broken file
  is skipped, and an unknown name is empty rather than an error.
