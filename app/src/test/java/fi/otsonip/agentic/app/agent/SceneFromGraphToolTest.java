package fi.otsonip.agentic.app.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import fi.otsonip.agentic.app.coord.Coordinator;
import fi.otsonip.agentic.app.governance.Governance;
import fi.otsonip.agentic.app.llm.Llm;
import fi.otsonip.agentic.app.state.SceneFiles;
import fi.otsonip.agentic.app.state.VersionStore;
import fi.otsonip.agentic.app.state.ViewVersions;
import fi.otsonip.agentic.core.graph.ProcessGraph;
import fi.otsonip.agentic.core.registry.ComponentRegistry;
import fi.otsonip.agentic.core.registry.UiValidator;
import fi.otsonip.agentic.core.sandbox.WorkspaceFs;
import fi.otsonip.agentic.core.scene.Scene;
import fi.otsonip.agentic.core.sim.SimulationEngine;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * UC-04 acceptance, as code: the space is the process. Every node is a box, every edge is a path,
 * there are no orphans, and a more critical step literally stands higher.
 *
 * <p>The height rule is asserted as the formula, not as a ranking: a ranking would still pass if the
 * whole scene were scaled wrong, and the scene is the product.
 */
class SceneFromGraphToolTest {

    private String previousDataDir;
    private Path dir;
    private Tools tools;

    @BeforeEach
    void setUp() throws Exception {
        dir = Files.createTempDirectory("scene-from-graph");
        previousDataDir = System.getProperty("agentic.data-dir");
        System.setProperty("agentic.data-dir", dir.toString());
        var versions = new ViewVersions(new VersionStore(dir.toString()));
        var registry = ComponentRegistry.standard();
        var mapper = new ObjectMapper();
        ProcessGraph demo;
        try (var in = getClass().getResourceAsStream("/demo/tuotanto.json")) {
            demo = mapper.readValue(in, ProcessGraph.class);
        }
        tools = new Tools(mapper, registry, new UiValidator(registry),
                new SimulationEngine(), Map.of("tuotanto", demo), new WorkspaceFs(dir), new Coordinator(),
                new Governance(versions, null, null));
    }

    @AfterEach
    void tearDown() {
        if (previousDataDir == null) {
            System.clearProperty("agentic.data-dir");
        } else {
            System.setProperty("agentic.data-dir", previousDataDir);
        }
    }

    @Test
    void theGraphBecomesASpaceWithoutOrphansOrInvention() throws Exception {
        var session = new AgentSession("s1", "u1");
        assertTrue(tools.execute(session, new Llm.ToolCall("c1", "graph.load", "{\"name\":\"tuotanto\"}"))
                .contains("tuotanto"));
        tools.execute(session, new Llm.ToolCall("c2", "simulate.run", "{}"));

        String out = tools.execute(session, new Llm.ToolCall("c3", "scene.fromGraph", "{}"));
        assertTrue(out.contains("\"sceneId\":\"tuotanto-3d\""), out);

        Scene.Model model = SceneFiles.load(dir.resolve("scenes"), "tuotanto-3d").orElseThrow();
        Set<String> boxes = new HashSet<>();
        for (Scene.SceneNode n : model.nodes()) {
            if (n.geometry() instanceof Scene.Geometry.Box b) {
                boxes.add(n.id());
                assertEquals(34 + 70 * n.weight(), b.h(), 1e-6,
                        "height must be the criticality formula, not a lookalike: " + n.id());
            }
        }
        assertTrue(boxes.size() >= 3, "the demo graph has steps: " + boxes);
        assertNotNull(model.nodes().stream().filter(n -> "floor".equals(n.id())).findFirst().orElse(null),
                "a space needs a floor to read depth");

        int edges = 0;
        for (Scene.SceneNode n : model.nodes()) {
            if (n.geometry() instanceof Scene.Geometry.Polyline && n.id().startsWith("edge-")) {
                edges++;
                String[] parts = n.id().substring("edge-".length()).split("-", 2);
                assertTrue(boxes.contains(parts[0]), "edge starts at nothing: " + n.id());
                assertTrue(boxes.contains(parts[1]), "edge ends at nothing: " + n.id());
            }
        }
        assertTrue(edges > 0, "the process must read as a corridor, not a row of boxes");
    }

    @Test
    void withoutASimulationThereIsNoScene() {
        var session = new AgentSession("s2", "u1");
        tools.execute(session, new Llm.ToolCall("c1", "graph.load", "{\"name\":\"tuotanto\"}"));

        String out = tools.execute(session, new Llm.ToolCall("c2", "scene.fromGraph", "{}"));

        assertTrue(out.contains("simulate.run"), out);
    }
}
