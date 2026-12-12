package fi.otsonip.agentic.core.coord;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClaimRegistryTest {

    /** Controllable clock: lease semantics are about time, so time must be a parameter. */
    private final long[] now = {1_000};
    private final ClaimRegistry registry = new ClaimRegistry(() -> now[0]);

    @Test
    void exclusiveConflictIsRefusedWithHolderInfo() {
        registry.acquire("graph:g/node:a", "agent-1", Claim.Mode.EXCLUSIVE, 10_000);
        var ex = assertThrows(ClaimRegistry.ClaimConflictException.class,
                () -> registry.acquire("graph:g/node:a", "agent-2", Claim.Mode.EXCLUSIVE, 10_000));
        assertTrue(ex.getMessage().contains("agent-1"), ex.getMessage());
        assertTrue(ex.getMessage().contains("fence 1"), ex.getMessage());
    }

    @Test
    void sharedClaimsCoexist() {
        registry.acquire("file:docs/a.md", "agent-1", Claim.Mode.SHARED, 10_000);
        registry.acquire("file:docs/a.md", "agent-2", Claim.Mode.SHARED, 10_000);
        assertEquals(2, registry.snapshot().size());
    }

    @Test
    void exclusiveAndSharedConflict() {
        registry.acquire("file:docs/a.md", "agent-1", Claim.Mode.SHARED, 10_000);
        assertThrows(ClaimRegistry.ClaimConflictException.class,
                () -> registry.acquire("file:docs/a.md", "agent-2", Claim.Mode.EXCLUSIVE, 10_000));
    }

    @Test
    void expiryFreesTheArea() {
        registry.acquire("surface:s1", "agent-1", Claim.Mode.EXCLUSIVE, 5_000);
        assertThrows(ClaimRegistry.ClaimConflictException.class,
                () -> registry.acquire("surface:s1", "agent-2", Claim.Mode.EXCLUSIVE, 5_000));
        now[0] += 5_001;
        var c = registry.acquire("surface:s1", "agent-2", Claim.Mode.EXCLUSIVE, 5_000);
        assertEquals("agent-2", c.owner());
        assertEquals(2, c.fence(), "fence must advance after the previous owner was swept");
    }

    @Test
    void fenceIsMonotonicAndStaleWritesAreRefused() {
        var first = registry.acquire("graph:g", "agent-1", Claim.Mode.EXCLUSIVE, 1_000);
        assertTrue(registry.permits("graph:g", "agent-1", first.fence()));

        now[0] += 1_001;                       // agent-1 dies without releasing
        var second = registry.acquire("graph:g", "agent-2", Claim.Mode.EXCLUSIVE, 1_000);
        assertTrue(second.fence() > first.fence());

        assertFalse(registry.permits("graph:g", "agent-1", first.fence()),
                "the zombie must not be able to write with an old fence");
        assertTrue(registry.permits("graph:g", "agent-2", second.fence()));
    }

    @Test
    void renewalKeepsTheSameFence() {
        var first = registry.acquire("surface:s1", "agent-1", Claim.Mode.EXCLUSIVE, 1_000);
        now[0] += 900;
        var renewed = registry.acquire("surface:s1", "agent-1", Claim.Mode.EXCLUSIVE, 1_000);
        assertEquals(first.fence(), renewed.fence(), "renewal must not invalidate the caller's token");
        assertTrue(renewed.expiresAt() > first.expiresAt());
    }

    @Test
    void releaseRequiresTheFence() {
        var c = registry.acquire("file:a", "agent-1", Claim.Mode.EXCLUSIVE, 10_000);
        assertFalse(registry.release("file:a", "agent-2", c.fence()));
        assertFalse(registry.release("file:a", "agent-1", c.fence() + 99));
        assertTrue(registry.release("file:a", "agent-1", c.fence()));
        assertTrue(registry.snapshot().isEmpty());
    }

    @Test
    void sharedUpgradesToExclusiveOnlyWhenAlone() {
        var shared = registry.acquire("surface:s", "agent-1", Claim.Mode.SHARED, 10_000);
        var exclusive = registry.acquire("surface:s", "agent-1", Claim.Mode.EXCLUSIVE, 10_000);
        assertEquals(Claim.Mode.EXCLUSIVE, exclusive.mode());
        assertTrue(exclusive.fence() > shared.fence());

        registry.acquire("surface:t", "agent-1", Claim.Mode.SHARED, 10_000);
        registry.acquire("surface:t", "agent-2", Claim.Mode.SHARED, 10_000);
        assertThrows(ClaimRegistry.ClaimConflictException.class,
                () -> registry.acquire("surface:t", "agent-1", Claim.Mode.EXCLUSIVE, 10_000));
    }

    @Test
    void sweepReportsHowMuchWasReclaimed() {
        registry.acquire("a", "agent-1", Claim.Mode.EXCLUSIVE, 1_000);
        registry.acquire("b", "agent-2", Claim.Mode.EXCLUSIVE, 1_000);
        now[0] += 1_100;
        assertEquals(2, registry.sweepExpired());
        assertEquals(0, registry.sweepExpired());
    }
}
