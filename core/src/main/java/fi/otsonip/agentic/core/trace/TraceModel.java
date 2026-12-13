package fi.otsonip.agentic.core.trace;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What the compiler produced: artifacts (complete, quotable) and gaps (a document that claims to be
 * part of the trace but is not).
 *
 * <p>A gap is not an error. An error is a broken source — a citation that points nowhere, which would
 * make the whole claim of provenance false. A gap is honesty: "this step has no TLA+ block", and it
 * is shown to the user as such rather than filled in with something plausible.
 */
public record TraceModel(List<TraceArtifact> artifacts, List<Gap> gaps) {

    public record Gap(String source, String id, String reason) {
    }

    public TraceModel {
        artifacts = artifacts == null ? List.of() : List.copyOf(artifacts);
        gaps = gaps == null ? List.of() : List.copyOf(gaps);
    }

    public List<TraceArtifact> layer(String layer) {
        return artifacts.stream().filter(a -> layer.equals(a.layer())).toList();
    }

    public List<String> ids() {
        return artifacts.stream().map(TraceArtifact::id).toList();
    }

    /** Sorted, so two runs of the compiler produce the same bytes even if files were read in another order. */
    public String canonical() {
        List<TraceArtifact> sorted = new ArrayList<>(artifacts);
        sorted.sort(Comparator.comparing(TraceArtifact::id));
        StringBuilder sb = new StringBuilder();
        for (TraceArtifact a : sorted) {
            sb.append(a.canonical()).append('\n');
        }
        List<Gap> sortedGaps = new ArrayList<>(gaps);
        sortedGaps.sort(Comparator.comparing(Gap::source).thenComparing(Gap::id));
        for (Gap g : sortedGaps) {
            sb.append("gap\u0001").append(g.source()).append('\u0001').append(g.id())
                    .append('\u0001').append(g.reason()).append('\n');
        }
        return sb.toString();
    }

    public Map<String, Integer> countsByLayer() {
        Map<String, Integer> out = new LinkedHashMap<>();
        for (TraceArtifact a : artifacts) {
            out.merge(a.layer(), 1, Integer::sum);
        }
        return out;
    }
}
