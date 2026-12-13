#!/usr/bin/env bash
# Publish the public mirror in two steps, because a push is a decision.
#
#   tools/publish-public.sh --prepare [--with-code] [dir]
#   tools/publish-public.sh --push [--force] [dir]      # --force: replace the remote history
#
# The file list is docs/PUBLIC-MANIFEST.txt, never "everything minus secrets": an allowlist cannot leak a
# file that was never named. Two gates run before anything is announced:
#   1. language -- the public side is English-only, so a file that reads as Finnish stops the export;
#   2. identity -- no personal paths, account names or keys.
set -euo pipefail

SRC="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)/../agentic-os-mirror"
COMPILED=""
WITH_CODE=0
FORCE=0

PY="${PYTHON:-}"
if [ -z "$PY" ]; then
  for c in python3 python; do command -v "$c" >/dev/null 2>&1 && PY="$c" && break; done
fi
[ -n "$PY" ] || { echo "python3 not found — set PYTHON=/full/path/to/python" >&2; exit 1; }

for arg in "$@"; do
  case "$arg" in
    --prepare|--push) COMPILED="$arg" ;;
    --with-code) WITH_CODE=1 ;;
    --force) FORCE=1 ;;
    -h|--help) sed -n '2,12p' "$0"; exit 0 ;;
    *) OUT="$arg" ;;
  esac
done
[ -n "$COMPILED" ] || { echo "usage: $0 [--prepare|--push] [--with-code] [dir]" >&2; exit 2; }

# The helpers are python, which on Windows is a native binary: an MSYS path such as /c/Users/...
# arrives as \c\Users\... and rglob finds nothing -- a gate that silently checks zero files.
if command -v cygpath > /dev/null 2>&1; then OUT_WIN="$(cygpath -w "$OUT")"; else OUT_WIN="$OUT"; fi
# Native python cannot open an MSYS path, and the declaration file is read by native python.
if command -v cygpath > /dev/null 2>&1; then SRC_WIN="$(cygpath -w "$SRC")"; else SRC_WIN="$SRC"; fi

sanitise() {
  "$PY" - "$1" <<'PY'
import pathlib, re, sys
pub = pathlib.Path(sys.argv[1])
paths = re.compile(r"(?:[A-Za-z]:[\\/]+Users[\\/]|/c/Users/|/root/agentic-os)[^\s)\"'|]*")
secrets = re.compile(r"sk-or-v1[^\s|`)]*")
names = re.compile(r"Juho\.Pinosto@hotmail\.com|Juho Pinosto|juhop")
import os
# This script carries the needles it looks for, as data. It is the one file that must, and it is named
# here so a second one cannot appear quietly: rewriting it produced an export whose own gate had the
# patterns replaced by the redactions.
SELF = {"tools/publish-public.sh"}
if os.environ.get("REDACT_AUTHOR") == "1":
    names = re.compile(r"Juho\.Pinosto@hotmail\.com|Juho Pinosto|Juho\b|juhop")
for f in pub.rglob("*"):
    if not f.is_file() or f.suffix not in {".md", ".html", ".json", ".java", ".xml", ".yaml", ".yml",
                                           ".css", ".js", ".sh", ".py", ".lua", ".txt", ".properties"}:
        continue
    if str(f.relative_to(pub)).replace(chr(92), "/") in SELF:
        continue
    try:
        s = orig = f.read_text(encoding="utf-8")
    except UnicodeDecodeError:
        continue
    s = names.sub("the author", s)
    s = paths.sub(".", s)
    s = secrets.sub("(redacted)", s)
    if s == orig:
        continue
    # A document can be redacted in place. A source file cannot: the substitution does not know about
    # string literals, and rewriting one produced an export that did not compile (a fixture that looked
    # like a key became "(redacted), with the closing quote eaten). Fail closed, and fix the source.
    if f.suffix in {".java", ".py", ".sh", ".js", ".lua", ".xml"}:
        print(f"REFUSING: {f.relative_to(pub)} carries a path, a secret or a name; fix the source, "
              f"not the export")
        sys.exit(1)
    f.write_text(s, encoding="utf-8")
PY
}

