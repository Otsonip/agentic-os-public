package fi.otsonip.agentic.app.render;

import fi.otsonip.agentic.app.i18n.Messages;
import fi.otsonip.agentic.core.protocol.UiProtocol.Component;
import fi.otsonip.agentic.core.protocol.UiProtocol.Surface;
import fi.otsonip.agentic.core.trace.TraceArtifact;
import fi.otsonip.agentic.core.trace.TraceCompiler;
import fi.otsonip.agentic.core.trace.TraceLens;
import fi.otsonip.agentic.core.trace.TraceModel;
import fi.otsonip.agentic.core.trace.TraceSlice;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Renders the trace as a surface: what the product does, step by step, with the document each claim
 * came from.
 *
 * <p>Every string on screen is quoted from a document — a title, a source path, a gap reason the
 * compiler produced. The only written words are the layer names and the section headers, and those
 * come from the i18n bundle. If a sentence is missing here, it is because no document says it.
 */
public final class TraceFactory {

    public static final List<String> SOURCES = List.of(
            "spec/features/coordination.feature",
            "spec/tla/Coordinator.tla",
            "docs/process/coordination.yaml",
            "docs/architecture/topology.yaml");

    private static final Messages MESSAGES = Messages.defaults();

    /** The product's language: the trace page is chrome, and chrome follows the request. */
    private static final java.util.Locale DEFAULT_LOCALE = fi.otsonip.agentic.app.i18n.Languages.DEFAULT;

    /** The locale of the surface being built; set per call, read by {@link #t}. */
    private static final ThreadLocal<java.util.Locale> LOCALE =
            ThreadLocal.withInitial(() -> DEFAULT_LOCALE);
    private static final Locale FI = Locale.forLanguageTag("fi");

    private TraceFactory() {
    }

    public static Surface surface(TraceModel model) {
        return surface(model, TraceLens.DATA);
    }

    public static Surface surface(TraceModel model, TraceLens lens) {
        List<TraceSlice> slices = TraceSlice.of(model);
        return surface(model, slices.isEmpty() ? "" : slices.get(0).step(), lens);
    }

    /**
     * The same view with one step open. A click changes which slice is shown, so the surface is
     * rebuilt — but the version number does not move, because the model did not change.
     */
    public static Surface surface(TraceModel model, String selectedStep) {
        return surface(model, selectedStep, TraceLens.DATA);
    }

    public static Surface surface(TraceModel model, String selectedStep, TraceLens lens) {
        return surface(model, selectedStep, lens, null);
    }

    /** @param viewId when set, the chips become htmx buttons that switch the slice in place */
    public static Surface surface(TraceModel model, String selectedStep, TraceLens lens, String viewId) {
        return surface(model, selectedStep, lens, viewId, DEFAULT_LOCALE);
    }

    /** @param locale the language the chrome is written in; the trace's own titles are quotations */
    public static Surface surface(TraceModel model, String selectedStep, TraceLens lens, String viewId,
                                 java.util.Locale locale) {
        return inLocale(locale, () -> build(model, selectedStep, lens, viewId));
    }

