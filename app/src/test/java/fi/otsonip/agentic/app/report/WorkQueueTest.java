package fi.otsonip.agentic.app.report;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Opening a report is a decision, so it happens once and leaves a brief that can be read before the
 * work starts. The tests pin both: idempotence (no second brief from a second click) and content
 * (the brief must carry enough to reproduce, or it is just a title again).
 */
class WorkQueueTest {

    private ReportStore store(Path base) {
        return new ReportStore(base.resolve("reports"));
    }

    @Test
    void openingWritesABriefWithTheSituation() throws Exception {
        Path base = Files.createTempDirectory("workq");
        ReportStore reports = store(base);
        WorkQueue queue = new WorkQueue(base.resolve("work"));
        Report saved = reports.save(ReportStoreTest.draft("bug", "human", "Kartta ilman solmuja"), null);

        WorkQueue.Item item = queue.open(saved);

        assertEquals("work-" + saved.id().substring(4), item.id(), "the work id names the report it came from");
        assertEquals("open", item.status());
        Path brief = base.resolve("work").resolve(item.brief());
        assertTrue(Files.exists(brief), brief.toString());
        String text = Files.readString(brief);
        assertTrue(text.contains("Kartta ilman solmuja"), text);
        assertTrue(text.contains("## Run"), "the run is what makes it reproducible: " + text);
        assertTrue(text.contains("what is this?"), "and the request that caused it: " + text);
        assertTrue(text.contains("graph.load") || text.contains("self.view"), "and the trace: " + text);
    }

    @Test
    void openingTwiceDoesNotCreateASecondItem() throws Exception {
        Path base = Files.createTempDirectory("workq");
        WorkQueue queue = new WorkQueue(base.resolve("work"));
        Report saved = store(base).save(ReportStoreTest.draft("bug", "agent", "kahdesti"), null);

        WorkQueue.Item first = queue.open(saved);
        WorkQueue.Item second = queue.open(saved);

        assertEquals(first.id(), second.id());
        assertEquals(1, queue.list().size());
        assertEquals(first.id(), queue.forReport(saved.id()).orElseThrow().id());
    }

    @Test
    void theQueueSurvivesARestart() throws Exception {
        Path base = Files.createTempDirectory("workq");
        Report saved = store(base).save(ReportStoreTest.draft("feature", "agent", "persistent"), null);
        new WorkQueue(base.resolve("work")).open(saved);

        List<WorkQueue.Item> items = new WorkQueue(base.resolve("work")).list();

        assertEquals(1, items.size());
        assertEquals("feature", items.get(0).kind());
        assertEquals(saved.id(), items.get(0).reportId());
    }

    @Test
    void anEmptyQueueIsEmptyNotAnError() {
        assertTrue(new WorkQueue(Path.of("does", "not", "exist")).list().isEmpty());
        assertFalse(Files.exists(Path.of("does", "not", "exist", "queue.json")));
    }
}
