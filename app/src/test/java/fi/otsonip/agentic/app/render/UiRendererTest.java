package fi.otsonip.agentic.app.render;

import fi.otsonip.agentic.core.protocol.UiProtocol.Component;
import fi.otsonip.agentic.core.protocol.UiProtocol.Surface;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The renderer is the only place where a generated surface becomes HTML. These tests pin the
 * seven new components to the shape the design mockup (`brand/mockups/genui-analysis.html`)
 * promises: claim first, then a rail, then evidence — and no path from a prop to raw markup.
 */
class UiRendererTest {

    private final UiRenderer renderer = new UiRenderer();

    private static Map<String, Component> map(Component... cs) {
        Map<String, Component> m = new LinkedHashMap<>();
        for (Component c : cs) {
            m.put(c.id(), c);
        }
        return m;
    }

    private String render(Surface s) {
        return renderer.render(s, UiRenderer.Context.of(Bindings.empty()));
    }

    @Test
    void aBoundHistogramIsDrawnInsteadOfAnEmptyBox() {
        Surface s = new Surface("1.0", "s", "h", map(new Component("h", "Histogram",
                Map.of("bins", "$histogramBins", "counts", "$histogramCounts", "unit", "d"), List.of())));
        Bindings b = Bindings.builder()
                .put("histogramBins", List.of(1.0, 2.0, 3.0, 4.0))
                .put("histogramCounts", List.of(2, 5, 3, 1))
                .build();

        String html = renderer.render(s, UiRenderer.Context.of(b));

        assertTrue(html.contains("<svg"), html);
    }

    @Test
    void aBoundSparklineIsDrawnInsteadOfNothing() {
        Surface s = new Surface("1.0", "s", "k", map(new Component("k", "Sparkline",
                Map.of("values", "$points"), List.of())));
        Bindings b = Bindings.builder().put("points", List.of(1.0, 3.0, 2.0, 5.0)).build();

        String html = renderer.render(s, UiRenderer.Context.of(b));

        assertTrue(html.contains("<svg"), html);
    }

    @Test
    void heroRendersTheClaimAndEmphasisesOneLiteralSubstring() {
        Surface s = new Surface("1.0", "s1", "h", map(
                new Component("h", "Hero", Map.of(
                        "eyebrow", "Simulation · 20,000 runs",
                        "title", "The delivery takes 6.4 days at the median",
                        "emphasis", "6.4 days",
                        "lead", "80 % of the cases land between 5.1 and 8.9 days.",
                        "meta", List.of(Map.of("label", "duration", "value", "41 ms"))), List.of("b")),
                new Component("b", "Badge", Map.of("value", "deterministic"), List.of())));

        String html = render(s);
        assertTrue(html.contains("class=\"hero\""), html);
        assertTrue(html.contains("<em>6.4 days</em>"), html);
        assertTrue(html.contains("hero-meta-item"), html);
        assertTrue(html.contains("41 ms"), html);
        assertTrue(html.indexOf("hero") < html.indexOf("badge"), "the claim comes before its badge");
    }

    @Test
    void heroNeverTurnsAPropIntoMarkup() {
        Surface s = new Surface("1.0", "s1", "h", map(
                new Component("h", "Hero", Map.of(
                        "title", "<script>alert(1)</script>",
                        "emphasis", "alert"), List.of())));
        String html = render(s);
        assertFalse(html.contains("<script"), html);
        assertTrue(html.contains("&lt;script&gt;"), html);
        assertTrue(html.contains("<em>alert</em>"), html);
    }

    @Test
    void kpiRailIsOneStripAndMetricsCanCarryATrend() {
        Surface s = new Surface("1.0", "s1", "rail", map(
                new Component("rail", "KpiRail", Map.of(), List.of("m1", "m2")),
                new Component("m1", "MetricCard", Map.of("label", "P50", "value", "6,4", "unit", "vrk",
                        "spark", List.of(3.0, 5.0, 4.0, 6.5, 6.0)), List.of()),
                new Component("m2", "MetricCard", Map.of("label", "P90", "value", "8,9", "unit", "vrk"), List.of())));

        String html = render(s);
        assertTrue(html.contains("class=\"kpi-rail\""), html);
        assertTrue(html.contains("class=\"metric-spark"), html);
        assertTrue(html.contains("svg-spark"), html);
        assertTrue(html.contains("P90"), html);
    }

    @Test
    void splitPlacesMainAndAsideSeparately() {
        Surface s = new Surface("1.0", "s1", "sp", map(
                new Component("sp", "Split", Map.of("ratio", "2:1"), List.of("a", "b")),
                new Component("a", "Text", Map.of("value", "main"), List.of()),
                new Component("b", "Text", Map.of("value", "aside"), List.of())));

        String html = render(s);
        assertTrue(html.contains("split r-2-1"), html);
        assertTrue(html.contains("split-main"), html);
        assertTrue(html.contains("split-aside"), html);
        assertTrue(html.indexOf("main") < html.indexOf("aside"), html);
    }

