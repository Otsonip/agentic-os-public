#!/usr/bin/env python3
"""Inventory of what this system can do, derived from the code rather than from memory.

FEATURES.md was written after most of the system existed, so it can only list what someone remembered.
This reads the artefacts that cannot forget: routes, tool specs, components, scenarios, config keys and
tests. It then answers three questions a register alone cannot:

  1. which capabilities have no FR row       (the register is incomplete)
  2. which FR rows have no test or manual    (the register is optimistic)
  3. which tests name no FR                  (the behaviour is undocumented)

Output: docs/INVENTORY.md (human) and data/inventory.json (for the /ui.lua premium view).
"""
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
MD = ROOT / "docs" / "INVENTORY.md"
JSON_OUT = ROOT / "data" / "inventory.json"

ROUTE = re.compile(r'@(Get|Post|Put|Delete)Mapping\(\s*(?:value\s*=\s*)?"([^"]*)"')
TOOL = re.compile(r'ToolSpec\(\s*"([a-z][a-z0-9_.]*)"')
COMPONENT = re.compile(r'ComponentType\.(leaf|container)\(\s*"([A-Za-z0-9]+)"')
AGENTIC = re.compile(r'"(agentic\.[a-z0-9.\-]+)"')
SCENARIO = re.compile(r'^\s*Scenario(?: Outline)?:\s*(.+)$', re.M)


def java_files(base):
    return [p for p in (ROOT / base).rglob("*.java") if "target" not in p.parts]


def rel(p):
    return str(p.relative_to(ROOT)).replace("\\", "/")


def scan_routes():
    out = []
    for p in java_files("app/src/main/java"):
        text = p.read_text(encoding="utf-8", errors="replace")
        for m in ROUTE.finditer(text):
            line = text[: m.start()].count("\n") + 1
            path = m.group(2)
            out.append({"name": path, "kind": "api" if path.startswith("/api/") else "page",
                        "where": f"{rel(p)}:{line}", "method": m.group(1).upper()})
    return sorted(out, key=lambda r: (r["kind"], r["name"]))


def scan_tools():
    out = []
    for p in java_files("app/src/main/java"):
        text = p.read_text(encoding="utf-8", errors="replace")
        for m in TOOL.finditer(text):
            line = text[: m.start()].count("\n") + 1
            out.append({"name": m.group(1), "kind": "tool", "where": f"{rel(p)}:{line}"})
    return sorted(out, key=lambda r: r["name"])


def scan_components():
    out = []
    for p in java_files("core/src/main/java"):
        text = p.read_text(encoding="utf-8", errors="replace")
        for m in COMPONENT.finditer(text):
            out.append({"name": m.group(2), "kind": "component", "where": rel(p)})
    return sorted(out, key=lambda r: r["name"])


def scan_config():
    keys = {}
    for base in ("app/src/main", "core/src/main"):
        for p in (ROOT / base).rglob("*"):
            if p.suffix not in (".java", ".yaml", ".yml", ".properties") or "target" in p.parts:
                continue
            try:
                text = p.read_text(encoding="utf-8", errors="replace")
            except OSError:
                continue
            for m in AGENTIC.finditer(text):
                keys.setdefault(m.group(1), rel(p))
    return [{"name": k, "kind": "config", "where": v} for k, v in sorted(keys.items())]


def scan_scenarios():
    out = []
    for p in (ROOT / "spec" / "features").glob("*.feature"):
        text = p.read_text(encoding="utf-8", errors="replace")
        for m in SCENARIO.finditer(text):
            out.append({"name": m.group(1).strip(), "kind": "scenario", "where": rel(p),
                        "feature": p.stem})
    return out


def scan_tests():
    out = []
    for base in ("app/src/test/java", "core/src/test/java"):
        for p in java_files(base):
            if not p.name.endswith("Test.java"):
                continue
            text = p.read_text(encoding="utf-8", errors="replace")
            methods = re.findall(r'@Test\s+void\s+([a-zA-Z0-9_]+)', text)
            out.append({"name": p.stem, "kind": "test", "where": rel(p),
                        "methods": methods, "count": len(methods)})
    return sorted(out, key=lambda r: r["name"])


def parse_features():
    p = ROOT / "docs" / "FEATURES.md"
    rows = []
    if not p.is_file():
        return rows
    for line in p.read_text(encoding="utf-8", errors="replace").splitlines():
        if not line.startswith("| FR-"):
            continue
        cells = [c.strip() for c in line.strip().strip("|").split("|")]
        if len(cells) < 3:
            continue
        rows.append({"id": cells[0], "title": cells[1], "detail": cells[2],
                     "status": next((c for c in cells if c.startswith(("shipped", "building",
                                                                        "planned"))), ""),
                     "raw": line})
    return rows


def manual_pages():
    d = ROOT / "docs" / "manual" / "en"
    return sorted(p.name for p in d.glob("*.md")) if d.is_dir() else []


def slug(text):
    return re.sub(r"[^a-z0-9]+", "-", text.lower())


