package fi.otsonip.agentic.core.schedule;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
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
 * AT1: {@code jobs.json} — the schedule is a file a human can read and edit, not a bean.
 *
 * <p>Written the way every other store here writes: a temp file and an atomic move, so a crash
 * leaves either the old schedule or the new one. A schedule that is half-written is a schedule that
 * fires twice or not at all, and both are worse than a failed save.
 */
public final class JobStore {

    private static final Logger log = LoggerFactory.getLogger(JobStore.class);

    private final Path file;
    private final java.util.function.Supplier<Instant> clock;
    private final ObjectMapper mapper = new ObjectMapper();
    private final Map<String, Job> jobs = new LinkedHashMap<>();

    public JobStore(Path file) {
        this(file, Instant::now);
    }

    public JobStore(Path file, java.util.function.Supplier<Instant> clock) {
        this.file = file;
        this.clock = clock;
        load();
    }

    private void load() {
        if (!Files.exists(file)) {
            return;
        }
        try {
            Map<?, ?> root = mapper.readValue(file.toFile(), Map.class);
            Object list = root.get("jobs");
            if (list instanceof List<?> rows) {
                for (Object row : rows) {
                    Job job = fromMap((Map<?, ?>) row);
                    jobs.put(job.id(), job);
                }
            }
        } catch (IOException | RuntimeException e) {
            // A broken schedule must not take the process down with it; it must be visible.
            log.error("jobs.json could not be read ({}): {}", file, e.toString());
        }
    }

    public synchronized List<Job> all() {
        return new ArrayList<>(jobs.values());
    }

    public synchronized Optional<Job> get(String id) {
        return Optional.ofNullable(jobs.get(id));
    }

    /**
     * Adds or replaces a job definition, keeping its history unless the caller passes a new one.
     *
     * <p>A brand-new job is stamped with the instant it was added: that is the baseline its first due
     * slot is counted from, so adding a job does not fire a week of backlog and a restart does not
     * move the baseline.
     */
    public synchronized Job put(Job job) {
        Job existing = jobs.get(job.id());
        Instant baseline = job.lastScheduledAt() != null ? job.lastScheduledAt()
                : existing != null ? existing.lastScheduledAt() : clock.get();
        Job merged = new Job(job.id(), job.cron(), job.workflowId(), job.enabled(), job.missedPolicy(),
                baseline, existing == null ? 0 : existing.skippedRuns());
        jobs.put(merged.id(), merged);
        save();
        return merged;
    }

    /** Records that a slot has been dealt with, so a restart cannot deal with it again. */
    public synchronized Job fired(String id, Instant slot, int skipped) {
        Job job = jobs.get(id);
        if (job == null) {
            throw new IllegalArgumentException("unknown job: " + id);
        }
        Job next = job.firedAt(slot, skipped);
        jobs.put(id, next);
        save();
        return next;
    }

    /** Hand-mapped: an Instant is a string in this file, and Jackson needs a module to know that. */
    private static Map<String, Object> toMap(Job job) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", job.id());
        row.put("cron", job.cron());
        row.put("workflowId", job.workflowId());
        row.put("enabled", job.enabled());
        row.put("missedPolicy", job.missedPolicy().name());
        row.put("lastScheduledAt", job.lastScheduledAt() == null ? null : job.lastScheduledAt().toString());
        row.put("skippedRuns", job.skippedRuns());
        return row;
    }

    private static Job fromMap(Map<?, ?> row) {
        Object scheduled = row.get("lastScheduledAt");
        Object policy = row.get("missedPolicy");
        return new Job(
                String.valueOf(row.get("id")),
                String.valueOf(row.get("cron")),
                row.get("workflowId") == null ? "" : String.valueOf(row.get("workflowId")),
                !Boolean.FALSE.equals(row.get("enabled")),
                policy == null ? Job.MissedPolicy.RUN_LATEST : Job.MissedPolicy.valueOf(String.valueOf(policy)),
                scheduled == null ? null : Instant.parse(String.valueOf(scheduled)),
                row.get("skippedRuns") instanceof Number n ? n.intValue() : 0);
    }

    private void save() {
        Map<String, Object> root = new LinkedHashMap<>();
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Job job : all()) {
            rows.add(toMap(job));
        }
        root.put("jobs", rows);
        try {
            if (file.getParent() != null) {
                Files.createDirectories(file.getParent());
            }
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            mapper.writeValue(tmp.toFile(), root);
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomic) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            log.error("jobs.json could not be written: {}", e.toString());
        }
    }
}
