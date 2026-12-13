package fi.otsonip.agentic.core.artifact;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AT3's lifecycle: an artifact appears, a second run makes a version instead of an overwrite, and a
 * delete leaves a record that can be explained later.
 */
class ArtifactStoreTest {

    @TempDir
    Path dir;

    private ArtifactStore store() {
        return new ArtifactStore(dir.resolve("artifacts"));
    }

    @Test
    void aRunProducesAFileOnDisk() {
        ArtifactStore store = store();

        var artifact = store.put("agentic-os-build", "spec", "spec.md", "# Spec\nthe first");

        assertEquals(1, artifact.version());
        assertTrue(Files.exists(dir.resolve("artifacts/agentic-os-build/spec.md/v1.md")),
                "the content is a file, not a row in a log");
        assertEquals("# Spec\nthe first", store.read("agentic-os-build", "spec.md", 1).orElseThrow());
    }

    @Test
    void theSecondRunMakesAVersionNotAnOverwrite() {
        ArtifactStore store = store();
        store.put("wf", "spec", "spec.md", "the first");
        var second = store.put("wf", "spec", "spec.md", "toinen");

        assertEquals(2, second.version());
        assertEquals("the first", store.read("wf", "spec.md", 1).orElseThrow(),
                "the old answer survives, because comparing them is the point");
        assertEquals("toinen", store.read("wf", "spec.md", 2).orElseThrow());
        assertEquals(java.util.List.of(1, 2), store.versions("wf", "spec.md"));
        assertEquals(2, store.latest("wf", "spec.md").orElseThrow().version());
    }

    @Test
    void deletingRemovesTheBytesAndKeepsTheTombstone() {
        ArtifactStore store = store();
        store.put("wf", "spec", "spec.md", "content");

        assertTrue(store.delete("wf", "spec.md"));

        assertFalse(Files.exists(dir.resolve("artifacts/wf/spec.md/v1.md")), "the bytes are gone");
        var tombstone = store.latest("wf", "spec.md").orElseThrow();
        assertTrue(tombstone.deleted());
        assertEquals(1, tombstone.version());
        assertEquals(0, tombstone.bytes());
        assertEquals(1, store.list("wf").size(), "and the fact that it existed is still on record");
        assertFalse(store.delete("wf", "spec.md"), "deleting twice is not an event");
    }

    @Test
    void theIndexSurvivesARestart() {
        ArtifactStore before = store();
        before.put("wf", "spec", "spec.md", "the first");
        before.put("wf", "spec", "spec.md", "toinen");

        ArtifactStore after = store();

        assertEquals(2, after.latest("wf", "spec.md").orElseThrow().version(),
                "a restart knows the artifact already has two versions");
        assertEquals(java.util.List.of(2), after.versions("wf", "spec.md"),
                "the newest version is what the index records; older files stay addressable on disk");
        assertEquals("the first", after.read("wf", "spec.md", 1).orElseThrow());
    }

    @Test
    void aNameFromAModelCannotEscapeTheArtifactDirectory() {
        ArtifactStore store = store();

        var artifact = store.put("wf", "spec", "../../etc/passwd", "x");

        assertFalse(artifact.name().contains(".."), artifact.name());
        assertEquals("etc_passwd", artifact.name());
        assertTrue(Files.exists(dir.resolve("artifacts/wf/etc_passwd/v1.md")),
                "the write happened inside the artifact root: " + artifact);
    }

    @Test
    void versionsOfDifferentWorkflowsDoNotCollide() {
        ArtifactStore store = store();
        store.put("a", "s", "same.md", "A");
        store.put("b", "s", "same.md", "B");

        assertEquals("A", store.read("a", "same.md", 1).orElseThrow());
        assertEquals("B", store.read("b", "same.md", 1).orElseThrow());
        assertEquals(1, store.list("a").size());
        assertEquals(1, store.list("b").size());
    }
}
