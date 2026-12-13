package fi.otsonip.agentic.app.render;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deliberately tiny Markdown subset: headings, bold, italic, inline code, links, unordered and
 * ordered lists, GFM pipe tables and fenced code. Everything is escaped <em>before</em> any markup
 * is added, and only these transformations run, so no user or model text can introduce a tag of its
 * own.
 *
 * <p>Lists and tables are flat on purpose. A model that wants nesting can emit two lists; a renderer
 * that guesses at indentation is a renderer that mangles a paragraph.
 */
public final class Md {

    private static final Pattern INLINE_CODE = Pattern.compile("`([^`]+)`");
    private static final Pattern BOLD = Pattern.compile("\\*\\*([^*]+)\\*\\*");
    private static final Pattern ITALIC = Pattern.compile("(?<!\\*)\\*([^*]+)\\*(?!\\*)");
    private static final Pattern LINK = Pattern.compile("\\[([^\\]]+)]\\((https?://[^)\\\\s]+)\\)");
    private static final Pattern ORDERED = Pattern.compile("^(\\d{1,3})[.)]\\s+(.*)$");
    private static final Pattern SEPARATOR_CELL = Pattern.compile("^:?-{1,}:?$");
    private static final Pattern CELL_SPLIT = Pattern.compile("(?<!\\\\)\\|");

    private Md() {
    }

    public static String toHtml(String markdown) {
        if (markdown == null || markdown.isBlank()) {
            return "";
        }
        String[] lines = markdown.replace("\r\n", "\n").split("\n", -1);
        StringBuilder out = new StringBuilder();
        StringBuilder para = new StringBuilder();
        String list = null; // "ul" | "ol"
        boolean inCode = false;

        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].stripTrailing();
            if (line.startsWith("```")) {
                flushPara(out, para);
                list = closeList(out, list);
                inCode = !inCode;
                out.append(inCode ? "<pre class=\"code\"><code>" : "</code></pre>");
                continue;
            }
            if (inCode) {
                out.append(Html.esc(line)).append('\n');
                continue;
            }
            if (line.isBlank()) {
                flushPara(out, para);
                list = closeList(out, list);
                continue;
            }
            if (line.startsWith("|") && i + 1 < lines.length && isSeparator(lines[i + 1])) {
                flushPara(out, para);
                list = closeList(out, list);
                i = table(out, lines, i);
                continue;
            }
            if (line.startsWith("#")) {
                flushPara(out, para);
                list = closeList(out, list);
                int level = Math.min(4, line.indexOf(' '));
                String text = line.substring(Math.min(line.length(), level + 1));
                out.append("<h").append(level).append('>').append(inline(text))
                        .append("</h").append(level).append('>');
                continue;
            }
            Matcher ol = ORDERED.matcher(line);
            if (ol.matches()) {
                flushPara(out, para);
                if (!"ol".equals(list)) {
                    list = closeList(out, list);
                    int start = Integer.parseInt(ol.group(1));
                    out.append(start == 1 ? "<ol>" : "<ol start=\"" + start + "\">");
                    list = "ol";
                }
                out.append("<li>").append(inline(ol.group(2))).append("</li>");
                continue;
            }
            if (line.startsWith("- ") || line.startsWith("* ")) {
                flushPara(out, para);
                if (!"ul".equals(list)) {
                    list = closeList(out, list);
                    out.append("<ul>");
                    list = "ul";
                }
                out.append("<li>").append(inline(line.substring(2))).append("</li>");
                continue;
            }
            list = closeList(out, list);
            if (!para.isEmpty()) {
                para.append(' ');
            }
            para.append(line);
        }
        flushPara(out, para);
        list = closeList(out, list);
        if (inCode) {
            out.append("</code></pre>");
        }
        return out.toString();
    }

    /** Renders the table that starts at {@code start} and returns the index of its last line. */
    private static int table(StringBuilder out, String[] lines, int start) {
        List<String> header = splitCells(lines[start]);
        List<String> align = alignments(lines[start + 1]);
        List<List<String>> rows = new ArrayList<>();
        int i = start + 2;
        while (i < lines.length && lines[i].stripTrailing().startsWith("|")) {
            rows.add(splitCells(lines[i]));
            i++;
        }
        out.append("<table class=\"table\"><thead><tr>");
        for (int c = 0; c < header.size(); c++) {
            out.append("<th").append(cellClass(align, c)).append('>')
                    .append(inline(header.get(c))).append("</th>");
        }
        out.append("</tr></thead><tbody>");
        for (List<String> row : rows) {
            out.append("<tr>");
            for (int c = 0; c < header.size(); c++) {
                String value = c < row.size() ? row.get(c) : "";
                out.append("<td").append(cellClass(align, c)).append('>')
                        .append(inline(value)).append("</td>");
            }
            out.append("</tr>");
        }
        out.append("</tbody></table>");
        return i - 1;
    }

    private static String cellClass(List<String> align, int column) {
        String a = column < align.size() ? align.get(column) : "";
        return "right".equals(a) ? " class=\"num\"" : "";
    }

    private static boolean isSeparator(String line) {
        String trimmed = line.strip();
        if (!trimmed.startsWith("|")) {
            return false;
        }
        List<String> cells = splitCells(line);
        if (cells.isEmpty()) {
            return false;
        }
        for (String cell : cells) {
            if (!SEPARATOR_CELL.matcher(cell).matches()) {
                return false;
            }
        }
        return true;
    }

    /** The alignment row as left/center/right per column; anything else is left. */
    private static List<String> alignments(String line) {
        List<String> out = new ArrayList<>();
        for (String cell : splitCells(line)) {
            if (SEPARATOR_CELL.matcher(cell).matches()) {
                boolean left = cell.startsWith(":");
                boolean right = cell.endsWith(":");
                out.add(left && right ? "center" : right ? "right" : "left");
            } else {
                out.add("left");
            }
        }
        return out;
    }

    /** Splits a pipe row into trimmed cells, honouring {@code \|} as a literal pipe. */
    private static List<String> splitCells(String line) {
        String trimmed = line.strip();
        if (trimmed.startsWith("|")) {
            trimmed = trimmed.substring(1);
        }
        if (trimmed.endsWith("|") && !trimmed.endsWith("\\|")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        List<String> cells = new ArrayList<>();
        if (trimmed.isEmpty()) {
            return cells;
        }
        for (String cell : CELL_SPLIT.split(trimmed, -1)) {
            cells.add(cell.strip().replace("\\|", "|"));
        }
        return cells;
    }

    private static String closeList(StringBuilder out, String list) {
        if (list != null) {
            out.append("</").append(list).append('>');
        }
        return null;
    }

    private static void flushPara(StringBuilder out, StringBuilder para) {
        if (para.isEmpty()) {
            return;
        }
        out.append("<p>").append(inline(para.toString())).append("</p>");
        para.setLength(0);
    }

    private static String inline(String text) {
        String s = Html.esc(text);
        s = INLINE_CODE.matcher(s).replaceAll(m -> "<code>" + Matcher.quoteReplacement(m.group(1)) + "</code>");
        s = LINK.matcher(s).replaceAll(m -> "<a href=\"" + m.group(2) + "\" rel=\"noopener noreferrer\">"
                + Matcher.quoteReplacement(m.group(1)) + "</a>");
        s = BOLD.matcher(s).replaceAll(m -> "<strong>" + Matcher.quoteReplacement(m.group(1)) + "</strong>");
        s = ITALIC.matcher(s).replaceAll(m -> "<em>" + Matcher.quoteReplacement(m.group(1)) + "</em>");
        return s;
    }
}
