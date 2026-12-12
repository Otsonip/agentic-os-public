package fi.otsonip.agentic.app.agent;

import fi.otsonip.agentic.app.governance.AuditLog;
import fi.otsonip.agentic.app.governance.Governance;
import fi.otsonip.agentic.app.llm.Llm;
import fi.otsonip.agentic.app.coord.Coordinator;
import fi.otsonip.agentic.core.policy.PolicyGuard;
import fi.otsonip.agentic.core.registry.ComponentRegistry;
import fi.otsonip.agentic.core.registry.UiValidator;
import fi.otsonip.agentic.core.sandbox.WorkspaceFs;
import fi.otsonip.agentic.core.sim.SimulationEngine;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The guard is only real if the tool path respects it: this pins the seam between {@link Tools} and
 * {@link PolicyGuard}, including the audit line a refusal leaves behind.
 */
class ToolsPolicyTest {

    @Test
    void theSecondCallOfATurnIsRefusedAndAudited(@TempDir Path dir) throws Exception {
        PolicyGuard guard = new PolicyGuard(new PolicyGuard.Policy(Set.of(), Set.of(), 1, 10, 60_000));
        AuditLog audit = new AuditLog(dir.toString());
        Tools tools = new Tools(new ObjectMapper(), ComponentRegistry.standard(),
                new UiValidator(ComponentRegistry.standard()), new SimulationEngine(), Map.of(),
                new WorkspaceFs(dir.resolve("ws")), new Coordinator(),
                Governance.of(null, guard, audit));

        AgentSession session = new AgentSession("s-1", "juho");
        tools.beginTurn(session);

        String first = tools.execute(session, new Llm.ToolCall("1", "host.fs.list", "{}"));
        String second = tools.execute(session, new Llm.ToolCall("2", "host.fs.list", "{}"));

        assertTrue(first.contains("\"ok\":true"), first);
        assertTrue(second.contains("\"ok\":false"), second);
        assertTrue(second.contains("policy:"), second);

        List<String> lines = Files.readAllLines(dir.resolve("audit.log"));
        assertEquals(2, lines.size());
        assertTrue(lines.get(0).contains("\"decision\":\"ALLOW\""), lines.get(0));
        assertTrue(lines.get(1).contains("\"decision\":\"DENY\""), lines.get(1));
        assertTrue(lines.get(1).contains("turn budget"), lines.get(1));
    }

    @Test
    void withoutGovernanceNothingChanges(@TempDir Path dir) throws Exception {
        Tools tools = new Tools(new ObjectMapper(), ComponentRegistry.standard(),
                new UiValidator(ComponentRegistry.standard()), new SimulationEngine(), Map.of(),
                new WorkspaceFs(dir.resolve("ws")), new Coordinator());
        AgentSession session = new AgentSession("s-2", "juho");

        for (int i = 0; i < 5; i++) {
            String out = tools.execute(session, new Llm.ToolCall("t" + i, "host.fs.list", "{}"));
            assertTrue(out.contains("\"ok\":true"), out);
        }
    }
}
