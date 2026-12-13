package fi.otsonip.agentic.core.coord;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A deterministic workflow state machine: steps are a DAG, an agent owns one step at a time, and
 * a step that needs a human gate stops at {@code AWAITING_APPROVAL} instead of silently advancing.
 *
 * <p>Why not Temporal: this is a single-process harness, and the interesting part is not durable
 * timers but the rule "nobody starts before the dependencies are green". That rule fits in 200
 * lines and can be model-checked; a durable executor can replace the storage later without
 * changing the states.
 */
public final class WorkflowEngine {

    /**
     * @param agent           the role/agent this step belongs to; {@code any} accepts anyone
     * @param area            optional shared resource the step writes; the runner leases it, so two
     *                        steps touching the same file serialise instead of interleaving
     */
    public record Step(String id, String title, String agent, List<String> dependsOn,
                       boolean requiresApproval, String area) {
        public Step {
            dependsOn = dependsOn == null ? List.of() : List.copyOf(dependsOn);
            agent = agent == null ? "any" : agent;
        }

        public Step(String id, String title, String agent, List<String> dependsOn, boolean requiresApproval) {
            this(id, title, agent, dependsOn, requiresApproval, null);
        }
    }

    public record Workflow(String id, String title, List<Step> steps) {
        public Workflow {
            steps = steps == null ? List.of() : List.copyOf(steps);
        }
    }

    public enum State {PENDING, RUNNING, AWAITING_APPROVAL, DONE, FAILED, BLOCKED}

    public record StepStatus(String id, String title, String agent, State state, String owner, String note) {
    }

    private final Workflow workflow;
    private final Map<String, Step> byId = new LinkedHashMap<>();
    private final Map<String, State> state = new LinkedHashMap<>();
    /** When each step started, reached its gate, and ended. Milliseconds; 0 means "not yet". */
    private final Map<String, long[]> times = new LinkedHashMap<>();
    /** When this run came into existence, so a step with no dependencies has a queue time. */
    private final long createdAt = System.currentTimeMillis();
    private final Map<String, String> owner = new LinkedHashMap<>();
    private final Map<String, String> note = new LinkedHashMap<>();
    private volatile boolean paused;

    public WorkflowEngine(Workflow workflow) {
        this.workflow = workflow;
        for (Step s : workflow.steps()) {
            if (byId.put(s.id(), s) != null) {
                throw new IllegalArgumentException("duplicate step: " + s.id());
            }
            state.put(s.id(), State.PENDING);
        }
        for (Step s : workflow.steps()) {
            for (String dep : s.dependsOn()) {
                if (!byId.containsKey(dep)) {
                    throw new IllegalArgumentException("step " + s.id() + " depends on unknown step " + dep);
                }
            }
        }
        detectCycle();
    }

    public Workflow workflow() {
        return workflow;
    }

    /**
     * AT4: a human has taken the run. Workers stop picking new steps; the step already running is
     * allowed to finish, because a model call in flight has no safe interruption point — half a
     * step's side effects are worse than one more step completed.
     */
    public synchronized void pause() {
        paused = true;
    }

    /** Hands the run back: workers may pick steps again. The caller decides whether to resume now. */
    public synchronized void unpause() {
        paused = false;
    }

    public synchronized boolean paused() {
        return paused;
    }

    /** Steps that may start now, in workflow order. */
    public synchronized List<String> ready() {
        List<String> out = new ArrayList<>();
        for (Step s : workflow.steps()) {
            if (state.get(s.id()) == State.PENDING && depsDone(s)) {
                out.add(s.id());
            }
        }
        return out;
    }

    public synchronized void begin(String stepId, String agent) {
        Step s = require(stepId);
        if (state.get(stepId) != State.PENDING) {
            throw new IllegalStateException(stepId + " is " + state.get(stepId) + ", not PENDING");
        }
        if (!depsDone(s)) {
            throw new IllegalStateException(stepId + " is waiting for " + pendingDeps(s));
        }
        if (!"any".equals(s.agent()) && agent != null && !s.agent().equals(agent)) {
            throw new IllegalStateException(stepId + " is assigned to " + s.agent() + ", not " + agent);
        }
        state.put(stepId, State.RUNNING);
        owner.put(stepId, agent == null ? s.agent() : agent);
        marks(stepId)[0] = System.currentTimeMillis();
    }

    public synchronized void complete(String stepId, String agent) {
        Step s = require(stepId);
        requireOwner(stepId, agent);
        if (state.get(stepId) != State.RUNNING) {
            throw new IllegalStateException(stepId + " is " + state.get(stepId) + ", not RUNNING");
        }
        long now = System.currentTimeMillis();
        state.put(stepId, s.requiresApproval() ? State.AWAITING_APPROVAL : State.DONE);
        marks(stepId)[s.requiresApproval() ? 1 : 2] = now;
    }

