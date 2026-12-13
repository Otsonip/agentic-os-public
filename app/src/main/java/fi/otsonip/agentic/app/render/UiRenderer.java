package fi.otsonip.agentic.app.render;

import fi.otsonip.agentic.app.i18n.Messages;
import fi.otsonip.agentic.core.graph.GraphLayout;
import fi.otsonip.agentic.core.graph.ProcessGraph;
import fi.otsonip.agentic.core.scene.Scene;
import fi.otsonip.agentic.core.scene.SceneFromGraph;
import fi.otsonip.agentic.core.protocol.UiProtocol.Component;
import fi.otsonip.agentic.core.protocol.UiProtocol.Surface;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static fi.otsonip.agentic.app.render.Html.attrs;
import static fi.otsonip.agentic.app.render.Html.el;
import static fi.otsonip.agentic.app.render.Html.esc;

/**
 * Turns a validated {@link Surface} into HTML.
 *
 * <p>This is the "display device" of the architecture: a fixed, audited set of components, driven
 * entirely by data. There is no template marketplace and no eval — a type is either in the
 * registry and rendered here, or the surface does not validate.
 */
public final class UiRenderer {

    private final SceneRenderer sceneRenderer = new SceneRenderer();
    private final Messages messages;

    public UiRenderer() {
        this(Messages.defaults());
    }

    public UiRenderer(Messages messages) {
        this.messages = messages == null ? Messages.defaults() : messages;
    }

    /** Chrome copy for this context's language. */
    private String t(Context ctx, String key, Object... args) {
        return messages.t(key, ctx.locale(), args);
    }

    /**
     * Everything a component may bind to at render time.
     *
     * @param viewMode {@code 2d} or {@code 3d}; only affects components whose registry entry
     *                 declares both projections. This is the whole 2D/3D switch.
     */
    public record Context(Bindings bindings, Map<String, ProcessGraph> graphs, String surfaceId, String viewMode,
                          Locale locale) {

        public Context {
            viewMode = viewMode == null || viewMode.isBlank() ? "2d" : viewMode;
            locale = fi.otsonip.agentic.app.i18n.Languages.normalise(locale);
        }

        /** Older call sites: the component chrome speaks Finnish unless a locale is passed. */
        public Context(Bindings bindings, Map<String, ProcessGraph> graphs, String surfaceId, String viewMode) {
            this(bindings, graphs, surfaceId, viewMode, fi.otsonip.agentic.app.i18n.Languages.DEFAULT);
        }

        public static Context of(Bindings bindings) {
            return new Context(bindings, Map.of(), "default", "2d");
        }

        /** The locale must travel with the context: LocaleContextHolder dies at the thread boundary. */
        public static Context of(Bindings bindings, Locale locale) {
            return new Context(bindings, Map.of(), "default", "2d", locale);
        }

        public boolean is3d() {
            return "3d".equals(viewMode);
        }
    }

    public String render(Surface surface, Context ctx) {
        if (surface == null || surface.root() == null || surface.components().isEmpty()) {
            return el("div", attrs("class", "empty"),
                    esc(t(ctx, "ui.empty")));
        }
        return node(surface, surface.root(), ctx, 0);
    }

    private String node(Surface s, String id, Context ctx, int depth) {
        if (id == null || depth > 40) {
            return "";
        }
        Component c = s.components().get(id);
        if (c == null) {
            return "";
        }
        List<String> parts = new ArrayList<>();
        for (String child : c.children()) {
            parts.add(node(s, child, ctx, depth + 1));
        }
        // Split is the one layout that needs its children as separate objects, not one blob.
        if ("Split".equals(c.type())) {
            return split(c, parts);
        }
        return component(c, ctx, String.join("", parts));
    }

    // ------------------------------------------------------------------ dispatch

    private String component(Component c, Context ctx, String kids) {
        return switch (c.type()) {
            // layout
            case "Stack" -> el("div", attrs("class", "stack " + gap(c) + " " + align(c)), kids);
            case "Row" -> el("div", attrs("class", "row " + gap(c) + " " + align(c)
                    + (bool(c, "wrap") ? " wrap" : "")), kids);
            case "Grid" -> el("div", attrs("class", "grid cols-" + num(c, "columns", 2) + " " + gap(c)), kids);
            case "Hero" -> hero(c, ctx, kids);
            case "KpiRail" -> el("section", attrs("class", "kpi-rail"), kids);
            case "Card" -> card(c, kids);
            case "Section" -> el("section", attrs("class", "section"),
                    (str(c, "title", ctx) == null ? "" : el("h3", attrs("class", "section-title"), esc(str(c, "title", ctx))))
                            + el("div", attrs("class", "section-body"), kids));
            case "Tabs" -> el("div", attrs("class", "tabs"), kids);
            case "Tab" -> el("div", attrs("class", "tab"),
                    el("div", attrs("class", "tab-label"), esc(str(c, "label", ctx))) + kids);

            // content
            case "Text" -> text(c, ctx);
            case "Markdown" -> el("div", attrs("class", "md"), Md.toHtml(str(c, "value", ctx)));
            case "Code" -> el("pre", attrs("class", "code"),
                    el("code", attrs("data-lang", str(c, "language", ctx)), esc(str(c, "value", ctx))));
            case "Badge" -> el("span", attrs("class", "badge tone-" + tone(c, "neutral")), esc(str(c, "value", ctx)));
            case "Alert" -> alert(c, ctx);
            case "Image" -> image(c, ctx);
            case "Divider" -> el("hr", attrs("class", "divider"));
            case "Provenance" -> provenance(c, ctx);
            case "SurfaceState" -> surfaceState(c, ctx);

            // input
            case "Slider" -> slider(c, ctx);
            case "NumberField" -> numberField(c, ctx);
            case "TextField" -> textField(c, ctx);
            case "Select" -> select(c, ctx);
            case "Toggle" -> toggle(c, ctx);
            case "Button" -> button(c, ctx);

            // data
            case "MetricCard" -> metricCard(c, ctx);
            case "Table" -> table(c, ctx);
            case "ChartLine" -> chart(c, ctx, false);
            case "ChartBar" -> chart(c, ctx, true);
            case "Histogram" -> histogram(c, ctx);
            case "KeyValue" -> keyValue(c, ctx);
            case "Stat" -> stat(c, ctx);
            case "RankList" -> rankList(c, ctx);
            case "Sparkline" -> sparkline(c, ctx);

            // graph
            case "GraphCanvas" -> graphCanvas(c, ctx);
            case "Scene3D" -> scene3d(c, ctx);
            case "NodeInspector" -> nodeInspector(c, ctx);
            case "CriticalPath" -> criticalPath(c, ctx);
            case "ScenarioCompare" -> scenarioCompare(c, ctx);

            // ---------------- legal@1 ----------------
            case "StatuteCard" -> statuteCard(c, ctx);
            case "CitationCard" -> citationCard(c, ctx);
            case "MarkedText" -> markedText(c, ctx);
            case "CitationList" -> citationList(c, ctx);
            case "Tree" -> tree(c, ctx);
            case "Timeline" -> timeline(c, ctx);

            // agent
            case "ToolCall" -> toolCall(c, ctx);
            case "ApprovalGate" -> approvalGate(c, ctx);
            case "Progress" -> progress(c, ctx);

            // chat@1 — the conversation rendered from the same library as everything else
            // trace@1 — the view of its own sources
            case "TraceStep" -> traceStep(c, ctx);
            case "TraceLayers" -> traceLayers(c, ctx);
            case "TraceSource" -> traceSource(c, ctx);
            case "TraceGap" -> traceGap(c, ctx);
            case "TraceLens" -> traceLens(c, ctx);
            case "MessageList" -> el("div", attrs("class", "chat-log"), kids);
            case "Message" -> message(c, ctx);
            case "Composer" -> composer(c, ctx);
            case "StatusLine" -> el("div", attrs("class", "trace thinking-line"),
                    el("code", null, esc(str(c, "text", ctx))));
            case "ToolTrace" -> toolTrace(c, ctx);

            default -> el("div", attrs("class", "alert tone-danger"),
                    esc("Tuntematon komponentti: " + c.type()));
        };
    }

