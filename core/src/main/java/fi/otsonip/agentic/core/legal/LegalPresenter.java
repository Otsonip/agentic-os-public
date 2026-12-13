package fi.otsonip.agentic.core.legal;

import fi.otsonip.agentic.core.protocol.UiProtocol.Component;
import fi.otsonip.agentic.core.protocol.UiProtocol.Surface;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * One dataset, six surfaces.
 *
 * <p>Every form draws from the same {@link LegalLibrary.Hit} list and the same verbatim
 * {@link LegalCitation}s. Nothing is hardcoded as a page: the output is a {@link Surface}, so it goes
 * through the same validator and the same renderer as anything a model writes, and it can be tested
 * and diffed like any other version.
 */
public final class LegalPresenter {

    /** The result of a search: which form was chosen, why, and the surface to render. */
    public record Presentation(LegalForm form, String reason, Surface surface) {
    }

    private LegalPresenter() {
    }

    public static Presentation present(String query, List<LegalLibrary.Hit> hits) {
        LegalForm form = LegalForm.choose(query, hits);
        String reason = reason(form, query, hits);
        Surface surface = switch (form) {
            case CARDS -> cards(query, hits);
            case SPLIT -> split(query, hits);
            case TREE -> tree(query, hits);
            case TIMELINE -> timeline(query, hits);
            case TABLE -> table(query, hits);
            case REPORT -> report(query, hits);
        };
        return new Presentation(form, reason, surface);
    }

    /** Forces a form — used by the demo index and by tests; the agent should let the rules decide. */
    public static Presentation present(String query, List<LegalLibrary.Hit> hits, LegalForm form) {
        LegalForm chosen = form == null ? LegalForm.choose(query, hits) : form;
        Surface surface = switch (chosen) {
            case CARDS -> cards(query, hits);
            case SPLIT -> split(query, hits);
            case TREE -> tree(query, hits);
            case TIMELINE -> timeline(query, hits);
            case TABLE -> table(query, hits);
            case REPORT -> report(query, hits);
        };
        return new Presentation(chosen, reason(chosen, query, hits), surface);
    }

    private static String reason(LegalForm form, String query, List<LegalLibrary.Hit> hits) {
        int acts = LegalForm.acts(hits);
        return switch (form) {
            case TIMELINE -> "the question is about a moment or a duration";
            case SPLIT -> "the question asks to compare two texts";
            case TABLE -> hits.size() + " hits pass the card threshold";
            case TREE -> "the hits spread over " + acts + " statutes";
            case REPORT -> "the output is meant to be passed on";
            case CARDS -> hits.size() + " hits, one statute";
        };
    }

    // ------------------------------------------------------------------ the six forms

    private static Surface cards(String query, List<LegalLibrary.Hit> hits) {
        Map<String, Component> c = new LinkedHashMap<>();
        List<String> kids = new ArrayList<>();
        c.put("title", text("title", hits.size() + " section(s): " + query, "h2"));
        kids.add("title");
        int i = 0;
        for (LegalLibrary.Hit h : hits) {
            String id = "s" + i++;
            Statute s = h.statute();
            Map<String, Object> props = new LinkedHashMap<>();
            props.put("locator", s.locator());
            props.put("heading", s.heading());
            props.put("text", s.text());
            props.put("url", s.url());
            props.put("act", s.actTitle());
            props.put("badge", s.chapter().isBlank() ? s.locator() : s.chapter());
            props.put("highlight", h.terms().isEmpty() ? "" : h.terms().get(0));
            c.put(id, new Component(id, "StatuteCard", props, List.of()));
            kids.add(id);
        }
        c.put("prov", provenance(query, hits, "legal.cards"));
        kids.add("prov");
        return surface("legal-cards", query, "root", c, stack("root", kids));
    }

