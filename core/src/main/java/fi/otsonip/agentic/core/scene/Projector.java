package fi.otsonip.agentic.core.scene;

import java.util.ArrayList;
import java.util.List;

/**
 * Deterministic orthographic projector: turns a {@link Scene.Model} into 2D coordinates.
 *
 * <p>This is the whole trick behind "one model, two views". A 3D scene and a 2D composition are
 * the same data projected differently — no second authoring pass, no duplicated numbers. Because
 * the maths is closed-form (no depth buffer, no floating-point accumulation) the output is
 * byte-stable for a given scene, which makes it screenshot-testable.
 *
 * <p>Painter's algorithm: faces are sorted by {@code dot(centroid, viewDir)} ascending, so far
 * things are drawn first. Culling is done by the world-space face normal, not by screen winding,
 * so it does not flip when the camera crosses the horizon.
 */
public final class Projector {

    private static final double PAD = 26.0;

    private final double cosYaw;
    private final double sinYaw;
    private final double cosPitch;
    private final double sinPitch;
    private final double scale;
    private final double offsetX;
    private final double offsetY;
    private final Vec3 toCamera;

    private Projector(double yawDeg, double pitchDeg, double scale, double offsetX, double offsetY) {
        double yaw = StrictMath.toRadians(yawDeg);
        double pitch = StrictMath.toRadians(pitchDeg);
        this.cosYaw = StrictMath.cos(yaw);
        this.sinYaw = StrictMath.sin(yaw);
        this.cosPitch = StrictMath.cos(pitch);
        this.sinPitch = StrictMath.sin(pitch);
        this.scale = scale;
        this.offsetX = offsetX;
        this.offsetY = offsetY;
        // Direction from the scene toward the camera.
        this.toCamera = new Vec3(sinYaw * cosPitch, sinPitch, cosYaw * cosPitch).normalize();
    }

    /** Builds a projector fitted to the model's bounds inside {@code width x height}. */
    public static Projector fit(Scene.Model model, double width, double height) {
        Scene.Camera cam = model.camera() == null ? Scene.Camera.isometric() : model.camera();
        Projector raw = new Projector(cam.yaw(), cam.pitch(), 1.0, 0, 0);

        double minX = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE;
        double minY = Double.MAX_VALUE;
        double maxY = -Double.MAX_VALUE;
        for (Scene.SceneNode n : model.nodes()) {
            for (Vec3 local : SceneMesh.vertices(n)) {
                Projected p = raw.projectRaw(raw.world(n, local));
                minX = Math.min(minX, p.x());
                maxX = Math.max(maxX, p.x());
                minY = Math.min(minY, p.y());
                maxY = Math.max(maxY, p.y());
            }
        }
        if (minX > maxX) {
            return new Projector(cam.yaw(), cam.pitch(), 1.0, width / 2, height / 2);
        }
        double ex = Math.max(1e-6, maxX - minX);
        double ey = Math.max(1e-6, maxY - minY);
        double s = Math.min((width - 2 * PAD) / ex, (height - 2 * PAD) / ey) * cam.zoom();
        double ox = (width - (maxX - minX) * s) / 2.0 - minX * s;
        double oy = (height - (maxY - minY) * s) / 2.0 - minY * s;
        return new Projector(cam.yaw(), cam.pitch(), s, ox, oy);
    }

    /** Applies the node transform (scale, Euler rotation, translation) to a local vertex. */
    public Vec3 world(Scene.SceneNode n, Vec3 local) {
        Vec3 p = new Vec3(local.x() * n.scale().x(), local.y() * n.scale().y(), local.z() * n.scale().z());
        p = rotateEuler(p, n.rotation());
        return p.add(n.position());
    }

    private static Vec3 rotateEuler(Vec3 p, Vec3 rot) {
        double rx = StrictMath.toRadians(rot.x());
        double ry = StrictMath.toRadians(rot.y());
        double rz = StrictMath.toRadians(rot.z());
        // X
        double y = p.y() * StrictMath.cos(rx) - p.z() * StrictMath.sin(rx);
        double z = p.y() * StrictMath.sin(rx) + p.z() * StrictMath.cos(rx);
        p = new Vec3(p.x(), y, z);
        // Y
        double x = p.x() * StrictMath.cos(ry) + p.z() * StrictMath.sin(ry);
        z = -p.x() * StrictMath.sin(ry) + p.z() * StrictMath.cos(ry);
        p = new Vec3(x, p.y(), z);
        // Z
        x = p.x() * StrictMath.cos(rz) - p.y() * StrictMath.sin(rz);
        y = p.x() * StrictMath.sin(rz) + p.y() * StrictMath.cos(rz);
        return new Vec3(x, y, p.z());
    }

    public record Projected(double x, double y, double depth) {
    }

    public Projected project(Vec3 world) {
        Projected raw = projectRaw(world);
        return new Projected(raw.x() * scale + offsetX, raw.y() * scale + offsetY, raw.depth());
    }

    private Projected projectRaw(Vec3 w) {
        double x1 = w.x() * cosYaw - w.z() * sinYaw;
        double z1 = w.x() * sinYaw + w.z() * cosYaw;
        double y2 = w.y() * cosPitch - z1 * sinPitch;
        double z2 = w.y() * sinPitch + z1 * cosPitch;
        // SVG y grows downward.
        return new Projected(x1, -y2, z2);
    }

    /** Larger = closer to the camera. Used as the painter's sort key. */
    public double depthOf(Vec3 world) {
        return world.dot(toCamera);
    }

    public Vec3 toCamera() {
        return toCamera;
    }

    public double scale() {
        return scale;
    }

    /** All world-space points of a model, for bounds and hit-testing. */
    public static List<Vec3> worldPoints(Scene.Model model) {
        Projector p = new Projector(0, 0, 1, 0, 0);
        List<Vec3> out = new ArrayList<>();
        for (Scene.SceneNode n : model.nodes()) {
            for (Vec3 local : SceneMesh.vertices(n)) {
                out.add(p.world(n, local));
            }
        }
        return out;
    }
}
