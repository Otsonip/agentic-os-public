package fi.otsonip.agentic.app.state;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The ledger exists to be counted, so the first test is a count that survives a reopen. */
class DbTest {

    @Test
    void eventsAreCountedByKindAndOutcome(@TempDir Path dir) {
        try (Db db = new Db(dir.resolve("ops.db"))) {
            db.event("tool.result", "agent-1", "graph.write", "ok", 12, Map.of("session", "s1"), Map.of(), null);
            db.event("tool.result", "agent-1", "graph.write", "ok", 9, Map.of("session", "s1"), Map.of(), null);
            db.event("tool.result", "agent-1", "ui.render", "schema", 4, Map.of(), Map.of(), "bad props");

            assertEquals(2, db.count("tool.result", "ok"));
            assertEquals(1, db.count("tool.result", "schema"));
            assertEquals(0, db.count("tool.result", "timeout"));
        }
    }

    @Test
    void theFileSurvivesAReopen(@TempDir Path dir) {
        Path file = dir.resolve("ops.db");
        try (Db db = new Db(file)) {
            db.event("gate", "ci", "docs_check", "ok", 900, Map.of(), Map.of("checked", 42), null);
        }
        try (Db again = new Db(file)) {
            assertEquals(1, again.count("gate", "ok"), "a ledger that forgets is not a ledger");
        }
    }
}