    private static Surface split(String query, List<LegalLibrary.Hit> hits) {
        Map<String, Component> c = new LinkedHashMap<>();
        LegalLibrary.Hit first = hits.get(0);
        String term = first.terms().isEmpty() ? "" : first.terms().get(0);

        c.put("left", new Component("left", "Card",
                Map.of("title", first.statute().locator(), "subtitle", first.statute().actTitle()),
                List.of("marked")));
        c.put("marked", new Component("marked", "MarkedText",
                Map.of("text", first.statute().text(), "marks", term.isBlank() ? List.of() : List.of(term),
                        "caption", first.statute().heading()), List.of()));

        List<String> right = new ArrayList<>();
        int i = 0;
        for (LegalLibrary.Hit h : hits) {
            if (h == first) {
                continue;
            }
            String id = "cit" + i++;
            LegalCitation cit = LegalCitation.of(h.statute(), h.terms().isEmpty() ? null : h.terms().get(0));
            c.put(id, new Component(id, "CitationCard",
                    Map.of("quote", cit.quote(), "locator", cit.locator(), "url", cit.url()), List.of()));
            right.add(id);
            if (i >= 6) {
                break;
            }
        }
        // Children are copied when a component is built, so the list must be complete first.
        c.put("citations", new Component("citations", "Stack", Map.of("gap", "sm"), right));
        // A Split takes exactly two children: the act on the left with its provenance, the citations
        // on the right. Provenance belongs to the text it describes, not to the pair.
        c.put("prov", provenance(query, hits, "legal.split"));
        c.put("leftcol", new Component("leftcol", "Stack", Map.of("gap", "sm"),
                List.of("left", "prov")));
        return surface("legal-split", query, "root", c, new Component("root", "Split",
                Map.of("ratio", "1:1", "gap", "md"), List.of("leftcol", "citations")));
    }

    private static Surface tree(String query, List<LegalLibrary.Hit> hits) {
        Map<String, Component> c = new LinkedHashMap<>();
        Map<String, List<Map<String, Object>>> byAct = new LinkedHashMap<>();
        Map<String, Statute> actMeta = new LinkedHashMap<>();
        for (LegalLibrary.Hit h : hits) {
            Statute s = h.statute();
            actMeta.putIfAbsent(s.act(), s);
            byAct.computeIfAbsent(s.act(), k -> new ArrayList<>()).add(Map.of(
                    "label", s.section() + " §" + (s.title().isBlank() ? "" : " " + s.title()),
                    "note", s.chapter().isBlank() ? "" : s.chapter(),
                    "children", List.of()));
        }
        List<Map<String, Object>> items = new ArrayList<>();
        for (var e : byAct.entrySet()) {
            Statute meta = actMeta.get(e.getKey());
            items.add(Map.of(
                    "label", meta.actTitle(),
                    "note", e.getKey() + " · " + e.getValue().size() + " section(s)",
                    "children", e.getValue()));
        }
        c.put("tree", new Component("tree", "Tree",
                Map.of("items", items, "caption", "The statutes and sections the hits are spread over"),
                List.of()));
        c.put("prov", provenance(query, hits, "legal.tree"));
        c.put("card", new Component("card", "Card", Map.of("title", "The statute tree"), List.of("tree")));
        return surface("legal-tree", query, "root", c,
                stack("root", List.of("card", "prov")));
    }

    private static Surface timeline(String query, List<LegalLibrary.Hit> hits) {
        Map<String, Component> c = new LinkedHashMap<>();
        List<Map<String, Object>> items = new ArrayList<>();
        for (LegalLibrary.Hit h : hits) {
            Statute s = h.statute();
            LegalCitation cit = LegalCitation.of(s, h.terms().isEmpty() ? null : h.terms().get(0));
            items.add(Map.of(
                    "when", s.chapter().isBlank() ? s.locator() : s.chapter(),
                    "label", s.section() + " §" + (s.title().isBlank() ? "" : " " + s.title()),
                    "detail", cit.quote(),
                    "tone", "neutral"));
        }
        c.put("timeline", new Component("timeline", "Timeline",
                Map.of("items", items, "caption", "The deadlines and conditions in time order"),
                List.of()));
        c.put("prov", provenance(query, hits, "legal.timeline"));
        c.put("card", new Component("card", "Card", Map.of("title", "Aikajana"), List.of("timeline")));
        return surface("legal-timeline", query, "root", c, stack("root", List.of("card", "prov")));
    }

