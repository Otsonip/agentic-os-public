package fi.otsonip.agentic.app.ops;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Three writers, three shapes, one reader. The tests are about the reader surviving all three — and
 * about a broken line costing one row, never the page.
 */
class NetworkLogTest {

    @Test
    void allThreeFilesAppearInOneListNewestFirst(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("audit.log"),
                "{\"ts\":\"2026-12-06T10:00:00Z\",\"agent\":\"dev\",\"tool\":\"host.fs.write\","
                        + "\"decision\":\"ALLOW\",\"ok\":true,\"ms\":4}\n");
        Files.writeString(dir.resolve("integrations-audit.log"),
                "2026-12-06T10:00:05Z github.repo.get status=200 bytes=812 ok\n");
        Files.writeString(dir.resolve("egress-audit.log"),
                "2026-12-06T10:00:09.5Z kind=egress actor=sbx-1 target=example.com:443 verdict=allow "
                        + "reason=\"tunnelled\" bytes=8343 ms=1675\n");

        List<NetworkLog.Row> rows = new NetworkLog(dir).recent(50);

        assertEquals(3, rows.size());
        assertEquals("egress", rows.get(0).kind());
        assertEquals("example.com:443", rows.get(0).target());
        assertEquals(8343, rows.get(0).bytes());
        assertEquals("integration", rows.get(1).kind());
        assertEquals("github", rows.get(1).actor());
        assertEquals("tool", rows.get(2).kind());
        assertEquals("host.fs.write", rows.get(2).target());
    }

    @Test
    void aDenialKeepsItsReasonAndIsMarked(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("egress-audit.log"),
                "2026-12-06T10:00:09Z kind=egress actor=sbx-1 target=github.com:443 verdict=deny "
                        + "reason=\"not on the allowlist (example.com:443)\" bytes=0 ms=1\n");

        NetworkLog log = new NetworkLog(dir);
        List<NetworkLog.Row> rows = log.recent(10);
        assertTrue(rows.get(0).denied());
        assertTrue(rows.get(0).reason().contains("not on the allowlist"), rows.get(0).reason());
        assertEquals(1, log.summarise(rows).denied());
    }

    @Test
    void aToolDenialIsADenialNotAnAllow(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("audit.log"),
                "{\"ts\":\"2026-12-06T10:00:00Z\",\"agent\":\"dev\",\"tool\":\"ui.render\","
                        + "\"decision\":\"DENY\",\"reason\":\"alue ei ole agentin\",\"ok\":false,\"ms\":1}\n");
        NetworkLog.Row row = new NetworkLog(dir).recent(5).get(0);
        assertEquals("deny", row.verdict());
        assertTrue(row.reason().contains("alue"), row.reason());
    }

    @Test
    void aGarbageLineCostsOneRowNotThePage(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("audit.log"),
                "not json at all\n{\"ts\":\"2026-12-06T10:00:00Z\",\"tool\":\"graph.load\"}\n");
        Files.writeString(dir.resolve("egress-audit.log"), "garbage without a verdict\n");

        List<NetworkLog.Row> rows = new NetworkLog(dir).recent(10);
        assertEquals(1, rows.size(), "the parseable line survives");
        assertEquals("graph.load", rows.get(0).target());
    }

    @Test
    void missingFilesAreAnEmptyListNotAnError(@TempDir Path dir) {
        assertTrue(new NetworkLog(dir).recent(10).isEmpty());
    }

    @Test
    void theLimitKeepsTheNewestAndTheSummaryCountsWhatItSees(@TempDir Path dir) throws Exception {
        StringBuilder egress = new StringBuilder();
        for (int i = 0; i < 20; i++) {
            egress.append("2026-12-06T10:00:").append(String.format("%02d", i))
                    .append("Z kind=egress actor=sbx-1 target=example.com:443 verdict=allow bytes=1 ms=1\n");
        }
        Files.writeString(dir.resolve("egress-audit.log"), egress.toString());

        NetworkLog log = new NetworkLog(dir);
        List<NetworkLog.Row> rows = log.recent(5);
        assertEquals(5, rows.size());
        assertEquals("10:00:19", rows.get(0).ts().toString().substring(11, 19));
        assertEquals(5, log.summarise(rows).egress());
        assertFalse(rows.isEmpty());
    }
}
