package fi.otsonip.agentic.app.report;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Where a report goes when someone decides to work on it.
 *
 * <p>The two halves of a report's life are different: {@link ReportStore} keeps the evidence, this
 * keeps the decision. Opening a report writes a short markdown brief — the thing a person or an agent
 * actually needs to start — and records the item, so the same report cannot be opened twice and the
 * queue can be read without parsing prose.
 */
public class WorkQueue {

    private static final Logger log = LoggerFactory.getLogger(WorkQueue.class);

    public record Item(String id, String reportId, String title, String kind, String status,
                       String brief, Instant createdAt) {
    }

    private final Path dir;
    private final Path file;
    private final ObjectMapper mapper = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    /**
     * Wired as a bean in {@link ReportsController.StoreConfig}, not by component scan: two
     * constructors (one taking a directory for tests) leave Spring guessing, and it guesses wrong.
     */
    public WorkQueue(String dataDir) {
        this(Path.of(dataDir, "work"));
    }

    public WorkQueue(Path dir) {
        this.dir = dir;
        this.file = dir.resolve("queue.json");
    }

    public Path directory() {
        return dir;
    }

    /** Opening is idempotent: the second click returns the first item instead of a second brief. */
    public Item open(Report report) {
        for (Item item : list()) {
            if (item.reportId().equals(report.id())) {
                return item;
            }
        }
        try {
            Files.createDirectories(dir);
            Path brief = dir.resolve(report.id() + ".md");
            Files.writeString(brief, brief(report));
            Item item = new Item("work-" + report.id().substring(4), report.id(), report.title(),
                    report.kind(), "open", brief.getFileName().toString(), Instant.now());
            List<Item> items = new ArrayList<>(list());
            items.add(item);
            Map<String, Object> root = new LinkedHashMap<>();
            root.put("items", items);
            mapper.writerWithDefaultPrettyPrinter().writeValue(file.toFile(), root);
            log.info("work opened from {}: {}", report.id(), item.id());
            return item;
        } catch (IOException e) {
            throw new IllegalStateException("could not open work: " + e.getMessage(), e);
        }
    }

    public List<Item> list() {
        if (!Files.isRegularFile(file)) {
            return List.of();
        }
        try {
            var root = mapper.readTree(file.toFile());
            List<Item> out = new ArrayList<>();
            for (var node : root.path("items")) {
                out.add(new Item(node.path("id").asText(), node.path("reportId").asText(),
                        node.path("title").asText(), node.path("kind").asText(),
                        node.path("status").asText(), node.path("brief").asText(),
                        Instant.parse(node.path("createdAt").asText("1970-01-01T00:00:00Z"))));
            }
            return out;
        } catch (IOException e) {
            log.warn("work queue unreadable: {}", e.toString());
            return List.of();
        }
    }

    public Optional<Item> forReport(String reportId) {
        return list().stream().filter(i -> i.reportId().equals(reportId)).findFirst();
    }

    /** The brief: enough to reproduce, and short enough to read before starting. */
    static String brief(Report r) {
        StringBuilder b = new StringBuilder();
        b.append("# ").append(r.title() == null ? "(no title)" : r.title()).append('\n').append('\n');
        b.append("- kind: ").append(r.kind()).append('\n');
        b.append("- from: ").append(r.source()).append('\n');
        b.append("- report: ").append(r.id()).append('\n');
        if (r.area() != null) {
            b.append("- area: ").append(r.area()).append('\n');
        }
        if (r.build() != null) {
            b.append("- build: ").append(r.build().gitSha()).append(' ').append(r.build().version()).append('\n');
        }
        if (r.route() != null) {
            b.append("- route: ").append(r.route()).append('\n');
        }
        if (r.viewport() != null) {
            b.append("- viewport: ").append(r.viewport().w()).append('x').append(r.viewport().h()).append('\n');
        }
        b.append('\n');
        if (r.body() != null && !r.body().isBlank()) {
            b.append("## What was said\n\n").append(r.body()).append("\n\n");
        }
        if (r.run() != null) {
            b.append("## Run\n\n");
            b.append("- session: ").append(nullSafe(r.run().sessionId())).append('\n');
            b.append("- graph: ").append(nullSafe(r.run().graphId())).append('\n');
            b.append("- surface: ").append(nullSafe(r.run().surfaceId())).append('\n');
            if (r.run().lastUserMessage() != null) {
                b.append("- asked: \"").append(r.run().lastUserMessage()).append("\"\n");
            }
            b.append('\n');
        }
        if (r.repro() != null && !r.repro().isEmpty()) {
            b.append("## Reproduce\n\n");
            int n = 1;
            for (String step : r.repro()) {
                b.append(n++).append(". ").append(step).append('\n');
            }
            b.append('\n');
        }
        if (r.trace() != null && !r.trace().isEmpty()) {
            b.append("## Tool trace\n\n");
            for (Report.Step s : r.trace()) {
                b.append("- `").append(s.name()).append("` ").append(s.ok() ? "ok" : "FAILED")
                        .append(" (").append(s.ms()).append(" ms)\n");
            }
            b.append('\n');
        }
        if (r.shot() != null) {
            b.append("Screenshot: `data/reports/").append(r.shot()).append("`\n");
        }
        return b.toString();
    }

    private static String nullSafe(String v) {
        return v == null || v.isBlank() ? "—" : v;
    }
}
