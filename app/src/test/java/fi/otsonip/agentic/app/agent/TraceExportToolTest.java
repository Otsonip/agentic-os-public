package fi.otsonip.agentic.app.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import fi.otsonip.agentic.app.coord.Coordinator;
import fi.otsonip.agentic.app.llm.Llm;
import fi.otsonip.agentic.app.state.VersionStore;
import fi.otsonip.agentic.app.state.ViewVersions;
import fi.otsonip.agentic.core.registry.ComponentRegistry;
import fi.otsonip.agentic.core.registry.UiValidator;
import fi.otsonip.agentic.core.sandbox.WorkspaceFs;
import fi.otsonip.agentic.core.sim.SimulationEngine;
import fi.otsonip.agentic.core.trace.TraceCompiler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** T4: the trace leaves the app as a file whose bytes do not depend on when it was written. */
class TraceExportToolTest {

    private String previousRoot;
    private Path dir;
    private Tools tools;

    @BeforeEach
    void setUp() throws Exception {
        dir = Files.createTempDirectory("trace-export");
        previousRoot = System.getProperty("agentic.trace.root");
        System.setProperty("agentic.trace.root", "..");
        var versions = new ViewVersions(new VersionStore(dir.toString()));
        var registry = ComponentRegistry.standard();
        tools = new Tools(new ObjectMapper(), registry, new UiValidator(registry),
                new SimulationEngine(), Map.of(), new WorkspaceFs(dir), new Coordinator(),
                new fi.otsonip.agentic.app.governance.Governance(versions, null, null));
    }

    @AfterEach
    void tearDown() {
        if (previousRoot == null) {
            System.clearProperty("agentic.trace.root");
        } else {
            System.setProperty("agentic.trace.root", previousRoot);
        }
    }

    @Test
    void theExportIsDeterministicAndCarriesItsHash() throws Exception {
        var session = new AgentSession("s1", "u1");

        String first = tools.execute(session, new Llm.ToolCall("c1", "trace.export", "{\"format\":\"json\"}"));
        assertTrue(first.contains("\"path\":\"trace/coordination.json\""), first);
        Path file = dir.resolve("trace/coordination.json");
        assertTrue(Files.isRegularFile(file), "the export is a file in the workspace");
        String content = Files.readString(file);

        var model = new TraceCompiler(Path.of("..").toAbsolutePath().normalize())
                .compile(fi.otsonip.agentic.app.render.TraceFactory.SOURCES);
        String hash = TraceCompiler.hash(model);
        assertTrue(content.contains(hash), "the file says which model it is");

        tools.execute(session, new Llm.ToolCall("c2", "trace.export", "{\"format\":\"json\"}"));
        assertEquals(content, Files.readString(file), "the second export is byte-identical");
    }

    @Test
    void markdownIsReadableAndQuotesItsSources() {
        var session = new AgentSession("s2", "u1");

        String out = tools.execute(session, new Llm.ToolCall("c1", "trace.export",
                "{\"format\":\"md\",\"path\":\"trace/out.md\"}"));

        assertTrue(out.contains("trace/out.md"), out);
        String md = readString(dir.resolve("trace/out.md"));
        assertTrue(md.contains("| step | layer |"), md);
        assertTrue(md.contains("spec/tla/Coordinator.tla:"), "every row carries a citation: " + md);
    }

    @Test
    void aBadFormatIsRefusedNotDefaulted() {
        var session = new AgentSession("s3", "u1");

        String out = tools.execute(session, new Llm.ToolCall("c1", "trace.export", "{\"format\":\"pdf\"}"));

        assertTrue(out.contains("json or md"), out);
    }

    private static String readString(Path p) {
        try {
            return Files.readString(p);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
