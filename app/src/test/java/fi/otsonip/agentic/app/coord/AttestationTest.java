package fi.otsonip.agentic.app.coord;

import fi.otsonip.agentic.core.coord.WorkflowEngine;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ADR-0016: an approval is a claim about evidence. These tests are the gate's own gate — they fail if the
 * product ever records an approval that a person could not have understood, because a package without a
 * falsifier, without evidence, or without the residual is exactly that.
 */
class AttestationTest {

    private static final long TIMEOUT = 5_000;

    private static Attestation complete() {
        return new Attestation(
                "the release pipeline stops at the review gate",
                List.of(new Attestation.Evidence("ledger", "events/review/41af", "9f2c1a7e"),
                        new Attestation.Evidence("test", "ApprovalCardTest#threeGatesAreOneCard", "be4d0012")),
                "false if the run reaches ship without a person answering the gate",
                "revert the run; no data was written",
                List.of("the reviewers' own notes are not part of this package"),
                List.of("agent:reviewer"),
                "juho");
    }

    private static WorkflowService service() {
        var runner = new AgentRunner(new Coordinator(), ctx -> "ok");
        WorkflowEngine.Workflow wf = new WorkflowEngine.Workflow("wf", "one gate", List.of(
                new WorkflowEngine.Step("a", "A", "reviewer", List.of(), true, null),
                new WorkflowEngine.Step("ship", "Ship", "ops", List.of("a"), false, null)));
        return new WorkflowService(Map.of("wf", wf), new Coordinator(), runner);
    }

    @Test
    void aCompletePackageIsAcceptedAndItsHashIsRecorded() {
        WorkflowService service = service();
        service.run("wf", TIMEOUT);
        Attestation pkg = complete();

        WorkflowService.Approved approved = service.approve("wf", "a", pkg);

        assertEquals(pkg.hash(), approved.packageHash(), "the record carries the hash the person answered for");
        assertEquals("juho", approved.approvedBy());
        assertFalse(approved.residual().isEmpty(), "what was not checked travels with the record");
        assertEquals(1, service.approvals().size());
        assertTrue(service.approvalCard("wf").isEmpty(), "and the gate really opened");
    }

    @Test
    void anApprovalWithoutAPackageIsRefused() {
        WorkflowService service = service();
        service.run("wf", TIMEOUT);

        IllegalStateException refused = assertThrows(IllegalStateException.class,
                () -> service.approve("wf", "a", null));

        assertTrue(refused.getMessage().contains("attestation"), refused.getMessage());
        assertEquals(1, service.approvalCard("wf").size(), "the gate is still waiting");
    }

    @Test
    void anIncompletePackageIsRefusedWithEveryReasonAtOnce() {
        Attestation empty = new Attestation("short", List.of(), "", "", List.of(), List.of(), "");

        List<String> errors = empty.errors();

        assertTrue(errors.size() >= 5, "a caller should learn all the rules in one round: " + errors);
        assertTrue(errors.stream().anyMatch(e -> e.contains("evidence")), errors.toString());
        assertTrue(errors.stream().anyMatch(e -> e.contains("falsifier")), errors.toString());
        assertTrue(errors.stream().anyMatch(e -> e.contains("residual")), errors.toString());
        assertFalse(empty.complete());
    }

    @Test
    void anIrreversibleClaimIsAllowedByThePackageAndCountedByThePolicy() {
        Attestation irreversible = new Attestation(complete().claim(), complete().evidence(),
                complete().falsifier(),
                "irreversible: it deletes the previous export", complete().residual(),
                complete().producedBy(), "juho");

        assertTrue(irreversible.errors().isEmpty(), "the package says what the act costs, not who may do it");
        assertTrue(irreversible.irreversible());
        assertEquals(2, ApprovalPolicy.DEFAULT.requiredFor(irreversible),
                "the default still asks two people; a single operator lowers it by setting, not by hoping");
        assertEquals(1, ApprovalPolicy.DEFAULT.requiredFor(complete()));
    }

    @Test
    void aTautologicalFalsifierIsNotAFalsifier() {
        Attestation packageWith = new Attestation(complete().claim(), complete().evidence(),
                "if the code is broken", complete().reversibility(), complete().residual(),
                complete().producedBy(), "juho");

        assertTrue(packageWith.errors().stream().anyMatch(e -> e.contains("tautology")),
                packageWith.errors().toString());
    }

    @Test
    void evidenceWithoutAHashIsAQuotationNotAProof() {
        Attestation packageWith = new Attestation(complete().claim(),
                List.of(new Attestation.Evidence("model", "the agent says it ran", "")),
                complete().falsifier(), complete().reversibility(), complete().residual(),
                complete().producedBy(), "juho");

        assertTrue(packageWith.errors().stream().anyMatch(e -> e.contains("hash")),
                packageWith.errors().toString());
    }

    @Test
    void theHashIsThePackageAndNotTheSigner() {
        Attestation pkg = complete();
        Attestation reSigned = new Attestation(pkg.claim(), pkg.evidence(), pkg.falsifier(),
                pkg.reversibility(), pkg.residual(), pkg.producedBy(), "someone-else");
        Attestation changed = new Attestation(pkg.claim() + " today", pkg.evidence(), pkg.falsifier(),
                pkg.reversibility(), pkg.residual(), pkg.producedBy(), "juho");

        assertEquals(pkg.hash(), reSigned.hash(), "two people approving the same package sign the same hash");
        assertNotEquals(pkg.hash(), changed.hash(), "a changed claim is a different package");
        assertTrue(pkg.hash().startsWith("sha256:"));
    }

    @Test
    void evidenceThatCitesTheProducerIsRefusedWhateverItsHash() {
        Attestation selfCitation = new Attestation(complete().claim(),
                List.of(new Attestation.Evidence("model", "the agent says it ran the tests", "deadbeef")),
                complete().falsifier(), complete().reversibility(), complete().residual(),
                complete().producedBy(), "juho");

        List<String> errors = selfCitation.errors();

        assertTrue(errors.stream().anyMatch(e -> e.contains("producer's own word")), errors.toString());
        assertTrue(errors.stream().anyMatch(e -> e.contains("does not control")),
                "and it says which sources would have been accepted: " + errors);
    }

    @Test
    void anUnknownKindIsNotSilentlyAccepted() {
        Attestation odd = new Attestation(complete().claim(),
                List.of(new Attestation.Evidence("vibes", "it felt right", "12345678")),
                complete().falsifier(), complete().reversibility(), complete().residual(),
                complete().producedBy(), "juho");

        assertFalse(odd.complete());
        assertTrue(odd.errors().stream().anyMatch(e -> e.contains("vibes")));
    }

    @Test
    void everyListedKindIsAccepted() {
        for (String kind : Attestation.INDEPENDENT_KINDS) {
            Attestation pkg = new Attestation(complete().claim(),
                    List.of(new Attestation.Evidence(kind, "ref-" + kind, "abcdef01")),
                    complete().falsifier(), complete().reversibility(), complete().residual(),
                    complete().producedBy(), "juho");
            assertTrue(pkg.errors().isEmpty(), kind + " should be an independent source: " + pkg.errors());
        }
    }
}
