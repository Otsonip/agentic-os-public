package fi.otsonip.agentic.app.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;

/**
 * Reads one value from a local {@code .env} file.
 *
 * <p>Spring does not read {@code .env}, and making every run pass {@code -Dagentic.api-key=...}
 * means the key ends up in shell history and in the process list. A project-local {@code .env} is
 * the smallest thing that works: the file is gitignored, the key never appears on a command line,
 * and {@code java -jar app.jar} finds it on its own.
 *
 * <p>Deliberately tiny: {@code NAME=value} lines, optional quotes, {@code #} comments, CRLF. No
 * interpolation, no export syntax, no surprises. A missing or unreadable file is not an error — it
 * means "no key here", and the caller keeps whatever it already had.
 */
public final class DotEnv {

    /** Re-read at most once per second of mtime change; the file is small but read on every boot path. */
    private static volatile String cachedPath = "";
    private static volatile Instant cachedModified = Instant.EPOCH;
    private static volatile String cachedName = "";
    private static volatile String cachedValue = "";

    private DotEnv() {
    }

    /** The value of {@code name}, or an empty string when the file or name is absent. */
    public static String value(String file, String name) {
        if (file == null || file.isBlank() || name == null || name.isBlank()) {
            return "";
        }
        Path path = Path.of(file);
        if (!Files.isRegularFile(path)) {
            return "";
        }
        try {
            Instant modified = Files.getLastModifiedTime(path).toInstant();
            if (file.equals(cachedPath) && name.equals(cachedName) && modified.equals(cachedModified)) {
                return cachedValue;
            }
            String found = parse(Files.readString(path, StandardCharsets.UTF_8), name);
            cachedPath = file;
            cachedName = name;
            cachedModified = modified;
            cachedValue = found;
            return found;
        } catch (IOException e) {
            return "";
        }
    }

    static String parse(String content, String name) {
        for (String raw : content.split("\\R")) {
            String line = raw.strip();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            if (line.startsWith("export ")) {
                line = line.substring("export ".length()).strip();
            }
            int eq = line.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            if (!line.substring(0, eq).strip().equals(name)) {
                continue;
            }
            String value = line.substring(eq + 1).strip();
            if (value.length() >= 2 && (value.startsWith("\"") && value.endsWith("\"")
                    || value.startsWith("'") && value.endsWith("'"))) {
                value = value.substring(1, value.length() - 1);
            }
            return value.strip();
        }
        return "";
    }
}
