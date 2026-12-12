package fi.otsonip.agentic.app.governance;

import fi.otsonip.agentic.app.state.Db;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The same call, twice: a line for a person to read and a row for a machine to count. The ledger is the
 * half that can answer "how often did this tool fail, and how", which is the question the file cannot.
 */
class AuditLedgerTest {

    @Test
    void aToolCallBecomesOneCountableRow(@TempDir Path dir) {
        try (Db db = new Db(dir.resolve("ops.db"))) {
            AuditLog audit = new AuditLog(dir.toString());
            audit.mirrorTo(db);

            audit.record("juho", "s-1", "agent-1", "graph.write", "allow", null, true, 12, "{\"graph\":{}}");
            audit.record("juho", "s-1", "agent-1", "ui.render", "deny", "not offered", false, 3, "{}");

            assertEquals(1, db.count("tool.result", "ok"));
            assertEquals(1, db.count("tool.result", "policy"),
                    "a denial is a policy outcome, not a generic failure");
        }
    }

    @Test
    void aBrokenLedgerNeverFailsTheCall(@TempDir Path dir) {
        AuditLog audit = new AuditLog(dir.toString());
        audit.mirrorTo(null);   // no ledger configured
        audit.record("juho", "s", "a", "tool", "allow", null, true, 1, "{}");
        assertTrue(java.nio.file.Files.exists(dir.resolve("audit.log")), "the file is still written");
    }
}
