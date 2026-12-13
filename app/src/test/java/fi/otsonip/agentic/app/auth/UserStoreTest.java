package fi.otsonip.agentic.app.auth;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UserStoreTest {

    @TempDir
    Path dir;

    private final PasswordEncoder encoder = new BCryptPasswordEncoder(4);

    private UserStore store() {
        return new UserStore(dir.toString(), encoder);
    }

    @Test
    void keepsUsersAcrossRestarts() throws Exception {
        UserStore store = store();
        UserStore.User created = store.create("Juho", "salasana12345", "Juho P", UserStore.ROLE_ADMIN);
        assertEquals("Juho", created.username());
        assertTrue(created.passwordHash().startsWith("$2"));

        UserStore reloaded = store(); // fresh instance, same directory
        UserStore.User found = reloaded.byUsername("juho").orElseThrow();
        assertEquals(created.id(), found.id());
        assertEquals(UserStore.ROLE_ADMIN, found.role());
        // The hash is what matters: the plain password must never be recoverable from the file.
        assertTrue(encoder.matches("salasana12345", found.passwordHash()));
        assertFalse(Files.readString(dir.resolve("users.json")).contains("salasana12345"));
    }

    @Test
    void rejectsDuplicateUsernamesRegardlessOfCase() {
        UserStore store = store();
        store.create("juho", "salasana12345", null, UserStore.ROLE_USER);
        assertThrows(IllegalArgumentException.class,
                () -> store.create("JUHO", "toinensalasana", null, UserStore.ROLE_USER));
    }

    @Test
    void settingsAndUsageArePersistedPerUser() {
        UserStore store = store();
        UserStore.User a = store.create("a", "salasana12345", null, UserStore.ROLE_USER);
        UserStore.User b = store.create("b", "salasana12345", null, UserStore.ROLE_USER);

        store.saveSettings(new UserStore.Settings(a.id(), "FIXED_FREE", "m/x:free",
                "v1:iv:ct", "abcd", "2026-12-01T00:00:00Z", 0, 0, null));
        store.recordUsage(a.id(), 120, 2);

        UserStore reloaded = store();
        UserStore.Settings sa = reloaded.settings(a.id());
        assertEquals("FIXED_FREE", sa.mode());
        assertEquals("m/x:free", sa.modelId());
        assertEquals("abcd", sa.keyLast4());
        assertEquals(2, sa.turns());
        assertEquals(120, sa.tokensUsed());

        // b must not see a's key
        UserStore.Settings sb = reloaded.settings(b.id());
        assertEquals(null, sb.keyCiphertext());
        assertEquals("AUTO", sb.mode());
    }

    @Test
    void devUserIsCreatedOnce() {
        UserStore store = store();
        UserStore.User first = store.ensureDev();
        UserStore.User second = store.ensureDev();
        assertEquals(first.id(), second.id());
        assertEquals(UserStore.ROLE_ADMIN, first.role());
        assertEquals(1, store.count());
    }

    @Test
    void corruptFileIsMovedAsideInsteadOfCrashing() throws Exception {
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("users.json"), "{ this is not json");
        UserStore store = store();
        assertEquals(0, store.count());
        try (var files = Files.list(dir)) {
            assertTrue(files.anyMatch(p -> p.getFileName().toString().startsWith("users.corrupt-")));
        }
        // and the store still works afterwards
        store.create("uusi", "salasana12345", null, UserStore.ROLE_USER);
        assertNotNull(store.byUsername("uusi").orElse(null));
    }
}
