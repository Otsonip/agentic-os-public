package fi.otsonip.agentic.app.ops;

import fi.otsonip.agentic.app.coord.WorkflowService;
import fi.otsonip.agentic.core.agent.AgentRegistry;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * MC2: the things a person should be told without asking.
 *
 * <p>Alerts are derived, never stored: every rule here reads the same registry and supervision the
 * board reads, so an alert that fires and a row that looks wrong are the same fact. A stored alert
 * would be a second opinion that can disagree with the data.
 *
 * <p>The list is short on purpose. Three states are worth interrupting someone for — an agent that
 * stopped answering, an agent past its budget, and a run that is stuck with nothing to decide — and
 * everything else can stay on the board where a person looks when they want to.
 */
public final class AlertService {

    public enum Severity {INFO, WARN, CRITICAL}

    /**
     * An alert is a fact, not a sentence: severity, kind, subject and the two numbers that make the
     * fact concrete. The words live in the page layer, where all the other copy lives — a utility
     * that formats Finnish would be a third place to translate.
     */
    public record Alert(Severity severity, String kind, String subject, long value, long limit) {
    }

    private AlertService() {
    }

    public static List<Alert> derive(List<AgentRegistry.Agent> agents,
                                     Map<String, AgentRegistry.Presence> presence,
                                     Map<String, Long> ages,
                                     List<WorkflowService.Supervision> runs) {
        List<Alert> out = new ArrayList<>();

        for (AgentRegistry.Agent a : agents) {
            var p = presence.getOrDefault(a.id(), AgentRegistry.Presence.GONE);
            long age = ages.getOrDefault(a.id(), -1L);

            if (p == AgentRegistry.Presence.GONE) {
                out.add(new Alert(Severity.WARN, "agent-gone", a.id(), age / 1000, 0));
            } else if (p == AgentRegistry.Presence.STALE && a.status() != AgentRegistry.Status.DONE
                    && a.status() != AgentRegistry.Status.IDLE) {
                out.add(new Alert(Severity.INFO, "agent-quiet", a.id(), age / 1000, 0));
            }
            if (a.overBudget()) {
                out.add(new Alert(Severity.CRITICAL, "agent-budget", a.id(), a.spentMillis(), a.budgetMillis()));
            }
        }

        for (WorkflowService.Supervision s : runs) {
            if (s.blocked() > 0) {
                out.add(new Alert(Severity.WARN, "run-blocked", s.workflowId(), s.blocked(), 0));
            } else if (s.nothingToDecide() && !"done".equals(s.state()) && !s.paused()
                    && s.done() > 0) {
                out.add(new Alert(Severity.WARN, "run-stuck", s.workflowId(), s.done(), 0));
            }
        }

        out.sort(Comparator.comparing((Alert a) -> a.severity()).reversed()
                .thenComparing(Alert::subject));
        return out;
    }
}
