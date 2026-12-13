package fi.otsonip.agentic.app.render;

import com.fasterxml.jackson.databind.ObjectMapper;
import fi.otsonip.agentic.core.graph.ProcessGraph;
import fi.otsonip.agentic.core.protocol.UiProtocol.Surface;
import fi.otsonip.agentic.core.sim.SimulationEngine;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * V-01 T1: turning the view to 3D changes the projection, never the numbers.
 *
 * <p>The test has to prove both halves, or it proves nothing: the metrics must come out identical,
 * <em>and</em> the graph area must actually change shape. A view mode that quietly renders the same
 * 2D canvas twice would satisfy the first half on its own.
 */
class ProjectionNumbersTest {

    private static final Pattern VALUE = Pattern.compile("class=\"metric-value\"[^>]*>(.*?)<");

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private SimulationEngine.Result result;

    private String render(Surface surface, Map<String, ProcessGraph> graphs, String mode) {
        return new UiRenderer().render(surface,
                new UiRenderer.Context(SurfaceFactory.bindings(result), graphs, surface.surfaceId(), mode));
    }

    private static ProcessGraph graph() throws Exception {
        try (InputStream in = ProjectionNumbersTest.class.getResourceAsStream("/demo/huoltajuus.json")) {
            return MAPPER.readValue(in, ProcessGraph.class);
        }
    }

    private static List<String> values(String html) {
        List<String> out = new ArrayList<>();
        Matcher m = VALUE.matcher(html);
        while (m.find()) {
            out.add(m.group(1).trim());
        }
        return out;
    }

    @Test
    void theNumbersAreIdenticalIn2dAnd3d() throws Exception {
        ProcessGraph graph = graph();
        result = new SimulationEngine().run(graph, 42L);
        Surface surface = SurfaceFactory.scenario(graph, result);
        Map<String, ProcessGraph> graphs = Map.of(graph.id(), graph);

        String two = render(surface, graphs, "2d");
        String three = render(surface, graphs, "3d");

        List<String> before = values(two);
        List<String> after = values(three);
        assertFalse(before.isEmpty(), "the KPI rail renders values at all");
        assertEquals(before, after, "the projection may not change a single figure");
    }

    @Test
    void theGraphAreaActuallyChangesProjection() throws Exception {
        ProcessGraph graph = graph();
        result = new SimulationEngine().run(graph, 42L);
        Surface surface = SurfaceFactory.scenario(graph, result);
        Map<String, ProcessGraph> graphs = Map.of(graph.id(), graph);

        String two = render(surface, graphs, "2d");
        String three = render(surface, graphs, "3d");

        assertTrue(two.contains("graph-canvas"), "2d draws the flat canvas");
        assertTrue(three.contains("scene-canvas"), "3d draws the scene");
        assertFalse(three.contains("graph-canvas"), "and not both at once");
    }
}
