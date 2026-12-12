package fi.otsonip.agentic.app.coord;

import fi.otsonip.agentic.core.coord.WorkflowEngine;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A bottleneck is a measured claim or it is a design opinion.
 *
 * <p>These tests hold the four buckets to three rules: the work and the human wait are disjoint, the queue time
 * is derived from the graph rather than guessed, and a bucket nobody instrumented is <b>null</b>, not zero —
 * because a zero-length bar claims there was no external wait.
 */
class ProcessTimeTest {

    private static final long TIMEOUT = 5_000;

    private static WorkflowService service() {
        WorkflowEngine.Workflow wf = new WorkflowEngine.Workflow("wf", "two steps and a gate", List.of(
                new WorkflowEngine.Step("spec", "Write the spec", "architect", List.of(), false, null),
                new WorkflowEngine.Step("review", "Review it", "reviewer", List.of("spec"), true, null),
                new WorkflowEngine.Step("ship", "Ship", "ops", List.of("review"), false, null)));
        return new WorkflowService(Map.of("wf", wf), new Coordinator(),
                new AgentRunner(new Coordinator(), ctx -> "ok"));
    }

    private static Attestation packageOf() {
        return new Attestation("the spec is ready to be reviewed",
                List.of(new Attestation.Evidence("test", "ProcessTimeTest#run", "9e8d7c6b")),
                "false if the review step starts before the spec finishes",
                "delete the draft; nothing else changed",
                List.of("the spec's own quality is not in this package"),
                List.of("agent:architect"), "juho");
    }

    @Test
    void theHumanWaitIsTheTimeTheGateWasOpen() throws Exception {
        WorkflowService service = service();
        service.run("wf", TIMEOUT);
        Thread.sleep(40);

        WorkflowService.ProcessReport report = service.processTime("wf");

        assertTrue(report.humanWaitMs() >= 30, "the gate was open for at least 30 ms: " + report.humanWaitMs());
        assertEquals(3, report.steps().size());
        assertTrue(report.workMs() >= 0);
        assertTrue(report.queuedMs() >= 0);
    }

    @Test
    void approvingMovesTheWaitFromTheGateToThePast() throws Exception {
        WorkflowService service = service();
        service.run("wf", TIMEOUT);
        Thread.sleep(20);
        long before = service.processTime("wf").humanWaitMs();
        service.approve("wf", "review", packageOf());
        Thread.sleep(10);
        long after = service.processTime("wf").humanWaitMs();

        assertTrue(after >= before, "time already spent waiting does not shrink when the gate opens");
        assertEquals(0, service.pendingSignatures().size());
    }

    @Test
    void theExternalWaitIsUnmeasuredRatherThanZero() {
        WorkflowService service = service();
        service.run("wf", TIMEOUT);

        WorkflowService.ProcessReport report = service.processTime("wf");

        assertNull(report.externalWaitMs(), "nothing instruments the model call, so the bucket is absent");
    }

    @Test
    void inALinearRunTheBucketsDoNotExceedTheWallClock() {
        // In a run with parallel branches the sum may exceed the wall clock, because each branch's time is
        // counted once per step; the page says so rather than shrinking a real wait to fit.
        WorkflowService service = service();
        service.run("wf", TIMEOUT);

        WorkflowService.ProcessReport report = service.processTime("wf");

        long sum = report.workMs() + report.humanWaitMs() + report.queuedMs();
        assertTrue(sum <= report.wallMs() + 5,
                "in a linear run the buckets " + sum + " ms cannot exceed the wall clock " + report.wallMs() + " ms");
        assertTrue(report.unaccountedMs() >= 0);
    }

    @Test
    void aStepThatHasNotStartedIsQueuedNotWorked() {
        WorkflowService service = service();
        service.run("wf", TIMEOUT);

        WorkflowService.ProcessReport report = service.processTime("wf");

        WorkflowService.StepTime ship = report.steps().stream()
                .filter(s -> s.stepId().equals("ship")).findFirst().orElseThrow();
        assertEquals(0, ship.workMs(), "a step behind a closed gate has not worked");
    }

    @Test
    void anUnstartedWorkflowHasNoReport() {
        WorkflowService service = service();

        assertThrows(IllegalStateException.class, () -> service.processTime("wf"));
    }
}
