package fi.otsonip.agentic.app.ops;

import fi.otsonip.agentic.app.state.Db;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** One bad day is noise; two in a row is a finding. Both halves of that sentence are tested. */
class OpsAlertsTest {

    private static void day(Db db, LocalDate d, String tool, String outcome, int n) {
        Instant ts = d.atStartOfDay(ZoneOffset.UTC).toInstant();
        for (int i = 0; i < n; i++) {
            db.eventAt(ts, "tool.result", "juho", tool, outcome, 10, Map.of(), Map.of(), null);
        }
    }

    @Test
    void twoBadDaysRaiseOneNamedAlert() {
        try (Db db = Db.inMemory()) {
            LocalDate today = LocalDate.of(2026, 12, 7);
            day(db, today.minusDays(1), "ui.render", "schema", 6);
            day(db, today, "ui.render", "schema", 6);

            var alerts = new OpsAlerts().evaluate(db, today);

            assertEquals(1, alerts.size(), alerts.toString());
            assertEquals("ui.render", alerts.get(0).tool());
            assertEquals("schema", alerts.get(0).outcomeClass());
            assertTrue(alerts.get(0).text().contains("not the model"),
                    "the alert says what to fix: " + alerts.get(0).text());
        }
    }

    @Test
    void oneBadDayIsNotAnAlert() {
        try (Db db = Db.inMemory()) {
            LocalDate today = LocalDate.of(2026, 12, 7);
            day(db, today, "ui.render", "schema", 6);
            assertTrue(new OpsAlerts().evaluate(db, today).isEmpty());
        }
    }

    @Test
    void tooFewCallsAreNotAPercentage() {
        try (Db db = Db.inMemory()) {
            LocalDate today = LocalDate.of(2026, 12, 7);
            day(db, today.minusDays(1), "x", "fail", 2);
            day(db, today, "x", "fail", 2);
            assertTrue(new OpsAlerts().evaluate(db, today).isEmpty());
        }
    }
}
