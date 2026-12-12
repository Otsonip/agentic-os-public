package fi.otsonip.agentic.app.ops;

import fi.otsonip.agentic.core.memory.ThreadStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The join is the feature: the transcript knows what was asked, the context log knows what it cost, and
 * neither answers "what did we do last time, on which model" alone.
 */
class SessionIndexTest {

    private static void call(ContextTelemetry t, String session, String model, int prompt, boolean compacted) {
        t.record(new ContextTelemetry.Call(Instant.now(), session, "juho", "dev", model, 6000, prompt,
                6, compacted ? 4 : 6, compacted, compacted ? 300 : 0, 20));
    }

    @Test
    void aSessionRowJoinsTranscriptAndCost(@TempDir Path dir) {
        ThreadStore memory = new ThreadStore(dir.resolve("memory"));
        memory.append("juho", "s-1", "user", "build the view of production");
        memory.append("juho", "s-1", "assistant", "valmis");
        ContextTelemetry t = new ContextTelemetry(dir);
        call(t, "s-1", "model-a", 1000, false);
        call(t, "s-1", "model-b", 5900, true);

        var rows = new SessionIndex(memory, t).forUser("juho");

        assertEquals(1, rows.size());
        assertEquals(2, rows.get(0).turns());
        assertEquals(2, rows.get(0).calls());
        assertEquals(1, rows.get(0).compacted());
        assertEquals(5900, rows.get(0).maxPromptTokens());
        assertEquals(List.of("model-a", "model-b"), rows.get(0).models());
        assertTrue(rows.get(0).firstAsk().contains("build the view of production"));
    }

    @Test
    void aSessionWithoutTelemetryIsShownWithZerosNotHidden(@TempDir Path dir) {
        ThreadStore memory = new ThreadStore(dir.resolve("memory"));
        memory.append("juho", "old", "user", "vanha sessio");
        var rows = new SessionIndex(memory, new ContextTelemetry(dir)).forUser("juho");
        assertEquals(1, rows.size(), "history from before the telemetry existed still appears");
        assertEquals(0, rows.get(0).calls());
        assertTrue(rows.get(0).models().isEmpty());
    }

    @Test
    void anotherUsersSessionsAreNotJoined(@TempDir Path dir) {
        ThreadStore memory = new ThreadStore(dir.resolve("memory"));
        memory.append("matti", "s-9", "user", "ei sinun");
        assertTrue(new SessionIndex(memory, new ContextTelemetry(dir)).forUser("juho").isEmpty());
    }

    @Test
    void theTranscriptAndCallsAreReadableForOneSession(@TempDir Path dir) {
        ThreadStore memory = new ThreadStore(dir.resolve("memory"));
        memory.append("juho", "s-2", "user", "kysymys");
        ContextTelemetry t = new ContextTelemetry(dir);
        call(t, "s-2", "m", 100, false);

        SessionIndex index = new SessionIndex(memory, t);
        assertEquals(1, index.transcript("juho", "s-2").size());
        assertEquals(1, index.calls("s-2").size());
        assertTrue(index.transcript("juho", "other").isEmpty());
    }
}
