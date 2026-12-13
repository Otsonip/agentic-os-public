package fi.otsonip.agentic.app.web;

import fi.otsonip.agentic.app.agent.AgentService;
import fi.otsonip.agentic.app.state.ViewVersions;
import fi.otsonip.agentic.core.legal.LegalForm;
import fi.otsonip.agentic.core.legal.LegalLibrary;
import fi.otsonip.agentic.core.legal.LegalPresenter;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.security.Principal;
import java.util.List;

/**
 * The six forms, addressable.
 *
 * <p>This is a demo door, not a second way of building UI: it runs the same
 * {@link LegalPresenter} the agent's {@code legal.search} tool runs, puts the resulting
 * {@link fi.otsonip.agentic.core.protocol.UiProtocol.Surface} through the same session and records it
 * as a version like any other surface. What it adds is a URL, so a person (and the browser check) can
 * look at each form without asking a model to produce one.
 */
@Controller
public class LegalController {

    private final LegalLibrary library = LegalLibrary.bundled();
    private final AgentService agent;
    private final ViewVersions versions;

    public LegalController(AgentService agent, ViewVersions versions) {
        this.agent = agent;
        this.versions = versions;
    }

    @GetMapping("/legal")
    public String form(@RequestParam(name = "q", required = false) String q,
                       @RequestParam(name = "form", required = false) String form,
                       Principal principal, Model model, HttpSession session) {
        String query = q == null || q.isBlank() ? "lapsen huolto ja tapaaminen" : q.strip();
        LegalForm forced = null;
        if (form != null && !form.isBlank()) {
            try {
                forced = LegalForm.valueOf(form.strip().toUpperCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                // An unknown form is not an error: the rules decide instead.
            }
        }
        int limit = forced == LegalForm.TABLE ? 40 : 10;
        var hits = library.search(query, limit);
        if (hits.isEmpty()) {
            // Nothing to draw is still a surface: say so instead of rendering a blank frame.
            model.addAttribute("provider", agent.provider());
            model.addAttribute("sessionId", session.getId());
            model.addAttribute("user", principal == null ? "" : principal.getName());
            model.addAttribute("surfaceId", null);
            model.addAttribute("surfaceHtml",
                    "<div class=\"alert tone-warning\">No hits for \"" + query + "\".</div>");
            model.addAttribute("viewToolbar", Views.toolbar(agent.viewMode(session.getId())));
            return "view";
        }
        var presentation = LegalPresenter.present(query, hits, forced);
        String html = agent.showSurface(session.getId(), presentation.surface());
        if (principal != null) {
            versions.record(principal.getName(), presentation.surface().surfaceId(), presentation.surface(),
                    "legal.search · " + presentation.form().slug(), null);
        }
        model.addAttribute("provider", agent.provider());
        model.addAttribute("sessionId", session.getId());
        model.addAttribute("user", principal == null ? "" : principal.getName());
        model.addAttribute("surfaceId", presentation.surface().surfaceId());
        model.addAttribute("surfaceHtml", html);
        model.addAttribute("viewToolbar", Views.toolbar(agent.viewMode(session.getId())));
        model.addAttribute("query", query);
        model.addAttribute("form", presentation.form().slug());
        model.addAttribute("formLabel", presentation.form().label());
        model.addAttribute("reason", presentation.reason());
        model.addAttribute("hits", hits.size());
        model.addAttribute("forms", LegalForm.catalogue());
        model.addAttribute("statutes", List.copyOf(library.all()));
        return "view";
    }
}
