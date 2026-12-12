package fi.otsonip.agentic.app.state;

import com.fasterxml.jackson.databind.ObjectMapper;
import fi.otsonip.agentic.app.agent.AgentService;
import fi.otsonip.agentic.app.coord.Coordinator;
import fi.otsonip.agentic.app.i18n.Messages;
import fi.otsonip.agentic.app.llm.Llm;
import fi.otsonip.agentic.app.render.UiRenderer;
import fi.otsonip.agentic.core.protocol.UiProtocol.Component;
import fi.otsonip.agentic.core.protocol.UiProtocol.Surface;
import fi.otsonip.agentic.core.registry.ComponentRegistry;
import fi.otsonip.agentic.core.registry.UiValidator;
import fi.otsonip.agentic.core.sandbox.WorkspaceFs;
import fi.otsonip.agentic.core.sim.SimulationEngine;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;

class PaletteServiceTest {

    @TempDir
    Path dir;

    private AgentService agent() throws Exception {
        Llm.Client client = new Llm.Client() {
            @Override
            public Llm.Turn chat(List<Llm.Message> messages, List<Llm.ToolSpec> tools) {
                return Llm.Turn.text("x");
            }

            @Override
            public String provider() {
                return "test";
            }
        };
        ComponentRegistry registry = ComponentRegistry.standard();
        SimulationEngine engine = new SimulationEngine();
        var tools = new fi.otsonip.agentic.app.agent.Tools(new ObjectMapper(), registry,
                new UiValidator(registry), engine, Map.of(),
                new WorkspaceFs(Files.createTempDirectory("palette-ws")), new Coordinator());
        return new AgentService(client, tools, engine, new UiRenderer(), registry, 3);
    }

    @Test
    void indexHasCommandsAndThisUsersViews() throws Exception {
        ViewStateStore store = new ViewStateStore(dir.toString());
        store.save("alice", "huoltajuus", "Huoltajuusriita", "m",
                new Surface("1.0", "huoltajuus", "r",
                        Map.of("r", new Component("r", "Text", Map.of("value", "x"), List.of()))));

        PaletteService palette = new PaletteService(store, agent(), Messages.defaults());
        var items = palette.items("alice");

        assertTrue(items.stream().anyMatch(i -> i.label().equals("Chat")), "navigation commands are always there");
        assertTrue(items.stream().anyMatch(i -> i.kind().equals("view") && i.url().equals("/view/huoltajuus")),
                "a saved view is reachable by id: " + items);
        assertTrue(items.stream().noneMatch(i -> i.url() == null || i.label() == null));
    }

    @Test
    void anotherUserDoesNotSeeSavedViews() throws Exception {
        ViewStateStore store = new ViewStateStore(dir.toString());
        store.save("alice", "v1", "Alice's view", "m",
                new Surface("1.0", "v1", "r",
                        Map.of("r", new Component("r", "Text", Map.of("value", "x"), List.of()))));

        var items = new PaletteService(store, agent(), Messages.defaults()).items("bob");

        // The point is that another user's saved views are absent, not that the command list has a
        // particular size — a new command should not make this test look like a leak.
        assertTrue(items.stream().noneMatch(i -> i.kind().equals("view")),
                "another user's views must not appear: " + items);
        assertTrue(items.stream().allMatch(i -> i.kind().equals("command")),
                "and nothing else of theirs remains: " + items);
        assertTrue(items.stream().anyMatch(i -> i.url().equals("/workspace3d")),
                "the static commands are still there: " + items);
    }
}