    // ------------------------------------------------------------------ layout

    private String card(Component c, String kids) {
        String title = str(c, "title", null);
        String sub = str(c, "subtitle", null);
        StringBuilder head = new StringBuilder();
        if (title != null) {
            head.append(el("h3", attrs("class", "card-title"), esc(title)));
        }
        if (sub != null) {
            head.append(el("p", attrs("class", "card-sub"), esc(sub)));
        }
        return el("section", attrs("class", "card tone-" + tone(c, "neutral")),
                (head.isEmpty() ? "" : el("header", attrs("class", "card-head"), head.toString()))
                        + el("div", attrs("class", "card-body"), kids));
    }


    /**
     * The answer first: an eyebrow that says what this is, a claim, one sentence of support and
     * the run metadata. A generated view that opens with "Yhteenveto" makes the reader do the work.
     */
    private String hero(Component c, Context ctx, String kids) {
        String eyebrow = str(c, "eyebrow", ctx);
        String title = str(c, "title", ctx);
        String lead = str(c, "lead", ctx);
        StringBuilder meta = new StringBuilder();
        if (c.props().get("meta") instanceof List<?> items) {
            for (Object o : items) {
                if (o instanceof Map<?, ?> m) {
                    String label = m.get("label") == null ? null : String.valueOf(m.get("label"));
                    String value = m.get("value") == null ? null : String.valueOf(m.get("value"));
                    meta.append(el("div", attrs("class", "hero-meta-item"),
                            (label == null ? "" : el("dt", null, esc(label)))
                                    + el("dd", null, esc(value))));
                }
            }
        }
        return el("header", attrs("class", "hero"),
                el("div", attrs("class", "hero-text"),
                        (eyebrow == null ? "" : el("p", attrs("class", "hero-eyebrow"), esc(eyebrow)))
                                + el("h1", attrs("class", "hero-title"), emphasise(title, str(c, "emphasis", ctx)))
                                + (lead == null ? "" : el("p", attrs("class", "hero-lead"), esc(lead))))
                        + (meta.isEmpty() ? "" : el("dl", attrs("class", "hero-meta"), meta.toString()))
                        + kids);
    }

    /** Wraps one literal substring of the title in {@code <em>}; never interprets markup. */
    private static String emphasise(String title, String emphasis) {
        if (title == null) {
            return "";
        }
        if (emphasis == null || emphasis.isBlank()) {
            return esc(title);
        }
        int at = title.indexOf(emphasis);
        if (at < 0) {
            return esc(title);
        }
        return esc(title.substring(0, at))
                + el("em", null, esc(emphasis))
                + esc(title.substring(at + emphasis.length()));
    }

    /** Two columns: main on the left, aside on the right. Children arrive in authoring order. */
    private String split(Component c, List<String> parts) {
        String ratio = "r-" + Html.nonNull(str(c, "ratio", null), "2:1").replace(':', '-');
        String gap = "gap-" + Html.nonNull(str(c, "gap", null), "md");
        String main = parts.isEmpty() ? "" : parts.get(0);
        String aside = parts.size() > 1 ? parts.get(1) : "";
        return el("div", attrs("class", "split " + ratio + " " + gap),
                el("div", attrs("class", "split-main"), main)
                        + (aside.isBlank() ? "" : el("div", attrs("class", "split-aside"), aside)));
    }

    // ------------------------------------------------------------------ content

    private String text(Component c, Context ctx) {
        String variant = str(c, "variant", ctx);
        String tone = tone(c, "default");
        String tag = switch (variant == null ? "body" : variant) {
            case "h1" -> "h1";
            case "h2" -> "h2";
            case "h3" -> "h3";
            case "caption" -> "small";
            case "mono" -> "code";
            default -> "p";
        };
        return el(tag, attrs("class", "text tone-" + tone + " v-" + (variant == null ? "body" : variant)),
                esc(str(c, "value", ctx)));
    }

    private String alert(Component c, Context ctx) {
        String title = str(c, "title", ctx);
        return el("div", attrs("class", "alert tone-" + tone(c, "info")),
                (title == null ? "" : el("strong", null, esc(title)))
                        + el("span", null, esc(str(c, "value", ctx))));
    }

    private String image(Component c, Context ctx) {
        String src = str(c, "src", ctx);
        if (src == null || !(src.startsWith("https://") || src.startsWith("http://") || src.startsWith("/assets/"))) {
            return el("div", attrs("class", "alert tone-danger"), esc(t(ctx, "ui.image.blocked", src)));
        }
        return el("img", attrs("src", src, "alt", Html.nonNull(str(c, "alt", ctx), ""),
                "class", "img", "height", str(c, "height", ctx)), "");
    }


    /**
     * Where the numbers came from. Not decoration: it is the sentence that separates this product
     * from a chat that draws charts, so it is a component rather than a caption the model writes.
     */
    private String provenance(Component c, Context ctx) {
        String source = str(c, "source", ctx);
        String seed = str(c, "seed", ctx);
        double ms = dbl(c, "ms", -1);
        String note = str(c, "note", ctx);
        StringBuilder line = new StringBuilder();
        if (source != null) {
            line.append(esc(source));
        }
        if (seed != null) {
            line.append(line.isEmpty() ? "" : " · ").append(esc(t(ctx, "ui.provenance.seed", seed)));
        }
        if (ms >= 0) {
            line.append(line.isEmpty() ? "" : " · ").append(esc(fmt(ms))).append(" ms");
        }
        if (note != null) {
            line.append(line.isEmpty() ? "" : " · ").append(esc(note));
        }
        return el("div", attrs("class", "provenance"),
                el("span", attrs("class", "prov-dot"), "")
                        + el("span", attrs("class", "prov-line"), line.toString())
                        + (bool(c, "deterministic")
                        ? el("span", attrs("class", "prov-flag"), esc(t(ctx, "ui.provenance.deterministic")))
                        : ""));
    }

