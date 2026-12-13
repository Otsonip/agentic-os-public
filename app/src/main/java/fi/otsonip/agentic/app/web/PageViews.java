package fi.otsonip.agentic.app.web;

import fi.otsonip.agentic.app.docs.DocsService;
import fi.otsonip.agentic.app.render.Md;
import fi.otsonip.agentic.core.coord.Claim;
import fi.otsonip.agentic.core.coord.MessageBus;

import java.util.List;
import java.util.Map;

import static fi.otsonip.agentic.app.render.Html.attrs;
import static fi.otsonip.agentic.app.render.Html.el;
import static fi.otsonip.agentic.app.render.Html.esc;

/** Full-page views (docs, coordination). Same CSS, same escaping rules, no client framework. */
public final class PageViews {

    private PageViews() {
    }

    public static String page(String title, String body) {
        return "<!doctype html><html lang=\"en\"><head><meta charset=\"utf-8\"/>"
                + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"/>"
                + "<title>" + esc(title) + "</title><link rel=\"stylesheet\" href=\"/app.css\"/></head>"
                + "<body><div class=\"page\">" + body + "</div></body></html>";
    }

    // ------------------------------------------------------------------ docs

    public static String docs(List<DocsService.Doc> docs, DocsService.Doc current) {
        StringBuilder nav = new StringBuilder();
        String section = null;
        for (DocsService.Doc d : docs) {
            if (d.section() != null && !d.section().equals(section)) {
                section = d.section();
                nav.append(el("div", attrs("class", "nav-head"), esc(section)));
            }
            nav.append(el("a", attrs("class", "doc-link" + (d.slug().equals(current.slug()) ? " on" : ""),
                    "href", "/docs/" + d.slug()), esc(d.title())));
        }
        String article = el("article", attrs("class", "md doc-body"), Md.toHtml(current.body()));
        return page("agentic·os — documentation",
                el("div", attrs("class", "page-shell"),
                        el("nav", attrs("class", "page-nav"),
                                el("a", attrs("class", "brand", "href", "/"), "agentic<span>·</span>os")
                                        + el("div", attrs("class", "sub"), "documentation straight from disk")
                                        + nav)
                                + el("main", attrs("class", "page-main"),
                                el("div", attrs("class", "page-head"),
                                        el("h1", null, esc(current.title()))
                                                + el("span", attrs("class", "badge ghost"),
                                                esc(current.body().length() + " characters")))
                                        + article)));
    }

    // ------------------------------------------------------------------ sharing (F3/H4)

    /** The read-only view a colleague opens: same surface, a banner, no controls of its own. */
    public static String sharedView(String surface, String owner) {
        return page("agentic·os — shared view",
                "<div class=\"page\">"
                        + el("div", attrs("class", "share-banner"),
                        "Read-only — shared by " + esc(owner) + ". You can look, not change.")
                        + surface + "</div>");
    }

    public static String shareMissing() {
        return page("agentic·os — shared view",
                "<div class=\"page\"><h1>The link is not valid</h1>"
                        + "<p class=\"muted\">Sharing was revoked, or the link never existed.</p></div>");
    }

    /** The reason a shared view refuses a write; the sentence belongs with the other copy. */
    public static String shareRefusal(String action) {
        return "a shared view is read-only: " + action + " is not allowed";
    }

    // ------------------------------------------------------------------ agents

