package fi.otsonip.agentic.app.web;

import fi.otsonip.agentic.app.render.TraceFactory;
import fi.otsonip.agentic.app.state.VersionStore;
import fi.otsonip.agentic.app.state.ViewVersions;
import fi.otsonip.agentic.core.version.UiVersionManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T2: choosing a step is an interaction, not a new version.
 *
 * <p>Three claims, all measured: the picture changes, the timeline does not grow, and the change
 * arrives inside the 50 ms budget that makes the view feel like a tool instead of a page load.
 */
class TraceSliceEventTest {

    private String previousRoot;

    @org.junit.jupiter.api.BeforeEach
    void pointAtTheRepository() {
        previousRoot = System.getProperty("agentic.trace.root");
        System.setProperty("agentic.trace.root", "..");
    }

    @org.junit.jupiter.api.AfterEach
    void restoreRoot() {
        if (previousRoot == null) {
            System.clearProperty("agentic.trace.root");
        } else {
            System.setProperty("agentic.trace.root", previousRoot);
        }
    }

    @Test
    void aClickSwitchesTheSliceWithoutTouchingHistory(@TempDir Path dir) throws Exception {
        var versions = new ViewVersions(new VersionStore(dir.toString()));
        versions.record("demo", "trace-view", TraceFactory.surface(model()), "first", null);
        var controller = new TraceController(versions);

        long start = System.nanoTime();
        String first = controller.slice("trace-view", "p3", "data", "trace-page", null);
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;

        assertTrue(first.contains("aria-pressed=\"true\""), first);
        assertTrue(first.contains("Refuse"), "the chosen step is the one whose sources are shown: " + first);
        assertTrue(elapsedMs < 50, "a slice change took " + elapsedMs + " ms");

        UiVersionManager.Window window = versions.window("demo", "trace-view").orElseThrow();
        assertEquals(1, window.versions().size(), "a click is not an edit");
        assertEquals(1, window.headVersion());
        assertEquals(1, window.revision(), "but it is a revision");

        String second = controller.slice("trace-view", "p1", "data", "trace-page", null);
        assertTrue(second.contains("Claim"), second);
        UiVersionManager.Window after = versions.window("demo", "trace-view").orElseThrow();
        assertEquals(1, after.versions().size());
        assertEquals(2, after.revision());
        assertEquals("p1", after.state().get("selected"), "the open step is part of the state");
    }

    @Test
    void aViewWithoutHistoryStillRenders(@TempDir Path dir) {
        var controller = new TraceController(new ViewVersions(new VersionStore(dir.toString())));

        String html = controller.slice("no-such-view", "p2", "data", "trace-page", null);

        assertTrue(html.contains("data-step=\"p2\""), "a click must never 500: " + html);
    }

    private static fi.otsonip.agentic.core.trace.TraceModel model() {
        return new fi.otsonip.agentic.core.trace.TraceCompiler(Path.of("..").toAbsolutePath().normalize())
                .compile(TraceFactory.SOURCES);
    }
}
