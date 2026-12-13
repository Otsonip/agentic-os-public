package fi.otsonip.agentic.app.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import fi.otsonip.agentic.app.coord.Coordinator;
import fi.otsonip.agentic.app.llm.Llm;
import fi.otsonip.agentic.core.registry.ComponentRegistry;
import fi.otsonip.agentic.core.registry.UiValidator;
import fi.otsonip.agentic.core.sandbox.WorkspaceFs;
import fi.otsonip.agentic.core.sim.SimulationEngine;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Proves the promise ADR-0003 makes: a second agent cannot quietly overwrite the first one's work.
 * These are app-level tests because that is where the guard lives — the core registry is only the
 * arbiter, the write path is what has to obey it.
 */
class ToolsCoordinationTest {

    @TempDir
    Path tmp;

    private Tools tools;
    private Coordinator coordinator;

    private static final String SURFACE = """
            {"surface":{"schemaVersion":"1.0","surfaceId":"s1","root":"t",
             "components":{"t":{"id":"t","type":"Text","props":{"value":"hi"},"children":[]}}}}
            """;

    @BeforeEach
    void setUp() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        coordinator = new Coordinator();
        ComponentRegistry registry = ComponentRegistry.standard();
        tools = new Tools(mapper, registry, new UiValidator(registry), new SimulationEngine(),
                Map.of(), new WorkspaceFs(tmp.resolve("ws")), coordinator);
    }

    private static Llm.ToolCall call(String name, String args) {
        return new Llm.ToolCall("c1", name, args);
    }

    @Test
    void secondAgentCannotOverwriteTheSameFile() {
        AgentSession alice = new AgentSession("aaaaaa-1");
        AgentSession bob = new AgentSession("bbbbbb-2");

        String first = tools.execute(alice, call("host.fs.write", "{\"path\":\"notes.md\",\"content\":\"alice\"}"));
        assertTrue(first.contains("\"ok\":true"), first);

        String second = tools.execute(bob, call("host.fs.write", "{\"path\":\"notes.md\",\"content\":\"bob\"}"));
        assertTrue(second.contains("\"ok\":false"), second);
        assertTrue(second.contains("konflikti"), second);
        assertTrue(second.contains("agent-aaaaaa"), "the conflict must name the holder: " + second);
    }

    @Test
    void sameAgentKeepsItsLeaseAcrossWrites() {
        AgentSession alice = new AgentSession("aaaaaa-1");
        for (int i = 0; i < 3; i++) {
            String r = tools.execute(alice, call("host.fs.write",
                    "{\"path\":\"notes.md\",\"content\":\"v" + i + "\"}"));
            assertTrue(r.contains("\"ok\":true"), r);
        }
        assertEquals(1, coordinator.claims().snapshot().size());
    }

    @Test
    void releasingTheLeaseLetsTheOtherAgentIn() {
        AgentSession alice = new AgentSession("aaaaaa-1");
        AgentSession bob = new AgentSession("bbbbbb-2");

        tools.execute(alice, call("host.fs.write", "{\"path\":\"shared.md\",\"content\":\"a\"}"));
        var claim = coordinator.claims().holder("file:shared.md").orElseThrow();
        assertEquals("agent-aaaaaa", claim.owner());

        String rel = tools.execute(alice, call("claim.release",
                "{\"area\":\"file:shared.md\",\"fence\":" + claim.fence() + "}"));
        assertTrue(rel.contains("\"ok\":true"), rel);

        String second = tools.execute(bob, call("host.fs.write", "{\"path\":\"shared.md\",\"content\":\"b\"}"));
        assertTrue(second.contains("\"ok\":true"), second);
    }

    @Test
    void surfacesAreScopedPerSessionSoTwoUsersDoNotFight() {
        AgentSession alice = new AgentSession("aaaaaa-1");
        AgentSession bob = new AgentSession("bbbbbb-2");

        assertTrue(tools.execute(alice, call("ui.render", SURFACE)).contains("\"ok\":true"));
        assertTrue(tools.execute(bob, call("ui.render", SURFACE)).contains("\"ok\":true"),
                "session-local surfaces must not collide across agents");
    }

    @Test
    void messagesReachTheRecipientAndDrainOnce() {
        AgentSession alice = new AgentSession("aaaaaa-1");
        AgentSession bob = new AgentSession("bbbbbb-2");

        String sent = tools.execute(alice, call("msg.send",
                "{\"to\":\"agent-bbbbbb\",\"topic\":\"graph.change\",\"kind\":\"request\",\"payload\":\"{}\"}"));
        assertTrue(sent.contains("\"ok\":true"), sent);

        String inbox = tools.execute(bob, call("msg.inbox", "{}"));
        assertTrue(inbox.contains("graph.change"), inbox);

        String again = tools.execute(bob, call("msg.inbox", "{}"));
        assertTrue(again.contains("\"count\":0"), "inbox must drain: " + again);
    }

    @Test
    void conflictIsVisibleInCoordStatus() {
        AgentSession alice = new AgentSession("aaaaaa-1");
        tools.execute(alice, call("host.fs.write", "{\"path\":\"x.md\",\"content\":\"a\"}"));
        String status = tools.execute(new AgentSession("cccccc-3"), call("coord.status", "{}"));
        assertTrue(status.contains("file:x.md"), status);
        assertTrue(status.contains("agent-aaaaaa"), status);
    }
}
