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
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The repair loop: a rejected call is corrected with the rule, the accepted arguments and one
 * working example, and the budget is finite. Both halves matter — infinite retries burn money, one
 * retry is not enough for a model that is still learning the schema.
 */
class RepairBudgetTest {

    /** Calls graph.load with the wrong argument {@code failTimes} times, then gets it right. */
    private static final class Stubborn implements Llm.Client {
        private final int failTimes;
        private int calls;

        Stubborn(int failTimes) {
            this.failTimes = failTimes;
        }

        @Override
        public Llm.Turn chat(List<Llm.Message> messages, List<Llm.ToolSpec> tools) {
            calls++;
            if (calls <= failTimes) {
                return new Llm.Turn(null, List.of(new Llm.ToolCall("c" + calls, "graph.load",
                        "{\"nimi\":\"huoltajuus\"}")));
            }
            if (calls == failTimes + 1) {
                return new Llm.Turn(null, List.of(new Llm.ToolCall("ok" + calls, "graph.load",
                        "{\"name\":\"huoltajuus\"}")));
            }
            return Llm.Turn.text("Valmis.");
        }

        @Override
        public String provider() {
            return "stubborn";
        }
    }

    private AgentService service(Llm.Client client, int repairs) throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        ComponentRegistry registry = ComponentRegistry.standard();
        SimulationEngine engine = new SimulationEngine();
        ProcessGraph graph;
        try (InputStream in = getClass().getResourceAsStream("/demo/huoltajuus.json")) {
            graph = mapper.readValue(in, ProcessGraph.class);
        }
        Tools tools = new Tools(mapper, registry, new UiValidator(registry), engine,
                Map.of("huoltajuus", graph),
                new WorkspaceFs(Files.createTempDirectory("agentic-repair-test")), new Coordinator());
        return new AgentService(client, tools, engine, new UiRenderer(), registry, 20, repairs);
    }

    @Test
    void aRejectedCallIsCorrectedWithTheArgumentsAndAWorkingExample() throws Exception {
        var client = new Stubborn(1);
        AgentService service = service(client, 4);

        String answer = service.chat("repair-1", "build the view of the custody case");

        String transcript = service.session("repair-1").messages().stream()
                .map(m -> m.content() == null ? "" : m.content())
                .reduce("", (a, b) -> a + "\n" + b);
        assertTrue(transcript.contains("refused the call (attempt 1/4)"), "the attempt is numbered: " + transcript);
        assertTrue(transcript.contains("Allowed arguments: name"), "the accepted arguments are named");
        assertTrue(transcript.contains("A working example: graph.load {\"name\":\"huoltajuus\"}"),
                "and there is a call that would have worked: " + transcript);
        assertEquals("Valmis.", answer, "the model recovered and answered");  // fi session: the test pins Finnish
    }

    @Test
    void theBudgetIsFiniteAndTheFailureIsSaidOutLoud() throws Exception {
        var client = new Stubborn(50);
        AgentService service = service(client, 3);

        String answer = service.chat("repair-2", "build the view of the custody case");

        assertEquals(3, service.session("repair-2").traces().size(),
                "three attempts, then stop: " + service.session("repair-2").traces().size());
        assertTrue(answer.contains("I could not fix the tool call"), answer);
        assertTrue(answer.contains("graph.load") || answer.contains("nimi"),
                "the failure names what went wrong: " + answer);
    }

    @Test
    void aSuccessfulCallDoesNotSpendTheBudget() throws Exception {
        var client = new Stubborn(0);
        AgentService service = service(client, 1);

        String answer = service.chat("repair-3", "build the view of the custody case");

        assertEquals("Valmis.", answer);
        assertTrue(service.session("repair-3").traces().stream().allMatch(AgentSession.ToolTrace::ok),
                "the first call worked, so nothing was corrected");
    }
}
