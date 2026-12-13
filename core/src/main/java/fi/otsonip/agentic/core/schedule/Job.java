package fi.otsonip.agentic.core.schedule;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;

/**
 * AT1: one scheduled job, and the only state it keeps — when it last fired and what was skipped.
 *
 * <p>{@code lastScheduledAt} is the <em>slot</em> that ran, not the wall-clock time it started in.
 * That distinction is the whole idempotency argument: a restart re-reads the same slot from disk,
 * sees it already fired, and does nothing — no matter how long the run took.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record Job(String id,
                  String cron,
                  String workflowId,
                  boolean enabled,
                  MissedPolicy missedPolicy,
                  Instant lastScheduledAt,
                  int skippedRuns) {

    public enum MissedPolicy {
        /** Fire the newest missed slot, record the rest as skipped. */
        RUN_LATEST,
        /** Do not fire a late slot at all; record it. */
        SKIP
    }

    public Job {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("job id is required");
        }
        if (cron == null || cron.isBlank()) {
            throw new IllegalArgumentException("job " + id + " has no cron expression");
        }
        CronExpression.parse(cron);           // fail at load, not at 03:00
        missedPolicy = missedPolicy == null ? MissedPolicy.RUN_LATEST : missedPolicy;
    }

    public Job firedAt(Instant slot, int skipped) {
        return new Job(id, cron, workflowId, enabled, missedPolicy, slot, skippedRuns + skipped);
    }

    public CronExpression expression() {
        return CronExpression.parse(cron);
    }
}
