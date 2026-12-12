#!/usr/bin/env bash
# Host-mode proof (ADR-0009): on native Linux — and inside WSL2, which is the same kernel — a gateway
# running as a *plain process on the host* is reachable from an --internal network, so the gateway does
# not have to be a container.
#
#   bash tools/egress-spike-host.sh [gateway-ip] [port]
#
# Prerequisite: the gateway is already listening (e.g. `python3 tools/egress-proxy.py --port 3128
# --allow example.com`) and Docker is running on this machine.
set -uo pipefail

NET=sbx
PORT=${2:-3128}
ALLOW_HOST=example.com
DENY_HOST=github.com

docker network inspect "$NET" >/dev/null 2>&1 || docker network create --internal "$NET" >/dev/null
GW=${1:-$(docker network inspect "$NET" -f '{{(index .IPAM.Config 0).Gateway}}')}

code() { # url [proxy]
  if [ -n "${2:-}" ]; then
    docker run --rm --network "$NET" -e https_proxy="$2" curlimages/curl:latest \
      -s -m 20 -o /dev/null -w '%{http_code}' "$1" 2>/dev/null
  else
    docker run --rm --network "$NET" curlimages/curl:latest \
      -s -m 10 -o /dev/null -w '%{http_code}' "$1" 2>/dev/null
  fi
}

echo "bridge gateway: $GW (gateway port $PORT)"
printf '1. direct, no proxy      https://%s -> %s   (expect 000)\n' "$ALLOW_HOST" "$(code "https://$ALLOW_HOST/")"
printf '2. via host gateway      https://%s -> %s   (expect 200)\n' "$ALLOW_HOST" "$(code "https://$ALLOW_HOST/" "http://$GW:$PORT")"
printf '3. not on the allowlist  https://%s -> %s   (expect 000)\n' "$DENY_HOST" "$(code "https://$DENY_HOST/" "http://$GW:$PORT")"
echo "4. gateway log:"
tail -4 /tmp/egress.log 2>/dev/null || echo "   (no /tmp/egress.log — is the gateway running with that log?)"
