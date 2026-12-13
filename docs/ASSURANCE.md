# Assurance: what can be known about AI-written code, and who needs to know it

**Date:** 2026-12-09 · **State:** argument (not a contract) · **Language:** English
**Version:** 1.0 · **Pair:** `ASSURANCE-fi.md`

**Reads with:** [`ENFORCEMENT.md`](ENFORCEMENT.md) (which rules are impossible, checked and
human) · [`ADVERSARIES.md`](ADVERSARIES.md) (whom the rules are tested against) ·
[`04-quality.md`](manual/en/04-quality.md) (the internal evidence rules) ·
[`ADR-0016`](adr/ADR-0016-attestation.md) (approval as a claim about evidence) ·
[`ADR-0015`](adr/ADR-0015-attention-and-process-time.md) (attention as a stage, and the wait it measures)

**Level above:** [`ASSURANCE-OF-WORK.md`](ASSURANCE-OF-WORK.md) asks the same question about *any* work an agent
does, when the product is not a file — a case, seven rungs, six effect classes, sampling. This document is that
one specialised to code, where the oracles are cheapest.

---

## 0. What this document is for

The same six questions arrive from every direction, in almost the same words:

> *How do I know the code is right? What tests are there, and how do they work? If the AI edits both the
> code and the tests, how do I know they are right and not merely written to agree with each other? What do
> TLA+ and Gherkin actually prove? How do we catch it when the agent makes a mistake? Where exactly must a
> human check the AI's work?*

These are good questions and they have one thing in common: **none of them has a yes/no answer, and every
one of them is usually answered as if it did.** This document answers them at the only level where an
answer exists — that of *what a given mechanism can and cannot establish* — and then says, claim by claim,
where agentic·os stands and where it does not.

Three reading paths:

| If you are | Read | In |
|---|---|---|
| Deciding whether to adopt this | §1, §6, §9, §11 | ~15 min |
| Going to be responsible for it | §2, §4, §5, §7, §8 | ~25 min |
| Going to change the code | all of it, then `04-quality.md` | ~40 min |

**What this document is not.** It is not a certification, a security assessment or a warranty. It is the
map of what is known, what is assumed and what is missing — written so that a reader can check it.

---

## 1. The question behind the question

Six audiences ask six questions, and the questions are not what they are about.

| Asked | Actually being asked | Answered in |
|---|---|---|
| "How do I know the code is right?" | "Can I defend this decision afterwards?" | §2, §5 |
| "What tests are there?" | "What is *not* covered, and how would I find out?" | §3.1 |
| "The AI writes the tests too — isn't that circular?" | "Is there any oracle the AI does not author?" | §3.2 |
| "What do TLA+ and Gherkin prove?" | "Which of my fears do they remove, and which do they not?" | §3.3, §3.4 |
| "How do we catch the agent's mistakes?" | "What limits the damage of a mistake I did not foresee?" | §4 |
| "Where must a human check?" | "Who is answerable when this goes wrong?" | §5 |

That gap is why adoption conversations stall. A technical answer does not satisfy a social question, and
reassurance does not satisfy an engineer who knows it is not literally true. **The same mechanism must
therefore be presented three ways**, because it is read by three different truth criteria:

| Presentation | True when | Its owner | Its failure mode |
|---|---|---|---|
| **Mechanism** | it breaks when you break it | the machine | it is mistaken for understanding |
| **Responsibility** | refusal was possible and happened | a person, a lawyer, an insurer | it becomes a signature routine |
| **Signal** | it is comparable to something else | a buyer, a board | a number with no denominator |

The rest of this document keeps those three apart, because almost every bad argument about AI assurance
is one of them impersonating another.

---

## 2. "Correct" has no meaning without a specification

A program cannot be correct in the abstract. It is correct *with respect to a specification*, and the
specification is always incomplete — written by the same people who are asking the question.

So the honest form of "how do I know the code is right" is:

> Which classes of defect can I detect, at what price, and which ones remain undetected at that price?

