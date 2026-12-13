package fi.otsonip.agentic.core.schedule;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AT1's three promises, each as a test: a slot fires once, a restart does not duplicate it, and a
 * missed slot is recorded instead of silently disappearing.
 */
class JobSchedulerTest {

    private static final ZoneId ZONE = ZoneId.of("Europe/Helsinki");

    @TempDir
    Path dir;

    private final AtomicReference<Instant> now = new AtomicReference<>(
            LocalDateTime.of(2026, 12, 6, 10, 20).atZone(ZONE).toInstant());

    private JobStore store() {
        return new JobStore(dir.resolve("jobs.json"), now::get);
    }

    private Job hourly(String id, Job.MissedPolicy policy) {
        return new Job(id, "0 * * * *", "agentic-os-build", true, policy, null, 0);
    }

    private Instant at(int hour, int minute) {
        return LocalDateTime.of(2026, 12, 6, hour, minute).atZone(ZONE).toInstant();
    }

    @Test
    void aSlotFiresOnceAndThenNotAgain() {
        JobStore store = store();
        store.put(hourly("h", Job.MissedPolicy.RUN_LATEST));
        JobScheduler scheduler = new JobScheduler(store, ZONE);

        now.set(at(11, 5));
        List<JobScheduler.Due> due = scheduler.due(now.get());
        assertEquals(1, due.size(), "the 11:00 slot is due: " + due);
        assertEquals(at(11, 0), due.get(0).slot());
        assertEquals(0, due.get(0).skipped());
        assertTrue(due.get(0).run());

        scheduler.settle(due.get(0));
        assertTrue(scheduler.due(now.get()).isEmpty(), "a settled slot does not fire twice");
    }

    @Test
    void aRestartDoesNotDuplicateTheRun() {
        JobStore before = store();
        before.put(hourly("h", Job.MissedPolicy.RUN_LATEST));
        JobScheduler scheduler = new JobScheduler(before, ZONE);
        now.set(at(11, 5));
        scheduler.settle(scheduler.due(now.get()).get(0));

        // A restart: new store, new scheduler, same file.
        JobStore afterRestart = store();
        JobScheduler again = new JobScheduler(afterRestart, ZONE);

        assertTrue(again.due(now.get()).isEmpty(), "the slot is on disk, so the restart knows it ran");
        assertEquals(at(11, 0), afterRestart.get("h").orElseThrow().lastScheduledAt());
    }

    @Test
    void missedSlotsAreCountedAndOnlyTheNewestRuns() {
        JobStore store = store();
        store.put(hourly("h", Job.MissedPolicy.RUN_LATEST));
        JobScheduler scheduler = new JobScheduler(store, ZONE);

        now.set(at(14, 5));   // 11:00, 12:00, 13:00, 14:00 since the baseline at 10:20
        JobScheduler.Due due = scheduler.due(now.get()).get(0);

        assertEquals(at(14, 0), due.slot(), "the newest slot is the one that runs");
        assertEquals(3, due.skipped(), "the older three are recorded, not run: " + due);
        assertTrue(due.run());

        Job settled = scheduler.settle(due);
        assertEquals(3, settled.skippedRuns(), "the skip count survives in the file");
    }

    @Test
    void aSkipPolicyRunsOnTimeButNotLate() {
        JobStore store = store();
        store.put(hourly("h", Job.MissedPolicy.SKIP));
        JobScheduler scheduler = new JobScheduler(store, ZONE);

        now.set(at(11, 5));       // exactly one slot since the baseline: on time
        JobScheduler.Due onTime = scheduler.due(now.get()).get(0);
        assertTrue(onTime.run(), "SKIP is about late slots, not about never running");

        scheduler.settle(onTime);
        now.set(at(15, 5));       // four hours later: the 12:00-15:00 slots were missed
        JobScheduler.Due late = scheduler.due(now.get()).get(0);

        assertFalse(late.run(), "a missed slot is not run at all under SKIP: " + late);
        assertEquals(3, late.skipped());
        Job settled = scheduler.settle(late);
        assertEquals(3, settled.skippedRuns(), "only the three missed slots count; the on-time run was not a skip");
        assertTrue(scheduler.due(now.get()).isEmpty(), "and it is not offered again");
    }

    @Test
    void aBrandNewJobWaitsForItsNextSlotInsteadOfBackfilling() {
        JobStore store = store();
        store.put(hourly("h", Job.MissedPolicy.RUN_LATEST));   // baseline = now = 10:20
        JobScheduler scheduler = new JobScheduler(store, ZONE);

        assertTrue(scheduler.due(now.get()).isEmpty(), "the 10:00 slot predates the job");

        now.set(at(11, 1));
        assertEquals(1, scheduler.due(now.get()).size(), "and the next slot fires normally");
    }

    @Test
    void theScheduleSurvivesAsAFileAHumanCanRead() throws Exception {
        JobStore store = store();
        store.put(hourly("morning", Job.MissedPolicy.RUN_LATEST));

        String json = java.nio.file.Files.readString(dir.resolve("jobs.json"));

        assertTrue(json.contains("\"morning\""), json);
        assertTrue(json.contains("\"0 * * * *\""), json);
        assertFalse(json.contains(".tmp"), "the temp file is gone once the move happened");
    }

    @Test
    void anImpossibleExpressionFailsAtLoadNotAtThreeInTheMorning() {
        var e = assertThrows(IllegalArgumentException.class,
                () -> new Job("bad", "0 25 * * *", "wf", true, Job.MissedPolicy.RUN_LATEST, null, 0));
        assertTrue(e.getMessage().contains("hour"), e.getMessage());
    }

    @Test
    void cronUnderstandsStepsListsAndWeekdays() {
        CronExpression everyFifteen = CronExpression.parse("*/15 * * * *");
        assertTrue(everyFifteen.matches(LocalDateTime.of(2026, 12, 6, 9, 45).atZone(ZONE)));
        assertFalse(everyFifteen.matches(LocalDateTime.of(2026, 12, 6, 9, 50).atZone(ZONE)));

        CronExpression mondays = CronExpression.parse("30 8 * * 1");
        assertTrue(mondays.matches(LocalDateTime.of(2026, 12, 7, 8, 30).atZone(ZONE)));   // Monday
        assertFalse(mondays.matches(LocalDateTime.of(2026, 12, 8, 8, 30).atZone(ZONE)));  // Tuesday

        assertEquals(Instant.parse("2026-12-07T06:30:00Z"),
                mondays.nextAfter(Instant.parse("2026-12-06T12:00:00Z"), ZONE).orElseThrow(),
                "the next Monday 08:30 Helsinki time");
    }
}
