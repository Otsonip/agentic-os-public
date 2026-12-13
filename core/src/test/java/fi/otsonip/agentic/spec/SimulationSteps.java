package fi.otsonip.agentic.spec;

import fi.otsonip.agentic.core.graph.ProcessGraph;
import fi.otsonip.agentic.core.graph.ProcessGraph.GraphNode;
import fi.otsonip.agentic.core.sim.Distribution;
import fi.otsonip.agentic.core.sim.SimulationEngine;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class SimulationSteps {

    private final SimulationEngine engine = new SimulationEngine();

    private ProcessGraph graph;
    private String sensitiveNodeId;
    private SimulationEngine.Result first;
    private SimulationEngine.Result second;
    private RuntimeException failure;

    private static GraphNode fixed(String id, double days, String... children) {
        return new GraphNode(id, "Process.Linear", id, null, new Distribution.Fixed(days), "d",
                Map.of(), Map.of(), 0.0, List.of(children));
    }

    private static GraphNode stochastic(String id, double min, double mode, double max, String... children) {
        return new GraphNode(id, "Process.Linear", id, null, new Distribution.Triangular(min, mode, max), "d",
                Map.of(), Map.of(), 0.0, List.of(children));
    }

    @Given("a chain of {double}, {double} and {double} days")
    public void chain(double a, double b, double c) {
        graph = new ProcessGraph("g", "chain", List.of(
                fixed("a", a, "b"), fixed("b", b, "c"), fixed("c", c)), Map.of());
    }

    @Given("a chain of {double}, {double} and {double} days with a parallel branch of {double} days")
    public void chainWithBranch(double a, double b, double c, double branch) {
        graph = new ProcessGraph("g", "chain+branch", List.of(
                fixed("a", a, "b"), fixed("b", b, "c"), fixed("c", c), fixed("d", branch)), Map.of());
    }

    @Given("a stochastic three-node graph")
    public void stochasticGraph() {
        graph = new ProcessGraph("g", "stochastic", List.of(
                stochastic("a", 5, 8, 15, "b", "c"),
                stochastic("b", 10, 14, 25, "d"),
                stochastic("c", 6, 11, 19, "d"),
                stochastic("d", 3, 5, 9)), Map.of());
    }

    @Given("a node of {double} days that shrinks {double} percent per resource unit with {double} resources")
    public void sensitiveNode(double days, double percent, double resources) {
        sensitiveNodeId = "n";
        graph = new ProcessGraph("g", "sensitive", List.of(
                new GraphNode("n", "Process.Linear", "n", null, new Distribution.Fixed(days), "d",
                        Map.of("resources", resources),
                        Map.of("resources", -percent / 100.0), 0.0, List.of())), Map.of());
    }

    @When("the simulation runs with seed {long}")
    public void runWithSeed(long seed) {
        first = engine.run(graph, seed);
    }

    @When("the simulation runs twice with seed {long}")
    public void runTwice(long seed) {
        first = engine.run(graph, seed);
        second = engine.run(graph, seed);
    }

    @When("the simulation runs with seed {long} and seed {long}")
    public void runTwoSeeds(long s1, long s2) {
        first = engine.run(graph, s1);
        second = engine.run(graph, s2);
    }

    @When("resources change to {double}")
    public void changeResources(double value) {
        first = engine.run(graph, Map.of(sensitiveNodeId, Map.of("resources", value)),
                new SimulationEngine.Config(2000, 1L, null));
    }

    @When("the simulation is attempted")
    public void attempt() {
        try {
            engine.run(graph, 1L);
        } catch (RuntimeException e) {
            failure = e;
        }
    }

    @Then("the median duration is {double}")
    public void medianIs(double expected) {
        assertEquals(expected, first.project().p50(), 1e-9);
    }

    @Then("the median duration is greater than {double}")
    public void medianGreaterThan(double floor) {
        assertTrue(first.project().p50() > floor, "median was " + first.project().p50());
    }

    @Then("the critical path is {string}")
    public void criticalPath(String expected) {
        assertEquals(expected, String.join(", ", first.criticalPath()));
    }

    @Then("both runs report the same median")
    public void sameMedian() {
        assertEquals(first.project().p50(), second.project().p50(), 0.0,
                "same seed must produce a bit-identical median");
        assertEquals(first.project().p90(), second.project().p90(), 0.0);
    }

    @Then("the medians differ")
    public void mediansDiffer() {
        assertNotEquals(first.project().p50(), second.project().p50());
    }

    @Then("the medians are within {double} percent of each other")
    public void mediansClose(double percent) {
        double a = first.project().p50();
        double b = second.project().p50();
        double delta = Math.abs(a - b) / Math.max(a, b) * 100.0;
        assertTrue(delta <= percent, "delta was " + delta + " % (a=" + a + ", b=" + b + ")");
    }

    @Then("the p10 is at most the median")
    public void p10LeMedian() {
        assertTrue(first.project().p10() <= first.project().p50());
    }

    @Then("the median is at most the p90")
    public void medianLeP90() {
        assertTrue(first.project().p50() <= first.project().p90());
    }

    @Given("a graph with a cycle")
    public void cyclicGraph() {
        graph = new ProcessGraph("g", "cycle", List.of(
                fixed("a", 1, "b"), fixed("b", 1, "a")), Map.of());
    }

    @Then("it fails with a validation error")
    public void validationError() {
        assertTrue(failure != null, "expected a validation failure, nothing was thrown");
        assertTrue(failure.getMessage().contains("cyclic") || failure.getMessage().contains("cycle"),
                "unexpected message: " + failure.getMessage());
    }
}