That is answerable. The answer is a ladder, and each rung buys **one specific claim** — never
"correctness".

### The assurance ladder

| # | Rung | What it buys | What it costs | What it does not buy |
|---|---|---|---|---|
| 1 | it compiles | "it exists" | minutes | anything else |
| 2 | tests are green | "the cases the author imagined behave as the author expected" | hours | unimagined cases |
| 3 | the test fails when the feature is removed | "the test is attached to the code" | hours | that the code is right |
| 4 | mutants die on the changed lines | "the test detects change" | one integration, minutes per run | that the change was wrong |
| 5 | an independent oracle agrees | "the result agrees with something other than itself" | days | that the oracle is right |
| 6 | a model invariant has no counterexample | "this class of design defect is absent from the *model*" | days, plus a modelling skill | that the code matches the model |
| 7 | production telemetry | "it holds in the real environment" | continuous | anything not measured |

Nobody is on rung 7 for a whole system. An honest project says which rung it is on **per claim**, and what
the next rung costs. A dishonest one says "it is tested".

**The structural trap:** rungs 2–4 can all be climbed by one actor alone, and that actor can also write
the specification. Rung 5 is the first one that requires a second, independent source — which is why it is
the first rung that means anything when the same entity writes code, tests and report. That is exactly the
situation in an AI-assisted repository, and it is the subject of the next section.

---

## 3. The mechanisms, and the limit of each

### 3.1 Tests: five layers, five different claims

| Layer | Proves | Does not cover |
|---|---|---|
| unit | the cases the author imagined | the cases nobody imagined |
| property / fuzz | an invariant over random input | invariants nobody formulated |
| golden / fixture | the output is stable | that the first output was right |
| end-to-end | a path exists | that the path is correct |
| contract | the shape of an interface | the meaning of the interface |

Two blind spots matter more than coverage:

1. **The test that cannot fail.** A test whose assertion is `assertNotNull` on a value the code always
   produces passes forever, including after the regression. Line coverage counts it as covered.
2. **The test that agrees with the implementation.** If the expected value is computed by the same
   function under test, the test is a tautology with a green tick. It is extremely common in
   generated tests, because generating a test from code produces exactly this shape.

Neither is visible in a coverage report. Both are visible in a mutation report — which is why §3.2 starts
there.

### 3.2 The self-assessment problem

In an AI-assisted repository one actor writes the specification, the code, the tests and the report. This
is efficient and structurally dangerous: **your own work always looks consistent.** A model asked to test
its own output will test the understanding it just had, not the requirement that preceded it.

"Just review the diff" fails for a measurable reason: a diff of a real change is hundreds of lines, review
attention collapses after a few dozen, and the reviewer is often a second model instance with the same
blind spot. Review catches style and intent; it does not catch a wrong constant in a condition that reads
naturally.

Four mechanical antidotes, in order of price:

| Antidote | Question it answers | Cost | What it still does not solve |
|---|---|---|---|
| **A test that fails without the feature** | is the test attached to the code? | minutes | whether the feature is right |
| **Mutation testing on changed lines only** | does the test *detect* change? | one integration; minutes per run | whether the expected value is true |
| **An oracle the producer does not author** | does the result agree with anything but itself? | hours to days | whether the oracle is right |
| **A rule on test diffs: a weakened assertion needs a reason** | is the green a repair or a retreat? | one review rule | a lazily written new assertion |
| **The gate run in a different session** (R-16) | does a second context reach the same conclusion? | one handover | a shared blind spot between two models |

The third one is the decisive one. Independent oracles available to a software project are few but real:

- **the previous version** (does the old input still produce the old output?),
- **production data** (does the new code reproduce the recorded result?),
- **a second, dumber implementation** (a brute-force reference written to be obviously correct),
- **a human-provided example** (three input/output pairs a person signed before the code existed),
- **a hash-pinned fixture** (an artefact whose bytes were fixed in a commit, not regenerated by the test).

Everything else is the model grading itself with better grammar.

