package fi.otsonip.agentic.app.web;

import fi.otsonip.agentic.core.agent.AgentRegistry;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MC0: the board is a rendering of the registry, so it is testable without a browser.
 */
class AgentsPageTest {

    private static AgentRegistry.Agent agent(String id, String area, AgentRegistry.Status status, String task) {
        return new AgentRegistry.Agent(id, area, "wf-1", status, task, 0, 0,
                Instant.parse("2026-12-06T06:00:00Z").toEpochMilli());
    }

    @Test
    void everyAgentIsARowWithItsPresenceAndWhatItIsDoing() {
        String html = PageViews.agents(
                List.of(agent("agent-1", "chat", AgentRegistry.Status.WORKING, "writing"),
                        agent("delegate-2", "coder", AgentRegistry.Status.IDLE, "")),
                Map.of("agent-1", AgentRegistry.Presence.LIVE,
                        "delegate-2", AgentRegistry.Presence.STALE),
                Map.of("agent-1", 1_500L, "delegate-2", 45_000L), java.util.List.of());

        assertTrue(html.contains("agent-1") && html.contains("delegate-2"), html);
        assertTrue(html.contains("writing"), "what it is doing is on the row");
        assertTrue(html.contains(">working<"), "status is on the board: " + html);
        assertTrue(html.contains(">live<"), "presence is shown, not implied");
        assertTrue(html.contains(">quiet<"), html);
        assertTrue(html.contains("class=\"presence live\""), "and the class still carries the enum: " + html);
        assertTrue(html.contains("1 s ago"), "and how long ago it was heard from: " + html);
        assertTrue(html.contains("45 s ago"), html);
        assertTrue(html.contains("2 in the registry"), "the count is visible before scrolling");
    }

    @Test
    void anEmptyRegistrySaysSo() {
        String html = PageViews.agents(List.of(), Map.of(), Map.of(), java.util.List.of());

        assertTrue(html.contains("No agents yet"), html);
        assertFalse(html.contains("kv-row wide agent-row"), "no table without rows");
    }

    @Test
    void anAgentTaskIsEscapedBecauseItComesFromWork() {
        String html = PageViews.agents(
                List.of(agent("a", "chat", AgentRegistry.Status.WORKING, "<script>x</script>")),
                Map.of("a", AgentRegistry.Presence.LIVE), Map.of("a", 1L), java.util.List.of());

        assertFalse(html.contains("<script>x</script>"), html);
        assertTrue(html.contains("&lt;script&gt;"), html);
    }

    @Test
    void alertsAreOnTheBoardAboveTheTable() {
        String html = PageViews.agents(
                List.of(agent("a", "chat", AgentRegistry.Status.WORKING, "")),
                Map.of("a", AgentRegistry.Presence.GONE), Map.of("a", 600_000L),
                List.of(new fi.otsonip.agentic.app.ops.AlertService.Alert(
                        fi.otsonip.agentic.app.ops.AlertService.Severity.WARN, "agent-gone", "a", 600, 0)));

        assertTrue(html.contains("alert-band"), html);
        assertTrue(html.contains("has not answered for 600 s"), "the message is the point: " + html);
        assertTrue(html.indexOf("alert-band") < html.indexOf("agent-head"),
                "and it is above the table, where a person looks first");
    }

    @Test
    void aQuietBoardSaysThereAreNoAlerts() {
        String html = PageViews.agents(List.of(), Map.of(), Map.of(), java.util.List.of());

        assertTrue(html.contains("No alerts"), html);
    }

    @Test
    void eachRowCanBeOrganised() {
        String html = PageViews.agents(
                List.of(agent("a", "chat", AgentRegistry.Status.IDLE, "")),
                Map.of("a", AgentRegistry.Presence.LIVE), Map.of("a", 5L), java.util.List.of());

        assertTrue(html.contains("data-agent-action=\"move\""), "a row can be moved: " + html);
        assertTrue(html.contains("data-agent-action=\"retire\""), "and retired");
        assertTrue(html.contains("agents.js"), "the buttons need the script that talks to the API");
    }
}
