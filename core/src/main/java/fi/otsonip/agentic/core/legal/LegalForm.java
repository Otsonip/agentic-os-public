package fi.otsonip.agentic.core.legal;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Which of the six presentation forms a result gets, and why.
 *
 * <p>The choice is a pure function of the query and the hits: no model, no clock, no randomness. The
 * same input renders the same form on every machine, which is what makes "six surfaces from one
 * dataset" a property rather than a demo trick.
 *
 * <p>Precedence, highest first — a query that mentions a deadline gets a timeline even if it also
 * mentions several acts:
 * <ol>
 *   <li>TIMELINE — the question is about when something happens</li>
 *   <li>SPLIT — the question asks to compare or align two texts</li>
 *   <li>TABLE — more hits than a person can read as cards</li>
 *   <li>TREE — the hits span three or more acts (lex specialis, hierarchy)</li>
 *   <li>REPORT — the output is for export or a decision record</li>
 *   <li>CARDS — the default: a short answer with a handful of statutes</li>
 * </ol>
 */
public enum LegalForm {

    CARDS, SPLIT, TREE, TIMELINE, TABLE, REPORT;

    private static final int TABLE_ABOVE = 10;
    private static final int TREE_ACTS = 3;

    public static LegalForm choose(String query, List<LegalLibrary.Hit> hits) {
        String q = query == null ? "" : query.toLowerCase(Locale.ROOT);
        // The words are the person's question, not the product's chrome: the corpus is Finnish law, so the
        // questions come in Finnish. The English twins are here because a question asked in English is a
        // normal question, and answering it with cards because the word "deadline" was not understood is not.
        boolean deadline = has(q, "määräaika", "aikataulu", "deadline", "milloin", "koska",
                "prosessi", "vaihe", "kesto", "viive", "when", "how long", "schedule", "process", "stage");
        boolean compare = has(q, "vertaa", "vertailu", "rinnakkain", "ero", "erot", "sopimus",
                "luonnos", "sopiiko", "täyttääkö", "compare", "difference", "versus", "draft", "fit");
        boolean report = has(q, "raportti", "muistio", "päätös", "vienti", "export", "yhteenveto",
                "perustelu", "lausunto", "report", "memo", "decision", "summary", "reasoning");

        if (deadline) {
            return TIMELINE;
        }
        if (compare) {
            return SPLIT;
        }
        if (hits.size() > TABLE_ABOVE) {
            return TABLE;
        }
        if (acts(hits) >= TREE_ACTS) {
            return TREE;
        }
        if (report) {
            return REPORT;
        }
        return CARDS;
    }

    public static int acts(List<LegalLibrary.Hit> hits) {
        return (int) hits.stream().map(h -> h.statute().act()).distinct().count();
    }

    private static boolean has(String haystack, String... needles) {
        for (String n : needles) {
            if (haystack.contains(n)) {
                return true;
            }
        }
        return false;
    }

    /** Header the surface shows: the form is announced, not guessed at. */
    public String label() {
        return switch (this) {
            case CARDS -> "Section cards";
            case SPLIT -> "Rinnakkainen tarkastelu";
            case TREE -> "The statute tree";
            case TIMELINE -> "Aikajana ja edellytykset";
            case TABLE -> "Vertailutaulukko";
            case REPORT -> "The report and its sources";
        };
    }

    /** Machine-readable id used in the surface id and in logs. */
    public String slug() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** The order the six forms are presented in the demo index. */
    public static Map<String, String> catalogue() {
        Map<String, String> out = new LinkedHashMap<>();
        for (LegalForm f : values()) {
            out.put(f.slug(), f.label());
        }
        return out;
    }
}
