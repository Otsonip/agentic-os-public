# DEVELOPMENT — how this product is built

**Date:** 2026-12-05 · **State:** in force; a change is itself a decision
**Frame:** [`PRODUCT.md`](PRODUCT.md) (what is wanted) · [`ARCHITECTURE.md`](ARCHITECTURE.md) (what is allowed) ·
[`USE-CASES.md`](USE-CASES.md) (how it is proven)

> **The lifecycle, the states and the authority:** [`FEATURES.md`](FEATURES.md). This document describes the loop
> and the gate; FEATURES describes how an idea travels between states and who may decide.

This document answers three questions: **how the next feature comes into being**, **how it is split**, and **how
it is verified that the implementation still matches what was wanted** — including when good ideas arrive
mid-work.

---

## 1. The development loop

```
signal → case → work package → implementation → gate → release → lesson
   ↑                    │                                        │
   │                    └→ prototype (sandbox) → review → work package
   └────────────────────────────────────────────────────────────┘
```

**A prototype before the decision.** When the work adds a capability, or is unclear, it is first built in the
sandbox and a person is handed a runnable package (claim, run, difference, evidence, decision). The decision is
made from an artefact, not a description. Boundaries: [`OPERATING-MODEL.md`](OPERATING-MODEL.md) §6.

| Stage | Question | Output | Who decides |
|---|---|---|---|
| **Signal** | what can the user not do? | one sentence, no solution | anyone records it |
| **Case** | which claim does this prove, and who judges it? | an entry in `USE-CASES.md` (claim, turns, T1…Tn) | the product owner |
| **Work package** | what must exist, in what order? | `work/PLAN-*.md` + the handoff | the technical owner |
| **Implementation** | is every step measurable? | a commit per step, a test per claim | the implementer |
| **Gate** | does it still match what was wanted? | the gate report (§5) | **someone other than the implementer** |
| **Release** | is it visible in a demo? | the handoff + the case marked done | the product owner |
| **Lesson** | what surprised us? | a skill or document update, not a sticky note | the implementer |

A signal is not "add a component" and not "a competitor has X". A signal is an action the user is blocked from.
A component is a solution, and solutions may be proposed only once the problem is written down.

## 2. How the next thing is chosen

An order, not a menu:

1. **An open ADR blocks the start.** If the work touches an `ARCHITECTURE.md` §5 boundary, the decision comes
   first.
2. **A claim before comfort.** What makes claims 1–5 more true outranks what is more fun to build.
3. **The cheapest proof first.** If two pieces of work prove the same thing, the cheaper is chosen (C-02 before a
   new component).
4. **One work package at a time per file area.** Two packages may run only if they do not touch the same files
   (§7).
5. **A demo is not a priority but a consequence.** If a feature shows up in none of the six demos, it is probably
   the wrong feature.

A weighted score, when the order does not settle it:

```
value  = (covers a claim 1–5 ? 2 : 0) + (removes a risk ? 1 : 0) + (improves a demo ? 1 : 0)
price  = estimate in days
choice = value / price, ties go to the one that opens more doors
```

## 3. How work is split

**Rules for a unit:**

- **One claim.** If a unit proves two things, it is two units.
- **One judge.** A viewer, truth, the body or time — never two in one unit.
- **≤ 5 days.** Anything larger is a package, not a unit; split it into steps with their own acceptance criteria.
- **Its own commit boundary.** Every unit leaves the repository green and revertable.
- **≤ 1 shared file.** If a unit needs three shared files, it is too large or the interface is wrong.

**Three ways to split, in this order:**

| Way | Example | When |
|---|---|---|
| **By step** (time order) | T0 the compiler → T1 the slice → T2 interaction | always first |
| **By proof** (which test first) | schema → validation → rendering → test | when the steps are the same size |
| **By file area** (who touches what) | new files → shared files | when the work happens in parallel |

**An example of too large:** "the generative UI, finished" — 5 claims, 4 judges, 6 weeks.
**An example of the right size:** "H3: the input diff" — one claim (trust), one judge (truth), 1–1.5 d, 2 files,
1 test.

## 4. Definition of Ready

A work package may start only when all of these hold:

- [ ] The case exists in `USE-CASES.md`: claim, turns, `T1…Tn`, non-goal.
- [ ] The dependencies are listed and each is either done or its own package.
- [ ] `ARCHITECTURE.md` §5: no open boundary is touched (or the ADR is accepted).
- [ ] Conflict areas checked: `git status`, who touches what.
- [ ] A kill switch exists: how the feature is turned off if it fails (an `agentic.*` flag).
- [ ] The first step is small enough to finish in an hour.

> **What of this is mechanical:** [`ENFORCEMENT.md`](ENFORCEMENT.md). The gate itself is L3 — it needs a person —
> but everything beneath it (tests, the document contract, ADR numbering) has been pushed to L1–L2 so the gate
> only handles what needs judgement.

## 5. The gate — the equivalence check

The gate is **mandatory before a merge** and it is done with different eyes than the implementation. If the work
has a prototype, the gate looks at **the same artefact** the person accepted — not a description of it. It is not
a code review (that is what the `requesting-code-review` skill does); it is a **product and architecture
equivalence** check. The questions are yes/no, and every "no" stops the work.

1. **Claim.** Does this still prove the same claim as the case it started from? (No: rewrite the case or discard
   the work.)
