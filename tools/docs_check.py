#!/usr/bin/env python3
"""docs_check.py — the mechanical checks for what is objectively checkable.

It does not check taste, priority, or whether a claim is good. It checks what is true or
false: a missing header field, a broken link, an orphan document, duplicate ADR numbers,
an unknown lifecycle state, homoglyphs and broken tables.

Usage:  python tools/docs_check.py        (0 = ok, 1 = errors)
"""

import os
import re
import sys
from collections import defaultdict

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DOCS = os.path.join(ROOT, "docs")

# Documents that must carry the header fields. The older base documents (BRAND, I18N, PLAN,
# PLAN-NEXT) predate this contract and are not rewritten after the fact.
CONTRACT_DOCS = [
    "PRODUCT.md", "ARCHITECTURE.md", "DEVELOPMENT.md", "OPERATING-MODEL.md",
    "FEATURES.md", "USE-CASES.md", "TRACE.md", "ENFORCEMENT.md", "SELF-DEVELOPMENT.md",
    "HANDOFF.md",
    "work/PLAN-TRACE.md", "work/PLAN-3D.md",
    "work/PLAN-VERSION-GAPS.md", "work/PLAN-DIGITAL-TWIN.md", "work/PLAN-AGENT-TEAMS.md",
    "work/PLAN-MISSION-CONTROL.md", "work/PLAN-DECISION-REVIEW.md",
    "work/HANDOFF-TRACE.md", "work/HANDOFF-3D.md", "work/HANDOFF-DECISION-REVIEW.md",
]
LEGACY_DOCS = {"BRAND.md", "I18N.md", "PLAN.md", "PLAN-NEXT.md", "PLAN-GENERATIVE-UI.md"}

# ADR numbers that are reserved on purpose but not written yet.
RESERVED_ADRS = {"0017", "0018", "0019", "0020", "0021"}  # proposed in docs/work/PLAN-DOCS-DIVISION.md: monorepo layout, memory
# substrate — reserved so the planning notes can name them before they are written

STATES = ["raw", "triaged", "shaped", "validated", "specced", "prototyped", "review",
          "approved", "planned", "building", "gated", "shipped",
          "parked", "rejected", "duplicate", "superseded", "merged"]

BAD_CHARS = {
    "\u0430": "а (kyrillinen a)", "\u0435": "е (kyrillinen e)", "\u043e": "о (kyrillinen o)",
    "\u0440": "р (kyrillinen r)", "\u0441": "с (kyrillinen s)", "\u0443": "у (kyrillinen y)",
    "\uff0c": "， (full-width pilkku)", "\uff1a": "： (full-width kaksoispiste)",
    "\uff1b": "； (full-width puolipiste)", "\u30fb": "・ (katakana-piste)",
}

errors = []
warnings = []


def err(path, msg):
    errors.append(f"{path}: {msg}")


def warn(path, msg):
    warnings.append(f"{path}: {msg}")


def read(rel):
    with open(os.path.join(ROOT, rel), encoding="utf-8") as f:
        return f.read()


def sans_code(text):
    """Removes ``` blocks: an example is not the structure of the document."""
    out, fenced = [], False
    for line in text.splitlines():
        if line.strip().startswith("```"):
            fenced = not fenced
            continue
        if not fenced:
            out.append(line)
    return "\n".join(out)


def check_headers():
    for name in CONTRACT_DOCS:
        rel = f"docs/{name}"
        if not os.path.exists(os.path.join(ROOT, rel)):
            err(rel, "dokumentti puuttuu (CONTRACT_DOCS-listassa)")
            continue
        head = "\n".join(read(rel).splitlines()[:10])
        if name.startswith("ADR-") and "**Tila:**" not in head:
            err(rel, "the ADR is missing **State:**")
        if not any(marker in head for marker in ("**Päivä:**", "**Date:**")) and not name.startswith("ADR-"):
            err(rel, "header is missing **Date:** (or the legacy **Päivä:**)")


