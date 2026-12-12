package fi.otsonip.agentic.app.agent;

import fi.otsonip.agentic.app.auth.CurrentUser;
import fi.otsonip.agentic.app.llm.Llm;
import fi.otsonip.agentic.app.render.Bindings;
import fi.otsonip.agentic.app.render.SurfaceFactory;
import fi.otsonip.agentic.app.render.UiRenderer;
import fi.otsonip.agentic.core.graph.ProcessGraph;
import fi.otsonip.agentic.core.registry.ComponentRegistry;
import fi.otsonip.agentic.core.agent.AgentRegistry.Status;
import fi.otsonip.agentic.core.sim.SimulationEngine;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The agentic loop: user turn in, model turn out, tools executed in between, surface re-rendered.
 *
 * <p>Invariants this class maintains (and the ones the TLA+ spec in {@code spec/tla} checks):
 * <ul>
 *   <li>a tool result is always appended before the next model turn,</li>
 *   <li>the loop is bounded by {@code maxTurns}, so a model that keeps calling tools cannot hang
 *       the session,</li>
 *   <li>a surface only ever reaches the session through validation,</li>
 *   <li>the numbers in the UI come from {@link SimulationEngine}, never from the model.</li>
 * </ul>
 */
public final class AgentService {

    private static final Logger log = LoggerFactory.getLogger(AgentService.class);

    /**
     * Progress sink for a running turn.
     *
     * <p>Event types: {@code turn} (model call starting), {@code tool} (tool executed: name, ok,
     * ms, args, result), {@code surface} (rendered HTML changed), {@code text} (final answer),
     * {@code limit} (max-turns hit), {@code error} (provider failure). Payloads are plain maps so
     * a transport can serialize them without the loop knowing what a transport is.
     */
    @FunctionalInterface
    public interface Listener {
        void on(String type, Map<String, Object> data);

        Listener NOOP = (type, data) -> {
        };
    }

    private final Map<String, AgentSession> sessions = new ConcurrentHashMap<>();
    /** Sessions whose running turn was asked to stop; cleared when the next turn starts. */
    private final java.util.Set<String> cancelled = ConcurrentHashMap.newKeySet();
    private final Llm.Client llm;
    private final Tools tools;
    private final SimulationEngine engine;
    private final UiRenderer renderer;
    private final ComponentRegistry registry;
    private final CurrentUser currentUser;
    private final int maxTurns;
    /** How many corrections a single turn may receive after a tool refused its arguments. */
    private final int repairAttempts;
    /**
     * What the model is allowed to see. The session keeps everything; only the request is trimmed, so
     * the transcript, the UI and a report all still have the whole conversation.
     */
    private ContextBudget budget = new ContextBudget(6000);
    /** W3+: what the context looked like on every model call; null in tests that do not care. */
    public fi.otsonip.agentic.app.ops.ContextTelemetry telemetry;
    /** W3+: the transcript a new session inherits from the person's previous one; null disables it. */
    public fi.otsonip.agentic.core.memory.Memory memory;
    /** Absolute tool-offer boundary for a turn; used by the tests to prove "closed" means empty. */
    /** Facts the product can state about itself; null means the talk profile says nothing. */
    private SelfKnowledge self;
    /** CP0's registry; null in tests and in any build without one, where reporting is simply off. */
    private final fi.otsonip.agentic.core.agent.AgentRegistry agents;
    /** Where a conversational agent says it works until areas are granted by the AT work. */
    static final String CHAT_AREA = "chat";
    private final String systemPrompt;
    /** The agent's own user-visible copy; the language itself rides on the session. */
    private final fi.otsonip.agentic.app.i18n.Messages messages =
            fi.otsonip.agentic.app.i18n.Messages.defaults();

    public AgentService(Llm.Client llm, Tools tools, SimulationEngine engine, UiRenderer renderer,
                        ComponentRegistry registry, int maxTurns) {
        this(llm, tools, engine, renderer, registry, maxTurns, new CurrentUser());
    }

    public AgentService(Llm.Client llm, Tools tools, SimulationEngine engine, UiRenderer renderer,
                        ComponentRegistry registry, int maxTurns, int repairAttempts) {
        this(llm, tools, engine, renderer, registry, maxTurns, new CurrentUser(), null, repairAttempts);
    }

    public AgentService(Llm.Client llm, Tools tools, SimulationEngine engine, UiRenderer renderer,
                        ComponentRegistry registry, int maxTurns, CurrentUser currentUser) {
        this(llm, tools, engine, renderer, registry, maxTurns, currentUser, null);
    }

