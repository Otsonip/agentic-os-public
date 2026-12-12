package fi.otsonip.agentic.app.agent;

import fi.otsonip.agentic.app.llm.Llm;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * H1: the answer arrives while it is being written, and the finished turn still replaces the
 * preview.
 *
 * <p>Two guarantees are asserted together, because either alone is a different product: the deltas
 * arrive in order and add up to the answer (so the user sees it being written), and the loop still
 * emits exactly one final text event (so the record is the turn, not the fragments).
 */
class StreamingDeltasTest {

    /** A provider that streams three fragments and then reports the same text as its turn. */
    private static Llm.Client streaming() {
        return new Llm.Client() {
            @Override
            public Llm.Turn chat(List<Llm.Message> messages, List<Llm.ToolSpec> tools) {
                return Llm.Turn.text("Hello, world");
            }

            @Override
            public Llm.Turn chat(List<Llm.Message> messages, List<Llm.ToolSpec> tools,
                                 Consumer<String> onDelta) {
                onDelta.accept("Hello");
                onDelta.accept(", ");
                onDelta.accept("world");
                return Llm.Turn.text("Hello, world");
            }

            @Override
            public String provider() {
                return "streaming·test";
            }
        };
    }

    @Test
    void deltasArriveInOrderAndTheFinalTextIsTheTurn() throws Exception {
        ConversationHarness chat = ConversationHarness.withModel(streaming());

        String reply = chat.say("say hello");

        List<String> deltas = chat.events().stream()
                .filter(e -> "delta".equals(e.type()))
                .map(e -> String.valueOf(e.data().get("text")))
                .toList();
        assertEquals(List.of("Hello", ", ", "world"), deltas, "the fragments arrive in order; got " + chat.events());
        assertEquals("Hello, world", String.join("", deltas), "the preview adds up to the answer");
        assertEquals("Hello, world", reply);
        assertEquals(1, chat.types().stream().filter("text"::equals).count(),
                "one finished bubble, not one per fragment: " + chat.types());
    }

    @Test
    void aClientThatCannotStreamStillReportsOneDelta() throws Exception {
        ConversationHarness chat = ConversationHarness.scripted(Llm.Turn.text("No streaming."));

        chat.say("hei");

        List<String> deltas = chat.events().stream()
                .filter(e -> "delta".equals(e.type()))
                .map(e -> String.valueOf(e.data().get("text")))
                .toList();
        assertEquals(List.of("No streaming."), deltas,
                "the default implementation hands the whole answer over once — correct, just not live");
        assertTrue(chat.types().contains("text"));
    }
}
