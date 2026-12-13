package fi.otsonip.agentic.app.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import fi.otsonip.agentic.app.coord.Coordinator;
import fi.otsonip.agentic.app.llm.Llm;
import fi.otsonip.agentic.core.registry.ComponentRegistry;
import fi.otsonip.agentic.core.registry.UiValidator;
import fi.otsonip.agentic.core.sandbox.WorkspaceFs;
import fi.otsonip.agentic.core.sim.SimulationEngine;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The size of a piece of work should be visible before the work starts.
 *
 * <p>These tests pin the three answers and, just as importantly, that the answer is advice: a split is
 * proposed, not enforced, and the tool always says how many files and areas it counted so the number
 * can be argued with.
 */
class ScopeAnalysisTest {

    @Test
    void aSmallChangeIsOk() {
        var r = ScopeAnalysis.analyze(List.of("src/app.js", "src/style.css"), 8, 2);

        assertEquals(ScopeAnalysis.OK, r.verdict(), r.advice());
        assertEquals(2, r.files());
        assertEquals(1, r.areas());
        assertTrue(r.advice().contains("Small enough"), r.advice());
    }

    @Test
    void crossingManyAreasIsASplitWithBatches() {
        var r = ScopeAnalysis.analyze(List.of(
                "api/server.js", "api/routes.js", "api/auth.js",
                "web/index.html", "web/app.js", "web/style.css",
                "db/schema.sql", "db/migrations/001.sql"), 8, 2);

        assertEquals(ScopeAnalysis.SPLIT, r.verdict(), r.advice());
        assertEquals(3, r.areas());
        assertEquals(3, r.batches().size(), "one batch per area: " + r.batches());
        assertEquals("api", r.batches().get(0).area());
        assertTrue(r.advice().contains("Propose these batches"), r.advice());
    }

    @Test
    void aSingleHugeAreaIsTooBigRatherThanSplit() {
        StringBuilder files = new StringBuilder();
        var list = new java.util.ArrayList<String>();
        for (int i = 0; i < 12; i++) {
            list.add("core/file" + i + ".java");
        }

        var r = ScopeAnalysis.analyze(list, 8, 2);

        assertEquals(ScopeAnalysis.TOO_BIG, r.verdict(), r.advice());
        assertTrue(r.advice().contains("Ask the user which part matters first"), r.advice());
    }

    @Test
    void duplicatesAndStrayPathsAreCleanedNotCounted() {
        var r = ScopeAnalysis.analyze(List.of("./src/a.js", "src/a.js", " ", "/etc/passwd",
                "src\\b.js"), 8, 2);

        assertEquals(2, r.files(), "a duplicate is one file, and an absolute path is not a workspace file");
        assertEquals(List.of("src/a.js", "src/b.js"), r.byArea().get("src"));
    }

    @Test
    void theToolSaysWhichFilesExistAndWhichAreNew() throws Exception {
        Path root = Files.createTempDirectory("scope-ws");
        Files.createDirectories(root.resolve("src"));
        Files.writeString(root.resolve("src/existing.js"), "// hi");
        Tools tools = new Tools(new ObjectMapper(), ComponentRegistry.standard(),
                new UiValidator(ComponentRegistry.standard()), new SimulationEngine(), Map.of(),
                new WorkspaceFs(root), new Coordinator());
        var session = new AgentSession("scope-1", "juho");

        String result = tools.execute(session, new Llm.ToolCall("c1", "plan.scope",
                "{\"request\":\"add a button\",\"files\":[\"src/existing.js\",\"src/new.js\"]}"));

        assertTrue(result.contains("\"ok\":true"), result);
        assertTrue(result.contains("\"verdict\":\"ok\""), result);
        assertTrue(result.contains("\"existing\":[\"src/existing.js\"]"), result);
        assertTrue(result.contains("\"missing\":[\"src/new.js\"]"), result);
    }

    @Test
    void theToolRefusesAnEmptyListInsteadOfGuessing() throws Exception {
        Tools tools = new Tools(new ObjectMapper(), ComponentRegistry.standard(),
                new UiValidator(ComponentRegistry.standard()), new SimulationEngine(), Map.of(),
                new WorkspaceFs(Files.createTempDirectory("scope-empty")), new Coordinator());
        var session = new AgentSession("scope-2", "juho");

        String result = tools.execute(session, new Llm.ToolCall("c1", "plan.scope", "{\"files\":[]}"));

        assertTrue(result.contains("\"ok\":false"), result);
        assertTrue(result.contains("files is required"), result);
    }
}
