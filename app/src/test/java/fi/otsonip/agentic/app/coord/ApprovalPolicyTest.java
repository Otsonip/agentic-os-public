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
 * How many people must sign is a setting, not a virtue.
 *
 * <p>A single operator running this for themselves cannot produce a second person at 2 a.m., and a team should
 * not be able to open an irreversible gate with one signature. Both are legitimate; the installation says which
 * one it is, and every approval records the rule it was collected under — otherwise "approved" is a fact
 * without a standard.
 */
class ApprovalPolicyTest {

    private static final long TIMEOUT = 5_000;

    private static Attestation irreversible() {
        return new Attestation(
                "the export is replaced in place",
                List.of(new Attestation.Evidence("test", "ExportTest#replacesInPlace", "0f1e2d3c")),
                "false if the previous export is still on disk after the run",
                "irreversible: the previous export is deleted",
                List.of("the archive copy is not verified by this package"),
                List.of("agent:ops"),
                "juho");
    }

    private static Attestation reversible() {
        return new Attestation(
                "the draft is written to the workspace",
                List.of(new Attestation.Evidence("test", "DraftTest#writes", "0f1e2d3c")),
                "false if no file appears under the workspace",
                "delete the file; nothing else changed",
                List.of("the draft is not reviewed for content"),
                List.of("agent:writer"),
                "juho");
    }

    private static WorkflowService service(ApprovalPolicy policy) {
        WorkflowEngine.Workflow wf = new WorkflowEngine.Workflow("wf", "one gate", List.of(
                new WorkflowEngine.Step("a", "A", "reviewer", List.of(), true, null),
                new WorkflowEngine.Step("ship", "Ship", "ops", List.of("a"), false, null)));
        WorkflowService service = new WorkflowService(Map.of("wf", wf), new Coordinator(),
                new AgentRunner(new Coordinator(), ctx -> "ok"));
        service.setApprovalPolicy(policy);
        service.run("wf", TIMEOUT);
        return service;
    }

    @Test
    void oneSignatureIsEnoughWhenTheSettingSaysOne() {
        WorkflowService service = service(new ApprovalPolicy(1));

        WorkflowService.Approved approved = service.approve("wf", "a", irreversible());

        assertTrue(approved.reached(), "a single operator is a legitimate installation");
        assertEquals(1, approved.requiredSigners());
        assertEquals(List.of("juho"), approved.signers());
        assertTrue(service.approvalCard("wf").isEmpty(), "and the gate really opened");
    }

    @Test
    void twoDistinctPeopleAreNeededWhenTheSettingSaysTwo() {
        WorkflowService service = service(new ApprovalPolicy(2));

        WorkflowService.Approved first = service.approve("wf", "a", irreversible());

        assertFalse(first.reached(), "one signature is not a second pair of eyes");
        assertEquals(2, first.requiredSigners());
        assertEquals(1, service.approvalCard("wf").size(), "the gate stays closed");
        assertEquals(1, service.pendingSignatures().size(), "and the half-signed gate is visible");
        assertEquals(1, service.pendingSignatures().get(0).needed(2));

        WorkflowService.Approved second = service.cosign("wf", "a", "leena");

        assertTrue(second.reached());
        assertEquals(List.of("juho", "leena"), second.signers());
        assertTrue(service.approvalCard("wf").isEmpty(), "two people opened it");
        assertTrue(service.pendingSignatures().isEmpty());
        assertEquals(1, service.approvals().size(), "and exactly one approval was recorded");
    }

    @Test
    void theCountIsOfPeopleNotOfClicks() {
        WorkflowService service = service(new ApprovalPolicy(2));
        service.approve("wf", "a", irreversible());

        WorkflowService.Approved again = service.cosign("wf", "a", "Juho");

        assertFalse(again.reached(), "the same person twice is one signature, whatever the capitalisation");
        assertEquals(1, again.signers().size());
        assertEquals(1, service.approvalCard("wf").size());
    }

    @Test
    void aReversibleGateStillNeedsOnlyOneSignature() {
        WorkflowService service = service(new ApprovalPolicy(3));

        WorkflowService.Approved approved = service.approve("wf", "a", reversible());

        assertTrue(approved.reached(), "three signatures for writing a draft would be theatre");
        assertEquals(1, approved.requiredSigners());
    }

    @Test
    void theSettingIsParsedAndABadValueStopsStartup() {
        assertEquals(1, ApprovalPolicy.parse("1").signersForIrreversible());
        assertEquals(3, ApprovalPolicy.parse(" 3 ").signersForIrreversible());
        assertEquals(ApprovalPolicy.DEFAULT_SIGNERS, ApprovalPolicy.parse(null).signersForIrreversible());
        assertEquals(ApprovalPolicy.DEFAULT_SIGNERS, ApprovalPolicy.parse("").signersForIrreversible());
        assertThrows(IllegalArgumentException.class, () -> ApprovalPolicy.parse("0"));
        assertThrows(IllegalArgumentException.class, () -> ApprovalPolicy.parse("-2"));
        assertThrows(IllegalArgumentException.class, () -> ApprovalPolicy.parse("two"));
        assertThrows(IllegalArgumentException.class, () -> ApprovalPolicy.parse("99"));
    }

    @Test
    void thePolicyIsReadableAndSaysWhichInstallationItIs() {
        assertTrue(new ApprovalPolicy(1).singleOperator());
        assertFalse(new ApprovalPolicy(2).singleOperator());
        assertTrue(new ApprovalPolicy(1).describe().contains("single-operator"));
        assertTrue(new ApprovalPolicy(2).describe().contains("2 distinct signatures"));
    }
}
