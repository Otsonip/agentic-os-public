package fi.otsonip.agentic.app.llm;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The report is the one place "which free model is worth trying" is answered from measurement
 * instead of metadata — so its ordering rules are worth pinning down.
 */
class ModelQualityTest {

    private static ModelProbe.Result r(String id, ModelProbe.Verdict v, long ms) {
        return new ModelProbe.Result(id, v, v != ModelProbe.Verdict.DEAD, v == ModelProbe.Verdict.TOOL_READY,
                v == ModelProbe.Verdict.TOOL_READY, v == ModelProbe.Verdict.TOOL_READY, ms, List.of());
    }

    @Test
    void aReportSurvivesARoundTripThroughDisk() throws Exception {
        Path dir = Files.createTempDirectory("quality-roundtrip");
        Path file = dir.resolve("model-quality.json");
        ModelQuality.write(file, List.of(r("a/one", ModelProbe.Verdict.TOOL_READY, 900),
                r("b/dead", ModelProbe.Verdict.DEAD, 0)));

        ModelQuality loaded = ModelQuality.load(file);

        assertEquals(2, loaded.entries().size());
        assertEquals(ModelProbe.Verdict.TOOL_READY, loaded.verdictOf("a/one"));
        assertEquals(ModelProbe.Verdict.DEAD, loaded.verdictOf("b/dead"));
        assertEquals(null, loaded.verdictOf("c/never-probed"));
    }

    @Test
    void aMissingReportChangesNothing() {
        ModelQuality q = ModelQuality.load(Path.of("does", "not", "exist.json"));

        assertTrue(q.isEmpty());
        assertEquals(List.of("x", "y"), q.rankForTools(List.of("x", "y")));
        assertEquals(List.of("x", "y"), q.rankForTalk(List.of("x", "y")));
    }

    @Test
    void theToolChainIsMeasuredGoodFirstThenUnknownAndNeverTextOnly() throws Exception {
        Path dir = Files.createTempDirectory("quality-tools");
        Path file = dir.resolve("q.json");
        try {
            ModelQuality.write(file, List.of(
                    r("slow/ready", ModelProbe.Verdict.TOOL_READY, 4000),
                    r("fast/ready", ModelProbe.Verdict.TOOL_READY, 800),
                    r("prose/only", ModelProbe.Verdict.TEXT_ONLY, 500),
                    r("gone", ModelProbe.Verdict.DEAD, 0),
                    r("flaky", ModelProbe.Verdict.FLAKY, 1200)));
        } catch (Exception e) {
            throw new AssertionError(e);
        }
        ModelQuality q = ModelQuality.load(file);

        List<String> ranked = q.rankForTools(List.of("prose/only", "slow/ready", "unknown",
                "gone", "flaky", "fast/ready"));

        assertEquals(List.of("fast/ready", "slow/ready", "unknown", "flaky"), ranked,
                "ready by latency, then unmeasured, then flaky — never prose or dead");
    }

    @Test
    void theTalkChainPutsTheGoodWritersFirst() throws Exception {
        Path dir = Files.createTempDirectory("quality-talk");
        Path file = dir.resolve("q.json");
        try {
            ModelQuality.write(file, List.of(
                    r("writer", ModelProbe.Verdict.TEXT_ONLY, 900),
                    r("tooler", ModelProbe.Verdict.TOOL_READY, 700),
                    r("gone", ModelProbe.Verdict.DEAD, 0)));
        } catch (Exception e) {
            throw new AssertionError(e);
        }
        ModelQuality q = ModelQuality.load(file);

        assertEquals(List.of("writer", "tooler"), q.rankForTalk(List.of("tooler", "writer", "gone")),
                "a good writer leads a conversation, a dead model is left out");
    }

    @Test
    void anUnreadableReportIsIgnoredRatherThanFatal() throws Exception {
        Path file = Files.createTempDirectory("quality-bad").resolve("q.json");
        Files.writeString(file, "{ this is not json");

        ModelQuality q = ModelQuality.load(file);

        assertTrue(q.isEmpty());
        assertFalse(q.entries().size() > 0);
    }

    @Test
    void anOldReportIsNotFreshEnoughToDeleteAModel() throws Exception {
        Path file = Files.createTempDirectory("quality-age").resolve("q.json");
        ModelQuality.write(file, List.of(r("a/one", ModelProbe.Verdict.TOOL_READY, 500)));
        ModelQuality q = ModelQuality.load(file);
        assertTrue(q.isFresh(java.time.Duration.ofHours(24)), "written a moment ago");

        assertFalse(q.isFresh(java.time.Duration.ofSeconds(-1)),
                "a negative budget makes it stale, which is how the catalog stops dropping models");
    }
}
