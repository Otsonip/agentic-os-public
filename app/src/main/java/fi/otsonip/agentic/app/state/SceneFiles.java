package fi.otsonip.agentic.app.state;

import fi.otsonip.agentic.core.scene.Scene;
import fi.otsonip.agentic.core.scene.SceneJson;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Scenes on disk, addressed by id.
 *
 * <p>A stored scene is what lets a viewer ask for "the space I was looking at" by name instead of
 * re-deriving it — and what makes a scene survive a restart, which the 3D cases need. The id is the
 * only handle, so it is validated as a filename: a scene id is not a path.
 */
public final class SceneFiles {

    private static final Pattern SAFE = Pattern.compile("[a-z0-9][a-z0-9._-]{0,63}");

    private SceneFiles() {
    }

    public static Path root() {
        return Path.of(System.getProperty("agentic.data-dir", "./data"), "scenes");
    }

    public static Path root(Path dataDir) {
        return dataDir.resolve("scenes");
    }

    public static boolean isValidId(String id) {
        return id != null && SAFE.matcher(id).matches();
    }

    /** Writes the scene atomically; returns the file it wrote. */
    public static Path save(Path root, String id, Scene.Model model) throws IOException {
        requireId(id);
        Files.createDirectories(root);
        Path target = root.resolve(id + ".json");
        Path tmp = root.resolve(id + ".json.tmp");
        Files.writeString(tmp, SceneJson.write(model), StandardCharsets.UTF_8);
        try {
            Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (java.nio.file.AtomicMoveNotSupportedException e) {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        }
        return target;
    }

    public static Optional<Scene.Model> load(Path root, String id) {
        if (!isValidId(id)) {
            return Optional.empty();
        }
        Path file = root.resolve(id + ".json");
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        try {
            return Optional.of(SceneJson.read(Files.readString(file, StandardCharsets.UTF_8)));
        } catch (IOException | IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    private static void requireId(String id) {
        if (!isValidId(id)) {
            throw new IllegalArgumentException("scene id must match " + SAFE.pattern() + ", got: " + id);
        }
    }
}
