package fi.otsonip.agentic.app.web;

import fi.otsonip.agentic.app.governance.AuditLog;
import fi.otsonip.agentic.core.telemetry.UsageSummary;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * G5: what has actually been used, read from the audit log the system already writes.
 *
 * <p>No second writer: the audit log is the record, and this endpoint is a view of it. The limit is
 * clamped, because a query parameter must not be able to ask the server to read a year of calls on
 * every request.
 */
@RestController
@RequestMapping("/api/telemetry")
public class TelemetryController {

    private static final int DEFAULT_LIMIT = 1_000;
    private static final int MAX_LIMIT = 100_000;

    private final AuditLog audit;

    public TelemetryController(AuditLog audit) {
        this.audit = audit;
    }

    @GetMapping
    public Map<String, Object> summary(@RequestParam(name = "limit", defaultValue = "1000") int limit) {
        int bounded = Math.max(0, Math.min(limit <= 0 ? DEFAULT_LIMIT : limit, MAX_LIMIT));
        return UsageSummary.of(audit.read(bounded));
    }
}