prune_links() {   # a link to a file the mirror does not carry is prose, not a link
  "$PY" - "$1" <<'PY'
import pathlib, re, sys
pub = pathlib.Path(sys.argv[1])
link = re.compile(r"\[([^\]]+)\]\(([^)\s]+)\)")
pruned = 0
for f in pub.rglob("*.md"):
    text = f.read_text(encoding="utf-8")
    changed = False
    for m in list(link.finditer(text)):
        target = m.group(2).split("#")[0].strip()
        if not target or target.startswith(("http://", "https://", "mailto:")):
            continue
        if not (f.parent / target).exists():
            text = text.replace(m.group(0), m.group(1))
            pruned += 1
            changed = True
    if changed:
        f.write_text(text, encoding="utf-8")
print(f"pruned {pruned} link(s) whose target is not in the mirror")
sys.exit(0)
PY
}

gate_links() {   # after pruning there must be nothing left pointing outside the mirror
  "$PY" - "$1" <<'PY'
import pathlib, re, sys
pub = pathlib.Path(sys.argv[1])
link = re.compile(r"\]\(([^)\s]+)\)")
bad = []
for f in pub.rglob("*.md"):
    for m in link.finditer(f.read_text(encoding="utf-8")):
        t = m.group(1).split("#")[0].strip()
        if not t or t.startswith(("http://", "https://", "mailto:")):
            continue
        if not (f.parent / t).exists():
            bad.append(f"{f.relative_to(pub)} -> {t}")
for b in bad[:10]:
    print("BROKEN", b)
sys.exit(1 if bad else 0)
PY
}

gate_language() {   # English only: any file that reads as Finnish is a blocker, named out loud
  "$PY" - "$1" "$SRC_WIN/docs/PUBLIC-FINNISH.txt" <<'PY'
import pathlib, re, sys
pub = pathlib.Path(sys.argv[1])
declared_path = pathlib.Path(sys.argv[2])
# A document whose subject is the two languages has to quote both of them. Declared, printed, and
# checked by a person reading the list -- not silently tolerated.
QUOTED = {"docs/I18N.md": "the language contract quotes the Finnish side of every example",
          "docs/PUBLIC-FINNISH.txt": "the declaration list names the Finnish words it declares"}
# Finnish as material (a word list, a statute, a phrase a person types) is declared in a file rather than
# in this function, so the list can be reviewed without reading a shell script, and a line without a
# reason is refused.
DECLARED = {}
if declared_path.exists():
    for line in declared_path.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if not line or line.startswith("#"):
            continue
        parts = line.split("\t", 1)
        if len(parts) != 2 or len(parts[1].strip()) < 20:
            print(f"REFUSING: a declaration without a reason: {line[:80]}")
            sys.exit(2)
        DECLARED[parts[0].strip()] = parts[1].strip()
words = re.compile(r"\b(ja|ei|että|kun|niin|myös|joka|tämä|kuten|mutta|sitten|vain|kaikki|voidaan|pitää|"
                   r"tehdään|järjestelmä|tiedosto|käyttäjä|työkalu|sivu|dokumentti)\b", re.I)
bad = []
for f in pub.rglob("*"):
    if not f.is_file() or f.suffix not in {".md", ".html", ".json", ".java", ".yaml", ".yml", ".css", ".js", ".sh", ".py", ".lua", ".txt"}:
        continue
    try:
        t = f.read_text(encoding="utf-8")
    except UnicodeDecodeError:
        continue
    rel = str(f.relative_to(pub)).replace("\\", "/")
    w = max(1, len(t.split()))
    score = (len(words.findall(t)) / w) * 100 + ((t.count("ä") + t.count("ö")) / w) * 200
    if score > 0.4:
        if rel in QUOTED:
            print(f"QUOTED {rel} ({QUOTED[rel]})")
            continue
        if rel in DECLARED:
            print(f"DECLARED {rel} ({DECLARED[rel]})")
            continue
        bad.append((rel, round(score, 2)))
seen = sum(1 for f in pub.rglob("*") if f.is_file() and f.suffix in
           {".md", ".html", ".json", ".java", ".yaml", ".yml", ".css", ".js", ".sh", ".py", ".lua", ".txt"})
if seen == 0:
    print("REFUSING: the language gate read 0 files — the path is wrong, not the content")
    sys.exit(2)
stale = sorted(set(DECLARED) - {str(f.relative_to(pub)).replace(chr(92), "/") for f in pub.rglob("*") if f.is_file()})
if stale:
    print(f"REFUSING: {len(stale)} declaration(s) name a file this export does not contain: {', '.join(stale)}")
    sys.exit(2)
print(f"language gate: {seen} file(s) read")
for p, s in sorted(bad, key=lambda x: -x[1])[:15]:
    print("FINNISH", p, s)
if bad:
    print(f"{len(bad)} file(s) read as Finnish; the public side is English-only")
sys.exit(1 if bad else 0)
PY
}

