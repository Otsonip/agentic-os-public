package fi.otsonip.agentic.core.version;

import fi.otsonip.agentic.core.graph.ProcessGraph;
import fi.otsonip.agentic.core.graph.ProcessGraph.GraphNode;
import fi.otsonip.agentic.core.sim.Distribution;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/**
 * The fingerprint answers one question: did the input change? These tests pin the two ways that can
 * go wrong — a change that hides (edit a duration, keep the id) and noise that looks like a change
 * (same input, different order).
 */
class InputFingerprintTest {

    private static GraphNode node(String id, double d, String... children) {
        return new GraphNode(id, "Process.Linear", id, null, new Distribution.Fixed(d), "d",
                Map.of(), Map.of(), 0.0, List.of(children));
    }

    private static ProcessGraph graph(GraphNode... nodes) {
        return new ProcessGraph("t1", "chain", List.of(nodes), Map.of());
    }

    @Test
    void theSameInputGivesTheSameFingerprint() {
        ProcessGraph g = graph(node("a", 2, "b"), node("b", 3));

        assertEquals(InputFingerprint.of(g, 42L, 5000, Map.of()),
                InputFingerprint.of(g, 42L, 5000, Map.of()));
    }

    @Test
    void nodeOrderDoesNotChangeItButADurationDoes() {
        ProcessGraph one = graph(node("a", 2, "b"), node("b", 3));
        ProcessGraph reordered = graph(node("b", 3), node("a", 2, "b"));
        ProcessGraph edited = graph(node("a", 2.5, "b"), node("b", 3));

        assertEquals(InputFingerprint.of(one, 1L, 100, Map.of()),
                InputFingerprint.of(reordered, 1L, 100, Map.of()),
                "the fingerprint describes the input, not the file order");
        assertNotEquals(InputFingerprint.of(one, 1L, 100, Map.of()),
                InputFingerprint.of(edited, 1L, 100, Map.of()),
                "a changed duration is a changed input");
    }

    @Test
    void seedIterationsAndOverridesAreAllPartOfIt() {
        ProcessGraph g = graph(node("a", 2, "b"), node("b", 3));
        String base = InputFingerprint.of(g, 1L, 100, Map.of());

        assertNotEquals(base, InputFingerprint.of(g, 2L, 100, Map.of()), "seed");
        assertNotEquals(base, InputFingerprint.of(g, 1L, 200, Map.of()), "iterations");
        assertNotEquals(base, InputFingerprint.of(g, 1L, 100, Map.of("a", Map.of("staff", 3.0))),
                "an override changes the numbers, so it changes the input");
    }

    @Test
    void aNullGraphIsStillDescribable() {
        String fp = InputFingerprint.of(null, 0L, 0, null);

        assertEquals(64, fp.length(), "sha-256 as hex");
        assertEquals(fp, InputFingerprint.of(null, 0L, 0, Map.of()));
    }
}
