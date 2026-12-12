# agentic·os — documentation and manual

This folder is the English documentation set for **agentic·os**, the agent platform built by
Otsonip. It has two jobs: explain the system (what it is, how it is put together, why it is built
this way) and show how to use it (a manual whose screenshots are taken from the running program, not
from a mockup).

## What is in here

| File | Read it when you want to know |
|---|---|
| [`01-what-it-is.md`](01-what-it-is.md) | What the product is for, who it is for, and what it deliberately does not do |
| [`02-architecture.md`](02-architecture.md) | The three layers, the modules, the data that survives a restart, and the invariants the code keeps |
| [`03-features.md`](03-features.md) | Every capability, by area, with where it lives and how it is proven |
| [`04-quality.md`](04-quality.md) | How correctness is argued here: tests, gates, evidence rules, and the limits that are still open |
| [`05-comparison.md`](05-comparison.md) | agentic·os against a classic OS (Windows/Linux) and against today's agent products (Hermes, Claude, OpenAI) |
| [`06-operations.md`](06-operations.md) | Running it, configuring it, the data directory, jobs, autonomy policy, backup, troubleshooting |
| [`07-manual.md`](07-manual.md) | The hands-on manual: use cases in the order a person meets them, with screenshots from the live UI — including asking the system what it is |
| [`08-stack.md`](08-stack.md) | The stack: languages and technologies with versions, the module map, and the five trace layers (process, Gherkin, TLA+, DAG, architecture) — plus the commands that recount every number |

## Reading paths

- **A colleague who has never seen it:** 01 → 07, then 03 for depth.
- **An engineer who will change it:** 02 → 08 → 04 → 06, then the code.
- **Someone deciding whether to use it:** 01 → 05 → 04.

## What these documents are, and are not

Everything here is checked against the repository as it stands: file paths, test names, module
names and numbers are real. Where a claim has not been proven yet, it says so in the same paragraph
rather than in a footnote — the project's rule is that an unproven claim is a lie with better
grammar, so the docs follow the same rule as the code.

Screenshots in [`07-manual.md`](07-manual.md) were captured from a running instance on
2026-12-06 (see `assets/`), not drawn. Where the UI needs a model that answers well, the capture
used the deterministic stub, and the manual says which.
