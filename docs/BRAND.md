# Wordmark: `agentic` raised to `os`

**Status:** decided 2026-12-07 · **Source of truth:** `app/src/main/resources/static/app.css`
(`.wm-os`, `.wm-dot`) · **Vector copy:** `brand/mark/wordmark.svg`

## The rule

The wordmark is not "agentic·os" set on one baseline. It reads as **agentic<sup>os</sup>**:

| Element | Treatment |
|---|---|
`agentic` | baseline, normal tracking |
`os` | **raised 0.14 em** (`--reg`), same letterforms, no change of weight |
the dot | belongs to `os`, sits immediately left of it, and **rises with it** — it is never a separator on the main baseline |
dot size | 0.055 em on the vector plate (0.2 em box in CSS), coral |

Two consequences worth writing down, because they are the reason the mark is not "just a wordmark":

1. **The dot is part of `os`, not between the words.** At the raised level it reads as a bullet introducing the
   exponent, which is what makes `agentic^os` legible instead of `agentic - os`.
2. **Raising is a typographic decision, not a decorative one.** At baseline the mark reads as a compound name;
   raised, it reads as a relationship — the system as a power of the agent.

## Where it is implemented

| Place | Implementation |
|---|---|
UI (home, login, headers) | HTML spans `.wm-name` / `.wm-dot` / `.wm-os`; CSS raises `.wm-os` by `var(--reg, .14em)` and the dot by `calc(-.26em - var(--reg))` |
Vector asset (logo, docs, prints) | `brand/mark/wordmark.svg` — outlines from Inter (OFL), dot as `<circle>`, `RAISE = 0.14 × cap` |
Preview | `brand/mark/wordmark-preview.html` / `.png` on the dark surface |

## Changing it

The number lives in two places and they must agree: `--reg` in `app.css` and `RAISE` in the SVG generator.
If they drift, the logo and the interface show two different marks — which is the failure mode this file exists
to prevent. Any change to the raise, the dot size or the tracking is a **brand change**, not a style tweak:
record it here with a date.

## Rendering the mark

`brand/mark/wordmark.svg` is the source. For raster output it is rendered once to
`brand/mark/wordmark-alpha.png` (transparent, tight crop) and the splash scripts paste that plate — the
wordmark no longer depends on a font being installed, and the raised `os` cannot drift between the vector
and the render.

Regenerate the plate when the SVG changes:

```bash
chrome --headless=old --default-background-color=00000000 --window-size=1600,400   --screenshot=tmp/wm-alpha.png file://$PWD/brand/mark/wordmark.svg
python - <<'PY'   # crop to the glyphs
from PIL import Image; im = Image.open("tmp/wm-alpha.png").convert("RGBA")
im.crop(im.getbbox()).save("brand/mark/wordmark-alpha.png")
PY
```

`--headless=old` matters: the new headless mode ignored the transparent background and produced a white
plate, which would hide the mark on any dark surface.

### How the lockup draws the vector

Two attempts to use the plate in the lockup failed the same way: scaling a plate that contains the raise
to a cap height flattens the raise, and composing a lockup SVG by shifting the wordmark group clipped the
tail. Both were reverted, and the lockup kept typesetting its letters with Inter.

The fix the note predicted — **a plate drawn at the final size, no rescale** — is what `brand/vector_mark.py`
now does. It hands Chrome the wordmark SVG at exactly the width the lockup needs, screenshots it with
`--default-background-color=00000000`, and crops to the alpha channel. There is no intermediate size and
therefore no resampling step that could flatten the exponent.

Measured, 589 px wide:

```
ink 589 × 119          (the vector's own aspect, 4.94)
bottom edge, "agentic" 118 px      bottom edge, "os"  76 px      → the raise survives
reference raster      482 × 98 (4.92)   ·   vector 474 × 96 (4.94)  → 0.4 % apart
```

The lockup is 14 % *wider* than the old font render at the same ink height: the vector's tracking is the
brand's own, and the runtime typesetting was the deviation. The eye-pair is still drawn as two ellipses
(no font involved); the credit line is still text set in Inter, which is OFL with its licence shipped —
and that is fine, because it is text, not the mark.

---

## The mockups, and what became of them

Decision 10 (2026-12-08) said a mockup is a claim until the product shows it, and that the claim belongs on this
page rather than in a chat. This is that table. Every row names the file, the one thing it argues for, and the
state of the argument in the product — a mockup that has been built is kept because it is the reference the page
is compared against, not because it is still a proposal.

Two rows point at a file that is **published**: `docs/mockups/` travels with the documentation set, because a
reader who can open the drawing can compare it with the page. The rest stay in the private tree and are named
without a path, so a public reader is never pointed at a file that is not there.

| Mockup | The argument it makes | State 2026-12-09 |
|---|---|---|
| [`attention-en.html`](mockups/attention-en.html) | a person's queue is a process stage: what waits, what answering unlocks, and how long the wait was | **built** — `/attention` renders the queue, the package behind each answer, what answering unlocks, the pending-signature state, the signing rule, a refusal with its reason, the rejection rate and the median reading time; what remains is the option list a decision offers, which the register does not carry (FR-0062) |
| [`process-time-en.html`](mockups/process-time-en.html) | a release has four time buckets (work, wait: human, wait: external, queued), and a bottleneck is a measured claim | **built** — `/process` and `/api/process` read the four buckets from the engine's transitions, and `wait: external` is null rather than zero when nothing measured it (FR-0063, shipped 2026-12-09, `ProcessTimeTest` 6); the release pipeline itself is not instrumented yet |
| `trace-e2e-en.html` — private | five layers plus a slice chosen by the question, with a gate named in the slice | **mostly built** — `/trace` renders the layers and the lenses, `/trace?q=` answers the four questions and names the layers it cannot show; the execution and topology layers are still ledger and graph (FR-0064) |
| `trace-five-layers-en.html` — private | intent → contract → plan → act → evidence as one reading of a request | **kept as a preset** — not the canonical view (O35); the data exists, the projection does not |
| `decision-walkthrough.html` (fi) — private | a decision is walked, not clicked: options, evidence, falsifier, what it unlocks | **partly built** — the package half is real in `/attention`; the options and the unlock statement are FR-0062 |

The rule that keeps this honest: a row moves to "built" when the page can be opened and the mockup's claim is
visible in it — not when the work is scheduled.