gate_identity() {
  "$PY" - "$1" <<'PY'
import pathlib, sys
pub = pathlib.Path(sys.argv[1])
needles = ["juhop", "C:/Users", "C:\\Users", "sk-or-v1", "hotmail"]
# Named, not inferred: one file carries the needles because it searches for them.
SELF = {"tools/publish-public.sh"}
bad = []
for f in pub.rglob("*"):
    rel = str(f.relative_to(pub)).replace(chr(92), "/")
    if f.is_file() and rel not in SELF and f.suffix in {".md", ".txt", ".json", ".html", ".java", ".yaml", ".yml", ".lua", ".css", ".js"}:
        t = f.read_text(encoding="utf-8", errors="ignore")
        bad += [(rel, n) for n in needles if n in t]
for p, n in bad[:15]:
    print("LEAK", p, "->", n)
sys.exit(1 if bad else 0)
PY
}

if [ "$COMPILED" = "--prepare" ]; then
  # A shell whose working directory is the mirror (or an Explorer preview) keeps the folder itself busy
  # on Windows even when it is empty. An empty directory is clear; only content is a blocker.
  if ! rm -rf "$OUT" 2>/dev/null; then
    if [ -d "$OUT" ] && [ -z "$(ls -A "$OUT" 2>/dev/null)" ]; then
      rmdir "$OUT" 2>/dev/null || true
    else
      echo "cannot clear $OUT — close whatever holds it, or pass another dir" >&2; exit 1
    fi
  fi
  mkdir -p "$OUT"

  mapfile -t ENTRIES < <(grep -vE '^\s*(#|$)' "$SRC/docs/PUBLIC-MANIFEST.txt")
  # docker/ and brand/ go with the code because tests read them: PackagingTest opens the Dockerfiles and
  # the release script, BrandVectorTest opens brand/mark/wordmark.svg. A test in the public tree that
  # cannot find its input is a red build for whoever clones it.
  # brand/mark and the two python files that draw it, not brand/mockups: a mockup is a design study with
  # its own copy in its own language, and BrandVectorTest only opens the mark and the script that makes it.
  # .env.example is a test input: PackagingTest asserts that what it names as a secret is empty.
  [ "$WITH_CODE" = "1" ] && ENTRIES+=(".env.example" "pom.xml" "core/" "app/" "gateway/" "spec/" "skills/" "views/" "tools/"
    "docker/" "brand/mark/" "brand/compose_lockup.py" "brand/vector_mark.py" "brand/compose_mirror.py")

  ( cd "$SRC" && git archive HEAD "${ENTRIES[@]}" ) | tar -x -C "$OUT"
  # The README was written for a reader who has the source. This copy does not contain it unless
  # --with-code was given, so the first thing a stranger reads says which repository they are in.
  python_for_notice() {
    if [ "$WITH_CODE" = "1" ]; then
      cat <<'NOTE'
> **What this repository is.** A public export of agentic·os: one commit, no history carried over from the
> private side. Everything the README describes — the engine, the harness, the gateway — is here, because this
> export includes the source.
NOTE
    else
      cat <<'NOTE'
> **What this repository is.** The documentation of agentic·os — the manual, the ADRs, the feature register and
> the architecture diagrams. The source code stays in a private repository: commands such as `mvn -B test`
> below describe what that repository runs, not something that can be run from this copy. The handover note
> (`docs/HANDOFF.md`) is left out on purpose: it carries a single machine's paths, ports and current state.
> One commit, no history carried over from the private side.
NOTE
    fi
  }
  if [ -f "$OUT/README.md" ]; then
    notice="$(python_for_notice)"
    { head -1 "$OUT/README.md"; echo; echo "$notice"; tail -n +2 "$OUT/README.md"; } > "$OUT/README.md.tmp"
    mv "$OUT/README.md.tmp" "$OUT/README.md"
  fi

  # The archive carries LF; a Windows git would convert it back to CRLF on commit. This keeps it LF.
  printf '* text=auto eol=lf\n*.png binary\n*.jpg binary\n' > "$OUT/.gitattributes"
  sanitise "$OUT_WIN"
  prune_links "$OUT_WIN"

  if [ "$WITH_CODE" = "1" ]; then
    # The decision registry is generated, and its sources are the documents in *this* tree: docs/work/ is
    # not exported, so the proposals it contributes are absent here. Rebuilding it is the difference
    # between a public registry that matches a public document and one that quotes a private note.
    # Native python cannot read an MSYS path: /c/Users/... arrives as C:\c\Users\...
    "$PY" "$OUT_WIN/tools/decisions.py" | sed 's/^/   registry: /'
  fi

  ok=1
  gate_language "$OUT_WIN" || ok=0
  gate_identity "$OUT_WIN" || ok=0
  gate_links "$OUT_WIN" || ok=0
  [ "$ok" = "1" ] || { echo "refusing: fix the files above, or keep them out of the manifest" >&2; exit 1; }

  echo "prepared $(find "$OUT" -type f | wc -l) files, $(du -sh "$OUT" | cut -f1) in $OUT"
  [ "$WITH_CODE" = "1" ] && echo "includes source: core, app, gateway, spec, skills, views, tools"
  echo "read it, then: tools/publish-public.sh --push $OUT"
  exit 0
