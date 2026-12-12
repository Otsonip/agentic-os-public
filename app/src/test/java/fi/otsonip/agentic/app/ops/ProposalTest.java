package fi.otsonip.agentic.app.ops;

import fi.otsonip.agentic.app.state.Db;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Every sentence must have a number behind it, and no sentence may act. */
class ProposalTest {

    private static void day(Db db, LocalDate d, String tool, String outcome, int n) {
        Instant ts = d.atStartOfDay(ZoneOffset.UTC).toInstant();
        for (int i = 0; i < n; i++) {
            db.eventAt(ts, "tool.result", "juho", tool, outcome, 10, Map.of(), Map.of(), null);
        }
    }

    @Test
    void anEmptyLedgerDraftsNothing() {
        try (Db db = Db.inMemory()) {
            assertTrue(new Proposal().draft(db).empty(), "silence is the correct answer without data");
        }
    }

    @Test
    void twoBadDaysBecomeADraftWithEvidenceAndNoAction() {
        try (Db db = Db.inMemory()) {
            LocalDate today = LocalDate.now(ZoneOffset.UTC);
            day(db, today.minusDays(1), "ui.render", "schema", 6);
            day(db, today, "ui.render", "schema", 6);

            var draft = new Proposal().draft(db);

            assertFalse(draft.empty());
            assertTrue(draft.title().contains("ui.render"), draft.title());
            assertTrue(draft.body().contains("Evidence:"), draft.body());
            assertTrue(draft.body().contains("Nothing has been changed"), "a draft must say it is a draft");
            assertEquals(1, draft.evidence().size());
        }
    }

    @Test
    void aSlowHumanGateIsNamedAsTheBottleneck() {
        try (Db db = Db.inMemory()) {
            Instant now = Instant.now();
            db.eventAt(now, "review", "juho", "r-1", "open", 2 * 3_600_000L, Map.of(), Map.of(), null);

            var draft = new Proposal().draft(db);

            assertTrue(draft.body().contains("the queue, not the model"), draft.body());
        }
    }
}
