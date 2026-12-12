# Manual: using agentic·os

This is the hands-on half. The chapters before it explain what the system is and how it is built;
this one walks through it in the order a person actually meets it, with screenshots captured from
the running program on 2026-12-06.

Two notes before you start, so that nothing here looks like a mistake:

- **The interface is in English.** A Finnish translation of every string exists and is one click away
  in the bottom bar (`FI / EN`); nothing in this chapter depends on which one you pick.
- **Some screenshots were taken with the deterministic demo, some with a real model.** The demo is
  now opt-in (`--agentic.llm=stub`) and labelled in the bar; without a key the chat refuses instead
  of answering with canned text. Screenshots §1–§2 and §4–§11 come from the demo instance; §3 (the
  system describing itself) is a live model turn, because that answer is the model's. No password
  appears in any screenshot: the captures used `agentic.auth.mode=dev`, which logs a local user in.

---

## 1. Start it

```bash
mvn -q -DskipTests package
java -jar app/target/agentic-app-0.1.0-SNAPSHOT.jar --server.port=8099
```

Open <http://localhost:8099>. You land on a single question — *What shall we do?* — and one input. There is no dashboard, no menu of features, no onboarding: the product's opinion is
that the first thing you should see is the place where you say what you want.

![The landing page](assets/01-home.png)

What is on this screen, in order of importance:

1. **The prompt** — one line, and a **Start** button. Anything you would type into a chat
   works: a question, a plan, a whole process to model.
2. **The search** at the bottom (`Ctrl K`) — views, graphs and commands; a shortcut, not a menu.
3. **The model indicator** (`auto`) — which model answered. `auto` means the router chose; a pin
   shows the model's name and does not fall back to another.
4. **Language** `FI / EN` — switches the interface copy only. English is the product's language; Finnish
   is a translation of it.
5. **`dev`** — the signed-in account, not a language: in development auth mode every visit is logged in
   as `dev`, and the same chip is the sign-out button. A language code it is not.

## 2. Ask, and watch it work

Submitting takes you to the conversation. The panel on the left is the transcript; the right side is
empty until the agent has something to *show*, which is the difference between this and a chat window
that always keeps a sidebar.

![The conversation before the first question](assets/02-chat-empty.png)

Type a request. For the rest of this manual the example is:

> *Show the custody graph and tell me where the bottleneck is.*

What you get back is three things stacked in the transcript, in the order they happened:

![The answer, with the tool trace and the rendered view](assets/03-answer.png)

1. **The tool trace** — `graph.load {"name":"huoltajuus"} — 0.8 ms`, `simulate.run {} — 3.3 ms`,
   `ui.template {"name":"scenario"} — 43.8 ms`. This is not decoration: every capability is a tool
   call, and the trace is the list of what was actually done, with timings.
2. **The answer text** — a few sentences, no tables of numbers. The numbers belong to the view.
3. **The total** — `57 ms · whole turn`. A turn that used no model (only tools) is that fast; a
   model turn shows its own time.

## 3. Ask what this is

A fair first question, and one the product can answer without guessing. Type it:

![The factual answer and the offer](assets/09-self-answer.png)

What happens, and why it is built this way:

- The turn is classified as **conversation**, so the model is offered exactly two read-only tools —
  `self.status` and `self.describe` — and nothing that builds. The trace shows both being called:
  the facts come from `self/agentic-os.json`, the live counts from the running system.
- The answer names the three claims that are true by design (bindings, versioned artifacts, visible
  agents) and the limits it must not overstate (it is not an operating system; the sandbox is a path
  boundary).
- It ends with an **offer**: "Want me to show the architecture as a process map?"

Say yes. The model calls `self.view`, and the map appears:

![The architecture as a structure map](assets/10-self-map.png)

What is deliberately *not* on that screen: no P10/P50/P90 cards, no Monte-Carlo histogram, no "team"
sliders. Those belong to the scenario template, and dressing a layer diagram as a simulation is how
this page used to look like the custody demo with new labels. A map shows nodes and connections;
`SurfaceFactory.map` is the template that does only that, and a test asserts a map contains
`GraphCanvas` and none of `Histogram`, `Slider` or `MetricCard`.

The two graphs behind the offer are the system's own: `architecture` (request → agent turn → tools →
stores → surface) and `lifecycle` (session → turn → tool call → artifact → gate). They are ordinary
`ProcessGraph` files, so nothing special had to be added to draw them — only a template that does not
pretend to simulate them.

