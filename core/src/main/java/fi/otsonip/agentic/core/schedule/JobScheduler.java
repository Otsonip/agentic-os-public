package fi.otsonip.agentic.core.schedule;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * AT1: which jobs are due, and what to do about the ones that were missed.
 *
 * <p>The scheduler has no timer in it. It answers one question — "given the file and this instant,
 * what should fire?" — and the answer is a pure function of state, which is what makes "a run fires
 * once, and a restart does not duplicate it" testable without waiting for a clock.
 *
 * <p>Missed slots are handled by policy rather than by silence:
 *
 * <ul>
 *   <li>{@code RUN_LATEST} fires the newest missed slot and counts the older ones as skipped, because
 *       a daily job that was off for a week should not run seven times in a minute;</li>
 *   <li>{@code SKIP} fires nothing and records the misses, because some work is only meaningful at
 *       its time (a morning report at 17:00 is noise).</li>
 * </ul>
 */
public final class JobScheduler {

    private final JobStore store;
    private final ZoneId zone;

    public JobScheduler(JobStore store, ZoneId zone) {
        this.store = store;
        this.zone = zone;
    }

    public record Due(Job job, Instant slot, int skipped, boolean run) {
    }

    /** Every job whose newest slot is later than the slot it last handled. */
    public List<Due> due(Instant now) {
        List<Due> out = new ArrayList<>();
        for (Job job : store.all()) {
            if (!job.enabled()) {
                continue;
            }
            Optional<Slot> latest = latestSlot(job, now);
            if (latest.isEmpty()) {
                continue;
            }
            Slot slot = latest.get();
            boolean run = job.missedPolicy() == Job.MissedPolicy.RUN_LATEST || slot.missed() == 0;
            out.add(new Due(job, slot.slot(), slot.missed(), run));
        }
        return out;
    }

    /**
     * Records that a job's slot has been dealt with. Call this for {@code run = false} too: a skipped
     * slot that is not recorded comes back on the next tick, forever.
     */
    public Job settle(Due due) {
        return store.fired(due.job().id(), due.slot(), due.skipped());
    }

    private Optional<Slot> latestSlot(Job job, Instant now) {
        if (job.lastScheduledAt() == null) {
            // The store stamps a baseline when a job is added; without one there is nothing to count from.
            return Optional.empty();
        }
        Instant from = job.lastScheduledAt();
        CronExpression cron = job.expression();
        Instant cursor = from;
        Instant last = null;
        int missed = 0;
        Optional<Instant> next = cron.nextAfter(cursor, zone);
        while (next.isPresent() && !next.get().isAfter(now)) {
            last = next.get();
            missed++;
            next = cron.nextAfter(last, zone);
        }
        if (last == null) {
            return Optional.empty();
        }
        // The first slot after the previous run is the one that "counts"; the rest were missed.
        return Optional.of(new Slot(last, Math.max(0, missed - 1)));
    }

    private record Slot(Instant slot, int missed) {
    }
}
