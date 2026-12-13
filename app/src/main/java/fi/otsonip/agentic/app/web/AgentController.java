package fi.otsonip.agentic.app.web;

import fi.otsonip.agentic.core.agent.AgentRegistry;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * CP0's read side: who is registered, where, and whether they are still alive.
 *
 * <p>Presence is computed here from the heartbeat age rather than stored, so this endpoint cannot
 * report a dead agent as live no matter what the agent last said. The board (MC0) and the agent's
 * own {@code self.status} will both read this shape instead of inventing their own.
 *
 * <p>It is empty until the loop registers agents — which is the one piece of CP0 that touches
 * {@code AgentService}. An empty list is the honest answer; a fake one would not be.
 */
@Controller
public class AgentController {

    private final AgentRegistry registry;
    private final fi.otsonip.agentic.app.coord.WorkflowService workflows;
    private final fi.otsonip.agentic.app.ops.AgentOps ops;
    private final fi.otsonip.agentic.app.coord.Coordinator coordinator;
    private final java.util.concurrent.ScheduledExecutorService streamer =
            java.util.concurrent.Executors.newScheduledThreadPool(2, r -> {
                Thread t = new Thread(r, "agents-sse");
                t.setDaemon(true);
                return t;
            });

    public AgentController(AgentRegistry registry, fi.otsonip.agentic.app.coord.WorkflowService workflows,
                           fi.otsonip.agentic.app.coord.Coordinator coordinator) {
        this.registry = registry;
        this.workflows = workflows;
        this.ops = new fi.otsonip.agentic.app.ops.AgentOps(registry);
        this.coordinator = coordinator;
    }

    /** MC0: the board, rendered from the same registry the API reads. */
    @GetMapping("/agents")
    @org.springframework.web.bind.annotation.ResponseBody
    public String board() {
        var rows = registry.all();
        Map<String, AgentRegistry.Presence> presence = new LinkedHashMap<>();
        Map<String, Long> ages = new LinkedHashMap<>();
        for (var a : rows) {
            presence.put(a.id(), registry.presence(a.id()));
            ages.put(a.id(), registry.ageMillis(a.id()).orElse(-1L));
        }
        return PageViews.agents(rows, presence, ages,
                fi.otsonip.agentic.app.ops.AlertService.derive(rows, presence, ages,
                        workflows.superviseAll()));
    }

    /** MC2: the same alerts the board shows, for anything that wants to watch without scraping HTML. */
    @GetMapping("/api/alerts")
    @org.springframework.web.bind.annotation.ResponseBody
    public List<fi.otsonip.agentic.app.ops.AlertService.Alert> alerts() {
        var rows = registry.all();
        Map<String, AgentRegistry.Presence> presence = new LinkedHashMap<>();
        Map<String, Long> ages = new LinkedHashMap<>();
        for (var a : rows) {
            presence.put(a.id(), registry.presence(a.id()));
            ages.put(a.id(), registry.ageMillis(a.id()).orElse(-1L));
        }
        return fi.otsonip.agentic.app.ops.AlertService.derive(rows, presence, ages,
                workflows.superviseAll());
    }

    /**
     * MC1: the board's live wire. Presence is a function of age, so this pushes rather than waits to
     * be asked — a client that holds the stream sees an agent go quiet without reloading.
     */
    @GetMapping(value = "/api/agents/stream", produces = org.springframework.http.MediaType.TEXT_EVENT_STREAM_VALUE)
    public org.springframework.web.servlet.mvc.method.annotation.SseEmitter stream() {
        var emitter = new org.springframework.web.servlet.mvc.method.annotation.SseEmitter(0L);
        var future = streamer.scheduleAtFixedRate(() -> {
            try {
                emitter.send(org.springframework.web.servlet.mvc.method.annotation.SseEmitter
                        .event().name("agents").data(fi.otsonip.agentic.app.ops.AgentEvents.frame(registry)));
            } catch (Exception e) {
                // The client went away; that is the normal end of a stream, not an error to log twice.
                emitter.completeWithError(e);
            }
        }, 0, 2, java.util.concurrent.TimeUnit.SECONDS);
        emitter.onCompletion(() -> future.cancel(false));
        emitter.onTimeout(() -> future.cancel(false));
        emitter.onError(e -> future.cancel(false));
        return emitter;
    }

    /** MC1: a message from the inspector to an agent's mailbox, on the same bus the agents use. */
    @org.springframework.web.bind.annotation.PostMapping("/api/agents/message")
    @org.springframework.web.bind.annotation.ResponseBody
    public Map<String, Object> message(@org.springframework.web.bind.annotation.RequestParam String to,
                                       @org.springframework.web.bind.annotation.RequestParam String topic,
                                       @org.springframework.web.bind.annotation.RequestParam(value = "text", required = false) String text) {
        var sent = coordinator.bus().send("inspector", to, topic, fi.otsonip.agentic.core.coord.MessageBus.Kind.REQUEST,
                null, text == null ? "" : text);
        return Map.of("ok", true, "seq", sent.seq(), "id", sent.id(), "to", to, "topic", topic);
    }

    /** MC1: what has been said on the bus lately — the inspector's reply pane, without a websocket. */
    @GetMapping("/api/agents/messages")
    @org.springframework.web.bind.annotation.ResponseBody
    public List<Map<String, Object>> messages() {
        List<Map<String, Object>> out = new java.util.ArrayList<>();
        for (var m : coordinator.bus().log(20)) {
            out.add(Map.of("seq", m.seq(), "from", m.from(), "to", m.to(), "topic", m.topic(),
                    "kind", m.kind().name().toLowerCase(), "payload", m.payload() == null ? "" : m.payload()));
        }
        return out;
    }

    /** MC3: move an agent to another area. Status, task and spent budget follow it. */
    @org.springframework.web.bind.annotation.PostMapping("/api/agents/move")
    @org.springframework.web.bind.annotation.ResponseBody
    public Map<String, Object> move(@org.springframework.web.bind.annotation.RequestParam String id,
                                    @org.springframework.web.bind.annotation.RequestParam String area) {
        var moved = ops.move(id, area);
        return moved.<Map<String, Object>>map(a -> Map.of("ok", true, "id", a.id(), "area", a.area()))
                .orElseGet(() -> Map.of("ok", false, "error", "unknown agent: " + id));
    }

    /** MC3: retire an agent. There is no undo on purpose — an accidental undo hides a decision. */
    @org.springframework.web.bind.annotation.PostMapping("/api/agents/retire")
    @org.springframework.web.bind.annotation.ResponseBody
    public Map<String, Object> retire(@org.springframework.web.bind.annotation.RequestParam String id) {
        return Map.of("ok", ops.retire(id), "id", id);
    }

    @GetMapping("/api/agents")
    @org.springframework.web.bind.annotation.ResponseBody
    public Map<String, Object> list() {
        List<Map<String, Object>> agents = registry.snapshot();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("count", agents.size());
        out.put("live", agents.stream().filter(a -> "live".equals(a.get("presence"))).count());
        out.put("agents", agents);
        return out;
    }
}
