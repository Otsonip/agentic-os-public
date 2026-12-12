#!/usr/bin/env bash
# Runs a release package the way a stranger would: from outside the repository,
# with no key, no data directory and no classpath of ours.
#
#   tools/install-check.sh dist/agentic-os-0.1.0
#
# What it proves: the jar starts on its own, the start page answers 200 in the
# product's language, and nothing in the package needed the repository to run.
# What it does not prove: another operating system. That is a person's job, and
# this script says so instead of pretending.
set -euo pipefail

pkg="${1:-}"
if [ -z "$pkg" ] || [ ! -d "$pkg" ]; then
  echo "usage: tools/install-check.sh <release directory>" >&2
  exit 2
fi

here="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
pkg="$(cd "$pkg" && pwd)"
case "$pkg" in
  "$here"/*) echo "the package must be outside the repository: the point is a clean run" >&2; exit 2 ;;
esac

# This script is the one a receiver runs, so it takes the java that is on PATH (or JAVA=).
if [ -n "${JAVA:-}" ]; then
  java="$JAVA"
elif command -v java > /dev/null; then
  java="$(command -v java)"
else
  echo "no java on PATH and no JAVA set — this check needs a JRE to run the package" >&2
  exit 2
fi
jar="$(ls "$pkg"/agentic-app-*.jar | head -1)"
[ -f "$jar" ] || { echo "no jar in $pkg" >&2; exit 1; }

# A native JVM does not understand MSYS paths (/tmp/...): hand it a Windows path.
if command -v cygpath > /dev/null; then jar="$(cygpath -w "$jar")"; fi

port="${PORT:-8599}"
work="$(mktemp -d)"
log="$work/run.log"
cleanup() {
  status=$?
  if [ -n "${pid:-}" ] && kill -0 "$pid" 2>/dev/null; then
    # On Windows a JVM ignores SIGTERM from MSYS; taskkill is what actually stops it.
    kill "$pid" 2>/dev/null || true
    if command -v taskkill > /dev/null; then taskkill //PID "$pid" //F > /dev/null 2>&1 || true; fi
  fi
  # A failed run keeps its log: the reason is the only useful thing it has.
  if [ "$status" = 0 ] || [ -n "${KEEP:-}" ]; then
    [ -n "${KEEP:-}" ] && echo "kept: $work"
    [ "$status" = 0 ] && rm -rf "$work"
  else
    echo "log kept: $work/run.log"
  fi
}
trap cleanup EXIT

echo "== installing from $pkg"

# A port that is already answering belongs to something else; fail before the
# log fills with bind errors that look like a broken package.
if curl -s --max-time 2 -o /dev/null "http://localhost:$port/"; then
  echo "port $port is already in use — set PORT=... to another one" >&2
  exit 2
fi

echo "-- running (cwd=$work, no key, no data)"
# The working directory is the temp dir, not the package: an app that silently
# reads a file next to itself would pass a check run from its own folder.
cd "$work"
env -u OPENROUTER_API_KEY -u AGENTIC_GATEWAY_URL \
  "$java" -jar "$jar" --server.port="$port" --agentic.llm=stub \
  --agentic.auth.mode=dev > "$log" 2>&1 &
pid=$!

ok=0
for _ in $(seq 1 45); do
  sleep 2
  # The status first, the body second: one curl cannot both report a code on stdout
  # and write a body through the shell's redirect.
  code="$(curl -s --max-time 3 -o /dev/null -w '%{http_code}' "http://localhost:$port/" || true)"
  if [ "$code" = "200" ]; then curl -s --max-time 5 "http://localhost:$port/" > "$work/home.html"; fi
  if [ "$code" = "200" ]; then ok=1; break; fi
  if ! kill -0 "$pid" 2>/dev/null; then break; fi
done

if [ "$ok" != 1 ]; then
  echo "FAIL: the app did not answer on / — see the log" >&2
  tail -40 "$log" >&2
  exit 1
fi

lang="$(grep -o 'lang="[a-z]*"' "$work/home.html" | head -1)"
echo "-- start page: 200, $lang"
[ "$lang" = 'lang="en"' ] || { echo "FAIL: the product's language is not English" >&2; exit 1; }

# The tools page must also answer: it is the one surface that reads the ledger
# file, so it fails first when the data directory is not writable.
ops_code="$(curl -s --max-time 3 -o /dev/null -w '%{http_code}' "http://localhost:$port/ops" || true)"
echo "-- /ops: $ops_code"
[ "$ops_code" = "200" ] || { echo "FAIL: /ops did not answer" >&2; exit 1; }

state="$(find "$work" -maxdepth 2 -name 'ops.db' | head -1)"
echo "-- state written under the working directory: ${state:-none}"

receipt="$pkg/INSTALL-CHECK.txt"
# Appended, not overwritten: one package, one receipt per platform. A release that
# carries two is a release two machines have run.
{
  echo "---"
  echo "install check: PASS"
  echo "when:   $(date -u +%Y-%m-%dT%H:%MZ)"
  echo "where:  $(uname -s) $(uname -r), java $("$java" -version 2>&1 | head -1)"
  echo "from:   $work (outside the repository)"
  echo "what:   / answered 200 with $lang, /ops answered $ops_code, no key in the environment"
  echo "limit:  one operating system, one JVM. This is not a claim about another machine."
} >> "$receipt"

echo
echo "install check: PASS (this machine, this JVM)"
echo "receipt: $receipt"
