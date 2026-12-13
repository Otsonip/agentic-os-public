# Assurance of work: what can be known about what an agent did

**Date:** 2026-12-09 · **State:** argument (not a contract) · **Language:** English
**Version:** 1.0 · **Pair:** `ASSURANCE-OF-WORK-fi.md` (private)

**Companion, not a replacement:** [`ASSURANCE.md`](ASSURANCE.md) answers the same question **one level
down**, where the work product is code — tests, mutants, TLA+, a diff. It stays as it is, because it is the
right document for the audience that reads diffs. This one is for the audience that reads outcomes.

---

## 0. What this document is for

An agent that only writes code is a narrow case. The same system also sends mail, files reports, books
appointments, moves money, closes tickets, publishes pages, answers customers and runs builds — and every one
of those is a claim about an effect on the world. The code document cannot answer for them, because it
measures artefacts: a test run proves a function, and nothing proves that the customer actually got the
refund.

The question that arrives is the same in every domain, in slightly different words:

> *Did it do what I asked? How do I know it did not do something else? If it is wrong, who answers? What did
> it cost? Can I undo it? Where must a person look?*

This document answers at the level where an answer exists: **what a given mechanism can and cannot establish
about a unit of work**, and then, claim by claim, where agentic·os stands.

| If you are | Read | In |
|---|---|---|
| deciding whether to let an agent do work | §1, §3, §8, §11 | ~12 min |
| going to be responsible for its work | §2, §5, §6, §7, §9 | ~25 min |
| building the harness | all of it, then the code companion | ~40 min |

**What this is not.** Not a certification, not a security assessment, not a warranty. It is the map of what is
known, assumed and missing — written so a reader can check it.

---

## 1. The question behind the question

| Asked | Actually being asked | Answered in |
|---|---|---|
| "Did it do what I asked?" | "Can I show the request it was given?" | §2.1 |
| "How do I know it didn't do something else?" | "What bounds the action, and who can see the bound?" | §3, §4 |
| "If it's wrong, who answers?" | "Whose name is on the case, and what were they shown?" | §7 |
| "What did it cost?" | "What is the blast radius of one mistake?" | §4.3 |
| "Can I undo it?" | "Which actions have no undo, and who signed for those?" | §3 rung 4 |
| "Is my data safe?" | "What left the system, and can I prove it did not?" | §4.2 |

Three truth criteria run through the whole document, exactly as in the code companion, because they are about
audiences and not about artefacts:

| Presentation | True when | Owner | Its failure mode |
|---|---|---|---|
| **Mechanism** | it breaks when you break it | the machine | mistaken for understanding |
| **Responsibility** | refusal was possible and happened | a person, a lawyer, an insurer | becomes a signature routine |
| **Signal** | comparable to something else | a buyer, a board | a number with no denominator |

Almost every bad argument about agent reliability is one of these impersonating another.

---

## 2. The unit: a case, not a commit

Code has one natural unit — the change — and one natural question — does it pass. Work has neither. The unit
of work is a **case**: one request, its plan, the actions taken, the receipts, the approval, the outcome.

### 2.1 The case file

Seven fields. If any is missing, the case cannot be assured; it can only be described.

| # | Field | The question it answers | Where it comes from |
|---|---|---|---|
| 1 | **request** | what was asked, verbatim | the conversation, captured before planning |
| 2 | **authority** | what the agent was allowed to do | the policy in force at the time, not the one in force now |
| 3 | **plan** | what it intended, before acting | the agent's own plan, logged |
| 4 | **actions** | what it actually did, in order | the tool ledger, not the summary |
| 5 | **receipts** | what the world returned | provider ids, ledger rows, snapshots, third-party confirmations |
| 6 | **approval** | who answered for it, and what they were shown | the attestation package (ADR-0016) |
| 7 | **outcome** | whether the purpose was met | measured later, by someone else |

Fields 1–4 and 7 are new relative to code: a commit has no request, no plan, no receipt and no outcome. That
is the whole difficulty of generalising, and it is why the unit changes before the method does.

### 2.2 What carries over from the code companion

| Code companion | Carries over as | Note |
|---|---|---|
| §1 three truth criteria | unchanged | audience property |
| §3.5 proof / test / measurement / assertion | unchanged | the four words are universal |
| §4 external state, diff, recomputation | becomes receipt, action log, independent recomputation | the strongest single idea in that document |
| §5 claim · falsifier · evidence | unchanged | ADR-0016 already speaks this way |
| §7 six limits | most survive | §11 keeps and extends them |
| Assurance ladder (§2) | **does not carry over** | replaced by §3 below |
| Mechanisms (§3.1–3.4) | do not carry over | code-specific oracles |
| Scorecard (§6) | does not carry over | it scores a codebase, not work |

