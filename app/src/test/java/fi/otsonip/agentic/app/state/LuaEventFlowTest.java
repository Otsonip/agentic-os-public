package fi.otsonip.agentic.app.state;

import fi.otsonip.agentic.app.render.Bindings;
import fi.otsonip.agentic.app.render.UiRenderer;
import fi.otsonip.agentic.core.gen.lua.LuaSurfaceProducer;
import fi.otsonip.agentic.core.registry.ComponentRegistry;
import fi.otsonip.agentic.core.registry.UiValidator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The event path end to end without HTTP: a Lua view is recorded, an event runs {@code on_event},
 * the surface is rebuilt from the new state, validated, and stored as a revision of the same
 * version. This is exactly the sequence {@code VersionController.event} performs.
 */
class LuaEventFlowTest {

    private static final String MODULE = """
            local View = {}
            function View.build(ctx)
              local n = (ctx.state and ctx.state.count) or 0
              return {
                root = "root",
                components = {
                  root = { type = "Stack", props = {}, children = { "t" } },
                  t = { type = "Text", props = { value = "count " .. tostring(n) }, children = {} }
                }
              }
            end
            function View.on_event(ctx, event)
              local next = {}
              for k, v in pairs(ctx.state or {}) do next[k] = v end
              if event.action == "inc" then next.count = (next.count or 0) + 1 end
              return next
            end
            return View
            """;

    @Test
    void anEventRebuildsTheViewUnderTheSameVersion(@TempDir Path dir) {
        var versions = new ViewVersions(new VersionStore(dir.toString()));
        var producer = new LuaSurfaceProducer();
        var registry = ComponentRegistry.standard();
        var validator = new UiValidator(registry);
        var renderer = new UiRenderer();

        var built = producer.build("counter", MODULE, Map.of("count", 0));
        assertTrue(built.ok(), String.valueOf(built.errors()));
        var window = versions.record("juho", "counter", built.surface(), "ui.lua", null, MODULE);
        assertEquals(1, window.versions().size());

        // event: on_event -> build -> validate -> applyState(rebuilt)
        Map<String, Object> merged = new LinkedHashMap<>(window.state());
        merged.putAll(Map.of());
        var handled = producer.handleEvent("counter", MODULE, merged, Map.of("action", "inc", "inputs", Map.of()));
        assertTrue(handled.ok(), String.valueOf(handled.errors()));
        assertEquals(1, ((Number) handled.state().get("count")).intValue());

        var rebuilt = producer.build("counter", MODULE, handled.state());
        assertTrue(rebuilt.ok(), String.valueOf(rebuilt.errors()));
        assertTrue(validator.validate(rebuilt.surface()).ok(), validator.validate(rebuilt.surface()).message());

        var after = versions.applyState("juho", "counter", "inc", handled.state(), rebuilt.surface());

        assertEquals(1, after.versions().size(), "an event is a revision, not a version");
        assertEquals(1, after.revision());
        assertEquals("count 1", after.rendered().components().get("t").props().get("value"));

        String html = renderer.render(after.rendered(), UiRenderer.Context.of(Bindings.empty()));
        assertTrue(html.contains("count 1"), html);
    }
}
