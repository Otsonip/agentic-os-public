package fi.otsonip.agentic.app.agent;

import fi.otsonip.agentic.app.llm.Llm;
import fi.otsonip.agentic.core.graph.ProcessGraph;
import fi.otsonip.agentic.core.protocol.UiProtocol.Surface;
import fi.otsonip.agentic.core.sim.SimulationEngine;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * One conversation + one live model (graph, overrides, simulation, surface).
 *
 * <p>Deliberately in-memory and single-node: the persistence story is a later phase, and pretending
 * otherwise early would add a database without adding a single feature.
 */
public final class AgentSession {

    public record ChatEntry(String role, String text, String at) {
    }

    public record ToolTrace(String name, String args, String result, boolean ok, double durationMs) {
    }

    private int rehydrated;
    private final String id;
    /** Owner of this conversation. Null only for tests and background runs with no request. */
    private final String userId;
    private final List<ChatEntry> chat = new ArrayList<>();
    private final List<Llm.Message> messages = new ArrayList<>();
    private final Map<String, Map<String, Double>> overrides = new LinkedHashMap<>();
    private final List<ToolTrace> traces = new ArrayList<>();

    private Surface surface = Surface.empty("chart");
    private ProcessGraph graph;
    private SimulationEngine.Result result;
    private long seed = 20261108L;
    private int iterations = 5000;
    /** {@code 2d} or {@code 3d}. Chosen by the model via the {@code view.set} tool, or by the user. */
    private String viewMode = "2d";
    /** The digest sent in place of older messages on the last turn, or null when nothing was dropped. */
    private String lastDigest;
    /** UI language of this conversation. Travels with the session, not with the thread. */
    private Locale locale = fi.otsonip.agentic.app.i18n.Languages.DEFAULT;
    /**
     * True when the last answer offered to build something. It is what makes a bare "yes" work:
     * a bare affirmation is a build request only because the turn before it asked the question.
     */
    private boolean buildOffered;
    /** Tools the model pulled out of the catalog this session. A grant is per session, never global. */
    private final java.util.Set<String> grantedTools = new java.util.LinkedHashSet<>();
    /** Where untrusted content came from in this session: a document, a file, a page. */
    private final java.util.Set<String> untrustedSources = new java.util.LinkedHashSet<>();

    public void grantTool(String name) {
        if (name != null && !name.isBlank()) {
            grantedTools.add(name);
        }
    }

    public java.util.Set<String> grantedTools() {
        return java.util.Collections.unmodifiableSet(grantedTools);
    }

    public AgentSession(String id) {
        this(id, null);
    }

    public AgentSession(String id, String userId) {
        this.id = id;
        this.userId = userId;
    }

    /** How many past messages this session inherited; 0 for a genuinely new conversation. */
    public int rehydrated() {
        return rehydrated;
    }

    public void rehydrated(int count) {
        this.rehydrated = count;
    }

    public String id() {
        return id;
    }

    public String userId() {
        return userId;
    }

    /** Coordination identity of this session, e.g. {@code agent-5f933a}. */
    public String agentId() {
        return "agent-" + id.substring(0, Math.min(6, id.length()));
    }

    public List<ChatEntry> chat() {
        return chat;
    }

    public List<Llm.Message> messages() {
        return messages;
    }

    public Map<String, Map<String, Double>> overrides() {
        return overrides;
    }

    public List<ToolTrace> traces() {
        return traces;
    }

    public Surface surface() {
        return surface;
    }

    public void surface(Surface s) {
        this.surface = s;
    }

    public ProcessGraph graph() {
        return graph;
    }

    public void graph(ProcessGraph g) {
        this.graph = g;
    }

    public SimulationEngine.Result result() {
        return result;
    }

    public void result(SimulationEngine.Result r) {
        this.result = r;
    }

    public long seed() {
        return seed;
    }

    public void seed(long seed) {
        this.seed = seed;
    }

    public int iterations() {
        return iterations;
    }

    public void iterations(int iterations) {
        this.iterations = iterations;
    }

    public String viewMode() {
        return viewMode;
    }

    public Locale locale() {
        return locale;
    }

    /** Set once per request from the resolved locale; never read from LocaleContextHolder later. */
    public void locale(Locale next) {
        this.locale = fi.otsonip.agentic.app.i18n.Languages.normalise(next);
    }

    public String lastDigest() {
        return lastDigest;
    }

    public void lastDigest(String digest) {
        this.lastDigest = digest;
    }

    public void viewMode(String mode) {
        this.viewMode = "3d".equals(mode) ? "3d" : "2d";
    }

    public void say(String role, String text) {
        chat.add(new ChatEntry(role, text, Instant.now().toString()));
    }

    public void trace(ToolTrace t) {
        traces.add(t);
        if (traces.size() > 200) {
            traces.remove(0);
        }
    }

    /** Effective parameter vector for a node, i.e. baseline merged with what-if overrides. */
    public Map<String, Double> effectiveParameters(String nodeId) {
        Map<String, Double> out = new LinkedHashMap<>();
        if (graph == null) {
            return out;
        }
        graph.node(nodeId).ifPresent(n -> out.putAll(n.parameters()));
        out.putAll(overrides.getOrDefault(nodeId, Map.of()));
        return out;
    }

    public boolean buildOffered() {
        return buildOffered;
    }

    public void buildOffered(boolean value) {
        this.buildOffered = value;
    }

    /**
     * Records that this session has seen content from a source nobody vouches for. It is the first half of
     * provenance: the second is that every later write names the sources it had seen.
     */
    public void sawUntrusted(String source) {
        if (source != null && !source.isBlank()) {
            untrustedSources.add(source);
        }
    }

    /** The untrusted sources this session has seen, oldest first. */
    public java.util.Set<String> untrusted() {
        return java.util.Collections.unmodifiableSet(untrustedSources);
    }
}
