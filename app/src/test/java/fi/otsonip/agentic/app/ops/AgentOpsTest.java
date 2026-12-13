package fi.otsonip.agentic.app.ops;

import fi.otsonip.agentic.core.agent.AgentRegistry;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MC3: a reorganisation moves the agent, not its history.
 */
class AgentOpsTest {

    private final AgentRegistry registry = new AgentRegistry(() -> 1_000_000L, null);
    private final AgentOps ops = new AgentOps(registry);

    private AgentRegistry.Agent working() {
        registry.register("coder-1", "code", "wf-1", 5_000);
        registry.heartbeat("coder-1", AgentRegistry.Status.WORKING, "kirjoittaa", 1_200);
        return registry.get("coder-1").orElseThrow();
    }

    @Test
    void movingChangesTheAreaAndKeepsTheWork() {
        working();

        var moved = ops.move("coder-1", "tests").orElseThrow();

        assertEquals("tests", moved.area());
        assertEquals("wf-1", moved.owner(), "the owner is who it works for, not where");
        assertEquals(AgentRegistry.Status.WORKING, moved.status(), "a move does not end the step");
        assertEquals(1_200, moved.spentMillis(), "and it does not refund the budget");
        assertEquals(5_000, moved.budgetMillis());
        assertEquals("kirjoittaa", moved.task());
    }

    @Test
    void anEmptyAreaMeansNoMove() {
        working();

        var unchanged = ops.move("coder-1", "  ").orElseThrow();

        assertEquals("code", unchanged.area());
    }

    @Test
    void aBudgetCanBeTightenedWithoutTouchingAnythingElse() {
        working();

        var updated = ops.setBudget("coder-1", 2_000).orElseThrow();

        assertEquals(2_000, updated.budgetMillis());
        assertEquals(1_200, updated.spentMillis());
        assertFalse(updated.overBudget(), "1200 of 2000 is still inside");
        assertTrue(ops.setBudget("coder-1", 1_000).orElseThrow().overBudget(),
                "and lowering it below what was spent says so immediately");
    }

    @Test
    void retiringRemovesItFromTheBoard() {
        working();

        assertTrue(ops.retire("coder-1"));

        assertTrue(registry.get("coder-1").isEmpty());
        assertEquals(0, registry.all().size());
        assertFalse(ops.retire("coder-1"), "retiring twice is not an event");
    }

    @Test
    void anUnknownAgentIsNotInventedByAnOperation() {
        assertTrue(ops.move("ghost", "code").isEmpty());
        assertTrue(ops.setBudget("ghost", 100).isEmpty());
        assertFalse(ops.retire("ghost"));
        assertEquals(0, registry.all().size());
    }
}
