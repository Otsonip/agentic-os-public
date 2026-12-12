package fi.otsonip.agentic.app.coord;

import fi.otsonip.agentic.core.coord.WorkflowEngine;
import fi.otsonip.agentic.core.coord.WorkflowEngine.Step;
import fi.otsonip.agentic.core.coord.WorkflowEngine.Workflow;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The multi-agent promise, tested: steps run in dependency order, two steps sharing an area never
 * overlap, and leases are always released — even when the handler throws.
 */
class AgentRunnerTest {

    private static final long TIMEOUT = 15_000;

    private static AgentRunner.Worker worker(String role) {
        return new AgentRunner.Worker(role, role);
    }

    @Test
    void sharedAreaIsNeverEnteredConcurrently() throws Exception {
        Workflow workflow = new Workflow("wf", "shared area", List.of(
                new Step("a", "A", "coder", List.of(), false, "file:shared"),
                new Step("b", "B", "writer", List.of(), false, "file:shared"),
                new Step("c", "C", "coder", List.of("a", "b"), false, null)));

        Coordinator coordinator = new Coordinator();
        Map<String, Boolean> inside = new ConcurrentHashMap<>();
        List<String> overlaps = new CopyOnWriteArrayList<>();

        AgentRunner runner = new AgentRunner(coordinator, ctx -> {
            boolean shared = ctx.stepId().equals("a") || ctx.stepId().equals("b");
            if (shared) {
                if (inside.putIfAbsent("shared", Boolean.TRUE) != null) {
                    overlaps.add(ctx.stepId());
                }
                Thread.sleep(120);
                inside.remove("shared");
            }
            return "done " + ctx.stepId();
        });

        AgentRunner.RunReport report = runner.run(new WorkflowEngine(workflow),
                List.of(worker("coder"), worker("writer")), TIMEOUT);

        assertTrue(report.finished(), "workflow should finish: " + report.note());
        assertEquals(3, report.outcomes().size());
        assertTrue(overlaps.isEmpty(), "two steps entered the shared area at once: " + overlaps);
        assertTrue(coordinator.claims().snapshot().isEmpty(), "leases must be released after the run");
    }

    @Test
    void dependenciesAreRespected() {
        Workflow workflow = new Workflow("wf", "order", List.of(
                new Step("a", "A", "coder", List.of(), false, null),
                new Step("b", "B", "coder", List.of("a"), false, null),
                new Step("c", "C", "coder", List.of("b"), false, null)));

        List<String> order = new CopyOnWriteArrayList<>();
        AtomicLong clock = new AtomicLong();

        AgentRunner runner = new AgentRunner(new Coordinator(), ctx -> {
            order.add(ctx.stepId());
            Thread.sleep(30);
            return "ok";
        });

        AgentRunner.RunReport report = runner.run(new WorkflowEngine(workflow),
                List.of(worker("coder")), TIMEOUT);

        assertTrue(report.finished(), report.note());
        assertEquals(List.of("a", "b", "c"), order, "steps must run in dependency order");
    }

    @Test
    void approvalGateStopsTheRunAndIsReported() {
        Workflow workflow = new Workflow("wf", "gate", List.of(
                new Step("a", "A", "coder", List.of(), false, null),
                new Step("review", "Review", "reviewer", List.of("a"), true, null),
                new Step("ship", "Ship", "coder", List.of("review"), false, null)));

        AgentRunner runner = new AgentRunner(new Coordinator(), ctx -> "ok");

        AgentRunner.RunReport report = runner.run(new WorkflowEngine(workflow),
                List.of(worker("coder"), worker("reviewer")), 4_000);

        assertFalse(report.finished(), "a gated run must not claim to be finished");
        assertTrue(report.note().contains("awaiting_approval"), "note was: " + report.note());
        assertEquals(2, report.outcomes().size(), "ship must never run");
    }

