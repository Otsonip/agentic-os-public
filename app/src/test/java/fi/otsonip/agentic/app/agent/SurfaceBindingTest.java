package fi.otsonip.agentic.app.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import fi.otsonip.agentic.app.coord.Coordinator;
import fi.otsonip.agentic.app.llm.Llm;
import fi.otsonip.agentic.core.graph.ProcessGraph;
import fi.otsonip.agentic.core.registry.ComponentRegistry;
import fi.otsonip.agentic.core.registry.UiValidator;
import fi.otsonip.agentic.core.sandbox.WorkspaceFs;
import fi.otsonip.agentic.core.sim.SimulationEngine;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.file.Files;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Bindings must be validated as what they become, not as the literal {@code "$…"} string: a
 * histogram is an array prop, and the model can only reach it through a binding.
 */
class SurfaceBindingTest {

    private Tools tools() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        ComponentRegistry registry = ComponentRegistry.standard();
        ProcessGraph graph;
        try (InputStream in = getClass().getResourceAsStream("/demo/huoltajuus.json")) {
            graph = mapper.readValue(in, ProcessGraph.class);
        }
        return new Tools(mapper, registry, new UiValidator(registry), new SimulationEngine(),
                Map.of("huoltajuus", graph),
                new WorkspaceFs(Files.createTempDirectory("agentic-binding-test")), new Coordinator());
    }

    @Test
    void arrayBindingsPassValidationAndStayRawInTheSession() throws Exception {
        Tools tools = tools();
        AgentSession session = new AgentSession("bind-1");

        String loaded = tools.execute(session, new Llm.ToolCall("1", "graph.load", "{\"name\":\"huoltajuus\"}"));
        assertTrue(loaded.contains("\"ok\":true"), loaded);

        String simulated = tools.execute(session,
                new Llm.ToolCall("2", "simulate.run", "{\"iterations\":2000,\"seed\":7}"));
        assertTrue(simulated.contains("\"ok\":true"), simulated);

        String surface = """
                {"schemaVersion":"1.0","surfaceId":"hist","root":"root","components":{
                  "root":{"id":"root","type":"Histogram","props":{
                    "bins":"$histogramBins","counts":"$histogramCounts","p50":"$metrics.p50"}}}}
                """;
        String rendered = tools.execute(session,
                new Llm.ToolCall("3", "ui.render", "{\"surface\":" + surface + "}"));

        assertTrue(rendered.contains("\"ok\":true"), "array bindings must validate once resolved: " + rendered);
        assertEquals("$histogramBins", session.surface().components().get("root").props().get("bins"),
                "the stored surface keeps the binding so what-if stays live");
    }
}
