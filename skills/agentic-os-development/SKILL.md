---
name: agentic-os-development
description: Use when changing agentic-os code. Test gate, one work one commit, AgentService rule.
tags: [java, maven, tests, git]
---

# agentic-os — changing the code

## The gates, in order

1. `mvn -B -q test` — the whole suite, not the class you touched.
2. `python tools/docs_check.py` — must say `OK` (one known warning about `building` rows is fine).
3. `python tools/decisions.py` — regenerate decisions before touching `docs/FEATURES.md`.

Never mark a feature shipped without a test or an observed screen. "It compiles" is not evidence.

## One work = one commit

A commit names the thing it changes and says *why* in the body, with the measured number that proves it
(tests count, a log line, a screenshot path). Do not bundle an unrelated fix into a feature commit even
when it is two lines.

## The AgentService rule

`AgentService.java` is the loop everything depends on. Do not touch it without explicit permission, and
when permission is given, change one thing and prove it with a test that would fail without the change.

## Traps that have bitten

- Surefire counts differ per run if you glob `*/target` and skip a module — count from every `*.txt`.
- Tests that assert on map iteration order flake: `Surface` copies its components into an unordered map.
- A test that reads a counter updated on another thread needs to await it, not assert immediately.
- CRLF: files written on Windows are normalised by git; tests comparing exact bytes must normalise too.

