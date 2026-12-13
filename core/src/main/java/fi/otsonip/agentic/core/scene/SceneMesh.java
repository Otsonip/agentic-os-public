package fi.otsonip.agentic.core.scene;

import java.util.ArrayList;
import java.util.List;

/**
 * Tessellation of scene primitives into polygons and paths.
 *
 * <p>Deliberately crude geometry: boxes, prisms and lines. A process map does not need a mesh —
 * it needs shapes whose faces can be shaded with a flat normal, which is enough to read depth
 * unambiguously and cheap enough to regenerate on every request.
 */
public final class SceneMesh {

    private SceneMesh() {
    }

    /** A world-space polygon with its outward normal. */
    public record Face(List<Vec3> points, Vec3 normal, String color, double opacity) {
    }

    private static final int PRISM_SIDES = 10;

    /** Local-space vertices that bound the primitive (used for fitting and picking). */
    public static List<Vec3> vertices(Scene.SceneNode n) {
        return switch (n.geometry()) {
            case Scene.Geometry.Box b -> boxCorners(b);
            case Scene.Geometry.Plane p -> List.of(
                    new Vec3(-p.w() / 2, 0, -p.d() / 2), new Vec3(p.w() / 2, 0, -p.d() / 2),
                    new Vec3(p.w() / 2, 0, p.d() / 2), new Vec3(-p.w() / 2, 0, p.d() / 2));
            case Scene.Geometry.Cylinder c -> prismRing(c);
            case Scene.Geometry.Sphere s -> List.of(
                    new Vec3(-s.r(), -s.r(), -s.r()), new Vec3(s.r(), s.r(), s.r()));
            case Scene.Geometry.Polyline p -> p.points();
            case Scene.Geometry.Mesh m -> List.of(
                    new Vec3(-m.scale(), -m.scale(), -m.scale()), new Vec3(m.scale(), m.scale(), m.scale()));
        };
    }

    /** World-space faces for planar primitives. Polylines produce none (see {@link #lines}). */
    public static List<Face> faces(Scene.SceneNode n, Projector projector) {
        List<Face> out = new ArrayList<>();
        String color = n.material().color();
        double opacity = n.material().opacity();
        switch (n.geometry()) {
            case Scene.Geometry.Box b -> {
                double x = b.w() / 2;
                double y = b.h() / 2;
                double z = b.d() / 2;
                Vec3 v0 = new Vec3(-x, -y, -z);
                Vec3 v1 = new Vec3(x, -y, -z);
                Vec3 v2 = new Vec3(x, y, -z);
                Vec3 v3 = new Vec3(-x, y, -z);
                Vec3 v4 = new Vec3(-x, -y, z);
                Vec3 v5 = new Vec3(x, -y, z);
                Vec3 v6 = new Vec3(x, y, z);
                Vec3 v7 = new Vec3(-x, y, z);
                out.add(world(n, projector, color, opacity, v4, v5, v6, v7));   // +z
                out.add(world(n, projector, color, opacity, v1, v0, v3, v2));   // -z
                out.add(world(n, projector, color, opacity, v5, v1, v2, v6));   // +x
                out.add(world(n, projector, color, opacity, v0, v4, v7, v3));   // -x
                out.add(world(n, projector, color, opacity, v7, v6, v2, v3));   // +y
                out.add(world(n, projector, color, opacity, v0, v1, v5, v4));   // -y
            }
            case Scene.Geometry.Plane p -> {
                double x = p.w() / 2;
                double z = p.d() / 2;
                out.add(world(n, projector, color, opacity,
                        new Vec3(-x, 0, z), new Vec3(x, 0, z), new Vec3(x, 0, -z), new Vec3(-x, 0, -z)));
            }
            case Scene.Geometry.Cylinder c -> {
                double r = c.r();
                double h = c.h() / 2;
                Vec3[] bottom = new Vec3[PRISM_SIDES];
                Vec3[] top = new Vec3[PRISM_SIDES];
                for (int i = 0; i < PRISM_SIDES; i++) {
                    double a = 2 * Math.PI * i / PRISM_SIDES;
                    double px = Math.cos(a) * r;
                    double pz = Math.sin(a) * r;
                    bottom[i] = new Vec3(px, -h, pz);
                    top[i] = new Vec3(px, h, pz);
                }
                for (int i = 0; i < PRISM_SIDES; i++) {
                    int j = (i + 1) % PRISM_SIDES;
                    out.add(world(n, projector, color, opacity, bottom[i], bottom[j], top[j], top[i]));
                }
                out.add(world(n, projector, color, opacity, top));
                List<Vec3> capBottom = new ArrayList<>();
                for (int i = PRISM_SIDES - 1; i >= 0; i--) {
                    capBottom.add(bottom[i]);
                }
                out.add(world(n, projector, color, opacity, capBottom.toArray(new Vec3[0])));
            }
            default -> {
            }
        }
        return out;
    }

    /** World-space polylines (process edges, connections). */
    public static List<List<Vec3>> lines(Scene.SceneNode n, Projector projector) {
        if (n.geometry() instanceof Scene.Geometry.Polyline p) {
            List<Vec3> world = new ArrayList<>(p.points().size());
            for (Vec3 v : p.points()) {
                world.add(projector.world(n, v));
            }
            return List.of(world);
        }
        return List.of();
    }

    private static Face world(Scene.SceneNode n, Projector projector, String color, double opacity, Vec3... local) {
        List<Vec3> pts = new ArrayList<>(local.length);
        for (Vec3 v : local) {
            pts.add(projector.world(n, v));
        }
        Vec3 normal = pts.size() >= 3
                ? pts.get(1).sub(pts.get(0)).cross(pts.get(2).sub(pts.get(0))).normalize()
                : new Vec3(0, 1, 0);
        return new Face(pts, normal, color, opacity);
    }

    private static List<Vec3> boxCorners(Scene.Geometry.Box b) {
        double x = b.w() / 2;
        double y = b.h() / 2;
        double z = b.d() / 2;
        List<Vec3> out = new ArrayList<>(8);
        for (int sx = -1; sx <= 1; sx += 2) {
            for (int sy = -1; sy <= 1; sy += 2) {
                for (int sz = -1; sz <= 1; sz += 2) {
                    out.add(new Vec3(sx * x, sy * y, sz * z));
                }
            }
        }
        return out;
    }

    private static List<Vec3> prismRing(Scene.Geometry.Cylinder c) {
        List<Vec3> out = new ArrayList<>();
        for (int i = 0; i < PRISM_SIDES; i++) {
            double a = 2 * Math.PI * i / PRISM_SIDES;
            double px = Math.cos(a) * c.r();
            double pz = Math.sin(a) * c.r();
            out.add(new Vec3(px, -c.h() / 2, pz));
            out.add(new Vec3(px, c.h() / 2, pz));
        }
        return out;
    }
}
