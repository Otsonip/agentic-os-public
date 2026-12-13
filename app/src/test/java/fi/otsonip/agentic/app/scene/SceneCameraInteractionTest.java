package fi.otsonip.agentic.app.scene;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Camera gesture maths, checked where it lives: in the browser module.
 *
 * <p>The point of testing it this way is the claim it protects — turning the view is a projection
 * change, not a new version. That is only true if the maths is pure and needs nothing from the
 * server, so the test refuses to run it through anything else.
 */
class SceneCameraInteractionTest {

    @Test
    void gesturesArePureMaths() throws Exception {
        Path root = Path.of("..").toAbsolutePath().normalize();
        Path script = root.resolve("tools").resolve("scene-camera-test.mjs");
        assumeTrue(Files.isRegularFile(script), "camera test script missing");

        Process process = null;
        for (String node : nodeCandidates()) {
            try {
                ProcessBuilder pb = new ProcessBuilder(node, script.toString());
                pb.directory(root.toFile());
                process = pb.start();
                break;
            } catch (Exception ignored) {
                // next candidate
            }
        }
        assumeTrue(process != null, "node is not available");

        String out;
        try (InputStream in = process.getInputStream()) {
            out = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        int errors = 0;
        try (InputStream err = process.getErrorStream()) {
            String text = new String(err.readAllBytes(), StandardCharsets.UTF_8);
            if (!text.isBlank()) {
                System.err.println(text);
                errors = 1;
            }
        }
        assertTrue(process.waitFor(60, TimeUnit.SECONDS), "node timed out");
        assertEquals(0, process.exitValue(), "camera maths disagree: " + out);

        var checks = new ObjectMapper().readTree(out).path("checks").asInt(0);
        assertTrue(checks >= 8, "expected the full battery, got " + checks);
    }

    private static List<String> nodeCandidates() {
        List<String> out = new ArrayList<>();
        String env = System.getenv("NODE");
        if (env != null && !env.isBlank()) {
            out.add(env);
        }
        out.add("node");
        out.add("C:/Program Files/nodejs/node.exe");
        String local = System.getenv("LOCALAPPDATA");
        if (local != null) {
            out.add(local + "/hermes/tools/node-26.7.0-win32-x64/node.exe");
        }
        return out;
    }
}
