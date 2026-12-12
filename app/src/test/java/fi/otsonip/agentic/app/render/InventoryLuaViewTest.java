package fi.otsonip.agentic.app.render;

import com.fasterxml.jackson.databind.ObjectMapper;
import fi.otsonip.agentic.core.gen.lua.LuaSurfaceProducer;
import fi.otsonip.agentic.core.registry.ComponentRegistry;
import fi.otsonip.agentic.core.registry.UiValidator;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * The inventory view is a Lua module like any other door: it must validate through the same
 * {@link UiValidator} and render through the same {@link UiRenderer}. The test writes the HTML so the
 * same artefact can be screenshotted for the manual — evidence, not a claim.
 */
class InventoryLuaViewTest {

    @Test
    void theInventoryRendersFromItsOwnData() throws Exception {
        Path data = Path.of("..", "data", "inventory.json");
        Path lua = Path.of("..", "views", "inventory.lua");
        assumeTrue(Files.isRegularFile(data) && Files.isRegularFile(lua),
                "run python tools/inventory.py first");

        @SuppressWarnings("unchecked")
        Map<String, Object> state = new ObjectMapper().readValue(data.toFile(), Map.class);
        var result = new LuaSurfaceProducer().build("inventory", Files.readString(lua), state);

        assertTrue(result.ok(), () -> "lua refused: " + result.errors());
        var registry = ComponentRegistry.standard();
        var validation = new UiValidator(registry).validate(result.surface());
        List<String> errors = validation.errors();
        assertTrue(errors.isEmpty(), () -> "validator refused: " + errors);

        String html = new UiRenderer().render(result.surface(),
                UiRenderer.Context.of(Bindings.builder().putAll(state).build()));
        Files.createDirectories(Path.of("target", "manual"));
        Files.writeString(Path.of("target", "manual", "inventory.html"), html, StandardCharsets.UTF_8);

        assertTrue(html.contains("What this system can do"), "the hero is drawn");
        assertTrue(html.contains("capabilities without a row"), "the gap alert is drawn");
        assertTrue(html.contains("The largest gaps"), "the gap list is drawn");
        assertTrue(html.length() > 4000, "a real page, not a stub: " + html.length());
    }
}
