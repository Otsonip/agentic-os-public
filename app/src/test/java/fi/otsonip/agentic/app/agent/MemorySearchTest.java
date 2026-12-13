package fi.otsonip.agentic.app.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import fi.otsonip.agentic.app.coord.Coordinator;
import fi.otsonip.agentic.app.llm.Llm;
import fi.otsonip.agentic.core.graph.ProcessGraph;
import fi.otsonip.agentic.core.memory.ThreadStore;
import fi.otsonip.agentic.core.registry.ComponentRegistry;
import fi.otsonip.agentic.core.registry.UiValidator;
import fi.otsonip.agentic.core.sandbox.WorkspaceFs;
import fi.otsonip.agentic.core.sim.SimulationEngine;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Memory is on disk; search is how the model reaches it without carrying it in the prompt. */
class MemorySearchTest {

    private Tools tools(Path dir, ThreadStore memory) throws Exception {
        return new Tools(new ObjectMapper(), ComponentRegistry.standard(),
                new UiValidator(ComponentRegistry.standard()), new SimulationEngine(),
                Map.<String, ProcessGraph>of(), new WorkspaceFs(dir), new Coordinator(), null, null, memory);
    }

    private static String call(Tools tools, AgentSession s, String json) {
        return tools.execute(s, new Llm.ToolCall("c-1", "search.memory", json));
    }

    @Test
    void itFindsTheQuoteAndSaysWhereItCameFrom(@TempDir Path dir) throws Exception {
        ThreadStore memory = new ThreadStore(dir.resolve("memory"));
        memory.append("juho", "s-old", "user", "Remember that the gateway is a host process on Linux");
        memory.append("juho", "s-old", "assistant", "Understood, a host process.");
        AgentSession s = new AgentSession("s-new", "juho");

        String answer = call(tools(dir, memory), s, "{\"query\":\"gateway host process\"}");

        assertTrue(answer.contains("host process"), answer);
        assertTrue(answer.contains("s-old"), "the session it came from is named: " + answer);
    }

    @Test
    void anotherPersonsMemoryIsNotSearchable(@TempDir Path dir) throws Exception {
        ThreadStore memory = new ThreadStore(dir.resolve("memory"));
        memory.append("matti", "s-9", "user", "a secret plan");
        AgentSession s = new AgentSession("s", "juho");

        String answer = call(tools(dir, memory), s, "{\"query\":\"salainen suunnitelma\"}");

        assertTrue(answer.contains("no match"), answer);
        assertFalse(answer.contains("s-9"), answer);
    }

    @Test
    void anEmptyQueryIsRefused(@TempDir Path dir) throws Exception {
        String answer = call(tools(dir, new ThreadStore(dir.resolve("memory"))),
                new AgentSession("s"), "{\"query\":\"\"}");
        assertTrue(answer.contains("\"ok\":false"), answer);
    }
}