    /** Wired once at startup; a test may leave it null and the talk profile stays generic. */
    public AgentService withSelfKnowledge(SelfKnowledge knowledge) {
        this.self = knowledge;
        return this;
    }

    /** Default repair budget for callers that do not care: four attempts, the product default. */
    private static final int DEFAULT_REPAIRS = 4;

    /**
     * The same loop, reporting itself to the control plane's registry. Reporting is best effort and
     * can never fail a turn: bookkeeping is not the answer's precondition.
     */
    public AgentService(Llm.Client llm, Tools tools, SimulationEngine engine, UiRenderer renderer,
                        ComponentRegistry registry, int maxTurns, CurrentUser currentUser,
                        fi.otsonip.agentic.core.agent.AgentRegistry agents) {
        this(llm, tools, engine, renderer, registry, maxTurns, currentUser, agents, DEFAULT_REPAIRS);
    }

    public AgentService(Llm.Client llm, Tools tools, SimulationEngine engine, UiRenderer renderer,
                        ComponentRegistry registry, int maxTurns, CurrentUser currentUser,
                        fi.otsonip.agentic.core.agent.AgentRegistry agents, int repairAttempts) {
        this.agents = agents;
        this.repairAttempts = Math.max(1, Math.min(5, repairAttempts));
        this.llm = llm;
        this.tools = tools;
        this.engine = engine;
        this.renderer = renderer;
        this.registry = registry;
        this.currentUser = currentUser;
        this.maxTurns = maxTurns;
        this.systemPrompt = buildSystemPrompt();
    }

    /**
     * The session for this browser session <em>and</em> this user.
     *
     * <p>Keying by the HTTP session id alone would leak a conversation across a user switch: Spring
     * keeps the same session id after a re-login, so the next person in the same browser would
     * inherit the previous transcript. The map key therefore carries the user, while the session's
     * own id stays the raw value so coordination identities remain stable.
     */
    public AgentSession session(String id) {
        return session(id, currentUser.username());
    }

    public AgentSession session(String id, String userId) {
        String key = (userId == null || userId.isBlank() ? "anon" : userId) + ":" + id;
        return sessions.computeIfAbsent(key, k -> {
            AgentSession s = new AgentSession(id, userId);
            s.messages().add(Llm.Message.system(systemPrompt));
            // A restart used to look like amnesia: the transcript was on disk, the model saw nothing.
            var carried = SessionMemory.rehydrate(memory, userId, id, SessionMemory.MAX_TURNS);
            s.messages().addAll(carried);
            s.rehydrated(carried.isEmpty() ? 0 : carried.size() - 1);
            return s;
        });
    }

    public String provider() {
        return llm.provider();
    }

    public ComponentRegistry registry() {
        return registry;
    }

    public Tools tools() {
        return tools;
    }

    /** Runs one user turn to completion and returns the assistant's final text. */
    /** Wiring hook: the budget comes from configuration and defaults to 6000 tokens. */
    public AgentService budget(int maxTokens) {
        this.budget = new ContextBudget(maxTokens);
        return this;
    }

    public String chat(String sessionId, String userText) {
        return chat(sessionId, userText, Listener.NOOP);
    }

    /** Asks the running turn for this session to stop at the next step boundary. */
    public void cancel(String sessionId) {
        cancelled.add(sessionId);
    }

    /** Replaces the current surface, e.g. when a saved view is restored. */
    public String showSurface(String sessionId, fi.otsonip.agentic.core.protocol.UiProtocol.Surface surface) {
        return showSurface(sessionId, surface, null);
    }

    /** Restores a saved view together with the graph it was drawn from, so the diagram survives. */
    public String showSurface(String sessionId, fi.otsonip.agentic.core.protocol.UiProtocol.Surface surface,
                              fi.otsonip.agentic.core.graph.ProcessGraph graph) {
        AgentSession s = session(sessionId);
        synchronized (s) {
            s.surface(surface);
            if (graph != null) {
                s.graph(graph);
            }
            return render(s);
        }
    }

    /**
     * The same turn, but reporting progress while it runs.
     *
     * <p>The loop is already step-shaped, so streaming is a listener rather than a second code
     * path: {@code turn} before each model call, {@code tool} after each tool result, and
     * {@code surface} whenever the rendered HTML actually changed. A transport (SSE) just maps
     * those onto the wire; nothing about the loop's guarantees moves.
     */
    public String chat(String sessionId, String userText, Listener listener) {
        return chat(session(sessionId), userText, listener);
    }

