---
area: reports
owns: [app/src/main/java/fi/otsonip/agentic/app/report/, app/src/main/resources/templates/report]
---

# reports

## 4.6 Artifacts

Every finished step writes its answer to `data/artifacts/<workflow>/<name>/vN.md` and a row in
`index.json`. A second run makes `v2` and keeps `v1`; deleting removes the bytes and keeps a
tombstone. Names are sanitised to one path segment because the name comes from a model.

- **Code:** `core/artifact/ArtifactStore`, + the `/artifacts` page.
- **Proof:** `ArtifactStoreTest` (6), `AgentRunnerTest` (versioning), `ArtifactsPageTest` (5).

## 4.22 A draft the agent fills, a person approves

The agent can propose a report without filing it. `report.draft` validates and returns the same fields a
real report needs — kind, title, body, area — and answers `saved: false`. Nothing appears in the queue
until `report.file` is called, and that call is the human's approval step in the dialog.

- **Two states, not one.** "The model proposed it" and "it exists" are different, and the second one is a
  person's decision. The test is the negative one: after a draft, the store is still empty.
- **The draft is offered in conversation** (`TALK_SAFE`): it stores nothing, so it belongs beside
  `self.status` rather than in the build profile.
- **The same validation** as a real report, so a draft that could never be filed is refused at the draft
  instead of at the approval.
- **The form arrives filled.** Opening the report dialog asks `GET /api/reports/draft`; when a draft
  exists the kind, title and body are prefilled and the form says *"Filled in by the agent — check it,
  then send. Nothing is filed until you do."* With no draft the form is empty, exactly as before.
- **Filing consumes the draft**, so a prefilled form cannot file the same thing twice.

- **Proof:** `ReportDraftEndpointTest` (3) — 204 without a draft, the draft returned for prefill while the
  queue stays empty, and filing clears it. `tools/report-prefill-check.mjs` (6 checks in a real browser)
  — the dialog opens with the title, body and kind from the draft, says who filled it, and stays empty
  when there is none. `ReportDraftTest` (4) — a draft leaves the queue empty, the same fields file successfully
  after approval, a wrong kind or empty title is refused like a report would be, and the tool is in the
  conversation profile while `int.write` is not.