    /**
     * MC0: the board. Every agent the registry knows, with what it is doing and how long ago it was
     * heard from — presence is derived on read, so a stale row here is stale on the page too.
     */
    public static String agents(List<fi.otsonip.agentic.core.agent.AgentRegistry.Agent> rows,
                                Map<String, fi.otsonip.agentic.core.agent.AgentRegistry.Presence> presence,
                                Map<String, Long> ages,
                                List<fi.otsonip.agentic.app.ops.AlertService.Alert> alerts) {
        long live = presence.values().stream().filter(p -> p == fi.otsonip.agentic.core.agent.AgentRegistry.Presence.LIVE).count();
        long stale = presence.values().stream().filter(p -> p == fi.otsonip.agentic.core.agent.AgentRegistry.Presence.STALE).count();
        long gone = presence.values().stream().filter(p -> p == fi.otsonip.agentic.core.agent.AgentRegistry.Presence.GONE).count();

        StringBuilder body = new StringBuilder();
        body.append(el("div", attrs("class", "page-head"),
                el("h1", null, "Agents")
                        + el("span", attrs("class", "badge ghost"), rows.size() + " in the registry")
                        + el("span", attrs("class", "badge ghost"), live + " live")
                        + el("span", attrs("class", "badge ghost"), stale + " quiet")
                        + el("span", attrs("class", "badge ghost"), gone + " gone")));

        if (!alerts.isEmpty()) {
            StringBuilder band = new StringBuilder();
            for (var alert : alerts) {
                band.append(el("div", attrs("class", "alert " + alert.severity().name().toLowerCase()),
                        el("span", attrs("class", "alert-kind"), esc(alert.severity().name().toLowerCase()))
                                + el("span", attrs("class", "alert-subject"), esc(alert.subject()))
                                + el("span", attrs("class", "alert-msg"), esc(alertText(alert)))));
            }
            body.append(el("section", attrs("class", "alert-band"), band.toString()));
        } else {
            body.append(el("div", attrs("class", "quiet"), "No alerts."));
        }

        if (rows.isEmpty()) {
            body.append(el("div", attrs("class", "empty"),
                    "No agents yet. Run a workflow or ask for a delegation, and they will appear here."));
        } else {
            body.append(el("div", attrs("class", "kv-row wide agent-head"),
                    el("dt", null, "agent") + el("dd", null, "area") + el("dd", null, "owner")
                            + el("dd", null, "state") + el("dd", null, "presence")
                            + el("dd", null, "last seen")
                            + el("dd", null, "actions")));
            for (var a : rows) {
                var p = presence.getOrDefault(a.id(), fi.otsonip.agentic.core.agent.AgentRegistry.Presence.GONE);
                Long age = ages.getOrDefault(a.id(), -1L);
                body.append(el("div", attrs("class", "kv-row wide agent-row", "data-agent-id", a.id()),
                        el("dt", null, esc(a.id()))
                                + el("dd", null, esc(a.area()))
                                + el("dd", attrs("class", "muted"), esc(a.owner()))
                                + el("dd", attrs("class", "status " + a.status().name().toLowerCase()),
                                esc(statusWord(a.status())))
                                + el("dd", attrs("class", "presence " + p.name().toLowerCase(),
                                "data-presence", a.id()), esc(presenceWord(p)))
                                + el("dd", attrs("class", "muted"),
                                age < 0 ? "—" : el("span", null, esc((age / 1000) + " s ago"))
                                        + (a.task().isBlank() ? "" : el("span", attrs("class", "agent-task"),
                                        " · " + esc(a.task()))))
                                + el("dd", attrs("class", "actions"),
                                el("button", attrs("class", "chip", "type", "button",
                                        "data-agent-action", "move", "data-agent", a.id()), "move")
                                        + el("button", attrs("class", "chip", "type", "button",
                                        "data-agent-action", "retire", "data-agent", a.id()), "retire"))));
            }
        }

        return page("agentic·os — agents",
                el("div", attrs("class", "page-shell"),
                        el("nav", attrs("class", "page-nav"),
                                el("a", attrs("class", "brand", "href", "/"), "agentic<span>·</span>os")
                                        + el("div", attrs("class", "sub"), "who does what")
                                        + el("a", attrs("class", "doc-link", "href", "/artifacts"), "artifacts")
                                        + el("a", attrs("class", "doc-link", "href", "/coord"), "coordination"))
                                + el("main", attrs("class", "page-main"), body.toString()))
                        + "<script src=\"/agents.js\"></script>");
    }

    /** MC2: one place that turns an alert's kind and numbers into a sentence. */
    private static String alertText(fi.otsonip.agentic.app.ops.AlertService.Alert a) {
        return switch (a.kind()) {
            case "agent-gone" -> "has not answered for " + a.value() + " s — work in its area may be left unfinished";
            case "agent-quiet" -> "viimeinen pulssi " + a.value() + " s ago";
            case "agent-budget" -> "budget exceeded: " + a.value() + " / " + a.limit() + " ms";
            case "run-blocked" -> a.value() + " steps blocked — the run cannot proceed without a person";
            case "run-stuck" -> "nothing to decide and nothing moving: " + a.value() + " ready, the rest stopped";
            default -> a.kind();
        };
    }