    /**
     * The session is resolved by the caller, on the request thread: on a worker thread the security
     * context is empty, so {@code currentUser} would be null and the turn would run in a session
     * with no user — losing the owner of the view, its versions and its key.
     */
    public String chat(AgentSession s, String userText, Listener listener) {
        synchronized (s) {
            tools.beginTurn(s);
            reportAgent(s, Status.WORKING, userText);
            boolean build = wantsArtifact(userText) || (s.buildOffered() && isAffirmative(userText));
            // The offered list is the boundary, not a suggestion: what the model is allowed to call
            // this turn is decided here, once, and enforced below.
            // A conversation gets the read-only self tools, never the builders: "what can you do"
            // is answerable from data, and nothing on a talk turn can draw.
            List<Llm.ToolSpec> offered = build ? tools.specsFor(s) : tools.selfSpecs();
            java.util.Set<String> offeredNames = offered.stream().map(Llm.ToolSpec::name)
                    .collect(java.util.stream.Collectors.toCollection(java.util.LinkedHashSet::new));
            applyLanguage(s, build);
            s.say("user", userText);
            // The marker is invisible in the transcript but repeats the language rule right next to
            // the request: weak models follow an instruction in the user turn more reliably than one
            // in a long system message.
            s.messages().add(Llm.Message.user(
                    "en".equals(s.locale().getLanguage())
                            ? "[Answer in English. Tool output may be in Finnish — never copy its language.]\n" + userText
                            : userText));
            cancelled.remove(s.id());
            String lastSurface = null;
            int repairs = 0;
            String lastError = null;
            Map<String, Integer> seen = new LinkedHashMap<>();
            Map<String, String> failedErrors = new LinkedHashMap<>();
            boolean surfaceReady = false;
            // Once the surface is on screen the turn's job is to say so. Keeping the builders on
            // offer let a real model re-render fourteen times and end with "Stopped: the tool-turn
            // limit" — a correct loop and a useless answer. Closing the list forces prose.
            boolean toolsClosed = false;
            try {
                for (int turn = 0; turn < maxTurns; turn++) {
                    if (cancelled.remove(s.id())) {
                        String text = messages.t("chat.status.cancelled", s.locale());
                        s.say("assistant", text);
                        emit(listener, "text", Map.of("text", text));
                        emitSurface(s, listener, lastSurface);
                        return text;
                    }
                    if (turn == Math.max(1, maxTurns - 3)) {
                        // Models do not know how much budget they have; telling them is cheaper
                        // than watching a weak model burn the last turns on more tool calls.
                        s.messages().add(Llm.Message.user("[system] You have "
                                + (maxTurns - turn) + " turns left in this run. "
                                + "Stop calling tools and write the answer for the person."));
                    }
                    emit(listener, "turn", Map.of("index", turn + 1, "max", maxTurns));
                    // A read-only self tool is offered once: its answer is already in the
                    // transcript, and offering it again is how a model ends up fetching the same
                    // facts five times instead of answering.
                    // Progressive disclosure: a search this turn must widen the list this turn. Recomputed
                    // here, not once before the loop, or a granted tool would only exist in the answer.
                    if (build && tools.progressiveTools && !toolsClosed) {
                        List<Llm.ToolSpec> widened = tools.specsFor(s);
                        offered = widened;
                        widened.forEach(spec -> offeredNames.add(spec.name()));
                    }
                    List<Llm.ToolSpec> offeredNow = toolsClosed ? List.of()
                            : offered.stream().filter(spec -> offeredNames.contains(spec.name())).toList();
                    List<Llm.Message> prompt = budget.fit(s.messages());
                    String digest = prompt.stream()
                            .filter(m -> m.content() != null && m.content().startsWith("[session digest]"))
                            .map(Llm.Message::content).findFirst().orElse(null);
                    if (digest != null && !digest.equals(s.lastDigest())) {
                        // Visible, not silent: the user can see that older turns were summarised and
                        // read the summary the model actually got.
                        s.lastDigest(digest);
                        emit(listener, "digest", Map.of("text", digest));
                    }
                    long callStarted = System.nanoTime();
                    Llm.Turn t = llm.chat(prompt, offeredNow,
                            delta -> {
                                if (delta != null && !delta.isEmpty()) {
                                    emit(listener, "delta", Map.of("text", delta));
                                }
                            });
                    if (telemetry != null) {
                        telemetry.record(new fi.otsonip.agentic.app.ops.ContextTelemetry.Call(
                                java.time.Instant.now(), s.id(), s.userId(), s.agentId(), llm.provider(),
                                budget.maxTokens(), fi.otsonip.agentic.app.agent.ContextBudget.chars(prompt) / 4,
                                s.messages().size(), prompt.size(), digest != null,
                                digest == null ? 0 : digest.length(),
                                (System.nanoTime() - callStarted) / 1_000_000));
                    }
                    if (t.toolCalls().isEmpty()) {
                        String text = t.content() == null || t.content().isBlank()
                                ? "Done." : t.content();
                        s.say("assistant", text);
                        s.messages().add(Llm.Message.assistant(text));
                        // An offer to build must survive until the next message, or "kyllä" is
                        // small talk and the user never gets the thing that was offered.
                        s.buildOffered(!build && offersToBuild(text));
                        emit(listener, "text", Map.of("text", text));
                        lastSurface = emitSurface(s, listener, lastSurface);
                        return text;
                    }
                    s.messages().add(Llm.Message.assistant(t.toolCalls()));
                    boolean failedThisTurn = false;
                    String failedTool = null;
                    for (Llm.ToolCall call : t.toolCalls()) {
                        String signature = call.name() + "|" + call.arguments();
                        int repeated = seen.merge(signature, 1, Integer::sum);
                        long started = System.nanoTime();
                        // Weak models get stuck replaying a call that already succeeded ("load the
                        // graph" fourteen times), or keep re-rendering a surface that is already on
                        // screen. Executing either again teaches nothing, so we return a correction
                        // instead: the loop stays honest and the model is told what to do next.
                        boolean uiTool = call.name() != null && call.name().startsWith("ui.");
                        boolean failedExecution = false;
                        String result;
                        if (call.name() == null || !offeredNames.contains(call.name())) {
                            // A model that answers with a tool nobody offered is not obeyed: the
                            // authority of the agent is the list it was given, and a call outside it
                            // is a mistake with a correction, not an extra capability.
                            result = notOfferedCorrection(call.name(), build, offeredNames);
                        } else if (repeated > 2 || (uiTool && surfaceReady)) {
                            result = repeatCorrection(call.name());
                            toolsClosed = true;   // the picture is drawn; the next word must be prose
                            // Repeating a call that already failed is still a failed attempt: the
                            // model is stuck, and the budget is what ends the loop honestly.
                            if (failedErrors.containsKey(signature)) {
                                result = failedErrors.get(signature);
                                failedExecution = true;
                            }
                        } else {
                            result = tools.execute(s, call);
                            // Only an executed call that failed counts against the repair budget.
                            // A guard message ("you already rendered", "that tool was not offered")
                            // is guidance, and charging guidance would spend the budget on the loop
                            // protecting itself.
                            if (!result.contains("\"ok\":true")) {
                                failedExecution = true;
                                failedErrors.put(signature, result);
                            }
                            if (uiTool && result.contains("\"ok\":true")) {
                                surfaceReady = true;
                                toolsClosed = true;
                            }
                        }
                        double ms = (System.nanoTime() - started) / 1_000_000.0;
                        boolean ok = result.contains("\"ok\":true");
                        s.trace(new AgentSession.ToolTrace(call.name(), call.arguments(), truncate(result),
                                ok, Math.round(ms * 100) / 100.0));
                        s.messages().add(Llm.Message.tool(call.id(), result));
                        if (!ok) {
                            if (failedExecution) {
                                lastError = result;
                                failedThisTurn = true;
                                failedTool = call.name();
                            }
                        } else if (call.name() != null && call.name().startsWith("self.")) {
                            offeredNames.remove(call.name());
                            if ("self.view".equals(call.name())) {
                                surfaceReady = true;   // the map is drawn; more ui calls add nothing
                                toolsClosed = true;
                            }
                        }
                        Map<String, Object> event = new LinkedHashMap<>();
                        event.put("name", call.name());
                        event.put("ok", ok);
                        event.put("ms", Math.round(ms * 100) / 100.0);
                        event.put("args", call.arguments());
                        event.put("result", truncate(result));
                        emit(listener, "tool", event);
                        lastSurface = emitSurface(s, listener, lastSurface);
                    }
                    if (failedThisTurn) {
                        // Something was refused this turn: hand the model a correction with the
                        // rule, the accepted arguments and one working example, then let it try
                        // again — up to the repair budget, which is separate from maxTurns.
                        repairs++;
                        if (repairs >= repairAttempts) {
                            String text = messages.t("chat.status.repairFailed", s.locale(),
                                    (failedTool == null ? "" : failedTool + ": ") + truncate(lastError));
                            s.say("assistant", text);
                            emit(listener, "error", Map.of("message", "repair budget spent"));
                            return text;
                        }
                        s.messages().add(Llm.Message.user("[järjestelmä] " + repairHint(repairs,
                                failedTool, lastError)));
                        lastError = null;
                    }
                }
                String text = messages.t("chat.status.limit", s.locale(), maxTurns);
                s.say("assistant", text);
                emit(listener, "limit", Map.of("maxTurns", maxTurns));
                return text;
            } catch (Llm.LlmException e) {
                log.warn("llm failure", e);
                String detail = e.getMessage() == null ? "" : e.getMessage();
                // A missing key is a setup instruction, not a model failure: showing it verbatim is
                // the difference between "something broke" and "do this one thing".
                String text = detail.startsWith("no model configured")
                        ? detail
                        : messages.t("chat.status.modelFailed", s.locale(), detail);
                s.say("assistant", text);
                emit(listener, "error", Map.of("message", e.getMessage() == null ? "" : e.getMessage()));
                return text;
            } finally {
                reportAgent(s, Status.IDLE, "");
            }
        }
    }

