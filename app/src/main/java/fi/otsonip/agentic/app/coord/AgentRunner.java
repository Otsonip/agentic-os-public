package fi.otsonip.agentic.app.coord;

import fi.otsonip.agentic.core.coord.Claim;
import fi.otsonip.agentic.core.coord.ClaimRegistry;
import fi.otsonip.agentic.core.coord.WorkflowEngine;
import fi.otsonip.agentic.core.coord.WorkflowEngine.Step;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Executes a workflow with several agents in parallel.
 *
 * <p>This is the piece that turns the coordination primitives into an actual multi-agent system.
 * Each worker thread is one agent; it repeats three steps until the workflow is done or stalls:
 *
 * <ol>
 *   <li><b>pick</b> a ready step it is allowed to run (dependencies green, unclaimed),</li>
 *   <li><b>lease</b> the step's shared area, if it has one — this is where two agents that want the
 *       same file stop interleaving and take turns,</li>
 *   <li><b>execute</b> the step, then complete or fail it and release the lease.</li>
 * </ol>
 *
 * <p>Ordering guarantees come from {@link WorkflowEngine}; mutual exclusion comes from
 * {@link ClaimRegistry}. The runner itself holds no authority: it can only do what those two allow,
 * which is why its concurrency is safe by construction rather than by careful coding.
 *
 * <p>Stall detection is deliberate: if nobody can make progress for a while (everything left is
 * blocked, failed or waiting for a human), the run stops and reports instead of spinning forever.
 */
public final class AgentRunner {

    private static final Logger log = LoggerFactory.getLogger(AgentRunner.class);

    /** One agent: an identity used for leases, and the role it is allowed to act as. */
    public record Worker(String agentId, String role) {
    }

    /** What a step needs to know about the world. */
    public record StepContext(String workflowId, String stepId, String title, String agent) {
    }

    /** Performs the actual work of a step. Throw to fail it. */
    public interface Handler {
        String execute(StepContext context) throws Exception;
    }

    public record StepOutcome(String stepId, String agentId, boolean ok, String summary, long millis) {
    }

    public record RunReport(String workflowId, boolean finished, List<StepOutcome> outcomes,
                            int conflicts, long millis, String note) {
    }

    private final Coordinator coordinator;
    private final Handler handler;
    /** CP0/AT0: the control plane's registry; null means a run that reports to nobody. */
    private final fi.otsonip.agentic.core.agent.AgentRegistry agents;
    /** AT3: where a step's output becomes a file; null means the run leaves no artifacts. */
    private final fi.otsonip.agentic.core.artifact.ArtifactStore artifacts;
    private final List<StepOutcome> outcomes = Collections.synchronizedList(new ArrayList<>());
    private final AtomicInteger conflicts = new AtomicInteger();

    public AgentRunner(Coordinator coordinator, Handler handler) {
        this(coordinator, handler, null);
    }

    /**
     * The same runner, reporting each worker to the registry so a board can show the run while it
     * happens. Best effort: a registry that throws is logged and never fails a step.
     */
    public AgentRunner(Coordinator coordinator, Handler handler,
                       fi.otsonip.agentic.core.agent.AgentRegistry agents) {
        this(coordinator, handler, agents, null);
    }

    public AgentRunner(Coordinator coordinator, Handler handler,
                       fi.otsonip.agentic.core.agent.AgentRegistry agents,
                       fi.otsonip.agentic.core.artifact.ArtifactStore artifacts) {
        this.coordinator = coordinator;
        this.handler = handler;
        this.agents = agents;
        this.artifacts = artifacts;
    }

