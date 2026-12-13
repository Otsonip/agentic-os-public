package fi.otsonip.agentic.app.web;

import fi.otsonip.agentic.app.agent.AgentService;
import fi.otsonip.agentic.app.i18n.Messages;
import fi.otsonip.agentic.app.ops.RequestLedger;
import fi.otsonip.agentic.app.render.ChatSurfaceBuilder;
import fi.otsonip.agentic.app.state.Db;
import fi.otsonip.agentic.app.state.ViewStateStore;
import jakarta.annotation.PreDestroy;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.security.Principal;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The three product surfaces and the API behind them.
 *
 * <p>{@code /} is the start page, {@code /chat} is the conversation, {@code /view} is the generated
 * workspace. All three are the static shell (§3.1 of the plan); only the surface inside the
 * workspace is generated. Chat fragments come from {@link ChatSurfaceBuilder}, i.e. from the same
 * component library as generated views — not from private HTML.
 */
@Controller
public class ChatController {

    private static final Logger log = LoggerFactory.getLogger(ChatController.class);
    private static final long STREAM_TIMEOUT_MS = Duration.ofMinutes(15).toMillis();

    private final AgentService agent;
    private final ChatSurfaceBuilder chat;
    private final ViewStateStore views;
    private final Messages messages;
    /** FR-0040: the same turn, counted — how long a person waited and how much was written. */
    private final Db ops;
    /** DT5: the record the next session reads; the twin's memory is this file, not the browser. */
    private final fi.otsonip.agentic.core.memory.Memory memory;