    /**
     * The correction that makes a retry worth trying: which rule was broken, what arguments the tool
     * accepts, and one call that would have worked. Attempts are numbered so the model can see that
     * the budget is finite without being told a number it cannot verify.
     */
    private String repairHint(int attempt, String tool, String error) {
        String name = tool == null ? "(unknown)" : tool;
        return "the tool " + name + " refused the call (attempt " + attempt + "/" + repairAttempts + "). "
                + "Error: " + truncate(error) + "\n"
                + "Allowed arguments: " + tools.argumentNames(name) + "\n"
                + "A working example: " + name + " " + tools.example(name) + "\n"
                + "Fix the call and try again. Do not repeat the same argument unchanged.";
    }

    /**
     * Commit 1 of the "live mode" work: a call outside the offered list is refused with a reason and
     * a next step. On a talk turn the reason is that this turn is a conversation at all — the model
     * was given no tools, so "I cannot draw this turn" is now enforced rather than requested.
     */
    private static String notOfferedCorrection(String tool, boolean build,
                                               java.util.Set<String> offered) {
        String name = tool == null ? "(no name)" : tool;
        if (!build) {
            return "{\"ok\":false,\"errors\":[\"no tools are offered on this turn: it is a conversation, "
                    + "not a build\"],\"hint\":\"Do not call tools. Answer in prose in the user's "
                    + "language, at most three sentences, and end with a question that offers the next "
                    + "step. If the user wants a view, say what you would build and invite them to ask "
                    + "for it.\"}";
        }
        return "{\"ok\":false,\"errors\":[\"tool not offered: " + name + "\"],"
                + "\"hint\":\"Call only what is in this list: " + String.join(", ", offered) + ".\"}";
    }

