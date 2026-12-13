package fi.otsonip.agentic.app.agent;

import fi.otsonip.agentic.app.llm.Llm;
import fi.otsonip.agentic.core.protocol.UiProtocol.Surface;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * UC-01 T3 and C-03 T1, from the loop's side: when the model renders the scripted view the user
 * sees that shape, and when it renders something the validator refuses, the visible view does not
 * move.
 *
 * <p>Swap-on-valid is the promise that makes a generated UI trustworthy: a half-built or rejected
 * surface must never be what the user is looking at.
 */
class SurfaceSwapTest {

    private static final String VALID = """
            {"surface":{"schemaVersion":"1.0","surfaceId":"uc01","root":"root","components":{
              "root":{"id":"root","type":"Split","props":{"ratio":"3:2"},"children":["main","aside"]},
              "main":{"id":"main","type":"Text","props":{"value":"demo näkymä"},"children":[]},
              "aside":{"id":"aside","type":"Provenance",
                       "props":{"source":"simulaattori","seed":"42","ms":7,"deterministic":true},
                       "children":[]}}}}
            """;

    /** Split takes at most two children; three is the smallest honest way to fail validation. */
    private static final String THREE_CHILDREN = """
            {"surface":{"schemaVersion":"1.0","surfaceId":"uc01","root":"root","components":{
              "root":{"id":"root","type":"Split","props":{"ratio":"3:2"},"children":["a","b","c"]},
              "a":{"id":"a","type":"Text","props":{"value":"1"},"children":[]},
              "b":{"id":"b","type":"Text","props":{"value":"2"},"children":[]},
              "c":{"id":"c","type":"Text","props":{"value":"3"},"children":[]}}}}
            """;

    private static Llm.Turn render(String id, String args) {
        return new Llm.Turn(null, List.of(new Llm.ToolCall(id, "ui.render", args)));
    }

    @Test
    void theScriptedViewReachesTheUserWithItsShape() throws Exception {
        // A realistic two-turn flow: the first answer offers a view, the second word is "yes".
        // (Before the tool-offer boundary, "kyllä" produced a surface because nothing checked that
        // the turn had tools at all; now the offer is what makes the yes meaningful.)
        ConversationHarness chat = ConversationHarness.scripted(
                Llm.Turn.text("En piirtänyt tällä kierroksella. Haluatko, että rakennan näkymän?"),
                render("c1", VALID), Llm.Turn.text("Valmis."));

        chat.say("what is this?");
        chat.say("kyllä");

        Surface surface = chat.session().surface();
        assertEquals("Split", surface.components().get(surface.root()).type());
        assertEquals(2, surface.components().get(surface.root()).children().size(),
                "a Split has exactly main and aside");
        assertEquals("Provenance", surface.components().get("aside").type(),
                "the aside answers 'where did this come from'");
        assertTrue(chat.types().contains("surface"), "the user is shown it: " + chat.types());
    }

    @Test
    void aRefusedSurfaceNeverReplacesTheVisibleOne() throws Exception {
        ConversationHarness chat = ConversationHarness.scripted(
                render("c1", VALID), Llm.Turn.text("Valmis."),
                render("c2", THREE_CHILDREN), Llm.Turn.text("En pysty tähän."));

        chat.say("kyllä");
        Surface before = chat.session().surface();
        chat.clearEvents();

        chat.say("lisää kolmas palsta");

        Surface after = chat.session().surface();
        assertEquals(before.root(), after.root(), "the root is the one the user was looking at");
        assertEquals(before.components().size(), after.components().size(),
                "a refused surface leaves no half-built components behind");
        assertEquals(before.components().keySet(), after.components().keySet(),
                "and not a single component of the refused surface was adopted");
        for (ConversationHarness.Event e : chat.events()) {
            if ("surface".equals(e.type())) {
                Object shown = e.data().get("components");
                assertEquals(before.components().size(), shown,
                        "a re-sent surface is the same view, not the refused one: " + shown);
            }
        }
    }

    @Test
    void aYesAfterAnOfferIsABuildRequest() throws Exception {
        ConversationHarness chat = ConversationHarness.scripted(
                Llm.Turn.text("I did not draw anything this turn. Want me to build the architecture view?"),
                render("c1", VALID), Llm.Turn.text("Valmis."));

        chat.say("what is this?");
        chat.say("kyllä");

        assertEquals("Split", chat.session().surface().components()
                        .get(chat.session().surface().root()).type(),
                "the yes was understood as 'build the thing you offered'");
    }

    @Test
    void aYesWithNoOfferIsSmallTalkAndBuildsNothing() throws Exception {
        ConversationHarness chat = ConversationHarness.scripted(
                Llm.Turn.text("Päivä on kaunis."), Llm.Turn.text("Niin on."));

        chat.say("hei");
        chat.say("kyllä");

        assertFalse(chat.types().contains("surface"),
                "no surface event at all, because nobody offered anything: " + chat.types());
    }
}