    @Test
    void aFailingStepBlocksItsDependentsButReleasesItsLease() {
        Workflow workflow = new Workflow("wf", "fail", List.of(
                new Step("a", "A", "coder", List.of(), false, "file:x"),
                new Step("b", "B", "writer", List.of("a"), false, "file:x")));

        Coordinator coordinator = new Coordinator();
        AgentRunner runner = new AgentRunner(coordinator, ctx -> {
            if (ctx.stepId().equals("a")) {
                throw new IllegalStateException("boom");
            }
            return "ok";
        });

        AgentRunner.RunReport report = runner.run(new WorkflowEngine(workflow),
                List.of(worker("coder"), worker("writer")), 4_000);

        assertFalse(report.finished());
        assertEquals(1, report.outcomes().size());
        assertFalse(report.outcomes().get(0).ok());
        assertTrue(coordinator.claims().snapshot().isEmpty(), "the failed step must still release its lease");
    }

    @Test
    void workersReportToTheRegistryWhileTheRunHappens() {
        Workflow workflow = new Workflow("wf", "report", List.of(
                new Step("a", "A", "coder", List.of(), false, null)));
        fi.otsonip.agentic.core.agent.AgentRegistry registry =
                new fi.otsonip.agentic.core.agent.AgentRegistry(System::currentTimeMillis, null);

        AgentRunner runner = new AgentRunner(new Coordinator(), ctx -> "ok", registry);
        runner.run(new WorkflowEngine(workflow), List.of(worker("coder")), TIMEOUT);

        var agent = registry.get("coder").orElseThrow();
        assertEquals("coder", agent.area(), "a worker's area is the role it may act as");
        assertEquals("wf", agent.owner(), "and the run it belongs to");
        assertEquals(fi.otsonip.agentic.core.agent.AgentRegistry.Status.DONE, agent.status(),
                "a finished run leaves the worker done, not working forever: " + agent);
    }

    @Test
    void aRunWithoutARegistryIsStillJustARun() {
        Workflow workflow = new Workflow("wf", "quiet", List.of(
                new Step("a", "A", "coder", List.of(), false, null)));

        AgentRunner.RunReport report = new AgentRunner(new Coordinator(), ctx -> "ok")
                .run(new WorkflowEngine(workflow), List.of(worker("coder")), TIMEOUT);

        assertTrue(report.finished(), report.note());
        assertTrue(report.outcomes().stream().allMatch(AgentRunner.StepOutcome::ok));
    }

    /**
     * AT3: the run's answers become files. The second run must make a version, not replace the first —
     * otherwise a scheduled job that runs nightly leaves exactly one day of history.
     */
    @Test
    void aFinishedStepLeavesAnArtifactAndTheSecondRunVersionsIt(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) {
        var artifacts = new fi.otsonip.agentic.core.artifact.ArtifactStore(dir.resolve("artifacts"));
        Workflow workflow = new Workflow("wf-art", "art", List.of(
                new Step("a", "A", "coder", List.of(), false, null)));
        AgentRunner runner = new AgentRunner(new Coordinator(),
                ctx -> "tulos: " + ctx.stepId(), null, artifacts);

        runner.run(new WorkflowEngine(workflow), List.of(worker("coder")), TIMEOUT);
        assertEquals(1, artifacts.list("wf-art").size(), artifacts.list("wf-art").toString());
        assertEquals("tulos: a", artifacts.read("wf-art", "a.md", 1).orElseThrow());

        runner.run(new WorkflowEngine(workflow), List.of(worker("coder")), TIMEOUT);
        assertEquals(List.of(1, 2), artifacts.versions("wf-art", "a.md"),
                "a second run appends a version and keeps the first");
        assertEquals("tulos: a", artifacts.read("wf-art", "a.md", 1).orElseThrow());
    }

    @Test
    void aRunWithoutAnArtifactStoreStillWorks() {
        Workflow workflow = new Workflow("wf", "quiet", List.of(
                new Step("a", "A", "coder", List.of(), false, null)));

        AgentRunner.RunReport report = new AgentRunner(new Coordinator(), ctx -> "ok")
                .run(new WorkflowEngine(workflow), List.of(worker("coder")), TIMEOUT);

        assertTrue(report.finished(), report.note());
    }
}
