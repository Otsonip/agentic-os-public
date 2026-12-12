#!/usr/bin/env bash
# Builds a distribution directory from the repository, and nothing else.
#
#   tools/release.sh            # gates + assemble dist/agentic-os-<version>
#   tools/release.sh --no-gates # assemble only (a rebuild of the same commit)
#   tools/release.sh --images   # also build both container images and record their ids
#
# What a release is: the jar, the example environment, the manual, the licence
# files and a checksum list — the things a person needs to run this without the
# repository. What it is not: a claim. RELEASE-NOTES.md is generated from
# FEATURES.md and the known gaps, so the package cannot describe a product that
# does not exist.
set -euo pipefail

here="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$here"

gates=1
images=0
for arg in "$@"; do
  case "$arg" in
    --no-gates) gates=0 ;;
    --images) images=1 ;;
    *) echo "unknown argument: $arg" >&2; exit 2 ;;
  esac
done

# `mvn` from PATH, or MVN=. A script that knows one machine's Maven path is a script that fails on the
# next machine -- and a public export cannot carry the path anyway.
MVN="${MVN:-mvn}"
command -v "$MVN" > /dev/null 2>&1 || [ -x "$MVN" ] || {
  echo "mvn not found: put Maven on PATH or set MVN=/path/to/mvn" >&2
  exit 2
}
# The same rule as MVN: a machine's path is not a default. LOCALAPPDATA only exists on Windows, and under
# `set -u` an unset variable is a crash rather than an empty string — so it is guarded, not assumed.
PY="${PY:-$(ls -d "${LOCALAPPDATA:-/nonexistent}"/hermes/tools/python-*/python.exe 2>/dev/null | head -1)}"
[ -n "$PY" ] || PY="$(command -v python3 || true)"

version="$(awk '/<artifactId>agentic-os-parent<\/artifactId>/{f=1} f && /<version>/{gsub(/.*<version>|<\/version>.*/,""); print; exit}' pom.xml)"
version="${version%-SNAPSHOT}"
if [ -z "$version" ]; then echo "could not read the version from pom.xml" >&2; exit 1; fi
out="$here/dist/agentic-os-$version"

echo "== release $version"

if [ "$gates" = 1 ]; then
  echo "-- tests"
  "$MVN" -B -q test
  echo "-- documentation"
  "$PY" tools/docs_check.py
  "$PY" tools/ui_lang.py
  "$PY" tools/lang_audit.py > /dev/null
  "$PY" tools/inventory.py > /dev/null
fi

echo "-- jar"
# A running instance holds the jar open on Windows; the rename inside repackage then fails
# with a message about .original that says nothing about the cause.
"$MVN" -B -q -DskipTests package || {
  echo "the build failed — if a dev instance is running, stop it first (it locks app/target/*.jar)" >&2
  exit 1
}
jar="$here/app/target/agentic-app-$version-SNAPSHOT.jar"
[ -f "$jar" ] || { echo "no jar at $jar" >&2; exit 1; }

# A jar built from a stale core module runs but fails on start; the check is cheap.
if command -v unzip > /dev/null; then
  embedded="$(unzip -l "$jar" | grep -o 'agentic-core-[0-9.]*-SNAPSHOT.jar' | head -1)"
  [ -n "$embedded" ] || { echo "the jar carries no core module" >&2; exit 1; }
fi

rm -rf "$out"
mkdir -p "$out"

cp "$jar" "$out/agentic-app-$version.jar"
cp .env.example "$out/"
cp README.md LICENSE THIRD-PARTY-LICENSES.md "$out/"
mkdir -p "$out/docs"
cp -r docs/manual/en "$out/docs/manual-en"
cp -r docs/adr "$out/docs/adr"
cp -r docker "$out/docker"

# The package must not carry secrets or state, whatever a person did locally.
for forbidden in .env data; do
  if [ -e "$out/$forbidden" ]; then echo "a release must not contain $forbidden" >&2; exit 1; fi
done

# The count comes from the reports, not from memory: a release note that says
# "all tests pass" without a number is a slogan.
reports="$(ls app/target/surefire-reports/TEST-*.xml core/target/surefire-reports/TEST-*.xml \
            gateway/target/surefire-reports/TEST-*.xml 2>/dev/null || true)"