    @Test
    void rankListDrawsAMeterOnlyWhenThereIsAValue() {
        Surface s = new Surface("1.0", "s1", "r", map(
                new Component("r", "RankList", Map.of(
                        "title", "Pullonkaulat",
                        "items", List.of(
                                Map.of("label", "Picking", "hint", "over 12 / h", "value", "61 %",
                                        "meter", 61, "tone", "accent"),
                                Map.of("label", "Packing", "value", "11 %"))), List.of())));

        String html = render(s);
        assertTrue(html.contains("class=\"rank\""), html);
        assertTrue(html.contains("rk tone-accent"), html);
        assertTrue(html.contains("width:61%"), html);
        assertTrue(html.contains("01") && html.contains("02"), "rows are numbered");
        assertTrue(html.contains("over 12 / h"), html);
    }

    @Test
    void provenanceSpeaksTheLanguagesCopy() {
        Surface s = new Surface("1.0", "s1", "p", map(
                new Component("p", "Provenance", Map.of(
                        "source", "simulator", "seed", "8841", "ms", 41, "deterministic", true), List.of())));

        String html = render(s);
        assertTrue(html.contains("prov-dot"), html);
        assertTrue(html.contains("seed 8841"), html);
        assertTrue(html.contains("41 ms"), html);
        assertTrue(html.contains("deterministic"), html);
    }

    @Test
    void histogramCarriesItsQuantilesAndAxisEnds() {
        Surface s = new Surface("1.0", "s1", "h", map(
                new Component("h", "Histogram", Map.of(
                        "bins", List.of(3.0, 4, 5, 6, 7, 8, 9, 10, 11),
                        "counts", List.of(10.0, 30, 60, 90, 100, 80, 50, 20),
                        "p10", 4.5, "p50", 6.4, "p90", 8.9, "unit", "vrk"), List.of())));

        String html = render(s);
        assertTrue(html.contains("svg-hist"), html);
        assertTrue(html.contains(">P10"), html);
        assertTrue(html.contains(">P50"), html);
        assertTrue(html.contains(">P90"), html);
        assertTrue(html.contains("vrk"), "axis ends carry the unit");
        assertTrue(html.contains(">100<"), "the peak count is readable");
    }

    @Test
    void metricDeltaColoursByVerdictNotBySign() {
        Surface s = new Surface("1.0", "s1", "rail", map(
                new Component("rail", "KpiRail", Map.of(), List.of("a", "b")),
                new Component("a", "MetricCard", Map.of("label", "Throughput", "value", "72", "delta", 6.0,
                        "goodWhen", "up"), List.of()),
                new Component("b", "MetricCard", Map.of("label", "P90", "value", "8,9", "delta", 2.5), List.of())));

        String html = render(s);
        assertTrue(html.contains("delta up good"), "a rising throughput is good news");
        assertTrue(html.contains("delta up bad"), "a rising duration is not");
    }

    @Test
    void surfaceStatesCoverBuildingEmptyErrorAndStale() {
        for (String state : List.of("building", "empty", "error", "stale")) {
            Surface s = new Surface("1.0", "s1", "st", map(
                    new Component("st", "SurfaceState", Map.of("state", state), List.of())));
            String html = render(s);
            assertTrue(html.contains("state-" + state), state + ": " + html);
        }

        Surface building = new Surface("1.0", "s1", "st", map(
                new Component("st", "SurfaceState", Map.of("state", "building"), List.of())));
        assertTrue(render(building).contains("Building the view"), "a building view says so");

        Surface error = new Surface("1.0", "s1", "st", map(
                new Component("st", "SurfaceState", Map.of(
                        "state", "error", "retryAction", "surface.rebuild"), List.of())));
        String html = render(error);
        assertTrue(html.contains("hx-post=\"/api/action\""), html);
        assertTrue(html.contains("Try again"), html);
    }

    @Test
    void compareTableColoursByVerdictAndLetsRowsOverride() {
        Map<String, Object> throughput = new LinkedHashMap<>();
        throughput.put("label", "Throughput");
        throughput.put("baseline", "100");
        throughput.put("target", "120");
        throughput.put("delta", "+20 %");
        throughput.put("goodWhen", "up");

        Map<String, Object> duration = new LinkedHashMap<>();
        duration.put("label", "Kesto");
        duration.put("baseline", "8,9");
        duration.put("target", "10,4");
        duration.put("delta", "+17 %");

        Component compare = new Component("cmp", "ScenarioCompare", Map.of(
                "baselineLabel", "1 linja",
                "targetLabel", "3 linjaa",
                "goodWhen", "down",
                "rows", List.of(throughput, duration)), List.of());
        String html = render(new Surface("1.0", "s1", "cmp", map(compare)));

        assertTrue(html.contains("num good"), "rising throughput is good news: " + html);
        assertTrue(html.contains("num bad"), "rising duration is not: " + html);
        assertFalse(html.contains("num pos"), "the old sign-based class must be gone: " + html);
    }
}
