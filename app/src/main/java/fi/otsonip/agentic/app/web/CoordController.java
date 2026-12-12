package fi.otsonip.agentic.app.web;

import fi.otsonip.agentic.app.coord.AgentRunner;
import fi.otsonip.agentic.app.coord.Attestation;
import fi.otsonip.agentic.app.coord.Coordinator;
import fi.otsonip.agentic.app.coord.WorkflowService;
import fi.otsonip.agentic.app.state.Db;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Read-only window into who holds what, what agents said, and how the workflow is doing. */
@Controller
public class CoordController {

    private final fi.otsonip.agentic.core.artifact.ArtifactStore artifactStore;

    private final Coordinator coordinator;
    private final WorkflowService workflows;
    private final Db db;

    public CoordController(Coordinator coordinator, WorkflowService workflows,
                           fi.otsonip.agentic.core.artifact.ArtifactStore artifactStore, Db db) {
        this.coordinator = coordinator;
        this.workflows = workflows;
        this.artifactStore = artifactStore;
        this.db = db;
    }

    @GetMapping("/coord")
    @ResponseBody
    public String page(HttpSession session) {
        return PageViews.coord(coordinator.snapshot(), coordinator.agentId(session.getId()));
    }

    @GetMapping("/api/coord")
    @ResponseBody
    public Map<String, Object> json() {
        Map<String, Object> snapshot = new LinkedHashMap<>(coordinator.snapshot());
        snapshot.put("workflows", workflows.status());
        return snapshot;
    }

    @GetMapping("/api/workflow")
    @ResponseBody
    public Map<String, Object> workflowStatus() {
        return Map.of("workflows", workflows.status());
    }

    /** AT3: what the given workflow has produced, newest version per name. */
    @GetMapping("/api/artifacts")
    @org.springframework.web.bind.annotation.ResponseBody
    public java.util.List<fi.otsonip.agentic.core.artifact.ArtifactStore.Artifact> artifacts(
            @org.springframework.web.bind.annotation.RequestParam String workflow) {
        return artifactStore.list(workflow);
    }

    @GetMapping("/api/workflow/names")
    @ResponseBody
    public List<String> names() {
        return workflows.names();
    }

    /**
     * Runs a workflow with one worker per step role and blocks until it finishes or stalls.
     * Blocking is acceptable because the run is bounded by the timeout; a long-running variant
     * belongs behind a job queue, not behind a synchronous endpoint.
     */
    @PostMapping("/api/workflow/run")
    @ResponseBody
    public AgentRunner.RunReport runWorkflow(
            @RequestParam(value = "name", required = false) String name,
            @RequestParam(value = "timeoutMs", required = false, defaultValue = "60000") long timeoutMs) {
        if (workflows.names().isEmpty()) {
            throw new IllegalStateException("no workflows: add JSON under classpath:workflows/");
        }
        String target = name == null || name.isBlank() ? workflows.names().get(0) : name;
        return workflows.run(target, Math.min(Math.max(timeoutMs, 1_000), 300_000));
    }

    /** DT4: the supervisor's view — held or running, what waits, and whether anything is decidable. */
    @GetMapping("/api/supervise")
    @ResponseBody
    public List<WorkflowService.Supervision> supervise() {
        return workflows.superviseAll();
    }

    /** DT4: the kill switch. Every unfinished run is held; each can be handed back. */
    @PostMapping("/api/supervise/cancel-all")
    @ResponseBody
    public Map<String, Object> cancelAll() {
        List<String> stopped = workflows.cancelAll();
        return Map.of("stopped", stopped, "count", stopped.size());
    }

    /** DT3: every gate the run is waiting on, as one card. */
    @GetMapping("/api/approvals")
    @ResponseBody
    public List<WorkflowService.Approval> approvals(@RequestParam String workflow) {
        return workflows.approvalCard(workflow);
    }

