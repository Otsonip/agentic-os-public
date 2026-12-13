package fi.otsonip.agentic.app.ops;

import fi.otsonip.agentic.core.agent.AgentRegistry;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MC1: the snapshot is true at the instant it is taken, and it keeps telling the truth as the clock
 * moves — a dead agent disappears by TTL rather than by anybody saying so.
 */
class AgentEventsTest {

    private final AtomicLong now = new AtomicLong(1_000_000L);
    private final AgentRegistry registry = new AgentRegistry(now::get, null);

    @Test
    void theSnapshotMatchesTheRegistryAtThatInstant() {
        registry.register("coder-1", "code", "wf-1", 0);
        registry.heartbeat("coder-1", AgentRegistry.Status.WORKING, "kirjoittaa", 0);

        var snapshot = AgentEvents.snapshot(registry);

        assertEquals(1, snapshot.get("count"));
        assertEquals(1, snapshot.get("live"), "a heartbeat just now is live");
        String frame = AgentEvents.frame(registry);
        assertTrue(frame.contains("\"id\":\"coder-1\""), frame);
        assertTrue(frame.contains("\"presence\":\"live\""), frame);
        assertTrue(frame.contains("\"status\":\"working\""), frame);
        assertTrue(frame.contains("\"task\":\"kirjoittaa\""), frame);
    }

    @Test
    void anAgentFallsToStaleAndThenGoneAsTheClockMoves() {
        registry.register("coder-1", "code", "wf-1", 0);

        now.addAndGet(AgentRegistry.LIVE_MILLIS + 1);   // past live, inside stale
        assertEquals(1, AgentEvents.snapshot(registry).get("stale"), "quiet, not dead");

        now.addAndGet(AgentRegistry.STALE_MILLIS);       // past stale, so gone
        var gone = AgentEvents.snapshot(registry);
        assertEquals(1, gone.get("gone"), "and then gone, without anyone decrementing a counter");
        assertEquals(1, gone.get("count"), "but still on the roster: gone is a state, not a deletion");
    }

    @Test
    void aQuoteInATaskCannotBreakTheFrame() {
        registry.register("a", "code", "wf", 0);
        registry.heartbeat("a", AgentRegistry.Status.WORKING, "sano \"hei\"", 0);

        String frame = AgentEvents.frame(registry);

        assertTrue(frame.contains("sano \\\"hei\\\""), frame);
        assertEquals(1, frame.split("\"id\"").length - 1, "one id, one row: " + frame);
    }

    @Test
    void anEmptyRegistryStillProducesAValidFrame() {
        assertEquals("{\"count\":0,\"live\":0,\"stale\":0,\"gone\":0,\"agents\":[]}",
                AgentEvents.frame(registry));
    }
}
