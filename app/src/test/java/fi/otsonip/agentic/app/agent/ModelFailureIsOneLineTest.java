package fi.otsonip.agentic.app.agent;

import fi.otsonip.agentic.app.llm.Llm;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * C-03 T2: when the model fails, the user gets exactly one honest line — no stack trace, no "jotain
 * meni pieleen", and no half-built view.
 *
 * <p>Tested on the failure path itself: the model in this test throws, which is what a rate limit
 * or a dead key looks like from inside the loop.
 */
class ModelFailureIsOneLineTest {

    private static Llm.Client failing() {
        return new Llm.Client() {
            @Override
            public Llm.Turn chat(List<Llm.Message> messages, List<Llm.ToolSpec> tools) {
                throw new Llm.LlmException("429 rate limited", null, 429);
            }

            @Override
            public String provider() {
                return "failing·testi";
            }
        };
    }

    @Test
    void aFailedTurnIsOneLineAndNoSurface() throws Exception {
        ConversationHarness chat = ConversationHarness.withModel(failing());

        String reply = chat.say("build the view of production");

        assertEquals(1, reply.lines().count(), "one line, not a trace: " + reply);
        assertFalse(reply.contains("\tat "), "no stack frames in the conversation: " + reply);
        assertFalse(reply.contains("Exception"), "no class names in the conversation: " + reply);
        assertFalse(chat.types().contains("surface"), "a failed turn builds nothing: " + chat.types());
        assertEquals(1, chat.types().stream().filter("error"::equals).count(),
                "exactly one error event: " + chat.types());
        assertTrue(chat.session().surface().components().isEmpty(),
                "the session keeps the previous (empty) view");
    }
}
