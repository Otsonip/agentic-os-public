package fi.otsonip.agentic.core.sandbox;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The only honest way to add something to a pre-baked image: ask, approve, rebuild.
 *
 * <p>Pre-baked dependencies are the right default (deterministic builds, no supply-chain hole at run
 * time), but they rot if the only way to change them is "someone remembers to edit the Dockerfile". This
 * is the request path: the agent writes a <b>request</b> — package, version, reason — it waits in a queue
 * until a person approves it, and only an approval appends to {@code sandbox/deps.lock}, which is what the
 * image build consumes.
 *
 * <p>Three states, never merged: <i>requested</i> (data), <i>approved</i> (a lockfile line), <i>installed</i>
 * (a rebuilt image). The tool has no way to jump to the third, which is the whole point — a sandbox that
 * can install its own dependencies can install anything.
 */
public final class SandboxDeps {

    public enum State {
        PENDING, APPROVED, REJECTED
    }

    public record Request(String id, String packageName, String version, String reason, String requestedBy,
                          Instant at, State state, Instant decidedAt, String decidedBy) {
    }

    private final Path queueFile;
    private final Path lockFile;
    private final ObjectMapper mapper = new ObjectMapper();

    public SandboxDeps(Path queueFile, Path lockFile) {
        this.queueFile = queueFile;
        this.lockFile = lockFile;
    }

    /** Records a request. Nothing is installed; nothing is written to the lockfile. */
    public synchronized Request request(String packageName, String version, String reason, String by)
            throws IOException {
        if (packageName == null || packageName.isBlank()) {
            throw new IllegalArgumentException("package is required");
        }
        List<Request> all = new ArrayList<>(all());
        Request r = new Request(UUID.randomUUID().toString().substring(0, 8), packageName.trim(),
                version == null || version.isBlank() ? "latest" : version.trim(),
                reason == null ? "" : reason.trim(), by == null ? "agent" : by, Instant.now(),
                State.PENDING, null, null);
        all.add(r);
        write(all);
        return r;
    }

    /** A human decision. Approval is the only path that touches the lockfile. */
    public synchronized Optional<Request> decide(String id, boolean approve, String by) throws IOException {
        List<Request> all = new ArrayList<>(all());
        List<Request> next = new ArrayList<>();
        Request decided = null;
        for (Request r : all) {
            if (r.id().equals(id) && r.state() == State.PENDING) {
                decided = new Request(r.id(), r.packageName(), r.version(), r.reason(), r.requestedBy(),
                        r.at(), approve ? State.APPROVED : State.REJECTED, Instant.now(),
                        by == null ? "human" : by);
                next.add(decided);
            } else {
                next.add(r);
            }
        }
        if (decided == null) {
            return Optional.empty();
        }
        write(next);
        if (approve) {
            appendToLock(decided);
        }
        return Optional.of(decided);
    }

    public List<Request> all() {
        if (!Files.isRegularFile(queueFile)) {
            return List.of();
        }
        try {
            JsonNode root = mapper.readTree(Files.readString(queueFile, StandardCharsets.UTF_8));
            List<Request> out = new ArrayList<>();
            for (JsonNode n : root.path("requests")) {
                out.add(new Request(n.path("id").asText(""), n.path("package").asText(""),
                        n.path("version").asText(""), n.path("reason").asText(""),
                        n.path("requestedBy").asText(""), instant(n.path("at").asText("")),
                        state(n.path("state").asText("")), instant(n.path("decidedAt").asText("")),
                        n.path("decidedBy").asText("")));
            }
            return out;
        } catch (IOException | RuntimeException e) {
            return List.of();
        }
    }

    /** The lockfile lines the image build reads. Plain text on purpose: a Dockerfile can COPY it. */
    public List<String> lockLines() {
        if (!Files.isRegularFile(lockFile)) {
            return List.of();
        }
        try {
            return Files.readAllLines(lockFile, StandardCharsets.UTF_8).stream()
                    .map(String::trim).filter(l -> !l.isEmpty() && !l.startsWith("#")).toList();
        } catch (IOException e) {
            return List.of();
        }
    }

    private void appendToLock(Request r) throws IOException {
        if (Files.isRegularFile(lockFile)) {
            for (String line : lockLines()) {
                if (line.equals(r.packageName() + "==" + r.version())) {
                    return;   // already locked: an approval twice is not a second install
                }
            }
        }
        if (lockFile.getParent() != null) {
            Files.createDirectories(lockFile.getParent());
        }
        String header = Files.isRegularFile(lockFile) ? "" : "# sandbox dependencies — one per line, "
                + "consumed by the image build\n";
        Files.writeString(lockFile, header + r.packageName() + "==" + r.version() + System.lineSeparator(),
                StandardCharsets.UTF_8, java.nio.file.StandardOpenOption.CREATE,
                java.nio.file.StandardOpenOption.APPEND);
    }

    private void write(List<Request> all) throws IOException {
        ObjectNode root = mapper.createObjectNode();
        ArrayNode array = root.putArray("requests");
        for (Request r : all) {
            ObjectNode n = array.addObject();
            n.put("id", r.id());
            n.put("package", r.packageName());
            n.put("version", r.version());
            n.put("reason", r.reason());
            n.put("requestedBy", r.requestedBy());
            n.put("at", r.at() == null ? "" : r.at().toString());
            n.put("state", r.state().name().toLowerCase());
            n.put("decidedAt", r.decidedAt() == null ? "" : r.decidedAt().toString());
            n.put("decidedBy", r.decidedBy());
        }
        if (queueFile.getParent() != null) {
            Files.createDirectories(queueFile.getParent());
        }
        Path tmp = queueFile.resolveSibling(queueFile.getFileName() + ".tmp");
        Files.writeString(tmp, mapper.writerWithDefaultPrettyPrinter().writeValueAsString(root),
                StandardCharsets.UTF_8);
        Files.move(tmp, queueFile, StandardCopyOption.REPLACE_EXISTING);
    }

    private static State state(String s) {
        return switch (s == null ? "" : s.trim().toLowerCase()) {
            case "approved" -> State.APPROVED;
            case "rejected" -> State.REJECTED;
            default -> State.PENDING;
        };
    }

    private static Instant instant(String s) {
        try {
            return s == null || s.isBlank() ? null : Instant.parse(s.trim());
        } catch (RuntimeException e) {
            return null;
        }
    }
}