    /** The board speaks the language of the product; the data keeps the enum names. */
    private static String presenceWord(fi.otsonip.agentic.core.agent.AgentRegistry.Presence p) {
        return switch (p) {
            case LIVE -> "live";
            case STALE -> "quiet";
            case GONE -> "gone";
        };
    }

    private static String statusWord(fi.otsonip.agentic.core.agent.AgentRegistry.Status s) {
        return switch (s) {
            case IDLE -> "idle";
            case WORKING -> "working";
            case WAITING -> "waiting";
            case BLOCKED -> "blocked";
            case DONE -> "done";
        };
    }

    // ------------------------------------------------------------------ artifacts

    /**
     * DT0: the artifacts an agent produced, as a page. Everything here comes from disk on every
     * request — the page has no cache and no model call, so what it shows is what the last run left.
     */
    public static String artifacts(List<String> workflows, String selected,
                                   List<fi.otsonip.agentic.core.artifact.ArtifactStore.Artifact> items,
                                   Map<String, String> bodies) {
        StringBuilder nav = new StringBuilder();
        for (String wf : workflows) {
            nav.append(el("a", attrs("class", "doc-link" + (wf.equals(selected) ? " on" : ""),
                    "href", "/artifacts?workflow=" + java.net.URLEncoder.encode(wf, java.nio.charset.StandardCharsets.UTF_8)),
                    esc(wf)));
        }
        if (workflows.isEmpty()) {
            nav.append(el("div", attrs("class", "nav-head"), "no artifacts yet"));
        }

        StringBuilder list = new StringBuilder();
        if (items.isEmpty()) {
            list.append(el("div", attrs("class", "empty"),
                    "No artifacts. Run a workflow and the answers from its steps will appear here."));
        }
        for (var a : items) {
            String body = bodies.getOrDefault(a.name(), "");
            list.append(el("section", attrs("class", "artifact"),
                    el("div", attrs("class", "artifact-head"),
                            el("h2", null, esc(a.name()))
                                    + el("span", attrs("class", "badge ghost"), "v" + a.version())
                                    + el("span", attrs("class", "muted"),
                                    esc(a.bytes() + " B · " + a.stepId() + " · " + a.createdAt()))
                                    + (a.deleted() ? el("span", attrs("class", "badge ghost"), "removed")
                                    : el("button", attrs("class", "chip", "type", "button",
                                    "data-artifact-action", "delete", "data-workflow", a.workflowId(),
                                    "data-name", a.name()), "Delete")))
                            + (a.deleted()
                            ? el("div", attrs("class", "empty"), "Removed. The entry stays, the bytes do not.")
                            // An artifact is markdown written by a model. Md escapes before it
                            // marks up, so this renders structure without ever trusting the text.
                            : el("div", attrs("class", "md artifact-body"), Md.toHtml(body)))
                            + (a.deleted() ? ""
                            : el("div", attrs("class", "artifact-foot"),
                            el("a", attrs("href", "/artifacts?workflow=" + a.workflowId() + "&amp;name="
                                    + java.net.URLEncoder.encode(a.name(), java.nio.charset.StandardCharsets.UTF_8)),
                                    "all versions (" + "v1–" + a.version() + ")")))));
        }

        String runButton = selected == null ? "" : el("button", attrs("class", "chip", "type", "button",
                "data-artifact-action", "run", "data-workflow", selected), "Run now");

        return page("agentic·os — artifacts",
                el("div", attrs("class", "page-shell"),
                        el("nav", attrs("class", "page-nav"),
                                el("a", attrs("class", "brand", "href", "/"), "agentic<span>·</span>os")
                                        + el("div", attrs("class", "sub"), "what the runs produced")
                                        + nav)
                                + el("main", attrs("class", "page-main"),
                                el("div", attrs("class", "page-head"),
                                        el("h1", null, esc(selected == null ? "Artifacts" : selected))
                                                + el("span", attrs("class", "badge ghost"), items.size() + " items")
                                                + runButton)
                                        + el("div", attrs("id", "artifact-list"), list.toString())))
                + "<script src=\"/artifacts.js\"></script>");
    }

    // ------------------------------------------------------------------ coordination

