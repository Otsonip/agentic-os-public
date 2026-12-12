package fi.otsonip.agentic.core.sandbox;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The sandbox is a boundary made of flags, so the test asserts the flags. A missing {@code --network} or
 * a mount that points at the repository would look like a working sandbox until someone read the argv.
 */
class DockerSandboxTest {

    private static final class Fake implements DockerCli {
        final List<List<String>> calls = new ArrayList<>();
        int exit = 0;
        String stdout = "ok";
        String stderr = "";

        @Override
        public Result run(List<String> argv, Duration timeout) {
            calls.add(List.copyOf(argv));
            return new Result(exit, stdout, stderr, 12);
        }
    }

    private DockerSandbox sandbox(Fake cli) throws Exception {
        Path root = Files.createTempDirectory("sbx-work");
        WorkspaceFs files = new WorkspaceFs(root);
        return new DockerSandbox(files, cli, "eclipse-temurin:21-jre", "none", "/tmp/ws", 2.0, 512, 128);
    }

    @Test
    void everyLimitIsInTheCommandLine() throws Exception {
        Fake cli = new Fake();
        sandbox(cli).exec("echo hi", 30);
        List<String> argv = cli.calls.get(0);
        String line = String.join(" ", argv);

        assertTrue(line.contains("run --rm"), line);
        assertTrue(line.contains("--network=none"), "no route out unless configured: " + line);
        assertTrue(line.contains("--cpus=2.0"), line);
        assertTrue(line.contains("--memory=512m"), line);
        assertTrue(line.contains("--pids-limit=128"), line);
        assertTrue(line.contains("--read-only"), line);
        assertTrue(line.contains("--tmpfs /tmp:rw,noexec,nosuid,size=64m"), line);
        assertTrue(line.contains("--cap-drop ALL"), line);
        assertTrue(line.contains("no-new-privileges"), line);
        assertTrue(line.contains("-v /tmp/ws:/work:rw"), "the mount is the whole interface: " + line);
        assertTrue(line.contains("-w /work"), line);
        assertTrue(line.endsWith("eclipse-temurin:21-jre sh -lc echo hi"), line);
    }

    @Test
    void theCommandIsTheLastArgumentAndIsNotSplit() throws Exception {
        Fake cli = new Fake();
        sandbox(cli).exec("mvn -q test && echo done", 30);
        List<String> argv = cli.calls.get(0);
        assertEquals("mvn -q test && echo done", argv.get(argv.size() - 1));
        assertEquals("sh", argv.get(argv.size() - 3));
        assertEquals("-lc", argv.get(argv.size() - 2));
    }

    @Test
    void theTimeoutIsClampedAndPassedToTheRunner() throws Exception {
        Fake cli = new Fake();
        sandbox(cli).exec("sleep 1", 10_000);
        // The fake ignores the duration, so assert the clamp through a runner that records it.
        List<Duration> seen = new ArrayList<>();
        DockerSandbox box = new DockerSandbox(new WorkspaceFs(Files.createTempDirectory("sbx2")),
                (argv, timeout) -> {
                    seen.add(timeout);
                    return new DockerCli.Result(0, "", "", 1);
                }, "img", "none", "/tmp/ws", 1, 256, 64);
        box.exec("sleep 1", 10_000);
        box.exec("sleep 1", 0);
        assertEquals(Duration.ofSeconds(600), seen.get(0), "clamped to the maximum");
        assertEquals(Duration.ofSeconds(120), seen.get(1), "default when unset");
    }

    @Test
    void outputIsCapturedAndTruncated() throws Exception {
        Fake cli = new Fake();
        cli.stdout = "x".repeat(70_000);
        Sandbox.Outcome out = sandbox(cli).exec("cat big", 30);
        assertTrue(out.stdout().length() < 70_000);
        assertTrue(out.stdout().contains("truncated at 65536"));
        assertEquals(12, out.ms());
    }

    @Test
    void anExitCodeIsReportedNotThrown() throws Exception {
        Fake cli = new Fake();
        cli.exit = 2;
        cli.stderr = "boom";
        Sandbox.Outcome out = sandbox(cli).exec("false", 30);
        assertFalse(out.ok());
        assertEquals(2, out.exit());
        assertEquals("boom", out.stderr());
    }

    @Test
    void availabilityIsMeasuredOnceAndSaysSoWhenDockerIsMissing() throws Exception {
        Fake cli = new Fake();
        cli.exit = 127;
        cli.stdout = "";
        DockerSandbox box = sandbox(cli);
        assertFalse(box.available());
        assertFalse(box.available());
        assertEquals(1, cli.calls.size(), "the daemon is asked once, not on every call");
    }

    @Test
    void aTimedOutCommandIsRemovedByName() throws Exception {
        // Killing the CLI can leave the container running; the sandbox removes it by the name it gave it.
        Fake cli = new Fake();
        cli.exit = 124;
        sandbox(cli).exec("sleep 100", 1);

        assertEquals(2, cli.calls.size(), "one run, one cleanup");
        String cleanup = String.join(" ", cli.calls.get(1));
        assertTrue(cleanup.startsWith("rm -f agentic-sbx-"), cleanup);
        String run = String.join(" ", cli.calls.get(0));
        assertTrue(run.contains("--name agentic-sbx-1"), run);
    }

    @Test
    void theDescriptionNamesTheBoundaryAndNoHostPath() throws Exception {
        String described = sandbox(new Fake()).describe();
        assertTrue(described.contains("network=none"), described);
        assertTrue(described.contains("mem=512MiB"), described);
        assertFalse(described.contains("/tmp/ws"), "a log line must not carry the host path: " + described);
    }
}
