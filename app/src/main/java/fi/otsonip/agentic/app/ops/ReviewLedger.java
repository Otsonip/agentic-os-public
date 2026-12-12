package fi.otsonip.agentic.app.ops;

import fi.otsonip.agentic.app.report.Report;
import fi.otsonip.agentic.app.state.Db;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

/**
 * The human half of the ledger: how long a request waited before a person looked at it.
 *
 * <p>This is the one number that says whether the system scales: features can be added as fast as the
 * model writes them, but the gate is a person reading. The wait is measurable today (report created →
 * opened as work); the review itself needs a second timestamp and is therefore not claimed here.
 */
public final class ReviewLedger {

    /** Records "a person opened this request as work" and how long it waited. */
    public static void opened(Db db, Report report, String by, Instant now) {
        long waitedMs = 0;
        if (report != null && report.createdAt() != null) {
            waitedMs = Math.max(0, Duration.between(report.createdAt(), now).toMillis());
        }
        db.eventAt(now, "review", by == null ? "human" : by,
                report == null ? "?" : report.id(), "open", waitedMs,
                Map.of("kind", report == null ? "?" : String.valueOf(report.kind()),
                        "area", report == null ? "?" : String.valueOf(report.area())),
                Map.of("waitedMs", waitedMs), null);
    }
}
