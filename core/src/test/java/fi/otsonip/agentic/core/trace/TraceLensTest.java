package fi.otsonip.agentic.core.trace;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Lenses change what counts as evidence, never the model. Health is the interesting one: its gaps
 * are computed from coverage, so they cannot be out of date the way a hand-written checklist would be.
 */
class TraceLensTest {

    private static TraceModel model() {
        return new TraceCompiler(Path.of("..").toAbsolutePath().normalize()).compile(List.of(
                "spec/features/coordination.feature",
                "spec/tla/Coordinator.tla",
                "docs/process/coordination.yaml",
                "docs/architecture/topology.yaml"));
    }

    @Test
    void guardrailKeepsOnlyTheRules() {
        TraceModel guarded = TraceLens.GUARDRAIL.apply(model());

        assertFalse(guarded.artifacts().isEmpty());
        assertTrue(guarded.artifacts().stream().allMatch(a ->
                a.layer().equals("gherkin") || a.layer().equals("tla")), guarded.ids().toString());
        assertEquals(0, guarded.layer("process").size());
    }

    @Test
    void healthComputesWhatIsMissing() {
        TraceModel healthy = TraceLens.HEALTH.apply(model());

        List<TraceModel.Gap> gaps = healthy.gaps();
        assertTrue(gaps.stream().anyMatch(g -> g.reason().equals("missing layer: tla")),
                "a step without an invariant is a gap: " + gaps);
        assertTrue(gaps.stream().anyMatch(g -> g.reason().equals("missing layer: gherkin")), gaps.toString());
    }

    @Test
    void dataShowsEverythingAndAddsNothing() {
        TraceModel data = TraceLens.DATA.apply(model());

        assertEquals(model().artifacts().size(), data.artifacts().size());
        assertEquals(model().gaps().size(), data.gaps().size());
    }

    @Test
    void anUnknownLensIsRefused() {
        assertTrue(org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> TraceLens.parse("summary")).getMessage().contains("summary"));
    }
}
