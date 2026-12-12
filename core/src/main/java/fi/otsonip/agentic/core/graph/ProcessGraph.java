package fi.otsonip.agentic.core.graph;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import fi.otsonip.agentic.core.sim.Distribution;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * A domain-agnostic process: nodes with a duration model and a directed acyclic edge set.
 *
 * <p>The engine knows nothing about law, manufacturing or finance. A node carries an eff000ort
 * distribution, baseline parameters and a linear sensitivity of its duration to those
 * parameters, which is what makes an interactive "what-if" possible without re-running an LLM.
 *
 * <p>{@code sensitivity} is a first-order surrogate, deliberately: for a 1-unit change in
 * parameter {@code p} the node duration scales by {@code 1 + sum(sensitivity[p] * (p - base[p]))}.
 * It is documented, monotone and cheap. A learned surrogate can replace it later behind the same
 * graph format.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ProcessGraph(
        String id,
        String title,
        List<GraphNode> nodes,
        Map<String, Object> meta) {

    public ProcessGraph {
        nodes = nodes == null ? List.of() : List.copyOf(nodes);
        meta = meta == null ? Map.of() : Map.copyOf(meta);
    }

    public Map<String, GraphNode> byId() {
        Map<String, GraphNode> m = new LinkedHashMap<>();
        for (GraphNode n : nodes) {
            m.put(n.id(), n);
        }
        return m;
    }

    public Optional<GraphNode> node(String nodeId) {
        return nodes.stream().filter(n -> n.id().equals(nodeId)).findFirst();
    }

    /** Reporting unit of the graph, taken from the first node that declares one. */
    public String unit() {
        for (GraphNode n : nodes) {
            if (n.unit() != null && !n.unit().isBlank()) {
                return n.unit();
            }
        }
        return "d";
    }

    /**
     * A single simulated step of a process.
     *
     * @param id          stable id, also used as the what-if target
     * @param type        catalog type, e.g. {@code Process.Linear}, {@code Document.Evidence}
     * @param label       human label
     * @param description optional longer text
     * @param duration    duration distribution in {@code unit}
     * @param unit        unit of the duration, e.g. {@code d}, {@code h}, {@code EUR}
     * @param parameters  baseline parameter values (e.g. {@code resources: 2})
     * @param sensitivity relative change of duration per 1.0 change of a parameter
     * @param cost        fixed cost contributed per execution, in the graph's cost unit
     * @param children    successor node ids
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record GraphNode(
            String id,
            String type,
            String label,
            String description,
            Distribution duration,
            String unit,
            Map<String, Double> parameters,
            Map<String, Double> sensitivity,
            double cost,
            List<String> children) {

        public GraphNode {
            parameters = parameters == null ? Map.of() : Map.copyOf(parameters);
            sensitivity = sensitivity == null ? Map.of() : Map.copyOf(sensitivity);
            children = children == null ? List.of() : List.copyOf(children);
            unit = unit == null || unit.isBlank() ? "d" : unit;
        }

        public static GraphNode of(String id, String type, String label, Distribution duration) {
            return new GraphNode(id, type, label, null, duration, "d", Map.of(), Map.of(), 0.0, List.of());
        }

        public GraphNode withChildren(String... ids) {
            return new GraphNode(id, type, label, description, duration, unit, parameters, sensitivity, cost, List.of(ids));
        }

        /**
         * Multiplicative duration factor for a parameter vector, clamped to [0.05, 20].
         * Returns 1.0 when there are no parameters or no sensitivity.
         */
        public double parameterFactor(Map<String, Double> effective) {
            if (sensitivity.isEmpty() || effective.isEmpty()) {
                return 1.0;
            }
            double acc = 1.0;
            for (var e : sensitivity.entrySet()) {
                double base = parameters.getOrDefault(e.getKey(), 0.0);
                double now = effective.getOrDefault(e.getKey(), base);
                acc += e.getValue() * (now - base);
            }
            return Math.min(20.0, Math.max(0.05, acc));
        }
    }
}