    /**
     * The correction returned when a model keeps replaying a call that already succeeded.
     *
     * <p>It is a normal tool result, not an exception: the loop's contract (a result for every call)
     * holds, and the model gets an actionable next step instead of a silent no-op.
     */
    private static String repeatCorrection(String tool) {
        String next = switch (tool == null ? "" : tool) {
            case "graph.load", "graph.write" -> "simulate.run";
            case "simulate.run" -> "ui.template {\"name\":\"scenario\"} or ui.render";
            case "ui.template", "ui.render", "ui.patch" -> "answer the person";
            case "host.fs.list", "host.fs.read", "coord.status" -> "move to the next step of the process";
            default -> "the next step";
        };
        return "{\"ok\":false,\"errors\":[\"you repeated the same call (" + tool
                + ") for the third time; it is done and the result does not need fetching again.\"],"
                + "\"hint\":\"Do not call this again. Next step: " + next + ".\"}";
    }

    /** Re-renders the surface and emits it only when the HTML actually changed. */
    private String emitSurface(AgentSession s, Listener listener, String previous) {
        // An empty workspace is not news: sending its placeholder would open the view panel on a
        // conversation that has nothing to show, which is exactly the coupling this page is
        // getting rid of.
        if (s.surface().components().isEmpty()) {
            return previous;
        }
        String html = render(s);
        if (!html.equals(previous)) {
            emit(listener, "surface", Map.of("html", html, "components", s.surface().components().size(),
                    "surfaceId", s.surface().surfaceId()));
        }
        return html;
    }

    /**
     * CP0: the agent says it exists and what it is doing. Best effort by contract — a registry that
     * throws must not turn a good answer into an error, and the catch is where that promise lives.
     */
    private void reportAgent(AgentSession s, Status status, String task) {
        if (agents == null) {
            return;
        }
        try {
            if (agents.get(s.agentId()).isEmpty()) {
                agents.register(s.agentId(), CHAT_AREA, s.userId(), 0);
            }
            agents.heartbeat(s.agentId(), status, task == null ? "" : task, 0);
        } catch (RuntimeException e) {
            log.warn("agent registry unavailable: {}", e.toString());
        }
    }