Asking for the second one works the same way:

![The life of one request](assets/11-self-lifecycle.png)

`self.view {"which":"lifecycle"}` — one call, a different map, the same rule: nodes and connections,
no numbers that were never simulated.

### On a phone

The start page was the one screen built at desktop width and then squeezed: the card and the Start
button ran off the right edge, the bottom bar lost its "Home", and the search label was cut to
"Sear…". Measuring it was the only way to fix it without guessing — `tools/mobile-check.mjs` walks
360×640, 390×844 and 768×1024 and fails on horizontal overflow, a control outside the viewport, or a
nav target under 40 px (32 px for the language toggle, which is secondary).

![The start page on a phone](assets/12-mobile-home.png)

What changed, and the rules behind it:

- **No horizontal scroll, ever.** `100dvh`, `min-width: 0` on grid children, and the card full width.
- **The bar is navigation, not decoration.** Home stays, as an icon with a 40 px target; the
  `Ctrl K` hint disappears because a phone has no Ctrl; the search becomes the magnifier it always
  should have been (the label stays in the DOM for screen readers).
- **Primary actions are ≥ 40 px tall**, secondary toggles ≥ 32 px. A 26 px circle is a decoration you
  cannot tap.

The chat frame passes the same measurement at all three widths: a phone can open it, type, and see
the answer without a sideways scroll.

## 4. Read the view

The right-hand panel (**VIEW**) is generated from the data the tools produced. Nothing on
it was typeset by hand:

- **Four KPI cards** — P10 (optimistic), P50 (median), P90 (risk) and the simulation time.
- **The process graph** — nodes are stages of the custody process, colour is criticality. Nodes
  carrying "100%" are on the deterministic path; the amber node is the parallel branch.
- **The critical path** — `77.68 d`, the number behind "where is the bottleneck".
- **The distribution** — the Monte-Carlo histogram of total duration (P10/P50/P90 are its
  percentiles; the histogram is why the percentiles are not guesses).
- **The parameters** — three sliders. **Moving one re-runs the simulation on the server and does not
  call the model.** That is the point of the whole architecture: a number you can interrogate is
  worth more than a number you have to trust.

The **2D / 3D** toggle re-projects server-side. Both projections show identical figures —
`ProjectionNumbersTest` is the test that keeps them identical.

## 5. What it produced, on disk

**Artifacts** (`/artifacts`) lists every file the run wrote. The page is empty until something has run: it
shows what is on disk, not a promise of what could be. Each card is one artifact: name, current version,
size, the step that wrote it, when, and two actions — **Delete** and **Run now** (run the workflow again).

![The artifacts page after one scheduled run](assets/04-artifacts.png)

Things worth noticing in that screenshot, because each is a design decision:

- **Every card is at the same version** (`v9` here, because that instance had run the workflow nine
  times). A re-run **versions** the artifact; it never overwrites. **all versions (v1→v9)** opens the
  history.
- **Deleting keeps a tombstone.** "Removed by a human" must not look like "never happened" — the card
  stays, the bytes go.
- **The content is rendered as Markdown**, and the renderer escapes before it marks anything up, so a
  model that writes `<script>` produces text, not behaviour.
- **`Run now` is a separate button** from reloading the page: a refresh must never start work.

## 6. Who is working

**Agents** (`/agents`) is the board: one row per agent, with the area it may act in, who it works for,
its state, its presence, and how long ago it was heard from.

![The agent board](assets/05-agents.png)

- **Presence is derived, not reported.** `live` is under 30 s since the last heartbeat, `quiet` under
  two minutes, `gone` after that. Nobody can claim to be alive; the
  registry computes it on every read. The board subscribes to a stream and repaints, so an agent that
  dies goes quiet in front of you rather than at your next reload.
- **Alerts sit above the table**, and there are only three of them: an agent that stopped answering,
  an agent over its budget, a run that is blocked or stuck. A quiet-but-idle agent is not an alert —
  a board that shouts about idle agents is a board nobody reads.
- **Each row can be organised**: `move` moves the agent to another area (keeping its status and its
  spent budget), `retire` removes it. A reorganisation must not refund work that was done.

## 7. Coordination

`/coord` is the low-level view: claims (who holds which area, under which fence), the message bus, and
the workflow states.

