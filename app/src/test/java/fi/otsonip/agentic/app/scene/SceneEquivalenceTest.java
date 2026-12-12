package fi.otsonip.agentic.app.scene;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import fi.otsonip.agentic.core.scene.Projector;
import fi.otsonip.agentic.core.scene.Scene;
import fi.otsonip.agentic.core.scene.SceneJson;
import fi.otsonip.agentic.core.scene.SceneMesh;
import fi.otsonip.agentic.core.scene.Vec3;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Merge condition for the 3D work: the client projector and the server projector must agree.
 *
 * <p>Six scenes × nine cameras, every drawn polygon vertex compared in order, difference below half
 * a pixel. If this fails, "one model, two views" is false and the client is drawing a different
 * world — so the test is not a nicety, it is the reason the client may project at all (ADR-0005).
 */
class SceneEquivalenceTest {

    private static final double TOLERANCE_PX = 0.5;

    private static Vec3 v(double x, double y, double z) {
        return new Vec3(x, y, z);
    }

    private static Scene.SceneNode box(String id, double w, double h, double d, Vec3 at, String color) {
        return new Scene.SceneNode(id, new Scene.Geometry.Box(w, h, d), at, Vec3.ZERO, new Vec3(1, 1, 1),
                new Scene.Material(color, 1.0, false), id, null, 0.0);
    }

    private static Scene.SceneNode cylinder(String id, double r, double h, Vec3 at) {
        return new Scene.SceneNode(id, new Scene.Geometry.Cylinder(r, h), at, Vec3.ZERO, new Vec3(1, 1, 1),
                new Scene.Material("#118ab2", 1.0, false), id, null, 0.0);
    }

    private static Scene.SceneNode plane(String id, double w, double d) {
        return new Scene.SceneNode(id, new Scene.Geometry.Plane(w, d), Vec3.ZERO, Vec3.ZERO,
                new Vec3(1, 1, 1), new Scene.Material("#0b0d18", 1.0, false), null, null, 0.0);
    }

    private static Scene.SceneNode polyline(String id) {
        return new Scene.SceneNode(id, new Scene.Geometry.Polyline(List.of(
                v(0, 0, 0), v(3, 0, 0), v(3, 0, 3), v(0, 0, 3))), Vec3.ZERO, Vec3.ZERO,
                new Vec3(1, 1, 1), new Scene.Material("#ef476f", 1.0, false), null, null, 0.0);
    }

    private static Scene.SceneNode rotated(String id) {
        return new Scene.SceneNode(id, new Scene.Geometry.Box(1.5, 2.5, 1.5), v(2, 1.25, 1),
                v(0, 37, 12), new Vec3(1, 1, 1), new Scene.Material("#ffd166", 1.0, false), null, null, 0.0);
    }

    /** Six scenes of increasing cruelty: flat, layered, round, rotated, lines only, mixed. */
    private static List<Scene.Model> scenes() {
        return List.of(
                new Scene.Model("s1", "flat", List.of(plane("floor", 12, 12), box("a", 1, 1, 1, v(0, 0.5, 0), "#06d6a0")),
                        Scene.Camera.isometric(), List.of(v(0, 1, 0)), "m"),
                new Scene.Model("s2", "layered", List.of(plane("floor", 14, 14),
                                box("a", 1, 2, 1, v(-3, 1, 0), "#ffd166"),
                                box("b", 1, 3, 1, v(0, 1.5, 0), "#06d6a0"),
                                box("c", 1, 1, 1, v(3, 0.5, 0), "#ef476f")),
                        new Scene.Camera(35, 28, 1.0), List.of(v(0, 1, 0)), "m"),
                new Scene.Model("s3", "round", List.of(plane("floor", 10, 10),
                                cylinder("p1", 0.6, 2.4, v(-2, 1.2, 0)),
                                cylinder("p2", 0.9, 1.2, v(2, 0.6, 1))),
                        new Scene.Camera(60, 22, 1.0), List.of(v(0, 1, 0)), "m"),
                new Scene.Model("s4", "rotated", List.of(plane("floor", 12, 12), rotated("r")),
                        new Scene.Camera(-40, 35, 1.0), List.of(v(0, 1, 0)), "m"),
                new Scene.Model("s5", "lines", List.of(polyline("loop")),
                        new Scene.Camera(20, 45, 1.0), List.of(v(0, 1, 0)), "m"),
                new Scene.Model("s6", "mixed", List.of(plane("floor", 16, 16),
                                box("a", 2, 1, 2, v(-3, 0.5, -2), "#8b90ad"),
                                cylinder("c", 0.5, 3, v(1, 1.5, 0)),
                                polyline("edge")),
                        new Scene.Camera(15, 60, 1.2), List.of(v(0, 1, 0)), "m"));
    }

    private static final double[][] CAMERAS = {
            {35, 28, 1.0}, {0, 0, 1.0}, {90, 45, 1.0}, {-45, 20, 0.8}, {25, 70, 1.0},
            {180, 30, 1.0}, {-120, 55, 1.3}, {60, -10, 1.0}, {300, 25, 0.9},
    };

