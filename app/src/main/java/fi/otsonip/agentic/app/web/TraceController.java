package fi.otsonip.agentic.app.web;

import fi.otsonip.agentic.app.render.Bindings;
import fi.otsonip.agentic.app.render.TraceFactory;
import fi.otsonip.agentic.app.render.UiRenderer;
import fi.otsonip.agentic.app.state.ViewVersions;
import fi.otsonip.agentic.core.trace.TraceCompiler;
import fi.otsonip.agentic.core.trace.TraceModel;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.file.Path;
import java.security.Principal;
import java.util.Map;

/**
 * The trace's interaction channel: choosing a step is a state change, not a new version.
 *
 * <p>{@code applyState} already means exactly that — the state and the picture move, the version
 * number does not — so this controller is only the door. It renders the surface again because the
 * slice changed; it never records.
 *
 * <p>A click must never 500: a view without history still renders, it just cannot count the change.
 */
@RestController
@RequestMapping("/api/trace")
public class TraceController {

    private final ViewVersions versions;
    private final UiRenderer renderer = new UiRenderer();
    private volatile TraceModel cached;

    private final org.springframework.web.servlet.LocaleResolver localeResolver;

    @org.springframework.beans.factory.annotation.Autowired
    public TraceController(ViewVersions versions, org.springframework.web.servlet.LocaleResolver localeResolver) {
        this.localeResolver = localeResolver;
        this.versions = versions;
    }

    /** For a unit test without a request: the product's language is the default. */
    TraceController(ViewVersions versions) {
        this(versions, null);
    }

    /** For a unit test without a request: same rendering, the product's language. */
    String slice(String viewId, String step, String lens, String surfaceId, java.security.Principal who) {
        return slice(null, viewId, step, lens, surfaceId, who);
    }

    private java.util.Locale localeOf(jakarta.servlet.http.HttpServletRequest request) {
        if (localeResolver == null || request == null) {
            return fi.otsonip.agentic.app.i18n.Languages.DEFAULT;
        }
        return localeResolver.resolveLocale(request);
    }

    @PostMapping(value = "/slice", produces = MediaType.TEXT_HTML_VALUE)
    public String slice(jakarta.servlet.http.HttpServletRequest request,@RequestParam String viewId, @RequestParam String step,
                        @RequestParam(defaultValue = "data") String lens,
                        @RequestParam(defaultValue = "trace-page") String surfaceId,
                        Principal principal) {
        String user = principal == null ? "demo" : principal.getName();
        fi.otsonip.agentic.core.trace.TraceLens chosen;
        try {
            chosen = fi.otsonip.agentic.core.trace.TraceLens.parse(lens);
        } catch (IllegalArgumentException e) {
            chosen = fi.otsonip.agentic.core.trace.TraceLens.DATA;
        }
        try {
            versions.applyState(user, viewId, "trace.select", Map.of("selected", step, "lens", chosen.name()));
        } catch (RuntimeException e) {
            // No history for this view yet: the selection is still shown, it just is not counted.
        }
        java.util.Locale locale = localeOf(request);
        return renderer.render(TraceFactory.surface(model(), step, chosen, surfaceId, locale),
                UiRenderer.Context.of(Bindings.empty(), locale));
    }

    private TraceModel model() {
        TraceModel local = cached;
        if (local == null) {
            local = new TraceCompiler(Path.of(System.getProperty("agentic.trace.root", ".")))
                    .compile(TraceFactory.SOURCES);
            cached = local;
        }
        return local;
    }
}
