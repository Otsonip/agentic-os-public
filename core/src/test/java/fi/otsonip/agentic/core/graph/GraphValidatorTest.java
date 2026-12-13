package fi.otsonip.agentic.core.graph;

import fi.otsonip.agentic.core.graph.ProcessGraph.GraphNode;
import fi.otsonip.agentic.core.sim.Distribution;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GraphValidatorTest {

    private static GraphNode node(String id, String... children) {
        return new GraphNode(id, "Process.Linear", id, null, new Distribution.Fixed(1.0), "d",
                Map.of(), Map.of(), 0.0, List.of(children));
    }

    private static ProcessGraph graph(GraphNode... nodes) {
        return new ProcessGraph("g", "t", List.of(nodes), Map.of());
    }

    @Test
    void acceptsDag() {
        assertTrue(GraphValidator.validate(graph(node("a", "b", "c"), node("b", "d"), node("c", "d"), node("d"))).ok());
    }

    @Test
    void rejectsCycle() {
        var r = GraphValidator.validate(graph(node("a", "b"), node("b", "c"), node("c", "a")));
        assertFalse(r.ok());
        assertTrue(r.message().contains("cyclic"), r.message());
    }

    @Test
    void rejectsDuplicateIds() {
        var r = GraphValidator.validate(graph(node("a"), node("a")));
        assertFalse(r.ok());
        assertTrue(r.message().contains("duplicate"), r.message());
    }

    @Test
    void rejectsMissingChild() {
        var r = GraphValidator.validate(graph(node("a", "zzz")));
        assertFalse(r.ok());
        assertTrue(r.message().contains("missing child"), r.message());
    }

    @Test
    void rejectsNegativeCost() {
        var n = new GraphNode("a", "Process.Linear", "a", null, new Distribution.Fixed(1.0), "d",
                Map.of(), Map.of(), -5.0, List.of());
        assertFalse(GraphValidator.validate(graph(n)).ok());
    }

    @Test
    void topologicalOrderIsStable() {
        ProcessGraph g = graph(node("b", "d"), node("a", "d"), node("d"), node("c"));
        List<String> first = GraphValidator.topologicalOrder(g).stream().map(GraphNode::id).toList();
        List<String> second = GraphValidator.topologicalOrder(g).stream().map(GraphNode::id).toList();
        assertTrue(first.equals(second));
        assertTrue(first.indexOf("d") > first.indexOf("a"));
        assertTrue(first.indexOf("d") > first.indexOf("b"));
    }

    @Test
    void invalidGraphThrowsOnSimulate() {
        var engine = new fi.otsonip.agentic.core.sim.SimulationEngine();
        assertThrows(fi.otsonip.agentic.core.validation.ValidationResult.InvalidModelException.class,
                () -> engine.run(graph(node("a", "b"), node("b", "a")), 1L));
    }
}
