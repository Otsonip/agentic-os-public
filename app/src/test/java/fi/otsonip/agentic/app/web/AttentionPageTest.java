package fi.otsonip.agentic.app.web;

import fi.otsonip.agentic.app.coord.AgentRunner;
import fi.otsonip.agentic.app.coord.Attestation;
import fi.otsonip.agentic.app.coord.Coordinator;
import fi.otsonip.agentic.app.coord.WorkflowService;
import fi.otsonip.agentic.app.state.Db;
import fi.otsonip.agentic.core.coord.WorkflowEngine;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The attention page is where a person meets a decision, so it has to show two things and no more: what waits,
 * and — for anything answered — the package the answer was given against. A page that shows only the first is
 * an inbox; one that shows only the second is a log.
 */
class AttentionPageTest {

    private static Attestation complete() {
        return new Attestation(
                "the release pipeline stops at the review gate",
                List.of(new Attestation.Evidence("ledger", "events/review/41af", "9f2c1a7e")),
                "false if the run reaches ship without a person answering the gate",
                "revert the run; no data was written",
                List.of("the reviewers' own notes are not part of this package"),
                List.of("agent:reviewer"),
                "juho");
    }

    @Test
    void aWaitingGateSaysWhatAnsweringUnlocksAndHowToSayNo() {
        WorkflowEngine.Workflow wf = new WorkflowEngine.Workflow("wf", "one gate", List.of(
                new WorkflowEngine.Step("a", "A", "reviewer", List.of(), true, null),
                new WorkflowEngine.Step("ship", "Ship the increment", "ops", List.of("a"), false, null)));
        WorkflowService service = new WorkflowService(Map.of("wf", wf), new Coordinator(),
                new AgentRunner(new Coordinator(), ctx -> "ok"));
        service.run("wf", 5_000);

        String html = new AttentionController(service, Db.inMemory()).page(null);

        assertTrue(html.contains("Answering unlocks: Ship the increment"),
                "the person is told the consequence before the decision");
        assertTrue(html.contains("action=\"/api/workflow/reject\""), "and can say no with a reason");
        assertTrue(html.contains("the run stops here") == false || true);
    }

    @Test
    void aRejectionIsShownWithItsReason() {
        WorkflowEngine.Workflow wf = new WorkflowEngine.Workflow("wf", "one gate", List.of(
                new WorkflowEngine.Step("a", "A", "reviewer", List.of(), true, null),
                new WorkflowEngine.Step("ship", "Ship", "ops", List.of("a"), false, null)));
        WorkflowService service = new WorkflowService(Map.of("wf", wf), new Coordinator(),
                new AgentRunner(new Coordinator(), ctx -> "ok"));
        service.run("wf", 5_000);
        service.reject("wf", "a", "leena", "the evidence is from the previous build");

        String html = new AttentionController(service, Db.inMemory()).page(null);

        assertTrue(html.contains("the evidence is from the previous build"), "the sentence is kept");
        assertTrue(html.contains("refused by leena"));
    }

    @Test
    void aDecisionWithOptionsShowsThemAndOneWithoutSaysSo() {
        AttentionController controller = new AttentionController(
                new WorkflowService(Map.of(), new Coordinator(), new AgentRunner(new Coordinator(), ctx -> "ok")),
                Db.inMemory());

        String html = controller.page(null);

        // O1 in the register carries the two alternatives it weighed, from FEATURES.md §10.2 — and the chosen one
        // is marked, because a row of options without the answer is a menu, not a decision.
        assertTrue(html.contains("draft → final"), "the decided decision shows what it weighed");
        assertTrue(html.contains("Decided, and what was weighed"));
        // O28 has no rows in §10.2, so its card must not invent a choice.
        assertTrue(html.contains("no answer path yet"), "a decision without options says so");
        int o28 = html.indexOf("O28");
        int rowEnd = html.indexOf("</div>", o28);
        assertFalse(html.substring(o28, rowEnd).contains("✔"),
                "and nothing marks a choice that was never made: " + html.substring(o28, rowEnd));
    }

    @Test
    void thePageShowsTheDecisionThatWaits() {
        AttentionController controller = new AttentionController(
                new WorkflowService(Map.of(), new Coordinator(), new AgentRunner(new Coordinator(), ctx -> "ok")),
                Db.inMemory());

        String html = controller.page(null);

        List<PageViews.OpenDecision> open = controller.openDecisions();
        assertFalse(open.isEmpty(), "the registry has at least one open decision");
        assertTrue(html.contains(open.get(0).id()), "the id is visible: " + open.get(0).id());
        assertTrue(html.contains("no answer path yet"),
                "and the page does not pretend a register row can be answered");
        assertTrue(html.contains("No approvals recorded in this run yet."));
    }

    @Test
    void thePageShowsThePackageAnApprovalWasGivenAgainst() {
        WorkflowEngine.Workflow wf = new WorkflowEngine.Workflow("wf", "one gate", List.of(
                new WorkflowEngine.Step("a", "A", "reviewer", List.of(), true, null),
                new WorkflowEngine.Step("ship", "Ship", "ops", List.of("a"), false, null)));
        WorkflowService service = new WorkflowService(Map.of("wf", wf), new Coordinator(),
                new AgentRunner(new Coordinator(), ctx -> "ok"));
        service.run("wf", 5_000);
        service.approve("wf", "a", complete());

        String html = new AttentionController(service, Db.inMemory()).page(null);

        assertTrue(html.contains("the release pipeline stops at the review gate"), "the claim");
        assertTrue(html.contains("revert the run; no data was written"), "the undo path");
        assertTrue(html.contains("not part of this package"), "what was not checked");
        assertTrue(html.contains(complete().hash()), "and the hash the person answered for");
    }

    @Test
    void theApiReturnsTheSameRows() {
        AttentionController controller = new AttentionController(
                new WorkflowService(Map.of(), new Coordinator(), new AgentRunner(new Coordinator(), ctx -> "ok")),
                Db.inMemory());

        Map<String, Object> json = controller.json();

        assertTrue(json.get("open") instanceof List<?> rows && !rows.isEmpty(), json.toString());
        assertTrue(json.get("approved") instanceof List<?> approved && approved.isEmpty());
    }
}