    private static Surface build(TraceModel model, String selectedStep, TraceLens lens, String viewId) {
        TraceModel shown = lens.apply(model);
        List<TraceSlice> slices = TraceSlice.of(shown);
        List<TraceSlice> allSlices = TraceSlice.of(model);
        if (slices.isEmpty()) {
            slices = allSlices;
        }
        Map<String, Component> c = new LinkedHashMap<>();

        c.put("root", new Component("root", "Split", Map.of("ratio", "3:2", "gap", "lg"),
                List.of("main", "aside")));

        List<String> mainKids = new ArrayList<>(List.of("hero", "rail", "lenses", "chips", "steps"));
        c.put("main", new Component("main", "Stack", Map.of("gap", "md"), mainKids));

        c.put("hero", new Component("hero", "Hero", Map.of(
                "eyebrow", t("trace.eyebrow"),
                "title", t("trace.title"),
                "lead", slices.size() + " " + t("trace.steps_count") + " · "
                        + model.artifacts().size() + " " + t("trace.artifacts_count"),
                "meta", List.of(Map.of("label", t("trace.hash_label"),
                        "value", TraceCompiler.hash(model).substring(0, 12)))), List.of()));

        c.put("rail", new Component("rail", "KpiRail", Map.of("label", t("trace.rail")),
                List.of("m-steps", "m-artifacts", "m-gaps")));
        c.put("m-steps", new Component("m-steps", "MetricCard", Map.of(
                "label", t("trace.steps"), "value", slices.size()), List.of()));
        c.put("m-artifacts", new Component("m-artifacts", "MetricCard", Map.of(
                "label", t("trace.artifacts"), "value", model.artifacts().size(),
                "tone", "success"), List.of()));
        c.put("m-gaps", new Component("m-gaps", "MetricCard", Map.of(
                "label", t("trace.gaps"), "value", model.gaps().size(),
                "tone", model.gaps().isEmpty() ? "success" : "warning"), List.of()));

        List<String> chips = new ArrayList<>();
        List<String> cards = new ArrayList<>();
        int i = 0;
        String open = selectedStep == null || selectedStep.isBlank() ? null : selectedStep;
        for (TraceSlice slice : allSlices) {
            boolean selected = slice.step().equals(open);
            String chipId = "chip-" + i;
            chips.add(chipId);
            Map<String, Object> chipProps = new LinkedHashMap<>();
            chipProps.put("stepId", slice.step());
            chipProps.put("title", slice.title());
            chipProps.put("layers", slice.byLayer().size());
            chipProps.put("selected", selected);
            if (viewId != null) {
                chipProps.put("viewId", viewId);
                chipProps.put("lens", lens.name().toLowerCase(java.util.Locale.ROOT));
            }
            c.put(chipId, new Component(chipId, "TraceStep", chipProps, List.of()));
            if (!selected) {
                i++;
                continue;
            }
            String cardId = "slice-" + i;
            cards.add(cardId);
            List<Map<String, Object>> rows = new ArrayList<>();
            for (var entry : slice.byLayer().entrySet()) {
                for (TraceArtifact a : entry.getValue()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("layer", layerLabel(entry.getKey()));
                    row.put("title", a.title());
                    row.put("source", a.source());
                    row.put("status", a.status());
                    rows.add(row);
                }
            }
            List<String> kids = new ArrayList<>();
            if (rows.isEmpty()) {
                String none = cardId + "-none";
                c.put(none, new Component(none, "Text", Map.of("value", t("trace.no_layer")), List.of()));
                kids.add(none);
            } else {
                String layersId = cardId + "-layers";
                c.put(layersId, new Component(layersId, "TraceLayers", Map.of("rows", rows), List.of()));
                kids.add(layersId);
            }
            c.put(cardId, new Component(cardId, "Card", Map.of("title", slice.title(),
                    "subtitle", t("trace.step") + " " + slice.step()), kids));
            i++;
        }
        List<String> lensChips = new ArrayList<>();
        for (TraceLens candidate : TraceLens.values()) {
            String lensId = "lens-" + candidate.name().toLowerCase(java.util.Locale.ROOT);
            lensChips.add(lensId);
            Map<String, Object> lensProps = new LinkedHashMap<>();
            lensProps.put("name", candidate.name().toLowerCase(java.util.Locale.ROOT));
            lensProps.put("title", lensLabel(candidate));
            lensProps.put("selected", candidate == lens);
            if (viewId != null) {
                lensProps.put("viewId", viewId);
                lensProps.put("step", selectedStep == null ? "" : selectedStep);
            }
            c.put(lensId, new Component(lensId, "TraceLens", lensProps, List.of()));
        }
        c.put("lenses", new Component("lenses", "Stack", Map.of("gap", "xs", "direction", "row"), lensChips));
        c.put("chips", new Component("chips", "Stack", Map.of("gap", "xs", "direction", "row"), chips));
        c.put("steps", new Component("steps", "Stack", Map.of("gap", "sm"), cards));

        List<Map<String, Object>> gapItems = new ArrayList<>();
        for (TraceModel.Gap g : shown.gaps()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("label", g.reason() + " — " + g.source());
            item.put("value", g.id().isBlank() ? "—" : g.id());
            item.put("tone", "warning");
            gapItems.add(item);
        }

        c.put("aside", new Component("aside", "Card", Map.of("title", t("trace.provenance")),
                gapItems.isEmpty() ? List.of("hash", "no-gaps") : List.of("hash", "gaps")));
        c.put("hash", new Component("hash", "Code", Map.of(
                "language", "sha256", "value", TraceCompiler.hash(model)), List.of()));
        if (gapItems.isEmpty()) {
            // A list with one invented row would look like evidence; an empty state says the truth.
            c.put("no-gaps", new Component("no-gaps", "Text", Map.of("value", t("trace.no_gaps")), List.of()));
        } else {
            c.put("gaps", new Component("gaps", "RankList", Map.of(
                    "title", t("trace.gaps"), "items", gapItems), List.of()));
        }

        return new Surface("1.0", "trace", "root", c);
    }

    /** Written out rather than concatenated: the bundle test reads literal keys, and so should we. */
    private static String lensLabel(TraceLens lens) {
        return switch (lens) {
            case DATA -> t("trace.lens.data");
            case GUARDRAIL -> t("trace.lens.guardrail");
            case HEALTH -> t("trace.lens.health");
        };
    }

    private static String layerLabel(String layer) {
        return switch (layer) {
            case "process" -> t("trace.layer.process");
            case "gherkin" -> t("trace.layer.gherkin");
            case "tla" -> t("trace.layer.tla");
            case "arch" -> t("trace.layer.arch");
            case "execution" -> t("trace.layer.execution");
            case "topology" -> t("trace.layer.topology");
            case "stores" -> t("trace.layer.stores");
            default -> t("trace.layer.dag");
        };
    }

    private static String t(String key) {
        return MESSAGES.t(key, LOCALE.get());
    }

    /** Runs the builder with the request's language, then puts the thread back as it was. */
    private static Surface inLocale(java.util.Locale locale, java.util.function.Supplier<Surface> build) {
        java.util.Locale previous = LOCALE.get();
        LOCALE.set(locale == null ? DEFAULT_LOCALE : locale);
        try {
            return build.get();
        } finally {
            LOCALE.set(previous);
        }
    }
}
