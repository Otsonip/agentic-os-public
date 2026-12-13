package fi.otsonip.agentic.app.coord;

import fi.otsonip.agentic.core.coord.WorkflowEngine;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A gate that cannot be refused is a turnstile.
 *
 * <p>These tests are about the "no": it needs a reason, it is recorded with the person who gave it, it counts
 * against the gate in the ledger, and it clears whatever half-collected signatures were waiting — because a
 * refused gate must not be openable later by one more click.
 */
class RejectionTest {

    private static final long TIMEOUT = 5_000;

    private static WorkflowService service() {
        WorkflowEngine.Workflow wf = new WorkflowEngine.Workflow("wf", "one gate", List.of(
                new WorkflowEngine.Step("a", "A", "reviewer", List.of(), true, null),
                new WorkflowEngine.Step("ship", "Ship", "ops", List.of("a"), false, null)));
        WorkflowService service = new WorkflowService(Map.of("wf", wf), new Coordinator(),
                new AgentRunner(new Coordinator(), ctx -> "ok"));
        service.run("wf", TIMEOUT);
        return service;
    }

    private static Attestation packageOf(String reversibility) {
        return new Attestation("the run may continue past review",
                List.of(new Attestation.Evidence("test", "RejectionTest#gate", "1a2b3c4d")),
                "false if the run continues without this answer",
                reversibility,
                List.of("the reviewers' own notes are not in this package"),
                List.of("agent:reviewer"), "juho");
    }

    @Test
    void aRejectionNeedsAReason() {
        WorkflowService service = service();

        assertThrows(IllegalArgumentException.class, () -> service.reject("wf", "a", "juho", ""));
        assertThrows(IllegalArgumentException.class, () -> service.reject("wf", "a", "juho", "no"));
        assertThrows(IllegalArgumentException.class, () -> service.reject("wf", "a", " ", "the evidence is stale"));
        assertTrue(service.rejections().isEmpty(), "and nothing was recorded");
        assertEquals(1, service.approvalCard("wf").size(), "the gate is still waiting");
    }

    @Test
    void aRejectionIsRecordedWithItsPersonAndItsSentence() {
        WorkflowService service = service();

        WorkflowService.Rejected rejected = service.reject("wf", "a", "leena",
                "the evidence is from the previous build");

        assertEquals("leena", rejected.person());
        assertEquals("the evidence is from the previous build", rejected.reason());
        assertEquals(1, service.rejections().size());
        assertTrue(service.approvalCard("wf").isEmpty(), "the gate is not waiting any more");
    }

    @Test
    void aRefusedGateCannotBeOpenedByOneMoreClick() {
        WorkflowService service = service(new ApprovalPolicy(1));
        service.reject("wf", "a", "leena", "the package points at the wrong run");

        assertThrows(IllegalStateException.class, () -> service.approve("wf", "a", packageOf("delete the file")),
                "a rejected gate is not awaiting approval");
        assertTrue(service.approvals().isEmpty());
    }

    @Test
    void aRefusalClearsTheHalfCollectedSignatures() {
        WorkflowService service = service(new ApprovalPolicy(2));
        service.approve("wf", "a", packageOf("irreversible: it deletes the export"));
        assertEquals(1, service.pendingSignatures().size());

        service.reject("wf", "a", "juho", "on reflection the export must be kept");

        assertTrue(service.pendingSignatures().isEmpty(), "a refused gate does not keep its first signature");
        assertThrows(IllegalStateException.class, () -> service.cosign("wf", "a", "leena"));
    }

    @Test
    void theReadingTimeIsMeasuredFromWhenTheGateWasFirstShown() throws Exception {
        WorkflowService service = service();
        service.markShown("wf", "a");
        Thread.sleep(5);

        WorkflowService.Rejected rejected = service.reject("wf", "a", "juho", "the claim is not the one I asked for");

        assertTrue(rejected.readingMs() >= 0, "a gate that was shown has a reading time");
        WorkflowService service2 = service();
        WorkflowService.Rejected unseen = service2.reject("wf", "a", "juho", "no package was ever shown");
        assertEquals(-1, unseen.readingMs(), "and a gate nobody was shown has none, rather than a zero");
    }

    private static WorkflowService service(ApprovalPolicy policy) {
        WorkflowService service = service();
        service.setApprovalPolicy(policy);
        return service;
    }
}