**One thing this does not fix:** a test can be a perfectly good test of the wrong requirement. No amount of
mutation testing detects a specification error. That is rung 5's ceiling and §5's job.

### 3.3 TLA+: a proof about a model

TLA+ is the only mechanism in this document that produces a *proof* rather than a sample. It is also the
one most often oversold.

**What it actually does.** It describes a system as a state machine and asks a model checker whether any
reachable state violates an invariant. It finds the defect class that tests cannot find by construction:
the sequence nobody wrote a test for. The canonical example in this repository is
`spec/tla/Coordinator.tla`: a holder freezes, its lease expires, another agent takes the area, the frozen
holder wakes up and writes with a stale fence. A single test asserts the happy path; only an exhaustive
search over interleavings finds the zombie.

**What it does not do.** It does not say anything about the Java file. The model and the implementation are
two artefacts, and the claim "the implementation refines the model" is *not proved* — in this repository it
is not even attempted. Keeping the model small and naming the mapping by hand is the only honest mitigation.

**The artefact rule, which is the part people skip.** A proof whose run is not stored is an opinion. In this
repository `TRACE.md` already says so: a TLA+ trace row may carry `status=verified` only if the run was
executed and its result stored in `spec/tla/last-run.json`.

Until 2026-12-09 that file did not exist and `spec/tla/states/` was git-ignored, so a TLC run from 2026-11-20
existed only as memory, and §6 counted the row as **violated**. It exists now: `tools/run-tlc.sh` runs TLC and
writes the file — verdict, generated and distinct state counts, and the sha256 of the model, the config and the
checker jar — so a reader can see *what* was proved and *which* checker proved it. The stored run is
4 773 393 states generated / 743 088 distinct, no error, 16 s.

The lesson survives the fix, which is why it is written this way: an artefact that is not stored is a claim,
and a claim about a proof is worth exactly as much as the run behind it. The run behind this one is a file.

### 3.4 Gherkin: communication that happens to execute

Gherkin files are prose with a parser. Cucumber maps each line to a step definition, so "the scenario passes"
means exactly and only: *the glue code did what the step text says it does*.

That makes its value easy to state and easy to oversell:

- **It gives** a sentence that a human agreed to *before* the code existed, in words that survive three
  years, and an executable link from that sentence to the implementation. That is genuinely valuable, and
  it is a communication property, not a proof.
- **It does not give** independent evidence. If the same agent writes the `.feature`, the step definitions
  and the code in one session, the scenario is a restatement of the implementation in a second notation.
  It will pass, and it proves nothing that the code did not already assume.

The test of whether a Gherkin suite is worth anything is historical, not technical: **was there a moment
when a person read the scenario and said "no, not like that"?** If yes, it did its job. If the file and the
code appeared in the same commit, it is documentation that happens to run.

### 3.5 Four words that are used as one

Most confusion in this field comes from calling all of these "verification":

| Word | Means | Fails when |
|---|---|---|
| **proof** | a statement derived from axioms for *all* inputs | the axioms or the model are wrong |
| **test** | a statement checked for *some* inputs | the inputs are the author's imagination |
| **measurement** | a number observed in the real system | the number has no denominator |
| **assertion** | a person says it is so | the person was not in a position to know |

A release note that says "verified" without saying *which of the four* is not communication; it is noise.
Every claim in §6 of this document is labelled with one of these four.

---

## 4. How an agent's mistake is actually caught

It usually is not caught. It is **bounded and traced**, which is a different and achievable property.

Three mechanisms do not depend on the agent's honesty:

1. **External state.** Does the program start, does the page render, does the endpoint answer, does the file
   exist with the right bytes. This is the only evidence the agent cannot author, because it comes from
   outside the agent. In this repository `ContextSmokeTest` is exactly this, and it is among the most
   valuable tests in the tree — it proves "compile-clean and unstartable" cannot ship.
2. **The diff.** Not what the report says changed, but what changed. Cheap, complete, and unreadable at
   scale — which is why §5 exists.
