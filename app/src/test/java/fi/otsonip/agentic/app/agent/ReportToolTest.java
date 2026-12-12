package fi.otsonip.agentic.app.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import fi.otsonip.agentic.app.coord.Coordinator;
import fi.otsonip.agentic.app.llm.Llm;
import fi.otsonip.agentic.app.report.Report;
import fi.otsonip.agentic.app.report.ReportStore;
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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The agent's half of reporting: when it cannot finish, it must be able to leave evidence behind.
 *
 * <p>The evidence is collected by the tool, not written by the model: a stuck model describing its own
 * failure would describe it wrongly, and the next person would start from a wrong story.
 */
class ReportToolTest {

    private final ObjectMapper mapper = new ObjectMapper();

    private Tools tools(ReportStore store) throws Exception {
        ComponentRegistry registry = ComponentRegistry.standard();
        SimulationEngine engine = new SimulationEngine();
        ProcessGraph graph;
        try (InputStream in = getClass().getResourceAsStream("/demo/huoltajuus.json")) {
            graph = mapper.readValue(in, ProcessGraph.class);
        }
        Tools tools = new Tools(mapper, registry, new UiValidator(registry), engine,
                Map.of("huoltajuus", graph),
                new WorkspaceFs(Files.createTempDirectory("agentic-report-tool")), new Coordinator());
        return store == null ? tools : tools.reportStore(store);
    }

    @Test
    void theToolIsOnlyOfferedWhenReportingIsWired() throws Exception {
        assertFalse(tools(null).specs().stream().anyMatch(s -> s.name().equals("report.file")),
                "no store means no tool: half a reporting feature is worse than none");
        assertTrue(tools(new ReportStore(Files.createTempDirectory("reports")))
                        .specs().stream().anyMatch(s -> s.name().equals("report.file")),
                "with a store the agent can report");
    }

    @Test
    void anAgentReportCarriesTheTraceAndTheRun() throws Exception {
        ReportStore store = new ReportStore(Files.createTempDirectory("reports"));
        Tools tools = tools(store);
        AgentSession session = new AgentSession("agent-session-1", "juho");
        session.say("user", "build the view of the custody case");

        // The loop records the trace, not the tool, so a test that calls tools directly has to add
        // the entry the loop would have added — that is the real ordering being reproduced.
        tools.execute(session, new Llm.ToolCall("c1", "graph.load", "{\"name\":\"huoltajuus\"}"));
        session.trace(new AgentSession.ToolTrace("graph.load", "{\"name\":\"huoltajuus\"}",
                "{\"ok\":true}", true, 1.2));

        String result = tools.execute(session, new Llm.ToolCall("c2", "report.file",
                "{\"kind\":\"bug\",\"title\":\"The tool rejects an argument\","
                        + "\"body\":\"I got stuck on graph.load.\",\"area\":\"chat\"}"));

        assertTrue(result.contains("\"ok\":true"), result);
        Report stored = store.list().get(0);
        assertEquals("agent", stored.source());
        assertEquals("bug", stored.kind());
        assertEquals("The tool rejects an argument", stored.title());
        assertEquals("agent-session-1", stored.run().sessionId());
        assertEquals("huoltajuus", stored.run().graphId());
        assertEquals("build the view of the custody case", stored.run().lastUserMessage());
        assertEquals(1, stored.trace().size(), "the calls that led here: " + stored.trace());
        assertEquals("graph.load", stored.trace().get(0).name());
        assertTrue(stored.trace().get(0).ok());
    }

    @Test
    void aReportWithoutAKindOrTitleIsRefusedWithReasons() throws Exception {
        ReportStore store = new ReportStore(Files.createTempDirectory("reports"));
        Tools tools = tools(store);
        AgentSession session = new AgentSession("s", "juho");

        String result = tools.execute(session, new Llm.ToolCall("c1", "report.file",
                "{\"kind\":\"moan\",\"title\":\"\"}"));

        assertTrue(result.contains("\"ok\":false"), result);
        assertTrue(result.contains("kind"), result);
        assertTrue(result.contains("title"), result);
        assertTrue(store.list().isEmpty(), "and nothing half-written was stored");
    }

    @Test
    void aTalkTurnMayAlsoFileAReport() throws Exception {
        Tools tools = tools(new ReportStore(Files.createTempDirectory("reports")));

        List<String> offered = tools.selfSpecs().stream().map(Llm.ToolSpec::name).toList();

        assertTrue(offered.contains("report.file"),
                "a bug found while chatting is still a bug: " + offered);
        assertTrue(offered.contains("self.describe"));
        assertFalse(offered.contains("graph.load"), "but a talk turn still cannot build");
    }
}
