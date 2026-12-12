package fi.otsonip.agentic.app.coord;

import fi.otsonip.agentic.core.coord.WorkflowEngine;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AT4: a human can take a run away from the agents and give it back, from the same place, without
 * losing the steps that were already done.
 */
class TakeOverTest {

    private static final long TIMEOUT = 5_000;

    private static AgentRunner.Worker coder() {
        return new AgentRunner.Worker("coder", "coder");
    }

    private static WorkflowEngine.Workflow twoSteps() {
        return new WorkflowEngine.Workflow("wf", "two", List.of(
                new WorkflowEngine.Step("a", "A", "coder", List.of(), false, null),
                new WorkflowEngine.Step("b", "B", "coder", List.of("a"), false, null)));
    }

    @Test
    void aPausedRunPicksNothing() {
        WorkflowEngine engine = new WorkflowEngine(twoSteps());
        engine.pause();
        AtomicInteger runs = new AtomicInteger();

        AgentRunner.RunReport report = new AgentRunner(new Coordinator(), ctx -> {
            runs.incrementAndGet();
            return "ok";
        }).run(engine, List.of(coder()), TIMEOUT);

        assertEquals(0, runs.get(), "a taken-over run does no work at all");
        assertFalse(report.finished());
        assertEquals(0, report.outcomes().size());
        assertTrue(engine.paused(), "and it stays taken over");
    }

    @Test
    void aTakeoverMidRunLetsTheCurrentStepFinishAndStopsAfterIt() {
        WorkflowEngine engine = new WorkflowEngine(twoSteps());
        AtomicInteger runs = new AtomicInteger();
        // The first step is the moment a human reaches for the wheel.
        AgentRunner runner = new AgentRunner(new Coordinator(), ctx -> {
            runs.incrementAndGet();
            engine.pause();
            return "valmis " + ctx.stepId();
        });

        AgentRunner.RunReport report = runner.run(engine, List.of(coder()), TIMEOUT);

        assertEquals(1, runs.get(), "the step in flight is not interrupted — half a step is worse");
        assertEquals(WorkflowEngine.State.DONE, state(engine, "a"));
        assertEquals(WorkflowEngine.State.PENDING, state(engine, "b"),
                "and nothing new is started after the takeover");
        assertFalse(report.finished(), "the run is not finished, only stopped");
    }

    @Test
    void handingItBackContinuesFromTheSameGraphAndDoesNotRepeatFinishedWork() {
        WorkflowEngine engine = new WorkflowEngine(twoSteps());
        AtomicInteger runs = new AtomicInteger();
        AgentRunner runner = new AgentRunner(new Coordinator(), ctx -> {
            runs.incrementAndGet();
            if (runs.get() == 1) {
                engine.pause();     // the human takes over during step a
            }
            return "valmis " + ctx.stepId();
        });

        runner.run(engine, List.of(coder()), TIMEOUT);
        assertEquals(1, runs.get());

        engine.unpause();       // hand back
        AgentRunner.RunReport report = runner.run(engine, List.of(coder()), TIMEOUT);

        assertTrue(report.finished(), report.note());
        assertEquals(2, runs.get(), "step a ran once, step b once — no work is repeated");
        assertEquals(WorkflowEngine.State.DONE, state(engine, "a"));
        assertEquals(WorkflowEngine.State.DONE, state(engine, "b"));
    }

    @Test
    void theServiceShowsWhoHasTheRunAndATakeoverApprovesNothing() {
        // A gated workflow, because a finished one has nobody to take it from.
        WorkflowEngine.Workflow workflow = new WorkflowEngine.Workflow("wf", "gated", List.of(
                new WorkflowEngine.Step("spec", "Spec", "architect", List.of(), true, null)));
        var service = new WorkflowService(Map.of("wf", workflow), new Coordinator(),
                new AgentRunner(new Coordinator(), ctx -> "ok"));

        service.run("wf", TIMEOUT);
        assertEquals("in progress", state(service, "wf"), "it stops at its gate");

        assertEquals("taken over", service.takeOver("wf"));
        assertEquals("taken over", state(service, "wf"), "the board says who holds the run");

        var report = service.handBack("wf", TIMEOUT);
        assertFalse(report.finished(), "a takeover does not approve anything: " + report);
        assertEquals("in progress", state(service, "wf"), "the gate is exactly where it was");
        assertEquals(WorkflowEngine.State.AWAITING_APPROVAL, engineState(service, "wf", "spec"));
    }

    @SuppressWarnings("unchecked")
    private static WorkflowEngine.State engineState(WorkflowService service, String name, String stepId) {
        var wf = (Map<String, Object>) service.status().get(name);
        var rows = (List<Map<String, Object>>) wf.get("status");
        String state = String.valueOf(rows.stream().filter(r -> stepId.equals(r.get("id")))
                .findFirst().orElseThrow().get("state"));
        return WorkflowEngine.State.valueOf(state.toUpperCase());
    }

    private static WorkflowEngine.State state(WorkflowEngine engine, String stepId) {
        return engine.status().stream().filter(s -> s.id().equals(stepId)).findFirst().orElseThrow().state();
    }

    private static String state(WorkflowService service, String name) {
        return String.valueOf(((Map<?, ?>) service.status().get(name)).get("state"));
    }
}
