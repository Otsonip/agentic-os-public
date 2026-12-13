package fi.otsonip.agentic.app.web;

import fi.otsonip.agentic.core.egress.EgressGrants;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The human's half of the egress decision: "this sandbox may reach this host for N minutes".
 *
 * <p>The window is capped. An approval that can be granted for a year is a configuration change with
 * better marketing, and the whole point of a time-boxed grant is that forgetting about it is safe.
 *
 * <p>Deliberately not a page yet: the request arrives as a 403 in {@code /network} with the host and the
 * reason, and this endpoint turns a decision into a grant. A button on the page is the next slice.
 */
@RestController
public class EgressController {

    static final int MAX_MINUTES = 240;

    private final EgressGrants grants;

    public EgressController(@Value("${agentic.data-dir:./data}") String dataDir) {
        this.grants = new EgressGrants(Path.of(dataDir, "egress-grants.json"));
    }

    @PostMapping("/api/egress/grant")
    public ResponseEntity<Map<String, Object>> grant(@RequestBody Map<String, Object> body) {
        String host = str(body.get("host"));
        int port = number(body.get("port"), 443);
        int minutes = Math.max(1, Math.min(MAX_MINUTES, number(body.get("minutes"), 15)));
        String sandbox = str(body.get("sandbox"));
        String reason = str(body.get("reason"));

        if (host.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("ok", false, "error", "host is required"));
        }
        try {
            EgressGrants.Grant grant = grants.add(host, port, sandbox, Duration.ofMinutes(minutes), "human",
                    reason);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.put("host", grant.host());
            out.put("port", grant.port());
            out.put("sandbox", grant.sandbox());
            out.put("minutes", minutes);
            out.put("expiresAt", grant.expiresAt().toString());
            out.put("note", "in force immediately; the gateway re-reads the file per decision");
            return ResponseEntity.ok(out);
        } catch (IOException e) {
            return ResponseEntity.internalServerError().body(Map.of("ok", false, "error", e.getMessage()));
        }
    }

    /** Revoking is the other half of approving: a window that cannot be closed early is a trap. */
    @PostMapping("/api/egress/revoke")
    public ResponseEntity<Map<String, Object>> revoke(@RequestBody Map<String, Object> body) {
        String host = str(body.get("host"));
        int port = number(body.get("port"), 443);
        if (host.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("ok", false, "error", "host is required"));
        }
        try {
            int removed = grants.remove(host, port);
            return ResponseEntity.ok(Map.of("ok", true, "removed", removed, "host", host, "port", port));
        } catch (IOException e) {
            return ResponseEntity.internalServerError().body(Map.of("ok", false, "error", e.getMessage()));
        }
    }

    @GetMapping("/api/egress/grants")
    public Map<String, Object> list() {
        List<Map<String, Object>> items = new ArrayList<>();
        java.time.Instant now = java.time.Instant.now();
        for (EgressGrants.Grant g : grants.all()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("host", g.host());
            row.put("port", g.port());
            row.put("sandbox", g.sandbox());
            row.put("grantedBy", g.grantedBy());
            row.put("reason", g.reason());
            row.put("expiresAt", g.expiresAt() == null ? null : g.expiresAt().toString());
            row.put("active", g.activeAt(now));
            items.add(row);
        }
        return Map.of("items", items, "count", items.size(),
                "maxMinutes", MAX_MINUTES);
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o).trim();
    }

    private static int number(Object o, int fallback) {
        if (o instanceof Number n) {
            return n.intValue();
        }
        try {
            return Integer.parseInt(str(o));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
