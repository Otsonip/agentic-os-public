package fi.otsonip.agentic.app.state;

import fi.otsonip.agentic.core.protocol.UiProtocol.Component;
import fi.otsonip.agentic.core.protocol.UiProtocol.Surface;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ViewStateStoreTest {

    @TempDir
    Path dir;

    private Surface surface(String id, String text) {
        Component c = new Component("r", "Text", Map.of("value", text), List.of());
        return new Surface("1.0", id, "r", Map.of("r", c));
    }

    @Test
    void aSavedViewKeepsTheGraphItWasDrawnFrom() {
        ViewStateStore store = new ViewStateStore(dir.toString());
        var graph = new fi.otsonip.agentic.core.graph.ProcessGraph("hana", "Hana", List.of(), Map.of());
        store.save("alice", "v", "The view", "m", surface("v", "1"), graph);

        assertTrue(store.graph("alice", "v").isPresent(), "the graph travels with the view");
        assertEquals("hana", store.graph("alice", "v").orElseThrow().id());
    }

    @Test
    void aSaveReportsTheBytesItWroteAndAnEmptySurfaceReportsNone() throws Exception {
        ViewStateStore store = new ViewStateStore(dir.toString());

        long bytes = store.save("alice", "v1", "The view", "m", surface("v1", "1"));
        assertEquals(Files.size(dir.resolve("sessions/alice/v1.json")), bytes);
        assertTrue(bytes > 0, "a written file has a size the ledger can count");

        assertEquals(0L, store.save("alice", "empty", "Empty", "m", new Surface("1.0", "empty", null, Map.of())),
                "nothing to write is zero, not a guess");
    }

    @Test
    void anOldViewWithoutAGraphStillOpens() {
        ViewStateStore store = new ViewStateStore(dir.toString());
        store.save("alice", "old", "Vanha", "m", surface("old", "1"));

        assertTrue(store.surface("alice", "old").isPresent());
        assertTrue(store.graph("alice", "old").isEmpty());
    }

    @Test
    void savesAndRestoresASurface() {
        ViewStateStore store = new ViewStateStore(dir.toString());
        store.save("alice", "huoltajuus", "Huoltajuusriita", "auto·free·m1", surface("huoltajuus", "moi"));

        Surface restored = store.surface("alice", "huoltajuus").orElseThrow();

        assertEquals("huoltajuus", restored.surfaceId());
        assertEquals("moi", restored.components().get("r").props().get("value"));
    }

    @Test
    void listsNewestFirstAndKeepsUsersApart() throws Exception {
        ViewStateStore store = new ViewStateStore(dir.toString());
        store.save("alice", "a", "The first", "m", surface("a", "1"));
        Thread.sleep(15);
        store.save("alice", "b", "Toinen", "m", surface("b", "2"));
        store.save("bob", "c", "Bobin", "m", surface("c", "3"));

        List<ViewStateStore.SavedView> alice = store.list("alice");
        assertEquals(2, alice.size());
        assertEquals("b", alice.get(0).id(), "newest first");
        assertEquals("Toinen", alice.get(0).title());

        assertTrue(store.surface("bob", "a").isEmpty(), "one user's view is not another's");
        assertEquals(1, store.list("bob").size());
    }

    @Test
    void idsAreSanitisedIntoFileNames() throws Exception {
        ViewStateStore store = new ViewStateStore(dir.toString());
        store.save("alice", "../../etc/passwd", "t", "m", surface("x", "y"));

        try (var files = Files.walk(dir)) {
            assertTrue(files.filter(Files::isRegularFile)
                            .allMatch(p -> p.getFileName().toString().matches("[A-Za-z0-9._-]+\\.json")),
                    "view ids must never escape the data directory");
        }
    }

    @Test
    void corruptSnapshotIsIgnoredInsteadOfBreakingNavigation() throws Exception {
        Path userDir = dir.resolve("sessions").resolve("alice");
        Files.createDirectories(userDir);
        Files.writeString(userDir.resolve("broken.json"), "{ not json");

        ViewStateStore store = new ViewStateStore(dir.toString());

        assertTrue(store.surface("alice", "broken").isEmpty());
        assertEquals(0, store.list("alice").size());
    }

    @Test
    void emptySurfaceIsNotSaved() {
        ViewStateStore store = new ViewStateStore(dir.toString());
        store.save("alice", "empty", "empty", "m", Surface.empty("empty"));

        assertTrue(store.surface("alice", "empty").isEmpty(), "nothing to restore from an empty surface");
    }
}