fi

[ -d "$OUT" ] || { echo "no prepared directory at $OUT" >&2; exit 1; }
gate_language "$OUT_WIN" || exit 1
gate_identity "$OUT_WIN" || exit 1
gate_links "$OUT_WIN" || exit 1
cd "$OUT"

# The mirror's history is not the project's history. With --force the local repository is rebuilt from
# nothing, so what lands on the remote is exactly one commit: the public tree as it is now, with no
# earlier export and no commit message that belongs to the private side.
if [ "$FORCE" = "1" ]; then
  rm -rf .git
  echo "-- rebuilding the mirror as a single first commit"
fi

[ -d .git ] || git init -q -b main
git remote get-url origin > /dev/null 2>&1 || git remote add origin git@github.com:Otsonip/agentic-os-public.git
git add -A
if git diff --cached --quiet; then
  echo "nothing to publish: the mirror matches HEAD"
  exit 0
fi

# The subject says what the copy is: a commit that says "docs" while shipping Java files is the kind of
# small lie this export exists to avoid. It is read from the prepared tree, not from the flags — `--push`
# runs in a separate invocation and would otherwise call a source export a docs one.
if [ -f "$OUT/pom.xml" ]; then MIRROR_PREFIX="source"; else MIRROR_PREFIX="docs"; fi
# The author is the project, not a personal account: the mirror is reproducible from any machine.
git -c core.autocrlf=false -c core.eol=lf -c user.name="agentic-os" -c user.email="noreply@otsonip.fi" \
    commit -q -m "${MIRROR_PREFIX:-mirror}: public mirror from agentic·os at $(cd "$SRC" && git rev-parse --short HEAD)"

count="$(git rev-list --count HEAD)"
if [ "$FORCE" = "1" ]; then
  [ "$count" = "1" ] || { echo "refusing --force with $count commits: the point is exactly one" >&2; exit 1; }
fi

GIT_SSH_COMMAND="ssh -o BatchMode=yes" git push -q --force origin main
echo "pushed: https://github.com/Otsonip/agentic-os-public ($count commit(s), $(git ls-files | wc -l) files)"
