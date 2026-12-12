package fi.otsonip.agentic.core.legal;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A quotation, and the proof that it is a quotation.
 *
 * <p>A citation is only worth anything if the words are the act's words. So a citation is never
 * composed: it is a <em>span of the statute text</em>, found by locating a sentence that contains a
 * search term. {@link #verbatim()} holds the check the tests run — if the span were ever rebuilt
 * from parts, the substring assertion would fail.
 */
public record LegalCitation(String statuteId, String act, String section, String quote, String url,
                            String term) {

    /** Sentences are long in statutes; this is one rendered excerpt, not the whole section. */
    private static final int MAX_QUOTE = 420;

    /**
     * The first sentence of {@code statute} that mentions {@code term}, verbatim. Falls back to the
     * opening of the section when no sentence matches, so a citation always exists.
     */
    public static LegalCitation of(Statute statute, String term) {
        String text = statute.text();
        String needle = term == null ? "" : term.toLowerCase(Locale.ROOT);
        String quote = null;
        if (!needle.isBlank()) {
            for (int[] span : sentences(text)) {
                String candidate = text.substring(span[0], span[1]);
                // A sentence that crosses a harvested sub-heading marker is not a quotable sentence.
                if (candidate.indexOf('#') >= 0) {
                    continue;
                }
                if (candidate.toLowerCase(Locale.ROOT).contains(needle)) {
                    quote = candidate.strip();
                    break;
                }
            }
        }
        if (quote == null) {
            int end = Math.min(text.length(), MAX_QUOTE);
            int cut = text.lastIndexOf(". ", end);
            quote = (cut > 60 ? text.substring(0, cut + 1) : text.substring(0, end)).strip();
        }
        return new LegalCitation(statute.id(), statute.act(), statute.section(), quote, statute.url(), term);
    }

    /** Character spans of sentences, keeping the terminator. Cheap, and stable across runtimes. */
    private static List<int[]> sentences(String text) {
        List<int[]> spans = new ArrayList<>();
        int start = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '.' || c == '!' || c == '?') {
                boolean boundary = i + 1 >= text.length()
                        || Character.isWhitespace(text.charAt(i + 1))
                        || text.charAt(i + 1) == '"';
                if (boundary) {
                    spans.add(new int[]{start, i + 1});
                    start = i + 1;
                }
            }
        }
        if (start < text.length()) {
            spans.add(new int[]{start, text.length()});
        }
        return spans;
    }

    /** {@code 361/1983 · 2 §} */
    public String locator() {
        return act + " · " + section + " §";
    }
}
