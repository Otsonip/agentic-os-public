package fi.otsonip.agentic.app.llm;

import fi.otsonip.agentic.app.llm.Llm.LlmException;
import fi.otsonip.agentic.app.llm.Llm.Message;
import fi.otsonip.agentic.app.llm.Llm.ToolCall;
import fi.otsonip.agentic.app.llm.Llm.ToolSpec;
import fi.otsonip.agentic.app.llm.Llm.Turn;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The probe decides what a model is allowed to do, so each verdict is pinned to the evidence that
 * produces it: a dead endpoint, a model that answers but never calls, a call with broken arguments,
 * and a model that does everything including streaming.
 */
class ModelProbeTest {

    /** Answers plain text, never calls a tool. */
    private static Llm.Client prose() {
        return new Llm.Client() {
            @Override
            public Turn chat(List<Message> messages, List<ToolSpec> tools) {
                return Turn.text("OK");
            }

            @Override
            public String provider() {
                return "prose";
            }
        };
    }

    /** Answers, calls tools with valid arguments, and streams. */
    private static Llm.Client complete() {
        return new Llm.Client() {
            @Override
            public Turn chat(List<Message> messages, List<ToolSpec> tools) {
                if (tools.isEmpty()) {
                    return Turn.text("OK");
                }
                return new Turn(null, List.of(new ToolCall("c1", "graph.load",
                        "{\"name\":\"huoltajuus\"}")));
            }

            @Override
            public Turn chat(List<Message> messages, List<ToolSpec> tools, Consumer<String> onDelta) {
                onDelta.accept("one");
                return Turn.text("one two three");
            }

            @Override
            public String provider() {
                return "complete";
            }
        };
    }

    /** Calls the right tool with an argument object that is missing the required field. */
    private static Llm.Client sloppy() {
        return new Llm.Client() {
            @Override
            public Turn chat(List<Message> messages, List<ToolSpec> tools) {
                if (tools.isEmpty()) {
                    return Turn.text("OK");
                }
                return new Turn(null, List.of(new ToolCall("c1", "graph.load", "{}")));
            }

            @Override
            public String provider() {
                return "sloppy";
            }
        };
    }

    @Test
    void aModelThatNeverAnswersIsDead() {
        AtomicInteger calls = new AtomicInteger();
        Llm.Client dead = new Llm.Client() {
            @Override
            public Turn chat(List<Message> messages, List<ToolSpec> tools) {
                calls.incrementAndGet();
                throw new LlmException("upstream 503", null, 503);
            }

            @Override
            public String provider() {
                return "dead";
            }
        };

        var result = new ModelProbe(m -> dead, ms -> { }, 2).probe("dead/model");

        assertEquals(ModelProbe.Verdict.DEAD, result.verdict());
        assertEquals(2, calls.get(), "it retries once, then stops: " + calls.get());
        assertFalse(result.alive());
    }

    @Test
    void aModelThatVanishedIsNotRetried() {
        AtomicInteger calls = new AtomicInteger();
        Llm.Client gone = new Llm.Client() {
            @Override
            public Turn chat(List<Message> messages, List<ToolSpec> tools) {
                calls.incrementAndGet();
                throw new LlmException("model not found", null, 404);
            }

            @Override
            public String provider() {
                return "gone";
            }
        };

        var result = new ModelProbe(m -> gone, ms -> { }, 3).probe("gone/model");

        assertEquals(ModelProbe.Verdict.DEAD, result.verdict());
        assertEquals(1, calls.get(), "a 404 means the model does not exist; asking again is waste");
        assertTrue(result.notes().get(0).contains("404"), result.notes().toString());
    }

    @Test
    void aModelThatWritesButDoesNotCallIsTextOnly() {
        var result = new ModelProbe(m -> prose(), ms -> { }, 1).probe("prose/model");

        assertEquals(ModelProbe.Verdict.TEXT_ONLY, result.verdict());
        assertTrue(result.alive());
        assertFalse(result.tools());
        assertTrue(result.notes().stream().anyMatch(n -> n.contains("prose")), result.notes().toString());
    }

    @Test
    void aToolCallWithoutTheRequiredArgumentIsNotToolReady() {
        var result = new ModelProbe(m -> sloppy(), ms -> { }, 1).probe("sloppy/model");

        assertEquals(ModelProbe.Verdict.TEXT_ONLY, result.verdict(), result.notes().toString());
        assertTrue(result.tools(), "it did call the tool");
        assertFalse(result.args(), "but the arguments were unusable");
    }

    @Test
    void everythingWorkingIsToolReady() {
        var result = new ModelProbe(m -> complete(), ms -> { }, 1).probe("complete/model");

        assertEquals(ModelProbe.Verdict.TOOL_READY, result.verdict());
        assertTrue(result.alive() && result.tools() && result.args() && result.stream());
    }

    @Test
    void twoTrialsThatDisagreeMakeAModelFlakyNotReady() {
        var good = new ModelProbe.Result("m", ModelProbe.Verdict.TOOL_READY, true, true, true, true, 900, List.of());
        var bad = new ModelProbe.Result("m", ModelProbe.Verdict.DEAD, false, false, false, false, 0,
                List.of("alive: 429"));

        assertEquals(ModelProbe.Verdict.FLAKY, ModelProbe.merge(List.of(good, bad)).verdict(),
                "one success and one failure is a flaky endpoint, not a ready model");
        assertEquals(ModelProbe.Verdict.TOOL_READY, ModelProbe.merge(List.of(good, good)).verdict());
        assertEquals(ModelProbe.Verdict.DEAD, ModelProbe.merge(List.of(bad, bad)).verdict());
        assertTrue(ModelProbe.merge(List.of(good, bad)).notes().get(0).startsWith("trial 2"),
                "notes keep which trial said what");
    }
}
