package fi.otsonip.agentic.app.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import fi.otsonip.agentic.app.llm.Llm;
import fi.otsonip.agentic.app.render.UiRenderer;
import fi.otsonip.agentic.core.graph.ProcessGraph;
import fi.otsonip.agentic.core.registry.ComponentRegistry;
import fi.otsonip.agentic.core.registry.UiValidator;
import fi.otsonip.agentic.core.sandbox.WorkspaceFs;
import fi.otsonip.agentic.core.sim.SimulationEngine;
import fi.otsonip.agentic.app.coord.Coordinator;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The offer is the boundary. A model may only call what it was given this turn — and on a talk turn
 * it was given nothing, so "I cannot draw this turn" is enforced rather than requested.
 *
 * <p>This is the defect a screenshot found: with a stub that ignored the list, "what is this?"
 * produced a custody-graph surface because the loop executed a tool nobody had offered.
 */
class ToolOfferBoundaryTest {

    /** A client that answers every turn with the same tool call, then gives a text answer. */
    private static final class Scripted implements Llm.Client {
        private final String tool;
        private final String args;
        private final AtomicInteger turns = new AtomicInteger();
        private final AtomicInteger offeredCounts = new AtomicInteger();

        Scripted(String tool, String args) {
            this.tool = tool;
            this.args = args;
        }

        @Override
        public Llm.Turn chat(List<Llm.Message> messages, List<Llm.ToolSpec> tools) {
            offeredCounts.set(tools.size());
            if (turns.incrementAndGet() == 1) {
                return new Llm.Turn(null, List.of(new Llm.ToolCall("c1", tool, args)));
            }
            return Llm.Turn.text("I did not draw anything this turn. Do you want me to build the view?");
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
                new WorkspaceFs(Files.createTempDirectory("agentic-offer-test")), new Coordinator());
        return new AgentService(client, tools, engine, new UiRenderer(), registry, 6);
    }

    @Test
    void aToolCallOnATalkTurnIsRefusedAndNothingIsBuilt() throws Exception {
        var client = new Scripted("graph.load", "{\"name\":\"huoltajuus\"}");
        AgentService service = service(client);

        String answer = service.chat("talk-1", "what is this?");

        assertEquals(2, client.offeredCounts.get(),
                "a talk turn offers the two read-only self tools and nothing that builds");
        var traces = service.session("talk-1").traces();
        assertEquals(1, traces.size(), "the call still gets a result, so the transcript is consistent");
        assertFalse(traces.get(0).ok(), "and that result is a refusal: " + traces.get(0));
        assertTrue(traces.get(0).result().contains("no tools are offered"), traces.get(0).result());
        assertTrue(service.surfaceHtml("talk-1").contains("empty"),
                "no surface was drawn: " + service.surfaceHtml("talk-1"));
        assertTrue(answer.contains("I did not draw"), answer);
    }

    @Test
    void anUnofferedToolInABuildTurnIsRefusedAndListsWhatIsAllowed() throws Exception {
        var client = new Scripted("graph.delete", "{}");
        AgentService service = service(client);

        service.chat("build-1", "build the view of the custody case");

        var traces = service.session("build-1").traces();
        assertEquals(1, traces.size());
        assertFalse(traces.get(0).ok(), "an invented tool is not executed: " + traces.get(0));
        assertTrue(traces.get(0).result().contains("tool not offered: graph.delete"), traces.get(0).result());
        assertTrue(traces.get(0).result().contains("graph.load"),
                "and the correction says what is allowed: " + traces.get(0).result());
        assertTrue(client.offeredCounts.get() > 0, "a build turn does offer the real tool list");
    }
}
