package fi.otsonip.agentic.core.scene;

import fi.otsonip.agentic.core.graph.GraphLayout;
import fi.otsonip.agentic.core.graph.ProcessGraph;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Builds the 3D twin of a process graph.
 *
 * <p>Same layout engine as the 2D canvas (layers left to right), but the row axis is the depth
 * axis, so the process reads as a corridor instead of a ladder. Height carries one extra
 * dimension of meaning — the node's criticality — which is information a flat diagram cannot
 * show without adding noise.
 */
public final class SceneFromGraph {

    private static final double LAYER_X = 300;
    private static final double ROW_Z = 240;
    private static final double NODE_W = 200;
    private static final double NODE_H = 34;
    private static final double NODE_D = 130;

    private SceneFromGraph() {
    }

    public static Scene.Model of(ProcessGraph graph, Map<String, Double> criticality, Map<String, Double> p50) {
        GraphLayout.Layout layout = GraphLayout.of(graph, criticality);
        List<Scene.SceneNode> nodes = new ArrayList<>();

        // Floor: one plane plus a grid, so depth is unambiguous without a shadow map.
        double width = 0;
        double depth = 0;
        for (GraphLayout.Placed p : layout.nodes()) {
            width = Math.max(width, p.layer() * LAYER_X + NODE_W);
            depth = Math.max(depth, p.row() * ROW_Z + NODE_D);
        }
        width += 160;
        depth += 160;
        nodes.add(new Scene.SceneNode("floor", new Scene.Geometry.Plane(width, depth),
                new Vec3(width / 2 - 80, 0, depth / 2 - 80), Vec3.ZERO, new Vec3(1, 1, 1),
                new Scene.Material("#0d1226", 1.0, false), null, null, 0));

        for (double gx = 0; gx <= width; gx += 120) {
            nodes.add(new Scene.SceneNode("grid-x-" + (int) gx,
                    new Scene.Geometry.Polyline(List.of(new Vec3(gx, 0.6, -80), new Vec3(gx, 0.6, depth - 80))),
                    Vec3.ZERO, Vec3.ZERO, new Vec3(1, 1, 1),
                    new Scene.Material("#1b2340", 1.0, false), null, null, 0));
        }
        for (double gz = 0; gz <= depth; gz += 120) {
            nodes.add(new Scene.SceneNode("grid-z-" + (int) gz,
                    new Scene.Geometry.Polyline(List.of(new Vec3(-80, 0.6, gz), new Vec3(width - 80, 0.6, gz))),
                    Vec3.ZERO, Vec3.ZERO, new Vec3(1, 1, 1),
                    new Scene.Material("#1b2340", 1.0, false), null, null, 0));
        }

        Map<String, GraphLayout.Placed> placed = new java.util.LinkedHashMap<>();
        for (GraphLayout.Placed p : layout.nodes()) {
            placed.put(p.id(), p);
        }

        // Edges first so they sit under the boxes in the painter order (depth decides anyway).
        for (ProcessGraph.GraphNode n : graph.nodes()) {
            GraphLayout.Placed from = placed.get(n.id());
            if (from == null) {
                continue;
            }
            Vec3 a = new Vec3(from.layer() * LAYER_X + NODE_W / 2, NODE_H / 2 + 2, from.row() * ROW_Z);
            for (String child : n.children()) {
                GraphLayout.Placed to = placed.get(child);
                if (to == null) {
                    continue;
                }
                Vec3 b = new Vec3(to.layer() * LAYER_X - NODE_W / 2, NODE_H / 2 + 2, to.row() * ROW_Z);
                List<Vec3> pts = elbow(a, b);
                nodes.add(new Scene.SceneNode("edge-" + n.id() + "-" + child,
                        new Scene.Geometry.Polyline(pts), Vec3.ZERO, Vec3.ZERO, new Vec3(1, 1, 1),
                        new Scene.Material("#3c4670", 1.0, false), null, null, 0));
            }
        }

        for (ProcessGraph.GraphNode n : graph.nodes()) {
            GraphLayout.Placed p = placed.get(n.id());
            if (p == null) {
                continue;
            }
            double c = criticality.getOrDefault(n.id(), 0.0);
            double height = NODE_H + 70 * c;
            String color = c >= 0.6 ? "#ff6f91" : c >= 0.25 ? "#f5b955" : "#5965a8";
            Double median = p50.get(n.id());
            String label = (n.label() == null ? n.id() : n.label())
                    + (median == null ? "" : "  ·  " + Math.round(median) + " " + n.unit());
            nodes.add(new Scene.SceneNode(n.id(), new Scene.Geometry.Box(NODE_W, height, NODE_D),
                    new Vec3(p.layer() * LAYER_X, height / 2 + 2, p.row() * ROW_Z),
                    Vec3.ZERO, new Vec3(1, 1, 1),
                    new Scene.Material(color, 1.0, c >= 0.6), label, null, c));
        }

        return new Scene.Model(graph.id() + "-3d",
                graph.title() == null ? graph.id() : graph.title(),
                nodes, new Scene.Camera(38, 30, 1.0), List.of(new Vec3(0, 1, 0)), graph.unit());
    }

    /** Right-angled connector: out of the source, across, into the target. */
    private static List<Vec3> elbow(Vec3 a, Vec3 b) {
        double midX = (a.x() + b.x()) / 2;
        return List.of(a, new Vec3(midX, a.y(), a.z()), new Vec3(midX, b.y(), b.z()), b);
    }
}