---

## 3. The ladder for work

Seven rungs. Each buys one claim; none buys "it was right".

| # | Rung | What it buys | What it costs | What it does not buy | Artefact |
|---|---|---|---|---|---|
| 1 | **request captured** | "this is what was asked, in its own words" | a write on every turn | that the request was sensible | the turn record |
| 2 | **action bounded** | the effect was inside a declared authority | a policy per tool | that the action was the right one | authority declaration |
| 3 | **effect observed** | the world changed as claimed — from outside the agent | an integration per effect type | that the change was wanted | receipt / ledger row |
| 4 | **effect reversible** | an undo exists, or "irreversible" was signed | undo work per action class | that anyone acts in time | undo plan, two signatures |
| 5 | **outcome measured** | the purpose was met, not just the activity | time and an external measure | that the measure is the right one | outcome record |
| 6 | **independent check** | someone who is not the producer verified a sample | an inspection budget | that the sample was large enough | sample report |
| 7 | **durable record** | the case is reproducible after the fact | storage and discipline | anything not recorded | the case file |

Rungs 1–2 happen before the action, 3–5 after it, 6–7 over time. The pattern is: **the agent can produce
rungs 1, 2 and 4; it cannot produce 3, 5, 6 or 7 about itself.** Every one of those four requires a source
outside the agent — which is the same rule as the code document's "an oracle the producer does not author",
carried up a level.

**Where most agent systems actually sit: rung 2.** They bound the action and log it. That yields a system
that can say "I was allowed to do this" and cannot say "it worked".

---

## 4. Effect classes and their gates

"Guardrail" is not a property of a system; it is a property of an effect. Six classes cover ordinary work,
and the gate is different in each.

| Class | Example | Evidence that counts | Gate | Blast radius |
|---|---|---|---|---|
| **read** | look up a record | query log | none; a rate limit | none |
| **write, internal** | update own state | before/after snapshot | review if shared | one record |
| **write, external** | send mail, file a report, call an API | provider id / receipt | gate + allowlist | one recipient or one filing |
| **spend** | pay, refund, book | transaction id + amount | budget + gate | the amount, up to the budget |
| **irreversible** | delete, publish, terminate | there is no receipt that undoes it | two people, always | unbounded |
| **advisory** | recommend, draft | nothing — it is speech | labelled as a draft | none, if labelled |

Two rules follow, and they are the whole of "authority, not intelligence":

1. **A perfect agent with an irreversible authority is dangerous; a random agent with read-only authority is
   not.** The class, not the model, decides the gate.
2. **Blast radius is the buyer's number.** Not "how many guardrails", but "the largest single harm possible
   without a person": one record, one recipient, one amount, or unbounded.

### 4.1 What never counts as evidence

- the agent's own report that it succeeded,
- a screenshot of the agent's own interface,
- a "success" status from the same system that performed the action,
- a plan, a promise, or an estimate.

These are all self-report in different clothes. The rule is one sentence: **an effect is observed only from
somewhere the agent does not control.**

---

## 5. Evidence by effect type

| Effect | The receipt | Where it lives | What a failure looks like |
|---|---|---|---|
| mail sent | provider message id | mail provider | "sent" but no id: it was queued, not delivered |
| report filed | authority's acknowledgement | the authority | a PDF in a folder is not a filing |
| money moved | transaction id + amount | bank or ledger | "paid" from the system that asked for payment |
| record changed | before/after snapshot | the store | the agent's description of the change |
| page published | URL + fetch of the published bytes | the live URL | a local preview |
| build run | CI run id + artefact hash | CI | a local exit code |

The pattern: **each effect class has exactly one receipt type that means something, and the system must be
built to keep it.** A case file without receipts is a narrative.

---

## 6. When per-item verification is impossible: sampling

Code can test every unit cheaply. Work cannot: you cannot verify ten thousand refunds one by one, and the
outcome of most work arrives late or never. So the honest general method is **sampling**, and it has to be as
specified as a test:

| Parameter | Question | Example |
|---|---|---|
| population | which cases are in scope | all refunds above 50 € in the quarter |
| sample | how many, chosen how | 300, random, including every irreversible case |
| criterion | what counts as wrong | amount mismatch, missing receipt, wrong recipient |
| inspector | who, and are they independent | a second person or an external audit, never the producer |
| result | defect rate with its interval | 2 of 300 = 0.7 %, 95 % CI 0.1–2.4 % |
| action | what happens at the threshold | above 1 %: stop the class until the cause is fixed |

