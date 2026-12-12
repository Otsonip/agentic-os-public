package fi.otsonip.agentic.app.report;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The link between a request and the feature it produced. It lives on the report side, so the register
 * stays free of runtime data — and this file proves the link is idempotent and shape-checked.
 */
class ReportLinksTest {

    @Test
    void aLinkedFeatureComesBack(@TempDir Path dir) throws Exception {
        ReportLinks links = new ReportLinks(dir);
        links.add("r-2026-12-07-0001", "FR-0038");
        assertEquals(List.of("FR-0038"), links.list("r-2026-12-07-0001"));
    }

    @Test
    void linkingTwiceIsStillOneLink(@TempDir Path dir) throws Exception {
        ReportLinks links = new ReportLinks(dir);
        links.add("r-1", "FR-0038");
        links.add("r-1", "FR-0038");
        assertEquals(1, links.list("r-1").size());
    }

    @Test
    void twoFeaturesStayInOrder(@TempDir Path dir) throws Exception {
        ReportLinks links = new ReportLinks(dir);
        links.add("r-2", "FR-0038");
        links.add("r-2", "FR-0043");
        assertEquals(List.of("FR-0038", "FR-0043"), links.list("r-2"));
    }

    @Test
    void anythingThatIsNotAFeatureIdIsRefused(@TempDir Path dir) {
        ReportLinks links = new ReportLinks(dir);
        assertThrows(IllegalArgumentException.class, () -> links.add("r-3", "issue 38"));
        assertThrows(IllegalArgumentException.class, () -> links.add("r-3", "FR-38"));
        assertThrows(IllegalArgumentException.class, () -> links.add("r-3", ""));
    }

    @Test
    void anUnknownReportHasNoLinksRatherThanAnError(@TempDir Path dir) {
        assertTrue(new ReportLinks(dir).list("never-written").isEmpty());
        assertFalse(new ReportLinks(dir.resolve("missing")).list("x").iterator().hasNext());
    }
}
