package fi.otsonip.agentic.app.ops;

import fi.otsonip.agentic.app.state.Db;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A model call is a cost: it belongs in the same ledger as a tool call, or the totals lie. */
class TelemetryLedgerTest {

    @Test
    void everyModelCallIsCountedWithItsModelAndTokens(@TempDir Path dir) {
        try (Db db = new Db(dir.resolve("ops.db"))) {
            ContextTelemetry t = new ContextTelemetry(dir).mirrorTo(db);
            t.record(new ContextTelemetry.Call(Instant.now(), "s-1", "juho", "agent-1", "model-a",
                    6000, 812, 6, 6, false, 0, 1200));
            t.record(new ContextTelemetry.Call(Instant.now(), "s-1", "juho", "agent-1", "model-b",
                    6000, 5900, 9, 4, true, 900, 2400));

            assertEquals(2, db.count("llm", "ok"));
            var models = db.bySubject("llm").stream().map(r -> (String) r[0]).distinct().toList();
            assertEquals(2, models.size(), "both models are counted: " + models);
        }
    }

    @Test
    void withoutALedgerTheFileIsStillWritten(@TempDir Path dir) {
        ContextTelemetry t = new ContextTelemetry(dir);
        t.record(new ContextTelemetry.Call(Instant.now(), "s", "u", "a", "m", 100, 10, 1, 1,
                false, 0, 5));
        org.junit.jupiter.api.Assertions.assertTrue(
                java.nio.file.Files.exists(dir.resolve("context.log")));
    }
}
