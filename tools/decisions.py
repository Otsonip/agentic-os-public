#!/usr/bin/env python3
"""decisions.py — reads the decisions out of the documents and writes the machine view.

The truth lives in the documents (FEATURES.md §10 queue + §10.1 log, the decision tables in the plans).
This only projects them into JSON, so the UI and the tests read the same data without it being written
into a second place by hand.

Usage: python tools/decisions.py [--check]
  --check  writes nothing; compares the hash and exits 1 when it differs
"""

import hashlib
import json
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "app", "src", "main", "resources", "decisions.json")
SOURCES = [
    "docs/FEATURES.md",
    "docs/work/PLAN-TRACE.md",
    "docs/work/PLAN-3D.md",
    "docs/work/PLAN-DIGITAL-TWIN.md",
    "docs/work/PLAN-AGENT-TEAMS.md",
    "docs/work/PLAN-MISSION-CONTROL.md",
    "docs/work/PLAN-DECISION-REVIEW.md",
]

ID = re.compile(r"^(O\d{1,2}|D\d)$")


def read(rel):
    with open(os.path.join(ROOT, rel), encoding="utf-8") as f:
        return f.read()


def content_hash():
    """Hash the content, with line endings normalised to LF.

    Hashing raw bytes made the hash depend on where the repository was checked out: Windows
    (CRLF) and Linux (LF) produce different bytes for the same document, so the registry looked
    stale on one machine and current on another. The gate is about content, not about git's
    checkout settings.
    """
    h = hashlib.sha256()
    # Only the sources that exist: see present_sources(). The hash then describes this tree's documents,
    # which is what the registry in this tree was built from.
    for rel in sorted(r for r in SOURCES if os.path.exists(os.path.join(ROOT, r))):
        with open(os.path.join(ROOT, rel), "rb") as f:
            # bytes([13, 10]) rather than an escape sequence: scripted edits kept turning the
            # escape into a real line break, which is a syntax error inside a byte string.
            h.update(f.read().replace(bytes([13, 10]), bytes([10])))
    return h.hexdigest()


def cells(line):
    return [c.strip() for c in line.strip().strip("|").split("|")]


def section(text, heading):
    """Returns the text after the heading, up to the next ## heading."""
    start = text.find(heading)
    if start < 0:
        return ""
    rest = text[start + len(heading):]
    end = rest.find("\n## ")
    return rest if end < 0 else rest[:end]


def parse_queue():
    """FEATURES.md §10 — the open decisions. Columns: Topic | Question | Effect | Who."""
    text = read("docs/FEATURES.md")
    body = section(text, "## 10. Waiting for a decision") or section(text, "## 10. Odottaa päätöstä")
    out = []
    for line in body.splitlines():
        if not line.startswith("|") or line.startswith("|---") or "Asia" in line[:20]:
            continue
        c = cells(line)
        if len(c) < 4:
            continue
        rid = c[0].strip("*").strip()
        if not (ID.match(rid) or "–" in rid):
            continue
        out.append({
            "id": rid, "kind": "product", "title": c[1], "blocks": c[2],
            "state": "open", "source": "docs/FEATURES.md",
        })
    return out


def parse_log():
    """FEATURES.md §10.1 — resolved decisions. Columns: Date | ID | Choice | Reason | Who."""
    text = read("docs/FEATURES.md")
    body = section(text, "### 10.1 Decision log") or section(text, "### 10.1 Päätösloki")
    out = []
    for line in body.splitlines():
        if (not line.startswith("|") or line.startswith("|---")
                or "Päivä" in line[:20] or "| Date |" in line[:20]):
            continue
        c = cells(line)
        if len(c) < 5 or not ID.match(c[1]) and not c[1].startswith("ADR-"):
            continue
        out.append({
            "id": c[1], "kind": "architecture" if c[1].startswith("ADR-") else "product",
            "title": c[2], "why": c[3], "state": "decided", "decidedAt": c[0],
            "by": c[4], "source": "docs/FEATURES.md",
        })
    return out


