# Quality: how correctness is argued here

This chapter is the honest part. It says what is tested, what is not, and what the project does when
it does not know. It is written in the same spirit as the code: **an unproven claim is a lie with
better grammar.**

## 1. The evidence rule

Three kinds of evidence are accepted for "this works":

1. **A test** that fails when the behaviour is removed. Not a test that calls the same code the
   implementation calls and agrees with it.
2. **An observation in the running program**, recorded with the numbers (a log line, an HTTP body, a
   screenshot). "It seemed to work" is not evidence.
3. **A browser check** when the claim is about what a person sees, because an HTTP 200 cannot see a
   button that is white text on a white pill — twice this project shipped exactly that defect and only
   a screenshot caught it.

Everything else is a plan, and plans are marked as such in the repository.

## 2. What runs on every change

| Gate | Command | What it refuses |
|---|---|---|
| Unit + integration tests | `mvn -q test` | any red test; 488 at the time of writing |
| Evaluation (real model) | `mvn test -Dgroups=eval -Dtest.excludedGroups=` | a model behaviour claim that does not hold 3/3 |
| Documentation contract | `python tools/docs_check.py` | missing headers, broken links, orphan docs, ADR collisions, Cyrillic homoglyphs, broken tables, unknown FR states, a bug fix that does not name its test |
| Decision registry | `python tools/decisions.py --check` | a stale `decisions.json` (byte-hashed) |
| Criteria coverage | `python tools/criteria_check.py` | a use-case criterion with no owner (reported, in `--strict` it fails) |
| Browser checks | `node tools/trace-click-check.mjs`, `continuity-check.mjs`, `voice-check.mjs`, `sessions-measure.mjs` | a page that is wrong in a way only a browser can see |

The eval group is separate on purpose: `mvn test` is hermetic and must keep working with no API key.
A model claim is only marked done after three runs, because one lucky answer is not a behaviour.

## 3. Test names are claims

Tests here are named after the claim, not after the class:

- `aFinishedStepLeavesAnArtifactAndTheSecondRunVersionsIt`
- `theKillSwitchStopsTheRunsThatAreStillGoingAndIsABrakeNotACrash`
- `rejectingTheCardLeavesNoHalfFinishedWork`
- `aQuoteInATaskCannotBreakTheFrame`

If a test name needs "work" in it, the test is probably testing that the code ran.

## 4. Where the tests live, and why there

- `core/src/test` — engines, stores, policies. No Spring, no HTTP, no real clock: `AgentRegistry`
  takes a `LongSupplier`, so "an agent goes GONE" is a test that moves a number, not a thread that
  sleeps for two minutes.
- `app/src/test` — the loop, the controllers, rendering. Spring only where the web layer *is* the
  claim (page tests, controller tests).
- `tools/*.mjs` — the browser checks above.
- `tools/*.py` — the repository gates.

## 5. What the tests caught that code review did not

Worth writing down, because it is the argument for the whole apparatus:

| Defect | Caught by |
|---|---|
| Every POST redirected to `/login` (CSRF handler mismatch) | a browser check, because curl saw 200 |
| `'Aja nyt'` rendered as white text on a white pill | a screenshot; the DOM test passed |
| A six-column table wrapped inside a four-column grid | a screenshot |
| A workflow whose steps were all `any` produced zero workers and reported `{pending=1}` | writing a test for the scheduler |
| A test that accepted 3 s where the criterion promised 250 ms | tightening the test to the criterion |
| Prompt allowed an answer to end without a question (eval 2/3) | the eval, then a prompt fix to 3/3 |
| `window.speechSynthesis` silently ignores assignment (getter, no setter) | a browser check failing with an empty list and no error |

## 6. Known gaps — 2026-12-06

These are the claims that do **not** have evidence yet. They are listed here rather than omitted,
because a documentation set that only lists successes is marketing.

1. **POST endpoints behind login.** Takeover, hand-back, kill switch, share creation, artifact
   run/delete, agent move/retire, delegation and the approval card are covered at the service layer,
   but the HTTP paths have not been exercised with an authenticated session. Anonymous calls return
   302 (redirect to login), not 403.
2. **Voice latency.** `tools/voice-check.mjs` runs a real Chrome with a stubbed recogniser (there is
   no microphone in the build environment). The wiring is proven; "speech → transcript in under 1 s"
   is unmeasured on real hardware.
3. **An alert actually firing in production.** The rules are tested in isolation; a live GONE agent
   takes ten minutes and a blocked run cannot be forced with the stub model, so the only live check
   so far is the empty state (`[]` and "No alerts").
4. **A real model in the chat UI.** Screenshots in the manual were taken with the deterministic stub,
   because the development key used for those runs returns `403 FORBIDDEN`. Streaming, tools and
   surfaces are exercised, but the *prose quality* of a real provider is not part of these captures.
5. **Stereo output on glasses (FR-0010).** The SBS renderer and the density server exist; the device
   check is outstanding.
6. **Trace page runtime wiring (FR-0008).** Slices, lenses and export are done; the page's live
   connection to a running workflow is not.
7. **Multi-user sharing.** `ShareService` proves the authority rule; two humans looking at one view at
   the same time (E-01's real scenario) is tested at the service level only.

## 7. What "done" means in this repository

A work item is done when all four are true:

1. the code exists and the test that would fail without it exists;
2. the documentation that describes it is updated (the gate checks the shape, a human checks the
   truth);
3. the claim has been observed at least once outside the test (a run, a screenshot, a log line);
4. anything that remains unproven is written down in this chapter or in `HANDOFF-NEXT.md`.

The last point is not bureaucracy. Three times during the build, a feature looked finished and the
"unproven" note was the thing that later prevented a false claim.
