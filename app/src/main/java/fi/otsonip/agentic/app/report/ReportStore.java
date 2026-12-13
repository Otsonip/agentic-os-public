package fi.otsonip.agentic.app.report;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Reports on disk: one JSON, optionally one PNG, named by the same id.
 *
 * <p>Disk is the store because a report has to survive a restart and be readable with `cat` — a
 * report you can only see through the app it is complaining about is not much use. The id carries
 * the date so that a folder sorted by name is also sorted by time, and the sequence within a day is
 * four digits so that a bug report is easy to quote out loud.
 */
public final class ReportStore {

    private static final Logger log = LoggerFactory.getLogger(ReportStore.class);
    private static final DateTimeFormatter DAY =
            DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneOffset.UTC);
    /** 8 MB: a full screenshot is a few hundred kB, so anything this size is not a screenshot. */
    public static final int MAX_SHOT_BYTES = 8 * 1024 * 1024;

    private final Path dir;
    private final ObjectMapper mapper;
    /**
     * W1.4: the agent's draft, held in memory and never written.
     *
     * <p>A draft that is not on disk cannot be mistaken for a filed report, cannot survive the approval
     * step by accident, and cannot fill the queue. It exists only so the dialog can prefill a form the
     * person is about to read.
     */
    private volatile java.util.Map<String, Object> draft;

    public ReportStore(String dataDir) {
        this(Path.of(dataDir, "reports"));
    }

    public ReportStore(Path dir) {
        this.dir = dir;
        this.mapper = new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    }

    /** Remembers the latest draft for the dialog; returns it unchanged. */
    public java.util.Map<String, Object> putDraft(java.util.Map<String, Object> draft) {
        this.draft = draft == null ? null : java.util.Map.copyOf(draft);
        return this.draft == null ? java.util.Map.of() : this.draft;
    }

    /** The latest draft, if the agent has proposed one since the last filing. */
    public java.util.Optional<java.util.Map<String, Object>> draft() {
        return java.util.Optional.ofNullable(draft);
    }

    /** Called when a report is filed (or the person dismisses the draft): nothing lingers. */
    public void clearDraft() {
        this.draft = null;
    }

    public Path directory() {
        return dir;
    }

    /**
     * Stores a report and its optional screenshot.
     *
     * @throws IllegalArgumentException when the report is not storable, with every reason listed —
     *                                  a client gets all of them at once instead of one per attempt
     */
    public Report save(Report draft, byte[] png) {
        List<String> problems = draft.problems();
        if (png != null) {
            if (png.length == 0) {
                problems.add("screenshot is empty");
            } else if (png.length > MAX_SHOT_BYTES) {
                problems.add("screenshot is larger than " + (MAX_SHOT_BYTES / 1024 / 1024) + " MB");
            } else if (!isPng(png)) {
                problems.add("screenshot is not a PNG");
            }
        }
        if (!problems.isEmpty()) {
            throw new IllegalArgumentException(String.join("; ", problems));
        }
        try {
            Files.createDirectories(dir);
            Instant now = draft.createdAt() == null ? Instant.now() : draft.createdAt();
            String id = nextId(now);
            String shotName = png == null ? null : id + ".png";
            Report stored = draft.withId(id, now, shotName);
            if (png != null) {
                Files.write(dir.resolve(shotName), png);
            }
            mapper.writerWithDefaultPrettyPrinter().writeValue(json(id).toFile(), stored);
            log.info("report stored: {} ({} from {})", id, stored.kind(), stored.source());
            return stored;
        } catch (IOException e) {
            throw new IllegalStateException("could not store the report: " + e.getMessage(), e);
        }
    }

    public List<Report> list() {
        List<Report> out = new ArrayList<>();
        if (!Files.isDirectory(dir)) {
            return out;
        }
        try (DirectoryStream<Path> files = Files.newDirectoryStream(dir, "rpt-*.json")) {
            for (Path file : files) {
                read(file).ifPresent(out::add);
            }
        } catch (IOException e) {
            log.warn("reports could not be listed: {}", e.toString());
        }
        out.sort(Comparator.comparing(Report::createdAt,
                Comparator.nullsLast(Comparator.naturalOrder())).reversed());
        return out;
    }

    public Optional<Report> find(String id) {
        if (id == null || !id.matches("rpt-[0-9]{4}-[0-9]{2}-[0-9]{2}-[0-9]{4}")) {
            return Optional.empty();
        }
        return read(json(id));
    }

    /** The screenshot bytes, or empty when the report has none. */
    public Optional<byte[]> shot(String id) {
        Optional<Report> report = find(id);
        if (report.isEmpty() || report.get().shot() == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(Files.readAllBytes(dir.resolve(report.get().shot())));
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    private Optional<Report> read(Path file) {
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        try {
            return Optional.of(mapper.readValue(file.toFile(), Report.class));
        } catch (IOException e) {
            log.warn("report {} unreadable: {}", file.getFileName(), e.toString());
            return Optional.empty();
        }
    }

    private Path json(String id) {
        return dir.resolve(id + ".json");
    }

    /** {@code rpt-2026-12-06-0001}, then 0002 — the first free number for the day. */
    private String nextId(Instant when) {
        String day = DAY.format(when);
        for (int n = 1; n < 10000; n++) {
            String id = "rpt-" + day + "-" + String.format("%04d", n);
            if (!Files.exists(json(id))) {
                return id;
            }
        }
        throw new IllegalStateException("more than 9999 reports on " + day);
    }

    /** PNG signature, so a file called .png that is not one never becomes a "screenshot". */
    static boolean isPng(byte[] bytes) {
        return bytes.length > 8
                && (bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G'
                && (bytes[4] & 0xFF) == 0x0D && (bytes[5] & 0xFF) == 0x0A
                && (bytes[6] & 0xFF) == 0x1A && (bytes[7] & 0xFF) == 0x0A;
    }
}
