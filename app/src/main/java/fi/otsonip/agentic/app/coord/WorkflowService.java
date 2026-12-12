package fi.otsonip.agentic.app.coord;

import fi.otsonip.agentic.core.coord.WorkflowEngine;
import fi.otsonip.agentic.core.coord.WorkflowEngine.Step;
import fi.otsonip.agentic.core.coord.WorkflowEngine.Workflow;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Owns the workflow templates and the currently running instances.
 *
 * <p>Workers are derived from the workflow itself: one agent per distinct step role. That is
 * deliberate — the workflow says who is allowed to do what, so the runner cannot invent an
 * assignment that the spec forbids.
 */
public final class WorkflowService {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(WorkflowService.class);

    private final Map<String, Workflow> templates;
    private final fi.otsonip.agentic.core.policy.AutonomyPolicy policy;
    private final Coordinator coordinator;
    private final AgentRunner runner;
    private final List<Approved> approvals = new java.util.concurrent.CopyOnWriteArrayList<>();
    private final Map<String, WorkflowEngine> running = new ConcurrentHashMap<>();
    /** Signatures collected for a gate that needs more than one, by "workflow/step". */
    private final Map<String, PendingSignature> pendingSignatures = new ConcurrentHashMap<>();
    /** How many people must sign; a setting, because a single-operator install is legitimate. */
    private volatile ApprovalPolicy approvalPolicy = ApprovalPolicy.DEFAULT;
    /** When each gate was first rendered to a person in this process, for the reading time. */
    private final Map<String, Long> shownAt = new ConcurrentHashMap<>();
    /** Answers that said no. A gate with no rejections is a gate nobody tested. */
    private final List<Rejected> rejections = new java.util.concurrent.CopyOnWriteArrayList<>();

    public WorkflowService(Map<String, Workflow> templates, Coordinator coordinator, AgentRunner runner) {
        this(templates, coordinator, runner, fi.otsonip.agentic.core.policy.AutonomyPolicy.empty());
    }

    public WorkflowService(Map<String, Workflow> templates, Coordinator coordinator, AgentRunner runner,
                           fi.otsonip.agentic.core.policy.AutonomyPolicy policy) {
        this.templates = Map.copyOf(templates);
        this.coordinator = coordinator;
        this.runner = runner;
        this.policy = policy;
    }

    public List<String> names() {
        return List.copyOf(templates.keySet());
    }

    /** Starts a fresh instance of a workflow and blocks until it finishes or stalls. */
    public synchronized AgentRunner.RunReport run(String name, long timeoutMillis) {
        Workflow template = require(name);
        WorkflowEngine engine = new WorkflowEngine(template);
        running.put(name, engine);
        coordinator.register(name, engine);
        return runner.run(engine, workers(template), timeoutMillis);
    }

    /**
     * Continues the current instance — the step after a human approved a gate. Unlike
     * {@link #run}, this keeps the state: finished steps stay finished.
     */
    public synchronized AgentRunner.RunReport resume(String name, long timeoutMillis) {
        WorkflowEngine engine = running.get(name);
        if (engine == null) {
            throw new IllegalStateException("the workflow has not been started: " + name);
        }
        return runner.run(engine, workers(engine.workflow()), timeoutMillis);
    }

    /**
     * Opens an approval gate. The next {@link #resume} then continues from there.
     *
     * <p>Since ADR-0016 an approval is a claim about evidence, not a click: the caller has to bring the
     * package, and a package that cannot be checked is refused here rather than stored as if it meant
     * something. There is deliberately no overload without one.
     */
    public synchronized Approved approve(String name, String stepId, Attestation attestation) {
        WorkflowEngine engine = running.get(name);
        if (engine == null) {
            throw new IllegalStateException("the workflow has not been started: " + name);
        }
        if (attestation == null) {
            throw new IllegalStateException("an approval needs an attestation package (ADR-0016)");
        }
        List<String> errors = attestation.errors();
        if (!errors.isEmpty()) {
            throw new IllegalArgumentException("the attestation package is incomplete: " + String.join("; ", errors));
        }
        return sign(engine, name, stepId, attestation, attestation.approvedBy());
    }

