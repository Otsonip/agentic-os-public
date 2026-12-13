"""UI copy is English and comes from a bundle: no Finnish literal in a template.

A line is a problem when it carries Finnish letters and nothing that would replace the text at render time --
a `#{...}` message key, a `[[#{...}]]` inline, or a `th:text`/`th:attr` on the same line. Fallback text inside
an element that Thymeleaf always fills is not a problem: it never reaches a screen.
"""

import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
TEMPLATES = ROOT / "app" / "src" / "main" / "resources" / "templates"
FINNISH = re.compile(r"[äöÄÖ]")
REPLACED = ("#{", "[[#", "th:text", "th:attr", "th:title", "th:placeholder", "i18n")


def main():
    bad = []
    for f in sorted(TEMPLATES.glob("*.html")):
        for n, line in enumerate(f.read_text(encoding="utf-8").splitlines(), 1):
            if FINNISH.search(line) and not any(k in line for k in REPLACED):
                bad.append((f.name, n, line.strip()[:96]))
    for name, n, line in bad:
        print(f"HARDCODED {name}:{n}  {line}")
    print(f"{len(bad)} hardcoded line(s) in {len(list(TEMPLATES.glob('*.html')))} templates")
    sys.exit(1 if bad else 0)


if __name__ == "__main__":
    main()
