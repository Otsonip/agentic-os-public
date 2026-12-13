package fi.otsonip.agentic.app.ops;

import fi.otsonip.agentic.app.state.Db;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A proposal is work the system did that a person has not answered yet.
 *
 * <p>Without a row, a draft nobody read and a draft that was never written look the same from the outside:
 * both are zero. The count is what makes the gap between "the system noticed" and "someone acted" visible.
 */
class ProposalLedgerTest {

    private static final Instant AT = Instant.parse("2026-12-08T12:00:00Z");

    @Test
    void aDraftIsCountedWithTheSizeOfItsEvidence() {
        try (Db db = Db.inMemory()) {
            ProposalLedger.drafted(db, AT, "agent", "ui.render fails 0 % two days in a row", 4);

            assertEquals(1, db.count("proposal", "drafted"));
            var stats = Efficiency.proposals(db);
            assertEquals(1, stats.drafted());
            assertEquals(4, stats.lastEvidence());
        }
    }

    @Test
    void aDraftWithNoEvidenceIsMarkedRatherThanCountedAsWork() {
        try (Db db = Db.inMemory()) {
            ProposalLedger.drafted(db, AT, "agent", "something feels slow", 0);

            assertEquals(1, db.count("proposal", "drafted"), "the row exists: the draft happened");
            assertEquals(0, Efficiency.proposals(db).lastEvidence(),
                    "but it stands on nothing, and the ledger says so instead of hiding it");
        }
    }

    @Test
    void aTitleIsTrimmedButNeverEmpty() {
        try (Db db = Db.inMemory()) {
            ProposalLedger.drafted(db, AT, "agent", "  ", 1);
            var rows = db.bySubject("proposal");
            assertEquals("(untitled)", rows.get(0)[0]);
        }
    }

    @Test
    void aLongTitleIsCutToFitATable() {
        try (Db db = Db.inMemory()) {
            ProposalLedger.drafted(db, AT, "agent", "x".repeat(400), 2);
            String subject = (String) db.bySubject("proposal").get(0)[0];
            assertEquals(118, subject.length(), "117 characters and an ellipsis");
            assertEquals(true, subject.endsWith("…"));
        }
    }
}