    /**
     * Adds a second (or third) signature to a gate that is waiting for one.
     *
     * <p>The same person twice is one signature: the count is of distinct people, because two entries with one
     * name is a signature routine with a form. Returns the approval as it stands — {@code reached} says whether
     * this signature was the one that opened the gate.
     */
    public synchronized Approved cosign(String name, String stepId, String person) {
        WorkflowEngine engine = running.get(name);
        if (engine == null) {
            throw new IllegalStateException("the workflow has not been started: " + name);
        }
        String key = name + "/" + stepId;
        PendingSignature waiting = pendingSignatures.get(key);
        if (waiting == null) {
            throw new IllegalStateException("no gate is waiting for a second signature: " + key);
        }
        return sign(engine, name, stepId, waiting.attestation(), person);
    }

    private Approved sign(WorkflowEngine engine, String name, String stepId, Attestation attestation,
                          String person) {
        if (person == null || person.isBlank()) {
            throw new IllegalArgumentException("a signature needs a name");
        }
        String key = name + "/" + stepId;
        PendingSignature waiting = pendingSignatures.getOrDefault(key,
                new PendingSignature(name, stepId, attestation, List.of()));
        boolean known = waiting.signers().stream().anyMatch(s -> s.equalsIgnoreCase(person.trim()));
        java.util.ArrayList<String> grown = new java.util.ArrayList<>(waiting.signers());
        if (!known) {
            grown.add(person.trim());
        }
        List<String> signers = List.copyOf(grown);
        int required = approvalPolicy.requiredFor(attestation);
        boolean reached = signers.size() >= required;

        if (!reached) {
            pendingSignatures.put(key, new PendingSignature(name, stepId, attestation, signers));
            log.info("workflow {}: step {} signed by {} ({} of {}); the gate stays closed", name, stepId, person,
                    signers.size(), required);
            return new Approved(name, stepId, attestation.claim(), attestation.hash(), signers.get(0),
                    attestation.reversibility(), attestation.residual(), signers, required, false, -1);
        }

        pendingSignatures.remove(key);
        Long shown = shownAt.remove(key);
        engine.approve(stepId);
        Approved approved = new Approved(name, stepId, attestation.claim(), attestation.hash(), signers.get(0),
                attestation.reversibility(), attestation.residual(), signers, required, true,
                shown == null ? -1 : Math.max(0, System.currentTimeMillis() - shown));
        approvals.add(approved);
        log.info("workflow {}: step {} approved by {} against {} ({} signature(s), policy needs {})", name, stepId,
                String.join("+", signers), attestation.hash(), signers.size(), required);
        return approved;
    }

    /**
     * Says no to one gate, and keeps the sentence that said it.
     *
     * <p>A rejection is data, not an error: the reason is what makes the next run different, and the count of
     * rejections is the only direct evidence that the gate is a gate and not a signature routine.
     */
    public synchronized Rejected reject(String name, String stepId, String person, String reason) {
        WorkflowEngine engine = running.get(name);
        if (engine == null) {
            throw new IllegalStateException("the workflow has not been started: " + name);
        }
        if (person == null || person.isBlank()) {
            throw new IllegalArgumentException("a rejection needs a name");
        }
        if (reason == null || reason.strip().length() < 4) {
            throw new IllegalArgumentException("a rejection needs a reason: a no without one cannot be acted on");
        }
        String key = name + "/" + stepId;
        Long shown = shownAt.remove(key);
        pendingSignatures.remove(key);
        engine.reject(stepId, reason.strip());
        Rejected rejected = new Rejected(name, stepId, person.trim(), reason.strip(),
                shown == null ? -1 : Math.max(0, System.currentTimeMillis() - shown));
        rejections.add(rejected);
        log.warn("workflow {}: step {} rejected by {}: {}", name, stepId, person, reason.strip());
        return rejected;
    }