    private static void emit(Listener listener, String type, Map<String, Object> data) {
        if (listener == null) {
            return;
        }
        try {
            listener.on(type, data);
        } catch (RuntimeException e) {
            // A dead transport must never corrupt the turn: the loop keeps its invariants,
            // the listener is simply gone.
            log.debug("listener failed on {}: {}", type, e.toString());
        }
    }

    /** HTML for the current surface of a session. */
    public String surfaceHtml(String sessionId) {
        AgentSession s = session(sessionId);
        synchronized (s) {
            return render(s);
        }
    }

    /**
     * Interactive what-if: mutate one parameter, re-simulate, re-render. No model call — this is
     * the whole point of the split, and it stays in the low milliseconds.
     */
    public String whatIf(String sessionId, String nodeId, String param, double value) {
        AgentSession s = session(sessionId);
        synchronized (s) {
            if (s.graph() == null) {
                return render(s);
            }
            s.overrides().computeIfAbsent(nodeId, k -> new LinkedHashMap<>()).put(param, value);
            SimulationEngine.Result r = engine.run(s.graph(), s.overrides(),
                    new SimulationEngine.Config(s.iterations(), s.seed(), null));
            s.result(r);
            return render(s);
        }
    }

    public String reset(String sessionId) {
        AgentSession s = session(sessionId);
        synchronized (s) {
            s.overrides().clear();
            return render(s);
        }
    }

