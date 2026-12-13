# Release and licence

**Date:** 2026-12-07, updated 2026-12-08 · **State:** the licence is decided (CC0); the release process is still a
proposal · **Related:** FR-0043, the repository `Otsonip/agentic-os`

Two different questions that get mixed up easily: **how this is released** (distribution) and **under what terms**
(the licence). Distribution can happen privately without a licence decision; a licence is needed the moment
someone other than you sees the code.

---

## 1 · The licence: decided

The project was proprietary for a day and is now **CC0 1.0** for everything — code, Lua views, documentation. The
reason is in `LICENSE`: this is a learning project, not a product, and a closed repository that will be out of date
in a year is worth nothing to anyone.

The four options that were on the table, kept because the reasoning still applies if this ever becomes a product:

| Option | What it means | Who it suits | Risk |
|---|---|---|---|
| **A. Proprietary ("All rights reserved")** | nobody may use, copy or modify without permission; a `LICENSE` says so | a product you intend to sell; partners and customers see the terms instead of guessing | no community, no outside contributions |
| **B. Source-available (BUSL 1.1 / PolyForm Noncommercial)** | the source is visible, commercial use is restricted; it becomes open after a set time | you want to show the work (portfolio, grants, hiring) without handing a competitor a free product | understanding the licence takes effort; not OSI-approved |
| **C. Open core (AGPL-3.0 core + a commercial hosted service)** | an open core; AGPL forces a service provider to share changes | if the product is a cloud service you want to protect | AGPL drives some enterprise users away |
| **D. Permissive (Apache-2.0 / MIT)** | anyone may do anything, including build a competing product | if the goal is to have a standard adopted, not to sell a product | you cannot prevent competition; patent cover only in Apache |
| **E. CC0 (chosen)** | public domain; no attribution, no conditions | a learning project, a portfolio, a gift | no exclusivity at all, and patents are not granted |

CC0 was chosen because there is no product to protect. Note what it does **not** give away, and which the files
therefore state: the names `agentic·os` and `Otsonip`, the wordmark, the logo and the splash renders (CC0 waives
copyright, not trademark), third-party components, and patents.

### Three things that had to be settled with the licence

1. **Third-party notices.** Spring Boot, Jackson, Thymeleaf, LuaJ, json-schema-validator and htmx are different
   licences (Apache-2.0, MIT, BSD). Apache-2.0 *requires* keeping the licence texts. Without
   `THIRD-PARTY-LICENSES.md` a distribution is formally incomplete. — **done**, and asserted by
   `LicenceFilesTest`.
2. **Contributions.** If anyone other than you writes code, you need either a CLA or a DCO. CC0 makes this
   simpler: there is no relicensing question, because there is nothing to relicense.
3. **The name and the logo.** `agentic·os` and the brand assets are a different thing from the code. The trademark
   need not be registered now, but the licence should say the name and logo are outside it. — **done.**

---

## 2 · Release: what "release" means here

Three different releases that can happen at different times:

| Release | Content | Audience | When |
|---|---|---|---|
| **Demo** | a running instance (stub or a pinned model), a 10-minute path | a partner, an investor, a recruiter | as soon as one path is stable |
| **Distribution** | `agentic-app.jar` + `Dockerfile` + `docker-compose.yml` + `.env.example` + the `docs/` set + checksums | a technical user | when the install has been tested on a clean machine |
| **Source** | the repository visible | developers | after the licence decision — **done, as a public documentation mirror** |

**No GitHub Actions yet** — that is still the right call at this stage: a release with four commands, run by hand
once, is easier to understand than a pipeline nobody has run. A release is therefore made by a script
(`tools/release.sh`), and Actions arrive only once the script has worked three times.

The public documentation mirror is a separate, two-step act: `tools/publish-public.sh --prepare` builds and scans
it, `--push` publishes what a person approved. See `PUBLIC-EXPORT.md` and `PUBLIC-SELECTION.md`.

### The minimum content of a release (version 0.1.0)

```
agentic-os-0.1.0/
  agentic-app.jar            java -jar, --agentic.llm=stub works without a key
  docker/                    gateway + sandbox images
  docs/                      the manual + the ADRs + INVENTORY
  .env.example               keys live on site, never in the package
  SHA256SUMS
  RELEASE-NOTES.md           what works, what does not (W5.0c proven by the smoke test, W5.5 open)
```

