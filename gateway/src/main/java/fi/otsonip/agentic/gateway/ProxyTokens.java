package fi.otsonip.agentic.gateway;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * One short-lived secret per sandbox, because a proxy port on a Docker network is an open proxy for
 * every container on it.
 *
 * <p>The comparison is constant-time and the token carries no meaning beyond "this sandbox was started
 * by the harness": it is not a credential for anything outside, and it dies with the sandbox's window.
 */
public final class ProxyTokens implements TokenVerifier {

    private record Entry(Instant expiresAt) {
    }

    private final Map<String, Entry> live = new ConcurrentHashMap<>();
    private final SecureRandom random = new SecureRandom();

    /** Issues a secret for a sandbox and returns it — the caller puts it in the container's env. */
    public String issue(Duration ttl) {
        byte[] raw = new byte[24];
        random.nextBytes(raw);
        String secret = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        live.put(secret, new Entry(Instant.now().plus(ttl)));
        return secret;
    }

    /** The sandbox a valid header belongs to, or empty. Header shape: {@code Basic base64(x:secret)}. */
    @Override
    public Optional<String> verify(String header, String sandboxId) {
        if (header == null || !header.startsWith("Basic ")) {
            return Optional.empty();
        }
        String decoded;
        try {
            decoded = new String(Base64.getDecoder().decode(header.substring(6).trim()),
                    StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
        int colon = decoded.indexOf(':');
        if (colon < 0) {
            return Optional.empty();
        }
        String id = decoded.substring(0, colon).trim();
        String secret = decoded.substring(colon + 1).trim();
        if (sandboxId != null && !sandboxId.isBlank() && !sandboxId.equals(id)) {
            return Optional.empty();
        }
        for (Map.Entry<String, Entry> e : live.entrySet()) {
            byte[] a = e.getKey().getBytes(StandardCharsets.UTF_8);
            byte[] b = secret.getBytes(StandardCharsets.UTF_8);
            if (a.length == b.length && MessageDigest.isEqual(a, b)) {
                if (e.getValue().expiresAt().isAfter(Instant.now())) {
                    return Optional.of(id.isEmpty() ? "sandbox" : id);
                }
                live.remove(e.getKey());   // expired: forget it the first time it is presented
                return Optional.empty();
            }
        }
        return Optional.empty();
    }

    /** Revoked when the sandbox exits; a leaked token then buys nothing. */
    public void revoke(String secret) {
        live.remove(secret);
    }

    public int liveCount() {
        live.entrySet().removeIf(e -> e.getValue().expiresAt().isBefore(Instant.now()));
        return live.size();
    }
}