    private final ExecutorService workers = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "sse-turn");
        t.setDaemon(true);
        return t;
    });

    public ChatController(AgentService agent, ChatSurfaceBuilder chat, ViewStateStore views, Messages messages,
                          fi.otsonip.agentic.core.memory.Memory memory, Db ops) {
        this.agent = agent;
        this.chat = chat;
        this.views = views;
        this.messages = messages;
        this.ops = ops;
        this.memory = memory;
    }

    @PreDestroy
    void shutdown() {
        workers.shutdownNow();
    }

    // ------------------------------------------------------------------ pages

    /** Start page: the way in. Static by design — it must work without a model or a key. */
    @GetMapping("/")
    public String home(Principal principal, Model model, HttpSession session) {
        model.addAttribute("provider", agent.provider());
        model.addAttribute("demoGraphs", agent.demoGraphNames());
        model.addAttribute("componentCount", agent.registry().ids().size());
        model.addAttribute("user", user(principal));
        model.addAttribute("sessionId", session.getId());
        return "home";
    }

    @GetMapping("/chat")
    public String chatPage(Principal principal, Model model, HttpSession session) {
        bind(session);
        var s = agent.session(session.getId());
        model.addAttribute("provider", agent.provider());
        model.addAttribute("demoGraphs", agent.demoGraphNames());
        model.addAttribute("componentCount", agent.registry().ids().size());
        model.addAttribute("sessionId", session.getId());
        model.addAttribute("user", principal == null ? "dev" : principal.getName());
        model.addAttribute("viewToolbar", Views.toolbar("2d"));
        model.addAttribute("chatHtml", chat.renderHistory(s));
        // W3+: how much of the previous session this one inherited, so the page can say it out loud
        // instead of the person wondering why the agent knows something.
        model.addAttribute("carried", s.rehydrated());
        // A conversation is the page; the view panel is opt-in and comes back only if there is one.
        boolean hasSurface = !s.surface().components().isEmpty();
        model.addAttribute("hasSurface", hasSurface);
        model.addAttribute("surfaceId", s.surface().surfaceId());
        model.addAttribute("surfaceHtml", hasSurface ? agent.surfaceHtml(session.getId()) : "");
        return "chat";
    }

    @GetMapping("/view")
    public String workspace(Principal principal, Model model, HttpSession session) {
        bind(session);
        model.addAttribute("provider", agent.provider());
        model.addAttribute("sessionId", session.getId());
        model.addAttribute("user", user(principal));
        model.addAttribute("surfaceId", agent.session(session.getId()).surface().surfaceId());
        model.addAttribute("surfaceHtml", agent.surfaceHtml(session.getId()));
        model.addAttribute("viewToolbar", Views.toolbar(agent.viewMode(session.getId())));
        return "view";
    }

    /** Restores a saved view into the workspace. */
    @GetMapping("/view/{viewId}")
    public String savedView(@org.springframework.web.bind.annotation.PathVariable String viewId,
                            Principal principal, Model model, HttpSession session) {
        var surface = views.surface(user(principal), viewId);
        if (surface.isEmpty()) {
            return "redirect:/view";
        }
        bind(session);
        agent.showSurface(session.getId(), surface.get(), views.graph(user(principal), viewId).orElse(null));
        model.addAttribute("provider", agent.provider());
        model.addAttribute("sessionId", session.getId());
        model.addAttribute("user", user(principal));
        model.addAttribute("surfaceId", agent.session(session.getId()).surface().surfaceId());
        model.addAttribute("surfaceHtml", agent.surfaceHtml(session.getId()));
        model.addAttribute("viewToolbar", Views.toolbar(agent.viewMode(session.getId())));
        return "view";
    }

    // ------------------------------------------------------------------ chat

    @PostMapping("/api/chat")
    @ResponseBody
    public String chatOnce(@RequestParam("message") String message, HttpSession session, Principal principal) {
        if (message == null || message.isBlank()) {
            return "";
        }
        long started = System.nanoTime();
        Locale locale = bind(session);
        String who = principal == null ? "anonymous" : principal.getName();
        String reply = agent.chat(session.getId(), message);
        try {
            memory.append(who, session.getId(), "user", message);
            memory.append(who, session.getId(), "assistant", reply);
        } catch (RuntimeException e) {
            log.warn("thread memory not written: {}", e.toString());
        }
        double ms = (System.nanoTime() - started) / 1_000_000.0;
        saveView(principal, session, message);
        return chat.messageHtml("user", message, locale)
                + chat.messageHtml("assistant", reply, locale)
                + "<div class=\"turn-cost\">" + messages.t("chat.cost", locale, Math.round(ms)) + "</div>"
                + Views.oob("surface", agent.surfaceHtml(session.getId()));
    }

    /**
     * Streaming variant: same turn, but the browser sees every step.
     *
     * <p>Server-sent events, no client state: each event carries finished HTML (a chat bubble, a
     * tool trace row, the whole surface), so the browser only assigns {@code innerHTML}.
     */
    /** Best effort: a transcript that cannot be written must not fail a turn that already ran. */
    private void rememberTurn(Principal principal, String sessionId, String message,
                              fi.otsonip.agentic.app.agent.AgentSession agentSession) {
        String who = principal == null ? "anonymous" : principal.getName();
        try {
            var history = agentSession.chat();
            String reply = history.isEmpty() ? "" : history.get(history.size() - 1).text();
            memory.append(who, sessionId, "user", message);
            memory.append(who, sessionId, "assistant", reply == null ? "" : reply);
        } catch (RuntimeException e) {
            log.warn("thread memory not written: {}", e.toString());
        }
    }

    @GetMapping(value = "/api/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@RequestParam("message") String message, HttpSession session, Principal principal) {
        SseEmitter emitter = new SseEmitter(STREAM_TIMEOUT_MS);
        if (message == null || message.isBlank()) {
            emitter.complete();
            return emitter;
        }
        String sessionId = session.getId();
        // Resolve the language on the request thread: LocaleContextHolder does not cross into the pool.
        Locale locale = bind(session);
        // And resolve the session here too: the security context is thread-local, so the worker
        // would otherwise create a userless session and lose the owner of everything it renders.
        var agentSession = agent.session(sessionId);
        emitter.onTimeout(emitter::complete);
        workers.execute(() -> {
            long started = System.nanoTime();
            AtomicLong firstContent = new AtomicLong(-1L);
            try {
                send(emitter, "user", chat.messageHtml("user", message, locale));
                agent.chat(agentSession, message, listener(emitter, locale, firstContent, started));
                saveView(principal, session, message);
                // The transcript is the source a new session rehydrates from, and this is the path the
                // UI actually uses: without this line the memory was only written by the non-streaming
                // endpoint, so rehydration had nothing to inherit.
                rememberTurn(principal, sessionId, message, agentSession);
                long totalMs = (System.nanoTime() - started) / 1_000_000;
                RequestLedger.turn(ops, Instant.now(), user(principal), sessionId, "ok",
                        firstContent.get(), totalMs, message.length());
                double ms = totalMs;
                send(emitter, "cost", "<div class=\"turn-cost\">"
                        + messages.t("chat.cost", locale, Math.round(ms)) + "</div>");
                send(emitter, "done", "");
                emitter.complete();
            } catch (Exception e) {
                // The only expected failure here is a browser that went away; the turn itself
                // already turned provider errors into chat text.
                log.debug("turn stream ended: {}", e.toString());
                RequestLedger.turn(ops, Instant.now(), user(principal), sessionId, "error",
                        firstContent.get(), (System.nanoTime() - started) / 1_000_000, message.length());
                emitter.completeWithError(e);
            }
        });
        return emitter;
    }

    /** Maps loop events onto component-rendered HTML fragments. */
    private AgentService.Listener listener(SseEmitter emitter, Locale locale,
                                           AtomicLong firstContent, long startedNanos) {
        AtomicBoolean closed = new AtomicBoolean(false);
        return (type, data) -> {
            if (closed.get()) {
                return;
            }
            // The first thing a person sees is the number that matters; later events are progress.
            firstContent.compareAndSet(-1L, (System.nanoTime() - startedNanos) / 1_000_000);
            try {
                switch (type) {
                    case "turn" -> send(emitter, "turn", chat.statusHtml(
                            messages.t("chat.status.turn", locale, data.get("index"), data.get("max")), locale));
                    case "digest" -> send(emitter, "digest", chat.digestHtml(
                            String.valueOf(data.get("text")), locale));
                    case "tool" -> send(emitter, "tool", chat.toolTraceHtml(
                            String.valueOf(data.get("name")),
                            Boolean.TRUE.equals(data.get("ok")),
                            ((Number) data.get("ms")).doubleValue(),
                            String.valueOf(data.get("args")), locale));
                    case "surface" -> send(emitter, "surface", String.valueOf(data.get("html")));
                    case "delta" -> sendText(emitter, "delta", String.valueOf(data.get("text")));
                    case "text" -> send(emitter, "text", chat.messageHtml("assistant",
                            String.valueOf(data.get("text")), locale));
                    case "limit" -> send(emitter, "text", chat.messageHtml("assistant",
                            messages.t("chat.status.limit", locale, data.get("maxTurns")), locale));
                    case "error" -> send(emitter, "text", chat.messageHtml("assistant",
                            messages.t("chat.status.modelFailed", locale, data.get("message")), locale));
                    default -> {
                    }
                }
            } catch (RuntimeException e) {
                closed.set(true);
                emitter.complete();
            }
        };
    }

    private static void send(SseEmitter emitter, String name, String html) {
        try {
            emitter.send(SseEmitter.event().name(name).data(html, MediaType.TEXT_HTML));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Deltas are text, not markup: the browser appends them with textContent. */
    private static void sendText(SseEmitter emitter, String name, String text) {
        try {
            emitter.send(SseEmitter.event().name(name).data(text, MediaType.TEXT_PLAIN));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // ------------------------------------------------------------------ surface + control

    /** Switches 2D/3D projection. No model call: the surface is re-projected server-side. */
    @PostMapping("/api/view")
    @ResponseBody
    public String view(@RequestParam("mode") String mode, HttpSession session) {
        bind(session);
        String html = agent.setView(session.getId(), mode);
        return html + Views.oob("view-toolbar", Views.toolbar(agent.viewMode(session.getId())));
    }

    @PostMapping("/api/whatif")
    @ResponseBody
    public String whatIf(@RequestParam("nodeId") String nodeId,
                         @RequestParam("param") String param,
                         @RequestParam("value") double value,
                         HttpSession session) {
        bind(session);
        return agent.whatIf(session.getId(), nodeId, param, value);
    }

    @PostMapping("/api/action")
    @ResponseBody
    public String action(@RequestParam Map<String, String> params, HttpSession session) {
        bind(session);
        agent.session(session.getId()).say("action", String.valueOf(params));
        return agent.surfaceHtml(session.getId());
    }

    @PostMapping("/api/approve")
    @ResponseBody
    public String approve(@RequestParam Map<String, String> params, HttpSession session) {
        bind(session);
        agent.session(session.getId()).say("approval", String.valueOf(params));
        return agent.surfaceHtml(session.getId());
    }

    @PostMapping("/api/reset")
    @ResponseBody
    public String reset(HttpSession session) {
        bind(session);
        return agent.reset(session.getId());
    }

    /** Stops the running turn at the next step boundary. */
    @PostMapping("/api/abort")
    @ResponseBody
    public String abort(HttpSession session) {
        Locale locale = bind(session);
        agent.cancel(session.getId());
        return chat.statusHtml(messages.t("chat.status.aborting", locale), locale);
    }

    @GetMapping("/api/state")
    @ResponseBody
    public Map<String, Object> state(HttpSession session) {
        return agent.state(session.getId());
    }

    @GetMapping("/api/health")
    @ResponseBody
    public Map<String, Object> health() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("status", "ok");
        m.put("provider", agent.provider());
        m.put("components", agent.registry().ids().size());
        return m;
    }

    // ------------------------------------------------------------------ helpers

    /**
     * Pins the request's language onto the session before anything renders.
     *
     * <p>The session is the carrier because the renderer and the SSE worker run on other threads,
     * where {@code LocaleContextHolder} is empty. Returning the locale keeps call sites one line.
     */
    private Locale bind(HttpSession session) {
        Locale locale = LocaleContextHolder.getLocale();
        agent.session(session.getId()).locale(locale);
        return locale;
    }

    private static String user(Principal principal) {
        return principal == null ? "dev" : principal.getName();
    }

    /**
     * Snapshot the current surface so the workspace can be reopened later.
     *
     * <p>Best effort by contract: {@link ViewStateStore#save} swallows IO failures, because losing a
     * snapshot must never fail the turn the user just ran.
     */
    private void saveView(Principal principal, HttpSession session, String title) {
        var s = agent.session(session.getId());
        String id = s.surface().surfaceId();
        long started = System.nanoTime();
        long bytes = views.save(user(principal), id == null || id.isBlank() ? "view" : id,
                title == null ? "" : title.strip(), agent.provider(), s.surface(), s.graph());
        RequestLedger.store(ops, Instant.now(), user(principal),
                id == null || id.isBlank() ? "view" : id,
                (System.nanoTime() - started) / 1_000_000, bytes);
    }
}
