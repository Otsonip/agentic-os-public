#!/usr/bin/env python3
"""Which manual page owns a file? Answers the question that makes the area split worth doing.

    python tools/area.py --for app/render/UiJudge.java      -> surfaces
    python tools/area.py --changed                          -> every area touched since HEAD

The mapping is the contract: if a change lands in a path no area owns, that is a hole in the split, not
an excuse to update everything.
"""
import argparse
import subprocess
import sys
from pathlib import Path

# One owner per path prefix. Order matters: the first match wins, so the most specific prefix goes first.
OWNERS = [
    ("app/src/main/java/fi/otsonip/agentic/app/agent/Tools.java", "tools"),
    ("app/src/main/java/fi/otsonip/agentic/app/agent/", "chat"),
    ("app/src/main/java/fi/otsonip/agentic/app/render/", "surfaces"),
    ("app/src/main/java/fi/otsonip/agentic/app/ops/", "context"),
    ("app/src/main/java/fi/otsonip/agentic/app/report/", "reports"),
    ("app/src/main/java/fi/otsonip/agentic/app/integration/", "egress"),
    ("app/src/main/java/fi/otsonip/agentic/app/delegate/", "agents"),
    ("app/src/main/java/fi/otsonip/agentic/app/coord/", "agents"),
    ("app/src/main/java/fi/otsonip/agentic/app/memory/", "sessions"),
    ("app/src/main/java/fi/otsonip/agentic/app/web/ChatController.java", "chat"),
    ("app/src/main/java/fi/otsonip/agentic/app/web/SessionsController.java", "sessions"),
    ("app/src/main/java/fi/otsonip/agentic/app/web/ContextController.java", "context"),
    ("app/src/main/java/fi/otsonip/agentic/app/web/", "chat"),
    ("app/src/main/resources/templates/chat", "chat"),
    ("app/src/main/resources/templates/sessions", "sessions"),
    ("app/src/main/resources/templates/context", "context"),
    ("app/src/main/resources/templates/report", "reports"),
    ("app/src/main/resources/templates/agents", "agents"),
    ("app/src/main/resources/templates/network", "egress"),
    ("app/src/main/resources/static/app.css", "surfaces"),
    ("core/src/main/java/fi/otsonip/agentic/core/protocol/", "surfaces"),
    ("core/src/main/java/fi/otsonip/agentic/core/registry/", "surfaces"),
    ("core/src/main/java/fi/otsonip/agentic/core/gen/", "surfaces"),
    ("core/src/main/java/fi/otsonip/agentic/core/egress/", "egress"),
    ("core/src/main/java/fi/otsonip/agentic/core/sandbox/", "sandbox"),
    ("core/src/main/java/fi/otsonip/agentic/core/tool/", "tools"),
    ("core/src/main/java/fi/otsonip/agentic/core/skill/", "tools"),
    ("core/src/main/java/fi/otsonip/agentic/core/memory/", "sessions"),
    ("core/src/main/java/fi/otsonip/agentic/core/graph/", "surfaces"),
    ("gateway/", "egress"),
    ("docs/", "docs"),
    ("README.md", "docs"),
    ("LICENSE", "docs"),
    ("THIRD-PARTY-LICENSES.md", "docs"),
    ("docs/manual/", "docs"),
    ("brand/", "docs"),
    ("skills/", "tools"),
    ("sandbox/", "sandbox"),
]

PAGES = {name: f"docs/manual/en/areas/{name}.md" for name in
         {"chat", "surfaces", "context", "sessions", "egress", "sandbox", "tools", "agents", "reports", "docs"}}


def owner(path: str) -> str | None:
    p = path.replace("\\", "/")
    for prefix, area in OWNERS:
        if p.startswith(prefix):
            return area
    return None


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--for", dest="one")
    ap.add_argument("--changed", action="store_true")
    args = ap.parse_args()

    if args.one:
        print(owner(args.one) or "UNOWNED")
        return 0 if owner(args.one) else 1

    if args.changed:
        try:
            out = subprocess.run(["git", "diff", "--name-only", "HEAD"],
                                 capture_output=True, text=True, check=True).stdout
        except subprocess.CalledProcessError as e:
            print("could not read git diff:", e, file=sys.stderr)
            return 1
        areas, holes = {}, []
        for line in out.splitlines():
            if not line.strip():
                continue
            a = owner(line)
            if a is None:
                holes.append(line)
            else:
                areas.setdefault(a, []).append(line)
        for a, files in sorted(areas.items()):
            print(f"{a:10s} -> {PAGES[a]}  ({len(files)} file(s))")
        for h in holes:
            print(f"UNOWNED   {h}  (needs a row in tools/area.py)")
        return 0 if not holes else 1

    ap.print_help()
    return 2


if __name__ == "__main__":
    sys.exit(main())
