package fi.otsonip.agentic.core.scene;

import fi.otsonip.agentic.core.graph.ProcessGraph;
import fi.otsonip.agentic.core.graph.ProcessGraph.GraphNode;
import fi.otsonip.agentic.core.sim.Distribution;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SceneProjectionTest {

    private static Scene.Model oneBox() {
        return new Scene.Model("s", "one", List.of(
                Scene.SceneNode.box("a", 100, 40, 60, new Vec3(0, 20, 0), "#ff6f91")),
                new Scene.Camera(0, 0, 1.0), null, "d");
    }

    @Test
    void boxHasSixOutwardFaces() {
        Projector p = Projector.fit(oneBox(), 800, 600);
        var faces = SceneMesh.faces(oneBox().nodes().get(0), p);
        assertEquals(6, faces.size());
        for (var f : faces) {
            assertEquals(1.0, f.normal().length(), 1e-9);
            Vec3 centroid = f.points().stream().reduce(Vec3.ZERO, Vec3::add).scale(1.0 / f.points().size());
            // normal points away from the box centre (0,20,0)
            assertTrue(f.normal().dot(centroid.sub(new Vec3(0, 20, 0))) > 0, "inward normal on " + f.normal());
        }
    }

    @Test
    void straightOnCameraSeesExactlyOneFace() {
        Projector p = Projector.fit(oneBox(), 800, 600);
        long visible = SceneMesh.faces(oneBox().nodes().get(0), p).stream()
                .filter(f -> f.normal().dot(p.toCamera()) > 0)
                .count();
        assertEquals(1, visible);
    }

    @Test
    void isometricCameraSeesThreeFaces() {
        Scene.Model m = new Scene.Model("s", "one", oneBox().nodes(),
                Scene.Camera.isometric(), null, "d");
        Projector p = Projector.fit(m, 800, 600);
        long visible = SceneMesh.faces(m.nodes().get(0), p).stream()
                .filter(f -> f.normal().dot(p.toCamera()) > 0)
                .count();
        assertEquals(3, visible);
    }

    @Test
    void projectionIsDeterministic() {
        Scene.Model m = oneBox();
        Projector a = Projector.fit(m, 900, 500);
        Projector b = Projector.fit(m, 900, 500);
        Projector.Projected pa = a.project(new Vec3(12.5, -3.25, 44.125));
        Projector.Projected pb = b.project(new Vec3(12.5, -3.25, 44.125));
        assertEquals(pa.x(), pb.x(), 0.0);
        assertEquals(pa.y(), pb.y(), 0.0);
        assertEquals(pa.depth(), pb.depth(), 0.0);
    }

    @Test
    void everythingFitsInsideTheViewport() {
        Scene.Model m = new Scene.Model("s", "one", List.of(
                Scene.SceneNode.box("a", 100, 40, 60, new Vec3(-300, 20, -200), "#fff"),
                Scene.SceneNode.box("b", 100, 40, 60, new Vec3(300, 20, 200), "#fff")),
                Scene.Camera.isometric(), null, "d");
        Projector p = Projector.fit(m, 800, 600);
        for (Scene.SceneNode n : m.nodes()) {
            for (Vec3 local : SceneMesh.vertices(n)) {
                Projector.Projected proj = p.project(p.world(n, local));
                assertTrue(proj.x() >= 0 && proj.x() <= 800, "x out of bounds: " + proj.x());
                assertTrue(proj.y() >= 0 && proj.y() <= 600, "y out of bounds: " + proj.y());
            }
        }
    }

    @Test
    void sceneMirrorsGraphTopology() {
        GraphNode a = new GraphNode("a", "Process.Linear", "A", null, new Distribution.Fixed(1), "d",
                Map.of(), Map.of(), 0, List.of("b"));
        GraphNode b = new GraphNode("b", "Process.Linear", "B", null, new Distribution.Fixed(1), "d",
                Map.of(), Map.of(), 0, List.of());
        ProcessGraph g = new ProcessGraph("g", "t", List.of(a, b), Map.of());

        Scene.Model m = SceneFromGraph.of(g, Map.of("a", 0.8), Map.of("a", 12.0));
        long boxes = m.nodes().stream()
                .filter(n -> n.geometry() instanceof Scene.Geometry.Box)
                .count();
        long edges = m.nodes().stream()
                .filter(n -> n.id().startsWith("edge-"))
                .count();
        assertEquals(2, boxes);
        assertEquals(1, edges);
        assertTrue(m.nodes().stream().anyMatch(n -> "a".equals(n.id()) && n.label().contains("12")));
        // taller node for the critical one
        var hot = m.nodes().stream().filter(n -> "a".equals(n.id())).findFirst().orElseThrow();
        var cool = m.nodes().stream().filter(n -> "b".equals(n.id())).findFirst().orElseThrow();
        assertTrue(((Scene.Geometry.Box) hot.geometry()).h() > ((Scene.Geometry.Box) cool.geometry()).h());
    }
}
