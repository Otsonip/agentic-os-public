package fi.otsonip.agentic.app.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import fi.otsonip.agentic.app.coord.Coordinator;
import fi.otsonip.agentic.app.llm.Llm;
import fi.otsonip.agentic.core.registry.ComponentRegistry;
import fi.otsonip.agentic.core.registry.UiValidator;
import fi.otsonip.agentic.core.sandbox.WorkspaceFs;
import fi.otsonip.agentic.core.sim.SimulationEngine;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * G2: a system that can describe its own capabilities can be asked what it can do, instead of the
 * model guessing and the user being told a comfortable fiction.
 *
 * <p>The counts must come from the registry and the tool list, never from a literal: a status that
 * says 40 types while the registry serves 58 is worse than no status.
 */
class SelfStatusToolTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final ComponentRegistry registry = ComponentRegistry.standard();

    private Tools tools() throws Exception {
        var dir = Files.createTempDirectory("self-status");
        return new Tools(mapper, registry, new UiValidator(registry),
                new SimulationEngine(), Map.of(), new WorkspaceFs(dir), new Coordinator());
    }

    private JsonNode run(Tools tools) throws Exception {
        String json = tools.execute(new AgentSession("s1", "u1"),
                new Llm.ToolCall("c1", "self.status", "{}"));
        return mapper.readTree(json);
    }

    @Test
    void theToolIsOfferedToTheModel() throws Exception {
        List<String> names = tools().specs().stream().map(Llm.ToolSpec::name).toList();
        assertTrue(names.contains("self.status"), "a capability the model cannot call is not a capability");
    }

    @Test
    void countsComeFromTheRegistryNotFromProse() throws Exception {
        Tools tools = tools();
        JsonNode report = run(tools);

        assertTrue(report.path("ok").asBoolean(), report.toString());
        assertEquals(registry.ids().size(), report.path("componentTypes").asInt(), report.toString());
        assertEquals(tools.specs().size(), report.path("toolCount").asInt(), report.toString());
        assertTrue(report.path("tools").toString().contains("\"ui.render\""), report.toString());
        assertTrue(report.path("tools").toString().contains("\"self.status\""), report.toString());
    }

    @Test
    void itStatesItsLimitsOutLoud() throws Exception {
        JsonNode report = run(tools());
        String limits = report.path("limits").toString();
        assertTrue(limits.contains("no token streaming"), limits);
        assertTrue(limits.contains("ambient authority"), limits);
        assertTrue(report.path("legalSections").asInt() > 0, "the bundled corpus is a fact worth reporting");
    }
}
