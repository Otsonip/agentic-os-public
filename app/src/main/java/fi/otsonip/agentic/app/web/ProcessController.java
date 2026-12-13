package fi.otsonip.agentic.app.web;

import fi.otsonip.agentic.app.coord.WorkflowService;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

import java.util.Map;

/**
 * Where a run's time went (ADR-0015). The page and the API exist so the same numbers can be read by a person and
 * by a test; a bottleneck that only appears in a screenshot is a design opinion.
 */
@Controller
public class ProcessController {

    private final WorkflowService workflows;

    public ProcessController(WorkflowService workflows) {
        this.workflows = workflows;
    }

    @GetMapping("/process")
    @ResponseBody
    public String page(@RequestParam(value = "name", required = false) String name) {
        WorkflowService.ProcessReport report = report(name);
        if (report == null) {
            return PageViews.emptyPage("process time", "No run has been started in this process yet.");
        }
        return PageViews.process(report);
    }

    @GetMapping("/api/process")
    @ResponseBody
    public Object json(@RequestParam(value = "name", required = false) String name) {
        WorkflowService.ProcessReport report = report(name);
        if (report == null) {
            return Map.of("ok", false, "error", "no run has been started in this process");
        }
        return report;
    }

    private WorkflowService.ProcessReport report(String name) {
        try {
            String target = name == null || name.isBlank() ? runningName() : name;
            return target == null ? null : workflows.processTime(target);
        } catch (IllegalStateException e) {
            return null;
        }
    }

    private String runningName() {
        for (String candidate : workflows.names()) {
            try {
                workflows.processTime(candidate);
                return candidate;
            } catch (IllegalStateException notRunning) {
                // try the next template; only a started workflow has a timeline
            }
        }
        return null;
    }
}
