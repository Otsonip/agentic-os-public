package fi.otsonip.agentic.app.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import fi.otsonip.agentic.app.coord.Coordinator;
import fi.otsonip.agentic.app.governance.Governance;
import fi.otsonip.agentic.app.llm.Llm;
import fi.otsonip.agentic.app.state.VersionStore;
import fi.otsonip.agentic.app.state.ViewVersions;
import fi.otsonip.agentic.core.protocol.UiProtocol.Component;
import fi.otsonip.agentic.core.protocol.UiProtocol.Surface;
import fi.otsonip.agentic.core.registry.ComponentRegistry;
import fi.otsonip.agentic.core.registry.UiValidator;
import fi.otsonip.agentic.core.sandbox.WorkspaceFs;
import fi.otsonip.agentic.core.sim.SimulationEngine;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** The model reads the same history the timeline bar shows — facts, not a rendered surface. */
class TimeTravelToolTest {

    private static Surface surface(String text) {
        return new Surface("1.0", "view-x", "root",
                Map.of("root", new Component("root", "Text", Map.of("value", text), List.of())));
    }

    @Test
    void listDiffAndCheckoutAreReachableAsTools() throws Exception {
        var dir = Files.createTempDirectory("time-travel");
        var versions = new ViewVersions(new VersionStore(dir.toString()));
        var registry = ComponentRegistry.standard();
        var tools = new Tools(new ObjectMapper(), registry, new UiValidator(registry),
                new SimulationEngine(), Map.of(), new WorkspaceFs(dir), new Coordinator(),
                new Governance(versions, null, null));
        var session = new AgentSession("s1", "u1");

        versions.record("u1", "view-x", surface("a"), "first", null);
        versions.record("u1", "view-x", surface("b"), "second", null);

        String list = tools.execute(session,
                new Llm.ToolCall("c1", "ui.time_travel", "{\"action\":\"list\",\"viewId\":\"view-x\"}"));
        assertTrue(list.contains("\"head\":2"), list);
        assertTrue(list.contains("\"lineage\":[1,2]"), list);

        String diff = tools.execute(session,
                new Llm.ToolCall("c2", "ui.time_travel",
                        "{\"action\":\"diff\",\"viewId\":\"view-x\",\"from\":1,\"to\":2}"));
        assertTrue(diff.contains("MODIFIED"), diff);
        assertTrue(diff.contains("\"input\":\"unknown\""), "no fingerprints recorded: say so, do not guess " + diff);


        String checkout = tools.execute(session,
                new Llm.ToolCall("c3", "ui.time_travel",
                        "{\"action\":\"checkout\",\"viewId\":\"view-x\",\"version\":1}"));
        assertTrue(checkout.contains("\"active\":1"), checkout);
        assertTrue(checkout.contains("\"head\":2"), "checkout never destroys later versions");

        String foreign = tools.execute(new AgentSession("s2", "someone-else"),
                new Llm.ToolCall("c4", "ui.time_travel", "{\"action\":\"list\",\"viewId\":\"view-x\"}"));
        assertTrue(foreign.contains("no versions"), "a view id is not a permission: " + foreign);

        // Two versions whose inputs differ: the diff must say so, not leave it to the reader.
        versions.record("u1", "view-x", surface("c"), "third", null, null, "f".repeat(64));
        versions.record("u1", "view-x", surface("d"), "fourth", null, null, "e".repeat(64));
        String diffInput = tools.execute(session,
                new Llm.ToolCall("c5", "ui.time_travel",
                        "{\"action\":\"diff\",\"viewId\":\"view-x\",\"from\":3,\"to\":4}"));
        assertTrue(diffInput.contains("\"input\":\"changed\""), diffInput);
    }
}
