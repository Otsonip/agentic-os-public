package fi.otsonip.agentic.app.docs;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A screenshot is evidence only while its hash matches the file. The manifest is the claim, the PNG is the
 * thing, and this test is the only place where the two are compared without a browser.
 */
class AssetManifestTest {

    private static final Path ASSETS = Path.of("..", "docs", "manual", "en", "assets");

    @Test
    void everyManifestEntryMatchesItsFile() throws Exception {
        Path manifest = ASSETS.resolve("manifest.json");
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.isRegularFile(manifest), "no manifest yet");

        JsonNode root = new ObjectMapper().readTree(manifest.toFile());
        List<String> broken = new ArrayList<>();
        int checked = 0;

        for (var it = root.fields(); it.hasNext(); ) {
            var entry = it.next();
            checked++;
            Path file = ASSETS.resolve(entry.getKey());
            if (!Files.isRegularFile(file)) {
                broken.add(entry.getKey() + " is named but missing");
                continue;
            }
            String want = entry.getValue().path("sha256").asText("");
            String got = sha256(file);
            if (!got.equalsIgnoreCase(want)) {
                broken.add(entry.getKey() + ": hash " + got.substring(0, 8) + " != " + want.substring(0, Math.min(8, want.length())));
            }
            if (entry.getValue().path("expect").asText("").isBlank()) {
                broken.add(entry.getKey() + " has no claim");
            }
        }

        assertTrue(checked >= 10, "the manifest was read: " + checked + " entries");
        assertTrue(broken.isEmpty(), "screenshots out of date or unclaimed: " + broken);
    }

    @Test
    void aScenarioNamesAFileThatThePipelineCanWrite() throws Exception {
        Path scenarios = ASSETS.resolve("scenarios.json");
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.isRegularFile(scenarios), "no scenarios yet");

        var root = new ObjectMapper().readTree(scenarios.toFile()).path("scenarios");
        List<String> problems = new ArrayList<>();
        for (JsonNode s : root) {
            for (String f : List.of("fr", "area", "url", "expect", "file")) {
                if (s.path(f).asText("").isBlank()) {
                    problems.add(s.path("url").asText("?") + ": missing " + f);
                }
            }
            String file = s.path("file").asText("");
            if (!file.startsWith(s.path("area").asText("?") + "/")) {
                problems.add(file + " is not under its area folder");
            }
        }
        assertTrue(problems.isEmpty(), problems.toString());
    }

    private static String sha256(Path file) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        return HexFormat.of().formatHex(md.digest(Files.readAllBytes(file)));
    }
}