**The one number worth memorising:** if you find no defects in a sample of *n*, the 95 % upper bound on the
defect rate is about *3/n*. So "we saw none" only means "fewer than 1 in 100" when you looked at **300**
cases. A sample of 30 proves only "fewer than 1 in 10" — which is not a claim anyone can sell.

Sampling has a blind spot worth stating: it measures the cases you can recognise as wrong. A failure mode
nobody has a criterion for is invisible at every sample size.

---

## 7. Where the human looks

Three places, always — the same three as in the code companion, because they are properties of
responsibility, not of artefacts:

1. **before anything irreversible** — forever, without exception, and preferably two people;
2. **where the request is ambiguous** — the only place where a person's time produces something the machine
   cannot: what was meant;
3. **when a rule is departed from** — every deviation is a signal, including a correct one.

And what they must see is not a log. A log is hundreds of lines and a person is bad at it. They must see
three lines: **the claim, the falsifier, the evidence** — with the evidence pointing at a receipt the
producer does not control.

Two measures tell whether this is real, and both are uncomfortable because they measure the operator:

- **rejection rate per gate** — zero refusals in a quarter means the gate is a signature routine;
- **reading time** — the interval between the case being shown and the answer being recorded. A median of a
  few seconds means the falsifier was not read.

---

## 8. Where agentic·os answers — a scorecard for work

Legend: **in force** (a mechanism exists and breaks when violated) · **specified** (a decision exists, the
mechanism does not) · **absent** · **violated** · **out of scope**.

| # | Claim | Mechanism today | Status |
|---|---|---|---|
| 1 | The request is captured verbatim before anything is planned | the turn record, sessions | **in force** |
| 2 | Every action's authority is declared and enforced | `AutonomyPolicy`, `EgressPolicy` + gateway, `ApprovalPolicy` — three policies, no single authority type | **specified** |
| 3 | The effect is observed from outside the agent | the system observes *itself* (`ContextSmokeTest`, `/process`); there is no receipt per external effect | **absent** |
| 4 | Every action is reversible, or signed as not | undo paths in the attestation, the kill switch; no undo for sent mail | **specified** |
| 5 | The outcome is measured, not the activity | nothing measures whether a case achieved its purpose | **absent** |
| 6 | Someone independent checks a sample | a person signs irreversible cases; no sampling exists | **specified** |
| 7 | The case is reproducible after the fact | attestation + ledger + `/trace` | **in force** |

**The tally, stated plainly: 2 in force, 3 specified, 2 absent.** The two in force are the two ends — the
request and the record. That is exactly what a system built to *record* work looks like: it remembers
faithfully and does not yet verify that anything worked.

**Where the product's advantage is.** Not "the work is correct" — nobody can claim that. Two properties:

1. **Every claim has a place to live.** A rule with an id, a level, a verifier and a document; a gate that
   refuses a rule whose verifier does not exist. That structure is what makes an honesty claim auditable
   rather than rhetorical.
2. **The case can show its own birth.** Five trace layers, and gaps shown as gaps. A system that displays
   where it does not know is structurally different from one that displays only what it knows.

---

## 9. The other two rows, per work type

| Row | Has today | Missing | Owner | Price |
|---|---|---|---|---|
| **Mechanism** | policy per tool, approval gate, kill switch, attestation | one `Authority` type per action; a receipt per external effect; an outcome measure | engineering | 3–5 days |
| **Responsibility** | claim · evidence · falsifier · reversibility · residual; two signers for irreversible | an executable falsifier; a rejection rate; reading time as a number | whoever signs | 2 days + a habit |
| **Signal** | `/process` buckets, `/attention` queue, `/ops` | a per-case defect rate from a sample; the blast-radius number | product | 1 day, once receipts exist |

Three rules that keep the rows apart:

1. A row may be counted once. A mechanism is not evidence of responsibility; a signal is not evidence of a
   mechanism.
2. No count without a denominator. "16 active guardrails" is not a number; "the largest harm possible without
   a person is one refund of up to 2 000 €" is.
3. Removal has an owner. A rule that has not fired in N weeks is a removal candidate, asked at every release.
   Without this, layers accumulate the way sediment does: adding is anonymous, removing is personal.

---

## 10. The stakeholder map, for work

