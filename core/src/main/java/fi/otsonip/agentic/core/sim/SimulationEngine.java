package fi.otsonip.agentic.core.sim;

import fi.otsonip.agentic.core.graph.GraphValidator;
import fi.otsonip.agentic.core.graph.ProcessGraph;
import fi.otsonip.agentic.core.graph.ProcessGraph.GraphNode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Deterministic Monte-Carlo process simulator.
 *
 * <p>Model: every node draws a duration from its distribution; a node cannot start before all of
 * its predecessors finish; the project finishes when every node has finished. That is a
 * <em>max-plus</em> dynamic programme over the DAG — {@code finish(n) = duration(n) + max(finish(preds))}
 * — evaluated once per iteration. The project duration is {@code max(finish(all))}, which is the
 * critical path length for that sample.
 *
 * <p>Determinism contract:
 * <ul>
 *   <li>one {@link DeterministicRng} per run, seeded only by {@link Config#seed()},</li>
 *   <li>sampling happens in topological order with a deterministic tie-break,</li>
 *   <li>transcendentals use {@link StrictMath},</li>
 *   <li>no parallelism, no wall-clock influence on the numbers.</li>
 * </ul>
 * Consequence: the same (graph, overrides, seed, iterations) produces bit-identical output on any
 * machine. That property is what makes the UI reproducible and the TLA+ replay invariant testable.
 */
public final class SimulationEngine {

    public static final int DEFAULT_ITERATIONS = 5000;
    public static final int MAX_ITERATIONS = 200_000;
    public static final int BINS = 24;

    public static final class Config {
        private final int iterations;
        private final long seed;
        private final Double deadline;

        public Config(int iterations, long seed, Double deadline) {
            this.iterations = iterations <= 0 ? DEFAULT_ITERATIONS : Math.min(iterations, MAX_ITERATIONS);
            this.seed = seed;
            this.deadline = deadline;
        }

        public static Config of(long seed) {
            return new Config(DEFAULT_ITERATIONS, seed, null);
        }

        public int iterations() {
            return iterations;
        }

        public long seed() {
            return seed;
        }

        public Double deadline() {
            return deadline;
        }
    }

    public record Percentiles(double p10, double p50, double p90, double mean, double sd, double min, double max) {
    }

    public record NodeStat(
            String id,
            String label,
            String type,
            String unit,
            double expectedDuration,
            double p10,
            double p50,
            double p90,
            double criticality,
            double parameterFactor,
            double cost) {
    }

    public record Result(
            String graphId,
            long seed,
            int iterations,
            double latencyMicros,
            String unit,
            Percentiles project,
            double[] histogramBins,
            int[] histogramCounts,
            List<NodeStat> nodes,
            List<String> criticalPath,
            List<String> bottlenecks,
            Double failProbability,
            double expectedCost,
            double sensitivityGap) {
    }

    /** Runs with no parameter overrides. */
    public Result run(ProcessGraph graph, long seed) {
        return run(graph, Map.of(), new Config(DEFAULT_ITERATIONS, seed, null));
    }

    /** Runs with no parameter overrides. */
    public Result run(ProcessGraph graph, Config config) {
        return run(graph, Map.of(), config);
    }

    /**
     * @param overrides nodeId -> parameter -> new value; parameters absent from the map keep
     *                  their baseline value from the node
     */
    public Result run(ProcessGraph graph, Map<String, Map<String, Double>> overrides, Config config) {
        long started = System.nanoTime();
        GraphValidator.validate(graph).throwIfInvalid();

        List<GraphNode> order = GraphValidator.topologicalOrder(graph);
        int n = order.size();
        Map<String, Integer> index = new HashMap<>();
        for (int i = 0; i < n; i++) {
            index.put(order.get(i).id(), i);
        }

        int[][] preds = new int[n][];
        for (int i = 0; i < n; i++) {
            preds[i] = new int[0];
        }
        for (int i = 0; i < n; i++) {
            for (String c : order.get(i).children()) {
                int ci = index.get(c);
                int[] old = preds[ci];
                int[] next = new int[old.length + 1];
                System.arraycopy(old, 0, next, 0, old.length);
                next[old.length] = i;
                preds[ci] = next;
            }
        }

        double[] factor = new double[n];
        double[] cost = new double[n];
        String unit = "d";
        double totalCost = 0.0;
        for (int i = 0; i < n; i++) {
            GraphNode node = order.get(i);
            Map<String, Double> eff = new LinkedHashMap<>(node.parameters());
            Map<String, Double> o = overrides.get(node.id());
            if (o != null) {
                eff.putAll(o);
            }
            factor[i] = node.parameterFactor(eff);
            cost[i] = node.cost();
            totalCost += node.cost();
            if (node.unit() != null && !node.unit().isBlank()) {
                unit = node.unit();
            }
        }

        int iters = config.iterations();
        double[] finish = new double[n];
        double[][] nodeSamples = new double[n][iters];
        double[] project = new double[iters];
        int[] criticality = new int[n];
        int[] onPath = new int[n];

        DeterministicRng rng = new DeterministicRng(config.seed());
        for (int it = 0; it < iters; it++) {
            for (int i = 0; i < n; i++) {
                double sampled = order.get(i).duration().sample(rng) * factor[i];
                if (sampled < 0.0) {
                    sampled = 0.0;
                }
                nodeSamples[i][it] = sampled;
                double start = 0.0;
                int[] p = preds[i];
                for (int k = 0; k < p.length; k++) {
                    if (finish[p[k]] > start) {
                        start = finish[p[k]];
                    }
                }
                finish[i] = start + sampled;
            }
            int last = 0;
            double best = Double.NEGATIVE_INFINITY;
            for (int i = 0; i < n; i++) {
                if (finish[i] > best) {
                    best = finish[i];
                    last = i;
                }
            }
            project[it] = best;

            java.util.Arrays.fill(onPath, 0);
            int cursor = last;
            while (cursor >= 0) {
                onPath[cursor] = 1;
                int bestPred = -1;
                double bestFinish = Double.NEGATIVE_INFINITY;
                for (int p : preds[cursor]) {
                    if (finish[p] > bestFinish) {
                        bestFinish = finish[p];
                        bestPred = p;
                    }
                }
                cursor = bestPred;
            }
            for (int i = 0; i < n; i++) {
                if (onPath[i] == 1) {
                    criticality[i]++;
                }
            }
        }

        double[] sortedProject = project.clone();
        java.util.Arrays.sort(sortedProject);
        Percentiles projectPct = percentiles(sortedProject);

        List<NodeStat> stats = new ArrayList<>(n);
        double[] nodeP50 = new double[n];
        for (int i = 0; i < n; i++) {
            double[] s = nodeSamples[i].clone();
            java.util.Arrays.sort(s);
            Percentiles p = percentiles(s);
            nodeP50[i] = p.p50();
            stats.add(new NodeStat(
                    order.get(i).id(),
                    order.get(i).label() == null ? order.get(i).id() : order.get(i).label(),
                    order.get(i).type(),
                    order.get(i).unit(),
                    p.mean(),
                    p.p10(),
                    p.p50(),
                    p.p90(),
                    (double) criticality[i] / iters,
                    factor[i],
                    cost[i]));
        }

        List<String> criticalPath = typicalCriticalPath(order, preds, nodeSamples, sortedProject, project, iters);

        List<String> bottlenecks = stats.stream()
                .filter(s -> s.criticality() >= 0.25)
                .sorted((a, b) -> Double.compare(b.criticality(), a.criticality()))
                .limit(5)
                .map(NodeStat::id)
                .toList();

        double[] bins = new double[BINS];
        int[] counts = new int[BINS];
        double min = sortedProject[0];
        double max = sortedProject[sortedProject.length - 1];
        double span = max - min;
        for (int b = 0; b < BINS; b++) {
            bins[b] = min + span * b / (BINS - 1.0);
        }
        if (span <= 0.0) {
            counts[0] = sortedProject.length;
        } else {
            for (double v : sortedProject) {
                int idx = (int) ((v - min) / span * (BINS - 1));
                idx = Math.max(0, Math.min(BINS - 1, idx));
                counts[idx]++;
            }
        }

        Double failProb = null;
        if (config.deadline() != null) {
            int over = 0;
            for (double v : sortedProject) {
                if (v > config.deadline()) {
                    over++;
                }
            }
            failProb = (double) over / sortedProject.length;
        }

        double latencyMicros = (System.nanoTime() - started) / 1000.0;
        return new Result(
                graph.id(), config.seed(), iters, latencyMicros, unit,
                projectPct, bins, counts, List.copyOf(stats), criticalPath, bottlenecks,
                failProb, totalCost, span);
    }

    /**
     * Critical path of the iteration whose total duration is closest to the median: the
     * "typical" path a planner cares about, not the best or the worst case. One DP pass over the
     * topological order, so it stays O(V+E).
     */
    private static List<String> typicalCriticalPath(List<GraphNode> order, int[][] preds,
                                                    double[][] nodeSamples, double[] sortedProject,
                                                    double[] project, int iters) {
        double median = quantile(sortedProject, 0.5);
        int bestIt = 0;
        double bestDelta = Double.MAX_VALUE;
        for (int i = 0; i < iters; i++) {
            double d = Math.abs(project[i] - median);
            if (d < bestDelta) {
                bestDelta = d;
                bestIt = i;
            }
        }
        double[] finish = new double[order.size()];
        for (int i = 0; i < order.size(); i++) {
            double start = 0.0;
            for (int p : preds[i]) {
                if (finish[p] > start) {
                    start = finish[p];
                }
            }
            finish[i] = start + nodeSamples[i][bestIt];
        }
        int last = 0;
        for (int i = 1; i < order.size(); i++) {
            if (finish[i] > finish[last]) {
                last = i;
            }
        }
        List<String> path = new ArrayList<>();
        int cursor = last;
        int guard = 0;
        while (cursor >= 0 && guard++ < 4096) {
            path.add(order.get(cursor).id());
            int bestPred = -1;
            double bestFinish = Double.NEGATIVE_INFINITY;
            for (int p : preds[cursor]) {
                if (finish[p] > bestFinish) {
                    bestFinish = finish[p];
                    bestPred = p;
                }
            }
            cursor = bestPred;
        }
        java.util.Collections.reverse(path);
        return List.copyOf(path);
    }

    /** R-7 / numpy-default linear interpolation quantiles over an already sorted array. */
    public static double quantile(double[] sorted, double q) {
        if (sorted.length == 0) {
            return Double.NaN;
        }
        if (sorted.length == 1) {
            return sorted[0];
        }
        double pos = q * (sorted.length - 1);
        int lo = (int) StrictMath.floor(pos);
        int hi = Math.min(lo + 1, sorted.length - 1);
        double frac = pos - lo;
        return sorted[lo] * (1.0 - frac) + sorted[hi] * frac;
    }

    private static Percentiles percentiles(double[] sorted) {
        double mean = 0.0;
        for (double v : sorted) {
            mean += v;
        }
        mean /= sorted.length;
        double var = 0.0;
        for (double v : sorted) {
            double d = v - mean;
            var += d * d;
        }
        double sd = StrictMath.sqrt(var / sorted.length);
        return new Percentiles(
                quantile(sorted, 0.10),
                quantile(sorted, 0.50),
                quantile(sorted, 0.90),
                mean, sd,
                sorted[0], sorted[sorted.length - 1]);
    }
}
