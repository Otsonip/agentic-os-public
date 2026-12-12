package fi.otsonip.agentic.app.render;

import fi.otsonip.agentic.core.trace.TraceArtifact;
import fi.otsonip.agentic.core.trace.TraceCompiler;
import fi.otsonip.agentic.core.trace.TraceModel;
import fi.otsonip.agentic.core.trace.TraceLens;
import fi.otsonip.agentic.core.trace.TraceSlice;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T1: the trace reaches the screen, and everything on it comes from a document.
 *
 * <p>The test does not check that the page looks nice; it checks the two claims that would make the
 * page a lie — that the words are quotations, and that rendering twice yields the same bytes.
 */
class TraceTemplateTest {

    private static TraceModel model() {
        return new TraceCompiler(Path.of("..").toAbsolutePath().normalize())
                .compile(TraceFactory.SOURCES);
    }

    @Test
    void everyQuotedTitleOfTheOpenStepReachesTheScreen() {
        TraceModel model = model();
        String html = new UiRenderer().render(TraceFactory.surface(model), UiRenderer.Context.of(Bindings.empty()));
        var first = TraceSlice.of(model).get(0);

        for (TraceArtifact a : first.artifacts()) {
            String title = a.title().replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                    .replace("\"", "&quot;");
            assertTrue(html.contains(title), "missing quotation: " + a.title() + " (" + a.id() + ")");
        }
        assertTrue(html.contains("data-step=\"p1\"") && html.contains("data-step=\"p3\""),
                "every step is a chip, even the closed ones");
    }

    /**
     * The layer names are chrome, and the product is in English. They used to be a constant `FI` inside
     * the factory, so the page read "invariantti / skenaario / koodi" in a request that asked for English —
     * a language bug that no test noticed because every test rendered in Finnish too.
     */
    @Test
    void theLayerNamesFollowTheRequestLanguage() {
        TraceModel model = model();
        String english = new UiRenderer().render(
                TraceFactory.surface(model, "p1", TraceLens.DATA, "trace-page", java.util.Locale.ENGLISH),
                UiRenderer.Context.of(Bindings.empty(), java.util.Locale.ENGLISH));
        String finnish = new UiRenderer().render(
                TraceFactory.surface(model, "p1", TraceLens.DATA, "trace-page", new java.util.Locale("fi")),
                UiRenderer.Context.of(Bindings.empty(), new java.util.Locale("fi")));

        assertTrue(english.contains(">invariant</span>"), "the invariant layer is English by default");
        assertTrue(english.contains(">scenario</span>"), "and so is the gherkin layer");
        assertTrue(finnish.contains(">invariantti</span>"), "a Finnish request still gets Finnish");
    }

    @Test
    void theSameModelRendersTheSameBytes() {
        TraceModel model = model();
        String first = new UiRenderer().render(TraceFactory.surface(model), UiRenderer.Context.of(Bindings.empty()));
        String second = new UiRenderer().render(TraceFactory.surface(model), UiRenderer.Context.of(Bindings.empty()));

        assertEquals(first, second);
    }

    @Test
    void theViewCarriesItsOwnFingerprint() {
        TraceModel model = model();
        String html = new UiRenderer().render(TraceFactory.surface(model), UiRenderer.Context.of(Bindings.empty()));

        assertTrue(html.contains(TraceCompiler.hash(model).substring(0, 12)),
                "a view that claims provenance must show the hash it was built from");
    }

    @Test
    void slicesPutEachStepInEveryLayerThatHasIt() {
        TraceModel model = model();

        TraceSlice claim = TraceSlice.of(model).stream().filter(s -> s.step().equals("p1")).findFirst()
                .orElseThrow();
        assertTrue(claim.byLayer().keySet().containsAll(java.util.List.of("process", "gherkin", "tla", "arch")),
                claim.byLayer().keySet().toString());
        assertTrue(claim.complete());

        TraceSlice fence = TraceSlice.of(model).stream().filter(s -> s.step().equals("p2")).findFirst()
                .orElseThrow();
        assertTrue(!fence.complete(), "p2 has no scenario or invariant — and the view says so by omission");
    }

    @Test
    void eachCitationPointsAtItsOwnLine() {
        var process = model().layer("process");

        long distinct = process.stream().map(a -> a.source()).distinct().count();
        assertEquals(process.size(), distinct,
                "every step is quoted from its own line, not from the section header: "
                        + process.stream().map(a -> a.id() + "=" + a.source()).toList());
    }

    @Test
    void theViewIsBuiltFromTraceComponents() {
        String html = new UiRenderer().render(TraceFactory.surface(model()), UiRenderer.Context.of(Bindings.empty()));

        assertTrue(html.contains("class=\"tr-step"), "steps are chips, so a click has a target: " + html);
        assertTrue(html.contains("data-step=\"p1\""), html);
        assertTrue(html.contains("aria-pressed=\"true\""), "the open step says it is open");
        assertTrue(html.contains("class=\"tr-layers\""), html);
        assertTrue(html.contains("class=\"tr-src\"") , "every row carries its citation");
        assertTrue(html.contains("tone-success"), "a passed status is also a word, and it is visible");
    }
}
