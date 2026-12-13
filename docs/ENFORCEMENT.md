# ENFORCEMENT — how the process is forced

**Date:** 2026-12-05 · **State:** in force · **Contract:** v3
**Related:** [`DEVELOPMENT.md`](DEVELOPMENT.md) §5 (the gate) · [`FEATURES.md`](FEATURES.md) (lifecycle) ·
[`ARCHITECTURE.md`](ARCHITECTURE.md) (invariants)

A process that is not enforced is a suggestion. This document says **which rules a machine checks, which are
visible, and which stay with a person** — and why exactly so.

---

## 1. Why this document exists

When the documentation contract was written, a mechanical checker (`tools/docs_check.py`) was written with it
and run against its own documentation. The first run found **10 errors in seven files that had just been
written**:

| Finding | What it revealed |
|---|---|
| 7 documents with no `**Date:**` field | the contract existed, but was not followed |
| the same `FR-id` twice | a template example collided with a real row — a silent cross-reference |
| a Cyrillic homoglyph in an old document | the eye cannot see the difference; a machine can |

None of these would have failed a test or blocked anything. That is exactly why a rule needs a checker:
**otherwise it is only text that gets referred to.**

## 2. The ladder of enforcement

Every rule is asked three times:

| Level | Question | Means | Example in this repository |
|---|---|---|---|
| **L1 — impossible** | can breaking it be made impossible? | schema, type, validator, capability filtering | the model cannot write HTML (`A1`), a number without a binding (`A2`), a tool outside the agent's area |
| **L2 — visible** | can breaking it be detected by a machine? | a test, `docs_check.py`, a hook, the build | determinism (`A5`), one IR (`A6`), version ≠ revision (`A7`), the document contract |
| **L3 — written down** | does it stay a person's judgement? | a checklist, the gate, an ADR | whether a claim is true, priority, taste, "is this still the same product" |

**Rule:** if a rule can be L1, it becomes L1. If not, it is L2. L3 is the last option, never the first. The
quality of the process is measured by how much sits at L1 — not by how much has been written down.

## 2.1 Tested against whom

A rule that has never been tested against an adversary is a claim about intent. `ADVERSARIES.md` names five
behaviours — oracle, noise, confabulator, deceiver, poisoned channel — crossed with five authorities, and gives
each cell the mechanism that must hold and the number a failure moves. Every rule in §3 names its class.

---

## 3. The rule registry — the process is data

Every rule has an id, a level and a **verifier**: a file path and a symbol, written as `path::symbol`.
`docs_check.py` checks that every verifier exists and that the symbol is found in the file. A rule and its
enforcement therefore cannot drift apart unnoticed — that is the most important structure in this document.

