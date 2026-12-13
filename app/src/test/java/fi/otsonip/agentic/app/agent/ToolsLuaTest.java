package fi.otsonip.agentic.app.agent;

import fi.otsonip.agentic.app.coord.Coordinator;
import fi.otsonip.agentic.app.llm.Llm;
import fi.otsonip.agentic.core.registry.ComponentRegistry;
import fi.otsonip.agentic.core.registry.UiValidator;
import fi.otsonip.agentic.core.sandbox.WorkspaceFs;
import fi.otsonip.agentic.core.sim.SimulationEngine;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The Lua door ends at the same gate as the JSON door: whatever a module builds is validated by
 * {@code UiValidator} before it can become the session's surface.
 */
class ToolsLuaTest {

    private Tools tools(Path dir) throws Exception {
        ComponentRegistry registry = ComponentRegistry.standard();
        return new Tools(new ObjectMapper(), registry, new UiValidator(registry),
                new SimulationEngine(), Map.of(), new WorkspaceFs(dir), new Coordinator());
    }

    private static Llm.ToolCall lua(String source) {
        String args = new ObjectMapperHolder().json(source);
        return new Llm.ToolCall("1", "ui.lua", args);
    }

    /** Tiny helper so the test does not hand-escape JSON. */
    private static final class ObjectMapperHolder {
        String json(String source) {
            try {
                return new com.fasterxml.jackson.databind.ObjectMapper()
                        .writeValueAsString(Map.of("source", source, "reason", "test"));
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }
    }

    @Test
    void aValidModuleBecomesTheSessionSurface(@TempDir Path dir) throws Exception {
        Tools tools = tools(dir);
        AgentSession session = new AgentSession("s1", "juho");

        String out = tools.execute(session, lua("""
                local View = {}
                function View.build(ctx)
                  return {
                    root = "root",
                    components = {
                      root = { type = "Stack", props = { gap = "md" }, children = { "t" } },
                      t = { type = "Text", props = { value = "from lua" }, children = {} }
                    }
                  }
                end
                return View
                """));

        assertTrue(out.contains("\"ok\":true"), out);
        assertTrue(out.contains("\"version\":0"), "no governance in this test means version 0");
        assertEquals(2, session.surface().components().size());
        assertEquals("from lua", session.surface().components().get("t").props().get("value"));
    }

    @Test
    void aComponentOutsideTheLibraryIsRejectedByTheSameValidator(@TempDir Path dir) throws Exception {
        Tools tools = tools(dir);
        AgentSession session = new AgentSession("s1", "juho");
        var before = session.surface();

        String out = tools.execute(session, lua("""
                local View = {}
                function View.build(ctx)
                  return {
                    root = "root",
                    components = { root = { type = "Script", props = {}, children = {} } }
                  }
                end
                return View
                """));

        assertTrue(out.contains("\"ok\":false"), out);
        assertTrue(out.contains("unknown type"), out);
        assertEquals(before.components().size(), session.surface().components().size(),
                "a rejected module must not replace the visible view");
    }

    @Test
    void aForbiddenGlobalFailsTheCallNotTheServer(@TempDir Path dir) throws Exception {
        Tools tools = tools(dir);
        AgentSession session = new AgentSession("s1", "juho");

        String out = tools.execute(session, lua("""
                local View = {}
                function View.build(ctx)
                  os.execute("echo pwned")
                  return { root = "r", components = {} }
                end
                return View
                """));

        assertTrue(out.contains("\"ok\":false"), out);
        assertTrue(out.contains("lua:"), out);
    }
}
