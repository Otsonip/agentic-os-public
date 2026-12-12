#!/usr/bin/env bash
# Model-checks spec/tla/Coordinator.tla with TLC.
#
# Downloads tla2tools.jar on first run (it is not committed: 2 MB binary).
# Set JAVA to override the interpreter, e.g. on this machine:
#   JAVA="C:/Program Files/Eclipse Adoptium/jdk-21.0.12.101-hotspot/bin/java.exe" ./run-tlc.sh
set -euo pipefail

cd "$(dirname "$0")/tla"
JAR="../tla2tools.jar"
JAVA_BIN="${JAVA:-java}"

if [ ! -f "$JAR" ]; then
  echo "downloading tla2tools.jar ..."
  curl -sSL -o "$JAR" https://github.com/tlaplus/tlaplus/releases/latest/download/tla2tools.jar
fi

echo "model-checking Coordinator (config: Coordinator.cfg) ..."
"$JAVA_BIN" -cp "$JAR" tlc2.TLC -config Coordinator.cfg -workers auto Coordinator.tla