count_of() {
  [ -z "$reports" ] && { echo 0; return; }
  # shellcheck disable=SC2086
  grep -ho "$1=\"[0-9]*\"" $reports 2>/dev/null | grep -o '[0-9]*' | awk '{s+=$1} END {print s+0}' || echo 0
}
tests="$(count_of tests)"
fails="$(count_of failures)"
if [ "$tests" = 0 ]; then
  verified="- the gates were **not** run for this build (\`--no-gates\`), so this note carries no test numbers."
else
  verified="- $tests tests, $fails failures (from this build's surefire reports)."
fi


if [ "$images" = 1 ]; then
  echo "-- images"
  # A function named docker would shadow the binary it calls; an array does not.
  if command -v docker > /dev/null; then
    DOCKER=(docker)
  else
    DOCKER=(wsl.exe -d Debian -u root -- docker)
  fi
  # The image copies gateway/target/lib, so the classpath is prepared first. Without this the build
  # fails at COPY and the release ships containers nobody built.
  MVN="$MVN" bash tools/gateway-image.sh > /dev/null
  "${DOCKER[@]}" build -q -f docker/Dockerfile.gateway -t "agentic-os/gateway:$version" . > /dev/null
  "${DOCKER[@]}" build -q -f docker/Dockerfile.sandbox -t "agentic-os/sandbox:$version" . > /dev/null
  {
    echo "# images built on $(uname -s) $(date -u +%Y-%m-%dT%H:%MZ)"
    echo "# they are local: nothing here pushes them to a registry."
    for name in gateway sandbox; do
      id="$("${DOCKER[@]}" image inspect "agentic-os/$name:$version" --format '{{.Id}}' 2>/dev/null || echo unknown)"
      size="$("${DOCKER[@]}" image inspect "agentic-os/$name:$version" --format '{{.Size}}' 2>/dev/null || echo 0)"
      printf '%s  agentic-os/%s:%s  %s bytes\n' "$id" "$name" "$version" "$size"
    done
  } > "$out/IMAGES.txt"
  tail -2 "$out/IMAGES.txt"
  images_note=1
fi

if [ "${images_note:-0}" = 1 ]; then
  containers_note="- **The images were built by this release, on this machine.** \`IMAGES.txt\` carries"
  containers_note="$containers_note their ids and sizes; nothing pushes them to a registry, so a person who"
  containers_note="$containers_note receives the package still builds them."
else
  containers_note="- **The containers are sources, not images.** \`docker/\` carries both Dockerfiles and a"
  containers_note="$containers_note smoke test that proves the door on real Docker; nothing here builds or signs"
  containers_note="$containers_note an image for you, and no registry is configured."
fi

{
  echo "# agentic·os $version"
  echo
  echo "Built from $(git rev-parse --short HEAD) on $(date -u +%Y-%m-%dT%H:%MZ)."
  echo
  echo "## Run it"
  echo
  echo '```bash'
  echo "java -jar agentic-app-$version.jar --agentic.llm=stub --agentic.auth.mode=dev"
  echo "# http://localhost:8080/  — no key, no network, no state outside ./data"
  echo '```'
  echo
  echo "For a real model, copy .env.example, fill in a key and pass it through the"
  echo "environment. The ledger records a fingerprint, never the key."
  echo
  echo "## What this release contains"
  echo
  echo "- the jar, the example environment, the manual (English) and the ADRs,"
  echo "- a checksum list (\`SHA256SUMS\`)."
  echo
  echo "## What is known missing"
  echo
  echo "$containers_note"
  echo "- **TLS inspection is not implemented** (W5.5): the gateway sees a CONNECT"
  echo "  host and port, not the method or the path."
  echo "- The stub is a demo voice, not a model. It answers from a script."
  echo
  echo "## How this was verified"
  echo
  echo "$verified"
  echo "- \`tools/docs_check.py\` OK; the language gate clean (when the gates ran)."
  echo "- **The install has not been tested by this build.** Running it from outside"
  echo "  the repository is the part a person would get wrong; \`tools/install-check.sh"
  echo "  <this directory>\` does exactly that and leaves an \`INSTALL-CHECK.txt\`. A"
  echo "  package published without that file is a package nobody ran."
} > "$out/RELEASE-NOTES.md"

( cd "$out" && if command -v sha256sum > /dev/null; then
    sha256sum agentic-app-"$version".jar .env.example > SHA256SUMS
  else
    shasum -a 256 agentic-app-"$version".jar .env.example > SHA256SUMS
  fi )

echo "-- package"
( cd "$out" && find . -type f | sort | while read -r f; do printf '%8d  %s\n' "$(stat -c%s "$f" 2>/dev/null || stat -f%z "$f")" "$f"; done )
echo
echo "release ready: $out"
