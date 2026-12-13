"""Where a language lives: the directory, never the file name.

Two rules, cheap to check and expensive to get wrong:

1. a file name never carries a language suffix (`.fi.md`, `-fin`, `_en`) -- links break and diffs stop
   pairing;
2. every page under `docs/manual/<lang>/` exists under `docs/manual/en/` too: English is the source, other
   languages are translations of it, not orphan pages.

Exit code 1 when a rule is broken, so it can run in the same breath as docs_check.
"""

import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SUFFIX = re.compile(r"\.(fi|fin|en|sv)\.(md|html|txt)$", re.I)
LANGS = ("en",)


def tracked():
    out = subprocess.run(["git", "ls-files"], cwd=ROOT, capture_output=True, text=True, check=True).stdout
    return out.splitlines()


def main():
    problems = []

    for rel in tracked():
        if SUFFIX.search(rel):
            problems.append(f"{rel}: the language belongs in the directory, not in the name")

    manual = ROOT / "docs" / "manual"
    if manual.is_dir():
        source = manual / "en"
        pages = {p.relative_to(source) for p in source.rglob("*.md")} if source.is_dir() else set()
        for lang_dir in sorted(p for p in manual.iterdir() if p.is_dir() and p.name != "en"):
            for page in sorted(lang_dir.rglob("*.md")):
                if page.relative_to(lang_dir) not in pages:
                    problems.append(f"{page.relative_to(ROOT)}: no English source page of that name "
                                    f"({len(pages)} pages exist under docs/manual/en)")

    for p in problems:
        print("LAYOUT", p)
    print(f"{len(problems)} problem(s); manual pages in English: "
          f"{len(set((manual / 'en').rglob('*.md'))) if (manual / 'en').is_dir() else 0}")
    sys.exit(1 if problems else 0)


if __name__ == "__main__":
    main()
