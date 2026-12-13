package fi.otsonip.agentic.app.state;

import com.fasterxml.jackson.databind.ObjectMapper;
import fi.otsonip.agentic.core.protocol.UiProtocol.Surface;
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
 * Saved views: the surface you were looking at, per user, on disk.
 *
 * <p>This is what makes "the view survives a trip to the chat tab" true. The unit is a <em>view</em>, not
 * a session: a user can have many, and the palette navigates between them by id.
 *
 * <p>Writes are atomic and best-effort by contract: a failure to snapshot must never break the
 * transition the user asked for, so callers may ignore a failed save.
 */
@Component
public class ViewStateStore {

    private static final Logger log = LoggerFactory.getLogger(ViewStateStore.class);

    /** What the palette and the start page need to describe a saved view without loading it. */
    public record SavedView(String id, String title, String surfaceId, String provider, String updatedAt) {
    }

    private record Document(String title, String provider, String updatedAt, Surface surface,
                            fi.otsonip.agentic.core.graph.ProcessGraph graph) {
    }

    private final Path root;
    private final ObjectMapper mapper = new ObjectMapper();

    public ViewStateStore(@Value("${agentic.data-dir:./data}") String dataDir) {
        this.root = Path.of(dataDir, "sessions");
    }

    public long save(String userId, String viewId, String title, String provider, Surface surface) {
        return save(userId, viewId, title, provider, surface, null);
    }

    /**
     * Saves the surface together with the graph it was drawn from. The graph is what lets a saved
     * view open in a fresh session with numbers and a diagram instead of "?" placeholders and
     * a placeholder. Returns the bytes written, so the ledger can count them.
     */
    public long save(String userId, String viewId, String title, String provider, Surface surface,
                     fi.otsonip.agentic.core.graph.ProcessGraph graph) {
        if (surface == null || surface.components().isEmpty()) {
            return 0L;
        }
        String user = safe(userId);
        String id = safe(viewId);
        Path dir = root.resolve(user);
        try {
            Files.createDirectories(dir);
            Path file = dir.resolve(id + ".json");
            Path tmp = dir.resolve(id + ".json.tmp");
            mapper.writeValue(tmp.toFile(), new Document(
                    title == null || title.isBlank() ? surface.surfaceId() : title,
                    provider, Instant.now().toString(), surface, graph));
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomic) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
            return Files.size(file);
        } catch (IOException e) {
            // Best effort by contract: losing a snapshot is better than failing the turn.
            log.warn("could not save view {} for {}: {}", viewId, userId, e.toString());
            return 0L;
        }
    }

    public Optional<Surface> surface(String userId, String viewId) {
        return read(userId, viewId).map(Document::surface);
    }

    /** The graph the view was drawn from, when it was saved with one. */
    public Optional<fi.otsonip.agentic.core.graph.ProcessGraph> graph(String userId, String viewId) {
        return read(userId, viewId).map(Document::graph).filter(java.util.Objects::nonNull);
    }

    public Optional<SavedView> view(String userId, String viewId) {
        return read(userId, viewId).map(d -> new SavedView(safe(viewId), d.title(), d.surface().surfaceId(),
                d.provider(), d.updatedAt()));
    }

    /** Newest first. Never throws: a directory that does not exist is simply an empty list. */
    public List<SavedView> list(String userId) {
        Path dir = root.resolve(safe(userId));
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        List<SavedView> out = new ArrayList<>();
        try (Stream<Path> files = Files.list(dir)) {
            files.filter(p -> p.getFileName().toString().endsWith(".json"))
                    .forEach(p -> {
                        String id = p.getFileName().toString().replace(".json", "");
                        read(userId, id).ifPresent(d -> out.add(new SavedView(id, d.title(),
                                d.surface().surfaceId(), d.provider(), d.updatedAt())));
                    });
        } catch (IOException e) {
            log.warn("could not list views for {}: {}", userId, e.toString());
            return List.of();
        }
        out.sort(Comparator.comparing(SavedView::updatedAt).reversed());
        return out;
    }

    public boolean delete(String userId, String viewId) {
        try {
            return Files.deleteIfExists(root.resolve(safe(userId)).resolve(safe(viewId) + ".json"));
        } catch (IOException e) {
            return false;
        }
    }

    private Optional<Document> read(String userId, String viewId) {
        Path file = root.resolve(safe(userId)).resolve(safe(viewId) + ".json");
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(mapper.readValue(file.toFile(), Document.class));
        } catch (IOException e) {
            log.warn("unreadable saved view {}: {}", file, e.toString());
            return Optional.empty();
        }
    }

    /** View ids become file names, so they may only contain characters that are safe everywhere. */
    private static String safe(String raw) {
        if (raw == null || raw.isBlank()) {
            return "untitled";
        }
        return raw.trim().replaceAll("[^A-Za-z0-9._-]", "_");
    }

    /** Exposed for the palette: the path layout is not an API, but tests need to know it exists. */
    Map<String, String> layout() {
        return Map.of("root", root.toAbsolutePath().toString());
    }
}
