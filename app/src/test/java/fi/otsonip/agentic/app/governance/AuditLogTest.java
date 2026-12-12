package fi.otsonip.agentic.app.governance;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuditLogTest {

    @Test
    void oneCallBecomesOneJsonLineWithoutThePayload(@TempDir Path dir) throws Exception {
        AuditLog log = new AuditLog(dir.toString());
        log.record("juho", "s-1", "a-1", "host.fs.write",
                "ALLOW", null, true, 12, "{\"path\":\"notes/secret.txt\",\"content\":\"api-key\"}");
        log.record("juho", "s-1", "a-1", "host.fs.write", "DENY", "policy: write budget spent", false, 0, "{}");

        var lines = Files.readAllLines(dir.resolve("audit.log"));
        assertEquals(2, lines.size());

        ObjectMapper mapper = new ObjectMapper();
        Map<?, ?> first = mapper.readValue(lines.get(0), Map.class);
        assertEquals("host.fs.write", first.get("tool"));
        assertEquals("ALLOW", first.get("decision"));
        assertEquals(true, first.get("ok"));
        assertEquals("juho", first.get("user"));

        String raw = String.join("\n", lines);
        assertFalse(raw.contains("api-key"), "the payload must never reach the log");
        assertTrue(raw.contains("sha256:"), "but the call is still identifiable");

        Map<?, ?> second = mapper.readValue(lines.get(1), Map.class);
        assertEquals("DENY", second.get("decision"));
        assertTrue(String.valueOf(second.get("reason")).contains("write budget"));
    }

    @Test
    void anUnwritableLocationDoesNotThrow(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("not-a-directory");
        Files.writeString(file, "x");
        AuditLog log = new AuditLog(file.toString());

        log.record("juho", "s", "a", "host.fs.read", "ALLOW", null, true, 1, "{}");

        assertTrue(Files.exists(file), "the existing file is untouched");
        assertNotNull(log.file());
    }

    @Test
    void theDigestIsStableAndShort() {
        String a = AuditLog.digest("{\"path\":\"a\"}");
        String b = AuditLog.digest("{\"path\":\"a\"}");
        String c = AuditLog.digest("{\"path\":\"b\"}");

        assertEquals(a, b);
        assertFalse(a.equals(c));
        assertEquals("sha256:".length() + 16, a.length());
        assertEquals("", AuditLog.digest(null));
    }

    @Test
    void theLogReadsBackAsRecordsAndSurvivesABrokenLine(@TempDir Path dir) throws Exception {
        AuditLog log = new AuditLog(dir.toString());
        log.record("juho", "s-1", "a-1", "ui.render", "ALLOW", null, true, 12, "{}");
        log.record("juho", "s-1", "a-1", "simulate.run", "ALLOW", null, true, 4, "{}");
        // A crash cut a line in half: the evidence after it must still be readable.
        Files.writeString(dir.resolve("audit.log"), "{\"tool\":\"trunc" + System.lineSeparator(),
                java.nio.charset.StandardCharsets.UTF_8, java.nio.file.StandardOpenOption.APPEND);
        log.record("juho", "s-1", "a-1", "ui.render", "ALLOW", null, true, 8, "{}");

        var records = log.read(10);

        assertEquals(3, records.size(), "the three intact lines, the truncated one skipped: " + records);
        assertEquals("ui.render", records.get(0).get("tool"));
        assertEquals("simulate.run", records.get(1).get("tool"), "order is oldest first, as written");

        var lastTwo = log.read(1);
        assertEquals(1, lastTwo.size());
        assertEquals(8, lastTwo.get(0).get("ms"), "read(1) is the newest line, not the oldest");
    }

    @Test
    void anAbsentLogIsAnEmptyRead(@TempDir Path dir) {
        assertEquals(List.of(), new AuditLog(dir.resolve("missing").toString()).read(5));
    }
}
