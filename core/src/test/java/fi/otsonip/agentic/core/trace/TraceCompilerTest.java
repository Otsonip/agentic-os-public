package fi.otsonip.agentic.core.trace;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T0: the compiler reads what the documents say about themselves, in four formats, and produces one
 * model. The two claims that matter are that nothing is invented (every artifact is complete and
 * points at a real line) and that the model is reproducible (same bytes, same hash).
 */
class TraceCompilerTest {

    private static final Path ROOT = Path.of("..").toAbsolutePath().normalize();
    private static final List<String> SOURCES = List.of(
            "spec/features/coordination.feature",
            "spec/tla/Coordinator.tla",
            "docs/process/coordination.yaml",
            "docs/architecture/topology.yaml");

    private static TraceModel compiled() {
        return new TraceCompiler(ROOT).compile(SOURCES);
    }

    @Test
    void fourFormatsBecomeOneModelAndEveryArtifactIsComplete() {
        TraceModel model = compiled();

        assertTrue(model.ids().contains("coord.claim"), "gherkin: " + model.ids());
        assertTrue(model.ids().contains("coord.mutex"), "tla: " + model.ids());
        assertTrue(model.ids().contains("p1"), "process: " + model.ids());
        assertTrue(model.ids().contains("arch.coordinator"), "arch: " + model.ids());

        assertEquals(4, model.countsByLayer().size(), "one artifact per layer: " + model.countsByLayer());
        for (TraceArtifact a : model.artifacts()) {
            assertTrue(a.complete(), "incomplete artifact: " + a.id());
            assertFalse(a.title().isBlank(), "title is a quotation, never blank: " + a.id());
            assertTrue(Files.isRegularFile(ROOT.resolve(a.source().split(":")[0])),
                    "source must be a real file: " + a.source());
        }
    }

    @Test
    void theSameDocumentsProduceTheSameHash() {
        String first = TraceCompiler.hash(compiled());
        String second = TraceCompiler.hash(compiled());

        assertEquals(first, second);
        assertEquals(64, first.length(), "sha-256 as hex");
    }

    @Test
    void anUnknownTagIsAGapNotAnInvention() throws Exception {
        Path dir = ROOT.resolve("core/target/trace-test");
        Files.createDirectories(dir);
        Path file = dir.resolve("probe.feature");
        Files.writeString(file, """
                Feature: probe

                  @trace.id:probe.one @trace.layer:gherkin @trace.step:p9 @trace.confidence:high
                  Scenario: something
                """, StandardCharsets.UTF_8);

        TraceModel model = new TraceCompiler(ROOT).compile(List.of("core/target/trace-test/probe.feature"));

        assertTrue(model.gaps().stream().anyMatch(g -> g.reason().contains("unknown tag: confidence")),
                model.gaps().toString());
        assertTrue(model.ids().contains("probe.one"), "the artifact still exists; only the tag is in doubt");
    }

    @Test
    void aCitationThatPointsNowhereIsAnError() throws Exception {
        Path dir = ROOT.resolve("core/target/trace-test");
        Files.createDirectories(dir);
        Path file = dir.resolve("broken.tla");
        Files.writeString(file, """
                ---- MODULE Broken ----
                \\* @trace id=broken.one layer=tla steps=p1 status=verified
                \\* @trace ref=spec/does-not-exist.tla:12
                Init == TRUE
                ====
                """, StandardCharsets.UTF_8);

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> new TraceCompiler(ROOT).compile(List.of("core/target/trace-test/broken.tla")));
        assertTrue(e.getMessage().contains("RefMissing"), e.getMessage());
    }

    @Test
    void aFileWithoutTheContractIsAGap() throws Exception {
        Path dir = ROOT.resolve("core/target/trace-test");
        Files.createDirectories(dir);
        Path file = dir.resolve("plain.yaml");
        Files.writeString(file, "services:\n  - id: x\n", StandardCharsets.UTF_8);

        TraceModel model = new TraceCompiler(ROOT).compile(List.of("core/target/trace-test/plain.yaml"));

        assertTrue(model.artifacts().isEmpty());
        assertTrue(model.gaps().stream().anyMatch(g -> g.reason().contains("trace@1")), model.gaps().toString());
    }
}
