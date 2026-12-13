#!/usr/bin/env bash
# Build the sandbox image from sandbox/deps.lock and prove the build did not change the lockfile.
#
#   tools/sandbox-build.sh [tag]
#
# Determinism is the point: the lockfile is the only input, so the same lock must produce the same image
# and building must never rewrite it. A build that edits its own input cannot be reviewed.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
TAG="${1:-agentic-sandbox:local}"
LOCK="$ROOT/sandbox/deps.lock"

[ -f "$LOCK" ] || { echo "no sandbox/deps.lock — approve a request first"; exit 1; }

BEFORE=$(sha256sum "$LOCK" | cut -d' ' -f1)
echo "deps.lock sha256:$BEFORE ($(grep -vc '^#' "$LOCK" || true) entries)"

docker build -f "$ROOT/sandbox/Dockerfile" -t "$TAG" "$ROOT"

AFTER=$(sha256sum "$LOCK" | cut -d' ' -f1)
if [ "$BEFORE" != "$AFTER" ]; then
  echo "the build changed deps.lock — that is a bug, not a feature" >&2
  exit 1
fi
echo "built $TAG; deps.lock unchanged"
