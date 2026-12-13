#!/usr/bin/env bash
# One-shot verification for GET /api/stream: boots the app from target/classes (so the locked
# fat jar is not touched), runs one stub-model turn, records the SSE frames, and always cleans up.
set -uo pipefail
export PATH="/usr/bin:/bin:/mingw64/bin:$PATH"
cd "$(dirname "$0")/.."

JAVA="C:/Program Files/Eclipse Adoptium/jdk-21.0.12.101-hotspot/bin/java.exe"
MVN="${MVN:-mvn}"    # PATH, or MVN=/path/to/mvn: a script cannot carry one machine's path
PORT="${PORT:-8097}"
OUT="target/stream-verify.txt"
mkdir -p target

"$MVN" -B -q -pl app -am -DskipTests compile >/dev/null 2>&1 || { echo "compile failed"; exit 1; }
"$MVN" -B -q -N -DskipTests install >/dev/null 2>&1 || true
"$MVN" -B -q -pl core -am -DskipTests install >/dev/null 2>&1 || { echo "core install failed"; exit 1; }
"$MVN" -B -q -pl app dependency:build-classpath -Dmdep.outputFile="$(pwd)/target/cp.txt" >/dev/null 2>&1 \
  || { echo "classpath failed"; exit 1; }

ROOT="$(pwd -W)"
CP="$ROOT/app/target/classes;$ROOT/core/target/classes;$(cat target/cp.txt)"

"$JAVA" -cp "$CP" fi.otsonip.agentic.app.AgenticOsApplication --server.port="$PORT" \
  >target/stream-app.log 2>&1 &
APP=$!
trap 'kill $APP 2>/dev/null; wait $APP 2>/dev/null' EXIT

for i in $(seq 1 60); do
  if curl -s -m 1 -o /dev/null "http://localhost:$PORT/api/health"; then break; fi
  sleep 1
done

curl -s "http://localhost:$PORT/api/health" || { echo "app did not start"; tail -20 target/stream-app.log; exit 1; }
echo

curl -s -N --max-time 90 \
  --get --data-urlencode "message=Load the custody graph, simulate it and build the view" \
  "http://localhost:$PORT/api/stream" >"$OUT"

echo "--- frames ---"
grep -c '^event:' "$OUT" | sed 's/^/event count: /'
grep '^event:' "$OUT" | sort | uniq -c
echo "--- first bytes of each frame type ---"
awk '/^event:/{ev=$2} /^data:/{print ev" -> "substr($0,1,110); ev=""}' "$OUT" | head -20
echo "--- stream log tail ---"
tail -5 target/stream-app.log
