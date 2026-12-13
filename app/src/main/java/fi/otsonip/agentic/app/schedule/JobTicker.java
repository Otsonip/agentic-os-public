package fi.otsonip.agentic.app.schedule;

import fi.otsonip.agentic.app.coord.WorkflowService;
import fi.otsonip.agentic.core.schedule.JobScheduler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * AT1's missing half: something that asks the scheduler, and runs what it says.
 *
 * <p>One tick lists the due slots, runs the ones whose policy says to run, and settles every one of
 * them — including the skipped ones, because a slot that is offered again next tick is a slot that
 * fires forever.
 *
 * <p>A dispatch that throws is <em>not</em> settled, so the next tick retries it. That is the right
 * trade for a transient failure (the provider was down) and a visible one for a permanent failure
 * (the workflow does not exist): the job keeps appearing in the log instead of silently
 * disappearing.
 */
@Component
public class JobTicker {

    private static final Logger log = LoggerFactory.getLogger(JobTicker.class);

    private static final long RUN_TIMEOUT_MS = 300_000;

    private final JobScheduler scheduler;
    private final WorkflowService workflows;

    public JobTicker(JobScheduler scheduler, WorkflowService workflows) {
        this.scheduler = scheduler;
        this.workflows = workflows;
    }

    /** One tick. Public so a test can call it without waiting for a clock. */
    public int tick(Instant now) {
        int ran = 0;
        for (JobScheduler.Due due : scheduler.due(now)) {
            if (!due.run()) {
                JobScheduler.Due settled = due;
                scheduler.settle(settled);
                log.info("job {}: slot {} skipped by policy ({} missed)", settled.job().id(),
                        settled.slot(), settled.skipped());
                continue;
            }
            try {
                var report = runWithPolicy(due.job().workflowId());
                scheduler.settle(due);
                ran++;
                log.info("job {}: {} at {} — {}, {} steps, {} ms", due.job().id(), due.job().workflowId(),
                        due.slot(), report.finished() ? "done" : report.note(),
                        report.outcomes().size(), report.millis());
            } catch (RuntimeException e) {
                // Left unsettled on purpose: the next tick tries again, and the log says why.
                log.warn("job {} could not run {}: {}", due.job().id(), due.job().workflowId(), e.toString());
            }
        }
        return ran;
    }

    /**
     * AT2: a scheduled run may pass its own gates — but only the ones the policy names for that role.
     * Each pass is followed by a resume; three rounds is enough for the gates a workflow can stack,
     * and the loop ends as soon as nothing was approved (the rest is a human's).
     */
    private fi.otsonip.agentic.app.coord.AgentRunner.RunReport runWithPolicy(String workflowId) {
        var report = workflows.run(workflowId, RUN_TIMEOUT_MS);
        for (int round = 0; round < 3 && !report.finished(); round++) {
            var approved = workflows.applyPolicy(workflowId);
            if (approved.isEmpty()) {
                break;
            }
            log.info("job {}: policy passed gate(s) {}, resuming", workflowId, approved);
            report = workflows.resume(workflowId, RUN_TIMEOUT_MS);
        }
        return report;
    }

    @Scheduled(fixedDelayString = "${agentic.schedule.tick-ms:60000}", initialDelayString = "20000")
    public void tick() {
        tick(Instant.now());
    }
}