    public static String coord(Map<String, Object> snapshot, String agentId) {
        StringBuilder claims = new StringBuilder();
        if (snapshot.get("claims") instanceof List<?> list && !list.isEmpty()) {
            claims.append(kvHead("Area", "Holder", "Mode", "Fence"));
            for (Object o : list) {
                if (o instanceof Claim c) {
                    claims.append(el("div", attrs("class", "kv-row wide"),
                            el("dt", null, esc(c.area()))
                                    + el("dd", null, esc(c.owner()))
                                    + el("dd", attrs("class", "muted"), esc(c.mode().name().toLowerCase()))
                                    + el("dd", attrs("class", "num"), esc(c.fence()))));
                }
            }
        } else {
            claims.append(el("div", attrs("class", "empty"), "No live leases."));
        }

        StringBuilder msgs = new StringBuilder();
        if (snapshot.get("messages") instanceof List<?> list && !list.isEmpty()) {
            for (Object o : list) {
                if (o instanceof MessageBus.Message m) {
                    msgs.append(el("div", attrs("class", "msg"),
                            el("span", attrs("class", "msg-seq"), "#" + m.seq())
                                    + el("code", null, esc(m.from() + " → " + m.to()))
                                    + el("span", attrs("class", "msg-topic"), esc(m.topic()))
                                    + el("span", attrs("class", "msg-kind"), esc(m.kind().name().toLowerCase()))));
                }
            }
        } else {
            msgs.append(el("div", attrs("class", "empty"), "No messages."));
        }

        String agents = snapshot.get("agents") instanceof List<?> a
                ? a.stream().map(String::valueOf).reduce((x, y) -> x + ", " + y).orElse("—")
                : "—";

        return page("agentic·os — coordination",
                el("div", attrs("class", "page-shell"),
                        el("nav", attrs("class", "page-nav"),
                                el("a", attrs("class", "brand", "href", "/"), "agentic<span>·</span>os")
                                        + el("div", attrs("class", "sub"), "coordination")
                                        + el("a", attrs("class", "doc-link", "href", "/docs"), "Documentation")
                                        + el("a", attrs("class", "doc-link on", "href", "/coord"), "Coordination"))
                                + el("main", attrs("class", "page-main"),
                                el("div", attrs("class", "page-head"),
                                        el("h1", null, "Coordination")
                                                + el("span", attrs("class", "badge ghost"), esc("me: " + agentId)))
                                        + el("section", attrs("class", "card"),
                                        el("h3", attrs("class", "card-title"), "Leases (who may write where)")
                                                + el("p", attrs("class", "card-sub"), "Agents: " + esc(agents))
                                                + claims)
                                        + el("section", attrs("class", "card"),
                                        el("h3", attrs("class", "card-title"), "Messages")
                                                + msgs))));
    }

    private static String kvHead(String... heads) {
        StringBuilder row = new StringBuilder();
        for (int i = 0; i < heads.length; i++) {
            row.append(el(i == 0 ? "dt" : "dd", null, esc(heads[i])));
        }
        return el("div", attrs("class", "kv-row wide head"), row.toString());
    }

    // ------------------------------------------------------------------ attention (ADR-0015, ADR-0016)

    /** An alternative a decision was weighing: what it is, what it costs, and whether it was the one taken. */
    public record Option(String label, String cost, boolean recommended) {
    }

    /** One decision, as the page needs it: a register row, with the alternatives when it had any. */
    public record OpenDecision(String id, String title, String why, String source, List<Option> options) {
    }

