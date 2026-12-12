package fi.otsonip.agentic.app.ops;

import fi.otsonip.agentic.app.state.Db;

import java.time.Instant;
import java.util.Map;

/**
 * Two of the four ledger resources: a person's **request** and a **storage** write.
 *
 * <p>The rule for the whole ledger is the same for every row: a writer, a test, and a line on
 * {@code /ops}. A resource without all three is a claim without a number, and this class exists so
 * that the two remaining ones are not claims either.
 *
 * <p>What is measured, and what is not:
 * <ul>
 *   <li><b>request</b> — the wait until the first content reaches the browser, and the total. The wait
 *       is the number a person feels; the total includes tool calls they were watching.</li>
 *   <li><b>storage</b> — one write to disk: how long it took and how many bytes it produced. Nothing
 *       about what the bytes mean, because the ledger counts, it does not read.</li>
 * </ul>
 */
public final class RequestLedger {

    private RequestLedger() {
    }

    /**
     * One turn as seen from the browser.
     *
     * @param firstByteMs time from the request to the first content event; {@code -1} when the turn
     *                    failed before producing anything
     * @param totalMs     the whole turn, including tool calls
     * @param chars       the length of what the person typed — a size, not the text
     */
    public static void turn(Db db, Instant at, String actor, String sessionId, String outcome,
                            long firstByteMs, long totalMs, int chars) {
        if (db == null) {
            return;
        }
        db.eventAt(at, "request", actor == null ? "anonymous" : actor, shortId(sessionId), outcome,
                Math.max(-1, firstByteMs),
                Map.of("channel", "chat"),
                Map.of("totalMs", Math.max(0, totalMs), "chars", Math.max(0, chars)),
                firstByteMs < 0 ? "no content reached the browser" : null);
    }

    /** One write to disk: the view store, called from the turn that produced the view. */
    public static void store(Db db, Instant at, String actor, String target, long ms, long bytes) {
        if (db == null) {
            return;
        }
        db.eventAt(at, "storage", actor == null ? "anonymous" : actor, target,
                bytes > 0 ? "written" : "skipped", Math.max(0, ms),
                Map.of("store", "views"),
                Map.of("bytes", Math.max(0, bytes)),
                bytes > 0 ? null : "nothing to write");
    }

    /** A session id is long and carries no meaning in a table; the ledger keeps a prefix. */
    static String shortId(String id) {
        if (id == null || id.isBlank()) {
            return "?";
        }
        return id.length() <= 8 ? id : id.substring(0, 8);
    }
}