    /**
     * The four states a generated view can be in. Rendering them as components (not as ad-hoc
     * template branches) is what keeps "the user never sees a half-built screen" true everywhere.
     */
    private String surfaceState(Component c, Context ctx) {
        String state = Html.nonNull(str(c, "state", ctx), "empty");
        String message = str(c, "message", ctx);
        String retryAction = str(c, "retryAction", ctx);
        String body = message != null ? message : switch (state) {
            case "building" -> t(ctx, "ui.state.building");
            case "error" -> t(ctx, "ui.state.error");
            case "stale" -> t(ctx, "ui.state.stale");
            default -> t(ctx, "ui.state.empty");
        };
        String extra = "building".equals(state)
                ? el("div", attrs("class", "ss-skeleton"),
                el("i", attrs("style", "width:72%"), "") + el("i", attrs("style", "width:94%"), "")
                        + el("i", attrs("style", "width:58%"), ""))
                : "";
        String retry = "error".equals(state) && retryAction != null
                ? el("button", attrs("class", "btn tone-neutral",
                "hx-post", "/api/action",
                "hx-vals", Html.jsonAttr(Map.of("action", retryAction)),
                "hx-target", "#surface",
                "hx-swap", "innerHTML"),
                esc(Html.nonNull(str(c, "retryLabel", ctx), t(ctx, "ui.state.retry"))))
                : "";
        return el("div", attrs("class", "surface-state state-" + state),
                el("span", attrs("class", "ss-dot"), "")
                        + el("span", attrs("class", "ss-msg"), esc(body))
                        + retry + extra);
    }

    // ------------------------------------------------------------------ inputs

    private String slider(Component c, Context ctx) {
        String name = Html.nonNull(str(c, "name", ctx), "value");
        String nodeId = Html.nonNull(str(c, "nodeId", ctx), ctx.surfaceId());
        double min = dbl(c, "min", 0);
        double max = dbl(c, "max", 10);
        double step = dbl(c, "step", 1);
        double value = dbl(c, "value", min);
        String label = str(c, "label", ctx);
        String unit = str(c, "unit", ctx);
        return el("label", attrs("class", "slider"),
                el("span", attrs("class", "slider-head"),
                        esc(Html.nonNull(label, name))
                                + el("output", attrs("class", "slider-value"),
                                esc(fmt(value)) + (unit == null ? "" : " " + esc(unit))))
                        + el("input", attrs("type", "range", "name", "value",
                        "min", fmt(min), "max", fmt(max), "step", fmt(step), "value", fmt(value),
                        "hx-post", "/api/whatif",
                        "hx-trigger", "input changed delay:70ms",
                        "hx-include", "this",
                        "hx-target", "#surface",
                        "hx-swap", "innerHTML",
                        "hx-vals", Html.jsonAttr(Map.of("nodeId", nodeId, "param", name))), ""));
    }

    private String numberField(Component c, Context ctx) {
        String name = Html.nonNull(str(c, "name", ctx), "value");
        String nodeId = Html.nonNull(str(c, "nodeId", ctx), ctx.surfaceId());
        return el("label", attrs("class", "field"),
                el("span", null, esc(Html.nonNull(str(c, "label", ctx), name)))
                        + el("input", attrs("type", "number", "name", "value",
                        "value", str(c, "value", ctx),
                        "min", str(c, "min", ctx), "max", str(c, "max", ctx), "step", str(c, "step", ctx),
                        "hx-post", "/api/whatif",
                        "hx-trigger", "change delay:120ms",
                        "hx-include", "this",
                        "hx-target", "#surface",
                        "hx-swap", "innerHTML",
                        "hx-vals", Html.jsonAttr(Map.of("nodeId", nodeId, "param", name))), ""));
    }

    private String textField(Component c, Context ctx) {
        String name = Html.nonNull(str(c, "name", ctx), "value");
        return el("label", attrs("class", "field"),
                el("span", null, esc(Html.nonNull(str(c, "label", ctx), name)))
                        + el("input", attrs("type", "text", "name", name,
                        "placeholder", str(c, "placeholder", ctx),
                        "value", str(c, "value", ctx)), ""));
    }

    @SuppressWarnings("unchecked")
    private String select(Component c, Context ctx) {
        String name = Html.nonNull(str(c, "name", ctx), "value");
        String current = str(c, "value", ctx);
        StringBuilder opts = new StringBuilder();
        Object raw = c.props().get("options");
        if (raw instanceof List<?> list) {
            for (Object o : list) {
                if (o instanceof Map<?, ?> m) {
                    String v = String.valueOf(m.get("value"));
                    String l = m.get("label") == null ? v : String.valueOf(m.get("label"));
                    opts.append(el("option",
                            attrs("value", v, "selected", v.equals(current) ? "selected" : null),
                            esc(l)));
                }
            }
        }
        return el("label", attrs("class", "field"),
                el("span", null, esc(Html.nonNull(str(c, "label", ctx), name)))
                        + el("select", attrs("name", name), opts.toString()));
    }

    private String toggle(Component c, Context ctx) {
        String name = Html.nonNull(str(c, "name", ctx), "flag");
        return el("label", attrs("class", "toggle"),
                el("input", attrs("type", "checkbox", "name", name,
                        "checked", bool(c, "value") ? "checked" : null), "")
                        + el("span", null, esc(Html.nonNull(str(c, "label", ctx), name))));
    }

    private String button(Component c, Context ctx) {
        String action = str(c, "action", ctx);
        boolean disabled = bool(c, "disabled");
        return el("button", attrs("class", "btn tone-" + tone(c, "primary"),
                "disabled", disabled ? "disabled" : null,
                "data-vb-action", action,
                "hx-post", "/api/action",
                "hx-vals", Html.jsonAttr(Map.of("action", action == null ? "" : action)),
                "hx-target", "#surface",
                "hx-swap", "innerHTML"), esc(str(c, "label", ctx)));
    }

    // ------------------------------------------------------------------ legal@1

    private String statuteCard(Component c, Context ctx) {
        String locator = str(c, "locator", ctx);
        String heading = str(c, "heading", ctx);
        String text = str(c, "text", ctx);
        String url = str(c, "url", ctx);
        String act = str(c, "act", ctx);
        String badge = str(c, "badge", ctx);
        String highlight = str(c, "highlight", ctx);
        return el("article", attrs("class", "statute"),
                el("header", attrs("class", "statute-head"),
                        el("div", attrs("class", "statute-id"),
                                (locator == null ? "" : el("a", attrs("class", "statute-loc",
                                        "href", url, "target", "_blank", "rel", "noopener"), esc(locator)))
                                        + (badge == null ? "" : el("span", attrs("class", "statute-badge"), esc(badge))))
                                + el("h4", attrs("class", "statute-title"), esc(heading == null ? "" : heading)))
                        + legalBody(text, highlight)
                        + el("footer", attrs("class", "statute-foot"),
                        esc(act == null ? "" : act)
                                + (url == null ? "" : " · " + el("a", attrs("href", url, "target", "_blank",
                                "rel", "noopener"), esc("finlex.fi")))));
    }

