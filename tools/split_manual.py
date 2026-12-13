#!/usr/bin/env python3
"""Work out how docs/manual/en/03-features.md splits into area pages — then, with --apply, do it.

    python tools/split_manual.py            # dry run: every section, its area, the resulting sizes
    python tools/split_manual.py --apply    # write areas/*.md and leave 03-features.md as an index

Why a script and not a hand edit: 1 500 lines of sections moved by hand loses anchors, and an anchor is
what the register and the gates point at. The mapping is explicit and reviewable; the move is mechanical.
"""
import argparse
import re
import sys
from collections import OrderedDict
from pathlib import Path

MANUAL = Path("docs/manual/en")
SOURCE = MANUAL / "03-features.md"
AREAS_DIR = MANUAL / "areas"

# Section title keyword -> area. First match wins, so the specific words come first.
RULES = [
    (r"\bsandbox|container|deps|riippuvuus|docker", "sandbox"),
    (r"\begress|gateway|broker|integration|network|verkko", "egress"),
    (r"\bsession|rehydrat|transcript|sessio", "sessions"),
    (r"\bcontext|compact|tiivist|budget|token", "context"),
    (r"\breport|raport|work queue|jono", "reports"),
    (r"\bagent|delegat|presence|coordination", "agents"),
    (r"\btool|skill|työkalu|catalog|katalogi", "tools"),
    (r"\bui|surface|näkym|component|komponentti|lua|judge|render", "surfaces"),
    (r"\bchat|stream|message|viesti", "chat"),
]

HEAD = re.compile(r"^###\s+(4\.\d+)\s+(.*)$")


EXPLICIT = {
    "4.1": "agents", "4.2": "agents", "4.3": "agents", "4.4": "agents", "4.5": "agents",
    "4.6": "reports", "4.7": "agents", "4.8": "agents", "4.9": "agents",
    "4.10": "sessions", "4.11": "chat", "4.12": "agents", "4.13": "context", "4.14": "chat",
    "4.15": "egress", "4.16": "surfaces", "4.17": "chat", "4.18": "sandbox", "4.19": "egress",
    "4.20": "docs", "4.21": "agents", "4.22": "reports", "4.23": "context", "4.24": "sessions",
    "4.25": "sandbox", "4.26": "sessions", "4.27": "tools", "4.28": "surfaces", "4.29": "sessions",
    "4.30": "tools", "4.31": "docs", "4.32": "docs", "4.33": "egress",
}


def area_for(title: str) -> str:
    low = title.lower()
    for pattern, area in RULES:
        if re.search(pattern, low):
            return area
    return "surfaces"     # the largest bucket, and the one that needs a human look if it is wrong


def sections(text: str):
    """Returns [(heading, body, area)] — the intro before the first heading is kept separately."""
    lines = text.splitlines()
    out, current, buf, intro = [], None, [], []
    for line in lines:
        m = HEAD.match(line)
        if m:
            if current:
                out.append((current, "\n".join(buf).strip()))
            elif buf:
                intro = buf[:]
            current = (m.group(1), m.group(2).strip())
            buf = []
        else:
            buf.append(line)
    if current:
        out.append((current, "\n".join(buf).strip()))
    return intro, [(f"{n} {t}", body, EXPLICIT.get(n) or area_for(t)) for (n, t), body in out]


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--apply", action="store_true")
    args = ap.parse_args()

    if not SOURCE.is_file():
        print("missing", SOURCE, file=sys.stderr)
        return 1
    text = SOURCE.read_text(encoding="utf-8")
    intro, secs = sections(text)

    grouped = OrderedDict()
    for heading, body, area in secs:
        grouped.setdefault(area, []).append((heading, body))

    print(f"{len(secs)} sections -> {len(grouped)} areas")
    for area, items in grouped.items():
        chars = sum(len(h) + len(b) for h, b in items)
        print(f"  {area:9s} {len(items):2d} sections, {chars:6d} chars -> {AREAS_DIR / (area + '.md')}")
    unplaced = [h for h, _, a in secs if not a]
    if unplaced:
        print("unplaced:", unplaced)
        return 1

    if not args.apply:
        print("\ndry run: no files written (add --apply)")
        return 0

    AREAS_DIR.mkdir(parents=True, exist_ok=True)
    for area, items in grouped.items():
        page = AREAS_DIR / f"{area}.md"
        body = "\n\n".join(f"## {h}\n\n{b}".rstrip() for h, b in items)
        page.write_text(f"""---
area: {area}
owns: {area}
---

# {area}

{body}
""", encoding="utf-8")
        print("wrote", page)

    index = ["# Features, by area", "",
             "This page is now an index. The sections live in `areas/` so that a change touches one file.",
             ""]
    for area, items in grouped.items():
        index.append(f"## {area}")
        for heading, _ in items:
            slug = re.sub(r"[^a-z0-9]+", "-", heading.lower()).strip("-")
            index.append(f"- [{heading}](areas/{area}.md#{slug})")
        index.append("")
    SOURCE.write_text("\n".join(index), encoding="utf-8")
    print("rewrote", SOURCE, "as an index")
    return 0


if __name__ == "__main__":
    sys.exit(main())