| ID | Rule | Level | Verifier | When it fails |
|---|---|---|---|---|
| R-01 | The model produces no markup: only registry types, never HTML | L1 | `core/src/main/java/fi/otsonip/agentic/core/registry/UiValidator.java::validate` | an unknown type renders |
| R-02 | Numbers come only from `$` bindings | L1 | `app/src/main/java/fi/otsonip/agentic/app/render/Bindings.java::builder` | a literal number in a view |
| R-03 | A validation error returns to the model, not the user | L1 | `core/src/main/java/fi/otsonip/agentic/core/registry/UiValidator.java::validate` | a half-rendered view |
| R-04 | Determinism: same input + seed = same result | L2 | `core/src/test/java/fi/otsonip/agentic/core/scene/SceneProjectionTest.java` | a different result for the same input |
| R-05 | Version ≠ revision (an event does not create a version) | L2 | `core/src/test/java/fi/otsonip/agentic/core/version/UiVersionManagerTest.java` | a slider bumps the version |
| R-06 | One IR: Lua produces the same `Surface` and the same validator | L2 | `core/src/test/java/fi/otsonip/agentic/core/gen/lua/LuaSurfaceProducerTest.java` | a second UI tree |
| R-07 | i18n parity across both bundles | L2 | `app/src/test/java/fi/otsonip/agentic/app/i18n/I18nBundleTest.java` | a key in only one bundle |
| R-08 | No hardcoded Finnish in product sources | L2 | `app/src/test/java/fi/otsonip/agentic/app/i18n/NoHardcodedFinnishTest.java` | Finnish text in a source file |
| R-09 | Bindings resolve at render time | L2 | `app/src/test/java/fi/otsonip/agentic/app/agent/SurfaceBindingTest.java` | a binding that does not resolve |
| R-10 | Document contract: header fields in every document | L2 | `tools/docs_check.py::check_headers` | a missing `**Date:**` |
| R-11 | Links and orphan documents | L2 | `tools/docs_check.py::check_orphans` | a broken link, an orphan |
| R-12 | ADR numbering is unique and every referenced ADR exists | L2 | `tools/docs_check.py::check_adrs` | two ADR-0005s |
| R-13 | Feature states and ids | L2 | `tools/docs_check.py::check_features` | an unknown state, a duplicate id |
| R-14 | Homoglyphs and GFM tables | L2 | `tools/docs_check.py::check_unicode_and_tables` | a Cyrillic a (U+0430), a broken table |
| R-15 | The rule registry is whole: every verifier exists | L2 | `tools/docs_check.py::check_rules` | a stale path or symbol |
| R-16 | The gate runs before a merge, in a different session | L3 | — (a person) | work marked done without a gate |
| R-17 | Whether a claim is true, and its priority | L3 | — (a person) | building the wrong thing correctly |
| R-18 | A kill switch for a new area | L3 | — (a person) | a new area without a switch |
| R-19 | The gate cannot skip itself: a missing checker blocks the commit | L2 | `tools/install_hooks.sh` | a silent bypass, "python is missing" |
| R-20 | Derived data is fresh or the commit does not happen | L2 | `tools/decisions.py` | `decisions.json` goes stale quietly |
| R-21 | A bug fix names its reproduction test | L2 | `tools/docs_check.py::check_bugs` | a `bug/fix` row marked done without a test name |
| R-22 | The application starts, not merely compiles | L2 | `app/src/test/java/fi/otsonip/agentic/app/ContextSmokeTest.java` | a compile-clean, unstartable application |
| R-23 | Template copy comes from a bundle, never from the markup | L2 | `tools/ui_lang.py` | a Finnish string written into a template |

Rules about the registry itself:

- **An id is never reused.** A removed rule is marked `removed`, not deleted — the history is part of the
  contract.
- **L1/L2 needs a verifier.** If a verifier cannot be built, the rule is L3 — and that must be admitted.
- **One rule, one verifier.** The same verifier may serve two rules only if they are the same thing in
  different words; then they must be merged.

### 3.1 Protocol for changing a rule

When the way of working is to change, the change happens **at the deterministic level**, not in the
implementation:

1. **Decision.** Product, architecture, brand or safety → an ADR. Anything else → a row in this document.
2. **Rule + verifier + template in the same commit.** A rule is not changed without its enforcement changing;
   otherwise a rule appears that nobody checks.
3. **Version.** `Contract: vN` is bumped and a changelog row is added (§3.3).
4. **Run.** `python tools/docs_check.py` and `mvn test`; the pre-commit hook confirms.
5. **Only then the implementation.** The AI implements the new way as well as it can — it does not change the
   rule itself, it proposes a change that goes through this protocol.

**Why this order:** if the AI may change a rule and then implement it, the process is no longer steered by a
person. If the rule is made mechanical first, the AI's best effort is always bounded by what was decided.

### 3.2 Two layers

| Layer | What is in it | Who decides |
|---|---|---|
| **The deterministic core** | everything true or false: schemas, tests, checkers, templates, states | the machine, and a change through the protocol |
| **The judgement zone** | claims, priority, taste, estimates, "is this still the same product" | a person; the AI proposes |

**Promotion rule:** when the same judgement call happens a third time, it is written down as a rule and given
a verifier. That is how the process learns instead of staying an opinion — and that is the "self-improving"
mechanism that is safe.

### 3.3 Changelog