    /**
     * The section text as blocks. Sub-section headings that survived the harvest are rendered as
     * headings instead of printing their {@code ####} marker; the string itself is untouched.
     */
    private static String legalBody(String text, String highlight) {
        return legalBlocks(text, highlight == null || highlight.isBlank() ? List.of() : List.of(highlight),
                "statute-text");
    }

    private static String legalBlocks(String text, List<String> marks, String paraClass) {
        StringBuilder sb = new StringBuilder();
        for (var b : fi.otsonip.agentic.core.legal.LegalText.blocks(text)) {
            if (b.subsection()) {
                String label = fi.otsonip.agentic.core.legal.LegalText.label(b.text());
                String rest = fi.otsonip.agentic.core.legal.LegalText.withoutLabel(b.text());
                sb.append(el("p", attrs("class", paraClass + " is-subsection"),
                        el("span", attrs("class", "statute-sub"), esc(label)) + " " + mark(rest, marks)));
            } else {
                sb.append(el("p", attrs("class", paraClass), mark(b.text(), marks)));
            }
        }
        return sb.toString();
    }

    private String citationCard(Component c, Context ctx) {
        String quote = str(c, "quote", ctx);
        String locator = str(c, "locator", ctx);
        String url = str(c, "url", ctx);
        return el("blockquote", attrs("class", "citation"),
                el("p", null, esc(quote == null ? "" : quote))
                        + el("footer", null,
                        el("a", attrs("href", url, "target", "_blank", "rel", "noopener"),
                                esc(locator == null ? "" : locator))));
    }

    private String markedText(Component c, Context ctx) {
        List<String> marks = new ArrayList<>();
        if (c.props().get("marks") instanceof List<?> l) {
            for (Object o : l) {
                if (o != null && !String.valueOf(o).isBlank()) {
                    marks.add(String.valueOf(o));
                }
            }
        }
        String caption = str(c, "caption", ctx);
        return el("div", attrs("class", "marked-text"),
                (caption == null ? "" : el("div", attrs("class", "marked-caption"), esc(caption)))
                        + legalBlocks(str(c, "text", ctx), marks, "marked-body"));
    }

    private String citationList(Component c, Context ctx) {
        StringBuilder sb = new StringBuilder();
        if (c.props().get("items") instanceof List<?> items) {
            for (Object o : items) {
                if (!(o instanceof Map<?, ?> m)) {
                    continue;
                }
                String locator = m.get("locator") == null ? "" : String.valueOf(m.get("locator"));
                String quote = m.get("quote") == null ? "" : String.valueOf(m.get("quote"));
                String url = m.get("url") == null ? null : String.valueOf(m.get("url"));
                sb.append(el("li", attrs("class", "cite-item"),
                        el("div", attrs("class", "cite-loc"),
                                url == null ? esc(locator)
                                        : el("a", attrs("href", url, "target", "_blank", "rel", "noopener"),
                                        esc(locator)))
                                + el("p", attrs("class", "cite-quote"), esc(quote))));
            }
        }
        return el("ol", attrs("class", "citation-list"), sb.toString());
    }

    private String tree(Component c, Context ctx) {
        String caption = str(c, "caption", ctx);
        StringBuilder groups = new StringBuilder();
        if (c.props().get("items") instanceof List<?> items) {
            for (Object o : items) {
                if (!(o instanceof Map<?, ?> m)) {
                    continue;
                }
                String label = m.get("label") == null ? "" : String.valueOf(m.get("label"));
                String note = m.get("note") == null ? "" : String.valueOf(m.get("note"));
                StringBuilder leaves = new StringBuilder();
                if (m.get("children") instanceof List<?> kids) {
                    for (Object k : kids) {
                        if (!(k instanceof Map<?, ?> km)) {
                            continue;
                        }
                        String kl = km.get("label") == null ? "" : String.valueOf(km.get("label"));
                        String kn = km.get("note") == null ? "" : String.valueOf(km.get("note"));
                        leaves.append(el("li", attrs("class", "tree-leaf"),
                                el("span", attrs("class", "tree-leaf-label"), esc(kl))
                                        + (kn.isBlank() ? "" : el("span", attrs("class", "tree-note"), esc(kn)))));
                    }
                }
                groups.append(el("section", attrs("class", "tree-group"),
                        el("h4", attrs("class", "tree-label"), esc(label))
                                + (note.isBlank() ? "" : el("span", attrs("class", "tree-note"), esc(note)))
                                + el("ul", attrs("class", "tree-leaves"), leaves.toString())));
            }
        }
        return el("div", attrs("class", "tree"),
                (caption == null ? "" : el("div", attrs("class", "tree-caption"), esc(caption)))
                        + groups);
    }

    private String timeline(Component c, Context ctx) {
        String caption = str(c, "caption", ctx);
        StringBuilder items = new StringBuilder();
        if (c.props().get("items") instanceof List<?> list) {
            for (Object o : list) {
                if (!(o instanceof Map<?, ?> m)) {
                    continue;
                }
                String when = m.get("when") == null ? "" : String.valueOf(m.get("when"));
                String label = m.get("label") == null ? "" : String.valueOf(m.get("label"));
                String detail = m.get("detail") == null ? "" : String.valueOf(m.get("detail"));
                String tone = m.get("tone") == null ? "neutral" : String.valueOf(m.get("tone"));
                items.append(el("li", attrs("class", "tl-item tone-" + tone),
                        el("span", attrs("class", "tl-when"), esc(when))
                                + el("div", attrs("class", "tl-body"),
                                el("strong", attrs("class", "tl-label"), esc(label))
                                        + (detail.isBlank() ? "" : el("p", attrs("class", "tl-detail"), esc(detail))))));
            }
        }
        return el("div", attrs("class", "timeline"),
                (caption == null ? "" : el("div", attrs("class", "tl-caption"), esc(caption)))
                        + el("ol", attrs("class", "tl-list"), items.toString()));
    }

    /** Escapes everything, then wraps the first occurrence of each mark in {@code <mark>}. */
    private static String mark(String text, String one) {
        return mark(text, one == null || one.isBlank() ? List.of() : List.of(one));
    }