    @PostMapping("/api/approvals/approve")
    @ResponseBody
    public org.springframework.http.ResponseEntity<Map<String, Object>> approveCard(@RequestParam String workflow,
                                           @RequestParam("claim") String claim,
                                           @RequestParam("evidence") String evidence,
                                           @RequestParam("falsifier") String falsifier,
                                           @RequestParam("reversibility") String reversibility,
                                           @RequestParam("residual") String residual,
                                           @RequestParam("producedBy") String producedBy,
                                           @RequestParam("approvedBy") String approvedBy) {
        Attestation packageOfEvidence = attestation(claim, evidence, falsifier, reversibility,
                residual, producedBy, approvedBy);
        List<String> errors = packageOfEvidence.errors();
        if (!errors.isEmpty()) {
            return org.springframework.http.ResponseEntity.badRequest().body(Map.of(
                    "ok", false, "errors", errors));
        }
        List<String> moved = workflows.approveCard(workflow, packageOfEvidence);
        db.event("attestation", approvedBy, workflow + "/card", "approve", 0,
                Map.of("hash", packageOfEvidence.hash(), "workflow", workflow,
                        "steps", String.join("+", moved)), Map.of(), truncate(claim));
        return org.springframework.http.ResponseEntity.ok(Map.of("ok", true, "workflow", workflow,
                "approved", moved, "count", moved.size(), "package", packageOfEvidence.hash()));
    }

    @PostMapping("/api/approvals/reject")
    @ResponseBody
    public Map<String, Object> rejectCard(@RequestParam String workflow,
                                          @RequestParam(value = "reason", required = false) String reason) {
        List<String> moved = workflows.rejectCard(workflow, reason);
        return Map.of("workflow", workflow, "rejected", moved, "count", moved.size());
    }

    /** AT4: a human takes the run, or hands it back. Both are visible in {@code /api/workflow}. */
    @PostMapping("/api/workflow/takeover")
    @ResponseBody
    public Map<String, Object> takeOver(@RequestParam String name) {
        return Map.of("name", name, "state", workflows.takeOver(name));
    }

    @PostMapping("/api/workflow/handback")
    @ResponseBody
    public AgentRunner.RunReport handBack(
            @RequestParam String name,
            @RequestParam(value = "timeoutMs", required = false, defaultValue = "60000") long timeoutMs) {
        return workflows.handBack(name, Math.min(Math.max(timeoutMs, 1_000), 300_000));
    }

    /**
     * Opens a pending approval gate — against an attestation package (ADR-0016).
     *
     * <p>A request without a package is not approved: the gate would be recording a click rather than a
     * decision, and the ledger would then claim a responsibility nobody can read back. The package is
     * validated in {@link Attestation#errors()} and every reason is returned at once.
     */
    /**
     * A second person signs the gate that a first person already approved.
     *
     * <p>GET-free and separate from approve on purpose: the first signature is a claim about evidence, and the
     * second is a person saying they read the same package. Merging them would let one request look like two.
     */
    @PostMapping("/api/workflow/cosign")
    @ResponseBody
    public org.springframework.http.ResponseEntity<Map<String, Object>> cosign(@RequestParam("name") String name,
                                                                             @RequestParam("step") String step,
                                                                             @RequestParam("person") String person) {
        WorkflowService.Approved approved = workflows.cosign(name, step, person);
        db.event("attestation", person, name + "/" + step, approved.reached() ? "approve" : "sign", 0,
                Map.of("hash", approved.packageHash(), "workflow", name, "step", step,
                        "signers", String.join("+", approved.signers()),
                        "policy", String.valueOf(approved.requiredSigners())),
                Map.of(), truncate(approved.claim()));
        return org.springframework.http.ResponseEntity.ok(Map.of("ok", true, "reached", approved.reached(),
                "signed", approved.signers().size(), "required", approved.requiredSigners(),
                "signers", approved.signers()));
    }

