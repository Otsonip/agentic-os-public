# ADR-0016: an approval is a claim about evidence, so the evidence is frozen

**State:** in force 2026-12-08 — accepted by Juho; the gate now refuses an approval without a package
**Date:** 2026-12-08
**Context:** `docs/ADVERSARIES.md` (classes C and D) · `docs/AUDIT-COVERAGE.md` ("the person") ·
`docs/END-TO-END-TRACE.md` (execution and topology layers) · `ADR-0015` (attention)
**Mock:** `brand/mockups/attention-en.html`

A gate is where the product stops and a person takes responsibility. Today it records four things:

```java
public record Approval(String workflowId, String stepId, String title, String role) {}
```

So the ledger can answer *who approved, and when*. It cannot answer **what they were shown**, **what the claim
was**, **what would have made it wrong**, or **whether it can be undone**. `AUDIT-COVERAGE.md` says the same in
its own words: approvals record who and when, not how long the review took or what it covered.

The consequence is not a logging complaint. If the responsibility is real — a person, not the model, answers
for the outcome — then the thing they answered for has to exist as an object. Otherwise the approval attaches
to a memory, and a memory cannot be audited, replayed, or disputed.

The question: **what must exist at the moment of approval for the responsibility to be real rather than
declared?**

## D1. The approval binds to a frozen package, not to a screen

At the moment of approval the system freezes a package and hashes it. The approval row carries the hash:

```json
{
  "id": "att-41af-03",
  "claim": "the gateway image builds from a clean checkout",
  "evidence": [
    {"kind": "run",   "ref": "ci/2026-12-08T19:18Z", "hash": "…"},
    {"kind": "test",  "ref": "PackagingTest#theGatewayImageCopiesWhatTheBuildActuallyProduces", "hash": "…"},
    {"kind": "diff",  "ref": "a558695", "hash": "…"}
  ],
  "falsifier": "false if `rm -rf gateway/target && mvn package` leaves gateway/target/lib empty",
  "reversibility": "revert a558695; no data written",
  "residual": ["not tested on a machine without a Maven cache"],
  "producedBy": ["agent:architect-2f1c"],
  "approvedBy": "juho",
  "hash": "sha256:6c1f…"
}
```

Five fields are mandatory: **claim**, **evidence**, **falsifier**, **reversibility**, **residual**. A gate that
receives an approval without a complete package refuses it. `/ops` gains a row; `AUDIT-COVERAGE.md` gains an
answer where it now says "cannot".

## D2. Evidence must come from a source the producer does not control

This is the rule the Deceiver class exists for. A model can describe what it did; it must not be the author of
the proof that it did it. Evidence ids therefore point at things generated elsewhere: the ledger, a test run,
`git archive`, the egress log, a file hash. An evidence item whose source is the same process that produced the
claim is refused as evidence — it is a quote, not a proof.

## D3. The falsifier is not a summary, it is the question the approver would ask

Every claim states what would make it false, in one sentence, in terms that can be checked. This is the one
field a person reads when they have thirty seconds: not "what was done", but **"what would make this wrong"**.
A package whose falsifier is empty or tautological ("false if the code is broken") fails the gate.

The Falsifier is also the bridge to `ADVERSARIES.md` class C: the Confabulator's metric is *how many of its
claims the gate rejects*, and it can only be computed if every claim carries the question that rejects it.

## D4. Reversibility decides how much responsibility is being asked for

`reversibility` is one of: an undo path (a command, a version, a revert), or the word **irreversible** with the
reason. An irreversible action needs two people, and the second one sees the same package — not a summary of it.
This is the only place where the product asks two humans for one decision; everything else is one.

A guardrail that cannot be undone is measured differently: not "was it caught" but "how many irreversible
actions exist at all". That number appears on `/ops`.

## D5. Residual is where honesty is enforced

`residual` lists what was **not** checked. It is mandatory and may not be empty: "nothing" is not an answer a
reviewer can trust, and a system that always claims completeness teaches people to stop reading. The Health
lens of `END-TO-END-TRACE.md` counts the residual items per stage; a stage whose residual list only grows is a
stage that is drifting.

## D6. What this does not do

It does not make the model responsible, and it does not create understanding. It makes the **claim of
understanding checkable**: what was shown, what would have refuted it, what cannot be undone, and what was not
looked at. The responsibility stays where it already is — with the person — but it now attaches to an object
that can be read later by someone who was not there.

## Consequences

- `Approval` gains a package (or a hash plus a stored package); `WorkflowService.approve` refuses without it.
- The ledger gains `kind=attestation` with `refs.hash`; no new table.
- The attention page renders claim, evidence, falsifier, undo, residual — five blocks, in that order, because
  that is the order a person needs them in.
- Three tests, all of which must fail on the current code: approval without a package is refused; an evidence
  id that does not exist is refused; a falsifier left empty is refused.
- `AUDIT-COVERAGE.md` §"The person" gains the answer it currently cannot give.

## How many people sign

The package says what was approved against; it does not say how many people have to answer for it. That is an
operating decision and it is a setting, `agentic.approval.signers` (environment `AGENTIC_APPROVAL_SIGNERS`):

| Value | For | What it means |
|---|---|---|
| `2` (default) | a team | an irreversible act takes effect only after two **distinct** people sign the same package hash |
| `1` | a single operator | one signature opens any gate; recorded as such in the ledger, so it is visible rather than implied |

The number applies to **irreversible** acts only — a reversible step needs one signature at any setting, because
asking three people to approve writing a draft is theatre. The count is of distinct people: a second signature
with a name already on the package is one signature, whatever the capitalisation. Values outside `1..9` stop the
application at startup, because a gate nobody can open is a wall with a form on it.

Every attempt is a ledger row: `kind=attestation`, `outcome=sign` while the gate is still closed, `outcome=approve`
when it opens, with `policy=N` and `signers=a+b` in the refs. Without those two fields "approved" is a fact whose
standard is unknown, and a later auditor cannot tell a two-person decision from one person clicking twice.

**What this does not solve.** A person who signs without reading defeats any number: the setting changes how many
signatures are collected, not whether they mean anything. Rejection rate and reading time are the numbers that
would show it, and neither is recorded yet (`docs/AUDIT-COVERAGE.md`).