2. **User.** Can the user now do the thing that was the signal? (No: the work is not done.)
3. **Invariants.** Does it break anything in `ARCHITECTURE.md` §1? (Yes: discard.)
4. **Truth.** Did a new source appear for numbers, text or history? (Yes: discard, or an ADR.)
5. **Price.** How many of the §3 extension points does it touch? (More than 3: split.)
6. **Brand.** Does it look like the same product as the other views, or like a different one?
7. **Test.** Does some test fail if the feature is removed? (No: the test tests nothing.)
8. **Documents.** Is every changed truth updated in the document that owns it?

The gate's result is written in two lines: `gate: accepted / rejected` + the reason. A rejection is not a
failure; it is the cheapest moment to notice that the wrong thing was built.

## 6. Definition of Done

- [ ] `mvn test` green; the new tests fail without the feature
- [ ] every `T1…Tn` either green or marked as an exception with a reason
- [ ] no new literals for numbers or text
- [ ] documents updated: the case, the plan (the step done), the handoff
- [ ] the kill switch tested (on and off)
- [ ] the gate run and recorded

### 6.1 The shape of a bug fix

A bug fix is different work from a feature, because its evidence exists before the fix. Every `bug/fix` row goes
through this shape, and the first item is mandatory:

1. **A reproduction test.** A test that fails before the fix and goes green after it. If a test cannot be written
   (a defect visible only in a browser, say), the evidence is a `tools/` script and the record of running it —
   the same requirement, a different shape.
2. **Symptom and cause separately.** The symptom is what the user saw; the cause is the line that produced it.
   Neither is written in the other's place.
3. **The radius of the fix.** Which other surfaces use the same code? A semantic fix must be sought in every
   user of it (the delta colour, say: throughput vs duration), not only on the screen where the defect was
   noticed.
4. **Loosening a test is not a fix.** If an old test fails, either the code is wrong or the test was wrong — the
   latter is argued in the commit message.

The mechanical part is **R-21**: a `bug/fix` row in `docs/FEATURES.md` may not be done without the name of a
test. `tools/docs_check.py::check_bugs` reads the row's state field and requires a `…Test` reference.

## 7. Parallel work (two agents)

The real situation: another agent is working in the same work tree. The rules that prevent a mess without
process ceremony:

1. **A file reservation is visible.** Before touching a shared file, look at `git status`. If the file has changed
   and it was not you, wait for a commit or ask.
2. **One shared file at a time.** Shared files (`Tools`, `ComponentRegistry`, `UiRenderer`, `app.css`, i18n) are
   written in one small commit, not scattered.
3. **New files are free.** Always start with them; they never conflict.
4. **Do not commit someone else's work.** `git add` by name, never `-A`.
5. **Do not reformat.** A large file plus a reformat equals a guaranteed conflict.
6. **A handover is written.** When you stop mid-work, leave a `HANDOFF-*.md` with the measured state, not a plan.

## 8. The document map and precedence

| Document | Owns | Change |
|---|---|---|
| `ADR-000N` | one decision, frozen | a new number, never an edit |
| `PRODUCT.md` | the claims, audiences, design frame | only when the promise changes |
| `ARCHITECTURE.md` | invariants, boundaries, extension points | only through an ADR |
| `work/PLAN-*.md` | the steps of one topic | steps are marked done |
| `USE-CASES.md` | the acceptance evidence | a new case; the old one stays |
| the handoff | the state right now | updated every time |
| `BRAND.md` | the visual truth | a design decision |
| `TRACE.md` | the document contract | `trace@2` if it breaks |

**Precedence in a conflict:** ADR > `PRODUCT.md`/`ARCHITECTURE.md` > `work/PLAN-*` > `USE-CASES.md` > the
handoff. If two documents at the same level disagree, that is a sign one of them is out of date — fix it in the
same commit, do not add a third document.

## 9. Templates

**A work package** (copy to the top of a `work/PLAN-*.md`):

```markdown
# PLAN-<topic>
**State:** plan | **Date:** … | **Binding decision:** ADR-… | **Case:** UC-…
## 1. Goal (one sentence, one claim)
## 2. The current state, measured (what exists, what does not)
## 3. Steps (a table: # | content | depends on | estimate | acceptance criterion)
## 4. Tests (what they lock down)
## 5. Risks and remedies
## 6. Open decisions (O1…)
## 7. What is not done
```

**A gate report** (a comment on the PR or the commit):

```markdown
gate: accepted | rejected
1 claim:        yes/no — …
2 user:         yes/no — …
3 invariants:   yes/no — …
4 truth:        yes/no — …
5 price:        n places
6 brand:        yes/no — …
7 test:         yes/no — …
8 documents:    yes/no — …
```

## 10. Antipatterns

| Practice | Why it breaks this model |
|---|---|
| A feature without a case | nobody knows what "done" means |
| A new component because it is neat | the library bloats, nobody uses it |
| A plan that replaces an old plan | the history disappears; write a delta |
| A demo whose data is written by hand | the demo lies and is maintained twice |
| A test that passes without the feature | it tests nothing; delete or rewrite it |
| "We will fix the documents later" | later is the next agent, who does not know |
| Two truths about one thing | both are wrong at the worst moment |
| A decision in a comment | nobody finds it; an ADR or nothing |
| Hiding a boundary test | the product promises more than it can do |

## 11. Rhythm

- **One work package at a time**, 3–7 days. Longer is split before starting, not mid-way.
- **Every day ends with a green tree**, or an interruption recorded in the handover.
- **Every cycle ends at a gate**, not at a demo moment.
- **Every third cycle**, `PRODUCT.md` is re-read: does each of the five claims still hold? If not, that is a
  bigger decision than any work package.