3. **Recomputation from an independent path.** Same question, two routes, compare. Where the two disagree,
   one of them is wrong, and the disagreement itself is the finding.

**The diagnosis error worth naming.** When something breaks after an AI change, the instinct is "the model
made a mistake", and the medicine is "improve the prompt". In this repository three defects were found on a
single day — a log parser that stopped matching a section, a criteria check that counted zero, a sanitiser
that ate a quotation mark — and **none of them was a model error**. They were deterministic plumbing
defects, of exactly the kind that a hand-written program also has. A wrong diagnosis produces a wrong
medicine: prompt tuning applied to an `if` statement.

The practical consequence: **count defects by where they were found, not by who is blamed.**

| Number | What it tells you |
|---|---|
| defects found by a gate / found in production | whether the gates work at all |
| assertions removed per change | whether the tests are being weakened to stay green |
| items reopened within 30 days | whether "done" means done |
| `--no-verify` commits | whether the gate is being bypassed |

Three of those four are not measured in this repository today. That is stated in §6 rather than omitted.

---

## 5. Where the human has to look — and where they must not

**Three places, always:**

1. **Before anything irreversible.** Sending, spending, deleting, publishing, migrating. Not because the
   model is unreliable, but because an irreversible act has no undo to absorb a mistake.
   In this repository the number of signatures is a setting (`agentic.approval.signers`): two by default, one
   for a single-operator install. The install that cannot produce a second person says so in configuration, and
   every approval records the rule it was collected under — rather than the product pretending everyone has a
   colleague.
2. **Where the specification is ambiguous.** This is the only place where a human's time produces something
   a machine cannot: the model does not know what was meant, only what was written.
3. **When a rule is departed from.** Every deviation is a signal, including a correct one.

**Not in the diff.** Reading hundreds of lines of unfamiliar code is the task humans are worst at and the
one they are most often asked to do. It produces the feeling of control and very little of the substance.

**What the human must see instead is three lines:**

| Field | The question it forces |
|---|---|
| **claim** | what is asserted, in one sentence that could be false |
| **falsifier** | what would make it false — and can it be run |
| **evidence** | where it can be checked, by a source the producer does not control |

This is `ADR-0016`'s attestation, and its value is not the form. It is that the form makes
**refusal possible**: a person who is shown a claim, a test that would refute it, and an artefact can say
no. A person shown a diff usually says yes.

**The uncomfortable measure.** The only direct evidence that a human actually acted as a gate is that they
sometimes refused, and that they spent time before approving. Therefore:

- **rejection rate per gate** — zero approvals rejected in a quarter means the gate is a signature routine,
  regardless of how good the form looks;
- **reading time** — the interval between the card being rendered and the approval being recorded. A median
  under a few seconds means the falsifier was not read.

Both are uncomfortable because they measure the operator, not the model. They are also the only two numbers
that tell the truth about the third row of §1, and no vendor dashboard reports them. agentic·os now records both
(2026-12-09): a refusal is a ledger row with its reason, and the reading time is the interval between the gate
being rendered and the answer being recorded — per process, and -1 rather than 0 when the gate was never shown.

---

## 6. Where agentic·os can be the answer — claim by claim

This is the honest scorecard. Each row is a claim someone would make on the product's behalf, the mechanism
that would make it true, and its status today.

Legend: **in force** — a mechanism exists and breaks when violated · **specified** — a decision exists, the
mechanism does not · **absent** — named here for the first time · **out of scope** — a different system's job.