def check_links():
    for base, rel in all_pages():
        text = read(rel)
        for m in re.finditer(r"\]\(([^)\s]+)\)", text):
            target = m.group(1)
            if target.startswith(("http://", "https://", "mailto:", "#")):
                continue
            target = target.split("#", 1)[0]
            if not target.endswith(".md"):
                continue
            resolved = os.path.normpath(os.path.join(ROOT, base, target))
            if not os.path.exists(resolved):
                err(rel, f"broken link: {target}")


def check_orphans():
    entry = read("docs/HANDOFF.md") + read("README.md")
    for name in sorted(os.listdir(DOCS)):
        if not name.endswith(".md") or name in LEGACY_DOCS or name == "HANDOFF.md":
            continue
        if name not in entry:
            err(f"docs/{name}", "orphan: no link from HANDOFF.md or README.md")


def check_work_index():
    """Auxiliary notes are Finnish and internal: one index names them instead of the README."""
    work = os.path.join(DOCS, "work")
    if not os.path.isdir(work):
        return
    index = "docs/work/README.md"
    if not os.path.exists(os.path.join(ROOT, index)):
        err(index, "apudokumenttien hakemistosta puuttuu indeksi")
        return
    text = read(index)
    for name in sorted(os.listdir(work)):
        if name.endswith(".md") and name != "README.md" and name not in text:
            err(f"docs/work/{name}", "not named in docs/work/README.md")


DIRS = ["docs", "docs/adr", "docs/work", "docs/archive", "docs/manual/en", "docs/manual/en/areas"]


def all_pages():
    """(base, rel) for every markdown page the contract owns."""
    for d in DIRS:
        full = os.path.join(ROOT, d)
        if not os.path.isdir(full):
            continue
        for name in sorted(os.listdir(full)):
            if name.endswith(".md"):
                yield d, f"{d}/{name}"


def check_adrs():
    seen = defaultdict(list)
    for name in sorted(os.listdir(os.path.join(DOCS, "adr"))):
        m = re.match(r"ADR-(\d{4})-(.+)\.md$", name)
        if m:
            seen[m.group(1)].append(name)
        elif name.startswith("ADR-"):
            err(f"docs/adr/{name}", "ADR-tiedoston nimi ei ole muotoa ADR-0000-slug.md")
    for num, names in seen.items():
        if len(names) > 1:
            err(f"docs/adr/{names[0]}", f"ADR-numero {num} esiintyy kahdesti: {names}")
    referenced = set()
    for base, rel in all_pages():
        referenced |= set(re.findall(r"ADR-(\d{4})", read(rel)))
    for num in sorted(referenced - set(seen) - RESERVED_ADRS):
        err("docs/", f"a reference to ADR-{num}, which neither exists nor is reserved")


def check_features():
    text = sans_code(read("docs/FEATURES.md"))
    counts = defaultdict(int)
    ids = []
    for line in text.splitlines():
        if not line.startswith("| FR-"):
            continue
        cells = [c.strip() for c in line.strip().strip("|").split("|")]
        if len(cells) < 7:
            err("docs/FEATURES.md", f"an FR row has the wrong number of columns: {line[:60]}")
            continue
        ids.append(cells[0])
        state_field = cells[6]
        state = state_field.split()[0].lower()
        # "parked (G6)" → parked; "building (toinen agentti)" → building
        if state not in STATES:
            err("docs/FEATURES.md", f"{cells[0]}: tuntematon tila '{state}'")
            continue
        counts[state] += 1
        if state in ("parked",) and "(" not in state_field:
            err("docs/FEATURES.md", f"{cells[0]}: parked without a condition or a trigger")
    if len(ids) != len(set(ids)):
        err("docs/FEATURES.md", "sama FR-id kahdesti")
    # WIP-rajat ovat neuvoja, koska niiden laskenta vaatii ihmisen ryhmittelyn (paketti ≠ rivi)
    for state, limit in (("specced", 4), ("prototyped", 2), ("building", 1)):
        if counts[state] > limit:
            warn("docs/FEATURES.md", f"{counts[state]} {state} row(s) (soft limit {limit})")


