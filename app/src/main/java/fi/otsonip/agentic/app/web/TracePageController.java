package fi.otsonip.agentic.app.web;

import fi.otsonip.agentic.app.render.Bindings;
import fi.otsonip.agentic.app.render.TraceFactory;
import fi.otsonip.agentic.app.render.UiRenderer;
import fi.otsonip.agentic.core.trace.TraceCompiler;
import fi.otsonip.agentic.core.trace.TraceLens;
import fi.otsonip.agentic.core.trace.TraceModel;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.nio.file.Path;

/**
 * A page for the trace, so the view can be looked at and clicked without asking the model for it.
 *
 * <p>The surface is rendered with a view id, which turns its chips into htmx buttons pointing at
 * {@code /api/trace/slice} — the interaction path measured in {@code TraceSliceEventTest}.
 */
@Controller
public class TracePageController {

    private final UiRenderer renderer = new UiRenderer();
    /**
     * The locale has to be resolved, not read from the thread: nothing has touched
     * {@link org.springframework.context.i18n.LocaleContextHolder} before this controller runs, so reading it
     * gives the JVM default and every request looks English.
     */
    private final org.springframework.web.servlet.LocaleResolver localeResolver;

    private final fi.otsonip.agentic.app.coord.WorkflowService workflows;
    private final fi.otsonip.agentic.app.state.Db db;

    public TracePageController(org.springframework.web.servlet.LocaleResolver localeResolver,
                               fi.otsonip.agentic.app.coord.WorkflowService workflows,
                               fi.otsonip.agentic.app.state.Db db) {
        this.localeResolver = localeResolver;
        this.workflows = workflows;
        this.db = db;
    }

    /**
     * The document chain plus the two layers that live in stores: execution (the ledger) and topology (the
     * workflow graph and the egress verdicts). Composed, not copied — the layers read the stores they already have.
     */
    private TraceModel withStores(TraceModel documents) {
        java.util.List<fi.otsonip.agentic.core.trace.TraceArtifact> all = new java.util.ArrayList<>(
                documents.artifacts());
        all.addAll(fi.otsonip.agentic.app.trace.TraceLayers.execution(db, 200));
        all.addAll(fi.otsonip.agentic.app.trace.TraceLayers.topology(workflows));
        var egress = fi.otsonip.agentic.app.trace.TraceLayers.egress(db, 200);
        if (egress != null) {
            all.add(egress);
        }
        return new TraceModel(all, documents.gaps());
    }
    private volatile TraceModel cached;

    /** The last run's time, if there is one: the trace and /process must not disagree about the same minute. */
    private fi.otsonip.agentic.app.coord.WorkflowService.ProcessReport runtime() {
        try {
            for (String name : workflows.names()) {
                try {
                    return workflows.processTime(name);
                } catch (IllegalStateException notRunning) {
                    // next template
                }
            }
        } catch (RuntimeException e) {
            return null;
        }
        return null;
    }


    @GetMapping("/trace")
    public String page(@RequestParam(defaultValue = "data") String lens, Model model,
                       @RequestParam(value = "q", required = false) String question,
                       jakarta.servlet.http.HttpServletRequest request) {
        TraceLens chosen;
        try {
            chosen = TraceLens.parse(lens);
        } catch (IllegalArgumentException e) {
            chosen = TraceLens.DATA;
        }
        // A question selects its own lens (END-TO-END-TRACE §4): the four questions do not all count the same
        // thing as evidence, and letting the URL pick both would let a page look consistent while answering
        // nothing.
        fi.otsonip.agentic.core.trace.TraceQuestion slice = // 
                fi.otsonip.agentic.core.trace.TraceQuestion.parse(question).orElse(null);
        if (slice != null) {
            chosen = slice.lens();
        }
        TraceModel trace = withStores(model());
        if (slice != null) {
            trace = slice.apply(trace);
        }
        var slices = fi.otsonip.agentic.core.trace.TraceSlice.of(trace);
        String step = slices.isEmpty() ? "" : slices.get(0).step();
        java.util.Locale locale = localeResolver == null ? fi.otsonip.agentic.app.i18n.Languages.DEFAULT
                : localeResolver.resolveLocale(request);
        String html = renderer.render(TraceFactory.surface(trace, step, chosen, "trace-page", locale),
                UiRenderer.Context.of(Bindings.empty(), locale));
        model.addAttribute("surfaceHtml", html);
        model.addAttribute("surfaceId", "trace-page");
        model.addAttribute("viewToolbar", Views.toolbar("2d"));
        model.addAttribute("hash", TraceCompiler.hash(trace).substring(0, 12));
        java.util.List<fi.otsonip.agentic.core.trace.TraceArtifact> stores = new java.util.ArrayList<>();
        stores.addAll(fi.otsonip.agentic.app.trace.TraceLayers.execution(db, 200));
        stores.addAll(fi.otsonip.agentic.app.trace.TraceLayers.topology(workflows));
        var egressRow = fi.otsonip.agentic.app.trace.TraceLayers.egress(db, 200);
        if (egressRow != null) {
            stores.add(egressRow);
        }
        model.addAttribute("storeLayers", PageViews.traceStoreLayers(stores));
        model.addAttribute("sliceBar", PageViews.traceSliceBar(slice,
                java.util.List.of(fi.otsonip.agentic.core.trace.TraceQuestion.values()), runtime()));
        return "view";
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
