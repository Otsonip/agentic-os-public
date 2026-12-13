package fi.otsonip.agentic.app.ops;

import fi.otsonip.agentic.app.state.Db;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

/**
 * The analysis loop, without the part that decides.
 *
 * <p>It reads the ledger, names what changed, and says which measurement asked for the change. Every
 * sentence has a number behind it and no sentence proposes an action the system could take by itself —
 * the output is a draft a person files, not a change.
 */
public final class Proposal {

    public record Draft(String title, String body, List<String> evidence) {
        public boolean empty() {
            return body == null || body.isBlank();
        }
    }

    public Draft draft(Db db) {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        var alerts = new OpsAlerts().evaluate(db, today);
        var report = new Efficiency().toolResults(db);

        if (alerts.isEmpty() && report.tools().isEmpty() && report.reviewMaxMs() == 0) {
            return new Draft("", "", List.of());
        }

        List<String> evidence = new ArrayList<>();
        List<String> actions = new ArrayList<>();

        for (var a : alerts) {
            evidence.add(a.text());
            actions.add("fix " + a.tool() + ": the " + a.outcomeClass()
                    + " class points at the tool's contract or its environment, not at the model");
        }

        for (var t : report.tools()) {
            if (t.total() >= 5 && t.successRate() < 0.8 && alerts.stream().noneMatch(a -> a.tool().equals(t.tool()))) {
                evidence.add(t.tool() + " succeeded " + Math.round(t.successRate() * 100) + " % of "
                        + t.total() + " calls today");
                actions.add("look at " + t.tool() + " before its next change: the failures are not two days old yet");
            }
        }

        if (report.reviewMaxMs() > 3_600_000L) {
            evidence.add("the longest wait for a person was " + Math.round(report.reviewMaxMs() / 60000.0)
                    + " min");
            actions.add("split the next request: the queue, not the model, is the slow part");
        }

        if (actions.isEmpty()) {
            return new Draft("", "", evidence);
        }

        String title = "Efficiency: " + (alerts.isEmpty() ? "a tool below the floor" : alerts.get(0).tool() + " keeps failing");
        String body = "Evidence:\n- " + String.join("\n- ", evidence)
                + "\n\nWhat would change it:\n- " + String.join("\n- ", actions)
                + "\n\nNothing has been changed. This is a draft.";
        return new Draft(title, body, evidence);
    }
}
