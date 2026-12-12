package fi.otsonip.agentic.app.web;

import fi.otsonip.agentic.app.docs.DocsService;
import fi.otsonip.agentic.app.render.Html;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.ResponseBody;

import java.util.List;
import java.util.Map;

/**
 * Documentation as a first-class route: if it is not reachable from the running app, it is not
 * documentation, it is folklore.
 */
@Controller
public class DocsController {

    private final DocsService docs;

    public DocsController(DocsService docs) {
        this.docs = docs;
    }

    @GetMapping("/docs")
    @ResponseBody
    public String index() {
        List<DocsService.Doc> all = docs.list();
        if (all.isEmpty()) {
            return PageViews.page("agentic·os — dokumentaatio",
                    "<div class=\"page-main\"><h1>No documents</h1>"
                            + "<p class=\"muted\">Haettiin hakemistosta <code>" + docs.repoRoot() + "/docs</code> "
                            + "and the file <code>" + docs.repoRoot() + "/README.md</code>.</p></div>");
        }
        return PageViews.docs(all, all.get(0));
    }

    @GetMapping("/docs/{slug}")
    @ResponseBody
    public String doc(@PathVariable("slug") String slug) {
        List<DocsService.Doc> all = docs.list();
        DocsService.Doc current = docs.find(slug).orElse(null);
        if (current == null) {
            return PageViews.page("agentic·os — 404",
                    "<div class=\"page-main\"><h1>Unknown document: " + Html.esc(slug) + "</h1>"
                            + "<p><a href=\"/docs\">Takaisin dokumentaatioon</a></p></div>");
        }
        return PageViews.docs(all, current);
    }

    @GetMapping("/api/docs")
    @ResponseBody
    public Map<String, Object> indexJson() {
        return Map.of("root", docs.repoRoot().toString(), "docs", docs.index());
    }
}