    private static String mark(String text, List<String> marks) {
        String source = text == null ? "" : text;
        if (marks.isEmpty()) {
            return esc(source);
        }
        String lower = source.toLowerCase(Locale.ROOT);
        List<int[]> spans = new ArrayList<>();
        for (String m : marks) {
            String needle = m.toLowerCase(Locale.ROOT);
            int from = 0;
            int hits = 0;
            while (hits < 8) {
                int i = lower.indexOf(needle, from);
                if (i < 0) {
                    break;
                }
                spans.add(new int[]{i, i + needle.length()});
                from = i + needle.length();
                hits++;
            }
        }
        if (spans.isEmpty()) {
            return esc(source);
        }
        spans.sort((a, b) -> Integer.compare(a[0], b[0]));
        StringBuilder sb = new StringBuilder();
        int cursor = 0;
        for (int[] sp : spans) {
            if (sp[0] < cursor) {
                continue;
            }
            sb.append(esc(source.substring(cursor, sp[0])));
            sb.append(el("mark", null, esc(source.substring(sp[0], sp[1]))));
            cursor = sp[1];
        }
        sb.append(esc(source.substring(cursor)));
        return sb.toString();
    }

    // ------------------------------------------------------------------ data

    private String metricCard(Component c, Context ctx) {
        String accent = switch (tone(c, "neutral")) {
            case "success" -> "ok";
            case "warning" -> "warn";
            case "danger" -> "bad";
            case "accent" -> "accent";
            default -> "neutral";
        };
        Object delta = c.props().get("delta");
        String deltaHtml = "";
        if (delta instanceof Number n) {
            boolean rise = n.doubleValue() >= 0;
            // Sign says which way it moved; `goodWhen` says whether that is good news. Throughput
            // going up is good, a duration going up is not — colouring by sign alone lies.
            boolean good = "up".equals(str(c, "goodWhen", ctx)) == rise;
            deltaHtml = el("span", attrs("class", "delta " + (rise ? "up" : "down") + (good ? " good" : " bad")),
                    (rise ? "▲ " : "▼ ") + esc(fmt(Math.abs(n.doubleValue()))) + " %");
        }
        return el("div", attrs("class", "metric " + accent),
                el("div", attrs("class", "metric-label"), esc(str(c, "label", ctx)))
                        + el("div", attrs("class", "metric-value"),
                        esc(str(c, "value", ctx))
                                + (str(c, "unit", ctx) == null ? "" : el("span", attrs("class", "metric-unit"),
                                esc(str(c, "unit", ctx)))))
                        + deltaHtml
                        + (str(c, "hint", ctx) == null ? "" : el("div", attrs("class", "metric-hint"),
                        esc(str(c, "hint", ctx))))
                        + ((c.props().get("spark") instanceof List<?> sp && sp.size() > 1)
                        ? el("span", attrs("class", "metric-spark mood-" + accent),
                        Svg.sparkline(doubles(c.props().get("spark")), 22))
                        : ""));
    }

    private String table(Component c, Context ctx) {
        StringBuilder head = new StringBuilder();
        Object rawCols = c.props().get("columns");
        if (rawCols instanceof List<?> cols) {
            for (Object col : cols) {
                String label;
                if (col instanceof Map<?, ?> m) {
                    Object v = m.get("label") != null ? m.get("label") : m.get("key");
                    label = v == null ? "" : String.valueOf(v);
                } else {
                    label = String.valueOf(col);
                }
                head.append(el("th", null, esc(label)));
            }
        }
        StringBuilder body = new StringBuilder();
        Object rawRows = c.props().get("rows");
        if (rawRows instanceof List<?> rows) {
            for (Object row : rows) {
                StringBuilder tr = new StringBuilder();
                if (row instanceof List<?> cells) {
                    for (Object cell : cells) {
                        tr.append(el("td", null, esc(cell)));
                    }
                } else if (row instanceof Map<?, ?> m) {
                    if (rawCols instanceof List<?> cols) {
                        for (Object col : cols) {
                            Object key = col instanceof Map<?, ?> cm ? cm.get("key") : col;
                            tr.append(el("td", null, esc(m.get(String.valueOf(key)))));
                        }
                    }
                }
                body.append(el("tr", null, tr.toString()));
            }
        }
        return el("table", attrs("class", "table" + (bool(c, "dense") ? " dense" : "")),
                el("thead", null, el("tr", null, head.toString()))
                        + el("tbody", null, body.toString()));
    }

    @SuppressWarnings("unchecked")
    private String chart(Component c, Context ctx, boolean bars) {
        Object raw = resolve(c.props().get("series"), ctx);
        if (!(raw instanceof List<?> series) || series.isEmpty()) {
            return el("div", attrs("class", "empty"), "No data.");
        }
        List<Double> values = new ArrayList<>();
        if (series.get(0) instanceof Map<?, ?> first && first.get("data") instanceof List<?> data) {
            for (Object o : data) {
                if (o instanceof Number n) {
                    values.add(n.doubleValue());
                }
            }
        }
        if (values.isEmpty()) {
            return el("div", attrs("class", "empty"), "No data.");
        }
        int h = (int) dbl(c, "height", 160);
        String svg = bars ? Svg.bars(values, h) : Svg.line(values, h);
        return el("div", attrs("class", "chart"), svg);
    }

    private String histogram(Component c, Context ctx) {
        List<Double> counts = doubles(resolve(c.props().get("counts"), ctx));
        List<Double> bins = doubles(resolve(c.props().get("bins"), ctx));
        int h = (int) Math.max(80, Math.min(600, dbl(c, "height", 180)));
        String unit = Html.nonNull(str(c, "unit", ctx), "");
        return el("div", attrs("class", "chart"),
                Svg.histogram(bins, counts,
                        dbl(c, "p10", Double.NaN), dbl(c, "p50", Double.NaN), dbl(c, "p90", Double.NaN),
                        unit, h));
    }

    private String keyValue(Component c, Context ctx) {
        StringBuilder sb = new StringBuilder();
        if (c.props().get("items") instanceof List<?> items) {
            for (Object o : items) {
                if (o instanceof Map<?, ?> m) {
                    sb.append(el("div", attrs("class", "kv-row"),
                            el("dt", null, esc(m.get("label")))
                                    + el("dd", null, esc(m.get("value")))));
                }
            }
        }
        return el("dl", attrs("class", "kv"), sb.toString());
    }

    private String stat(Component c, Context ctx) {
        return el("div", attrs("class", "stat"),
                el("span", attrs("class", "stat-label"), esc(str(c, "label", ctx)))
                        + el("strong", attrs("class", "stat-value"), esc(str(c, "value", ctx)))
                        + (str(c, "hint", ctx) == null ? "" : el("span", attrs("class", "stat-hint"),
                        esc(str(c, "hint", ctx)))));
    }


