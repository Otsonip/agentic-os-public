package fi.otsonip.agentic.core.scene;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.List;

/**
 * The wire format of a scene: a stable, self-describing JSON document.
 *
 * <p>Written by hand rather than by reflective binding on purpose. A {@link Scene.Model} is a
 * published contract between the server projector and a future client viewer, so its field names
 * must not change because a Java record got renamed or a type hint changed. Unknown geometry types
 * are refused: guessing would render a shape the server never validated.
 */
public final class SceneJson {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private SceneJson() {
    }

    public static String write(Scene.Model model) {
        ObjectNode root = MAPPER.createObjectNode();
        root.put("id", model.id());
        root.put("title", model.title());
        root.put("unit", model.unit());

        ObjectNode camera = root.putObject("camera");
        camera.put("yaw", model.camera().yaw());
        camera.put("pitch", model.camera().pitch());
        camera.put("zoom", model.camera().zoom());

        ArrayNode up = root.putArray("up");
        model.up().forEach(v -> vec(up.addObject(), v));

        ArrayNode nodes = root.putArray("nodes");
        for (Scene.SceneNode n : model.nodes()) {
            ObjectNode o = nodes.addObject();
            o.put("id", n.id());
            geometry(o.putObject("geometry"), n.geometry());
            vec(o.putObject("position"), n.position());
            vec(o.putObject("rotation"), n.rotation());
            vec(o.putObject("scale"), n.scale());
            ObjectNode m = o.putObject("material");
            m.put("color", n.material().color());
            m.put("opacity", n.material().opacity());
            m.put("emissive", n.material().emissive());
            if (n.label() != null) {
                o.put("label", n.label());
            }
            if (n.parentId() != null) {
                o.put("parentId", n.parentId());
            }
            o.put("weight", n.weight());
        }
        try {
            return MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(root);
        } catch (Exception e) {
            throw new IllegalStateException("scene could not be written: " + e.getMessage(), e);
        }
    }

    public static Scene.Model read(String json) {
        try {
            return read(MAPPER.readTree(json));
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("scene is not valid JSON: " + e.getMessage(), e);
        }
    }

    public static Scene.Model read(JsonNode root) {
        List<Scene.SceneNode> nodes = new ArrayList<>();
        for (JsonNode n : root.path("nodes")) {
            nodes.add(new Scene.SceneNode(
                    n.path("id").asText(""),
                    geometry(n.path("geometry")),
                    vec(n.path("position")),
                    vec(n.path("rotation")),
                    vec(n.path("scale")),
                    new Scene.Material(n.path("material").path("color").asText("#7b86d6"),
                            n.path("material").path("opacity").asDouble(1.0),
                            n.path("material").path("emissive").asBoolean(false)),
                    n.hasNonNull("label") ? n.get("label").asText() : null,
                    n.hasNonNull("parentId") ? n.get("parentId").asText() : null,
                    n.path("weight").asDouble(0.0)));
        }
        List<Vec3> up = new ArrayList<>();
        for (JsonNode v : root.path("up")) {
            up.add(vec(v));
        }
        JsonNode cam = root.path("camera");
        Scene.Camera camera = cam.isMissingNode()
                ? Scene.Camera.isometric()
                : new Scene.Camera(cam.path("yaw").asDouble(35), cam.path("pitch").asDouble(28),
                        cam.path("zoom").asDouble(1.0));
        return new Scene.Model(root.path("id").asText(""), root.path("title").asText(""),
                nodes, camera, up, root.path("unit").asText(""));
    }

    private static void geometry(ObjectNode o, Scene.Geometry g) {
        switch (g) {
            case Scene.Geometry.Box b -> {
                o.put("type", "Box");
                o.put("w", b.w());
                o.put("h", b.h());
                o.put("d", b.d());
            }
            case Scene.Geometry.Sphere s -> {
                o.put("type", "Sphere");
                o.put("r", s.r());
            }
            case Scene.Geometry.Cylinder c -> {
                o.put("type", "Cylinder");
                o.put("r", c.r());
                o.put("h", c.h());
            }
            case Scene.Geometry.Plane p -> {
                o.put("type", "Plane");
                o.put("w", p.w());
                o.put("d", p.d());
            }
            case Scene.Geometry.Polyline p -> {
                o.put("type", "Polyline");
                ArrayNode pts = o.putArray("points");
                p.points().forEach(v -> vec(pts.addObject(), v));
            }
            case Scene.Geometry.Mesh m -> {
                o.put("type", "Mesh");
                o.put("src", m.src());
                o.put("scale", m.scale());
            }
        }
    }

    private static Scene.Geometry geometry(JsonNode o) {
        String type = o.path("type").asText("");
        return switch (type) {
            case "Box" -> new Scene.Geometry.Box(o.path("w").asDouble(1), o.path("h").asDouble(1),
                    o.path("d").asDouble(1));
            case "Sphere" -> new Scene.Geometry.Sphere(o.path("r").asDouble(1));
            case "Cylinder" -> new Scene.Geometry.Cylinder(o.path("r").asDouble(1), o.path("h").asDouble(1));
            case "Plane" -> new Scene.Geometry.Plane(o.path("w").asDouble(1), o.path("d").asDouble(1));
            case "Polyline" -> {
                List<Vec3> points = new ArrayList<>();
                for (JsonNode p : o.path("points")) {
                    points.add(vec(p));
                }
                yield new Scene.Geometry.Polyline(points);
            }
            case "Mesh" -> new Scene.Geometry.Mesh(o.path("src").asText(""), o.path("scale").asDouble(1));
            default -> throw new IllegalArgumentException("unknown geometry: '" + type + "'");
        };
    }

    private static void vec(ObjectNode o, Vec3 v) {
        o.put("x", v.x());
        o.put("y", v.y());
        o.put("z", v.z());
    }

    private static Vec3 vec(JsonNode v) {
        return new Vec3(v.path("x").asDouble(0), v.path("y").asDouble(0), v.path("z").asDouble(0));
    }
}
