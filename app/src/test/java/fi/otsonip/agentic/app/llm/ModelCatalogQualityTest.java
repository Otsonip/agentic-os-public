package fi.otsonip.agentic.app.llm;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The catalog is where the classification becomes behaviour: a model measured as dead or prose-only
 * must not be handed to a build turn, however loudly the provider advertises tool support.
 */
class ModelCatalogQualityTest {

    private Path writeReport(List<ModelProbe.Result> results) throws Exception {
        Path file = Files.createTempDirectory("catalog-quality").resolve("model-quality.json");
        ModelQuality.write(file, results);
        return file;
    }

    private static ModelProbe.Result r(String id, ModelProbe.Verdict v, long ms) {
        return new ModelProbe.Result(id, v, true, v == ModelProbe.Verdict.TOOL_READY,
                v == ModelProbe.Verdict.TOOL_READY, v == ModelProbe.Verdict.TOOL_READY, ms, List.of());
    }

    @Test
    void theBuildChainSkipsModelsMeasuredAsProseOrDead() throws Exception {
        Path dir = Files.createTempDirectory("catalog-build");
        ModelQuality.write(dir.resolve("model-quality.json"), List.of(
                r("a/ready-slow", ModelProbe.Verdict.TOOL_READY, 3000),
                r("b/ready-fast", ModelProbe.Verdict.TOOL_READY, 700),
                r("c/prose", ModelProbe.Verdict.TEXT_ONLY, 400),
                r("d/dead", ModelProbe.Verdict.DEAD, 0)));
        ModelCatalog catalog = new ModelCatalog(dir.toString(),
                "a/ready-slow,b/ready-fast,c/prose,d/dead,e/unmeasured");

        List<String> ids = catalog.freeToolModels().stream().map(ModelCatalog.Model::id).toList();

        assertEquals(List.of("b/ready-fast", "a/ready-slow", "e/unmeasured"), ids,
                "fastest measured tool model first, unmeasured after, prose and dead gone");
    }

    @Test
    void theTalkChainLeadsWithTheWriter() throws Exception {
        Path dir = Files.createTempDirectory("catalog-talk");
        ModelQuality.write(dir.resolve("model-quality.json"), List.of(
                r("a/prose", ModelProbe.Verdict.TEXT_ONLY, 500),
                r("b/tools", ModelProbe.Verdict.TOOL_READY, 800)));
        ModelCatalog catalog = new ModelCatalog(dir.toString(), "a/prose,b/tools");

        List<String> ids = catalog.proseModels().stream().map(ModelCatalog.Model::id).toList();

        assertEquals(List.of("a/prose", "b/tools"), ids);
    }

    @Test
    void withoutAReportTheCatalogIsOrderedExactlyAsBefore() throws Exception {
        Path dir = Files.createTempDirectory("catalog-none");
        ModelCatalog catalog = new ModelCatalog(dir.toString(), "x/one,y/two");

        List<String> ids = catalog.freeToolModels().stream().map(ModelCatalog.Model::id).toList();

        assertEquals(List.of("x/one", "y/two"), ids, "no measurements, no reordering");
    }
}
