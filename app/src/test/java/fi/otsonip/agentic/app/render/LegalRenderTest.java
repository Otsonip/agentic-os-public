package fi.otsonip.agentic.app.render;

import fi.otsonip.agentic.core.legal.LegalForm;
import fi.otsonip.agentic.core.legal.LegalLibrary;
import fi.otsonip.agentic.core.legal.LegalPresenter;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The six forms have to survive the renderer and the check, not just the validator. This is the test
 * that would have caught "the component exists but draws an empty box".
 */
class LegalRenderTest {

    private final LegalLibrary library = LegalLibrary.bundled();
    private final UiRenderer renderer = new UiRenderer();

    private String render(LegalForm form) {
        var hits = library.search("lapsi", form == LegalForm.TABLE ? 40 : 10);
        var p = LegalPresenter.present("lapsi", hits, form);
        var html = renderer.render(p.surface(), UiRenderer.Context.of(Bindings.empty()));
        var report = SurfaceCheck.check(p.surface(), html, Bindings.empty());
        assertTrue(report.passed(), form + " failed the surface check: " + report.summary());
        return html;
    }

    @Test
    void cardsRenderVerbatimTextAndAFinlexLink() {
        String html = render(LegalForm.CARDS);
        assertTrue(html.contains("class=\"statute\""), html.substring(0, Math.min(400, html.length())));
        assertTrue(html.contains("https://www.finlex.fi/"), "a statute card must link to the act");
        assertTrue(html.contains("<mark"), "the matched term should be marked in the text");
    }

    @Test
    void theSplitPairsTheActWithItsCitations() {
        String html = render(LegalForm.SPLIT);
        assertTrue(html.contains("split"), html.substring(0, Math.min(400, html.length())));
        assertTrue(html.contains("class=\"citation\""));
        assertTrue(html.contains("marked-body"));
    }

    @Test
    void theTreeGroupsByAct() {
        String html = render(LegalForm.TREE);
        assertTrue(html.contains("class=\"tree\""));
        assertTrue(html.contains("tree-group"));
        assertTrue(html.contains("361/1983"));
    }

    @Test
    void theTimelineReadsAsEvents() {
        String html = render(LegalForm.TIMELINE);
        assertTrue(html.contains("class=\"timeline\""));
        assertTrue(html.contains("tl-item"));
        assertTrue(html.contains("tl-when"));
    }

    @Test
    void theTableHasColumnsAndRows() {
        String html = render(LegalForm.TABLE);
        assertTrue(html.contains("<table"));
        assertTrue(html.contains("<td"), "the table must have cells");
    }

    @Test
    void theReportCarriesAListOfCitations() {
        String html = render(LegalForm.REPORT);
        assertTrue(html.contains("citation-list"));
        assertTrue(html.contains("cite-quote"));
    }

    @Test
    void noFormShowsAnUnknownComponent() {
        for (LegalForm form : LegalForm.values()) {
            assertFalse(render(form).contains("Tuntematon komponentti"), form + " hit the unknown branch");
        }
    }
}
