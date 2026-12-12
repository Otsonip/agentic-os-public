# PRODUCT — the product and design frame

**Date:** 2026-12-05 · **State:** in force until the promise changes, then this is checked first
**Visual truth:** [`BRAND.md`](BRAND.md) (this document does not repeat it)
**Architecture:** [`ARCHITECTURE.md`](ARCHITECTURE.md) · **Development model:** [`DEVELOPMENT.md`](DEVELOPMENT.md)

> **First principle:** the AI uses the system, a person watches and approves. The product exists to make the
> person's **decision** cheap, not their work. The whole model: [`OPERATING-MODEL.md`](OPERATING-MODEL.md).

This is the document a new feature is checked against before it is built, and again before it is merged. If a
feature does not strengthen one of the sentences below, it is the wrong feature — or this document is out of date
and must change first.

---

## 1. What the product is

**agentic·os** is a desk where the agent builds the interface from a request: it answers not with a card or a page
but with a validated view whose numbers come from the simulator and whose history can be browsed. The same
machinery produces a 2D view, a 3D space and a version for the glasses — not three products.

One sentence that may appear in marketing: **"Ask, and get an instrument — not a page."**

## 2. Five claims

Every claim is testable, and every one has a price. If a claim no longer holds, the product has become a
different product.

| # | Claim | What it requires | Where it is tested |
|---|---|---|---|
| **1** | Any need becomes a view | the library + validation + a model that writes no HTML | UC-01, C-01 |
| **2** | Numbers come from the system, not the model | `$` bindings, `Provenance`, `InputFingerprint` | C-02, UC-02 |
| **3** | A view has a history and branches | `UiVersion`, the DAG, checkout, diff, VersionBar | UC-02, UC-03 |
| **4** | One dataset, different projections (2D, 3D, glasses) | `Scene.Model` + two renderers + an equivalence test | UC-04, V-01 |
| **5** | A view can show its own birth from documents | `TraceModel`, links, gaps | UC-05 |

Claims 1–3 are the core of the product. 4 is the differentiator. 5 is the one that makes the product credible to
a technical buyer — and it is also the only one that can honestly fail.

## 3. Audiences and what they are shown

| Audience | What they ask | What is shown | What is not |
|---|---|---|---|
| A first-time user | "what is this?" | UC-01 (30 s) | boundary tests |
| A technical buyer | "is this really generative?" | UC-05 (the trace), C-02 (truth) | marketing language |
| A decision-maker | "can I decide with this?" | UC-03 (branches + locking) | TLA+ detail |
| A technical audience / a fair | "where is the boundary?" | C-01…C-03, V-03 | — (the boundary is the content) |

The order is always **show → prove → bound**. A boundary test is never shown first, and never without being
explained.

## 4. Design frame

1. **A claim first.** A view starts with a sentence that carries one number. No heading called "Summary".
2. **One grammar.** Hero → strip → evidence → controls. The same in 2D, in 3D and in the trace view.
3. **Provenance is content, not a footer.** Every interactive control says where its number came from and how long
   it took.
4. **State is a component.** `SurfaceState`: building / empty / error / stale. A half view is never shown.
5. **Coral only in actions and identity.** One coral element per view is a rule, two is an exception, four is a
   bug.
6. **No decoration at the data's expense.** A sparkline without an explanation is decoration. 3D without meaning
   in its depth is decoration. Glow, isometric views and dark plates belong in concept art, not the product.
7. **Determinism is a promise.** Same input + same seed = same result. That is why this is an instrument and not a
   demo.
8. **Microtypography is capitalised and readable.** Nine pixels without contrast is a bug.

## 5. Brand direction

- **One identity:** otsonip · agentic·os, one mark (the eye-pair), no second mark and no "an Otsonip product" line.
  The rules: `BRAND.md`.
- **The eye-pair is a state:** rest / thinking / streaming. It is the only animated element in the chrome.
- **Terse, not cold:** lower case, thin lines, a lot of air, one warm accent.
- **No new visual language per feature.** If 3D, the trace and the chat look like different products, the brand is
  broken — no matter which of them is prettier.

## 6. Non-goals (at product level)

- No chat with cards in it. The chat is conversation; the view is separate and arises from a request.
- No SPA, no bundler, no React. The browser stays thin.
- No model-written HTML, CSS, SVG or JavaScript.
- No 3D charts (a 3D bar is a statistical lie), and no 3D without place or depth.
- No automatic approval of decisions a person is responsible for.
- No feature without a use case (`USE-CASES.md` S1).

## 7. How we know it works

| Signal | Measure |
|---|---|
| First impression | a new user sees a view in < 60 s without an explanation |
| Decision time | a person decides on a proposal in < 2 min without extra reading |
| Trust | 100 % of a view's numbers are `$` bindings; every view has provenance |
| History | every generated view reopens the same; a checkout destroys nothing |
| Honesty | gaps are visible and not hidden; a boundary test fails in a controlled way |
| Quality | 760 tests green, no flaky ones; every new component brings a test |

## 8. The horizon

**v0.1:** a generative view, versions, time travel, 2D/3D, the trace layer designed. — *delivered*
**v0.2:** the trace visible (UC-05), the 3D demo (UC-04), the version gaps closed (H1/H3/H4/H5). — *delivered (FR-0008 shipped 2026-12-08: `/trace` renders the five layers)*
**v0.3:** the Lua producer (G3) once the capability envelope exists; the domain proof (D-01). — *delivered*
**v0.4:** SD2 — the system takes a finished spec from the sandbox to the gate; see
[`SELF-DEVELOPMENT.md`](SELF-DEVELOPMENT.md) §7. — *the current edge*
**Never without a separate decision:** WebGL, a second UI protocol, a cloud account, multi-node coordination.
