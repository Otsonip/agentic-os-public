package fi.otsonip.agentic.app.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Users and their per-user settings, in one JSON file with atomic writes.
 *
 * <p>Deliberately not a database: the whole point of this file is that a user identity and an
 * encrypted API key survive a restart, and that is one small, inspectable document. Anything more
 * (migrations, pools, schemas) buys nothing until there is more than one node.
 *
 * <p>Every write goes to a temp file and is moved into place with {@code ATOMIC_MOVE}, so a crash
 * can never leave a half-written user list behind. Reads are served from memory and refreshed by
 * mtime, which keeps the hot path lock-free for the session lookup.
 */
@Component
public final class UserStore {

    private static final Logger log = LoggerFactory.getLogger(UserStore.class);

    public static final String ROLE_ADMIN = "ADMIN";
    public static final String ROLE_USER = "USER";

    /** A person. {@code passwordHash} is BCrypt; it never leaves this class except to the encoder. */
    public record User(String id, String username, String displayName, String passwordHash,
                       String role, String createdAt, boolean disabled) {
        public boolean admin() {
            return ROLE_ADMIN.equals(role);
        }
    }

    /** Per-user preferences. The API key is stored encrypted (see {@link KeyVault}). */
    public record Settings(String userId, String mode, String modelId, String keyCiphertext,
                           String keyLast4, String keyUpdatedAt, long tokensUsed, long turns,
                           String language) {

        public static Settings defaults(String userId) {
            return new Settings(userId, "AUTO", null, null, null, null, 0, 0, null);
        }

        /** Null means "never chosen": fall back to the browser, then Finnish. */
        public Settings withLanguage(String tag) {
            return new Settings(userId, mode, modelId, keyCiphertext, keyLast4, keyUpdatedAt,
                    tokensUsed, turns, tag);
        }
    }

    private record Data(List<User> users, Map<String, Settings> settings) {
        static Data empty() {
            return new Data(new ArrayList<>(), new LinkedHashMap<>());
        }
    }

    private final Path file;
    private final ObjectMapper mapper = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    private final PasswordEncoder encoder;
    private final ReentrantLock lock = new ReentrantLock();

    private volatile Data data = Data.empty();
    private volatile long loadedMtime = -1;

    public UserStore(@Value("${agentic.data-dir:./data}") String dataDir, PasswordEncoder encoder) {
        this.file = Path.of(dataDir, "users.json");
        this.encoder = encoder;
        loadIfChanged();
    }

    // ------------------------------------------------------------------ reads

    public Optional<User> byUsername(String username) {
        String key = normalize(username);
        refresh();
        synchronized (data) {
            return data.users().stream().filter(u -> normalize(u.username()).equals(key)).findFirst();
        }
    }

    public Optional<User> byId(String id) {
        refresh();
        synchronized (data) {
            return data.users().stream().filter(u -> u.id().equals(id)).findFirst();
        }
    }

    public long count() {
        refresh();
        synchronized (data) {
            return data.users().size();
        }
    }

    public List<User> all() {
        refresh();
        synchronized (data) {
            return List.copyOf(data.users());
        }
    }

    public Settings settings(String userId) {
        refresh();
        synchronized (data) {
            return data.settings().getOrDefault(userId, Settings.defaults(userId));
        }
    }

    /** Same, addressed by the name the user actually logs in with. */
    public Settings settingsFor(String username) {
        return byUsername(username).map(u -> settings(u.id())).orElseGet(() -> Settings.defaults(username));
    }

    /** Language choice lives with the other per-user preferences, so it survives a new device. */
    public void setLanguage(String username, String tag) {
        byUsername(username).ifPresent(u -> saveSettings(settings(u.id()).withLanguage(tag)));
    }

    // ------------------------------------------------------------------ writes

