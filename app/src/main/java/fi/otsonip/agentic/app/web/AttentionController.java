package fi.otsonip.agentic.app.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import fi.otsonip.agentic.app.coord.WorkflowService;
import fi.otsonip.agentic.app.state.Db;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The attention page (ADR-0015): one queue for everything that waits for a person, and — since ADR-0016 — the
 * package each answer was given against.
 *
 * <p>It reads three stores it does not own: the decision registry (generated from the documents), the gates the
 * running workflows are waiting on, and the answers this process recorded. It writes one thing: a rejection,
 * because a "no" with a reason is data and a "yes" without a package is not.
 */
@Controller
public class AttentionController {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final WorkflowService workflows;
    private final Db db;

    public AttentionController(WorkflowService workflows, Db db) {
        this.workflows = workflows;
        this.db = db;
    }

    /** One gate a run is waiting on, as the page needs it. */
    public record Gate(String workflowId, String stepId, String title, String role, List<String> unlocks) {
    }

    @GetMapping("/attention")
    @ResponseBody
    public String page(CsrfToken csrf) {
        List<Gate> gates = gates();
        for (Gate g : gates) {
            // A gate the person can see is a gate whose clock has started; the interval is the reading time.
            workflows.markShown(g.workflowId(), g.stepId());
        }
        return PageViews.attention(openDecisions(), decidedWithOptions(), gates, workflows.approvals(),
                workflows.rejections(),
                workflows.pendingSignatures(), workflows.approvalPolicy(),
                csrf == null ? "" : csrf.getToken());
    }

    @GetMapping("/api/attention")
    @ResponseBody
    public Map<String, Object> json() {
        List<Map<String, String>> open = new ArrayList<>();
        for (PageViews.OpenDecision d : openDecisions()) {
            open.add(Map.of("id", d.id(), "title", d.title(), "source", d.source()));
        }
        return Map.of("open", open, "gates", gates(), "approved", workflows.approvals(),
                "rejected", workflows.rejections(), "pending", workflows.pendingSignatures(),
                "policy", Map.of("signers", workflows.approvalPolicy().signersForIrreversible(),
                        "description", workflows.approvalPolicy().describe()));
    }

    /**
     * Says no to one gate, with the sentence that said it.
     *
     * <p>The reason is required and is stored in the same ledger as the approvals, so the rejection rate is a
     * number that can be read back rather than a feeling about the gate.
     */
    @PostMapping("/api/workflow/reject")
    @ResponseBody
    public org.springframework.http.ResponseEntity<Map<String, Object>> reject(@RequestParam("name") String name,
                                                                             @RequestParam("step") String step,
                                                                             @RequestParam("person") String person,
                                                                             @RequestParam("reason") String reason) {
        if (reason == null || reason.strip().length() < 4) {
            return org.springframework.http.ResponseEntity.badRequest().body(Map.of("ok", false,
                    "errors", List.of("a rejection needs a reason: a no without one cannot be acted on")));
        }
        WorkflowService.Rejected rejected;
        try {
            rejected = workflows.reject(name, step, person, reason);
        } catch (IllegalArgumentException | IllegalStateException e) {
            return org.springframework.http.ResponseEntity.badRequest().body(Map.of("ok", false,
                    "errors", List.of(e.getMessage())));
        }
        db.event("attestation", rejected.person(), name + "/" + step, "reject", 0,
                Map.of("workflow", name, "step", step, "readingMs", String.valueOf(rejected.readingMs())),
                Map.of(), truncate(rejected.reason()));
        return org.springframework.http.ResponseEntity.ok(Map.of("ok", true, "rejected", step,
                "workflow", name, "reason", rejected.reason()));
    }

    /** The gates the running workflows are waiting on. */
    List<Gate> gates() {
        List<Gate> out = new ArrayList<>();
        for (WorkflowService.Approval a : workflows.openGates()) {
            out.add(new Gate(a.workflowId(), a.stepId(), a.title(), a.role(),
                    workflows.unlocks(a.workflowId(), a.stepId())));
        }
        return out;
    }

    /** The decisions the registry says are open. A missing registry is an empty queue, not a crash. */
    List<PageViews.OpenDecision> openDecisions() {
        List<PageViews.OpenDecision> out = new ArrayList<>();
        try (InputStream in = getClass().getResourceAsStream("/decisions.json")) {
            if (in == null) {
                return out;
            }
            JsonNode root = MAPPER.readTree(in);
            for (JsonNode d : root.path("decisions")) {
                if (!"open".equals(d.path("state").asText(""))) {
                    continue;
                }
                out.add(new PageViews.OpenDecision(
                        d.path("id").asText(""),
                        d.path("title").asText(""),
                        d.path("why").asText(d.path("blocks").asText("")),
                        d.path("source").asText(""),
                        options(d.path("options"))));
            }
        } catch (IOException e) {
            return out;
        }
        return out;
    }

    /** A decision that is already answered but whose alternatives were recorded: the audit of a choice. */
    List<PageViews.OpenDecision> decidedWithOptions() {
        List<PageViews.OpenDecision> out = new ArrayList<>();
        try (InputStream in = getClass().getResourceAsStream("/decisions.json")) {
            if (in == null) {
                return out;
            }
            JsonNode root = MAPPER.readTree(in);
            for (JsonNode d : root.path("decisions")) {
                if (!"decided".equals(d.path("state").asText("")) || d.path("options").isEmpty()) {
                    continue;
                }
                out.add(new PageViews.OpenDecision(d.path("id").asText(""), d.path("title").asText(""),
                        d.path("why").asText(""), d.path("source").asText(""), options(d.path("options"))));
            }
        } catch (IOException e) {
            return out;
        }
        return out.size() > 5 ? out.subList(0, 5) : out;
    }

    private static List<PageViews.Option> options(JsonNode array) {
        List<PageViews.Option> out = new ArrayList<>();
        for (JsonNode o : array) {
            out.add(new PageViews.Option(o.path("label").asText(""), o.path("cost").asText(""),
                    o.path("recommended").asBoolean(false)));
        }
        return out;
    }

    /** Kept for the page's own tests: the same rows the JSON returns, in a stable shape. */
    static Map<String, Object> shape(PageViews.OpenDecision d) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", d.id());
        m.put("title", d.title());
        m.put("source", d.source());
        return m;
    }

    static String truncate(String s) {
        return s == null || s.length() <= 200 ? s : s.substring(0, 200);
    }
}
