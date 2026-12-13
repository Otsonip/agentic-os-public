package fi.otsonip.agentic.core.trace;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Three ways to look at the same trace. A lens never changes the model — it changes what counts as
 * evidence, and it is honest about what it hides.
 *
 * <ul>
 *   <li><b>DATA</b> — everything: what happens, where it is written down.</li>
 *   <li><b>GUARDRAIL</b> — only the rules: scenarios and invariants. This is the lens a reviewer uses
 *       to ask "what stops this from being wrong?".</li>
 *   <li><b>HEALTH</b> — coverage: which step has no scenario, no invariant, no code. The gaps are
 *       computed, not written, so they cannot be stale.</li>
 * </ul>
 */
public enum TraceLens {

    DATA, GUARDRAIL, HEALTH;

    private static final List<String> REQUIRED = List.of("process", "gherkin", "tla", "arch");

    public TraceModel apply(TraceModel model) {
        return switch (this) {
            case DATA -> model;
            case GUARDRAIL -> new TraceModel(
                    model.artifacts().stream()
                            .filter(a -> a.layer().equals("gherkin") || a.layer().equals("tla"))
                            .toList(),
                    model.gaps());
            case HEALTH -> {
                List<TraceModel.Gap> gaps = new ArrayList<>(model.gaps());
                gaps.addAll(coverageGaps(model));
                yield new TraceModel(model.artifacts(), gaps);
            }
        };
    }

    /** A step is covered when every layer that must speak about it does. */
    public static List<TraceModel.Gap> coverageGaps(TraceModel model) {
        List<TraceModel.Gap> out = new ArrayList<>();
        for (var slice : TraceSlice.of(model)) {
            Set<String> have = new LinkedHashSet<>(slice.byLayer().keySet());
            for (String layer : REQUIRED) {
                if (!have.contains(layer)) {
                    out.add(new TraceModel.Gap(slice.step(), slice.step(), "missing layer: " + layer));
                }
            }
        }
        return out;
    }

    public static TraceLens parse(String name) {
        for (TraceLens lens : values()) {
            if (lens.name().equalsIgnoreCase(name)) {
                return lens;
            }
        }
        throw new IllegalArgumentException("unknown lens: " + name);
    }
}
