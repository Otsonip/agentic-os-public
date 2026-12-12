package fi.otsonip.agentic.app.report;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The door a report comes through — the same door for a person and for the agent.
 *
 * <p>Two endpoints instead of one because a screenshot is a file and the rest is JSON: mixing both in
 * one call makes every text-only report carry a multipart envelope for nothing, and makes the agent's
 * path (which never has a picture) look like a second-class case. Both write the same record.
 */
@Controller
public class ReportsController {

    private final ReportStore store;
    private final ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());

    public ReportsController(ReportStore store) {
        this.store = store;
    }

    /** A report without a picture: the agent's path, and a human's when the screen says it all. */
    @PostMapping(path = "/api/reports", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public ResponseEntity<Map<String, Object>> create(@RequestBody String body) {
        return storeSafely(body, null);
    }

    /** A report with a screenshot: what the Ctrl+K flow sends. */
    @PostMapping(path = "/api/reports/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseBody
    public ResponseEntity<Map<String, Object>> upload(@RequestParam("meta") String meta,
                                                      @RequestParam(value = "shot", required = false)
                                                      MultipartFile shot) {
        try {
            byte[] bytes = shot == null || shot.isEmpty() ? null : shot.getBytes();
            return storeSafely(meta, bytes);
        } catch (IOException e) {
            return ResponseEntity.badRequest().body(failure(List.of("screenshot could not be read: "
                    + e.getMessage())));
        }
    }

    /**
     * W1.4: the agent's draft, for the dialog to prefill.
     *
     * <p>204 when there is none — the dialog then behaves exactly as before. This endpoint never creates
     * anything: a draft exists only because the model proposed one in this process.
     */
    @GetMapping("/api/reports/draft")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> draft() {
        return store.draft()
                .<ResponseEntity<Map<String, Object>>>map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    /** Summaries for the review page; bodies stay on disk until someone opens one. */
    @GetMapping("/api/reports")
    @ResponseBody
    public Map<String, Object> list() {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Report r : store.list()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", r.id());
            row.put("kind", r.kind());
            row.put("source", r.source());
            row.put("createdAt", r.createdAt() == null ? null : r.createdAt().toString());
            row.put("title", r.title());
            row.put("area", r.area());
            row.put("hasShot", r.shot() != null);
            rows.add(row);
        }
        return Map.of("ok", true, "count", rows.size(), "reports", rows);
    }

    /** One report in full, for the review page and for the check that proves a round trip. */
    @GetMapping("/api/reports/{id}")
    @ResponseBody
    public ResponseEntity<?> one(@org.springframework.web.bind.annotation.PathVariable String id) {
        var found = store.find(id);
        return found.<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.status(404).body(Map.of("ok", false, "error", "no such report")));
    }

    private ResponseEntity<Map<String, Object>> storeSafely(String json, byte[] png) {
        Report draft;
        try {
            draft = mapper.readValue(json, Report.class);
        } catch (IOException e) {
            // JsonProcessingException has the precise line; IOException does not, so one call covers
            // both without pretending to know more than we do.
            String detail = e instanceof com.fasterxml.jackson.core.JsonProcessingException jp
                    ? jp.getOriginalMessage() : e.getMessage();
            return ResponseEntity.badRequest().body(failure(List.of("report is not valid JSON: "
                    + detail)));
        }
        try {
            Report stored = store.save(draft, png);
            // The filing consumed the draft: a prefilled form that keeps coming back after a report
            // exists is a form that files the same thing twice.
            store.clearDraft();
            Map<String, Object> ok = new LinkedHashMap<>();
            ok.put("ok", true);
            ok.put("id", stored.id());
            if (stored.shot() != null) {
                ok.put("shot", stored.shot());
            }
            return ResponseEntity.ok(ok);
        } catch (IllegalArgumentException e) {
            // Every problem at once: a form that reports one error per attempt is a form nobody fills.
            return ResponseEntity.badRequest().body(failure(List.of(e.getMessage().split("; "))));
        }
    }

    private static Map<String, Object> failure(List<String> errors) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("ok", false);
        body.put("errors", errors);
        return body;
    }

    /** Wires the store from the same data directory everything else uses. */
    @Component
    public static class StoreConfig {
        @org.springframework.context.annotation.Bean
        public ReportStore reportStore(@Value("${agentic.data-dir:./data}") String dataDir) {
            return new ReportStore(dataDir);
        }

        @org.springframework.context.annotation.Bean
        public WorkQueue workQueue(@Value("${agentic.data-dir:./data}") String dataDir) {
            return new WorkQueue(dataDir);
        }
    }
}