    /**
     * The attention queue: what waits for a person, what answering unlocks, and — for anything already answered —
     * the package the answer was given against. A page that shows only the first is an inbox; one that shows only
     * the second is a log. A person needs both halves in one place or the second becomes archaeology.
     */
    public static String attention(List<OpenDecision> open, List<OpenDecision> decided,
                                   List<fi.otsonip.agentic.app.web.AttentionController.Gate> gates,
                                   List<fi.otsonip.agentic.app.coord.WorkflowService.Approved> approvals,
                                   List<fi.otsonip.agentic.app.coord.WorkflowService.Rejected> rejected,
                                   List<fi.otsonip.agentic.app.coord.WorkflowService.PendingSignature> pending,
                                   fi.otsonip.agentic.app.coord.ApprovalPolicy policy,
                                   String csrf) {
        StringBuilder body = new StringBuilder();

        body.append(el("div", attrs("class", "page-head"),
                el("h1", null, "Attention")
                        + el("span", attrs("class", "badge ghost"),
                        esc(gates.size() + " gate(s) · " + (approvals == null ? 0 : approvals.size())
                                + " answered · " + (rejected == null ? 0 : rejected.size()) + " refused"))));

        body.append(el("p", attrs("class", "muted"),
                "One queue for everything that waits for a person. An answer is recorded against an evidence"
                        + " package (ADR-0016): the claim, what proves it, what would make it false, what undoing"
                        + " it costs, and what was not checked."));
        if (policy != null) {
            body.append(el("p", attrs("class", "muted"), "Signing rule: " + esc(policy.describe()) + "."));
        }

        // ---- gates a run is waiting on: answerable, with the consequence written down
        StringBuilder waiting = new StringBuilder();
        if (gates == null || gates.isEmpty()) {
            waiting.append(el("div", attrs("class", "empty"), "No run is waiting on a gate."));
        } else {
            for (fi.otsonip.agentic.app.web.AttentionController.Gate g : gates) {
                String unlocks = g.unlocks() == null || g.unlocks().isEmpty()
                        ? "the run stops here"
                        : String.join(", ", g.unlocks());
                waiting.append(el("div", attrs("class", "card"),
                        el("div", attrs("class", "card-head"),
                                el("span", attrs("class", "badge"), esc(g.workflowId() + " / " + g.stepId()))
                                        + el("h3", attrs("class", "card-title"), esc(g.title())))
                                + el("p", attrs("class", "muted"), "owner of the step: " + esc(g.role()))
                                + el("p", attrs("class", "muted"), "Answering unlocks: " + esc(unlocks))
                                + el("div", attrs("class", "card-sub"),
                                el("p", attrs("class", "muted"),
                                        "Approve — needs a package (claim, evidence, falsifier, undo, residual),"
                                                + " sent to /api/workflow/approve.")
                                        + rejectForm(g, csrf))));
            }
        }
        body.append(el("section", attrs("class", "card"),
                el("div", attrs("class", "card-head"),
                        el("h2", attrs("class", "card-title"), "Waiting for a person"))
                        + waiting));

        // ---- the register's open decisions: visible, but with no answer path yet, and it says so
        if (open != null && !open.isEmpty()) {
            StringBuilder rows = new StringBuilder();
            for (OpenDecision d : open) {
                rows.append(el("div", attrs("class", "kv-row"),
                        el("span", attrs("class", "badge"), esc(d.id()))
                                + el("span", null, esc(d.title()))
                                + el("span", attrs("class", "muted"),
                                optionsOf(d) == null
                                        ? esc(d.source()) + " · no answer path yet — a decision needs options"
                                        + " before it can be answered"
                                        : optionsOf(d))));
            }
            body.append(el("section", attrs("class", "card"),
                    el("div", attrs("class", "card-head"),
                            el("h2", attrs("class", "card-title"), "Open in the register, not answerable here"))
                            + rows));
        }

        // ---- a decision already answered, with the alternatives it weighed: the audit of a choice
        if (decided != null && !decided.isEmpty()) {
            StringBuilder was = new StringBuilder();
            for (OpenDecision d : decided) {
                was.append(el("div", attrs("class", "kv-row"),
                        el("span", attrs("class", "badge ghost"), esc(d.id()))
                                + el("span", null, esc(d.title()))
                                + el("span", attrs("class", "muted"), optionsOf(d))));
            }
            body.append(el("section", attrs("class", "card"),
                    el("div", attrs("class", "card-head"),
                            el("h2", attrs("class", "card-title"), "Decided, and what was weighed"))
                            + was));
        }

        // ---- a gate with one signature and not enough is a state, not a closed door
        if (pending != null && !pending.isEmpty()) {
            StringBuilder half = new StringBuilder();
            for (fi.otsonip.agentic.app.coord.WorkflowService.PendingSignature p : pending) {
                int required = policy == null ? 2 : policy.requiredFor(p.attestation());
                half.append(el("div", attrs("class", "card"),
                        el("div", attrs("class", "card-head"),
                                el("span", attrs("class", "badge"), esc(p.workflowId() + " / " + p.stepId()))
                                        + el("h3", attrs("class", "card-title"), esc(p.attestation().claim())))
                                + el("p", attrs("class", "muted"),
                                "signed by " + esc(String.join(", ", p.signers())) + " — "
                                        + p.signers().size() + " of " + required
                                        + ", waiting for " + p.needed(required) + " more")
                                + el("p", attrs("class", "muted"),
                                "the gate is closed until the count is reached; the package is "
                                        + esc(p.attestation().hash()))));
            }
            body.append(el("section", attrs("class", "card"),
                    el("div", attrs("class", "card-head"),
                            el("h2", attrs("class", "card-title"), "Waiting for another signature"))
                            + half));
        }

        // ---- what was answered, and against what
        StringBuilder answered = new StringBuilder();
        if (approvals == null || approvals.isEmpty()) {
            answered.append(el("div", attrs("class", "empty"), "No approvals recorded in this run yet."));
        } else {
            for (fi.otsonip.agentic.app.coord.WorkflowService.Approved a : approvals) {
                StringBuilder residual = new StringBuilder();
                for (String r : a.residual()) {
                    residual.append(el("li", null, esc(r)));
                }
                answered.append(el("div", attrs("class", "card"),
                        el("div", attrs("class", "card-head"),
                                el("span", attrs("class", "badge"), esc(a.workflowId() + " / " + a.stepId()))
                                        + el("h3", attrs("class", "card-title"), esc(a.claim())))
                                + el("p", attrs("class", "muted"),
                                "approved by " + esc(String.join(", ", a.signers())) + " ("
                                        + a.signers().size() + " of " + a.requiredSigners()
                                        + ") against " + esc(a.packageHash())
                                        + (a.readingMs() < 0 ? "" : " · read for " + a.readingMs() + " ms"))
                                + el("p", attrs("class", "muted"),
                                "undone by: " + esc(a.reversibility()))
                                + el("p", attrs("class", "muted"), "not checked:")
                                + el("ul", null, residual.toString())));
            }
        }
        body.append(el("section", attrs("class", "card"),
                el("div", attrs("class", "card-head"),
                        el("h2", attrs("class", "card-title"), "Answered, and against what"))
                        + answered));

        // ---- what was refused: a no is information, and the reason is what makes it actionable
        if (rejected != null && !rejected.isEmpty()) {
            StringBuilder no = new StringBuilder();
            for (fi.otsonip.agentic.app.coord.WorkflowService.Rejected r : rejected) {
                no.append(el("div", attrs("class", "card"),
                        el("div", attrs("class", "card-head"),
                                el("span", attrs("class", "badge ghost"), esc(r.workflowId() + " / " + r.stepId()))
                                        + el("h3", attrs("class", "card-title"), esc(r.reason())))
                                + el("p", attrs("class", "muted"),
                                "refused by " + esc(r.person())
                                        + (r.readingMs() < 0 ? "" : " after " + r.readingMs() + " ms"))));
            }
            body.append(el("section", attrs("class", "card"),
                    el("div", attrs("class", "card-head"),
                            el("h2", attrs("class", "card-title"), "Refused"))
                            + no));
        }

        return page("agentic·os — attention",
                el("div", attrs("class", "page-shell"),
                        el("nav", attrs("class", "page-nav"),
                                el("a", attrs("class", "brand", "href", "/"), "agentic<span>·</span>os")
                                        + el("div", attrs("class", "sub"), "attention")
                                        + el("a", attrs("class", "doc-link", "href", "/coord"), "Coordination")
                                        + el("a", attrs("class", "doc-link on", "href", "/attention"), "Attention"))
                                + el("main", attrs("class", "page-main"), body.toString())));
    }

