package fi.otsonip.agentic.core.egress;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Time-boxed exceptions to the allowlist: one host, one sandbox, one window.
 *
 * <p>An approval that writes a permanent rule is not an approval, it is a configuration change nobody
 * will revisit. A grant says <i>this sandbox may reach this host for the next N minutes</i>; when the
 * window closes the rule is gone without anyone remembering to delete it.
 *
 * <p>The file is re-read when its mtime changes, so a gateway process picks up a decision without a
 * restart — and a grant made in one process is not a secret second truth.
 */
public final class EgressGrants {

    /** One exception, as written to disk. */
    public record Grant(String host, int port, String sandbox, String grantedBy, Instant expiresAt,
                        String reason) {

        public boolean activeAt(Instant now) {
            return expiresAt != null && expiresAt.isAfter(now);
        }

        public EgressPolicy.Rule asRule() {
            return new EgressPolicy.Rule("grant:" + (sandbox == null ? "any" : sandbox), host, port,
                    reason == null ? "" : reason, "sandbox");
        }
    }

    private final Path file;
    private final ObjectMapper mapper = new ObjectMapper();
    private List<Grant> grants = List.of();
    private long seenStamp = Long.MIN_VALUE;

    public EgressGrants(Path file) {
        this.file = file;
    }

    /** Adds a grant and writes the file atomically; the previous contents are kept. */
    public synchronized Grant add(String host, int port, String sandbox, Duration ttl, String by,
                                  String reason) throws IOException {
        refresh();
        Grant grant = new Grant(host, port, sandbox, by == null ? "human" : by,
                Instant.now().plus(ttl == null ? Duration.ofMinutes(15) : ttl), reason);
        List<Grant> next = new ArrayList<>(grants);
        next.add(grant);
        grants = List.copyOf(next);
        write();
        return grant;
    }

    /**
     * Removes every grant for this destination. Approval that cannot be taken back is not a decision,
     * it is a mistake with a timestamp — so revoking is one call, not a file edit.
     */
    public synchronized int remove(String host, int port) throws IOException {
        refresh();
        List<Grant> next = new ArrayList<>();
        int removed = 0;
        for (Grant g : grants) {
            if (g.host().equalsIgnoreCase(host) && g.port() == port) {
                removed++;
            } else {
                next.add(g);
            }
        }
        if (removed > 0) {
            grants = List.copyOf(next);
            write();
        }
        return removed;
    }

    /** The rules currently in force, expired ones dropped. */
    public synchronized List<EgressPolicy.Rule> activeRules() {
        refresh();
        Instant now = Instant.now();
        List<EgressPolicy.Rule> rules = new ArrayList<>();
        for (Grant g : grants) {
            if (g.activeAt(now)) {
                rules.add(g.asRule());
            }
        }
        return rules;
    }

    public synchronized List<Grant> all() {
        refresh();
        return grants;
    }

    /** Re-reads the file when it changed on disk. Called on every decision, so it must be cheap. */
    private void refresh() {
        if (!Files.isRegularFile(file)) {
            grants = List.of();
            return;
        }
        try {
            long stamp = Files.getLastModifiedTime(file).toMillis();
            if (stamp == seenStamp) {
                return;
            }
            JsonNode root = mapper.readTree(Files.readString(file, StandardCharsets.UTF_8));
            List<Grant> read = new ArrayList<>();
            for (JsonNode n : root.path("grants")) {
                Instant expires = parse(n.path("expiresAt").asText(""));
                if (expires == null) {
                    continue;   // a grant without an end is not a grant
                }
                read.add(new Grant(n.path("host").asText(""), n.path("port").asInt(443),
                        n.path("sandbox").asText(""), n.path("grantedBy").asText(""),
                        expires, n.path("reason").asText("")));
            }
            grants = List.copyOf(read);
            seenStamp = stamp;
        } catch (IOException | RuntimeException e) {
            // A broken grants file must not open anything: keep the last known set.
        }
    }

    private void write() throws IOException {
        ObjectNode root = mapper.createObjectNode();
        var array = root.putArray("grants");
        for (Grant g : grants) {
            ObjectNode n = array.addObject();
            n.put("host", g.host());
            n.put("port", g.port());
            n.put("sandbox", g.sandbox() == null ? "" : g.sandbox());
            n.put("grantedBy", g.grantedBy());
            n.put("expiresAt", g.expiresAt() == null ? "" : g.expiresAt().toString());
            n.put("reason", g.reason() == null ? "" : g.reason());
        }
        if (file.getParent() != null) {
            Files.createDirectories(file.getParent());
        }
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(tmp, mapper.writerWithDefaultPrettyPrinter().writeValueAsString(root),
                StandardCharsets.UTF_8);
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        seenStamp = Files.getLastModifiedTime(file).toMillis();
    }

    private static Instant parse(String s) {
        try {
            return s == null || s.isBlank() ? null : Instant.parse(s.trim());
        } catch (RuntimeException e) {
            return null;
        }
    }
}
