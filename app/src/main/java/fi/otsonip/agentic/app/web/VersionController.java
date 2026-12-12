package fi.otsonip.agentic.app.web;

import fi.otsonip.agentic.app.state.ViewVersions;
import fi.otsonip.agentic.core.version.DiffEntry;
import fi.otsonip.agentic.core.version.UiVersion;
import fi.otsonip.agentic.core.version.UiVersionManager;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import jakarta.servlet.http.HttpSession;

import java.security.Principal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Time travel for a generated view: its history, a checkout, a diff and the event channel.
 *
 * <p>Everything here is a thin JSON view over {@link UiVersionManager}; no rendering, no model. The
 * browser can therefore scrub history at the speed of the network, and the agent can call the same
 * facts through `ui.time_travel` once the tool is exposed.
 */
@RestController
@RequestMapping("/api/view")
public class VersionController {

    private final ViewVersions versions;
    private final fi.otsonip.agentic.app.agent.AgentService agent;
    private final fi.otsonip.agentic.core.registry.UiValidator validator;

    public VersionController(ViewVersions versions, fi.otsonip.agentic.app.agent.AgentService agent,
                             fi.otsonip.agentic.core.registry.UiValidator validator) {
        this.versions = versions;
        this.agent = agent;
        this.validator = validator;
    }

    /** A version without its surface: the timeline does not need to ship every component twice. */
    record VersionSummary(int version, Integer parent, String createdAt, String authorType, String authorId,
                          String reason, int components) {
    }

    record WindowDto(String viewId, int active, int head, int revision, Map<String, Object> state,
                     List<Integer> lineage, List<VersionSummary> versions) {
    }

    record DiffDto(int from, int to, List<Map<String, Object>> entries) {
    }

    record EventBody(String action, Map<String, Object> inputs) {
    }

    /** A checkout answers with both the new pointer and the HTML for that surface. */
    record CheckoutDto(WindowDto window, String html) {
    }

    /** An event answers with the new window and, for Lua views, the rebuilt HTML. */
    record EventDto(WindowDto window, String html) {
    }

    /** A version preview: no pointer movement, just the picture — this is the scrub path. */
    record PreviewDto(String viewId, int version, int active, String html) {
    }

    @GetMapping("/{viewId}/versions")
    public WindowDto versions(@PathVariable String viewId, Principal principal) {
        return dto(require(viewId, principal));
    }

    @PostMapping("/{viewId}/checkout")
    public CheckoutDto checkout(@PathVariable String viewId,
                                @RequestParam int version,
                                @RequestParam(name = "mode", defaultValue = "preserve_matching") String mode,
                                HttpSession session, Principal principal) {
        UiVersionManager.StateTransfer transfer = "reset".equalsIgnoreCase(mode)
                ? UiVersionManager.StateTransfer.RESET
                : UiVersionManager.StateTransfer.PRESERVE_MATCHING;
        try {
            UiVersionManager.Window w = versions.checkout(user(principal), viewId, version, transfer);
            String html = w.active().map(v -> agent.renderSurface(session.getId(), v.surface())).orElse("");
            return new CheckoutDto(dto(w), html);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, e.getMessage(), e);
        }
    }

    /** Shows a stored version without moving the pointer — scrubbing is not a decision. */
    @GetMapping("/{viewId}/version/{version}")
    public PreviewDto preview(@PathVariable String viewId, @PathVariable int version,
                              HttpSession session, Principal principal) {
        UiVersionManager.Window w = require(viewId, principal);
        var target = w.version(version)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "unknown version " + version));
        return new PreviewDto(viewId, version, w.activeVersion(),
                agent.renderSurface(session.getId(), target.surface()));
    }

    /** The deterministic check on what is on screen right now: placeholders, empty values, bindings. */
    @GetMapping("/{viewId}/check")
    public Map<String, Object> check(@PathVariable String viewId, HttpSession session, Principal principal) {
        var w = require(viewId, principal);
        var surface = w.rendered();
        if (surface == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "nothing rendered for " + viewId);
        }
        String html = agent.renderSurface(session.getId(), surface);
        var report = fi.otsonip.agentic.app.render.SurfaceCheck.check(surface, html);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("viewId", viewId);
        out.put("revision", w.revision());
        out.put("passed", report.passed());
        out.put("findings", report.asList());
        return out;
    }

    @GetMapping("/{viewId}/diff")
    public DiffDto diff(@PathVariable String viewId,
                        @RequestParam int from, @RequestParam int to,
                        Principal principal) {
        try {
            List<Map<String, Object>> entries = new ArrayList<>();
            for (DiffEntry e : versions.diff(user(principal), viewId, from, to)) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("change", e.change().name());
                item.put("symbol", e.symbol());
                item.put("componentId", e.componentId());
                item.put("detail", e.detail());
                entries.add(item);
            }
            return new DiffDto(from, to, entries);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, e.getMessage(), e);
        }
    }

    /** A component action: state moves, the version does not; Lua views also rebuild the picture. */
    @PostMapping("/{viewId}/events")
    public EventDto event(@PathVariable String viewId, @RequestBody EventBody body,
                          HttpSession session, Principal principal) {
        String user = user(principal);
        try {
            UiVersionManager.Window w = require(viewId, principal);
            var active = w.active().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                    "no active version in " + viewId));
            String action = body == null ? null : body.action();
            Map<String, Object> inputs = body == null || body.inputs() == null ? Map.of() : body.inputs();

            if (!active.isLua()) {
                return new EventDto(dto(versions.applyState(user, viewId, action, inputs)), null);
            }

            var producer = new fi.otsonip.agentic.core.gen.lua.LuaSurfaceProducer();
            Map<String, Object> merged = new LinkedHashMap<>(w.state());
            merged.putAll(inputs);
            var handled = producer.handleEvent(viewId, active.luaSource(), merged,
                    Map.of("action", action == null ? "" : action, "inputs", inputs));
            if (!handled.ok()) {
                throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, handled.errors().get(0));
            }
            var built = producer.build(viewId, active.luaSource(), handled.state());
            if (!built.ok()) {
                throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, built.errors().get(0));
            }
            var validation = validator.validate(built.surface());
            if (!validation.ok()) {
                throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, validation.message());
            }

            var next = versions.applyState(user, viewId, action, handled.state(), built.surface());
            return new EventDto(dto(next), agent.renderSurface(session.getId(), built.surface()));
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, e.getMessage(), e);
        }
    }

    private UiVersionManager.Window require(String viewId, Principal principal) {
        return versions.window(user(principal), viewId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "no history for " + viewId));
    }

    private static WindowDto dto(UiVersionManager.Window w) {
        List<VersionSummary> summaries = new ArrayList<>();
        for (UiVersion v : w.versions()) {
            summaries.add(new VersionSummary(v.version(), v.parentVersion(), v.createdAt().toString(),
                    v.author().type(), v.author().id(), v.reason(), v.surface().components().size()));
        }
        return new WindowDto(w.viewId(), w.activeVersion(), w.headVersion(), w.revision(), w.state(),
                w.lineage(), summaries);
    }

    private static String user(Principal principal) {
        return principal == null ? "dev" : principal.getName();
    }
}
