package fi.otsonip.agentic.app.web;

import fi.otsonip.agentic.app.report.ReportLinks;
import fi.otsonip.agentic.app.report.ReportStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/** "Where did this feature come from?" answered from the report side of the link. */
@RestController
public class ReportLinksController {

    private final ReportStore reports;
    private final ReportLinks links;

    public ReportLinksController(@Value("${agentic.data-dir:./data}") String dataDir) {
        Path dir = Path.of(dataDir, "reports");
        this.reports = new ReportStore(dir);
        this.links = new ReportLinks(dir);
    }

    @GetMapping("/api/reports/{id}/links")
    public ResponseEntity<Map<String, Object>> list(@PathVariable String id) {
        if (reports.find(id).isEmpty()) {
            return ResponseEntity.status(404).body(Map.of("ok", false, "error", "no report " + id));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("report", id);
        out.put("features", links.list(id));
        return ResponseEntity.ok(out);
    }

    @PostMapping("/api/reports/{id}/links")
    public ResponseEntity<Map<String, Object>> add(@PathVariable String id,
                                                   @RequestBody Map<String, String> body) {
        if (reports.find(id).isEmpty()) {
            return ResponseEntity.status(404).body(Map.of("ok", false, "error", "no report " + id));
        }
        try {
            var features = links.add(id, body.get("feature"));
            return ResponseEntity.ok(Map.of("ok", true, "report", id, "features", features));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("ok", false, "error", e.getMessage()));
        } catch (java.io.IOException e) {
            return ResponseEntity.internalServerError().body(Map.of("ok", false, "error", e.getMessage()));
        }
    }
}
