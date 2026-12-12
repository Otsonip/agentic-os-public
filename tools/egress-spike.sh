#!/usr/bin/env bash
# W5.0 spike: prove the egress boundary before building the sandbox.
#
#   bash tools/egress-spike.sh            # run the proof
#   bash tools/egress-spike.sh --down     # remove the network and the gateway container
#
# What it proves, in this order:
#   1. a container on an --internal network has no route out (literal IP, DNS name);
#   2. the same container can reach exactly the hosts the gateway allows, through the gateway;
#   3. every attempt is recorded by the gateway (ALLOW / DENY with the host).
#
# The gateway is a container, not a service on the host: a container cannot route to the host's
# loopback through an internal bridge, and Docker Desktop's firewall makes host.docker.internal a
# coin flip. Attaching the proxy to both networks is the shape the real thing will use.
set -euo pipefail

export PATH="/c/Program Files/Docker/Docker/resources/bin:/usr/bin:/bin:/mingw64/bin:/c/WINDOWS/system32"
NET=agentic-sbx
GW=egress-gateway
ALLOW=example.com
DENY=github.com
ROOT="$(cd "$(dirname "$0")/.." && pwd)"

if [[ "${1:-}" == "--down" ]]; then
  docker rm -f "$GW" >/dev/null 2>&1 || true
  docker network rm "$NET" >/dev/null 2>&1 || true
  echo "removed $GW and $NET"
  exit 0
fi

docker network inspect "$NET" >/dev/null 2>&1 || docker network create --internal "$NET" >/dev/null
docker rm -f "$GW" >/dev/null 2>&1 || true
docker run -d --name "$GW" --network "$NET" \
  -v "$(cygpath -w "$ROOT/tools/egress-proxy.mjs" 2>/dev/null || echo "$ROOT/tools/egress-proxy.mjs"):/proxy.mjs:ro" \
  node:alpine node /proxy.mjs --port=3128 --allow="$ALLOW" >/dev/null
# Give the gateway a second interface with egress; the sandbox network itself stays internal.
docker network connect bridge "$GW" >/dev/null
sleep 2

status() { # url [proxy]
  local args=(-s -m 20 -o /dev/null -w "%{http_code}")
  if [[ -n "${2:-}" ]]; then
    docker run --rm --network "$NET" -e https_proxy="$2" curlimages/curl:latest "${args[@]}" "$1" 2>/dev/null || true
  else
    docker run --rm --network "$NET" curlimages/curl:latest "${args[@]}" "$1" 2>/dev/null || true
  fi
}

echo "1. direct, no proxy:"
echo "   https://$ALLOW -> $(status "https://$ALLOW/" )   (expected 000: no route)"
echo "   literal 1.1.1.1:443 -> $(docker run --rm --network "$NET" alpine sh -c 'nc -w 4 -z 1.1.1.1 443 && echo REACHED || echo BLOCKED' 2>/dev/null)"

echo "2. through the gateway (allow=$ALLOW):"
echo "   https://$ALLOW -> $(status "https://$ALLOW/" "http://$GW:3128")   (expected 200)"
echo "   https://$DENY -> $(status "https://$DENY/" "http://$GW:3128")   (expected 000: denied)"

echo "3. gateway log:"
docker logs "$GW" 2>&1 | tail -4
