package fi.otsonip.agentic.app.render;

import com.fasterxml.jackson.databind.ObjectMapper;
import fi.otsonip.agentic.core.graph.ProcessGraph;
import fi.otsonip.agentic.core.protocol.UiProtocol.Component;
import fi.otsonip.agentic.core.protocol.UiProtocol.Surface;
import fi.otsonip.agentic.core.sim.SimulationEngine;
import org.junit.jupiter.api.Test;

import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * UC-04 T5, the half that had no test: the 3D scenario's numbers and its highlighted path are
 * <em>bindings</em>, not values the model wrote. A surface that hard-codes "n2" looks identical on
 * screen and lies the moment the simulation changes, which is why this is asserted on the props and
 * again on the rendered HTML: an unresolved binding renders as {@code ?key}, not as nothing.
 */
class CriticalPathBindingTest {

    private static Surface scenario() throws Exception {
        ProcessGraph graph;
        try (InputStream in = CriticalPathBindingTest.class.getResourceAsStream("/demo/huoltajuus.json")) {
            graph = new ObjectMapper().readValue(in, ProcessGraph.class);
        }
        SimulationEngine.Result result = new SimulationEngine().run(graph, 42L);
        return SurfaceFactory.scenario(graph, result);
    }

    @Test
    void theHighlightedPathIsABindingNotALiteralList() throws Exception {
        Surface surface = scenario();

        Component path = surface.components().get("cpinner");
        assertEquals("CriticalPath", path.type(), "the path is drawn by its own component");
        assertEquals("$criticalPath", path.props().get("path"),
                "a literal id list would be a fact the model wrote, not the simulation's: " + path.props());
        assertEquals("$criticalPathDuration", path.props().get("duration"), path.props().toString());
    }

    @Test
    void everyMetricInTheScenarioIsBound() throws Exception {
        Surface surface = scenario();
        int metrics = 0;
        for (Component c : surface.components().values()) {
            if (!"MetricCard".equals(c.type())) {
                continue;
            }
            metrics++;
            String value = String.valueOf(c.props().get("value"));
            assertTrue(value.startsWith("$"), c.id() + " carries a literal value instead of a binding: " + value);
        }
        assertTrue(metrics >= 3, "the scenario has a KPI rail; found " + metrics);
    }

    @Test
    void aBoundPathRendersResolvedRatherThanAsAPlaceholder() throws Exception {
        ProcessGraph graph;
        try (InputStream in = getClass().getResourceAsStream("/demo/huoltajuus.json")) {
            graph = new ObjectMapper().readValue(in, ProcessGraph.class);
        }
        SimulationEngine.Result result = new SimulationEngine().run(graph, 42L);
        Surface surface = SurfaceFactory.scenario(graph, result);

        String html = new UiRenderer().render(surface,
                UiRenderer.Context.of(SurfaceFactory.bindings(result)));

        assertFalse(html.contains("?criticalPath"),
                "an unresolved binding renders as ?key, and that is what the user would see");
        String first = result.criticalPath().get(0);
        assertTrue(html.contains(first), "the rendered path names the simulation's nodes, e.g. " + first);
    }
}
