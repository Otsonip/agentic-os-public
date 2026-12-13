package fi.otsonip.agentic.app.render;

import com.fasterxml.jackson.databind.ObjectMapper;
import fi.otsonip.agentic.core.graph.ProcessGraph;
import fi.otsonip.agentic.core.protocol.UiProtocol.Surface;
import fi.otsonip.agentic.core.sim.SimulationEngine;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * C-02 T1, the deterministic half of the truth boundary: every figure on the screen comes from a
 * binding, not from the surface the model wrote.
 *
 * <p>Proved by substitution rather than by inspection. The same scenario is rendered twice with
 * the same surface: once with the simulation's bindings and once with sentinel strings under the
 * same keys. If a number survives the substitution, it was written into the surface and is exactly
 * the lie this case exists to catch.
 */
class RenderedNumbersComeFromBindingsTest {

    private static final Pattern VALUE = Pattern.compile("class=\"metric-value\"[^>]*>(.*?)<");
    private static final Pattern DECIMALS = Pattern.compile("\\d+\\.(\\d+)");
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final List<String> KEYS =
            List.of("metrics.p10", "metrics.p50", "metrics.p90", "metrics.latencyMs");

    private SimulationEngine.Result result;

    private Surface surface() throws Exception {
        ProcessGraph graph;
        try (InputStream in = getClass().getResourceAsStream("/demo/huoltajuus.json")) {
            graph = MAPPER.readValue(in, ProcessGraph.class);
        }
        result = new SimulationEngine().run(graph, 42L);
        return SurfaceFactory.scenario(graph, result);
    }

    private static String render(Surface surface, Bindings bindings) {
        return new UiRenderer().render(surface, UiRenderer.Context.of(bindings));
    }

    private static List<String> values(String html) {
        List<String> out = new ArrayList<>();
        Matcher m = VALUE.matcher(html);
        while (m.find()) {
            out.add(m.group(1).strip());
        }
        return out;
    }

    private static BigDecimal atShownPrecision(Object raw, String shown) {
        Matcher m = DECIMALS.matcher(shown);
        int decimals = m.find() ? m.group(1).length() : 0;
        return BigDecimal.valueOf(Double.parseDouble(String.valueOf(raw)))
                .setScale(decimals, RoundingMode.HALF_UP);
    }

    @Test
    void theKpiNumbersDisappearWhenTheirBindingsDo() throws Exception {
        Surface surface = surface();
        List<String> real = values(render(surface, SurfaceFactory.bindings(result)));
        assertFalse(real.isEmpty(), "the KPI rail renders something to compare");

        Bindings sentinels = Bindings.builder()
                .put("metrics.p10", "SENTINEL-P10")
                .put("metrics.p50", "SENTINEL-P50")
                .put("metrics.p90", "SENTINEL-P90")
                .put("metrics.latencyMs", "SENTINEL-LAT")
                .build();
        List<String> substituted = values(render(surface, sentinels));

        assertEquals(real.size(), substituted.size(), "the same cards render, only their content moved");
        for (String value : substituted) {
            assertTrue(value.startsWith("SENTINEL-"),
                    "a number that survives its binding being replaced was written into the surface: " + value);
        }
    }

    @Test
    void everyNumberOnTheKpiRailIsTheSimulationsOwn() throws Exception {
        Surface surface = surface();
        Bindings bindings = SurfaceFactory.bindings(result);
        List<String> shown = values(render(surface, bindings));

        assertEquals(KEYS.size(), shown.size(), "one figure per card");
        for (int i = 0; i < KEYS.size(); i++) {
            Object raw = bindings.get(KEYS.get(i));
            assertTrue(raw != null, "the binding exists for " + KEYS.get(i));
            // The card rounds for the eye (7.42 -> 7.4); the figure it rounds must still be the
            // simulation's, so the comparison is made at the precision actually shown.
            assertEquals(atShownPrecision(raw, shown.get(i)), new BigDecimal(shown.get(i)),
                    "card " + i + " (" + KEYS.get(i) + ") shows a number the simulation did not produce");
        }
    }
}
