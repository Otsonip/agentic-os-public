package fi.otsonip.agentic.core.trace;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A slice is a promise about what the page will not show.
 *
 * <p>These tests hold the four questions to that promise: each selects the layers that can answer it, each brings
 * its own lens, and each names the layers the product does not render yet instead of quietly omitting them.
 */
class TraceQuestionTest {

    private static TraceArtifact artifact(String layer, String id) {
        return new TraceArtifact(id, layer, List.of("claim"), "docs/" + id + ".md", id, "in force",
                Map.of(), List.of());
    }

    private static TraceModel model() {
        TraceModel m = new TraceModel(List.of(
                artifact("process", "p1"),
                artifact("gherkin", "g1"),
                artifact("tla", "t1"),
                artifact("arch", "a1")), List.of());
        return m;
    }

    @Test
    void everyQuestionKeepsOnlyTheLayersThatCanAnswerIt() {
        TraceModel slice = TraceQuestion.LATE.apply(model());

        assertTrue(slice.artifacts().stream()
                .allMatch(a -> List.of("process", "execution", "arch").contains(a.layer())));
        assertFalse(slice.artifacts().isEmpty(), "the answer is not an empty page");
    }

    @Test
    void aQuestionBringsItsOwnLens() {
        assertEquals(TraceLens.HEALTH, TraceQuestion.LATE.lens(), "late is a coverage question");
        assertEquals(TraceLens.GUARDRAIL, TraceQuestion.REFUSED.lens(), "a refusal is about rules");
        assertEquals(TraceLens.DATA, TraceQuestion.MODEL_SAW.lens(), "what the model saw is data");
    }

    @Test
    void theLayersThatDoNotExistYetAreNamedRatherThanOmitted() {
        // execution and topology became layers on 2026-12-09; nothing is missing from these four questions now,
        // and the mechanism that names a missing layer stays because the next layer will be missing first.
        assertTrue(TraceQuestion.LATE.unrendered().isEmpty());
        assertTrue(TraceQuestion.DOC_MATCHES.unrendered().isEmpty());
        assertTrue(TraceQuestion.DOC_MATCHES.layers().containsAll(List.of("execution", "topology")));
    }

    @Test
    void theDocumentQuestionKeepsEverything() {
        TraceModel slice = TraceQuestion.DOC_MATCHES.apply(model());

        assertEquals(4, slice.artifacts().size(), "does the document describe the code is a whole-set question");
        assertTrue(TraceQuestion.DOC_MATCHES.layers().size() > 4, "and it may show the store layers too");
    }

    @Test
    void anUnknownQuestionIsNotAGuess() {
        assertEquals(Optional.empty(), TraceQuestion.parse("why-is-it-slow"));
        assertEquals(Optional.empty(), TraceQuestion.parse(null));
        assertEquals(Optional.of(TraceQuestion.REFUSED), TraceQuestion.parse(" REFUSED "));
    }
}
