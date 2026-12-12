package fi.otsonip.agentic.app.ops;

import fi.otsonip.agentic.app.coord.WorkflowService;
import fi.otsonip.agentic.core.agent.AgentRegistry;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MC2: an alert fires when the data says so, and stays quiet when it does not. A noisy board is the
 * same as no board.
 */
class AlertServiceTest {

    private static AgentRegistry.Agent agent(String id, AgentRegistry.Status status,
                                             long budget, long spent) {
        return new AgentRegistry.Agent(id, "chat", "wf", status, "", budget, spent,
                Instant.parse("2026-12-06T06:00:00Z").toEpochMilli());
    }

    private static WorkflowService.Supervision run(String id, String state, boolean paused,
                                                   int gates, int ready, int done, int blocked,
                                                   boolean nothing) {
        return new WorkflowService.Supervision(id, state, paused, gates, ready, done, blocked, nothing);
    }

    @Test
    void aQuietAgentIsInfoAndAGoneOneIsAWarning() {
        var quiet = AlertService.derive(
                List.of(agent("a", AgentRegistry.Status.WORKING, 0, 0)),
                Map.of("a", AgentRegistry.Presence.STALE), Map.of("a", 40_000L), List.of());
        assertEquals(1, quiet.size());
        assertEquals(AlertService.Severity.INFO, quiet.get(0).severity(), quiet.toString());
        assertEquals(40, quiet.get(0).value(), "the number follows the fact, the words come later");

        var gone = AlertService.derive(
                List.of(agent("a", AgentRegistry.Status.WORKING, 0, 0)),
                Map.of("a", AgentRegistry.Presence.GONE), Map.of("a", 600_000L), List.of());
        assertEquals(AlertService.Severity.WARN, gone.get(0).severity(), gone.toString());
        assertEquals("a", gone.get(0).subject());
        assertEquals(600, gone.get(0).value(), "seconds, because 600000 ms is nobody's unit");
    }

    @Test
    void anIdleAgentThatIsMerelyQuietIsNotAnAlert() {
        var alerts = AlertService.derive(
                List.of(agent("a", AgentRegistry.Status.IDLE, 0, 0)),
                Map.of("a", AgentRegistry.Presence.STALE), Map.of("a", 90_000L), List.of());

        assertEquals(List.of(), alerts, "quiet and idle is a normal afternoon, not a problem");
    }

    @Test
    void goingOverBudgetIsCritical() {
        var alerts = AlertService.derive(
                List.of(agent("a", AgentRegistry.Status.WORKING, 1_000, 1_500)),
                Map.of("a", AgentRegistry.Presence.LIVE), Map.of("a", 10L), List.of());

        assertEquals(1, alerts.size());
        assertEquals(AlertService.Severity.CRITICAL, alerts.get(0).severity(), alerts.toString());
        assertEquals("agent-budget", alerts.get(0).kind());
    }

    @Test
    void aBlockedRunAndAStuckRunAreBothSaidOutLoud() {
        var alerts = AlertService.derive(List.of(), Map.of(), Map.of(), List.of(
                run("blocked-run", "in progress", false, 0, 0, 2, 1, false),
                run("stuck-run", "in progress", false, 0, 0, 3, 0, true),
                run("healthy-run", "in progress", false, 0, 2, 1, 0, false),
                run("held", "taken over", true, 0, 0, 1, 0, true)));

        assertEquals(List.of("run-blocked", "run-stuck"), alerts.stream().map(AlertService.Alert::kind).toList(),
                "the healthy and the deliberately held runs are silent: " + alerts);
    }

    @Test
    void criticalsComeFirst() {
        var alerts = AlertService.derive(
                List.of(agent("z", AgentRegistry.Status.WORKING, 100, 500),
                        agent("a", AgentRegistry.Status.WORKING, 0, 0)),
                Map.of("z", AgentRegistry.Presence.LIVE, "a", AgentRegistry.Presence.GONE),
                Map.of("z", 10L, "a", 900_000L), List.of());

        assertEquals(AlertService.Severity.CRITICAL, alerts.get(0).severity(), alerts.toString());
        assertTrue(alerts.get(0).subject().equals("z"));
    }

    @Test
    void aRunThatNeverStartedIsNotAnAlert() {
        var alerts = AlertService.derive(List.of(), Map.of(), Map.of(),
                List.of(run("fresh", "not run", false, 0, 0, 0, 0, true)));

        assertEquals(List.of(), alerts, "an empty workflow is quiet, not stuck");
    }
}
