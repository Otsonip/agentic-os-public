package fi.otsonip.agentic.app.web;

import fi.otsonip.agentic.app.render.Html;

import java.util.Map;

import static fi.otsonip.agentic.app.render.Html.attrs;
import static fi.otsonip.agentic.app.render.Html.el;
import static fi.otsonip.agentic.app.render.Html.esc;

/** Chat markup. Server-rendered like everything else — no client-side templating. */
public final class Views {

    private Views() {
    }

    public static String toolTrace(String name, boolean ok, double ms) {
        return el("div", attrs("class", "trace " + (ok ? "ok" : "err")),
                el("code", null, esc(name))
                        + el("span", attrs("class", "trace-ms"), esc(Math.round(ms) + " ms")));
    }

    /** One line per tool call including what it was asked to do — the live "what is happening". */
    public static String toolTrace(String name, boolean ok, double ms, String args) {
        String summary = args == null || args.isBlank() || "{}".equals(args.trim()) ? "" : args.trim();
        if (summary.length() > 90) {
            summary = summary.substring(0, 90) + "…";
        }
        return el("div", attrs("class", "trace " + (ok ? "ok" : "err")),
                el("code", null, esc(name) + (summary.isEmpty() ? "" : " " + esc(summary)))
                        + el("span", attrs("class", "trace-ms"), esc(Math.round(ms) + " ms")));
    }


    /** 2D/3D projection switch. Only components with both projections react to it. */
    public static String toolbar(String mode) {
        String current = "3d".equals(mode) ? "3d" : "2d";
        return el("div", attrs("class", "view-switch"),
                segment("2D", "2d", current)
                        + segment("3D", "3d", current));
    }

    private static String segment(String label, String value, String current) {
        return el("button", attrs("class", "seg" + (value.equals(current) ? " on" : ""),
                "type", "button",
                "hx-post", "/api/view",
                "hx-vals", Html.jsonAttr(Map.of("mode", value)),
                "hx-target", "#surface",
                "hx-swap", "innerHTML"), label);
    }

    /** Out-of-band swap used to update the surface from a chat response. */
    public static String oob(String id, String innerHtml) {
        return el("div", attrs("id", id, "hx-swap-oob", "innerHTML"), innerHtml);
    }


}
