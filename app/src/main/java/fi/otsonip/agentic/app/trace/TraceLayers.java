package fi.otsonip.agentic.app.trace;

import fi.otsonip.agentic.app.coord.WorkflowService;
import fi.otsonip.agentic.app.state.Db;
import fi.otsonip.agentic.core.trace.TraceArtifact;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The two layers the trace was missing, read from the stores that already have the facts.
 *
 * <p>END-TO-END-TRACE §6 said execution and topology "exist as a ledger and a workflow graph, not as layers". This
 * turns them into layers without inventing a second truth: execution is an aggregate over the {@code events}
 * table, topology is the workflow templates plus the egress verdicts. Neither is a new store, and neither is a
 * model call.
 *
 * <p>The aggregates are deliberately coarse — a layer is a row in a view, not a query tool. What matters is that
 * the number in the layer is the number in the ledger.
 */
public final class TraceLayers {

    /** The pseudo-step that holds what is true of the run rather than of one step. */
    public static final String STORES = "stores";

    private TraceLayers() {
    }

    /** One row per event kind seen in the window, with the count and the median duration. */
    public static List<TraceArtifact> execution(Db db, int limit) {
        Map<String, List<Long>> byKind = new LinkedHashMap<>();
        try (var rs = db.query("SELECT kind, ms FROM events ORDER BY ts DESC LIMIT " + Math.max(1, limit))) {
            while (rs.next()) {
                byKind.computeIfAbsent(rs.getString(1), k -> new ArrayList<>()).add(rs.getLong(2));
            }
        } catch (SQLException e) {
            return List.of();
        }
        List<TraceArtifact> out = new ArrayList<>();
        for (Map.Entry<String, List<Long>> e : byKind.entrySet()) {
            List<Long> ms = new ArrayList<>(e.getValue());
            java.util.Collections.sort(ms);
            long p50 = ms.get((ms.size() - 1) / 2);
            // Not about one step: the ledger aggregates across the run, so they live in the "stores" slice
            // rather than silently belonging to no slice at all.
            out.add(new TraceArtifact("exec:" + e.getKey(), "execution", List.of(STORES), "data/ops.db",
                    e.getKey() + " — " + ms.size() + " row(s), median " + p50 + " ms",
                    "measured", Map.of("kind", e.getKey(), "rows", ms.size(), "p50Ms", p50), List.of()));
        }
        return out;
    }

    /** The workflow graph as a layer: what a step belongs to, who owns it, and where the gates are. */
    public static List<TraceArtifact> topology(WorkflowService workflows) {
        List<TraceArtifact> out = new ArrayList<>();
        for (String name : workflows.names()) {
            WorkflowService.Shape shape = workflows.shape(name);
            // The steps are in the data, not in the slice key: a topology row that named all six steps appeared
            // once per step, which is repetition pretending to be detail.
            out.add(new TraceArtifact("topo:" + name, "topology", List.of(STORES), "workflows/" + name + ".json",
                    name + " — " + shape.steps().size() + " step(s), " + shape.gates() + " gate(s), agents: "
                            + String.join(", ", shape.agents()),
                    "from the graph",
                    Map.of("steps", shape.steps().size(), "gates", shape.gates(),
                            "agents", shape.agents().size(), "stepIds", shape.steps()), List.of()));
        }
        return out;
    }

    /** The egress verdicts as one row: how many doors were opened and how many were refused. */
    public static TraceArtifact egress(Db db, int limit) {
        long allow = 0;
        long deny = 0;
        try (var rs = db.query("SELECT outcome, COUNT(*) FROM events WHERE kind='egress' GROUP BY outcome")) {
            while (rs.next()) {
                if ("allow".equalsIgnoreCase(rs.getString(1))) {
                    allow = rs.getLong(2);
                } else {
                    deny += rs.getLong(2);
                }
            }
        } catch (SQLException e) {
            return null;
        }
        if (allow == 0 && deny == 0) {
            return null;
        }
        return new TraceArtifact("topo:egress", "topology", List.of(STORES), "data/ops.db",
                "egress — " + allow + " allowed, " + deny + " refused", "measured",
                Map.of("allow", allow, "deny", deny), List.of());
    }
}
