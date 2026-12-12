package fi.otsonip.agentic.core.tool;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * A tool catalog that can grow to hundreds of entries without the prompt growing at all.
 *
 * <p>The rule this exists to enforce: <b>the offered list is a boundary, so it must stay small</b>. Every
 * tool ever added used to be inlined into the system prompt; at forty it was already the largest block,
 * and most of it was irrelevant to any given request. An agent that must read every tool to find the one
 * it needs is an agent whose context is mostly furniture.
 *
 * <p>So the catalog is indexed, and the model sees a <i>handle</i>: {@code search.tools}. Retrieval is
 * lexical and deterministic on purpose — a vector index is a network call and a model, and neither belongs
 * on the path that decides what the agent can do. The scoring is BM25-flavoured: term frequency in the
 * entry, weighted by where the term appears (name &gt; tags &gt; summary), damped by how common the term is
 * across the catalog. The interface is the same one an embedding provider would implement, so swapping it
 * later is a new implementation, not a rewrite.
 */
public final class ToolIndex {

    /**
     * One searchable entry. Deliberately a description of the tool, not the tool: the index can hold
     * everything the model will never see, and only the chosen entries are rendered into a schema.
     */
    public record Entry(String name, String summary, Set<String> tags, String category, String risk,
                        boolean always) {
        public Entry {
            tags = tags == null ? Set.of() : Set.copyOf(tags);
        }
    }

    /** A hit: why it matched, so the model can judge relevance without a second call. */
    public record Hit(String name, double score, List<String> matchedTerms) {
    }

    private static final double NAME_WEIGHT = 3.0;
    private static final double TAG_WEIGHT = 2.0;
    private static final double SUMMARY_WEIGHT = 1.0;
    private static final double K1 = 1.2;
    private static final double B = 0.75;

    private final Map<String, Entry> entries = new LinkedHashMap<>();
    private final Map<String, Map<String, Integer>> termFreq = new LinkedHashMap<>();
    private final Map<String, Double> averageLength = new LinkedHashMap<>();

    public ToolIndex(List<Entry> catalog) {
        for (Entry e : catalog) {
            entries.put(e.name(), e);
            Map<String, Integer> tf = weightedTerms(e);
            termFreq.put(e.name(), tf);
        }
    }

    public int size() {
        return entries.size();
    }

    public List<Entry> all() {
        return List.copyOf(entries.values());
    }

    public java.util.Optional<Entry> get(String name) {
        return java.util.Optional.ofNullable(entries.get(name));
    }

    /**
     * The entries a query should surface, best first. An empty query returns nothing: a search that
     * answers with everything is a listing, and a listing is what this exists to avoid.
     */
    public List<Hit> search(String query, int limit) {
        if (query == null || query.isBlank() || limit <= 0) {
            return List.of();
        }
        Set<String> terms = terms(query);
        if (terms.isEmpty()) {
            return List.of();
        }
        Map<String, Double> idf = idf();
        List<Hit> hits = new ArrayList<>();
        for (Map.Entry<String, Map<String, Integer>> e : termFreq.entrySet()) {
            Map<String, Integer> tf = e.getValue();
            double length = tf.values().stream().mapToInt(Integer::intValue).sum();
            double avg = averageLength.values().stream().mapToDouble(Double::doubleValue).average().orElse(1);
            double score = 0;
            List<String> matched = new ArrayList<>();
            for (String term : terms) {
                Integer f = tf.get(term);
                if (f == null || f == 0) {
                    continue;
                }
                double norm = K1 * (1 - B + B * (length / Math.max(1, avg)));
                score += idf.getOrDefault(term, 0.0) * (f * (K1 + 1)) / (f + norm);
                matched.add(term);
            }
            if (score > 0) {
                hits.add(new Hit(e.getKey(), score, matched));
            }
        }
        hits.sort((a, b) -> Double.compare(b.score(), a.score()));
        return hits.size() > limit ? List.copyOf(hits.subList(0, limit)) : List.copyOf(hits);
    }

    // ---- scoring -------------------------------------------------------------------------------

    /** The same term counts more in a name than in a sentence, so it is stored with a multiplier. */
    private static Map<String, Integer> weightedTerms(Entry e) {
        Map<String, Integer> tf = new LinkedHashMap<>();
        add(tf, e.name(), NAME_WEIGHT);
        for (String tag : e.tags()) {
            add(tf, tag, TAG_WEIGHT);
        }
        if (e.category() != null) {
            add(tf, e.category(), TAG_WEIGHT);
        }
        add(tf, e.summary(), SUMMARY_WEIGHT);
        return tf;
    }

    private static void add(Map<String, Integer> tf, String text, double weight) {
        if (text == null) {
            return;
        }
        for (String term : terms(text)) {
            tf.merge(term, (int) Math.max(1, Math.round(weight)), Integer::sum);
        }
    }

    private Map<String, Double> idf() {
        Map<String, Double> df = new LinkedHashMap<>();
        for (Map<String, Integer> tf : termFreq.values()) {
            for (String term : tf.keySet()) {
                df.merge(term, 1.0, Double::sum);
            }
        }
        Map<String, Double> idf = new LinkedHashMap<>();
        double n = Math.max(1, termFreq.size());
        for (Map.Entry<String, Double> e : df.entrySet()) {
            idf.put(e.getKey(), Math.log(1 + (n - e.getValue() + 0.5) / (e.getValue() + 0.5)));
        }
        return idf;
    }

    /**
     * Lowercase, split on anything that is not a letter or digit, and fold a plural: a person asks for
     * "charts" and the entry says "chart". No dictionaries, no stemming library — the vocabulary here is
     * English identifiers, and a wrong stem costs a ranking place, not a wrong answer.
     */
    public static Set<String> terms(String text) {
        Set<String> out = new LinkedHashSet<>();
        for (String raw : text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{Nd}]+")) {
            String t = raw.trim();
            if (t.length() < 2 || STOP.contains(t)) {
                continue;
            }
            out.add(t);
            if (t.length() > 3 && t.endsWith("s")) {
                out.add(t.substring(0, t.length() - 1));
            }
        }
        return out;
    }

    private static final Set<String> STOP = Set.of("the", "and", "for", "with", "that", "this", "you",
            "your", "are", "was", "not", "but", "use", "using", "into", "from", "when", "what", "which",
            "all", "any", "can", "may", "one", "two", "its", "it", "to", "of", "in", "on", "a", "an");
}