    private static Surface table(String query, List<LegalLibrary.Hit> hits) {
        Map<String, Component> c = new LinkedHashMap<>();
        List<Map<String, Object>> columns = List.of(
                Map.of("key", "act", "label", "Statute"),
                Map.of("key", "section", "label", "Section"),
                Map.of("key", "heading", "label", "Otsikko"),
                Map.of("key", "hit", "label", "Osumat"));
        List<List<Object>> rows = new ArrayList<>();
        for (LegalLibrary.Hit h : hits) {
            Statute s = h.statute();
            rows.add(List.of(s.act(), s.section() + " §", s.title().isBlank() ? "—" : s.title(),
                    String.join(", ", h.terms())));
        }
        c.put("table", new Component("table", "Table",
                Map.of("columns", columns, "rows", rows, "dense", hits.size() > 20), List.of()));
        c.put("title", text("title", hits.size() + " osumaa: " + query, "h2"));
        c.put("prov", provenance(query, hits, "legal.table"));
        return surface("legal-table", query, "root", c, stack("root", List.of("title", "table", "prov")));
    }

    private static Surface report(String query, List<LegalLibrary.Hit> hits) {
        Map<String, Component> c = new LinkedHashMap<>();
        StringBuilder md = new StringBuilder();
        md.append("## ").append(query).append("\n\n");
        md.append("**").append(hits.size()).append(" section(s)** from three statutes. ")
                .append("Every quotation is verbatim and the link points at the statute.\n\n");
        for (LegalLibrary.Hit h : hits) {
            Statute s = h.statute();
            md.append("- **").append(s.locator()).append("** ").append(s.title()).append("\n");
        }
        c.put("md", new Component("md", "Markdown", Map.of("value", md.toString()), List.of()));

        List<Map<String, Object>> items = new ArrayList<>();
        for (LegalLibrary.Hit h : hits) {
            LegalCitation cit = LegalCitation.of(h.statute(), h.terms().isEmpty() ? null : h.terms().get(0));
            items.add(Map.of("locator", cit.locator(), "quote", cit.quote(), "url", cit.url()));
        }
        c.put("cits", new Component("cits", "CitationList", Map.of("items", items), List.of()));
        c.put("prov", provenance(query, hits, "legal.report"));
        return surface("legal-report", query, "root", c, stack("root", List.of("md", "cits", "prov")));
    }

    // ------------------------------------------------------------------ helpers

    private static Component text(String id, String value, String variant) {
        return new Component(id, "Text", Map.of("value", value, "variant", variant), List.of());
    }

    private static Component stack(String id, List<String> kids) {
        return new Component(id, "Stack", Map.of("gap", "md"), List.copyOf(kids));
    }

    private static Component provenance(String query, List<LegalLibrary.Hit> hits, String source) {
        return new Component("prov", "Provenance", Map.of(
                "source", "Finlex · " + source,
                "deterministic", true,
                "note", hits.size() + " osumaa haulle \"" + query + "\""), List.of());
    }

    /**
     * The surface id is stable for a query: the same search renders the same id twice, which is what
     * lets the version history say "this is the same view" instead of guessing.
     */
    private static Surface surface(String idPrefix, String query, String root,
                                   Map<String, Component> components, Component rootComponent) {
        components.put(root, rootComponent);
        String id = idPrefix + "-" + Integer.toHexString(String.valueOf(query).toLowerCase(Locale.ROOT).hashCode());
        return new Surface("1.0", id, root, components);
    }

    /** The demo index: one query, six forms, in catalogue order. */
    public static List<Presentation> all(String query, List<LegalLibrary.Hit> hits) {
        List<Presentation> out = new ArrayList<>();
        for (LegalForm f : LegalForm.values()) {
            out.add(present(query, hits, f));
        }
        return out;
    }

    public static Map<String, Object> summary(Presentation p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("form", p.form().slug());
        m.put("label", p.form().label());
        m.put("reason", p.reason());
        m.put("surfaceId", p.surface().surfaceId());
        m.put("components", p.surface().components().size());
        return m;
    }
}
