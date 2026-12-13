# The public export

The public repository (`Otsonip/agentic-os-public`) is a **curated export**, not a second source. It has one
commit, no history, no branches and no issues carried over from the private side. The private repository stays
the single source of truth.

Two rules define it:

1. **English only.** Not "mostly English": a file that reads as Finnish is refused, not translated at export
   time. Translation is a change to the source, reviewed like any other.
2. **Allowlist only.** `docs/PUBLIC-MANIFEST.txt` names what goes. Nothing is published because it happened
   to be in a directory; a file that is not named cannot leak.

## What goes

| Part | In the manifest | Notes |
|---|---|---|
`README.md`, `LICENSE`, `THIRD-PARTY-LICENSES.md` | yes | the licence of the public copy is decided separately (below) |
`docs/manual/en/` | yes | the manual: the only long-form document written in English |
`docs/architecture/` | yes | the diagrams, HTML, self-contained |
`docs/*.md` | only when English | currently 7 of 76 |
`core/ app/ gateway/ spec/ skills/ views/ tools/ pom.xml` | `--with-code` | source is published only after the language gate passes |
`data/`, `.env`, `tmp/`, `brand/raw`, `brand/out` | never | secrets, runtime state, masters |

## The two gates

Both run on the **exported copy**, not on the repository, because that is what would be published.

```
language   every .md/.java/.html/.json/.sh/.py/.lua/.css is scored: Finnish function words and the letters
           the Finnish letters a-umlaut and o-umlaut per word. Above 0.4 the file is named and the
           export stops.
identity   personal paths (. . .), account names, key-shaped strings.
```

The language gate exists because a Finnish comment in a public Java file is a signal that the public side is a
dump, not a product. The identity gate exists because a path is a fingerprint: it says which machine, which
account, which habits.

## Publishing

```bash
tools/publish-public.sh --prepare                  # the documentation set
tools/publish-public.sh --prepare --with-code      # plus source
# read it. open the manual. check the diagrams.
tools/publish-public.sh --push ../agentic-os-mirror
```

`--prepare` never touches the network; `--push` never rebuilds. What was reviewed is what goes out, and the
push carries the source commit hash in its message so the two sides can be compared later.

### One commit, written over the remote

The mirror's history is not the project's history. `--push --force` rebuilds the local repository from nothing
(`rm -rf .git`, `git init`, one commit) and refuses unless the result really has exactly one commit, then
force-pushes it:

```bash
tools/publish-public.sh --prepare
tools/publish-public.sh --push --force
# pushed: … (1 commit(s), 91 files)
```

Four rules make the single commit trustworthy, each of them learned the hard way:

- **The archive is LF** and the mirror carries a `.gitattributes` with `* text=auto eol=lf`; without it a
  Windows checkout commits CRLF and GitHub shows every line of every file as new.
- **The author is the project** (`agentic-os <noreply@otsonip.fi>`), not whoever ran the script.
- **Links to files the mirror does not carry are pruned** to plain text: a mirror with dead links is worse
  than no mirror, and `gate_links` fails the export if one survives.
- **Each gate prints how many files it read.** An MSYS path passed to a native python arrived as
  `\c\Users\…`, `rglob` found nothing, and all three gates passed over zero files — a green gate that
  inspected nothing looks exactly like a passing one.

### Visibility is a repository setting, not a file

A force-pushed mirror to a **private** repository is invisible: `https://github.com/Otsonip/agentic-os-public`
answers `404` to anyone not signed in, and `raw.githubusercontent.com` answers `404` too, even though the push
succeeded and a clone over SSH works. Flipping it is one setting — *Settings → General → Danger Zone → Change
repository visibility* — and no script in this repository can do it without a token the project does not keep.

## What the language gate currently refuses

`python tools/lang_audit.py` writes `docs/LANGUAGE-AUDIT.md` and `data/language-audit.json`.

| Area | Files in Finnish | Bytes |
|---|---|---|
app | 112 | ~640 kB |
docs | 69 | ~430 kB |
brand | 45 | (masters and copy, not exported) |
core | 23 | ~90 kB |
tools | 15 | ~60 kB |
gateway | 3 | ~20 kB |
spec, skills, views, root | 9 | ~30 kB |
**total** | **276** | **2.0 MB** |

Of the manual, 14 English files still contain Finnish fragments (the worst is `07-manual.md` at 2.27) — those
are quotes and examples that were never translated when the page was written in English.

## Publishing the source: what it takes

| Step | Scope | Done when |
|---|---|---|
1. Translate code comments | 138 files (57 app main, 55 app test, 23 core, 3 gateway) | the language gate passes with `--with-code` |
2. Translate UI strings and templates | `templates/*.html`, `views/*.lua`, messages | no Finnish text reaches a screen in the exported build |
3. Decide the licence of the public copy | one file | `LICENSE` in the mirror says what the mirror grants |
4. First source export | one `--prepare --with-code --push` | the public repo builds from its own contents |

The 138 files are the real cost. They are comments and Javadoc, not logic: the translation cannot change
behaviour, which is why it can be done in batches, one module per commit, with the suite as the only test that
matters.

## Licence of the public copy

There is nothing left to decide: **the whole work is CC0 1.0** (`LICENSE`). Code, Lua views and documentation
are public domain, so the mirror can carry the source as soon as the language gate passes.

What CC0 does not give away, and therefore what the mirror must still state plainly:

| Not covered | Where it is said |
|---|---|
the names `agentic·os` and `Otsonip`, the wordmark, the logo, the splash renders | `LICENSE`, first exclusion |
third-party components | `THIRD-PARTY-LICENSES.md` |
patents | `LICENSE`, third exclusion |

`docs/LICENSE-DOCS.md` explains the same thing at length for a reader who wants to reuse the manual.