| Version | Date | Change |
|---|---|---|
| v1 | 2026-12-05 | the first registry R-01…R-18; `check_rules`; the pre-commit hook |
| v2 | 2026-12-05 | R-19/R-20: the hook is fail-closed and checks that derived data is fresh |
| v3 | 2026-12-08 | R-22 (the application must start) and R-23 (template copy from a bundle), both after a real failure |

## 4. How it attaches to every change

1. **Pre-commit** (`tools/install_hooks.sh` installs it): if a commit touches `docs/` or `README.md`,
   `docs_check.py` runs. A failure blocks the commit; the bypass is `git commit --no-verify`, and it stays in
   the history.
2. **`mvn test`** is already the gate for code: 760 tests, of which the i18n, hardcoded-copy and determinism
   tests are L2.
3. **The gate before a merge**: `DEVELOPMENT.md` §5, eight questions, written to two lines. **The gate is run
   by a session that did not write the code** — otherwise the AI grades its own work.
4. **Weekly check**: `python tools/docs_check.py` + `git status` + the open decisions (`FEATURES.md` §10).
   Three lines, not a meeting.

## 5. What no checker can do

| Thing | Why not | Who |
|---|---|---|
| Whether a claim is true | it is a product/market question, not syntax | a person |
| Whether this is the right priority | needs context the repository does not hold | a person |
| Whether a view is good | taste and purpose | a person (or a peer review) |
| Whether an estimate is right | calibration needs history | measured, not estimated |
| Whether the work was really done | a test only says what the test claims | the gate + a run |

These stay L3 **on purpose**. Trying to automate them produces false confidence — the same mistake as a model
writing its own number.

## 6. The problem of self-assessment

In this repository the same actor (the AI) writes the spec, the code, the tests and the report. That is
efficient and dangerous: **your own work always looks consistent.**

The antidotes in use:

1. **The gate in a different session.** A fresh session gets only the artifacts (diff, tests, case), not the
   explanation.
2. **A test that fails without the feature.** A green test is not enough; it must break when the feature is
   removed. That is the only mechanical defence against a test written to pass.
3. **Writing the claim in advance.** `T1…Tn` is written before the code; the goalposts cannot be moved
   afterwards.
4. **Boundary cases.** C-01…C-03 exist so the system also proves what it cannot do.

## 7. Metrics

| Metric | Source | Alarm |
|---|---|---|
| `docs_check` errors per week | the hook log | > 3 → the contract is not held |
| findings after a merge | `git log` + fix commits | > 0 → the gate leaks |
| number of `--no-verify` commits | `git log` | > 0 without a reason |
| cases without a test | `USE-CASES.md` vs `spec/` | > 0 |
| age of open decisions | `FEATURES.md` §10 | > 14 days |
| age of plans without a commit | `git log -- docs/work/PLAN-*` | > 30 days → stale |

## 8. What is still missing (an honest list)

| Gap | Value | Cost |
|---|---|---|
| **Spec traceability**: `T1` ↔ a test method | high: nobody can claim coverage | 1–2 d (a naming convention + a test) |
| **Plan step ↔ commit** | medium: shows what was actually done | 1 d (check `PLAN` rows) |
| **Document freshness**: "done" vs the git time | medium | 0.5 d |
| **Estimate calibration** (estimate vs actual) | medium: improves decisions | 0.5 d table + habit |
| **Incident log**: when the process failed, why | low now, high later | 0.5 d |

These are L2 candidates, and they are built only when their absence has cost something once. Otherwise a
checker appears that checks itself.

## 9. Adoption (15 minutes)

```bash
# 1. install the hook
bash tools/install_hooks.sh

# 2. run the checker once by hand
python tools/docs_check.py

# 3. add the gate artifact to the next handover:
#    gate: accepted — 1 claim ✔ 2 user ✔ 3 invariants ✔ 4 truth ✔
#          5 price 2 places 6 brand ✔ 7 test ✔ 8 documents ✔
```

Once those three are done, the process no longer rests on memory: it rests on a commit that does not pass
without a check.
