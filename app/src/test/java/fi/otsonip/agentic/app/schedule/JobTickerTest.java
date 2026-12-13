package fi.otsonip.agentic.app.schedule;

import fi.otsonip.agentic.app.coord.AgentRunner;
import fi.otsonip.agentic.app.coord.Coordinator;
import fi.otsonip.agentic.app.coord.WorkflowService;
import fi.otsonip.agentic.core.coord.WorkflowEngine;
import fi.otsonip.agentic.core.schedule.Job;
import fi.otsonip.agentic.core.schedule.JobScheduler;
import fi.otsonip.agentic.core.schedule.JobStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AT1's last piece: a tick that asks the scheduler and actually runs the workflow — once.
 *
 * <p>Tested with a real {@link WorkflowService} and a counting handler, because the claim is about
 * what happens between the scheduler and the run, not about either of them alone.
 */
class JobTickerTest {

    private static final ZoneId ZONE = ZoneId.of("Europe/Helsinki");

    @TempDir
    Path dir;

    private Instant at(int hour, int minute) {
        return LocalDateTime.of(2026, 12, 6, hour, minute).atZone(ZONE).toInstant();
    }

    private WorkflowService workflows(AtomicInteger runs) {
        var workflow = new WorkflowEngine.Workflow("wf", "tick", List.of(
                new WorkflowEngine.Step("a", "A", "any", List.of(), false, null)));
        var runner = new AgentRunner(new Coordinator(), ctx -> {
            runs.incrementAndGet();
            return "ok";
        });
        return new WorkflowService(Map.of("wf", workflow), new Coordinator(), runner);
    }

    @Test
    void aDueJobRunsOnceAndThenNotAgain() {
        AtomicInteger runs = new AtomicInteger();
        AtomicReference<Instant> now = new AtomicReference<>(at(10, 20));
        JobStore store = new JobStore(dir.resolve("jobs.json"), now::get);
        store.put(new Job("h", "0 * * * *", "wf", true, Job.MissedPolicy.RUN_LATEST, null, 0));
        JobScheduler scheduler = new JobScheduler(store, ZONE);
        JobTicker ticker = new JobTicker(scheduler, workflows(runs));

        now.set(at(11, 5));
        assertEquals(1, ticker.tick(now.get()), "the 11:00 slot runs");
        assertEquals(1, runs.get());

        assertEquals(0, ticker.tick(now.get()), "and the same slot is not offered again");
        assertEquals(1, runs.get(), "the workflow ran exactly once");
    }

    @Test
    void aSkippedSlotIsRecordedNotRetriedForever() {
        AtomicInteger runs = new AtomicInteger();
        AtomicReference<Instant> now = new AtomicReference<>(at(10, 20));
        JobStore store = new JobStore(dir.resolve("jobs.json"), now::get);
        store.put(new Job("h", "0 * * * *", "wf", true, Job.MissedPolicy.SKIP, null, 0));
        JobScheduler scheduler = new JobScheduler(store, ZONE);
        JobTicker ticker = new JobTicker(scheduler, workflows(runs));

        now.set(at(14, 5));   // four slots missed
        assertEquals(0, ticker.tick(now.get()), "SKIP runs nothing late");
        assertEquals(0, runs.get());
        assertEquals(3, store.get("h").orElseThrow().skippedRuns(), "but the misses are on record");
        assertEquals(0, ticker.tick(now.get()), "and the slot is not offered again");
    }

    @Test
    void aWorkflowThatDoesNotExistIsRetriedAndSaidOutLoud() {
        AtomicInteger runs = new AtomicInteger();
        AtomicReference<Instant> now = new AtomicReference<>(at(10, 20));
        JobStore store = new JobStore(dir.resolve("jobs.json"), now::get);
        store.put(new Job("broken", "0 * * * *", "ei-ole", true, Job.MissedPolicy.RUN_LATEST, null, 0));
        JobScheduler scheduler = new JobScheduler(store, ZONE);
        JobTicker ticker = new JobTicker(scheduler, workflows(runs));

        now.set(at(11, 5));
        assertEquals(0, ticker.tick(now.get()), "nothing ran");
        assertTrue(store.get("broken").orElseThrow().lastScheduledAt().isBefore(at(11, 0)),
                "the slot stays unsettled, so the next tick tries again instead of hiding the failure");
    }

