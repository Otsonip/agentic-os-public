package fi.otsonip.agentic.app.web;

import fi.otsonip.agentic.core.agent.AgentRegistry;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The read side of CP0: what the board will call. The interesting part is not the JSON shape but
 * the two claims in it — the count is the registry's, and {@code live} is derived, never trusted.
 */
class AgentControllerTest {

    private final AtomicLong now = new AtomicLong(1_000_000);
    private final AgentRegistry registry = new AgentRegistry(now::get, null);
    private final AgentController controller = new AgentController(registry,
            new fi.otsonip.agentic.app.coord.WorkflowService(java.util.Map.of(),
                    new fi.otsonip.agentic.app.coord.Coordinator(),
                    new fi.otsonip.agentic.app.coord.AgentRunner(
                            new fi.otsonip.agentic.app.coord.Coordinator(), ctx -> "ok")),
            new fi.otsonip.agentic.app.coord.Coordinator());

    @Test
    @SuppressWarnings("unchecked")
    void anEmptyRegistrySaysSo() {
        Map<String, Object> body = controller.list();

        assertEquals(0, body.get("count"));
        assertEquals(0L, body.get("live"));
        assertTrue(((List<Object>) body.get("agents")).isEmpty());
    }

    @Test
    @SuppressWarnings("unchecked")
    void liveCountsOnlyTheAgentsWhoseHeartbeatIsRecent() {
        registry.register("a1", "analysis", "juho", 60_000);
        registry.register("a2", "build", "juho", 0);
        registry.heartbeat("a1", AgentRegistry.Status.WORKING, "simuloi", 10);
        now.addAndGet(AgentRegistry.LIVE_MILLIS + 1);   // a2 has not spoken since registering
        registry.heartbeat("a2", AgentRegistry.Status.WORKING, "build", 5);

        Map<String, Object> body = controller.list();

        assertEquals(2, body.get("count"));
        assertEquals(1L, body.get("live"), "only the one that just heartbeated is live: " + body);
        List<Map<String, Object>> agents = (List<Map<String, Object>>) body.get("agents");
        assertEquals("stale", agents.get(0).get("presence"), "quiet is not dead, but it is not live");
    }
}
