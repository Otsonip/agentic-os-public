package fi.otsonip.agentic.app.agent;

import fi.otsonip.agentic.app.coord.Coordinator;
import fi.otsonip.agentic.app.i18n.Languages;
import fi.otsonip.agentic.app.llm.Llm;
import fi.otsonip.agentic.app.render.UiRenderer;
import fi.otsonip.agentic.core.registry.ComponentRegistry;
import fi.otsonip.agentic.core.registry.UiValidator;
import fi.otsonip.agentic.core.sandbox.WorkspaceFs;
import fi.otsonip.agentic.core.sim.SimulationEngine;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Two profiles, one chat: a conversation gets no tools, a build request gets the whole toolbox.
 *
 * <p>The failure this pins is the one that made the product feel like a single-purpose tool: the
 * model used to be handed graph.load, simulate.run and ui.render for every message, so "hei" came
 * back as a diagram.
 */
class ChatProfileTest {

    private final List<Llm.ToolSpec> offered = new ArrayList<>();
    private final List<Llm.Message> seen = new ArrayList<>();

    private AgentService agent() throws Exception {
        Llm.Client client = new Llm.Client() {
            @Override
            public Llm.Turn chat(List<Llm.Message> messages, List<Llm.ToolSpec> tools) {
                offered.addAll(tools);
                seen.addAll(messages);
                return Llm.Turn.text("ok");
            }

            @Override
            public String provider() {
                return "test";
            }
        };
        ComponentRegistry registry = ComponentRegistry.standard();
        SimulationEngine engine = new SimulationEngine();
        Tools tools = new Tools(new com.fasterxml.jackson.databind.ObjectMapper(), registry,
                new UiValidator(registry), engine, Map.of(),
                new WorkspaceFs(Files.createTempDirectory("profile-ws")), new Coordinator());
        return new AgentService(client, tools, engine, new UiRenderer(), registry, 3);
    }

    private String system() {
        return seen.stream().filter(m -> "system".equals(m.role())).findFirst().orElseThrow().content();
    }

    @Test
    void aConversationIsOfferedOnlyTheReadOnlySelfTools() throws Exception {
        AgentService service = agent();
        service.session("s-talk").locale(Languages.FINNISH);

        service.chat("s-talk", "Hei! Mitä kuuluu?");

        assertEquals(java.util.List.of("self.status", "self.describe"),
                offered.stream().map(Llm.ToolSpec::name).toList(),
                "a conversation may read about itself and nothing else");
        assertTrue(system().contains("This turn is a conversation"), system().substring(0, 80));
        assertFalse(system().contains("## Workflow"), "the build workflow must not leak into talk");
    }

    @Test
    void anArtifactRequestGetsTheWorkflowAndTheTools() throws Exception {
        AgentService service = agent();
        service.session("s-build").locale(Languages.FINNISH);

        service.chat("s-build", "Tee näkymä huoltajuusriidasta.");

        assertFalse(offered.isEmpty(), "build profile needs the tool list");
        assertTrue(offered.stream().anyMatch(t -> t.name().equals("graph.load")), "graph.load offered");
        assertTrue(offered.stream().anyMatch(t -> t.name().equals("ui.render")), "ui.render offered");
        assertTrue(system().contains("## Workflow"), system().substring(0, 80));
    }

    /** The profile is per turn: a build does not poison the next message. */
    @Test
    void theProfileIsDecidedPerTurn() throws Exception {
        AgentService service = agent();
        service.session("s-mix").locale(Languages.FINNISH);

        service.chat("s-mix", "Tee näkymä prosessista.");
        assertFalse(offered.isEmpty(), "first turn builds");

        offered.clear();
        service.chat("s-mix", "Kiitos, mikä sinun nimesi on?");
        assertEquals(java.util.List.of("self.status", "self.describe"),
                offered.stream().map(Llm.ToolSpec::name).toList(),
                "second turn is conversation again, with the self tools only");
    }

    @Test
    void artifactDetectionFollowsTheWordsPeopleUse() {
        assertTrue(AgentService.wantsArtifact("tee näkymä tästä"));
        assertTrue(AgentService.wantsArtifact("visualisoi prosessi"));
        assertTrue(AgentService.wantsArtifact("simuloi 20000 kierrosta"));
        assertTrue(AgentService.wantsArtifact("montako nodea graafissa on?"));
        assertTrue(AgentService.wantsArtifact("show me a chart of the P50"));
        assertTrue(AgentService.wantsArtifact("build a timeline"));

        assertFalse(AgentService.wantsArtifact("hei, mitä kuuluu?"));
        assertFalse(AgentService.wantsArtifact("kerro vitsi"));
        assertFalse(AgentService.wantsArtifact("what is the capital of France?"));
        assertFalse(AgentService.wantsArtifact(null));
    }
}
