package fi.otsonip.agentic.core.policy;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PolicyGuardTest {

    @Test
    void aFreshTurnAllowsAndCounts() {
        PolicyGuard guard = new PolicyGuard();
        guard.beginTurn("agent", 1_000);

        assertFalse(guard.check("agent", "graph.load", 1_010).denied());
        assertEquals(1, guard.calls("agent"));
    }

    @Test
    void theCallCapIsEnforcedWithAReason() {
        PolicyGuard guard = new PolicyGuard(new PolicyGuard.Policy(Set.of(), Set.of(), 2, 10, 60_000));
        guard.beginTurn("agent", 0);

        assertFalse(guard.check("agent", "host.fs.read", 10).denied());
        assertFalse(guard.check("agent", "host.fs.list", 20).denied());
        var third = guard.check("agent", "host.fs.read", 30);

        assertTrue(third.denied());
        assertTrue(third.reason().contains("2 tool calls"), third.reason());
        assertEquals(2, guard.calls("agent"), "a denied call is not counted");
    }

    @Test
    void writesHaveTheirOwnBudget() {
        PolicyGuard guard = new PolicyGuard(new PolicyGuard.Policy(
                Set.of(), Set.of("host.fs.write"), 10, 1, 60_000));
        guard.beginTurn("agent", 0);

        assertFalse(guard.check("agent", "host.fs.read", 1).denied());
        assertFalse(guard.check("agent", "host.fs.write", 2).denied());
        var second = guard.check("agent", "host.fs.write", 3);

        assertTrue(second.denied());
        assertTrue(second.reason().contains("write budget"), second.reason());
    }

    @Test
    void theWallClockIsPartOfTheBudget() {
        PolicyGuard guard = new PolicyGuard(new PolicyGuard.Policy(Set.of(), Set.of(), 10, 10, 1_000));
        guard.beginTurn("agent", 0);

        assertFalse(guard.check("agent", "simulate.run", 500).denied());
        var late = guard.check("agent", "simulate.run", 1_500);

        assertTrue(late.denied());
        assertTrue(late.reason().contains("time budget"), late.reason());
    }

    @Test
    void anAllowlistRefusesWhatTheWorkspaceDidNotEnable() {
        PolicyGuard guard = new PolicyGuard(new PolicyGuard.Policy(
                Set.of("ui.render", "ui.patch"), Set.of(), 10, 10, 60_000));
        guard.beginTurn("agent", 0);

        assertFalse(guard.check("agent", "ui.render", 1).denied());
        var denied = guard.check("agent", "host.fs.write", 2);

        assertTrue(denied.denied());
        assertTrue(denied.reason().contains("not enabled"), denied.reason());
    }

    @Test
    void aNewTurnResetsTheCounters() {
        PolicyGuard guard = new PolicyGuard(new PolicyGuard.Policy(Set.of(), Set.of(), 1, 10, 60_000));
        guard.beginTurn("agent", 0);
        assertFalse(guard.check("agent", "host.fs.read", 1).denied());
        assertTrue(guard.check("agent", "host.fs.read", 2).denied());

        guard.beginTurn("agent", 3_000);
        assertFalse(guard.check("agent", "host.fs.read", 3_001).denied(), "a new request gets a new budget");
        assertEquals(1, guard.calls("agent"));
    }

    @Test
    void aCallWithoutBeginIsStillBounded() {
        PolicyGuard guard = new PolicyGuard(new PolicyGuard.Policy(Set.of(), Set.of(), 1, 10, 60_000));

        assertFalse(guard.check("unseen", "host.fs.read", 5).denied());
        assertTrue(guard.check("unseen", "host.fs.read", 6).denied(), "no entry point may be unbounded");
    }

    @Test
    void amissingIdentityIsDenied() {
        PolicyGuard guard = new PolicyGuard();
        assertTrue(guard.check(null, "host.fs.read", 0).denied());
        assertTrue(guard.check("agent", "", 0).denied());
    }

    @Test
    void aDenialNamesTheBudgetItHit() {
        // Two guards, because one guard with both budgets at 1 would report whichever check runs first — and a
        // test that cannot tell the two budgets apart would pass on a bug that names the wrong one.
        PolicyGuard calls = new PolicyGuard(new PolicyGuard.Policy(
                java.util.Set.of(), PolicyGuard.Policy.defaultWrites(), 1, 10, 60_000));
        PolicyGuard writes = new PolicyGuard(new PolicyGuard.Policy(
                java.util.Set.of(), PolicyGuard.Policy.defaultWrites(), 10, 1, 60_000));

        var first = calls.check("t1", "fs.read", 0);
        var second = calls.check("t1", "fs.read", 1);
        var write1 = writes.check("t2", "graph.write", 0);
        var write2 = writes.check("t2", "graph.write", 1);

        assertTrue(first.decision() == PolicyGuard.Decision.ALLOW);
        assertEquals("calls", second.budget(), "the second call spends the one-call budget");
        assertTrue(write1.decision() == PolicyGuard.Decision.ALLOW);
        assertEquals("writes", write2.budget());
    }
}
