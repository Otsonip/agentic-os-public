package fi.otsonip.agentic.app.i18n;

import fi.otsonip.agentic.app.render.Bindings;
import fi.otsonip.agentic.app.render.UiRenderer;
import fi.otsonip.agentic.core.protocol.UiProtocol.Surface;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What belongs to us is translated; what belongs to the model is not touched.
 *
 * <p>This is the line that keeps the system honest: a generated surface must render exactly the
 * same text in both languages (the model writes it), while the chrome around it — "You", "Agent",
 * "Approve" — follows the session language.
 */
class RendererLocaleTest {

    private final UiRenderer renderer = new UiRenderer(Messages.defaults());

    private static Surface message(String text) {
        return new Surface("1.0", "chat", "m", Map.of("m",
                new fi.otsonip.agentic.core.protocol.UiProtocol.Component("m", "Message",
                        Map.of("role", "user", "text", text), List.of())));
    }

    @Test
    void chatChromeFollowsTheLocale() {
        String fi = renderer.render(message("hei"), UiRenderer.Context.of(Bindings.empty(), Languages.FINNISH));
        String en = renderer.render(message("hei"), UiRenderer.Context.of(Bindings.empty(), Languages.ENGLISH));

        assertTrue(fi.contains("Sinä"), fi);
        assertTrue(en.contains("You"), en);
        assertFalse(en.contains("Sinä"), "English render still carries Finnish chrome: " + en);
    }

    @Test
    void generatedTextIsNeverTranslated() {
        String text = "Kriittinen polku on 42 päivää";
        String en = renderer.render(message(text), UiRenderer.Context.of(Bindings.empty(), Languages.ENGLISH));

        assertTrue(en.contains(text), "the model's own words must pass through untouched: " + en);
    }

    @Test
    void emptySurfaceUsesTheBundle() {
        String en = renderer.render(Surface.empty("empty"),
                UiRenderer.Context.of(Bindings.empty(), Languages.ENGLISH));
        String fi = renderer.render(Surface.empty("empty"),
                UiRenderer.Context.of(Bindings.empty(), Languages.FINNISH));

        assertTrue(en.contains("No view yet"), en);
        assertTrue(fi.contains("Ei näkymää"), fi);
    }

    @Test
    void unknownLocaleIsNormalisedToTheProductLanguage() {
        String html = renderer.render(message("x"),
                new UiRenderer.Context(Bindings.empty(), Map.of(), "m", "2d", Locale.forLanguageTag("sv")));

        assertTrue(html.contains("You"), "an unknown locale is normalised to English: " + html);
    }

    /** A key that does not exist must be loud in the middle of the page, not silently empty. */
    @Test
    void missingKeyRendersVisibly() {
        String value = Messages.defaults().t("ui.does.not.exist", Languages.ENGLISH);

        assertTrue(value.startsWith("!") && value.endsWith("!"), value);
    }
}
