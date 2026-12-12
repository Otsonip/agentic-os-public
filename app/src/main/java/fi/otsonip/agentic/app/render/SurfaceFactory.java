package fi.otsonip.agentic.app.render;

import fi.otsonip.agentic.core.graph.ProcessGraph;
import fi.otsonip.agentic.core.graph.ProcessGraph.GraphNode;
import fi.otsonip.agentic.core.protocol.UiProtocol.Component;
import fi.otsonip.agentic.core.protocol.UiProtocol.Surface;
import fi.otsonip.agentic.core.sim.SimulationEngine;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Built-in surface templates.
 *
 * <p>These are exactly the surfaces a capable model is expected to emit through
 * {@code ui.render} — the templates exist so the harness is demoable and testable without a live
 * model, and so a model that fails to produce a valid surface has a sane fallback.
 */
public final class SurfaceFactory {

    private SurfaceFactory() {
    }

    /** Metric + graph + controls + distribution for one scenario. */
    public static Surface scenario(ProcessGraph graph, SimulationEngine.Result result) {
        Map<String, Component> c = new LinkedHashMap<>();

        c.put("root", new Component("root", "Stack", Map.of("gap", "md"), List.of("kpi", "graph", "lower", "controls")));

        c.put("kpi", new Component("kpi", "Row", Map.of("gap", "md"), List.of("m1", "m2", "m3", "m4")));
        c.put("m1", new Component("m1", "MetricCard", Map.of(
                "label", "P10 (optimistinen)", "value", "$metrics.p10", "unit", graph.unit()), List.of()));
        c.put("m2", new Component("m2", "MetricCard", Map.of(
                "label", "P50 (mediaani)", "value", "$metrics.p50", "unit", graph.unit(), "tone", "accent"), List.of()));
        c.put("m3", new Component("m3", "MetricCard", Map.of(
                "label", "P90 (riski)", "value", "$metrics.p90", "unit", graph.unit(), "tone", "warning"), List.of()));
        c.put("m4", new Component("m4", "MetricCard", Map.of(
                "label", "Ajoaika", "value", "$metrics.latencyMs", "unit", "ms", "tone", "neutral"), List.of()));

        c.put("graph", new Component("graph", "Card", Map.of(
                "title", graph.title() == null ? graph.id() : graph.title(),
                "subtitle", "Nodes = the steps of the process. Colour = criticality."), List.of("canvas")));
        c.put("canvas", new Component("canvas", "GraphCanvas", Map.of("graphId", graph.id()), List.of()));

        c.put("lower", new Component("lower", "Grid", Map.of("columns", 2, "gap", "md"), List.of("cp", "hist")));
        c.put("cp", new Component("cp", "Card", Map.of("title", "Kriittinen polku"), List.of("cpinner")));
        c.put("cpinner", new Component("cpinner", "CriticalPath", Map.of(
                "path", "$criticalPath", "duration", "$criticalPathDuration"), List.of()));
        c.put("hist", new Component("hist", "Card", Map.of("title", "Kesto­jakauma (Monte Carlo)"), List.of("histinner")));
        c.put("histinner", new Component("histinner", "Histogram", Map.of(
                "bins", "$histogramBins", "counts", "$histogramCounts", "unit", graph.unit()), List.of()));

        List<String> sliders = new ArrayList<>();
        int i = 0;
        for (GraphNode n : graph.nodes()) {
            for (String param : n.parameters().keySet()) {
                if (!n.sensitivity().containsKey(param)) {
                    continue;
                }
                String id = "s" + (i++);
                double base = n.parameters().getOrDefault(param, 1.0);
                c.put(id, new Component(id, "Slider", Map.of(
                        "name", param,
                        "nodeId", n.id(),
                        "label", (n.label() == null ? n.id() : n.label()) + " · " + param,
                        "min", 0.0,
                        "max", Math.max(2.0, Math.round(base * 3)),
                        "step", 1.0,
                        "value", base), List.of()));
                sliders.add(id);
            }
        }
        c.put("controls", new Component("controls", "Card", Map.of(
                "title", "Parametrit",
                "subtitle", "Move it — the simulation runs again with every change."),
                sliders.isEmpty() ? List.of("nosliders") : sliders));
        c.put("nosliders", new Component("nosliders", "Text", Map.of(
                "value", "This process has no adjustable parameters.",
                "tone", "muted", "variant", "caption"), List.of()));

        return new Surface("1.0", "scenario-" + graph.id(), "root", c);
    }

