#!/usr/bin/env bash
# What `docker build -f docker/Dockerfile.gateway` needs, built where Maven is.
#
#   tools/gateway-image.sh                     # a jar and its runtime dependencies in gateway/target/lib
#   tools/gateway-image.sh && docker build ... # then the image
#
# The image deliberately does not resolve dependencies itself: a build that reaches Maven Central from
# inside a container is the network access this component exists to bound. So the classpath is prepared
# here, on the machine that has a repository, and the image only copies it.
set -euo pipefail

cd "$(dirname "${BASH_SOURCE[0]}")/.."

# Same override as tools/release.sh: on Windows git-bash `mvn` is not on PATH, and a script that only works
# when the caller has exported it is a script that fails inside the release.
MVN="${MVN:-mvn}"

jar="$(ls gateway/target/agentic-gateway-*-SNAPSHOT.jar 2>/dev/null | head -1 || true)"
if [ -z "${jar}" ]; then
  echo "== building the gateway (jar + runtime dependencies)"
  "$MVN" -B -q -pl gateway -am package -DskipTests
fi

jar="$(ls gateway/target/agentic-gateway-*-SNAPSHOT.jar 2>/dev/null | head -1 || true)"
[ -n "${jar}" ] || { echo "FAIL: no gateway jar in gateway/target" >&2; exit 1; }
libs="$(find gateway/target/lib -name '*.jar' 2>/dev/null | wc -l | tr -d ' ')"
[ "${libs}" -gt 0 ] || { echo "FAIL: gateway/target/lib is empty — the Dockerfile copies it" >&2; exit 1; }

echo "gateway: ${jar}, ${libs} runtime jar(s) in gateway/target/lib"
