package fi.otsonip.agentic.app.web;

import fi.otsonip.agentic.app.coord.WorkflowService;
import fi.otsonip.agentic.core.artifact.ArtifactStore;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * DT0: the page where a run's output can be seen, re-run, and removed.
 *
 * <p>The page is read-only HTML rendered from disk; the two actions are separate POSTs so that a
 * page refresh can never re-run a workflow or delete a file by accident.
 */
@Controller
public class ArtifactsController {

    private final ArtifactStore artifacts;
    private final WorkflowService workflows;

    public ArtifactsController(ArtifactStore artifacts, WorkflowService workflows) {
        this.artifacts = artifacts;
        this.workflows = workflows;
    }

    @GetMapping("/artifacts")
    @ResponseBody
    public String page(@RequestParam(value = "workflow", required = false) String workflow) {
        List<String> ids = artifacts.workflows();
        String selected = workflow != null && !workflow.isBlank() ? workflow
                : ids.isEmpty() ? null : ids.get(0);
        List<ArtifactStore.Artifact> items = selected == null ? List.of() : artifacts.list(selected);

        Map<String, String> bodies = new LinkedHashMap<>();
        for (ArtifactStore.Artifact item : items) {
            if (!item.deleted()) {
                bodies.put(item.name(), artifacts.read(item.workflowId(), item.name(), item.version())
                        .orElse(""));
            }
        }
        return PageViews.artifacts(ids, selected, items, bodies);
    }

    /** Runs the workflow behind the page and reports what the run left behind. */
    @PostMapping("/api/artifacts/run")
    @ResponseBody
    public Map<String, Object> run(@RequestParam String workflow) {
        var report = workflows.run(workflow, 120_000);
        return Map.of(
                "workflow", workflow,
                "finished", report.finished(),
                "steps", report.outcomes().size(),
                "note", report.note(),
                "artifacts", artifacts.list(workflow).size());
    }

    @PostMapping("/api/artifacts/delete")
    @ResponseBody
    public Map<String, Object> delete(@RequestParam String workflow, @RequestParam String name) {
        return Map.of("workflow", workflow, "name", name, "deleted", artifacts.delete(workflow, name));
    }
}
