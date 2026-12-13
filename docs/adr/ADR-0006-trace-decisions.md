# ADR-0006: three decisions for the trace layer

**State:** accepted 2026-12-05 (D1 a link in the document · D3 the first topic is the turn · D4 the TLA+ block)
**Date:** 2026-12-05
**Context:** `work/PLAN-TRACE.md` defines the five-layer compiler and notes that three questions are architecture
decisions rather than work order (§12 D1, D3, D4). This ADR settles them so T0 can start without the decisions
being made mid-coding.

## The decisions

### D1 — the link is written into the document, not into a central map

| Option | Cost | Risk |
|---|---|---|
| **(a) in the document**: a Gherkin tag, a TLA+ comment, a YAML field, a JSON field | 0 (existing formats are used) | a duplicate link in two places |
| (b) a central `links.yaml` | 0.5 d | **it drifts**: the map and the documents diverge, and neither is the truth |

**Decision: (a).** A central map is tempting because it is one place — and that is exactly why it is wrong: a
document that does not itself say where it belongs is not a trace source but an entry in a map. A link is part of
a document, like its title.

### D3 — the first topic is the product's own turn

| Option | Why / why not |
|---|---|
| **(a) the product's turn** ("how did this screen come to be") | all the data is already in `/api/state.traces`; all five layers exist except `topology.yaml` |
| (b) coordination | TLA+ carries it best, but the Process layer is entirely missing |
| (c) production | the most convincing to an audience, but the TLA+ layer is a gap rather than a demonstration |

**Decision: (a), then (b), then (c).** The cheapest proof first (`DEVELOPMENT.md` §2). Coordination follows because
it is the only topic where a "violated" state is genuinely demonstrable.

### D4 — the TLA+ reading is a comment block, not a parser

**Decision:** the compiler reads only `\* @trace …` blocks. The *validity* of an invariant is not validated from
the document; it is proven by TLC, and without a recent run the status is `assumed`.

- A parser costs weeks and adds no truth: understanding the TLA+ language does not tell you whether the invariant
  holds.
- The inspector shows "source: line 44", not "the invariant holds". That difference is the core of the whole
  trust claim.

## Consequences

- T0 can start: `docs/process/*.yaml`, tags in `coordination.feature`, `\* @trace` blocks in `Coordinator.tla`,
  `docs/architecture/topology.yaml`.
- `topology.yaml` is hand-maintained and marked `assumed`; generating it from Spring is rejected for now
  (`work/PLAN-TRACE.md` D5).
- Gaps show in the Health lens; a broken link fails the build.
- If maintaining the TLA+ blocks proves a burden, the right answer is to remove the block (a gap), not to write a
  parser.

## Tests

`TraceLinkTest` (links both ways), `TraceSourceTest` (a `path:line` exists within ±5 lines), `TraceCompilerTest`
(gap vs error, determinism).

## Rejected

- A central link map (drift).
- A TLA+ parser (cost without benefit).
- Coordination first (the missing layer turns the demo into an explanation).