The release gates are the same as in development: tests green, `docs_check` OK, `inventory.py` run, and neither
`data/` nor `.env` included. Checksums exist so a distribution can be verified without GitHub.

### What blocks a release now

1. ~~**No version tag.**~~ Tagged **v0.1.0** on 2026-12-09 at the commit the package was built from, after a
   `release.sh --images` run whose `IMAGES.txt` and `SHA256SUMS` ship beside the jar. The tag is annotated and
   says which claims the release stands on (attestation, attention, process time, the trace layers) and which it
   does not (the eighteen adversary cells with no mechanism).
2. **The images are built, not published.** `tools/release.sh --images` builds both and writes `IMAGES.txt`
   with the ids and sizes (`agentic-os/gateway:0.1.0`, `agentic-os/sandbox:0.1.0`); `tools/egress-smoke.sh`
   proves the door on real Docker: on 2026-12-08 it printed four PASSes — no route without the proxy, an
   allowlisted host through the gateway, a 403 and no tunnel for a host that is not on the list, and both
   verdicts in `egress-audit.log`. What is missing is a registry and a signature — nothing here pushes, and a
   person who receives the package still builds the images themselves.
3. **The install is tested on two platforms, not on a stranger's machine.** `tools/install-check.sh` runs the
   package from a directory outside the repository, with no key and no data directory, and leaves
   `INSTALL-CHECK.txt`. It has passed on Windows 11 (JDK 21.0.12) and Debian 13 under WSL2 (JDK 21.0.13.1).
   macOS, a bare-metal Linux host and a different JDK are untested — and a package cannot prove a machine its
   author has not seen.

None of these is architecture. They are worth doing before the release is discussed outside, because the first
impression is the install, not the architecture.

### The two commands, now that they exist

```bash
tools/release.sh                  # gates + dist/agentic-os-0.1.0
tools/install-check.sh ../copy     # run the package from outside, leave a receipt
```

### The two receipts

```
# Windows 11, JDK 21.0.12
-- start page: 200, lang="en"      -- /ops: 200
install check: PASS (this machine, this JVM)

# Debian 13 (WSL2), OpenJDK 21.0.13.1
-- start page: 200, lang="en"      -- /ops: 200
install check: PASS (this machine, this JVM)
```

Both runs started from a temporary directory, with `OPENROUTER_API_KEY` unset, and wrote their state to
`./data` under that directory. The receipt is **appended**, not overwritten, so one package can carry one
block per platform — and a reader can see which machines actually ran it:

```
---                                       <- appended once per platform
install check: PASS
where:  MSYS_NT-10.0-26300, java 21.0.12.1
---
install check: PASS
where:  Linux 6.18.33.2-microsoft-standard-WSL2, java 21.0.13.1
```
 The second one had to be reached through a normalised script: a shell script
checked out with CRLF line endings dies on `set -o pipefail` with `invalid option name`, which is why
`.gitattributes` pins `*.sh` to LF.

### What the scripts refuse

`release.sh` refuses to include `.env` or `data/`, reads the test count from the surefire reports rather than a
memory of it, and writes a `RELEASE-NOTES.md` that names what is missing. `install-check.sh` refuses a package
directory inside the repository, because an app that quietly reads a file next to itself would pass a check run
from its own folder.

---

## 3 · Comparison: how Strutline solved the same problem

Strutline's `Acknowledgements` page shows a solution in two parts, worth copying:

| Item | Licence |
|---|---|
| Lua (the language) | MIT (PUC-Rio) |
| LuaJ 3.0.1 (the Java port) | MIT |
| Fengari (Lua in the browser) | MIT |
| Four typefaces | CC0 1.0 |
| **"the set itself"** (the `.strutline` documents) | **CC0 1.0** (`COPYING`) |
| Full texts | `THIRD-PARTY-LICENSES.org` |

Three lessons:

1. **Documents and code can carry different licences.** They made the *set* (the documents) CC0 but claimed
   nothing about the Java engine's licence. The same split worked here: documentation CC0, code proprietary, for a
   day — and now everything is CC0 because there is nothing to protect.
2. **Third-party texts in their own file**, not inside the licence. `THIRD-PARTY-LICENSES` is read and updated;
   `LICENSE` is short and stable.
3. **Say where the licence does not reach.** They list the typefaces separately, because a font's licence is not a
   document's. Here the same applies to the brand assets and the name.
