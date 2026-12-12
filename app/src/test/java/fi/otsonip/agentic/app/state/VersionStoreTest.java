package fi.otsonip.agentic.app.state;

import fi.otsonip.agentic.core.protocol.UiProtocol.Component;
import fi.otsonip.agentic.core.protocol.UiProtocol.Surface;
import fi.otsonip.agentic.core.version.UiVersion;
import fi.otsonip.agentic.core.version.UiVersionManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VersionStoreTest {

    private static Surface surface(String text) {
        Map<String, Component> c = new LinkedHashMap<>();
        c.put("root", new Component("root", "Stack", Map.of(), List.of("t", "s")));
        c.put("t", new Component("t", "Text", Map.of("value", text), List.of()));
        c.put("s", new Component("s", "Slider", Map.of("name", "threshold", "min", 0, "max", 100), List.of()));
        return new Surface("1.0", "s1", "root", c);
    }

    private static UiVersionManager.Window twoVersionsWithState() {
        UiVersionManager m = new UiVersionManager();
        m.create("view-1", surface("one"), UiVersion.Author.ai("test"), "first", null,
                UiVersionManager.StateTransfer.RESET);
        m.applyState("view-1", "threshold", Map.of("threshold", 72));
        return m.create("view-1", surface("two"), UiVersion.Author.human("juho"), "second", null,
                UiVersionManager.StateTransfer.PRESERVE_MATCHING);
    }

    @Test
    void roundTripKeepsTheDagAndTheLiveState(@TempDir Path dir) {
        VersionStore store = new VersionStore(dir.toString());
        store.save("juho", twoVersionsWithState());

        UiVersionManager.Window w = store.load("juho", "view-1").orElseThrow();
        assertEquals(2, w.versions().size());
        assertEquals(2, w.activeVersion());
        assertEquals(2, w.headVersion());
        assertEquals(72, w.state().get("threshold"), "live interaction state survives a restart");
        assertEquals("human", w.version(2).orElseThrow().author().type());
        assertEquals("second", w.version(2).orElseThrow().reason());
        assertEquals("two", w.active().orElseThrow().surface().components().get("t").props().get("value"));
    }

    @Test
    void theInputFingerprintSurvivesARestart(@TempDir Path dir) {
        UiVersionManager m = new UiVersionManager();
        var window = m.create("view-fp", surface("one"), UiVersion.Author.ai("test"), "simulated", null,
                UiVersionManager.StateTransfer.RESET, null, "a".repeat(64));

        new VersionStore(dir.toString()).save("juho", window);
        UiVersion back = new VersionStore(dir.toString()).load("juho", "view-fp")
                .orElseThrow().version(1).orElseThrow();

        assertEquals("a".repeat(64), back.inputFingerprint(),
                "a version can still explain its numbers after a restart");
    }

    @Test
    void aVersionWithoutASimulationHasNoFingerprint(@TempDir Path dir) {
        UiVersionManager m = new UiVersionManager();
        var window = m.create("view-nof", surface("one"), UiVersion.Author.ai("test"), "view only", null,
                UiVersionManager.StateTransfer.RESET);

        new VersionStore(dir.toString()).save("juho", window);
        UiVersion back = new VersionStore(dir.toString()).load("juho", "view-nof")
                .orElseThrow().version(1).orElseThrow();

        assertNull(back.inputFingerprint(), "no simulation, nothing to explain");
    }

    @Test
    void aSecondStoreInstanceReadsWhatTheFirstWrote(@TempDir Path dir) {
        new VersionStore(dir.toString()).save("juho", twoVersionsWithState());

        UiVersionManager.Window w = new VersionStore(dir.toString()).load("juho", "view-1").orElseThrow();
        assertEquals(List.of(1, 2), w.lineage());
    }

    @Test
    void prunedVersionsAreDeletedFromDisk(@TempDir Path dir) {
        UiVersionManager m = new UiVersionManager(2);
        for (int i = 1; i <= 4; i++) {
            m.create("v", surface("t" + i), UiVersion.Author.ai("test"), "v" + i, null,
                    UiVersionManager.StateTransfer.RESET);
        }
        VersionStore store = new VersionStore(dir.toString());
        store.save("juho", m.window("v").orElseThrow());

        Path viewDir = dir.resolve("views").resolve("juho").resolve("v");
        assertTrue(Files.isRegularFile(viewDir.resolve("v0003.json")));
        assertTrue(Files.isRegularFile(viewDir.resolve("v0004.json")));
        assertFalse(Files.exists(viewDir.resolve("v0001.json")), "pruned versions must not linger");
        assertEquals(2, store.load("juho", "v").orElseThrow().versions().size());
    }

    @Test
    void aLuaSourceAndTheRebuiltSurfaceSurviveARestart(@TempDir Path dir) {
        UiVersionManager m = new UiVersionManager();
        m.create("lua-view", surface("first"), UiVersion.Author.ai("test"), "ui.lua", null,
                UiVersionManager.StateTransfer.RESET, "return { build = function() end }");
        UiVersionManager.Window rebuilt = m.applyState("lua-view", "bump", Map.of("threshold", 9),
                surface("rebuilt"));
        store(dir).save("juho", rebuilt);

        UiVersionManager.Window w = store(dir).load("juho", "lua-view").orElseThrow();
        assertTrue(w.active().orElseThrow().isLua(), "the module is part of the version");
        assertEquals("rebuilt", w.rendered().components().get("t").props().get("value"),
                "the live surface is restored, not re-derived");
        assertEquals(1, w.revision());
    }

    private static VersionStore store(Path dir) {
        return new VersionStore(dir.toString());
    }

    @Test
    void aCorruptHistoryIsNotFatal(@TempDir Path dir) throws Exception {
        Path viewDir = dir.resolve("views").resolve("juho").resolve("broken");
        Files.createDirectories(viewDir);
        Files.writeString(viewDir.resolve("meta.json"), "{not json");

        assertTrue(new VersionStore(dir.toString()).load("juho", "broken").isEmpty());
    }

    @Test
    void idsCannotEscapeTheDataDirectory(@TempDir Path dir) {
        VersionStore store = new VersionStore(dir.toString());
        store.save("../../etc", twoVersionsWithState());

        Path userDir = dir.resolve("views");
        try (var children = Files.list(userDir)) {
            children.forEach(p -> assertTrue(p.toAbsolutePath().normalize().startsWith(userDir.toAbsolutePath().normalize()),
                    "path escaped: " + p));
        } catch (Exception e) {
            throw new AssertionError(e);
        }
        assertNotEquals(0, store.list("../../etc").size());
        assertTrue(store.load("../../etc", "view-1").isPresent());
    }
}
