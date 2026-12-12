package fi.otsonip.agentic.core.coord;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.LongSupplier;

/**
 * The arbiter. One process, one lock, one truth: every claim and every fencing token is issued
 * here, so two agents cannot both believe they own an area.
 *
 * <p>Rules (all enforced, all tested):
 * <ul>
 *   <li>{@code EXCLUSIVE} is granted only when the area has no live claim by another owner;</li>
 *   <li>{@code SHARED} is granted only when no live {@code EXCLUSIVE} exists;</li>
 *   <li>a claim is live while {@code now < expiresAt}; expired claims are swept on the next
 *       operation on that area, so a crashed agent cannot wedge a region;</li>
 *   <li>the fence counter is monotonic per area and never reset;</li>
 *   <li>{@link #permits} is the only write gate: right owner, right fence, still live.</li>
 * </ul>
 *
 * <p>Deliberately in-memory and single-node. Multi-node means the same API against Redis or
 * Postgres with the same CAS rules — the semantics, not the storage, is the design.
 */
public final class ClaimRegistry {

    public static final long DEFAULT_TTL_MILLIS = 120_000;

    private final Map<String, List<Claim>> claims = new LinkedHashMap<>();
    private final Map<String, Long> fences = new LinkedHashMap<>();
    private final LongSupplier clock;

    public ClaimRegistry() {
        this(System::currentTimeMillis);
    }

    public ClaimRegistry(LongSupplier clock) {
        this.clock = Objects.requireNonNull(clock);
    }

    /**
     * Acquires or upgrades a claim. Re-acquiring as the same owner is a renewal: the fence is kept,
     * the expiry is extended, so a long-running agent does not invalidate its own token.
     *
     * @throws ClaimConflictException when another owner holds an incompatible claim
     */
    public synchronized Claim acquire(String area, String owner, Claim.Mode mode, long ttlMillis) {
        require(area, "area");
        require(owner, "owner");
        long ttl = ttlMillis <= 0 ? DEFAULT_TTL_MILLIS : ttlMillis;
        long now = clock.getAsLong();
        List<Claim> live = sweep(area, now);

        for (Claim c : live) {
            if (c.owner().equals(owner)) {
                if (c.mode() == Claim.Mode.EXCLUSIVE || mode == Claim.Mode.SHARED) {
                    Claim renewed = new Claim(area, owner, c.mode(), c.fence(), now + ttl);
                    replace(live, renewed);
                    claims.put(area, live);
                    return renewed;
                }
                // upgrade shared -> exclusive: only if no other live claim exists
                if (live.size() == 1) {
                    long fence = nextFence(area);
                    Claim upgraded = new Claim(area, owner, Claim.Mode.EXCLUSIVE, fence, now + ttl);
                    claims.put(area, new ArrayList<>(List.of(upgraded)));
                    return upgraded;
                }
                throw new ClaimConflictException(c.describe(now));
            }
            if (mode == Claim.Mode.EXCLUSIVE || c.mode() == Claim.Mode.EXCLUSIVE) {
                throw new ClaimConflictException(c.describe(now));
            }
        }

        long fence = nextFence(area);
        Claim claim = new Claim(area, owner, mode, fence, now + ttl);
        live.add(claim);
        claims.put(area, live);
        return claim;
    }

    /** Releases a claim. A stale fence is refused: the caller no longer owns the area. */
    public synchronized boolean release(String area, String owner, long fence) {
        long now = clock.getAsLong();
        List<Claim> live = sweep(area, now);
        boolean removed = live.removeIf(c -> c.owner().equals(owner) && c.fence() == fence);
        if (live.isEmpty()) {
            claims.remove(area);
        } else {
            claims.put(area, live);
        }
        return removed;
    }

    /** The write gate. True only for the live holder presenting the current fence. */
    public synchronized boolean permits(String area, String owner, long fence) {
        long now = clock.getAsLong();
        for (Claim c : sweep(area, now)) {
            if (c.owner().equals(owner) && c.fence() == fence && c.mode() == Claim.Mode.EXCLUSIVE) {
                return true;
            }
        }
        return false;
    }

    public synchronized Optional<Claim> holder(String area) {
        long now = clock.getAsLong();
        List<Claim> live = sweep(area, now);
        return live.isEmpty() ? Optional.empty() : Optional.of(live.get(0));
    }

    /** All live claims across all areas, ordered by area for stable output. */
    public synchronized List<Claim> snapshot() {
        long now = clock.getAsLong();
        List<Claim> out = new ArrayList<>();
        for (String area : new ArrayList<>(claims.keySet())) {
            out.addAll(sweep(area, now));
        }
        out.sort((a, b) -> a.area().compareTo(b.area()));
        return out;
    }

    public synchronized int sweepExpired() {
        long now = clock.getAsLong();
        int before = claims.values().stream().mapToInt(List::size).sum();
        for (String area : new ArrayList<>(claims.keySet())) {
            sweep(area, now);
        }
        int after = claims.values().stream().mapToInt(List::size).sum();
        return before - after;
    }

    private List<Claim> sweep(String area, long now) {
        List<Claim> existing = claims.get(area);
        if (existing == null) {
            return new ArrayList<>();
        }
        List<Claim> live = new ArrayList<>(existing.size());
        for (Claim c : existing) {
            if (!c.expired(now)) {
                live.add(c);
            }
        }
        if (live.isEmpty()) {
            claims.remove(area);
        } else {
            claims.put(area, live);
        }
        return live;
    }

    private void replace(List<Claim> live, Claim renewed) {
        live.removeIf(c -> c.owner().equals(renewed.owner()));
        live.add(renewed);
    }

    private long nextFence(String area) {
        long next = fences.getOrDefault(area, 0L) + 1;
        fences.put(area, next);
        return next;
    }

    private static void require(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " is required");
        }
    }

    /** Raised when an area is held by somebody else. Carries the holder's description. */
    public static final class ClaimConflictException extends RuntimeException {
        public ClaimConflictException(String message) {
            super(message);
        }
    }
}
