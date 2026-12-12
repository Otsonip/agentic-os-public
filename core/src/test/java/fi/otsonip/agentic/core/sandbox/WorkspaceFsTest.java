package fi.otsonip.agentic.core.sandbox;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorkspaceFsTest {

    @TempDir
    Path tmp;

    private WorkspaceFs fs() throws IOException {
        return new WorkspaceFs(tmp.resolve("ws"));
    }

    @Test
    void roundTripsInsideRoot() throws IOException {
        WorkspaceFs fs = fs();
        fs.write("docs/a.md", "# hello");
        assertEquals("# hello", fs.read("docs/a.md"));
        assertTrue(fs.exists("docs/a.md"));
        assertTrue(fs.list(".").contains("docs/a.md"));
    }

    @Test
    void rejectsTraversal() throws IOException {
        WorkspaceFs fs = fs();
        assertThrows(WorkspaceFs.SandboxException.class, () -> fs.write("../escape.txt", "x"));
        assertThrows(WorkspaceFs.SandboxException.class, () -> fs.read("a/../../escape.txt"));
    }

    @Test
    void rejectsAbsolutePaths() throws IOException {
        WorkspaceFs fs = fs();
        assertThrows(WorkspaceFs.SandboxException.class, () -> fs.write("C:/Windows/evil.txt", "x"));
        assertThrows(WorkspaceFs.SandboxException.class, () -> fs.write("/etc/passwd", "x"));
    }

    @Test
    void rejectsDeniedSegments() throws IOException {
        WorkspaceFs fs = fs();
        assertThrows(WorkspaceFs.SandboxException.class, () -> fs.write(".git/config", "x"));
    }

    @Test
    void rejectsOversizeContent() throws IOException {
        WorkspaceFs fs = fs();
        String big = "x".repeat((int) WorkspaceFs.MAX_FILE_BYTES + 1);
        assertThrows(WorkspaceFs.SandboxException.class, () -> fs.write("big.txt", big));
    }

    @Test
    void deleteRemovesTree() throws IOException {
        WorkspaceFs fs = fs();
        fs.write("a/b/c.txt", "1");
        fs.delete("a");
        assertFalse(Files.exists(tmp.resolve("ws/a")));
    }

    @Test
    void appendConcatenates() throws IOException {
        WorkspaceFs fs = fs();
        fs.write("log.txt", "a");
        fs.append("log.txt", "b");
        assertEquals("ab", fs.read("log.txt"));
    }
}