| # | Claim | Mechanism | Status |
|---|---|---|---|
| 1 | The model cannot produce markup, only registry types | `UiValidator` (R-01), L1 | **in force** |
| 2 | Every number in a view comes from a binding, never from prose | `Bindings` (R-02), L1 | **in force** |
| 3 | One IR: Lua and the model produce the same surface and the same validator | `LuaSurfaceProducerTest` (R-06) | **in force** |
| 4 | Determinism: same input and seed give the same result | `SceneProjectionTest` (R-04) | **in force** |
| 5 | An event does not create a version | `UiVersionManagerTest` (R-05) | **in force** |
| 6 | The application starts, not merely compiles | `ContextSmokeTest` (R-22) | **in force** |
| 7 | i18n parity, no hardcoded copy in sources or templates | R-07, R-08, R-23 | **in force** |
| 8 | A damaged document set cannot be committed | `docs_check.py` R-10…R-15, R-19…R-21 | **in force** |
| 9 | An approval without an attestation package is refused | `WorkflowService.approve`, ADR-0016; `/attention` shows the package, `/ops` counts it (2026-12-09) | **in force** (as a refusal) |
| 10 | A view can show its own origin: five trace layers, gaps visible | `TraceCompiler`, `/trace` | **in force** |
| 11 | Whom each rule is tested against is named, with a number | `ADVERSARIES.md` — five behaviours × five authorities | **specified** |
| 12 | Every action declares the authority it uses | no `Authority` type exists; the matrix has no home | **specified** |
| 13 | Evidence in a package comes from an independent source | a sentence in `Attestation`'s javadoc; the hash is checked by length only | **specified** |
| 14 | The falsifier is checkable, not merely readable | free text with a six-string tautology blocklist | **specified** |
| 15 | One event per gate decision, feeding the numbers | `kind=attestation` per approval (2026-12-09); refusals and per-rule verdicts are still unrecorded | **specified** |
| 16 | Tests detect change in the code they cover | no mutation testing configured | **absent** |
| 17 | An approval is bound to the artefact, not to a moment | `packageHash` is recorded and displayed, never compared at effect time | **absent** |
| 18 | The human gate is measured (rejection rate, reading time) | `/ops` shows refusals, the rejection rate and the median read time; the interval is per-process (2026-12-09) | **in force** (as a measurement) |
| 19 | A proof is only a proof if its run is stored | `tools/run-tlc.sh` → `spec/tla/last-run.json` (4 773 393 states, no error; since 2026-12-09) | **in force** |
| 20 | The system can certify its own trustworthiness | structurally impossible — see §7 | **out of scope** |

**The count, stated plainly: 12 in force, 4 specified, 3 absent, 0 violated, 1 out of scope.** Of the twenty
claims above, ten have a mechanism that breaks when it is broken. That is a better ratio than most systems
of this kind can show, and it is also the reason this document can be written at all: the boundary is
visible from inside.

**Where the product's advantage actually is.** Not in "the code is correct" — nobody can claim that — but in
two properties most agent platforms lack:

1. **The claim has a place to live.** Every rule has an id, a level, a verifier and a document. A new claim
   cannot be added without deciding which of those it gets, and the gate refuses a rule whose verifier does
   not exist. This is the structure that makes an honesty claim auditable rather than rhetorical.
2. **The view can show its own birth.** Trace layers from process to architecture, with *gaps shown as
   gaps*. A product that can display where it does not know is structurally different from one that
   displays only what it does know — and it is the only property in this table a competitor cannot copy by
   shipping a feature.

---

## 7. Where agentic·os is not the answer

This section is the reason the document is credible. Six limits, none of which the product can remove:

1. **A system cannot certify its own trustworthiness.** The same actor writes the spec, the code, the tests
   and the report. Every mechanism above reduces the damage of that fact; none removes it. The only real
   remedies are external: a person who can refuse, an auditor, a customer who runs it themselves.
2. **Model ↔ code is unproved.** No refinement proof exists, and none is planned. TLA+ bounds a design; it
   does not vouch for a file.
3. **No mechanism detects a wrong requirement.** A perfectly tested system built to a mistaken
   specification is a perfect failure. Only the person who owns the requirement can catch that, and only
   before it is built.
4. **Source access defeats all of this.** If an adversary can change the tests, the gate or the ledger, no
   part of this document means anything. It assumes the repository is not already compromised.
5. **A bad-faith approver defeats the human gate.** The attestation makes refusal *possible*; it cannot make
   it *happen*.
