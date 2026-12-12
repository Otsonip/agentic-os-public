package fi.otsonip.agentic.core.graph;

import fi.otsonip.agentic.core.graph.ProcessGraph.GraphNode;
import fi.otsonip.agentic.core.validation.ValidationResult;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Structural gate for a {@link ProcessGraph}: every error is collected, not just the first. */
public final class GraphValidator {

    public static final int MAX_NODES = 2000;

    private GraphValidator() {
    }

    public static ValidationResult validate(ProcessGraph graph) {
        List<String> errors = new ArrayList<>();
        if (graph == null) {
            return ValidationResult.failed(List.of("graph is null"));
        }
        if (graph.nodes().isEmpty()) {
            return ValidationResult.failed(List.of("graph has no nodes"));
        }
        if (graph.nodes().size() > MAX_NODES) {
            errors.add("too many nodes: " + graph.nodes().size() + " > " + MAX_NODES);
        }

        Map<String, GraphNode> byId = new HashMap<>();
        for (GraphNode n : graph.nodes()) {
            if (n.id() == null || n.id().isBlank()) {
                errors.add("node with blank id");
                continue;
            }
            if (byId.put(n.id(), n) != null) {
                errors.add("duplicate node id: " + n.id());
            }
            if (n.duration() == null) {
                errors.add("node '" + n.id() + "' has no duration distribution");
            }
            if (n.cost() < 0) {
                errors.add("node '" + n.id() + "' has negative cost");
            }
            for (String key : n.sensitivity().keySet()) {
                if (!n.parameters().containsKey(key)) {
                    errors.add("node '" + n.id() + "' has sensitivity for unknown parameter '" + key + "'");
                }
            }
        }
        if (!errors.isEmpty()) {
            return ValidationResult.failed(errors);
        }

        for (GraphNode n : graph.nodes()) {
            for (String child : n.children()) {
                if (child == null || !byId.containsKey(child)) {
                    errors.add("node '" + n.id() + "' references missing child '" + child + "'");
                } else if (child.equals(n.id())) {
                    errors.add("node '" + n.id() + "' is its own child");
                }
            }
        }
        if (!errors.isEmpty()) {
            return ValidationResult.failed(errors);
        }

        List<String> cycle = findCycle(graph, byId);
        if (!cycle.isEmpty()) {
            errors.add("graph is cyclic: " + String.join(" -> ", cycle));
        }
        return ValidationResult.of(errors);
    }

    /** Kahn's algorithm; returns an empty list when acyclic, otherwise one cycle witness. */
    public static List<String> findCycle(ProcessGraph graph, Map<String, GraphNode> byId) {
        Map<String, Integer> indegree = new HashMap<>();
        for (GraphNode n : graph.nodes()) {
            indegree.putIfAbsent(n.id(), 0);
        }
        for (GraphNode n : graph.nodes()) {
            for (String c : n.children()) {
                indegree.merge(c, 1, Integer::sum);
            }
        }
        Deque<String> queue = new ArrayDeque<>();
        for (var e : indegree.entrySet()) {
            if (e.getValue() == 0) {
                queue.add(e.getKey());
            }
        }
        int visited = 0;
        while (!queue.isEmpty()) {
            String id = queue.poll();
            visited++;
            for (String c : byId.get(id).children()) {
                if (indegree.merge(c, -1, Integer::sum) == 0) {
                    queue.add(c);
                }
            }
        }
        if (visited == graph.nodes().size()) {
            return List.of();
        }
        // Walk forward through any node still carrying indegree > 0 to show a witness cycle.
        List<String> witness = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        String cursor = indegree.entrySet().stream()
                .filter(e -> e.getValue() > 0)
                .map(Map.Entry::getKey)
                .sorted()
                .findFirst()
                .orElse(null);
        while (cursor != null && seen.add(cursor)) {
            witness.add(cursor);
            String next = null;
            for (String c : byId.get(cursor).children()) {
                if (indegree.getOrDefault(c, 0) > 0) {
                    next = c;
                    break;
                }
            }
            cursor = next;
        }
        if (cursor != null) {
            witness.add(cursor);
        }
        return witness;
    }

    /**
     * Topological order (Kahn, deterministic tie-break by node id) so that the same graph always
     * yields the same sampling order and therefore the same results for a given seed.
     */
    public static List<GraphNode> topologicalOrder(ProcessGraph graph) {
        Map<String, GraphNode> byId = graph.byId();
        Map<String, Integer> indegree = new HashMap<>();
        for (GraphNode n : graph.nodes()) {
            indegree.put(n.id(), 0);
        }
        for (GraphNode n : graph.nodes()) {
            for (String c : n.children()) {
                indegree.merge(c, 1, Integer::sum);
            }
        }
        java.util.PriorityQueue<String> ready = new java.util.PriorityQueue<>();
        indegree.forEach((id, deg) -> {
            if (deg == 0) {
                ready.add(id);
            }
        });
        List<GraphNode> out = new ArrayList<>(graph.nodes().size());
        while (!ready.isEmpty()) {
            String id = ready.poll();
            out.add(byId.get(id));
            for (String c : byId.get(id).children()) {
                if (indegree.merge(c, -1, Integer::sum) == 0) {
                    ready.add(c);
                }
            }
        }
        if (out.size() != graph.nodes().size()) {
            throw new IllegalStateException("graph is cyclic");
        }
        return out;
    }
}
