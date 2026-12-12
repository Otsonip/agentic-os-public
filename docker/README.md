# The two containers

```
docker/Dockerfile.gateway     the door: a CONNECT/HTTP proxy that enforces the policy
docker/Dockerfile.sandbox     the room: a shell with no route out of its own
tools/egress-smoke.sh         proves both, in five checks, on real Docker
```

## Build

The gateway image is built from `mvn package` output, not from a build inside the container: a build that
reaches Maven Central from inside a container is the network access this component exists to bound.

```bash
tools/gateway-image.sh                    # mvn package; the pom copies the runtime classpath to target/lib
docker build -f docker/Dockerfile.gateway -t agentic-os/gateway:0.1.0 .
docker build -f docker/Dockerfile.sandbox -t agentic-os/sandbox:0.1.0 .
```

The `copy-dependencies` execution is bound to `package` in `gateway/pom.xml`, so `mvn package` is enough.
It was not, once: the Dockerfile copied `gateway/target/lib` and nothing produced it, so the image could not
be built from a clean checkout — and a container that cannot be built proves nothing about the boundary.
`PackagingTest.theGatewayImageCopiesWhatTheBuildActuallyProduces` now keeps the COPY path, the pom's output
directory and the script in step.

Or build both as part of a release, which also records their ids:

```bash
tools/release.sh --images      # dist/agentic-os-<version>/IMAGES.txt
```

## Run

```bash
docker network create --internal sbx
docker run -d --name gw --network sbx \
  -v "$PWD/data:/gw/data" \
  agentic-os/gateway:0.1.0 \
  --gateway.config=/gw/data/integrations.json --gateway.token=<secret>
docker network connect bridge gw          # the gateway may leave; the sandbox may not
docker run --rm --network sbx agentic-os/sandbox:0.1.0 \
  curl -s -x http://sbx1:<secret>@gw:3128 https://example.com -o /dev/null -w '%{http_code}\n'
```

The token is a Basic credential: user = the sandbox's id, password = the secret. The app issues per-sandbox
tokens with an expiry; `--gateway.token` is the spike-grade fixed secret.

## What the smoke test claims

| # | Claim | What a failure would mean |
|---|---|---|
| 1 | a process on `sbx` cannot reach the internet without the proxy | the network is not `--internal`, or something is NATing it |
| 2 | `example.com:443` works through the gateway | the policy, the token or the tunnel is broken |
| 3 | `github.com` gets a 403 and no tunnel | the allowlist is not consulted on the CONNECT path |
| 4 | both decisions are in `egress-audit.log` | the door works but nothing is written down |

Observed on 2026-12-08 (Docker 26.1.5, Debian 13): `egress smoke: PASS`, audit rows
`verdict=allow … tunnelled` and `verdict=deny … not on the allowlist`.

## What is not here yet

- **TLS inspection** (W5.5): the proxy sees `host:port` of a tunnel, not the method or the path. A `CONNECT` to
  an allowlisted host is allowed for every verb, and that gap is documented rather than papered over.
- **Per-run tokens** are issued by the app, not by this script.
- A DNS relay exists (`--gateway.dns`) and is not part of the smoke test yet.
