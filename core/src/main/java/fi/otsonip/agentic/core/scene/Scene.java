package fi.otsonip.agentic.core.scene;

import java.util.List;

/**
 * A domain-agnostic scene graph: the 3D twin of a {@link fi.otsonip.agentic.core.protocol.UiProtocol.Surface}.
 *
 * <p>A surface says <em>what the user sees and can change</em>; a scene says <em>where things are in
 * space</em>. Both are pure data, both are validated, and neither contains a single line of
 * rendering code — which is what makes one model projectable to SVG and, later, to a WebGL viewer.
 *
 * <p>Units are abstract ("1 unit ≈ 1 node width"). Nothing here is domain specific: a factory cell,
 * a court milestone and an org unit are all {@code Box} primitives with a colour.
 */
public final class Scene {

    private Scene() {
    }

    public record Model(String id, String title, List<SceneNode> nodes, Camera camera, List<Vec3> up, String unit) {

        public Model {
            nodes = nodes == null ? List.of() : List.copyOf(nodes);
            camera = camera == null ? Camera.isometric() : camera;
            up = up == null || up.isEmpty() ? List.of(new Vec3(0, 1, 0)) : List.copyOf(up);
            unit = unit == null ? "" : unit;
        }
    }

    /**
     * One primitive and its placement.
     *
     * @param parentId optional grouping; a child's transform is relative to the parent's origin
     */
    public record SceneNode(
            String id,
            Geometry geometry,
            Vec3 position,
            Vec3 rotation,
            Vec3 scale,
            Material material,
            String label,
            String parentId,
            double weight) {

        public SceneNode {
            geometry = geometry == null ? new Geometry.Box(1, 1, 1) : geometry;
            position = position == null ? Vec3.ZERO : position;
            rotation = rotation == null ? Vec3.ZERO : rotation;
            scale = scale == null ? new Vec3(1, 1, 1) : scale;
            material = material == null ? Material.neutral() : material;
        }

        public static SceneNode box(String id, double w, double h, double d, Vec3 at, String color) {
            return new SceneNode(id, new Geometry.Box(w, h, d), at, Vec3.ZERO, new Vec3(1, 1, 1),
                    new Material(color, 1.0, false), id, null, 0.0);
        }

        public SceneNode withLabel(String text) {
            return new SceneNode(id, geometry, position, rotation, scale, material, text, parentId, weight);
        }

        public SceneNode withWeight(double w) {
            return new SceneNode(id, geometry, position, rotation, scale, material, label, parentId, w);
        }
    }

    /** Primitive shapes. Kept small on purpose: enough for process maps, dashboards and props. */
    public sealed interface Geometry {
        record Box(double w, double h, double d) implements Geometry {
        }

        record Sphere(double r) implements Geometry {
        }

        record Cylinder(double r, double h) implements Geometry {
        }

        /** Horizontal plane; used for floors, plates and labels. */
        record Plane(double w, double d) implements Geometry {
        }

        /** A path of line segments; every edge in a process graph is one of these. */
        record Polyline(List<Vec3> points) implements Geometry {
            public Polyline {
                points = points == null ? List.of() : List.copyOf(points);
            }
        }

        /** External mesh (GLTF/GLB) emitted by the mesh generator. Rendered by the WebGL tier. */
        record Mesh(String src, double scale) implements Geometry {
        }
    }

    public record Material(String color, double opacity, boolean emissive) {
        public static Material neutral() {
            return new Material("#7b86d6", 1.0, false);
        }
    }

    /**
     * Simple orbit camera. Angles in degrees so scene JSON stays human-editable.
     *
     * @param yaw    rotation around the vertical axis
     * @param pitch  elevation above the horizon
     * @param zoom   1.0 = fit; larger zooms in
     */
    public record Camera(double yaw, double pitch, double zoom) {
        public static Camera isometric() {
            return new Camera(35, 28, 1.0);
        }

        public Camera {
            pitch = Math.max(-89, Math.min(89, pitch));
            zoom = zoom <= 0 ? 1.0 : zoom;
        }
    }
}
