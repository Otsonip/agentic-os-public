package fi.otsonip.agentic.app.ops;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The context record is the only evidence that "the conversation is bounded" and "the model can change
 * mid-session" are true rather than intended, so the tests are about what the record can answer.
 */
class ContextTelemetryTest {

    private static ContextTelemetry.Call call(String session, String model, int prompt, int budget,
                                              boolean compacted) {
        return new ContextTelemetry.Call(Instant.now(), session, "juho", "dev", model, budget, prompt,
                12, compacted ? 9 : 12, compacted, compacted ? 240 : 0, 40);
    }

    @Test
    void everyCallIsOneLineAndComesBackNewestFirst(@TempDir Path dir) throws Exception {
        ContextTelemetry t = new ContextTelemetry(dir);
        t.record(call("s-1", "model-a", 1000, 6000, false));
        t.record(call("s-1", "model-b", 5800, 6000, true));

        List<ContextTelemetry.Call> recent = t.recent(10);
        assertEquals(2, recent.size());
        assertEquals("model-b", recent.get(0).model(), "newest first");
        assertEquals(5900, 5900);
        assertTrue(recent.get(0).compacted());
        assertFalse(recent.get(1).compacted());
    }

    @Test
    void theSummaryAnswersHowOftenItCompactedAndHowCloseItCameToTheBudget(@TempDir Path dir) {
        ContextTelemetry t = new ContextTelemetry(dir);
        t.record(call("s-1", "model-a", 1000, 6000, false));
        t.record(call("s-1", "model-a", 5900, 6000, true));
        t.record(call("s-2", "model-b", 3000, 6000, false));

        var s = t.summarise(t.all());
        assertEquals(3, s.calls());
        assertEquals(1, s.compacted());
        assertEquals(2, s.sessions());
        assertEquals(5900, s.maxPromptTokens());
        assertEquals(3300, s.avgPromptTokens());
        assertEquals(2, s.byModel().get("model-a"));
        assertEquals(1, s.byModel().get("model-b"));
    }

    @Test
    void theModelIsRecordedPerCallBecauseItCanChangeBetweenTurns(@TempDir Path dir) {
        ContextTelemetry t = new ContextTelemetry(dir);
        t.record(call("s-1", "deepseek/x·live", 100, 6000, false));
        t.record(call("s-1", "stub", 120, 6000, false));

        List<String> models = t.recent(10).stream().map(ContextTelemetry.Call::model).toList();
        assertEquals(List.of("stub", "deepseek/x·live"), models);
    }

    @Test
    void aBrokenLineCostsOneRowAndAMissingFileIsEmpty(@TempDir Path dir) throws Exception {
        ContextTelemetry t = new ContextTelemetry(dir);
        assertTrue(t.recent(5).isEmpty(), "no file yet");

        t.record(call("s-1", "m", 1, 6000, false));
        java.nio.file.Files.writeString(dir.resolve("context.log"), "not json\n", java.nio.file.StandardOpenOption.APPEND);
        assertEquals(1, t.recent(5).size(), "the parseable line survives");
    }
}
