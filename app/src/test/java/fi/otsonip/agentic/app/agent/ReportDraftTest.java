package fi.otsonip.agentic.app.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import fi.otsonip.agentic.app.coord.Coordinator;
import fi.otsonip.agentic.app.llm.Llm;
import fi.otsonip.agentic.app.report.ReportStore;
import fi.otsonip.agentic.core.graph.ProcessGraph;
import fi.otsonip.agentic.core.registry.ComponentRegistry;
import fi.otsonip.agentic.core.registry.UiValidator;
import fi.otsonip.agentic.core.sandbox.WorkspaceFs;
import fi.otsonip.agentic.core.sim.SimulationEngine;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * W1.4: the model proposes, the person disposes. The test that matters is the negative one — a draft
 * must never appear in the store, because "the agent already filed it" is exactly the state a person
 * would be approving blind.
 */
class ReportDraftTest {

    private static Llm.ToolCall call(String name, String json) {
        return new Llm.ToolCall("c-" + name, name, json);
    }

    private Tools tools(java.nio.file.Path dir) throws Exception {
        ReportStore store = new ReportStore(dir.resolve("reports"));
        return new Tools(new ObjectMapper(), ComponentRegistry.standard(),
                new UiValidator(ComponentRegistry.standard()), new SimulationEngine(),
                Map.<String, ProcessGraph>of(), new WorkspaceFs(dir.resolve("ws")), new Coordinator())
                .reportStore(store);
    }

    @Test
    void aDraftIsReturnedAndNothingIsStored(@TempDir java.nio.file.Path dir) throws Exception {
        Tools tools = tools(dir);
        String answer = tools.execute(new AgentSession("s-1", "juho"),
                call("report.draft", "{\"kind\":\"bug\",\"title\":\"graph.load fails on 3 nodes\","
                        + "\"body\":\"the view stays empty\",\"area\":\"chat\"}"));

        assertTrue(answer.contains("\"ok\":true"), answer);
        assertTrue(answer.contains("\"saved\":false"), answer);
        assertTrue(answer.contains("graph.load fails on 3 nodes"), answer);
        assertTrue(answer.contains("draft only"), answer);

        ReportStore store = new ReportStore(dir.resolve("reports"));
        assertEquals(0, store.list().size(), "a draft must leave the queue empty");
    }

    @Test
    void theDraftCanBeFiledAfterApprovalAndThenItExists(@TempDir java.nio.file.Path dir) throws Exception {
        Tools tools = tools(dir);
        tools.execute(new AgentSession("s-2", "juho"),
                call("report.draft", "{\"kind\":\"feature\",\"title\":\"export a trace as PDF\",\"area\":\"trace\"}"));
        assertEquals(0, new ReportStore(dir.resolve("reports")).list().size());

        String filed = tools.execute(new AgentSession("s-2", "juho"),
                call("report.file", "{\"kind\":\"feature\",\"title\":\"export a trace as PDF\",\"area\":\"trace\"}"));

        assertTrue(filed.contains("\"ok\":true"), filed);
        var all = new ReportStore(dir.resolve("reports")).list();
        assertEquals(1, all.size());
        assertEquals("export a trace as PDF", all.get(0).title());
    }

    @Test
    void aDraftWithAWrongKindOrNoTitleIsRefusedTheSameWayAReportWouldBe(@TempDir java.nio.file.Path dir)
            throws Exception {
        Tools tools = tools(dir);
        String wrongKind = tools.execute(new AgentSession("s-3", "juho"),
                call("report.draft", "{\"kind\":\"rant\",\"title\":\"x\"}"));
        assertTrue(wrongKind.contains("\"ok\":false"), wrongKind);
        assertTrue(wrongKind.contains("kind must be one of"), wrongKind);

        String noTitle = tools.execute(new AgentSession("s-3", "juho"),
                call("report.draft", "{\"kind\":\"bug\"}"));
        assertTrue(noTitle.contains("title is required"), noTitle);
        assertEquals(0, new ReportStore(dir.resolve("reports")).list().size());
    }

    @Test
    void theDraftToolIsOfferedInConversationBecauseItStoresNothing(@TempDir java.nio.file.Path dir)
            throws Exception {
        Tools tools = tools(dir);
        List<String> talk = tools.selfSpecs().stream().map(Llm.ToolSpec::name).toList();
        assertTrue(talk.contains("report.draft"), talk.toString());
        assertFalse(talk.contains("int.write"), "a write stays out of the talk profile");
    }
}
