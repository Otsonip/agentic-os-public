package fi.otsonip.agentic.app.render;

import fi.otsonip.agentic.core.graph.GraphLayout;

import java.util.List;
import java.util.Locale;

import static fi.otsonip.agentic.app.render.Html.esc;

/**
 * Server-side SVG. Charts and process graphs are drawn on the server from the same numbers the
 * simulator produced, so there is no charting library, no client-side scale and no way for the
 * picture and the data to disagree.
 */
public final class Svg {

    private Svg() {
    }

    public static String line(List<Double> values, int height) {
        if (values.isEmpty()) {
            return "";
        }
        double min = values.stream().mapToDouble(Double::doubleValue).min().orElse(0);
        double max = values.stream().mapToDouble(Double::doubleValue).max().orElse(1);
        double range = max - min == 0 ? 1 : max - min;
        StringBuilder pts = new StringBuilder();
        for (int i = 0; i < values.size(); i++) {
            double x = values.size() == 1 ? 50 : i * 100.0 / (values.size() - 1);
            double y = 96 - (values.get(i) - min) / range * 88;
            pts.append(String.format(Locale.ROOT, "%.2f,%.2f ", x, y));
        }
        return "<svg class=\"svg-chart\" viewBox=\"0 0 100 100\" preserveAspectRatio=\"none\" "
                + "height=\"" + height + "\" role=\"img\">"
                + "<polyline fill=\"none\" stroke=\"currentColor\" stroke-width=\"1.6\" "
                + "vector-effect=\"non-scaling-stroke\" points=\"" + pts.toString().trim() + "\"/>"
                + "</svg>";
    }

