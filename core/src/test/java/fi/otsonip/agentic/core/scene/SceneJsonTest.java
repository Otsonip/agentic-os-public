package fi.otsonip.agentic.core.scene;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The scene format is a published contract: this pins it. A round trip must return the same model,
 * every geometry must survive, and an unknown shape must be refused rather than approximated.
 */
class SceneJsonTest {

    private static Scene.Model model() {
        return new Scene.Model("twin-1", "Tuotantolinja", List.of(
                new Scene.SceneNode("a", new Scene.Geometry.Box(2, 3, 1), new Vec3(1, 0, 0), Vec3.ZERO,
                        new Vec3(1, 1, 1), new Scene.Material("#ffd166", 1.0, false), "Leikkaus", null, 0.9),
                new Scene.SceneNode("b", new Scene.Geometry.Sphere(0.6), new Vec3(3, 0.6, 0), Vec3.ZERO,
                        new Vec3(1, 1, 1), new Scene.Material("#06d6a0", 0.8, true), null, null, 0.0),
                new Scene.SceneNode("c", new Scene.Geometry.Cylinder(0.4, 2.5), new Vec3(5, 1.25, 0),
                        new Vec3(0, 0, 15), new Vec3(1, 1, 1), new Scene.Material("#118ab2", 1.0, false),
                        null, "a", 0.2),
                new Scene.SceneNode("d", new Scene.Geometry.Plane(20, 20), Vec3.ZERO, Vec3.ZERO,
                        new Vec3(1, 1, 1), new Scene.Material("#0b0d18", 1.0, false), null, null, 0.0),
                new Scene.SceneNode("e", new Scene.Geometry.Polyline(List.of(
                        new Vec3(0, 0, 0), new Vec3(2, 0, 0), new Vec3(2, 0, 3))), Vec3.ZERO, Vec3.ZERO,
                        new Vec3(1, 1, 1), new Scene.Material("#ef476f", 1.0, false), null, null, 0.0),
                new Scene.SceneNode("f", new Scene.Geometry.Mesh("pump.glb", 1.4), new Vec3(-2, 0, 0),
                        Vec3.ZERO, new Vec3(1, 1, 1), new Scene.Material("#8b90ad", 1.0, false),
                        "Pumppu", null, 0.0)),
                new Scene.Camera(42, 31, 1.3), List.of(new Vec3(0, 1, 0)), "m");
    }

    @Test
    void aRoundTripReturnsTheSameModel() {
        Scene.Model original = model();

        Scene.Model back = SceneJson.read(SceneJson.write(original));

        assertEquals(original, back);
    }

    @Test
    void everyGeometryCarriesItsType() {
        String json = SceneJson.write(model());

        for (String type : List.of("Box", "Sphere", "Cylinder", "Plane", "Polyline", "Mesh")) {
            assertTrue(json.contains("\"type\" : \"" + type + "\""), "missing " + type + " in " + json);
        }
        assertTrue(json.contains("\"points\""), "a polyline keeps its points");
        assertTrue(json.contains("\"emissive\" : true"), "material flags survive");
    }

    @Test
    void anUnknownShapeIsRefusedNotGuessed() {
        String json = """
                {"id":"x","nodes":[{"id":"a","geometry":{"type":"Torus","r":1}}]}
                """;

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> SceneJson.read(json));
        assertTrue(e.getMessage().contains("Torus"), e.getMessage());
    }

    @Test
    void aMinimalDocumentFallsBackToDefaults() {
        Scene.Model m = SceneJson.read("""
                {"id":"x","title":"t","nodes":[{"id":"a","geometry":{"type":"Box","w":1,"h":1,"d":1}}]}
                """);

        assertEquals(1, m.nodes().size());
        assertEquals(Scene.Camera.isometric(), m.camera());
        assertEquals(List.of(new Vec3(0, 1, 0)), m.up());
        assertEquals(1.0, m.nodes().get(0).material().opacity());
    }
}