    public synchronized void approve(String stepId) {
        require(stepId);
        if (state.get(stepId) != State.AWAITING_APPROVAL) {
            throw new IllegalStateException(stepId + " is not awaiting approval");
        }
        state.put(stepId, State.DONE);
        note.put(stepId, "approved");
        marks(stepId)[2] = System.currentTimeMillis();
    }

    public synchronized void reject(String stepId, String reason) {
        require(stepId);
        if (state.get(stepId) != State.AWAITING_APPROVAL) {
            throw new IllegalStateException(stepId + " is not awaiting approval");
        }
        state.put(stepId, State.FAILED);
        note.put(stepId, reason == null ? "rejected" : reason);
        marks(stepId)[2] = System.currentTimeMillis();
    }

    public synchronized void fail(String stepId, String agent, String reason) {
        require(stepId);
        requireOwner(stepId, agent);
        state.put(stepId, State.FAILED);
        note.put(stepId, reason == null ? "failed" : reason);
        marks(stepId)[2] = System.currentTimeMillis();
    }

    private long[] marks(String stepId) {
        return times.computeIfAbsent(stepId, k -> new long[3]);
    }

    /**
     * When each step was startable, started, reached its gate and ended.
     *
     * <p>"Startable" is derived, not recorded: a step with no dependencies is startable when the run is created,
     * and any other step when its last dependency ended. Recording it separately would be a second truth about
     * the same moment.
     */
    public synchronized List<Timeline> timelines() {
        List<Timeline> out = new ArrayList<>();
        for (Step s : workflow.steps()) {
            long[] m = times.getOrDefault(s.id(), new long[3]);
            long ready = createdAt;
            for (String dep : s.dependsOn()) {
                long[] d = times.getOrDefault(dep, new long[3]);
                ready = Math.max(ready, d[2] == 0 ? Long.MAX_VALUE : d[2]);
            }
            if (ready == Long.MAX_VALUE) {
                ready = 0;
            }
            out.add(new Timeline(s.id(), ready, m[0], m[1], m[2]));
        }
        return out;
    }

    /** One step's four moments. Zero means the moment has not happened. */
    public record Timeline(String stepId, long readyAt, long startedAt, long awaitingAt, long endedAt) {
    }

    public synchronized boolean finished() {
        return state.values().stream().allMatch(s -> s == State.DONE);
    }

    /** The full picture, in workflow order, with BLOCKED computed from failed dependencies. */
    public synchronized List<StepStatus> status() {
        List<StepStatus> out = new ArrayList<>(workflow.steps().size());
        for (Step s : workflow.steps()) {
            State st = state.get(s.id());
            if (st == State.PENDING && hasFailedDep(s)) {
                st = State.BLOCKED;
            }
            out.add(new StepStatus(s.id(), s.title(), s.agent(), st, owner.get(s.id()), note.get(s.id())));
        }
        return out;
    }

    public synchronized Map<String, Long> counts() {
        Map<String, Long> out = new LinkedHashMap<>();
        for (StepStatus s : status()) {
            out.merge(s.state().name().toLowerCase(), 1L, Long::sum);
        }
        return out;
    }

    private void requireOwner(String stepId, String agent) {
        String current = owner.get(stepId);
        if (agent != null && current != null && !current.equals(agent)) {
            throw new IllegalStateException(stepId + " is owned by " + current + ", not " + agent);
        }
    }

    private boolean depsDone(Step s) {
        for (String dep : s.dependsOn()) {
            if (state.get(dep) != State.DONE) {
                return false;
            }
        }
        return true;
    }

    private boolean hasFailedDep(Step s) {
        for (String dep : s.dependsOn()) {
            if (state.get(dep) == State.FAILED) {
                return true;
            }
        }
        return false;
    }

    private List<String> pendingDeps(Step s) {
        List<String> out = new ArrayList<>();
        for (String dep : s.dependsOn()) {
            if (state.get(dep) != State.DONE) {
                out.add(dep);
            }
        }
        return out;
    }

    private Step require(String stepId) {
        Step s = byId.get(stepId);
        if (s == null) {
            throw new IllegalArgumentException("unknown step: " + stepId);
        }
        return s;
    }

    private void detectCycle() {
        Set<String> visiting = new LinkedHashSet<>();
        Set<String> done = new LinkedHashSet<>();
        for (String id : byId.keySet()) {
            visit(id, visiting, done);
        }
    }

    private void visit(String id, Set<String> visiting, Set<String> done) {
        if (done.contains(id)) {
            return;
        }
        if (!visiting.add(id)) {
            throw new IllegalArgumentException("workflow has a cycle at " + id);
        }
        for (String dep : byId.get(id).dependsOn()) {
            visit(dep, visiting, done);
        }
        visiting.remove(id);
        done.add(id);
    }
}
