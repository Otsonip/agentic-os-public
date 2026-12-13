package fi.otsonip.agentic.core.policy;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Default all, one setting to narrow it, and the same independent-source rule the gate uses. */
class EvidenceRuleTest {

    private static final EvidenceRule.Evidence GOOD =
            new EvidenceRule.Evidence("test", "EvidenceRuleTest", "abcdef01");

    @Test
    void byDefaultEveryWriteMustSayWhatItIsBasedOn() {
        String refusal = EvidenceRule.refusal("graph.write", null, List.of(), EvidenceRule.Mode.ALL);

        assertNotNull(refusal);
        assertTrue(refusal.contains("no claim"), refusal);
    }

    @Test
    void narrowedToIrreversibleOnlyTheIrreversibleToolsAreAsked() {
        EvidenceRule.Mode mode = EvidenceRule.Mode.parse("irreversible");

        assertNull(EvidenceRule.refusal("graph.write", null, List.of(), mode));
        assertNotNull(EvidenceRule.refusal("integration.call", null, List.of(), mode));
    }

    @Test
    void aClaimWithNoEvidenceIsRefusedAndTheListIsNamed() {
        String refusal = EvidenceRule.refusal("ui.render", "the view follows the graph we loaded", List.of(),
                EvidenceRule.Mode.ALL);

        assertNotNull(refusal);
        assertTrue(refusal.contains("ledger"), "the refusal names what would have been accepted: " + refusal);
    }

    @Test
    void theProducersOwnWordIsNotEvidence() {
        String refusal = EvidenceRule.refusal("graph.write", "the model is confident this is right",
                List.of(new EvidenceRule.Evidence("model", "me", "deadbeef")), EvidenceRule.Mode.ALL);

        assertNotNull(refusal);
        assertTrue(refusal.contains("producer's own word"), refusal);
    }

    @Test
    void aCompleteOnePasses() {
        assertNull(EvidenceRule.refusal("graph.write", "the graph is the one the visitor asked for",
                List.of(GOOD), EvidenceRule.Mode.ALL));
    }

    @Test
    void aBadSettingStopsTheAppRatherThanGuessing() {
        assertEquals(EvidenceRule.Mode.ALL, EvidenceRule.Mode.parse(null));
        assertEquals(EvidenceRule.Mode.IRREVERSIBLE, EvidenceRule.Mode.parse(" IRREVERSIBLE "));
        assertThrows(IllegalArgumentException.class, () -> EvidenceRule.Mode.parse("sometimes"));
    }

    @Test
    void aWriteAfterAnUntrustedReadNeedsAPersonsEntryToo() {
        java.util.List<EvidenceRule.Evidence> machineOnly =
                List.of(new EvidenceRule.Evidence("file", "notes.md", "abcdef01"));

        String refusal = EvidenceRule.refusal("graph.write", "the graph follows the notes we read", machineOnly,
                EvidenceRule.Mode.ALL, true);

        assertNotNull(refusal);
        assertTrue(refusal.contains("kind=review"), refusal);
    }

    @Test
    void aReviewReferenceSatisfiesProvenanceAndUnreadSessionsAreNotAsked() {
        java.util.List<EvidenceRule.Evidence> withReview = List.of(
                new EvidenceRule.Evidence("file", "notes.md", "abcdef01"),
                new EvidenceRule.Evidence("review", "juho/2026-12-09", "99aa88bb"));

        assertNull(EvidenceRule.refusal("graph.write", "the graph follows the notes we read", withReview,
                EvidenceRule.Mode.ALL, true));
        assertNull(EvidenceRule.refusal("graph.write", "the graph follows the notes we read",
                List.of(new EvidenceRule.Evidence("file", "notes.md", "abcdef01")),
                EvidenceRule.Mode.ALL, false));
    }
}
