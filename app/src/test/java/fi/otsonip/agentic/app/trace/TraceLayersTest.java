package fi.otsonip.agentic.app.trace;

import fi.otsonip.agentic.app.coord.AgentRunner;
import fi.otsonip.agentic.app.coord.Coordinator;
import fi.otsonip.agentic.app.coord.WorkflowService;
import fi.otsonip.agentic.app.state.Db;
import fi.otsonip.agentic.core.coord.WorkflowEngine;
import fi.otsonip.agentic.core.trace.TraceArtifact;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The two layers that used to be "a ledger and a graph, not layers".
 *
 * <p>The rule these tests protect is END-TO-END-TRACE §5: every layer reads the store it already has, and the
 * number in the layer is the number in the store. Nothing here calls a model or copies a table.
 */
class TraceLayersTest {

    @Test
    void executionIsAnAggregateOverTheLedgerAndSaysHowManyAndHowLong() {
        try (Db db = Db.inMemory()) {
            db.event("tool.result", "coder", "fs.read", "ok", 12, Map.of(), Map.of(), "");
            db.event("tool.result", "coder", "fs.write", "ok", 30, Map.of(), Map.of(), "");
            db.event("llm", "coder", "deepseek", "ok", 900, Map.of(), Map.of(), "");

            List<TraceArtifact> rows = TraceLayers.execution(db, 200);

            assertEquals(2, rows.size(), "one row per kind, not one per event");
            TraceArtifact tool = rows.stream().filter(r -> r.id().equals("exec:tool.result")).findFirst()
                    .orElseThrow();
            assertEquals("execution", tool.layer());
            assertEquals(2, tool.data().get("rows"));
            assertEquals(12L, tool.data().get("p50Ms"), "the lower middle of 12 and 30");
            assertTrue(tool.title().contains("median 12 ms"));
        }
    }

    @Test
    void topologyComesFromTheWorkflowGraphAndCountsItsGates() {
        WorkflowEngine.Workflow wf = new WorkflowEngine.Workflow("wf", "one gate", List.of(
                new WorkflowEngine.Step("a", "A", "reviewer", List.of(), true, null),
                new WorkflowEngine.Step("b", "B", "ops", List.of("a"), false, null)));
        WorkflowService service = new WorkflowService(Map.of("wf", wf), new Coordinator(),
                new AgentRunner(new Coordinator(), ctx -> "ok"));

        List<TraceArtifact> rows = TraceLayers.topology(service);

        assertEquals(1, rows.size());
        TraceArtifact topo = rows.get(0);
        assertEquals("topology", topo.layer());
        assertEquals(2, topo.data().get("steps"));
        assertEquals(1, topo.data().get("gates"));
        assertEquals(2, topo.data().get("agents"));
        assertEquals(List.of(TraceLayers.STORES), topo.steps(),
                "it appears once, in the stores slice, not once per step it mentions");
        assertTrue(((java.util.List<?>) topo.data().get("stepIds")).size() == 2, "the steps are in the data");
    }

    @Test
    void egressIsOneRowAndAbsentWhenNobodyTried() {
        try (Db db = Db.inMemory()) {
            assertNull(TraceLayers.egress(db, 200), "no attempts, no row — an empty layer is not a zero");

            db.event("egress", "sandbox", "example.com:443", "allow", 40, Map.of(), Map.of(), "");
            db.event("egress", "sandbox", "github.com:443", "deny", 1, Map.of(), Map.of(), "");
            db.event("egress", "sandbox", "github.com:80", "deny", 1, Map.of(), Map.of(), "");

            TraceArtifact row = TraceLayers.egress(db, 200);

            assertNotNull(row);
            assertEquals(1L, row.data().get("allow"));
            assertEquals(2L, row.data().get("deny"));
            assertTrue(row.title().contains("1 allowed, 2 refused"));
        }
    }

    @Test
    void theStoreLayersLandInTheirOwnSliceInsteadOfVanishing() {
        try (Db db = Db.inMemory()) {
            db.event("tool.result", "coder", "fs.read", "ok", 12, Map.of(), Map.of(), "");
            var artifacts = new java.util.ArrayList<TraceArtifact>();
            artifacts.addAll(TraceLayers.execution(db, 200));

            var model = new fi.otsonip.agentic.core.trace.TraceModel(artifacts, List.of());
            var slices = fi.otsonip.agentic.core.trace.TraceSlice.of(model);

            assertEquals(1, slices.size(), "one pseudo-step, not zero");
            assertEquals(TraceLayers.STORES, slices.get(0).step());
            assertFalse(slices.get(0).byLayer().getOrDefault("execution", List.of()).isEmpty(),
                    "and the execution row is in it — an artifact with no step used to disappear");
        }
    }

    @Test
    void theStoreCardShowsWhatTheStoresHave() {
        WorkflowEngine.Workflow wf = new WorkflowEngine.Workflow("wf", "one gate", List.of(
                new WorkflowEngine.Step("a", "A", "reviewer", List.of(), true, null)));
        WorkflowService service = new WorkflowService(Map.of("wf", wf), new Coordinator(),
                new AgentRunner(new Coordinator(), ctx -> "ok"));
        var rows = new java.util.ArrayList<TraceArtifact>(TraceLayers.topology(service));

        String html = fi.otsonip.agentic.app.web.PageViews.traceStoreLayers(rows);

        assertTrue(html.contains("wf — 1 step(s)"), "the topology row reaches the page");
        assertTrue(html.contains("topology"), "with its layer named");
        assertTrue(fi.otsonip.agentic.app.web.PageViews.traceStoreLayers(List.of()) == null,
                "and no rows means no card, not an empty promise");
    }
}
