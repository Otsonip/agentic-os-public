package fi.otsonip.agentic.core.trace;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The view is generated per question (END-TO-END-TRACE §4). Showing five layers and three lenses at once exceeds
 * working memory, so a question selects the layers that can answer it and the lens that decides what counts as
 * evidence — and it names the layers it cannot show, rather than leaving the reader to notice their absence.
 *
 * <p>Since 2026-12-09 execution and topology are layers too: execution is an aggregate over the {@code events}
 * table, topology is the workflow graph plus the egress verdicts ({@code TraceLayers}). A question that needs a
 * layer the product does not render still names it in one sentence — a gap is rendered as a gap.
 */
public enum TraceQuestion {

    LATE("late", "Why is the release late?",
            List.of("process", "execution", "arch"), TraceLens.HEALTH, List.of()),

    REFUSED("refused", "Why was this write refused?",
            List.of("tla", "execution", "arch"), TraceLens.GUARDRAIL, List.of()),

    MODEL_SAW("saw", "What did the model actually see?",
            List.of("gherkin", "execution", "arch"), TraceLens.DATA, List.of()),

    DOC_MATCHES("doc", "Does this document really describe the code?",
            List.of("process", "gherkin", "tla", "execution", "topology", "arch"), TraceLens.HEALTH, List.of());

    private final String id;
    private final String question;
    private final List<String> layers;
    private final TraceLens lens;
    private final List<String> unrendered;

    TraceQuestion(String id, String question, List<String> layers, TraceLens lens, List<String> unrendered) {
        this.id = id;
        this.question = question;
        this.layers = layers;
        this.lens = lens;
        this.unrendered = unrendered;
    }

    public String id() {
        return id;
    }

    public String question() {
        return question;
    }

    /** The layers this question keeps. Anything else is dimmed, not deleted: the reader can ask for all. */
    public List<String> layers() {
        return layers;
    }

    public TraceLens lens() {
        return lens;
    }

    /** Layers the document names that the product does not render yet, so the slice does not pretend to have them. */
    public List<String> unrendered() {
        return unrendered;
    }

    /** The projection: the question's lens first, then its layer whitelist. */
    public TraceModel apply(TraceModel model) {
        TraceModel lensed = lens.apply(model);
        List<TraceArtifact> kept = new ArrayList<>();
        for (TraceArtifact a : lensed.artifacts()) {
            if (layers.contains(a.layer())) {
                kept.add(a);
            }
        }
        return new TraceModel(kept, lensed.gaps());
    }

    public static Optional<TraceQuestion> parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        for (TraceQuestion q : values()) {
            if (q.id.equalsIgnoreCase(raw.trim())) {
                return Optional.of(q);
            }
        }
        return Optional.empty();
    }
}
