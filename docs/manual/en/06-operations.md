# Operations: running, configuring, backing up

## 1. Requirements

- **Java 21** (the build targets 21; tested with Eclipse Adoptium 21.0.12).
- **Maven 3.9** for building from source.
- A model provider if you want real answers: any OpenAI-compatible endpoint plus a key. Without a key
  the app runs with a deterministic stub that answers in canned sentences — useful for demos, tests
  and screenshots, and clearly labelled as a stub in the UI.

## 2. Build and run

```bash
mvn -q -DskipTests package          # produces app/target/agentic-app-0.1.0-SNAPSHOT.jar
java -jar app/target/agentic-app-0.1.0-SNAPSHOT.jar --server.port=8088
```

`run.sh` does the same and reads `AGENTIC_API_KEY` from the environment, falling back to
`OPENROUTER_API_KEY` in the Hermes `.env`. It fails loudly if neither exists — a run without a key is
possible, but it must be a decision, not an accident.

## 3. Configuration

All settings are `agentic.*`, settable as `--agentic.x=y` or in `application.yml`.

| Setting | Default | What it does |
|---|---|---|
| `server.port` | 8080 | HTTP port |
| `agentic.api-key` | *(empty)* | provider key. Empty does **not** select a demo: chat refuses with instructions. When unset, the app reads `OPENROUTER_API_KEY` from a project-local `.env` (gitignored) — see §2 |
| `agentic.base-url` | OpenRouter-compatible default | provider endpoint |
| `agentic.model` | see `models.json` | model id; a pinned model is **one** model, never a chain |
| `agentic.data-dir` | `./data` | the whole state directory (§4) |
| `agentic.llm` | `auto` | `auto` = use a key, refuse without one; `stub` = deterministic demo; `live` = same as auto, said out loud |
| `agentic.auth.mode` | `off` | `dev` installs an auto-login filter for local demos |
| `agentic.repair-attempts` | `4` | how many corrections a turn may receive after a rejected tool call (1–5) |
| `agentic.context-budget` | `6000` | tokens of *conversation* a turn may send; older turns are replaced by a digest (the system prompt is always whole) |
| `agentic.scope-max-files` | `8` | files a single piece of work may touch before `plan.scope` proposes a split |
| `agentic.scope-max-areas` | `2` | top-level areas a single piece of work may cross |
| `AGENTIC_GITHUB_TOKEN` | *(empty)* | token for the GitHub integration; read by the broker, never shown to the model |
| `agentic.schedule.tick-ms` | `60000` | how often the scheduler asks what is due |
| `agentic.max-turns` | see properties | the turn limit per chat request |
| `agentic.sandbox.image` | *(empty)* | container image for `sandbox.*`; **empty means no sandbox tools at all** |
| `agentic.sandbox.network` | `none` | Docker network the container joins; `none` = no route anywhere |
| `agentic.sandbox.docker` | `docker` | how to reach the daemon — here `wsl.exe -d Debian -u root -- docker`, because the engine lives in WSL |
| `agentic.sandbox.cpus` / `memory-mb` / `pids` | `1.0` / `768` / `256` | hard limits per command |

**`agentic.auth.mode=dev` is a convenience, not a default.** It exists so a demo or a screenshot run
does not need a password on screen. Anyone who can reach the port is logged in as a local user; do not
expose it.

### Where the key comes from

Three places, in this order:

1. `--agentic.api-key=...` (or `AGENTIC_APIKEY` in a deployment environment) — wins when present;
2. `OPENROUTER_API_KEY` in `./.env`, read at start-up (quotes, `export`, CRLF and comments are
   handled; a missing file is simply "no key");
3. a key saved in `/settings`, which is encrypted in the vault and is what the router prefers for
   that user.

