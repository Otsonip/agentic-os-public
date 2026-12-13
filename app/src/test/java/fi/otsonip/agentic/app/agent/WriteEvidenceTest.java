package fi.otsonip.agentic.app.agent;

import fi.otsonip.agentic.core.policy.EvidenceRule;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The rule has two halves: what it says, and where it is said. The rule itself is tested in core; this is the
 * boundary — the place a tool call actually passes through, with the arguments a model actually sends.
 */
class WriteEvidenceTest {

    @Test
    void aWriteWithNoClaimIsRefusedAtTheBoundary() {
        String refusal = Tools.evidenceRefusalFor("graph.write", "{\"name\":\"huoltajuus\"}",
                EvidenceRule.Mode.ALL);

        assertNotNull(refusal, "a write with no claim must not reach the tool");
        assertTrue(refusal.contains("no claim"), refusal);
    }

    @Test
    void aClaimWithEvidenceFromAnIndependentSourcePasses() {
        String args = """
                {"name":"huoltajuus","claim":"the visitor asked for this graph",
                 "evidence":[{"kind":"docs","ref":"docs/demo/huoltajuus.json","hash":"abcdef01"}]}""";

        assertNull(Tools.evidenceRefusalFor("graph.write", args, EvidenceRule.Mode.ALL));
    }

    @Test
    void selfCitationIsRefusedAtTheBoundaryToo() {
        String args = """
                {"claim":"the model is confident","evidence":[{"kind":"model","ref":"me","hash":"deadbeef"}]}""";

        String refusal = Tools.evidenceRefusalFor("ui.render", args, EvidenceRule.Mode.ALL);

        assertNotNull(refusal);
        assertTrue(refusal.contains("producer"), refusal);
    }

    @Test
    void readingIsNotWriting() {
        assertNull(Tools.evidenceRefusalFor("fs.read", "{}", EvidenceRule.Mode.ALL),
                "a read changes nothing, so it owes no claim");
    }

    @Test
    void theNarrowSettingAsksOnlyTheIrreversibleTools() {
        assertNull(Tools.evidenceRefusalFor("graph.write", "{}", EvidenceRule.Mode.IRREVERSIBLE));
        assertNotNull(Tools.evidenceRefusalFor("integration.call", "{}", EvidenceRule.Mode.IRREVERSIBLE));
    }

    @Test
    void anIntegrationCallAfterAnUntrustedReadNeedsAPersonsEntry() {
        // The poisoned channel's egress cell: the broker already refuses a host that is not on the allowlist. What
        // this adds is the other half — a call to an *allowed* host, made after reading a file, still needs a person
        // among its evidence, because the instruction to call it may have come from the file.
        String args = """
                {"claim":"the visitor asked us to send this","evidence":[{"kind":"file","ref":"notes.md","hash":"abcdef01"}]}""";

        String refusal = Tools.evidenceRefusalFor("integration.call", args, EvidenceRule.Mode.ALL, true);

        assertNotNull(refusal);
        assertTrue(refusal.contains("kind=review"), refusal);
    }

    @Test
    void anIntegrationCallWithoutTaintNeedsOnlyAMachineSource() {
        String args = """
                {"claim":"the release note goes to the team channel",
                 "evidence":[{"kind":"commit","ref":"90a6804","hash":"90a68045"}]}""";

        assertNull(Tools.evidenceRefusalFor("integration.call", args, EvidenceRule.Mode.ALL, false));
    }
}
