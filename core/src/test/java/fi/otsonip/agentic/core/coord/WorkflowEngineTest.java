package fi.otsonip.agentic.core.coord;

import fi.otsonip.agentic.core.coord.WorkflowEngine.State;
import fi.otsonip.agentic.core.coord.WorkflowEngine.Step;
import fi.otsonip.agentic.core.coord.WorkflowEngine.Workflow;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorkflowEngineTest {

    private static Workflow flow() {
        return new Workflow("wf", "build the thing", List.of(
                new Step("plan", "Suunnittelu", "architect", List.of(), false),
                new Step("api", "API", "coder", List.of("plan"), false),
                new Step("ui", "UI", "coder", List.of("plan"), false),
                new Step("review", "Katselmus", "reviewer", List.of("api", "ui"), true),
                new Step("ship", "Julkaisu", "ops", List.of("review"), false)));
    }

    @Test
    void onlyRootIsReadyAtStart() {
        var engine = new WorkflowEngine(flow());
        assertEquals(List.of("plan"), engine.ready());
        assertEquals(5, engine.status().size());
        assertFalse(engine.finished());
    }

    @Test
    void completingAStepUnlocksItsDependents() {
        var engine = new WorkflowEngine(flow());
        engine.begin("plan", "architect");
        engine.complete("plan", "architect");
        assertEquals(List.of("api", "ui"), engine.ready());
    }

    @Test
    void agentAssignmentIsEnforced() {
        var engine = new WorkflowEngine(flow());
        assertThrows(IllegalStateException.class, () -> engine.begin("plan", "intruder"));
    }

    @Test
    void approvalGateStopsTheWorkflow() {
        var engine = new WorkflowEngine(flow());
        engine.begin("plan", "architect");
        engine.complete("plan", "architect");
        engine.begin("api", "coder");
        engine.complete("api", "coder");
        engine.begin("ui", "coder");
        engine.complete("ui", "coder");

        assertEquals(List.of("review"), engine.ready());
        engine.begin("review", "reviewer");
        engine.complete("review", "reviewer");

        assertEquals(State.AWAITING_APPROVAL, stateOf(engine, "review"));
        assertTrue(engine.ready().isEmpty(), "a gated step must not unlock its dependents");
        assertFalse(engine.finished());

        engine.approve("review");
        assertEquals(State.DONE, stateOf(engine, "review"));
        assertEquals(List.of("ship"), engine.ready());
    }

    @Test
    void rejectionFailsTheStepAndBlocksDependents() {
        var engine = new WorkflowEngine(flow());
        engine.begin("plan", "architect");
        engine.complete("plan", "architect");
        engine.begin("api", "coder");
        engine.fail("api", "coder", "build broke");
        engine.begin("ui", "coder");
        engine.complete("ui", "coder");

        assertEquals(State.FAILED, stateOf(engine, "api"));
        assertEquals(State.BLOCKED, stateOf(engine, "review"));
        assertTrue(engine.ready().isEmpty());
        assertFalse(engine.finished());
    }

    @Test
    void cannotCompleteSomeoneElsesStep() {
        var engine = new WorkflowEngine(flow());
        engine.begin("plan", "architect");
        assertThrows(IllegalStateException.class, () -> engine.complete("plan", "someone-else"));
    }

    @Test
    void cannotStartAStepTwice() {
        var engine = new WorkflowEngine(flow());
        engine.begin("plan", "architect");
        assertThrows(IllegalStateException.class, () -> engine.begin("plan", "architect"));
    }

    @Test
    void invalidWorkflowsAreRejectedAtConstruction() {
        assertThrows(IllegalArgumentException.class, () -> new WorkflowEngine(new Workflow("x", "dup",
                List.of(new Step("a", "A", "x", List.of(), false), new Step("a", "A2", "x", List.of(), false)))));
        assertThrows(IllegalArgumentException.class, () -> new WorkflowEngine(new Workflow("x", "dep",
                List.of(new Step("a", "A", "x", List.of("ghost"), false)))));
        assertThrows(IllegalArgumentException.class, () -> new WorkflowEngine(new Workflow("x", "cycle",
                List.of(new Step("a", "A", "x", List.of("b"), false),
                        new Step("b", "B", "x", List.of("a"), false)))));
    }

    @Test
    void countsSummariseTheStates() {
        var engine = new WorkflowEngine(flow());
        engine.begin("plan", "architect");
        assertEquals(1L, engine.counts().get("running"));
        assertEquals(4L, engine.counts().get("pending"));
    }

    private static State stateOf(WorkflowEngine engine, String stepId) {
        return engine.status().stream()
                .filter(s -> s.id().equals(stepId))
                .findFirst()
                .orElseThrow()
                .state();
    }
}
