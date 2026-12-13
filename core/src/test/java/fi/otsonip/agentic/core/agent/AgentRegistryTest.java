package fi.otsonip.agentic.core.agent;

import fi.otsonip.agentic.core.agent.AgentRegistry.Presence;
import fi.otsonip.agentic.core.agent.AgentRegistry.Status;
import fi.otsonip.agentic.core.coord.MessageBus;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CP0: presence is computed from heartbeat age, the budget is a number, and a state change is
 * announced. A clock the test controls is the only way to prove the first of those.
 */
class AgentRegistryTest {

    private final AtomicLong now = new AtomicLong(1_000_000);
    private final MessageBus bus = new MessageBus(now::get);
    private final AgentRegistry registry = new AgentRegistry(now::get, bus);

    private void advance(long millis) {
        now.addAndGet(millis);
    }

    @Test
    void presenceComesFromTheHeartbeatAge() {
        registry.register("a1", "analysis", "juho", 60_000);
        assertEquals(Presence.LIVE, registry.presence("a1"));

        advance(AgentRegistry.LIVE_MILLIS + 1);
        assertEquals(Presence.STALE, registry.presence("a1"), "quiet is not dead");

        advance(AgentRegistry.STALE_MILLIS);
        assertEquals(Presence.GONE, registry.presence("a1"), "a crashed process cannot report itself");

        registry.heartbeat("a1", Status.WORKING, "reading", 0);
        assertEquals(Presence.LIVE, registry.presence("a1"), "one heartbeat is enough to come back");
    }

    @Test
    void heartbeatCarriesTheWorkAndTheSpend() {
        registry.register("a1", "analysis", "juho", 60_000);

        var agent = registry.heartbeat("a1", Status.WORKING, "simuloi 2000 kierrosta", 1_500);

        assertEquals("a1", agent.id());
        assertEquals(Status.WORKING, agent.status());
        assertEquals("simuloi 2000 kierrosta", agent.task());
        assertEquals(1_500, agent.spentMillis());
        assertFalse(agent.overBudget(), "1.5 s of 60 s is not over budget");
    }

    @Test
    void anUnknownAgentCannotHeartbeatItselfIntoExistence() {
        var e = assertThrows(IllegalArgumentException.class,
                () -> registry.heartbeat("ghost", Status.WORKING, "?", 0));
        assertTrue(e.getMessage().contains("ghost"));
        assertTrue(registry.get("ghost").isEmpty());
    }

    @Test
    void reRegisteringKeepsWhatTheAgentHasAlreadySpent() {
        registry.register("a1", "analysis", "juho", 60_000);
        registry.heartbeat("a1", Status.WORKING, "work", 10_000);

        var again = registry.register("a1", "analysis", "juho", 120_000);

        assertEquals(10_000, again.spentMillis(), "a restart of the client is not a refund");
        assertEquals(Status.WORKING, again.status(), "and it does not erase what it was doing");
        assertEquals(120_000, again.budgetMillis(), "but the budget is whatever was just granted");
    }

    @Test
    void theBudgetAnswersForItself() {
        registry.register("a1", "analysis", "juho", 1_000);
        registry.heartbeat("a1", Status.WORKING, "work", 1_000);
        assertTrue(registry.get("a1").orElseThrow().overBudget());

        registry.register("unbounded", "analysis", "juho", 0);
        registry.heartbeat("unbounded", Status.WORKING, "work", 10_000_000);
        assertFalse(registry.get("unbounded").orElseThrow().overBudget(),
                "budget 0 means unbounded, not instantly exhausted");
    }

    @Test
    void aStateChangeIsAnnouncedButARenewalIsNot() {
        registry.register("a1", "analysis", "juho", 60_000);   // idle, announced
        registry.heartbeat("a1", Status.WORKING, "simuloi", 10);
        registry.heartbeat("a1", Status.WORKING, "simuloi", 10); // same state: noise

        List<MessageBus.Message> log = bus.log(20);
        long states = log.stream().filter(m -> "AGENT_STATE".equals(m.topic())).count();
        assertEquals(2, states, "register + one real change: " + log);
        assertTrue(log.stream().anyMatch(m -> "AGENT_STATE".equals(m.topic())
                && MessageBus.Kind.NOTIFY == m.kind() && m.payload().contains("working")));
    }

    @Test
    void theSnapshotIsSortedAndCarriesTheDerivedFields() {
        registry.register("b2", "build", "juho", 0);
        registry.register("a1", "analysis", "juho", 0);
        advance(AgentRegistry.STALE_MILLIS + 1);

        List<Map<String, Object>> rows = registry.snapshot();

        assertEquals(List.of("a1", "b2"), rows.stream().map(r -> r.get("id")).toList(),
                "two reads of the same registry agree on the order");
        assertEquals("gone", rows.get(0).get("presence"));
        assertEquals(Boolean.FALSE, rows.get(0).get("overBudget"));
    }
}