    /** A gate answered no, with the sentence that made it a decision rather than a click. */
    public record Rejected(String workflowId, String stepId, String person, String reason, long readingMs) {
    }

    /** Every rejection this process recorded, oldest first. */
    public synchronized List<Rejected> rejections() {
        return List.copyOf(rejections);
    }

    /**
     * Records that a person can see this gate now. Called when the page renders it, so the interval between
     * seeing and answering is measured rather than assumed — the number is only meaningful within this process,
     * and it is labelled that way wherever it is shown.
     */
    public void markShown(String name, String stepId) {
        shownAt.putIfAbsent(name + "/" + stepId, System.currentTimeMillis());
    }

    /**
     * The four buckets of a run's time (ADR-0015): work, wait for a person, wait for something external, and
     * queued. Measured from the engine's own transitions, so a bottleneck is a number rather than an opinion.
     *
     * <p><b>wait: external is null, not zero.</b> Nothing in this process instruments the model call separately
     * from the step that contains it, and a zero would be a claim that there was no external wait. A bucket that
     * was not measured says so.
     */
    public synchronized ProcessReport processTime(String name) {
        WorkflowEngine engine = running.get(name);
        if (engine == null) {
            throw new IllegalStateException("the workflow has not been started: " + name);
        }
        long now = System.currentTimeMillis();
        long wallStart = Long.MAX_VALUE;
        long wallEnd = 0;
        long work = 0;
        long human = 0;
        long queued = 0;
        List<StepTime> rows = new ArrayList<>();
        for (WorkflowEngine.Timeline tl : engine.timelines()) {
            long ready = tl.readyAt() == 0 ? now : tl.readyAt();
            long started = tl.startedAt() == 0 ? now : tl.startedAt();
            long gate = tl.awaitingAt();
            long ended = tl.endedAt() == 0 ? now : tl.endedAt();

            long stepQueued = Math.max(0, started - ready);
            long stepWork = tl.startedAt() == 0 ? 0 : Math.max(0, (gate > 0 ? gate : ended) - started);
            long stepHuman = gate > 0 ? Math.max(0, ended - gate) : 0;
            queued += stepQueued;
            work += stepWork;
            human += stepHuman;
            wallStart = Math.min(wallStart, ready);
            wallEnd = Math.max(wallEnd, ended);
            rows.add(new StepTime(tl.stepId(), stepQueued, stepWork, stepHuman,
                    tl.awaitingAt() > 0 ? "gate" : tl.startedAt() == 0 ? "queued" : "work"));
        }
        long wall = wallStart == Long.MAX_VALUE ? 0 : Math.max(0, wallEnd - wallStart);
        return new ProcessReport(name, wall, work, human, queued, null, rows);
    }

    /** One step's share of the four buckets. */
    public record StepTime(String stepId, long queuedMs, long workMs, long humanWaitMs, String kind) {
    }

    /** A run's time, in the four buckets ADR-0015 names. {@code externalWaitMs} is null when unmeasured. */
    public record ProcessReport(String workflowId, long wallMs, long workMs, long humanWaitMs, long queuedMs,
                                Long externalWaitMs, List<StepTime> steps) {
        /** True when the buckets add up to less than the wall clock: the remainder is the unmeasured part. */
        public long unaccountedMs() {
            return Math.max(0, wallMs - (workMs + humanWaitMs + queuedMs));
        }
    }

    /** A workflow's shape as the topology layer needs it: which steps, which agents, how many gates. */
    public Shape shape(String name) {
        Workflow template = templates.get(name);
        if (template == null) {
            return new Shape(List.of(), 0, List.of());
        }
        List<String> steps = new ArrayList<>();
        List<String> agents = new ArrayList<>();
        int gates = 0;
        for (Step s : template.steps()) {
            steps.add(s.id());
            if (!agents.contains(s.agent())) {
                agents.add(s.agent());
            }
            if (s.requiresApproval()) {
                gates++;
            }
        }
        return new Shape(List.copyOf(steps), gates, List.copyOf(agents));
    }