    /**
     * Found while writing the ticker: a workflow whose every step says {@code any} produced zero
     * workers, ran nothing and reported {@code {pending=1}} — which reads like a stalled gate, not
     * like a workflow nobody was allowed to pick up.
     */
    @Test
    void anAllAnyWorkflowGetsAGeneralWorker() {
        AtomicInteger runs = new AtomicInteger();
        var report = workflows(runs).run("wf", 5_000);
        assertEquals(1, runs.get(), "the general worker must pick the step: " + report);
        assertTrue(report.finished(), report.note());
    }

    // ---- AT2: the same tick, with and without a rule that names the role ------------------------

    private WorkflowService gated(AtomicInteger runs,
                                  fi.otsonip.agentic.core.policy.AutonomyPolicy policy) {
        var workflow = new WorkflowEngine.Workflow("wf", "gate", List.of(
                new WorkflowEngine.Step("spec", "Spec", "architect", List.of(), true, null)));
        var runner = new AgentRunner(new Coordinator(), ctx -> {
            runs.incrementAndGet();
            return "ok";
        });
        return new WorkflowService(Map.of("wf", workflow), new Coordinator(), runner, policy);
    }

    @Test
    void withoutARuleTheGateStaysShutForAHuman() {
        AtomicInteger runs = new AtomicInteger();
        AtomicReference<Instant> now = new AtomicReference<>(at(10, 20));
        JobStore store = new JobStore(dir.resolve("jobs.json"), now::get);
        store.put(new Job("h", "0 * * * *", "wf", true, Job.MissedPolicy.RUN_LATEST, null, 0));
        var workflows = gated(runs, fi.otsonip.agentic.core.policy.AutonomyPolicy.empty());
        JobTicker ticker = new JobTicker(new JobScheduler(store, ZONE), workflows);

        now.set(at(11, 5));
        assertEquals(1, ticker.tick(now.get()), "the slot still runs");
        assertEquals("in progress", wf(workflows).get("state"),
                "and stops exactly where it stopped before AT2: " + workflows.status());
        assertEquals("awaiting_approval", stepState(workflows, "spec"));
    }

    @Test
    void aRuleThatNamesTheRoleAndTheGateLetsTheRunFinish() {
        AtomicInteger runs = new AtomicInteger();
        AtomicReference<Instant> now = new AtomicReference<>(at(10, 20));
        JobStore store = new JobStore(dir.resolve("jobs.json"), now::get);
        store.put(new Job("h", "0 * * * *", "wf", true, Job.MissedPolicy.RUN_LATEST, null, 0));
        var policy = new fi.otsonip.agentic.core.policy.AutonomyPolicy(List.of(
                new fi.otsonip.agentic.core.policy.AutonomyPolicy.Rule("architect", List.of("architect"), 1, true)));
        var workflows = gated(runs, policy);
        JobTicker ticker = new JobTicker(new JobScheduler(store, ZONE), workflows);

        now.set(at(11, 5));
        assertEquals(1, ticker.tick(now.get()));
        assertEquals("done", wf(workflows).get("state"),
                "the policy passed the gate and the resume finished the workflow: " + workflows.status());
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> wf(WorkflowService workflows) {
        return (Map<String, Object>) workflows.status().get("wf");
    }

    @SuppressWarnings("unchecked")
    private static String stepState(WorkflowService workflows, String stepId) {
        var rows = (List<Map<String, Object>>) wf(workflows).get("status");
        return String.valueOf(rows.stream().filter(r -> stepId.equals(r.get("id")))
                .findFirst().orElseThrow().get("state"));
    }
}