6. **The organisation is outside the system.** Incident logs, on-call, insurance, contractual liability and
   regulatory notification are not software properties. A repository can produce the artefact those
   processes consume; it cannot perform them.

Stating these is not modesty. It is the difference between a claim someone can trust and a claim someone
has to believe.

---

## 8. What the three rows require — and who owns each gap

From §1: mechanism, responsibility, signal. Each has a mechanism in agentic·os, and each is incomplete in a
specific, priced way.

| Row | Has today | Missing | Owner of the gap | Price |
|---|---|---|---|---|
| **Mechanism** | 23 rules with verifiers, a failing gate, 753 tests in 160 classes, one TLA+ model, four Gherkin suites | mutation testing on changed lines; a column naming the adversary per rule; the TLA run stored as an artefact | engineering | 2–3 days |
| **Responsibility** | `Attestation` (claim, evidence, falsifier, reversibility, residual), refusal without a package, `/attention` showing the package, `kind=attestation` in `/ops`, `ADR-0016` | an executable falsifier; evidence resolved against a source rather than a string; a rejection rate; reading time | whoever signs, plus engineering | 2 days + a habit |
| **Signal** | `/ops` with presence, proposals, reviews, network log | a denominator: the largest single harm possible without a human; rules that never fired; bypass count | product | 1 day, once §12 exists |

**The three rules that keep the rows from impersonating each other:**

1. **A rule may be counted in one row only.** A mechanism is not evidence of responsibility; a signal is not
   evidence of a mechanism.
2. **No count without a denominator.** "16 active guardrails" is not a number. "The largest harm possible
   without a human is X" is.
3. **Removal has an owner.** A rule that has not fired in N weeks is a removal candidate, and the question is
   asked at every release. Without this, layers accumulate for the same reason sediment does: adding is
   anonymous, removing is personal. This is the only rule in the document that fights the system's own
   tendency to become heavier than its purpose.

---

## 9. The stakeholder map

Nine groups, their stated question, what they actually need, and the artefact that answers them.

| Group | Asks | Needs | Artefact | What destroys their trust |
|---|---|---|---|---|
| **Developer** | "does it build and pass" | to understand it in three months | readable diff, one test that documents the behaviour | a test that passes for the wrong reason |
| **Tech lead** | "is the architecture intact" | to hold the design responsibility | ADR per boundary, invariants, one IR | a second path nobody decided on |
| **CISO / security** | "can the agent reach the network" | to audit what they cannot see | egress policy + gateway, network log, no secrets in context | a claim of sandboxing without a log |
| **Legal / compliance** | "does this meet the obligation" | a document that can be shown | traceability: claim → mechanism → run | the word "guardrail" without a mechanism |
| **Procurement / buyer** | "is this safe" | to know what they are and are not buying | the largest harm without a human; the limits list (§7) | a count with no denominator |
| **Product owner** | "is it done" | to not promise what cannot be undone | reversibility, kill switch, version history | "done" that reopens in a month |
| **End user** | "does it work" | not to redo the work | speed, and an undo where it matters | an approval they did not understand |
| **Board / investor** | "is the risk covered" | to know who answers | named responsibility, incident log, insurance | an assurance document that lists only successes |
| **The engineer themself** | "is my own judgement failing" | a number that argues with their opinion | calibration, defect counts by discovery site | a dashboard that only goes up |

Four of these stall an adoption on their own, and they are the four that are never satisfied by a demo:

- **Security** needs the log more than the policy. A policy says what should happen; the log says what did.
- **Legal** needs an artefact per obligation, not a framework. The most useful sentence in this document
  for them is the one that says a rule without a verifier is admitted as a human judgement (L3) rather than
  dressed as a control.
- **Procurement** needs the limits list before the feature list. A vendor who volunteers §7 is easier to buy
  from than one who does not, because the buyer's own risk committee will ask for it anyway.
- **The board** needs a name, not a mechanism. "The approval is bound to a person, and this is the record of
  it" is a sentence a board can act on; "we have 14 guardrails" is not.

