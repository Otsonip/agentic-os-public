package fi.otsonip.agentic.app.render;

import fi.otsonip.agentic.core.trace.TraceCompiler;
import fi.otsonip.agentic.core.trace.TraceLens;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The lens is visible in the markup, and the health lens shows computed gaps, not a checklist. */
class TraceLensViewTest {

    private static String render(TraceLens lens) {
        var model = new TraceCompiler(Path.of("..").toAbsolutePath().normalize())
                .compile(TraceFactory.SOURCES);
        return new UiRenderer().render(TraceFactory.surface(model, "p1", lens),
                UiRenderer.Context.of(Bindings.empty()));
    }

    @Test
    void allThreeLensesAreOfferedAndOneIsChosen() {
        String html = render(TraceLens.DATA);

        assertTrue(html.contains("data-lens=\"data\""), html);
        assertTrue(html.contains("data-lens=\"guardrail\""), html);
        assertTrue(html.contains("data-lens=\"health\""), html);
        assertTrue(html.contains("aria-pressed=\"true\""), "one of them is the current one");
    }

    @Test
    void healthShowsTheMissingLayerAndDataDoesNot() {
        String health = render(TraceLens.HEALTH);
        String data = render(TraceLens.DATA);

        assertTrue(health.contains("missing layer"), health);
        assertFalse(data.contains("missing layer"), "the data lens does not accuse the documents");
    }
}
