#!/usr/bin/env python3
"""G1, first mechanical step: which acceptance criteria have a test behind them?

`docs/USE-CASES.md` states every case as numbered criteria `T1…Tn`. A criterion is a claim; a claim
needs an owner. This script reports, per case, how many criteria name their test (`→ …Test`), how
many are labelled `[eye]` (a human looks) or `[human]` (a human acts), and how many are
unowned. It never guesses a mapping: an unowned criterion is printed as a gap, because a criterion
that a script silently matched to the nearest test is worse than one that admits it has none.

    python tools/criteria_check.py               # report, exit 0
    python tools/criteria_check.py --strict UC-04,UC-05
                                                 # exit 1 if a listed case has unowned criteria

The exit code is the only thing a gate would read, so the report is the same in both modes.
"""
import argparse
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DOC = "docs/USE-CASES.md"

CASE = re.compile(r"^### ((?:UC|C|V|L|D|E|S)-\d{2})\b")
CRITERION = re.compile(r"^- \*\*(T\d+)\*\*\s+(.*)$")
TEST_REF = re.compile(r"→\s*[`\w./#-]*[A-Za-z][A-Za-z0-9]*Test")
# The document says `[eye]`/`[human]`; the Finnish markers are accepted because an older revision of
# USE-CASES.md used them, and a check that silently counts zero is worse than one that understands both.
HUMAN = re.compile(r"\[(eye|human|silmä|ihminen)\]")


def parse():
    """Returns [(case, [(id, text)])] in document order.

    A criterion wraps: the test reference usually sits on the continuation line, so an indented
    line that is not a new bullet belongs to the criterion above it. Reading only the first line
    is how a perfectly annotated document reports zero tests.
    """
    cases = []
    current = None
    last = None
    with open(os.path.join(ROOT, DOC), encoding="utf-8") as f:
        for raw in f:
            line = raw.rstrip("\n")
            m = CASE.match(line)
            if m:
                current = (m.group(1), [])
                cases.append(current)
                last = None
                continue
            if current is None:
                continue
            c = CRITERION.match(line)
            if c:
                last = [c.group(1), c.group(2).strip()]
                current[1].append(last)
                continue
            if last is not None and line.startswith("  ") and line.strip():
                last[1] = last[1] + " " + line.strip()
                continue
            if not line.strip():
                last = None
                continue
            last = None
    return [(name, [(cid, text) for cid, text in criteria]) for name, criteria in cases]


def classify(cases):
    rows = []
    for name, criteria in cases:
        tested = human = unowned = evals = 0
        gaps = []
        for cid, text in criteria:
            if TEST_REF.search(text):
                tested += 1
                # A class name ending in EvalTest is the only honest marker; the word
                # "eval" alone also matches ordinary prose.
                if re.search(r"\w*Eval\w*Test", text):
                    evals += 1
            elif HUMAN.search(text):
                human += 1
            else:
                unowned += 1
                gaps.append(cid)
        rows.append({"case": name, "total": len(criteria), "tested": tested, "evals": evals,
                     "human": human, "unowned": unowned, "gaps": gaps})
    return rows


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--strict", default="",
                    help="comma-separated case ids that must have no unowned criteria")
    args = ap.parse_args()
    strict = {c.strip() for c in args.strict.split(",") if c.strip()}

    rows = classify(parse())
    print(f"{'case':6} {'T':>3} {'test':>5} {'human':>8} {'open':>6}  open")
    for r in rows:
        print(f"{r['case']:6} {r['total']:>3} {r['tested']:>5} {r['human']:>8} {r['unowned']:>6}  "
              + (", ".join(r["gaps"]) if r["gaps"] else "—"))

    total = sum(r["total"] for r in rows)
    tested = sum(r["tested"] for r in rows)
    evals = sum(r["evals"] for r in rows)
    human = sum(r["human"] for r in rows)
    print(f"\n{total} criteria: {tested} with a test ({evals} of them eval runs, not hermetic), "
          f"{human} with a human, {total - tested - human} without an owner")

    bad = [r for r in rows if r["case"] in strict and r["unowned"]]
    for r in bad:
        print(f"FAIL {r['case']}: {', '.join(r['gaps'])} without a test or an [eye] marker")
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
