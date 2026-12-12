package fi.otsonip.agentic.app.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import fi.otsonip.agentic.app.coord.Coordinator;
import fi.otsonip.agentic.app.llm.Llm;
import fi.otsonip.agentic.app.render.UiRenderer;
import fi.otsonip.agentic.core.registry.ComponentRegistry;
import fi.otsonip.agentic.core.sim.SimulationEngine;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The budget is wired into the loop, not just available: a session with 200 messages behind it must
 * still send a prompt that fits, and the model must be told what it missed.
 */
class ContextBudgetWiringTest {

    private static final class Recorder implements Llm.Client {
        final AtomicInteger promptChars = new AtomicInteger();
        int systemChars = 0;
        String digest = "";
        int calls = 0;

        @Override
        public Llm.Turn chat(List<Llm.Message> messages, List<Llm.ToolSpec> tools) {
            calls++;
            promptChars.set(ContextBudget.chars(messages));
            systemChars = messages.stream().filter(m -> "system".equals(m.role()))
                    .mapToInt(ContextBudget::chars).sum();
            for (Llm.Message m : messages) {
                if (m.content() != null && m.content().startsWith("[session digest]")) {
                    digest = m.content();
                }
            }
            return Llm.Turn.text("Understood.");
        }

        @Override
        public String provider() {
            return "recorder";
        }
    }

    private AgentService service(Llm.Client client) throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        var registry = ComponentRegistry.standard();
        var engine = new SimulationEngine();
        Tools tools = new Tools(mapper, registry, new fi.otsonip.agentic.core.registry.UiValidator(registry),
                engine, java.util.Map.of(),
                new fi.otsonip.agentic.core.sandbox.WorkspaceFs(Files.createTempDirectory("budget")),
                new Coordinator());
        return new AgentService(client, tools, engine, new UiRenderer(), registry, 3).budget(1500);
    }

    @Test
    void aLongSessionSendsAShortPromptWithADigest() throws Exception {
        Recorder client = new Recorder();
        AgentService service = service(client);
        // The same lookup chat() uses: session(id) resolves with the service's current user, while
        // session(id, userId) creates a second, separate conversation under another key.
        var session = service.session("budget-1");
        for (int i = 0; i < 100; i++) {
            session.messages().add(Llm.Message.user("old question " + i + " with a fair amount of text"));
            session.messages().add(Llm.Message.assistant("old answer " + i));
        }

        service.chat("budget-1", "a new question");

        assertEquals(1, client.calls);
        assertTrue(service.session("budget-1").lastDigest().startsWith("[session digest]"),
                "the session remembers what the model was told instead of the history");
        // The budget covers the conversation; the system prompt is on top of it and always whole.
        int system = client.systemChars;
        assertTrue(client.promptChars.get() - system <= 1500 * 4,
                "the conversation must fit the budget: " + (client.promptChars.get() - system));
        assertTrue(client.digest.contains("old question 0"),
                "and say what it left out: " + client.digest);
        assertTrue(session.messages().size() >= 202,
                "the session itself keeps the whole conversation — only the request was trimmed: "
                        + session.messages().size());
    }

    @Test
    void aShortSessionIsSentAsIsWithoutADigest() throws Exception {
        Recorder client = new Recorder();
        AgentService service = service(client);

        service.chat("budget-2", "hei");

        assertTrue(client.digest.isEmpty(), "nothing was dropped, so nothing is summarised: " + client.digest);
    }
}