---

## 10. Order of work, with prices

Cheapest first, each item unlocking the row above it.

| # | Work | Price | Unlocks |
|---|---|---|---|
| 1 | ~~Store the TLC run as an artefact (`last-run.json`)~~ — done 2026-12-09 by `tools/run-tlc.sh` | 1 h | §6 row 19 leaves "violated" |
| 2 | Add the adversary column to the rule registry + a checker for it | 2 h | §6 row 11 leaves "specified" |
| 3 | Mutation testing, changed lines only, in the gate | 1 day | §6 row 16; makes every future test claim honest |
| 4 | `Authority` as a type + a tool that cannot register without one | 1–2 days | §6 row 12; the matrix becomes a mechanism; the signal gets its denominator |
| 5 | One event per gate decision, with rule, class, verdict, latency | 0.5 day | §6 row 15; all five adversary metrics get a data source |
| 6 | Falsifier as `{cmd, expect}`; evidence resolved, not quoted | 1–2 days | §6 rows 13–14; the responsibility row becomes checkable |

**What not to do, in the same breath:**

- Do not add guardrails. Name the authority instead; the guardrail is what remains when the authority was
  never bounded.
- Do not build the dashboard before the denominator. A number without one is a liability with a font.
- Do not rename a human judgement as a mechanism. L3 admitted is worth more than L3 disguised.
- Do not trust a test written after the code by the same author, however green. Ask for the rung, not the
  colour.

---

## 11. What this document does not claim

- That the code is correct. It claims that specific failure classes are detected by named mechanisms, and
  that the rest is listed.
- That any of the mechanisms is sufficient alone.
- That the status table in §6 is complete. It is a count of the claims this document could name; a full
  audit would find claims not listed here, in both directions.
- That the numbers in §6 are permanent. They are dated observations, and the point of the structure is that
  they can be recounted.
- That adoption is safe. It claims that the risks are **bounded, named and priced**, which is a different
  and more useful claim than safety.

---

## Appendix A — vocabulary

The industry word **guardrail** is not used in this document, deliberately. It borrows a railway metaphor
that promises "this prevents one specific failure", and that promise is almost always false: a guardrail is
a hypothesis about which harm is likely, written before the harm happened.

| Instead of | Say | Because |
|---|---|---|
| guardrail | **authority** (what an action may do) | it is a bound, not a prediction |
| guardrail | **gate** (a place where a person decides) | it names the owner |
| guardrail | **bound** (a declared limit) | it can be measured |
| "human in the loop" | **a person who can refuse** | the loop is not the property; refusal is |
| "verified" | **which rung** (§2) | the word hides four different things |
| "AI-safe" | **bounded, traced, reversible** | three claims that can each be checked |

## Appendix B — the six questions, one line each

For pasting into an email.

1. **How do I know the code is right?** You cannot; you can know which defect classes are detected, at what
   price, and see the list of those that are not (§2).
2. **What tests are there?** 753 test methods in 160 classes, five layers, each with a stated blind spot; the
   gate refuses a red test, an orphan document and a rule with no verifier (§3.1).
3. **The AI writes the tests too — isn't that circular?** It is, unless the test has an oracle the AI did not
   author: the previous version, production data, a second implementation, or a hash-pinned fixture. Mutation
   testing is how you find out which tests are real (§3.2).
4. **What do TLA+ and Gherkin prove?** TLA+ proves a property of a *model* and finds interleaving defects no
   test finds; Gherkin proves the glue matches a sentence a person agreed to. Neither proves the code, and a
   proof whose run is not stored is an opinion (§3.3, §3.4).
5. **How do we catch the agent's mistakes?** By bounding and tracing them: external state, the diff, and
   recomputation from a second path. Most defects that look like model errors are plumbing (§4).
6. **Where must a human check?** Before anything irreversible, where the requirement is ambiguous, and
   whenever a rule is departed from — and they must be shown a claim, a checkable falsifier and an
   independent artefact, not a diff (§5).
