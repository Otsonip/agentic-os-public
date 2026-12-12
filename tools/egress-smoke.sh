#!/usr/bin/env bash
# W5.0c: a sandbox with no route out, and a gateway that is the only door.
#
#   tools/egress-smoke.sh            # build both images, run the three probes
#   tools/egress-smoke.sh --keep     # leave the containers running for a look
#
# The three claims this proves, in order of what would break first:
#   1. a process on the sandbox network has no route to the internet at all,
#   2. through the gateway it reaches an allowlisted host,
#   3. through the gateway it is refused a host that is not on the list — and the
#      refusal is written to the audit file.
#
# Run it where Docker is: this script is Linux-flavoured (it uses docker
# networking directly). On Windows the same commands work inside WSL.
set -euo pipefail

here="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$here"

tag="${TAG:-0.1.0}"
net="sbx-w5"
keep=0
for a in "$@"; do [ "$a" = "--keep" ] && keep=1; done

allow="example.com:443,api.github.com:443"
audit="$(mktemp -d)/egress-audit.log"

cleanup() {
  if [ "$keep" = 1 ]; then echo "kept: gateway=$gw sandbox=$sbx (docker rm -f)"; return; fi
  docker rm -f "${sbx:-}" "${gw:-}" > /dev/null 2>&1 || true
  docker network rm "$net" > /dev/null 2>&1 || true
}
trap cleanup EXIT

echo "== building images"
docker build -q -f docker/Dockerfile.gateway -t "agentic-os/gateway:$tag" . > /dev/null
docker build -q -f docker/Dockerfile.sandbox -t "agentic-os/sandbox:$tag" . > /dev/null
echo "   agentic-os/gateway:$tag, agentic-os/sandbox:$tag"

echo "== network"
docker network rm "$net" > /dev/null 2>&1 || true
# --internal means: no default gateway, no NAT, no route to the host.
docker network create --internal "$net" > /dev/null

# The policy is a mounted file: a rule that ships inside an image cannot be reviewed.
mkdir -p "$(dirname "$audit")"
cat > "$(dirname "$audit")/integrations.json" <<JSON
{ "hosts": [
  { "source": "spike", "host": "example.com", "port": 443, "for": "both", "note": "smoke test" },
  { "source": "spike", "host": "api.github.com", "port": 443, "for": "both", "note": "smoke test" }
] }
JSON

chmod 777 "$(dirname "$audit")"
# The proxy token is a Basic credential: user = sandbox id, password = secret.
# A fixed secret is a spike-grade token; the app issues per-sandbox tokens with
# an expiry, and this script proves the door, not the key management.
secret="$(head -c 16 /dev/urandom | od -An -tx1 | tr -d ' \n')"
gw="$(docker run -d --name gw --network "$net" \
  -v "$(dirname "$audit"):/policy:ro" -v "$(dirname "$audit"):/gw/data" \
  "agentic-os/gateway:$tag" \
  --gateway.bind=0.0.0.0 --gateway.port=3128 \
  --gateway.config=/policy/integrations.json \
  --gateway.audit=/gw/data/egress-audit.log \
  --gateway.token="$secret")"
# The gateway needs a way out itself; the sandbox does not have one.
docker network connect bridge gw > /dev/null

sbx="$(docker run -d --name sbx --network "$net" --entrypoint /bin/sh \
  "agentic-os/sandbox:$tag" -c "sleep 600")"
sleep 3

fail=0
check() { # name, expected, actual
  if [ "$2" = "$3" ]; then echo "   PASS  $1"; else echo "   FAIL  $1 (expected $2, got $3)"; fail=1; fi
}

# Runs curl inside a container and prints the status code, or "none" when curl
# itself failed (no route, DNS, timeout). The two are different failures and the
# smoke test must not confuse them.
http_in() { # container, curl args...
  c="$1"; shift
  out="$(docker exec "$c" curl -s -m 10 -o /dev/null -w '%{http_code}' "$@" 2>/dev/null)" || { echo none; return; }
  # curl prints 000 when it never completed a request; that is "none", not a code.
  [ "$out" = "000" ] && { echo none; return; }
  echo "$out"
}

echo "== 1. no route at all, without the proxy"
direct="$(http_in sbx https://example.com)"
check "direct egress is impossible" "none" "$direct"

echo "== 2. an allowlisted host, through the gateway"
ok="$(http_in sbx -x "http://sbx1:$secret@gw:3128" https://example.com)"
check "example.com through the gateway" "200" "$ok"

echo "== 3. a host that is not on the list"
# Plain HTTP, not HTTPS: for https the proxy is a CONNECT tunnel, and a refusal
# ends the tunnel (curl reports no status). A plain request is answered by the
# proxy itself, so its 403 is the proxy's own words.
denied="$(http_in sbx -x "http://sbx1:$secret@gw:3128" http://github.com/)"
check "github.com is refused with a status" "403" "$denied"
https_denied="$(http_in sbx -x "http://sbx1:$secret@gw:3128" https://github.com)"
check "and the tunnel is not opened" "none" "$https_denied"

echo "== 4. both decisions are in the audit"
rows="$(docker exec gw sh -c 'wc -l < /gw/data/egress-audit.log' 2>/dev/null || echo 0)"
rows="$(printf '%s' "$rows" | tr -dc '0-9')"
echo "   audit rows: ${rows:-0}"
[ "${rows:-0}" -ge 2 ] || { echo "   FAIL  the audit has fewer rows than decisions"; fail=1; }
docker exec gw sh -c 'tail -3 /gw/data/egress-audit.log' 2>/dev/null | sed 's/^/   | /' || true

echo
if [ "$fail" = 0 ]; then echo "egress smoke: PASS"; else echo "egress smoke: FAIL"; exit 1; fi
