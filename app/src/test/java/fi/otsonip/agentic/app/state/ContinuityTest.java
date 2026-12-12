package fi.otsonip.agentic.app.state;

import fi.otsonip.agentic.core.protocol.UiProtocol.Component;
import fi.otsonip.agentic.core.protocol.UiProtocol.Surface;
import fi.otsonip.agentic.core.version.UiVersionManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * L-01, the part a server can prove: close the tab, come back later, and the view is where you left
 * it — same active version, same interaction state, and <em>no new version</em>.
 *
 * <p>The last clause is the one that matters. If reopening wrote a version, the timeline would fill
 * with entries nobody made, and "what changed" would stop meaning anything.
 */
class ContinuityTest {

    /**
     * A surface that addresses the fields it shows: state keys are kept across a version change only
     * if the new surface still has a component with that id. That is the rule the test is about.
     */
    private static Surface surface(String text, String... fields) {
        Map<String, Component> components = new java.util.LinkedHashMap<>();
        components.put("root", new Component("root", "Text", Map.of("value", text), List.of()));
        for (String field : fields) {
            components.put(field, new Component(field, "Text", Map.of("value", ""), List.of()));
        }
        return new Surface("1.0", "view-1", "root", components);
    }

    private static ViewVersions fresh(Path dir) {
        return new ViewVersions(new VersionStore(dir.toString()));
    }

    @Test
    void reopeningRestoresTheActiveVersionAndStateWithoutWriting(@TempDir Path dir) {
        ViewVersions before = fresh(dir);
        before.record("juho", "view-1", surface("one", "threshold", "window"), "first render", null);
        before.applyState("juho", "view-1", "set", Map.of("threshold", 72, "window", "7d"));
        before.record("juho", "view-1", surface("two", "threshold", "window"), "second render", null);
        before.applyState("juho", "view-1", "set", Map.of("threshold", 88));

        // A restart: new store, new manager, same directory.
        ViewVersions after = fresh(dir);
        UiVersionManager.Window w = after.window("juho", "view-1").orElseThrow();

        assertEquals(2, w.activeVersion(), "you come back to the version you were on");
        assertEquals(2, w.headVersion());
        assertEquals(2, w.versions().size(), "opening a view is not an edit");
        assertEquals(88, w.state().get("threshold"), "the slider is where you left it");
        assertEquals("7d", w.state().get("window"), "matching fields survive a version change");
    }

    @Test
    void openingTheSameViewTwiceDoesNotGrowTheTimeline(@TempDir Path dir) {
        ViewVersions before = fresh(dir);
        before.record("juho", "view-1", surface("one"), "first", null);

        ViewVersions after = fresh(dir);
        int first = after.window("juho", "view-1").orElseThrow().headVersion();
        after.window("juho", "view-1");
        after.window("juho", "view-1");
        UiVersionManager.Window w = after.window("juho", "view-1").orElseThrow();

        assertEquals(first, w.headVersion(), "reads must not write");
        assertEquals(1, w.versions().size());
    }

    @Test
    void checkoutReportsHowManyFieldsCarriedOver(@TempDir Path dir) {
        ViewVersions versions = fresh(dir);
        versions.record("juho", "view-1", surface("one", "threshold", "page"), "first", null);
        versions.applyState("juho", "view-1", "set", Map.of("threshold", 72, "page", 3));
        versions.record("juho", "view-1", surface("two", "threshold", "page"), "second", null);
        versions.applyState("juho", "view-1", "set", Map.of("threshold", 95));

        UiVersionManager.Window back = versions.checkout("juho", "view-1", 1,
                UiVersionManager.StateTransfer.PRESERVE_MATCHING);

        assertEquals(1, back.activeVersion());
        assertEquals(2, back.headVersion(), "going back never deletes what came after");
        assertTrue(back.state().containsKey("threshold"), "a field both versions have is carried: " + back.state());
        assertEquals(2, back.state().size(), "only matching fields, counted honestly: " + back.state());
        assertFalse(Files.notExists(dir.resolve("views").resolve("juho")), "history is on disk");
    }
}