    /** The alternatives in one line each; the chosen one is marked, because that is the decision. */
    private static String optionsOf(OpenDecision d) {
        if (d.options() == null || d.options().isEmpty()) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (Option o : d.options()) {
            if (sb.length() > 0) {
                sb.append("  ·  ");
            }
            sb.append(o.recommended() ? "✔ " : "").append(o.label());
            if (o.cost() != null && !o.cost().isBlank()) {
                sb.append(" (").append(o.cost()).append(")");
            }
        }
        return sb.toString();
    }

    /** A rejection is a form, not a button: the reason is the part that changes the next run. */
    private static String rejectForm(fi.otsonip.agentic.app.web.AttentionController.Gate g, String csrf) {
        return el("form", attrs("class", "field", "method", "post", "action", "/api/workflow/reject"),
                el("input", attrs("type", "hidden", "name", "_csrf", "value", csrf == null ? "" : csrf))
                        + el("input", attrs("type", "hidden", "name", "name", "value", g.workflowId()))
                        + el("input", attrs("type", "hidden", "name", "step", "value", g.stepId()))
                        + el("input", attrs("type", "text", "name", "person", "placeholder", "who is saying no",
                        "required", "required"))
                        + el("input", attrs("type", "text", "name", "reason",
                        "placeholder", "why: a no without a reason cannot be acted on", "required", "required"))
                        + el("button", attrs("class", "btn", "type", "submit"), "Refuse with this reason"));
    }

