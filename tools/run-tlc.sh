#!/usr/bin/env bash
# Run the TLA+ model check and store the run, because a proof whose run is not stored is an opinion.
#
#   tools/run-tlc.sh            # run spec/tla/Coordinator.tla with Coordinator.cfg
#   TLA_JAR=/path/tla2tools.jar tools/run-tlc.sh
#
# The result goes to spec/tla/last-run.json — tracked, small, and the only thing that lets a trace row say
# status=verified (docs/TRACE.md). spec/tla/states/ stays ignored: TLC's working directory is not evidence.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
TLA_DIR="$ROOT/spec/tla"
TLA_JAR="${TLA_JAR:-$TLA_DIR/tla2tools.jar}"
MODULE="${MODULE:-Coordinator}"
CFG="${CFG:-$TLA_DIR/Coordinator.cfg}"

if [ ! -f "$TLA_JAR" ]; then
  echo "run-tlc: no jar at $TLA_JAR — downloading tla2tools.jar (once)"
  curl -sSL --max-time 300 -o "$TLA_JAR" \
    https://github.com/tlaplus/tlaplus/releases/latest/download/tla2tools.jar
fi

JAVA="${JAVA:-java}"
# Native java cannot read an MSYS path (/c/...): convert when the shell offers it.
win() { if command -v cygpath >/dev/null 2>&1; then cygpath -w "$1"; else printf '%s' "$1"; fi; }
OUT="$(mktemp)"
START=$(date -u +%Y-%m-%dT%H:%M:%SZ)
set +e
"$JAVA" -XX:+UseParallelGC -cp "$(win "$TLA_JAR")" tlc2.TLC -config "$(win "$CFG")" "$(win "$TLA_DIR/$MODULE.tla")" >"$OUT" 2>&1
CODE=$?
set -e
END=$(date -u +%Y-%m-%dT%H:%M:%SZ)

# The completion line is the summary ("N states generated, M distinct states found, 0 left on queue").
# The progress lines use thousands separators in some locales, so only the summary is parsed.
SUMMARY=$(grep -E '^[0-9]+ states generated, [0-9]+ distinct states found,' "$OUT" | tail -1)
DISTINCT=$(printf '%s' "$SUMMARY" | sed -E 's/.*generated, ([0-9]+) distinct.*/\1/')
GENERATED=$(printf '%s' "$SUMMARY" | sed -E 's/^([0-9]+) states generated.*/\1/')
DISTINCT=${DISTINCT:-0}; GENERATED=${GENERATED:-0}
if grep -q "No error has been found" "$OUT" && [ "$CODE" = "0" ]; then VERDICT="no error"; else VERDICT="error"; fi

{
  printf '{\n'
  printf '  "module": "%s",\n' "$MODULE"
  printf '  "started": "%s",\n' "$START"
  printf '  "finished": "%s",\n' "$END"
  printf '  "verdict": "%s",\n' "$VERDICT"
  printf '  "statesGenerated": %s,\n' "$GENERATED"
  printf '  "distinctStates": %s,\n' "$DISTINCT"
  printf '  "tlaSha256": "%s",\n' "$(sha256sum "$TLA_DIR/$MODULE.tla" | cut -d' ' -f1)"
  printf '  "cfgSha256": "%s",\n' "$(sha256sum "$CFG" | cut -d' ' -f1)"
  printf '  "jarSha256": "%s",\n' "$(sha256sum "$TLA_JAR" | cut -d' ' -f1)"
  printf '  "java": "%s",\n' "$("$JAVA" -version 2>&1 | head -1 | tr -d '"')"
  printf '  "tails": [\n'
  grep -E "No error has been found|Error:|distinct states found, .* left on queue" "$OUT" | tail -3 \
    | sed 's/\\/\\\\/g; s/"/\\"/g; s/^/    "/; s/$/",/' | sed '$ s/,$//'
  printf '  ]\n'
  printf '}\n'
} > "$TLA_DIR/last-run.json"

cat "$TLA_DIR/last-run.json"
rm -f "$OUT"
[ "$VERDICT" = "no error" ] || exit 1