    /** Ranked list with a meter per row: the shape of a bottleneck is a bar, not a sentence. */
    private String rankList(Component c, Context ctx) {
        String title = str(c, "title", ctx);
        String valueLabel = str(c, "valueLabel", ctx);
        StringBuilder rows = new StringBuilder();
        if (c.props().get("items") instanceof List<?> items) {
            int i = 0;
            for (Object o : items) {
                if (!(o instanceof Map<?, ?> m)) {
                    continue;
                }
                i++;
                String label = m.get("label") == null ? "" : String.valueOf(m.get("label"));
                String hint = m.get("hint") == null ? null : String.valueOf(m.get("hint"));
                String value = m.get("value") == null ? null : String.valueOf(m.get("value"));
                double meter = m.get("meter") instanceof Number n ? n.doubleValue() : 0;
                String tone = m.get("tone") == null ? "neutral" : String.valueOf(m.get("tone"));
                rows.append(el("li", attrs("class", "rk tone-" + tone,
                                "role", "option", "tabindex", "-1", "data-label", esc(label),
                                "aria-label", esc(label)),
                        el("span", attrs("class", "rk-i"), String.format(Locale.ROOT, "%02d", i))
                                + el("div", attrs("class", "rk-n"),
                                esc(label) + (hint == null ? "" : el("small", null, esc(hint))))
                                + (value == null ? "" : el("span", attrs("class", "rk-v"), esc(value)))
                                + (meter > 0
                                ? el("span", attrs("class", "rk-meter"),
                                el("i", attrs("style", "width:" + fmt(Math.max(0, Math.min(100, meter))) + "%"), ""))
                                : "")));
            }
        }
        return el("section", attrs("class", "rank"),
                (title == null ? "" : el("div", attrs("class", "rank-h"),
                        el("span", attrs("class", "rank-title"), esc(title))
                                + (valueLabel == null ? "" : el("span", attrs("class", "rank-vl"), esc(valueLabel)))))
                        + el("ol", attrs("class", "rank-list", "role", "listbox", "tabindex", "0",
                        "aria-label", title == null ? "Lista" : esc(title)), rows.toString()));
    }

    private String traceStep(Component c, Context ctx) {
        boolean selected = Boolean.TRUE.equals(c.props().get("selected"));
        Object layers = c.props().get("layers");
        String viewId = str(c, "viewId", null);
        String hx = viewId == null ? "" : " hx-post=\"/api/trace/slice?viewId=" + esc(viewId)
                + "&step=" + esc(str(c, "stepId", ctx))
                + "&lens=" + esc(str(c, "lens", ctx) == null ? "data" : str(c, "lens", ctx))
                + "\" hx-target=\"#surface\" hx-swap=\"innerHTML\"";
        return el("button", attrs("class", "tr-step" + (selected ? " is-selected" : ""),
                "type", "button", "data-step", esc(str(c, "stepId", ctx)),
                "aria-pressed", String.valueOf(selected)) + hx,
                el("span", attrs("class", "tr-step-id"), esc(str(c, "stepId", ctx)))
                        + el("span", attrs("class", "tr-step-t"), esc(str(c, "title", ctx)))
                        + (layers instanceof Number n
                        ? el("span", attrs("class", "tr-step-n"), String.valueOf(n.intValue())) : ""));
    }

    private String traceLayers(Component c, Context ctx) {
        StringBuilder rows = new StringBuilder();
        if (c.props().get("rows") instanceof List<?> list) {
            for (Object o : list) {
                if (!(o instanceof Map<?, ?> m)) {
                    continue;
                }
                String layer = m.get("layer") == null ? "" : String.valueOf(m.get("layer"));
                String title = m.get("title") == null ? "" : String.valueOf(m.get("title"));
                String source = m.get("source") == null ? "" : String.valueOf(m.get("source"));
                String status = m.get("status") == null ? "" : String.valueOf(m.get("status"));
                rows.append(el("li", attrs("class", "tr-row tone-" + toneOf(status)),
                        el("span", attrs("class", "tr-layer"), esc(layer))
                                + el("span", attrs("class", "tr-title"), esc(title))
                                + el("code", attrs("class", "tr-src"), esc(source))
                                + (status.isEmpty() ? ""
                                : el("span", attrs("class", "tr-status"), esc(status)))));
            }
        }
        return el("ul", attrs("class", "tr-layers"), rows.toString());
    }

    private String traceSource(Component c, Context ctx) {
        return el("div", attrs("class", "tr-source"),
                el("span", attrs("class", "tr-title"), esc(str(c, "label", ctx)))
                        + el("code", attrs("class", "tr-src"), esc(str(c, "source", ctx))));
    }

    private String traceLens(Component c, Context ctx) {
        boolean selected = Boolean.TRUE.equals(c.props().get("selected"));
        String viewId = str(c, "viewId", null);
        String hx = viewId == null ? "" : " hx-post=\"/api/trace/slice?viewId=" + esc(viewId)
                + "&step=" + esc(str(c, "step", ctx) == null ? "" : str(c, "step", ctx))
                + "&lens=" + esc(str(c, "name", ctx))
                + "\" hx-target=\"#surface\" hx-swap=\"innerHTML\"";
        return el("button", attrs("class", "tr-lens" + (selected ? " is-selected" : ""),
                "type", "button", "data-lens", esc(str(c, "name", ctx)),
                "aria-pressed", String.valueOf(selected)) + hx, esc(str(c, "title", ctx)));
    }

    private String traceGap(Component c, Context ctx) {
        return el("li", attrs("class", "tr-gap"),
                esc(str(c, "reason", ctx))
                        + el("code", attrs("class", "tr-src"), esc(str(c, "source", ctx))));
    }

    /** A status is a colour only because it is also a word; the word always travels with it. */
    private static String toneOf(String status) {
        return switch (status) {
            case "passed", "verified" -> "success";
            case "violated" -> "danger";
            case "unreached" -> "warning";
            default -> "neutral";
        };
    }

    private String sparkline(Component c, Context ctx) {
        int height = (int) Math.max(12, Math.min(80, dbl(c, "height", 28)));
        return el("span", attrs("class", "spark mood-" + tone(c, "muted")),
                Svg.sparkline(doubles(resolve(c.props().get("values"), ctx)), height));
    }

    // ------------------------------------------------------------------ graph

    private String graphCanvas(Component c, Context ctx) {
        ProcessGraph graph = resolveGraph(c, ctx);
        if (graph == null) {
            return el("div", attrs("class", "empty"), "No graph.");
        }
        if (ctx.is3d()) {
            return scene(c, graph, ctx, 1.0);
        }
        Map<String, Double> crit = numberMap(ctx, "criticality");
        List<String> highlight = new ArrayList<>();
        if (c.props().get("highlight") instanceof List<?> hl) {
            hl.forEach(o -> highlight.add(String.valueOf(o)));
        }
        GraphLayout.Layout layout = GraphLayout.of(graph, crit);
        return el("div", attrs("class", "graph-canvas"), Svg.graph(layout, highlight));
    }

