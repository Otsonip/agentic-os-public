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
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Progressive disclosure, measured: the catalog may hold every tool, but the prompt carries a handful
 * until the model asks, and a grant can never exceed what the configuration already allows.
 */
class ToolSearchTest {

    private Tools tools(Path dir, boolean progressive) throws Exception {
        Tools tools = new Tools(new ObjectMapper(), ComponentRegistry.standard(),
                new UiValidator(ComponentRegistry.standard()), new SimulationEngine(),
                Map.<String, ProcessGraph>of(), new WorkspaceFs(dir), new Coordinator());
        tools.progressiveTools = progressive;
        return tools;
    }

    private static String call(Tools tools, AgentSession session, String name, String json) {
        return tools.execute(session, new Llm.ToolCall("c-1", name, json));
    }

    @Test
    void progressiveModeKeepsTheListSmallWhileTheCatalogIsFull(@TempDir Path dir) throws Exception {
        Tools tools = tools(dir, true);
        AgentSession session = new AgentSession("s");

        int full = tools.specs().size();
        int offered = tools.specsFor(session).size();

        assertTrue(full > 25, "the catalog is the full set: " + full);
        assertTrue(offered <= 8, "the prompt carries the handles, not the catalog: " + offered);
        assertTrue(tools.specsFor(session).stream().map(Llm.ToolSpec::name).toList()
                .contains("search.tools"), "the way to find the rest is always offered");
    }

    @Test
    void aSearchGrantsTheToolAndItIsThenOffered(@TempDir Path dir) throws Exception {
        Tools tools = tools(dir, true);
        AgentSession session = new AgentSession("s");
        assertFalse(names(tools.specsFor(session)).contains("simulate"));

        String answer = call(tools, session, "search.tools",
                "{\"query\":\"run the monte carlo simulation and give me numbers\"}");

        assertTrue(answer.contains("simulate.run"), answer);
        assertTrue(session.grantedTools().contains("simulate.run"));
        assertTrue(names(tools.specsFor(session)).contains("simulate.run"),
                "a grant widens the next turn's list");
    }

    @Test
    void aGrantCannotReachAToolTheConfigurationWithholds(@TempDir Path dir) throws Exception {
        Tools tools = tools(dir, true);   // no sandbox wired
        AgentSession session = new AgentSession("s");

        String answer = call(tools, session, "search.tools",
                "{\"query\":\"run a shell command in the docker sandbox\"}");

        assertFalse(session.grantedTools().contains("sandbox.exec"),
                "no sandbox means no sandbox tool, searched or not: " + answer);
    }

    @Test
    void withoutProgressiveModeNothingChanges(@TempDir Path dir) throws Exception {
        Tools tools = tools(dir, false);
        AgentSession session = new AgentSession("s");
        assertEquals(tools.specs().size(), tools.specsFor(session).size());
    }

    @Test
    void anEmptySearchSaysSoInsteadOfListingEverything(@TempDir Path dir) throws Exception {
        Tools tools = tools(dir, true);
        String answer = call(tools, new AgentSession("s"), "search.tools", "{\"query\":\"  \"}");
        assertTrue(answer.contains("\"ok\":false"), answer);
        assertTrue(answer.contains("query"), answer);
    }

    private static List<String> names(List<Llm.ToolSpec> specs) {
        return specs.stream().map(Llm.ToolSpec::name).toList();
    }
}
