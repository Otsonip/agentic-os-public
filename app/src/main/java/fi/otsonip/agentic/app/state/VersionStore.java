package fi.otsonip.agentic.app.state;

import com.fasterxml.jackson.databind.ObjectMapper;
import fi.otsonip.agentic.core.protocol.UiProtocol.Surface;
import fi.otsonip.agentic.core.version.UiVersion;
import fi.otsonip.agentic.core.version.UiVersionManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Version history on disk: {@code data/views/<user>/<viewId>/meta.json} plus one file per version.
 *
 * <p>Why not one big document: a version file is written once and never touched again, so a broken
 * write can only damage the version being created. The meta file is the only thing rewritten, and
 * it is replaced atomically (write temp, then {@code ATOMIC_MOVE}) — the same contract as
 * {@link ViewStateStore}. Saves are best-effort: losing history must never fail the turn that
 * produced the view.
 *
 * <p>Division of labour: {@code ViewStateStore} answers "what was on screen", this answers "how did
 * it get here". The palette reads the former; time travel reads the latter.
 */
@Component
public class VersionStore {

    private static final Logger log = LoggerFactory.getLogger(VersionStore.class);

    /** Pointer + live state: the only mutable part of a window. */
    record Meta(int active, int head, int revision, Map<String, Object> state, String updatedAt,
                Surface surface) {
    }

    /** One immutable version, in a shape that survives a round trip through JSON. */
    record VersionDoc(int version, Integer parent, String createdAt, String authorType, String authorId,
                      String reason, Surface surface, Map<String, Object> state, String luaSource,
                      String inputFingerprint) {
    }

    private final Path root;
    private final ObjectMapper mapper = new ObjectMapper();

    public VersionStore(@Value("${agentic.data-dir:./data}") String dataDir) {
        this.root = Path.of(dataDir, "views");
    }

    public void save(String userId, UiVersionManager.Window window) {
        if (window == null || window.versions().isEmpty()) {
            return;
        }
        Path dir = root.resolve(safe(userId)).resolve(safe(window.viewId()));
        try {
            Files.createDirectories(dir);
            for (UiVersion v : window.versions()) {
                Path file = dir.resolve(fileName(v.version()));
                if (!Files.isRegularFile(file)) {
                    writeAtomic(file, new VersionDoc(v.version(), v.parentVersion(), v.createdAt().toString(),
                            v.author().type(), v.author().id(), v.reason(), v.surface(), v.state(),
                            v.luaSource(), v.inputFingerprint()));
                }
            }
            writeAtomic(dir.resolve("meta.json"), new Meta(window.activeVersion(), window.headVersion(),
                    window.revision(), window.state(), Instant.now().toString(), window.surface()));
            removePruned(dir, window);
        } catch (IOException e) {
            log.warn("could not save version history for {}/{}: {}", userId, window.viewId(), e.toString());
        }
    }

    public Optional<UiVersionManager.Window> load(String userId, String viewId) {
        Path dir = root.resolve(safe(userId)).resolve(safe(viewId));
        Path metaFile = dir.resolve("meta.json");
        if (!Files.isRegularFile(metaFile)) {
            return Optional.empty();
        }
        try {
            Meta meta = mapper.readValue(metaFile.toFile(), Meta.class);
            List<UiVersion> versions = new ArrayList<>();
            try (Stream<Path> files = Files.list(dir)) {
                for (Path p : files.toList()) {
                    String name = p.getFileName().toString();
                    if (!name.startsWith("v") || !name.endsWith(".json")) {
                        continue;
                    }
                    VersionDoc doc = mapper.readValue(p.toFile(), VersionDoc.class);
                    versions.add(new UiVersion(viewId, doc.version(), doc.parent(), Instant.parse(doc.createdAt()),
                            new UiVersion.Author(doc.authorType(), doc.authorId()), doc.reason(), doc.surface(),
                            doc.state(), doc.luaSource(), doc.inputFingerprint()));
                }
            }
            versions.sort(Comparator.comparingInt(UiVersion::version));
            if (versions.isEmpty()) {
                return Optional.empty();
            }
            return Optional.of(new UiVersionManager.Window(viewId, meta.active(), meta.head(), meta.revision(),
                    meta.state(), versions, meta.surface()));
        } catch (Exception e) {
            // A half-written or hand-edited directory must not break the app; the view simply has
            // no usable history and the next render starts a new one.
            log.warn("unreadable version history {}/{}: {}", userId, viewId, e.toString());
            return Optional.empty();
        }
    }

    /** View ids with a saved history, for the palette and the start page. */
    public List<String> list(String userId) {
        Path dir = root.resolve(safe(userId));
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> entries = Files.list(dir)) {
            List<String> out = new ArrayList<>();
            entries.filter(Files::isDirectory).forEach(p -> out.add(p.getFileName().toString()));
            out.sort(String::compareTo);
            return out;
        } catch (IOException e) {
            log.warn("could not list version histories for {}: {}", userId, e.toString());
            return List.of();
        }
    }

    public boolean delete(String userId, String viewId) {
        Path dir = root.resolve(safe(userId)).resolve(safe(viewId));
        if (!Files.isDirectory(dir)) {
            return false;
        }
        try (Stream<Path> files = Files.list(dir)) {
            for (Path p : files.toList()) {
                Files.deleteIfExists(p);
            }
            Files.deleteIfExists(dir);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private void removePruned(Path dir, UiVersionManager.Window window) throws IOException {
        List<Integer> alive = new ArrayList<>();
        window.versions().forEach(v -> alive.add(v.version()));
        try (Stream<Path> files = Files.list(dir)) {
            for (Path p : files.toList()) {
                String name = p.getFileName().toString();
                if (!name.startsWith("v") || !name.endsWith(".json")) {
                    continue;
                }
                int n;
                try {
                    n = Integer.parseInt(name.substring(1, name.length() - ".json".length()));
                } catch (NumberFormatException e) {
                    continue;
                }
                if (!alive.contains(n)) {
                    Files.deleteIfExists(p);
                }
            }
        }
    }

    private void writeAtomic(Path file, Object value) throws IOException {
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        mapper.writeValue(tmp.toFile(), value);
        try {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException atomic) {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static String fileName(int version) {
        return String.format("v%04d.json", version);
    }

    private static String safe(String raw) {
        if (raw == null || raw.isBlank()) {
            return "untitled";
        }
        return raw.trim().replaceAll("[^A-Za-z0-9._-]", "_");
    }

    /** Exposed for tests: the path layout is not an API. */
    Path root() {
        return root;
    }
}