def parse_options():
    """FEATURES.md §10.2 — the alternatives, where a decision had them. ID | Option | Cost | Recommended.

    This is the only source of options. A decision with no row here is a yes/no question, and the page says so
    rather than inventing a choice: an option nobody weighed is worse than none.
    """
    text = read("docs/FEATURES.md")
    body = section(text, "### 10.2 Options, where they were recorded")
    out = {}
    for line in body.splitlines():
        if not line.startswith("|") or line.startswith("|---") or "| Option" in line:
            continue
        c = cells(line)
        if len(c) < 4 or not ID.match(c[0].strip("*").strip()):
            continue
        rid = c[0].strip("*").strip()
        out.setdefault(rid, []).append({
            "label": c[1],
            "cost": c[2],
            "recommended": c[3].strip().lower() in ("chosen", "recommended", "yes", "x"),
        })
    return out


def parse_plans():
    """The Päätökset tables in the plans (Finnish working notes): # | Decision | Options | Recommendation."""
    out = []
    for rel in SOURCES[1:]:
        if not os.path.exists(os.path.join(ROOT, rel)):
            continue  # the public export has no docs/work/, and a proposal is not a document
        text = read(rel)
        for heading in re.findall(r"^## .*Päätökset.*$", text, flags=re.M):
            body = section(text, heading)
            for line in body.splitlines():
                if not line.startswith("|") or line.startswith("|---"):
                    continue
                c = cells(line)
                if len(c) < 3:
                    continue
                rid = c[0].strip("*").strip()
                if not ID.match(rid):
                    continue
                out.append({
                    "id": rid, "kind": "technical", "title": c[1],
                    # One shape for options everywhere: a plan's cell is a sentence, so it becomes a single
                    # option with no separate cost — the reader can still tell it apart from a weighed pair.
                    "options": [{"label": c[2], "cost": "", "recommended": False}],
                    "recommendation": c[3] if len(c) > 3 else "",
                    "state": "proposal", "source": rel,
                })
    return out


def present_sources():
    """The sources that exist here, in order.

    The public export has no docs/work/ (it is the live Finnish working memory), so the same script must
    run in a tree where some sources are absent: listing a file it never read would make the hash check
    fail in the public copy for a reason that has nothing to do with the documents.
    """
    present, missing = [], []
    for rel in SOURCES:
        (present if os.path.exists(os.path.join(ROOT, rel)) else missing).append(rel)
    return present, missing


def main():
    present, missing = present_sources()
    queue = parse_queue()
    log = parse_log()
    plans = parse_plans()
    options = parse_options()

    merged = {}
    # order: decided beats open, and open beats a plan's proposal
    for d in plans:
        merged[d["id"]] = d
    for d in queue:
        merged[d["id"]] = d
    for d in log:
        merged[d["id"]] = d

    # Only a decision with rows in §10.2 gets an options array; the absence of the key is the honest shape of
    # "this was a yes/no question".
    for rid, opts in options.items():
        if rid in merged:
            merged[rid]["options"] = opts

    payload = {
        "generatedAt": "2026-12-05",
        "contentHash": content_hash(),
        "sources": present,
        "counts": {
            "open": sum(1 for d in merged.values() if d["state"] == "open"),
            "decided": sum(1 for d in merged.values() if d["state"] == "decided"),
            "proposals": sum(1 for d in merged.values() if d["state"] == "proposal"),
        },
        "decisions": [merged[k] for k in sorted(merged, key=_sort_key)],
    }

    if "--check" in sys.argv:
        try:
            existing = json.load(open(OUT, encoding="utf-8"))
        except FileNotFoundError:
            print("decisions.json puuttuu — aja ilman --check")
            return 1
        if existing.get("contentHash") != payload["contentHash"]:
            print("decisions.json on vanhentunut — aja python tools/decisions.py")
            return 1
        print("ok")
        return 0

    with open(OUT, "w", encoding="utf-8", newline="\n") as f:
        json.dump(payload, f, ensure_ascii=False, indent=2)
        f.write("\n")
    if missing:
        print(f"skipped {len(missing)} source(s) not in this tree: {', '.join(missing)}")
    print(f"{len(payload['decisions'])} decisions: {payload['counts']} → {os.path.relpath(OUT, ROOT)}")
    return 0


def _sort_key(rid):
    m = re.match(r"([A-Z]+)(\d+)", rid)
    return (m.group(1), int(m.group(2))) if m else (rid, 0)


if __name__ == "__main__":
    sys.exit(main())
