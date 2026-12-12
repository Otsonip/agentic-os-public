package fi.otsonip.agentic.core.trace;

import java.util.List;
import java.util.Map;

/**
 * One piece of the trace: a thing the product does, written down in the document that owns it.
 *
 * <p>The fields are the contract in {@code docs/TRACE.md}. Nothing here is derived from the model's
 * prose — {@code title} is a quotation, {@code source} points at the line it was quoted from, and
 * {@code status} comes from a run, not from optimism.
 */
public record TraceArtifact(
        String id,
        String layer,
        List<String> steps,
        String source,
        String title,
        String status,
        Map<String, Object> data,
        List<String> refs) {

    public TraceArtifact {
        steps = steps == null ? List.of() : List.copyOf(steps);
        data = data == null ? Map.of() : Map.copyOf(data);
        refs = refs == null ? List.of() : List.copyOf(refs);
    }

    public boolean complete() {
        return notBlank(id) && notBlank(layer) && !steps.isEmpty() && notBlank(source)
                && notBlank(title) && notBlank(status);
    }

    /** Deterministic text form: the hash is computed over this, never over a map's iteration order. */
    public String canonical() {
        return id + "\u0001" + layer + "\u0001" + String.join(",", steps) + "\u0001" + source
                + "\u0001" + title + "\u0001" + status;
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }
}