    public static String bars(List<Double> values, int height) {
        if (values.isEmpty()) {
            return "";
        }
        double max = values.stream().mapToDouble(Double::doubleValue).max().orElse(1);
        double range = max == 0 ? 1 : max;
        double w = 100.0 / values.size();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < values.size(); i++) {
            double bh = values.get(i) / range * 96;
            sb.append(String.format(Locale.ROOT,
                    "<rect x=\"%.2f\" y=\"%.2f\" width=\"%.2f\" height=\"%.2f\"/>",
                    i * w + w * 0.12, 98 - bh, w * 0.76, bh));
        }
        return "<svg class=\"svg-chart\" viewBox=\"0 0 100 100\" preserveAspectRatio=\"none\" "
                + "height=\"" + height + "\" role=\"img\"><g fill=\"currentColor\">"
                + sb + "</g></svg>";
    }

    public static String histogram(List<Double> counts, int height) {
        return bars(counts, height);
    }

    /**
     * A distribution you can actually read: the shape, the P10–P90 band and the three quantiles
     * marked on it. Axis ends are labelled from the bins, so the picture cannot disagree with the
     * numbers the simulator produced.
     */
    public static String histogram(List<Double> bins, List<Double> counts,
                                   double p10, double p50, double p90, String unit, int height) {
        if (counts == null || counts.isEmpty()) {
            return "";
        }
        double first = bins != null && bins.size() > 1 ? bins.get(0) : 0;
        double last = bins != null && bins.size() > 1 ? bins.get(bins.size() - 1) : counts.size();
        double span = last - first == 0 ? 1 : last - first;
        double maxCount = counts.stream().mapToDouble(Double::doubleValue).max().orElse(1);
        maxCount = maxCount == 0 ? 1 : maxCount;

        double w = 760;
        double top = 20;
        double base = height - 22;
        double plotH = base - top;
        double left = 8;
        double plotW = w - 2 * left;

        java.util.function.DoubleUnaryOperator x = v -> left + (v - first) / span * plotW;
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.ROOT,
                "<svg class=\"svg-chart svg-hist\" viewBox=\"0 0 %.0f %.0f\" width=\"100%%\" height=\"%d\" role=\"img\">",
                w, (double) height, height));

        double bandFrom = Double.isNaN(p10) ? first : Math.max(first, p10);
        double bandTo = Double.isNaN(p90) ? last : Math.min(last, p90);
        if (bandTo > bandFrom) {
            sb.append(String.format(Locale.ROOT,
                    "<rect x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" fill=\"#7a6cf0\" fill-opacity=\".10\"/>",
                    x.applyAsDouble(bandFrom), top, x.applyAsDouble(bandTo) - x.applyAsDouble(bandFrom), plotH));
        }
        sb.append("<line x1=\"" + left + "\" y1=\"" + base + "\" x2=\"" + (w - left) + "\" y2=\"" + base
                + "\" stroke=\"rgba(150,160,210,.28)\"/>");
        sb.append("<g fill=\"#ff4f66\" fill-opacity=\".85\">");
        for (int i = 0; i < counts.size(); i++) {
            double x0 = x.applyAsDouble(first + span * i / counts.size());
            double x1 = x.applyAsDouble(first + span * (i + 1) / counts.size());
            double bh = counts.get(i) / maxCount * plotH;
            sb.append(String.format(Locale.ROOT,
                    "<rect x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" rx=\"1\"/>",
                    x0 + 0.5, base - bh, Math.max(1, x1 - x0 - 1.2), bh));
        }
        sb.append("</g>");
        // The top of the plot is the peak count: one number is enough to read the magnitude,
        // and it comes from the data rather than from an axis the model could invent.
        sb.append(String.format(Locale.ROOT,
                "<text x=\"%.1f\" y=\"%.1f\" text-anchor=\"end\" font-family=\"monospace\" font-size=\"9.5\" "
                        + "fill=\"#6b7192\">%s</text>",
                w - left, top - 6.0, trimNumber(maxCount)));

        double[][] marks = {{p10, 0}, {p50, 1}, {p90, 0}};
        String[] names = {"P10", "P50", "P90"};
        for (int i = 0; i < marks.length; i++) {
            double v = marks[i][0];
            if (Double.isNaN(v)) {
                continue;
            }
            double mx = x.applyAsDouble(Math.max(first, Math.min(last, v)));
            boolean main = marks[i][1] == 1;
            sb.append(String.format(Locale.ROOT,
                    "<line x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" stroke=\"%s\" stroke-width=\"1\" "
                            + "stroke-dasharray=\"2 3\" stroke-opacity=\"%s\"/>",
                    mx, top - 4, mx, base, main ? "#ff4f66" : "#7a6cf0", main ? "1" : ".8"));
            String anchor = mx > w - 60 ? "end" : "start";
            double tx = anchor.equals("end") ? mx - 4 : mx + 4;
            sb.append(String.format(Locale.ROOT,
                    "<text x=\"%.1f\" y=\"%.1f\" text-anchor=\"%s\" font-family=\"monospace\" font-size=\"9.5\" "
                            + "fill=\"%s\">%s %s</text>",
                    tx, top - 8, anchor, main ? "#ff8a9a" : "#a49bf5",
                    names[i], trimNumber(v)));
        }
        sb.append(String.format(Locale.ROOT,
                "<text x=\"%.1f\" y=\"%.1f\" font-family=\"monospace\" font-size=\"9.5\" fill=\"#6b7192\">%s%s</text>",
                left, (double) height - 6, trimNumber(first), unit.isBlank() ? "" : " " + esc(unit)));
        sb.append(String.format(Locale.ROOT,
                "<text x=\"%.1f\" y=\"%.1f\" text-anchor=\"end\" font-family=\"monospace\" font-size=\"9.5\" "
                        + "fill=\"#6b7192\">%s%s</text>",
                w - left, (double) height - 6, trimNumber(last), unit.isBlank() ? "" : " " + esc(unit)));
        sb.append("</svg>");
        return sb.toString();
    }

    private static String trimNumber(double v) {
        if (Math.abs(v - Math.rint(v)) < 1e-9) {
            return String.valueOf((long) Math.rint(v));
        }
        return String.format(Locale.ROOT, "%.1f", v);
    }

    /**
     * A trend with no axes: the shape is the message. Used inside a metric, so it must not
     * introduce its own scale or labels — it inherits {@code currentColor} from the metric tone.
     */
    public static String sparkline(List<Double> values, int height) {
        if (values == null || values.size() < 2) {
            return "";
        }
        double min = values.stream().mapToDouble(Double::doubleValue).min().orElse(0);
        double max = values.stream().mapToDouble(Double::doubleValue).max().orElse(1);
        double range = max - min == 0 ? 1 : max - min;
        StringBuilder pts = new StringBuilder();
        StringBuilder area = new StringBuilder("M0,100 ");
        for (int i = 0; i < values.size(); i++) {
            double x = i * 100.0 / (values.size() - 1);
            double y = 92 - (values.get(i) - min) / range * 84;
            pts.append(String.format(Locale.ROOT, "%.2f,%.2f ", x, y));
            area.append(String.format(Locale.ROOT, "L%.2f,%.2f ", x, y));
        }
        area.append("L100,100 Z");
        return "<svg class=\"svg-spark\" viewBox=\"0 0 100 100\" preserveAspectRatio=\"none\" "
                + "height=\"" + height + "\" role=\"img\" aria-hidden=\"true\">"
                + "<path d=\"" + area + "\" fill=\"currentColor\" fill-opacity=\".12\" stroke=\"none\"/>"
                + "<polyline fill=\"none\" stroke=\"currentColor\" stroke-width=\"1.4\" "
                + "vector-effect=\"non-scaling-stroke\" points=\"" + pts.toString().trim() + "\"/>"
                + "</svg>";
    }

    public static String graph(GraphLayout.Layout layout, List<String> highlight) {
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.ROOT,
                "<svg class=\"svg-graph\" viewBox=\"0 0 %.0f %.0f\" width=\"%.0f\" height=\"%.0f\" role=\"img\">",
                layout.width(), layout.height(), layout.width(), layout.height()));
        sb.append("<defs><marker id=\"arrow\" viewBox=\"0 0 8 8\" refX=\"7\" refY=\"4\" ")
                .append("markerWidth=\"6\" markerHeight=\"6\" orient=\"auto-start-reverse\">")
                .append("<path d=\"M0,0 L8,4 L0,8 z\" fill=\"currentColor\"/></marker></defs>");
        sb.append("<g class=\"edges\">");
        for (GraphLayout.Edge e : layout.edges()) {
            sb.append(String.format(Locale.ROOT,
                    "<path d=\"M%.1f,%.1f C%.1f,%.1f %.1f,%.1f %.1f,%.1f\" fill=\"none\" " +
                            "stroke=\"currentColor\" stroke-width=\"1.2\" marker-end=\"url(#arrow)\"/>",
                    e.x1(), e.y1(),
                    e.x1() + 26, e.y1(), e.x2() - 26, e.y2(),
                    e.x2() - 2, e.y2()));
        }
        sb.append("</g><g class=\"nodes\">");
        for (GraphLayout.Placed p : layout.nodes()) {
            String heat = p.criticality() >= 0.6 ? "hot" : p.criticality() >= 0.25 ? "warm" : "cool";
            String extra = highlight.contains(p.id()) ? " highlight" : "";
            sb.append(String.format(Locale.ROOT,
                    "<g class=\"node %s%s\" transform=\"translate(%.1f,%.1f)\">", heat, extra, p.x(), p.y()));
            sb.append(String.format(Locale.ROOT,
                    "<rect width=\"%.0f\" height=\"%.0f\" rx=\"10\"/>", p.w(), p.h()));
            sb.append("<text class=\"node-label\" x=\"14\" y=\"25\">").append(truncate(p.label(), 24)).append("</text>");
            sb.append("<text class=\"node-type\" x=\"14\" y=\"43\">").append(esc(p.type())).append("</text>");
            if (p.criticality() > 0) {
                sb.append(String.format(Locale.ROOT,
                        "<text class=\"node-crit\" x=\"%.0f\" y=\"25\" text-anchor=\"end\">%d%%</text>",
                        p.w() - 12, Math.round(p.criticality() * 100)));
            }
            sb.append("</g>");
        }
        sb.append("</g></svg>");
        return sb.toString();
    }

    private static String truncate(String s, int max) {
        String v = s == null ? "" : s;
        return esc(v.length() <= max ? v : v.substring(0, max - 1) + "…");
    }
}
