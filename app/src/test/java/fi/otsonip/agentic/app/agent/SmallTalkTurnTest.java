package fi.otsonip.agentic.app.agent;

import fi.otsonip.agentic.app.llm.Llm;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * UC-01 T1: the first turn of a first-run conversation produces no surface event and no tool calls.
 *
 * <p>An empty workspace is not news. The old chat page streamed a "no view yet" placeholder after
 * every plain answer, which taught the user that a pane opens for talking — exactly the wrong first
 * impression for a product whose claim is "a view is built from data, not from chat".
 */
class SmallTalkTurnTest {

    @Test
    void theFirstTurnTalksAndBuildsNothing() throws Exception {
        ConversationHarness chat = ConversationHarness.scripted(
                Llm.Turn.text("Tämä on agentic·os: pyyntö muuttuu näkymäksi. Haluatko nähdä demon?"));

        String reply = chat.say("mikä tämä on?");

        assertTrue(reply.contains("Haluatko"), "the answer ends by offering the next step: " + reply);
        assertFalse(chat.types().contains("surface"), "no surface event on a plain answer: " + chat.types());
        assertFalse(chat.types().contains("tool"), "no tool call on a plain answer: " + chat.types());
        assertTrue(chat.session().surface().components().isEmpty(),
                "the session has no surface after a plain answer");
    }

    @Test
    void theTalkProfileOffersNoBuildersOnlySelfReads() throws Exception {
        ConversationHarness chat = ConversationHarness.scripted(Llm.Turn.text("Hei."));

        chat.say("mikä tämä on?");

        assertTrue(chat.lastToolsOffered().stream().allMatch(t -> t.name().startsWith("self.")),
                "a model that is only talking cannot build anything: " + chat.lastToolsOffered());
    }
}