    /** Explicit 3D-only component: always a scene, regardless of the session view mode. */
    private String scene3d(Component c, Context ctx) {
        String sceneId = str(c, "sceneId", null);
        if (sceneId != null && !sceneId.isBlank()) {
            return sceneMount(c, ctx, sceneId);
        }
        ProcessGraph graph = resolveGraph(c, ctx);
        if (graph == null) {
            return el("div", attrs("class", "empty"), "No graph.");
        }
        return scene(c, graph, ctx, 1.15);
    }

    /**
     * An authored scene is fetched, not derived: the server emits a mount point and the client asks
     * {@code /api/scene/{id}} for exactly the model that was stored. Projecting it here would create
     * a second path for the same data, which is what ADR-0005 avoided.
     */
    private String sceneMount(Component c, Context ctx, String sceneId) {
        String height = c.props().get("height") instanceof Number n ? String.valueOf(n.intValue()) : "420";
        String mode = str(c, "mode", ctx) == null ? "2d" : str(c, "mode", ctx);
        String density = str(c, "density", ctx) == null ? "comfortable" : str(c, "density", ctx);
        String rows = str(c, "maxRows", ctx) == null ? "8" : str(c, "maxRows", ctx);
        String yaw = str(c, "yaw", ctx) == null ? "35" : str(c, "yaw", ctx);
        String pitch = str(c, "pitch", ctx) == null ? "28" : str(c, "pitch", ctx);
        String zoom = str(c, "zoom", ctx) == null ? "1" : str(c, "zoom", ctx);

        if ("3d".equals(mode)) {
            // Two eyes, one model: the parallax is a camera offset in the client, not a second
            // scene and not a new version. Density and row budget are data, per O6.
            String left = el("div", attrs("class", "scene3d-eye", "data-eye", "left",
                    "data-scene", esc(sceneId), "data-yaw", yaw, "data-pitch", pitch,
                    "data-zoom", zoom, "data-density", density, "data-max-rows", rows), "");
            String right = el("div", attrs("class", "scene3d-eye", "data-eye", "right",
                    "data-scene", esc(sceneId), "data-yaw", yaw, "data-pitch", pitch,
                    "data-zoom", zoom, "data-density", density, "data-max-rows", rows), "");
            return el("div", attrs("class", "scene3d scene3d-sbs", "data-mode", "3d",
                    "style", "min-height:" + height + "px"), left + right);
        }
        return el("div", attrs("class", "scene3d scene3d-mount", "data-mode", "2d",
                "data-scene", esc(sceneId), "data-yaw", yaw, "data-pitch", pitch,
                "data-zoom", zoom, "data-density", density, "data-max-rows", rows,
                "style", "min-height:" + height + "px"), "");
    }

    /**
     * Same model, different projection: the graph is not re-authored for 3D, it is re-projected.
     * Height carries criticality, the floor grid carries depth.
     */
    private String scene(Component c, ProcessGraph graph, Context ctx, double heightFactor) {
        Map<String, Double> crit = numberMap(ctx, "criticality");
        Map<String, Double> medians = numberMap(ctx, "p50");
        Scene.Model model = SceneFromGraph.of(graph, crit, medians);
        double yaw = dbl(c, "yaw", model.camera().yaw());
        double pitch = dbl(c, "pitch", model.camera().pitch());
        double zoom = dbl(c, "zoom", model.camera().zoom());
        if (yaw != model.camera().yaw() || pitch != model.camera().pitch()) {
            model = new Scene.Model(model.id(), model.title(), model.nodes(),
                    new Scene.Camera(yaw, pitch, zoom), model.up(), model.unit());
        }
        int height = (int) (dbl(c, "height", 430) * heightFactor);
        int width = (int) dbl(c, "width", 1180);
        return el("div", attrs("class", "scene-canvas"), sceneRenderer.render(model, width, height));
    }

    private ProcessGraph resolveGraph(Component c, Context ctx) {
        String graphId = str(c, "graphId", ctx);
        ProcessGraph graph = graphId == null ? null : ctx.graphs().get(graphId);
        if (graph == null && ctx.graphs().size() == 1) {
            graph = ctx.graphs().values().iterator().next();
        }
        return graph;
    }

    private static Map<String, Double> numberMap(Context ctx, String key) {
        Map<String, Double> out = new java.util.LinkedHashMap<>();
        if (ctx.bindings().all().get(key) instanceof Map<?, ?> m) {
            m.forEach((k, v) -> {
                if (v instanceof Number n) {
                    out.put(String.valueOf(k), n.doubleValue());
                }
            });
        }
        return out;
    }

    private String nodeInspector(Component c, Context ctx) {
        String nodeId = str(c, "nodeId", ctx);
        StringBuilder sb = new StringBuilder();
        if (c.props().get("fields") instanceof List<?> fields) {
            for (Object o : fields) {
                if (o instanceof Map<?, ?> m) {
                    sb.append(el("div", attrs("class", "kv-row"),
                            el("dt", null, esc(m.get("label")))
                                    + el("dd", null, esc(m.get("value")))));
                }
            }
        }
        return el("div", attrs("class", "inspector"),
                el("div", attrs("class", "inspector-head"),
                        esc(Html.nonNull(str(c, "title", ctx), nodeId)))
                        + el("dl", attrs("class", "kv"), sb.toString()));
    }

    private String criticalPath(Component c, Context ctx) {
        StringBuilder sb = new StringBuilder();
        if (c.props().get("path") instanceof List<?> path) {
            for (Object o : path) {
                sb.append(el("span", attrs("class", "chip"), esc(o)));
            }
        }
        String duration = str(c, "duration", ctx);
        return el("div", attrs("class", "critical-path"),
                el("span", attrs("class", "cp-label"), "Kriittinen polku")
                        + sb
                        + (duration == null ? "" : el("span", attrs("class", "cp-total"), esc(duration))));
    }

    private String scenarioCompare(Component c, Context ctx) {
        // The component default; a row may override it (throughput vs duration in one table).
        String defaultGoodWhen = str(c, "goodWhen", ctx);
        StringBuilder rows = new StringBuilder();
        if (c.props().get("rows") instanceof List<?> list) {
            for (Object o : list) {
                if (o instanceof Map<?, ?> m) {
                    Object rowGoodWhen = m.get("goodWhen");
                    String goodWhen = rowGoodWhen == null ? defaultGoodWhen : String.valueOf(rowGoodWhen);
                    rows.append(el("tr", null,
                            el("td", null, esc(m.get("label")))
                                    + el("td", attrs("class", "num"), esc(m.get("baseline")))
                                    + el("td", attrs("class", "num"), esc(m.get("target")))
                                    + el("td", attrs("class", "num " + verdictClass(m.get("delta"), goodWhen)), esc(m.get("delta")))));
                }
            }
        }
        return el("table", attrs("class", "table compare"),
                el("thead", null, el("tr", null,
                        el("th", null, "")
                                + el("th", null, esc(Html.nonNull(str(c, "baselineLabel", ctx), "Baseline")))
                                + el("th", null, esc(Html.nonNull(str(c, "targetLabel", ctx), "Target")))
                                + el("th", null, "Δ")))
                        + el("tbody", null, rows.toString()));
    }

