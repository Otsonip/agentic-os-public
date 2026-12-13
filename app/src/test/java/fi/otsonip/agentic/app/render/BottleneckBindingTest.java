package fi.otsonip.agentic.app.render;

import com.fasterxml.jackson.databind.ObjectMapper;
import fi.otsonip.agentic.core.graph.ProcessGraph;
import fi.otsonip.agentic.core.sim.SimulationEngine;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** `$bottlenecks` is what lets the model rank nodes without writing a single number itself. */
class BottleneckBindingTest {

    @Test
    @SuppressWarnings("unchecked")
    void bottlenecksAreRankedByCriticalityAndKeepTheGraphLabels() throws Exception {
        ProcessGraph graph;
        try (InputStream in = getClass().getResourceAsStream("/demo/huoltajuus.json")) {
            graph = new ObjectMapper().readValue(in, ProcessGraph.class);
        }
        SimulationEngine.Result result = new SimulationEngine().run(graph, 42L);

        List<Map<String, Object>> items =
                (List<Map<String, Object>>) SurfaceFactory.bindings(result).get("bottlenecks");

        assertEquals(graph.nodes().size(), items.size(), "every node appears once (below the cap)");
        assertTrue(items.size() <= 8, "the list is capped for RankList");

        int previous = Integer.MAX_VALUE;
        for (Map<String, Object> item : items) {
            int meter = (Integer) item.get("meter");
            assertTrue(meter >= 0 && meter <= 100, "meter stays inside the schema");
            assertTrue(meter <= previous, "ranked descending by criticality");
            previous = meter;
            assertTrue(String.valueOf(item.get("value")).endsWith(" %"), "value reads as a percentage");
            assertTrue(item.get("label") instanceof String s && !s.isBlank(), "label comes from the graph");
            assertTrue(String.valueOf(item.get("hint")).contains("kriittisyys"), "hint explains the meter");
        }
        assertEquals("danger", items.get(0).get("tone"), "the top bottleneck is flagged");
    }
}