    // ------------------------------------------------------------------ process time (ADR-0015)

    /**
     * Where a run's time went, in the four buckets ADR-0015 names. A bar chart is the honest form: the eye
     * compares lengths before it reads numbers, and the point is the shape, not the total.
     */
    public static String process(fi.otsonip.agentic.app.coord.WorkflowService.ProcessReport r) {
        // The bars are shares of step time, not of the wall clock: two parallel steps each worked in the same
        // second, and a bar chart that pretended otherwise would have to shrink a real wait to fit.
        long total = Math.max(1, r.workMs() + r.humanWaitMs() + r.queuedMs());
        StringBuilder buckets = new StringBuilder();
        buckets.append(bar("work", "the agent was doing the step", r.workMs(), total));
        buckets.append(bar("wait: human", "a person was deciding", r.humanWaitMs(), total));
        buckets.append(bar("wait: external", "nothing measured this separately", 0, total));
        buckets.append(bar("queued", "startable, not yet started", r.queuedMs(), total));

        StringBuilder rows = new StringBuilder();
        for (fi.otsonip.agentic.app.coord.WorkflowService.StepTime s : r.steps()) {
            rows.append(el("tr", null,
                    el("td", null, esc(s.stepId()))
                            + el("td", null, s.queuedMs() + " ms")
                            + el("td", null, s.workMs() + " ms")
                            + el("td", null, s.humanWaitMs() + " ms")
                            + el("td", attrs("class", "muted"), esc(s.kind()))));
        }

        String unaccounted = r.unaccountedMs() > 0
                ? el("p", attrs("class", "muted"), r.unaccountedMs()
                + " ms is not in any bucket: the model call is inside the step, not beside it.")
                : "";
        String shape = el("p", attrs("class", "muted"),
                "The bars are shares of " + total + " ms of step time across " + r.steps().size()
                        + " step(s); the run's wall clock was " + r.wallMs()
                        + " ms. Parallel steps are counted once each, which is why the sum can be larger.");

        String body = el("div", attrs("class", "page-head"),
                el("h1", null, "Process time")
                        + el("span", attrs("class", "badge ghost"), esc(r.workflowId() + " · " + r.wallMs() + " ms")))
                + el("p", attrs("class", "muted"),
                "Four buckets, measured from the run's own transitions. A bottleneck is the longest bar,"
                        + " not an opinion about the longest bar.")
                + el("section", attrs("class", "card"), buckets.toString())
                + shape
                + el("p", attrs("class", "muted"),
                "wait: external is drawn empty on purpose: nothing instruments the model call apart from the"
                        + " step that contains it, and a zero-length bar would claim there was no external wait.")
                + unaccounted
                + el("section", attrs("class", "card"),
                el("table", attrs("class", "grid"),
                        el("thead", null, el("tr", null,
                                el("th", null, "step") + el("th", null, "queued")
                                        + el("th", null, "work") + el("th", null, "wait: human")
                                        + el("th", null, "state")))
                                + el("tbody", null, rows.toString())));

        return page("agentic·os — process time",
                el("div", attrs("class", "page-shell"),
                        el("nav", attrs("class", "page-nav"),
                                el("a", attrs("class", "brand", "href", "/"), "agentic<span>·</span>os")
                                        + el("div", attrs("class", "sub"), "process time")
                                        + el("a", attrs("class", "doc-link", "href", "/attention"), "Attention")
                                        + el("a", attrs("class", "doc-link", "href", "/ops"), "Ops"))
                                + el("main", attrs("class", "page-main"), body)));
    }

    private static String bar(String label, String hint, long ms, long total) {
        int pct = (int) Math.round(100.0 * ms / total);
        return el("div", attrs("class", "metric"),
                el("div", attrs("class", "metric-label"), esc(label))
                        + el("div", attrs("class", "metric-hint"), esc(hint))
                        + el("div", attrs("class", "progress"),
                        el("div", attrs("class", "bar"),
                                el("i", attrs("style", "width:" + Math.min(100, pct) + "%"), "")))
                        + el("div", attrs("class", "delta"), ms + " ms · " + pct + " %"));
    }

