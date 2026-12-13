# spec/ — the acceptance criteria and the formal model

Two different questions, two different tools:

| Question | Tool | Run |
|---|---|---|
| Does the system do what was promised? | Gherkin (Cucumber) | `mvn test` |
| Can the rules imply something impossible? | TLA+ (TLC) | `./run-tlc.sh` |

Both run against the real production code. The Gherkin steps call `core` classes directly; TLC models the
same rules independently, so there is no bug shared between the model and the code.

## Gherkin

`spec/features/*.feature` — 28 scenarios in four files:

> The source of the use cases (UC/C/V/L/E) is [`docs/USE-CASES.md`](../docs/USE-CASES.md). New feature files
> are derived from there; each scenario is one turn, not the whole story.

| File | What it locks |
|---|---|
| `ui_protocol.feature` | surface validation: unknown type, missing child, cycle, props schema, patch immutability |
| `simulation.feature` | determinism, max-plus logic, parameter sensitivity, quantile order, cycle rejection |
| `coordination.feature` | lease conflicts, shared vs. exclusive, expiry, fencing token, workflow gates |
| `sandbox.feature` | workspace scoping: traversal, absolute path, forbidden directories, size limit |

The feature files are **one copy**: Maven copies them onto the `core/src/test` classpath
(`maven-resources-plugin`, `process-test-resources`). No duplicate in the test tree.

Run:

```bash
mvn -B test        # the whole suite; the scenarios run with it
```

## TLA+

`spec/tla/Coordinator.tla` models the claim protocol: leases, fence, expiry and writing.

The invariants checked:

- **MutualExclusion** — two different owners cannot hold a live exclusive lease on the same area
- **FenceUnique** — two live leases never carry the same token
- **FenceMonotonic** — the fence counter never decreases
- **WritesWellFormed** — every write was made with a legal token
- **TypeOK** — structural integrity

The configuration (`Coordinator.cfg`) is bounded so the whole state space runs in about five seconds: two
agents, two areas, TTL 1, time 0–3, fence 1–3. Result: **4.7 M states generated, 743 k distinct, no error**.

```bash
./run-tlc.sh                 # JAVA=/path/to/java ./run-tlc.sh when java is not on PATH
```

### Does the model have teeth?

Yes, and that was checked rather than assumed. Remove the compatibility check from the `Acquire` operation
(`Compatible(a, o, m)` -> `TRUE`) and TLC finds a **MutualExclusion** violation in 26 states. The model
therefore really does prevent the bug that `ClaimRegistry` prevents — it is not an empty tautology.

### What the model does not cover

- The real-world imprecision of timeouts (the clock is monotonic in the model)
- A multi-node network — the model assumes a single source of truth, as the implementation does
- The workflow and the message bus (those are separate, simpler state machines)

## Why both

Gherkin says *that* this is how it is done, and keeps it locked against regressions. TLA+ says *that it can
never happen otherwise*, including on the paths no test reaches. Together they cover what is cheap to test
(the examples) and what is not (every intermediate state).