The log prints `key sha256:xxxxxxxx` (first eight hex characters of the key's digest) so two keys can
be told apart without either of them appearing anywhere. If that fingerprint changes when you did not
change anything, you are not using the key you think you are.

### What may leave the machine

Two lists, and both fail closed:

1. **Which actions exist** — `integrations.json` (built-in) plus `data/integrations.json` (override).
   The model names a provider and an action; it never supplies a URL.
2. **Which destinations exist** — the `hosts` array in the same file. A host and port that no entry
   names is refused, even when a provider is declared, and the refusal happens *before* the token is
   read, so a misconfigured deployment reports "egress denied", not "no token".

```json
"hosts": [
  { "source": "github", "for": "broker", "host": "api.github.com", "port": 443,
    "note": "the only destination the github actions may use" }
]
```

**`for` decides which enforcer the rule belongs to**: `broker` (a tool in the harness), `sandbox` (a
container through the gateway) or `both`. The shipped GitHub rule is `broker`, which is why a sandbox
starts with an empty allowlist — opening a destination for a container is always a separate act, never a
side effect of an integration.

- **No wildcards.** A rule containing `*` is refused when the policy loads, because a policy that looks
  like it allows one host and allows all of them is worse than no policy.
- **Exact host, exact port.** `api.github.com.evil.com`, `evil-api.github.com`, `api.github.com:80` and
  `https://api.github.com` (a scheme pasted into the host field) are all denied; case and one trailing
  dot are normalised.
- **Applied at boot.** The registry is read when the app starts; add a host, restart, and the log line
  `integrations: N action(s) declared` confirms the file was read.

The same object (`core/egress/EgressPolicy`) is what the gateway will enforce in W5.0b, so the
allowlist a broker checks and the allowlist a proxy enforces cannot drift apart.

## 4. The data directory

Everything that survives a restart is here. Moving or copying this directory *is* the backup.

```
data/
  sessions/          transcripts, surfaces, view mode per session
  views/             saved views and their versions
  artifacts/         <workflow>/<name>/vN.md + index.json
  memory/            <user>.json — previous session topic + last 12 turns
  jobs.json          schedule, lastScheduledAt, skippedRuns
  autonomy.json      per-role grants (areas, maxRisk, mayApproveGates)
  shares.json        share tokens (a revocation is a deletion)
  users.json         bcrypt password hashes, roles
  models.json        model choice and pin
  audit.log          append-only tool decisions
```

**Backup:** stop the process, copy `data/`. Copying while running is safe for every single file
(writes are `.tmp` + atomic move), but a live copy can catch the stores at different instants.

**Restoring:** put the directory back and start. The version store, artifacts and schedule all read
what they wrote; `RestartKeepsTheDagTest` is the test that says so.

## 5. The schedule file

```json
{"jobs": [
  {"id": "nightly", "cron": "0 3 * * *", "workflowId": "agentic-os-build",
   "enabled": true, "missedPolicy": "RUN_LATEST",
   "lastScheduledAt": "2026-12-06T01:00:00Z", "skippedRuns": 0}
]}
```

- Five cron fields, no macros, no seconds. Sunday is `0`, and when both day fields are restricted
  they are OR-ed (traditional cron behaviour, kept because changing it silently changes old rules).
- `lastScheduledAt` is the **slot** that ran, not the wall-clock time it started. That is what makes a
  restart harmless.
- `RUN_LATEST` fires only the newest missed slot and counts the rest; `SKIP` fires none and records
  them. Both record, because a skipped slot that is not recorded comes back forever.
- The file is read at startup; edit it and restart, or use the API, which writes through the same
  store.

## 6. The autonomy file

```json
{"roles": [
  {"role": "reviewer", "areas": ["reviewer"], "maxRisk": 1, "mayApproveGates": true}
]}
```

- **No file (or an empty list) means no extra rights.** A role may act only inside its named areas and
  may never approve a gate unless `mayApproveGates` is true.
- `areas` names **roles**, not step ids. The live run that taught this produced the refusal
  *"reviewer: alue reviewer ei ole sen omaa (review)"* — one line, and the mistake was obvious.
- `maxRisk` is compared with the risk of each decision; above it, the verdict is `ESCALATE` and a human
  decides.
- Policy is loaded at startup. A broken file fails closed: it grants nothing and logs why.

## 7. Operating it day to day

| Task | Where |
|---|---|
| Talk to it | `/` (chat) |
| See what agents exist and what they are doing | `/agents` (live, SSE) |
| See outputs | `/artifacts` |
| Share a view read-only | `POST /api/view/share` → `/shared/<token>` |
| Pause everything | `POST /api/supervise/cancel-all`, then `POST /api/workflow/handback?name=…` |
| See schedules and alerts | `GET /api/supervise`, `GET /api/alerts` |
| Read the docs it ships with | `/docs` (renders `docs/*.md` from disk) |

## 8. Choosing free models (and why a list is not enough)

OpenRouter's free roster is discovered from `/api/v1/models`, and metadata is a claim: a model can
advertise `tools` and then throttle every request that contains a `tools` array. Measured on one
afternoon against the discovered roster of fourteen: ten were dead on arrival (404, 403, 400 or 429
on the very first request), two worked the first time and failed the second, and only two answered
both trials with valid tool calls — `recursive/flint-v1.1:free` and
`baidu/ernie-5.5-flash-preview:free`. Re-run a week later and the numbers will differ; that is the
point of measuring rather than hard-coding.

So the product measures instead of trusting. One command classifies every catalog model:

```
java -jar app/target/agentic-app-0.1.0-SNAPSHOT.jar      --spring.main.web-application-type=none      --agentic.probe-models=run --agentic.api-key=...
```

It asks four questions per model, cheapest and most decisive first, and stops as soon as an answer
is pointless:

| Check | Question | Failure means |
|---|---|---|
| alive | does it return text at all? | `DEAD` after one retry (a 404 is not retried) |
| tools | with one tool offered, does it *call* it? | `TEXT_ONLY` — useful in conversation, useless for a build turn |
| args | is the call's JSON valid and does it carry the required field? | `TEXT_ONLY` — broken arguments would spend the repair budget every turn |
| stream | does the first fragment arrive? | `TEXT_ONLY` — the UI shows deltas; a silent model feels broken |

Each model is probed **twice** by default (`--agentic.probe-trials=2`). One success and one failure is
not a good model, it is a flaky one, and pinning to it would trade a visible failover for a silent
failure. A mixed result is therefore `FLAKY`, which the chain keeps as a last resort only.

The verdict is written to `data/model-quality.json` next to the catalog, and the catalog reads it:

- **build turns** (`freeToolModels`) get `TOOL_READY` first, ordered by measured latency, then
  unmeasured models, then `FLAKY`. `TEXT_ONLY` and `DEAD` are dropped — a chain whose purpose is
  tool calls has no use for them.
- **conversation** (`proseModels`) leads with the best writer and keeps tool models behind it.

The file is re-read when it changes, so a fresh probe takes effect without a restart. A missing file
changes nothing: the catalog behaves exactly as before, which is what keeps the tests deterministic.

### Two lanes, not one blend

It is tempting to combine a good writer that cannot call tools with a tool-caller that writes badly.
That does not work inside one turn: the tool call *is* the plan, so a model that cannot emit one
cannot take part in the loop — you would need an extra round trip to translate prose into calls, and
every translation is a new failure mode with doubled latency.

What does work is splitting by **turn type**, which the product already knows:

- a **talk turn** (`what is this?`, `who are you?`) is answerable from `self.describe` facts; the best
  prose model should write it;
- a **build turn** needs calls, arguments and repair; only a `TOOL_READY` model can do it.

`ModelCatalog.proseModels()` exists for exactly that seam. It is deliberately not wired into the
router yet: the router is one client per chain, and switching lanes needs the turn type passed down.
That is a small, testable change — and until it is made, one honest sentence beats a clever blend.

## 9. The sandbox boundary (spike)

Before a sandbox exists, its boundary is proved:

```
bash tools/egress-spike.sh          # run the proof
bash tools/egress-spike.sh --down   # remove network + gateway
```

Three facts, measured:

1. a container on the `--internal` network has **no route out** — a literal IP is refused, a name does
   not resolve;
2. the same container reaches **only** the hosts the gateway allows, through the gateway
   (`https_proxy=http://egress-gateway:3128`);
3. every attempt is recorded by the gateway: `ALLOW CONNECT example.com:443`,
   `DENY CONNECT github.com:443`.

The gateway is a container attached to both networks, not a service on the host: inside an internal
bridge a container cannot reach the host's loopback, and Docker Desktop's firewall makes
`host.docker.internal` unreliable. Measured on this machine: the host-proxy variant returned 000 for
everything, the two-network container variant worked on the first try.

### Host mode (native Linux)

On Linux the gateway can be a plain process on the host — no container, no extra unit:

```
# on the Linux host (or inside WSL2 Debian, which is the same kernel)
docker network create --internal sbx
python3 tools/egress-proxy.py --port 3128 --allow example.com &
bash tools/egress-spike-host.sh
```

Measured in Debian 13.5 with Docker 26.1.5 inside WSL2:

```
bridge gateway: 172.19.0.1 (gateway port 3128)
1. direct, no proxy      https://example.com -> 000   (expect 000)
2. via host gateway      https://example.com -> 200   (expect 200)
3. not on the allowlist  https://github.com  -> 000   (expect 000)
4. gateway log: ALLOW CONNECT example.com:443 / DENY CONNECT github.com:443
```

This is the deployment shape W5 targets: one process, one vault, one egress point. Docker Desktop
(Windows/macOS) cannot do it, because there the "host" is a VM — measured, `host.docker.internal`
answered `000` for everything.

Docker is required (Desktop with the WSL2 backend, engine 29.8.2 here; or Engine 26.1.5 inside WSL2
Debian, which is what the host-mode numbers above were taken with). Without it the spike prints a
clear failure and nothing else changes — the app itself never calls Docker yet.

**Not in this spike:** TLS interception. The gateway filters by host and port, so it can say *where* a
connection goes but not *what* it contains. That is the honest state of phase 1 and the reason W5.1
comes before any "the container can run untrusted code" claim.

### Running the sandbox and the gateway

The sandbox needs an image and a daemon; both are configuration, not code:

```bash
java -jar app/target/agentic-app-0.1.0-SNAPSHOT.jar \
  --agentic.sandbox.image=eclipse-temurin:21-jre \
  --agentic.sandbox.network=agentic-sbx \
  --agentic.sandbox.docker="wsl.exe -d Debian -u root -- docker"
```

With no image the tools are absent and the log says so — that is the default, not an error.

The gateway is its own process (module `gateway`), bound to the sandbox bridge address on Linux:

```bash
java -cp gateway/target/classes:core/target/classes fi.otsonip.agentic.gateway.GatewayMain \
  --gateway.bind=172.19.0.1 --gateway.port=3128 \
  --gateway.config=data/integrations.json --gateway.audit=data/egress-audit.log
```

Inside the sandbox that is `https_proxy=http://<sandbox-id>:<token>@172.19.0.1:3128`, plus
`--dns=172.19.0.1` on the container so names are decided too.

The DNS relay is part of the gateway and off unless asked for:

```bash
--gateway.dns=0.0.0.0:53 --gateway.dns-upstream=1.1.1.1:53
```

A name that no rule allows gets `NXDOMAIN` **locally** — the query is not forwarded, so the name is not
leaked to the upstream resolver. On a Windows host use another port for a probe: 5353 is mDNS.

- **A denial is not an error to retry.** `403 egress denied: host:port` means the host is not on the
  allowlist; the model is told the same sentence, and the audit line carries the reason.
- **Phase 1 does not decrypt TLS.** It can say *where* a connection goes, not what it says; method and
  path policy arrives with TLS interception (W5.5), and until then the broker restricts those by
  declaration.
- **Gateway down = no egress.** The sandbox keeps running but every connection fails closed; the job is
  `BLOCKED`, not silently slow.

### Approving a host for a window

A sandbox that needs an undeclared host gets `403 egress denied`. The human decision is one call:

```bash
curl -b jar.txt -H "X-XSRF-TOKEN: $XSRF" -H 'Content-Type: application/json' \
  -X POST http://localhost:8099/api/egress/grant \
  -d '{"host":"repo.maven.apache.org","port":443,"sandbox":"sbx-1","minutes":20,"reason":"a build"}'
```

- **Capped at 240 minutes.** An approval that can be granted for a year is a configuration change.
- **In force on the next connection**, no restart: the gateway re-reads `data/egress-grants.json` per
  decision and drops expired entries.
- `GET /api/egress/grants` lists them with `active` computed at read time.
- A grants file that cannot be parsed opens nothing — the last known good set stays.

### Adding a dependency to the sandbox image

The agent can ask; only a person can approve; only a rebuild installs:

```bash
curl -s http://localhost:8099/api/sandbox/deps                 # queue + current lock
curl -X POST http://localhost:8099/api/sandbox/deps/<id>/approve
tools/sandbox-build.sh                                        # docker build from sandbox/deps.lock
```

Approval appends `<package>==<version>` to `sandbox/deps.lock`; it does not touch a running sandbox and
does not fetch anything. A rejected request keeps its reason on record and changes nothing.

### Where to look when something left the machine

| File | Written by | Contains |
|---|---|---|
| `data/audit.log` | the tool loop | one JSON line per tool call: who, which tool, policy verdict, ok, ms, argument digest |
| `data/integrations-audit.log` | the broker | provider.action, status, bytes, note |
| `data/egress-audit.log` | the gateway | `kind=egress`, actor (sandbox id), target, verdict, reason, bytes, ms |
| `docs/INVENTORY.md` | `tools/inventory.py` | generated: routes, tools, components, scenarios, tests vs. FR rows |
| `skills/` | the repository | procedures as `SKILL.md`; searched by `search.skills`, loaded by `skill.load` |
| `data/context.log` | the agent loop | one line per model call: model, budget, prompt tokens, messages in/out, compacted, digest size, ms |
| `data/memory/<user>.json` | the chat controller | the transcript per session (what `/sessions` reads) |

`/network` merges all three into one list (`GET /api/network?limit=` for JSON). Both are read-only.
A missing file is an empty list, not an error — a sandbox that never ran writes no egress lines.

## 10. Troubleshooting

| Symptom | Cause | Fix |
|---|---|---|
| Every POST returns 302 to `/login` | CSRF token not sent, or you are not the owner of the view | the browser sends `X-XSRF-TOKEN` from the cookie; a raw `curl` POST must do the same and be authenticated |
| `403 FORBIDDEN` from the provider | key is wrong or points at a model your account cannot use | check `agentic.api-key`, `agentic.model`, and the provider's model list |
| Answers are canned sentences | you started with `--agentic.llm=stub` | that is the demo; the bar shows `demo` in amber. Remove the flag for live |
| Chat says "no model configured" | no key and no demo flag | add a key in `/settings`, or start with `--agentic.llm=stub` |
| `Port ... was already in use` | an older instance is still running | stop it (`taskkill /F /IM java.exe` on Windows) before starting |
| A scheduled job never fires | the job was added while the app was running (the file is read at startup) | restart, or add it through the API |
| A run stops at a gate forever | that is the design | approve it (`POST /api/approvals/approve`), or grant the role `mayApproveGates` in `autonomy.json` |
| The board says `hiljaa` / `poissa` | nobody is heartbeating | that is what presence means; a finished worker reports DONE and then ages out by TTL |

## 11. Upgrading

1. Back up `data/`.
2. Replace the jar.
3. Start. Stores read their own format; a store that cannot read a file logs an error and starts empty
   rather than corrupting the old one.

There is no migration tool yet, and no schema version in the files. That is a real limitation: adding
a field is compatible (readers ignore unknown keys), renaming one is not.
