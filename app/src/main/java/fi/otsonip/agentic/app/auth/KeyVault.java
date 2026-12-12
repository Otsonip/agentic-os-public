package fi.otsonip.agentic.app.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.EnumSet;
import java.util.Set;

/**
 * AES-256-GCM for per-user API keys.
 *
 * <p>Three properties matter here and nothing else does:
 * <ul>
 *   <li>the key material is never written next to the data it protects, unless it is generated
 *       fresh into {@code data/.secret} with 0600 permissions,</li>
 *   <li>the user id is bound in as associated data, so a ciphertext cannot be moved from one
 *       account to another, and</li>
 *   <li>a tampered value fails loudly instead of decrypting to garbage.</li>
 * </ul>
 *
 * <p>Stored format: {@code v1:<iv-b64>:<ciphertext-b64>}.
 */
@Component
public final class KeyVault {

    private static final Logger log = LoggerFactory.getLogger(KeyVault.class);
    private static final String PREFIX = "v1:";
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    public KeyVault(@Value("${agentic.data-dir:./data}") String dataDir,
                    @Value("${agentic.secret:}") String secret) throws IOException {
        byte[] material = resolveKeyMaterial(Path.of(dataDir), secret);
        this.key = new SecretKeySpec(material, "AES");
    }

    public String encrypt(String userId, String plaintext) {
        if (plaintext == null || plaintext.isBlank()) {
            throw new IllegalArgumentException("nothing to encrypt");
        }
        try {
            byte[] iv = new byte[IV_BYTES];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(aad(userId));
            byte[] ct = cipher.doFinal(plaintext.trim().getBytes(StandardCharsets.UTF_8));
            return PREFIX + b64(iv) + ":" + b64(ct);
        } catch (Exception e) {
            throw new IllegalStateException("encrypt failed", e);
        }
    }

    public String decrypt(String userId, String stored) {
        if (stored == null || stored.isBlank()) {
            return null;
        }
        if (!stored.startsWith(PREFIX)) {
            throw new IllegalArgumentException("unknown ciphertext version");
        }
        try {
            String[] parts = stored.substring(PREFIX.length()).split(":");
            if (parts.length != 2) {
                throw new IllegalArgumentException("malformed ciphertext");
            }
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, Base64.getDecoder().decode(parts[0])));
            cipher.updateAAD(aad(userId));
            return new String(cipher.doFinal(Base64.getDecoder().decode(parts[1])), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("could not decrypt stored key for " + userId
                    + " (wrong AGENTIC_SECRET, or the value was tampered with)", e);
        }
    }

    /** Last four characters, for "which key is this?" without ever sending the key back. */
    public static String last4(String plaintext) {
        if (plaintext == null || plaintext.isBlank()) {
            return null;
        }
        String s = plaintext.trim();
        return s.length() <= 4 ? s : s.substring(s.length() - 4);
    }

    private static byte[] aad(String userId) {
        return ("agentic-os/key/" + userId).getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] resolveKeyMaterial(Path dataDir, String secret) throws IOException {
        if (secret != null && !secret.isBlank()) {
            try {
                byte[] decoded = Base64.getDecoder().decode(secret.trim());
                if (decoded.length == 32) {
                    return decoded;
                }
            } catch (IllegalArgumentException ignored) {
                // not base64: fall through to hashing
            }
            try {
                return MessageDigest.getInstance("SHA-256").digest(secret.getBytes(StandardCharsets.UTF_8));
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }
        Path secretFile = dataDir.resolve(".secret");
        if (Files.exists(secretFile)) {
            byte[] decoded = Base64.getDecoder().decode(Files.readString(secretFile).trim());
            if (decoded.length == 32) {
                return decoded;
            }
            throw new IllegalStateException(secretFile + " does not contain 32 bytes of base64 key material");
        }
        byte[] fresh = new byte[32];
        new SecureRandom().nextBytes(fresh);
        Files.createDirectories(dataDir);
        Files.writeString(secretFile, Base64.getEncoder().encodeToString(fresh));
        restrict(secretFile);
        log.warn("AGENTIC_SECRET was not set — generated {} (0600). Back it up: without it, stored API keys cannot be decrypted.",
                secretFile.toAbsolutePath());
        return fresh;
    }

    private static void restrict(Path file) {
        Set<PosixFilePermission> perms = EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE);
        try {
            Files.setPosixFilePermissions(file, perms);
        } catch (UnsupportedOperationException | IOException ignored) {
            // Windows: ACLs instead of POSIX; the file lives under the app's data dir regardless.
        }
    }

    private static String b64(byte[] bytes) {
        return Base64.getEncoder().encodeToString(bytes);
    }
}
