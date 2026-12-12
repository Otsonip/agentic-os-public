package fi.otsonip.agentic.app.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import fi.otsonip.agentic.app.coord.Coordinator;
import fi.otsonip.agentic.app.governance.Governance;
import fi.otsonip.agentic.app.llm.Llm;
import fi.otsonip.agentic.app.state.SceneFiles;
import fi.otsonip.agentic.app.state.VersionStore;
import fi.otsonip.agentic.app.state.ViewVersions;
import fi.otsonip.agentic.app.web.SceneController;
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
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A scene is stored as data and served as data. These tests walk the whole path — emit, file,
 * endpoint — because a store nobody serves and an endpoint nobody fills are both the same failure.
 */
class SceneEmitToolTest {

    private String previousDataDir;
    private Path dir;
    private Tools tools;

    @BeforeEach
    void setUp() throws Exception {
        dir = Files.createTempDirectory("scene-emit");
        previousDataDir = System.getProperty("agentic.data-dir");
        System.setProperty("agentic.data-dir", dir.toString());
        var versions = new ViewVersions(new VersionStore(dir.toString()));
        var registry = ComponentRegistry.standard();
        tools = new Tools(new ObjectMapper(), registry, new UiValidator(registry),
                new SimulationEngine(), Map.of(), new WorkspaceFs(dir), new Coordinator(),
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

    private static String scene(String id, String geometry) {
        return """
                {"scene":{"id":"%s","title":"Halli","unit":"m","camera":{"yaw":30,"pitch":20,"zoom":1},
                 "nodes":[
                   {"id":"a","geometry":{"type":"Box","w":2,"h":3,"d":2},"position":{"x":0,"y":0,"z":0},
                    "material":{"color":"#ffd166","opacity":1,"emissive":false},"label":"Leikkaus"},
                   {"id":"b","geometry":%s,"position":{"x":4,"y":0,"z":0}}
                 ]}}
                """.formatted(id, geometry);
    }

    @Test
    void theEmittedSceneIsOnDiskAndOnTheEndpoint() throws Exception {
        String out = tools.execute(new AgentSession("s1", "u1"),
                new Llm.ToolCall("c1", "scene.emit", scene("halli-1", "{\"type\":\"Sphere\",\"r\":1}")));

        assertTrue(out.contains("\"sceneId\":\"halli-1\""), out);
        assertTrue(out.contains("\"nodes\":2"), out);
        assertTrue(Files.isRegularFile(dir.resolve("scenes").resolve("halli-1.json")),
                "the scene is a file, so it survives a restart");

        Scene.Model stored = SceneFiles.load(dir.resolve("scenes"), "halli-1").orElseThrow();
        assertEquals(2, stored.nodes().size());

        var response = new SceneController().get("halli-1");
        assertEquals(200, response.getStatusCode().value());
        assertTrue(response.getBody().contains("\"id\" : \"halli-1\""), response.getBody());

        var missing = new SceneController().get("ei-ole");
        assertEquals(404, missing.getStatusCode().value());
        var traversal = new SceneController().get("../../etc/passwd");
        assertEquals(400, traversal.getStatusCode().value(), "a scene id is not a path");
    }

    @Test
    void ashapeNobodyCanDrawIsRefusedBeforeItIsStored() {
        String out = tools.execute(new AgentSession("s1", "u1"),
                new Llm.ToolCall("c1", "scene.emit", scene("halli-2", "{\"type\":\"Torus\",\"r\":1}")));

        assertTrue(out.contains("unknown geometry"), out);
        assertTrue(!Files.exists(dir.resolve("scenes").resolve("halli-2.json")),
                "a refused scene leaves nothing behind");
    }

    @Test
    void anIdThatIsAPathIsRefused() {
        String out = tools.execute(new AgentSession("s1", "u1"),
                new Llm.ToolCall("c1", "scene.emit", scene("../halli-3", "{\"type\":\"Box\",\"w\":1,\"h\":1,\"d\":1}")));

        assertTrue(out.contains("slug"), out);
    }
}
