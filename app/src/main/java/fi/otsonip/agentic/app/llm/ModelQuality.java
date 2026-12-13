package fi.otsonip.agentic.app.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What the probes found, stored as one small file next to the catalog.
 *
 * <p>The catalog says what a model <em>claims</em>; this file says what it <em>did</em>. Keeping the
 * two apart matters: the catalog comes from the provider and changes monthly, the measurements come
 * from us and change when we re-probe. A missing file is not an error — it means "nobody has
 * measured these yet", and the old ordering stands.
 */
public final class ModelQuality {

    private static final Logger log = LoggerFactory.getLogger(ModelQuality.class);

    public record Entry(String model, ModelProbe.Verdict verdict, long latencyMs, String checkedAt,
                        List<String> notes) {
    }

    private final List<Entry> entries;
    private final Instant loadedAt;

    private ModelQuality(List<Entry> entries, Instant loadedAt) {
        this.entries = List.copyOf(entries);
        this.loadedAt = loadedAt;
    }

    public static ModelQuality empty() {
        return new ModelQuality(List.of(), Instant.EPOCH);
    }

    public static ModelQuality load(Path file) {
        if (file == null || !Files.exists(file)) {
            return empty();
        }
        try {
            ObjectMapper mapper = new ObjectMapper();
            JsonNode root = mapper.readTree(file.toFile());
            List<Entry> out = new ArrayList<>();
            for (JsonNode m : root.path("models")) {
                List<String> notes = new ArrayList<>();
                for (JsonNode n : m.path("notes")) {
                    notes.add(n.asText());
                }
                out.add(new Entry(m.path("model").asText(""),
                        ModelProbe.Verdict.valueOf(m.path("verdict").asText("DEAD")),
                        m.path("latencyMs").asLong(0), m.path("checkedAt").asText(""), notes));
            }
            return new ModelQuality(out, Files.getLastModifiedTime(file).toInstant());
        } catch (IOException | IllegalArgumentException e) {
            log.warn("model quality report unreadable ({}), ignoring it", e.toString());
            return empty();
        }
    }

    public static void write(Path file, List<ModelProbe.Result> results) throws IOException {
        ObjectMapper mapper = new ObjectMapper();
        String checkedAt = Instant.now().toString();
        List<Map<String, Object>> rows = new ArrayList<>();
        for (ModelProbe.Result r : results) {
            Map<String, Object> row = new LinkedHashMap<>(r.toMap());
            row.put("checkedAt", checkedAt);
            rows.add(row);
        }
        Files.createDirectories(file.getParent());
        mapper.writerWithDefaultPrettyPrinter().writeValue(file.toFile(),
                Map.of("checkedAt", checkedAt, "models", rows));
    }

    public boolean isEmpty() {
        return entries.isEmpty();
    }

    public Instant loadedAt() {
        return loadedAt;
    }

    /** Newest measurement in the report. */
    public Instant measuredAt() {
        Instant newest = Instant.EPOCH;
        for (Entry e : entries) {
            try {
                Instant t = Instant.parse(e.checkedAt());
                if (t.isAfter(newest)) {
                    newest = t;
                }
            } catch (RuntimeException ignored) {
                // an unparsable timestamp is simply not evidence of freshness
            }
        }
        return newest;
    }

    /**
     * Old measurements are advice, not law: a model can come back from the dead, and a report from
     * last week must not keep a working model out of the chain forever.
     */
    public boolean isFresh(java.time.Duration maxAge) {
        return !entries.isEmpty() && measuredAt().plus(maxAge).isAfter(Instant.now());
    }

    public List<Entry> entries() {
        return entries;
    }

    public ModelProbe.Verdict verdictOf(String model) {
        for (Entry e : entries) {
            if (e.model().equals(model)) {
                return e.verdict();
            }
        }
        return null;
    }

    /**
     * Order for a build chain: measured-good first (fastest first), then unmeasured, then flaky.
     * Text-only and dead models are not candidates for a chain whose whole purpose is tool calls.
     */
    public List<String> rankForTools(List<String> models) {
        if (isEmpty()) {
            return models;
        }
        List<String> ready = new ArrayList<>();
        List<String> unknown = new ArrayList<>();
        List<String> flaky = new ArrayList<>();
        for (String id : models) {
            ModelProbe.Verdict v = verdictOf(id);
            if (v == null) {
                unknown.add(id);
            } else if (v == ModelProbe.Verdict.TOOL_READY) {
                ready.add(id);
            } else if (v == ModelProbe.Verdict.FLAKY) {
                flaky.add(id);
            }
            // TEXT_ONLY and DEAD are deliberately dropped: a build turn needs a call, not prose.
        }
        ready.sort(Comparator.comparingLong(this::latencyOf));
        List<String> out = new ArrayList<>(ready);
        out.addAll(unknown);
        out.addAll(flaky);
        return out;
    }

    /** Order for a conversation: the best prose first, tool-capable models after them. */
    public List<String> rankForTalk(List<String> models) {
        if (isEmpty()) {
            return models;
        }
        List<String> prose = new ArrayList<>();
        List<String> ready = new ArrayList<>();
        List<String> unknown = new ArrayList<>();
        for (String id : models) {
            ModelProbe.Verdict v = verdictOf(id);
            if (v == ModelProbe.Verdict.TEXT_ONLY) {
                prose.add(id);
            } else if (v == ModelProbe.Verdict.TOOL_READY) {
                ready.add(id);
            } else if (v == null) {
                unknown.add(id);
            }
        }
        prose.sort(Comparator.comparingLong(this::latencyOf));
        ready.sort(Comparator.comparingLong(this::latencyOf));
        List<String> out = new ArrayList<>(prose);
        out.addAll(ready);
        out.addAll(unknown);
        return out;
    }

    private long latencyOf(String model) {
        for (Entry e : entries) {
            if (e.model().equals(model)) {
                return e.latencyMs();
            }
        }
        return Long.MAX_VALUE;
    }
}
