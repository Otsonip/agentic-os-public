# SELF-DEVELOPMENT — the threshold after which the system develops itself

**Date:** 2026-12-05 · **State:** a strategic frame, not a promise
**Related:** [`OPERATING-MODEL.md`](OPERATING-MODEL.md) · [`ENFORCEMENT.md`](ENFORCEMENT.md) ·
[`FEATURES.md`](FEATURES.md) · [`ARCHITECTURE.md`](ARCHITECTURE.md)

---

## 1. The claim — and its correction

The claim: *"if a system can develop itself, create features and fix gaps, its capabilities are unlimited."*

The first half is right and it is the whole product's goal. The second half is wrong, and the correction matters
because the wrong wording leads to the wrong design:

> **Capability is not unlimited. It compounds.** Growth is set by **verification capacity** — how many claims the
> system can prove itself, and how fast a person can decide. A boundless generator that cannot be verified only
> produces wrong faster.

So the subject of this document is not "how the AI writes more code" but **how the system becomes its own
customer: its outputs acceptable as its own inputs, and its own checkers acceptable as its own gates.**

## 2. What makes an artefact a usable input

"Machine-readable" does not mean Markdown. It means four properties, and in this repository they exist for
documents — but not for code:

| Property | What it means | Now |
|---|---|---|
| **A durable id** | `T1`, `FR-0007`, `R-09`, `ADR-0005`, `UC-05` — not "that thing" | ✔ documents |
| **A schema** | fields and their allowed values; an unknown state is an error | ✔ FEATURES, TRACE, rules |
| **State** | the lifecycle, machine-readable, not as prose | ✔ FEATURES |
| **A verifier** | every claim points at a test or a checker | ✔ `R-01…R-23` |

Code is missing the equivalent: no module manifest, no "what this can do" description, no `T-id ↔ test method`
link. That is exactly why SD2 (below) is not yet possible.

## 3. The ladder

| Level | What the system does itself | Precondition | Guard |
|---|---|---|---|
| **SD0** | fixes its own documents and rules; notices violations | a checker + a hook | `docs_check.py` |
| **SD1** | fixes a bug: repro test → fix → green → gate | a bug format (repro + expected) | a test that fails without the fix |
| **SD2** | implements a feature from a finished spec into the sandbox and into production | a capability manifest, `T↔test`, a sandbox driver, a flag | the gate in a different session |
| **SD3** | **proposes** features and fixes from evidence | telemetry: rejected validations, failed calls, gaps | a proposal without reproducible evidence is rejected |
| **SD4** | changes its own **process** (the rules) | the rule protocol + two keys | rule + verifier in the same change |
| **SD5** | changes its own **verifiers** | the threshold | a new verifier watches the old one + a person |

**SD5 is the real threshold**, not SD2. Implementing a feature is work; changing your own gates is power. That is
why SD5's rule is absolute:

> A verifier may not be removed or loosened without (a) a rule change through the protocol, (b) a new verifier that
> watches the old behaviour, and (c) a person's approval. Otherwise the system can learn to pass its own tests —
> and that is the only way this system could lie convincingly.

## 4. Four preconditions

| # | Precondition | Why | State |
|---|---|---|---|
| **P1** | Machine-readable artefacts (id, schema, state, verifier) | otherwise the input is prose and every turn starts with interpretation | documents ✔, code ✗ |
| **P2** | A reproducible failure | a bug without a repro test is an opinion | partial |
| **P3** | A repository an agent can run | deterministic commands, no hidden state, a sandbox, flags | partial (no CI) |
| **P4** | Self-verification that cannot be gamed | otherwise speed grows and quality does not | partial (rules ✔, mutation ✗) |

## 5. Five guards (because Goodhart)

When a measure becomes a target it becomes a bad measure. These are cheap and they keep the system honest:

1. **A new claim needs a person.** The system may propose, never declare what the product promises.
2. **A test is not deleted without an ADR.** Rule coverage (the `R` rows that have a verifier) may not fall.
3. **The gate in a different session.** The same actor does not grade its own work — not because it could not, but
   because its own work always looks consistent.
4. **Boundary cases every cycle.** C-01…C-03 measure what the system **cannot** do. If they start passing too
   easily, they have been made too easy.
5. **Telemetry is not evidence.** "Users want this" is a proposal; a reproducible observation is evidence. An SD3
   proposal must carry the observation that produced it.

## 6. Metrics

| Metric | What it tells you | Target |
|---|---|---|
| the SD level | where on the ladder we are | rises, never jumps |
| cycle time (idea → shipped) | whether the loop exists | falls |
| autonomy: commits where a person did not edit the code | whether development has moved | rises |
| regression rate (bugs within 7 days) | whether speed costs quality | does not rise |
| proposal rejection rate (SD3) | whether proposals carry evidence | 30–60 % |
| rule coverage: `R` rows with an L1/L2 verifier | how much of the process is machine | > 70 % |
| **the person's decision time** | whether the person is still the bottleneck | < 2 min |

The last row is the most important: if self-development increases a person's work, it is not progress but moved
work.

## 7. What is next (towards SD2)

| # | Work | Estimate | Opens |
|---|---|---|---|
| 1 | `T1…Tn` ↔ the test method, traceability | 1–2 d | P1, SD1–SD2 |
| 2 | A capability manifest + `self.status` (what I can do, what is broken) | 1 d | SD2, SD3 |
| 3 | A bug format + a mandatory repro test | 0.5 d | SD1 |
| 4 | A sandbox driver (`sandbox/` + `manifest.md` + a 14-day expiry) | 1–2 d | SD2 |
| 5 | Telemetry as the basis for proposals (rejected validations, failed calls) | 1 d | SD3 |

**The first experiment (S-01).** Once the preconditions are met, the experiment runs so that Hermes **writes not a
single file**: it uses agentic·os through a browser like a person and tries to get the system itself to take H5
from spec to gate. Success is measured by no file having been edited by a person or by an external agent
(`USE-CASES.md` S-01 T4), and by the gate running in a different session (T6).

About 5–6 days in total, after which SD2 is possible: the system can take one finished spec and take it from the
sandbox to the gate without a person writing code.

## 8. Non-goals

- Not rewriting itself without a supervisor (SD5 without two keys).
- Not deleting or loosening its own tests in the name of "efficiency".
- Not new claims without a person — not even good ones.
- Not "unlimited capability": that is sales talk which prevents noticing that the bottleneck moved to
  verification.