    public record Shape(List<String> steps, int gates, List<String> agents) {
    }

    /** Every gate that is waiting for a person, across the running workflows. */
    public synchronized List<Approval> openGates() {
        List<Approval> out = new ArrayList<>();
        for (String name : running.keySet()) {
            out.addAll(approvalCard(name));
        }
        return List.copyOf(out);
    }

    /**
     * What a gate is actually blocking: the steps that cannot start until this one is answered.
     *
     * <p>"What answering unlocks" is the question a person asks before answering, and the graph already knows the
     * answer. A page that only says "waiting" makes the person guess at the consequence.
     */
    public List<String> unlocks(String name, String stepId) {
        Workflow template = templates.get(name);
        if (template == null) {
            return List.of();
        }
        java.util.List<String> out = new java.util.ArrayList<>();
        for (Step s : template.steps()) {
            if (s.dependsOn() != null && s.dependsOn().contains(stepId)) {
                out.add(s.title());
            }
        }
        return List.copyOf(out);
    }

    /** A gate that has some signatures and not enough: what the page shows instead of a closed gate. */
    public record PendingSignature(String workflowId, String stepId, Attestation attestation, List<String> signers) {
        public int needed(int required) {
            return Math.max(0, required - signers.size());
        }
    }

    /** The gates waiting for one more person. */
    public synchronized List<PendingSignature> pendingSignatures() {
        return List.copyOf(pendingSignatures.values());
    }

    /** The rule in force, so a caller can say what it is instead of assuming two. */
    public ApprovalPolicy approvalPolicy() {
        return approvalPolicy;
    }

    public void setApprovalPolicy(ApprovalPolicy policy) {
        this.approvalPolicy = policy == null ? ApprovalPolicy.DEFAULT : policy;
    }

    /**
     * What an approval left behind: the package hash is the thing a person can be held to, {@code signers} is
     * who answered for it, and {@code requiredSigners} is the rule they answered under.
     */
    public record Approved(String workflowId, String stepId, String claim, String packageHash,
                           String approvedBy, String reversibility, List<String> residual,
                           List<String> signers, int requiredSigners, boolean reached, long readingMs) {
    }

    /** The approvals this process recorded, newest last. */
    public synchronized List<Approved> approvals() {
        return List.copyOf(approvals);
    }

    // ---- DT3: one card for every gate a run is waiting on ---------------------------------------

    public record Approval(String workflowId, String stepId, String title, String role) {
    }

    /**
     * DT3: the gates this run is waiting on, as one card.
     *
     * <p>Three parallel branches produce three gates, and a human should not be asked three times.
     * The card is a list, not a summary: the decision applies to every item on it, so the count is
     * visible before anything is approved or rejected.
     */
    public synchronized List<Approval> approvalCard(String name) {
        WorkflowEngine engine = running.get(name);
        if (engine == null) {
            return List.of();
        }
        List<Approval> out = new ArrayList<>();
        for (WorkflowEngine.StepStatus step : engine.status()) {
            if (step.state() == WorkflowEngine.State.AWAITING_APPROVAL) {
                out.add(new Approval(name, step.id(), step.title(),
                        step.owner() == null || step.owner().isBlank() ? step.agent() : step.owner()));
            }
        }
        return out;
    }

    /**
     * Approves the whole card against one package. One card, one decision, one piece of evidence — asking a
     * person for three packages for three gates that were shown together would be a form, not a gate.
     */
    public synchronized List<String> approveCard(String name, Attestation attestation) {
        if (attestation == null) {
            throw new IllegalStateException("an approval needs an attestation package (ADR-0016)");
        }
        List<String> moved = new ArrayList<>();
        for (Approval a : approvalCard(name)) {
            if (approve(name, a.stepId(), attestation).reached()) {
                moved.add(a.stepId());
            }
        }
        if (!moved.isEmpty()) {
            log.info("workflow {}: {} gate(s) approved as one card: {}", name, moved.size(), moved);
        }
        return moved;
    }

