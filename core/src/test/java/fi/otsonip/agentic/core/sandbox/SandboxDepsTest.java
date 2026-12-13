package fi.otsonip.agentic.core.sandbox;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The line these tests defend: a request is not an install. Nothing the agent does can write the lockfile;
 * only an approval can, and even that does not change a running sandbox — it schedules a rebuild.
 */
class SandboxDepsTest {

    private static SandboxDeps deps(Path dir) {
        return new SandboxDeps(dir.resolve("data/sandbox-deps.json"), dir.resolve("sandbox/deps.lock"));
    }

    @Test
    void aRequestIsQueuedAndTheLockfileStaysUntouched(@TempDir Path dir) throws Exception {
        SandboxDeps d = deps(dir);
        var r = d.request("requests", "2.32.3", "the build needs it", "agent:dev");

        assertEquals(SandboxDeps.State.PENDING, r.state());
        assertEquals(1, d.all().size());
        assertTrue(d.lockLines().isEmpty(), "a request must not lock anything");
        assertFalse(Files.exists(dir.resolve("sandbox/deps.lock")));
    }

    @Test
    void approvalWritesOneLockLineAndNothingElse(@TempDir Path dir) throws Exception {
        SandboxDeps d = deps(dir);
        var r = d.request("requests", "2.32.3", "needed", "agent:dev");

        assertTrue(d.decide(r.id(), true, "juho").isPresent());
        assertEquals(List.of("requests==2.32.3"), d.lockLines());
        assertEquals(SandboxDeps.State.APPROVED, d.all().get(0).state());
        assertEquals("juho", d.all().get(0).decidedBy());
    }

    @Test
    void approvingTwiceIsNotASecondInstall(@TempDir Path dir) throws Exception {
        SandboxDeps d = deps(dir);
        var r = d.request("requests", "2.32.3", "needed", "agent:dev");
        d.decide(r.id(), true, "juho");
        assertTrue(d.decide(r.id(), true, "juho").isEmpty(), "only a pending request can be decided");
        assertEquals(1, d.lockLines().size());
    }

    @Test
    void aRejectionLeavesTheLockfileAloneAndTheReasonOnRecord(@TempDir Path dir) throws Exception {
        SandboxDeps d = deps(dir);
        var r = d.request("left-pad", "1.3.0", "just because", "agent:dev");
        d.decide(r.id(), false, "juho");

        assertTrue(d.lockLines().isEmpty());
        assertEquals(SandboxDeps.State.REJECTED, d.all().get(0).state());
        assertEquals("just because", d.all().get(0).reason());
    }

    @Test
    void theLockfileIgnoresCommentsAndBlankLines(@TempDir Path dir) throws Exception {
        Path lock = dir.resolve("sandbox/deps.lock");
        Files.createDirectories(lock.getParent());
        Files.writeString(lock, "# a comment\n\nrequests==2.32.3\n  \n");
        assertEquals(List.of("requests==2.32.3"), deps(dir).lockLines());
    }

    @Test
    void aRequestWithoutAPackageIsRefused(@TempDir Path dir) {
        assertTrue(assertThrows(dir).contains("package"));
    }

    private static String assertThrows(Path dir) {
        try {
            deps(dir).request("  ", "1", "x", "agent");
            return "";
        } catch (IllegalArgumentException e) {
            return e.getMessage();
        } catch (Exception e) {
            return e.toString();
        }
    }
}
