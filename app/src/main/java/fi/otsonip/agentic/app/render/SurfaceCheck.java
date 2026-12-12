package fi.otsonip.agentic.app.render;

import fi.otsonip.agentic.core.protocol.UiProtocol.Component;
import fi.otsonip.agentic.core.protocol.UiProtocol.Surface;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The deterministic half of the test harness: what can be proven about a rendered view without a
 * browser.
 *
 * <p>It answers the questions that actually come back from real runs — did the model ask for data it
 * never loaded, did it leave a placeholder in, is a binding unresolved, did a component fall through
 * to the unknown-type branch — and it answers them on the HTML that will be shipped, not on the
 * surface as written.
 *
 * <p>What it cannot answer is geometry: zero-size nodes, horizontal clipping and console errors need
 * a real DOM. Those belong to the browser pass; this class deliberately does not pretend otherwise.
 */
public final class SurfaceCheck {

    public record Finding(String code, String componentId, String message) {
    }

    public record Report(boolean passed, List<Finding> findings) {
        public Report {
            findings = List.copyOf(findings);
        }

        public String summary() {
            if (passed) {
                return "ok";
            }
            StringBuilder sb = new StringBuilder();
            for (Finding f : findings) {
                if (!sb.isEmpty()) {
                    sb.append("; ");
                }
                sb.append(f.code()).append(": ").append(f.message());
                if (f.componentId() != null) {
                    sb.append(" [").append(f.componentId()).append(']');
                }
            }
            return sb.toString();
        }

        public List<Map<String, Object>> asList() {
            List<Map<String, Object>> out = new ArrayList<>();
            for (Finding f : findings) {
                Map<String, Object> m = new java.util.LinkedHashMap<>();
                m.put("code", f.code());
                m.put("componentId", f.componentId());
                m.put("message", f.message());
                out.add(m);
            }
            return out;
        }
    }

    /** Markers the renderer emits when it had nothing to draw. Each one is a lie on screen. */
    private static final List<String> PLACEHOLDERS = List.of(
            "No data.", "No graph.", "Unknown component",
            // The Finnish forms are kept as well: an old saved view can still carry one, and a placeholder
            // that is not recognised is a placeholder that ships.
            "Ei dataa.", "Ei graafia.", "Tuntematon komponentti");

    private static final int MAX_COMPONENTS = 200;

    private SurfaceCheck() {
    }

    public static Report check(Surface surface, String html) {
        return check(surface, html, null);
    }

    public static Report check(Surface surface, String html, Bindings bindings) {
        List<Finding> findings = new ArrayList<>();
        if (surface == null || surface.components().isEmpty()) {
            return new Report(false, List.of(new Finding("empty", null, "surface has no components")));
        }
        if (html == null || html.isBlank()) {
            findings.add(new Finding("render", null, "renderer produced no HTML"));
        }
        if (surface.components().size() > MAX_COMPONENTS) {
            findings.add(new Finding("size", null,
                    surface.components().size() + " components is above the " + MAX_COMPONENTS + " budget"));
        }
        if (html != null) {
            for (String marker : PLACEHOLDERS) {
                if (html.contains(marker)) {
                    findings.add(new Finding("placeholder", null,
                            "the view says \"" + marker + "\" — the data it asked for was never loaded"));
                }
            }
            if (html.contains("alert tone-danger")) {
                findings.add(new Finding("blocked", null, "a component was refused at render time"));
            }
            // An empty chart box is a chart the model asked for and did not get: the lists it bound
            // resolved to nothing. It looks like a deliberate blank, which is why it survives review.
            if (html.contains("class=\"chart\"></div>")) {
                findings.add(new Finding("empty-chart", null,
                        "a chart rendered as an empty box: its bins, counts or series resolved to nothing"));
            }
        }
        checkProps(surface, findings);
        if (bindings != null) {
            checkBindings(surface, bindings, findings);
        }
        return new Report(findings.isEmpty(), findings);
    }

    /**
     * A binding that resolves to nothing renders as its own key without the {@code $} — which looks
     * like real text and is the hardest failure to spot by eye. Only a resolver can tell the
     * difference, so the check asks it.
     */
    private static void checkBindings(Surface surface, Bindings bindings, List<Finding> findings) {
        for (Component c : surface.components().values()) {
            scanProps(c.id(), c.props(), bindings, findings, 0);
        }
    }

    private static void scanProps(String id, Object value, Bindings bindings, List<Finding> out, int depth) {
        if (depth > 8 || value == null) {
            return;
        }
        if (value instanceof Map<?, ?> m) {
            m.values().forEach(v -> scanProps(id, v, bindings, out, depth + 1));
            return;
        }
        if (value instanceof List<?> l) {
            l.forEach(v -> scanProps(id, v, bindings, out, depth + 1));
            return;
        }
        if (value instanceof String s && s.matches("^\\$[A-Za-z][A-Za-z0-9_.]*$")) {
            Object resolved = bindings.resolve(s);
            // Unresolved bindings render as "?" + key: visible, but only a resolver knows why.
            if (resolved instanceof String rs && rs.equals("?" + s.substring(1))) {
                out.add(new Finding("binding", id, "binding " + s + " resolved to nothing"));
            }
        }
    }

    private static void checkProps(Surface surface, List<Finding> findings) {
        for (Component c : surface.components().values()) {
            String type = c.type() == null ? "" : c.type();
            switch (type) {
                case "Text", "Badge", "Markdown", "Code" -> {
                    Object value = c.props().get("value");
                    if (value == null || String.valueOf(value).isBlank()) {
                        findings.add(new Finding("empty-text", c.id(), type + " has no text"));
                    }
                }
                case "MetricCard" -> {
                    if (isBlank(c.props().get("value"))) {
                        findings.add(new Finding("empty-value", c.id(), "MetricCard has no value"));
                    }
                    if (isBlank(c.props().get("label"))) {
                        findings.add(new Finding("empty-label", c.id(), "MetricCard has no label"));
                    }
                }
                case "Image" -> {
                    Object src = c.props().get("src");
                    if (src == null || !String.valueOf(src).toLowerCase(Locale.ROOT).startsWith("http")) {
                        findings.add(new Finding("image-src", c.id(), "Image needs an http(s) source"));
                    }
                }
                case "Button" -> {
                    if (isBlank(c.props().get("action"))) {
                        findings.add(new Finding("dead-button", c.id(), "Button has no action"));
                    }
                }
                case "ChartLine", "ChartBar" -> {
                    if (!(c.props().get("series") instanceof List<?> l) || l.isEmpty()) {
                        findings.add(new Finding("no-series", c.id(), type + " has no series"));
                    }
                }
                default -> {
                }
            }
        }
    }

    private static boolean isBlank(Object v) {
        return v == null || String.valueOf(v).isBlank();
    }
}