    /**
     * Rejects the whole card, and therefore the whole branch set — the reason a rejection is not
     * applied one gate at a time is that the alternative leaves half the work standing: two branches
     * that would have run and one that would not.
     */
    public synchronized List<String> rejectCard(String name, String reason) {
        List<String> moved = new ArrayList<>();
        for (Approval a : approvalCard(name)) {
            running.get(name).reject(a.stepId(), reason == null || reason.isBlank() ? "rejected" : reason);
            moved.add(a.stepId());
        }
        if (!moved.isEmpty()) {
            log.warn("workflow {}: gate card rejected ({}): {}", name, reason, moved);
        }
        return moved;
    }

    // ---- DT4: supervision, the kill switch, and the honest empty state -------------------------

    public record Supervision(String workflowId, String state, boolean paused, int gates,
                              int ready, int done, int blocked, boolean nothingToDecide) {
    }

    /**
     * DT4: what a supervisor needs in one object — is it running, is it held, what is waiting, and
     * is there anything at all for a human to decide.
     *
     * <p>{@code nothingToDecide} is the ribbon, and it is computed rather than guessed: a run with no
     * open gate, no step that could start, and no finish is stuck, and saying "nothing to decide" is
     * more honest than showing an empty card that looks like loading.
     */
    public Supervision supervise(String name) {
        WorkflowEngine engine = running.get(name);
        if (engine == null) {
            return new Supervision(name, "not run", false, 0, 0, 0, 0, true);
        }
        int gates = 0;
        int done = 0;
        int blocked = 0;
        for (WorkflowEngine.StepStatus step : engine.status()) {
            switch (step.state()) {
                case AWAITING_APPROVAL -> gates++;
                case DONE -> done++;
                case BLOCKED, FAILED -> blocked++;
                default -> {
                }
            }
        }
        int ready = engine.ready().size();
        boolean finished = engine.finished();
        // A held run can have ready steps and still have nothing to decide: the decision was made
        // when it was held, and the next move is handing it back, not a per-step card.
        boolean nothingToDecide = gates == 0 && (engine.paused() || ready == 0) && !finished;
        String state = finished ? "done" : engine.paused() ? "taken over" : "in progress";
        return new Supervision(name, state, engine.paused(), gates, ready, done, blocked,
                nothingToDecide || finished);
    }

    public java.util.List<Supervision> superviseAll() {
        return templates.keySet().stream().map(this::supervise).toList();
    }

    /**
     * DT4: the kill switch. Every run stops taking new steps, and every run can be handed back —
     * which is what makes it a brake rather than a crash. Nothing is marked done that was not done.
     */
    public java.util.List<String> cancelAll() {
        java.util.List<String> stopped = new ArrayList<>();
        for (var entry : running.entrySet()) {
            if (!entry.getValue().finished()) {
                entry.getValue().pause();
                stopped.add(entry.getKey());
            }
        }
        log.warn("kill switch: {} run(s) stopped: {}", stopped.size(), stopped);
        return stopped;
    }

    private Workflow require(String name) {
        Workflow template = templates.get(name);
        if (template == null) {
            throw new IllegalArgumentException("unknown workflow: " + name
                    + " (tarjolla: " + String.join(", ", templates.keySet()) + ")");
        }
        return template;
    }

