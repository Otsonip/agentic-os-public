package fi.otsonip.agentic.core.sim;

import fi.otsonip.agentic.core.graph.ProcessGraph;
import fi.otsonip.agentic.core.graph.ProcessGraph.GraphNode;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SimulationEngineTest {

    private final SimulationEngine engine = new SimulationEngine();

    private static GraphNode fixed(String id, double d, String... children) {
        return new GraphNode(id, "Process.Linear", id, null, new Distribution.Fixed(d), "d",
                Map.of(), Map.of(), 0.0, List.of(children));
    }

    private static ProcessGraph chain() {
        // A(2) -> B(3) -> C(4)  == 9, and a parallel branch A -> D(5) which must lose
        return new ProcessGraph("t1", "chain", List.of(
                fixed("a", 2, "b"),
                fixed("b", 3, "c"),
                fixed("c", 4),
                fixed("d", 5)
        ), Map.of());
    }

    @Test
    void fixedChainSumsExactly() {
        ProcessGraph g = new ProcessGraph("t", "c", List.of(
                fixed("a", 2, "b"),
                fixed("b", 3, "c"),
                fixed("c", 4)), Map.of());
        var r = engine.run(g, 42L);
        assertEquals(9.0, r.project().p50(), 1e-9);
        assertEquals(9.0, r.project().min(), 1e-9);
        assertEquals(9.0, r.project().max(), 1e-9);
        assertEquals(List.of("a", "b", "c"), r.criticalPath());
    }

    @Test
    void parallelBranchesTakeTheMaximum() {
        var r = engine.run(chain(), 7L);
        // A(2)->B(3)->C(4) = 9 beats A(2)+D(5) = 7
        assertEquals(9.0, r.project().p50(), 1e-9);
        assertEquals(List.of("a", "b", "c"), r.criticalPath());
        assertEquals(0.0, r.nodes().stream().filter(n -> n.id().equals("d")).findFirst().orElseThrow().criticality());
    }

    @Test
    void sameSeedIsBitIdentical() {
        ProcessGraph g = randomGraph();
        var a = engine.run(g, new SimulationEngine.Config(2000, 123456789L, 40.0));
        var b = engine.run(g, new SimulationEngine.Config(2000, 123456789L, 40.0));
        assertEquals(a.project().p10(), b.project().p10(), 0.0);
        assertEquals(a.project().p50(), b.project().p50(), 0.0);
        assertEquals(a.project().p90(), b.project().p90(), 0.0);
        assertEquals(a.criticalPath(), b.criticalPath());
        assertEquals(a.failProbability(), b.failProbability());
        assertEquals(a.expectedCost(), b.expectedCost(), 0.0);
    }

    @Test
    void differentSeedMovesTheDistribution() {
        ProcessGraph g = randomGraph();
        var a = engine.run(g, new SimulationEngine.Config(2000, 1L, null));
        var b = engine.run(g, new SimulationEngine.Config(2000, 2L, null));
        assertNotEquals(a.project().p50(), b.project().p50());
        // but not wildly: both estimate the same model
        assertTrue(Math.abs(a.project().p50() - b.project().p50()) / a.project().p50() < 0.15);
    }

    @Test
    void p10LeP50LeP90() {
        var r = engine.run(randomGraph(), new SimulationEngine.Config(3000, 99L, null));
        assertTrue(r.project().p10() <= r.project().p50());
        assertTrue(r.project().p50() <= r.project().p90());
        assertEquals(r.iterations(), 3000);
    }

    @Test
    void sensitivityShiftsDuration() {
        GraphNode n = new GraphNode("n", "Process.Linear", "n", null, new Distribution.Fixed(10.0), "d",
                Map.of("resources", 2.0), Map.of("resources", -0.25), 100.0, List.of());
        ProcessGraph g = new ProcessGraph("g", "sensitivity", List.of(n), Map.of());

        var base = engine.run(g, Map.of(), new SimulationEngine.Config(10, 1L, null));
        assertEquals(10.0, base.project().p50(), 1e-9);

        // +2 resources => factor 1 + (-0.25 * 2) = 0.5
        var faster = engine.run(g, Map.of("n", Map.of("resources", 4.0)), new SimulationEngine.Config(10, 1L, null));
        assertEquals(5.0, faster.project().p50(), 1e-9);

        // factor clamps at 0.05 instead of going negative
        var absurd = engine.run(g, Map.of("n", Map.of("resources", 100.0)), new SimulationEngine.Config(10, 1L, null));
        assertEquals(0.5, absurd.project().p50(), 0.001);
    }

    @Test
    void deadlineProducesFailureProbability() {
        var r = engine.run(randomGraph(), new SimulationEngine.Config(4000, 5L, 1.0));
        assertEquals(1.0, r.failProbability());
        var r2 = engine.run(randomGraph(), new SimulationEngine.Config(4000, 5L, 1_000.0));
        assertEquals(0.0, r2.failProbability());
    }

    @Test
    void criticalitySumsOverOne() {
        var r = engine.run(randomGraph(), new SimulationEngine.Config(1000, 3L, null));
        double sum = r.nodes().stream().mapToDouble(SimulationEngine.NodeStat::criticality).sum();
        assertTrue(sum >= 1.0, "a path always has at least one node, sum was " + sum);
        assertTrue(sum <= r.nodes().size());
    }

    private static ProcessGraph randomGraph() {
        return new ProcessGraph("rg", "random", List.of(
                new GraphNode("a", "Process.Linear", "Intake", null,
                        new Distribution.Triangular(5, 8, 15), "d", Map.of("team", 2.0),
                        Map.of("team", -0.2), 120.0, List.of("b", "c")),
                new GraphNode("b", "Process.Linear", "Review", null,
                        new Distribution.Triangular(10, 14, 25), "d", Map.of("team", 1.0),
                        Map.of(), 340.0, List.of("d")),
                new GraphNode("c", "Process.Parallel", "Evidence", null,
                        new Distribution.LogNormal(2.4, 0.3), "d", Map.of(),
                        Map.of(), 210.0, List.of("d")),
                new GraphNode("d", "Process.Linear", "Decision", null,
                        new Distribution.Triangular(3, 4, 9), "d", Map.of(),
                        Map.of(), 900.0, List.of())), Map.of());
    }
}
