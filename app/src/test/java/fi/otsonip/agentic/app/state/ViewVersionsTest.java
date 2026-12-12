package fi.otsonip.agentic.app.state;

import fi.otsonip.agentic.core.protocol.UiProtocol.Component;
import fi.otsonip.agentic.core.protocol.UiProtocol.Surface;
import fi.otsonip.agentic.core.version.DiffEntry;
import fi.otsonip.agentic.core.version.UiVersionManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The service is the only place that knows a history belongs to a user; everything else is the
 * manager's rules. These tests pin the ownership and the persistence, not the DAG logic.
 */
class ViewVersionsTest {

    private static Surface surface(String text) {
        Map<String, Component> c = new LinkedHashMap<>();
        c.put("root", new Component("root", "Stack", Map.of(), List.of("t", "s")));
        c.put("t", new Component("t", "Text", Map.of("value", text), List.of()));
        c.put("s", new Component("s", "Slider", Map.of("name", "threshold", "min", 0, "max", 100), List.of()));
        return new Surface("1.0", "s1", "root", c);
    }

    @Test
    void eachRenderBecomesAVersionAndSurvivesANewServiceInstance(@TempDir Path dir) {
        ViewVersions first = new ViewVersions(new VersionStore(dir.toString()));
        first.record("juho", "s1", surface("one"), "ui.render", null);
        first.applyState("juho", "s1", "threshold", Map.of("threshold", 64));
        first.record("juho", "s1", surface("two"), "ui.patch", null);

        ViewVersions restarted = new ViewVersions(new VersionStore(dir.toString()));
        UiVersionManager.Window w = restarted.window("juho", "s1").orElseThrow();

        assertEquals(2, w.versions().size());
        assertEquals(2, w.activeVersion());
        assertEquals(64, w.state().get("threshold"), "the slider value comes back with the history");
        assertTrue(restarted.views("juho").contains("s1"));
    }

    @Test
    void historiesAreScopedToTheUser(@TempDir Path dir) {
        ViewVersions v = new ViewVersions(new VersionStore(dir.toString()));
        v.record("juho", "s1", surface("juho's"), "ui.render", null);
        v.record("other", "s1", surface("other's"), "ui.render", null);

        assertEquals("juho's", v.window("juho", "s1").orElseThrow().active().orElseThrow()
                .surface().components().get("t").props().get("value"));
        assertEquals("other's", v.window("other", "s1").orElseThrow().active().orElseThrow()
                .surface().components().get("t").props().get("value"));
        assertTrue(v.window("nobody", "s1").isEmpty());
    }

    @Test
    void checkoutAndDiffGoThroughTheService(@TempDir Path dir) {
        ViewVersions v = new ViewVersions(new VersionStore(dir.toString()));
        v.record("juho", "s1", surface("one"), "ui.render", null);
        v.record("juho", "s1", surface("two"), "ui.patch", null);

        UiVersionManager.Window back = v.checkout("juho", "s1", 1, UiVersionManager.StateTransfer.RESET);
        assertEquals(1, back.activeVersion());
        assertFalse(back.isLatest());

        List<DiffEntry> diff = v.diff("juho", "s1", 1, 2);
        assertTrue(diff.stream().anyMatch(d -> d.componentId().equals("t") && d.change() == DiffEntry.Change.MODIFIED));
    }

    @Test
    void aHumanEditIsMarkedAsSuch(@TempDir Path dir) {
        ViewVersions v = new ViewVersions(new VersionStore(dir.toString()));
        v.record("juho", "s1", surface("one"), "ui.render", null);
        v.recordHuman("juho", "s1", surface("one, edited"), "manual tweak");

        UiVersionManager.Window w = v.window("juho", "s1").orElseThrow();
        assertEquals("human", w.active().orElseThrow().author().type());
        assertEquals("manual tweak", w.active().orElseThrow().reason());
    }
}
