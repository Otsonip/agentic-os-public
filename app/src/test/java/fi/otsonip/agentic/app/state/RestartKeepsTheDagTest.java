package fi.otsonip.agentic.app.state;

import com.fasterxml.jackson.databind.ObjectMapper;
import fi.otsonip.agentic.core.graph.ProcessGraph;
import fi.otsonip.agentic.core.protocol.UiProtocol.Component;
import fi.otsonip.agentic.core.protocol.UiProtocol.Surface;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * L-02: a restart in the middle of work changes nothing. The DAG, the active version and the
 * revision are read back exactly as they were written, because the stores replace their files
 * atomically instead of editing them.
 *
 * <p>"Restart" here is literal: a second store instance on the same directory, with nothing in
 * memory carried over. That is what the server does when it boots.
 */
class RestartKeepsTheDagTest {

    @TempDir
    Path dir;

    private static ProcessGraph graph() throws Exception {
        try (InputStream in = RestartKeepsTheDagTest.class.getResourceAsStream("/demo/huoltajuus.json")) {
            return new ObjectMapper().readValue(in, ProcessGraph.class);
        }
    }

    private static Surface surface(String text) {
        return new Surface("1.0", "view-restart", "root",
                Map.of("root", new Component("root", "Text", Map.of("value", text), List.of())));
    }

    private static void assertNoTemporaryFiles(Path root) throws Exception {
        try (Stream<Path> files = Files.walk(root)) {
            List<Path> leftovers = files.filter(p -> p.getFileName().toString().endsWith(".tmp")).toList();
            assertTrue(leftovers.isEmpty(), "a crash between write and move must not leave a temp file: " + leftovers);
        }
    }

    @Test
    void theGraphComesBackIdentical() throws Exception {
        ProcessGraph graph = graph();
        new ViewStateStore(dir.toString()).save("juho", "view-restart", "Restart", "testi", surface("x"), graph);

        ViewStateStore afterRestart = new ViewStateStore(dir.toString());

        assertEquals(graph, afterRestart.graph("juho", "view-restart").orElseThrow(),
                "the DAG is the same graph — nodes, edges, parameters and meta");
        assertEquals(graph.nodes().size(), afterRestart.graph("juho", "view-restart").orElseThrow().nodes().size(),
                "and not merely the same number of nodes");
        assertNoTemporaryFiles(dir);
    }

    @Test
    void theActiveVersionRevisionAndStateComeBack() throws Exception {
        ViewVersions before = new ViewVersions(new VersionStore(dir.toString()));
        before.record("juho", "view-restart", surface("one"), "first render", null);
        before.record("juho", "view-restart", surface("two"), "second render", null);
        // State is applied last on purpose: a version change keeps only the fields the new surface
        // still has, so a key set before the second render would be dropped by that rule, not by the
        // restart this test is about.
        before.applyState("juho", "view-restart", "set", Map.of("team_n1", 3));

        ViewVersions afterRestart = new ViewVersions(new VersionStore(dir.toString()));
        var window = afterRestart.window("juho", "view-restart").orElseThrow();

        assertEquals(2, window.activeVersion(), "you come back to the version you were on");
        assertEquals(2, window.headVersion());
        assertEquals(2, window.versions().size(), "a restart is not an edit");
        assertEquals(3, window.state().get("team_n1"), "the interaction state is on disk, not in memory");
        assertNoTemporaryFiles(dir);
    }
}
