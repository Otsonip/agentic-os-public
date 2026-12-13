package fi.otsonip.agentic.app.coord;

import fi.otsonip.agentic.core.coord.Claim;
import fi.otsonip.agentic.core.coord.ClaimRegistry;
import fi.otsonip.agentic.core.coord.MessageBus;
import fi.otsonip.agentic.core.coord.WorkflowEngine;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Facade over the three coordination primitives: claims (who may write where), messages (what
 * agents say to each other) and workflows (when a step may start).
 *
 * <p>The important method is {@link #guard}: every mutating tool calls it first, and it fails
 * loudly if another agent holds the area. That is what turns "we have a lock API" into "conflicts
 * cannot happen", because the write path has no other door.
 */
public final class Coordinator {

    private final ClaimRegistry claims;
    private final MessageBus bus;
    private final Map<String, WorkflowEngine> workflows = new LinkedHashMap<>();
    private final Map<String, String> agentsBySession = new LinkedHashMap<>();

    public Coordinator() {
        this(new ClaimRegistry(), new MessageBus());
    }

    public Coordinator(ClaimRegistry claims, MessageBus bus) {
        this.claims = claims;
        this.bus = bus;
    }

    public ClaimRegistry claims() {
        return claims;
    }

    public MessageBus bus() {
        return bus;
    }

    /** Stable, readable agent identity for a chat session. */
    public synchronized String agentId(String sessionId) {
        return agentsBySession.computeIfAbsent(sessionId, s -> "agent-" + s.substring(0, Math.min(6, s.length())));
    }

    public synchronized List<String> agents() {
        return List.copyOf(agentsBySession.values());
    }

    public Claim claim(String area, String owner, Claim.Mode mode, long ttlMillis) {
        return claims.acquire(area, owner, mode, ttlMillis);
    }

    public boolean release(String area, String owner, long fence) {
        return claims.release(area, owner, fence);
    }

    /**
     * Auto-claim before a mutation. Exclusive, short TTL, renewed on every write by the same
     * owner — so a session that keeps working keeps its area, and a session that dies releases it
     * within the TTL instead of wedging the region.
     */
    public Claim guard(String area, String owner) {
        return claims.acquire(area, owner, Claim.Mode.EXCLUSIVE, ClaimRegistry.DEFAULT_TTL_MILLIS);
    }

    public Optional<Claim> holder(String area) {
        return claims.holder(area);
    }

    public synchronized void register(String workflowId, WorkflowEngine engine) {
        workflows.put(workflowId, engine);
    }

    public synchronized Optional<WorkflowEngine> workflow(String workflowId) {
        return Optional.ofNullable(workflows.get(workflowId));
    }

    public synchronized List<String> workflowIds() {
        return List.copyOf(workflows.keySet());
    }

    public synchronized Map<String, Object> snapshot() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("agents", agents());
        m.put("claims", claims.snapshot());
        m.put("workflows", workflows.entrySet().stream().collect(
                LinkedHashMap::new,
                (map, e) -> map.put(e.getKey(), e.getValue().status()),
                LinkedHashMap::putAll));
        m.put("messages", bus.log(50));
        return m;
    }
}
