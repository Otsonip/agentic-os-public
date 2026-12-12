package fi.otsonip.agentic.core.artifact;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * AT3: what a run produced, as files with a history instead of a string in a log.
 *
 * <p>Three rules, and they are the whole design:
 *
 * <ul>
 *   <li>an artifact is addressed by workflow and name, and every write of the same name makes a new
 *       version — a re-run must not silently overwrite yesterday's answer;</li>
 *   <li>the old version is never destroyed by a new one, because comparing them is the point;</li>
 *   <li>deleting removes the bytes but keeps the tombstone, so "this existed and was removed" is a
 *       fact the index can still tell.</li>
 * </ul>
 *
 * <p>Names are sanitised to a single path segment: an artifact name comes from a model, and a model
 * that writes {@code ../../etc/passwd} should produce a file called something harmless, not an
 * escape from the artifact directory.
 */
public final class ArtifactStore {

    private static final Logger log = LoggerFactory.getLogger(ArtifactStore.class);

    public record Artifact(String workflowId, String stepId, String name, int version,
                           long bytes, Instant createdAt, boolean deleted) {
        public String key() {
            return workflowId + "/" + name;
        }
    }

    private final Path root;
    private final Path index;
    private final ObjectMapper mapper = new ObjectMapper();
    private final Map<String, Artifact> latest = new LinkedHashMap<>();
    private final Map<String, List<Integer>> versions = new LinkedHashMap<>();

    public ArtifactStore(Path root) {
        this.root = root;
        this.index = root.resolve("index.json");
        load();
    }

    /** Writes a new version and returns it. */
    public synchronized Artifact put(String workflowId, String stepId, String name, String content) {
        String safe = sanitise(name);
        String key = workflowId + "/" + safe;
        int version = versions.computeIfAbsent(key, k -> new ArrayList<>()).stream()
                .mapToInt(Integer::intValue).max().orElse(0) + 1;
        byte[] bytes = (content == null ? "" : content).getBytes(StandardCharsets.UTF_8);
        Path file = fileOf(workflowId, safe, version);
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.write(tmp, bytes);
            move(tmp, file);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException("artifact could not be written: " + key, e);
        }
        versions.get(key).add(version);
        Artifact artifact = new Artifact(workflowId, stepId, safe, version, bytes.length, Instant.now(), false);
        latest.put(key, artifact);
        save();
        return artifact;
    }

    /** The newest version of an artifact, tombstones included (they say why it is not readable). */
    public synchronized Optional<Artifact> latest(String workflowId, String name) {
        return Optional.ofNullable(latest.get(workflowId + "/" + sanitise(name)));
    }

    public synchronized List<Artifact> list(String workflowId) {
        List<Artifact> out = new ArrayList<>();
        for (Artifact a : latest.values()) {
            if (a.workflowId().equals(workflowId)) {
                out.add(a);
            }
        }
        return out;
    }

    /** Every workflow that has at least one artifact, in the order they were first seen. */
    public synchronized List<String> workflows() {
        java.util.LinkedHashSet<String> ids = new java.util.LinkedHashSet<>();
        for (Artifact a : latest.values()) {
            ids.add(a.workflowId());
        }
        return List.copyOf(ids);
    }

    public synchronized List<Integer> versions(String workflowId, String name) {
        return List.copyOf(versions.getOrDefault(workflowId + "/" + sanitise(name), List.of()));
    }

    /** Reads a specific version's bytes; empty for a tombstone. */
    public synchronized Optional<String> read(String workflowId, String name, int version) {
        Path file = fileOf(workflowId, sanitise(name), version);
        if (!Files.exists(file)) {
            return Optional.empty();
        }
        try {
            return Optional.of(Files.readString(file, StandardCharsets.UTF_8));
        } catch (IOException e) {
            log.warn("artifact {} v{} could not be read: {}", name, version, e.toString());
            return Optional.empty();
        }
    }

    /**
     * Removes the bytes of every version and leaves a tombstone. A delete that erased the record
     * would make "the run produced this and a human removed it" indistinguishable from "never
     * produced".
     */
    public synchronized boolean delete(String workflowId, String name) {
        String safe = sanitise(name);
        String key = workflowId + "/" + safe;
        Artifact current = latest.get(key);
        if (current == null || current.deleted()) {
            return false;
        }
        for (int version : versions.getOrDefault(key, List.of())) {
            try {
                Files.deleteIfExists(fileOf(workflowId, safe, version));
            } catch (IOException e) {
                log.warn("artifact file {}/v{} could not be removed: {}", key, version, e.toString());
            }
        }
        latest.put(key, new Artifact(current.workflowId(), current.stepId(), current.name(),
                current.version(), 0, current.createdAt(), true));
        save();
        return true;
    }

    // ---- paths and the index --------------------------------------------------------------------

    static String sanitise(String name) {
        String cleaned = name == null ? "" : name.replaceAll("[^A-Za-z0-9._-]", "_");
        cleaned = cleaned.replace("..", "_");
        // Collapse the debris a rejected name leaves behind: '', '..', '/' all become one '_'.
        cleaned = cleaned.replaceAll("_+", "_").replaceAll("^_+", "");
        if (cleaned.isBlank() || cleaned.equals(".") || cleaned.equals("_")) {
            cleaned = "artifact";
        }
        return cleaned;
    }

    private Path fileOf(String workflowId, String safeName, int version) {
        return root.resolve(sanitise(workflowId)).resolve(safeName).resolve("v" + version + ".md");
    }

    private void move(Path tmp, Path target) throws IOException {
        try {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException atomic) {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private void load() {
        if (!Files.exists(index)) {
            return;
        }
        try {
            Map<?, ?> rootDoc = mapper.readValue(index.toFile(), Map.class);
            if (rootDoc.get("artifacts") instanceof List<?> rows) {
                for (Object row : rows) {
                    Map<?, ?> m = (Map<?, ?>) row;
                    Artifact artifact = new Artifact(
                            String.valueOf(m.get("workflowId")),
                            String.valueOf(m.get("stepId")),
                            String.valueOf(m.get("name")),
                            m.get("version") instanceof Number n ? n.intValue() : 1,
                            m.get("bytes") instanceof Number n ? n.longValue() : 0,
                            Instant.parse(String.valueOf(m.get("createdAt"))),
                            Boolean.TRUE.equals(m.get("deleted")));
                    latest.put(artifact.key(), artifact);
                    int version = artifact.version();
                    versions.computeIfAbsent(artifact.key(), k -> new ArrayList<>()).add(version);
                }
            }
        } catch (IOException | RuntimeException e) {
            log.error("artifact index could not be read ({}): {}", index, e.toString());
        }
    }

    private void save() {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Artifact a : latest.values()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("workflowId", a.workflowId());
            row.put("stepId", a.stepId());
            row.put("name", a.name());
            row.put("version", a.version());
            row.put("bytes", a.bytes());
            row.put("createdAt", a.createdAt().toString());
            row.put("deleted", a.deleted());
            rows.add(row);
        }
        try {
            Files.createDirectories(root);
            Path tmp = index.resolveSibling("index.json.tmp");
            mapper.writeValue(tmp.toFile(), Map.of("artifacts", rows));
            move(tmp, index);
        } catch (IOException e) {
            log.error("artifact index could not be written: {}", e.toString());
        }
    }
}
