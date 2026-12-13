package fi.otsonip.agentic.app.web;

import fi.otsonip.agentic.app.ops.Efficiency;
import fi.otsonip.agentic.app.state.Db;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ResponseBody;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The system looking at itself: which tools work, which fail, and how they fail.
 *
 * <p>Read-only by design. A page that could change the numbers would be a page nobody trusts.
 */
@Controller
public class OpsController {

    private final Db db;

    public OpsController(Db db) {
        this.db = db;
    }

    private Efficiency.Report report() {
        return new Efficiency().toolResults(db);
    }

    @GetMapping("/ops")
    public String page(Model model) {
        var r = report();
        model.addAttribute("report", r);
        model.addAttribute("active", "ops");
        List<Map<String, Object>> rows = new ArrayList<>();
        for (var t : r.tools()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("tool", t.tool());
            row.put("total", t.total());
            row.put("ok", t.ok());
            row.put("schema", t.schema());
            row.put("policy", t.policy());
            row.put("fail", t.fail());
            row.put("rate", Math.round(t.successRate() * 1000) / 10.0);
            row.put("ms", Math.round(t.avgMs()));
            rows.add(row);
        }
        model.addAttribute("rows", rows);

        List<Map<String, Object>> models = new ArrayList<>();
        for (var m : r.models()) {
            models.add(Map.of("model", m.model(), "calls", m.calls(), "ms", Math.round(m.avgMs()),
                    "tokens", m.avgPromptTokens()));
        }
        model.addAttribute("models", models);

        var alerts = new fi.otsonip.agentic.app.ops.OpsAlerts().evaluate(db,
                java.time.LocalDate.now(java.time.ZoneOffset.UTC));
        List<Map<String, Object>> warn = new ArrayList<>();
        for (var a : alerts) {
            warn.add(Map.of("tool", a.tool(), "text", a.text()));
        }
        model.addAttribute("alerts", warn);

        List<Map<String, Object>> waits = new ArrayList<>();
        for (var w : r.waits()) {
            waits.add(Map.of("id", w.reportId(), "min", Math.round(w.waitedMs() / 60000.0)));
        }
        model.addAttribute("waits", waits);
        model.addAttribute("waitMedian", Math.round(r.reviewMedianMs() / 60000.0));
        model.addAttribute("waitMax", Math.round(r.reviewMaxMs() / 60000.0));

        var turns = r.turns();
        model.addAttribute("turns", Map.of(
                "count", turns.turns(),
                "failures", turns.failures(),
                "firstP50", turns.firstByteP50Ms(),
                "firstMax", turns.firstByteMaxMs(),
                "totalP50", turns.totalP50Ms()));
        model.addAttribute("proposals", Map.of(
                "drafted", r.proposals().drafted(),
                "lastEvidence", r.proposals().lastEvidence()));
        var attestations = Efficiency.attestations(db);
        var policy = Efficiency.policyRefusals(db);
        model.addAttribute("policyRefusals", policy);
        model.addAttribute("tainted", Efficiency.taintedActions(db));
        model.addAttribute("attestations", Map.of(
                "approved", attestations.approved(),
                "rejected", attestations.rejected(),
                "rejectionPercent", attestations.rejectionPercent(),
                "medianReadMs", attestations.medianReadMs(),
                "lastHash", attestations.lastHash() == null ? "" : attestations.lastHash()));
        var storage = r.storage();
        model.addAttribute("storage", Map.of(
                "writes", storage.writes(),
                "skipped", storage.skipped(),
                "kb", Math.round(storage.bytes() / 1024.0),
                "slowestMs", storage.slowestMs()));
        return "ops";
    }

    @GetMapping("/api/ops/efficiency")
    @ResponseBody
    public Map<String, Object> json() {
        var r = report();
        List<Map<String, Object>> tools = new ArrayList<>();
        for (var t : r.tools()) {
            tools.add(Map.of("tool", t.tool(), "total", t.total(), "ok", t.ok(), "schema", t.schema(),
                    "policy", t.policy(), "fail", t.fail(), "successRate", t.successRate(),
                    "avgMs", t.avgMs()));
        }
        List<Map<String, Object>> models = new ArrayList<>();
        for (var m : r.models()) {
            models.add(Map.of("model", m.model(), "calls", m.calls(), "avgMs", m.avgMs(),
                    "avgPromptTokens", m.avgPromptTokens()));
        }
        var alerts = new fi.otsonip.agentic.app.ops.OpsAlerts().evaluate(db,
                java.time.LocalDate.now(java.time.ZoneOffset.UTC));
        var attestations = Efficiency.attestations(db);
        var policy = Efficiency.policyRefusals(db);
        // The API says what the page says: a number that exists in only one of them is a bug waiting.
        return Map.ofEntries(Map.entry("alerts", alerts.stream().map(a -> Map.of("tool", a.tool(), "text", a.text())).toList()),
                Map.entry("toolCalls", r.toolCalls()), Map.entry("toolOk", r.toolOk()),
                Map.entry("toolSuccessRate", r.toolSuccessRate()), Map.entry("llmCalls", r.llmCalls()),
                Map.entry("tools", tools), Map.entry("models", models),
                Map.entry("turns", Map.of("count", r.turns().turns(), "failures", r.turns().failures(),
                        "firstByteP50Ms", r.turns().firstByteP50Ms(),
                        "firstByteMaxMs", r.turns().firstByteMaxMs(),
                        "totalP50Ms", r.turns().totalP50Ms())),
                Map.entry("proposals", Map.of("drafted", r.proposals().drafted(),
                        "lastEvidence", r.proposals().lastEvidence())),
                Map.entry("storage", Map.of("writes", r.storage().writes(), "skipped", r.storage().skipped(),
                        "bytes", r.storage().bytes(), "slowestMs", r.storage().slowestMs())),
                Map.entry("policyRefusals", policy),
                Map.entry("attestations", Map.of("approved", attestations.approved(),
                        "rejected", attestations.rejected(),
                        "rejectionPercent", attestations.rejectionPercent(),
                        "medianReadMs", attestations.medianReadMs(),
                        "lastHash", attestations.lastHash() == null ? "" : attestations.lastHash())));
    }
}