![Claims, messages and workflow status](assets/06-coord.png)

You will not need this page to use the product; you will need it the first time two agents disagree
about who is allowed to write, because a claim conflict is visible here as a holder plus a fence
number rather than as a mysterious delay.

## 8. The documentation it ships with

`/docs` renders the Markdown files in `docs/` straight from disk — the page a person reads and the
file a developer edits are the same file.

![The documentation page](assets/07-docs.png)

## 9. Share a view, without sharing the right to change it

A colleague should be able to see exactly what you see. Create a link and send it:

```bash
curl -X POST http://localhost:8099/api/view/share -b cookies.txt \
     -H "X-XSRF-TOKEN: $(grep XSRF-TOKEN cookies.txt | ...)"
# {"token":"…","url":"/shared/…","viewId":"5B92…","owner":"dev"}
```

Opening `/shared/<token>` shows the same surface, at the same version, in a read-only frame:

![A shared view](assets/08-shared.png)

The rules behind that frame:

- **The token is the boundary; the session id is not.** A session id turns up in logs and links — it
  cannot be a key. Knowing `viewId` grants nothing.
- **A share grants seeing, not writing.** The two write endpoints under a share (`checkout`, `patch`)
  exist only to refuse with a 403 and a reason. A silent no-op would look like a broken page.
- **Revoking is a deletion**, immediate, and it survives a restart.

## 10. Work that runs without you

Three files decide whether the system can work while you are away:

1. **`data/jobs.json`** — the schedule. A five-field cron, a workflow id and a missed-slot policy:

   ```json
   {"jobs":[{"id":"nightly","cron":"0 3 * * *","workflowId":"agentic-os-build",
             "enabled":true,"missedPolicy":"RUN_LATEST","lastScheduledAt":null,"skippedRuns":0}]}
   ```

   A slot fires once; a restart does not duplicate it because the slot that ran is written back to
   the file. A brand-new job waits for its next slot instead of backfilling a week.

2. **`data/autonomy.json`** — what a role may decide alone:

   ```json
   {"roles":[{"role":"reviewer","areas":["reviewer"],"maxRisk":1,"mayApproveGates":true}]}
   ```

   With no file, **no role approves anything** — which is why a scheduled run stops at its gate and
   waits for a person. `areas` names **roles**, not step ids; the refusal in the log says exactly
   which one is wrong.

3. **`data/artifacts/`** — where the results land. Nothing is emailed and nothing is lost in a
   scroll-back: the file is the record.

A real firing, from the log of the instance used for this manual:

```
08:02:20 JobTicker : job smoke: agentic-os-build at 06:02:00Z — {done=4, awaiting_approval=1, pending=1}
jobs.json  → lastScheduledAt: 06:02:00Z
```

## 11. Controlling a run

| You want to | Do this |
|---|---|
| Take a run away from the agents | `POST /api/workflow/takeover?name=…` — the step in flight finishes, then nothing new starts |
| Give it back | `POST /api/workflow/handback?name=…` — continues from the same graph, does not repeat finished steps |
| Stop everything | `POST /api/supervise/cancel-all` — every unfinished run is held; finished ones are untouched |
| Approve all gates at once | `GET /api/approvals?workflow=…` to see the card, `POST /api/approvals/approve` to answer it |
| Reject | `POST /api/approvals/reject` — rejects the whole card; everything behind the gates becomes `BLOCKED`, so no branch is left half-standing |

Every one of these is visible in `/api/supervise` afterwards: state, gates, ready steps, blocked
steps, and `nothingToDecide` — the honest answer to "is there anything for me here?"

## 12. The Finnish translation

Every string in this manual exists in Finnish too (`fi` bundle, `FI` in the bottom bar). The two are kept in
step by a test that fails when a key exists in one bundle and not the other, so the translation cannot drift
silently. Nothing in the Finnish copy changes a route, a number or a rule: it is the same product, read in
another language.

## 13. Where to go next

- If a number surprised you and you want to know why: [`02-architecture.md`](02-architecture.md) §4
  (invariants) and §6 (rendering).
- If you are about to run this somewhere it matters: [`04-quality.md`](04-quality.md) §6 lists what
  is *not* proven, and [`06-operations.md`](06-operations.md) §9 what breaks on upgrade.
- If you are deciding whether to adopt it at all: [`05-comparison.md`](05-comparison.md).