    public Map<String, Object> state(String sessionId) {
        AgentSession s = session(sessionId);
        synchronized (s) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("sessionId", s.id());
            m.put("provider", llm.provider());
            m.put("graph", s.graph() == null ? null : s.graph().id());
            m.put("overrides", s.overrides());
            m.put("seed", s.seed());
            m.put("iterations", s.iterations());
            m.put("surfaceId", s.surface().surfaceId());
            m.put("components", s.surface().components().size());
            m.put("messages", s.messages().size());
            m.put("traces", s.traces());
            m.put("metrics", s.result() == null ? null : Map.of(
                    "p10", SurfaceFactory.round(s.result().project().p10()),
                    "p50", SurfaceFactory.round(s.result().project().p50()),
                    "p90", SurfaceFactory.round(s.result().project().p90()),
                    "latencyMicros", SurfaceFactory.round(s.result().latencyMicros()),
                    "iterations", s.result().iterations(),
                    "criticalPath", s.result().criticalPath()));
            return m;
        }
    }

    /** Switches the projection of the current surface. No model call, no re-simulation. */
    public String setView(String sessionId, String mode) {
        AgentSession s = session(sessionId);
        synchronized (s) {
            s.viewMode(mode);
            return render(s);
        }
    }

    public String viewMode(String sessionId) {
        return session(sessionId).viewMode();
    }

    /**
     * Renders any stored surface (a historical version) with this session's bindings, graph and
     * locale — the same context the live surface gets, so time travel shows the numbers that would
     * have been drawn, not a stripped-down copy.
     */
    public String renderSurface(String sessionId, fi.otsonip.agentic.core.protocol.UiProtocol.Surface surface) {
        AgentSession s = session(sessionId);
        synchronized (s) {
            ensureResult(s);
            Map<String, ProcessGraph> graphs = new LinkedHashMap<>();
            if (s.graph() != null) {
                graphs.put(s.graph().id(), s.graph());
            }
            Bindings bindings = s.result() == null ? Bindings.empty() : SurfaceFactory.bindings(s.result());
            return renderer.render(surface,
                    new UiRenderer.Context(bindings, graphs, surface.surfaceId(), s.viewMode(), s.locale()));
        }
    }

    /**
     * The numbers on a view exist whether or not the model has run: the simulator is deterministic
     * and the graph is the input. A stored view opened in a fresh session used to render
     * {@code ?metrics.p50} and "No graph." — the surface asked for data nobody had computed.
     * One baseline run, once per session, is enough and costs milliseconds.
     */
    private void ensureResult(AgentSession s) {
        if (s.result() != null || s.graph() == null) {
            return;
        }
        try {
            s.result(engine.run(s.graph(), s.overrides(),
                    new SimulationEngine.Config(s.iterations(), s.seed(), null)));
        } catch (RuntimeException e) {
            log.warn("baseline simulation failed for session {}: {}", s.id(), e.toString());
        }
    }

    private String render(AgentSession s) {
        ensureResult(s);
        Map<String, ProcessGraph> graphs = new LinkedHashMap<>();
        if (s.graph() != null) {
            graphs.put(s.graph().id(), s.graph());
        }
        Bindings bindings = s.result() == null ? Bindings.empty() : SurfaceFactory.bindings(s.result());
        return renderer.render(s.surface(),
                new UiRenderer.Context(bindings, graphs, s.surface().surfaceId(), s.viewMode(), s.locale()));
    }

    private String buildSystemPrompt() {
        return """
                You are the agent of the agentic-os core. Your job is to turn the user's description into a
                process, simulate it and build a user interface from it. You never write HTML or code — you
                only use tools.

                ## Workflow
                1. graph.load (or graph.write if the user describes their own process)
                2. simulate.run
                3. ui.render or ui.template

                If the user asks about this system itself — what it is, how it is built — call
                self.describe first. If they then ask to see it, call self.view: that one call draws
                the structure map and finishes the job. Do not follow self.view with graph.load,
                simulate.run or ui.template — the map is already on screen and has no percentiles on
                purpose. Describe a map using only the node labels the tool returned: it was not
                simulated, so do not invent phase names, timings or counts.
                The graphs self.describe names are structure maps, not processes: simulate.run and
                ui.template scenario both refuse them. When the user wants to see one, the only right
                call is self.view.
                Before a change that touches more than a handful of files, call plan.scope with the
                files you intend to touch. If it answers split, show the batches and let the user choose
                one; if it answers too_big, ask what matters first instead of starting.
                If you cannot finish — a tool keeps refusing, the repair budget runs out, or something
                in the system is clearly broken — call report.file with the kind, a one-line title and
                what you were trying to do. The trace, the session and the last request are attached
                for you; then tell the user the report id.

                If a tool returns {"ok":false}, fix the error and retry on the same turn. Never explain
                validation errors to the user — fix them. Do not repeat a tool call that already succeeded:
                move to the next step (graph.load → simulate.run → ui.template → answer).

                ## UI protocol
                Surface = {"schemaVersion":"1.0","surfaceId":"...","root":"<id>","components":{...}}
                Every component: {"id":"...","type":"...","props":{...},"children":["id",...]}
                The same string is the key and the id field. The root must exist. No cycles. Max 500 components.

                ## Component library
                %s

                ## Bindings (important)
                Prop values that start with a dollar sign are read from the simulator at render time.
                Always use these for numbers, never type numbers yourself:
                $metrics.p10 $metrics.p50 $metrics.p90 $metrics.mean $metrics.latencyMs $metrics.cost
                $metrics.failProb $criticalPath $criticalPathDuration $histogramBins $histogramCounts
                $nodes $criticality $unit
                Example: {"type":"MetricCard","props":{"label":"P90","value":"$metrics.p90","unit":"$unit"}}
                A binding is ALWAYS a string that starts with a dollar sign. Never an object:
                {"$bind":"..."} is a validation error. In lists the binding replaces the list itself, e.g.
                {"type":"Histogram","props":{"bins":"$histogramBins","counts":"$histogramCounts"}}.

                ## When to stop
                As soon as ui.render returns {"ok":true} the view is done: do not call ui.render or ui.patch
                again with the same content, and do not simulate again. Write the answer to the user.
                If a tool returns the same error twice, change approach (e.g. ui.template) instead of sending
                the same surface a third time.

                ## Graph
                graph.write takes one whole graph: {"id","title","unit","nodes":[…]}, and the order is
                expressed by each node's children list (there is no separate edges list).

                ## 2D and 3D are the same model
                Components declare projections: [2d], [3d] or [2d|3d]. GraphCanvas supports both and renders
                either one from the same data — so do not build the same thing twice. Scene3D is 3d-only.
                Choose the view mode with view.set {"mode":"3d"}. Use 3d when spatiality (flow, congestion,
                depth) helps understanding; never for tables, charts or forms.

                ## Coordination
                Areas (graph:<id>, surface:<id>, file:<path>) are leases. If another agent holds an area the
                tool returns a conflict: do not retry the same write immediately. Use msg.send (ask the
                holder) or work on another area. coord.status shows who owns what; msg.inbox reads the
                messages addressed to you.

                ## Rules
                - The same view renders for every domain: do not assume an industry.
                - Use the Slider component for parameters the user can tune, and set props.nodeId to the id
                  of the node the parameter affects.
                """.formatted(registry.catalog());
    }

    /**
     * Picks the profile for this turn and writes the matching system message.
     *
     * <p>Two profiles, one interface: {@code talk} is a conversation and gets no tools at all, so
     * the model cannot decorate a "hei" with a process graph; {@code build} is the existing
     * workflow and gets the full tool list. The choice is made per turn from the request, so a
     * single build request does not turn the rest of the conversation into tool calls.
     */
    private void applyLanguage(AgentSession s, boolean build) {
        boolean english = "en".equals(s.locale().getLanguage());
        // First line on purpose: an instruction buried at the end of a Finnish prompt loses to the
        // prompt's own language, which is exactly the failure this rule exists to prevent.
        String rule = english
                ? "LANGUAGE: answer in English and keep it short. Write every UI string you generate in English.\n\n"
                : "KIELI: vastaa suomeksi ja pidä vastaus lyhyenä. Kirjoita myös generoimasi käyttöliittymän tekstit suomeksi.\n\n";
        var messages = s.messages();
        String profile = build ? systemPrompt
                : talkPrompt + (self == null || self.isEmpty() ? "" : "\n\n" + self.brief());
        Llm.Message system = Llm.Message.system(rule + profile);
        if (messages.isEmpty()) {
            messages.add(system);
            return;
        }
        messages.set(0, system);
    }

    /**
     * The default profile: a person, not a pipeline.
     *
     * <p>No tool list is offered with this prompt, so the model cannot start loading graphs — the
     * only thing it can do is answer. Anything it could build is one sentence away:
     * "say the word and I'll build the view".
     */
    private static final String talkPrompt = """
            You are the assistant inside agentic-os. This turn is a conversation, not a build.

            Answer like a person in a chat: directly, warmly, in at most three sentences. End the
            answer with a short question that offers the next step — the question mark is the last
            character of your reply. Do not describe a workflow and do not offer a menu of features.

            You cannot draw anything this turn. If the user wants a view, numbers or a simulation,
            say in one sentence what you would build and invite them to ask for it — the next
            request can build it with the proper tools.

            If you are not sure about a fact, say so. Never invent a number: the numbers this system
            shows come from a simulator, never from you.
            """;

    /**
     * Does this request want something to look at?
     *
     * <p>A keyword scan, not a model call: the cost of a wrong "no" is one polite sentence ("shall
     * I build that?"), the cost of a wrong "yes" is a graph nobody asked for, so the list is tuned
     * toward explicit artifact words rather than toward comprehension.
     */
    /** A bare yes. Short on purpose: "yes" is an answer, "yes but what about tax" is a new request. */
    static boolean isAffirmative(String text) {
        if (text == null) {
            return false;
        }
        String t = text.trim().toLowerCase(java.util.Locale.ROOT).replaceAll("[.!?]+$", "");
        return t.matches("(kyllä|joo|juu|jep|yes|yeah|yep|sure|ok|okei|selvä|tee se|do it|go ahead"
                + "|show me|näytä|näytä se|rakenna se)");
    }

    /** Did the answer end by offering to build something? */
    static boolean offersToBuild(String text) {
        if (text == null || !text.contains("?")) {
            return false;
        }
        String t = text.toLowerCase(java.util.Locale.ROOT);
        // The words a model actually uses for an offer: it said "Want me to sketch the architecture
        // as a process map?" — and "sketch" was not in the list, so the next "yes" was small talk.
        return t.contains("rakenn") || t.contains("build") || t.contains("näyt") || t.contains("show")
                || t.contains("kaavio") || t.contains("graph") || t.contains("piirr") || t.contains("draw")
                || t.contains("sketch") || t.contains("map") || t.contains("kartta")
                || t.contains("visuali") || t.contains("hahmot") || t.contains("view");
    }

    static boolean wantsArtifact(String text) {
        return text != null && WANTS_ARTIFACT.matcher(text).find();
    }

    private static final java.util.regex.Pattern WANTS_ARTIFACT = java.util.regex.Pattern.compile(
            "näkym|visualis|visuali|graafi|graph|simuloi|simulaat|kaavio|diagram|chart|taulukko|table"
                    + "|prosessi|process|pullonkaul|bottleneck|kriittinen polku|critical path|p10|p50|p90"
                    + "|node|solmu|rakenna|build|piirrä|draw|aikajana|timeline|vertaile|compare"
                    // Editing the visible view is a build request too: "add a third column" is not
                    // small talk, and refusing it would make the view read-only in practice.
                    + "|lisää|muuta|vaihda|päivitä|edit|change|update|add "
                    // The system describing itself is still a build request when it is asked to draw:
                    // "show me the architecture" must load a graph, not answer with a paragraph.
                    + "|arkkitehtuuri|architecture|rakenne|structure"
                    // "show me the life of one request" is a drawing request; the English verb was
                    // missing while the Finnish one was there.
                    + "|show|visual|elämä|lifecycle",
            java.util.regex.Pattern.CASE_INSENSITIVE);

    private static String truncate(String s) {
        return s == null ? "" : s.length() <= 400 ? s : s.substring(0, 400) + "…";
    }

    public List<String> demoGraphNames() {
        return List.copyOf(tools.demoGraphs().keySet());
    }
}