    /**
     * A structure map, and nothing else: the nodes and their connections.
     *
     * <p>This exists because the system describing itself was being shown with the scenario template
     * — percentile cards, a Monte-Carlo histogram and team sliders, all of which belong to a
     * simulation. A map of the architecture is not a scenario, and dressing it as one makes the
     * product look like it is reusing the custody demo with new labels.
     */
    public static Surface map(ProcessGraph graph) {
        Map<String, Component> c = new LinkedHashMap<>();
        c.put("root", new Component("root", "Stack", Map.of("gap", "md"), List.of("graph")));
        c.put("graph", new Component("graph", "Card", Map.of(
                "title", graph.title() == null ? graph.id() : graph.title(),
                "subtitle", "A structure map: the nodes and their connections. No simulation, no numbers."),
                List.of("canvas")));
        c.put("canvas", new Component("canvas", "GraphCanvas", Map.of("graphId", graph.id()), List.of()));
        return new Surface("1.0", "map-" + graph.id(), "root", c);
    }

    /** Bindings the {@link #scenario} template reads. */
    public static Bindings bindings(SimulationEngine.Result r) {
        Map<String, Object> criticality = new LinkedHashMap<>();
        Map<String, Object> medians = new LinkedHashMap<>();
        List<Map<String, Object>> nodeRows = new ArrayList<>();
        for (SimulationEngine.NodeStat n : r.nodes()) {
            criticality.put(n.id(), n.criticality());
            medians.put(n.id(), round(n.p50()));
            nodeRows.add(Map.of(
                    "id", n.id(),
                    "label", n.label(),
                    "p50", round(n.p50()),
                    "p90", round(n.p90()),
                    "criticality", round(n.criticality() * 100)));
        }
        // Ranked bottlenecks for RankList: numbers come from the simulator, labels from the graph.
        // Sorted by criticality so two runs read the same; ties break on id.
        List<Map<String, Object>> bottlenecks = r.nodes().stream()
                .sorted(Comparator.comparingDouble(SimulationEngine.NodeStat::criticality).reversed()
                        .thenComparing(SimulationEngine.NodeStat::id))
                .limit(8)
                .map(n -> {
                    int meter = (int) Math.round(Math.max(0.0, Math.min(1.0, n.criticality())) * 100);
                    String tone = n.criticality() >= 0.75 ? "danger" : n.criticality() >= 0.5 ? "warning" : "neutral";
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("label", n.label() == null || n.label().isBlank() ? n.id() : n.label());
                    item.put("hint", "kriittisyys " + fi(n.criticality()) + " · P50 " + fi(round(n.p50())) + " " + r.unit());
                    item.put("value", meter + " %");
                    item.put("meter", meter);
                    item.put("tone", tone);
                    return item;
                })
                .toList();

        return Bindings.builder()
                .put("metrics.p10", round(r.project().p10()))
                .put("metrics.p50", round(r.project().p50()))
                .put("metrics.p90", round(r.project().p90()))
                .put("metrics.mean", round(r.project().mean()))
                .put("metrics.latencyMs", round(r.latencyMicros() / 1000.0))
                .put("metrics.cost", round(r.expectedCost()))
                .put("metrics.iterations", r.iterations())
                .put("metrics.failProb", r.failProbability() == null ? "—" : round(r.failProbability() * 100) + " %")
                .put("criticalPath", r.criticalPath())
                .put("criticalPathDuration", round(r.project().p50()) + " " + r.unit())
                .put("histogramBins", toList(r.histogramBins()))
                .put("histogramCounts", toIntList(r.histogramCounts()))
                .put("nodes", nodeRows)
                .put("criticality", criticality)
                .put("p50", medians)
                .put("bottlenecks", bottlenecks)
                .put("unit", r.unit())
                .build();
    }

    private static List<Double> toList(double[] a) {
        List<Double> out = new ArrayList<>(a.length);
        for (double v : a) {
            out.add(round(v));
        }
        return out;
    }

    private static List<Integer> toIntList(int[] a) {
        List<Integer> out = new ArrayList<>(a.length);
        for (int v : a) {
            out.add(v);
        }
        return out;
    }

    /** Finnish decimal comma for anything that reaches a hint on screen. */
    private static String fi(double v) {
        return String.valueOf(round(v)).replace('.', ',');
    }

    public static double round(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
