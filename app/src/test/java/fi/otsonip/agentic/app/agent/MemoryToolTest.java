package fi.otsonip.agentic.app.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import fi.otsonip.agentic.app.llm.Llm;
import fi.otsonip.agentic.core.memory.ThreadStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * DT5: the tool the model actually calls. The store is tested on its own; this checks that
 * {@code memory.previous} is reachable from a session and answers with the previous session rather
 * than with this one or with nothing.
 */
class MemoryToolTest {

    @TempDir
    Path dir;

    private Tools tools(ThreadStore memory) {
        return new Tools(new ObjectMapper(), null, null, null, Map.of(), null, null, null, null, memory);
    }

    private static Llm.ToolCall call(String name) {
        return new Llm.ToolCall("c1", name, "{}");
    }

    @Test
    void previousSessionIsWhatTheToolReturns() {
        ThreadStore memory = new ThreadStore(dir.resolve("memory"));
        memory.append("juho", "old", "user", "let us build the approval card");
        memory.append("juho", "old", "assistant", "three gates, one decision");

        var session = new AgentSession("new", "juho");
        String result = tools(memory).execute(session, call("memory.previous"));

        assertTrue(result.contains("\"found\":true"), result);
        assertTrue(result.contains("let us build the approval card"), "the topic of the previous session: " + result);
        assertTrue(result.contains("three gates, one decision"), "and its tail");
        assertFalse(result.contains("\"session\":\"new\""), "never the session asking: " + result);
    }

    @Test
    void aFirstEverSessionIsToldThereIsNothingRatherThanGivenAnEmptyChat() {
        ThreadStore memory = new ThreadStore(dir.resolve("memory"));
        memory.append("juho", "new", "user", "the first message");

        String result = tools(memory).execute(new AgentSession("new", "juho"), call("memory.previous"));

        assertTrue(result.contains("\"found\":false"), result);
        assertTrue(result.contains("no earlier sessions"), result);
    }

    @Test
    void theToolIsAdvertisedToTheModel() {
        String names = tools(new ThreadStore(dir.resolve("memory"))).specs().stream()
                .map(Llm.ToolSpec::name).toList().toString();

        assertTrue(names.contains("memory.previous"), names);
        assertTrue(names.contains("agent.delegate"), "and the earlier tools are still there");
    }
}
