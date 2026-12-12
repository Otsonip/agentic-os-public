package fi.otsonip.agentic.gateway;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;

/**
 * One line per attempt, written by the enforcer — never by the caller.
 *
 * <p>Shape is the same as the broker's integration audit, so the two can be read as one story:
 * {@code ts · kind · actor · target · verdict · reason · bytes · ms}.
 */
public final class EgressAudit {

    private final Path file;

    public EgressAudit(Path file) {
        this.file = file;
    }

    public synchronized void line(String actor, String target, boolean allowed, String reason,
                                   long bytes, long ms) {
        line("egress", actor, target, allowed, reason, bytes, ms);
    }

    /** The kind names the enforcer: egress (a tunnelled connection) or dns (a resolved name). */
    public synchronized void line(String kind, String actor, String target, boolean allowed, String reason,
                                   long bytes, long ms) {
        String row = Instant.now() + " kind=" + clean(kind) + " actor=" + clean(actor) + " target=" + clean(target)
                + " verdict=" + (allowed ? "allow" : "deny") + " reason=\"" + clean(reason) + "\""
                + " bytes=" + bytes + " ms=" + ms + System.lineSeparator();
        try {
            if (file.getParent() != null) {
                Files.createDirectories(file.getParent());
            }
            Files.writeString(file, row, StandardCharsets.UTF_8, StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND);
        } catch (IOException e) {
            // An audit that cannot be written is a fact worth seeing, not a reason to drop the request.
            System.err.println("gateway: audit write failed: " + e.getMessage() + " | " + row.trim());
        }
    }

    private static String clean(String s) {
        if (s == null) {
            return "-";
        }
        return s.replace('\r', ' ').replace('\n', ' ').replace('"', '\'');
    }
}
