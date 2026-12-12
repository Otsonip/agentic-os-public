package fi.otsonip.agentic.app.report;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseBody;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The review side of reporting: a list, one report in full, and the decision to work on it.
 *
 * <p>Deliberately separate from {@link ReportsController}: that one is the API both authors write
 * through, this one is what a person reads. Page routes are plain HTML so the shell (and therefore
 * the palette, and therefore reporting a bug about the reports page) is always there.
 */
@Controller
public class ReportsPageController {

    private final ReportStore reports;
    private final WorkQueue work;

    private final fi.otsonip.agentic.app.state.Db opsDb;
    private final fi.otsonip.agentic.app.auth.CurrentUser currentUser;

    public ReportsPageController(ReportStore reports, WorkQueue work,
                                 fi.otsonip.agentic.app.state.Db opsDb,
                                 fi.otsonip.agentic.app.auth.CurrentUser currentUser) {
        this.opsDb = opsDb;
        this.currentUser = currentUser;
        this.reports = reports;
        this.work = work;
    }

    @GetMapping("/reports")
    public String list(Model model) {
        var all = reports.list();
        int opened = 0;
        var rows = new java.util.ArrayList<Map<String, Object>>();
        for (Report r : all) {
            boolean isOpen = work.forReport(r.id()).isPresent();
            if (isOpen) {
                opened++;
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", r.id());
            row.put("kind", r.kind());
            row.put("title", r.title());
            row.put("source", r.source());
            row.put("area", r.area());
            // A timestamp people can scan, not an ISO string with nanoseconds: the list is read at a
            // glance, and 2026-12-06T12:39:58.065237300Z is not a glance.
            row.put("when", r.createdAt() == null ? "" : WHEN.format(r.createdAt()));
            row.put("shot", r.shot() != null);
            row.put("opened", isOpen);
            rows.add(row);
        }
        model.addAttribute("rows", rows);
        model.addAttribute("summary", all.size() + " report" + (all.size() == 1 ? "" : "s")
                + " · " + opened + " opened as work");
        return "reports";
    }

    private static final java.time.format.DateTimeFormatter WHEN =
            java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
                    .withZone(java.time.ZoneOffset.UTC);

    @GetMapping("/reports/{id}")
    public String one(@PathVariable String id, Model model) {
        var found = reports.find(id).orElse(null);
        if (found == null) {
            return "redirect:/reports";
        }
        model.addAttribute("report", found);
        model.addAttribute("work", work.forReport(id).orElse(null));
        // FR-0038: the other half of "where did this come from" — the feature this request produced.
        model.addAttribute("features", new fi.otsonip.agentic.app.report.ReportLinks(
                reports.directory()).list(id));
        return "report";
    }

    /** The decision, as an action: a page refresh can never open work by itself. */
    @PostMapping("/api/reports/{id}/open")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> open(@PathVariable String id) {
        var found = reports.find(id);
        if (found.isEmpty()) {
            return ResponseEntity.status(404).body(Map.of("ok", false, "error", "no such report"));
        }
        try {
            WorkQueue.Item item = work.open(found.get());
            // FR-0040: the gate is a person, and the wait is measurable — report created to opened as work.
            fi.otsonip.agentic.app.ops.ReviewLedger.opened(opsDb, found.get(),
                    currentUser.username(), java.time.Instant.now());
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("ok", true);
            body.put("id", item.id());
            body.put("brief", item.brief());
            body.put("status", item.status());
            return ResponseEntity.ok(body);
        } catch (IllegalStateException e) {
            return ResponseEntity.status(500).body(Map.of("ok", false, "error", e.getMessage()));
        }
    }

    /** The screenshot, byte for byte; 404 when the report has none. */
    @GetMapping("/api/reports/{id}/shot")
    public ResponseEntity<byte[]> shot(@PathVariable String id) {
        return reports.shot(id)
                .map(bytes -> ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).body(bytes))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }
}
