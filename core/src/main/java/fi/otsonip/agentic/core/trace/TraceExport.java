package fi.otsonip.agentic.core.trace;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The trace as a file. No timestamp: an export that changes every time it is run cannot be diffed,
 * and a diff is the only reason to export a trace at all.
 */
public final class TraceExport {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private TraceExport() {
    }

    public static String json(TraceModel model) {
        ObjectNode root = MAPPER.createObjectNode();
        root.put("trace", "trace@1");
        root.put("hash", TraceCompiler.hash(model));
        ArrayNode artifacts = root.putArray("artifacts");
        List<TraceArtifact> sorted = new ArrayList<>(model.artifacts());
        sorted.sort(Comparator.comparing(TraceArtifact::id));
        for (TraceArtifact a : sorted) {
            ObjectNode o = artifacts.addObject();
            o.put("id", a.id());
            o.put("layer", a.layer());
            ArrayNode steps = o.putArray("steps");
            a.steps().forEach(steps::add);
            o.put("source", a.source());
            o.put("title", a.title());
            o.put("status", a.status());
        }
        ArrayNode gaps = root.putArray("gaps");
        for (TraceModel.Gap g : model.gaps()) {
            ObjectNode o = gaps.addObject();
            o.put("source", g.source());
            o.put("id", g.id());
            o.put("reason", g.reason());
        }
        try {
            return MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(root) + "\n";
        } catch (Exception e) {
            throw new IllegalStateException("export failed: " + e.getMessage(), e);
        }
    }

    /** Human-readable: one section per step, every line followed by the file it came from. */
    public static String markdown(TraceModel model) {
        StringBuilder sb = new StringBuilder();
        sb.append("# Trace\n\n");
        sb.append("hash: `").append(TraceCompiler.hash(model)).append("`\n\n");
        sb.append("| step | layer | title | source | status |\n");
        sb.append("|---|---|---|---|---|\n");
        for (var slice : TraceSlice.of(model)) {
            for (var entry : slice.byLayer().entrySet()) {
                for (TraceArtifact a : entry.getValue()) {
                    sb.append("| ").append(slice.step()).append(" | ").append(a.layer()).append(" | ")
                            .append(escape(a.title())).append(" | `").append(a.source()).append("` | ")
                            .append(a.status()).append(" |\n");
                }
            }
        }
        if (!model.gaps().isEmpty()) {
            sb.append("\n## Aukot\n\n");
            for (TraceModel.Gap g : model.gaps()) {
                sb.append("- ").append(escape(g.reason())).append(" — `").append(g.source()).append("`\n");
            }
        }
        return sb.toString();
    }

    private static String escape(String s) {
        return s == null ? "" : s.replace("|", "\\|").replace("\n", " ");
    }
}