def mentions(fr, capability):
    """Does the FR row name this capability? Deliberately generous: a false 'covered' is visible, a
    missing one is silent."""
    hay = (fr["title"] + " " + fr["detail"] + " " + fr["raw"]).lower()
    name = capability["name"].lower()
    if name in hay:
        return True
    compact = name.replace(".", "").replace("_", "").replace("-", "")
    if len(compact) > 5 and compact in hay.replace(".", "").replace("_", "").replace("-", ""):
        return True
    return False


def test_covers(fr, tests):
    hay = fr["raw"].lower()
    for t in tests:
        if t["name"].lower() in hay or slug(t["name"]) in slug(hay):
            return t["name"]
    return ""


def main():
    routes = scan_routes()
    tools = scan_tools()
    components = scan_components()
    config = scan_config()
    scenarios = scan_scenarios()
    tests = scan_tests()
    features = parse_features()
    pages = manual_pages()

    caps = routes + tools + scenarios
    unmapped = [c for c in caps if not any(mentions(f, c) for f in features)]
    weak = [f for f in features if not test_covers(f, tests)]

    per_kind = {}
    for c in routes + tools + components + config + scenarios + tests:
        per_kind[c["kind"]] = per_kind.get(c["kind"], 0) + 1

    data = {
        "generated": __import__("datetime").datetime.now().astimezone().isoformat(timespec="seconds"),
        "totals": {
            "features": len(features),
            "shipped": sum(1 for f in features if f["status"].startswith("shipped")),
            "routes": len(routes),
            "pages": sum(1 for r in routes if r["kind"] == "page"),
            "api": sum(1 for r in routes if r["kind"] == "api"),
            "tools": len(tools),
            "components": len(components),
            "config": len(config),
            "scenarios": len(scenarios),
            "featureFiles": len({s["feature"] for s in scenarios}),
            "tests": len(tests),
            "testMethods": sum(t["count"] for t in tests),
            "manualPages": len(pages),
            "unmapped": len(unmapped),
            "featuresWithoutTest": len(weak),
        },
        "features": [{"id": f["id"], "title": f["title"], "status": f["status"],
                      "test": test_covers(f, tests)} for f in features],
        "unmapped": unmapped,
        "featuresWithoutTest": [{"id": f["id"], "title": f["title"]} for f in weak],
        "tests": [{"name": t["name"], "count": t["count"], "where": t["where"]} for t in tests],
        "manual": pages,
    }

    JSON_OUT.parent.mkdir(parents=True, exist_ok=True)
    JSON_OUT.write_text(json.dumps(data, ensure_ascii=False, indent=1), encoding="utf-8")

    t = data["totals"]
    lines = [
        "# Inventory",
        "",
        f"Generated by `tools/inventory.py` at {data['generated']}. Do not edit by hand: rerun the tool.",
        "",
        "## What exists",
        "",
        "| Kind | Count |",
        "|---|---|",
        f"| FR rows in the register | {t['features']} ({t['shipped']} shipped) |",
        f"| Routes | {t['routes']} ({t['pages']} pages, {t['api']} API) |",
        f"| Tool specs | {t['tools']} |",
        f"| UI components | {t['components']} |",
        f"| Config keys (`agentic.*`) | {t['config']} |",
        f"| Gherkin scenarios | {t['scenarios']} in {t['featureFiles']} files |",
        f"| Test classes | {t['tests']} ({t['testMethods']} test methods) |",
        f"| Manual pages | {t['manualPages']} |",
        "",
        "## 1. Capabilities with no FR row",
        "",
        f"{t['unmapped']} of {len(caps)} routes, tools and scenarios are not named by any FR row. "
        "Each one is either a feature nobody registered, or internal enough to say so.",
        "",
        "| Capability | Kind | Where |",
        "|---|---|---|",
    ]
    for c in unmapped:
        lines.append(f"| `{c['name']}` | {c['kind']} | `{c['where']}` |")

    lines += [
        "",
        "## 2. FR rows with no test",
        "",
        "| Id | Title |",
        "|---|---|",
    ]
    for f in weak:
        lines.append(f"| {f['id']} | {f['title']} |")

    lines += [
        "",
        "## 3. Tests that name no FR",
        "",
        "Every name here is a behaviour that exists and is unregistered. Counted per class.",
        "",
        "| Test class | Methods | Where |",
        "|---|---|---|",
    ]
    for tst in data["tests"]:
        if not any(tst["name"].lower() in f["raw"].lower() for f in features):
            lines.append(f"| `{tst['name']}` | {tst['count']} | `{tst['where']}` |")

    MD.write_text("\n".join(lines) + "\n", encoding="utf-8")
    print(f"wrote {rel(MD)} and {rel(JSON_OUT)}")
    print(f"features={t['features']} routes={t['routes']} tools={t['tools']} "
          f"components={t['components']} scenarios={t['scenarios']} tests={t['tests']} "
          f"unmapped={t['unmapped']} featuresWithoutTest={t['featuresWithoutTest']}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
