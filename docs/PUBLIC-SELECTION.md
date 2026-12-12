# What the public mirror shows

The public repository is not a backup and not a mirror of the tree. It is the **shortest honest answer to
"what is this?"** — chosen by a person, from English masters, and small enough that someone can read it in an
afternoon and know whether the thing is real.

## The criterion

A document earns its place when it does at least one of these, and nothing weaker:

| Test | Why it is in |
|---|---|
shows the shape of the system | a diagram or an architecture page answers "what is it" in one screen |
shows a decision and its reason | an ADR proves the design was chosen, not accumulated |
shows the product working | manual pages with screenshots are evidence, not claims |
shows the discipline | the register, the inventory and the audit coverage prove claims are checked |
shows the boundaries | what the system refuses to do is more convincing than what it does |

Anything that only records **how the work went** — handoffs, night logs, dated plans, reviews, work queues —
is out by definition. That material is real, and it stays in the private repository under `docs/work/` and
`docs/archive/`, because it is written for one person at one moment and is not a claim about the product.

## The set

| Tier | Files | What it proves |
|---|---|---|
**Front door** | `README.md`, `LICENSE`, `THIRD-PARTY-LICENSES.md` | what it is, what you may do with it, what it is built from |
**Manual** | `docs/manual/en/` — 8 pages + 10 area pages + assets | the only place where behaviour is described with evidence |
**Diagrams** | `docs/architecture/flows.html`, `flows-ui-and-requests.html` | integrations → broker → egress, and generative UI end to end |
**Decisions** | `docs/adr/ADR-0002`, `0004`, `0009`, `0011`, `0012`, `0013`, `0014` | dual projection, generative UI, egress gateway, capture model, tool retrieval, transparent egress, design graph |
**Shape** | `docs/ARCHITECTURE.md`, `docs/OPERATING-MODEL.md`, `docs/ENFORCEMENT.md` | invariants, who decides what, what a machine checks |
**Proof** | `docs/FEATURES.md`, `docs/INVENTORY.md`, `docs/AUDIT-COVERAGE.md`, `docs/USE-CASES.md` | a register with tests, a generated inventory, what the logs can answer, acceptance cases |
**Craft** | `docs/DOCUMENTATION.md`, `docs/PUBLIC-EXPORT.md`, `docs/BRAND.md` | how the documentation and the export are governed |

## What is left out, and why

| Left out | Reason |
|---|---|
`docs/work/`, `docs/archive/` | working memory; Finnish by design; not a claim about the product |
`docs/GITHUB.md`, `docs/RELEASE.md`, `docs/LICENCES-AUDIT.md` | internal operations: how this repository is run |
`docs/LANGUAGE-AUDIT.md`, `docs/INVENTORY.md`? | generated; `INVENTORY.md` is included because it is proof, `LANGUAGE-AUDIT.md` is not because it is housekeeping |
`brand/`, `data/`, `.env`, `tmp/` | assets, runtime state, secrets |
source code | until the language gate passes: Finnish comments in public Java read as a dump |

## Consequence

The selection is the translation priority list, in order: the manual first, then the four documents that state
the shape, then the seven ADRs. `tools/publish-public.sh --prepare` prints exactly which of them the language
gate still refuses, so the work queue and the export cannot drift apart.
