package fi.otsonip.agentic.app.i18n;

import fi.otsonip.agentic.app.agent.AgentService;
import fi.otsonip.agentic.app.agent.Tools;
import fi.otsonip.agentic.app.coord.Coordinator;
import fi.otsonip.agentic.app.llm.Llm;
import fi.otsonip.agentic.app.render.UiRenderer;
import fi.otsonip.agentic.core.registry.ComponentRegistry;
import fi.otsonip.agentic.core.registry.UiValidator;
import fi.otsonip.agentic.core.sandbox.WorkspaceFs;
import fi.otsonip.agentic.core.sim.SimulationEngine;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The model is told the output language in the first line of the system message.
 *
 * <p>Buried at the end of a Finnish prompt the rule loses to the prompt's own language; this test
 * pins the position, because that is the part that makes the instruction work.
 */
class SystemPromptLanguageTest {

    private final List<Llm.Message> seen = new ArrayList<>();

    private AgentService agent() throws Exception {
        Llm.Client client = new Llm.Client() {
            @Override
            public Llm.Turn chat(List<Llm.Message> messages, List<Llm.ToolSpec> tools) {
                seen.addAll(messages);
                return Llm.Turn.text("ok");
            }

            @Override
            public String provider() {
                return "test";
            }
        };
        ComponentRegistry registry = ComponentRegistry.standard();
        SimulationEngine engine = new SimulationEngine();
        Tools tools = new Tools(new com.fasterxml.jackson.databind.ObjectMapper(), registry,
                new UiValidator(registry), engine, Map.of(),
                new WorkspaceFs(Files.createTempDirectory("i18n-ws")), new Coordinator());
        return new AgentService(client, tools, engine, new UiRenderer(), registry, 2);
    }

    private String systemMessage() {
        return seen.stream().filter(m -> "system".equals(m.role())).findFirst().orElseThrow().content();
    }

    @Test
    void englishSessionGetsTheEnglishRuleFirst() throws Exception {
        AgentService service = agent();
        service.session("s-en").locale(Languages.ENGLISH);

        service.chat("s-en", "hello");

        assertTrue(systemMessage().startsWith("LANGUAGE: answer in English"), systemMessage().substring(0, 60));
        assertTrue(systemMessage().contains("LANGUAGE:"), "rule must be visible before the workflow");
    }

    @Test
    void finnishSessionGetsTheFinnishRuleFirst() throws Exception {
        AgentService service = agent();
        service.session("s-fi").locale(Languages.FINNISH);

        service.chat("s-fi", "hei");

        assertTrue(systemMessage().startsWith("KIELI: vastaa suomeksi"), systemMessage().substring(0, 60));
    }

    /** Switching language mid-conversation must rewrite the rule, not stack a second one. */
    @Test
    void switchingLanguageReplacesTheRule() throws Exception {
        AgentService service = agent();
        service.session("s-mix").locale(Languages.FINNISH);
        service.chat("s-mix", "hei");

        seen.clear();
        service.session("s-mix").locale(Languages.ENGLISH);
        service.chat("s-mix", "hi");

        String system = systemMessage();
        assertTrue(system.startsWith("LANGUAGE:"), system.substring(0, 40));
        assertEquals(1, seen.stream().filter(m -> "system".equals(m.role())).count(),
                "exactly one system message, rewritten in place");
    }
}
