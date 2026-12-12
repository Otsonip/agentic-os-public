package fi.otsonip.agentic.app.ops;

import fi.otsonip.agentic.app.state.Db;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Same success rate, three different repairs — the classes are the feature, not the percentage. */
class EfficiencyTest {

    private static void event(Db db, String tool, String outcome, long ms) {
        db.event("tool.result", "juho", tool, outcome, ms, Map.of(), Map.of(), null);
    }

    @Test
    void countsAreSplitByOutcomeAndSortedWorstFirst() {
        try (Db db = Db.inMemory()) {
            event(db, "graph.write", "ok", 10);
            event(db, "graph.write", "ok", 20);
            event(db, "ui.render", "schema", 5);
            event(db, "sandbox.exec", "fail", 900);

            var report = new Efficiency().toolResults(db);

            assertEquals(4, report.toolCalls());
            assertEquals(0.5, report.toolSuccessRate(), 0.001);
            assertEquals("sandbox.exec", report.tools().get(0).tool(), "0 % first, ties by name");
            assertEquals(1, report.tools().get(0).fail());
            assertEquals("ui.render", report.tools().get(1).tool());
            assertEquals(1, report.tools().get(1).schema());
            assertEquals("graph.write", report.tools().get(2).tool());
            assertEquals(15.0, report.tools().get(2).avgMs(), 0.001);
            assertEquals(1.0, report.tools().get(2).successRate(), 0.001);
        }
    }

    @Test
    void anEmptyLedgerIsAnEmptyReportNotADivisionByZero() {
        try (Db db = Db.inMemory()) {
            var report = new Efficiency().toolResults(db);
            assertEquals(0, report.toolCalls());
            assertEquals(0.0, report.toolSuccessRate(), 0.001);
            assertEquals(0, report.tools().size());
        }
    }

    @Test
    void anApprovalLeavesARowThePageCanCount() {
        try (Db db = Db.inMemory()) {
            db.event("attestation", "juho", "wf/a", "approve", 0,
                    Map.of("hash", "sha256:6c1f0000", "workflow", "wf", "step", "a"), Map.of(), "claim");

            var stats = Efficiency.attestations(db);

            assertEquals(1, stats.approved(), "one decision, one row");
            assertEquals(0, stats.rejected());
            assertEquals(0, stats.rejectionPercent(), "no refusals yet — and the page can say that");
            assertEquals("sha256:6c1f0000", stats.lastHash(), "and the package the person answered for");
        }
    }

    @Test
    void noApprovalsIsZeroAndNoHash() {
        try (Db db = Db.inMemory()) {
            var stats = Efficiency.attestations(db);

            assertEquals(0, stats.approved());
            assertEquals(null, stats.lastHash(), "an empty queue does not invent a package");
        }
    }

    @Test
    void refusalsAreCountedAndTheRateSaysWhatItIs() {
        try (Db db = Db.inMemory()) {
            db.event("attestation", "juho", "wf/a", "approve", 0,
                    Map.of("hash", "sha256:aa", "readingMs", "1200"), Map.of(), "claim");
            db.event("attestation", "leena", "wf/b", "reject", 0,
                    Map.of("readingMs", "9000"), Map.of(), "the evidence is stale");

            var stats = Efficiency.attestations(db);

            assertEquals(1, stats.approved());
            assertEquals(1, stats.rejected());
            assertEquals(50, stats.rejectionPercent(), "one yes and one no is a rate, not a mood");
            assertEquals(1200, stats.medianReadMs(), "the lower middle of 1200 and 9000");
        }
    }

    @Test
    void anUnmeasuredReadingTimeIsNotAFastOne() {
        try (Db db = Db.inMemory()) {
            db.event("attestation", "juho", "wf/a", "approve", 0, Map.of("hash", "sha256:aa"), Map.of(), "claim");

            var stats = Efficiency.attestations(db);

            assertEquals(-1, stats.medianReadMs(), "-1 means unmeasured; 0 would mean instant");
        }
    }

    @Test
    void refusalsAreCountedByBudget() {
        try (Db db = Db.inMemory()) {
            db.event("tool.result", "juho", "graph.write", "policy", 0,
                    java.util.Map.of("budget", "writes"), java.util.Map.of(), "write budget spent");
            db.event("tool.result", "juho", "fs.read", "policy", 0,
                    java.util.Map.of("budget", "calls"), java.util.Map.of(), "turn budget spent");
            db.event("tool.result", "juho", "fs.read", "policy", 0,
                    java.util.Map.of("budget", "calls"), java.util.Map.of(), "turn budget spent");
            db.event("tool.result", "juho", "fs.read", "ok", 3, java.util.Map.of(), java.util.Map.of(), "");

            var byBudget = Efficiency.policyRefusals(db);

            assertEquals(2L, byBudget.get("calls"));
            assertEquals(1L, byBudget.get("writes"));
            assertEquals(2, byBudget.size(), "the ok row is not a refusal");
        }
    }

    @Test
    void actionsAfterReadsAreCountedAndNotJudged() {
        try (Db db = Db.inMemory()) {
            db.event("tool.result", "juho", "graph.write", "policy", 0,
                    java.util.Map.of("sources", "sandbox:notes.md"), java.util.Map.of(), "write budget spent");
            db.event("tool.result", "juho", "fs.read", "ok", 3,
                    java.util.Map.of("sources", "sandbox:notes.md"), java.util.Map.of(), "");
            db.event("tool.result", "juho", "fs.read", "ok", 2, java.util.Map.of(), java.util.Map.of(), "");

            var tainted = Efficiency.taintedActions(db);

            assertEquals(2, tainted.withSources(), "two calls happened after a read");
            assertEquals(3, tainted.total());
            assertEquals(1, tainted.denied(), "one of them was refused, and that is a number, not a verdict");
            assertEquals(67, tainted.share(), "two of three, rounded");
        }
    }

    @Test
    void noReadsMeansNoShareRatherThanAZeroPercentClaim() {
        try (Db db = Db.inMemory()) {
            db.event("tool.result", "juho", "fs.read", "ok", 2, java.util.Map.of(), java.util.Map.of(), "");

            assertEquals(0, Efficiency.taintedActions(db).share(), "0 of 0 is not 0 %");
        }
    }
}
