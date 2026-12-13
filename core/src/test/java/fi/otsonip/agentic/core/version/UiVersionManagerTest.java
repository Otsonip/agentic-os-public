package fi.otsonip.agentic.core.version;

import fi.otsonip.agentic.core.protocol.UiProtocol.Component;
import fi.otsonip.agentic.core.protocol.UiProtocol.Surface;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UiVersionManagerTest {

    private final UiVersionManager manager = new UiVersionManager(6);

    private static Surface surface(String text, boolean withSlider) {
        Map<String, Component> c = new LinkedHashMap<>();
        c.put("root", new Component("root", "Stack", Map.of("gap", "md"),
                withSlider ? List.of("t", "s") : List.of("t")));
        c.put("t", new Component("t", "Text", Map.of("value", text), List.of()));
        if (withSlider) {
            c.put("s", new Component("s", "Slider",
                    Map.of("name", "threshold", "min", 0, "max", 100, "value", 50), List.of()));
        }
        return new Surface("1.0", "s1", "root", c);
    }

    private UiVersionManager.Window create(String viewId, String text, boolean slider) {
        return manager.create(viewId, surface(text, slider), UiVersion.Author.ai("test"), "render", null,
                UiVersionManager.StateTransfer.PRESERVE_MATCHING);
    }

    @Test
    void versionsChainAndTheNewestIsActive() {
        create("v", "one", true);
        create("v", "two", true);
        UiVersionManager.Window w = create("v", "three", true);

        assertEquals(3, w.versions().size());
        assertEquals(3, w.activeVersion());
        assertEquals(3, w.headVersion());
        assertNull(w.version(1).orElseThrow().parentVersion());
        assertEquals(1, w.version(2).orElseThrow().parentVersion());
        assertEquals(2, w.version(3).orElseThrow().parentVersion());
        assertEquals(List.of(1, 2, 3), w.lineage());
        assertTrue(w.isLatest());
    }

    @Test
    void checkoutMovesThePointerWithoutDestroyingLaterVersions() {
        create("v", "one", true);
        create("v", "two", true);
        create("v", "three", true);

        UiVersionManager.Window w = manager.checkout("v", 1, UiVersionManager.StateTransfer.RESET);

        assertEquals(1, w.activeVersion());
        assertEquals(3, w.headVersion());
        assertEquals(3, w.versions().size(), "later versions survive a checkout");
        assertFalse(w.isLatest());
        assertEquals("one", w.active().orElseThrow().surface().components().get("t").props().get("value"));
    }

    @Test
    void editingFromAnOldVersionForksTheDag() {
        create("v", "one", true);
        create("v", "two", true);
        create("v", "three", true);

        manager.checkout("v", 1, UiVersionManager.StateTransfer.RESET);
        UiVersionManager.Window w = create("v", "one-b", true);

        assertEquals(4, w.headVersion());
        assertEquals(1, w.version(4).orElseThrow().parentVersion(), "the fork's parent is the checked-out version");
        assertEquals(2, w.version(3).orElseThrow().parentVersion(), "the old line is untouched");
        assertEquals(List.of(1, 4), w.lineage());
    }

    @Test
    void interactionStateSurvivesAGeneratedChangeWhenTheKeyStillExists() {
        manager.create("v", surface("one", true), UiVersion.Author.ai("test"), "render", null,
                UiVersionManager.StateTransfer.PRESERVE_MATCHING);
        manager.applyState("v", "threshold", Map.of("threshold", 80));

        UiVersionManager.Window w = create("v", "two", true);
        assertEquals(80, w.state().get("threshold"), "the slider keeps its value across a re-render");
        assertEquals(0, w.revision(), "a new version starts at revision 0");
    }

    @Test
    void stateIsDroppedWhenTheControlDisappears() {
        manager.create("v", surface("one", true), UiVersion.Author.ai("test"), "render", null,
                UiVersionManager.StateTransfer.PRESERVE_MATCHING);
        manager.applyState("v", "threshold", Map.of("threshold", 80));

        UiVersionManager.Window w = create("v", "no slider", false);
        assertTrue(w.state().isEmpty(), "a value nothing can display must not be resurrected");
    }

    @Test
    void resetClearsStateOnCheckout() {
        manager.create("v", surface("one", true), UiVersion.Author.ai("test"), "render", null,
                UiVersionManager.StateTransfer.PRESERVE_MATCHING);
        manager.applyState("v", "threshold", Map.of("threshold", 80));
        create("v", "two", true);

        UiVersionManager.Window w = manager.checkout("v", 2, UiVersionManager.StateTransfer.RESET);
        assertTrue(w.state().isEmpty());
    }

    @Test
    void anInteractionIsARevisionNotAVersion() {
        create("v", "one", true);
        manager.applyState("v", "threshold", Map.of("threshold", 20));
        UiVersionManager.Window w = manager.applyState("v", "threshold", Map.of("threshold", 30));

        assertEquals(1, w.versions().size(), "events never grow history");
        assertEquals(1, w.activeVersion());
        assertEquals(2, w.revision());
        assertEquals(30, w.state().get("threshold"));
    }

    @Test
    void diffNamesEveryChangedComponent() {
        create("v", "one", true);
        // v2: text changes, slider is removed, a badge appears
        Map<String, Component> c = new LinkedHashMap<>();
        c.put("root", new Component("root", "Stack", Map.of("gap", "md"), List.of("t", "b")));
        c.put("t", new Component("t", "Text", Map.of("value", "two"), List.of()));
        c.put("b", new Component("b", "Badge", Map.of("value", "new"), List.of()));
        manager.create("v", new Surface("1.0", "s1", "root", c), UiVersion.Author.ai("test"), "patch", null,
                UiVersionManager.StateTransfer.RESET);

        var diff = manager.diff("v", 1, 2);
        assertEquals(4, diff.size(), diff.toString());
        assertTrue(diff.stream().anyMatch(d -> d.componentId().equals("t") && d.change() == DiffEntry.Change.MODIFIED));
        assertTrue(diff.stream().anyMatch(d -> d.componentId().equals("s") && d.change() == DiffEntry.Change.REMOVED));
        assertTrue(diff.stream().anyMatch(d -> d.componentId().equals("b") && d.change() == DiffEntry.Change.ADDED));
        assertTrue(diff.stream().anyMatch(d -> d.componentId().equals("root") && d.change() == DiffEntry.Change.MODIFIED),
                "the root's children changed too");
    }

    @Test
    void pruningCutsOldNonAncestorsAndKeepsTheActiveLine() {
        UiVersionManager small = new UiVersionManager(4);
        for (int i = 0; i < 10; i++) {
            small.create("v", surface("t" + i, true), UiVersion.Author.ai("test"), "render " + i, null,
                    UiVersionManager.StateTransfer.RESET);
        }
        UiVersionManager.Window w = small.window("v").orElseThrow();
        assertEquals(4, w.versions().size(), "bounded memory");
        assertEquals(10, w.headVersion(), "version numbers keep counting");
        assertEquals(List.of(7, 8, 9, 10), w.lineage());
        assertEquals(10, w.activeVersion());
    }

    @Test
    void pruningNeverCutsTheActiveBranch() {
        UiVersionManager small = new UiVersionManager(3);
        small.create("v", surface("a", true), UiVersion.Author.ai("test"), "1", null, UiVersionManager.StateTransfer.RESET);
        small.create("v", surface("b", true), UiVersion.Author.ai("test"), "2", null, UiVersionManager.StateTransfer.RESET);
        small.checkout("v", 1, UiVersionManager.StateTransfer.RESET);
        small.create("v", surface("c", true), UiVersion.Author.ai("test"), "3", null, UiVersionManager.StateTransfer.RESET);
        small.create("v", surface("d", true), UiVersion.Author.ai("test"), "4", null, UiVersionManager.StateTransfer.RESET);

        UiVersionManager.Window w = small.window("v").orElseThrow();
        assertEquals(3, w.versions().size());
        assertTrue(w.version(1).isPresent(), "v1 is an ancestor of the active branch");
        assertTrue(w.version(2).isPresent() || w.version(3).isPresent());
    }

    @Test
    void anEventCanRebuildTheSurfaceWithoutANewVersion() {
        create("v", "one", true);
        Surface rebuilt = surface("rebuilt", true);

        UiVersionManager.Window w = manager.applyState("v", "bump", Map.of("threshold", 9), rebuilt);

        assertEquals(1, w.versions().size(), "a rebuild is still not a version");
        assertEquals(1, w.revision());
        assertEquals("rebuilt", w.rendered().components().get("t").props().get("value"));
        assertEquals("one", w.version(1).orElseThrow().surface().components().get("t").props().get("value"),
                "the stored version stays immutable");
        assertEquals(9, w.state().get("threshold"));
    }

    @Test
    void checkoutRestoresTheVersionsOwnSurface() {
        create("v", "one", true);
        manager.applyState("v", "bump", Map.of("threshold", 9), surface("rebuilt", true));
        create("v", "two", true);

        UiVersionManager.Window w = manager.checkout("v", 1, UiVersionManager.StateTransfer.RESET);
        assertEquals("one", w.rendered().components().get("t").props().get("value"));
    }

    @Test
    void aLuaSourceTravelsWithItsVersion() {
        manager.create("v", surface("lua", true), UiVersion.Author.ai("test"), "ui.lua", null,
                UiVersionManager.StateTransfer.RESET, "return { build = function() end }");

        var active = manager.window("v").orElseThrow().active().orElseThrow();
        assertTrue(active.isLua(), "a Lua version remembers its module");
        assertFalse(active.luaSource().isBlank());
    }

    @Test
    void restoreRebuildsAWindowFromDisk() {
        create("v", "one", true);
        manager.applyState("v", "threshold", Map.of("threshold", 66));
        UiVersionManager.Window before = create("v", "two", true);

        UiVersionManager other = new UiVersionManager(50);
        other.restore(before);

        UiVersionManager.Window after = other.window("v").orElseThrow();
        assertEquals(2, after.versions().size());
        assertEquals(before.activeVersion(), after.activeVersion());
        assertEquals(before.headVersion(), after.headVersion());
        assertEquals(66, after.state().get("threshold"));
    }

    @Test
    void anUnknownParentIsRejected() {
        create("v", "one", true);
        assertThrows(IllegalArgumentException.class, () -> manager.create("v", surface("x", true),
                UiVersion.Author.ai("test"), "bad parent", 9, UiVersionManager.StateTransfer.RESET));
    }
}
