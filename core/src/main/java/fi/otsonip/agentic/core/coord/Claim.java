package fi.otsonip.agentic.core.coord;

/**
 * A lease on a named area of the system — the unit of conflict prevention.
 *
 * <p>Areas are opaque URIs agreed by the tools, e.g. {@code graph:huoltajuus/node:n2},
 * {@code surface:default}, {@code file:docs/README.md}. An agent may only mutate an area while it
 * holds an unexpired {@link Mode#EXCLUSIVE} claim on it.
 *
 * <p><b>Fencing token.</b> Every successful acquisition bumps a per-area counter and returns it as
 * {@code fence}. A write must present the fence it was granted. This closes the classic race where
 * a lease expires, someone else takes the area, and the old holder wakes up and writes anyway: its
 * fence is stale and is rejected, no matter how the clocks drift.
 */
public record Claim(String area, String owner, Mode mode, long fence, long expiresAt) {

    public enum Mode {EXCLUSIVE, SHARED}

    public boolean expired(long now) {
        return now >= expiresAt;
    }

    public long ttlRemaining(long now) {
        return Math.max(0, expiresAt - now);
    }

    /** How a conflict reads to an agent: who holds it and for how long. */
    public String describe(long now) {
        return area + " locked by " + owner + " (" + mode.name().toLowerCase()
                + ", fence " + fence + ", " + (ttlRemaining(now) / 1000) + "s left)";
    }
}
