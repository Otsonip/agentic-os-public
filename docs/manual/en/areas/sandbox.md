---
area: sandbox
owns: [core/src/main/java/fi/otsonip/agentic/core/sandbox/, sandbox/]
---

# sandbox

## 4.18 A sandbox, and the one door out

The agent can run commands — but only inside a container that has no route anywhere except a proxy that
enforces the same allowlist the broker enforces.

**The sandbox is one container per command**, removed when it exits. Every flag is the boundary:

| Flag | What it prevents |
|---|---|
| `--network=none` (default) | any network, unless a deployment attaches an `--internal` network whose only exit is the gateway |
| `--cpus`, `--memory`, `--pids-limit` | one runaway build taking the machine |
| `--read-only` + `tmpfs /tmp` (64 MB, `noexec`) | modifying the image; filling the disk |
| `--cap-drop ALL`, `no-new-privileges` | gaining a capability it was not started with |
| one bind mount at `/work` | any path to the repository, the vault or `data/` |

The timeout kills the process **and removes the container by name** (a killed `docker run` client does
not necessarily stop the container it started). Measured in Debian 13.5 + Docker 26.1.5 from the
product's own code: `sleep 30` with a 3-second limit → `exit=124 after 3099 ms`, workdir `/work`, `uid=0`
inside, `wget example.com` → blocked, `touch /etc/passwd` → read-only file system.

**Tools that exist only when there is a sandbox.** `sandbox.exec`, `sandbox.fs.read/write/list` are not
offered at all without `agentic.sandbox.image`: a capability that would fail is not offered. The host
family (`host.fs.*`) stays visible and separate — a write through `sandbox.fs.*` lands in the sandbox
workspace and is asserted not to appear in the host workspace.

**The gateway** (`gateway` module, ~350 lines, no Spring) is a CONNECT/HTTP proxy for sandbox traffic
only. The broker does not go through it ([ADR-0010](../../../adr/ADR-0010-trust-boundary.md)). Order of checks:
**token → allowlist → SSRF → connect**; a request failing any step gets a status code, an audit line and
no socket. Per-sandbox tokens are short-lived and compared in constant time; loopback, private,
link-local (including `169.254.169.254`), multicast and `fc00::/7` are refused even when a rule names
them, and the name is resolved once so the address cannot change between the decision and the connect.

Measured end to end against the real gateway in Debian, with `curl` as the client:

```
example.com (allowlisted)   -> 200, 8 343 bytes tunnelled
github.com  (not listed)    -> 403 at CONNECT, never dialled
no token                    -> 407
audit: kind=egress actor=sbx1 target=example.com:443 verdict=allow bytes=8343 ms=1675
       kind=egress actor=sbx1 target=github.com:443  verdict=deny  reason="not on the allowlist"
```

- **Proof:** `DockerSandboxTest` (8) asserts the argv rather than trusting the comment, including the
  cleanup after a timeout; `SandboxDockerTest` (4, tagged `docker`) runs the built image itself: `echo`
  returns its output, `curl` reports no route, a file the harness wrote is visible at `/work`, and
  `sleep 30` under a 3 s limit is killed with a non-zero exit; `SandboxToolsTest` (6) that the tools appear only with a sandbox and that a
  write cannot cross from the sandbox into the host workspace; `ProxyTest` (9) over real sockets that a
  denied host is never dialled (the echo server counts zero connections), that 407 is answered without
  a valid token, that loopback is refused even when allowlisted, and that the proxy credential is not
  forwarded upstream.

The image is `agentic-os/sandbox:0.1.0`, built from `docker/Dockerfile.sandbox`. The application picks it
up with `--agentic.sandbox.image` (and on Windows `--agentic.sandbox.docker="wsl.exe -d Debian -u root --
docker"`), after which the catalog grows from 42 tools to 46 — the four `sandbox.*` tools exist only when
something can run them.

## 4.25 A dependency request is not an install

Pre-baked images are the right default — reproducible builds, no supply-chain hole at run time — but they
rot when the only way to change them is "someone remembers to edit the Dockerfile". So the agent has one
narrow door:

```
sandbox.deps.request {package, version, reason}   → a queue entry (data/sandbox-deps.json)
POST /api/sandbox/deps/{id}/approve|reject        → a person decides
approve                                           → one line in sandbox/deps.lock
tools/sandbox-build.sh                            → docker build; the lockfile must be unchanged after
```

- **Three states, never merged:** *requested* (data), *approved* (a lockfile line), *installed* (a rebuilt
  image). The tool cannot reach the third, which is the point — a sandbox that installs its own
  dependencies can install anything.
- **The reason is required**, because the reason is what a person reviews. A request without one is
  refused at the tool, not silently queued.
- **Approval twice is not a second install**: only a pending request can be decided, and the lockfile
  refuses duplicates.
- **The build cannot rewrite its own input**: `tools/sandbox-build.sh` hashes `deps.lock` before and after
  `docker build` and fails if it changed.

- **Proof:** `SandboxDepsTest` (6) — a request leaves the lockfile untouched, approval writes exactly one
  line, a second approval is a no-op, a rejection keeps the reason and writes nothing, comments and blank
  lines are ignored, and a request without a package is refused. `SandboxToolsTest` (7) — the tool exists
  only with a sandbox and returns `installed:false`.
