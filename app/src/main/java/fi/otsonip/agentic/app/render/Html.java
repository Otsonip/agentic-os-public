package fi.otsonip.agentic.app.render;

import java.util.List;
import java.util.Map;

/**
 * Tiny, total HTML builder. Every value that reaches the output goes through {@link #esc},
 * so a malicious or confused model cannot inject markup: this is the only place the renderer
 * concatenates strings.
 */
public final class Html {

    private Html() {
    }

    public static String esc(Object o) {
        if (o == null) {
            return "";
        }
        String s = String.valueOf(o);
        StringBuilder sb = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '<' -> sb.append("&lt;");
                case '>' -> sb.append("&gt;");
                case '&' -> sb.append("&amp;");
                case '"' -> sb.append("&quot;");
                case '\'' -> sb.append("&#39;");
                default -> sb.append(c);
            }
        }
        return sb.toString();
    }

    public static String el(String tag, String attrs, String inner) {
        StringBuilder sb = new StringBuilder(64);
        sb.append('<').append(tag);
        if (attrs != null && !attrs.isBlank()) {
            sb.append(' ').append(attrs);
        }
        if (inner == null) {
            sb.append(">");
            return sb.toString();
        }
        sb.append('>').append(inner).append("</").append(tag).append('>');
        return sb.toString();
    }

    public static String el(String tag, String attrs) {
        return el(tag, attrs, "");
    }

    /** Renders a list of already-rendered fragments. */
    public static String join(List<String> parts) {
        return String.join("", parts);
    }

    /** Builds {@code key="value"} attribute pairs, skipping null/blank values. */
    public static String attrs(Object... kv) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            Object v = kv[i + 1];
            if (v == null) {
                continue;
            }
            String s = String.valueOf(v);
            if (s.isBlank()) {
                continue;
            }
            sb.append(sb.isEmpty() ? "" : " ").append(kv[i]).append("=\"").append(esc(s)).append('"');
        }
        return sb.toString();
    }

    /** JSON literal for an htmx {@code hx-vals} attribute (already attribute-escaped by {@link #attrs}). */
    public static String jsonAttr(Map<String, ?> map) {
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (var e : map.entrySet()) {
            if (!first) {
                sb.append(',');
            }
            first = false;
            sb.append('"').append(e.getKey().replace("\"", "")).append("\":");
            Object v = e.getValue();
            if (v instanceof Number || v instanceof Boolean) {
                sb.append(v);
            } else {
                sb.append('"').append(String.valueOf(v).replace("\\", "\\\\").replace("\"", "\\\"")).append('"');
            }
        }
        return sb.append('}').toString();
    }

    public static String nonNull(Object o, String fallback) {
        return o == null || String.valueOf(o).isBlank() ? fallback : String.valueOf(o);
    }
}
