package fi.otsonip.agentic.app.render;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import fi.otsonip.agentic.core.protocol.UiProtocol.Component;
import fi.otsonip.agentic.app.i18n.Messages;
import fi.otsonip.agentic.core.protocol.UiProtocol.Surface;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Renders the decision queue as a surface: one focused decision, the counters, and the queue.
 *
 * <p>Every string in the surface comes from {@code decisions.json} — which is itself generated from
 * the documents. Nothing here paraphrases a question, because a paraphrase can change what is being
 * decided. If the registry cannot be read, the template refuses instead of inventing a view.
 */
public final class DecisionFactory {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Messages MESSAGES = Messages.defaults();

    /**
     * The language of the view, carried per call.
     *
     * <p>This was a constant {@code Locale.forLanguageTag("fi")}, so the decisions page read Finnish inside an
     * English interface — the same defect the trace layer had, in the same shape: a translation nobody could
     * see was missing because the untranslated path was the only path.
     */
    private static final Locale DEFAULT_LOCALE = fi.otsonip.agentic.app.i18n.Languages.DEFAULT;
    private static final ThreadLocal<Locale> LOCALE = ThreadLocal.withInitial(() -> DEFAULT_LOCALE);

    private DecisionFactory() {
    }

    /** @throws IllegalStateException when the generated registry is missing or unreadable */
    public static Surface surface() {
        return surface(load(), DEFAULT_LOCALE);
    }

    /** The registry loaded from the classpath, in the language of the caller. */
    public static Surface surface(Locale locale) {
        return surface(load(), locale);
    }

    /**
     * The same view for a given registry. Separate from the classpath load so the empty queue can be
     * rendered in a test without editing the documents it is derived from.
     */
    static Surface surface(JsonNode registry) {
        return surface(registry, DEFAULT_LOCALE);
    }

    static Surface surface(JsonNode registry, Locale locale) {
        Locale previous = LOCALE.get();
        LOCALE.set(locale == null ? DEFAULT_LOCALE : locale);
        try {
            return build(registry);
        } finally {
            LOCALE.set(previous);
        }
    }

    private static Surface build(JsonNode registry) {
        JsonNode counts = registry.path("counts");
        JsonNode decisions = registry.path("decisions");
        boolean done = counts.path("open").asInt(0) == 0 && decisions.size() > 0;

        JsonNode focus = firstInState(decisions, "open");
        if (focus == null) {
            focus = firstInState(decisions, "decided");
        }
        if (focus == null) {
            throw new IllegalStateException("decisions.json has no decisions");
        }

        Map<String, Component> c = new LinkedHashMap<>();
        c.put("root", new Component("root", "Split", Map.of("ratio", "3:2", "gap", "lg"),
                List.of("main", "aside")));
        c.put("main", new Component("main", "Stack", Map.of("gap", "md"),
                List.of("hero", "rail", "queue")));

        List<Map<String, String>> meta = new ArrayList<>();
        meta.add(Map.of("label", t("decision.source_label"), "value", focus.path("source").asText("")));
        meta.add(Map.of("label", t("decision.state_label"), "value", focus.path("state").asText("")));
        if (done) {
            // An empty queue is a state, not an empty list: say what was decided and how much.
            meta.clear();
            meta.add(Map.of("label", t("decision.state_label"),
                    "value", t("decision.all_done_state")));
            c.put("hero", new Component("hero", "Hero", Map.of(
                    "eyebrow", t("decision.eyebrow"),
                    "title", t("decision.all_done_title"),
                    "lead", counts.path("decided").asInt(0) + " " + t("decision.decided_hint")
                            + " · " + registry.path("generatedAt").asText(""),
                    "meta", meta), List.of()));
        } else {
            c.put("hero", new Component("hero", "Hero", Map.of(
                    "eyebrow", t("decision.eyebrow") + " · " + focus.path("id").asText(""),
                    "title", focus.path("title").asText(""),
                    "lead", text(focus, "blocks", "why"),
                    "meta", meta), List.of()));
        }

        c.put("rail", new Component("rail", "KpiRail", Map.of("label", t("decision.kpi_label")),
                List.of("m-open", "m-decided", "m-proposals")));
        c.put("m-open", new Component("m-open", "MetricCard", Map.of(
                "label", t("decision.open"), "value", counts.path("open").asInt(0),
                "hint", t("decision.open_hint"), "tone", "warning"), List.of()));
        c.put("m-decided", new Component("m-decided", "MetricCard", Map.of(
                "label", t("decision.decided"), "value", counts.path("decided").asInt(0),
                "hint", t("decision.decided_hint"), "tone", "success"), List.of()));
        c.put("m-proposals", new Component("m-proposals", "MetricCard", Map.of(
                "label", t("decision.proposals"), "value", counts.path("proposals").asInt(0),
                "hint", t("decision.proposals_hint")), List.of()));

        List<Map<String, Object>> items = new ArrayList<>();
        int i = 0;
        for (JsonNode d : decisions) {
            if (i++ >= 12) {
                break;
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("label", d.path("id").asText("") + " · " + shorten(d.path("title").asText(""), 64));
            item.put("value", d.path("state").asText(""));
            item.put("tone", switch (d.path("state").asText("")) {
                case "open" -> "warning";
                case "decided" -> "success";
                default -> "neutral";
            });
            items.add(item);
        }
        c.put("queue", new Component("queue", "Card", Map.of(
                "title", t("decision.queue_title"), "subtitle", t("decision.queue_subtitle")),
                List.of("rank")));
        c.put("rank", new Component("rank", "RankList", Map.of(
                "valueLabel", t("decision.value_label"), "items", items), List.of()));

        c.put("aside", new Component("aside", "Card", Map.of("title", t("decision.source_label")),
                List.of("src", "hash")));
        c.put("src", new Component("src", "KeyValue", Map.of("items", List.of(
                Map.of("label", t("decision.sources_label"), "value", registry.path("sources").size() + " " + t("decision.count_suffix")),
                Map.of("label", t("decision.generated_label"), "value", registry.path("generatedAt").asText("")))), List.of()));
        c.put("hash", new Component("hash", "Code", Map.of(
                "language", "sha256", "value", registry.path("contentHash").asText("")), List.of()));

        return new Surface("1.0", "decisions", "root", c);
    }

    private static String t(String key) {
        return MESSAGES.t(key, LOCALE.get());
    }

    private static JsonNode load() {
        try (InputStream in = DecisionFactory.class.getResourceAsStream("/decisions.json")) {
            if (in == null) {
                throw new IllegalStateException("decisions.json missing: run python tools/decisions.py");
            }
            return MAPPER.readTree(in);
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("decisions.json unreadable: " + e.getMessage(), e);
        }
    }

    private static JsonNode firstInState(JsonNode decisions, String state) {
        for (JsonNode d : decisions) {
            if (state.equals(d.path("state").asText())) {
                return d;
            }
        }
        return null;
    }

    private static String text(JsonNode node, String primary, String fallback) {
        String first = node.path(primary).asText("");
        return first.isBlank() ? node.path(fallback).asText("") : first;
    }

    private static String shorten(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }
}
