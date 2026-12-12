package fi.otsonip.agentic.app.governance;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One JSON line per tool call: who asked, what ran, what the policy said, how long it took.
 *
 * <p>Arguments are digested, not stored. A tool call can carry a file body or a key-shaped string,
 * and an audit log that leaks payloads is a liability rather than a record. The digest is enough to
 * correlate two entries for the same call.
 *
 * <p>Append-only and best effort: never throws, because a failed audit line must not fail a turn
 * the user already paid for.
 */
@Component
public class AuditLog {

    private static final Logger log = LoggerFactory.getLogger(AuditLog.class);

    private final Path file;
    private final ObjectMapper mapper = new ObjectMapper();
    /** Optional ledger: the same call, counted. A write here is best effort — a log never fails a call. */
    private fi.otsonip.agentic.app.state.Db ledger;

    public AuditLog(@Value("${agentic.data-dir:./data}") String dataDir) {
        this.file = Path.of(dataDir, "audit.log");
        // The ledger is attached by whoever owns its lifecycle (see `mirrorTo`): a constructor that opens
        // a database cannot close it, and on Windows a leaked handle keeps the file locked.
    }

    public void mirrorTo(fi.otsonip.agentic.app.state.Db db) {
        this.ledger = db;
    }

    public void record(String user, String sessionId, String agent, String tool, String decision,
                       String reason, boolean ok, long ms, String arguments) {
        record(user, sessionId, agent, tool, decision, reason, "", ok, ms, arguments);
    }

    /** The same record, with the budget that was hit: a reason is for the model, a budget is for the numbers. */
    public void record(String user, String sessionId, String agent, String tool, String decision,
                       String reason, String budget, boolean ok, long ms, String arguments) {
        record(user, sessionId, agent, tool, decision, reason, budget, ok, ms, arguments, "");
    }

    /** The full record: what the policy said, which budget it spent, and what the session had read. */
    public void record(String user, String sessionId, String agent, String tool, String decision,
                       String reason, String budget, boolean ok, long ms, String arguments, String sources) {
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("ts", Instant.now().toString());
        line.put("user", user == null ? "anonymous" : user);
        line.put("session", sessionId);
        line.put("agent", agent);
        line.put("tool", tool);
        line.put("decision", decision);
        line.put("ok", ok);
        line.put("ms", ms);
        line.put("args", digest(arguments));
        if (reason != null && !reason.isBlank()) {
            line.put("reason", reason);
        }
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, mapper.writeValueAsString(line) + System.lineSeparator(),
                    StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException | RuntimeException e) {
            log.warn("audit write failed for {}: {}", tool, e.toString());
        }
        if (ledger != null) {
            try {
                ledger.event("tool.result", user == null ? "anonymous" : user, tool,
                        ok ? "ok" : ("deny".equals(decision) ? "policy" : "fail"), ms,
                        java.util.Map.of("session", String.valueOf(sessionId),
                                "agent", String.valueOf(agent),
                                "budget", budget == null ? "" : budget,
                                "sources", sources == null ? "" : sources),
                        java.util.Map.of("argsBytes", arguments == null ? 0 : arguments.length()),
                        reason);
            } catch (RuntimeException e) {
                log.debug("ledger write skipped: {}", e.toString());
            }
        }
    }

    /**
     * The last {@code limit} records, oldest first, for telemetry and for the agent's own view.
     *
     * <p>A malformed line is skipped rather than fatal: a log that a crash cut in half must still be
     * readable, or the evidence disappears exactly when it is needed.
     */
    public List<Map<String, Object>> read(int limit) {
        if (!Files.exists(file)) {
            return List.of();
        }
        try {
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            int from = Math.max(0, lines.size() - Math.max(0, limit));
            List<Map<String, Object>> out = new java.util.ArrayList<>();
            for (String line : lines.subList(from, lines.size())) {
                if (line.isBlank()) {
                    continue;
                }
                try {
                    out.add(mapper.readValue(line, Map.class));
                } catch (Exception ignored) {
                    // one broken line is not a broken log
                }
            }
            return out;
        } catch (IOException e) {
            log.warn("audit read failed: {}", e.toString());
            return List.of();
        }
    }

    /** {@code sha256:…} of the argument text, so two calls can be matched without logging them. */
    static String digest(String arguments) {
        if (arguments == null || arguments.isBlank()) {
            return "";
        }
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(arguments.getBytes(StandardCharsets.UTF_8));
            return "sha256:" + HexFormat.of().formatHex(hash).substring(0, 16);
        } catch (Exception e) {
            return "unhashed";
        }
    }

    Path file() {
        return file;
    }
}
