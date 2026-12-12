package fi.otsonip.agentic.app.web;

import fi.otsonip.agentic.core.artifact.ArtifactStore;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * DT0: the page is a rendering of disk state, so it can be tested without a browser — the browser
 * part (the two buttons) is a separate, small script.
 */
class ArtifactsPageTest {

    private static ArtifactStore.Artifact artifact(String name, int version, long bytes) {
        return new ArtifactStore.Artifact("agentic-os-build", "spec", name, version, bytes,
                Instant.parse("2026-12-06T06:23:11Z"), false);
    }

    @Test
    void thePageShowsWhatTheRunProducedAndWhichVersion() {
        String html = PageViews.artifacts(List.of("agentic-os-build"), "agentic-os-build",
                List.of(artifact("spec.md", 2, 190), artifact("docs.md", 1, 190)),
                Map.of("spec.md", "Speksi v2", "docs.md", "Dokumentaatio v1"));

        assertTrue(html.contains("spec.md"), html);
        assertTrue(html.contains(">v2<"), "the version is visible, not implied: " + html);
        assertTrue(html.contains("Speksi v2"), "and the content is the file's content");
        assertTrue(html.contains("data-artifact-action=\"delete\""), "each artifact can be removed");
        assertTrue(html.contains("data-artifact-action=\"run\""), "and the workflow can be run again");
        assertTrue(html.contains("/artifacts.js"), "the buttons need the script that talks to the API");
    }

    @Test
    void artifactContentIsEscaped() {
        String html = PageViews.artifacts(List.of("wf"), "wf",
                List.of(artifact("x.md", 1, 10)),
                Map.of("x.md", "<script>alert('x')</script>"));

        assertFalse(html.contains("<script>alert('x')</script>"),
                "an artifact is model output: markup in it never becomes markup on the page");
        assertTrue(html.contains("&lt;script&gt;"), html);
    }

    @Test
    void markdownInAnArtifactIsRenderedAsMarkdown() {
        String html = PageViews.artifacts(List.of("wf"), "wf",
                List.of(artifact("x.md", 1, 10)),
                Map.of("x.md", "# Otsikko\n\n- yksi\n- kaksi\n\n**lihavoitu**"));

        assertTrue(html.contains("<h1>Otsikko</h1>"), html);
        assertTrue(html.contains("<li>yksi</li>"), "lists are lists, not asterisks: " + html);
        assertTrue(html.contains("<strong>lihavoitu</strong>"), html);
        assertFalse(html.contains("**lihavoitu**"), "and the source markers are gone");
    }

    @Test
    void aDeletedArtifactIsATombstoneNotAnEmptyBox() {
        var deleted = new ArtifactStore.Artifact("wf", "spec", "spec.md", 1, 0,
                Instant.parse("2026-12-06T06:23:11Z"), true);

        String html = PageViews.artifacts(List.of("wf"), "wf", List.of(deleted), Map.of());

        assertTrue(html.contains("removed"), html);
        assertFalse(html.contains("data-artifact-action=\"delete\""), "nothing left to delete");
    }

    @Test
    void anEmptyWorkflowSaysSoInsteadOfShowingAnEmptyPage() {
        String html = PageViews.artifacts(List.of(), null, List.of(), Map.of());

        assertTrue(html.contains("No artifacts"), html);
        assertTrue(html.contains("no artifacts yet"), "the navigation says it too");
        assertFalse(html.contains("data-artifact-action=\"run\""), "no workflow, no run button");
    }
}