    /**
     * One worker per distinct role. A workflow whose every step says {@code any} has no roles at all,
     * so it gets one general worker — otherwise it starts, finds nobody allowed to pick its steps,
     * and reports {@code {pending=1}} as if it were stuck on a gate.
     */
    private static List<AgentRunner.Worker> workers(Workflow template) {
        List<AgentRunner.Worker> byRole = template.steps().stream()
                .map(Step::agent)
                .filter(agent -> !"any".equals(agent))
                .distinct()
                .map(role -> new AgentRunner.Worker(role, role))
                .toList();
        return byRole.isEmpty()
                ? List.of(new AgentRunner.Worker("any", "any"))
                : byRole;
    }

    /**
     * AT2: passes every open gate the policy allows and refuses the rest, with the reason kept.
     *
     * <p>This is the only place a gate is passed without a human, so it is also the only place that
     * can be wrong in a way that matters. It therefore never takes a shortcut: the decision is asked
     * per step, from the role that owns the step, and a {@code DENY} or {@code ESCALATE} leaves the
     * gate exactly where it was.
     */
    public synchronized List<String> applyPolicy(String name) {
        WorkflowEngine engine = running.get(name);
        if (engine == null) {
            return List.of();
        }
        List<String> approved = new ArrayList<>();
        for (WorkflowEngine.StepStatus step : engine.status()) {
            if (step.state() != WorkflowEngine.State.AWAITING_APPROVAL) {
                continue;
            }
            String role = step.owner() == null || step.owner().isBlank() ? step.agent() : step.owner();
            var decision = policy.decide(role, step.agent(),
                    fi.otsonip.agentic.core.policy.AutonomyPolicy.Action.APPROVE_GATE, 1);
            if (decision.verdict() == fi.otsonip.agentic.core.policy.AutonomyPolicy.Verdict.ALLOW) {
                engine.approve(step.id());
                approved.add(step.id());
                log.info("gate {} ({}): passed by policy — {}", step.id(), role, decision.reason());
            } else {
                log.info("gate {} ({}): left for a human — {}", step.id(), role, decision.reason());
            }
        }
        return approved;
    }

    /**
     * AT4: a human takes the run. The next thing a worker does is stop; the step it is in finishes.
     *
     * <p>Deliberately not synchronized: taking over must work while {@link #run} is blocking, which
     * is exactly when a human would want it.
     */
    public String takeOver(String name) {
        WorkflowEngine engine = running.get(name);
        if (engine == null) {
            throw new IllegalStateException("the workflow has not been started: " + name);
        }
        engine.pause();
        log.warn("workflow {}: taken over by a human", name);
        return engine.finished() ? "done" : "taken over";
    }

    /**
     * AT4: hands the run back to the agents, from exactly where it stopped. Gates that were open
     * before the takeover are still open: a takeover does not approve anything.
     */
    public synchronized AgentRunner.RunReport handBack(String name, long timeoutMillis) {
        WorkflowEngine engine = running.get(name);
        if (engine == null) {
            throw new IllegalStateException("the workflow has not been started: " + name);
        }
        engine.unpause();
        log.info("workflow {}: handed back to the agents", name);
        return runner.run(engine, workers(engine.workflow()), timeoutMillis);
    }

    public Map<String, Object> status() {
        Map<String, Object> out = new LinkedHashMap<>();
        for (var entry : templates.entrySet()) {
            Map<String, Object> wf = new LinkedHashMap<>();
            wf.put("title", entry.getValue().title());
            wf.put("steps", entry.getValue().steps().size());
            WorkflowEngine engine = running.get(entry.getKey());
            if (engine == null) {
                wf.put("state", "not run");
                wf.put("status", List.of());
            } else {
                wf.put("state", engine.finished() ? "done"
                        : engine.paused() ? "taken over" : "in progress");
                List<Map<String, Object>> steps = new ArrayList<>();
                for (WorkflowEngine.StepStatus s : engine.status()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", s.id());
                    row.put("title", s.title());
                    row.put("agent", s.agent());
                    row.put("state", s.state().name().toLowerCase());
                    row.put("owner", s.owner());
                    steps.add(row);
                }
                wf.put("status", steps);
            }
            out.put(entry.getKey(), wf);
        }
        return out;
    }
}
