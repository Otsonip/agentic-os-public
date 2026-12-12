package fi.otsonip.agentic.core.graph;

import fi.otsonip.agentic.core.graph.ProcessGraph.GraphNode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Deterministic layered layout for a process graph: no client-side physics, no randomness.
 *
 * <p>Layer of a node = longest path from any root (so arrows always point right and parallel
 * work stacks vertically). Identical input always produces identical coordinates, which keeps
 * screenshots, tests and the repo history stable.
 */
public final class GraphLayout {

    public static final double NODE_W = 208;
    public static final double NODE_H = 58;
    public static final double GAP_X = 44;
    public static final double GAP_Y = 18;
    public static final double PAD = 28;

    public record Placed(
            String id, String label, String type, int layer, int row,
            double x, double y, double w, double h, double criticality) {
    }

    public record Edge(String from, String to, double x1, double y1, double x2, double y2) {
    }

    public record Layout(List<Placed> nodes, List<Edge> edges, double width, double height) {
    }

    private GraphLayout() {
    }

    public static Layout of(ProcessGraph graph) {
        return of(graph, Map.of());
    }

    public static Layout of(ProcessGraph graph, Map<String, Double> criticality) {
        List<GraphNode> order = GraphValidator.topologicalOrder(graph);
        Map<String, Integer> layer = new LinkedHashMap<>();
        for (GraphNode n : order) {
            layer.putIfAbsent(n.id(), 0);
        }
        for (GraphNode n : order) {
            int next = layer.get(n.id()) + 1;
            for (String c : n.children()) {
                if (layer.merge(c, next, Math::max) < next) {
                    layer.put(c, next);
                }
            }
        }

        Map<Integer, Integer> rowsUsed = new LinkedHashMap<>();
        List<Placed> placed = new ArrayList<>();
        for (GraphNode n : order) {
            int l = layer.get(n.id());
            int row = rowsUsed.merge(l, 1, Integer::sum) - 1;
            double x = PAD + l * (NODE_W + GAP_X);
            double y = PAD + row * (NODE_H + GAP_Y);
            placed.add(new Placed(n.id(), n.label() == null ? n.id() : n.label(), n.type(), l, row,
                    x, y, NODE_W, NODE_H, criticality.getOrDefault(n.id(), 0.0)));
        }

        Map<String, Placed> byId = new LinkedHashMap<>();
        for (Placed p : placed) {
            byId.put(p.id(), p);
        }
        List<Edge> edges = new ArrayList<>();
        for (GraphNode n : order) {
            Placed from = byId.get(n.id());
            for (String c : n.children()) {
                Placed to = byId.get(c);
                if (to == null) {
                    continue;
                }
                edges.add(new Edge(n.id(), c,
                        from.x() + from.w(), from.y() + from.h() / 2,
                        to.x(), to.y() + to.h() / 2));
            }
        }

        double width = 0;
        double height = 0;
        for (Placed p : placed) {
            width = Math.max(width, p.x() + p.w() + PAD);
            height = Math.max(height, p.y() + p.h() + PAD);
        }
        return new Layout(List.copyOf(placed), List.copyOf(edges), width, height);
    }
}
