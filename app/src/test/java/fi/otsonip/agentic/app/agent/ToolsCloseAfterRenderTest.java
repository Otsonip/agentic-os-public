package fi.otsonip.agentic.app.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import fi.otsonip.agentic.app.coord.Coordinator;
import fi.otsonip.agentic.app.llm.Llm;
import fi.otsonip.agentic.app.render.UiRenderer;
import fi.otsonip.agentic.core.graph.ProcessGraph;
import fi.otsonip.agentic.core.registry.ComponentRegistry;
import fi.otsonip.agentic.core.registry.UiValidator;
import fi.otsonip.agentic.core.sandbox.WorkspaceFs;
import fi.otsonip.agentic.core.sim.SimulationEngine;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * After the view is on screen, the only useful next move is a sentence.
 *
 * <p>A real model re-rendered the surface fourteen times and the turn ended with "Stopped: the
 * tool-turn limit (14) was reached" — the guard refused each repeated render, the model retried with
 * a slightly different argument, and the answer never came. Refusing is not enough; the offer has to
 * close so the model has nothing to call and has to write.
 */
class ToolsCloseAfterRenderTest {

    /**
     * Walks the honest workflow once (load → simulate → template), then keeps trying to render
     * again until the turn offers it nothing at all.
     */
    private static final class Renderer implements Llm.Client {
        private final AtomicInteger turns = new AtomicInteger();
        private final List<Integer> offeredPerTurn = new ArrayList<>();

        @Override
        public Llm.Turn chat(List<Llm.Message> messages, List<Llm.ToolSpec> tools) {
            offeredPerTurn.add(tools.size());
            int n = turns.incrementAndGet();
            if (tools.isEmpty()) {
                return Llm.Turn.text("Done. The view is on screen.");
            }
            return switch (n) {
                case 1 -> call(n, "graph.load", "{\"name\":\"huoltajuus\"}");
                case 2 -> call(n, "simulate.run", "{\"seed\":42,\"iterations\":20}");
                default -> call(n, "ui.template", "{\"name\":\"scenario\"}");
            };
        }

        private Llm.Turn call(int n, String tool, String args) {
            return new Llm.Turn(null, List.of(new Llm.ToolCall("c" + n, tool, args)));
        }

        @Override
        public String provider() {
            return "scripted";
        }
    }

    private AgentService service(Llm.Client client) throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        ComponentRegistry registry = ComponentRegistry.standard();
        SimulationEngine engine = new SimulationEngine();
        ProcessGraph graph;
        try (InputStream in = getClass().getResourceAsStream("/demo/huoltajuus.json")) {
            graph = mapper.readValue(in, ProcessGraph.class);
        }
        Tools tools = new Tools(mapper, registry, new UiValidator(registry), engine,
                Map.of("huoltajuus", graph),
                new WorkspaceFs(Files.createTempDirectory("agentic-close-test")), new Coordinator());
        return new AgentService(client, tools, engine, new UiRenderer(), registry, 10);
    }

    @Test
    void aModelThatKeepsRenderingStillGetsToAnswer() throws Exception {
        var client = new Renderer();
        AgentService service = service(client);

        String answer = service.chat("close-1", "build the view of the custody case");

        assertFalse(answer.contains("tool-turn limit"), "the turn does not die on the budget: " + answer);
        assertTrue(answer.contains("Done"), answer);
        assertTrue(client.offeredPerTurn.contains(0),
                "after the render, one turn offers no tools: " + client.offeredPerTurn);
        assertTrue(service.session("close-1").traces().size() <= 5,
                "and the loop stops trying far short of the turn limit: "
                        + service.session("close-1").traces().size());
    }

    @Test
    void theRepeatIsNeverEvenPossibleBecauseNothingIsOffered() throws Exception {
        var client = new Renderer();
        AgentService service = service(client);

        service.chat("close-2", "build the view of the custody case");

        var traces = service.session("close-2").traces();
        long executed = traces.stream().filter(t -> "ui.template".equals(t.name()) && t.ok()).count();
        assertEquals(1, executed, "exactly one template call did the work: " + traces);
        assertEquals(3, traces.size(),
                "the turn ends after the render instead of spending turns refusing repeats: " + traces);
        assertEquals(0, client.offeredPerTurn.get(client.offeredPerTurn.size() - 1),
                "and the last request offered nothing to call: " + client.offeredPerTurn);
    }
}
