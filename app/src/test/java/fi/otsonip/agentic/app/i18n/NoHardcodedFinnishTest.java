package fi.otsonip.agentic.app.i18n;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Guard against the slow return of hardcoded copy: a new Finnish string in Java must go through
 * {@link Messages}, not into the code.
 *
 * <p>Comments are stripped before scanning — Finnish comments are fine and often better. The
 * allowlist below is the honest remainder, each entry with the reason it is still there. When a
 * file leaves the list, the list shrinks; it never grows without a reason.
 */
class NoHardcodedFinnishTest {

    private static final Map<String, String> ALLOWED = Map.ofEntries(
            Map.entry("agent/AgentService.java", "model-facing system prompt and tool corrections"),
            Map.entry("decision/DecisionLog.java",
                    "parses the Finnish document format: section headings are anchors, not copy")
    );

    /** Simplistic but sufficient: the scanner only has to see string literals, not parse Java. */
    private static String stripComments(String source) {
        String noBlock = source.replaceAll("(?s)/\\*.*?\\*/", "");
        return noBlock.replaceAll("(?m)//.*$", "");
    }

    @Test
    void noNewFinnishCopyInCode() throws IOException {
        Path appRoot = Path.of("src/main/java/fi/otsonip/agentic/app");
        assertTrue(Files.isDirectory(appRoot), "run from the app module");

        List<String> offenders = new ArrayList<>();
        try (Stream<Path> files = Files.walk(appRoot)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".java")).collect(Collectors.toList())) {
                String rel = appRoot.relativize(file).toString().replace('\\', '/');
                if (ALLOWED.containsKey(rel)) {
                    continue;
                }
                String code = stripComments(Files.readString(file, StandardCharsets.UTF_8));
                if (code.chars().anyMatch(c -> "äöÄÖ".indexOf(c) >= 0)) {
                    offenders.add(rel);
                }
            }
        }

        assertEquals(List.of(), offenders,
                "these files still carry Finnish copy outside the bundles: use Messages");
    }

    /** Keeps the allowlist from rotting: an entry that no longer needs it must be removed. */
    @Test
    void allowlistOnlyListsFilesThatStillNeedIt() throws IOException {
        Path appRoot = Path.of("src/main/java/fi/otsonip/agentic/app");
        Set<String> stale = new TreeSet<>();
        for (String rel : ALLOWED.keySet()) {
            Path file = appRoot.resolve(rel);
            if (!Files.exists(file)) {
                stale.add(rel + " (missing)");
                continue;
            }
            String code = stripComments(Files.readString(file, StandardCharsets.UTF_8));
            if (code.chars().noneMatch(c -> "äöÄÖ".indexOf(c) >= 0)) {
                stale.add(rel + " (no Finnish left)");
            }
        }
        assertEquals(Set.of(), stale, "remove these from ALLOWED");
    }

    /** The bundles are UTF-8: Finnish must carry real ä/ö, English must be readable and complete. */
    @Test
    void bundlesAreReadableUtf8() throws IOException {
        String fi = Files.readString(Path.of("src/main/resources/i18n/messages_fi.properties"),
                StandardCharsets.UTF_8);
        String en = Files.readString(Path.of("src/main/resources/i18n/messages_en.properties"),
                StandardCharsets.UTF_8);

        assertTrue(fi.contains("ä") || fi.contains("ö"), "expected real characters in messages_fi");
        assertTrue(en.contains("What are we doing"), "expected the English copy in messages_en");
        assertFalse(fi.contains("\\u00e4"), "escaped unicode in the bundle: write real UTF-8");
    }
}
