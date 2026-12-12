"""Which files are in Finnish? The public export is English-only, so this is the gate that says so.

A file is Finnish when it contains Finnish-only letters (a-umlaut, o-umlaut) or a high share of frequent
Finnish words. The test is deliberately blunt: it is a filter for a human to review, not a translator.
"""

import json
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent

WORDS = re.compile(r"\b(ja|ei|että|kun|niin|myös|joka|tämä|kuten|mutta|sitten|vain|kaikki|voidaan|pitää|"
                   r"tehdään|järjestelmä|tiedosto|käyttäjä|mallille|työkalu|sivu|dokumentti)\b", re.I)
SUFFIX = Path(__file__).suffixes

# The corpus: material the product reads rather than material that describes the product. The statutes are
# Finnish law and their wording is the evidence; translating them would not be a translation but a legal
# opinion. See docs/I18N.md, "What stays Finnish".
CORPUS = {
    "core/src/main/resources/legal/fi/statutes.json": "Finnish statute text — a translation would be a legal opinion",
}

# Generated files: written by a tool from other sources. Their Finnish is the Finnish of the source that
# has not been translated yet (the proposals in docs/work), so fixing the file by hand would be undone on
# the next run.
GENERATED = {
    "app/src/main/resources/decisions.json": "written by tools/decisions.py from the documents",
}

# Files whose Finnish is *data*: the word lists and the umlaut patterns that find Finnish elsewhere.
# Counting them as debt would ask for the removal of the detector itself.
DETECTORS = {
    "tools/lang_audit.py": "the word list and the scoring",
    "tools/ui_lang.py": "the umlaut pattern that finds Finnish in a template",
    "tools/publish-public.sh": "the export gate's word list",
    "tools/split_manual.py": "the keywords that matched the old Finnish section titles",
}

# Files whose job is to show Finnish as evidence, not to be read in it.
QUOTES_FINNISH = {
    "docs/I18N.md": "the language contract quotes the Finnish side of every example",
    "docs/PUBLIC-FINNISH.txt": "the declaration list names the Finnish words it declares",
}


def tracked():
    out = subprocess.run(["git", "ls-files"], cwd=ROOT, capture_output=True, text=True, check=True).stdout
    return [l for l in out.splitlines() if l]


def score(text):
    if not text.strip():
        return 0.0, 0
    hits = len(WORDS.findall(text))
    umlauts = text.count("ä") + text.count("ö")
    words = max(1, len(text.split()))
    return (hits / words) * 100 + (umlauts / words) * 200, hits


def main():
    rows = []
    for rel in tracked():
        f = ROOT / rel
        if f.suffix.lower() not in {".md", ".html", ".json", ".java", ".sh", ".py", ".lua", ".txt", ".yaml", ".yml", ".css", ".js"}:
            continue
        try:
            text = f.read_text(encoding="utf-8")
        except (UnicodeDecodeError, OSError):
            continue
        value, hits = score(text)
        if value > 0.4:
            rows.append({"path": rel, "score": round(value, 2), "finnishWords": hits, "bytes": len(text.encode())})

    # A document about the two languages has to quote both of them. That is content, not debt.
    for r in rows:
        if r["path"] in QUOTES_FINNISH:
            r["tier"] = "quoted"
    rows.sort(key=lambda r: -r["score"])
    for r in rows:
        # docs/work/ is live working memory and docs/archive/ is closed history: Finnish is their language.
        aux = (r["path"].startswith(("docs/work/", "docs/archive/"))
               or r.get("tier") == "quoted" or r["path"] in DETECTORS or r["path"] in GENERATED or r["path"] in CORPUS)
        r["tier"] = "auxiliary" if aux else "master"
    out = ROOT / "data" / "language-audit.json"
    out.parent.mkdir(exist_ok=True)
    out.write_text(json.dumps({"finnish": rows, "total": len(rows)}, indent=1, ensure_ascii=False), encoding="utf-8")

    masters = [r for r in rows if r["tier"] == "master"]
    aux = [r for r in rows if r["tier"] == "auxiliary"]
    md = ["# Language audit", "",
          f"{len(rows)} tracked files read as Finnish — **{len(masters)} masters** (to be translated) and",
          f"**{len(aux)} auxiliary** documents under `docs/work/` (Finnish is their language by design).", "",
          "The public export is English-only, so only the masters are blockers.", "",
          "## Masters", "", "| File | Score | Finnish words | Bytes |", "|---|---|---|---|"]
    for r in masters:
        md.append(f"| `{r['path']}` | {r['score']} | {r['finnishWords']} | {r['bytes']} |")
    md += ["", "## Auxiliary", "", "| File | Score | Bytes |", "|---|---|---|"]
    for r in aux:
        md.append(f"| `{r['path']}` | {r['score']} | {r['bytes']} |")
    (ROOT / "docs" / "LANGUAGE-AUDIT.md").write_text("\n".join(md) + "\n", encoding="utf-8")

    # The export selection is the work queue: a file the mirror wants and the gate refuses is next to translate.
    manifest = ROOT / "docs" / "PUBLIC-MANIFEST.txt"
    if manifest.exists():
        wanted = []
        for line in manifest.read_text(encoding="utf-8").splitlines():
            line = line.strip()
            if not line or line.startswith("#"):
                continue
            if line.endswith("/"):
                wanted += [r["path"] for r in rows if r["path"].startswith(line)]
            else:
                wanted += [r["path"] for r in rows if r["path"] == line]
        # A file whose subject is the two languages quotes Finnish on purpose; the publish gate declares
        # the same file, so the queue must not ask for a translation that would destroy its evidence.
        queue = [w for w in dict.fromkeys(wanted) if w not in QUOTES_FINNISH]
        md = ["# Translation queue", "",
              f"{len(queue)} files the public selection wants and the language gate refuses, in export order.", "",
              "The order is the order of `docs/PUBLIC-MANIFEST.txt`: what a reader meets first is translated first.", "",
              "| # | File | Score | Bytes |", "|---|---|---|---|"]
        lookup = {r["path"]: r for r in rows}
        for i, path in enumerate(queue, 1):
            r = lookup[path]
            md.append(f"| {i} | `{path}` | {r['score']} | {r['bytes']} |")
        (ROOT / "docs" / "TRANSLATION-QUEUE.md").write_text("\n".join(md) + "\n", encoding="utf-8")
        print(f"translation queue: {len(queue)} files")
    print(f"finnish files: {len(rows)} (masters {len(masters)}, auxiliary {len(aux)})")
    for r in rows[:12]:
        print(f"  {r['score']:7.2f}  {r['path']}")


if __name__ == "__main__":
    main()
