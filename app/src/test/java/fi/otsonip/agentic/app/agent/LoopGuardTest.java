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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Weak free models replay a call that already succeeded ("load the graph" fourteen times). The loop
 * must stop executing the repeat and tell the model what to do next, without breaking the contract
 * that every tool call gets exactly one result.
 */
class LoopGuardTest {

    private static final class Repeater implements Llm.Client {
        private final String tool;
        private final String args;
        private final int times;
        private int calls;

        Repeater(String tool, String args, int times) {
            this.tool = tool;
            this.args = args;
            this.times = times;
        }

        @Override
        public Llm.Turn chat(List<Llm.Message> messages, List<Llm.ToolSpec> tools) {
            calls++;
            if (calls > times) {
                return Llm.Turn.text("valmis");
            }
            return new Llm.Turn(null, List.of(new Llm.ToolCall("c" + calls, tool, args)));
        }

        @Override
        public String provider() {
            return "repeater";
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
                new WorkspaceFs(Files.createTempDirectory("agentic-loop-test")), new Coordinator());
        return new AgentService(client, tools, engine, new UiRenderer(), registry, 10);
    }

    @Test
    void repeatedIdenticalCallIsAnsweredWithACorrection() throws Exception {
        AgentService service = service(new Repeater("graph.load", "{\"name\":\"huoltajuus\"}", 5));

        service.chat("loop-1", "lataa graafi");

        List<AgentSession.ToolTrace> traces = service.session("loop-1").traces();
        assertEquals(5, traces.size(), "every tool call still gets a result");

        long executed = traces.stream().filter(AgentSession.ToolTrace::ok).count();
        long corrected = traces.stream().filter(t -> t.result().contains("you repeated the same call")).count();

        assertEquals(2, executed, "the first two identical calls run for real");
        assertEquals(3, corrected, "the rest are answered with a correction instead of executing");
        assertTrue(traces.get(2).result().contains("simulate.run"),
                "the correction names the next step");
    }

    @Test
    void secondSuccessfulRenderInTheSameTurnIsCorrected() throws Exception {
        String surfaceA = "{\"schemaVersion\":\"1.0\",\"surfaceId\":\"a\",\"root\":\"r\",\"components\":"
                + "{\"r\":{\"id\":\"r\",\"type\":\"Text\",\"props\":{\"value\":\"first\"}}}}";
        String surfaceB = "{\"schemaVersion\":\"1.0\",\"surfaceId\":\"b\",\"root\":\"r\",\"components\":"
                + "{\"r\":{\"id\":\"r\",\"type\":\"Text\",\"props\":{\"value\":\"toinen\"}}}}";
        List<Llm.Turn> script = List.of(
                new Llm.Turn(null, List.of(new Llm.ToolCall("1", "ui.render", "{\"surface\":" + surfaceA + "}"))),
                new Llm.Turn(null, List.of(new Llm.ToolCall("2", "ui.render", "{\"surface\":" + surfaceB + "}"))),
                Llm.Turn.text("valmis"));
        Llm.Client client = new Llm.Client() {
            private int i;

            @Override
            public Llm.Turn chat(List<Llm.Message> messages, List<Llm.ToolSpec> tools) {
                return script.get(Math.min(i++, script.size() - 1));
            }

            @Override
            public String provider() {
                return "scripted";
            }
        };
        AgentService service = service(client);

        service.chat("loop-3", "build the view");

        List<AgentSession.ToolTrace> traces = service.session("loop-3").traces();
        assertTrue(traces.get(0).ok(), "the first render is executed");
        assertTrue(traces.get(1).result().contains("you repeated the same call"),
                "a second render after a successful one is answered with a correction");
    }

    @Test
    void differentArgumentsAreNotTreatedAsRepeats() throws Exception {
        List<Llm.Turn> script = new ArrayList<>(List.of(
                new Llm.Turn(null, List.of(new Llm.ToolCall("a", "graph.load", "{\"name\":\"huoltajuus\"}"))),
                new Llm.Turn(null, List.of(new Llm.ToolCall("b", "graph.load", "{\"name\":\"toinen\"}"))),
                Llm.Turn.text("valmis")));
        Llm.Client client = new Llm.Client() {
            private int i;

            @Override
            public Llm.Turn chat(List<Llm.Message> messages, List<Llm.ToolSpec> tools) {
                return script.get(Math.min(i++, script.size() - 1));
            }

            @Override
            public String provider() {
                return "scripted";
            }
        };
        AgentService service = service(client);

        service.chat("loop-2", "lataa");

        List<AgentSession.ToolTrace> traces = service.session("loop-2").traces();
        assertEquals(2, traces.size());
        assertTrue(traces.stream().noneMatch(t -> t.result().contains("you repeated the same call")));
    }
}
