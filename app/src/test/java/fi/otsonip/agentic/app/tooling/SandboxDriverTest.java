package fi.otsonip.agentic.app.tooling;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * G4: the sandbox gate, tested the way a gate has to be — by watching it refuse.
 *
 * <p>The script derives its root from its own location, so each test gets a copy in its own tree:
 * {@code <tmp>/tools/sandbox.sh} + {@code <tmp>/sandbox/}. That is also why the fixtures are
 * written by the test rather than committed: a prototype with no claim in it is the thing this
 * gate exists to reject, and the repository should not contain one.
 */
class SandboxDriverTest {

    @TempDir
    Path root;

    private Path sandbox;

    private static String bash() {
        String env = System.getenv("BASH");
        // Git's bash before whatever "bash" resolves to: on Windows that is often WSL's, which
        // cannot see C: paths and reports a perfectly good script as missing.
        List<String> candidates = java.util.Arrays.asList(env,
                "C:/Program Files/Git/bin/bash.exe", "C:/Program Files/Git/usr/bin/bash.exe",
                "bash", "/usr/bin/bash");
        for (String candidate : candidates) {
            if (candidate == null || candidate.isBlank()) {
                continue;
            }
            try {
                Process p = new ProcessBuilder(candidate, "-c", "exit 0").start();
                if (p.waitFor(5, TimeUnit.SECONDS) && p.exitValue() == 0) {
                    return candidate;
                }
            } catch (IOException | InterruptedException ignored) {
                // try the next candidate
            }
        }
        throw new IllegalStateException("no bash found — set BASH");
    }

    private record Result(int code, String out, String err) {
    }

    private Result run(String... args) throws Exception {
        ProcessBuilder pb = new ProcessBuilder();
        List<String> command = new java.util.ArrayList<>();
        command.add(bash());
        // MSYS bash drops backslashes from a Windows path, so hand it forward slashes.
        // The repository's own driver, pointed at this test's tree: no copy, no path translation.
        command.add(Path.of("..", "tools", "sandbox.sh").toAbsolutePath().toString().replace("\\", "/"));
        command.addAll(List.of(args));
        pb.command(command);
        pb.directory(root.toFile());
        pb.environment().put("SANDBOX_ROOT", sandbox.toAbsolutePath().toString().replace("\\", "/"));
        Process p = pb.start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String err = new String(p.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(p.waitFor(30, TimeUnit.SECONDS), "the driver must not hang");
        return new Result(p.exitValue(), out, err);
    }

    @BeforeEach
    void freshSandbox() throws Exception {
        sandbox = root.resolve("sandbox");
        Files.createDirectories(sandbox);
    }

    private void manifest(String name, LocalDate created, String extra) throws Exception {
        Path dir = sandbox.resolve(name);
        Files.createDirectories(dir);
        String body = "# " + name + "\n\n**Created:** " + created + "\n**Owner:** juho\n\n"
                + "## What it proves\n\nclaim\n\n## How to run it\n\ncommands\n\n"
                + "## What adoption would touch\n\nlist\n\n## What is lost\n\nsomething\n\n" + extra;
        Files.writeString(dir.resolve("manifest.md"), body, StandardCharsets.UTF_8);
    }

    @Test
    void aFreshScaffoldPassesItsOwnCheck() throws Exception {
        Result created = run("new", "proof-a");
        assertEquals(0, created.code(), created.err());
        assertTrue(Files.exists(sandbox.resolve("proof-a/manifest.md")));

        Result check = run("check", "proof-a");
        assertEquals(0, check.code(), check.err());
        assertTrue(check.out().contains("OK: sandbox/proof-a"), check.out());
    }

    @Test
    void anOldPrototypeIsRefusedBecauseItsDecisionIsOverdue() throws Exception {
        manifest("stale", LocalDate.now().minusDays(30), "");

        Result check = run("check", "stale");

        assertNotEquals(0, check.code());
        assertTrue(check.err().contains("expired"), check.err());
    }

    @Test
    void aPrototypeWithoutAManifestIsJustAScratchFile() throws Exception {
        Files.createDirectories(sandbox.resolve("scratch"));

        Result check = run("check", "scratch");

        assertNotEquals(0, check.code());
        assertTrue(check.err().contains("no manifest"), check.err());
    }

    @Test
    void aManifestThatDoesNotAnswerTheFourQuestionsIsRefused() throws Exception {
        Path dir = sandbox.resolve("hollow");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("manifest.md"),
                "# hollow\n\n**Created:** " + LocalDate.now() + "\n\n## What it proves\n\nclaim\n",
                StandardCharsets.UTF_8);

        Result check = run("check", "hollow");

        assertNotEquals(0, check.code());
        assertTrue(check.err().contains("What adoption would touch"), check.err());
    }

    @Test
    void aPrototypeThatReachesIntoProductionIsRefused() throws Exception {
        manifest("leaky", LocalDate.now(), "");
        Files.writeString(sandbox.resolve("leaky/Leaky.java"),
                "import fi.otsonip.agentic.app.agent.AgentService;\nclass Leaky {}\n",
                StandardCharsets.UTF_8);

        Result check = run("check", "leaky");

        assertNotEquals(0, check.code());
        assertTrue(check.err().contains("touches production"), check.err());
    }

    @Test
    void aThirdLivePrototypeIsRefused() throws Exception {
        manifest("one", LocalDate.now(), "");
        manifest("two", LocalDate.now(), "");

        Result third = run("new", "three");

        assertNotEquals(0, third.code());
        assertTrue(third.err().contains("cap 2"), third.err());
    }

    @Test
    void theListShowsStatusAndAge() throws Exception {
        manifest("alive", LocalDate.now(), "");
        manifest("dead", LocalDate.now().minusDays(40), "");

        Result list = run("list");

        assertEquals(0, list.code(), list.err());
        assertTrue(list.out().contains("alive") && list.out().contains("ok"), list.out());
        assertTrue(list.out().contains("dead") && list.out().contains("expired"), list.out());
    }
}
