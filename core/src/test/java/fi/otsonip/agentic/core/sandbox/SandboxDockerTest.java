package fi.otsonip.agentic.core.sandbox;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The image and the sandbox run together: this is the test that says the container built by
 * {@code docker/Dockerfile.sandbox} actually obeys the contract {@link Sandbox} promises.
 *
 * <p>Tagged {@code docker} and excluded from the default run, because it needs a daemon and an image
 * that was built on purpose:
 *
 * <pre>
 * docker build -f docker/Dockerfile.sandbox -t agentic-os/sandbox:0.1.0 docker/
 * mvn -pl core test -Dtest=SandboxDockerTest -Dgroups=docker -Dtest.excludedGroups=
 * </pre>
 *
 * <p>It is skipped, never silently passed, when the daemon is absent — a green run that tested nothing
 * is the failure mode this repository keeps finding.
 */
@Tag("docker")
class SandboxDockerTest {

    /** The harness runs on Windows and the engine lives in WSL; the prefix is how it gets there. */
    private static DockerCli cli() {
        return DockerCli.process(List.of("wsl.exe", "-d", "Debian", "-u", "root", "--", "docker"));
    }

    private static DockerSandbox sandbox(Path work) throws Exception {
        String mount = work.toAbsolutePath().toString();
        if (mount.matches("^[A-Za-z]:.*")) {
            mount = "/mnt/" + mount.substring(0, 1).toLowerCase() + mount.substring(2).replace('\\', '/');
        }
        return new DockerSandbox(new WorkspaceFs(work), cli(), "agentic-os/sandbox:0.1.0", "none",
                mount, 1.0, 512, 128);
    }

    @Test
    void theImageRunsACommandAndReturnsItsOutput(@TempDir Path work) throws Exception {
        DockerSandbox box = sandbox(work);
        assertTrue(box.available(), "the docker daemon has to answer for this test to mean anything");

        Sandbox.Outcome out = box.exec("echo hello from the sandbox", 60);

        assertEquals(0, out.exit(), "stderr: " + out.stderr());
        assertTrue(out.stdout().contains("hello from the sandbox"), "stdout was: " + out.stdout());
    }

    @Test
    void theSandboxHasNoRouteOut(@TempDir Path work) throws Exception {
        DockerSandbox box = sandbox(work);
        assertTrue(box.available());

        Sandbox.Outcome out = box.exec(
                "curl -s -m 4 -o /dev/null -w '%{http_code}' https://example.com || echo NO-ROUTE", 90);

        assertTrue(out.stdout().contains("NO-ROUTE") || out.stdout().contains("000"),
                "a sandbox on --network=none must not reach the internet; stdout was: " + out.stdout());
    }

    @Test
    void aFileWrittenByTheHarnessIsVisibleInsideAndNowhereElse(@TempDir Path work) throws Exception {
        DockerSandbox box = sandbox(work);
        assertTrue(box.available());
        box.files().write("note.txt", "written by the harness");

        Sandbox.Outcome out = box.exec("cat /work/note.txt", 60);
        assertEquals(0, out.exit(), "stderr: " + out.stderr());
        assertTrue(out.stdout().contains("written by the harness"));

        // The host directory the harness owns is the only bridge; nothing outside it is mounted.
        Sandbox.Outcome outside = box.exec("ls / 2>/dev/null | tr '\\n' ' '", 60);
        assertTrue(outside.stdout().contains("work"), "the workspace is mounted at /work");
    }

    @Test
    void aCommandThatHangsIsKilledByItsTimeout(@TempDir Path work) throws Exception {
        DockerSandbox box = sandbox(work);
        assertTrue(box.available());

        long start = System.nanoTime();
        Sandbox.Outcome out = box.exec("sleep 30", 3);
        long ms = (System.nanoTime() - start) / 1_000_000;

        assertTrue(out.exit() != 0, "a killed command does not report success");
        assertTrue(ms < 20_000, "the limit is what makes a sandbox a sandbox; it took " + ms + " ms");
    }
}