    /** A page that has nothing to show yet, and says so instead of rendering an empty chart. */
    public static String emptyPage(String title, String message) {
        return page("agentic·os — " + title,
                el("div", attrs("class", "page-shell"),
                        el("nav", attrs("class", "page-nav"),
                                el("a", attrs("class", "brand", "href", "/"), "agentic<span>·</span>os")
                                        + el("div", attrs("class", "sub"), esc(title)))
                                + el("main", attrs("class", "page-main"),
                                el("div", attrs("class", "page-head"), el("h1", null, esc(title)))
                                        + el("div", attrs("class", "empty"), esc(message)))));
    }

    // ------------------------------------------------------------------ trace slices (END-TO-END-TRACE §4)

    /**
     * The bar above the trace: the four questions, which one is being answered, what it dimmed, and what it
     * cannot show. The last part is the one that keeps the page honest — a slice that silently drops a layer is
     * a summary pretending to be a view.
     */
    public static String traceSliceBar(fi.otsonip.agentic.core.trace.TraceQuestion selected,
                                       java.util.List<fi.otsonip.agentic.core.trace.TraceQuestion> all,
                                       fi.otsonip.agentic.app.coord.WorkflowService.ProcessReport runtime) {
        StringBuilder tabs = new StringBuilder();
        tabs.append(el("a", attrs("class", selected == null ? "chip on" : "chip", "href", "/trace"),
                "All layers"));
        for (fi.otsonip.agentic.core.trace.TraceQuestion q : all) {
            tabs.append(el("a", attrs("class", q == selected ? "chip on" : "chip", "href", "/trace?q=" + q.id()),
                    esc(q.question())));
        }

        StringBuilder notes = new StringBuilder();
        if (selected == null) {
            notes.append(el("span", attrs("class", "muted"),
                    "Every layer, every artifact. Pick a question to dim what does not answer it."));
        } else {
            notes.append(el("span", attrs("class", "muted"),
                    "Showing " + esc(String.join(", ", selected.layers()))
                            + " through the " + esc(selected.lens().name().toLowerCase()) + " lens; everything else"
                            + " is dimmed, not deleted — the All layers tab brings it back."));
            if (!selected.unrendered().isEmpty()) {
                notes.append(el("span", attrs("class", "muted"),
                        " Not a layer yet, though this question needs it: "
                                + esc(String.join(", ", selected.unrendered()))
                                + " — the rows exist in the ledger and the workflow graph, the projection does not."));
            }
        }

        String runtimeLine = "";
        if (runtime != null) {
            runtimeLine = el("p", attrs("class", "muted"),
                    "This run: wall " + runtime.wallMs() + " ms · work " + runtime.workMs()
                            + " ms · wait: human " + runtime.humanWaitMs() + " ms · queued " + runtime.queuedMs()
                            + " ms · wait: external " + (runtime.externalWaitMs() == null
                            ? "not measured" : runtime.externalWaitMs() + " ms")
                            + " — see /process.");
        }

        return el("div", attrs("class", "slice-bar"),
                el("div", attrs("class", "badge-row"), tabs.toString())
                        + el("div", attrs("class", "slice-notes"), notes.toString())
                        + runtimeLine);
    }

    /** The two layers that come from stores rather than from documents: shown as rows, never as a promise. */
    public static String traceStoreLayers(java.util.List<fi.otsonip.agentic.core.trace.TraceArtifact> artifacts) {
        if (artifacts == null || artifacts.isEmpty()) {
            return null;
        }
        StringBuilder rows = new StringBuilder();
        for (fi.otsonip.agentic.core.trace.TraceArtifact a : artifacts) {
            rows.append(el("div", attrs("class", "kv-row"),
                    el("span", attrs("class", "badge ghost"), esc(a.layer()))
                            + el("span", null, esc(a.title()))
                            + el("span", attrs("class", "muted"), esc(a.source()) + " · " + esc(a.status()))));
        }
        return el("section", attrs("class", "card"),
                el("div", attrs("class", "card-head"),
                        el("h2", attrs("class", "card-title"), "Execution and topology, from the stores"))
                        + el("p", attrs("class", "muted"),
                        "Execution is an aggregate over the ops ledger; topology is the workflow graph and the"
                                + " egress verdicts. Neither is a copy of a table and neither calls a model.")
                        + rows);
    }
}
