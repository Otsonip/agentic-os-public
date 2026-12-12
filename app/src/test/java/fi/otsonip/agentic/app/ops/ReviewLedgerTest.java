package fi.otsonip.agentic.app.ops;

import fi.otsonip.agentic.app.report.Report;
import fi.otsonip.agentic.app.state.Db;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The wait is the gate: a feature that no one reads costs nothing to write and everything to ship. */
class ReviewLedgerTest {

    private static Report report(Instant created) {
        return new Report("r-1", "feature", "human", created, "t", "b", "surface",
                new Report.Build("sha", "0.1", "fi"), "/chat", new Report.Viewport(1200, 800),
                null, null, null, List.of(), Map.of(), List.of());
    }

    @Test
    void openingARequestRecordsHowLongItWaited() {
        try (Db db = Db.inMemory()) {
            Instant created = Instant.parse("2026-12-07T08:00:00Z");
            Instant opened = created.plus(Duration.ofMinutes(90));

            ReviewLedger.opened(db, report(created), "juho", opened);

            assertEquals(1, db.count("review", "open"));
            var rows = db.bySubject("review");
            assertEquals("r-1", rows.get(0)[0]);
            assertEquals(5_400_000L, new OpsAlertsProbe(db).waited());
        }
    }

    @Test
    void aReportWithNoTimestampStillRecordsTheOpen() {
        try (Db db = Db.inMemory()) {
            ReviewLedger.opened(db, null, "juho", Instant.now());
            assertEquals(1, db.count("review", "open"));
        }
    }
}
