#!/usr/bin/env python3
"""The manual's index and its pages must agree — checked, not remembered.

    python tools/manual_check.py            # every mismatch, one per line
    python tools/manual_check.py --quiet    # exit status only (for a gate)

Why this exists: splitting the manual into area pages made the index a second copy of the truth.
Every section someone adds by hand is a chance to add it to one file and not the other, or to link an
anchor that a renderer will not produce. Both are invisible in a Markdown diff and both break a reader
who clicks.

What it checks:
  1. every `## 4.N Title` in areas/*.md has a link in 03-features.md, and every link has a section,
  2. the anchor in the link is the one the renderer will make from the title,
  3. section numbers are unique across all pages,
  4. every area page is named in areas/README.md.
"""
import argparse
import re
import sys
import unicodedata
from pathlib import Path

MANUAL = Path("docs/manual/en")
INDEX = MANUAL / "03-features.md"
AREAS = MANUAL / "areas"

HEADING = re.compile(r"^##\s+(4\.\d+)\s+(.+?)\s*$")
LINK = re.compile(r"^\s*-\s+\[(4\.\d+)[^\]]*\]\(areas/([a-z]+)\.md#([^)]+)\)")


def slug(text: str) -> str:
    """GitHub's rule: lowercase, drop punctuation (a dot too), spaces become hyphens.

    "4.1 Registry: agents" -> "41-registry-agents": the number keeps its digits and loses the dot,
    which is why a hand-written anchor so often looks right and does not work.
    """
    text = unicodedata.normalize("NFKD", text).lower()
    text = "".join(c for c in text if c.isalnum() or c in " -.")
    text = text.replace(".", "")
    return text.strip().replace(" ", "-")


def sections():
    """[(number, title, page, anchor)] from the pages themselves."""
    out = []
    for page in sorted(AREAS.glob("*.md")):
        for line in page.read_text(encoding="utf-8").splitlines():
            m = HEADING.match(line)
            if m:
                # The anchor comes from the whole heading, number included.
                out.append((m.group(1), m.group(2).strip(), page.name,
                            slug(m.group(1) + " " + m.group(2))))
    return out


def links():
    """[(number, page, anchor)] from the index."""
    if not INDEX.is_file():
        return []
    out = []
    for line in INDEX.read_text(encoding="utf-8").splitlines():
        m = LINK.match(line)
        if m:
            out.append((m.group(1), m.group(2) + ".md", m.group(3)))
    return out


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--quiet", action="store_true")
    args = ap.parse_args()

    problems = []
    got = sections()
    want = links()

    by_number = {}
    for number, title, page, anchor in got:
        if number in by_number:
            problems.append(f"{number} appears twice: {by_number[number][1]} and {page}")
        else:
            by_number[number] = (anchor, page, title)

    indexed = {n for n, _, _ in want}
    for number, anchor, page, title in [(n, a, p, t) for (n, t, p, a) in got]:
        if number not in indexed:
            problems.append(f"{number} '{title}' is in {page} but not in the index")
        elif anchor not in {a for n, _, a in want if n == number}:
            expected = [a for n, _, a in want if n == number][0]
            problems.append(f"{number} anchor mismatch: the page makes '#{anchor}', the index links '#{expected}'")

    for number, page, anchor in want:
        if number not in by_number:
            problems.append(f"{number} is linked in the index but no page has that section ({page}#{anchor})")

    readme = (AREAS / "README.md")
    if readme.is_file():
        text = readme.read_text(encoding="utf-8")
        for page in sorted(AREAS.glob("*.md")):
            if page.name == "README.md":
                continue
            if page.name not in text:
                problems.append(f"{page.name} is not named in areas/README.md")

    if not args.quiet:
        print(f"{len(got)} sections in {len(list(AREAS.glob('*.md'))) - 1} pages, {len(want)} links in the index")
        for p in problems:
            print(f"FAIL  {p}")
        if not problems:
            print("OK — the index and the pages agree")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
