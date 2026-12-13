package fi.otsonip.agentic.app.report;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A report is only useful if it comes back exactly as it went in — and if a broken one is refused
 * with every reason at once instead of one per round trip.
 */
class ReportStoreTest {

    /** Enough to be a PNG as far as the signature check is concerned. */
    static byte[] png() {
        byte[] bytes = new byte[64];
        bytes[0] = (byte) 0x89;
        bytes[1] = 'P';
        bytes[2] = 'N';
        bytes[3] = 'G';
        bytes[4] = 0x0D;
        bytes[5] = 0x0A;
        bytes[6] = 0x1A;
        bytes[7] = 0x0A;
        return bytes;
    }

    static Report draft(String kind, String source, String title) {
        return new Report(null, kind, source, null, title, "Kartta piirtyi ilman solmuja.",
                "surface",
                new Report.Build("b241188", "0.1.0", "en"),
                "/chat",
                new Report.Viewport(390, 844),
                null,
                new Report.Region(24, 480, 300, 120),
                new Report.Run("s-1", "architecture", "map-architecture", "what is this?", 3),
                List.of(new Report.Step("self.view", true, 26.0, "{\"ok\":true}")),
                Map.of("jobs", 0, "agentsLive", 1),
                List.of("avaa /chat", "kirjoita \"what is this?\"", "vastaa \"yes\""));
    }

    @Test
    void aStoredReportComesBackIdentical() throws Exception {
        ReportStore store = new ReportStore(Files.createTempDirectory("reports"));

        Report stored = store.save(draft("bug", "human", "Kartta ilman solmuja"), null);

        Report read = store.find(stored.id()).orElseThrow();
        assertEquals("bug", read.kind());
        assertEquals("human", read.source());
        assertEquals("Kartta ilman solmuja", read.title());
        assertEquals("b241188", read.build().gitSha());
        assertEquals(390, read.viewport().w());
        assertEquals(24, read.region().x());
        assertEquals("map-architecture", read.run().surfaceId());
        assertEquals(1, read.trace().size());
        assertEquals("self.view", read.trace().get(0).name());
        assertEquals(3, read.repro().size());
        assertEquals(null, read.shot(), "no picture, no file name");
    }

    @Test
    void idsCarryTheDayAndCountUp() throws Exception {
        ReportStore store = new ReportStore(Files.createTempDirectory("reports"));

        Report first = store.save(draft("bug", "human", "the first one"), null);
        Report second = store.save(draft("feature", "agent", "toinen"), null);

        assertTrue(first.id().matches("rpt-\\d{4}-\\d{2}-\\d{2}-0001"), first.id());
        assertTrue(second.id().endsWith("-0002"), second.id());
        assertEquals(2, store.list().size());
        assertEquals(second.id(), store.list().get(0).id(), "newest first");
    }

    @Test
    void theScreenshotIsWrittenNextToTheReport() throws Exception {
        Path dir = Files.createTempDirectory("reports");
        ReportStore store = new ReportStore(dir);

        Report stored = store.save(draft("bug", "human", "kuvalla"), png());

        assertEquals(stored.id() + ".png", stored.shot());
        assertTrue(Files.exists(dir.resolve(stored.shot())));
        assertEquals(64, store.shot(stored.id()).orElseThrow().length);
    }

    @Test
    void aFileThatIsNotAPngIsRefused() throws Exception {
        ReportStore store = new ReportStore(Files.createTempDirectory("reports"));

        var e = assertThrows(IllegalArgumentException.class,
                () -> store.save(draft("bug", "human", "the wrong image"), "GIF89a-not-a-png".getBytes()));

        assertTrue(e.getMessage().contains("not a PNG"), e.getMessage());
    }

    @Test
    void everyProblemIsReportedAtOnce() throws Exception {
        ReportStore store = new ReportStore(Files.createTempDirectory("reports"));
        Report bad = new Report(null, "moan", "robot", null, "", null, null, null, null, null, null,
                new Report.Region(-1, 0, 0, 0), null, List.of(), Map.of(), List.of());

        var e = assertThrows(IllegalArgumentException.class, () -> store.save(bad, null));

        assertTrue(e.getMessage().contains("kind"), e.getMessage());
        assertTrue(e.getMessage().contains("source"), e.getMessage());
        assertTrue(e.getMessage().contains("title"), e.getMessage());
        assertTrue(e.getMessage().contains("region"), e.getMessage());
    }

    @Test
    void anIdCannotWalkOutOfTheDirectory() throws Exception {
        ReportStore store = new ReportStore(Files.createTempDirectory("reports"));

        assertTrue(store.find("../../data/users").isEmpty());
        assertFalse(store.find("rpt-2026-12-06-0001").isPresent());
    }

    @Test
    void anUnreadableReportDoesNotBreakTheList() throws Exception {
        Path dir = Files.createTempDirectory("reports");
        Files.writeString(dir.resolve("rpt-2026-12-06-0009.json"), "{ not json");
        ReportStore store = new ReportStore(dir);

        store.save(draft("bug", "human", "terve"), null);

        assertEquals(1, store.list().size(), "the broken file is skipped, the good one is listed");
    }
}