    /**
     * Sign says which way it moved; {@code goodWhen} says whether that is good news. A rising
     * throughput is green, a rising duration is red — colouring by sign alone lies, and a comparison
     * table that disagrees with the KPI rail next to it is worse than no colour at all.
     */
    private static String verdictClass(Object delta, String goodWhen) {
        if (delta == null) {
            return "";
        }
        boolean rise;
        if (delta instanceof Number n) {
            rise = n.doubleValue() >= 0;
        } else {
            String s = String.valueOf(delta).replace("%", "").replace("+", "").replace(",", ".").trim();
            try {
                rise = Double.parseDouble(s) >= 0;
            } catch (NumberFormatException e) {
                return "";
            }
        }
        return "up".equals(goodWhen) == rise ? "good" : "bad";
    }

    // ------------------------------------------------------------------ agent

    private String toolCall(Component c, Context ctx) {
        String status = Html.nonNull(str(c, "status", ctx), "pending");
        return el("div", attrs("class", "tool-call " + status),
                el("span", attrs("class", "tool-dot"), "")
                        + el("code", null, esc(str(c, "name", ctx)))
                        + el("span", attrs("class", "tool-status"), esc(status)));
    }

    private String approvalGate(Component c, Context ctx) {
        String token = Html.nonNull(str(c, "token", ctx), "");
        return el("div", attrs("class", "approval"),
                el("h4", null, esc(str(c, "title", ctx)))
                        + el("p", null, esc(str(c, "message", ctx)))
                        + el("div", attrs("class", "approval-actions"),
                        el("button", attrs("class", "btn tone-primary",
                                "hx-post", "/api/approve",
                                "hx-vals", Html.jsonAttr(Map.of("token", token)),
                                "hx-target", "#surface",
                                "hx-swap", "innerHTML"), esc(Html.nonNull(str(c, "approveLabel", ctx), t(ctx, "ui.approval.approve"))))
                                + el("button", attrs("class", "btn tone-neutral",
                                "hx-post", "/api/approve",
                                "hx-vals", Html.jsonAttr(Map.of("token", token, "decision", "reject")),
                                "hx-target", "#surface",
                                "hx-swap", "innerHTML"), esc(Html.nonNull(str(c, "rejectLabel", ctx), t(ctx, "ui.approval.reject"))))));
    }

    private String progress(Component c, Context ctx) {
        double max = Math.max(1.0, dbl(c, "max", 100));
        double value = Math.max(0.0, Math.min(max, dbl(c, "value", 0)));
        return el("div", attrs("class", "progress"),
                el("span", null, esc(str(c, "label", ctx)))
                        + el("div", attrs("class", "bar"),
                        el("i", attrs("style", "width:" + fmt(100.0 * value / max) + "%"), "")));
    }

    // ------------------------------------------------------------------ chat@1

    /**
     * One chat message, rendered by the same library as any generated view.
     *
     * <p>User text is escaped; assistant text goes through the markdown renderer, which only emits
     * a closed set of inline tags. Neither path can carry script.
     */
    private String message(Component c, Context ctx) {
        String role = str(c, "role", ctx);
        boolean user = "user".equals(role);
        String body = user
                ? el("p", null, esc(str(c, "text", ctx)))
                : el("div", attrs("class", "md"), Md.toHtml(str(c, "text", ctx)));
        return el("article", attrs("class", "bubble " + (user ? "from-user" : "from-agent")),
                el("header", attrs("class", "bubble-head"), esc(t(ctx, user ? "ui.chat.you" : "ui.chat.agent"))) + body);
    }

    private String composer(Component c, Context ctx) {
        String placeholder = Html.nonNull(str(c, "placeholder", ctx), t(ctx, "ui.composer.placeholder"));
        return el("form", attrs("class", "composer", "id", "composer"),
                el("textarea", attrs("name", "message", "rows", "2", "placeholder", placeholder), "")
                        + el("button", attrs("class", "send", "type", "submit"), esc(t(ctx, "ui.composer.send"))));
    }

    private String toolTrace(Component c, Context ctx) {
        boolean ok = bool(c, "ok");
        String args = str(c, "args", ctx);
        String label = Html.nonNull(str(c, "name", ctx), "tool") + (args == null || args.isBlank() ? "" : " " + args);
        return el("div", attrs("class", "trace " + (ok ? "ok" : "err")),
                el("code", null, esc(label))
                        + el("span", attrs("class", "trace-ms"), esc(fmt(dbl(c, "ms", 0)) + " ms")));
    }


    // ------------------------------------------------------------------ helpers

    private String str(Component c, String key, Context ctx) {
        Object raw = c.props().get(key);
        Object resolved = ctx == null || ctx.bindings() == null ? raw : ctx.bindings().resolve(raw);
        if (resolved == null) {
            return null;
        }
        String s = resolved instanceof Number n ? fmt(n.doubleValue()) : String.valueOf(resolved);
        return s.isBlank() ? null : s;
    }

    private static String tone(Component c, String fallback) {
        Object o = c.props().get("tone");
        return o == null || String.valueOf(o).isBlank() ? fallback : String.valueOf(o);
    }

    private static double dbl(Component c, String key, double fallback) {
        Object o = c.props().get(key);
        return o instanceof Number n ? n.doubleValue() : fallback;
    }

    private static int num(Component c, String key, int fallback) {
        return (int) dbl(c, key, fallback);
    }

    private static boolean bool(Component c, String key) {
        Object o = c.props().get(key);
        return o instanceof Boolean b && b;
    }

    private static String gap(Component c) {
        Object o = c.props().get("gap");
        return "gap-" + (o == null ? "md" : o);
    }

    private static String align(Component c) {
        Object o = c.props().get("align");
        return "align-" + (o == null ? "stretch" : o);
    }

    /**
     * A prop may be a literal or a {@code $binding}. Charts, sparklines and histograms read lists
     * straight out of props, so without this a bound series silently rendered as an empty box.
     */
    private static Object resolve(Object raw, Context ctx) {
        return ctx == null || ctx.bindings() == null ? raw : ctx.bindings().resolve(raw);
    }

    private static List<Double> doubles(Object raw) {
        List<Double> out = new ArrayList<>();
        if (raw instanceof List<?> l) {
            for (Object o : l) {
                if (o instanceof Number n) {
                    out.add(n.doubleValue());
                }
            }
        }
        return out;
    }

    public static String fmt(double d) {
        if (d == Math.rint(d) && Math.abs(d) < 1e15) {
            return String.valueOf((long) d);
        }
        return String.format(Locale.ROOT, "%.1f", d);
    }
}