| Group | Asks | Needs | Artefact | What destroys trust |
|---|---|---|---|---|
| **the operator** | "does it do the job" | not to redo the work | outcome record, undo | an approval they did not understand |
| **the team lead** | "who is accountable per case" | a name against a case | case file §2.1 | an anonymous queue |
| **security** | "what left the system" | to audit egress | egress log + allowlist | a claim of sandboxing without a log |
| **legal / compliance** | "can you show the decision" | a document per obligation | case file + attestation | a framework instead of a record |
| **procurement** | "how bad can one mistake be" | blast radius + defect rate | §4 + §6 | a count with no denominator |
| **finance** | "what did this cost" | spend per case, per class | cost ledger | an average with no tail |
| **the board** | "is the risk bounded" | a name and a bound | named responsibility, incident log | an assurance document listing only successes |
| **the auditor** | "can I re-check a case" | reproducibility | §3 rung 7 | a record that cannot be replayed |
| **the agent's engineer** | "is my own judgment drifting" | a number that argues with them | defect rate by discovery site | a dashboard that only goes up |

Four of these stall an adoption on their own and are never satisfied by a demo: security needs the log more
than the policy, legal needs one artefact per obligation, procurement needs the limits before the features,
and the board needs a name rather than a mechanism.

---

## 11. What this does not solve

1. **Ambiguous intent.** The system can capture the request; it cannot know what was meant. Rung 1 records
   the ambiguity rather than resolving it.
2. **Unobservable outcomes.** Some purposes have no measurable result, or the result arrives a year later.
   Rung 5 is then honestly absent, not simulated.
3. **Sampling's blind spot.** A sample measures what you can recognise as wrong; a failure mode without a
   criterion is invisible at every size.
4. **The adversarial operator.** A person who approves in bad faith defeats the human gate. The attestation
   makes refusal *possible*, never *certain*.
5. **Source access.** Whoever can change the policies, the ledger or the receipts can rewrite the truth. This
   document assumes the system is not already compromised.
6. **Delegated authority chains.** When an agent hires an agent, the case splits; the current model has one
   owner per case and no theory of sub-contracting.
7. **Liability.** No artefact assigns legal responsibility. Only a contract, an insurer and a regulator do.

---

## 12. Order of work, with prices

Cheapest first; each unlocks the row above it.

| # | Work | Price | Unlocks |
|---|---|---|---|
| 1 | One `Authority` type per action, checked at tool registration | 1–2 d | rung 2 leaves "specified"; blast radius becomes computable |
| 2 | One receipt per external effect class (start with mail and money) | 2 d | rung 3; the first honest evidence of effect |
| 3 | Rejection rate and reading time per gate | 0.5 d | responsibility row becomes a number |
| 4 | Outcome field on a case, measured by a job, not by the agent | 1 d | rung 5 for one work type |
| 5 | Sample audit with a published rate and interval | 1 d + a habit | rung 6 |

**Kill criterion:** if after (2) the receipts cannot be produced for a full week of running, the work type is
not ready to be automated — the system is recording intent, not effect.

**What not to do:** add guardrails (name the authority instead); build a dashboard before the denominator;
rename a human judgment as a mechanism.

---

## 13. Appendix A — the same words, two levels

| Code companion | Here | Why the word changes |
|---|---|---|
| test | receipt | a test proves behaviour; a receipt proves an effect |
| commit | case | a case has a request and an outcome; a commit has neither |
| diff | action log | the diff shows what changed in a file; the log shows what was done to the world |
| mutant | injected fault | the same idea — does the check notice — applied to a case |
| TLA+ invariant | policy invariant | the model of what must never happen, above the code |
| coverage | sample rate | what share of the population was looked at |
| flaky test | ambiguous case | a check that cannot decide is not a check |
| code review | gate | a person deciding, shown claim and evidence |
| build | run | one execution of the work, with its own authority |

## Appendix B — the seven questions, one line each

1. **Did it do what I asked?** You can show the request verbatim (rung 1); you cannot show it understood it.
2. **How do I know it didn't do something else?** Because the authority was declared and the action log is
   complete — not because the model is trustworthy.
3. **Who answers if it is wrong?** A named person per case, with what they were shown preserved (ADR-0016).
4. **What did it cost?** The blast radius of one mistake: one record, one recipient, one amount, or unbounded.
5. **Can I undo it?** For every class except irreversible; irreversible needs two people before, not after.
6. **Where must a person look?** Before anything irreversible, where the request is ambiguous, and whenever a
   rule is departed from — and they see three lines, not a log.
7. **How do I know the whole thing is working?** A defect rate from a sample with its interval, published with
   the sample size — or an honest statement that no sample exists yet.
