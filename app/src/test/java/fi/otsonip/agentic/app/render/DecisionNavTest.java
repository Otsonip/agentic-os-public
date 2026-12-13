package fi.otsonip.agentic.app.render;

import com.fasterxml.jackson.databind.ObjectMapper;
import fi.otsonip.agentic.app.scene.NodeScript;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The review flow's keyboard contract: one tab stop, arrows inside, Home/End at the ends, and every
 * move announced. The list is a listbox even before JavaScript runs, so a screen reader that never
 * gets the module still hears a list rather than a pile of divs.
 */
class DecisionNavTest {

    @Test
    void theQueueIsAListboxBeforeAnyScriptRuns() {
        String html = new UiRenderer().render(DecisionFactory.surface(java.util.Locale.ENGLISH), UiRenderer.Context.of(Bindings.empty()));

        assertTrue(html.contains("role=\"listbox\""), html);
        assertTrue(html.contains("role=\"option\""), html);
        assertTrue(html.contains("data-label="), "each row can announce itself");
        assertTrue(html.contains("tabindex=\"0\""), "one tab stop for the whole list");
    }

    @Test
    void arrowMovementIsPureMaths() throws Exception {
        NodeScript.Result result = NodeScript.run(Path.of("..").toAbsolutePath().normalize(),
                "tools/decision-nav-test.mjs");

        assertTrue(result.exit() != -1, "node is not available");
        assertEquals(0, result.exit(), result.stderr());
        int checks = new ObjectMapper().readTree(result.stdout()).path("checks").asInt(0);
        assertTrue(checks >= 8, "expected the full battery, got " + checks);
    }
}
