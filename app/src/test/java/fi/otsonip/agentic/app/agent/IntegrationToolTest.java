package fi.otsonip.agentic.app.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import fi.otsonip.agentic.app.coord.Coordinator;
import fi.otsonip.agentic.app.integration.IntegrationBroker;
import fi.otsonip.agentic.app.integration.IntegrationRegistry;
import fi.otsonip.agentic.app.llm.Llm;
import fi.otsonip.agentic.core.registry.ComponentRegistry;
import fi.otsonip.agentic.core.registry.UiValidator;
import fi.otsonip.agentic.core.sandbox.WorkspaceFs;
import fi.otsonip.agentic.core.sim.SimulationEngine;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The tool layer adds one guard on top of the broker: a read tool cannot write, and a write tool cannot
 * read. The names are the promise; the guard keeps it true.
 */
class IntegrationToolTest {

    private Tools tools(IntegrationBroker broker) throws Exception {
        Tools t = new Tools(new ObjectMapper(), ComponentRegistry.standard(),
                new UiValidator(ComponentRegistry.standard()), new SimulationEngine(), Map.of(),
                new WorkspaceFs(Files.createTempDirectory("int-tools")), new Coordinator());
        return broker == null ? t : t.integrations(broker);
    }

    private IntegrationBroker broker() {
        IntegrationBroker b = new IntegrationBroker(IntegrationRegistry.load(null),
                (method, url, headers, body) ->
                        new IntegrationBroker.Response(200, "{\"full_name\":\"o/r\",\"secret\":\"nope\"}"),
                null);
        b.tokens = p -> Optional.of("token");
        return b;
    }

    @Test
    void withoutABrokerNoIntegrationToolExists() throws Exception {
        assertFalse(tools(null).specs().stream().anyMatch(s -> s.name().startsWith("int.")),
                "half an integration feature is worse than none");
    }

    @Test
    void theReadToolReadsAndReturnsOnlyDeclaredFields() throws Exception {
        Tools tools = tools(broker());
        var session = new AgentSession("int-1", "juho");

        String result = tools.execute(session, new Llm.ToolCall("c1", "int.read",
                "{\"provider\":\"github\",\"action\":\"repo.get\","
                        + "\"params\":{\"owner\":\"o\",\"repo\":\"r\"}}"));

        assertTrue(result.contains("\"ok\":true"), result);
        assertTrue(result.contains("o/r"), result);
        assertFalse(result.contains("nope"), "undeclared fields are dropped: " + result);
    }

    @Test
    void theReadToolRefusesAWriteAction() throws Exception {
        Tools tools = tools(broker());
        var session = new AgentSession("int-2", "juho");

        String result = tools.execute(session, new Llm.ToolCall("c1", "int.read",
                "{\"provider\":\"github\",\"action\":\"issue.create\","
                        + "\"params\":{\"owner\":\"o\",\"repo\":\"r\",\"title\":\"t\",\"body\":\"b\"}}"));

        assertTrue(result.contains("\"ok\":false"), result);
        assertTrue(result.contains("not declared") || result.contains("unknown"), result);
    }

    @Test
    void theWriteToolRefusesAReadAction() throws Exception {
        Tools tools = tools(broker());
        var session = new AgentSession("int-3", "juho");

        String result = tools.execute(session, new Llm.ToolCall("c1", "int.write",
                "{\"provider\":\"github\",\"action\":\"repo.get\",\"params\":{\"owner\":\"o\",\"repo\":\"r\"}}"));

        assertTrue(result.contains("\"ok\":false"), result);
        assertTrue(result.contains("use int.read"), result);
    }

    @Test
    void anUndefinedProviderIsRefusedWithTheListOfKnownOnes() throws Exception {
        Tools tools = tools(broker());
        var session = new AgentSession("int-4", "juho");

        String result = tools.execute(session, new Llm.ToolCall("c1", "int.read",
                "{\"provider\":\"bank\",\"action\":\"transfer\",\"params\":{}}"));

        assertTrue(result.contains("\"ok\":false"), result);
        assertTrue(result.contains("unknown provider"), result);
        assertTrue(result.contains("github"), "and says what does exist: " + result);
    }

    @Test
    void bothToolsAreOfferedTogetherWhenTheBrokerIsWired() throws Exception {
        List<String> names = tools(broker()).specs().stream().map(Llm.ToolSpec::name).toList();

        assertTrue(names.contains("int.read"), names.toString());
        assertTrue(names.contains("int.write"), names.toString());
        assertEquals(2, names.stream().filter(n -> n.startsWith("int.")).count());
    }
}
