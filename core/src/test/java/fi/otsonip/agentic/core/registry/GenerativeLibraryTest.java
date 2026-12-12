package fi.otsonip.agentic.core.registry;

import fi.otsonip.agentic.core.protocol.UiProtocol.Component;
import fi.otsonip.agentic.core.protocol.UiProtocol.Surface;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The seven components that make a generated view read like a designed page instead of a stack of
 * boxes: a claim, a rail of numbers, a ranked list, a trend, provenance and the four surface states.
 *
 * <p>What is pinned here is the contract the model relies on: which props are required, which
 * values are legal, and the size caps that keep the vocabulary from drifting.
 */
class GenerativeLibraryTest {

    private final ComponentRegistry registry = ComponentRegistry.standard();
    private final UiValidator validator = new UiValidator(registry);

    private static Map<String, Component> map(Component... cs) {
        Map<String, Component> m = new LinkedHashMap<>();
        for (Component c : cs) {
            m.put(c.id(), c);
        }
        return m;
    }

    @Test
    void theDesignedSurfaceValidates() {
        Surface s = new Surface("1.0", "s1", "root", map(
                new Component("root", "Stack", Map.of("gap", "md"), List.of("hero", "rail", "split")),
                new Component("hero", "Hero", Map.of(
                        "eyebrow", "Simulointi · 20 000 kierrosta",
                        "title", "The delivery takes 6.4 days at the median",
                        "emphasis", "6,4 vrk",
                        "lead", "80 % of the cases land between 5.1 and 8.9 days.",
                        "meta", List.of(Map.of("label", "kesto", "value", "41 ms"))), List.of("h1badge")),
                new Component("h1badge", "Badge", Map.of("value", "deterministinen"), List.of()),
                new Component("rail", "KpiRail", Map.of(), List.of("m1", "m2")),
                new Component("m1", "MetricCard", Map.of("label", "P50", "value", "$p50", "unit", "vrk",
                        "spark", List.of(4.0, 5.0, 4.5, 6.0, 5.5)), List.of()),
                new Component("m2", "MetricCard", Map.of("label", "P90", "value", "8,9", "unit", "vrk"), List.of()),
                new Component("split", "Split", Map.of("ratio", "2:1"), List.of("rank", "prov")),
                new Component("rank", "RankList", Map.of(
                        "title", "Pullonkaulat",
                        "valueLabel", "osuus hajonnasta",
                        "items", List.of(
                                Map.of("label", "Picking", "hint", "over 12 orders / h", "value", "61 %",
                                        "meter", 61, "tone", "accent"),
                                Map.of("label", "Varastotarkistus", "value", "22 %", "meter", 22))), List.of()),
                new Component("prov", "Provenance", Map.of(
                        "source", "simulaattori", "seed", "8841", "ms", 41, "deterministic", true), List.of())));

        var result = validator.validate(s);
        assertTrue(result.ok(), result.message());
    }

    @Test
    void heroRequiresATitleAndSplitTakesTwoChildrenAtMost() {
        Surface noTitle = new Surface("1.0", "s1", "h", map(
                new Component("h", "Hero", Map.of("lead", "x"), List.of())));
        assertFalse(validator.validate(noTitle).ok());
        assertTrue(validator.validate(noTitle).message().contains("required"),
                validator.validate(noTitle).message());

        Surface threeChildren = new Surface("1.0", "s1", "sp", map(
                new Component("sp", "Split", Map.of(), List.of("a", "b", "c")),
                new Component("a", "Text", Map.of("value", "a"), List.of()),
                new Component("b", "Text", Map.of("value", "b"), List.of()),
                new Component("c", "Text", Map.of("value", "c"), List.of())));
        var r = validator.validate(threeChildren);
        assertFalse(r.ok());
        assertTrue(r.message().contains("max is 2"), r.message());
    }

    @Test
    void rankListRejectsMeterOutsideZeroToHundred() {
        Surface s = new Surface("1.0", "s1", "r", map(
                new Component("r", "RankList", Map.of("items", List.of(
                        Map.of("label", "x", "meter", 140))), List.of())));
        var r = validator.validate(s);
        assertFalse(r.ok());
        assertTrue(r.message().contains("maximum"), r.message());
    }

    @Test
    void surfaceStateAcceptsOnlyTheFourStates() {
        Surface ok = new Surface("1.0", "s1", "st", map(
                new Component("st", "SurfaceState", Map.of("state", "building"), List.of())));
        assertTrue(validator.validate(ok).ok(), validator.validate(ok).message());

        Surface bad = new Surface("1.0", "s1", "st", map(
                new Component("st", "SurfaceState", Map.of("state", "broken"), List.of())));
        assertFalse(validator.validate(bad).ok());
    }

    @Test
    void sparklineNeedsAtLeastANumericArray() {
        Surface ok = new Surface("1.0", "s1", "sp", map(
                new Component("sp", "Sparkline", Map.of("values", List.of(1, 2, 3), "tone", "success"), List.of())));
        assertTrue(validator.validate(ok).ok(), validator.validate(ok).message());

        Surface bad = new Surface("1.0", "s1", "sp", map(
                new Component("sp", "Sparkline", Map.of("values", "1,2,3"), List.of())));
        assertFalse(validator.validate(bad).ok());
    }

    @Test
    void theLibraryStaysUnderTheBudget() {
        // PLAN-NEXT §3.2.2: a new component needs a removal, otherwise the vocabulary drifts and
        // the model's choice quality collapses. 60 total, 12 per library is the ceiling.
        assertTrue(registry.ids().size() <= 60, "library grew to " + registry.ids().size());
        assertTrue(registry.catalog().contains("Hero"));
        assertTrue(registry.catalog().contains("RankList"));
    }
}
