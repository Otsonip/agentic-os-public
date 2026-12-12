# Documentation: names, places, languages

One manual, one entry point, and a rule that says where each language lives.

## The rule

**The language lives in the directory, never in the file name.**

```
docs/manual/en/03-features.md      English (the source)
docs/manual/fi/03-features.md      Finnish  (a translation of the same page)
docs/adr/ADR-0009-egress-gateway.md    English (the source)
```

Not `03-features.fin.md`, not `03-features-fi.md`, not `03-features_fi.md`. Three reasons:

- a link written once keeps working when the translation appears;
- `diff docs/manual/en/X.md docs/manual/fi/X.md` pairs the pages without a mapping table;
- the file name stays an identifier, so grep, the register and the anchors do not need a language grammar.

`tools/lang_layout.py` fails on a suffix and on a translation page with no English source, so the rule cannot
drift.

## What sits where

| Path | Tier | Language | Role |
|---|---|---|---|
`docs/manual/en/` | master | English | the manual |
`docs/*.md` (ADR, FEATURES, INVENTORY, ARCHITECTURE, …) | master | English | the engineering record; the Finnish ones are being translated |
`docs/work/` | auxiliary | Finnish | handoffs, night logs, gate runs, plans, reviews — working memory, never exported |
`docs/manual/fi/` | translation | Finnish | page for page, same file names, created when there is a reader |
`docs/architecture/*.html` | master | English | diagrams |
`views/`, `skills/` | master | English | product surface and procedures |
`docs/architecture/*.html` | English | diagrams, self-contained |
`views/` | English | Lua view modules, part of the product |
`README.md` | English | the front door |

Auxiliary documents are the one place where Finnish stays the working language: they are written for one
person at one moment. Everything that outlives the moment is English. `docs/work/README.md` is their index —
a note that is not listed there does not exist as far as the gate is concerned.

## Which language is the source

**English is the master. Finnish is the working language, and Finnish documents are auxiliary only.**

That is not a preference about language, it is a fact about audience: the manual, the README and the export
are read by people who do not read Finnish, and a translation that is written first drifts from the thing it
describes. So the order is always: write in English, translate into Finnish when there is a reader for it.

The exception is the engineering record that was written before this rule existed. It is Finnish, it is
accurate, and translating it is a batch job (`docs/LANGUAGE-AUDIT.md` lists the files). Until a file is
translated it stays out of the public export — the export gate refuses it rather than publishing a mixed
document.

## Naming

| Thing | Pattern | Example |
|---|---|---|
Decision record | `ADR-<nnnn>-<slug>.md` | `ADR-0011-capture-model.md` |
Plan | `PLAN-<topic>.md` inside `docs/work/` | `PLAN-3D.md` |
Working note | `HANDOFF.md`, `NIGHT-<date>.md` | `NIGHT-2026-12-05.md` |
Manual page | `<nn>-<slug>.md` | `03-features.md` |
Manual area | `areas/<area>.md` | `areas/egress.md` |
Feature row | `FR-<nnnn>` in `docs/FEATURES.md` | `FR-0049` |

Numbers are never reused. A slug is lower case, hyphenated, and describes the subject rather than the mood.

## Six kinds of document

Every file under `docs/` is one of six things. The kind decides where it lives, who may edit it, and whether it
can be quoted as truth.

| Kind | Where | Edited | Quotable | Example |
|---|---|---|---|---|
**Manual** | `docs/manual/en/` | when the product changes | yes | `03-features.md` |
**Decision** | `docs/adr/` | never after acceptance; a new ADR supersedes it | yes | `ADR-0011-capture-model.md` |
**Register** | `docs/FEATURES.md` | every row, every time | yes, it is the state | `FR-0049` |
**Reference** | `docs/*.md` (ARCHITECTURE, ENFORCEMENT, OPERATING-MODEL, TRACE, …) | when the code changes | yes | `ENFORCEMENT.md` |
**Plan** | `docs/work/` | while it is live; then it is closed | no — it is an intention | `PLAN-3D.md` |
**Archive** | `docs/archive/` | never | no — it is history | `WORK-QUEUE.md` |

Two generated files are not documents: `INVENTORY.md` and `LANGUAGE-AUDIT.md` are written by a tool and
regenerated, never hand-edited.

## What happens to old plans and work lists

The repository has 16 plans and a work queue written before the register existed. They are not wrong; they are
**dated**. The rule:

1. **A plan that produced shipped work is closed.** Its content moves into the ADR (the decision), the manual
   (the behaviour) or `FEATURES.md` (the state). The plan itself goes to `docs/archive/` with one line saying
   why it was closed.
2. **A plan that is still live stays in `docs/work/`** and is rewritten in English when it is next acted on.
   A plan is not translated for its own sake: a plan that no one is executing costs nothing to leave in
   Finnish, and translating it would suggest it is current.
3. **A work list is never kept twice.** `WORK-QUEUE.md` was a second register, ordered differently, and the
   two drifted. It is archived. `FEATURES.md` is the only place a feature's state lives; `INVENTORY.md` is
   generated from the code, so "what exists" and "what is claimed" can be compared instead of trusted.
4. **Nothing is deleted.** `git` keeps the history, and `docs/archive/` keeps the readable copy. Deleting a
   plan loses the reason a thing was done, which is the only part that does not come back from the code.

## The target shape

```
docs/
  DOCUMENTATION.md        this file: kinds, names, languages
  PUBLIC-EXPORT.md        what leaves the building, and how
  FEATURES.md             register: one row per feature, state, test, manual anchor
  INVENTORY.md            generated: what the code contains
  ARCHITECTURE.md         invariants and module boundaries
  ENFORCEMENT.md          what a machine checks, what a person checks
  OPERATING-MODEL.md      who decides what
  adr/                    one decision per file, superseded rather than edited
  manual/en/              the manual: what it is, by area, with evidence
  architecture/           diagrams, self-contained HTML
  work/                   live plans and working notes (Finnish allowed)
  archive/                closed notes (read-only)
```

What is missing from this shape is the thing to build next, not a document to write: the manual's per-feature
screenshots (FR-0042) and the anchor backfill (FR-0043 v3), so that a row in `FEATURES.md` is one click from
the page that shows it working.
