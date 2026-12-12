package fi.otsonip.agentic.gateway;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.Optional;

/** What the proxy needs from a token store: "whose is this header, if anyone's". */
public interface TokenVerifier {

    Optional<String> verify(String header, String sandboxId);

    /** One fixed secret, compared in constant time — for a spike, never for production. */
    static TokenVerifier fixed(String secret) {
        return (header, sandboxId) -> {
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
            byte[] a = decoded.substring(colon + 1).trim().getBytes(StandardCharsets.UTF_8);
            byte[] b = secret.getBytes(StandardCharsets.UTF_8);
            if (a.length != b.length || !MessageDigest.isEqual(a, b)) {
                return Optional.empty();
            }
            return Optional.of(id.isEmpty() ? "sandbox" : id);
        };
    }
}
