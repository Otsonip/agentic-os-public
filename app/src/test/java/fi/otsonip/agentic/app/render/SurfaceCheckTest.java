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
 * The check has to earn its keep: it fails the things a model cannot see and passes a view that is
 * merely plain. Every case here is a failure seen in a real run, not an invented one.
 */
class SurfaceCheckTest {

    private final UiRenderer renderer = new UiRenderer();

    private static Surface surface(Component... cs) {
        Map<String, Component> m = new LinkedHashMap<>();
        for (Component c : cs) {
            m.put(c.id(), c);
        }
        return new Surface("1.0", "s1", cs[0].id(), m);
    }

    private SurfaceCheck.Report check(Surface s) {
        String html = renderer.render(s, UiRenderer.Context.of(Bindings.empty()));
        return SurfaceCheck.check(s, html, Bindings.empty());
    }

    @Test
    void aPlainGoodViewPasses() {
        Surface s = surface(
                new Component("root", "Stack", Map.of(), List.of("t", "m")),
                new Component("t", "Text", Map.of("value", "The delivery takes 6.4 days"), List.of()),
                new Component("m", "MetricCard", Map.of("label", "P50", "value", "6,4"), List.of()));

        var r = check(s);
        assertTrue(r.passed(), r.summary());
    }

    @Test
    void anEmptyTextIsAFinding() {
        Surface s = surface(new Component("t", "Text", Map.of("value", " "), List.of()));
        var r = check(s);
        assertFalse(r.passed());
        assertTrue(r.summary().contains("empty-text"), r.summary());
    }

    @Test
    void aPlaceholderIsAFinding() {
        // "No graph." is what the renderer prints when the model asked for a graph it never loaded.
        Surface s = surface(
                new Component("root", "Stack", Map.of(), List.of("g")),
                new Component("g", "GraphCanvas", Map.of(), List.of()));
        var r = check(s);
        assertFalse(r.passed());
        assertTrue(r.summary().contains("placeholder"), r.summary());
    }

    @Test
    void anUnresolvedBindingIsAFinding() {
        Surface s = surface(new Component("t", "Text", Map.of("value", "$metrics.p50"), List.of()));
        var r = check(s);
        assertFalse(r.passed());
        assertTrue(r.summary().contains("binding"), r.summary());
    }

    @Test
    void aDeadButtonIsAFinding() {
        Surface s = surface(new Component("b", "Button", Map.of("label", "Aja"), List.of()));
        var r = check(s);
        assertFalse(r.passed());
        assertTrue(r.summary().contains("dead-button"), r.summary());
    }

    @Test
    void aChartWithoutSeriesIsAFinding() {
        Surface s = surface(new Component("c", "ChartLine", Map.of("series", List.of()), List.of()));
        var r = check(s);
        assertFalse(r.passed());
        assertTrue(r.summary().contains("no-series"), r.summary());
    }

    @Test
    void anEmptyChartBoxIsAFinding() {
        // The chart asked for data it never got; the renderer draws the frame and nothing inside.
        Surface s = surface(new Component("c", "Histogram", Map.of("bins", "$nope"), List.of()));
        var r = check(s);
        assertFalse(r.passed());
        assertTrue(r.summary().contains("empty-chart"), r.summary());
    }

    @Test
    void findingsCarryTheComponentIdAndSurviveJson() {
        Surface s = surface(new Component("m", "MetricCard", Map.of("label", "P50", "value", ""), List.of()));
        var r = check(s);
        var list = r.asList();
        assertFalse(list.isEmpty());
        assertTrue(list.get(0).containsKey("code"));
        assertTrue(String.valueOf(list.get(0).get("componentId")).contains("m"));
    }
}
