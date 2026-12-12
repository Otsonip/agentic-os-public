package fi.otsonip.agentic.core.agent;

import fi.otsonip.agentic.core.coord.MessageBus;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.LongSupplier;

/**
 * CP0: who is working, where, and since when — one registry, one presence rule.
 *
 * <p>The control plane in ADR-0007 needs three things before anything else can be built on it: a
 * place where an agent's existence, area and budget are recorded; a way to tell a live agent from a
 * dead one without asking it; and a state change that other surfaces can observe. This class is the
 * first two, plus the event, and deliberately nothing more: it does not run agents, and it does not
 * know what a workflow is.
 *
 * <p><b>Presence is computed, never reported.</b> An agent that says "I am alive" is the least
 * reliable witness of that fact, so the registry derives it from the age of the last heartbeat:
 * {@link Presence#LIVE} under {@value #LIVE_MILLIS} ms, {@link Presence#STALE} until
 * {@value #STALE_MILLIS}, and {@link Presence#GONE} after that. A crashed process stops calling and
 * is marked gone by the next reader — no reaper thread, no clock to trust beyond the supplier.
 *
 * <p><b>The budget is a number, not a promise.</b> Each agent carries the budget it was granted and
 * what it has consumed; {@link #overBudget} answers the question instead of leaving it to prose.
 * Enforcing it belongs to whatever runs the work, which is why this class refuses to pretend.
 */
public final class AgentRegistry {

    /** An agent that has not spoken for this long is stale but not gone. */
    public static final long LIVE_MILLIS = 30_000;
    public static final long STALE_MILLIS = 120_000;

    /** What an agent is doing right now. Deliberately small: a state nobody sets is a lie. */
    public enum Status { IDLE, WORKING, WAITING, BLOCKED, DONE }

    public enum Presence { LIVE, STALE, GONE }

    /**
     * @param lastSeenMillis when the agent last reported; the registry, not the agent, decides what
     *                       that means
     * @param budgetMillis   what it was allowed to spend, 0 when unbounded
     */
    public record Agent(String id, String area, String owner, Status status, String task,
                        long budgetMillis, long spentMillis, long lastSeenMillis) {

        public Agent {
            require(id, "id");
            require(area, "area");
            task = task == null ? "" : task;
        }

        public boolean overBudget() {
            return budgetMillis > 0 && spentMillis >= budgetMillis;
        }

        Agent seen(long now, Status next, String nextTask, long extraSpent) {
            return new Agent(id, area, owner, next, nextTask == null ? task : nextTask,
                    budgetMillis, spentMillis + Math.max(0, extraSpent), now);
        }
    }

    private final Map<String, Agent> agents = new LinkedHashMap<>();
    private final LongSupplier clock;
    private final MessageBus bus;

    public AgentRegistry() {
        this(System::currentTimeMillis, null);
    }

    /** The bus is optional: a registry without one is still a registry, it just cannot announce. */
    public AgentRegistry(LongSupplier clock, MessageBus bus) {
        this.clock = Objects.requireNonNull(clock);
        this.bus = bus;
    }

    /** Registers an agent, or renews one that is already known. Re-registering keeps its history. */
    public synchronized Agent register(String id, String area, String owner, long budgetMillis) {
        long now = clock.getAsLong();
        Agent existing = agents.get(id);
        Agent agent = existing == null
                ? new Agent(id, area, owner, Status.IDLE, "", Math.max(0, budgetMillis), 0, now)
                : new Agent(id, area, owner, existing.status(), existing.task(),
                Math.max(0, budgetMillis), existing.spentMillis(), now);
        agents.put(id, agent);
        publish(agent);
        return agent;
    }

    /**
     * A report from the agent itself: it is alive, this is what it is doing, and this is what it
     * spent since the last report. An unknown id is an error — a heartbeat is not a registration.
     */
    public synchronized Agent heartbeat(String id, Status status, String task, long spentSinceLast) {
        long now = clock.getAsLong();
        Agent existing = agents.get(id);
        if (existing == null) {
            throw new IllegalArgumentException("unknown agent: " + id);
        }
        Agent next = existing.seen(now, status == null ? existing.status() : status, task, spentSinceLast);
        agents.put(id, next);
        if (next.status() != existing.status() || !Objects.equals(next.task(), existing.task())) {
            publish(next);
        }
        return next;
    }

    public synchronized Optional<Agent> get(String id) {
        return Optional.ofNullable(agents.get(id));
    }

    /** Every agent, in registration order — the board reads in the order work started. */
    public synchronized List<Agent> all() {
        return new ArrayList<>(agents.values());
    }

    public synchronized Optional<Agent> remove(String id) {
        return Optional.ofNullable(agents.remove(id));
    }

    /** The age of the last heartbeat in milliseconds; empty when the agent is unknown. */
    public synchronized Optional<Long> ageMillis(String id) {
        Agent agent = agents.get(id);
        return agent == null ? Optional.empty()
                : Optional.of(Math.max(0, clock.getAsLong() - agent.lastSeenMillis()));
    }

    /** Derived on read: a live agent is one whose heartbeat is recent, not one that says so. */
    public synchronized Presence presence(String id) {
        return ageMillis(id).map(AgentRegistry::presenceOf).orElse(Presence.GONE);
    }

    public static Presence presenceOf(long ageMillis) {
        if (ageMillis <= LIVE_MILLIS) {
            return Presence.LIVE;
        }
        return ageMillis <= STALE_MILLIS ? Presence.STALE : Presence.GONE;
    }

    /** A flat view for the HTTP layer and the mission board, sorted by id so two reads agree. */
    public synchronized List<Map<String, Object>> snapshot() {
        long now = clock.getAsLong();
        List<Map<String, Object>> out = new ArrayList<>();
        List<Agent> sorted = new ArrayList<>(agents.values());
        sorted.sort((a, b) -> a.id().compareTo(b.id()));
        for (Agent agent : sorted) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", agent.id());
            row.put("area", agent.area());
            row.put("owner", agent.owner());
            row.put("status", agent.status().name().toLowerCase(java.util.Locale.ROOT));
            row.put("task", agent.task());
            row.put("presence", presenceOf(Math.max(0, now - agent.lastSeenMillis())).name()
                    .toLowerCase(java.util.Locale.ROOT));
            row.put("ageMs", Math.max(0, now - agent.lastSeenMillis()));
            row.put("budgetMs", agent.budgetMillis());
            row.put("spentMs", agent.spentMillis());
            row.put("overBudget", agent.overBudget());
            out.add(row);
        }
        return out;
    }

    /** AGENT_STATE is a notification, not a request: nobody has to answer it. */
    private void publish(Agent agent) {
        if (bus == null) {
            return;
        }
        // send(from, to, topic, kind, correlationId, payload) — the payload is the last argument.
        bus.send(agent.id(), "*", "AGENT_STATE", MessageBus.Kind.NOTIFY, null,
                agent.status().name().toLowerCase(java.util.Locale.ROOT) + "|" + agent.area() + "|" + agent.task());
    }

    private static void require(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " is required");
        }
    }
}
