package fi.otsonip.agentic.app.i18n;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.PropertyResourceBundle;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The bundle is the contract: fi and en must carry exactly the same keys, no value may be blank,
 * and every key the code asks for must exist. Without this, a missing translation silently renders
 * the Finnish text in English mode and nobody notices until a user does.
 */
class I18nBundleTest {

    private static PropertyResourceBundle bundle(String suffix) throws IOException {
        String name = "/i18n/messages" + suffix + ".properties";
        try (InputStream in = I18nBundleTest.class.getResourceAsStream(name)) {
            assertTrue(in != null, "bundle not on classpath: " + name);
            return new PropertyResourceBundle(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
    }

    private static Set<String> keys(PropertyResourceBundle bundle) {
        return new TreeSet<>(bundle.keySet());
    }

    @Test
    void bothLanguagesHaveTheSameKeys() throws IOException {
        Set<String> fi = keys(bundle("_fi"));
        Set<String> en = keys(bundle("_en"));

        Set<String> missingInEn = new TreeSet<>(fi);
        missingInEn.removeAll(en);
        Set<String> missingInFi = new TreeSet<>(en);
        missingInFi.removeAll(fi);

        assertEquals(Set.of(), missingInEn, "keys missing from messages_en.properties");
        assertEquals(Set.of(), missingInFi, "keys missing from messages_fi.properties");
        assertTrue(fi.size() > 40, "the bundle should not lose keys silently: " + fi.size());
    }

    @Test
    void noValueIsBlank() throws IOException {
        for (String suffix : new String[]{"_fi", "_en"}) {
            PropertyResourceBundle b = bundle(suffix);
            for (String key : b.keySet()) {
                assertFalse(b.getString(key).isBlank(), "blank value for " + key + " in " + suffix);
            }
        }
    }

    /** The base bundle stays empty on purpose: two sources of truth is how translations drift. */
    @Test
    void baseBundleCarriesNoCopy() throws IOException {
        assertEquals(Set.of(), keys(bundle("")));
    }

    @Test
    void everyKeyUsedInCodeExists() throws IOException {
        Pattern call = Pattern.compile("\\bt(?:Here)?\\(\\s*\"([a-z][a-zA-Z0-9.]+)\"");
        Set<String> used = new LinkedHashSet<>();
        Path root = Path.of("src/main/java");
        assertTrue(Files.isDirectory(root), "run from the app module");
        try (Stream<Path> files = Files.walk(root)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".java")).collect(Collectors.toList())) {
                Matcher m = call.matcher(Files.readString(file, StandardCharsets.UTF_8));
                while (m.find()) {
                    used.add(m.group(1));
                }
            }
        }
        Set<String> available = keys(bundle("_fi"));
        Set<String> unknown = new TreeSet<>(used);
        unknown.removeAll(available);
        assertEquals(Set.of(), unknown, "code asks for keys the bundle does not have");
        assertTrue(used.size() >= 10, "the scan should find the call sites: " + used);
    }
}
