package fi.otsonip.agentic.app.web;

import fi.otsonip.agentic.core.sandbox.SandboxDeps;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The human half of "a dependency request": approve or reject, one request at a time.
 *
 * <p>Approval appends to `sandbox/deps.lock`; it does not install anything. The install is a rebuild,
 * which is a separate, reviewable act — that separation is why a sandbox cannot grow itself.
 */
@RestController
public class SandboxDepsController {

    private final SandboxDeps deps;

    public SandboxDepsController(@Value("${agentic.data-dir:./data}") String dataDir) {
        this.deps = new SandboxDeps(Path.of(dataDir, "sandbox-deps.json"),
                Path.of("sandbox", "deps.lock"));
    }

    @GetMapping("/api/sandbox/deps")
    public Map<String, Object> list() {
        List<Map<String, Object>> items = new ArrayList<>();
        for (SandboxDeps.Request r : deps.all()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", r.id());
            row.put("package", r.packageName());
            row.put("version", r.version());
            row.put("reason", r.reason());
            row.put("requestedBy", r.requestedBy());
            row.put("state", r.state().name().toLowerCase());
            row.put("at", r.at() == null ? null : r.at().toString());
            row.put("decidedBy", r.decidedBy());
            items.add(row);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("items", items);
        out.put("count", items.size());
        out.put("lock", deps.lockLines());
        return out;
    }

    @PostMapping("/api/sandbox/deps/{id}/approve")
    public ResponseEntity<Map<String, Object>> approve(@PathVariable String id) {
        return decide(id, true);
    }

    @PostMapping("/api/sandbox/deps/{id}/reject")
    public ResponseEntity<Map<String, Object>> reject(@PathVariable String id) {
        return decide(id, false);
    }

    private ResponseEntity<Map<String, Object>> decide(String id, boolean approve) {
        try {
            return deps.decide(id, approve, "human")
                    .<ResponseEntity<Map<String, Object>>>map(r -> ResponseEntity.ok(Map.of(
                            "ok", true,
                            "id", r.id(),
                            "state", r.state().name().toLowerCase(),
                            "locked", approve,
                            "note", approve
                                    ? "added to sandbox/deps.lock — the image must be rebuilt to install it"
                                    : "rejected; the lockfile is untouched")))
                    .orElseGet(() -> ResponseEntity.status(404)
                            .body(Map.of("ok", false, "error", "no pending request " + id)));
        } catch (IOException | IllegalArgumentException e) {
            return ResponseEntity.internalServerError().body(Map.of("ok", false, "error", e.getMessage()));
        }
    }
}
