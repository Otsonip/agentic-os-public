package fi.otsonip.agentic.app.render;

import fi.otsonip.agentic.core.scene.Projector;
import fi.otsonip.agentic.core.scene.Scene;
import fi.otsonip.agentic.core.scene.SceneMesh;
import fi.otsonip.agentic.core.scene.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Projects a {@link Scene.Model} into SVG: the "3D tier" that needs no browser, no WebGL and no
 * client state, and therefore stays inside the deterministic, screenshot-testable core.
 *
 * <p>Shading is one flat term per face (Lambert against a fixed key light). That is enough to make
 * a box read as a box, and it never depends on time, GPU or driver.
 *
 * <p>Labels are drawn last, sorted by depth, so text is always legible instead of being buried
 * under a face that happens to be closer.
 */
public final class SceneRenderer {

    private static final Vec3 KEY_LIGHT = new Vec3(-0.45, 0.82, -0.36).normalize();
    private static final double AMBIENT = 0.42;

    public String render(Scene.Model model, int width, int height) {
        Projector projector = Projector.fit(model, width, height);
        Vec3 toCamera = projector.toCamera();

        List<Item> items = new ArrayList<>();

        for (Scene.SceneNode node : model.nodes()) {
            // Ground furniture is drawn as a backdrop. Sorting a large plane by its centroid
            // would let it paint over the objects standing on it.
            boolean backdrop = node.id().startsWith("floor") || node.id().startsWith("grid-");
            for (SceneMesh.Face face : SceneMesh.faces(node, projector)) {
                if (face.normal().dot(toCamera) <= 0.0) {
                    continue;   // back-facing
                }
                double depth = backdrop ? -1e9 : meanDepth(face.points(), toCamera);
                double lambert = Math.max(0, face.normal().dot(KEY_LIGHT));
                double light = AMBIENT + (1 - AMBIENT) * lambert;
                if (node.material().emissive()) {
                    light = Math.min(1.25, light + 0.18);
                }
                items.add(new Item(depth, polygon(projector, face.points(), shadow(face.color(), light), face.opacity())));
            }
            for (List<Vec3> line : SceneMesh.lines(node, projector)) {
                items.add(new Item(backdrop ? -1e9 : meanDepth(line, toCamera),
                        polyline(projector, line, node.material().color())));
            }
        }

        items.sort(Comparator.comparingDouble(Item::depth));

        StringBuilder sb = new StringBuilder(4096);
        sb.append(String.format(Locale.ROOT,
                "<svg class=\"svg-scene\" viewBox=\"0 0 %d %d\" width=\"%d\" height=\"%d\" role=\"img\">",
                width, height, width, height));
        sb.append("<defs><marker id=\"s-arrow\" viewBox=\"0 0 8 8\" refX=\"7\" refY=\"4\" ")
                .append("markerWidth=\"5\" markerHeight=\"5\" orient=\"auto-start-reverse\">")
                .append("<path d=\"M0,0 L8,4 L0,8 z\" fill=\"#3c4670\"/></marker></defs>");
        for (Item item : items) {
            sb.append(item.svg());
        }

        List<Item> labels = new ArrayList<>();
        for (Scene.SceneNode node : model.nodes()) {
            if (node.label() == null || node.label().isBlank()) {
                continue;
            }
            Vec3 top = projector.world(node, new Vec3(0, topOf(node) + 6, 0));
            Projector.Projected p = projector.project(top);
            labels.add(new Item(projector.depthOf(top), String.format(Locale.ROOT,
                    "<text class=\"scene-label\" x=\"%.1f\" y=\"%.1f\" text-anchor=\"middle\">%s</text>",
                    p.x(), p.y(), Html.esc(node.label()))));
        }
        labels.sort(Comparator.comparingDouble(Item::depth));
        for (Item label : labels) {
            sb.append(label.svg());
        }
        sb.append("</svg>");
        return sb.toString();
    }

    private static double topOf(Scene.SceneNode node) {
        return switch (node.geometry()) {
            case Scene.Geometry.Box b -> b.h() / 2;
            case Scene.Geometry.Cylinder c -> c.h() / 2;
            case Scene.Geometry.Sphere s -> s.r();
            default -> 0;
        };
    }

    private static double meanDepth(List<Vec3> points, Vec3 toCamera) {
        double sum = 0;
        for (Vec3 p : points) {
            sum += p.dot(toCamera);
        }
        return points.isEmpty() ? 0 : sum / points.size();
    }

    private static String polygon(Projector projector, List<Vec3> points, String color, double opacity) {
        StringBuilder pts = new StringBuilder();
        for (Vec3 v : points) {
            Projector.Projected p = projector.project(v);
            pts.append(String.format(Locale.ROOT, "%.1f,%.1f ", p.x(), p.y()));
        }
        return String.format(Locale.ROOT,
                "<polygon points=\"%s\" fill=\"%s\" fill-opacity=\"%.2f\" stroke=\"%s\" stroke-width=\"0.7\" stroke-opacity=\"0.35\"/>",
                pts.toString().trim(), color, opacity, color);
    }

    private static String polyline(Projector projector, List<Vec3> points, String color) {
        StringBuilder pts = new StringBuilder();
        for (Vec3 v : points) {
            Projector.Projected p = projector.project(v);
            pts.append(String.format(Locale.ROOT, "%.1f,%.1f ", p.x(), p.y()));
        }
        return "<polyline points=\"" + pts.toString().trim() + "\" fill=\"none\" stroke=\"" + color
                + "\" stroke-width=\"1.4\" stroke-opacity=\"0.9\" marker-end=\"url(#s-arrow)\"/>";
    }

    /** Multiplies a hex colour by a light factor, clamped so shadows never turn black. */
    static String shadow(String hex, double light) {
        if (hex == null || !hex.startsWith("#") || hex.length() != 7) {
            return hex;
        }
        try {
            int r = Integer.parseInt(hex.substring(1, 3), 16);
            int g = Integer.parseInt(hex.substring(3, 5), 16);
            int b = Integer.parseInt(hex.substring(5, 7), 16);
            double k = Math.max(0.18, Math.min(1.35, light));
            return String.format(Locale.ROOT, "#%02x%02x%02x",
                    Math.min(255, (int) (r * k)),
                    Math.min(255, (int) (g * k)),
                    Math.min(255, (int) (b * k)));
        } catch (NumberFormatException e) {
            return hex;
        }
    }

    private record Item(double depth, String svg) {
    }
}
