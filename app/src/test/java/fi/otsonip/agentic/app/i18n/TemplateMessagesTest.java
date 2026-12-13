package fi.otsonip.agentic.app.i18n;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.PropertyResourceBundle;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Templates ask for message keys with {@code #{...}}; Thymeleaf would render a missing key as
 * {@code ??key_en??} inside the page, which is easy to miss and impossible to catch by reading.
 * This scans every template and fails on any key the bundle does not know.
 */
class TemplateMessagesTest {

    private static final Pattern KEY = Pattern.compile("#\\{([a-zA-Z][a-zA-Z0-9._-]*)");

    private static Set<String> bundleKeys() throws IOException {
        try (InputStream in = TemplateMessagesTest.class.getResourceAsStream("/i18n/messages_fi.properties")) {
            assertTrue(in != null, "messages_fi.properties missing");
            return new TreeSet<>(new PropertyResourceBundle(
                    new InputStreamReader(in, StandardCharsets.UTF_8)).keySet());
        }
    }

    private static List<Path> templates() throws IOException {
        Path dir = Path.of("src/main/resources/templates");
        assertTrue(Files.isDirectory(dir), "run from the app module");
        try (Stream<Path> files = Files.list(dir)) {
            return files.filter(p -> p.toString().endsWith(".html")).collect(Collectors.toList());
        }
    }

    @Test
    void everyTemplateKeyExists() throws IOException {
        Set<String> available = bundleKeys();
        List<String> problems = new ArrayList<>();

        for (Path file : templates()) {
            Matcher m = KEY.matcher(Files.readString(file, StandardCharsets.UTF_8));
            while (m.find()) {
                if (!available.contains(m.group(1))) {
                    problems.add(file.getFileName() + " → " + m.group(1));
                }
            }
        }

        assertEquals(List.of(), problems, "templates reference keys the bundle does not have");
    }

    /** A page without lang attributes is a page that tells screen readers the wrong language. */
    @Test
    void everyPageDeclaresItsLanguage() throws IOException {
        List<String> missing = new ArrayList<>();
        for (Path file : templates()) {
            String html = Files.readString(file, StandardCharsets.UTF_8);
            boolean declares = html.contains("th:lang=") && html.contains("lang=\"en\"");
            if (!declares) {
                missing.add(file.getFileName().toString());
            }
        }
        assertEquals(List.of(), missing, "add lang=\"en\" th:lang=\"${#locale.language}\" to <html>");
    }

    /** Shell pages must offer the switch, or a non-Finnish user has no way in. */
    @Test
    void theSwitchIsReachableFromEveryShellPage() throws IOException {
        Set<String> withSwitch = new LinkedHashSet<>();
        for (Path file : templates()) {
            String html = Files.readString(file, StandardCharsets.UTF_8);
            if (html.contains("@{/lang}")) {
                withSwitch.add(file.getFileName().toString());
            }
        }

        assertTrue(withSwitch.contains("shell.html"), "the OS bar carries the switch");
        assertTrue(withSwitch.contains("login.html"), "the login page needs it before sign-in: " + withSwitch);
        assertTrue(withSwitch.contains("signup.html"), "the signup page needs it too: " + withSwitch);
    }

    /**
     * The palette must live inside the fragment that pages include.
     *
     * <p>Thymeleaf copies only the fragment: anything after it is silently dropped, which turns
     * "Ctrl+K opens the search" into a button that does nothing. That bug already happened once, so
     * it is pinned here.
     */
    @Test
    void theFragmentCarriesThePaletteAndItsScript() throws IOException {
        // Normalise line endings: the file is CRLF on Windows and this assertion is about order,
        // not about which of the two the working copy happens to have.
        String shell = Files.readString(Path.of("src/main/resources/templates/shell.html"),
                StandardCharsets.UTF_8).replace("\r\n", "\n");

        int fragment = shell.indexOf("th:fragment=\"bar(active)\"");
        int palette = shell.indexOf("id=\"palette\"");
        int openPalette = shell.indexOf("window.openPalette = function");
        int wrapperClose = shell.lastIndexOf("</div>\n</body>");

        assertTrue(fragment >= 0, "the bar fragment must exist");
        assertTrue(palette > fragment, "the palette markup must be inside the fragment");
        assertTrue(openPalette > fragment, "openPalette() must be inside the fragment");
        assertTrue(wrapperClose > palette && wrapperClose > openPalette,
                "the fragment wrapper must close after the palette and its script");
    }
}
