package fi.otsonip.agentic.core.trace;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * One step of the story, seen from every layer that has something to say about it.
 *
 * <p>A slice is the unit a person reads: "claim" is not a Gherkin line and not a TLA+ invariant, it is
 * both, and the slice is where they meet. A step with artifacts from one layer only is not an error —
 * it is a gap that the view shows by simply having a shorter column.
 */
public record TraceSlice(String step, String title, Map<String, List<TraceArtifact>> byLayer,
                         List<TraceModel.Gap> gaps) {

    public TraceSlice {
        byLayer = byLayer == null ? Map.of() : Map.copyOf(byLayer);
        gaps = gaps == null ? List.of() : List.copyOf(gaps);
    }

    public List<TraceArtifact> artifacts() {
        List<TraceArtifact> out = new ArrayList<>();
        new TreeMap<>(byLayer).values().forEach(out::addAll);
        return out;
    }

    public boolean complete() {
        return byLayer.keySet().containsAll(List.of("process", "gherkin", "tla"));
    }

    /** Steps in the order the process layer declares them, then anything else by name. */
    public static List<String> stepsOf(TraceModel model) {
        List<String> ordered = new ArrayList<>();
        model.layer("process").forEach(a -> a.steps().forEach(s -> {
            if (!ordered.contains(s)) {
                ordered.add(s);
            }
        }));
        for (TraceArtifact a : model.artifacts()) {
            for (String s : a.steps()) {
                if (!ordered.contains(s)) {
                    ordered.add(s);
                }
            }
        }
        return ordered;
    }

    public static List<TraceSlice> of(TraceModel model) {
        List<TraceSlice> out = new ArrayList<>();
        for (String step : stepsOf(model)) {
            Map<String, List<TraceArtifact>> byLayer = new LinkedHashMap<>();
            List<TraceModel.Gap> gaps = new ArrayList<>();
            for (TraceArtifact a : model.artifacts()) {
                if (a.steps().contains(step)) {
                    byLayer.computeIfAbsent(a.layer(), k -> new ArrayList<>()).add(a);
                } else if (a.steps().isEmpty()) {
                    continue;
                }
            }
            for (TraceModel.Gap g : model.gaps()) {
                if (g.id().isEmpty() || g.id().startsWith(step)) {
                    gaps.add(g);
                }
            }
            String title = byLayer.getOrDefault("process", List.of()).stream()
                    .map(TraceArtifact::title).findFirst()
                    .orElseGet(() -> byLayer.values().stream().flatMap(List::stream)
                            .map(TraceArtifact::title).findFirst().orElse(step));
            out.add(new TraceSlice(step, title, byLayer, gaps));
        }
        return out;
    }
}
