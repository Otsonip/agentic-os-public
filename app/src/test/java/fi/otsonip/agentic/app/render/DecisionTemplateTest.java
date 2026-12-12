package fi.otsonip.agentic.app.render;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import fi.otsonip.agentic.core.protocol.UiProtocol.Surface;
import fi.otsonip.agentic.core.registry.ComponentRegistry;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The decision view is a projection of {@code decisions.json}, never a paraphrase. These tests pin
 * that: the title on screen is the title in the registry, the counters are its counters, and the
 * template adds no component types of its own.
 */
class DecisionTemplateTest {

    private static JsonNode registry() throws Exception {
        try (InputStream in = DecisionTemplateTest.class.getResourceAsStream("/decisions.json")) {
            return new ObjectMapper().readTree(in);
        }
    }

    private static JsonNode firstOpen(JsonNode root) {
        for (JsonNode d : root.path("decisions")) {
            if ("open".equals(d.path("state").asText())) {
                return d;
            }
        }
        return root.path("decisions").get(0);
    }

    @Test
    void theFocusedQuestionIsTheOneWrittenDown() throws Exception {
        JsonNode root = registry();
        JsonNode focus = firstOpen(root);

        Surface surface = DecisionFactory.surface(Locale.ENGLISH);
        String html = new UiRenderer().render(surface, UiRenderer.Context.of(Bindings.empty(), Locale.ENGLISH));

        assertTrue(html.contains(escape(focus.path("title").asText())),
                "the question must be quoted, not rewritten: " + html);
        assertTrue(html.contains(focus.path("id").asText()), "the id is visible");
        assertTrue(html.contains(root.path("counts").path("open").asText()),
                "counts come from the registry");
        assertTrue(html.contains(root.path("contentHash").asText("").substring(0, 12)),
                "the hash is shown, so provenance is checkable");
    }

    @Test
    void theTemplateAddsNoComponentTypes() throws Exception {
        Surface surface = DecisionFactory.surface(Locale.ENGLISH);
        var known = ComponentRegistry.standard();
        surface.components().values().forEach(c ->
                assertTrue(known.type(c.type()).isPresent(),
                        "unknown type rendered: " + c.type()));
        assertFalse(surface.components().isEmpty());
        assertEquals(2, surface.component("root").children().size(), "the split has exactly two sides");
    }

    @Test
    void anEmptyQueueIsAStateNotABlankList() throws Exception {
        String registry = """
                {"generatedAt":"2026-12-05","contentHash":"abc123def456","sources":["docs/FEATURES.md"],
                 "counts":{"open":0,"decided":31,"proposals":8},
                 "decisions":[{"id":"O1","title":"the first one","state":"decided","source":"docs/FEATURES.md"}]}
                """;

        Surface surface = DecisionFactory.surface(new ObjectMapper().readTree(registry), Locale.ENGLISH);
        String html = new UiRenderer().render(surface, UiRenderer.Context.of(Bindings.empty(), Locale.ENGLISH));

        assertTrue(html.contains("All decided"), html);
        assertTrue(html.contains("31"), "how many were decided is the point of the summary");
        assertTrue(html.contains("done"), "the state is named");
        assertTrue(html.contains("O1"), "the history is still readable, not hidden");
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }
}