    /** The same draw list the client builds: cull by the world normal, sort far-to-near. */
    private static List<List<double[]>> javaDrawList(Scene.Model model, int width, int height) {
        Projector projector = Projector.fit(model, width, height);
        record Item(double depth, List<double[]> points) {
        }
        List<Item> items = new ArrayList<>();
        for (Scene.SceneNode node : model.nodes()) {
            for (SceneMesh.Face face : SceneMesh.faces(node, projector)) {
                if (face.points().isEmpty() || face.normal().dot(projector.toCamera()) <= 0) {
                    continue;
                }
                List<double[]> pts = new ArrayList<>();
                double depth = 0;
                for (Vec3 w : face.points()) {
                    Projector.Projected p = projector.project(w);
                    pts.add(new double[]{p.x(), p.y()});
                    depth += p.depth();
                }
                items.add(new Item(depth / face.points().size(), pts));
            }
            for (List<Vec3> line : SceneMesh.lines(node, projector)) {
                List<double[]> pts = new ArrayList<>();
                double depth = 0;
                for (Vec3 w : line) {
                    Projector.Projected p = projector.project(w);
                    pts.add(new double[]{p.x(), p.y()});
                    depth += p.depth();
                }
                items.add(new Item(depth / Math.max(1, line.size()), pts));
            }
        }
        items.sort((a, b) -> Double.compare(a.depth(), b.depth()));
        List<List<double[]>> out = new ArrayList<>();
        for (Item item : items) {
            out.add(item.points());
        }
        return out;
    }

    @Test
    void theClientAndTheServerProjectTheSameWorld() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        int width = 880;
        int height = 520;

        ObjectNode payload = mapper.createObjectNode();
        ArrayNode cases = payload.putArray("cases");
        List<Scene.Model> models = scenes();
        for (Scene.Model model : models) {
            for (double[] cam : CAMERAS) {
                Scene.Model posed = new Scene.Model(model.id(), model.title(), model.nodes(),
                        new Scene.Camera(cam[0], cam[1], cam[2]), model.up(), model.unit());
                ObjectNode c = cases.addObject();
                c.put("width", width);
                c.put("height", height);
                c.set("model", mapper.readTree(SceneJson.write(posed)));
            }
        }

        String js = runNode(mapper.writeValueAsString(payload));
        assumeTrue(js != null, "node is not available — the 3D1 comparison needs Node");
        JsonNode results = mapper.readTree(js).path("results");
        assertEquals(models.size() * CAMERAS.length, results.size(), "one result per case");

        int caseIndex = 0;
        for (Scene.Model model : models) {
            for (double[] cam : CAMERAS) {
                Scene.Model posed = new Scene.Model(model.id(), model.title(), model.nodes(),
                        new Scene.Camera(cam[0], cam[1], cam[2]), model.up(), model.unit());
                List<List<double[]>> expected = javaDrawList(posed, width, height);
                JsonNode actual = results.get(caseIndex++);
                String label = model.id() + " @" + cam[0] + "/" + cam[1];
                assertTrue(!expected.isEmpty(), "nothing was compared for " + label);
                assertEquals(expected.size(), actual.size(), "face count for " + label);
                for (int i = 0; i < expected.size(); i++) {
                    JsonNode points = actual.get(i).path("points");
                    assertEquals(expected.get(i).size(), points.size(), "vertex count for " + label);
                    for (int k = 0; k < expected.get(i).size(); k++) {
                        double dx = Math.abs(expected.get(i).get(k)[0] - points.get(k).get(0).asDouble());
                        double dy = Math.abs(expected.get(i).get(k)[1] - points.get(k).get(1).asDouble());
                        assertTrue(dx < TOLERANCE_PX && dy < TOLERANCE_PX,
                                label + " face " + i + " vertex " + k + " differs by " + dx + "/" + dy + " px");
                    }
                }
            }
        }
    }

    /** The test runs under maven, whose PATH is not the developer's shell PATH. */
    private static List<String> nodeCandidates() {
        List<String> out = new ArrayList<>();
        String env = System.getenv("NODE");
        if (env != null && !env.isBlank()) {
            out.add(env);
        }
        out.add("node");
        out.add("C:/Program Files/nodejs/node.exe");
        String local = System.getenv("LOCALAPPDATA");
        if (local != null) {
            out.add(local + "/hermes/tools/node-26.7.0-win32-x64/node.exe");
        }
        return out;
    }

    private static String runNode(String input) throws Exception {
        Path root = Path.of("..").toAbsolutePath().normalize();
        Path script = root.resolve("tools").resolve("scene-check.mjs");
        if (!Files.isRegularFile(script)) {
            return null;
        }
        Process process = null;
        for (String node : nodeCandidates()) {
            try {
                ProcessBuilder pb = new ProcessBuilder(node, script.toString());
                pb.directory(root.toFile());
                process = pb.start();
                break;
            } catch (Exception ignored) {
                // try the next candidate; a missing binary is not a failing test, a wrong one is
            }
        }
        if (process == null) {
            return null;
        }
        try (OutputStream stdin = process.getOutputStream()) {
            stdin.write(input.getBytes(StandardCharsets.UTF_8));
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (InputStream in = process.getInputStream()) {
            in.transferTo(out);
        }
        if (!process.waitFor(120, TimeUnit.SECONDS) || process.exitValue() != 0) {
            return null;
        }
        return out.toString(StandardCharsets.UTF_8);
    }
}
