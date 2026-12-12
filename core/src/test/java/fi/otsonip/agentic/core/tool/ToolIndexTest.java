package fi.otsonip.agentic.core.tool;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The catalog exists to keep the prompt small while the tool set grows. These tests defend the two
 * properties that matters: it finds the right tool, and it does so deterministically.
 */
class ToolIndexTest {

    private static ToolIndex catalog() {
        return new ToolIndex(List.of(
                new ToolIndex.Entry("graph.write", "Replaces the active process graph with a JSON graph",
                        Set.of("graph", "process"), "graph", "write", false),
                new ToolIndex.Entry("graph.load", "Latches a named demo process graph",
                        Set.of("graph", "demo"), "graph", "read", false),
                new ToolIndex.Entry("simulate.run", "Runs the deterministic Monte-Carlo simulation",
                        Set.of("simulation", "numbers"), "graph", "read", false),
                new ToolIndex.Entry("sandbox.exec", "Runs one command in a disposable container",
                        Set.of("shell", "docker"), "sandbox", "write", false),
                new ToolIndex.Entry("ui.render", "Renders a complete surface",
                        Set.of("ui", "view"), "ui", "write", true),
                new ToolIndex.Entry("legal.search", "Searches the bundled Finnish statutes",
                        Set.of("law", "statute"), "legal", "read", false)));
    }

    @Test
    void aNaturalQuestionFindsTheToolThatAnswersIt() {
        assertEquals("simulate.run", catalog().search("run the simulation and give me numbers", 1)
                .get(0).name());
        assertEquals("sandbox.exec", catalog().search("run a shell command in docker", 1).get(0).name());
        assertEquals("legal.search", catalog().search("which statute applies to custody", 1).get(0).name());
    }

    @Test
    void theNameOutranksTheSentence() {
        // Both mention "graph"; only one is named for writing it.
        assertEquals("graph.write", catalog().search("write a graph", 1).get(0).name());
    }

    @Test
    void anEmptyQueryReturnsNothingRatherThanEverything() {
        assertTrue(catalog().search("", 5).isEmpty());
        assertTrue(catalog().search("   ", 5).isEmpty());
        assertTrue(catalog().search(null, 5).isEmpty());
    }

    @Test
    void theAnswerIsTheSameEveryTime() {
        ToolIndex index = catalog();
        List<String> first = index.search("graph simulation numbers", 6).stream()
                .map(ToolIndex.Hit::name).toList();
        for (int i = 0; i < 5; i++) {
            assertEquals(first, index.search("graph simulation numbers", 6).stream()
                    .map(ToolIndex.Hit::name).toList());
        }
    }

    @Test
    void aPluralFindsTheSingularEntry() {
        assertEquals("simulate.run", catalog().search("simulations", 2).stream()
                .map(ToolIndex.Hit::name).findFirst().orElse(""));
    }

    @Test
    void everyHitSaysWhichWordsMatched() {
        var hit = catalog().search("statutes", 1).get(0);
        assertEquals("legal.search", hit.name());
        assertTrue(hit.matchedTerms().contains("statute"), hit.matchedTerms().toString());
    }
}