def check_unicode_and_tables():
    for name in sorted(os.listdir(DOCS)) + ["../README.md"]:
        if not name.endswith(".md"):
            continue
        rel = f"docs/{name}" if name != "../README.md" else "README.md"
        raw = read(rel)
        for ch, label in BAD_CHARS.items():
            if ch in raw:
                err(rel, f"ei-ASCII homoglyfi: {label}")
        text = sans_code(raw)
        block = []
        for ln in text.splitlines() + [""]:
            if ln.strip().startswith("|"):
                block.append(ln)
                continue
            if len(block) >= 2:
                widths = {r.count("|") - r.count("\\|") for r in block}
                if len(widths) > 1:
                    err(rel, f"the table columns do not line up: {block[0][:60]}")
            block = []


def check_bugs():
    """R-21: a bug/fix row may not be done without naming the test that proves it."""
    text = sans_code(read("docs/FEATURES.md"))
    for line in text.splitlines():
        if not line.startswith("| FR-"):
            continue
        cells = [c.strip() for c in line.strip().strip("|").split("|")]
        if len(cells) < 7 or cells[3].lower() != "bug/fix":
            continue
        state = cells[6]
        if not re.search(r"[A-Za-z][A-Za-z0-9]*Test", state):
            err("docs/FEATURES.md", cells[0] + ": bug/fix without a repro test name — '"
                + state[:40] + "' (R-21, ks. DEVELOPMENT.md §6.1)")


def check_rules():
    """R-01…: every L1/L2 rule has a verifier that exists and whose symbol is found in the file."""
    text = sans_code(read("docs/ENFORCEMENT.md"))
    seen = []
    for line in text.splitlines():
        if not line.startswith("| R-"):
            continue
        cells = [c.strip() for c in line.strip().strip("|").split("|")]
        if len(cells) != 5:
            err("docs/ENFORCEMENT.md", f"a rule row has the wrong number of columns: {line[:60]}")
            continue
        rid, _, level, guard, _ = cells
        if not re.fullmatch(r"R-\d{2}", rid):
            err("docs/ENFORCEMENT.md", f"malformed rule id: {rid}")
        if rid in seen:
            err("docs/ENFORCEMENT.md", f"rule id twice: {rid}")
        seen.append(rid)
        if level in ("L1", "L2"):
            guard = guard.strip("`")
            if not guard or guard.startswith("—"):
                err("docs/ENFORCEMENT.md", f"{rid}: a {level} rule has no verifier")
                continue
            path, _, symbol = guard.partition("::")
            full = os.path.join(ROOT, path)
            if not os.path.exists(full):
                err("docs/ENFORCEMENT.md", f"{rid}: varmistin ei ole olemassa: {path}")
                continue
            if symbol:
                body = open(full, encoding="utf-8").read()
                if symbol not in body:
                    err("docs/ENFORCEMENT.md", f"{rid}: the symbol '{symbol}' is not in {path}")
        elif level == "L3":
            if not any(word in guard.lower() for word in ("ihminen", "a person")):
                err("docs/ENFORCEMENT.md",
                    f"{rid}: an L3 rule must name its keeper as '(a person)' (legacy: '(ihminen)')")
        else:
            err("docs/ENFORCEMENT.md", f"{rid}: tuntematon taso '{level}'")


def check_manual_index():
    """The manual's index and its pages are two copies of one truth; manual_check.py keeps them equal."""
    import subprocess
    checker = os.path.join(ROOT, "tools", "manual_check.py")
    if not os.path.exists(checker):
        return
    run = subprocess.run([sys.executable, checker], capture_output=True, text=True)
    if run.returncode != 0:
        detail = " | ".join(line.strip() for line in run.stdout.splitlines() if line.startswith("FAIL"))
        err("docs/manual/en/03-features.md", "the manual index and its pages disagree: " + detail)


def main():
    check_headers()
    check_links()
    check_orphans()
    check_adrs()
    check_work_index()
    check_features()
    check_unicode_and_tables()
    check_bugs()
    check_rules()
    check_manual_index()

    for w in warnings:
        print(f"WARN  {w}")
    for e in errors:
        print(f"FAIL  {e}")
    if errors:
        print(f"\n{len(errors)} error(s), {len(warnings)} warning(s)")
        return 1
    print(f"OK — {len(warnings)} varoitusta")
    return 0


if __name__ == "__main__":
    sys.exit(main())
