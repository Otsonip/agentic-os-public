package fi.otsonip.agentic.core.legal;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Presentation of statute text, without touching the statute text.
 *
 * <p>A section like 361/1983 § 7 carries sub-sections (7 a §, 7 b §) whose headings are part of the
 * harvested paragraph: the page shows them as headings, the string keeps them as {@code #### 7 a §}.
 * The JSON is the evidence and stays byte-identical; this class only decides where a heading starts
 * so the card can render one instead of printing the marker.
 */
public final class LegalText {

    public record Block(String kind, String text) {
        public boolean subsection() {
            return "subsection".equals(kind);
        }
    }

    /**
     * A sub-section heading that survived the harvest into a paragraph. Lookahead: the marker is
     * dropped from the block, the label it introduces ({@code 7 a §}) is kept.
     */
    private static final Pattern SUB_HEADING = Pattern.compile("####\\s+(?=\\d+\\s*[a-z]?\\s*§)");

    private LegalText() {
    }

    public static List<Block> blocks(String text) {
        List<Block> out = new ArrayList<>();
        String source = text == null ? "" : text.strip();
        if (source.isEmpty()) {
            return out;
        }
        Matcher m = SUB_HEADING.matcher(source);
        int cursor = 0;
        boolean first = true;
        while (m.find()) {
            if (m.start() > cursor) {
                out.add(new Block(first ? "para" : "subsection", source.substring(cursor, m.start()).strip()));
                first = false;
            }
            cursor = m.end();
        }
        if (cursor < source.length()) {
            out.add(new Block(first ? "para" : "subsection", source.substring(cursor).strip()));
        }
        return out;
    }

    /** The {@code 7 a §} label at the head of a sub-section block, or empty when there is none. */
    public static String label(String blockText) {
        int i = blockText == null ? -1 : blockText.indexOf('§');
        return i > 0 ? blockText.substring(0, i + 1).strip() : "";
    }

    public static String withoutLabel(String blockText) {
        String label = label(blockText);
        return label.isEmpty() ? blockText : blockText.substring(blockText.indexOf('§') + 1).strip();
    }

    /** True when a paragraph carries a harvested sub-heading marker. */
    public static boolean hasSubHeadings(String text) {
        return text != null && SUB_HEADING.matcher(text).find();
    }
}
