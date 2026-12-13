package fi.otsonip.agentic.core.legal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The statutes the demo knows about, and the only search that exists.
 *
 * <p>The corpus ships with the jar ({@code legal/fi/statutes.json}): 17 sections of three Finnish
 * acts on child custody, harvested from Finlex and verified verbatim at build time by
 * {@code LegalLibraryTest}. There is no network call at query time, which is what makes the demo
 * deterministic and the tests honest.
 *
 * <p>Search is deliberately dumb: term frequency with a title boost, then a stable sort. A model
 * does not need clever IR; it needs the same answer twice.
 */
public final class LegalLibrary {

    /** A statute that matched, with the terms that matched it. */
    public record Hit(Statute statute, int score, List<String> terms) {
        public Hit {
            terms = List.copyOf(terms);
        }
    }

    private static final int MIN_TERM = 3;
    private static final Set<String> STOP = Set.of(
            "ja", "tai", "on", "ei", "se", "sen", "kun", "että", "joka", "mitä", "kuinka",
            "the", "and", "for", "with", "what", "how", "does");

    private final List<Statute> statutes;

    private LegalLibrary(List<Statute> statutes) {
        this.statutes = List.copyOf(statutes);
    }

    /** Loads the corpus bundled with the jar. */
    public static LegalLibrary bundled() {
        try (InputStream in = LegalLibrary.class.getResourceAsStream("/legal/fi/statutes.json")) {
            if (in == null) {
                throw new IllegalStateException("legal/fi/statutes.json missing from the classpath");
            }
            return of(new ObjectMapper().readTree(in));
        } catch (IOException e) {
            throw new IllegalStateException("could not read the legal corpus: " + e.getMessage(), e);
        }
    }

    static LegalLibrary of(JsonNode root) {
        List<Statute> out = new ArrayList<>();
        for (JsonNode n : root.path("statutes")) {
            out.add(new Statute(
                    n.path("id").asText(),
                    n.path("act").asText(),
                    n.path("actTitle").asText(),
                    n.path("chapter").asText(),
                    n.path("section").asText(),
                    n.path("title").asText(),
                    n.path("text").asText(),
                    n.path("amended").asText(),
                    n.path("url").asText()));
        }
        return new LegalLibrary(out);
    }

    public List<Statute> all() {
        return statutes;
    }

    public int size() {
        return statutes.size();
    }

    /**
     * Deterministic ranked search. Ties break on act and section so the same query never reorders.
     */
    public List<Hit> search(String query, int limit) {
        List<String> terms = terms(query);
        List<Hit> hits = new ArrayList<>();
        if (terms.isEmpty()) {
            return List.of();
        }
        for (Statute s : statutes) {
            String title = s.title().toLowerCase(Locale.ROOT);
            String text = s.text().toLowerCase(Locale.ROOT);
            String act = s.actTitle().toLowerCase(Locale.ROOT);
            int score = 0;
            List<String> matched = new ArrayList<>();
            for (String t : terms) {
                // Literal match first. Finnish inflects every word, so a six-letter term also counts
                // when its stem (term minus the final letter) is present: "lapsi" finds "lapsen".
                // This is a recall heuristic, not a stemmer, and it is documented as one.
                String stem = t.length() >= 5 ? t.substring(0, t.length() - 1) : null;
                int local = 0;
                if (title.contains(t)) {
                    local += 3;
                }
                if (act.contains(t)) {
                    local += 2;
                }
                int inText = occurrences(text, t);
                if (inText > 0) {
                    local += Math.min(inText, 4);
                } else if (stem != null) {
                    int stemmed = occurrences(text, stem);
                    if (stemmed > 0) {
                        local += Math.min(stemmed, 2);
                    }
                }
                if (local > 0) {
                    matched.add(t);
                    score += local;
                }
            }
            if (score > 0) {
                hits.add(new Hit(s, score, matched));
            }
        }
        hits.sort(Comparator
                .comparingInt(Hit::score).reversed()
                .thenComparing(h -> h.statute().act())
                .thenComparing(h -> sectionNumber(h.statute().section())));
        return limit > 0 && hits.size() > limit ? hits.subList(0, limit) : hits;
    }

    static List<String> terms(String query) {
        Set<String> out = new LinkedHashSet<>();
        if (query == null) {
            return List.of();
        }
        for (String raw : query.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) {
            String t = raw.strip();
            if (t.length() >= MIN_TERM && !STOP.contains(t)) {
                out.add(t);
            }
        }
        return List.copyOf(out);
    }

    private static int occurrences(String haystack, String needle) {
        int n = 0;
        int i = haystack.indexOf(needle);
        while (i >= 0) {
            n++;
            i = haystack.indexOf(needle, i + needle.length());
        }
        return n;
    }

    private static int sectionNumber(String section) {
        try {
            return Integer.parseInt(section.replaceAll("[^0-9].*$", ""));
        } catch (RuntimeException e) {
            return 999;
        }
    }
}
