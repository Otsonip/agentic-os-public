package fi.otsonip.agentic.core.legal;

import fi.otsonip.agentic.core.registry.ComponentRegistry;
import fi.otsonip.agentic.core.registry.UiValidator;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Six forms from one dataset, chosen by rules.
 *
 * <p>Two properties matter and both are tested here: the same input always chooses the same form
 * (determinism), and every form is a legal surface — it validates against the registry, so the
 * presenter cannot invent a component the renderer does not have.
 */
class LegalPresenterTest {

    private final LegalLibrary library = LegalLibrary.bundled();
    private final UiValidator validator = new UiValidator(ComponentRegistry.standard());

    private List<LegalLibrary.Hit> hits(String query, int limit) {
        var h = library.search(query, limit);
        assertFalse(h.isEmpty(), "fixture query produced no hits: " + query);
        return h;
    }

    @Test
    void aDeadlineQuestionGetsATimeline() {
        assertEquals(LegalForm.TIMELINE, LegalForm.choose("milloin tapaaminen on määräaika", hits("lapsi", 10)));
    }

    @Test
    void aComparisonQuestionGetsASideBySide() {
        assertEquals(LegalForm.SPLIT, LegalForm.choose("vertaa sopimusta lakiin", hits("lapsi", 10)));
    }

    @Test
    void aQuestionAcrossThreeActsGetsATree() {
        // Built by hand: the rule is about the shape of the hit list, not about what ranks first.
        List<LegalLibrary.Hit> across = List.of(
                hit("417/2007:1"), hit("361/1983:1"), hit("704/1975:1"));

        assertEquals(LegalForm.TREE, LegalForm.choose("lapsi", across));
    }

    @Test
    void manyHitsGetATable() {
        List<LegalLibrary.Hit> many = new java.util.ArrayList<>();
        for (int i = 0; i < 11; i++) {
            many.add(hit(library.all().get(i).id()));
        }
        assertEquals(LegalForm.TABLE, LegalForm.choose("lapsi", many));
    }

    @Test
    void anExportRequestGetsAReport() {
        assertEquals(LegalForm.REPORT, LegalForm.choose("tee raportti päätöksen perusteluksi", hits("lapsi", 2)));
    }

    @Test
    void aShortQuestionGetsCards() {
        assertEquals(LegalForm.CARDS, LegalForm.choose("tapaamisoikeus", hits("tapaamisoikeus", 2)));
    }

    @Test
    void everyFormValidatesAgainstTheRegistry() {
        List<LegalLibrary.Hit> h = hits("lapsi", 10);
        for (LegalForm f : LegalForm.values()) {
            var p = LegalPresenter.present("lapsi", h, f);
            var result = validator.validate(p.surface());
            assertTrue(result.ok(), f + " does not validate: " + result.message());
            assertTrue(p.surface().components().containsKey(p.surface().root()), f + " has no root");
        }
    }

    @Test
    void theSameInputRendersTheSameSurfaceTwice() {
        List<LegalLibrary.Hit> h = hits("lapsi", 10);
        var a = LegalPresenter.present("lapsi", h);
        var b = LegalPresenter.present("lapsi", h);

        assertEquals(a.form(), b.form());
        assertEquals(a.surface().surfaceId(), b.surface().surfaceId());
        assertEquals(a.surface().components(), b.surface().components());
    }

    @Test
    void eachFormUsesItsOwnComponents() {
        List<LegalLibrary.Hit> h = hits("lapsi", 10);
        assertTrue(types(LegalForm.CARDS, h).contains("StatuteCard"));
        assertTrue(types(LegalForm.SPLIT, h).containsAll(List.of("Split", "MarkedText", "CitationCard")));
        assertTrue(types(LegalForm.TREE, h).contains("Tree"));
        assertTrue(types(LegalForm.TIMELINE, h).contains("Timeline"));
        assertTrue(types(LegalForm.TABLE, h).contains("Table"));
        assertTrue(types(LegalForm.REPORT, h).containsAll(List.of("Markdown", "CitationList")));
    }

    private LegalLibrary.Hit hit(String id) {
        Statute s = library.all().stream().filter(x -> x.id().equals(id)).findFirst().orElseThrow();
        return new LegalLibrary.Hit(s, 5, List.of("lapsi"));
    }

    private List<String> types(LegalForm f, List<LegalLibrary.Hit> h) {
        return LegalPresenter.present("lapsi", h, f).surface().components().values().stream()
                .map(fi.otsonip.agentic.core.protocol.UiProtocol.Component::type)
                .toList();
    }
}