    public User create(String username, String password, String displayName, String role) {
        String name = normalize(username);
        lock.lock();
        try {
            refreshLocked();
            for (User u : data.users()) {
                if (normalize(u.username()).equals(name)) {
                    throw new IllegalArgumentException("that username is already taken");
                }
            }
            User user = new User(UUID.randomUUID().toString(), username.trim(),
                    displayName == null || displayName.isBlank() ? username.trim() : displayName.trim(),
                    encoder.encode(password), role, Instant.now().toString(), false);
            List<User> users = new ArrayList<>(data.users());
            users.add(user);
            Map<String, Settings> settings = new LinkedHashMap<>(data.settings());
            settings.put(user.id(), Settings.defaults(user.id()));
            data = new Data(users, settings);
            persist();
            log.info("user created: {} ({})", user.username(), user.role());
            return user;
        } finally {
            lock.unlock();
        }
    }

    public Settings saveSettings(Settings next) {
        lock.lock();
        try {
            refreshLocked();
            Map<String, Settings> settings = new LinkedHashMap<>(data.settings());
            settings.put(next.userId(), next);
            data = new Data(data.users(), settings);
            persist();
            return next;
        } finally {
            lock.unlock();
        }
    }

    public void recordUsage(String userId, long tokens, long turns) {
        lock.lock();
        try {
            refreshLocked();
            Settings current = data.settings().getOrDefault(userId, Settings.defaults(userId));
            saveSettingsLocked(new Settings(userId, current.mode(), current.modelId(), current.keyCiphertext(),
                    current.keyLast4(), current.keyUpdatedAt(),
                    current.tokensUsed() + Math.max(0, tokens), current.turns() + Math.max(0, turns),
                    current.language()));
        } finally {
            lock.unlock();
        }
    }

    /** The dev user exists exactly once, with an unguessable password. */
    public User ensureDev() {
        return byUsername("dev").orElseGet(() -> create("dev",
                UUID.randomUUID() + UUID.randomUUID().toString(), "Dev", ROLE_ADMIN));
    }

    // ------------------------------------------------------------------ internals

    private void saveSettingsLocked(Settings next) {
        Map<String, Settings> settings = new LinkedHashMap<>(data.settings());
        settings.put(next.userId(), next);
        data = new Data(data.users(), settings);
        persist();
    }

    private void persist() {
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling("users.json.tmp");
            mapper.writeValue(tmp.toFile(), data);
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicFailed) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
            loadedMtime = Files.getLastModifiedTime(file).toMillis();
        } catch (IOException e) {
            throw new UncheckedIOException("could not persist " + file, e);
        }
    }

    private void loadIfChanged() {
        lock.lock();
        try {
            refreshLocked();
        } finally {
            lock.unlock();
        }
    }

    private void refresh() {
        if (!Files.exists(file)) {
            return;
        }
        try {
            long mtime = Files.getLastModifiedTime(file).toMillis();
            if (mtime == loadedMtime) {
                return;
            }
        } catch (IOException ignored) {
            return;
        }
        lock.lock();
        try {
            refreshLocked();
        } finally {
            lock.unlock();
        }
    }

    private void refreshLocked() {
        if (!Files.exists(file)) {
            data = Data.empty();
            return;
        }
        try {
            long mtime = Files.getLastModifiedTime(file).toMillis();
            if (mtime == loadedMtime) {
                return;
            }
            Data loaded = mapper.readValue(file.toFile(), Data.class);
            if (loaded == null) {
                loaded = Data.empty();
            }
            data = new Data(loaded.users() == null ? new ArrayList<>() : new ArrayList<>(loaded.users()),
                    loaded.settings() == null ? new LinkedHashMap<>() : new LinkedHashMap<>(loaded.settings()));
            loadedMtime = mtime;
        } catch (IOException e) {
            // A corrupt file must not take the whole app down, but it must not be silently ignored
            // either: move it aside so the next write starts clean and the loss is visible on disk.
            Path aside = file.resolveSibling("users.corrupt-" + System.currentTimeMillis() + ".json");
            try {
                Files.move(file, aside, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException ignored) {
                // fall through: keep last good in-memory state
            }
            log.error("users.json was unreadable ({}), moved to {} — starting from the last known state",
                    e.getMessage(), aside.getFileName());
        }
    }

    private static String normalize(String username) {
        return username == null ? "" : username.trim().toLowerCase();
    }
}