    public RunReport run(WorkflowEngine engine, List<Worker> workers, long timeoutMillis) {
        String workflowId = engine.workflow().id();
        long start = System.currentTimeMillis();

        ExecutorService pool = Executors.newFixedThreadPool(Math.max(1, workers.size()), runnable -> {
            Thread t = new Thread(runnable);
            t.setName("agent-" + t.getId());
            t.setDaemon(true);
            return t;
        });
        try {
            for (Worker w : workers) {
                report(w, workflowId, fi.otsonip.agentic.core.agent.AgentRegistry.Status.IDLE, null);
                pool.submit(() -> loop(engine, w, start, timeoutMillis));
            }
            pool.shutdown();
            if (!pool.awaitTermination(timeoutMillis + 5_000, TimeUnit.MILLISECONDS)) {
                pool.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            pool.shutdownNow();
        }

        List<StepOutcome> copy;
        synchronized (outcomes) {
            copy = List.copyOf(outcomes);
            outcomes.clear();
        }
        int consumedConflicts = conflicts.getAndSet(0);
        long millis = System.currentTimeMillis() - start;
        String note = engine.finished() ? "done" : stallReason(engine);
        log.info("workflow {}: {} steps, {} conflicts, {} ms, {}",
                workflowId, copy.size(), consumedConflicts, millis, note);
        return new RunReport(workflowId, engine.finished(), copy, consumedConflicts, millis, note);
    }

    private void loop(WorkflowEngine engine, Worker worker, long start, long timeoutMillis) {
        int idleRounds = 0;
        try {
            workLoop(engine, worker, start, timeoutMillis);
        } finally {
            report(worker, null, fi.otsonip.agentic.core.agent.AgentRegistry.Status.DONE, null);
        }
    }

    private void workLoop(WorkflowEngine engine, Worker worker, long start, long timeoutMillis) {
        int idleRounds = 0;
        while (System.currentTimeMillis() - start < timeoutMillis) {
            if (engine.finished() || engine.paused()) {
                // AT4: a paused run leaves its state exactly as it is; unpausing and running again
                // continues from the same graph, which is what L-02 already guarantees across restarts.
                return;
            }
            Step step = pick(engine, worker.role());
            if (step == null) {
                idleRounds++;
                // Roughly two seconds of nothing to do means the workflow is stuck on a gate,
                // a failed dependency, or another agent that needs a human.
                if (idleRounds > 100) {
                    return;
                }
                sleep(20);
                continue;
            }
            idleRounds = 0;

            Claim lease = null;
            if (step.area() != null && !step.area().isBlank()) {
                try {
                    lease = coordinator.claim(step.area(), worker.agentId(),
                            Claim.Mode.EXCLUSIVE, ClaimRegistry.DEFAULT_TTL_MILLIS);
                } catch (ClaimRegistry.ClaimConflictException e) {
                    conflicts.incrementAndGet();
                    sleep(40);      // someone else is writing that area; try again shortly
                    continue;
                }
            }

            boolean started;
            try {
                engine.begin(step.id(), worker.agentId());
                started = true;
            } catch (IllegalStateException e) {
                started = false;    // another worker won the race, or a dependency regressed
            }
            if (!started) {
                release(step, worker, lease);
                continue;
            }

            long began = System.currentTimeMillis();
            report(worker, null, fi.otsonip.agentic.core.agent.AgentRegistry.Status.WORKING, step.title());
            try {
                String summary = handler.execute(
                        new StepContext(engine.workflow().id(), step.id(), step.title(), worker.agentId()));
                engine.complete(step.id(), worker.agentId());
                String text = summary == null ? "" : summary;
                publish(engine.workflow().id(), step.id(), text);
                outcomes.add(new StepOutcome(step.id(), worker.agentId(), true,
                        text, System.currentTimeMillis() - began));
            } catch (Exception e) {
                engine.fail(step.id(), worker.agentId(), e.getMessage());
                outcomes.add(new StepOutcome(step.id(), worker.agentId(), false,
                        String.valueOf(e.getMessage()), System.currentTimeMillis() - began));
            } finally {
                release(step, worker, lease);
                report(worker, null, fi.otsonip.agentic.core.agent.AgentRegistry.Status.IDLE, null);
            }
        }
    }

    /**
     * AT3: a finished step's answer becomes an artifact named after the step. The name is stable on
     * purpose — a second run of the same workflow makes v2 instead of silently replacing v1.
     */
    private void publish(String workflowId, String stepId, String text) {
        if (artifacts == null || text == null || text.isBlank()) {
            return;
        }
        try {
            artifacts.put(workflowId, stepId, stepId + ".md", text);
        } catch (RuntimeException e) {
            log.warn("artifact for {}/{} could not be written: {}", workflowId, stepId, e.toString());
        }
    }

    /**
     * AT0: what this worker is doing, published as a state change. The registry decides presence from
     * the heartbeat's age, so an abandoned run turns stale by itself instead of lying here.
     */
    private void report(Worker worker, String workflowId,
                        fi.otsonip.agentic.core.agent.AgentRegistry.Status status, String task) {
        if (agents == null) {
            return;
        }
        try {
            if (agents.get(worker.agentId()).isEmpty()) {
                agents.register(worker.agentId(), worker.role(),
                        workflowId == null ? "workflow" : workflowId, 0);
            }
            agents.heartbeat(worker.agentId(), status, task == null ? "" : task, 0);
        } catch (RuntimeException e) {
            log.warn("agent registry unavailable for {}: {}", worker.agentId(), e.toString());
        }
    }

    private Step pick(WorkflowEngine engine, String role) {
        for (String id : engine.ready()) {
            Step s = engine.workflow().steps().stream()
                    .filter(x -> x.id().equals(id))
                    .findFirst()
                    .orElse(null);
            if (s == null) {
                continue;
            }
            if (!"any".equals(s.agent()) && !s.agent().equals(role)) {
                continue;
            }
            return s;
        }
        return null;
    }

    private void release(Step step, Worker worker, Claim lease) {
        if (lease != null) {
            coordinator.release(step.area(), worker.agentId(), lease.fence());
        }
    }

    private static String stallReason(WorkflowEngine engine) {
        Map<String, Long> counts = new LinkedHashMap<>();
        for (WorkflowEngine.StepStatus s : engine.status()) {
            counts.merge(s.state().name().toLowerCase(), 1L, Long::sum);
        }
        return counts.toString();
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
