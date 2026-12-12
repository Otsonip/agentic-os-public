package fi.otsonip.agentic.app.delegate;

import fi.otsonip.agentic.app.llm.Llm;
import fi.otsonip.agentic.core.agent.AgentRegistry;
import fi.otsonip.agentic.core.artifact.ArtifactStore;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * DT2: handing a piece of work to another role.
 *
 * <p>The delegation returns before the work is done — that is the whole point, and the reason the
 * call can answer in milliseconds while three agents are still thinking. What the caller gets back
 * is a handle it can show; what the agents leave behind is an artifact and a registry state.
 *
 * <p>Nothing here is ambient: a delegation is a named role, a task, and an answer. It cannot call
 * tools, cannot approve gates, and cannot start another delegation — three agents delegating in a
 * loop is a fork bomb with a nicer name.
 */
public final class DelegateService {

    public enum State {RUNNING, DONE, FAILED}

    public record Delegation(String id, String role, String task, State state, String answer,
                             String error, long startedAt, long millis) {
        public Delegation done(String answer, long millis) {
            return new Delegation(id, role, task, State.DONE, answer, null, startedAt, millis);
        }

        public Delegation failed(String error, long millis) {
            return new Delegation(id, role, task, State.FAILED, null, error, startedAt, millis);
        }
    }

    private final Llm.Client client;
    private final AgentRegistry agents;
    private final ArtifactStore artifacts;
    private final ExecutorService pool;
    private final Map<String, Delegation> items = new ConcurrentHashMap<>();
    private final AtomicInteger seq = new AtomicInteger();

    public DelegateService(Llm.Client client, AgentRegistry agents, ArtifactStore artifacts) {
        this(client, agents, artifacts, Executors.newFixedThreadPool(4, r -> {
            Thread t = new Thread(r, "delegate");
            t.setDaemon(true);
            return t;
        }));
    }

    /** The executor is a parameter so a test can run the work inline and read the result at once. */
    public DelegateService(Llm.Client client, AgentRegistry agents, ArtifactStore artifacts,
                           ExecutorService pool) {
        this.client = client;
        this.agents = agents;
        this.artifacts = artifacts;
        this.pool = pool;
    }

    /** Starts the work and returns immediately. The answer arrives through {@link #get} and the card. */
    public Delegation start(String role, String task) {
        String cleanRole = role == null || role.isBlank() ? "agent" : role.trim();
        String cleanTask = task == null ? "" : task.trim();
        String id = "delegate-" + seq.incrementAndGet();

        Delegation running = new Delegation(id, cleanRole, cleanTask, State.RUNNING, null, null,
                System.currentTimeMillis(), 0);
        items.put(id, running);
        announce(id, cleanRole, cleanTask, AgentRegistry.Status.WORKING);

        pool.submit(() -> execute(running));
        return running;
    }

    private void execute(Delegation running) {
        long began = System.currentTimeMillis();
        try {
            Llm.Turn turn = client.chat(List.of(
                    Llm.Message.system(prompt(running.role())),
                    Llm.Message.user(running.task())), List.of());
            String answer = turn.content() == null ? "" : turn.content();
            if (artifacts != null && !answer.isBlank()) {
                artifacts.put("delegate", running.id(), running.role() + ".md", answer);
            }
            items.put(running.id(), running.done(answer, System.currentTimeMillis() - began));
        } catch (RuntimeException e) {
            items.put(running.id(), running.failed(String.valueOf(e.getMessage()),
                    System.currentTimeMillis() - began));
        } finally {
            announce(running.id(), running.role(), "", AgentRegistry.Status.IDLE);
        }
    }

    private String prompt(String role) {
        return "You are the " + role + " on a small team. Answer the task in at most five sentences, "
                + "in the same language as the task. Do not ask questions back; produce the result.";
    }

    private void announce(String id, String role, String task, AgentRegistry.Status status) {
        if (agents == null) {
            return;
        }
        try {
            if (agents.get(id).isEmpty()) {
                agents.register(id, role, "delegate", 0);
            }
            agents.heartbeat(id, status, task, 0);
        } catch (RuntimeException ignored) {
            // The registry is a lens on the work, not a precondition for it.
        }
    }

    public Optional<Delegation> get(String id) {
        return Optional.ofNullable(items.get(id));
    }

    /** Newest first: the card shows what was started last at the top. */
    public List<Delegation> list() {
        List<Delegation> out = new ArrayList<>(items.values());
        out.sort(Comparator.comparingLong(Delegation::startedAt).reversed());
        return out;
    }

    public int running() {
        return (int) items.values().stream().filter(d -> d.state() == State.RUNNING).count();
    }
}