    @PostMapping("/api/workflow/approve")
    @ResponseBody
    public org.springframework.http.ResponseEntity<Map<String, Object>> approveWorkflow(@RequestParam("step") String step,
                                               @RequestParam(value = "name", required = false) String name,
                                               @RequestParam("claim") String claim,
                                               @RequestParam("evidence") String evidence,
                                               @RequestParam("falsifier") String falsifier,
                                               @RequestParam("reversibility") String reversibility,
                                               @RequestParam("residual") String residual,
                                               @RequestParam("producedBy") String producedBy,
                                               @RequestParam("approvedBy") String approvedBy) {
        String target = name == null || name.isBlank() ? workflows.names().get(0) : name;
        Attestation packageOfEvidence = attestation(claim, evidence, falsifier, reversibility,
                residual, producedBy, approvedBy);
        List<String> errors = packageOfEvidence.errors();
        if (!errors.isEmpty()) {
            // Every reason at once: a person fixing a package should not resubmit six times to learn six rules.
            return org.springframework.http.ResponseEntity.badRequest().body(Map.of(
                    "ok", false, "errors", errors));
        }
        WorkflowService.Approved approved = workflows.approve(target, step, packageOfEvidence);
        // The ledger answers "what was approved, against what, and under which rule" — not just "who clicked".
        // A signature that did not open the gate is recorded as a signature: the count of refusals and of
        // half-signed gates is the only honest measure of whether the gate is doing anything.
        db.event("attestation", approvedBy, target + "/" + step, approved.reached() ? "approve" : "sign", 0,
                Map.of("hash", approved.packageHash(), "workflow", target, "step", step,
                        "signers", String.join("+", approved.signers()),
                        "policy", String.valueOf(approved.requiredSigners()),
                        "readingMs", String.valueOf(approved.readingMs())),
                Map.of(), truncate(claim));
        if (!approved.reached()) {
            return org.springframework.http.ResponseEntity.accepted().body(Map.of(
                    "ok", true, "pending", true, "workflow", target, "step", step,
                    "signed", approved.signers().size(), "required", approved.requiredSigners(),
                    "package", approved.packageHash()));
        }
        return org.springframework.http.ResponseEntity.ok(Map.of("ok", true, "approved", step,
                "workflow", target, "package", approved.packageHash(),
                "signers", approved.signers(), "required", approved.requiredSigners()));
    }

    /** The packages this process recorded, newest last — what a person can be held to. */
    @GetMapping("/api/approval-policy")
    @ResponseBody
    public Map<String, Object> approvalPolicy() {
        return Map.of("signers", workflows.approvalPolicy().signersForIrreversible(),
                "singleOperator", workflows.approvalPolicy().singleOperator(),
                "description", workflows.approvalPolicy().describe());
    }

    @GetMapping("/api/workflow/approvals")
    @ResponseBody
    public List<WorkflowService.Approved> approvals() {
        return workflows.approvals();
    }

    /**
     * Builds the package from HTTP fields. Evidence is `kind:ref:hash` items separated by `;`; residual and
     * producedBy are comma-separated lists.
     */
    static Attestation attestation(String claim, String evidence, String falsifier, String reversibility,
                                   String residual, String producedBy, String approvedBy) {
        List<Attestation.Evidence> items = new ArrayList<>();
        for (String raw : evidence.split(";")) {
            String item = raw.strip();
            if (item.isEmpty()) {
                continue;
            }
            String[] parts = item.split(":", 3);
            items.add(parts.length == 3
                    ? new Attestation.Evidence(parts[0].strip(), parts[1].strip(), parts[2].strip())
                    : new Attestation.Evidence("", item, ""));
        }
        return new Attestation(claim, items, falsifier, reversibility,
                List.of(residual.split(",")), List.of(producedBy.split(",")), approvedBy);
    }

    private static String truncate(String s) {
        String flat = s == null ? "" : s.replace(' ', '_');
        return flat.length() <= 80 ? flat : flat.substring(0, 80);
    }

    /** Continues the current instance after an approval. */
    @PostMapping("/api/workflow/resume")
    @ResponseBody
    public AgentRunner.RunReport resumeWorkflow(
            @RequestParam(value = "name", required = false) String name,
            @RequestParam(value = "timeoutMs", required = false, defaultValue = "60000") long timeoutMs) {
        String target = name == null || name.isBlank() ? workflows.names().get(0) : name;
        return workflows.resume(target, Math.min(Math.max(timeoutMs, 1_000), 300_000));
    }
}
