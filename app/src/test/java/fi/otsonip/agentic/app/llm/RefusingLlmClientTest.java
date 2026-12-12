package fi.otsonip.agentic.app.llm;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * No key is a refusal with instructions, not a demo that looks like an answer.
 */
class RefusingLlmClientTest {

    @Test
    void itRefusesWithTheSentenceThatFixesIt() {
        var client = new RefusingLlmClient();

        var error = assertThrows(Llm.LlmException.class,
                () -> client.chat(List.of(Llm.Message.user("what is this?")), List.of()));

        assertTrue(error.getMessage().contains("no model configured"), error.getMessage());
        assertTrue(error.getMessage().contains("/settings"), "where to put the key: " + error.getMessage());
        assertTrue(error.getMessage().contains("--agentic.llm=stub"),
                "and how to ask for the demo instead: " + error.getMessage());
        assertTrue("none".equals(client.provider()), "the bar says none, not a model name");
    }

    @Test
    void theStreamingPathRefusesTooInsteadOfAnsweringHalfway() {
        var client = new RefusingLlmClient();

        assertThrows(Llm.LlmException.class,
                () -> client.chat(List.of(Llm.Message.user("hei")), List.of(), delta -> { }));
    }
}
