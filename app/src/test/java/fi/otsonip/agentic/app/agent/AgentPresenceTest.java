package fi.otsonip.agentic.app.agent;

import fi.otsonip.agentic.app.llm.Llm;
import fi.otsonip.agentic.core.agent.AgentRegistry;
import fi.otsonip.agentic.core.coord.MessageBus;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CP0, the wiring: after a turn the control plane can see who worked and what they did, and the
 * agent goes quiet while idle instead of staying "working" forever.
 *
 * <p>This is the piece that makes {@code GET /api/agents} non-empty. It is asserted through the
 * real loop with a scripted model, because the claim is about the loop, not about the registry —
 * the registry already has its own tests.
 */
class AgentPresenceTest {

    private final MessageBus bus = new MessageBus();
    private final AgentRegistry registry = new AgentRegistry(System::currentTimeMillis, bus);

    @Test
    void aTurnRegistersTheAgentAndLeavesItIdle() throws Exception {
        ConversationHarness chat = ConversationHarness.withRegistry(registry,
                Llm.Turn.text("Hi! Want to see the demo?"));

        chat.say("what is this?");

        assertEquals(1, registry.all().size(), "one session, one agent: " + registry.all());
        var agent = registry.all().get(0);
        assertEquals(AgentService.CHAT_AREA, agent.area(), "a conversational agent works in the chat area");
        assertEquals(AgentRegistry.Status.IDLE, agent.status(),
                "when the answer is written the agent is idle, not still working");
        assertEquals(AgentRegistry.Presence.LIVE, registry.presence(agent.id()));
    }

    @Test
    void theStateChangeIsVisibleOnTheBus() throws Exception {
        ConversationHarness chat = ConversationHarness.withRegistry(registry,
                Llm.Turn.text("Valmis."));

        chat.say("do the work");

        List<MessageBus.Message> states = bus.log(20).stream()
                .filter(m -> "AGENT_STATE".equals(m.topic()))
                .toList();
        assertTrue(states.size() >= 2, "registered, working, idle: " + states);
        assertTrue(states.stream().anyMatch(m -> m.payload().contains("working")),
                "the board must be able to show that work happened: " + states);
        assertTrue(states.stream().anyMatch(m -> m.payload().contains("idle")));
    }

    @Test
    void theTaskTravelsWithTheState() throws Exception {
        ConversationHarness chat = ConversationHarness.withRegistry(registry,
                Llm.Turn.text("Tein sen."));

        chat.say("simuloi tuotanto");

        // The last AGENT_STATE is idle with an empty task; the working one carries the request.
        boolean sawTheRequest = bus.log(20).stream()
                .filter(m -> "AGENT_STATE".equals(m.topic()))
                .map(MessageBus.Message::payload)
                .anyMatch(p -> p.contains("simuloi tuotanto"));
        assertTrue(sawTheRequest, "what the agent was asked to do is part of its state: " + bus.log(20));
    }

    @Test
    void withoutARegistryTheLoopStillAnswers() throws Exception {
        ConversationHarness chat = ConversationHarness.scripted(Llm.Turn.text("Without a registry."));

        String reply = chat.say("hei");

        assertEquals("Without a registry.", reply);
        assertTrue(registry.all().isEmpty(), "no registry, no reporting — and nothing invented");
    }
}
