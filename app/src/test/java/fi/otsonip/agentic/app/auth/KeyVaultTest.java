package fi.otsonip.agentic.app.auth;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KeyVaultTest {

    @TempDir
    Path dir;

    private KeyVault vault() throws Exception {
        return new KeyVault(dir.toString(), "");
    }

    @Test
    void roundTripsAndHidesThePlaintext() throws Exception {
        KeyVault vault = vault();
        String secret = "fixture-not-a-key-0123456789";
        String stored = vault.encrypt("user-1", secret);

        assertEquals(secret, vault.decrypt("user-1", stored));
        assertFalse(stored.contains(secret), "ciphertext must not contain the key");
        assertTrue(stored.startsWith("v1:"));
    }

    @Test
    void bindsCiphertextToTheUser() throws Exception {
        KeyVault vault = vault();
        String stored = vault.encrypt("user-1", "fixture-not-a-key-0123456789");
        // A stolen row cannot be moved to another account: the user id is the associated data.
        assertThrows(IllegalStateException.class, () -> vault.decrypt("user-2", stored));
    }

    @Test
    void rejectsTamperedCiphertext() throws Exception {
        KeyVault vault = vault();
        String stored = vault.encrypt("user-1", "fixture-not-a-key-0123456789");
        String tampered = stored.substring(0, stored.length() - 4) + "AAAA";
        assertThrows(IllegalStateException.class, () -> vault.decrypt("user-1", tampered));
    }

    @Test
    void generatesASecretFileOnlyWhenNeeded() throws Exception {
        KeyVault vault = vault();
        vault.encrypt("user-1", "fixture-not-a-key-0123456789");
        Path secretFile = dir.resolve(".secret");
        assertTrue(Files.exists(secretFile), "a generated key must be persisted, or data becomes unreadable");
    }

    @Test
    void last4IsForDisplayOnly() {
        assertEquals("6789", KeyVault.last4("fixture-not-a-key-0123456789"));
        assertEquals("abc", KeyVault.last4("abc"));
    }
}
