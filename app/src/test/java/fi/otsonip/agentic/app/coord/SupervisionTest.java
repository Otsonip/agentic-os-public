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
 * DT4: the kill switch stops every run at once and is a brake, not a crash — the state is still
 * there to hand back. The ribbon says "nothing to decide" only when that is true.
 */
class SupervisionTest {

    private static final long TIMEOUT = 3_000;

    private static WorkflowEngine.Workflow chain(String id) {
        return new WorkflowEngine.Workflow(id, id, List.of(
                new WorkflowEngine.Step("a", "A", "coder", List.of(), false, null),
                new WorkflowEngine.Step("b", "B", "coder", List.of("a"), false, null)));
    }

    @Test
    void theKillSwitchStopsTheRunsThatAreStillGoingAndIsABrakeNotACrash() {
        // WorkflowService runs one workflow at a time by design (run is synchronized), so "every run"
        // means: every run that is still unfinished, and none that already finished.
        var holder = new WorkflowService[1];
        var runs = new AtomicInteger();
        var pressed = new java.util.concurrent.atomic.AtomicBoolean();
        var runner = new AgentRunner(new Coordinator(), ctx -> {
            runs.incrementAndGet();
            if ("one".equals(ctx.workflowId()) && pressed.compareAndSet(false, true)) {
                holder[0].cancelAll();   // pressed once, while this run is in flight
            }
            return "ok";
        });
        var service = new WorkflowService(Map.of("one", chain("one"), "done", chain("done")),
                new Coordinator(), runner);
        holder[0] = service;

        service.run("done", TIMEOUT);          // finishes before the switch
        var finished = service.supervise("done");
        assertEquals("done", finished.state());

        service.run("one", TIMEOUT);           // the switch is pressed during step a
        var held = service.supervise("one");

        assertTrue(held.paused(), "the unfinished run is held: " + held);
        assertEquals(0, held.gates(), "and it has no gate waiting on a human");
        assertTrue(held.nothingToDecide(), "so the ribbon is honest");
        assertFalse(service.supervise("done").paused(), "a finished run is not touched by the switch");

        var stopped = service.cancelAll();
        assertEquals(List.of("one"), stopped, "only the run that was still going");

        var report = service.handBack("one", TIMEOUT);
        assertTrue(report.finished(), report.note());
        assertFalse(service.supervise("one").paused(), "the handed-back run is not held any more");
    }

    @Test
    void theKillSwitchDoesNotClaimWorkThatWasNotDone() {
        var runner = new AgentRunner(new Coordinator(), ctx -> {
            throw new IllegalStateException("mallivika");
        });
        var service = new WorkflowService(Map.of("wf", chain("wf")), new Coordinator(), runner);

        service.run("wf", TIMEOUT);
        service.cancelAll();

        var s = service.supervise("wf");
        assertEquals(0, s.done(), "a failed step is not a done step: " + s);
        assertEquals(2, s.blocked(), "the failure marks the cascade blocked");
        assertTrue(s.nothingToDecide(), "and there is nothing for a human to decide here");
    }

    @Test
    void aGateIsSomethingToDecideAndAnEmptyRunIsNot() {
        var workflow = new WorkflowEngine.Workflow("gated", "gated", List.of(
                new WorkflowEngine.Step("spec", "Spec", "architect", List.of(), true, null)));
        var service = new WorkflowService(Map.of("gated", workflow), new Coordinator(),
                new AgentRunner(new Coordinator(), ctx -> "ok"));

        var before = service.supervise("gated");
        assertEquals("not run", before.state());
        assertTrue(before.nothingToDecide(), "a run that never started is not something to decide");

        service.run("gated", TIMEOUT);
        var after = service.supervise("gated");
        assertEquals(1, after.gates());
        assertFalse(after.nothingToDecide(), "an open gate is exactly something to decide");
    }
}
