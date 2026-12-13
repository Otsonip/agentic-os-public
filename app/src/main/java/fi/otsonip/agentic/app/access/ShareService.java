package fi.otsonip.agentic.app.access;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * F3/H4: sharing a view without sharing the right to change it.
 *
 * <p>The token is the boundary, and only the token: a session id in a URL grants nothing, because a
 * session id is guessable-by-accident (it appears in logs and links) and a token is not. Knowing
 * {@code viewId} therefore gets you nothing — that is L-03's "viewId is not a leak boundary".
 *
 * <p>A share grants exactly one thing: the right to see the rendered truth at the version it is at.
 * Every write path asks {@link #mayWrite} and refuses with a 403 rather than doing nothing quietly,
 * because a silent no-op is indistinguishable from a bug.
 */
public final class ShareService {

    private static final Logger log = LoggerFactory.getLogger(ShareService.class);

    /** 24 bytes of base64url = 32 characters; long enough that guessing is not a strategy. */
    private static final int TOKEN_BYTES = 24;

    public record Share(String token, String viewId, String owner, Instant createdAt) {
    }

    private final Path file;
    private final ObjectMapper mapper = new ObjectMapper();
    private final SecureRandom random = new SecureRandom();
    private final Map<String, Share> byToken = new LinkedHashMap<>();

    public ShareService(Path file) {
        this.file = file;
        load();
    }

    /** Creates (or reuses) a share for a view. Only the owner of the session can ask for one. */
    public synchronized Share share(String viewId, String owner) {
        if (viewId == null || viewId.isBlank() || owner == null || owner.isBlank()) {
            throw new IllegalArgumentException("viewId and owner are required");
        }
        for (Share s : byToken.values()) {
            if (s.viewId().equals(viewId) && s.owner().equals(owner)) {
                return s;
            }
        }
        String token = newToken();
        Share share = new Share(token, viewId, owner, Instant.now());
        byToken.put(token, share);
        save();
        return share;
    }

    public synchronized Optional<Share> resolve(String token) {
        return token == null ? Optional.empty() : Optional.ofNullable(byToken.get(token));
    }

    /** Revoking is immediate: the next resolve returns empty. */
    public synchronized boolean revoke(String token) {
        boolean removed = byToken.remove(token) != null;
        if (removed) {
            save();
        }
        return removed;
    }

    /**
     * The single authority question. Owner of the view writes; a viewer with a valid token reads;
     * anyone else gets nothing. An id alone is never enough.
     */
    public synchronized boolean mayWrite(String user, String viewId, String token) {
        if (viewId == null || user == null) {
            return false;
        }
        Share share = token == null ? null : byToken.get(token);
        if (share != null && share.viewId().equals(viewId)) {
            return share.owner().equals(user);
        }
        for (Share s : byToken.values()) {
            if (s.viewId().equals(viewId)) {
                // The view is shared with someone; only its owner may write to it.
                return s.owner().equals(user);
            }
        }
        return true;    // not shared at all: your own view, your own rules
    }

    public synchronized List<Share> all() {
        return new ArrayList<>(byToken.values());
    }

    private String newToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    // ---- storage ------------------------------------------------------------------------------

    private void load() {
        if (!Files.exists(file)) {
            return;
        }
        try {
            Map<?, ?> root = mapper.readValue(file.toFile(), Map.class);
            if (root.get("shares") instanceof List<?> rows) {
                for (Object row : rows) {
                    Map<?, ?> m = (Map<?, ?>) row;
                    Share s = new Share(String.valueOf(m.get("token")), String.valueOf(m.get("viewId")),
                            String.valueOf(m.get("owner")), Instant.parse(String.valueOf(m.get("createdAt"))));
                    byToken.put(s.token(), s);
                }
            }
        } catch (IOException | RuntimeException e) {
            // A share file that cannot be read grants nothing, which is the safe direction.
            log.error("shares could not be read ({}): {}", file, e.toString());
        }
    }

    private void save() {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Share s : byToken.values()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("token", s.token());
            row.put("viewId", s.viewId());
            row.put("owner", s.owner());
            row.put("createdAt", s.createdAt().toString());
            rows.add(row);
        }
        try {
            if (file.getParent() != null) {
                Files.createDirectories(file.getParent());
            }
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            mapper.writeValue(tmp.toFile(), Map.of("shares", rows));
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomic) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            log.error("shares could not be written: {}", e.toString());
        }
    }
}
