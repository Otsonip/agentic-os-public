package fi.otsonip.agentic.core.policy;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Budgets and an allowlist for one turn of tool use.
 *
 * <p>Why a turn, not a session: a budget that never resets is a budget the user learns to route
 * around ("start a new chat"). A turn is the unit the person actually experiences — one request,
 * one answer — and it is the unit whose cost they can see.
 *
 * <p>Three limits, because three failure modes are distinct:
 * <ul>
 *   <li><b>call cap</b> — a model looping on rejected calls never finishes;</li>
 *   <li><b>write cap</b> — changing state is what needs care, not reading;</li>
 *   <li><b>wall clock</b> — a slow tool (network, big simulation) must not own the request.</li>
 * </ul>
 *
 * <p>Pure and concurrent: no Spring, no I/O, no clock of its own beyond the {@code now} callers pass
 * in, so every rule is testable to the millisecond.
 */
public final class PolicyGuard {

    /** What one turn may do. {@code null} or empty allowlist means "everything". */
    public record Policy(Set<String> allowedTools, Set<String> writeTools,
                         int maxCalls, int maxWrites, long maxMillis) {

        public Policy {
            allowedTools = allowedTools == null ? Set.of() : Set.copyOf(new LinkedHashSet<>(allowedTools));
            writeTools = writeTools == null ? Set.of() : Set.copyOf(new LinkedHashSet<>(writeTools));
            maxCalls = maxCalls <= 0 ? Integer.MAX_VALUE : maxCalls;
            maxWrites = maxWrites <= 0 ? Integer.MAX_VALUE : maxWrites;
            maxMillis = maxMillis <= 0 ? Long.MAX_VALUE : maxMillis;
        }

        /** Everything allowed, bounded only by a generous turn budget. */
        public static Policy open() {
            return new Policy(Set.of(), defaultWrites(), 24, 40, 120_000);
        }

        public static Set<String> defaultWrites() {
            return Set.of("host.fs.write", "sandbox.fs.write", "sandbox.exec", "graph.write", "ui.render",
                    "ui.patch", "ui.template", "ui.lua", "claim.acquire", "claim.release", "msg.send");
        }
    }

    public enum Decision {ALLOW, DENY}

    /**
     * A denial always carries a reason the model can act on; silence is not a policy.
     *
     * <p>{@code budget} names which bound was hit — {@code tools}, {@code calls}, {@code writes}, {@code time} — so
     * the ledger can count refusals by cause. A reason string is for the model; a budget is for the person reading
     * the numbers afterwards.
     */
    public record Result(Decision decision, String reason, String budget) {
        public static Result allow() {
            return new Result(Decision.ALLOW, "", "");
        }

        public static Result deny(String reason) {
            return deny(reason, "");
        }

        public static Result deny(String reason, String budget) {
            return new Result(Decision.DENY, reason, budget == null ? "" : budget);
        }

        public boolean denied() {
            return decision == Decision.DENY;
        }
    }

    private record Turn(int calls, int writes, long startedAt) {
    }

    private final Policy policy;
    private final Map<String, Turn> turns = new ConcurrentHashMap<>();

    public PolicyGuard() {
        this(Policy.open());
    }

    public PolicyGuard(Policy policy) {
        this.policy = policy == null ? Policy.open() : policy;
    }

    public Policy policy() {
        return policy;
    }

    public void beginTurn(String key, long now) {
        if (key != null) {
            turns.put(key, new Turn(0, 0, now));
        }
    }

    /** Admits or refuses one call and counts it when admitted. */
    public Result check(String key, String tool, long now) {
        if (key == null || tool == null || tool.isBlank()) {
            return Result.deny("policy: missing tool identity", "tools");
        }
        if (!policy.allowedTools().isEmpty() && !policy.allowedTools().contains(tool)) {
            return Result.deny("policy: tool '" + tool + "' is not enabled in this workspace", "tools");
        }
        Turn turn = turns.get(key);
        if (turn == null) {
            // No explicit begin: treat the first call as the start, so an unforeseen entry point is
            // bounded rather than unbounded.
            turn = new Turn(0, 0, now);
        }
        if (turn.calls() >= policy.maxCalls()) {
            return Result.deny("policy: turn budget spent (" + policy.maxCalls() + " tool calls)", "calls");
        }
        if (now - turn.startedAt() > policy.maxMillis()) {
            return Result.deny("policy: turn time budget spent (" + (policy.maxMillis() / 1000) + " s)", "time");
        }
        boolean write = policy.writeTools().contains(tool);
        if (write && turn.writes() >= policy.maxWrites()) {
            return Result.deny("policy: write budget spent (" + policy.maxWrites() + " changes)", "writes");
        }
        turns.put(key, new Turn(turn.calls() + 1, turn.writes() + (write ? 1 : 0), turn.startedAt()));
        return Result.allow();
    }

    public Optional<Turn> turn(String key) {
        return Optional.ofNullable(key == null ? null : turns.get(key));
    }

    public int calls(String key) {
        return turn(key).map(Turn::calls).orElse(0);
    }
}
