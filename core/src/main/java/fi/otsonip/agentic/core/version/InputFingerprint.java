package fi.otsonip.agentic.core.version;

import com.fasterxml.jackson.databind.ObjectMapper;
import fi.otsonip.agentic.core.graph.ProcessGraph;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The fingerprint of everything that can change the numbers: the graph structure, its durations and
 * parameters, the seed, the iteration count, and the parameter overrides.
 *
 * <p>It exists so a version can answer the question a chart cannot: <em>did the number change because
 * the input changed, or because the view changed?</em> Two versions with the same fingerprint and
 * different numbers are a bug; a different fingerprint explains the difference.
 *
 * <p>The fingerprint is order-independent (nodes are sorted) and covers the whole shape of the input,
 * not just its id — otherwise editing a duration would look like "nothing changed".
 */
public final class InputFingerprint {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private InputFingerprint() {
    }

    public static String of(ProcessGraph graph, long seed, int iterations,
                            Map<String, Map<String, Double>> overrides) {
        Map<String, Object> canonical = new TreeMap<>();
        canonical.put("graph", graph == null ? "" : graph.id());
        canonical.put("seed", seed);
        canonical.put("iterations", iterations);
        canonical.put("nodes", graph == null ? List.of() : canonicalNodes(graph));
        canonical.put("overrides", canonicalOverrides(overrides));
        try {
            String json = MAPPER.writeValueAsString(canonical);
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(json.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("fingerprint failed: " + e.getMessage(), e);
        }
    }

    private static List<String> canonicalNodes(ProcessGraph graph) {
        List<String> nodes = new ArrayList<>();
        List<ProcessGraph.GraphNode> sorted = new ArrayList<>(graph.nodes());
        sorted.sort((a, b) -> a.id().compareTo(b.id()));
        for (ProcessGraph.GraphNode n : sorted) {
            List<String> children = new ArrayList<>(n.children());
            Collections.sort(children);
            nodes.add(n.id() + "|" + n.type() + "|" + n.duration() + "|" + n.unit() + "|"
                    + new TreeMap<>(n.parameters()) + "|" + String.join(",", children) + "|" + n.cost());
        }
        return nodes;
    }

    private static List<String> canonicalOverrides(Map<String, Map<String, Double>> overrides) {
        List<String> out = new ArrayList<>();
        if (overrides == null) {
            return out;
        }
        for (Map.Entry<String, Map<String, Double>> node : new TreeMap<>(overrides).entrySet()) {
            out.add(node.getKey() + "=" + new TreeMap<>(node.getValue()));
        }
        return out;
    }
}
