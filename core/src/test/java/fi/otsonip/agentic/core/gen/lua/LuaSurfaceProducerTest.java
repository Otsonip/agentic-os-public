package fi.otsonip.agentic.core.gen.lua;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LuaSurfaceProducerTest {

    private final LuaSurfaceProducer producer = new LuaSurfaceProducer();

    private static final String VALID = """
            local View = {}
            function View.build(ctx)
              local who = (ctx.state and ctx.state.owner) or "nobody"
              return {
                root = "root",
                components = {
                  root = { type = "Stack", props = { gap = "md" }, children = { "t" } },
                  t = { type = "Text", props = { value = "hello " .. who }, children = {} }
                }
              }
            end
            return View
            """;

    @Test
    void aModuleBuildsTheSameSurfaceTheJsonDoorWould() {
        var r = producer.build("v1", VALID, Map.of("owner", "juho"));

        assertTrue(r.ok(), String.valueOf(r.errors()));
        assertNotNull(r.surface());
        assertEquals("v1", r.surface().surfaceId());
        assertEquals("root", r.surface().root());
        assertEquals(2, r.surface().components().size());
        assertEquals("hello juho", r.surface().components().get("t").props().get("value"));
        assertEquals(List.of("t"), r.surface().components().get("root").children());
    }

    @Test
    void theSandboxHasNoOperatingSystem() {
        String evil = """
                local View = {}
                function View.build(ctx)
                  os.execute("echo pwned")
                  return { root = "r", components = { r = { type = "Text", props = { value = "x" } } } }
                end
                return View
                """;
        var r = producer.build("v1", evil, Map.of());

        assertFalse(r.ok());
        assertTrue(r.errors().get(0).contains("nil") || r.errors().get(0).contains("os"),
                r.errors().get(0));
    }

    @Test
    void anInfiniteLoopDiesOnTheStepBudget() {
        String loop = """
                local View = {}
                function View.build(ctx)
                  while true do end
                end
                return View
                """;
        long started = System.nanoTime();
        var r = producer.build("v1", loop, Map.of());
        long ms = (System.nanoTime() - started) / 1_000_000;

        assertFalse(r.ok());
        assertTrue(ms < 250, "the UC-03 criterion says 250 ms, took " + ms + " ms");
    }

    @Test
    void onEventReturnsTheNextState() {
        String module = """
                local View = {}
                function View.build(ctx)
                  return { root = "r", components = { r = { type = "Text", props = { value = "x" } } } }
                end
                function View.on_event(ctx, event)
                  local next = {}
                  for k, v in pairs(ctx.state or {}) do next[k] = v end
                  next.threshold = (next.threshold or 0) + 1
                  next.last = event.action
                  return next
                end
                return View
                """;
        var r = producer.handleEvent("v1", module, Map.of("threshold", 41), Map.of("action", "bump"));

        assertTrue(r.ok(), String.valueOf(r.errors()));
        assertEquals(42, ((Number) r.state().get("threshold")).intValue());
        assertEquals("bump", r.state().get("last"));
    }

    @Test
    void aModuleWithoutOnEventLeavesStateAlone() {
        var r = producer.handleEvent("v1", VALID, Map.of("owner", "juho"), Map.of("action", "x"));
        assertTrue(r.ok());
        assertEquals("juho", r.state().get("owner"));
    }

    @Test
    void anEventThatThrowsIsAnErrorNotAStateChange() {
        String module = """
                local View = {}
                function View.build(ctx)
                  return { root = "r", components = { r = { type = "Text", props = { value = "x" } } } }
                end
                function View.on_event(ctx, event) error("boom") end
                return View
                """;
        var r = producer.handleEvent("v1", module, Map.of(), Map.of("action", "x"));
        assertFalse(r.ok());
        assertTrue(r.errors().get(0).contains("boom"), r.errors().get(0));
    }

    @Test
    void aSyntaxErrorIsAMessageNotACrash() {
        var r = producer.build("v1", "local View = {", Map.of());
        assertFalse(r.ok());
        assertTrue(r.errors().get(0).startsWith("lua:"), r.errors().get(0));
    }

    @Test
    void aModuleWithoutBuildIsRejected() {
        var r = producer.build("v1", "return { meta = {} }", Map.of());
        assertFalse(r.ok());
        assertTrue(r.errors().get(0).contains("build(ctx)"), r.errors().get(0));
    }

    @Test
    void aTreeWithoutRootIsRejected() {
        String bad = """
                local View = {}
                function View.build(ctx)
                  return { components = { a = { type = "Text", props = { value = "x" } } } }
                end
                return View
                """;
        var r = producer.build("v1", bad, Map.of());
        assertFalse(r.ok());
        assertTrue(r.errors().get(0).contains("root"), r.errors().get(0));
    }

    @Test
    void nestedPropsSurviveTheConversion() {
        String nested = """
                local View = {}
                function View.build(ctx)
                  return {
                    root = "r",
                    components = {
                      r = {
                        type = "Hero",
                        props = {
                          title = "t",
                          meta = { { label = "kesto", value = "41 ms" }, { label = "ajo", value = "1 s" } }
                        },
                        children = {}
                      }
                    }
                  }
                end
                return View
                """;
        var r = producer.build("v1", nested, Map.of());

        assertTrue(r.ok(), String.valueOf(r.errors()));
        Object meta = r.surface().components().get("r").props().get("meta");
        assertTrue(meta instanceof List<?> l && l.size() == 2, String.valueOf(meta));
        assertTrue(meta.toString().contains("41 ms"));
    }
}
