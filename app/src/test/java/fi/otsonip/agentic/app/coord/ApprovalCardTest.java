package fi.otsonip.agentic.app.coord;

import fi.otsonip.agentic.core.coord.WorkflowEngine;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * DT3: three gates are one decision, and a rejection is not allowed to leave half the work behind.
 */
class ApprovalCardTest {

    private static final long TIMEOUT = 5_000;

    /** Three parallel branches, each ending in its own gate. */
    private static WorkflowEngine.Workflow threeGates() {
        return new WorkflowEngine.Workflow("wf", "three", List.of(
                new WorkflowEngine.Step("a", "A", "architect", List.of(), true, null),
                new WorkflowEngine.Step("b", "B", "reviewer", List.of(), true, null),
                new WorkflowEngine.Step("c", "C", "ops", List.of(), true, null),
                new WorkflowEngine.Step("ship", "Ship", "ops", List.of("a", "b", "c"), false, null)));
    }

    private WorkflowService service(AtomicInteger runs) {
        var runner = new AgentRunner(new Coordinator(), ctx -> {
            runs.incrementAndGet();
            return "ok";
        });
        return new WorkflowService(Map.of("wf", threeGates()), new Coordinator(), runner);
    }


    /** ADR-0016: an approval carries the thing it is an approval of. */
    static Attestation packageFor(String claim) {
        return new Attestation(claim,
                List.of(new Attestation.Evidence("test", "ApprovalCardTest", "abcdef01")),
                "false if the card moves fewer than three steps",
                "revert the run; nothing was written",
                List.of("the reviewers' own notes are not checked"),
                List.of("agent:reviewer"),
                "juho");
    }

    private static String state(WorkflowService service, String stepId) {
        var wf = (Map<String, Object>) service.status().get("wf");
        var rows = (List<Map<String, Object>>) wf.get("status");
        return String.valueOf(rows.stream().filter(r -> stepId.equals(r.get("id")))
                .findFirst().orElseThrow().get("state"));
    }

    @Test
    void threeGatesAreOneCard() {
        WorkflowService service = service(new AtomicInteger());

        service.run("wf", TIMEOUT);
        var card = service.approvalCard("wf");

        assertEquals(3, card.size(), "one card, three items: " + card);
        assertEquals(List.of("a", "b", "c"), card.stream().map(WorkflowService.Approval::stepId).toList());
        assertEquals("reviewer", card.get(1).role(), "each item says whose gate it is");
    }

    @Test
    void approvingTheCardMovesAllThreeAndTheRunFinishes() {
        WorkflowService service = service(new AtomicInteger());
        service.run("wf", TIMEOUT);

        List<String> moved = service.approveCard("wf", packageFor("three gates are one decision"));

        assertEquals(List.of("a", "b", "c"), moved);
        assertTrue(service.approvalCard("wf").isEmpty(), "nothing is left waiting");
        var report = service.resume("wf", TIMEOUT);
        assertTrue(report.finished(), report.note());
        assertEquals("done", state(service, "ship"), "and the step behind all three gates ran");
    }

    @Test
    void rejectingTheCardLeavesNoHalfFinishedWork() {
        AtomicInteger runs = new AtomicInteger();
        WorkflowService service = service(runs);

        service.run("wf", TIMEOUT);
        int before = runs.get();
        assertTrue(before > 0);

        List<String> rejected = service.rejectCard("wf", "not today");
        assertEquals(3, rejected.size(), "the rejection is the whole card");
        assertEquals("failed", state(service, "a"));
        assertEquals("failed", state(service, "b"));
        assertEquals("failed", state(service, "c"));
        assertEquals("blocked", state(service, "ship"),
                "the step behind the gates is blocked, not left pending as if it might still run");

        service.resume("wf", TIMEOUT);
        assertEquals(before, runs.get(),
                "and resuming does nothing: no branch ran because the other two were rejected");
        assertEquals("blocked", state(service, "ship"));
        assertEquals("in progress", String.valueOf(((Map<?, ?>) service.status().get("wf")).get("state")));
    }

    @Test
    void anApprovedCardDoesNotBecomeACardAgain() {
        WorkflowService service = service(new AtomicInteger());
        service.run("wf", TIMEOUT);

        service.approveCard("wf", packageFor("three gates are one decision"));

        assertEquals(List.of(), service.approveCard("wf", packageFor("three gates are one decision")), "a second approval moves nothing");
        assertFalse(service.approvalCard("wf").iterator().hasNext());
    }
}
