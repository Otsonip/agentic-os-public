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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The streaming seam: {@link AgentService#chat(String, String, AgentService.Listener)} must report
 * the turn as it happens, without changing a single guarantee of the loop.
 */
class StreamingTest {

    private static final String SURFACE = """
            {"schemaVersion":"1.0","surfaceId":"test","root":"root","components":{
              "root":{"id":"root","type":"Stack","props":{},"children":["label","value"]},
              "label":{"id":"label","type":"Text","props":{"value":"P50"}},
              "value":{"id":"value","type":"Text","props":{"value":"$metrics.p50"}}}}
            """;

    /** A model that does exactly what we script, so the test is about the loop, not a provider. */
    private static final class ScriptedClient implements Llm.Client {
        private final List<Llm.Turn> turns;
        private int index;

        ScriptedClient(List<Llm.Turn> turns) {
            this.turns = turns;
        }

        @Override
        public Llm.Turn chat(List<Llm.Message> messages, List<Llm.ToolSpec> tools) {
            return turns.get(Math.min(index++, turns.size() - 1));
        }

        @Override
        public String provider() {
            return "scripted";
        }
    }

    @Test
    void reportsToolAndSurfaceEventsWhileTheTurnRuns() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        ComponentRegistry registry = ComponentRegistry.standard();
        SimulationEngine engine = new SimulationEngine();
        WorkspaceFs fs = new WorkspaceFs(Files.createTempDirectory("agentic-stream-test"));

        ProcessGraph graph;
        try (InputStream in = getClass().getResourceAsStream("/demo/huoltajuus.json")) {
            graph = mapper.readValue(in, ProcessGraph.class);
        }
        Tools tools = new Tools(mapper, registry, new UiValidator(registry), engine,
                Map.of("huoltajuus", graph), fs, new Coordinator());

        ScriptedClient llm = new ScriptedClient(List.of(
                new Llm.Turn(null, List.of(new Llm.ToolCall("c1", "graph.load", "{\"name\":\"huoltajuus\"}"))),
                new Llm.Turn(null, List.of(new Llm.ToolCall("c2", "simulate.run", "{\"iterations\":2000,\"seed\":7}"))),
                new Llm.Turn(null, List.of(new Llm.ToolCall("c3", "ui.render", "{\"surface\":" + SURFACE + "}"))),
                Llm.Turn.text("Done: P50 is in the view.")));

        AgentService service = new AgentService(llm, tools, engine, new UiRenderer(), registry, 8);

        List<String> types = new ArrayList<>();
        List<Map<String, Object>> events = new ArrayList<>();
        String reply = service.chat("s1", "build the view", (type, data) -> {
            types.add(type);
            events.add(Map.of("type", type, "data", data));
        });

        assertEquals("Done: P50 is in the view.", reply);

        // Every model call announced, every tool reported, the surface pushed, the text last.
        assertEquals(4, types.stream().filter("turn"::equals).count(), "one turn event per model call");
        assertEquals(3, types.stream().filter("tool"::equals).count());
        assertEquals("text", types.get(types.size() - 1), "the final text closes the stream");

        assertTrue(events.stream()
                        .filter(e -> "tool".equals(e.get("type")))
                        .allMatch(e -> Boolean.TRUE.equals(((Map<?, ?>) e.get("data")).get("ok"))),
                "scripted tools all succeed");

        Map<?, ?> surfaceEvent = events.stream()
                .filter(e -> "surface".equals(e.get("type")))
                .reduce((a, b) -> b)
                .map(e -> (Map<?, ?>) e.get("data"))
                .orElseThrow(() -> new AssertionError("no surface event was emitted"));

        String html = String.valueOf(surfaceEvent.get("html"));
        assertFalse(html.isBlank(), "streamed surface html is not empty");
        assertTrue(html.contains("P50"), "surface rendered the bound value");
        assertFalse(html.contains("$metrics.p50"), "bindings are resolved before the browser sees them");
        assertEquals(service.surfaceHtml("s1"), html, "streamed html equals the final server render");
    }
}
