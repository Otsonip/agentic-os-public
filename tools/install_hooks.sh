#!/bin/sh
# Asentaa kevyen pre-commit-portin: dokumenttisopimus tarkistetaan ennen committia.
# Ohitus tarvittaessa: git commit --no-verify
set -e
root="$(git rev-parse --show-toplevel)"
hook="$root/.git/hooks/pre-commit"

cat > "$hook" <<'HOOK'
#!/bin/sh
# agentic·os — the documentation contract. Only docs/ and README.md trigger the check.
root="$(git rev-parse --show-toplevel)" || exit 0
cd "$root" || exit 0
changed="$(git diff --cached --name-only | grep -E '^(docs/.*\.md|README\.md)$' || true)"
[ -z "$changed" ] && exit 0

py=""
# Fail closed: if the checker cannot run, the commit does not happen. A silent bypass is the way
# jolla portti lakkaa olemasta portti.
for candidate in python python3 py; do
  if command -v "$candidate" >/dev/null 2>&1; then py="$candidate"; break; fi
done
# A hook inherits whatever PATH the commit ran with, which may be narrower than the shell's.
# Searching the usual install locations is the difference between a gate and an obstacle.
if [ -z "$py" ]; then
  for candidate in "$LOCALAPPDATA"/hermes/tools/python-*/python.exe \
                   "$LOCALAPPDATA"/Programs/Python/Python*/python.exe \
                   "/c/Program Files/Python"*/python.exe; do
    if [ -x "$candidate" ]; then py="$candidate"; break; fi
  done
fi
if [ -z "$py" ]; then
  echo "docs_check: python is missing — the commit is refused (install python or use --no-verify)"
  exit 1
fi

if ! "$py" tools/docs_check.py; then
  echo ""
  echo "The documentation contract is not met. Fix it, or use: git commit --no-verify"
  exit 1
fi

# The decision register is derived from the documents: if a document changed, the JSON is stale.
if ! "$py" tools/decisions.py --check >/dev/null 2>&1; then
  echo ""
  echo "decisions.json is stale — run: python tools/decisions.py"
  exit 1
fi
HOOK

chmod +x "$hook"
echo "asennettu: $hook"
