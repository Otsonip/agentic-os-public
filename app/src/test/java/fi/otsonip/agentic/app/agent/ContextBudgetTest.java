package fi.otsonip.agentic.app.agent;

import fi.otsonip.agentic.app.llm.Llm;
import fi.otsonip.agentic.app.llm.Llm.Message;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The budget is the difference between "the model forgot the middle" and "the model was told what it
 * missed". These pins are about exactly that: nothing silently disappears.
 */
class ContextBudgetTest {

    private static Message user(String text) {
        return Message.user(text);
    }

    private static Message tool(String content) {
        return Message.tool("call-1", content);
    }

    @Test
    void aShortConversationIsUntouched() {
        ContextBudget budget = new ContextBudget(1000);
        List<Message> messages = List.of(Message.system("rules"), user("hello"), Message.assistant("hi"));

        assertEquals(messages, budget.fit(messages), "under budget means no rewriting at all");
    }

    @Test
    void anOverlongConversationKeepsTheRulesTheDigestAndTheTail() {
        ContextBudget budget = new ContextBudget(300);   // 1200 chars
        List<Message> messages = new ArrayList<>();
        messages.add(Message.system("SYSTEM RULES: never lie"));
        for (int i = 0; i < 40; i++) {
            messages.add(user("question number " + i + " with enough text to fill the space"));
            messages.add(Message.assistant("answer number " + i));
        }

        List<Message> fitted = budget.fit(messages);

        assertEquals("system", fitted.get(0).role());
        assertEquals("SYSTEM RULES: never lie", fitted.get(0).content(), "the rules are never summarised");
        assertEquals("system", fitted.get(1).role());
        assertTrue(fitted.get(1).content().startsWith("[session digest]"), fitted.get(1).content());
        assertTrue(fitted.get(1).content().contains("question number 0"),
                "the first request survives in the digest: " + fitted.get(1).content());
        assertTrue(ContextBudget.chars(fitted) <= budget.maxChars(),
                "and the whole prompt fits: " + ContextBudget.chars(fitted) + " > " + budget.maxChars());
        assertTrue(fitted.get(fitted.size() - 1).content().contains("answer number 39"),
                "the newest message is the last one, verbatim");
    }

    @Test
    void theDigestCountsToolsAndFailuresInsteadOfInventingThem() {
        List<Message> dropped = new ArrayList<>();
        dropped.add(user("build the view"));
        dropped.add(Message.assistant("teen sen"));
        dropped.add(new Message("assistant", null,
                List.of(new Llm.ToolCall("c1", "graph.load", "{\"name\":\"x\"}")), null));
        dropped.add(tool("{\"ok\":false,\"errors\":[\"no such graph\"]}"));
        dropped.add(new Llm.Message("assistant", null,
                List.of(new Llm.ToolCall("c2", "simulate.run", "{}")), null));

        String digest = ContextBudget.digest(dropped);

        assertTrue(digest.contains("graph.load"), digest);
        assertTrue(digest.contains("simulate.run"), digest);
        assertTrue(digest.contains("failed tool calls: 1"), digest);
        assertTrue(digest.contains("build the view"), digest);
        assertTrue(digest.contains("do not repeat"), digest);
    }

    @Test
    void toolArgumentsCountTowardsTheSize() {
        int plain = ContextBudget.chars(user("hi"));
        int withCall = ContextBudget.chars(new Message("assistant", null,
                List.of(new Llm.ToolCall("c1", "graph.load", "{\"name\":\"a-very-long-graph-name\"}")), null));

        assertTrue(withCall > 20, "a tool call is not free: " + withCall);
        assertTrue(withCall > plain);
    }
}
