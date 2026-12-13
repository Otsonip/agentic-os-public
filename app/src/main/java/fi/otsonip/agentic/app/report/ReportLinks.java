package fi.otsonip.agentic.app.report;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Which features a request produced, kept next to the report rather than inside the register.
 *
 * <p>The decision (PLAN 2026-12-07) was that the link lives on the report side: a report has an id, an
 * author and a timestamp, while `docs/FEATURES.md` must stay free of runtime data so that the document
 * gate remains a hermetic test. A sidecar file gives that without touching the report schema or
 * migrating anything written before today.
 */
public final class ReportLinks {

    private static final Pattern FEATURE = Pattern.compile("FR-\\d{4}");
    private final Path dir;
    private final ObjectMapper mapper = new ObjectMapper();

    public ReportLinks(Path reportsDir) {
        this.dir = reportsDir;
    }

    /** Adds a feature to a report. Idempotent: linking twice is not two links. */
    public synchronized List<String> add(String reportId, String feature) throws IOException {
        if (reportId == null || reportId.isBlank()) {
            throw new IllegalArgumentException("report id is required");
        }
        if (feature == null || !FEATURE.matcher(feature.trim()).matches()) {
            throw new IllegalArgumentException("not a feature id: " + feature);
        }
        Set<String> links = new LinkedHashSet<>(list(reportId));
        links.add(feature.trim());
        write(reportId, links);
        return List.copyOf(links);
    }

    public synchronized List<String> list(String reportId) {
        Path file = file(reportId);
        if (reportId == null || !Files.isRegularFile(file)) {
            return List.of();
        }
        try {
            var root = mapper.readTree(Files.readString(file, StandardCharsets.UTF_8));
            List<String> out = new ArrayList<>();
            root.path("features").forEach(n -> out.add(n.asText()));
            return List.copyOf(out);
        } catch (IOException | RuntimeException e) {
            return List.of();
        }
    }

    private void write(String reportId, Set<String> links) throws IOException {
        Files.createDirectories(dir);
        ObjectNode root = mapper.createObjectNode();
        root.put("report", reportId);
        root.put("updatedAt", Instant.now().toString());
        ArrayNode features = root.putArray("features");
        links.forEach(features::add);
        Files.writeString(file(reportId), mapper.writerWithDefaultPrettyPrinter().writeValueAsString(root),
                StandardCharsets.UTF_8);
    }

    private Path file(String reportId) {
        return dir.resolve(reportId.replaceAll("[^A-Za-z0-9._-]", "_") + ".links.json");
    }
}
